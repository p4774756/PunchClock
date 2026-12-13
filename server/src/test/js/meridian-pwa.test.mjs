import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');
const data = JSON.parse(readFileSync(join(here, '../../../../plugins/acupoints/src/main/resources/com/example/plugin/acupoints/acupoints.json'), 'utf8'));

test('#1811 經絡頁：手機 viewport、manifest、Service Worker 註冊、全中文且不提打卡', () => {
  const html = read('meridian.html');
  assert.match(html, /name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover"/);
  assert.match(html, /rel="manifest" href="\/meridian\.webmanifest"/);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/meridian-pwa\.js/);
  assert.doesNotMatch(html, /打卡/);
  const m = JSON.parse(read('meridian.webmanifest'));
  assert.equal(m.name, '經絡穴位');
  assert.equal(m.short_name, '經絡');
  assert.equal(m.display, 'standalone');
  assert.equal(m.start_url, '/meridian');
  assert.ok(m.icons.some((i) => i.sizes === '512x512' && i.purpose === 'maskable'));
  assert.ok(m.icons.some((i) => i.sizes === '192x192'));
  const js = read('js/meridian-pwa.js');
  assert.match(js, /serviceWorker\.register\('\/meridian-sw\.js', \{ scope: '\/meridian' \}\)/);
  const sw = read('meridian-sw.js');
  assert.match(sw, /\/meridian-data\/acupoints\.json/);
  for (const v of data.views) assert.ok(sw.includes("'" + v.file.replace(/^figure-|\.jpg$/g, '') + "'"), '離線快取人體圖 ' + v.file);
});

test('#1811 搜尋：穴名、代碼（不分大小寫）、注音（免聲調）、經絡、症狀，多詞 AND', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const q = (query, extra) => mod.filterPoints(data, Object.assign({ query }, extra)).map((p) => p.code);
  assert.ok(q('合谷').includes('LI4'));
  assert.ok(q('li4').includes('LI4'));
  assert.ok(q('ㄏㄜ ㄍㄨ').includes('LI4'));
  assert.ok(q('大腸經').includes('LI4'));
  assert.ok(q('頭痛').length > 3);
  assert.ok(q('頭痛 大腸經').every((c) => c.startsWith('LI')));
  assert.equal(q('').length, data.points.length);
  assert.equal(q('完全不存在的字串xyz').length, 0);
});

test('#1811 篩選：依經絡／依部位，代碼都對得到資料', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  for (const m of data.meridians) {
    const got = mod.filterPoints(data, { mode: 'meridian', key: m.id }).map((p) => p.code);
    assert.deepEqual(got.sort(), m.codes.slice().sort(), m.name);
  }
  const head = data.regions[0];
  assert.ok(mod.filterPoints(data, { mode: 'region', key: head.id }).length > 0);
  assert.equal(mod.groupMarks([{ view: 'front', x: 0.1, y: 0.2 }, { view: 'back', x: 0.3, y: 0.4 }, { view: 'front', x: 0.5, y: 0.6 }]).length, 2);
  assert.equal(mod.parseHash('#/LI4'), 'LI4');
  assert.equal(mod.parseHash('#/GV24%2B'), 'GV24+');
  assert.equal(mod.parseHash(''), null);
  assert.equal(mod.esc('<a "x">'), '&lt;a &quot;x&quot;&gt;');
});
