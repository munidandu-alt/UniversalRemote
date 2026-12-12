package dev.muni.tclremote

import android.os.Build
import android.util.Log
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
 * Android TV / Google TV Remote v2 control channel (port 6466).
 * Uses TCP keep-alive without an aggressive read timeout so quiet TVs stay reliably connected,
 * and negotiates feature masks cleanly with the TV during handshake.
 */
class RemoteConnection(
    private val host: String,
    private val ssl: SSLContext,
    private val listener: TvClientListener,
) : TvClient {
    override val protocol: TvProtocol = TvProtocol.ANDROID_TV

    @Volatile private var socket: SSLSocket? = null
    @Volatile private var closed = false
    @Volatile override var ready = false
        private set
    @Volatile private var imeCounter = 0
    @Volatile private var fieldCounter = 0
    @Volatile private var negotiatedFeatures = FEATURES

    private val writer = Executors.newSingleThreadExecutor()

    override fun start() {
        thread(name = "tv-remote", isDaemon = true) { run() }
    }

    private fun run() {
        var error: Throwable? = null
        try {
            val s = ssl.socketFactory.createSocket() as SSLSocket
            socket = s
            if (closed) return
            Log.d(TAG, "Connecting to $host:$PORT")
            s.connect(InetSocketAddress(host, PORT), 6000)
            s.keepAlive = true
            s.tcpNoDelay = true
            s.soTimeout = 0 // Do not artificially disconnect quiet TVs; rely on pings + TCP keepalive
            s.startHandshake()
            Log.d(TAG, "TLS handshake succeeded with $host")
            val input = BufferedInputStream(s.inputStream)
            while (!closed) {
                val frame = Framing.read(input) ?: throw EOFException("TV closed the connection")
                handle(ProtoMessage(frame))
            }
        } catch (t: Throwable) {
            if (!closed) {
                Log.w(TAG, "Connection ended for $host: ${t.javaClass.simpleName}: ${t.message}")
                error = t
            }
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
            msg.has(1) -> { // remote_configure
                val tvMask = msg.message(1)?.int(1) ?: 0
                negotiatedFeatures = if (tvMask > 0) (FEATURES and tvMask).let { if (it > 0) it else FEATURES } else FEATURES
                Log.d(TAG, "Received remote_configure (tvMask=$tvMask, negotiated=$negotiatedFeatures)")
                val info = ProtoWriter()
                    .string(1, Build.MODEL ?: "Android")
                    .string(2, Build.MANUFACTURER ?: "Android")
                    .int(3, 1)
                    .string(4, "1")
                    .string(5, "dev.muni.universalremote")
                    .string(6, "3.0")
                send(ProtoWriter().message(1, ProtoWriter().int(1, negotiatedFeatures).message(2, info)))
            }
            msg.has(2) -> { // remote_set_active
                val activeMask = msg.message(2)?.int(1) ?: negotiatedFeatures
                val replyMask = if (activeMask > 0) (negotiatedFeatures and activeMask).let { if (it > 0) it else negotiatedFeatures } else negotiatedFeatures
                Log.d(TAG, "Received remote_set_active (active=$activeMask, reply=$replyMask)")
                send(ProtoWriter().message(2, ProtoWriter().int(1, replyMask)))
                if (!ready) {
                    ready = true
                    listener.onReady(this)
                }
            }
            msg.has(8) -> { // remote_ping_request -> must respond immediately with remote_ping_response
                val v = msg.message(8)?.int(1) ?: 0
                send(ProtoWriter().message(9, ProtoWriter().int(1, v)))
            }
            msg.has(21) -> { // IME batch edit
                msg.message(21)?.let {
                    imeCounter = it.int(1)
                    fieldCounter = it.int(2)
                }
            }
            msg.has(40) -> {
                if (!ready) {
                    ready = true
                    listener.onReady(this)
                }
                listener.onPower(this, msg.message(40)?.bool(1) ?: true)
            }
            msg.has(50) -> msg.message(50)?.let {
                listener.onVolume(this, it.int(7), it.int(6), it.bool(8))
            }
        }
    }

    override fun sendKey(key: RemoteKey) {
        sendKeyCode(key.androidKeyCode)
    }

    fun sendKeyCode(keyCode: Int, direction: Int = DIRECTION_SHORT) {
        send(ProtoWriter().message(10, ProtoWriter().int(1, keyCode).int(2, direction)))
    }

    override fun launchApp(app: AppShortcut) {
        // App shortcuts intentionally omitted in minimal remote mode.
    }

    override fun sendText(text: String) {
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
                    Log.w(TAG, "Write failed: ${e.message}")
                    try { socket?.close() } catch (_: Exception) {}
                }
            }
        } catch (_: RejectedExecutionException) {
            // connection already shut down
        }
    }

    override fun close() {
        closed = true
        ready = false
        writer.shutdown()
        val s = socket
        thread(isDaemon = true) { try { s?.close() } catch (_: Exception) {} }
    }

    companion object {
        private const val TAG = "RemoteConn"
        const val PORT = 6466
        // Core universal features: PING(2) | KEY(4) | IME(8) | POWER(32) | VOLUME(64) = 110
        private const val FEATURES = 110
        const val DIRECTION_SHORT = 3
    }
}
