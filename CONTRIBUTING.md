# Contributing to SHIFY

Thank you for helping improve SHIFY!

## Core Principles

1. **Zero Network, Ever:** Do not add dependencies or permissions that access the internet, collect telemetry, or phone home. Keep `INTERNET` and `ACCESS_NETWORK_STATE` stripped.
2. **Honest Format Support:** Only advertise formats and codec pairs in `FormatRegistry` that are verified end-to-end by `ImageConversionEngine` or `FFmpegMediaEngine`.
3. **Preserve User Files:** Never modify or delete user source files; save outputs with `shify_converted_<name>.<ext>` and auto-number collisions (` (1)`, ` (2)`).
4. **FOSS Compatibility:** All code and dependencies must remain FOSS-compatible (no proprietary SDKs or GPLv3-only native codecs unless the project license permits).

## Local Development Setup

- **JDK:** Java 21
- **Android SDK:** `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`

Run checks locally before opening a PR:

```bash
./gradlew lint test assembleDebug
```

For R8-minified release verification:

```bash
./gradlew assembleRelease
```

## Pull Requests

- Target the `main` branch.
- Add or update unit/Robolectric tests in `app/src/test/java/com/shify/app/` for behavior changes.
- Verify CI passes (`./gradlew lint test assembleDebug`).
