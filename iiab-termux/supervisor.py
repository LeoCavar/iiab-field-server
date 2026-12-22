#!/usr/bin/env python3
"""iiab-termux supervisor.

Runs and supervises nginx, kiwix-serve and the local message board as the
Termux user. Rebuilds the ZIM, PMTiles and portal catalog indexes
and publishes status.json for the portal.

No root, no chroot, no mount namespaces, no iptables.
"""

import datetime
import glob
import json
import os
import shutil
import signal
import socket
import subprocess
import sys
import time
import urllib.parse

PREFIX = os.environ.get("PREFIX", "/data/data/com.termux/files/usr")
HOME = os.environ.get("HOME", "/data/data/com.termux/files/home")
SHARE = os.environ.get("IIAB_SHARE", os.path.join(PREFIX, "share", "iiab-termux"))
STATE = os.environ.get("IIAB_STATE_DIR", os.path.join(HOME, ".iiab-termux"))
LOG_DIR = os.path.join(STATE, "logs")
RUN_DIR = os.path.join(STATE, "run")
PID_FILE = os.path.join(RUN_DIR, "supervisor.pid")
CONF = os.path.join(STATE, "config.json")
NGINX_CONF = os.path.join(STATE, "nginx.conf")
LIBRARY = os.path.join(STATE, "zim", "library.xml")
PORTAL_DIR = os.path.join(SHARE, "www", "portal")
MAPS_WEB = os.path.join(SHARE, "www", "maps")
STATUS_JSON = os.path.join(PORTAL_DIR, "status.json")
CATALOG_JSON = os.path.join(PORTAL_DIR, "catalog.json")
CATALOG_META = os.path.join(PORTAL_DIR, "catalog-meta.json")
MAPS_JSON = os.path.join(MAPS_WEB, "maps.json")
VERSION = "2026.12.21-field"

NGINX = os.path.join(PREFIX, "bin", "nginx")
KIWIX = os.path.join(PREFIX, "bin", "kiwix-serve")
MANAGE = os.path.join(PREFIX, "bin", "kiwix-manage")

RUNNING = True
PROCS = {}
ZIM_SIG = None
CATALOG_LAST = None
CATALOG_SIG = None


def log(message):
    stamp = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    line = "[%s] %s\n" % (stamp, message)
    try:
        with open(os.path.join(LOG_DIR, "supervisor.log"), "a") as fh:
            fh.write(line)
    except OSError:
        pass
    sys.stderr.write(line)


def load_config():
    defaults = {
        "http_port": 8080,
        "kiwix_port": 8081,
        "filebrowser_port": 8082,
        "data_dir": "/sdcard/iiab-data",
        "captive": True,
    }
    try:
        with open(CONF) as fh:
            defaults.update(json.load(fh))
    except Exception as exc:
        log("could not read config (%s); using defaults" % exc)
    return defaults


CFG = load_config()
DATA = CFG.get("data_dir", "/sdcard/iiab-data")


def empty_library(path):
    with open(path, "w") as fh:
        fh.write('<?xml version="1.0" encoding="UTF-8"?>\n')
        fh.write('<library version="20110515">\n</library>\n')


def kiwix_flags():
    """Only pass flags the installed kiwix-serve actually supports."""
    try:
        res = subprocess.run([KIWIX, "--help"], stdout=subprocess.PIPE,
                             stderr=subprocess.STDOUT, timeout=15)
        help_text = res.stdout.decode("utf-8", "replace")
    except Exception:
        help_text = ""
    args = ["--port=%s" % CFG.get("kiwix_port", 8081)]
    if "--urlRootLocation" in help_text:
        args.append("--urlRootLocation=/wiki")
    if "--address" in help_text:
        args.append("--address=127.0.0.1")
    if "--threads" in help_text:
        args.append("--threads=2")
    if "--library" in help_text or " -l " in help_text:
        args.extend(["-l", LIBRARY])
    else:
        args.append(LIBRARY)
    return args


