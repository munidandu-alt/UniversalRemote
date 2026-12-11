# Remote for TCL TV (Google TV / Android TV)

A Wi‑Fi remote for TCL TVs running Google TV or Android TV. It uses the same
pairing protocol as Google's own TV remote (Android TV Remote v2), so you get a
6‑character code on the TV the first time, then it just connects.

## Features
- Finds the TV on your Wi‑Fi automatically, or you can type its IP address
- Colour‑coded buttons: red Power, teal Input, violet Search, brand‑coloured app shortcuts,
  teal volume and amber channel rockers, blue OK and Play
- D‑pad with hold‑to‑repeat, or a swipe **touchpad** mode (tap = OK)
- Back, Home, Menu
- Volume and channel (hold to repeat), Mute, and the phone's own volume buttons control the TV
- Media keys: previous, rewind, play/pause, fast‑forward, next
- One‑tap YouTube, Netflix, Prime Video and Disney+
- Number pad (1‑9, 0, Guide, Info) with the red / green / yellow / blue keys
- Typing into the TV's search box
- Options: vibrate on press, keep screen on

Publishing on Google Play: see [PLAY_STORE.md](PLAY_STORE.md).

## Getting the APK

### Option A: Android Studio
1. Open this folder in Android Studio (File > Open).
2. Let Gradle sync (it downloads the Android SDK pieces it needs).
3. Build > Build App Bundle(s) / APK(s) > Build APK(s).
4. The APK is in `app/build/outputs/apk/debug/`. Or press Run with your phone plugged in.

### Option B: let GitHub build it (no Android Studio needed)
1. Create a private repo on GitHub and push this folder to it.
2. The "Build APK" workflow runs automatically (Actions tab).
3. Download the `TCL-Remote-apk` artifact (or `TCL-Remote-play-bundle` for Play) from the finished run, unzip it, and copy the APK to your phone.

### Installing on the phone
Open the APK on your phone and allow "Install unknown apps" for your file manager or browser when asked.

## First use
1. Phone and TV on the same Wi‑Fi, TV switched on.
2. Open the app, tap your TV in the list (or type its IP: on the TV, Settings > Network & Internet > your Wi‑Fi).
3. A code appears on the TV. Type it into the phone and tap Pair.

## Troubleshooting
- **TV not found in the list:** type the IP manually. Some routers block device discovery on guest networks.
- **"Can't reach":** the TV is off, asleep with network standby disabled, or on a different network. On the TV, turn on Settings > System > Power > "Wake on network" / "Network standby" so Power can wake it.
- **Code keeps failing or the TV stopped responding:** menu (⋮) > Pair again.
- **Typing does nothing:** open the search box on the TV first so a text field is focused.
- **TCL Roku TV:** this app is for Google TV / Android TV models only.
