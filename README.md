<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="128" alt="SHIFY icon: a lime tile with a heavy S and an amber dot" />
</p>

<h1 align="center">SHIFY<span>.</span></h1>

<p align="center">
  <b>Files change shape. Nothing ever leaves your phone.</b>
</p>

<p align="center">
  <a href="https://github.com/AdhyanGupta948/shify/releases"><img alt="Latest release" src="https://img.shields.io/github/v/release/AdhyanGupta948/shify?color=C8FF2E&labelColor=12101A" /></a>
  <img alt="License: GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-C8FF2E?labelColor=12101A" />
  <img alt="INTERNET permission: none" src="https://img.shields.io/badge/INTERNET_permission-none-FFB020?labelColor=12101A" />
  <img alt="Android 8.0 and up" src="https://img.shields.io/badge/Android-8.0%2B-C8FF2E?labelColor=12101A" />
</p>

---

## What is this?

SHIFY is an Android app that turns one kind of file into another. A JPG into a WEBP. A WAV into a FLAC. A MOV into an MP4. That's the whole job, and it does it without ever asking the internet for permission, because it doesn't have any.

No upload spinner. No "sign in to continue". No mystery website holding your holiday photos "for 24 hours". You hand it a file, it hands one back in a new shape, and your phone did the work.

## Why does this exist?

Because most file converters are one of three things:

1. A website that uploads your files to somebody else's server.
2. An app that shows you an ad after every single conversion.
3. A tool that wants an account before it will turn a PNG into a JPG.

SHIFY is none of those. It's a lime-green tile with an S on it, and it minds its own business.

## Take a look

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01_splash.png" width="180" alt="Splash" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02_studio.png" width="180" alt="Studio" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03_log.png" width="180" alt="Activity log" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04_formats.png" width="180" alt="Supported formats" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05_settings.png" width="180" alt="Settings" />
</p>

## How it works

1. **Feed it.** Open the Studio and tap the big lime `+`. Pick a file (or a few) from your gallery or your files.
2. **Pick a shape.** SHIFY shows you what the file can become, and how big the result will be. Drag the quality slider and watch the estimate move.
3. **Shift.** Hit the button. A notification keeps you posted, even if you leave the app. When it's done, you get a stamp that says so.

Your originals are never touched. Results are saved as `shify_converted_<original name>.<ext>`, into `DCIM/SHIFY Conversations` for images and video, `Music/SHIFY Conversations` for audio (Android 10+), or any folder you choose with the system folder picker.

## What can it shift?

| Family | Formats | How | Knobs |
|---|---|---|---|
| **Images** | JPG, PNG, WEBP, BMP | Android's own `Bitmap` tools | Quality (1 to 100), max size (original, 2048, 1080, 720 px), keep or strip EXIF, white background when the target has no transparency |
| **Audio** | MP3, WAV, FLAC, AAC, OGG | FFmpeg | Bitrate (128k to 320k), sample rate (original, 44.1k, 48k), channels (original, stereo, mono) |
| **Video** | MP4, MOV, MKV, WEBM | FFmpeg + the phone's hardware codecs | Codec (H.264, H.265, VP8, VP9, MPEG-4), resolution (original, 1080p, 720p, 480p), FPS (original, 24, 30, 60), bitrate, audio on or off |

## Privacy, with receipts

"Offline" is easy to say, so here's how to check it yourself:

- **No network permissions.** The release manifest has no `INTERNET` and no `ACCESS_NETWORK_STATE`. Android can't let an app talk to the network without them. Open Android's App info for SHIFY and look at the permissions list: no network, no exceptions.
- **No trackers.** No analytics, no crash reporters, no Firebase, no Google Play Services, no ads.
- **No accounts.** There's nowhere to sign in.
- **Your files stay yours.** Everything is processed on your device, and the originals are never overwritten.

Want to see it for yourself? With the Android SDK build-tools installed:

```bash
aapt2 dump permissions shify-v1.0.0-arm64-v8a.apk
```

## Get it

Grab the APK from **[GitHub Releases](https://github.com/AdhyanGupta948/shify/releases)**:

| File | Pick it if |
|---|---|
| `arm64-v8a` (about 32 MB) | You have a normal modern Android phone. This is almost certainly you. |
| `x86_64` | You're on an emulator or an x86 Chromebook. |
| `universal` (about 69 MB) | You're not sure. It works everywhere and is just bigger. |

Each APK comes with a `.sha256` file. Check it before you install:

```bash
# macOS
shasum -a 256 -c shify-v1.0.0-arm64-v8a.apk.sha256

# Linux
sha256sum -c shify-v1.0.0-arm64-v8a.apk.sha256

# Windows (PowerShell): compare this output to the .sha256 file by eye
Get-FileHash .\shify-v1.0.0-arm64-v8a.apk -Algorithm SHA256
```

Android will ask permission to install apps from your browser or file manager the first time. That's normal for any APK that doesn't come from a store.

**Staying up to date:** GitHub has no auto-update, but **[Obtainium](https://obtainium.imranr.dev)** can watch this repo and ping you when there's a new release.

## Why is the APK so big?

Because FFmpeg lives inside it. That's what makes audio and video conversion work with no internet. The price is a few dozen megabytes. The arm64 build is the slim one.

## Build it yourself

You need **JDK 21** and the **Android SDK** (`compileSdk 35`, `minSdk 26`, `targetSdk 35`).

Tell Gradle where the SDK is (this file is git-ignored):

```properties
# local.properties
sdk.dir=/path/to/Android/sdk
```

Then:

```bash
# lint + tests + debug APK
./gradlew lint test assembleDebug

# minified (R8) release APKs: one per ABI, plus a universal one
./gradlew assembleRelease
```

Release builds come out **unsigned** by default (`app/build/outputs/apk/release/`). To sign locally, create an untracked `keystore.properties`, or export `SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`.

## Under the hood

Kotlin, Jetpack Compose, Room, WorkManager (conversions keep running in a foreground service), and a lot of opinions about type. The design is big heavy letters on near-black violet, with lime for "go" and amber for "dot".

## Credits and licences

- **SHIFY** is licensed under **GPL-3.0-or-later**. See [LICENSE](LICENSE).
- **Fonts:** Bricolage Grotesque and Space Mono, both under the SIL Open Font License 1.1 (texts in [`LICENSES/`](LICENSES)).
- **FFmpeg:** audio and video use `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9`, a dynamically linked **LGPL v3.0** build of FFmpeg 8.1 (`--enable-version3`, no `--enable-gpl`). It's an independent community fork maintained by [Jokobee](https://github.com/ffmpegkit-maintained/ffmpeg), after the original `com.arthenica:ffmpeg-kit` was retired from Maven Central in April 2025. Since that's a one-person project, SHIFY pins the exact version and publishes SHA-256 checksums for every release APK.
- Everything else is listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

## Contributing

Bug reports, ideas and pull requests are welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md). Found a security problem? Please read [SECURITY.md](SECURITY.md) first, and report it privately.

---

<p align="center">Made by <a href="https://github.com/AdhyanGupta948">Adhyan</a>. Files change shape.</p>