def init_services():
    os.makedirs(os.path.join(DATA, "zim"), exist_ok=True)
    os.makedirs(os.path.join(DATA, "files"), exist_ok=True)
    os.makedirs(os.path.join(DATA, "maps"), exist_ok=True)
    os.makedirs(os.path.dirname(LIBRARY), exist_ok=True)
    os.makedirs(PORTAL_DIR, exist_ok=True)
    os.makedirs(MAPS_WEB, exist_ok=True)

    if not os.path.exists(LIBRARY) or os.path.getsize(LIBRARY) == 0:
        empty_library(LIBRARY)

    specs = {
        "nginx": {
            "cmd": [NGINX, "-c", NGINX_CONF, "-p", PREFIX],
            "log": os.path.join(LOG_DIR, "nginx-error.log"),
        },
        "kiwix": {
            "cmd": [KIWIX] + kiwix_flags(),
            "log": os.path.join(LOG_DIR, "kiwix.log"),
        },
        "messages": {
            "cmd": [sys.executable, os.path.join(SHARE, "message_board.py")],
            "log": os.path.join(LOG_DIR, "messages.log"),
        },
    }
    for name, spec in specs.items():
        if not os.path.exists(spec["cmd"][0]):
            log("%s binary missing: %s" % (name, spec["cmd"][0]))
        PROCS[name] = {"spec": spec, "proc": None, "fails": 0}


def launch(name):
    rec = PROCS[name]
    try:
        logfile = open(rec["spec"]["log"], "ab")
    except OSError as exc:
        log("cannot open log for %s: %s" % (name, exc))
        return
    try:
        proc = subprocess.Popen(rec["spec"]["cmd"], stdout=logfile,
                                stderr=subprocess.STDOUT, cwd=STATE)
        rec["proc"] = proc
        rec["logfile"] = logfile
        rec["fails"] = 0
        pidfile = os.path.join(RUN_DIR, name + ".pid")
        with open(pidfile, "w") as fh:
            fh.write(str(proc.pid))
        log("started %s (pid %d)" % (name, proc.pid))
    except Exception as exc:
        logfile.close()
        log("failed to start %s: %s" % (name, exc))


def stop_process(name, timeout=10):
    rec = PROCS.get(name)
    if not rec or rec.get("proc") is None:
        return
    proc = rec["proc"]
    if proc.poll() is None:
        try:
            proc.terminate()
        except Exception:
            pass
        deadline = time.time() + timeout
        while proc.poll() is None and time.time() < deadline:
            time.sleep(0.2)
        if proc.poll() is None:
            try:
                proc.kill()
            except Exception:
                pass
    try:
        rec["logfile"].close()
    except Exception:
        pass
    rec["proc"] = None
    try:
        os.remove(os.path.join(RUN_DIR, name + ".pid"))
    except OSError:
        pass


def restart_service(name):
    stop_process(name)
    launch(name)


def zim_signature():
    result = []
    for path in sorted(glob.glob(os.path.join(DATA, "zim", "*.zim"))):
        if os.path.exists(path + ".aria2"):
            continue
        try:
            st = os.stat(path)
            result.append((path, st.st_size, int(st.st_mtime)))
        except OSError:
            continue
    return result


