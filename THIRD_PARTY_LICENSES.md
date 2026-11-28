# SHIFY — Third-Party Dependencies, Native Binaries & Licensing Audit

**Last Audited:** 2026-11-28  
**Distribution Posture:** Strictly Offline (`android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` explicitly removed at manifest merger level).

---

## 1. FFmpeg & Native Media Solution

### Selected Package
- **Artifact:** `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9`
- **Upstream Source / Maintainer:** Maintained community fork of FFmpegKit by Jokobee (`https://github.com/ffmpegkit-maintained/ffmpeg`), built atop FFmpeg 8.1 LTS with Android NDK r27c targeting SDK 35.
- **Why chosen over alternatives:**
  1. Original `com.arthenica:ffmpeg-kit-*` artifacts were retired and removed from Maven Central in April 2025.
  2. Unlike other community mirrors that ship `libx264`/`libx265` (GPLv3) under misleading POM metadata, inspection of `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` confirms `--enable-version3` **without `--enable-gpl`**, keeping the entire native media stack strictly **LGPL v3.0 / BSD / Permissive**.
  3. Built with dynamic shared libraries (`--enable-shared --disable-static`) and **16 KB ELF `PT_LOAD` page alignment (`0x4000`)**, compliant with Google Play Android 15+ 16 KB page-size requirements.

### Supported Android ABIs
- `arm64-v8a` (64-bit ARM — primary mobile Android devices)
- `x86_64` (64-bit x86 — Android emulators / ChromeOS)
- Note: 32-bit `armeabi-v7a` and `x86` are intentionally omitted by this upstream build to comply with Google Play 64-bit mandates and reduce APK size (~30 MB compressed AAR). On unsupported 32-bit-only hardware, `FFmpegMediaEngine` cleanly detects missing native libraries and falls back or reports unavailability honestly while pure-Kotlin/Bitmap Image conversion continues to work.

### Enabled External Codecs & Licenses inside `ffmpeg-kit-full:8.1.9`
| Codec / Library | Role in SHIFY | License | Patent / Distribution Notes |
|---|---|---|---|
| **FFmpeg 8.1 core** (`libav*`, `libsw*`) | Demux/Mux (`mp4`, `mov`, `matroska`, `webm`, `ogg`, `adts`, `mp3`, `wav`, `flac`), `aac`, `flac`, `pcm_s16le`, `mpeg4`, `bmp`, `png` | **LGPL v3.0** | Dynamically linked `.so` libraries loaded via JNI (`libffmpegkit.so`). Compatible with proprietary/Apache app code if LGPLv3 obligations are met. |
| **LAME (`libmp3lame`)** | MP3 audio encoding | **LGPL v2.0+** | Core MP3 patents expired worldwide (2017). Safe for distribution. |
| **Ogg / Vorbis / Opus** (`libogg`, `libvorbis`, `libopus`) | OGG & WEBM audio encoding/decoding | **BSD 3-Clause** | Open, royalty-free codecs. |
| **libvpx** | VP8 & VP9 video encoding (`WEBM`, `MKV`) | **BSD 3-Clause** | Open, royalty-free Google WebM codecs. |
| **libaom / dav1d** | AV1 decode/encode support | **BSD 2-Clause** | Royalty-free Alliance for Open Media codec. |
| **Cisco OpenH264 (`libopenh264`)** | Software fallback H.264 encoder when hardware `h264_mediacodec` is unavailable | **BSD 2-Clause** | **Patent Note:** H.264/AVC falls under Via LA/MPEG LA patent pools if distributed commercially at volume (>100k units/year) using embedded compiled binaries rather than Cisco's official downloadable binary. Prefer Android OS `h264_mediacodec` hardware encoding first (device OEM covers hardware codec licensing), falling back to `libopenh264` only when necessary. |
| **Kvazaar (`libkvazaar`)** | HEVC software encoder option | **BSD 3-Clause** | Same HEVC patent pool considerations apply at commercial scale; prefer hardware `hevc_mediacodec` first. |
| **soxr, libzimg, libwebp, libpng, libass, freetype, harfbuzz, fribidi, fontconfig, expat, libxml2, speex, shine, twolame, ilbc, opencore-amr, vo-amrwbenc, snappy** | Resampling, scaling, subtitles, auxiliary codecs | **LGPL / BSD / MIT / Apache-2.0 / WTFPL** | No GPL-only libraries (`x264`, `x265`, `xvid`, `vid.stab`) are included. |
| **`smart-exception-java` / `smart-exception-common`** | Transitive dependency of FFmpegKit | **MIT** | Permissive. |

