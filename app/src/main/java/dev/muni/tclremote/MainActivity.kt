package dev.muni.tclremote

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.Executors

class MainActivity : Activity(), RemoteConnection.Listener {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val certs by lazy { CertManager(applicationContext) } // first used on the io thread

    private lateinit var prefs: SharedPreferences
    private lateinit var status: TextView
    private lateinit var volumeLabel: TextView

    private var conn: RemoteConnection? = null
    private var host: String? = null
    private var connectGen = 0
    private var started = false
    private var pairedOnceFor: String? = null
    private var chooser: AlertDialog? = null
    private var lastToast = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("remote", Context.MODE_PRIVATE)
        status = findViewById(R.id.status)
        volumeLabel = findViewById(R.id.volume_label)
        host = prefs.getString(KEY_HOST, null)

        bindButtons()
        status.setOnClickListener { host?.let { connect(it) } ?: chooseTv() }
        findViewById<View>(R.id.btn_more).setOnClickListener { showMenu() }
    }

    override fun onStart() {
        super.onStart()
        started = true
        val h = host
        if (h == null) chooseTv() else connect(h)
    }

    override fun onStop() {
        super.onStop()
        started = false
        disconnect()
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }

    // ---------- buttons ----------

    private fun bindButtons() {
        tap(R.id.btn_power, KeyEvent.KEYCODE_POWER)
        tap(R.id.btn_input, KeyEvent.KEYCODE_TV_INPUT)
        tap(R.id.btn_settings, KeyEvent.KEYCODE_SETTINGS)
        tap(R.id.btn_search, KeyEvent.KEYCODE_SEARCH)

        hold(R.id.btn_up, KeyEvent.KEYCODE_DPAD_UP)
        hold(R.id.btn_down, KeyEvent.KEYCODE_DPAD_DOWN)
        hold(R.id.btn_left, KeyEvent.KEYCODE_DPAD_LEFT)
        hold(R.id.btn_right, KeyEvent.KEYCODE_DPAD_RIGHT)
        tap(R.id.btn_ok, KeyEvent.KEYCODE_DPAD_CENTER)

        tap(R.id.btn_back, KeyEvent.KEYCODE_BACK)
        tap(R.id.btn_home, KeyEvent.KEYCODE_HOME)
        tap(R.id.btn_menu, KeyEvent.KEYCODE_MENU)

        hold(R.id.btn_vol_up, KeyEvent.KEYCODE_VOLUME_UP)
        hold(R.id.btn_vol_down, KeyEvent.KEYCODE_VOLUME_DOWN)
        tap(R.id.btn_mute, KeyEvent.KEYCODE_VOLUME_MUTE)
        hold(R.id.btn_ch_up, KeyEvent.KEYCODE_CHANNEL_UP)
        hold(R.id.btn_ch_down, KeyEvent.KEYCODE_CHANNEL_DOWN)

        tap(R.id.btn_prev, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        tap(R.id.btn_rew, KeyEvent.KEYCODE_MEDIA_REWIND)
        tap(R.id.btn_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        tap(R.id.btn_ff, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        tap(R.id.btn_next, KeyEvent.KEYCODE_MEDIA_NEXT)

        app(R.id.app_youtube, "https://www.youtube.com")
        app(R.id.app_netflix, "https://www.netflix.com/title")
        app(R.id.app_prime, "https://app.primevideo.com")
        app(R.id.app_disney, "https://www.disneyplus.com")

        tap(R.id.btn_del, KeyEvent.KEYCODE_DEL)
        tap(R.id.btn_enter, KeyEvent.KEYCODE_ENTER)

        val textBox = findViewById<EditText>(R.id.text_input)
        val sendText = findViewById<View>(R.id.btn_send_text)
        sendText.setOnClickListener {
            val t = textBox.text.toString()
            if (t.isEmpty()) return@setOnClickListener
            val c = conn
            if (c == null || !c.ready) {
                notConnected(); return@setOnClickListener
            }
            c.sendText(t)
            textBox.setText("")
        }
        textBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendText.performClick(); true
            } else false
        }

        buildNumpad()
        val pad = findViewById<View>(R.id.numpad)
        findViewById<View>(R.id.btn_numpad).setOnClickListener {
            pad.visibility = if (pad.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
    }

    private fun buildNumpad() {
        val pad = findViewById<LinearLayout>(R.id.numpad)
        val keys = listOf(
            "1" to KeyEvent.KEYCODE_1, "2" to KeyEvent.KEYCODE_2, "3" to KeyEvent.KEYCODE_3,
            "4" to KeyEvent.KEYCODE_4, "5" to KeyEvent.KEYCODE_5, "6" to KeyEvent.KEYCODE_6,
            "7" to KeyEvent.KEYCODE_7, "8" to KeyEvent.KEYCODE_8, "9" to KeyEvent.KEYCODE_9,
            "Guide" to KeyEvent.KEYCODE_GUIDE, "0" to KeyEvent.KEYCODE_0, "Info" to KeyEvent.KEYCODE_INFO,
        )
        keys.chunked(3).forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { (label, code) ->
                val b = Button(this, null, 0, R.style.Key).apply {
                    text = label
                    layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    }
                    setOnClickListener { send(code, it) }
                }
                line.addView(b)
            }
            pad.addView(line)
        }
    }

    private fun tap(id: Int, code: Int) {
        findViewById<View>(id).setOnClickListener { send(code, it) }
    }

    /** Sends once on press, then repeats while held (for arrows, volume, channel). */
    @SuppressLint("ClickableViewAccessibility")
    private fun hold(id: Int, code: Int) {
        val v = findViewById<View>(id)
        val repeater = object : Runnable {
            override fun run() {
                send(code, v)
                main.postDelayed(this, 130)
            }
        }
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    send(code, view)
                    main.postDelayed(repeater, 450)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    main.removeCallbacks(repeater)
                }
            }
            true
        }
    }

    private fun app(id: Int, link: String) {
        findViewById<View>(id).setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            val c = conn
            if (c == null || !c.ready) notConnected() else c.launchApp(link)
        }
    }

    private fun send(code: Int, v: View?) {
        v?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val c = conn
        if (c == null || !c.ready) {
            notConnected(); return
        }
        c.sendKey(code)
    }

    private fun notConnected() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToast > 2500) {
            lastToast = now
            Toast.makeText(this, "Not connected to the TV", Toast.LENGTH_SHORT).show()
        }
    }

    /** The phone's own volume buttons control the TV while connected. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val c = conn
        if (c != null && c.ready &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            c.sendKey(keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val c = conn
        if (c != null && c.ready &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) return true
        return super.onKeyUp(keyCode, event)
    }

    // ---------- connection ----------

    private fun connect(h: String) {
        disconnect()
        host = h
        prefs.edit().putString(KEY_HOST, h).apply()
        setStatus("Connecting to $h…", COLOR_WAIT)
        val gen = connectGen
        io.execute {
            try {
                val ctx = certs.sslContext
                main.post {
                    if (gen == connectGen && started) {
                        val c = RemoteConnection(h, ctx, this)
                        conn = c
                        c.start()
                    }
                }
            } catch (t: Throwable) {
                main.post { setStatus("Error: ${describe(t)}", COLOR_BAD) }
            }
        }
    }

    private fun disconnect() {
        connectGen++
        conn?.close()
        conn = null
    }

    override fun onReady(c: RemoteConnection) {
        main.post {
            if (c !== conn) return@post
            pairedOnceFor = null
            setStatus("● Connected to $host", COLOR_OK)
        }
    }

    override fun onDisconnected(c: RemoteConnection, error: Throwable?, wasReady: Boolean) {
        main.post {
            if (c !== conn) return@post
            conn = null
            val h = host ?: return@post
            val unreachable = error is ConnectException || error is NoRouteToHostException ||
                error is SocketTimeoutException || error is UnknownHostException
            when {
                wasReady -> {
                    setStatus("Connection lost, reconnecting…", COLOR_WAIT)
                    val gen = connectGen
                    main.postDelayed({ if (gen == connectGen && started && conn == null) connect(h) }, 2000)
                }
                unreachable -> setStatus(
                    "Can't reach $h. Is the TV on and on the same Wi-Fi? Tap to retry.", COLOR_BAD
                )
                pairedOnceFor != h -> startPairing(h)
                else -> setStatus("TV refused the connection (${describe(error)}). Tap to retry.", COLOR_BAD)
            }
        }
    }

    override fun onPower(c: RemoteConnection, on: Boolean) {
        main.post {
            if (c === conn && c.ready) {
                setStatus(if (on) "● Connected to $host" else "● Connected (TV in standby)", COLOR_OK)
            }
        }
    }

    override fun onVolume(c: RemoteConnection, level: Int, max: Int, muted: Boolean) {
        main.post {
            if (c !== conn) return@post
            volumeLabel.text = if (muted) "Muted" else if (max > 0) "$level / $max" else ""
        }
    }

    // ---------- pairing ----------

    private fun startPairing(h: String) {
        disconnect()
        pairedOnceFor = h
        setStatus("Pairing… a code will appear on your TV", COLOR_WAIT)
        io.execute {
            val session = PairingSession(h, certs.sslContext, certs.certificate, "TCL Remote")
            try {
                session.start()
                main.post { askForCode(h, session, false) }
            } catch (t: Throwable) {
                session.close()
                main.post { setStatus("Pairing failed: ${describe(t)}. Tap to retry.", COLOR_BAD); pairedOnceFor = null }
            }
        }
    }

    private fun askForCode(h: String, session: PairingSession, retry: Boolean) {
        if (isFinishing) {
            io.execute { session.close() }; return
        }
        val input = EditText(this).apply {
            hint = "e.g. 3F9A1C"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(6))
            textSize = 26f
            gravity = Gravity.CENTER
            letterSpacing = 0.3f
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (retry) "That code didn't match. Try again" else "Enter the code shown on your TV")
            .setView(box)
            .setCancelable(false)
            .setPositiveButton("Pair") { _, _ -> submitCode(h, session, input.text.toString()) }
            .setNegativeButton("Cancel") { _, _ ->
                io.execute { session.close() }
                pairedOnceFor = null
                setStatus("Pairing cancelled. Tap to retry.", COLOR_BAD)
            }
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun submitCode(h: String, session: PairingSession, code: String) {
        setStatus("Checking code…", COLOR_WAIT)
        io.execute {
            try {
                session.finish(code)
                session.close()
                main.post {
                    Toast.makeText(this, "Paired with your TV", Toast.LENGTH_SHORT).show()
                    connect(h)
                }
            } catch (e: PairingSession.WrongCodeException) {
                main.post { askForCode(h, session, true) }
            } catch (t: Throwable) {
                session.close()
                main.post { setStatus("Pairing failed: ${describe(t)}. Tap to retry.", COLOR_BAD); pairedOnceFor = null }
            }
        }
    }

    // ---------- TV picker & menu ----------

    private fun chooseTv() {
        if (chooser?.isShowing == true) return
        val devices = mutableListOf<TvDevice>()
        val adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val hint = TextView(this).apply {
            text = "Searching your Wi-Fi for TVs… (phone and TV must be on the same network)"
            setPadding(0, 0, 0, dp(8))
        }
        val list = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(170))
        }
        val ip = EditText(this).apply {
            setHint("Or type the TV's IP address")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(host ?: "")
        }
        layout.addView(hint)
        layout.addView(list)
        layout.addView(ip)

        val discovery = TvDiscovery(this) { d ->
            if (devices.none { it.host == d.host }) {
                devices += d
                adapter.add("${d.name}\n${d.host}")
                hint.text = "Tap your TV:"
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Choose your TV")
            .setView(layout)
            .setPositiveButton("Connect", null)
            .setNegativeButton("Close", null)
            .create()
        list.setOnItemClickListener { _, _, pos, _ ->
            dialog.dismiss()
            pairedOnceFor = null
            connect(devices[pos].host)
        }
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val t = ip.text.toString().trim()
                if (t.isEmpty()) {
                    Toast.makeText(this, "Pick a TV or type its IP address", Toast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    pairedOnceFor = null
                    connect(t)
                }
            }
        }
        dialog.setOnDismissListener {
            discovery.stop()
            chooser = null
        }
        chooser = dialog
        dialog.show()
        discovery.start()
    }

    private fun showMenu() {
        val items = arrayOf("Choose TV", "Pair again", "Disconnect")
        AlertDialog.Builder(this).setItems(items) { _, which ->
            when (which) {
                0 -> chooseTv()
                1 -> host?.let { startPairing(it) } ?: chooseTv()
                2 -> {
                    disconnect()
                    setStatus("Disconnected. Tap to reconnect.", COLOR_BAD)
                }
            }
        }.show()
    }

    // ---------- helpers ----------

    private fun setStatus(text: String, color: Int) {
        status.text = text
        status.setTextColor(color)
    }

    private fun describe(t: Throwable?): String =
        t?.message?.takeIf { it.isNotBlank() } ?: t?.javaClass?.simpleName ?: "unknown error"

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_HOST = "host"
        private const val COLOR_OK = 0xFF6FCF7F.toInt()
        private const val COLOR_WAIT = 0xFFE0B84C.toInt()
        private const val COLOR_BAD = 0xFFE57373.toInt()
    }
}
