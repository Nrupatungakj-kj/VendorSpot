const SHELL_CACHE = 'vendorspot-shell-v3';
const PUBLIC_PAGES_CACHE = 'vendorspot-public-pages-v3';
const ACTIVE_CACHES = [SHELL_CACHE, PUBLIC_PAGES_CACHE];

const SHELL_ASSETS = [
  '/offline',
  '/css/style.css',
  '/js/geolocate.js',
  '/js/pwa.js',
  '/manifest.webmanifest',
  '/icons/icon-192.png',
  '/icons/icon-512.png',
  '/icons/apple-touch-icon.png'
];

const SENSITIVE_PREFIXES = [
  '/vendor',
  '/admin',
  '/inspector',
  '/assisted',
  '/volunteer',
  '/permits',
  '/files',
  '/verify',
  '/login',
  '/logout',
  '/register',
  '/dashboard',
  '/h2-console',
  '/api/'
];

const ALLOWED_PUBLIC_PATHS = ['/', '/zones', '/zones/map'];
const ALLOWED_PUBLIC_PARAMS = {
  lang: (v) => v === 'en' || v === 'kn' || v === 'hi',
  zoneId: (v) => /^[0-9]+$/.test(v),
  shift: (v) => v === 'MORNING' || v === 'EVENING'
};

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(SHELL_CACHE)
      .then((cache) => cache.addAll(SHELL_ASSETS))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(
        keys.filter((k) => !ACTIVE_CACHES.includes(k)).map((k) => caches.delete(k))
      ))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'CLEAR_AUTH_STATE') {
    event.waitUntil(
      caches.keys().then((keys) => Promise.all(
        keys.filter((k) => k !== SHELL_CACHE).map((k) => caches.delete(k))
      ))
    );
  }
});

function isSensitivePath(pathname) {
  return SENSITIVE_PREFIXES.some((prefix) => pathname === prefix || pathname.startsWith(prefix + '/') || pathname.startsWith(prefix));
}

function isCacheableStaticAsset(pathname) {
  return pathname === '/manifest.webmanifest'
    || pathname.startsWith('/css/')
    || pathname.startsWith('/js/')
    || pathname.startsWith('/icons/');
}

function isCacheablePublicPage(url) {
  if (!ALLOWED_PUBLIC_PATHS.includes(url.pathname)) {
    return false;
  }
  for (const [key, value] of url.searchParams.entries()) {
    const validator = ALLOWED_PUBLIC_PARAMS[key];
    if (!validator || !validator(value)) {
      return false;
    }
  }
  return true;
}

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') {
    return;
  }

  const url = new URL(req.url);
  if (url.origin !== self.location.origin) {
    return;
  }

  // Health check must never be cached
  if (url.pathname === '/health') {
    event.respondWith(fetch(req, { cache: 'no-store' }));
    return;
  }

  // Never cache authenticated, personal, permit, verification, or mutation routes
  if (isSensitivePath(url.pathname)) {
    event.respondWith(fetch(req, { cache: 'no-store' }));
    return;
  }

  // Cache-first only for explicitly whitelisted public static shell assets (never /offline navigation)
  if (isCacheableStaticAsset(url.pathname)) {
    event.respondWith(
      caches.match(req).then((cached) => {
        if (cached) {
          return cached;
        }
        return fetch(req).then((res) => {
          if (res && res.status === 200 && res.type === 'basic') {
            const copy = res.clone();
            caches.open(SHELL_CACHE).then((cache) => cache.put(req, copy));
          }
          return res;
        });
      })
    );
    return;
  }

  // Cacheable public HTML pages (/, /zones, /zones/map and safe query variants):
  // Network-first; store successful 200 text/html responses in PUBLIC_PAGES_CACHE;
  // serve previously cached page on offline failure, otherwise fall back to /offline.
  if (req.mode === 'navigate' && isCacheablePublicPage(url)) {
    event.respondWith(
      fetch(req, { cache: 'no-store' })
        .then((res) => {
          const contentType = res && res.headers ? (res.headers.get('content-type') || '') : '';
          const finalUrl = res && res.url ? new URL(res.url) : url;
          const isSameSafePage = !res.redirected
            || (finalUrl.origin === self.location.origin && isCacheablePublicPage(finalUrl));
          if (res && res.status === 200 && res.type === 'basic'
              && contentType.includes('text/html') && isSameSafePage) {
            const copy = res.clone();
            caches.open(PUBLIC_PAGES_CACHE).then((cache) => cache.put(req, copy));
          }
          return res;
        })
        .catch(() =>
          caches.open(PUBLIC_PAGES_CACHE)
            .then((cache) => cache.match(req))
            .then((cachedPage) => cachedPage || caches.match('/offline'))
        )
    );
    return;
  }

  // Other public HTML navigation (including /offline): ALWAYS network-first with /offline fallback.
  if (req.mode === 'navigate') {
    event.respondWith(
      fetch(req, { cache: 'no-store' }).catch(() => caches.match('/offline'))
    );
  }
});
