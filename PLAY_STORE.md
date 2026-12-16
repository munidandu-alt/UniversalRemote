# Releasing Universal Remote on Google Play

This checklist is for maintainers. You can [build a debug APK](README.md#build-a-debug-apk) without a Play account or an upload key.

## 1. Prepare signing

For an existing Play listing, use the registered upload key. Create a new key only when setting up a new app or following Google's upload-key reset process. Keep the keystore and a secure backup outside the repository.

For a new app, run the command below from a private directory outside the checkout. Enter passwords interactively.

```powershell
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

The [Gradle build](app/build.gradle.kts) reads `keystore.properties` from the project root, then falls back to environment variables. Use one of the following methods.

### Local build

Create a private, Git-ignored `keystore.properties` next to `settings.gradle.kts`. Replace the example path and placeholders. Use forward slashes in Windows paths.

```properties
storeFile=C:/private/android/upload.jks
storePassword=<keystore-password>
keyAlias=upload
keyPassword=<key-password>
```

From the repository root, run `.\gradlew.bat bundleRelease` in PowerShell or `./gradlew bundleRelease` on macOS or Linux. The output is `app/build/outputs/bundle/release/app-release.aab`.

### GitHub Actions

The [build workflow](.github/workflows/build-apk.yml) runs on pushes and manual dispatches. It can use these Actions secrets under **Settings → Secrets and variables → Actions**.

| Secret | Value |
| --- | --- |
| `UPLOAD_KEYSTORE_BASE64` | Base64 encoding of the upload keystore file |
| `UPLOAD_STORE_PASSWORD` | Keystore password |
| `UPLOAD_KEY_ALIAS` | Key alias |
| `UPLOAD_KEY_PASSWORD` | Key password |

Base64 is reversible. Treat the encoded keystore like the original. Never put it in a tracked file, issue, screenshot or build log. Keep signing local if you do not want push builds to use the upload key.

A successful build produces `Universal-Remote-apk` and `Universal-Remote-play-bundle` artifacts. **If the upload key is absent, this project signs release builds with the debug key.** Check the signing certificate before uploading an AAB. Compare its SHA-256 fingerprint with the upload certificate in Play Console.

```powershell
keytool -printcert -jarfile app/build/outputs/bundle/release/app-release.aab
```

## 2. Check the release

- Increase `versionCode` for each new Play upload and set `versionName` in [app/build.gradle.kts](app/build.gradle.kts). Confirm the application ID is `dev.muni.universalremote`.
- Test the release on a physical phone. Check **Select TV → Demo**, Wi-Fi discovery, pairing, reconnecting after a restart, typing and IR on supported hardware.
- Open **⋮ → Privacy policy**. The [URL in the app](app/src/main/res/values/strings.xml) should open the [published policy](https://munidandu-alt.github.io/universalremote-privacy/). Keep the [local copy](docs/privacy.html) and [published source](https://github.com/munidandu-alt/universalremote-privacy/blob/main/index.html) in sync.
- Review the [store listing](store/listing.md), [icon](store/icon-512.png) and [feature graphic](store/feature-graphic.png). Use current screenshots from the release build.

## 3. Submit and test

In Play Console, confirm the app signing setup, store listing, privacy URL and app access instructions. Review the data safety, audience, content rating and advertising declarations against the actual build. Reviewers can use **Demo** without a TV.

Upload the signed bundle to a testing track. Check the pre-launch report and any account-specific testing requirements before promoting the tested build. See Google's [app signing guide](https://developer.android.com/studio/publish/app-signing) and [testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465).
