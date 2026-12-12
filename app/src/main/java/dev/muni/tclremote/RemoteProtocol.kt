package dev.muni.tclremote

import android.view.KeyEvent

/**
 * Supported universal TV control protocols.
 */
enum class TvProtocol(val label: String, val badge: String, val transport: String) {
    ANDROID_TV("Google TV / Android TV", "Google TV", "Wi-Fi"),
    ROKU("Roku TV / Player", "Roku", "Wi-Fi"),
    SAMSUNG_TIZEN("Samsung Smart TV (Tizen)", "Samsung", "Wi-Fi"),
    LG_WEBOS("LG Smart TV (webOS)", "LG webOS", "Wi-Fi"),
    IR_BLASTER("Infrared (IR) Blaster", "IR", "IR"),
    DEMO("Preview / Test Mode", "Demo", "Local"),
}

/**
 * Canonical remote keys mapped cleanly onto each TV protocol.
 */
enum class RemoteKey(val androidKeyCode: Int) {
    POWER(KeyEvent.KEYCODE_POWER),
    INPUT(KeyEvent.KEYCODE_TV_INPUT),
    SETTINGS(KeyEvent.KEYCODE_SETTINGS),
    SEARCH(KeyEvent.KEYCODE_SEARCH),

    UP(KeyEvent.KEYCODE_DPAD_UP),
    DOWN(KeyEvent.KEYCODE_DPAD_DOWN),
    LEFT(KeyEvent.KEYCODE_DPAD_LEFT),
    RIGHT(KeyEvent.KEYCODE_DPAD_RIGHT),
    OK(KeyEvent.KEYCODE_DPAD_CENTER),

    BACK(KeyEvent.KEYCODE_BACK),
    HOME(KeyEvent.KEYCODE_HOME),
    MENU(KeyEvent.KEYCODE_MENU),
    GUIDE(KeyEvent.KEYCODE_GUIDE),
    INFO(KeyEvent.KEYCODE_INFO),

    VOL_UP(KeyEvent.KEYCODE_VOLUME_UP),
    VOL_DOWN(KeyEvent.KEYCODE_VOLUME_DOWN),
    MUTE(KeyEvent.KEYCODE_VOLUME_MUTE),
    CH_UP(KeyEvent.KEYCODE_CHANNEL_UP),
    CH_DOWN(KeyEvent.KEYCODE_CHANNEL_DOWN),

    PREV(KeyEvent.KEYCODE_MEDIA_PREVIOUS),
    REW(KeyEvent.KEYCODE_MEDIA_REWIND),
    PLAY_PAUSE(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
    FF(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
    NEXT(KeyEvent.KEYCODE_MEDIA_NEXT),

    NUM_0(KeyEvent.KEYCODE_0),
    NUM_1(KeyEvent.KEYCODE_1),
    NUM_2(KeyEvent.KEYCODE_2),
    NUM_3(KeyEvent.KEYCODE_3),
    NUM_4(KeyEvent.KEYCODE_4),
    NUM_5(KeyEvent.KEYCODE_5),
    NUM_6(KeyEvent.KEYCODE_6),
    NUM_7(KeyEvent.KEYCODE_7),
    NUM_8(KeyEvent.KEYCODE_8),
    NUM_9(KeyEvent.KEYCODE_9),

    RED(KeyEvent.KEYCODE_PROG_RED),
    GREEN(KeyEvent.KEYCODE_PROG_GREEN),
    YELLOW(KeyEvent.KEYCODE_PROG_YELLOW),
    BLUE(KeyEvent.KEYCODE_PROG_BLUE),

    DEL(KeyEvent.KEYCODE_DEL),
    ENTER(KeyEvent.KEYCODE_ENTER);

    companion object {
        fun fromAndroidKeyCode(code: Int): RemoteKey? = values().firstOrNull { it.androidKeyCode == code }
    }
}

enum class AppShortcut(
    val label: String,
    val androidUrl: String,
    val rokuAppId: String,
    val samsungAppId: String,
    val lgAppId: String,
) {
    YOUTUBE("YouTube", "https://www.youtube.com", "837", "111299001912", "youtube.leanback.v4"),
    NETFLIX("Netflix", "https://www.netflix.com/title", "12", "3201907018807", "netflix"),
    PRIME("Prime", "https://app.primevideo.com", "13", "3201910019365", "amazon"),
    DISNEY("Disney+", "https://www.disneyplus.com", "291097", "3201901017640", "com.disney.disneyplus-prod"),
}

data class TvProfile(
    val id: String,
    val name: String,
    val host: String,
    val protocol: TvProtocol,
    val brand: String = "",
    val model: String = "",
    val irProfileId: String = "",
)

interface TvClient {
    val ready: Boolean
    val protocol: TvProtocol
    fun start()
    fun sendKey(key: RemoteKey)
    fun launchApp(app: AppShortcut)
    fun sendText(text: String)
    fun close()
}

interface TvClientListener {
    fun onReady(client: TvClient)
    fun onStatus(client: TvClient, message: String)
    fun onDisconnected(client: TvClient, error: Throwable?, wasReady: Boolean)
    fun onPower(client: TvClient, on: Boolean)
    fun onVolume(client: TvClient, level: Int, max: Int, muted: Boolean)
}
