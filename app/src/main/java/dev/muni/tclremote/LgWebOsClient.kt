package dev.muni.tclremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext

/**
 * LG Smart TV (webOS) SSAP WebSocket remote client (port 3000 / wss 3001).
 * Persists client-key per TV so the user only accepts the TV pairing prompt once,
 * and opens the webOS pointer input socket for D-pad, Back, Home, Menu, and digits.
 */
class LgWebOsClient(
    context: Context,
    private val host: String,
    private val sslContext: SSLContext,
    private val listener: TvClientListener,
) : TvClient {
    override val protocol: TvProtocol = TvProtocol.LG_WEBOS
    @Volatile override var ready: Boolean = false
        private set
    @Volatile private var closed = false
    @Volatile private var ws: SimpleWebSocket? = null
    @Volatile private var inputWs: SimpleWebSocket? = null
    private val keyPrefs = context.applicationContext.getSharedPreferences("lg_webos_keys", Context.MODE_PRIVATE)
    private val seq = AtomicInteger(1)
    private var mutedState = false
    private var triedSecureFallback = false

    override fun start() {
        connectInternal(secure = false)
    }

    private fun connectInternal(secure: Boolean) {
        if (closed) return
        val port = if (secure) 3001 else 3000
        val client = SimpleWebSocket(
            host = host,
            port = port,
            path = "/",
            secure = secure,
            sslContext = if (secure) sslContext else null,
            onOpen = { sendRegister() },
            onMessage = { handleMessage(it) },
            onClose = { err ->
                val wasReady = ready
                ready = false
                if (!closed && !secure && !wasReady && !triedSecureFallback) {
                    triedSecureFallback = true
                    connectInternal(secure = true)
                } else if (!closed) {
                    listener.onDisconnected(this, err, wasReady)
                }
            }
        )
        ws = client
        client.connect()
    }

    private fun sendRegister() {
        val perms = JSONArray(
            listOf(
                "LAUNCH",
                "CONTROL_AUDIO",
                "CONTROL_POWER",
                "CONTROL_INPUT_TV",
                "CONTROL_INPUT_MEDIA_PLAYBACK",
                "CONTROL_INPUT_TEXT",
                "CONTROL_MOUSE_AND_KEYBOARD",
                "READ_CURRENT_CHANNEL"
            )
        )
        val manifest = JSONObject()
            .put("manifestVersion", 1)
            .put("appVersion", "1.1")
            .put("permissions", perms)
        val payload = JSONObject()
            .put("forcePairing", false)
            .put("pairingType", "PROMPT")
            .put("manifest", manifest)
        keyPrefs.getString(host, null)?.takeIf { it.isNotBlank() }?.let {
            payload.put("client-key", it)
        }
        val msg = JSONObject()
            .put("type", "register")
            .put("id", "reg_${seq.getAndIncrement()}")
            .put("payload", payload)
        ws?.sendText(msg.toString())
    }

    private fun handleMessage(raw: String) {
        try {
            val json = JSONObject(raw)
            val type = json.optString("type")
            val id = json.optString("id")
            val payload = json.optJSONObject("payload")
            when (type) {
                "response" -> {
                    if (payload?.optString("pairingType") == "PROMPT") {
                        listener.onStatus(this, "Accept pairing on your LG TV screen")
                    }
                    if (id == "ptr_sock") {
                        val sockPath = payload?.optString("socketPath")
                        if (!sockPath.isNullOrBlank()) connectPointerSocket(sockPath)
                    }
                }
                "registered" -> {
                    val clientKey = payload?.optString("client-key")
                    if (!clientKey.isNullOrBlank()) {
                        keyPrefs.edit().putString(host, clientKey).apply()
                    }
                    if (!ready) {
                        ready = true
                        listener.onReady(this)
                        requestPointerSocket()
                    }
                }
                "error" -> {
                    val err = json.optString("error", "LG TV refused request")
                    if (!ready) listener.onStatus(this, err)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun requestPointerSocket() {
        val msg = JSONObject()
            .put("type", "request")
            .put("id", "ptr_sock")
            .put("uri", "ssap://com.webos.service.networkinput/getPointerInputSocket")
        ws?.sendText(msg.toString())
    }

    private fun connectPointerSocket(uriStr: String) {
        try {
            val uri = URI(uriStr)
            val secure = uri.scheme == "wss"
            val port = if (uri.port > 0) uri.port else if (secure) 3001 else 3000
            val path = uri.rawPath.takeIf { !it.isNullOrBlank() } ?: "/"
            val ptr = SimpleWebSocket(
                host = uri.host ?: host,
                port = port,
                path = path,
                secure = secure,
                sslContext = if (secure) sslContext else null,
                onOpen = {},
                onMessage = {},
                onClose = {}
            )
            inputWs?.close()
            inputWs = ptr
            ptr.connect()
        } catch (_: Exception) {
        }
    }

    private fun sendRequest(uri: String, payload: JSONObject? = null) {
        val msg = JSONObject()
            .put("type", "request")
            .put("id", "req_${seq.getAndIncrement()}")
            .put("uri", uri)
        if (payload != null) msg.put("payload", payload)
        ws?.sendText(msg.toString())
    }

    private fun sendPointerButton(name: String) {
        inputWs?.sendText("type:button\nname:$name\n\n")
    }

    override fun sendKey(key: RemoteKey) {
        when (key) {
            RemoteKey.POWER -> sendRequest("ssap://system/turnOff")
            RemoteKey.VOL_UP -> sendRequest("ssap://audio/volumeUp")
            RemoteKey.VOL_DOWN -> sendRequest("ssap://audio/volumeDown")
            RemoteKey.MUTE -> {
                mutedState = !mutedState
                sendRequest("ssap://audio/setMute", JSONObject().put("mute", mutedState))
            }
            RemoteKey.CH_UP -> sendRequest("ssap://tv/channelUp")
            RemoteKey.CH_DOWN -> sendRequest("ssap://tv/channelDown")
            RemoteKey.PLAY_PAUSE -> sendPointerButton("PLAY")
            RemoteKey.REW -> sendRequest("ssap://media.controls/rewind")
            RemoteKey.FF -> sendRequest("ssap://media.controls/fastForward")
            RemoteKey.PREV -> sendRequest("ssap://media.controls/rewind")
            RemoteKey.NEXT -> sendRequest("ssap://media.controls/fastForward")
            RemoteKey.DEL -> sendRequest("ssap://com.webos.service.ime/deleteCharacters", JSONObject().put("count", 1))
            RemoteKey.ENTER -> sendRequest("ssap://com.webos.service.ime/sendEnterKey")
            RemoteKey.UP -> sendPointerButton("UP")
            RemoteKey.DOWN -> sendPointerButton("DOWN")
            RemoteKey.LEFT -> sendPointerButton("LEFT")
            RemoteKey.RIGHT -> sendPointerButton("RIGHT")
            RemoteKey.OK -> sendPointerButton("ENTER")
            RemoteKey.BACK -> sendPointerButton("BACK")
            RemoteKey.HOME -> sendPointerButton("HOME")
            RemoteKey.MENU -> sendPointerButton("QMENU")
            RemoteKey.GUIDE -> sendPointerButton("GUIDE")
            RemoteKey.INFO -> sendPointerButton("INFO")
            RemoteKey.INPUT -> sendPointerButton("INPUT")
            RemoteKey.SETTINGS -> sendPointerButton("MENU")
            RemoteKey.SEARCH -> sendPointerButton("SEARCH")
            RemoteKey.NUM_0 -> sendPointerButton("0")
            RemoteKey.NUM_1 -> sendPointerButton("1")
            RemoteKey.NUM_2 -> sendPointerButton("2")
            RemoteKey.NUM_3 -> sendPointerButton("3")
            RemoteKey.NUM_4 -> sendPointerButton("4")
            RemoteKey.NUM_5 -> sendPointerButton("5")
            RemoteKey.NUM_6 -> sendPointerButton("6")
            RemoteKey.NUM_7 -> sendPointerButton("7")
            RemoteKey.NUM_8 -> sendPointerButton("8")
            RemoteKey.NUM_9 -> sendPointerButton("9")
            RemoteKey.RED -> sendPointerButton("RED")
            RemoteKey.GREEN -> sendPointerButton("GREEN")
            RemoteKey.YELLOW -> sendPointerButton("YELLOW")
            RemoteKey.BLUE -> sendPointerButton("BLUE")
        }
    }

    override fun launchApp(app: AppShortcut) {
        sendRequest("ssap://system.launcher/launch", JSONObject().put("id", app.lgAppId))
    }

    override fun sendText(text: String) {
        sendRequest(
            "ssap://com.webos.service.ime/insertText",
            JSONObject().put("text", text).put("replace", 0)
        )
    }

    override fun close() {
        closed = true
        ready = false
        inputWs?.close()
        inputWs = null
        ws?.close()
        ws = null
    }
}
