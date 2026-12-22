#!/usr/bin/env python3
"""Offline local text board. Devices on the same hotspot can post and read notes.

No internet, no accounts, no database server. Stores JSON on /sdcard.
Hardened for local-only operation: binds loopback, limits body size and
rate-limits posts per client IP.
"""

import datetime
import http.server
import json
import os
import re
import socketserver
import threading
import time

DATA = os.environ.get("IIAB_MESSAGES", "/sdcard/iiab-data/messages.json")
PORT = int(os.environ.get("IIAB_MSG_PORT", "8083"))
BIND = os.environ.get("IIAB_MSG_BIND", "127.0.0.1")
MAX = 300
MAX_BODY = 8192
MAX_TEXT = 1000
MAX_NAME = 32
MIN_POST_INTERVAL = 3.0
MAX_POSTS_PER_10MIN = 30
LOCK = threading.Lock()
RATE = {}
CTRL_RE = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")

PAGE = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="theme-color" content="#0a0a09"><title>IIAB · Messages</title>
<style>
@font-face{font-family:"Host Grotesk";src:url("/assets/host-grotesk.woff2") format("woff2");font-weight:400 700;font-display:swap}
:root{--ground:#0a0a09;--surface:#15160f;--line:#2f3326;--ink:#faf8f9;--muted:#d6d6d5;--soft:#a9aaa8;--accent:#f0c45a;--cta:#ece8df}
*{box-sizing:border-box}
html,body{height:100%;margin:0}
body{background:var(--ground);color:var(--ink);font:400 15px/1.45 "Host Grotesk",Inter,system-ui,sans-serif;display:flex;flex-direction:column}
header{display:flex;align-items:center;gap:12px;padding:14px 18px;border-bottom:1px solid var(--line);background:var(--surface);flex:0 0 auto}
header a{color:var(--soft);font-size:13px;text-decoration:none}
header h1{font-size:16px;font-weight:600;margin:0;flex:1}
header .me{font-size:12px;color:var(--soft);border:1px solid var(--line);padding:7px 10px;background:var(--ground);max-width:150px}
#note{font-size:11px;color:var(--soft);text-align:center;padding:8px 16px;border-bottom:1px solid var(--line)}
#list{flex:1;overflow-y:auto;padding:20px 18px;display:flex;flex-direction:column;gap:14px}
.day{text-align:center;font-size:11px;color:var(--soft);letter-spacing:.08em;text-transform:uppercase;margin:4px 0}
.msg{display:flex;gap:10px;max-width:78%}
.msg.own{align-self:flex-end;flex-direction:row-reverse}
.avatar{width:32px;height:32px;flex:0 0 auto;border-radius:50%;background:#26291d;display:grid;place-items:center;font-size:12px;color:var(--accent)}
.bubble{background:var(--surface);border:1px solid var(--line);border-radius:14px;padding:10px 14px}
.msg.own .bubble{background:#2b2d1c;border-color:#4c4f31}
.who{font-size:11px;color:var(--accent);margin-bottom:3px}
.msg.own .who{text-align:right}
.body{white-space:pre-wrap;word-break:break-word;font-size:14px}
.time{font-size:10px;color:var(--soft);margin-top:5px;text-align:right}
.empty{margin:auto;text-align:center;color:var(--soft);font-size:14px}
form{display:flex;gap:10px;padding:14px 18px;border-top:1px solid var(--line);background:var(--surface);flex:0 0 auto}
input,textarea{flex:1;background:var(--ground);color:var(--ink);border:1px solid var(--line);padding:12px 14px;font:400 14px "Host Grotesk",sans-serif;resize:none;outline:none}
input:focus,textarea:focus{border-color:var(--accent)}
button{background:var(--cta);color:#040404;border:0;padding:0 20px;font:600 14px "Host Grotesk",sans-serif;cursor:pointer}
button:hover{opacity:.9}
button:disabled{opacity:.45;cursor:wait}
@media(max-width:520px){.msg{max-width:90%}form{flex-wrap:wrap}button{width:100%;padding:12px}}
</style></head><body>
<header><a href="/">←</a><h1>Local Messages</h1><input class="me" id="who" placeholder="Your name" maxlength="32"></header>
<div id="note">Visible to everyone on this hotspot. Read-only library — keep it short and civil.</div>
<div id="list"><div class="empty">No messages yet. Say hello.</div></div>
<form id="f"><textarea id="txt" rows="1" placeholder="Write a message…" maxlength="1000"></textarea><button type="submit" id="send">Send</button></form>
<script>
(function(){
 var who=document.getElementById('who'),list=document.getElementById('list'),btn=document.getElementById('send');
 try{who.value=localStorage.getItem('iiab-name')||'';}catch(e){}
 who.addEventListener('change',function(){try{localStorage.setItem('iiab-name',who.value.trim());}catch(e){}load();});
 function initials(s){return (s||'?').trim().charAt(0).toUpperCase();}
 function esc(s){var d=document.createElement('div');d.textContent=s;return d.innerHTML;}
 function load(){
  fetch('/messages/list',{cache:'no-store'}).then(function(r){return r.json();}).then(function(a){
   if(!a.length){list.innerHTML='<div class="empty">No messages yet. Say hello.</div>';return;}
   var me=who.value.trim().toLowerCase(),html='<div class="day">Conversation</div>';
   a.forEach(function(m){
    var own=m.name.trim().toLowerCase()===me&&me!=='';
    html+='<div class="msg'+(own?' own':'')+'"><div class="avatar">'+esc(initials(m.name))+'</div>'+
      '<div class="bubble"><div class="who">'+esc(m.name)+'</div><div class="body">'+esc(m.text)+'</div>'+
      '<div class="time">'+esc(m.ts)+'</div></div></div>';
   });
   list.innerHTML=html;list.scrollTop=list.scrollHeight;
  }).catch(function(){list.innerHTML='<div class="empty">Board unavailable</div>';});
 }
 document.getElementById('f').onsubmit=function(e){
  e.preventDefault();
  var name=who.value.trim()||'anonymous',text=document.getElementById('txt').value.trim();
  if(!text)return;
  try{localStorage.setItem('iiab-name',name);}catch(e){}
  btn.disabled=true;
  fetch('/messages/send',{method:'POST',headers:{'Content-Type':'application/json'},
   body:JSON.stringify({name:name,text:text})}).then(function(r){
    if(r.status===429){document.getElementById('note').textContent='Slow down — wait a few seconds between posts.';return;}
    if(!r.ok){document.getElementById('note').textContent='Message could not be sent.';return;}
    document.getElementById('note').textContent='Visible to everyone on this hotspot. Read-only library — keep it short and civil.';
    document.getElementById('txt').value='';load();
  }).catch(function(){
   document.getElementById('note').textContent='Message could not be sent. Board unavailable.';
  }).then(function(){btn.disabled=false;});
 };
 load();setInterval(load,8000);
})();
</script></body></html>"""


def clean_text(value, limit):
    if not isinstance(value, str):
        value = str(value or "")
    value = CTRL_RE.sub("", value.replace("\r\n", "\n"))
    return value.strip()[:limit]


def read_messages():
    try:
        with open(DATA, "r") as fh:
            data = json.load(fh)
        return data if isinstance(data, list) else []
    except Exception:
        return []


def write_messages(items):
    os.makedirs(os.path.dirname(DATA), exist_ok=True)
    tmp = DATA + ".tmp"
    with open(tmp, "w") as fh:
        json.dump(items[-MAX:], fh)
    os.replace(tmp, DATA)


def allow_post(ip):
    now = time.monotonic()
    stamps = [t for t in RATE.get(ip, []) if now - t < 600]
    if stamps and now - stamps[-1] < MIN_POST_INTERVAL:
        RATE[ip] = stamps
        return False
    if len(stamps) >= MAX_POSTS_PER_10MIN:
        RATE[ip] = stamps
        return False
    stamps.append(now)
    RATE[ip] = stamps
    if len(RATE) > 500:
        for key in list(RATE):
            if not RATE[key] or now - RATE[key][-1] > 600:
                RATE.pop(key, None)
    return True


class Handler(http.server.BaseHTTPRequestHandler):
    server_version = "IIAB"
    sys_version = ""

    def _send(self, code, body, ctype, extra=None):
        data = body.encode("utf-8") if isinstance(body, str) else body
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Frame-Options", "SAMEORIGIN")
        self.send_header("Referrer-Policy", "no-referrer")
        if extra:
            for k, v in extra.items():
                self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    def client_ip(self):
        peer = self.client_address[0] if self.client_address else ""
        if peer in ("127.0.0.1", "::1"):
            real = self.headers.get("X-Real-IP", "").strip()
            if real:
                return real[:64]
            fwd = self.headers.get("X-Forwarded-For", "").split(",")[0].strip()
            if fwd:
                return fwd[:64]
        return peer

    def do_GET(self):
        path = self.path.split("?")[0]
        if path in ("/", "/messages", "/messages/"):
            self._send(200, PAGE, "text/html; charset=utf-8")
        elif path == "/messages/list":
            self._send(200, json.dumps(read_messages()), "application/json; charset=utf-8")
        else:
            self._send(404, "not found", "text/plain; charset=utf-8")

    def do_POST(self):
        if self.path.split("?")[0] != "/messages/send":
            self._send(404, "not found", "text/plain; charset=utf-8")
            return
        ctype = (self.headers.get("Content-Type") or "").split(";")[0].strip().lower()
        if ctype != "application/json":
            self._send(415, "application/json required", "text/plain; charset=utf-8")
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            self._send(400, "bad length", "text/plain; charset=utf-8")
            return
        if length <= 0 or length > MAX_BODY:
            self._send(413, "message too large", "text/plain; charset=utf-8")
            return
        try:
            payload = json.loads(self.rfile.read(length).decode("utf-8"))
            if not isinstance(payload, dict):
                raise ValueError("not an object")
            name = clean_text(payload.get("name", "anonymous"), MAX_NAME) or "anonymous"
            text = clean_text(payload.get("text", ""), MAX_TEXT)
        except Exception:
            self._send(400, "bad request", "text/plain; charset=utf-8")
            return
        if not text:
            self._send(400, "empty message", "text/plain; charset=utf-8")
            return
        if not allow_post(self.client_ip()):
            self._send(429, "rate limited", "text/plain; charset=utf-8",
                       {"Retry-After": "3"})
            return
        with LOCK:
            items = read_messages()
            items.append({
                "ts": datetime.datetime.now().strftime("%Y-%m-%d %H:%M"),
                "name": name,
                "text": text,
            })
            try:
                write_messages(items)
            except Exception:
                self._send(500, "write failed", "text/plain; charset=utf-8")
                return
        self._send(200, "ok", "text/plain; charset=utf-8")

    def log_message(self, fmt, *args):
        pass


class Server(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True
    request_queue_size = 64


if __name__ == "__main__":
    Server((BIND, PORT), Handler).serve_forever()