### LGPL v3.0 Compliance Obligations for Distributable Releases
Because FFmpeg & LAME are dynamically linked (`.so` files inside `lib/<abi>/`):
1. Provide prominent notice in the app (accessible in Settings) stating that SHIFY uses FFmpeg and FFmpegKit licensed under LGPL v3.0, along with bundled copyright notices.
2. Preserve ability for users to relink or replace the LGPL `.so` shared libraries (`libavcodec.so`, `libavformat.so`, `libavutil.so`, `libswresample.so`, `libswscale.so`, `libavfilter.so`, `libffmpegkit.so`).
3. Provide corresponding FFmpeg/FFmpegKit build configuration (`--enable-version3 --enable-shared ...`) and link/offer to source code repository (`https://github.com/ffmpegkit-maintained/ffmpeg`).
4. Do NOT bundle `-gpl` variants (`libx264`/`libx265`) unless the entire SHIFY application is licensed and released under GPL v3.0.

---

## 2. AndroidX, Kotlin & Typography Dependencies

| Dependency | Version | License | Purpose |
|---|---|---|---|
| **Kotlin Stdlib & Coroutines** | `2.0.21` / `1.9.0` | **Apache 2.0** | Async pipelines & structured concurrency |
| **Jetpack Compose BOM & Material 3** | `2024.10.00` / `1.3.0` | **Apache 2.0** | Declarative UI & foundation |
| **Navigation Compose** | `2.8.3` | **Apache 2.0** | Single-activity navigation graph |
| **Room (`runtime`, `ktx`, `compiler`)** | `2.6.1` | **Apache 2.0** | Persistent history & conversion job queue DB |
| **WorkManager (`work-runtime-ktx`)** | `2.9.1` | **Apache 2.0** | Foreground-service background conversion execution |
| **DataStore Preferences** | `1.1.7` | **Apache 2.0** | Persistent app settings & user preferences |
| **ExifInterface** | `1.4.2` | **Apache 2.0** | Safe reading/preserving/stripping of image EXIF metadata |
| **DocumentFile** | `1.1.0` | **Apache 2.0** | SAF custom directory export (`OpenDocumentTree`) |
| **Core KTX, Core SplashScreen, Lifecycle, Activity Compose** | `1.13.1` / `1.0.1` / `2.8.6` / `1.9.3` | **Apache 2.0** | FileProvider, SplashScreen API, Edge-to-Edge, Pickers |
| **Bricolage Grotesque** (Font, `LICENSES/SIL-OFL-1.1-Bricolage-Grotesque.txt`) | Bundled TTF | **SIL OFL 1.1** | Display & body typography |
| **Space Mono** (Font, `LICENSES/SIL-OFL-1.1-Space-Mono.txt`) | Bundled TTF | **SIL OFL 1.1** | Monospace labels, pills & tabular telemetry |

---

## 3. Test-Only Dependencies (Not Shipped in APK)

| Dependency | Version | License | Purpose |
|---|---|---|---|
| **JUnit 4** | `4.13.2` | **EPL 1.0** | JVM unit testing |
| **Robolectric** | `4.16.1` | **MIT** | Offline Android Bitmap / Room / Context unit testing |
| **AndroidX Test Core, Runner, Ext JUnit & Room Testing** | `1.6.1` / `1.6.2` / `1.2.1` / `2.6.1` | **Apache 2.0** | Context, instrumentation & DB test harness |
| **Kotlinx Coroutines Test** | `1.9.0` | **Apache 2.0** | Deterministic Flow / State / Cancellation testing |

---

## 4. Distribution & Proprietary SDK Audit

- **Google Play Services / Firebase / Analytics / Ads / Crash Reporting:** **None** (0 proprietary tracking or network SDKs).
- **Network Permissions:** `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are explicitly stripped via `tools:node="remove"` in `AndroidManifest.xml`.
- **F-Droid Note:** All dependencies above are FOSS-licensed (LGPL v3.0 / LGPL v2.0+ / BSD / MIT / Apache 2.0 / EPL 1.0 / SIL OFL 1.1). Note that `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` is fetched from Maven Central as a prebuilt `.aar` containing LGPL v3.0 native `.so` binaries; main F-Droid builds require either building FFmpegKit from source inside `srclibs` or distributing signed APKs via GitHub Releases / IzzyOnDroid.
