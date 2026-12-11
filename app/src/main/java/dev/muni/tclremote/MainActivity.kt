package dev.muni.tclremote

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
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
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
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
    private lateinit var root: ScrollView
    private lateinit var tvName: TextView
    private lateinit var status: TextView
    private lateinit var statusDot: View
    private lateinit var volumeLabel: TextView
    private lateinit var dpad: View
    private lateinit var touchpad: TouchpadView
    private lateinit var modeDpad: View
    private lateinit var modeTouchpad: View

    private var conn: RemoteConnection? = null
    private var host: String? = null
    private var connectGen = 0
    private var started = false
    private var pairedOnceFor: String? = null
    private var chooser: AlertDialog? = null
    private var lastToast = 0L

    private var haptics = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("remote", Context.MODE_PRIVATE)
        root = findViewById(R.id.root)
        tvName = findViewById(R.id.tv_name)
        status = findViewById(R.id.status)
        statusDot = findViewById(R.id.status_dot)
        volumeLabel = findViewById(R.id.volume_label)
        dpad = findViewById(R.id.dpad)
        touchpad = findViewById(R.id.touchpad)
        modeDpad = findViewById(R.id.mode_dpad)
        modeTouchpad = findViewById(R.id.mode_touchpad)

        host = prefs.getString(KEY_HOST, null)
        haptics = prefs.getBoolean(KEY_HAPTICS, true)
        applyKeepScreenOn(prefs.getBoolean(KEY_SCREEN_ON, false))
        showTvName()
        handleInsets()

        bindButtons()
        setupNavigationMode()
        findViewById<View>(R.id.status_bar).setOnClickListener {
            val h = host
            if (h != null && conn?.ready != true) connect(h) else chooseTv()
        }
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

    /** Draw behind the system bars (required from Android 15) and pad the content instead. */
    private fun handleInsets() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        window.setDecorFitsSystemWindows(false)
        val textBox = findViewById<View>(R.id.text_input)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val types = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                WindowInsets.Type.ime()
            val i = insets.getInsets(types)
            v.setPadding(i.left, i.top, i.right, i.bottom)
            if (insets.isVisible(WindowInsets.Type.ime()) && textBox.hasFocus()) {
                v.post { root.smoothScrollTo(0, root.getChildAt(0).height) }
            }
            WindowInsets.CONSUMED
        }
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
            buzz(it)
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
            buzz(it)
            val show = pad.visibility != View.VISIBLE
            pad.visibility = if (show) View.VISIBLE else View.GONE
            it.isSelected = show
        }
    }

    private fun setupNavigationMode() {
        touchpad.onMove = { code -> send(code, touchpad) }
        touchpad.onTap = { send(KeyEvent.KEYCODE_DPAD_CENTER, touchpad) }
        modeDpad.setOnClickListener { setNavigationMode(false) }
        modeTouchpad.setOnClickListener { setNavigationMode(true) }
        setNavigationMode(prefs.getBoolean(KEY_TOUCHPAD, false))
    }

    private fun setNavigationMode(useTouchpad: Boolean) {
        prefs.edit().putBoolean(KEY_TOUCHPAD, useTouchpad).apply()
        dpad.visibility = if (useTouchpad) View.GONE else View.VISIBLE
        touchpad.visibility = if (useTouchpad) View.VISIBLE else View.GONE
        modeDpad.isSelected = !useTouchpad
        modeTouchpad.isSelected = useTouchpad
    }

    private fun buildNumpad() {
        val pad = findViewById<LinearLayout>(R.id.numpad)
        val digits = listOf(
            "1" to KeyEvent.KEYCODE_1, "2" to KeyEvent.KEYCODE_2, "3" to KeyEvent.KEYCODE_3,
            "4" to KeyEvent.KEYCODE_4, "5" to KeyEvent.KEYCODE_5, "6" to KeyEvent.KEYCODE_6,
            "7" to KeyEvent.KEYCODE_7, "8" to KeyEvent.KEYCODE_8, "9" to KeyEvent.KEYCODE_9,
            getString(R.string.guide) to KeyEvent.KEYCODE_GUIDE,
            "0" to KeyEvent.KEYCODE_0,
            getString(R.string.info) to KeyEvent.KEYCODE_INFO,
        )
        digits.chunked(3).forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { (label, code) ->
                val accent = code == KeyEvent.KEYCODE_GUIDE || code == KeyEvent.KEYCODE_INFO
                line.addView(keyButton(label, code, 54,
                    if (accent) R.color.sky_bg else R.color.slate_bg,
                    if (accent) R.color.sky_fg else R.color.slate_fg,
                    if (accent) 15f else 20f))
            }
            pad.addView(line)
        }
        // The four colour keys found on real TV remotes (used by TV guides and some apps).
        val colours = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            Triple(R.string.red, KeyEvent.KEYCODE_PROG_RED, R.color.red),
            Triple(R.string.green, KeyEvent.KEYCODE_PROG_GREEN, R.color.green),
            Triple(R.string.yellow, KeyEvent.KEYCODE_PROG_YELLOW, R.color.yellow),
            Triple(R.string.blue, KeyEvent.KEYCODE_PROG_BLUE, R.color.blue),
        ).forEach { (name, code, colour) ->
            colours.addView(keyButton("", code, 40, colour, R.color.text, 12f).apply {
                contentDescription = getString(name)
            })
        }
        pad.addView(colours)
    }

    private fun keyButton(label: String, code: Int, heightDp: Int, bg: Int, fg: Int, sizeSp: Float): Button =
        Button(this, null, 0, R.style.Tile_Key).apply {
            text = label
            textSize = sizeSp
            backgroundTintList = ColorStateList.valueOf(getColor(bg))
            setTextColor(getColor(fg))
            layoutParams = LinearLayout.LayoutParams(0, dp(heightDp), 1f).apply {
                setMargins(dp(5), dp(5), dp(5), dp(5))
            }
            setOnClickListener { send(code, it) }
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
        // Touches are handled above; this is what TalkBack and Switch Access trigger.
        v.setOnClickListener { send(code, it) }
    }

    private fun app(id: Int, link: String) {
        findViewById<View>(id).setOnClickListener {
            buzz(it)
            val c = conn
            if (c == null || !c.ready) notConnected() else c.launchApp(link)
        }
    }

    private fun send(code: Int, v: View?) {
        buzz(v)
        val c = conn
        if (c == null || !c.ready) {
            notConnected(); return
        }
        c.sendKey(code)
    }

    private fun buzz(v: View?) {
        if (haptics) v?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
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
        if (h != host) prefs.edit().remove(KEY_NAME).apply()
        host = h
        prefs.edit().putString(KEY_HOST, h).apply()
        showTvName()
        setStatus("Connecting…", Tone.WAIT)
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
                main.post { setStatus("Error: ${describe(t)}", Tone.BAD) }
            }
        }
    }

    private fun disconnect() {
        connectGen++
        conn?.close()
        conn = null
        volumeLabel.text = ""
    }

    override fun onReady(c: RemoteConnection) {
        main.post {
            if (c !== conn) return@post
            pairedOnceFor = null
            setStatus("Connected", Tone.OK)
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
                    setStatus("Connection lost, reconnecting…", Tone.WAIT)
                    val gen = connectGen
                    main.postDelayed({ if (gen == connectGen && started && conn == null) connect(h) }, 2000)
                }
                unreachable -> setStatus(
                    "Can't reach the TV. Is it on and on the same Wi-Fi? Tap to retry.", Tone.BAD
                )
                pairedOnceFor != h -> startPairing(h)
                else -> setStatus("TV refused the connection (${describe(error)}). Tap to retry.", Tone.BAD)
            }
        }
    }

    override fun onPower(c: RemoteConnection, on: Boolean) {
        main.post {
            if (c === conn && c.ready) {
                setStatus(if (on) "Connected" else "Connected · TV in standby", Tone.OK)
            }
        }
    }

    override fun onVolume(c: RemoteConnection, level: Int, max: Int, muted: Boolean) {
        main.post {
            if (c !== conn) return@post
            volumeLabel.text = if (muted) "Muted" else if (max > 0) "Volume $level" else ""
        }
    }

    // ---------- pairing ----------

    private fun startPairing(h: String) {
        disconnect()
        pairedOnceFor = h
        setStatus("Pairing… a code will appear on your TV", Tone.WAIT)
        val name = getString(R.string.pairing_client_name)
        io.execute {
            certs.forgetTv(h)
            val session = PairingSession(h, certs.sslContext, certs.certificate, name)
            try {
                session.start()
                main.post { askForCode(h, session, false) }
            } catch (t: Throwable) {
                session.close()
                main.post { setStatus("Pairing failed: ${describe(t)}. Tap to retry.", Tone.BAD); pairedOnceFor = null }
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
            textSize = 28f
            gravity = Gravity.CENTER
            letterSpacing = 0.3f
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.muted))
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
                setStatus("Pairing cancelled. Tap to retry.", Tone.BAD)
            }
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun submitCode(h: String, session: PairingSession, code: String) {
        setStatus("Checking code…", Tone.WAIT)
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
                main.post { setStatus("Pairing failed: ${describe(t)}. Tap to retry.", Tone.BAD); pairedOnceFor = null }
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
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        val hint = TextView(this).apply {
            text = "Searching your Wi-Fi for TVs…\nYour phone and TV must be on the same network."
            setTextColor(getColor(R.color.muted))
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
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.muted))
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
            val d = devices[pos]
            connect(d.host)
            prefs.edit().putString(KEY_NAME, d.name).apply()
            showTvName()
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
        val screenOn = prefs.getBoolean(KEY_SCREEN_ON, false)
        val items = arrayOf(
            "Choose TV",
            "Pair again",
            "Disconnect",
            "Vibrate on press: " + if (haptics) "On" else "Off",
            "Keep screen on: " + if (screenOn) "On" else "Off",
            "Privacy policy",
            "About",
        )
        AlertDialog.Builder(this).setItems(items) { _, which ->
            when (which) {
                0 -> chooseTv()
                1 -> host?.let { startPairing(it) } ?: chooseTv()
                2 -> {
                    disconnect()
                    setStatus("Disconnected. Tap to reconnect.", Tone.BAD)
                }
                3 -> {
                    haptics = !haptics
                    prefs.edit().putBoolean(KEY_HAPTICS, haptics).apply()
                }
                4 -> {
                    prefs.edit().putBoolean(KEY_SCREEN_ON, !screenOn).apply()
                    applyKeepScreenOn(!screenOn)
                }
                5 -> openLink(getString(R.string.privacy_policy_url))
                6 -> showAbout()
            }
        }.show()
    }

    private fun showAbout() {
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.app_name))
            .setMessage(
                "Version ${version ?: "?"}\n\n" +
                    "A Wi-Fi remote for TCL TVs running Google TV or Android TV. " +
                    "Your phone talks directly to your TV on your home network; " +
                    "nothing is sent anywhere else.\n\n" +
                    getString(R.string.disclaimer) + "\n\n" +
                    "Google TV and Android TV are trademarks of Google LLC. TCL is a trademark of " +
                    "TCL Corporation. App names are trademarks of their owners."
            )
            .setPositiveButton("OK", null)
            .setNeutralButton("Privacy policy") { _, _ -> openLink(getString(R.string.privacy_policy_url)) }
            .show()
    }

    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show()
        }
    }

    private fun applyKeepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ---------- helpers ----------

    private enum class Tone(val color: Int) {
        OK(R.color.status_ok), WAIT(R.color.status_wait), BAD(R.color.status_bad)
    }

    private fun setStatus(text: String, tone: Tone) {
        status.text = text
        val c = getColor(tone.color)
        status.setTextColor(if (tone == Tone.WAIT) getColor(R.color.muted) else c)
        statusDot.backgroundTintList = ColorStateList.valueOf(c)
    }

    private fun showTvName() {
        val h = host
        tvName.text = when {
            h == null -> getString(R.string.no_tv)
            else -> prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() } ?: "TV at $h"
        }
    }

    private fun describe(t: Throwable?): String {
        var e = t
        while (e != null) {
            if (e is CertManager.TvCertificateChangedException) return "the TV's identity changed, pair again"
            e = e.cause
        }
        return t?.message?.takeIf { it.isNotBlank() } ?: t?.javaClass?.simpleName ?: "unknown error"
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_HOST = "host"
        private const val KEY_NAME = "name"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_SCREEN_ON = "screen_on"
        private const val KEY_TOUCHPAD = "touchpad"
    }
}
