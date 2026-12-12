package dev.muni.tclremote

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.concurrent.thread

/**
 * Roku External Control Protocol (ECP) Wi-Fi remote client (port 8060).
 * Works on TCL Roku TV, Hisense Roku TV, Onn Roku TV, Roku Express/Stick/Ultra.
 */
class RokuClient(
    private val host: String,
    private val listener: TvClientListener,
) : TvClient {
    override val protocol: TvProtocol = TvProtocol.ROKU
    @Volatile override var ready: Boolean = false
        private set
    @Volatile private var closed = false
    private val io = Executors.newSingleThreadExecutor()

    override fun start() {
        thread(name = "roku-connect", isDaemon = true) {
            try {
                val url = URL("http://$host:$PORT/query/device-info")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 4000
                }
                val code = conn.responseCode
                conn.disconnect()
                if (closed) return@thread
                if (code in 200..299) {
                    ready = true
                    listener.onReady(this)
                } else {
                    listener.onDisconnected(this, IllegalStateException("Roku returned HTTP $code"), false)
                }
            } catch (t: Throwable) {
                if (!closed) listener.onDisconnected(this, t, false)
            }
        }
    }

    override fun sendKey(key: RemoteKey) {
        val rokuKey = mapKey(key) ?: return
        post("/keypress/$rokuKey")
    }

    override fun launchApp(app: AppShortcut) {
        post("/launch/${app.rokuAppId}")
    }

    override fun sendText(text: String) {
        for (ch in text) {
            val encoded = URLEncoder.encode(ch.toString(), "UTF-8").replace("+", "%20")
            post("/keypress/Lit_$encoded")
        }
    }

    private fun post(path: String) {
        if (closed) return
        try {
            io.execute {
                var conn: HttpURLConnection? = null
                try {
                    val url = URL("http://$host:$PORT$path")
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 3000
                        readTimeout = 3000
                        setFixedLengthStreamingMode(0)
                    }
                    conn.responseCode
                } catch (t: Throwable) {
                    if (!closed && ready) {
                        ready = false
                        listener.onDisconnected(this, t, true)
                    }
                } finally {
                    conn?.disconnect()
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    override fun close() {
        closed = true
        ready = false
        io.shutdownNow()
    }

    private fun mapKey(key: RemoteKey): String? = when (key) {
        RemoteKey.POWER -> "Power"
        RemoteKey.INPUT -> "InputTuner"
        RemoteKey.SETTINGS -> "Info"
        RemoteKey.SEARCH -> "Search"
        RemoteKey.UP -> "Up"
        RemoteKey.DOWN -> "Down"
        RemoteKey.LEFT -> "Left"
        RemoteKey.RIGHT -> "Right"
        RemoteKey.OK -> "Select"
        RemoteKey.BACK -> "Back"
        RemoteKey.HOME -> "Home"
        RemoteKey.MENU -> "Info"
        RemoteKey.GUIDE -> "ChannelUp"
        RemoteKey.INFO -> "Info"
        RemoteKey.VOL_UP -> "VolumeUp"
        RemoteKey.VOL_DOWN -> "VolumeDown"
        RemoteKey.MUTE -> "VolumeMute"
        RemoteKey.CH_UP -> "ChannelUp"
        RemoteKey.CH_DOWN -> "ChannelDown"
        RemoteKey.PREV -> "InstantReplay"
        RemoteKey.REW -> "Rev"
        RemoteKey.PLAY_PAUSE -> "Play"
        RemoteKey.FF -> "Fwd"
        RemoteKey.NEXT -> "Fwd"
        RemoteKey.NUM_0 -> "Lit_0"
        RemoteKey.NUM_1 -> "Lit_1"
        RemoteKey.NUM_2 -> "Lit_2"
        RemoteKey.NUM_3 -> "Lit_3"
        RemoteKey.NUM_4 -> "Lit_4"
        RemoteKey.NUM_5 -> "Lit_5"
        RemoteKey.NUM_6 -> "Lit_6"
        RemoteKey.NUM_7 -> "Lit_7"
        RemoteKey.NUM_8 -> "Lit_8"
        RemoteKey.NUM_9 -> "Lit_9"
        RemoteKey.RED -> "InstantReplay"
        RemoteKey.GREEN -> "Info"
        RemoteKey.YELLOW -> "Search"
        RemoteKey.BLUE -> "Home"
        RemoteKey.DEL -> "Backspace"
        RemoteKey.ENTER -> "Enter"
    }

    companion object {
        const val PORT = 8060
    }
}
