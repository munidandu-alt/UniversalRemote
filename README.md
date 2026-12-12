# Universal Remote

A compact, zero-scroll physical TV remote for Android inspired by classic living-room remotes (Fire TV / Apple TV / classic matte remotes). Designed with large, clearly labeled buttons that fit cleanly on one screen.

## Supported TVs
- **Google TV & Android TV** (TCL, Sony Bravia, Hisense, Philips, Nvidia Shield, Chromecast, Xiaomi, Sharp, Onn, Panasonic) — Android TV Remote v2 over Wi-Fi with pinned TLS
- **Roku TVs & Streaming Players** (TCL Roku TV, Hisense Roku TV, Roku Express, Stick, Ultra) — Roku ECP over Wi-Fi
- **Samsung Smart TVs (Tizen 2016+)** — Local WebSocket remote with pinned TLS and saved pairing token
- **LG Smart TVs (webOS)** — SSAP WebSocket + pointer input socket with saved client key
- **Infrared (IR) Blaster** — Built-in Android `ConsumerIrManager` support for Samsung, LG, Sony, TCL, Hisense, Vizio, Philips, and Toshiba/Insignia on IR-equipped phones
- **Demo Mode** — Built-in preview mode to test every button and theme without a TV connected

## Features
- **Single-page, zero-scroll layout**: Power, Type, Settings; giant circular D-Pad + OK; middle Volume & Channel rockers with Mute and `123` toggle; bottom Back, Home, and Menu bar
- **In-place `123` net keypad**: Swaps cleanly in place of the D-Pad without scrolling
- **Instant Type on TV popup**: Send text (or dictate using your phone keyboard's mic) plus quick Search, Delete, and Enter keys
- **Visual Theme Palette**: Classic Matte (default), 2000s Brushed Silver, 90s Retro Putty, and Midnight Obsidian
- **Tactile physical feel**: 3D sculpted buttons, top IR signal LED pulse, vibration feedback, and optional rubber-dome click sound
- **Unified discovery & multi-TV profiles**: Automatic mDNS + SSDP Wi-Fi discovery, 14-brand manual selector, and saved TV switching
- **Private by design**: 100% local — no accounts, no ads, no analytics, no tracking

Publishing on Google Play: see [PLAY_STORE.md](PLAY_STORE.md).

## Building the APK / AAB

### Option A: Local build (Gradle / Android Studio)
1. Open this folder in Android Studio (or run `.\gradlew.bat assembleDebug` from a terminal with `ANDROID_HOME` configured).
2. For a Play Store release bundle, configure `keystore.properties` (see [PLAY_STORE.md](PLAY_STORE.md)) and run `.\gradlew.bat bundleRelease`.

### Option B: GitHub Actions
1. Push to GitHub — the **Build APK and Play Store bundle** workflow runs automatically in the Actions tab.
2. Download `Universal-Remote-apk` or `Universal-Remote-play-bundle` from the completed run.

## First use
1. Connect your phone and TV to the same Wi-Fi network (or choose an IR brand on IR-equipped phones).
2. Open the app and tap your TV in the discovered list (or tap **Brands** to select your TV brand/model and enter its IP).
3. Approve the pairing code or on-screen TV prompt once — after that, the app reconnects automatically.

## Troubleshooting
- **TV not found automatically:** Tap **Brands** to choose your brand/model and enter the TV's IP address (found in TV Settings → Network). Some guest Wi-Fi networks isolate devices.
- **"Can't reach TV":** Confirm the TV is powered on and on the same Wi-Fi. On Google TV / Android TV, enable **Settings → System → Power → Network standby / Wake on network** so Power can wake it from standby.
- **Connection or pairing issues:** Open `⋮` → **Pair again**.
- **Typing does nothing:** Tap **Search** inside the Type popup (or open a text field on your TV) before tapping Send.
