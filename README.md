# SHIFY

**Any file. A new form.**

SHIFY is an offline-first Android file converter (`io.github.adhyangupta948.shify`) built with Kotlin, Jetpack Compose, Android Media/Bitmap APIs, and dynamically linked LGPL v3.0 FFmpeg 8.1. Everything converts directly on your device—no uploads, no accounts, no trackers.

## Privacy Guarantee

- **No network access:** `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are stripped with `tools:node="remove"` during manifest merging.
- **No analytics or crash SDKs:** Zero Firebase, Google Play Services, or proprietary SDKs.
- **Original files untouched:** Source files are never renamed or overwritten. Outputs save as `shify_converted_<original>.<ext>` into `Internal Storage/DCIM/SHIFY Conversations` (`Music/SHIFY Conversations` for audio on Android 10+) or any Storage Access Framework folder you pick.

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01_splash.png" width="180" alt="Splash" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02_studio.png" width="180" alt="Studio" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03_log.png" width="180" alt="Activity Log" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/04_formats.png" width="180" alt="Formats" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/05_settings.png" width="180" alt="Settings" />
</p>

## Supported Formats

| Family | Formats | Engine | Options |
|---|---|---|---|
| **Images** | `JPG` / `JPEG`, `PNG`, `WEBP`, `BMP` | Android `Bitmap` + BMP encoder | Quality (`1–100`), max-edge resize (`ORIG`, `2048px`, `1080px`, `720px`), preserve/strip EXIF, white alpha flatten for non-alpha targets |
| **Audio** | `MP3`, `WAV`, `FLAC`, `AAC`, `OGG` | FFmpeg (`libmp3lame`, `pcm_s16le`, `flac`, `aac`, `libvorbis`) | Bitrate (`128k–320k`), sample rate (`ORIG`, `44.1k`, `48k`), channels (`ORIG`, `STEREO`, `MONO`) |
| **Video** | `MP4`, `MOV`, `MKV`, `WEBM` | FFmpeg + MediaCodec (`H.264`, `H.265/HEVC`, `VP8`, `VP9`, `MPEG-4`) | Codec selection, resolution (`ORIG`, `1080p`, `720p`, `480p`), FPS (`ORIG`, `24`, `30`, `60`), bitrate, audio track toggle |

## Install and Update

1. Download the APK for your device from [GitHub Releases](https://github.com/AdhyanGupta948/shify/releases) (`arm64-v8a` for modern 64-bit ARM Android phones, or the `universal` APK if unsure).
2. Download the matching `.sha256` file and verify integrity before installing:
   ```bash
   sha256sum -c shify-v1.0.0-arm64-v8a.apk.sha256
   ```
3. You can use **[Obtainium](https://obtainium.imranr.dev)** to track this GitHub repository and receive automatic update notifications from Releases.

## Building from Source

Requirements:
- **JDK 21**
- **Android SDK** (`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`)

Create a `local.properties` file pointing to your Android SDK (already ignored by git):

```properties
sdk.dir=/path/to/Android/sdk
```

Run checks and build:

```bash
# Lint + JVM/Robolectric tests + Debug APK
./gradlew lint test assembleDebug

# R8-minified ABI split & universal Release APKs
./gradlew assembleRelease
```

### Release Signing (Optional)

Release builds stay reproducible and unsigned by default (`app/build/outputs/apk/release/`). To sign locally, create an untracked `keystore.properties` file or export `SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, and `SIGNING_KEY_PASSWORD`.

## Licensing & FFmpegKit Note

- **App License:** GNU General Public License v3.0 or later ([LICENSE](LICENSE)) (`GPL-3.0-or-later`).
- **Fonts:** Bundled **Bricolage Grotesque** and **Space Mono** are licensed under **SIL OFL 1.1** (see `LICENSES/`).
- **FFmpegKit Dependency:** Audio/video conversions use `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` (dynamically linked **LGPL v3.0** FFmpeg 8.1 LTS built with `--enable-version3` and without `--enable-gpl`, 16 KB ELF page-aligned). This is an independent community fork maintained by **Jokobee** (`https://github.com/ffmpegkit-maintained/ffmpeg`) after `com.arthenica:ffmpeg-kit` was retired from Maven Central in April 2025. Because upstream binaries are published by a solo maintainer fork, SHIFY pins the exact artifact version `8.1.9` in `gradle/libs.versions.toml` and verifies release APKs with `.sha256` checksums.
- **Full Audit:** See [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) and [SECURITY.md](SECURITY.md).
