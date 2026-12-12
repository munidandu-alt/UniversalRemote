package dev.muni.tclremote

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Lightweight RFC 6455 WebSocket client supporting plain TCP (ws://) and pinned TLS (wss://).
 * Keeps the app free of heavy networking dependencies while maintaining Play-safe TLS pinning.
 */
class SimpleWebSocket(
    private val host: String,
    private val port: Int,
    private val path: String,
    private val secure: Boolean,
    private val sslContext: SSLContext?,
    private val onOpen: () -> Unit,
    private val onMessage: (String) -> Unit,
    private val onClose: (Throwable?) -> Unit,
) {
    @Volatile private var socket: Socket? = null
    @Volatile private var closed = false
    private val writer = Executors.newSingleThreadExecutor()
    private val rng = SecureRandom()

    fun connect(timeoutMs: Int = 6000) {
        thread(name = "ws-$host:$port", isDaemon = true) {
            var err: Throwable? = null
            try {
                val s = if (secure) {
                    val ctx = sslContext ?: throw IOException("TLS context missing")
                    (ctx.socketFactory.createSocket() as SSLSocket).apply {
                        connect(InetSocketAddress(host, port), timeoutMs)
                        soTimeout = 0
                        startHandshake()
                    }
                } else {
                    Socket().apply {
                        connect(InetSocketAddress(host, port), timeoutMs)
                        soTimeout = 0
                    }
                }
                socket = s
                if (closed) return@thread

                val input = BufferedInputStream(s.inputStream)
                val output = s.outputStream
                performHandshake(input, output)
                if (closed) return@thread
                onOpen()
                readLoop(input)
            } catch (t: Throwable) {
                if (!closed) err = t
            } finally {
                val wasClosed = closed
                closed = true
                writer.shutdown()
                try { socket?.close() } catch (_: Exception) {}
                if (!wasClosed) onClose(err)
            }
        }
    }

    private fun performHandshake(input: InputStream, output: OutputStream) {
        val keyBytes = ByteArray(16)
        rng.nextBytes(keyBytes)
        val key = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
        val req = buildString {
            append("GET ").append(path).append(" HTTP/1.1\r\n")
            append("Host: ").append(host).append(":").append(port).append("\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: ").append(key).append("\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            append("Origin: http://").append(host).append("\r\n\r\n")
        }
        output.write(req.toByteArray(Charsets.UTF_8))
        output.flush()

        val statusLine = readLine(input) ?: throw EOFException("No WebSocket handshake response")
        if (!statusLine.contains("101")) {
            throw IOException("WebSocket upgrade failed: $statusLine")
        }
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
        }
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) {
                val bytes = buf.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            buf.write(b)
            prev = b
        }
    }

    private fun readLoop(input: InputStream) {
        val fragmented = ByteArrayOutputStream()
        while (!closed) {
            val b1 = input.read()
            if (b1 < 0) return
            val b2 = input.read()
            if (b2 < 0) throw EOFException("Truncated WebSocket frame")

            val fin = (b1 and 0x80) != 0
            val opcode = b1 and 0x0F
            val masked = (b2 and 0x80) != 0
            var len = (b2 and 0x7F).toLong()
            if (len == 126L) {
                len = ((readByte(input) shl 8) or readByte(input)).toLong()
            } else if (len == 127L) {
                len = 0L
                repeat(8) { len = (len shl 8) or readByte(input).toLong() }
            }
            if (len < 0 || len > 4_000_000L) throw IOException("WebSocket frame too large")

            val mask = if (masked) ByteArray(4) { readByte(input).toByte() } else null
            val payload = ByteArray(len.toInt())
            var off = 0
            while (off < payload.size) {
                val n = input.read(payload, off, payload.size - off)
                if (n < 0) throw EOFException("Truncated WebSocket payload")
                off += n
            }
            if (mask != null) {
                for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }

            when (opcode) {
                0x1 -> { // text
                    if (fin) {
                        onMessage(String(payload, Charsets.UTF_8))
                    } else {
                        fragmented.reset()
                        fragmented.write(payload)
                    }
                }
                0x0 -> { // continuation
                    fragmented.write(payload)
                    if (fin) {
                        onMessage(fragmented.toString("UTF-8"))
                        fragmented.reset()
                    }
                }
                0x8 -> return // close
                0x9 -> sendFrame(0xA, payload) // ping -> pong
                0xA -> {} // pong
            }
        }
    }

    private fun readByte(input: InputStream): Int {
        val b = input.read()
        if (b < 0) throw EOFException("Unexpected EOF")
        return b
    }

    fun sendText(text: String) {
        sendFrame(0x1, text.toByteArray(Charsets.UTF_8))
    }

    private fun sendFrame(opcode: Int, payload: ByteArray) {
        if (closed) return
        val mask = ByteArray(4)
        rng.nextBytes(mask)
        val out = ByteArrayOutputStream(payload.size + 14)
        out.write(0x80 or (opcode and 0x0F))
        when {
            payload.size < 126 -> out.write(0x80 or payload.size)
            payload.size <= 0xFFFF -> {
                out.write(0x80 or 126)
                out.write((payload.size ushr 8) and 0xFF)
                out.write(payload.size and 0xFF)
            }
            else -> {
                out.write(0x80 or 127)
                val l = payload.size.toLong()
                for (shift in 56 downTo 0 step 8) out.write(((l ushr shift) and 0xFF).toInt())
            }
        }
        out.write(mask)
        for (i in payload.indices) {
            out.write(payload[i].toInt() xor mask[i % 4].toInt())
        }
        val frame = out.toByteArray()
        try {
            writer.execute {
                try {
                    val os = socket?.outputStream ?: return@execute
                    os.write(frame)
                    os.flush()
                } catch (_: IOException) {
                    try { socket?.close() } catch (_: Exception) {}
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    fun close() {
        closed = true
        writer.shutdown()
        val s = socket
        thread(isDaemon = true) { try { s?.close() } catch (_: Exception) {} }
    }
}
