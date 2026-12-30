import assert from 'node:assert/strict';
import test from 'node:test';
import vm from 'node:vm';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const origin = 'https://example.test';

function setup(base) {
  const render = (s) => s.replaceAll('{{SERVER_ASSET_QUERY}}', 'test-build').replaceAll('{{SERVER_JS_BASE}}', base);
  const read = (p) => render(readFileSync(join(publicRoot, p), 'utf8'));
  const file = (path) => {
    let p = new URL(path, origin).pathname;
    if (p === '/meridian') p = '/meridian.html';
    if (p.startsWith(base + '/')) p = '/js/' + p.slice(base.length + 1);
    return join(publicRoot, p);
  };
  const listeners = {};
  const store = new Map();
  let offline = false;
  const key = (r) => new URL(typeof r === 'string' ? r : r.url, origin).href;
  const get = (r) => {
    for (const c of store.values()) if (c.has(key(r))) return c.get(key(r));
  };
  const caches = {
    keys: async () => [...store.keys()],
    delete: async (k) => store.delete(k),
    match: async (r) => get(r)?.clone(),
    open: async (k) => {
      if (!store.has(k)) store.set(k, new Map());
      const c = store.get(k);
      return {
        addAll: async (urls) => {
          for (const u of urls) {
            assert.ok(existsSync(file(u)), '預先快取的檔案不存在：' + u);
            c.set(key(u), new Response(readFileSync(file(u))));
          }
        },
        put: async (r, res) => { c.set(key(r), res); },
        match: async (r) => c.get(key(r))?.clone(),
      };
    },
  };
  const self = {
    location: { origin },
    addEventListener: (type, fn) => { listeners[type] = fn; },
    skipWaiting: async () => {},
    clients: { claim: async () => {} },
  };
  const fetch = async () => {
    if (offline) throw new Error('offline');
    throw new Error('啟動資源不應需要另外連網');
  };
  vm.runInNewContext(read('meridian-sw.js'), { self, caches, fetch, URL, Response });
  return {
    read, file, store, key,
    async install() {
      for (const type of ['install', 'activate']) {
        const waits = [];
        listeners[type]({ waitUntil: (p) => waits.push(p) });
        await Promise.all(waits);
      }
      offline = true;
    },
    async request(path, mode = 'cors') {
      let response;
      listeners.fetch({
        request: { url: key(path), method: 'GET', mode },
        respondWith: (p) => { response = p; },
      });
      assert.ok(response, 'Service Worker 沒有處理：' + path);
      const res = await response;
      assert.ok(res && res.ok, '離線時讀不到：' + path);
      return res;
    },
  };
}

function imports(source) {
  const out = [];
  const staticImport = /(?:^|\n)[ \t]*import\s+(?:(?:[^'";]*?)\s+from\s*)?['"]([^'"]+)['"]/g;
  const reexport = /(?:^|\n)[ \t]*export\s+(?:\*(?:\s+as\s+[\w$]+)?|\{[^}]*\})\s+from\s*['"]([^'"]+)['"]/g;
  const dynamic = /\bimport\s*\(\s*['"]([^'"]+)['"]\s*\)/g;
  for (const re of [staticImport, reexport, dynamic]) {
    for (const m of source.matchAll(re)) out.push(m[1]);
  }
  return out;
}

for (const base of ['/js/v-test-build', '/js']) {
  test('離線重新整理：' + base + ' 下的 HTML 資源、遞迴模組與啟動資料都預先快取', async () => {
    const env = setup(base);
    await env.install();
    const html = env.read('meridian.html');
    const assets = new Set();
    const add = (ref, from = '/meridian') => {
      if (/^(?:data:|blob:|#)/.test(ref)) return null;
      const u = new URL(ref, new URL(from, origin));
      assert.equal(u.origin, origin, '啟動資源應為同源：' + ref);
      const path = u.pathname + u.search;
      assets.add(path);
      return path;
    };
    for (const tag of html.matchAll(/<(script|link)\b[^>]*>/gi)) {
      const attrs = Object.fromEntries([...tag[0].matchAll(/([\w-]+)\s*=\s*["']([^"']*)["']/g)].map((m) => [m[1].toLowerCase(), m[2]]));
      if (tag[1].toLowerCase() === 'script' && attrs.src) add(attrs.src);
      if (tag[1].toLowerCase() === 'link' && attrs.href && /^(?:stylesheet|manifest|icon|apple-touch-icon|modulepreload|preload)$/.test(attrs.rel || '')) add(attrs.href);
    }

    // 涵蓋主程式的靜態匯入，以及預設 3D 畫面延遲載入的模組。大型 3D 模型仍維持按需快取。
    const scanned = new Set();
    let changed = true;
    while (changed) {
      changed = false;
      for (const path of [...assets]) {
        if (scanned.has(path)) continue;
        scanned.add(path);
        changed = true;
        const f = env.file(path);
        assert.ok(existsSync(f), '檔案不存在：' + path);
        const pathname = new URL(path, origin).pathname;
        if (pathname.endsWith('.js')) {
          const source = readFileSync(f, 'utf8');
          for (const dep of imports(source)) add(dep, path);
          for (const m of source.matchAll(/['"](\/meridian-data\/[^'"\s]+\.json)['"]/g)) add(m[1], path);
        } else if (pathname.endsWith('.css')) {
          const source = readFileSync(f, 'utf8');
          for (const m of source.matchAll(/(?:url\(\s*|@import\s*)['"]?([^'")\s]+)['"]?\s*\)?/g)) add(m[1], path);
        }
      }
    }

    assert.ok(assets.has(base + '/meridian-pwa.js'));
    assert.ok(assets.has(base + '/meridian-stale-module.js'));
    assert.ok(assets.has('/css/meridian-pwa.css?v=test-build'));
    assert.ok(assets.has('/meridian-data/acupoints.json'));
    assert.ok(assets.has('/meridian-data/acupoints-3d.json'));
    assert.ok(assets.has('/meridian-data/acupoints-3d-skin-v16.json'));
    await env.request('/meridian', 'navigate');
    for (const path of assets) {
      const cached = [...env.store.values()].some((c) => c.has(env.key(path)));
      assert.ok(cached, '啟動資源未預先快取：' + path);
      await env.request(path);
    }
  });
}
