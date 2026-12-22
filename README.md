# IIAB Field Server

Rootless **Internet-in-a-Box** field server for Android/Termux, built for an offline
communications, telecom, electronics and emergency-reference library. No root, no
chroot, no iptables. Everything runs as the Termux app user, with nginx listening on
`http://<device-ip>:8080/`.

## What's inside

| Component | Path | Purpose |
| --- | --- | --- |
| Controller CLI | `iiab-termux/iiab-termux` | Install, start/stop, status, logs, hotspot helper |
| Supervisor | `iiab-termux/supervisor.py` | Runs nginx, Kiwix and the message board; rebuilds indexes and `status.json` |
| Message board | `iiab-termux/message_board.py` | Small local text board on loopback `:8083` |
| nginx template | `iiab-termux/nginx.conf.template` | Hardened reverse proxy + read-only file shelf |
| Portal | `iiab-termux/www/portal/` | Search-first offline portal (EVA-UI styled, animated) |
| Offline maps | `iiab-termux/www/maps/` | MapLibre + PMTiles viewer |
| Android app | `android/` | **Kotlin + Jetpack Compose** app (`com.iiab.offline`, v3.0.0) |
| App build script | `build_apk.sh` | Gradle wrapper build (`:app:assembleRelease`) |
| Installer helper | `install_apk.sh` | Opens the APK installer on the device |
| Field guide | `START-HERE.md` | Quick operator and client instructions |

## Features

- **Portal at `:8080`**: search-first home page across PDFs, guides, ZIM collections
  and tools, plus dedicated pages for comms, telecom, electronics and quick reference.
- **Kiwix at `/wiki/`** (loopback `:8081`): full-text search over curated ZIM files.
- **Files at `/files/`**: read-only static shelf served directly by nginx.
- **Messages at `/messages/`**: short local notes for devices on the same hotspot.
- **Maps at `/maps/`**: offline vector maps from local PMTiles in `data/maps`.
- **Android app (v3.0.0, Kotlin/Compose)**:
  - native Compose shell with animated EVA-UI chrome: animated grid/glow backdrop,
    shimmering hairline, amber online pulse, animated active-tab marker, live load bar;
  - bundled portal assets load instantly offline; live `/status.json` and `/catalog.json`
    replace the offline snapshot as soon as the server answers;
  - **out-of-the-box discovery**: on launch it probes `127.0.0.1:8080`, the active
    network gateway and private LAN addresses, then remembers the working server;
  - direct tabs `HOME SEARCH WIKI FILES MAPS MSGS COMMS`, EVA settings dialog with
    auto-scan, localhost shortcut, live node status and module registry;
  - PDF links open in the device's external viewer/browser; all other external URLs are
    blocked (offline-server only);
  - graceful local mode: curated guides stay usable with no server; remote modules show
    an EVA "module offline" panel with retry / settings / return-to-home;
  - adaptive amber-on-zinc launcher icon, embedded Host Grotesk font, ~6 MB release APK,
    sub-second warm/cold start on the field phone.
- **Extensibility baked in** (`android/app/src/main/assets/config.json`):
  - the header title, node label, default server, navigation tabs and module registry are
    data-driven — add a `nav` entry (`id`, `label`, `path`, `remote`) or a `modules` row
    without changing Kotlin code;
  - portal pages are shared with the Gradle build directly from
    `iiab-termux/www/portal/` (no copy step). Inside the app (`IIAB/3.0` user agent) the
    portal detects the native shell and hides its duplicate header.
- **Security hardening**:
  - private-network allowlist only (no public exposure),
  - per-IP request/connection rate limits,
  - read-only file shelf, write methods denied (`GET`/`HEAD` only where appropriate),
  - security headers (CSP, `nosniff`, `SAMEORIGIN`, no-referrer, permissions policy),
  - `robots.txt` disallow-all and `X-Robots-Tag: noindex`,
  - size- and rate-limited message board, no accounts, no external scripts.

## Deployment on the host phone (Termux)

