const CACHE_NAME = "hushpod-web-shell-v17";
const SHELL_ASSETS = [
  "./",
  "./index.html",
  "./manifest.webmanifest",
  "./icon.svg",
  "./fonts/google_sans_flex.woff2",
  "./fonts/google_sans_code.woff2",
  "./sounds/quack.wav",
  "./sounds/drop.wav",
  "./sounds/glass.wav",
  "./sounds/pluck.wav",
  "./sounds/drum.wav",
  "./sounds/dial.wav",
  "./sounds/static.wav",
  "./sounds/chord.wav",
  "./src/crypto.js",
  "./src/keyStore.js",
  "./src/qr.js",
  "./src/syncLoop.js",
  "./src/labels.js",
  "./src/device.js",
  "./src/loadCheck.js",
  "./src/library.js",
  "./src/theme.js",
  "./src/showNotes.js",
  "./src/ui.js",
  "./src/matcherWorker.js",
  "./src/audioMatch.js",
  "./src/alignment.js",
  "./src/mp3Frames.js",
  "./src/episodeLoader.js",
  "./src/playerController.js",
  "./src/popout.js",
  "./src/pairingLink.js",
  "./src/feed.js",
  "./src/api.js",
  "./src/audioEngine.js",
  "./src/muteSounds.js",
  "./src/transcript.js",
  "./src/webScan.js",
  "./src/wordFilter.js",
  "./src/app.js",
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(SHELL_ASSETS))
  );
  self.skipWaiting();
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

self.addEventListener("fetch", (event) => {
  const url = new URL(event.request.url);
  // Never cache API calls, R2 blobs, or non-GET requests.
  if (event.request.method !== "GET" || url.pathname.startsWith("/v1/")) {
    return;
  }
  if (url.origin !== self.location.origin) {
    return;
  }
  event.respondWith(
    caches.match(event.request).then((cached) => {
      const network = fetch(event.request)
        .then((resp) => {
          if (resp.ok) {
            const copy = resp.clone();
            caches.open(CACHE_NAME).then((c) => c.put(event.request, copy));
          }
          return resp;
        })
        .catch(() => cached);
      return cached || network;
    })
  );
});
