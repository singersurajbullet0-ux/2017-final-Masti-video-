// Masti Video service worker: keeps the app shell & cached avatars/thumbnails available offline
// after closing and reopening the app, while always using fresh network responses when online.
const APP_SHELL_CACHE = 'masti-app-shell-v1';
const MEDIA_THUMB_CACHE = 'masti-media-thumbs-v1';

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(APP_SHELL_CACHE)
      .then((cache) => cache.addAll(['/', '/index.html', '/manifest.json']).catch(() => {}))
      .finally(() => self.skipWaiting()),
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(
          keys
            .filter(
              (k) =>
                k.startsWith('masti-app-shell-') &&
                k !== APP_SHELL_CACHE &&
                k !== MEDIA_THUMB_CACHE,
            )
            .map((k) => caches.delete(k)),
        ),
      )
      .then(() => self.clients.claim()),
  );
});

const isImageAssetRequest = (request, url) => {
  if (request.destination === 'image') return true;
  return /\.(png|jpe?g|webp|gif|svg|ico)(\?|$)/i.test(url.pathname);
};

const isStaticAppAsset = (url) => {
  if (url.origin !== self.location.origin) return false;
  if (url.pathname.startsWith('/api/')) return false;
  return (
    url.pathname === '/' ||
    url.pathname === '/index.html' ||
    url.pathname === '/manifest.json' ||
    /\.(js|mjs|css|html|json|woff2?|ttf|otf|png|jpe?g|webp|svg|ico)(\?|$)/i.test(url.pathname)
  );
};

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (!request || request.method !== 'GET') return;
  if (request.headers.has('range')) return;

  let url;
  try {
    url = new URL(request.url);
  } catch {
    return;
  }

  if (url.protocol !== 'http:' && url.protocol !== 'https:') return;

  // Never intercept API JSON/stream endpoints or video files (handled by Masti disk videoCache)
  if (
    url.pathname.startsWith('/api/') ||
    /\.(mp4|m3u8|ts|webm|mov|mp3|m4a|aac)(\?|$)/i.test(url.pathname)
  ) {
    return;
  }

  // Navigation & same-origin app bundle: Network-first when online, cached app-shell when offline
  if (request.mode === 'navigate' || isStaticAppAsset(url)) {
    event.respondWith(
      fetch(request)
        .then((res) => {
          if (res && res.ok && res.type !== 'opaque') {
            const copy = res.clone();
            caches.open(APP_SHELL_CACHE).then((c) => c.put(request, copy)).catch(() => {});
          }
          return res;
        })
        .catch(async () => {
          const cache = await caches.open(APP_SHELL_CACHE);
          const cached = await cache.match(request);
          if (cached) return cached;
          if (request.mode === 'navigate') {
            return (await cache.match('/index.html')) || (await cache.match('/')) || Response.error();
          }
          return Response.error();
        }),
    );
    return;
  }

  // Creator avatars & video thumbnails: serve network and cache for offline reopen
  if (isImageAssetRequest(request, url)) {
    event.respondWith(
      caches.open(MEDIA_THUMB_CACHE).then(async (cache) => {
        const cached = await cache.match(request);
        const networkPromise = fetch(request)
          .then((res) => {
            if (res && (res.ok || res.type === 'opaque')) {
              cache.put(request, res.clone()).catch(() => {});
            }
            return res;
          })
          .catch(() => null);

        if (cached) {
          event.waitUntil(networkPromise);
          return cached;
        }
        const net = await networkPromise;
        return net || Response.error();
      }),
    );
  }
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const payload = event.notification.data || {};
  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((clientList) => {
      for (const client of clientList) {
        if ('focus' in client) {
          client.focus();
          client.postMessage({ type: 'masti:notification_click', payload });
          return;
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow('/').then((win) => {
          if (win && win.postMessage) {
            setTimeout(() => {
              try {
                win.postMessage({ type: 'masti:notification_click', payload });
              } catch {}
            }, 900);
          }
        });
      }
    }),
  );
});