Prerequisites: Termux with `python3`, `nginx`, `jq`, `curl`, `tar`; Kiwix binary
available under Termux; Termux:Boot for auto-start (optional).

```bash
# Copy this project into Termux, then from the project directory:
bash iiab-termux/iiab-termux install
iiab-termux start
iiab-termux status
```

The CLI self-stages the project into `$PREFIX/share/iiab-termux`. Content lives in
`/sdcard/iiab-data/{zim,files,maps}` and is indexed automatically by the supervisor.
Active content is intentionally not stored in this repository: 6 ZIMs, 33 curated
files and 2 map packages.

Hotspot notes:

- SSID `IIAB-Field` (WPA2/WPA3-Personal); the password is held by the operator and is
  not stored in the portal source.
- Android's system hotspot cannot be toggled by Termux without root. Run
  `iiab-termux hotspot` to open the Android tethering settings and enable it manually.
- For a stable AP, disable phone Wi-Fi (and mobile data if not needed) before enabling
  the hotspot; otherwise AP+STA mode can drop the AP after about a minute.
- On the host phone browse `http://127.0.0.1:8080/`; clients join `IIAB-Field` and open
  `http://<hotspot-ip>:8080/`. The rootless build uses explicit `:8080` (port 80/53
  captive-portal hijacking requires root).

## Building the Android app

The app is a standard Gradle project in `android/`:

- Kotlin 1.9.24, Jetpack Compose (BOM 2024.06.00), Material 3, AndroidX WebKit
  (`WebViewAssetLoader`), AGP 8.5.2, Gradle 8.7, `minSdk 21`, `targetSdk 34`.
- Requirements on the build machine: JDK 17 (`JAVA_HOME`) and Android SDK platform 34
  + build-tools 34.0.0 (`ANDROID_HOME`).

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build_apk.sh            # -> android/app/build/outputs/apk/release/app-release.apk
./build_apk.sh --install  # build, then adb install -r over USB
```

Signing: create `android/keystore.properties` (gitignored):

```properties
storeFile=keystore.p12
storePassword=...
keyAlias=iiab
keyPassword=...
```

Place the existing `keystore.p12` beside it. **Do not commit the keystore or
passwords** — the field phone's original key is kept in Termux at
`$PREFIX/share/iiab-app/build/keystore.p12`; use that same key to sign in-place
updates (`versionCode` must increase). Without `keystore.properties` the release build
falls back to debug signing.

Portal changes under `iiab-termux/www/portal/` are picked up automatically by the next
APK build (the Gradle asset source set includes that folder). On the phone, re-run
`iiab-termux install` or copy the portal directory into
`$PREFIX/share/iiab-termux/www/portal/` and bump `CACHE` in `sw.js` when CSS/JS changes.

### Project layout (Android app)

```
android/app/src/main/
  java/com/iiab/offline/
    MainActivity.kt        # Compose host activity
    AppConfig.kt           # config.json loader + server URL normalization
    ServerProbe.kt         # /status.json probe and LAN/gateway auto-discovery
    ui/Theme.kt            # EVA-UI tokens (zinc/amber, zero radius, Host Grotesk)
    ui/IiabApp.kt          # shell, header, tabs, banners, offline panel, settings
    ui/WebViewHost.kt      # asset loader, remote routing, PDF handoff, JS bridge
  assets/config.json       # data-driven nav + module registry
  assets/catalog.json      # bundled offline catalog snapshot
  res/font/host_grotesk.ttf
  res/mipmap-*             # adaptive amber layers icon
```

## Repository content policy

This repo contains source, portal assets and build scripts only. Excluded from Git:

- ZIM archives, PDFs/guides, map PMTiles and other `iiab-data` content,
- runtime-generated `catalog.json`, logs, caches and PID files,
- APKs, signing keystores/keys (`*.p12`, `*.pem`, `*.apk`), `keystore.properties`,
- local server state (`~/.iiab-termux`), Gradle build caches.

## License / use

Internal field-server project. If you redeploy it, replace the bundled maps, guides
and any shared credentials with your own, and keep it reachable only on private
hotspot/LAN networks.