def sync_zim():
    global ZIM_SIG
    signature = zim_signature()
    same = (signature == ZIM_SIG and os.path.exists(LIBRARY)
            and os.path.getsize(LIBRARY) > 0)
    if same:
        return
    tmp = LIBRARY + ".tmp"
    try:
        if os.path.exists(tmp):
            os.remove(tmp)
        for path, _, _ in signature:
            res = subprocess.run([MANAGE, tmp, "add", path],
                                 stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            if res.returncode != 0:
                log("kiwix-manage rejected %s: %s" % (
                    os.path.basename(path),
                    res.stdout.decode("utf-8", "replace").strip()[:200]))
        if not os.path.exists(tmp) or os.path.getsize(tmp) == 0:
            empty_library(tmp)
        os.replace(tmp, LIBRARY)
        ZIM_SIG = signature
        log("ZIM library rebuilt: %d archive(s)" % len(signature))
        if PROCS.get("kiwix", {}).get("proc") is not None:
            restart_service("kiwix")
    except Exception as exc:
        log("ZIM sync failed: %s" % exc)


def sync_maps():
    maps = []
    for path in sorted(glob.glob(os.path.join(DATA, "maps", "*.pmtiles"))):
        try:
            st = os.stat(path)
        except OSError:
            continue
        name = os.path.splitext(os.path.basename(path))[0]
        maps.append({
            "name": name,
            "file": os.path.basename(path),
            "size": st.st_size,
            "mtime": int(st.st_mtime),
        })
    tmp = MAPS_JSON + ".tmp"
    try:
        with open(tmp, "w") as fh:
            json.dump(maps, fh, indent=2)
            fh.write("\n")
        os.replace(tmp, MAPS_JSON)
    except OSError as exc:
        log("maps index write failed: %s" % exc)


def load_catalog_meta():
    try:
        with open(CATALOG_META) as fh:
            data = json.load(fh)
        if isinstance(data, dict):
            return data
    except Exception as exc:
        log("catalog metadata unavailable: %s" % exc)
    return {}


def _catalog_entry(m, default_title, default_rel, url, typ, size, category):
    return {
        "id": m.get("id") or default_rel.replace("/", "-"),
        "title": m.get("title") or default_title,
        "category": m.get("category") or category,
        "type": m.get("type") or typ,
        "url": m.get("url") or url,
        "desc": m.get("desc") or "",
        "tags": m.get("tags") or [],
        "size": size,
        "order": m.get("order", 999),
    }


def sync_catalog():
    global CATALOG_LAST, CATALOG_SIG
    meta = load_catalog_meta()
    if not meta:
        return
    categories = meta.get("categories") or []
    cat_order = {c.get("id"): i for i, c in enumerate(categories)}
    items = []

    for b in meta.get("builtin") or []:
        e = _catalog_entry(b, b.get("title", "Untitled"), b.get("id", "builtin"),
                           b.get("url", "/"), b.get("type", "guide"), 0,
                           b.get("category", "field"))
        if b.get("desc"):
            e["desc"] = b["desc"]
        items.append(e)

    files_root = os.path.join(DATA, "files")
    file_meta = meta.get("files") or {}
    seen = set()
    for root, dirs, files in os.walk(files_root):
        dirs[:] = sorted(d for d in dirs if not d.startswith("."))
        for fname in sorted(files):
            if fname.startswith("."):
                continue
            full = os.path.join(root, fname)
            rel = os.path.relpath(full, files_root).replace(os.sep, "/")
            m = file_meta.get(rel)
            if m and m.get("hidden"):
                continue
            seen.add(rel)
            if m and "title" in m:
                entry_meta = m
            else:
                folder = rel.split("/", 1)[0] if "/" in rel else ""
                cat = folder if folder in ("comms", "networking", "electronics") else "field"
                stem, ext = os.path.splitext(fname)
                typ = ext.lstrip(".").lower() or "file"
                if typ == "md":
                    typ = "guide"
                entry_meta = {
                    "title": stem.replace("_", " ").replace("-", " "),
                    "category": cat,
                    "type": typ,
                    "desc": "",
                    "tags": [folder] if folder else [],
                    "order": 900,
                }
            try:
                size = os.path.getsize(full)
            except OSError:
                size = 0
            typ = entry_meta.get("type") or os.path.splitext(fname)[1].lstrip(".").lower() or "file"
            e = _catalog_entry(entry_meta, entry_meta.get("title", fname), rel,
                               "/files/" + urllib.parse.quote(rel), typ, size,
                               entry_meta.get("category", "field"))
            e["id"] = entry_meta.get("id") or "file-" + rel.replace("/", "-")
            items.append(e)
    # Keep empty folders out; metadata entries without a file are ignored.

    zim_root = os.path.join(DATA, "zim")
    zim_meta = meta.get("zim") or {}
    for path in sorted(glob.glob(os.path.join(zim_root, "*.zim"))):
        if os.path.exists(path + ".aria2"):
            continue
        base = os.path.basename(path)
        stem = base[:-4]
        m = zim_meta.get(base)
        if m and m.get("hidden"):
            continue
        if m and "title" in m:
            entry_meta = m
        else:
            entry_meta = {
                "title": stem.replace("_", " "),
                "category": "field",
                "type": "zim",
                "desc": "Offline Kiwix ZIM collection.",
                "tags": ["zim", "wiki", "library"],
                "order": 800,
            }
        try:
            size = os.path.getsize(path)
        except OSError:
            size = 0
        url = entry_meta.get("url") or ("/wiki/content/%s/" % urllib.parse.quote(stem))
        e = _catalog_entry(entry_meta, entry_meta.get("title", stem), base,
                           url, "zim", size, entry_meta.get("category", "field"))
        e["id"] = entry_meta.get("id") or "zim-" + stem
        items.append(e)

    items.sort(key=lambda x: (
        cat_order.get(x.get("category"), len(cat_order)),
        x.get("order", 999),
        x.get("title", "").lower(),
    ))
    catalog = {
        "generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "version": VERSION,
        "categories": categories,
        "items": items,
    }
    signature = json.dumps({"categories": categories, "items": items}, sort_keys=True)
    if signature == CATALOG_SIG and os.path.exists(CATALOG_JSON):
        return
    text = json.dumps(catalog, indent=2) + "\n"
    tmp = CATALOG_JSON + ".tmp"
    try:
        with open(tmp, "w") as fh:
            fh.write(text)
        os.replace(tmp, CATALOG_JSON)
        CATALOG_LAST = text
        CATALOG_SIG = signature
        log("catalog updated: %d item(s)" % len(items))
    except OSError as exc:
        log("catalog write failed: %s" % exc)


def list_ifaces():
    try:
        names = sorted(os.listdir("/sys/class/net"))
        if names:
            return names
    except Exception:
        pass
    return ["lo", "wlan0", "wlan1", "wlan2", "ap0", "softap0", "rndis0", "tun0"]


def iface_ipv4(name):
    """Read IPv4 via SIOCGIFADDR ioctl (works when Android blocks netlink)."""
    try:
        import fcntl
        import struct
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            req = struct.pack("256s", name[:15].encode("utf-8"))
            res = fcntl.ioctl(s.fileno(), 0x8915, req)
            return socket.inet_ntoa(res[20:24])
        finally:
            s.close()
    except Exception:
        return ""


def detect_network():
    ips = {}
    for name in list_ifaces():
        if name == "lo" or name.startswith(("rmnet", "ccmni", "dummy", "p2p", "rndis", "ifb", "sit", "ip6")):
            continue
        ip = iface_ipv4(name)
        if ip:
            ips[name] = ip

    hotspot = ("", "")
    wifi = ("", "")
    hotspot_candidates = []
    wifi_candidates = []
    for name, ip in ips.items():
        low = name.lower()
        if low.startswith(("wlan", "softap", "ap", "swlan")):
            # Android uses wlan0 for station and wlan1/wlan2 (or softap*) for AP.
            if low.startswith(("softap", "ap")) or (low.startswith("wlan") and low != "wlan0"):
                hotspot_candidates.append((name, ip))
            else:
                wifi_candidates.append((name, ip))
        elif low.startswith(("tun", "tailscale")):
            continue
    if hotspot_candidates:
        hotspot = sorted(hotspot_candidates)[0]
    if wifi_candidates:
        wifi = sorted(wifi_candidates)[0]
    return hotspot, wifi, ips


def detect_ip():
    hotspot, wifi, ips = detect_network()
    if hotspot[1]:
        return hotspot[1], hotspot[0]
    if wifi[1]:
        return wifi[1], wifi[0]
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.connect(("8.8.8.8", 80))
        ip = sock.getsockname()[0]
        sock.close()
        return ip, ""
    except Exception:
        return "", ""


def write_status():
    services = {}
    for name, rec in PROCS.items():
        proc = rec.get("proc")
        services[name] = "RUNNING" if proc is not None and proc.poll() is None else "STOPPED"

    zim_count = len([p for p in glob.glob(os.path.join(DATA, "zim", "*.zim"))
                     if not os.path.exists(p + ".aria2")])
    map_count = len(glob.glob(os.path.join(DATA, "maps", "*.pmtiles")))
    file_count = 0
    for _, _, files in os.walk(os.path.join(DATA, "files")):
        file_count += len([f for f in files if not f.startswith(".")])

    total = used = free = 0
    try:
        usage = shutil.disk_usage(DATA)
        total, used, free = (usage.total // 1024, usage.used // 1024, usage.free // 1024)
    except OSError:
        pass

    hotspot, wifi, ips = detect_network()
    ap_iface, ap_ip = hotspot
    wifi_iface, wifi_ip = wifi
    device_ip = ap_ip or wifi_ip
    if not device_ip:
        device_ip, ap_iface = detect_ip()
    status = {
        "generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "version": VERSION,
        "device_ip": device_ip,
        "hotspot": {"ip": ap_ip, "iface": ap_iface, "active": bool(ap_ip)},
        "wifi": {"ip": wifi_ip, "iface": wifi_iface},
        "interfaces": ips,
        "http_port": CFG.get("http_port", 8080),
        "services": services,
        "content": {"zim": zim_count, "files": file_count, "maps": map_count},
        "storage": {"total_kb": total, "used_kb": used, "free_kb": free},
        "security": {
            "local_networks_only": True,
            "rate_limit": True,
            "files_read_only": True,
            "robots_noindex": True,
        },
    }
    tmp = STATUS_JSON + ".tmp"
    try:
        with open(tmp, "w") as fh:
            json.dump(status, fh, indent=2)
            fh.write("\n")
        os.replace(tmp, STATUS_JSON)
    except OSError as exc:
        log("status write failed: %s" % exc)


def on_signal(signum, frame):
    global RUNNING
    RUNNING = False
    log("shutdown requested (signal %d)" % signum)


def shutdown():
    for name in PROCS:
        stop_process(name)
    try:
        os.remove(PID_FILE)
    except OSError:
        pass
    log("supervisor stopped")


def main():
    os.makedirs(LOG_DIR, exist_ok=True)
    os.makedirs(RUN_DIR, exist_ok=True)
    with open(PID_FILE, "w") as fh:
        fh.write(str(os.getpid()))

    signal.signal(signal.SIGTERM, on_signal)
    signal.signal(signal.SIGINT, on_signal)

    log("iiab-termux supervisor %s starting" % VERSION)
    init_services()
    sync_zim()
    sync_maps()
    sync_catalog()
    for name in PROCS:
        launch(name)
    write_status()

    last_zim = last_maps = last_status = last_catalog = time.time()
    try:
        while RUNNING:
            now = time.time()
            for name in list(PROCS):
                rec = PROCS[name]
                proc = rec.get("proc")
                if proc is not None and proc.poll() is not None:
                    rc = proc.returncode
                    rec["fails"] += 1
                    log("%s exited (rc=%s), restart %d/5" % (name, rc, rec["fails"]))
                    stop_process(name)
                    if rec["fails"] <= 5:
                        launch(name)
                    else:
                        log("%s exceeded restart limit" % name)

            if now - last_zim >= 20:
                sync_zim()
                last_zim = now
            if now - last_maps >= 20:
                sync_maps()
                last_maps = now
            if now - last_catalog >= 20:
                sync_catalog()
                last_catalog = now
            if now - last_status >= 15:
                write_status()
                last_status = now
            time.sleep(5)
    finally:
        shutdown()


if __name__ == "__main__":
    main()
