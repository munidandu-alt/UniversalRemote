package dev.muni.tclremote

import android.os.Build
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Android TV Remote v2 control channel (port 6466). Only works once this phone is paired.
 * Keys are standard Android KeyEvent codes.
 */
class RemoteConnection(
    private val host: String,
    private val ssl: SSLContext,
    private val listener: Listener,
) {
    interface Listener {
        fun onReady(c: RemoteConnection)
        fun onDisconnected(c: RemoteConnection, error: Throwable?, wasReady: Boolean)
        fun onPower(c: RemoteConnection, on: Boolean)
        fun onVolume(c: RemoteConnection, level: Int, max: Int, muted: Boolean)
    }

    @Volatile private var socket: SSLSocket? = null
    @Volatile private var closed = false
    @Volatile var ready = false
        private set
    @Volatile private var imeCounter = 0
    @Volatile private var fieldCounter = 0

    private val writer = Executors.newSingleThreadExecutor()

    fun start() {
        thread(name = "tv-remote", isDaemon = true) { run() }
    }

    private fun run() {
        var error: Throwable? = null
        try {
            val s = ssl.socketFactory.createSocket() as SSLSocket
            socket = s
            if (closed) return
            s.connect(InetSocketAddress(host, PORT), 5000)
            s.soTimeout = 30_000 // the TV pings every few seconds; silence means it's gone
            s.startHandshake()
            val input = BufferedInputStream(s.inputStream)
            while (!closed) {
                val frame = Framing.read(input) ?: throw EOFException("TV closed the connection")
                handle(ProtoMessage(frame))
            }
        } catch (t: Throwable) {
            if (!closed) error = t
        } finally {
            val wasReady = ready
            ready = false
            try { socket?.close() } catch (_: Exception) {}
            writer.shutdown()
            if (!closed) listener.onDisconnected(this, error, wasReady)
        }
    }

    private fun handle(msg: ProtoMessage) {
        when {
            msg.has(1) -> { // remote_configure: tell the TV who we are and what we support
                val info = ProtoWriter()
                    .string(1, Build.MODEL ?: "Android")
                    .string(2, Build.MANUFACTURER ?: "Android")
                    .int(3, 1)
                    .string(4, "1")
                    .string(5, "dev.muni.tclremote")
                    .string(6, "1.0")
                send(ProtoWriter().message(1, ProtoWriter().int(1, FEATURES).message(2, info)))
                if (!ready) {
                    ready = true
                    listener.onReady(this)
                }
            }
            msg.has(2) -> send(ProtoWriter().message(2, ProtoWriter().int(1, FEATURES)))
            msg.has(8) -> { // ping
                val v = msg.message(8)?.int(1) ?: 0
                send(ProtoWriter().message(9, ProtoWriter().int(1, v)))
            }
            msg.has(21) -> { // IME batch edit: a text field is focused on the TV
                msg.message(21)?.let {
                    imeCounter = it.int(1)
                    fieldCounter = it.int(2)
                }
            }
            msg.has(40) -> listener.onPower(this, msg.message(40)?.bool(1) ?: true)
            msg.has(50) -> msg.message(50)?.let {
                listener.onVolume(this, it.int(7), it.int(6), it.bool(8))
            }
        }
    }

    fun sendKey(keyCode: Int, direction: Int = DIRECTION_SHORT) {
        send(ProtoWriter().message(10, ProtoWriter().int(1, keyCode).int(2, direction)))
    }

    fun launchApp(link: String) {
        send(ProtoWriter().message(90, ProtoWriter().string(1, link)))
    }

    /** Types text into whatever text box is focused on the TV (for example YouTube search). */
    fun sendText(text: String) {
        val pos = text.length - 1
        val edit = ProtoWriter()
            .int(1, 1)
            .message(2, ProtoWriter().int(1, pos).int(2, pos).string(3, text))
        send(
            ProtoWriter().message(
                21,
                ProtoWriter().int(1, imeCounter).int(2, fieldCounter).message(3, edit)
            )
        )
    }

    private fun send(w: ProtoWriter) {
        val frame = Framing.frame(w.toByteArray())
        try {
            writer.execute {
                try {
                    val out = socket?.outputStream ?: return@execute
                    out.write(frame)
                    out.flush()
                } catch (e: IOException) {
                    try { socket?.close() } catch (_: Exception) {}
                }
            }
        } catch (_: RejectedExecutionException) {
            // connection already shut down
        }
    }

    fun close() {
        closed = true
        ready = false
        writer.shutdown()
        val s = socket
        // Closing a TLS socket sends data, which Android forbids on the main thread.
        thread(isDaemon = true) { try { s?.close() } catch (_: Exception) {} }
    }

    companion object {
        const val PORT = 6466
        private const val FEATURES = 622 // ping, key, IME, power, volume, app links
        const val DIRECTION_SHORT = 3
    }
}
