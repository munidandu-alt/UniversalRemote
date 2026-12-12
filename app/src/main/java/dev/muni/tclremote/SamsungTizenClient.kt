package dev.muni.tclremote

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import javax.net.ssl.SSLContext

/**
 * Samsung Smart TV (Tizen, 2016+) WebSocket remote client.
 * Uses wss://:8002 with TOFU certificate pinning (via CertManager) and falls back to ws://:8001
 * on older Tizen models. Saves the Samsung pairing token so the TV only asks "Allow" once.
 */
class SamsungTizenClient(
    context: Context,
    private val host: String,
    private val sslContext: SSLContext,
    private val listener: TvClientListener,
) : TvClient {
    override val protocol: TvProtocol = TvProtocol.SAMSUNG_TIZEN
    @Volatile override var ready: Boolean = false
        private set
    @Volatile private var closed = false
    @Volatile private var ws: SimpleWebSocket? = null
    private val tokenPrefs = context.applicationContext.getSharedPreferences("samsung_tokens", Context.MODE_PRIVATE)
    private var triedPlainFallback = false

    override fun start() {
        connectInternal(secure = true)
    }

    private fun connectInternal(secure: Boolean) {
        if (closed) return
        val nameB64 = Base64.encodeToString("Universal Remote".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val savedToken = tokenPrefs.getString(host, null)
        val path = buildString {
            append("/api/v2/channels/samsung.remote.control?name=").append(nameB64)
            if (!savedToken.isNullOrBlank()) append("&token=").append(savedToken)
        }
        val port = if (secure) 8002 else 8001
        val client = SimpleWebSocket(
            host = host,
            port = port,
            path = path,
            secure = secure,
            sslContext = if (secure) sslContext else null,
            onOpen = {
                listener.onStatus(this, "Waiting for TV… tap Allow if prompted")
            },
            onMessage = { text -> handleMessage(text) },
            onClose = { err ->
                val wasReady = ready
                ready = false
                if (!closed && secure && !wasReady && !triedPlainFallback) {
                    triedPlainFallback = true
                    connectInternal(secure = false)
                } else if (!closed) {
                    listener.onDisconnected(this, err, wasReady)
                }
            }
        )
        ws = client
        client.connect()
    }

    private fun handleMessage(raw: String) {
        try {
            val json = JSONObject(raw)
            when (json.optString("event")) {
                "ms.channel.connect" -> {
                    val token = json.optJSONObject("data")?.optString("token")
                    if (!token.isNullOrBlank()) {
                        tokenPrefs.edit().putString(host, token).apply()
                    }
                    if (!ready) {
                        ready = true
                        listener.onReady(this)
                    }
                }
                "ms.channel.unauthorized" -> {
                    listener.onStatus(this, "Tap Allow on your Samsung TV screen")
                }
                "ms.channel.timeOut" -> {
                    listener.onStatus(this, "TV approval timed out. Tap to retry.")
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun sendKey(key: RemoteKey) {
        val code = mapKey(key) ?: return
        val payload = JSONObject()
            .put("method", "ms.remote.control")
            .put(
                "params",
                JSONObject()
                    .put("Cmd", "Click")
                    .put("DataOfCmd", code)
                    .put("Option", "false")
                    .put("TypeOfRemote", "SendRemoteKey")
            )
        ws?.sendText(payload.toString())
    }

    override fun launchApp(app: AppShortcut) {
        val payload = JSONObject()
            .put("method", "ms.channel.emit")
            .put(
                "params",
                JSONObject()
                    .put("event", "ed.apps.launch")
                    .put("to", "host")
                    .put(
                        "data",
                        JSONObject()
                            .put("appId", app.samsungAppId)
                            .put("action_type", "DEEP_LINK")
                    )
            )
        ws?.sendText(payload.toString())
    }

    override fun sendText(text: String) {
        val encoded = Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val payload = JSONObject()
            .put("method", "ms.remote.control")
            .put(
                "params",
                JSONObject()
                    .put("Cmd", encoded)
                    .put("DataOfCmd", "base64")
                    .put("TypeOfRemote", "SendInputString")
            )
        ws?.sendText(payload.toString())
    }

    override fun close() {
        closed = true
        ready = false
        ws?.close()
        ws = null
    }

    private fun mapKey(key: RemoteKey): String? = when (key) {
        RemoteKey.POWER -> "KEY_POWER"
        RemoteKey.INPUT -> "KEY_SOURCE"
        RemoteKey.SETTINGS -> "KEY_MENU"
        RemoteKey.SEARCH -> "KEY_SEARCH"
        RemoteKey.UP -> "KEY_UP"
        RemoteKey.DOWN -> "KEY_DOWN"
        RemoteKey.LEFT -> "KEY_LEFT"
        RemoteKey.RIGHT -> "KEY_RIGHT"
        RemoteKey.OK -> "KEY_ENTER"
        RemoteKey.BACK -> "KEY_RETURN"
        RemoteKey.HOME -> "KEY_HOME"
        RemoteKey.MENU -> "KEY_TOOLS"
        RemoteKey.GUIDE -> "KEY_GUIDE"
        RemoteKey.INFO -> "KEY_INFO"
        RemoteKey.VOL_UP -> "KEY_VOLUP"
        RemoteKey.VOL_DOWN -> "KEY_VOLDOWN"
        RemoteKey.MUTE -> "KEY_MUTE"
        RemoteKey.CH_UP -> "KEY_CHUP"
        RemoteKey.CH_DOWN -> "KEY_CHDOWN"
        RemoteKey.PREV -> "KEY_REWIND"
        RemoteKey.REW -> "KEY_REWIND"
        RemoteKey.PLAY_PAUSE -> "KEY_PLAY_BACK"
        RemoteKey.FF -> "KEY_FF"
        RemoteKey.NEXT -> "KEY_FF"
        RemoteKey.NUM_0 -> "KEY_0"
        RemoteKey.NUM_1 -> "KEY_1"
        RemoteKey.NUM_2 -> "KEY_2"
        RemoteKey.NUM_3 -> "KEY_3"
        RemoteKey.NUM_4 -> "KEY_4"
        RemoteKey.NUM_5 -> "KEY_5"
        RemoteKey.NUM_6 -> "KEY_6"
        RemoteKey.NUM_7 -> "KEY_7"
        RemoteKey.NUM_8 -> "KEY_8"
        RemoteKey.NUM_9 -> "KEY_9"
        RemoteKey.RED -> "KEY_RED"
        RemoteKey.GREEN -> "KEY_GREEN"
        RemoteKey.YELLOW -> "KEY_YELLOW"
        RemoteKey.BLUE -> "KEY_BLUE"
        RemoteKey.DEL -> "KEY_RETURN"
        RemoteKey.ENTER -> "KEY_ENTER"
    }
}
