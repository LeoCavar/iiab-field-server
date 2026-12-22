# Start Here — IIAB Field Server

This phone runs a small, curated offline library for field communications, telecom/networking, electronics and emergency reference. It needs no internet.

## 1. Join the hotspot

1. On your phone/laptop, join the Wi-Fi network **IIAB-Field** (WPA2/WPA3). Ask the operator for the password.
2. Open a browser and go to **http://<hotspot-ip>:8080/** — the IP is shown on the host phone's home page and with `iiab-termux status`.
3. On the host phone itself, **http://127.0.0.1:8080/** also works.

## 2. What is here

- **Search-first home page** (`/`) — search all curated PDFs, guides, ZIM collections and tools by title, topic and tag.
- **Field & Emergency Comms** (`/comms.html`) — Meshtastic/LoRa, AREDN Wi-Fi mesh, PMR446/GMRS/ham, antennas, repeaters, procedures, comms plan.
- **Telecom & Networking** (`/telecom.html`) — IP/subnets, routing, DNS/DHCP, Wi-Fi/mesh, VoIP/SIP/PBX, radio fundamentals.
- **Electronics & Power** (`/electronics.html`) — circuits, repair, soldering, solar/batteries, Arduino/ESP32/Raspberry Pi, SDR.
- **Field Quick Reference** (`/quickref.html`) — first ten minutes, medical/water, radio/network/electronics cheat sheets and local notes.
- **Wiki** (`/wiki/`) — Kiwix full-text search over the small ZIM collections stored on this phone (water, knots, field medicine, food preparation, post-disaster, military medicine).
- **Files** (`/files/`) — read-only shelf of curated PDFs, RFCs and guides.
- **Maps** (`/maps/`) — offline Croatia and Europe maps and terrain.
- **Messages** (`/messages/`) — small local text board for devices on this hotspot. Keep messages short and civil.

## 3. IIAB Offline app

The home-screen app (`com.iiab.offline`, v3.0.0 — Kotlin + Jetpack Compose) opens this portal with a flashier native EVA-UI shell: animated amber/zinc chrome, native tabs **HOME, SEARCH, WIKI, FILES, MAPS, MSGS, COMMS**, and a live status pill (tap it for **Settings**). The bundled guides, search and catalog work immediately even with no server; Wiki, Files, Maps and Messages connect to the field server.

- **First launch is automatic.** The app probes `127.0.0.1:8080`, the Wi-Fi gateway and private LAN addresses, then remembers the working server. On the **host phone**, it links to `http://127.0.0.1:8080/` by itself.
- On **client phones**, join **IIAB-Field** first; if auto-discovery does not find the host, tap the status pill (**LINK ONLINE / LOCAL MODE**), enter the host's hotspot address (for example `http://172.21.42.117:8080/` — use the address actually shown on the host), or tap **AUTO**, then **SAVE & CONNECT**.
- If the server is unreachable, bundled guides stay usable in **LOCAL MODE**; remote tabs show a **MODULE / OFFLINE** panel with **RETRY LINK**, **SETTINGS** and **RETURN TO LOCAL HOME**.
- PDFs open in the device's PDF viewer or browser. Quick Ref and the other field guides are linked from the portal home page and catalog.

## 4. Host phone notes

- Start/stop: `iiab-termux start|stop|restart|status|logs|hotspot`
- Boot: Termux:Boot runs `~/.termux/boot/start`, which starts the services and takes a wake lock.
- Hotspot: Android's hotspot must be switched on in Settings (the helper `iiab-termux hotspot` opens the right screen). For stability, turn off the phone's Wi-Fi (and mobile data if not needed) before enabling the hotspot, otherwise AP+STA mode can make it stop after about a minute.
- Content lives in `/sdcard/iiab-data/{zim,files,maps}`; the catalog rebuilds automatically.
- Security: local/private networks only, rate-limited, read-only file shelf, no external scripts or analytics, `robots.txt` blocks indexing. Do not expose the server to the public internet.
