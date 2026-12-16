# Universal Remote

An Android remote for Google TV, Android TV, Roku, Samsung Tizen and LG webOS. Use Wi-Fi to control a compatible TV or the infrared emitter on a supported phone. The app is written in Kotlin and runs on Android 7.0 and later.

**Try it without a TV.** Open **Select TV → Demo**. Tap **123** to switch between the directional pad and the number pad, then open **⋮ → Theme Palette** to try the four remote styles.

[Privacy policy](https://munidandu-alt.github.io/universalremote-privacy/) · [Build workflow](.github/workflows/build-apk.yml) · [Release guide](PLAY_STORE.md)

## Connect a TV

1. Connect the phone and TV to the same trusted Wi-Fi network. Tap the TV name at the top of the remote.
2. Choose a discovered device. If it does not appear, select **Brands**, choose the model family and enter the TV's local IP address.
3. Follow the code or approval prompt on the TV, if shown. Switch between saved devices with **⋮ → Switch TV**.

For infrared, select a compatible IR profile under **Brands** and point the phone at the TV. No network pairing is needed.

| Device | Connection | What to expect |
| --- | --- | --- |
| Google TV / Android TV | Android TV Remote v2 over TLS | Enter the code displayed on the TV. |
| Roku TV / streaming player | Roku ECP over HTTP | The device must allow local network control. |
| Samsung Tizen | WebSocket | Approve the connection on the TV when prompted. |
| LG webOS | SSAP and pointer input over WebSocket | Accept the pairing request on the TV. |
| Infrared TV | Phone's built-in IR emitter | Available commands depend on the selected brand profile. |

Support varies by model and firmware. For example, TCL TVs can run either Roku TV or Google TV. Choose the platform shown in the TV's settings.

## Everyday controls

- Hold an arrow, volume or channel button to repeat it. The phone's volume keys also control a connected TV.
- Open a text field on the TV, tap **Type**, enter a search term and tap **Send**. Text entry requires a compatible Wi-Fi connection.
- Choose Classic Matte, 2000s Brushed Silver, 90s Retro Putty or Midnight Obsidian. The menu also controls vibration, click sounds and the screen timeout.

## Privacy and pairing

The app saves TV profiles, pairing material and preferences in private app storage on the phone. It has no user accounts, advertising or analytics. Clearing app storage removes saved settings and pairing data.

Some TV protocols use unencrypted local traffic. Roku uses HTTP, and Samsung and LG connections can use plain WebSockets. Use a trusted network and avoid entering passwords or sensitive information through **Type**. If a TV's identity changes unexpectedly, verify the device before pairing again.

## Build a debug APK

Use JDK 17, the Android SDK with platform 36 and the included Gradle wrapper. Open the project in Android Studio or set `ANDROID_HOME` and run the command for your shell from the repository root.

| Shell | Command |
| --- | --- |
| Windows PowerShell | `.\gradlew.bat assembleDebug` |
| macOS or Linux | `./gradlew assembleDebug` |

The APK appears at `app/build/outputs/apk/debug/app-debug.apk`. No upload key is required. For a Play release, follow the [signing checklist](PLAY_STORE.md). Without an upload key, this project's release builds use a debug signature.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| The TV never appears | Guest networks can isolate devices. Try the TV's IP address under **Brands**. |
| Google TV asks for a new code | Confirm the TV's identity, then choose **⋮ → Pair again**. |
| Power works only while the TV is on | Check whether the TV supports network standby or wake over Wi-Fi. |
| Typing has no effect | Open a search or text field on the TV first. Infrared cannot send text. |

Universal Remote is an independent project. The TV manufacturers listed here do not sponsor or endorse it.
