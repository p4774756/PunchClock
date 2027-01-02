/* #1811 經絡穴位 PWA 的 Service Worker：第一次開啟後把頁面、程式、穴位資料與人體圖存起來，離線也能查。
 * 頁面與穴位資料走「先連網、失敗用快取」，其餘（帶版本的 CSS／JS、同身寸照片、圖示）走「先快取」。
 * 2D 平面照片詳情頁與神經分頁已移除，原本只有它們使用的人體圖不再預先快取。
 * 3D 模型與貼圖採按需快取，不放進安裝時預載清單，避免拖慢初次開啟。
 * 帶版本號的 3D 模型與貼圖另存獨立的 MODEL_CACHE（跟著模型版本走），前端改版升 CACHE 時不會被清掉；
 * 只有換模型版本（例如 v14 → v15）才會刪除舊的模型快取。 */
const VERSION = '{{SERVER_ASSET_QUERY}}';
const CACHE = 'meridian-v110-' + VERSION;
const MODEL_CACHE = 'meridian-model-v19';
const JS_BASE = '{{SERVER_JS_BASE}}';
const CUN_PHOTOS = ['thumb', 'middle', 'two', 'three', 'index2', 'four'];
const PRECACHE = [
  '/meridian',
  '/css/meridian-pwa.css?v=' + VERSION,
  JS_BASE + '/meridian-pwa.js',
  JS_BASE + '/meridian-stale-module.js',
  JS_BASE + '/meridian-qigong-glossary.js',
  JS_BASE + '/meridian-picker.js',
  JS_BASE + '/meridian-3d.js',
  JS_BASE + '/meridian-garments.js',
  JS_BASE + '/meridian-outfits.js',
  JS_BASE + '/vendor/three.module.min.js',
  JS_BASE + '/vendor/GLTFLoader.js',
  JS_BASE + '/vendor/BufferGeometryUtils.js',
  '/meridian-data/acupoints.json',
  '/meridian-data/acupoints-3d.json',
  '/meridian-data/acupoints-3d-skin-v16.json',
  '/meridian-apple-touch-icon.png',
  '/meridian.webmanifest',
  '/meridian-icon-192.png',
  '/meridian-icon-512.png'
].concat(CUN_PHOTOS.map((k) => '/meridian-data/cun-' + k + '.webp'));

/** 帶版本號的 3D 模型本體與它的外部貼圖（不含授權說明文字與穴位座標 JSON）。 */
function isModelAsset(pathname) {
  return /^\/meridian-data\/model\/(?:meridian-white-bikini-v\d+(?:\.glb|\/[^/]+\.(?:webp|png|jpe?g))|anatomy-[a-z0-9-]+-v\d+\.glb)$/i.test(pathname);
}

self.addEventListener('install', (event) => {
  event.waitUntil(caches.open(CACHE).then((c) => c.addAll(PRECACHE)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(caches.keys()
    .then((keys) => Promise.all(keys
      .filter((k) => k.startsWith('meridian-') && k !== CACHE && k !== MODEL_CACHE)
      .map((k) => caches.delete(k))))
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

function cacheFirst(request, cacheName) {
  const bucket = cacheName || CACHE;
  return caches.open(bucket).then((c) => c.match(request)).then((hit) => hit || fetch(request).then((res) => {
    if (res && res.ok) {
      const copy = res.clone();
      caches.open(bucket).then((c) => c.put(request, copy));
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
  if (url.pathname === '/meridian-data/acupoints.json' || url.pathname === '/meridian-data/acupoints-3d.json'
      || url.pathname === '/meridian-data/acupoints-3d-skin-v16.json') {
    event.respondWith(networkFirst(req, url.pathname));
    return;
  }
  if (isModelAsset(url.pathname)) {
    event.respondWith(cacheFirst(req, MODEL_CACHE));
    return;
  }
  if (url.pathname.startsWith('/meridian') || url.pathname.startsWith('/css/meridian-pwa')
      || url.pathname === JS_BASE + '/meridian-pwa.js'
      || url.pathname === JS_BASE + '/meridian-stale-module.js'
      || url.pathname === JS_BASE + '/meridian-qigong-glossary.js'
      || url.pathname === JS_BASE + '/meridian-picker.js'
      || url.pathname === JS_BASE + '/meridian-3d.js'
      || url.pathname === JS_BASE + '/meridian-garments.js'
      || url.pathname === JS_BASE + '/meridian-outfits.js'
      || url.pathname.startsWith(JS_BASE + '/vendor/')) {
    event.respondWith(cacheFirst(req));
  }
});
