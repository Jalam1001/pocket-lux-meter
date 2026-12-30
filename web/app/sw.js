// Offline copy of the web app. Network first, so an update is picked up as
// soon as the phone is online; the cached copy is used when offline.
const CACHE = "plm-web-0.2.0";
const FILES = ["./", "index.html", "app.css", "manifest.webmanifest", "lux_core.wasm", "icons/icon.svg", "icons/icon-192.png", "icons/icon-512.png",
  "js/app.js", "js/core.js", "js/csv.js", "js/samples.js", "js/graph.js", "js/sensor.js", "js/camera.js", "js/store.js"];
self.addEventListener("install", (e) => e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES)).then(() => self.skipWaiting())));
self.addEventListener("activate", (e) => e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener("fetch", (e) => {
  if (e.request.method !== "GET" || new URL(e.request.url).origin !== location.origin) return;
  e.respondWith(fetch(e.request).then(r => {
    if (r.ok) { const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); }
    return r;
  }).catch(() => caches.match(e.request, { ignoreSearch: true }).then(r => r || caches.match("index.html"))));
});
