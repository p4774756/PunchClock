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

test('#1813 經絡路線：依編號（循行）排序，任脈由下往上，奇穴不連線', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.deepEqual(mod.orderedCodes(['CV24', 'CV3', 'CV12']), ['CV3', 'CV12', 'CV24']);
  const cv = mod.buildRoute(data, 'CV', 'front');
  assert.equal(cv.chains.length, 1);
  const ys = cv.chains[0].map((p) => p.y);
  assert.ok(ys[0] > ys[ys.length - 1], '任脈從下腹連到喉嚨（y 由大到小）');
  const ex = mod.buildRoute(data, 'EX', 'front');
  assert.equal(ex.chains.length, 0);
  assert.ok(ex.dots.length > 0);
  assert.equal(mod.buildRoute(data, 'NOPE', 'front').dots.length, 0);
});

test('#1813 兩側對稱圖：左連左、右連右，不跨中線；單側圖依序連', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  for (const [mid, view] of [['LU', 'front'], ['ST', 'front'], ['LI', 'back'], ['BL', 'back']]) {
    const r = mod.buildRoute(data, mid, view);
    assert.equal(r.chains.length, 2, mid);
    for (const chain of r.chains) {
      const sides = new Set(chain.filter((p) => Math.abs(p.x - 0.5) > 0.06).map((p) => (p.x < 0.5 ? 'L' : 'R')));
      assert.ok(sides.size <= 1, mid + ' 一條線只能在同一側');
    }
  }
  const palm = mod.buildRoute(data, 'LU', 'hand-palm');
  assert.equal(palm.chains.length, 1);
  const order = mod.orderedCodes(data.meridians.find((m) => m.id === 'LU').codes);
  assert.deepEqual(palm.chains[0].map((p) => p.code), order.filter((c) => palm.chains[0].some((p) => p.code === c)));
  assert.equal(mod.chevronPoints(100, 100, 0, 12).split(' ').length, 4);
});

test('#1813 換穴位時盡量留在使用者選的視角；沒有才用第一張；圖等比例縮放', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const P = (c) => data.points.find((p) => p.code === c);
  const lu9 = mod.groupMarks(P('LU9').marks);
  const lu10 = mod.groupMarks(P('LU10').marks);
  assert.equal(mod.pickView(lu9, 'hand-palm').view, 'hand-palm');
  assert.equal(mod.pickView(lu10, 'hand-palm').view, 'hand-palm', '太淵 → 魚際仍是手掌');
  assert.equal(mod.pickView(lu10, 'foot-sole').view, lu10[0].view, '沒有偏好視角的標點就用第一張');
  assert.equal(mod.pickView(lu10, null).view, lu10[0].view);
  assert.equal(mod.pickView([], 'front'), null);
  assert.deepEqual(mod.fitSize(400, 400, 540, 960), { w: 225, h: 400 });
  assert.deepEqual(mod.fitSize(0, 400, 540, 960), { w: 0, h: 0 });
});

test('#1813 版面：整頁固定高度、狀態列與上一個／下一個常駐、圖片與路線層常駐、記住視角、同圖不換 src', () => {
  const html = read('meridian.html');
  for (const hook of ['data-mer-shell', 'data-mer-pager', 'data-mer-prev', 'data-mer-next', 'data-mer-img', 'data-mer-svg', 'data-mer-route', 'class="mer-foot"']) {
    assert.ok(html.includes(hook), hook);
  }
  assert.match(html, /經絡路線/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /height: 100dvh/);
  assert.match(css, /overflow: hidden/);
  assert.match(css, /@media \(min-width: 760px\)/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /preferredView/);
  assert.match(js, /getAttribute\('data-file'\) === file/, '同一張圖不碰 img.src');
  assert.match(js, /history\.replaceState/, '上一個／下一個不新增瀏覽紀錄');
  assert.doesNotMatch(js, /scrollTo\(/, '換穴位不強制捲動');
  assert.match(read('meridian-sw.js'), /meridian-v4-/);
});

test('#1815 方向箭頭稀疏：依累計距離分配，每條最多 4 個，短線段不放', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const line = (len) => [{ x: 0, y: 0 }, { x: len, y: 0 }];
  assert.equal(mod.planArrows(line(20), 65, 4, 14).length, 0, '太短路徑不放');
  assert.equal(mod.planArrows(line(50), 65, 4, 14).length, 1);
  assert.equal(mod.planArrows(line(200), 65, 4, 14).length, 3);
  assert.equal(mod.planArrows(line(2000), 65, 4, 14).length, 4, '最多 4 個');
  const dense = [];
  for (let i = 0; i <= 30; i++) dense.push({ x: 0, y: i * 8 }); // 30 小段、每段 8px
  assert.ok(mod.planArrows(dense, 65, 4, 14).length <= 1, '密集短線段幾乎不放');
  const a = mod.planArrows(line(200), 65, 4, 14);
  assert.ok(a.every((p) => Math.abs(p.angle) < 1e-9), '箭頭朝路線方向');
  assert.equal(mod.planArrows([], 65, 4, 14).length, 0);
});

test('#1815 路線變細、其他穴位圓點縮小', () => {
  const js = read('js/meridian-pwa.js');
  assert.match(js, /class="mer-line" points="' \+ pts \+ '" style="stroke-width:' \+ \(1\.8 \* u\)/);
  assert.match(js, /class="mer-pt-dot"[^]*?r="' \+ \(3\.2 \* u\)/);
  assert.match(js, /planArrows\(chainPx/); // 只剩減少動態時的靜態箭頭
});

test('#1817 流動光點：取代靜態箭頭，pathLength=100，沿循行起點到終點，短路線 1 顆，減少動態退回靜態箭頭', () => {
  const js = read('js/meridian-pwa.js');
  assert.match(js, /class="mer-flow mer-flow-glow/);
  assert.match(js, /class="mer-flow mer-flow-core/);
  assert.equal((js.match(/pathLength="100"/g) || []).length, 2);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /@keyframes mer-flow \{\s*from \{ stroke-dashoffset: 100; \}\s*to \{ stroke-dashoffset: 0; \}/, 'offset 遞減，光點往路徑終點移動');
  assert.match(css, /\.mer-arrow \{ display: none;/);
  assert.match(css, /prefers-reduced-motion: reduce\)[^]*\.mer-flow \{ display: none;[^]*\.mer-arrow \{ display: inline; \}/);
  assert.match(css, /\.mer-flow \{[^}]*stroke-linecap: round/);
  assert.match(css, /is-single/);
  assert.match(read('meridian-sw.js'), /meridian-v4-/);
});

test('#1817 流動光點只畫在有路線的地方：奇穴不連線、不畫光點；循行順序由起點到終點', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(mod.buildRoute(data, 'EX', 'front').chains.length, 0);
  const lu = mod.buildRoute(data, 'LU', 'front');
  assert.equal(lu.chains[0][0].code, 'LU1');
  assert.equal(lu.chains[0][lu.chains[0].length - 1].code, 'LU11');
});
