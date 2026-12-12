# Publishing on Google Play

Everything the app needs is in this repo. The steps below are the ones only you can do in
Play Console.

## 1. Create your upload key (once, keep it safe)

```powershell
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

Keep `upload.jks` and its passwords somewhere safe outside the repo (a password manager).
Then either:

**Build on your PC:** create `keystore.properties` next to `settings.gradle.kts` (it is git-ignored):

```
storeFile=upload.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

and run `gradlew bundleRelease`. The bundle is `app/build/outputs/bundle/release/app-release.aab`.

**Or let GitHub build it:** in the repo's Settings > Secrets and variables > Actions, add
`UPLOAD_KEYSTORE_BASE64` (output of `[Convert]::ToBase64String([IO.File]::ReadAllBytes("upload.jks"))`),
`UPLOAD_STORE_PASSWORD`, `UPLOAD_KEY_ALIAS`, `UPLOAD_KEY_PASSWORD`. Each run then uploads a
`Universal-Remote-play-bundle` artifact containing the signed `.aab`.

Without a key, release builds are signed with the debug key: fine for sideloading, rejected by Play.

## 2. Host the privacy policy

Play requires a live, public privacy-policy URL. `docs/privacy.html` is ready:
1. Host `docs/privacy.html` somewhere publicly accessible (Google Sites, Cloudflare Pages, Netlify, or a public GitHub Pages repo — GitHub Pages on a private repo requires a paid plan).
2. Update `privacy_policy_url` in `app/src/main/res/values/strings.xml` to that public URL before building your final release `.aab` (the app's menu and About screen link to it).

## 3. Play Console

1. **Create app**: name "Universal Remote", app, free.
2. **Play App Signing**: accept (Google holds the app signing key; you keep the upload key).
3. **Store listing**: text in `store/listing.md`, icon `store/icon-512.png`,
   feature graphic `store/feature-graphic.png`, and at least 2 phone screenshots from the real app.
4. **App content**:
   - Privacy policy: the public URL from step 2.
   - Ads: No.
   - App access: "All functionality is available without special access", and add a note:
     "Controls smart TVs on the same Wi-Fi network (Google TV/Android TV, Roku, Samsung Tizen, LG webOS) or via built-in phone IR blaster. Tap Demo in the TV picker to test every button and theme without a TV."
   - Content rating (IARC): category Utility/Productivity; answer No to all content questions.
   - Target audience: 13+ (or 18+). Not designed for children.
   - Data safety: **No data collected, no data shared.** The app sends button presses and
     typed text only to the user's own TV on their local network; nothing reaches the developer
     or any third party.
   - Government app / financial / health: No.
5. **Testing**: new personal developer accounts (created on or after Nov 13, 2023) must run a
   **closed test with at least 12 testers opted in for 14 consecutive days** before production
   access. Upload the signed `.aab` to the closed-testing track first.
6. **Production**: promote the tested release.

## 4. Every update

Bump `versionCode` (must always increase) and `versionName` in `app/build.gradle.kts`.

## Policy notes already handled in the code

- Targets the current Android API level (36) and draws edge to edge.
- No "trust all certificates" TLS code (Play blocks apps that have it): TV certificates are
  pinned on first connection (TOFU) and checked on every connection after that.
- Clean brand-neutral name (`Universal Remote`), package ID (`dev.muni.universalremote`),
  and not-affiliated disclaimer; uses no third-party brand logos.
- Nothing is backed up or copied to a new phone (`data_extraction_rules.xml`).
- `android.hardware.consumerir` is marked `required="false"` so phones without an IR blaster remain eligible.
- Every icon-only button has a content description for TalkBack.
