/* #1811 經絡穴位 PWA 的 Service Worker：第一次開啟後把頁面、程式、穴位資料與人體圖存起來，離線也能查。
 * 頁面與穴位資料走「先連網、失敗用快取」，其餘（帶版本的 CSS／JS、人體圖、圖示）走「先快取」。
 * 3D 模型與貼圖採按需快取，不放進安裝時預載清單，避免拖慢初次開啟。 */
const VERSION = '{{SERVER_ASSET_QUERY}}';
const CACHE = 'meridian-v44-' + VERSION;
const JS_BASE = '{{SERVER_JS_BASE}}';
const FIGURES = ['front', 'back', 'side', 'head-front', 'head-side', 'hand-palm', 'hand-back',
  'foot-inner', 'foot-top', 'foot-outer', 'foot-sole', 'low-back', 'head-back', 'elbow-front', 'elbow-back',
  'chest-front', 'abdomen-front', 'upper-back', 'shoulder-side', 'knee-front', 'knee-medial', 'knee-back'];
const CUN_PHOTOS = ['thumb', 'middle', 'two', 'three', 'index2', 'four'];
const PRECACHE = [
  '/meridian',
  '/css/meridian-pwa.css?v=' + VERSION,
  JS_BASE + '/meridian-pwa.js',
  '/meridian-data/acupoints.json',
  '/meridian.webmanifest',
  '/meridian-icon-192.png',
  '/meridian-icon-512.png'
].concat(FIGURES.map((f) => '/meridian-data/figure-' + f + '.jpg'),
  CUN_PHOTOS.map((k) => '/meridian-data/cun-' + k + '.webp'));

self.addEventListener('install', (event) => {
  event.waitUntil(caches.open(CACHE).then((c) => c.addAll(PRECACHE)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(caches.keys()
    .then((keys) => Promise.all(keys.filter((k) => k.startsWith('meridian-') && k !== CACHE).map((k) => caches.delete(k))))
    .then(() => self.clients.claim()));
});

function networkFirst(request, key) {
  return fetch(request).then((res) => {
    if (res && res.ok) {
      const copy = res.clone();
      caches.open(CACHE).then((c) => c.put(key || request, copy));
    }
    return res;
  }).catch(() => caches.match(key || request, { ignoreSearch: !key }).then((hit) => hit || Response.error()));
}

function cacheFirst(request) {
  return caches.match(request).then((hit) => hit || fetch(request).then((res) => {
    if (res && res.ok) {
      const copy = res.clone();
      caches.open(CACHE).then((c) => c.put(request, copy));
    }
    return res;
  }));
}

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (req.mode === 'navigate') {
    if (url.pathname === '/meridian') event.respondWith(networkFirst(req, '/meridian'));
    return;
  }
  if (url.pathname === '/meridian-data/acupoints.json' || url.pathname === '/meridian-data/acupoints-3d.json') {
    event.respondWith(networkFirst(req, url.pathname));
    return;
  }
  if (url.pathname.startsWith('/meridian') || url.pathname.startsWith('/css/meridian-pwa')
      || url.pathname === JS_BASE + '/meridian-pwa.js'
      || url.pathname === JS_BASE + '/meridian-3d.js'
      || url.pathname.startsWith(JS_BASE + '/vendor/')) {
    event.respondWith(cacheFirst(req));
  }
});
