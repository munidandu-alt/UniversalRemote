package dev.muni.tclremote

/**
 * Local interactive preview/demo client so users can test every physical button,
 * remote skin, LED flash, haptics, click sound, and mode without a TV connected.
 */
class DemoClient(private val listener: TvClientListener) : TvClient {
    override val protocol: TvProtocol = TvProtocol.DEMO
    @Volatile override var ready: Boolean = false
        private set
    private var volume = 24
    private var muted = false
    private var powerOn = true

    override fun start() {
        ready = true
        listener.onReady(this)
        listener.onPower(this, powerOn)
        listener.onVolume(this, volume, 100, muted)
    }

    override fun sendKey(key: RemoteKey) {
        when (key) {
            RemoteKey.POWER -> {
                powerOn = !powerOn
                listener.onPower(this, powerOn)
            }
            RemoteKey.VOL_UP -> {
                muted = false
                volume = (volume + 2).coerceAtMost(100)
                listener.onVolume(this, volume, 100, muted)
            }
            RemoteKey.VOL_DOWN -> {
                muted = false
                volume = (volume - 2).coerceAtLeast(0)
                listener.onVolume(this, volume, 100, muted)
            }
            RemoteKey.MUTE -> {
                muted = !muted
                listener.onVolume(this, volume, 100, muted)
            }
            else -> {}
        }
    }

    override fun launchApp(app: AppShortcut) {
        listener.onStatus(this, "Demo · Launching ${app.label}")
    }

    override fun sendText(text: String) {
        listener.onStatus(this, "Demo · Sent \"$text\"")
    }

    override fun close() {
        ready = false
    }
}
