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
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity(), TvClientListener {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val certs by lazy { CertManager(applicationContext) }
    private val feedback = TactileFeedback()
    private lateinit var store: TvProfileStore
    private lateinit var prefs: SharedPreferences

    // Root & chassis views
    private lateinit var root: FrameLayout
    private lateinit var remoteBody: LinearLayout
    private lateinit var irLed: View
    private lateinit var statusBar: View
    private lateinit var tvName: TextView
    private lateinit var protocolBadge: TextView
    private lateinit var status: TextView
    private lateinit var statusDot: View
    private lateinit var volumeLabel: TextView

    // Center swappable bay (D-Pad <-> Net 0–9 Keypad, zero scrolling)
    private lateinit var dpadRing: View
    private lateinit var deckNumpad: LinearLayout
    private lateinit var btnNumpadToggle: Button

    private val numpadDigitIds = intArrayOf(
        R.id.num_1, R.id.num_2, R.id.num_3,
        R.id.num_4, R.id.num_5, R.id.num_6,
        R.id.num_7, R.id.num_8, R.id.num_9,
        R.id.num_0
    )
    private val numpadActionIds = intArrayOf(R.id.num_del, R.id.num_ok)
    private val numpadDividerIds = intArrayOf(
        R.id.div_h1, R.id.div_h2, R.id.div_h3,
        R.id.div_v1, R.id.div_v2, R.id.div_v3, R.id.div_v4,
        R.id.div_v5, R.id.div_v6, R.id.div_v7, R.id.div_v8
    )

    private var currentSkin: RemoteSkin = RemoteSkin.CLASSIC_MATTE
    private var showingNumpad = false
    private var activeProfile: TvProfile? = null
    private var client: TvClient? = null
    private var connectGen = 0
    private var reconnectAttempts = 0
    private var started = false
    private var pairedOnceFor: String? = null
    private var chooser: AlertDialog? = null
    private var lastToast = 0L

    private val ledDimRunnable = Runnable {
        irLed.background = TactileDrawables.ledDot(currentSkin.ledIdle)
        irLed.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences("remote", Context.MODE_PRIVATE)
        store = TvProfileStore(this)
        migrateLegacyHostIfNeeded()

        root = findViewById(R.id.root)
        remoteBody = findViewById(R.id.remote_body)
        irLed = findViewById(R.id.ir_led)
        statusBar = findViewById(R.id.status_bar)
        tvName = findViewById(R.id.tv_name)
        protocolBadge = findViewById(R.id.protocol_badge)
        status = findViewById(R.id.status)
        statusDot = findViewById(R.id.status_dot)
        volumeLabel = findViewById(R.id.volume_label)

        dpadRing = findViewById(R.id.dpad_ring)
        deckNumpad = findViewById(R.id.deck_numpad)
        btnNumpadToggle = findViewById(R.id.btn_numpad_toggle)

        feedback.hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true)
        feedback.soundEnabled = prefs.getBoolean(KEY_SOUND, true)
        applyKeepScreenOn(prefs.getBoolean(KEY_SCREEN_ON, false))
        currentSkin = RemoteSkin.fromName(prefs.getString(KEY_SKIN, RemoteSkin.CLASSIC_MATTE.name))

        handleInsets()
        bindButtons()
        setNumpadMode(false)
        applySkin(currentSkin)

        activeProfile = store.activeProfile()
        showTvHeader()

        statusBar.setOnClickListener {
            feedback.trigger(it)
            val p = activeProfile
            if (p != null && client?.ready != true && p.protocol != TvProtocol.IR_BLASTER) {
                connect(p)
            } else {
                chooseTv()
            }
        }
        findViewById<View>(R.id.btn_more).setOnClickListener {
            feedback.trigger(it)
            showMenu()
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        val p = activeProfile
        if (p == null) {
            chooseTv()
        } else if (client == null || client?.ready != true) {
            connect(p)
        }
    }

    override fun onStop() {
        super.onStop()
        started = false
        disconnect()
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        feedback.release()
        io.shutdownNow()
    }

    private fun migrateLegacyHostIfNeeded() {
        if (store.loadAll().isNotEmpty()) return
        val oldHost = prefs.getString(KEY_HOST, null)?.takeIf { it.isNotBlank() } ?: return
        val oldName = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() } ?: "TV at $oldHost"
        store.upsert(
            TvProfile(
                id = UUID.randomUUID().toString(),
                name = oldName,
                host = oldHost,
                protocol = TvProtocol.ANDROID_TV,
                brand = "TCL",
                model = "Google TV / Android TV"
            )
        )
    }

    @Suppress("DEPRECATION")
    private fun handleInsets() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        window.setDecorFitsSystemWindows(false)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val types = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            val i = insets.getInsets(types)
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsets.CONSUMED
        }
    }

    // ---------- physical skinning ----------

    private fun applySkin(skin: RemoteSkin) {
        currentSkin = skin
        prefs.edit().putString(KEY_SKIN, skin.name).apply()

        root.setBackgroundColor(skin.screenBg)
        remoteBody.background = TactileDrawables.remoteChassis(this, skin)
        irLed.background = TactileDrawables.ledDot(skin.ledIdle)

        // Top bezel status pill & menu button
        statusBar.background = TactileDrawables.recessedWell(this, skin, cornerDp = 14f)
        tvName.setTextColor(skin.keyText)
        protocolBadge.background = TactileDrawables.recessedWell(this, skin, cornerDp = 6f)
        protocolBadge.setTextColor(skin.keyMutedText)

        findViewById<ImageButton>(R.id.btn_more).apply {
            background = TactileDrawables.standardKey(this@MainActivity, skin, cornerDp = 14f)
            imageTintList = ColorStateList.valueOf(skin.keyText)
        }

        // Power button (classic tactile red)
        findViewById<Button>(R.id.btn_power).apply {
            background = TactileDrawables.powerKey(this@MainActivity, skin)
            setTextColor(0xFFFFFFFF.toInt())
            compoundDrawableTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        }

        // Clearly labeled essential buttons
        listOf(
            R.id.btn_keyboard, R.id.btn_settings,
            R.id.btn_numpad_toggle, R.id.btn_back, R.id.btn_menu
        ).forEach { id ->
            findViewById<Button>(id).apply {
                background = TactileDrawables.standardKey(this@MainActivity, skin, cornerDp = 16f)
                setTextColor(skin.keyText)
                compoundDrawableTintList = ColorStateList.valueOf(skin.keyText)
            }
        }
        findViewById<Button>(R.id.btn_home).apply {
            background = TactileDrawables.standardKey(this@MainActivity, skin, cornerDp = 16f)
            setTextColor(skin.homeAccent)
            compoundDrawableTintList = ColorStateList.valueOf(skin.homeAccent)
        }
        findViewById<Button>(R.id.btn_mute).apply {
            background = TactileDrawables.standardKey(this@MainActivity, skin, cornerDp = 16f)
            setTextColor(skin.muteAccent)
            compoundDrawableTintList = ColorStateList.valueOf(skin.muteAccent)
        }

        // Giant circular D-pad & convex OK dome
        dpadRing.background = TactileDrawables.dpadRing(this, skin)
        listOf(R.id.btn_up, R.id.btn_down, R.id.btn_left, R.id.btn_right).forEach { id ->
            findViewById<ImageButton>(id).imageTintList = ColorStateList.valueOf(skin.keyText)
        }
        findViewById<Button>(R.id.btn_ok).apply {
            background = TactileDrawables.okDome(this@MainActivity, skin)
            setTextColor(skin.okText)
        }

        // Volume & Channel seesaw rockers
        findViewById<View>(R.id.vol_rocker).background = TactileDrawables.rockerBar(this, skin)
        findViewById<View>(R.id.ch_rocker).background = TactileDrawables.rockerBar(this, skin)
        listOf(R.id.btn_vol_up, R.id.btn_vol_down, R.id.btn_ch_up, R.id.btn_ch_down).forEach { id ->
            findViewById<ImageButton>(id).apply {
                background = TactileDrawables.rockerEndRipple(this@MainActivity, skin)
                imageTintList = ColorStateList.valueOf(skin.keyText)
            }
        }
        findViewById<TextView>(R.id.label_vol).setTextColor(skin.keyMutedText)
        findViewById<TextView>(R.id.label_ch).setTextColor(skin.keyMutedText)
        volumeLabel.setTextColor(skin.bodyMuted)

        // Sleek net/grid 0–9 keypad
        deckNumpad.background = TactileDrawables.recessedWell(this, skin, cornerDp = 22f)
        numpadDividerIds.forEach { id ->
            findViewById<View>(id).setBackgroundColor(skin.wellBorder)
        }
        numpadDigitIds.forEach { id ->
            findViewById<Button>(id).apply {
                background = TactileDrawables.netCellRipple(this@MainActivity, skin)
                setTextColor(skin.keyText)
            }
        }
        numpadActionIds.forEach { id ->
            findViewById<Button>(id).apply {
                background = TactileDrawables.netCellRipple(this@MainActivity, skin)
                setTextColor(if (id == R.id.num_ok) skin.ledActive else skin.keyMutedText)
            }
        }
    }

    private fun flashLed() {
        main.removeCallbacks(ledDimRunnable)
        irLed.background = TactileDrawables.ledDot(currentSkin.ledActive)
        irLed.animate().scaleX(1.35f).scaleY(1.35f).setDuration(45).start()
        main.postDelayed(ledDimRunnable, 130)
    }

    // ---------- buttons & in-place 123 toggle ----------

    private fun bindButtons() {
        tap(R.id.btn_power, RemoteKey.POWER, heavy = true)
        findViewById<View>(R.id.btn_keyboard).setOnClickListener {
            feedback.trigger(it)
            showKeyboardDialog()
        }
        tap(R.id.btn_settings, RemoteKey.SETTINGS)
        btnNumpadToggle.setOnClickListener {
            feedback.trigger(it)
            setNumpadMode(!showingNumpad)
        }

        hold(R.id.btn_up, RemoteKey.UP)
        hold(R.id.btn_down, RemoteKey.DOWN)
        hold(R.id.btn_left, RemoteKey.LEFT)
        hold(R.id.btn_right, RemoteKey.RIGHT)
        tap(R.id.btn_ok, RemoteKey.OK, heavy = true)

        tap(R.id.btn_back, RemoteKey.BACK)
        tap(R.id.btn_home, RemoteKey.HOME)
        tap(R.id.btn_menu, RemoteKey.MENU)

        hold(R.id.btn_vol_up, RemoteKey.VOL_UP)
        hold(R.id.btn_vol_down, RemoteKey.VOL_DOWN)
        tap(R.id.btn_mute, RemoteKey.MUTE)
        hold(R.id.btn_ch_up, RemoteKey.CH_UP)
        hold(R.id.btn_ch_down, RemoteKey.CH_DOWN)

        tap(R.id.num_0, RemoteKey.NUM_0)
        tap(R.id.num_1, RemoteKey.NUM_1)
        tap(R.id.num_2, RemoteKey.NUM_2)
        tap(R.id.num_3, RemoteKey.NUM_3)
        tap(R.id.num_4, RemoteKey.NUM_4)
        tap(R.id.num_5, RemoteKey.NUM_5)
        tap(R.id.num_6, RemoteKey.NUM_6)
        tap(R.id.num_7, RemoteKey.NUM_7)
        tap(R.id.num_8, RemoteKey.NUM_8)
        tap(R.id.num_9, RemoteKey.NUM_9)
        tap(R.id.num_del, RemoteKey.DEL)
        tap(R.id.num_ok, RemoteKey.OK, heavy = true)
    }

    private fun setNumpadMode(showNumbers: Boolean) {
        showingNumpad = showNumbers
        dpadRing.visibility = if (showNumbers) View.GONE else View.VISIBLE
        deckNumpad.visibility = if (showNumbers) View.VISIBLE else View.GONE
        btnNumpadToggle.text = getString(if (showNumbers) R.string.arrows else R.string.numbers)
    }

    private fun tap(id: Int, key: RemoteKey, heavy: Boolean = false) {
        findViewById<View>(id).setOnClickListener { send(key, it, heavy) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun hold(id: Int, key: RemoteKey) {
        val v = findViewById<View>(id)
        val repeater = object : Runnable {
            override fun run() {
                send(key, v)
                main.postDelayed(this, 130)
            }
        }
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    send(key, view)
                    main.postDelayed(repeater, 420)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    main.removeCallbacks(repeater)
                }
            }
            true
        }
        v.setOnClickListener { send(key, it) }
    }

    private fun send(key: RemoteKey, v: View?, heavy: Boolean = false) {
        feedback.trigger(v, heavy)
        flashLed()
        val c = client
        if (c == null || !c.ready) {
            notConnected()
            return
        }
        c.sendKey(key)
    }

    private fun notConnected() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToast > 2500) {
            lastToast = now
            val msg = if (activeProfile?.protocol == TvProtocol.IR_BLASTER) {
                "No IR blaster on this phone"
            } else {
                "Not connected · Tap top bar to reconnect"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    /** Phone's physical volume buttons control TV volume while connected. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val c = client
        if (c != null && c.ready) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> { flashLed(); c.sendKey(RemoteKey.VOL_UP); return true }
                KeyEvent.KEYCODE_VOLUME_DOWN -> { flashLed(); c.sendKey(RemoteKey.VOL_DOWN); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val c = client
        if (c != null && c.ready &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) return true
        return super.onKeyUp(keyCode, event)
    }

    // ---------- sleek tactile "Type on TV" popup ----------

    private fun showKeyboardDialog() {
        val skin = currentSkin
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
        }
        val hint = TextView(this).apply {
            text = if (activeProfile?.protocol == TvProtocol.IR_BLASTER) {
                "Typing requires a Wi-Fi TV connection (not supported over IR)."
            } else {
                "Tap Search to open the TV search bar, then type or use your keyboard's mic."
            }
            setTextColor(getColor(R.color.muted))
            textSize = 12f
            setPadding(dp(2), 0, dp(2), dp(12))
        }

        // Row 1: Recessed rounded text box + sculpted Send button inline
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val input = EditText(this).apply {
            this.hint = getString(R.string.text_to_send)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEND
            isSingleLine = true
            textSize = 15f
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.muted))
            background = TactileDrawables.recessedWell(this@MainActivity, skin, cornerDp = 14f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginEnd = dp(8)
            }
        }
        val sendBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_send)
            contentDescription = getString(R.string.send)
            scaleType = android.widget.ImageView.ScaleType.CENTER
            background = TactileDrawables.sculptedKey(
                this@MainActivity,
                skin.okTop,
                skin.okBottom,
                skin.okRing,
                skin.keyShadow,
                skin.rippleColor,
                cornerDp = 14f
            )
            imageTintList = ColorStateList.valueOf(skin.okText)
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(48))
        }
        inputRow.addView(input)
        inputRow.addView(sendBtn)

        // Row 2: Perfectly aligned 3-button tactile quick action bar (fixed height, never wraps)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        fun quickKey(label: String, key: RemoteKey, marginEndDp: Int): Button = Button(this).apply {
            text = label
            isAllCaps = false
            maxLines = 1
            textSize = 13f
            minWidth = 0
            minHeight = 0
            setPadding(dp(4), 0, dp(4), 0)
            gravity = Gravity.CENTER
            setTextColor(skin.keyText)
            background = TactileDrawables.standardKey(this@MainActivity, skin, cornerDp = 12f)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginEnd = dp(marginEndDp)
            }
            setOnClickListener { send(key, it) }
        }
        actions.addView(quickKey(getString(R.string.search), RemoteKey.SEARCH, 6))
        actions.addView(quickKey("Delete", RemoteKey.DEL, 6))
        actions.addView(quickKey(getString(R.string.enter), RemoteKey.ENTER, 0))

        box.addView(hint)
        box.addView(inputRow)
        box.addView(actions)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.keyboard)
            .setView(box)
            .setNegativeButton("Done", null)
            .create()

        val sendAction = {
            val t = input.text.toString()
            if (t.isNotEmpty()) {
                feedback.trigger(sendBtn)
                flashLed()
                val c = client
                if (c == null || !c.ready) notConnected() else {
                    c.sendText(t)
                    input.setText("")
                }
            }
        }
        sendBtn.setOnClickListener { sendAction() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) { sendAction(); true } else false
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    // ---------- universal connection manager ----------

    private fun connect(profile: TvProfile) {
        disconnect()
        activeProfile = profile
        store.upsert(profile)
        showTvHeader()

        if (profile.protocol == TvProtocol.DEMO) {
            val c = DemoClient(this)
            client = c
            c.start()
            return
        }
        if (profile.protocol == TvProtocol.IR_BLASTER) {
            val c = IrBlasterClient(this, profile.irProfileId, this)
            client = c
            c.start()
            return
        }
        if (profile.protocol == TvProtocol.ROKU) {
            setStatus("Connecting…", Tone.WAIT)
            val c = RokuClient(profile.host, this)
            client = c
            c.start()
            return
        }

        setStatus("Connecting…", Tone.WAIT)
        val gen = connectGen
        io.execute {
            try {
                val ctx = certs.sslContext
                main.post {
                    if (gen == connectGen && started) {
                        val c: TvClient = when (profile.protocol) {
                            TvProtocol.ANDROID_TV -> RemoteConnection(profile.host, ctx, this)
                            TvProtocol.SAMSUNG_TIZEN -> SamsungTizenClient(this, profile.host, ctx, this)
                            TvProtocol.LG_WEBOS -> LgWebOsClient(this, profile.host, ctx, this)
                            else -> DemoClient(this)
                        }
                        client = c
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
        client?.close()
        client = null
        volumeLabel.text = ""
    }

    override fun onReady(client: TvClient) {
        main.post {
            if (client !== this.client) return@post
            pairedOnceFor = null
            reconnectAttempts = 0
            val msg = when (client.protocol) {
                TvProtocol.DEMO -> "Demo mode · Ready"
                TvProtocol.IR_BLASTER -> "IR ready · Point at TV"
                else -> "Connected"
            }
            setStatus(msg, Tone.OK)
        }
    }

    override fun onStatus(client: TvClient, message: String) {
        main.post {
            if (client !== this.client) return@post
            setStatus(message, if (client.ready) Tone.OK else Tone.WAIT)
        }
    }

    override fun onDisconnected(client: TvClient, error: Throwable?, wasReady: Boolean) {
        main.post {
            if (client !== this.client) return@post
            this.client = null
            val p = activeProfile ?: return@post
            val unreachable = error is ConnectException || error is NoRouteToHostException ||
                error is SocketTimeoutException || error is UnknownHostException
            when {
                wasReady -> {
                    setStatus("Reconnecting…", Tone.WAIT)
                    reconnectAttempts++
                    val delayMs = when {
                        reconnectAttempts <= 1 -> 800L
                        reconnectAttempts == 2 -> 2000L
                        else -> 4000L
                    }
                    val gen = connectGen
                    main.postDelayed({ if (gen == connectGen && started && this.client == null) connect(p) }, delayMs)
                }
                unreachable -> setStatus("Can't reach TV · Tap to retry", Tone.BAD)
                p.protocol == TvProtocol.ANDROID_TV && pairedOnceFor != p.host -> startPairing(p.host)
                else -> setStatus("TV refused connection · Tap to retry", Tone.BAD)
            }
        }
    }

    override fun onPower(client: TvClient, on: Boolean) {
        main.post {
            if (client === this.client && client.ready) {
                setStatus(if (on) "Connected" else "Connected · Standby", Tone.OK)
            }
        }
    }

    override fun onVolume(client: TvClient, level: Int, max: Int, muted: Boolean) {
        main.post {
            if (client !== this.client) return@post
            volumeLabel.text = when {
                muted -> "MUTED"
                max > 0 -> "VOL $level"
                else -> ""
            }
        }
    }

    // ---------- Android TV v2 pairing ----------

    private fun startPairing(h: String) {
        disconnect()
        pairedOnceFor = h
        setStatus("Pairing… check code on TV", Tone.WAIT)
        val name = getString(R.string.pairing_client_name)
        io.execute {
            certs.forgetTv(h)
            val session = PairingSession(h, certs.sslContext, certs.certificate, name)
            try {
                session.start()
                main.post { askForCode(h, session, false) }
            } catch (t: Throwable) {
                session.close()
                main.post {
                    setStatus("Pairing failed: ${describe(t)}", Tone.BAD)
                    pairedOnceFor = null
                }
            }
        }
    }

    private fun askForCode(h: String, session: PairingSession, retry: Boolean) {
        if (isFinishing) {
            io.execute { session.close() }
            return
        }
        val input = EditText(this).apply {
            hint = "e.g. 3F9A1C"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(6))
            textSize = 26f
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
            .setTitle(if (retry) "Code didn't match — try again" else "Enter code shown on your TV")
            .setView(box)
            .setCancelable(false)
            .setPositiveButton("Pair") { _, _ -> submitCode(h, session, input.text.toString()) }
            .setNegativeButton("Cancel") { _, _ ->
                io.execute { session.close() }
                pairedOnceFor = null
                setStatus("Pairing cancelled · Tap to retry", Tone.BAD)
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
                    activeProfile?.let { connect(it) }
                }
            } catch (_: PairingSession.WrongCodeException) {
                main.post { askForCode(h, session, true) }
            } catch (t: Throwable) {
                session.close()
                main.post {
                    setStatus("Pairing failed: ${describe(t)}", Tone.BAD)
                    pairedOnceFor = null
                }
            }
        }
    }

    // ---------- Universal TV picker + Brand/Model selector ----------

    private fun chooseTv() {
        if (chooser?.isShowing == true) return
        val saved = store.loadAll()
        val entries = mutableListOf<TvProfile>()
        val labels = mutableListOf<String>()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)

        saved.forEach { p ->
            entries += p
            val detail = if (p.host.isNotBlank()) "${p.protocol.badge} · ${p.host}" else p.protocol.badge
            labels += "★ ${p.name}\n$detail"
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val hint = TextView(this).apply {
            text = "Searching Wi-Fi for your TV…"
            setTextColor(getColor(R.color.muted))
            textSize = 13f
            setPadding(0, 0, 0, dp(8))
        }
        val list = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(190))
        }
        layout.addView(hint)
        layout.addView(list)

        val discovery = TvDiscovery(this) { d ->
            if (entries.none { it.host == d.host && it.protocol == d.protocol }) {
                val p = TvProfile(
                    id = "disc_${d.host}_${d.protocol.name}",
                    name = d.name,
                    host = d.host,
                    protocol = d.protocol,
                )
                entries += p
                adapter.add("${d.name}\n${d.protocol.badge} · ${d.host}")
                hint.text = "Tap your TV to connect:"
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Choose Your TV")
            .setView(layout)
            .setPositiveButton("Brands") { _, _ -> showBrandPicker() }
            .setNeutralButton("Demo") { _, _ ->
                connect(
                    TvProfile(
                        id = "demo_tv",
                        name = "Demo TV",
                        host = "",
                        protocol = TvProtocol.DEMO,
                        brand = "Universal",
                        model = "Preview"
                    )
                )
            }
            .setNegativeButton("Close", null)
            .create()

        list.setOnItemClickListener { _, _, pos, _ ->
            dialog.dismiss()
            pairedOnceFor = null
            connect(entries[pos])
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            val target = entries[pos]
            if (saved.any { it.id == target.id }) {
                AlertDialog.Builder(this)
                    .setTitle("Remove saved TV?")
                    .setMessage("Remove \"${target.name}\" from saved TVs?")
                    .setPositiveButton("Remove") { _, _ ->
                        store.remove(target.id)
                        dialog.dismiss()
                        chooseTv()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            } else false
        }
        dialog.setOnDismissListener {
            discovery.stop()
            chooser = null
        }
        chooser = dialog
        dialog.show()
        discovery.start()
    }

    private fun showBrandPicker() {
        val brands = TvCatalog.brands.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Select TV Brand")
            .setItems(brands) { _, which -> showModelPicker(brands[which]) }
            .setNegativeButton("Back") { _, _ -> chooseTv() }
            .show()
    }

    private fun showModelPicker(brand: String) {
        val models = TvCatalog.modelsForBrand(brand)
        val labels = models.map { "${it.modelName}\n${it.note}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("$brand — Select Model")
            .setItems(labels) { _, which ->
                val opt = models[which]
                if (opt.protocol == TvProtocol.IR_BLASTER) {
                    val profile = TvProfile(
                        id = "ir_${opt.brand}_${opt.irProfileId}",
                        name = "${opt.brand} TV (IR)",
                        host = "",
                        protocol = TvProtocol.IR_BLASTER,
                        brand = opt.brand,
                        model = opt.modelName,
                        irProfileId = opt.irProfileId,
                    )
                    connect(profile)
                } else {
                    promptHostForModel(opt)
                }
            }
            .setNegativeButton("Back") { _, _ -> showBrandPicker() }
            .show()
    }

    private fun promptHostForModel(option: TvModelOption) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val info = TextView(this).apply {
            text = "${option.modelName}\nEnter your TV's Wi-Fi IP address:"
            setTextColor(getColor(R.color.muted))
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
        }
        val nameInput = EditText(this).apply {
            hint = "Name (e.g. Living Room TV)"
            setText("${option.brand} TV")
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.muted))
        }
        val ipInput = EditText(this).apply {
            hint = "IP address (e.g. 192.168.1.42)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(activeProfile?.host ?: "")
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.muted))
        }
        box.addView(info)
        box.addView(nameInput)
        box.addView(ipInput)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Connect ${option.brand} TV")
            .setView(box)
            .setPositiveButton("Connect", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val ip = ipInput.text.toString().trim()
                if (ip.isEmpty()) {
                    Toast.makeText(this, "Enter the TV's IP address", Toast.LENGTH_SHORT).show()
                } else {
                    val label = nameInput.text.toString().trim().ifEmpty { "${option.brand} TV" }
                    dialog.dismiss()
                    pairedOnceFor = null
                    connect(
                        TvProfile(
                            id = UUID.randomUUID().toString(),
                            name = label,
                            host = ip,
                            protocol = option.protocol,
                            brand = option.brand,
                            model = option.modelName,
                        )
                    )
                }
            }
        }
        dialog.show()
    }

    // ---------- Visual Color-Palette Theme Picker & Clean Menu ----------

    private fun showSkinPicker() {
        val skins = RemoteSkin.values()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
        }
        var dialogRef: AlertDialog? = null

        skins.forEach { skin ->
            val selected = skin == currentSkin
            val rowBg = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(if (selected) 0xFF252C38.toInt() else 0xFF171B22.toInt())
                setStroke(dp(if (selected) 2 else 1), if (selected) skin.ledActive else 0xFF2B3240.toInt())
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rowBg
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(8)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    feedback.trigger(it)
                    applySkin(skin)
                    flashLed()
                    dialogRef?.dismiss()
                }
            }

            // 3-color visual hardware palette swatch: chassis + rubber key + LED glow
            val swatchBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, dp(12), 0)
            }
            listOf(
                skin.bodyTop to skin.bodyBorder,
                skin.keyTop to skin.keyEdge,
                skin.ledActive to 0x55FFFFFF
            ).forEach { (fill, stroke) ->
                swatchBar.addView(
                    View(this).apply {
                        background = TactileDrawables.swatchCircle(this@MainActivity, fill, stroke)
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                            marginEnd = dp(5)
                        }
                    }
                )
            }

            val nameView = TextView(this).apply {
                text = skin.displayName
                textSize = 15f
                setTextColor(getColor(R.color.text))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val checkView = TextView(this).apply {
                text = if (selected) "✓" else ""
                textSize = 17f
                setTextColor(skin.ledActive)
            }

            row.addView(swatchBar)
            row.addView(nameView)
            row.addView(checkView)
            container.addView(row)
        }

        dialogRef = AlertDialog.Builder(this)
            .setTitle("Theme Palette")
            .setView(container)
            .setNegativeButton("Close", null)
            .create()
        dialogRef.show()
    }

    private fun showMenu() {
        val screenOn = prefs.getBoolean(KEY_SCREEN_ON, false)
        val items = arrayOf(
            "Switch TV",
            "Theme Palette",
            "Switch Input (Source)",
            "Pair again",
            "Vibrate: " + if (feedback.hapticsEnabled) "On" else "Off",
            "Click sound: " + if (feedback.soundEnabled) "On" else "Off",
            "Keep screen on: " + if (screenOn) "On" else "Off",
            "Privacy policy",
            "About",
        )
        AlertDialog.Builder(this).setItems(items) { _, which ->
            when (which) {
                0 -> chooseTv()
                1 -> showSkinPicker()
                2 -> send(RemoteKey.INPUT, null)
                3 -> {
                    val p = activeProfile
                    if (p != null && p.protocol == TvProtocol.ANDROID_TV) startPairing(p.host)
                    else if (p != null) connect(p)
                    else chooseTv()
                }
                4 -> {
                    feedback.hapticsEnabled = !feedback.hapticsEnabled
                    prefs.edit().putBoolean(KEY_HAPTICS, feedback.hapticsEnabled).apply()
                }
                5 -> {
                    feedback.soundEnabled = !feedback.soundEnabled
                    prefs.edit().putBoolean(KEY_SOUND, feedback.soundEnabled).apply()
                }
                6 -> {
                    prefs.edit().putBoolean(KEY_SCREEN_ON, !screenOn).apply()
                    applyKeepScreenOn(!screenOn)
                }
                7 -> openLink(getString(R.string.privacy_policy_url))
                8 -> showAbout()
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
                    "A simple, zero-scroll universal TV remote designed to feel like a classic physical remote — clear, uncluttered, and effortless for everyone.\n\n" +
                    "Works with Google TV / Android TV, Roku, Samsung Smart TV, LG webOS, and phone IR blasters.\n\n" +
                    "100% local & private: no ads, no accounts, no tracking.\n\n" +
                    getString(R.string.disclaimer)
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
        status.setTextColor(if (tone == Tone.WAIT) currentSkin.keyMutedText else c)
        statusDot.backgroundTintList = ColorStateList.valueOf(c)
    }

    private fun showTvHeader() {
        val p = activeProfile
        if (p == null) {
            tvName.text = getString(R.string.no_tv)
            protocolBadge.visibility = View.GONE
        } else {
            tvName.text = p.name
            protocolBadge.text = p.protocol.badge
            protocolBadge.visibility = View.VISIBLE
        }
    }

    private fun describe(t: Throwable?): String {
        var e = t
        while (e != null) {
            if (e is CertManager.TvCertificateChangedException) return "TV identity changed, pair again"
            e = e.cause
        }
        return t?.message?.takeIf { it.isNotBlank() } ?: t?.javaClass?.simpleName ?: "unknown error"
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_HOST = "host"
        private const val KEY_NAME = "name"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_SOUND = "click_sound"
        private const val KEY_SCREEN_ON = "screen_on"
        private const val KEY_SKIN = "remote_skin"
    }
}
