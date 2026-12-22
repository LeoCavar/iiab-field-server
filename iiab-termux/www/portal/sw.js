/* Offline shell for the IIAB portal and home-screen app.
   Cache only the static shell; never cache live status or content. */
var CACHE = 'iiab-shell-v3';
var ASSETS = [
  './', './index.html', './library.html', './comms.html', './telecom.html',
  './electronics.html', './quickref.html', './files.html', './icon.svg', './icon-192.png',
  './icon-512.png', './manifest.webmanifest', './robots.txt',
  './catalog-meta.json', './assets/eva-ui.css', './assets/host-grotesk.woff2'
];
self.addEventListener('install', function (e) {
  e.waitUntil(caches.open(CACHE).then(function (c) {
    return Promise.all(ASSETS.map(function (u) {
      return c.add(u).catch(function () {});
    }));
  }).then(function () { return self.skipWaiting(); }));
});
self.addEventListener('activate', function (e) {
  e.waitUntil(caches.keys().then(function (keys) {
    return Promise.all(keys.filter(function (k) { return k !== CACHE; }).map(function (k) {
      return caches.delete(k);
    }));
  }).then(function () { return self.clients.claim(); }));
});
self.addEventListener('fetch', function (e) {
  var url = new URL(e.request.url);
  if (e.request.method !== 'GET' || url.origin !== self.location.origin) return;
  var p = url.pathname;
  if (p.indexOf('/wiki/') === 0 || p.indexOf('/files/') === 0 ||
      p.indexOf('/maps/') === 0 || p.indexOf('/messages/') === 0 ||
      p === '/status.json' || p === '/catalog.json' || p === '/healthz') return;
  e.respondWith(fetch(e.request).then(function (res) {
    if (res && res.status === 200 && res.type === 'basic') {
      var copy = res.clone();
      caches.open(CACHE).then(function (c) { c.put(e.request, copy); });
    }
    return res;
  }).catch(function () {
    return caches.match(e.request).then(function (hit) {
      if (hit) return hit;
      if (e.request.mode === 'navigate') return caches.match('./index.html');
      return new Response('Offline', {status: 503, statusText: 'Offline'});
    });
  }));
});
