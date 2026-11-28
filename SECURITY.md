# Security Policy

## Threat Model & Offline Guarantee

SHIFY is designed as a 100% offline Android utility:

- Declares **no** `android.permission.INTERNET` and **no** `android.permission.ACCESS_NETWORK_STATE` (`tools:node="remove"` enforced at manifest merge).
- Includes **zero** analytics, crash-reporting, telemetry, or remote update SDKs.
- Sanitizes inbound `DISPLAY_NAME` values, blocks private `file://` data/cache paths, enforces Storage Access Framework & Scoped Storage (`MediaStore`) boundaries, and never mutates original source files.

## Reporting a Vulnerability

Please **do not** open a public GitHub Issue for security vulnerabilities (for example: path traversal, malformed media parser crashes, or URI permission bypasses).

Instead, please use GitHub's **Private Vulnerability Reporting** ("Security" -> "Advisories" -> "Report a vulnerability") on this repository once public, or contact the repository maintainer privately via GitHub.

Include:
- Affected version (`versionName` / `versionCode` / commit hash)
- Android API level and device ABI (`arm64-v8a` / `x86_64`)
- Minimal reproduction steps or sample input file details
