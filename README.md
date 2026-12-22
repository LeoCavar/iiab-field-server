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
| Portal | `iiab-termux/www/portal/` | Search-first offline portal (EVA-UI styled) |
| Offline maps | `iiab-termux/www/maps/` | MapLibre + PMTiles viewer |
| Android app build | `build_apk.sh` | Builds `com.iiab.offline` APK (`versionName 2.2`, `versionCode 4`) |
| Installer helper | `install_apk.sh` | Copies and opens the APK installer on the device |
| Field guide | `START-HERE.md` | Quick operator and client instructions |

## Features

- **Portal at `:8080`**: search-first home page across PDFs, guides, ZIM collections
  and tools, plus dedicated pages for comms, telecom, electronics and quick reference.
- **Kiwix at `/wiki/`** (loopback `:8081`): full-text search over curated ZIM files.
- **Files at `/files/`**: read-only static shelf served directly by nginx.
- **Messages at `/messages/`**: short local notes for devices on the same hotspot.
- **Maps at `/maps/`**: offline vector maps from local PMTiles in `data/maps`.
- **Android app**: EVA-UI native shell (uppercase tracked tabs `HOME SEARCH WIKI FILES MAPS MSGS COMMS ⚙`
  with amber active marker, hairline rules, EVA-styled settings dialog and adaptive amber-on-zinc launcher icon),
  configurable server URL, PDF external-viewer handling.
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

The build script expects an Android build toolchain (`aapt`, `javac`, `d8`,
`apksigner`, `android.jar`, `openssl`) in Termux and writes:

- `~/iiab-offline.apk`
- `/sdcard/iiab-offline.apk`
- `/sdcard/Download/iiab-offline.apk`

```bash
bash build_apk.sh
bash install_apk.sh
```

The script creates `build/keystore.p12` on first run if none exists. **Do not commit
the generated keystore or signing keys** — keep the phone's keystore to be able to
sign in-place updates of the installed app.

## Repository content policy

This repo contains source, portal assets and build scripts only. Excluded from Git:

- ZIM archives, PDFs/guides, map PMTiles and other `iiab-data` content,
- runtime-generated `catalog.json`, logs, caches and PID files,
- APKs, signing keystores/keys (`*.p12`, `*.pem`, `*.apk`),
- local server state (`~/.iiab-termux`).

## License / use

Internal field-server project. If you redeploy it, replace the bundled maps, guides
and any shared credentials with your own, and keep it reachable only on private
hotspot/LAN networks.
