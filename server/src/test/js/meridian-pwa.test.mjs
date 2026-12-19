import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');
const data = JSON.parse(readFileSync(join(here, '../../main/resources/public/meridian-data/acupoints.json'), 'utf8'));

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

test('搜尋：只比對穴名與主治，多詞 AND', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const q = (query, extra) => mod.filterPoints(data, Object.assign({ query }, extra)).map((p) => p.code);
  assert.ok(q('合谷').includes('LI4'));
  assert.ok(q('頭痛').length > 3);
  // 代碼、注音、經絡名不再列入搜尋
  assert.ok(!q('li4').includes('LI4'));
  assert.ok(!q('ㄏㄜ ㄍㄨ').includes('LI4'));
  assert.equal(q('大腸經').filter((c) => !data.points.find((p) => p.code === c).name.includes('大腸經')).length, 0);
  // 多詞：每個詞都要出現在穴名或主治
  for (const c of q('頭痛 失眠')) {
    const p = data.points.find((x) => x.code === c);
    const hay = mod.normalize(p.name + '|' + p.fx);
    assert.ok(hay.includes('頭痛') && hay.includes('失眠'), c);
  }
  assert.equal(q('').length, data.points.length);
  assert.equal(q('完全不存在的字串xyz').length, 0);
  const html = read('meridian.html');
  assert.match(html, /placeholder="輸入穴名或主治（如：合谷、頭痛）"/);
  assert.doesNotMatch(html, /穴名、代碼、經絡/);
});

test('搜尋「中」：只列出穴名或主治含「中」的穴位，穴名符合排前面', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const got = mod.filterPoints(data, { query: '中' });
  const codes = got.map((p) => p.code);
  for (const c of ['LU2', 'ST1', 'ST10', 'ST12', 'ST41', 'ST44']) assert.ok(!codes.includes(c), c + ' 不應出現');
  for (const p of got) assert.ok(p.name.includes('中') || String(p.fx || '').includes('中'), p.code);
  const expected = data.points.filter((p) => p.name.includes('中') || String(p.fx || '').includes('中')).length;
  assert.equal(got.length, expected);
  const nameIdx = got.map((p, i) => (p.name.includes('中') ? i : -1)).filter((i) => i >= 0);
  const fxIdx = got.map((p, i) => (!p.name.includes('中') ? i : -1)).filter((i) => i >= 0);
  assert.ok(nameIdx.length && fxIdx.length);
  assert.ok(Math.max(...nameIdx) < Math.min(...fxIdx), '穴名符合應全部排在主治符合之前');
  for (const c of ['LU1', 'ST17', 'CV17', 'BL40']) assert.ok(nameIdx.map((i) => got[i].code).includes(c), c);
  assert.ok(fxIdx.map((i) => got[i].code).includes('LU11'), '少商（中暑）屬主治符合');
  // 組內維持原本（資料）順序
  const order = new Map(data.points.map((p, i) => [p.code, i]));
  for (const grp of [nameIdx, fxIdx]) for (let k = 1; k < grp.length; k++) assert.ok(order.get(got[grp[k - 1]].code) < order.get(got[grp[k]].code));
});

test('搜尋分組：groupSearchResults 分成穴名符合與主治符合，數量正確', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const pts = mod.filterPoints(data, { query: '中' });
  const g = mod.groupSearchResults(pts, '中');
  assert.equal(g.active, true);
  assert.equal(g.name.length, data.points.filter((p) => p.name.includes('中')).length);
  assert.equal(g.fx.length, data.points.filter((p) => !p.name.includes('中') && String(p.fx || '').includes('中')).length);
  assert.deepEqual(g.name.concat(g.fx).map((p) => p.code), pts.map((p) => p.code));
  assert.equal(mod.searchGroupOf(data.points.find((p) => p.code === 'LU1'), '中'), 'name');
  assert.equal(mod.searchGroupOf(data.points.find((p) => p.code === 'LU11'), '中'), 'fx');
  assert.equal(mod.searchGroupOf(data.points.find((p) => p.code === 'LU2'), '中'), '');
  // 多詞：詞分散在穴名與主治時歸到主治符合
  const mixed = data.points.find((p) => p.name.includes('中') && !p.name.includes('頭痛') && String(p.fx || '').includes('頭痛'));
  if (mixed) assert.equal(mod.searchGroupOf(mixed, '中 頭痛'), 'fx');
  // 沒搜尋：不分組
  const none = mod.groupSearchResults(data.points, '');
  assert.equal(none.active, false);
  assert.equal(none.name.length, data.points.length);
  assert.equal(none.fx.length, 0);
  assert.deepEqual(mod.filterPoints(data, { query: '  ' }).map((p) => p.code), data.points.map((p) => p.code));
  // 清單程式：搜尋時才畫分組標題，沒搜尋時維持原清單
  const js = read('js/meridian-pwa.js');
  assert.ok(js.includes('const groups = groupSearchResults(pts, state.query);'));
  assert.ok(js.includes("if (groups.active) {"));
  assert.ok(js.includes("head('穴名符合', groups.name.length, 'name')"));
  assert.ok(js.includes("head('主治符合', groups.fx.length, 'fx')"));
  assert.match(read('css/meridian-pwa.css'), /\.mer-list li\.mer-search-group \{/);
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
    assert.equal(r.chains.length, mid === 'BL' ? 4 : 2, mid + '（膀胱經內線＋外線各兩側）');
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
  assert.match(html, /經絡流光/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /height: 100dvh/);
  assert.match(css, /overflow: hidden/);
  assert.match(css, /@media \(min-width: 760px\)/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /preferredView/);
  assert.match(js, /getAttribute\('data-file'\) === file/, '同一張圖不碰 img.src');
  assert.match(js, /history\.replaceState/, '上一個／下一個不新增瀏覽紀錄');
  assert.doesNotMatch(js, /scrollTo\(/, '換穴位不強制捲動');
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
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
  assert.match(js, /class="mer-line" d="' \+ d \+ '" style="stroke-width:' \+ \(1 \* u\)/, '#1845 參考線改極細');
  assert.match(js, /class="mer-pt-dot"[^]*?r="' \+ \(3\.2 \* u\)/);
  assert.match(js, /planArrows\(chainPx/); // 只剩減少動態時的靜態箭頭
});

test('#1845 流光改純光點：不畫粗黃線／dash 流光線，光點帶光暈沿曲線走，減少動態退回靜態箭頭', () => {
  const js = read('js/meridian-pwa.js');
  assert.doesNotMatch(js, /mer-flow-glow|mer-flow-core|mer-z-lit|pathLength="100"/, '拿掉隨進度填滿的粗黃線與 dash 流光');
  assert.match(js, /class="mer-fh" data-fh="/);
  assert.match(js, /class="mer-fh-halo"/);
  const css = read('css/meridian-pwa.css');
  assert.doesNotMatch(css, /@keyframes mer-flow|\.mer-z-lit/);
  assert.match(css, /\.mer-line \{[^}]*stroke-opacity: 0\.55/, '參考線半透明');
  assert.match(css, /\.mer-arrow \{ display: none;/);
  assert.match(css, /prefers-reduced-motion: reduce\)[\s\S]*?\.mer-fh, \.mer-fl \{ display: none; \}[\s\S]*?\.mer-arrow \{ display: inline; \}/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('#1817 流動光點只畫在有路線的地方：奇穴不連線、不畫光點；循行順序由起點到終點', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(mod.buildRoute(data, 'EX', 'front').chains.length, 0);
  const lu = mod.buildRoute(data, 'LU', 'front');
  assert.equal(lu.chains[0][0].code, 'LU1');
  assert.equal(lu.chains[0][lu.chains[0].length - 1].code, 'LU11');
});

test('依部位點進穴位詳情：左欄快捷清單列該部位（胸部（5 穴）），依經絡／全部／深連結仍列所屬經絡', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const chest = mod.filterPoints(data, { mode: 'region', key: 'chest' });
  assert.deepEqual(chest.map((p) => p.code + ' ' + p.name), ['CV17 膻中', 'KI23 神封', 'ST17 乳中', 'PC1 天池', 'SP18 天谿']);
  // 依部位 → 胸部 → 乳中
  const g1 = mod.siblingGroup(data, { mode: 'region', key: 'chest', code: 'ST17', shown: chest });
  assert.equal(g1.kind, 'region');
  assert.equal(g1.title, '胸部（5 穴）');
  assert.deepEqual(g1.points.map((p) => p.code), chest.map((p) => p.code));
  // 在清單裡點另一個胸部穴位，仍維持胸部
  for (const c of ['SP18', 'KI23', 'PC1', 'CV17']) {
    const g = mod.siblingGroup(data, { mode: 'region', key: 'chest', code: c, shown: chest });
    assert.equal(g.title, '胸部（5 穴）', c);
    assert.equal(g.key, g1.key, '同一部位不重建清單 ' + c);
  }
  // 依經絡 → 胃經 → 乳中
  const st = mod.filterPoints(data, { mode: 'meridian', key: 'ST' });
  const g2 = mod.siblingGroup(data, { mode: 'meridian', key: 'ST', code: 'ST17', shown: st });
  assert.equal(g2.kind, 'meridian');
  assert.equal(g2.title, '足陽明胃經（20 穴）');
  assert.equal(g2.points.length, 20);
  // 全部、深連結（預設依經絡、沒選）、依部位但選「全部」
  const all = mod.filterPoints(data, {});
  assert.match(mod.siblingGroup(data, { mode: 'meridian', key: '', code: 'ST17', shown: all }).title, /^足陽明胃經（20 穴）$/);
  assert.equal(mod.siblingGroup(data, { code: 'ST17' }).title, '足陽明胃經（20 穴）');
  assert.equal(mod.siblingGroup(data, { mode: 'region', key: '', code: 'ST17', shown: all }).title, '足陽明胃經（20 穴）');
  // 依部位但目前穴位不在篩選結果裡（例如從圖上路線點到別的穴位）：退回所屬經絡
  assert.equal(mod.siblingGroup(data, { mode: 'region', key: 'chest', code: 'ST36', shown: chest }).title, '足陽明胃經（20 穴）');
  // 部位內再搜尋：清單與篩選結果一致
  const q = mod.filterPoints(data, { mode: 'region', key: 'chest', query: '乳' });
  const g3 = mod.siblingGroup(data, { mode: 'region', key: 'chest', query: '乳', code: 'ST17', shown: q });
  assert.equal(g3.title, '胸部（' + q.length + ' 穴）');
  assert.deepEqual(g3.points.map((p) => p.code), q.map((p) => p.code));
  // 程式確實改用 siblingGroup
  assert.match(read('js/meridian-pwa.js'), /siblingGroup\(state\.data, \{ mode: state\.mode, key: state\.key/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('詳情頁下拉選單：經絡／部位兩組選項，預設對齊目前的經絡或部位，全部／深連結對齊目前穴位所屬經絡', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const o = mod.jumpOptions(data);
  assert.equal(o.meridians.length, data.meridians.length);
  assert.equal(o.regions.length, data.regions.length);
  assert.ok(o.meridians.some((x) => x.value === 'meridian:ST' && x.label === '足陽明胃經（20 穴）'));
  assert.ok(o.meridians.some((x) => x.value === 'meridian:LI' && x.label === '手陽明大腸經（10 穴）'));
  assert.ok(o.regions.some((x) => x.value === 'region:chest' && x.label === '胸部（5 穴）'));
  // 背部資料有重複代碼，穴數要與清單一致
  const back = mod.filterPoints(data, { mode: 'region', key: 'back' });
  assert.ok(o.regions.some((x) => x.value === 'region:back' && x.label === '背部（' + back.length + ' 穴）'));
  assert.equal(mod.jumpValue(data, { mode: 'region', key: 'chest', code: 'ST17' }), 'region:chest');
  assert.equal(mod.jumpValue(data, { mode: 'meridian', key: 'LI', code: 'LI4' }), 'meridian:LI');
  assert.equal(mod.jumpValue(data, { mode: 'meridian', key: '', code: 'ST17' }), 'meridian:ST');
  assert.equal(mod.jumpValue(data, { mode: 'region', key: '', code: 'ST17' }), 'meridian:ST');
  assert.equal(mod.jumpValue(data, { code: 'LI4' }), 'meridian:LI');
  const html = read('meridian.html');
  assert.match(html, /<select class="mer-jump" data-mer-jump/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /<optgroup label="' \+ label/);  
  assert.match(js, /grp\('經絡', o\.meridians\) \+ grp\('部位', o\.regions\)/);
  assert.match(js, /jumpSel\.addEventListener\('change', \(\) => jumpTo\(jumpSel\.value\)\)/);
});

test('經絡線與穴位點常駐：開關只控制流光，按鈕改叫「經絡流光」；依部位時部位穴位另外標色', () => {
  const js = read('js/meridian-pwa.js');
  const html = read('meridian.html');
  assert.match(html, /經絡流光 開/);
  assert.doesNotMatch(html, />經絡路線 [開關]</);
  assert.match(js, /routeBtn\.textContent = '經絡流光 ' \+ \(showFlow \? '開' : '關'\)/);
  assert.doesNotMatch(js, /if \(showRoute\)/, '路線不再被開關整段隱藏');
  assert.match(js, /if \(showFlow && route\.paths\.length && !reduceMotion\(\)\) plan = planFlow\(route, W, H\);/, '只有流光受開關控制');
  assert.match(js, /class="mer-line" d=/);
  assert.match(js, /grp\.kind === 'region'/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-pt\.is-region \.mer-pt-dot/);
  // 減少動態：流光隱藏、改靜態箭頭（只在流光開啟時才畫）
  assert.match(read('css/meridian-pwa.css'), /prefers-reduced-motion: reduce\)[\s\S]*?\.mer-fh, \.mer-fl \{ display: none;/);
});

test('依部位只顯示該部位穴位：不畫經絡線與流光、隱藏「經絡流光」按鈕；依經絡／全部／深連結維持經絡線', () => {
  const js = read('js/meridian-pwa.js');
  assert.match(js, /const regionOnly = grp\.kind === 'region';/);
  assert.match(js, /if \(routeBtn\) routeBtn\.hidden = regionOnly;/);
  assert.match(js, /if \(!regionOnly\) \{\s*for \(const chain of route\.paths\)/, '依部位不畫經絡線與流光');
  assert.match(js, /if \(regionOnly\) \{[^]*?grp\.points[^]*?\} else \{\s*for \(const d of route\.dots\)/, '依部位只畫部位清單穴位，其他情況畫經絡穴位');
  assert.match(read('css/meridian-pwa.css'), /\.mer-route-btn\[hidden\] \{ display: none; \}/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('#1837 肘關節與頭頸背面特寫：依部位時預設用該部位特寫，仍保留全身圖標點', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const P = (c) => data.points.find((p) => p.code === c);
  for (const v of ['elbow-front', 'elbow-back', 'head-back']) {
    assert.ok(data.views.some((x) => x.id === v), v);
    assert.match(read('meridian-sw.js'), new RegExp("'" + v + "'"));
  }
  assert.ok(mod.BILATERAL_VIEWS.includes('head-back'));
  assert.deepEqual(mod.regionCloseupViews(data, 'elbow'), ['elbow-front', 'elbow-back']);
  assert.deepEqual(mod.regionCloseupViews(data, 'chest'), ['chest-front']);
  const elbow = mod.regionCloseupViews(data, 'elbow');
  const head = mod.regionCloseupViews(data, 'head-neck');
  for (const c of ['LU5', 'PC3', 'HT3', 'LI11']) {
    const g = mod.groupMarks(P(c).marks);
    assert.equal(mod.pickView(g, null, elbow).view, 'elbow-front', c);
    assert.ok(g.some((x) => x.view === 'front' || x.view === 'back'), c + ' 保留全身圖');
  }
  for (const c of ['SI8', 'TE10']) assert.equal(mod.pickView(mod.groupMarks(P(c).marks), null, elbow).view, 'elbow-back', c);
  for (const c of ['BL10', 'GB20', 'GV16', 'GV15']) assert.equal(mod.pickView(mod.groupMarks(P(c).marks), null, head).view, 'head-back', c);
  assert.equal(P('BL10').marks.filter((m) => m.view === 'head-back').length, 2, '天柱左右各一');
  assert.equal(P('GV16').marks.filter((m) => m.view === 'head-back').length, 1, '風府在正中線');
  assert.equal(mod.pickView(mod.groupMarks(P('LU5').marks), 'front', elbow).view, 'elbow-front', '#1839 依部位時特寫優先於全身視角');
  assert.equal(mod.pickView(mod.groupMarks(P('LU5').marks), 'front', null).view, 'front', '依經絡時沿用使用者選的視角');
  assert.equal(mod.pickView(mod.groupMarks(P('LU5').marks), null, null).view, 'front', '依經絡維持全身圖');
});

test('#1839 依部位順序照講義、背部由上而下、新特寫與預設特寫', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const names = (key) => mod.filterPoints(data, { mode: 'region', key }).map((p) => p.name).join(' ');
  assert.equal(names('head-neck'), '百會 上星 印堂 水溝 承漿 廉泉 天突 攢竹 睛明 迎香 陽白 魚腰 承泣 四白 巨髎 地倉 人迎 絲竹空 太陽 瞳子髎 顴髎 耳門 聽宮 聽會 頰車 翳風 肩井 缺盆 風府 風池 瘂門 天柱 大椎');
  assert.equal(names('chest'), '膻中 神封 乳中 天池 天谿');
  assert.equal(names('abdomen'), '巨闕 神闕 肓俞 天樞 大橫 帶脈');
  assert.equal(names('back'), '大杼 風門 肺俞 厥陰俞 膏肓 天宗 肩貞 心俞 督俞 膈俞 肝俞 膽俞 脾俞 胃俞 三焦俞 腎俞');
  assert.equal(names('waist'), '命門 腎俞 志室');
  assert.equal(names('buttock'), '腰俞 下髎 白環俞 秩邊');
  assert.equal(names('shoulder'), '肩髃 肩髎 臑俞');
  assert.equal(names('elbow'), '尺澤 曲澤 少海 曲池 天井 小海');
  assert.equal(names('wrist'), '太淵 大陵 神門 陽谿 陽池 陽谷');
  assert.equal(names('hip'), '環跳 衝門');
  assert.equal(names('knee'), '犢鼻 陽陵泉 委中 陰陵泉 曲泉 陰谷');
  assert.equal(names('ankle'), '解谿 丘墟 崑崙 中封 商丘 太谿');
  const sw = read('meridian-sw.js');
  assert.match(sw, /meridian-v37-/);
  for (const v of ['chest-front', 'abdomen-front', 'upper-back', 'shoulder-side', 'knee-front', 'knee-back']) {
    assert.ok(data.views.some((x) => x.id === v && x.file === 'figure-' + v + '.jpg'), v);
    assert.ok(sw.includes("'" + v + "'"), 'SW 預存 ' + v);
  }
  for (const v of ['chest-front', 'abdomen-front', 'upper-back']) assert.ok(mod.BILATERAL_VIEWS.includes(v), v);
  // 每個部位每個穴位，依部位點進去預設都落在該部位的特寫（有特寫標點時）
  const expect = { chest: 'chest-front', abdomen: 'abdomen-front', back: 'upper-back', shoulder: 'shoulder-side',
    waist: 'low-back', buttock: 'low-back', elbow: null, knee: null, 'head-neck': null, wrist: null, ankle: null };
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  for (const [rid, view] of Object.entries(expect)) {
    const cv = mod.regionCloseupViews(data, rid);
    assert.ok(cv.length, rid + ' 有特寫');
    for (const c of mod.regionOrder(data, rid)) {
      const g = mod.pickView(mod.groupMarks(byCode.get(c).marks), 'front', cv);
      assert.ok(cv.includes(g.view), rid + ' ' + c + ' → ' + g.view);
      if (view) assert.equal(g.view, view, rid + ' ' + c);
    }
  }
  for (const c of ['ST35', 'GB34']) assert.ok(byCode.get(c).marks.some((m) => m.view === 'knee-front'), c);
  // 陰陵泉、曲泉改放到膝關節內側
  for (const c of ['SP9', 'LR8']) assert.ok(byCode.get(c).marks.some((m) => m.view === 'knee-medial'), c);
  for (const c of ['BL40', 'KI10']) assert.ok(byCode.get(c).marks.some((m) => m.view === 'knee-back'), c);
  const y = (c) => byCode.get(c).marks.find((m) => m.view === 'head-front').y;
  assert.ok(y('CV23') < 0.67 && y('ST9') < 0.7, '人迎／廉泉上調到脖子中上段');
  // 依經絡的全身圖標點保留
  for (const c of ['CV17', 'BL23', 'LI15', 'BL40']) assert.ok(byCode.get(c).marks.some((m) => m.view === 'front' || m.view === 'back'), c);
});

test('#1841 經絡線是平滑曲線：貝茲曲線通過每個點、不過衝，path 沿同一條曲線畫線與流光', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const pts = [{ x: 0, y: 0 }, { x: 100, y: 0 }, { x: 100, y: 10 }, { x: 300, y: 60 }];
  const segs = mod.bezierSegments(pts);
  assert.equal(segs.length, 3);
  segs.forEach((s, i) => {
    assert.deepEqual([s[0].x, s[0].y], [pts[i].x, pts[i].y]);
    assert.deepEqual([s[3].x, s[3].y], [pts[i + 1].x, pts[i + 1].y]);
  });
  // 控制點不會超出相鄰兩點弦長（長短段相接也不會甩出去）
  for (const s of segs) {
    const chord = Math.hypot(s[3].x - s[0].x, s[3].y - s[0].y);
    assert.ok(Math.hypot(s[1].x - s[0].x, s[1].y - s[0].y) <= chord / 3 + 1e-6);
    assert.ok(Math.hypot(s[3].x - s[2].x, s[3].y - s[2].y) <= chord / 3 + 1e-6);
  }
  const d = mod.smoothPath(pts, 1);
  assert.match(d, /^M0\.0 0\.0 (C[-\d. ]+){3}$/);
  assert.equal((d.match(/C/g) || []).length, 3);
  assert.equal(mod.smoothPath([{ x: 1, y: 1 }]), '');
  const sm = mod.sampleSmooth(pts, 8);
  assert.deepEqual([sm[0].x, sm[0].y], [0, 0]);
  assert.deepEqual([sm[sm.length - 1].x, sm[sm.length - 1].y], [300, 60]);
  assert.equal(sm.length, 3 * 8 + 1);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /smoothPath\(chainPx, 1\)/);
  assert.doesNotMatch(js, /<polyline/, '不再用折線硬連');
  assert.match(js, /for \(const chain of route\.paths\)/);
  // 流光光點沿同一條平滑曲線（planFlow 用 sampleSmooth 取樣），依部位仍不畫線也不畫流光
  assert.match(js, /if \(!regionOnly\) \{\s*for \(const chain of route\.paths\)/);
  assert.match(js, /if \(routeBtn\) routeBtn\.hidden = regionOnly/);
});

test('#1841 經絡線轉折點與斷點：paths 比 chains 多出身體輪廓轉折點，繞去別面的段落斷開', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.ok(data.routes && Object.keys(data.routes).length > 0);
  // 轉折點座標都在圖內；斷點指的兩穴真的相鄰
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  for (const [view, mers] of Object.entries(data.routes)) {
    assert.ok(data.views.some((v) => v.id === view), view);
    for (const [mid, hint] of Object.entries(mers)) {
      const codes = new Set(data.meridians.find((m) => m.id === mid).codes);
      for (const [key, vias] of Object.entries(hint.vias || {})) {
        const [a, b] = key.replace(/@[LR]$/, '').split('>');
        assert.ok(codes.has(a) && codes.has(b), view + ' ' + mid + ' ' + key);
        for (const [x, y] of vias) assert.ok(x > 0 && x < 1 && y > 0 && y < 1, key);
      }
      for (const key of hint.breaks || []) {
        const [a, b] = key.replace(/@[LR]$/, '').split('>');
        assert.ok(byCode.has(a) && byCode.has(b), key);
      }
    }
  }
  // 每條路線的 paths 與 chains 一一對應，穴位順序不變，只在中間多轉折點
  for (const m of data.meridians) {
    for (const v of data.views) {
      const r = mod.buildRoute(data, m.id, v.id);
      assert.equal(r.paths.length, r.chains.length, m.id + ' ' + v.id);
      assert.equal(r.sides.length, r.chains.length);
      r.chains.forEach((c, i) => {
        assert.deepEqual(r.paths[i].filter((p) => p.code).map((p) => p.code), c.map((p) => p.code));
        assert.ok(r.paths[i].length >= c.length);
      });
    }
  }
  // 使用者回報的 4 個位置
  const te = mod.buildRoute(data, 'TE', 'back');
  for (const i of [0, 1]) {
    const codes = te.paths[i].map((p) => p.code);
    const a = codes.indexOf('TE14');
    assert.equal(codes[a + 1], '', '肩髎 → 翳風 之間補了沿肩頸輪廓的轉折點');
    assert.equal(codes[codes.indexOf('TE17') - 1], '');
  }
  const gbHead = mod.buildRoute(data, 'GB', 'head-front');
  assert.ok(gbHead.chains.every((c) => !c.some((p) => p.code === 'GB21')), '頭臉正面 GB14 → GB21 繞去後腦，斷開不連');
  assert.ok(gbHead.dots.some((d) => d.code === 'GB21'), '但 GB21 的點還在');
  const gbBack = mod.buildRoute(data, 'GB', 'head-back');
  assert.equal(gbBack.chains.length, 2);
  for (const p of gbBack.paths) assert.ok(p.length >= 3, '風池 → 肩井 補了後頸外側轉折點');
  const gbFront = mod.buildRoute(data, 'GB', 'front');
  assert.equal(gbFront.paths.length, 2);
  for (const p of gbFront.paths) {
    const codes = p.map((q) => q.code);
    const a = codes.indexOf('GB14');
    const b = codes.indexOf('GB26');
    assert.ok(b - a >= 5, '頭側→頸側→肩→脅肋→腰側至少 5 個轉折點');
  }
  // 兩側對稱：左右轉折點關於中線鏡射（誤差一個像素內）
  const [l, r] = gbFront.paths;
  const lv = l.slice(l.map((q) => q.code).indexOf('GB14') + 1, l.map((q) => q.code).indexOf('GB26'));
  const rv = r.slice(r.map((q) => q.code).indexOf('GB14') + 1, r.map((q) => q.code).indexOf('GB26'));
  assert.equal(lv.length, rv.length);
  const axis = (lv[0].x + rv[0].x) / 2;
  lv.forEach((q, i) => {
    assert.ok(Math.abs((q.x + rv[i].x) / 2 - axis) < 2 / 540, '左右對稱');
    assert.ok(Math.abs(q.y - rv[i].y) < 1e-9);
  });
});

test('#1841 膀胱經內外兩條線各自連續，不再從膝後直接拉回肩胛', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const bl = data.meridians.find((m) => m.id === 'BL');
  assert.equal(bl.branches.length, 2);
  assert.ok(bl.branches[0].includes('BL40') && !bl.branches[0].includes('BL43'));
  assert.deepEqual(bl.branches[1].slice(-1), ['BL40'], '#1845 外線沿大腿後外側下到委中與內線會合');
  const back = mod.buildRoute(data, 'BL', 'back');
  for (const c of back.chains) {
    for (let i = 1; i < c.length; i++) {
      assert.ok(c[i].y >= c[i - 1].y - 0.05, c[i - 1].code + ' → ' + c[i].code + ' 由上往下');
    }
  }
});

test('#1841 背部特寫補齊小腸經肩胛骨穴位：臑俞、肩貞、天宗、曲垣、肩外俞、肩中俞左右對稱', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const ub = (code) => byCode.get(code).marks.filter((m) => m.view === 'upper-back');
  for (const c of ['SI9', 'SI10', 'SI11', 'SI13', 'SI14', 'SI15']) {
    const ms = ub(c);
    assert.equal(ms.length, 2, c + ' 左右各一點');
    assert.ok(Math.abs((ms[0].x + ms[1].x) / 2 - 0.516) < 0.02, c + ' 對稱於後正中線');
    assert.ok(Math.abs(ms[0].y - ms[1].y) < 1e-9);
  }
  // 解剖位置：肩外俞平 T1（與大杼同高）、肩中俞在其上、曲垣在肩外俞下方的岡上窩、臑俞在肩貞正上方
  assert.ok(Math.abs(ub('SI14')[0].y - ub('BL11')[0].y) < 0.01);
  assert.ok(ub('SI15')[0].y < ub('SI14')[0].y);
  assert.ok(ub('SI13')[0].y > ub('SI14')[0].y && ub('SI13')[0].y < ub('SI9')[0].y);
  assert.ok(ub('SI10')[0].y < ub('SI9')[0].y && Math.abs(ub('SI10')[0].x - ub('SI9')[0].x) < 0.01);
  assert.ok(ub('SI14')[0].x < ub('BL11')[0].x, '旁開 3 寸比膀胱經第一線更外');
  const sw = read('meridian-sw.js');
  assert.match(sw, /meridian-v37-/);
});


/* ───────────── #1843 子午流注 ───────────── */

test('#1843 子午流注：0–23 點對應時辰與經絡（23 與 0 點是子時膽經，1–2 丑時肝經，3–4 寅時肺經）', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const want = { 0: 'GB', 1: 'LR', 2: 'LR', 3: 'LU', 4: 'LU', 5: 'LI', 6: 'LI', 7: 'ST', 8: 'ST', 9: 'SP', 10: 'SP', 11: 'HT', 12: 'HT',
    13: 'SI', 14: 'SI', 15: 'BL', 16: 'BL', 17: 'KI', 18: 'KI', 19: 'PC', 20: 'PC', 21: 'TE', 22: 'TE', 23: 'GB' };
  for (let h = 0; h < 24; h++) {
    assert.equal(mod.ZIWU[mod.ziwuIndexForHour(h)].id, want[h], h + ' 點');
  }
  assert.equal(mod.ZIWU[mod.ziwuIndexForHour(23)].branch, '子');
  assert.equal(mod.ziwuForDate(new Date(2026, 11, 13, 23, 15)).full, '足少陽膽經');
  assert.equal(mod.ziwuForDate(new Date(2026, 11, 14, 0, 59)).full, '足少陽膽經');
  assert.equal(mod.ziwuForDate(new Date(2026, 11, 14, 1, 0)).full, '足厥陰肝經');
  assert.equal(mod.ziwuForDate(new Date(2026, 11, 14, 3, 0)).full, '手太陰肺經');
});

test('#1843 子午流注：十二時辰順序、時段銜接與循行方向（肺→大腸→胃→脾→心→小腸→膀胱→腎→心包→三焦→膽→肝→肺）', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const Z = mod.ZIWU;
  assert.equal(Z.length, 12);
  assert.deepEqual(Z.map((e) => e.id), ['LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE', 'GB', 'LR']);
  assert.deepEqual(Z.map((e) => e.branch).join(''), '寅卯辰巳午未申酉戌亥子丑');
  assert.deepEqual(Z.map((e) => mod.ziwuRange(e)), ['03:00–05:00', '05:00–07:00', '07:00–09:00', '09:00–11:00', '11:00–13:00', '13:00–15:00',
    '15:00–17:00', '17:00–19:00', '19:00–21:00', '21:00–23:00', '23:00–01:00', '01:00–03:00']);
  assert.equal(mod.ziwuRangeShort(Z[10]), '23-01');
  assert.deepEqual(Z.map((e) => mod.ziwuDirection(e)), ['胸走手', '手走頭', '頭走足', '足走胸', '胸走手', '手走頭', '頭走足', '足走胸', '胸走手', '手走頭', '頭走足', '足走胸']);
  // 時段首尾相接、一天剛好繞一圈
  Z.forEach((e, i) => assert.equal((e.start + 2) % 24, Z[(i + 1) % 12].start, e.branch + '時接下一個'));
  // 經絡名稱與資料一致，且手足、陰陽排列符合規律
  for (const e of Z) assert.equal(data.meridians.find((m) => m.id === e.id).full, e.full, e.id);
  assert.deepEqual(Z.map((e) => mod.ziwuHandover(e.idx).short), ['大腸', '胃', '脾', '心', '小腸', '膀胱', '腎', '心包', '三焦', '膽', '肝', '肺']);
  // 上一條的終點部位 = 下一條的起點部位（胸→手、手→頭、頭→足、足→胸）
  Z.forEach((e, i) => assert.equal(e.to, Z[(i + 1) % 12].from, e.id));
});

test('#1843 子午流注：上一個／下一個時辰循環邊界', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(mod.ziwuStep(0, -1), 11);
  assert.equal(mod.ziwuStep(11, 1), 0);
  assert.equal(mod.ziwuStep(5, 0), 5);
  assert.equal(mod.ziwuStep(3, 12), 3);
  assert.equal(mod.ziwuStep(3, -13), 2);
  assert.equal(mod.ZIWU[mod.ziwuStep(11, 1)].id, 'LU', '丑時肝經交接回寅時肺經');
  assert.equal(mod.ziwuHandover(11).id, 'LU');
});

test('#1843 子午流注：網址 #/ziwu、#/ziwu/GB，一般穴位網址不受影響', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.deepEqual(mod.parseZiwuHash('#/ziwu'), { id: '' });
  assert.deepEqual(mod.parseZiwuHash('#/ziwu/GB'), { id: 'GB' });
  assert.deepEqual(mod.parseZiwuHash('#/ziwu/gb'), { id: 'GB' });
  assert.deepEqual(mod.parseZiwuHash('#/ziwu/XX'), { id: '' });
  assert.equal(mod.parseZiwuHash('#/LI4'), null);
  assert.equal(mod.parseZiwuHash(''), null);
});

test('#1843 子午流注：十二條經都有全身圖路線，主要視角有線；pointAlong 沿線取位置', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  for (const e of mod.ZIWU) {
    const views = mod.ziwuViewsFor(data, e.id);
    assert.ok(views.length >= 1, e.id + ' 至少有一張全身圖路線');
    assert.equal(views[0], mod.ziwuWalk(data, e.id).segs[0].view, e.id + ' 走一圈起點所在的視圖排第一');
    assert.ok(views.every((v) => mod.ZIWU_VIEWS.includes(v)));
    assert.ok(mod.buildRoute(data, e.id, views[0]).paths.every((p) => p.length >= 2));
  }
  assert.deepEqual(mod.ziwuViewsFor(data, 'GB').slice(0, 2), ['front', 'back']);
  assert.equal(mod.ZIWU_PRIMARY_VIEW.BL, 'back');
  assert.equal(mod.ziwuViewsFor(data, 'BL')[0], 'front', '膀胱經剛選到時先看起點睛明所在的正面');
  const pts = [{ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 10, y: 10 }];
  assert.deepEqual(mod.pointAlong(pts, 0), { x: 0, y: 0 });
  assert.deepEqual(mod.pointAlong(pts, 0.5), { x: 10, y: 0 });
  assert.deepEqual(mod.pointAlong(pts, 0.75), { x: 10, y: 5 });
  assert.deepEqual(mod.pointAlong(pts, 1), { x: 10, y: 10 });
  assert.equal(mod.pointAlong([], 0.5), null);
});

function fakeEnv() {
  const env = { t: 0, timers: new Map(), nextId: 1, log: [], created: 0, cleared: 0 };
  env.now = () => env.t;
  env.setInterval = (fn, ms) => { const id = env.nextId++; env.timers.set(id, { fn, ms }); env.created++; return id; };
  env.clearInterval = (id) => { if (env.timers.delete(id)) env.cleared++; };
  env.onChange = (s, kind) => env.log.push({ s, kind });
  env.advance = (ms) => { for (let left = ms; left > 0; left -= 40) { env.t += Math.min(40, left); for (const t of [...env.timers.values()]) t.fn(); } };
  return env;
}

test('#1843 子午流注播放器：播放自動銜接下一時辰、十二條繞完回到寅時、暫停與停止清掉計時器', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const env = fakeEnv();
  const p = mod.createZiwuPlayer(env, 10);
  assert.deepEqual(p.state(), { index: 10, progress: 0, playing: false, speed: 1 });
  assert.equal(p.isTimerActive(), false);
  p.play();
  assert.equal(p.isTimerActive(), true);
  assert.equal(env.timers.size, 1);
  p.play(); // 重複按播放不會多開計時器
  assert.equal(env.timers.size, 1);
  env.advance(mod.ZIWU_MS_PER_MERIDIAN / 2);
  assert.equal(p.state().index, 10);
  assert.ok(Math.abs(p.state().progress - 0.5) < 0.02);
  env.advance(mod.ZIWU_MS_PER_MERIDIAN / 2 + 80);
  assert.equal(p.state().index, 11, '子時膽經流完接丑時肝經');
  env.advance(mod.ZIWU_MS_PER_MERIDIAN);
  assert.equal(p.state().index, 0, '丑時肝經流完接回寅時肺經（循環）');
  assert.ok(env.log.some((l) => l.kind === 'step') && env.log.some((l) => l.kind === 'frame'));
  // 繞完整整一圈（12 條）
  const seen = new Set();
  const unsub = env.onChange;
  env.onChange = (s, k) => { seen.add(s.index); unsub(s, k); };
  const q = mod.createZiwuPlayer(Object.assign({}, env, { onChange: env.onChange }), 0);
  q.play();
  env.advance(mod.ZIWU_MS_PER_MERIDIAN * 12 + 400);
  assert.equal(seen.size, 12);
  q.stop();
  p.pause();
  assert.equal(p.isTimerActive(), false);
  const idx = p.state().index;
  env.advance(mod.ZIWU_MS_PER_MERIDIAN * 3);
  assert.equal(p.state().index, idx, '暫停後不再前進');
  assert.equal(env.timers.size, 0);
});

test('#1843 子午流注播放器：上一時辰／下一時辰／跳到某時辰（含播放中、循環邊界）、速度、stop 不留計時器', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const env = fakeEnv();
  const p = mod.createZiwuPlayer(env, 0);
  p.prev();
  assert.equal(p.state().index, 11, '寅時上一個回到丑時');
  p.next();
  assert.equal(p.state().index, 0);
  p.goto(7);
  assert.equal(p.state().index, 7);
  assert.equal(p.state().progress, 0);
  p.goto(23);
  assert.equal(p.state().index, 11);
  p.play();
  env.advance(mod.ZIWU_MS_PER_MERIDIAN / 2);
  p.next();
  assert.equal(p.state().index, 0);
  assert.equal(p.state().progress, 0, '換時辰從頭流');
  assert.equal(p.state().playing, true);
  p.setSpeed(2);
  assert.equal(p.state().speed, 2);
  env.advance(mod.ZIWU_MS_PER_MERIDIAN / 2 + 80);
  assert.equal(p.state().index, 1, '2× 速度減半時間就流完');
  p.setSpeed(3);
  assert.equal(p.state().speed, 1, '只有 1× 與 2×');
  // 離開子午流注：stop 一定清掉計時器

  p.stop();
  assert.equal(p.state().playing, false);
  assert.equal(p.isTimerActive(), false);
  assert.equal(env.timers.size, 0);
  assert.equal(env.created, env.cleared, '建立的計時器都已清掉');
  p.stop(); // 重複 stop 沒事
  // 播放→暫停→再播放：每次都只有一個計時器
  p.play(); p.pause(); p.play(); p.stop();
  assert.equal(env.timers.size, 0);
  assert.equal(env.created, env.cleared);
  // 分頁被凍結後回來，一次最多只前進一小段，不會跳好幾條
  p.goto(0); p.play();
  env.t += 60000; env.timers.forEach((t) => t.fn());
  assert.ok(p.state().index <= 1);
  p.stop();
});

test('#2073 子午流注重播本經：從 progress 0 流過各段，流完停在同一條（index 不變、計時器清掉），之後走一圈照常銜接', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const env = fakeEnv();
  const p = mod.createZiwuPlayer(env, 4);
  const M = mod.ZIWU_MS_PER_MERIDIAN;
  p.replayCurrent();
  assert.equal(p.state().index, 4);
  assert.equal(p.state().progress, 0, '重播本經從起點開始');
  assert.equal(p.state().playing, true);
  assert.equal(p.isReplayOne(), true);
  assert.equal(env.timers.size, 1);
  // 經過跨視圖經絡的各段：progress 單調前進，index 不變
  const walk = mod.ziwuWalk(data, mod.ZIWU[4].id);
  const segsSeen = new Set();
  let prev = 0;
  for (let i = 0; i < 12; i++) {
    env.advance(M / 14);
    const st = p.state();
    assert.equal(st.index, 4);
    assert.ok(st.progress > prev, '流光持續前進');
    prev = st.progress;
    segsSeen.add(mod.ziwuSegmentAt(walk, st.progress));
  }
  assert.ok(segsSeen.size >= 1);
  env.advance(M);
  assert.deepEqual(p.state(), { index: 4, progress: 1, playing: false, speed: 1 }, '流完停在同一條的終點');
  assert.equal(p.isTimerActive(), false);
  assert.equal(env.timers.size, 0);
  env.advance(M * 3);
  assert.equal(p.state().index, 4, '停住後不會自己跳下一個時辰');
  assert.equal(p.state().progress, 1);
  // 停在終點後按 ▶ 走一圈：從這一條起點開始，之後照常銜接
  p.play();
  assert.equal(p.state().progress, 0);
  assert.equal(p.isReplayOne(), false);
  env.advance(M + 80);
  assert.equal(p.state().index, 5, '走一圈流完接下一條');
  p.stop();
  // 2× 速度：一半時間流完本經
  p.goto(7);
  p.setSpeed(2);
  p.replayCurrent();
  env.advance(M / 2 + 80);
  assert.deepEqual([p.state().index, p.state().progress, p.state().playing], [7, 1, false], '2× 重播本經也停在同一條');
  assert.equal(env.timers.size, 0);
  assert.equal(env.created, env.cleared, '建立的計時器都已清掉');
});

test('#2073 子午流注重播本經：跨視圖經絡會依序經過每一段；播放中重播、走一圈／上下時辰不會殘留只播本經狀態', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const M = mod.ZIWU_MS_PER_MERIDIAN;
  const multi = mod.ZIWU.find((e) => mod.ziwuWalk(data, e.id).segs.length > 1);
  assert.ok(multi, '有跨視圖的經絡');
  const env = fakeEnv();
  const p = mod.createZiwuPlayer(env, multi.idx);
  const walk = mod.ziwuWalk(data, multi.id);
  p.replayCurrent();
  const segs = new Set([0]);
  for (let i = 0; i < 60 && p.state().playing; i++) { env.advance(M / 50); if (p.state().playing) segs.add(mod.ziwuSegmentAt(walk, p.state().progress)); }
  assert.equal(segs.size, walk.segs.length, '重播本經經過這條經的每一段（自動換視圖）');
  assert.equal(p.state().index, multi.idx);
  assert.equal(p.state().progress, 1);
  // 走一圈播放中按重播本經：目前這條從頭重流，之後流完停在同一條
  p.goto(2);
  p.play();
  env.advance(M / 2);
  p.next();
  env.advance(M / 2);
  assert.equal(p.state().index, 3);
  p.replayCurrent();
  assert.equal(p.state().progress, 0);
  assert.equal(env.timers.size, 1, '播放中重播不會多開計時器');
  env.advance(M * 0.75);
  assert.equal(p.state().index, 3, '從頭重流，所以原本剩一半的時間還不會流完');
  env.advance(M * 0.3);
  assert.deepEqual([p.state().index, p.state().progress, p.state().playing], [3, 1, false]);
  // 重播本經播放中再按重播本經：重新從 0 開始
  p.replayCurrent();
  env.advance(M / 2);
  p.replayCurrent();
  assert.equal(p.state().progress, 0);
  env.advance(M * 0.75);
  assert.equal(p.state().playing, true, '重來後還沒流完');
  // 重播本經播放中按走一圈（暫停）再按走一圈：回到循環模式
  p.toggle();
  assert.equal(p.state().playing, false);
  p.toggle();
  assert.equal(p.isReplayOne(), false);
  env.advance(M);
  assert.equal(p.state().index, 4, '走一圈照常接下一個時辰');
  // 重播本經播放中按上／下一時辰：清掉只播本經，繼續循環
  p.replayCurrent();
  p.next();
  assert.equal(p.isReplayOne(), false);
  assert.equal(p.state().index, 5);
  env.advance(M + 80);
  assert.equal(p.state().index, 6, '下一時辰後照常循環');
  p.replayCurrent();
  p.prev();
  assert.equal(p.isReplayOne(), false);
  env.advance(M + 80);
  assert.equal(p.state().index, 6);
  p.replayCurrent();
  p.goto(9);
  assert.equal(p.isReplayOne(), false);
  env.advance(M + 80);
  assert.equal(p.state().index, 10, '跳到某時辰後照常循環');
  p.stop();
  assert.equal(env.timers.size, 0);
  assert.equal(env.created, env.cleared);
});

test('#2073 子午流注重播本經：控制列有「↻ 重播本經」、再點目前時辰重播、[R] 快捷鍵與提示列', () => {
  const html = read('meridian.html');
  assert.match(html, /<button type="button" class="mer-z-btn mer-z-replay" data-z-replay[^>]*>↻ 重播本經<\/button>/);
  assert.match(html, /data-mer-keys-ziwu[^>]*>[\s\S]*?<b>\[R\]<\/b> 重播本經/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /if \(i === player\.state\(\)\.index\) zReplayCurrent\(\);/);
  assert.match(js, /zReplayBtn\.addEventListener\('click', zReplayCurrent\)/);
  assert.match(js, /if \(e\.key === 'r' \|\| e\.key === 'R'\) \{ e\.preventDefault\(\); zReplayCurrent\(\); return; \}/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-z-row3 \{ grid-template-columns: 1fr; \}/);
});

test('#1843 子午流注：頁面有第三個分頁、時間條、控制列，離開／換頁會停止播放，且離線快取版本升級', () => {
  const html = read('meridian.html');
  assert.match(html, /data-mer-ziwu-open[^>]*>子午流注</);
  assert.match(html, /data-mer-mode="points"[^>]*>穴位</);
  assert.match(html, /data-mer-filter-toggle/);
  assert.doesNotMatch(html, /data-mer-mode="(meridian|region)"/);
  for (const k of ['data-z-grid', 'data-z-play', 'data-z-prev', 'data-z-next', 'data-z-now', 'data-z-go', 'data-z-stage', 'data-z-views']) assert.ok(html.includes(k), k);
  assert.match(html, /data-z-speed="1"/);
  assert.match(html, /data-z-speed="2"/);
  assert.match(html, /▶ 走一圈/);
  assert.match(html, /◀ 上一時辰/);
  assert.match(html, /下一時辰 ▶/);
  assert.match(html, /回到現在/);
  assert.doesNotMatch(html, /打卡/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /function leaveZiwu\(\) \{\s*player\.stop\(\);/);
  assert.match(js, /if \(!zView\.hidden\) leaveZiwu\(\);/);
  assert.match(js, /addEventListener\('pagehide', \(\) => player\.stop\(\)\)/);
  assert.match(js, /new win\.Date\(\)\.getHours\(\)/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
  assert.doesNotMatch(read('meridian-sw.js'), /meridian-v12-/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-mode \{[^}]*grid-template-columns: repeat\(4, minmax\(0, 1fr\)\)/);
});

test('#1845 膀胱經：內外兩線同步往下、在委中會合成單一光點，左右腿同步', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const route = mod.buildRoute(data, 'BL', 'back');
  const plan = mod.planFlow(route, 540, 960);
  assert.equal(plan.labelSide, 'R');
  for (const side of ['L', 'R']) {
    const mine = plan.chains.filter((c) => c.side === side);
    const main = mine.find((c) => c.seq === 0);
    const outer = mine.find((c) => c.seq === 1);
    assert.ok(main && outer, side);
    assert.equal(outer.merge, 'BL40');
    const t = (c, code) => c.anchors.find((a) => a.code === code).t;
    assert.ok(Math.abs(outer.b - t(main, 'BL40')) < 1e-9, '外線與內線同時抵達委中');
    assert.ok(Math.abs(outer.a - t(main, 'BL11')) < 0.03 || Math.abs(outer.a - t(main, 'BL13')) < 0.03, '進入背部時才同步出發');
    assert.ok(t(outer, 'BL54') < t(main, 'BL40'));
    // 過了委中只剩主線一顆光點往下
    const pAfter = (t(main, 'BL40') + t(main, 'BL67')) / 2;
    const fr = mod.flowFrame(plan, pAfter);
    assert.equal(fr.heads.filter((h, i) => h && plan.chains[i].side === side).length, 1);
    const pBack = (outer.a + outer.b) / 2;
    assert.equal(mod.flowFrame(plan, pBack).heads.filter((h, i) => h && plan.chains[i].side === side).length, 2, '背部內外兩線各一顆');
  }
  // 左右對稱：同一時間兩腿光點高度相近
  const fr = mod.flowFrame(plan, 0.85);
  const ys = fr.heads.map((h, i) => (h ? { y: h.y, side: plan.chains[i].side } : null)).filter(Boolean);
  const yl = ys.find((h) => h.side === 'L').y;
  const yr = ys.find((h) => h.side === 'R').y;
  assert.ok(Math.abs(yl - yr) < 12, yl + ' vs ' + yr);
  assert.equal(mod.flowFrame(plan, 2).heads.filter(Boolean).length, 0, '一輪走完什麼都不顯示');
});

test('#1845 光點經過穴位：該穴亮起、只在單側標穴名，標籤不超出圖框', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const plan = mod.planFlow(mod.buildRoute(data, 'LU', 'front'), 540, 960);
  const main = plan.chains.find((c) => c.side === 'R');
  const an = main.anchors.find((a) => a.code === 'LU5');
  const left = plan.chains.find((c) => c.side === 'L').anchors.find((a) => a.code === 'LU5');
  const fr = mod.flowFrame(plan, Math.max(an.t, left.t) + 0.001, 0.05);
  assert.equal(fr.label.code, 'LU5');
  assert.ok(fr.hits.has(mod.flowHitKey('LU5', an.x, an.y)));
  assert.ok(fr.hits.has(mod.flowHitKey('LU5', left.x, left.y)), '兩側穴位都亮起');
  assert.ok(main.anchors.every((a) => a.x > 270), '只標畫面右側');
  assert.equal(mod.flowFrame(plan, an.t - 0.001, 0.05).label?.code === 'LU5', false, '還沒到不標');
  for (const a of [{ x: 535, y: 5 }, { x: 3, y: 955 }, { x: 270, y: 480 }]) {
    const b = mod.flowLabelBox(a, '委中', 1, 540, 960);
    assert.ok(b.x >= 0 && b.x + b.w <= 540 && b.y >= 0 && b.y + b.h <= 960, JSON.stringify(b));
  }
  // 依部位模式仍然 0 經絡線、0 流光
  const js = read('js/meridian-pwa.js');
  assert.match(js, /if \(!regionOnly\) \{\s*for \(const chain of route\.paths\)[^]*?plan = planFlow\(route, W, H\);\s*\}/);
});

test('#1845 廉泉貼近下巴、人迎上移外開；肘關節正面新圖 4 穴由尺側到橈側排列', () => {
  const P = (c) => data.points.find((p) => p.code === c);
  const m = (c, v) => P(c).marks.filter((k) => k.view === v);
  assert.ok(m('CV23', 'head-front')[0].y < 0.66);
  const st9 = m('ST9', 'head-front');
  assert.ok(st9.every((k) => k.y < 0.675));
  assert.ok(Math.abs(st9[1].x - st9[0].x) > 0.14, '人迎略外開');
  assert.ok(m('CV23', 'front')[0].y < 0.165 && m('ST9', 'front').every((k) => k.y < 0.17));
  const xs = ['HT3', 'PC3', 'LU5', 'LI11'].map((c) => m(c, 'elbow-front')[0]);
  for (let i = 1; i < xs.length; i++) assert.ok(xs[i].x > xs[i - 1].x);
  assert.ok(xs.every((k) => k.y > 0.52 && k.y < 0.56), '都在自然站姿新圖的肘橫紋上');
});

test('走向改講義寫法「X走Y」：十二經對應正確，詳情頁與子午流注卡片的走向標籤在經絡名旁', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const want = {
    LU: '胸走手', PC: '胸走手', HT: '胸走手',
    LI: '手走頭', TE: '手走頭', SI: '手走頭',
    ST: '頭走足', BL: '頭走足', GB: '頭走足',
    SP: '足走胸', KI: '足走胸', LR: '足走胸'
  };
  for (const [id, dir] of Object.entries(want)) assert.equal(mod.meridianDirection(id), dir, id);
  assert.equal(Object.keys(want).length, 12);
  // 任脈、督脈、經外奇穴不屬於十二經循行，不顯示走向
  for (const id of ['CV', 'GV', 'EX', '', undefined]) assert.equal(mod.meridianDirection(id), '', String(id));
  const html = read('meridian.html');
  // 子午流注：走向標籤移到經絡名（與代碼）同一行，不再放在第一行右上角
  assert.match(html, /<p class="mer-z-l2">[\s\S]*?data-z="name"[\s\S]*?data-z="code"[\s\S]*?class="mer-z-dir" data-z="dir"[\s\S]*?<\/p>/);
  const l1 = /<p class="mer-z-l1">[^]*?<\/p>/.exec(html);
  assert.ok(l1 && !l1[0].includes('data-z="dir"'), '第一行不再放走向');
  // 依經絡詳情：經絡名旁邊有走向標籤
  assert.match(html, /data-d="meridian"><\/span><span class="mer-dir-tag" data-d="direction" hidden>/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-z-dir, \.mer-dir-tag \{[^}]*border: 2px solid var\(--m-yellow\)/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('#1858 走一圈自動換視圖：每條經依穴位順序經過哪些視圖，沒有任何穴位在走一圈時看不到', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const report = [];
  for (const id of [...mod.ZIWU.map((e) => e.id), 'CV', 'GV']) {
    const walk = mod.ziwuWalk(data, id);
    const mer = data.meridians.find((m) => m.id === id);
    assert.deepEqual(walk.missing, [], id + ' 沒有穴位是全身三張圖都看不到的');
    assert.ok(walk.segs.length >= 1, id);
    // 進度 0–1 被各段完整、依序切開
    assert.equal(walk.segs[0].a, 0);
    assert.equal(walk.segs[walk.segs.length - 1].b, 1);
    walk.segs.forEach((s, k) => {
      assert.ok(s.b > s.a, id + ' 第 ' + k + ' 段有時間');
      if (k) assert.equal(s.a, walk.segs[k - 1].b);
      assert.ok(mod.ZIWU_VIEWS.includes(s.view), id + ' 只用全身圖');
      // 這一段的每個穴位在這張圖上都有標點，而且流光路線真的會經過它（光點會停在那一穴、亮起、標名字）
      const route = mod.ziwuSegmentRoute(data, id, s);
      const onPath = new Set();
      for (const p of route.paths) for (const q of p) if (q.code) onPath.add(q.code);
      for (const c of s.codes) {
        assert.ok(byCode.get(c).marks.some((m) => m.view === s.view), id + ' ' + c + ' 在 ' + s.view + ' 有標點');
        assert.ok(onPath.has(c), id + ' ' + c + ' 在第 ' + k + ' 段路線上');
      }
    });
    // 整條經的每個穴位都被某一段涵蓋
    const covered = new Set(walk.segs.flatMap((s) => s.codes));
    for (const c of mer.codes) assert.ok(covered.has(c), id + ' ' + c + ' 被走一圈涵蓋');
    // 相鄰兩段一定換了視圖（同一張圖不重複切）
    for (let k = 1; k < walk.segs.length; k++) assert.notEqual(walk.segs[k].view, walk.segs[k - 1].view, id);
    report.push(id + ' ' + walk.segs.map((s) => s.view + '(' + s.codes[0] + '→' + s.codes[s.codes.length - 1] + ')').join(' → '));
  }
  if (process.env.MERIDIAN_WALK_REPORT) console.log(report.join('\n'));
  const views = (id) => mod.ziwuWalk(data, id).segs.map((s) => s.view);
  assert.deepEqual(views('LI'), ['back', 'front'], '大腸經：商陽到曲池的手臂在背面圖，肩髃以上到臉在正面圖');
  assert.equal(mod.ziwuWalk(data, 'LI').segs[0].codes[0], 'LI1');
  assert.equal(mod.ziwuWalk(data, 'LI').segs[1].codes[0], 'LI14');
  assert.deepEqual(views('BL'), ['front', 'back'], '膀胱經：睛明、攢竹在正面，其餘在背面');
  const bl = mod.ziwuWalk(data, 'BL');
  assert.deepEqual(bl.segs[0].codes, ['BL1', 'BL2']);
  assert.ok(bl.segs[1].codes.includes('BL67'), '至陰在背面那一段');
  assert.ok(bl.segs[1].codes.includes('BL52') && bl.segs[1].codes.includes('BL40'), '外側線併入背面那一段');
  for (const id of ['LU', 'ST', 'HT', 'PC', 'LR']) assert.deepEqual(views(id), ['front'], id + ' 全程同一張圖，不切換');
  assert.equal(mod.ziwuSegmentAt(bl, 0), 0);
  assert.equal(mod.ziwuSegmentAt(bl, bl.segs[0].b - 0.001), 0);
  assert.equal(mod.ziwuSegmentAt(bl, bl.segs[0].b), 1);
  assert.equal(mod.ziwuSegmentAt(bl, 1), 1);
});

test('#1858 走一圈每段的光點：單點段落也有光點與穴名；膀胱經背面那一段內外線仍在委中會合', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const walk = mod.ziwuWalk(data, 'KI');
  const first = walk.segs[0]; // 湧泉單獨在正面
  assert.deepEqual(first.codes, ['KI1']);
  const plan = mod.planFlow(mod.ziwuSegmentRoute(data, 'KI', first), 540, 960);
  const fr = mod.flowFrame(plan, 0.3, 0.5);
  assert.ok(fr.heads.some((h) => h), '單點段落有光點');
  assert.equal(fr.label && fr.label.code, 'KI1', '標出湧泉');
  const bl = mod.ziwuWalk(data, 'BL');
  const bp = mod.planFlow(mod.ziwuSegmentRoute(data, 'BL', bl.segs[1]), 540, 960);
  const branch = bp.chains.find((c) => c.seq === 1);
  assert.ok(branch && branch.merge === 'BL40', '外側線在委中會合');
  // 只有一側標穴名
  const labels = new Set();
  for (let k = 0; k <= 200; k++) { const f = mod.flowFrame(bp, k / 200, 0.05); if (f.label) labels.add(f.label.code); }
  assert.ok(labels.has('BL67') && labels.has('BL40') && labels.has('BL11'), '背面那一段的穴名都標得到');
});

test('#1858 走一圈畫面：自動切視圖（淡入淡出、分頁同步）、手動點視圖停止自動切換，快取升到 v13', () => {
  const js = read('js/meridian-pwa.js');
  assert.match(js, /ziwuSegmentAt\(z\.walk, s\.progress\)/);
  assert.match(js, /function zSwitchSeg\(k\)/);
  assert.match(js, /zShowView\(seg\.view, true\)/);
  assert.match(js, /classList\.add\('is-swap'\)/);
  assert.match(js, /if \(!z\.manual && z\.walk && z\.walk\.segs\.length\)/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-fig\.is-swap \{ opacity: 0; \}/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
  assert.doesNotMatch(read('meridian-sw.js'), /meridian-v12-/);
});


/* ───────────── #1861 肩背校正、返回按鈕、上一經／下一經 ───────────── */

test('#1861 補秉風 SI12：共 165 穴，小腸經順序 SI11 → SI12 → SI13，定位與主治有字', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(data.points.length, 165);
  assert.equal(new Set(data.points.map((p) => p.code)).size, 165);
  const p = data.points.find((x) => x.code === 'SI12');
  assert.equal(p.name, '秉風');
  assert.equal(p.meridianId, 'SI');
  assert.ok(p.zhuyin && p.loc.includes('天宗') && p.fx.length > 5 && p.fxLine);
  assert.doesNotMatch(JSON.stringify(p), /打卡/);
  const si = data.meridians.find((m) => m.id === 'SI');
  const seq = mod.orderedCodes(si.codes);
  assert.equal(seq[seq.indexOf('SI11') + 1], 'SI12');
  assert.equal(seq[seq.indexOf('SI12') + 1], 'SI13');
  const o = mod.jumpOptions(data);
  assert.ok(o.meridians.some((x) => x.value === 'meridian:SI' && x.label === '手太陽小腸經（13 穴）'));
  assert.match(read('../../../../../README.md'), /共 165 穴/);
});

test('#1861 小腸經肩背：肩中俞、肩外俞由頸根往外下，曲垣回到肩胛岡內側端（近肩胛骨內緣），秉風在天宗正上方', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const at = (code, view) => byCode.get(code).marks.filter((m) => m.view === view);
  for (const [view, w, h] of [['upper-back', 864, 1152], ['back', 720, 1280]]) {
    const L = (c) => { const ms = at(c, view); return ms.reduce((a, b) => (a.x < b.x ? a : b)); }; // 畫面左側那點
    const a = L('SI15'); const b = L('SI14'); const c = L('SI13');
    // 肩中俞（旁開 2 寸）→ 肩外俞（旁開 3 寸）：x 往外（變小）、y 往下（變大）
    assert.ok(a.x > b.x, view + ' 肩外俞在肩中俞外側');
    assert.ok(a.y < b.y && b.y < c.y, view + ' 由上往下');
    // 曲垣在肩胛岡內側端、近肩胛骨內緣：與肩外俞（旁開 3 寸）橫向相近，明顯在秉風、天宗內側，不再偏到肩胛骨外側
    assert.ok(Math.abs(c.x - b.x) * w < 0.03 * w, view + ' 曲垣與肩外俞橫向相近');
    assert.ok((c.x - L('SI12').x) * w > 0.02 * w, view + ' 曲垣在秉風內側');
    assert.ok((c.x - L('SI11').x) * w > 0.015 * w, view + ' 曲垣在天宗內側');
    // 天宗、秉風在肩胛骨中央，明顯在外側的肩貞、臑俞內側
    assert.ok((L('SI11').x - L('SI9').x) * w > 0.04 * w && (L('SI11').x - L('SI10').x) * w > 0.04 * w, view + ' 天宗在肩貞、臑俞內側');
    for (const code of ['SI9', 'SI10', 'SI11', 'SI12', 'SI13', 'SI14', 'SI15']) assert.equal(at(code, view).length, 2, view + ' ' + code + ' 左右各一點');
    // 秉風在天宗正上方，曲垣在秉風上方
    const s11 = L('SI11'); const s12 = L('SI12'); const s13 = L('SI13');
    assert.ok(s12.y < s11.y && s13.y < s12.y, view + ' 天宗 → 秉風 → 曲垣 由下往上');
    assert.ok(Math.abs(s12.x - s11.x) * w < 20, view + ' 秉風在天宗正上方');
    // 臑俞在肩貞正上方
    assert.ok(L('SI10').y < L('SI9').y);
  }
  // 背面全身圖：肩中俞在頸根（與大椎同高），肩外俞與大杼同高，頸根整體上移（大椎在大杼之上、風池不再疊在中線）
  const y = (c) => at(c, 'back')[0].y;
  assert.ok(Math.abs(y('SI15') - y('GV14')) < 0.005, '肩中俞與大椎同高（C7）');
  assert.ok(Math.abs(y('SI14') - y('BL11')) < 0.005, '肩外俞與大杼同高（T1）');
  assert.ok(y('GV14') < y('BL11') && y('BL11') < y('BL12') && y('BL12') < y('BL13') && y('BL13') < y('BL14'));
  assert.ok(y('SI15') < 0.19, '肩中俞在頸根，不再落在肩胛骨上');
  for (const c of ['GB20', 'BL10']) {
    const xs = at(c, 'back').map((m) => m.x);
    assert.ok(Math.abs(xs[0] - xs[1]) > 0.06, c + ' 左右分開，不疊在中線');
  }
  assert.ok(y('GB21') < 0.2 && at('GB21', 'back')[0].x !== at('SI14', 'back')[0].x, '肩井在肩上');
});

test('#1861 少衝 HT9 在小指橈側（靠無名指那一側）、少澤 SI1 在小指尺側外緣：兩者在手掌／手背特寫是相反的邊', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const palm = byCode.get('HT9').marks.find((m) => m.view === 'hand-palm');
  const back = byCode.get('SI1').marks.find((m) => m.view === 'hand-back');
  // 兩張特寫小指都在畫面左側；少衝靠右（無名指那邊）、少澤靠左（最外緣）
  const palmRing = byCode.get('PC9').marks.find((m) => m.view === 'hand-palm');
  assert.ok(palm.x > 0.3 && palm.x < palmRing.x);
  assert.ok(back.x < palm.x - 0.02, '少澤比少衝更外緣');
  assert.equal(byCode.get('HT9').loc, '小指內側指甲旁');
  assert.equal(byCode.get('SI1').loc, '小指外側指甲旁');
});

test('#1861 上一經／下一經：依下拉選單順序在同一組前後移、頭尾接起來；按鈕與下拉選單同一列', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const ms = mod.jumpOptions(data).meridians.map((x) => x.value);
  const rs = mod.jumpOptions(data).regions.map((x) => x.value);
  assert.equal(mod.jumpStep(data, ms[3], 1), ms[4]);
  assert.equal(mod.jumpStep(data, ms[3], -1), ms[2]);
  assert.equal(mod.jumpStep(data, ms[ms.length - 1], 1), ms[0], '最後一條接回第一條');
  assert.equal(mod.jumpStep(data, ms[0], -1), ms[ms.length - 1]);
  assert.equal(mod.jumpStep(data, rs[0], -1), rs[rs.length - 1], '部位也在部位組裡繞圈');
  assert.equal(mod.jumpStep(data, 'meridian:XX', 1), null);
  assert.equal(mod.jumpStep(data, '', 1), null);
  const html = read('meridian.html');
  assert.match(html, /data-mer-jump-prev[^>]*>◀ 上一經</);
  assert.match(html, /data-mer-jump-next[^>]*>下一經 ▶</);
  assert.ok(html.indexOf('data-mer-jump-prev') < html.indexOf('data-mer-jump>') || html.indexOf('data-mer-jump-prev') < html.indexOf('data-mer-jump '));
  const js = read('js/meridian-pwa.js');
  assert.match(js, /jumpPrev\.addEventListener\('click', \(\) => stepJump\(-1\)\)/);
  assert.match(js, /jumpNext\.addEventListener\('click', \(\) => stepJump\(1\)\)/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-jump-step[^}]*min-height: 40px/);
});

test('#1861 從子午流注「看此經穴位」進詳情頁：多一顆「回十二時辰」，「回清單」回穴位清單；從清單進來維持單一「回清單」', () => {
  const html = read('meridian.html');
  assert.match(html, /<button type="button" class="mer-back" data-mer-back>◀ 回清單<\/button>\s*<button type="button" class="mer-back" data-mer-back-ziwu hidden>◀ 回十二時辰<\/button>/);
  const js = read('js/meridian-pwa.js');
  // 只有 zOpenMeridian 會設 fromZiwu = true；進到十二時辰頁或按回清單就清掉
  assert.equal((js.match(/state\.fromZiwu = true/g) || []).length, 1);
  assert.match(js, /function zOpenMeridian\(\)[\s\S]*?state\.fromZiwu = true;[\s\S]*?win\.location\.hash = '#\/' \+ encodeURIComponent\(first\);/);
  assert.match(js, /if \(backZiBtn\) backZiBtn\.hidden = !state\.fromZiwu;/);
  assert.match(js, /function leaveToList\(\) \{\s*if \(!state\.fromZiwu\) \{ leaveDetail\(\); return; \}\s*state\.fromZiwu = false;/);
  assert.match(js, /backListBtn\.addEventListener\('click', leaveToList\)/);
  assert.match(js, /backZiBtn\.addEventListener\('click', leaveDetail\)/);
  assert.match(js, /setMode\('ziwu'\);\s*state\.fromZiwu = false;/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-back\[hidden\] \{ display: none; \}/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});


test('#1861 腎經正面：由湧泉沿小腿內側、大腿內側往上，貼中線旁開進腹部（不繞去大腿外側）', () => {
  const ki = data.routes.front.KI.vias;
  const L = ki['KI1>KI16@L'];
  const R = ki['KI1>KI16@R'];
  assert.ok(L && R && L.length >= 8);
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const front = (c) => byCode.get(c).marks.filter((m) => m.view === 'front');
  const xl = Math.min(...front('KI1').map((m) => m.x));
  const xr = Math.max(...front('KI1').map((m) => m.x));
  for (let i = 1; i < L.length; i++) assert.ok(L[i][1] < L[i - 1][1], '由下往上');
  // 畫面左腿：內側輪廓在 x≈0.46（0.43 在腿中央、更小就是外側），路線一路在 0.43～0.5 之間、由下往上逐漸往中線收
  for (const [x] of L) assert.ok(x > 0.43 && x < 0.5, '左側靠內：' + x);
  for (const [x] of R) assert.ok(x < 0.58 && x > 0.5, '右側靠內：' + x);
  assert.ok(L[L.length - 1][0] > L[0][0] + 0.015, '往上逐漸靠向中線');
  assert.ok(L[0][0] > xl + 0.01 && R[0][0] < xr - 0.01, '腳踝處比湧泉更靠內側');
  // 腹部：肓俞貼中線（臍旁 0.5 寸），神封在其上方外側 2 寸
  const k16 = front('KI16'); const k23 = front('KI23');
  assert.ok(Math.abs(k16[0].x - 0.5) < 0.03 && k23[0].y < k16[0].y);
  assert.ok(Math.abs(k23[0].x - 0.5) > Math.abs(k16[0].x - 0.5));
});

test('#1861 勞宮 PC8 手掌特寫：在遠端掌紋上、第 3、4 掌骨之間偏無名指（不在掌心偏腕處），文字不變', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const pc8 = byCode.get('PC8');
  const m = pc8.marks.find((k) => k.view === 'hand-palm');
  const pc9 = byCode.get('PC9').marks.find((k) => k.view === 'hand-palm');
  assert.equal(pc8.loc, '中指無名指屈指間掌紋上');
  assert.ok(m.y > 0.34 && m.y < 0.42, '在遠端掌紋高度：' + m.y);
  assert.ok(m.x > pc9.x && m.x < pc9.x + 0.12, '在中指軸線與無名指之間，偏無名指：' + m.x);
  assert.ok(m.y < byCode.get('PC7').marks.find((k) => k.view === 'hand-palm').y - 0.15, '遠離腕橫紋');
});


/* ───────────── #1863 經絡規則頁 ───────────── */

test('#1863 經絡規則：網址 #/rules 與子午流注、穴位網址互不干擾', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(mod.isRulesHash('#/rules'), true);
  assert.equal(mod.isRulesHash('#/ziwu'), false);
  assert.equal(mod.isRulesHash('#/LU1'), false);
  assert.equal(mod.isRulesHash(''), false);
  assert.equal(mod.parseZiwuHash('#/rules'), null);
  assert.equal(mod.rulesFlow, undefined, '流注順序段落已移除');
});

test('#1863 經絡規則頁：清單上方有入口按鈕，五個段落齊全，頁面上每個經絡名稱都能點進該經絡的穴位清單', () => {
  const html = read('meridian.html');
  assert.match(html, /data-mer-rules-open[^>]*>經絡規則<\/button>/);
  assert.match(html, /<section class="mer-rules-view" data-mer-rules-view hidden>/);
  for (const t of ['一、名稱拆解', '二、陰陽與位置', '三、表裡配對', '四、走向口訣', '五、手指量寸法（同身寸）']) assert.ok(html.includes(t), t);
  assert.ok(!html.includes('五、流注順序') && !html.includes('data-r-flow') && !html.includes('data-r-ziwu'), '「五、流注順序」整段拿掉');
  // 名稱拆解：手／足＋陰陽＋臟腑，例 手太陰肺經
  assert.match(html, /手／足<\/span>[\s\S]*?陰陽<\/span>[\s\S]*?臟腑<\/span>/);
  for (const t of ['太陰', '少陰', '厥陰', '太陽', '陽明', '少陽']) assert.ok(html.includes(t), t);
  assert.match(html, /data-mer-link="LU">手太陰肺經<\/button>/);
  // 表裡六組
  const pairs = [['LU', 'LI'], ['PC', 'TE'], ['HT', 'SI'], ['SP', 'ST'], ['LR', 'GB'], ['KI', 'BL']];
  const sec = html.slice(html.indexOf('三、表裡配對'), html.indexOf('四、走向口訣'));
  for (const [yin, yang] of pairs) assert.ok(sec.includes('data-mer-link="' + yin + '"') && sec.includes('data-mer-link="' + yang + '"'), yin + '-' + yang);
  assert.match(sec, /陰經<\/b>（臟）|mer-r-yin">陰經（臟）/);
  // 走向口訣用 App 的 X走Y 標籤樣式
  const dir = html.slice(html.indexOf('四、走向口訣'), html.indexOf('五、手指量寸法'));
  for (const t of ['胸走手', '手走頭', '頭走足', '足走胸']) assert.ok(dir.includes('<span class="mer-dir-tag">' + t + '</span>'), t);
  // 每個十二經都至少有一個可點的名稱；任督、奇穴不在規則頁
  const links = [...html.matchAll(/data-mer-link="([A-Z]+)"/g)].map((m) => m[1]);
  for (const id of ['LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE', 'GB', 'LR']) assert.ok(links.includes(id), id);
  assert.ok(!links.some((id) => ['CV', 'GV', 'EX'].includes(id)));
  assert.doesNotMatch(html, /打卡/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /if \(isRulesHash\(win\.location\.hash\)\)/);
  assert.match(js, /function openMeridianList\(id\)[\s\S]*?state\.mode = 'meridian';\s*state\.key = id;/);
  assert.match(js, /win\.location\.hash = '#\/rules'/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-mode \{ display: grid; grid-template-columns: repeat\(4, minmax\(0, 1fr\)\)/);
  assert.match(css, /\.mer-shell\[data-mode="rules"\] \.mer-pager[^{]*\{ display: none; \}/);
});

test('經絡規則頁：第五段改為「手指量寸法（同身寸）」，四種量法各用真人手照片（webp）加黃色量尺線 SVG，照片放自家靜態資源並預先快取，離線可用', () => {
  const html = read('meridian.html');
  const sec = html.slice(html.indexOf('五、手指量寸法（同身寸）'), html.indexOf('<p class="mer-r-note">'));
  assert.ok(sec.length > 0);
  for (const t of ['拇指同身寸', '中指同身寸', '二指寸', '三指寸（橫指同身寸）', '食指前兩節（輔助量法）', '一夫法（橫指同身寸）']) assert.ok(sec.includes('<h3 class="mer-cun-h">' + t + '</h3>'), t);
  for (const t of ['指間關節最寬處', '中節內側兩端橫紋頭之間', '食指、中指併攏', '食指到小指四指併攏', '內踝尖上 3 寸', '對方自己的手指比例']) assert.ok(sec.includes(t), t);
  for (const k of ['thumb', 'middle', 'two', 'three', 'index2', 'four']) {
    const i = sec.indexOf('data-cun="' + k + '"');
    assert.ok(i >= 0, k);
    const item = sec.slice(i, sec.indexOf('</div>', sec.indexOf('</svg>', i)));
    assert.match(item, /<svg class="mer-cun-svg" viewBox="[^"]+" role="img" aria-label="[^"]+"/, k + ' 有示意圖');
  }
  assert.equal((sec.match(/<svg /g) || []).length, 6);
  assert.match(sec, />1 寸</); assert.match(sec, />1\.5 寸</); assert.match(sec, />3 寸</);
  assert.doesNotMatch(sec, /<img|https?:\/\//, '不引用外部圖片');
  const sw = read('meridian-sw.js');
  for (const k of ['thumb', 'middle', 'two', 'three', 'index2', 'four']) {
    assert.ok(sec.includes('<image href="/meridian-data/cun-' + k + '.webp"'), k + ' 照片');
    const size = statSync(join(publicRoot, 'meridian-data', 'cun-' + k + '.webp')).size;
    assert.ok(size > 3000 && size <= 80 * 1024, k + ' 照片大小 ' + size);
    assert.ok(sw.includes("'" + k + "'"), '離線快取 ' + k);
  }
  assert.match(sw, /CUN_PHOTOS\.map\(\(k\) => '\/meridian-data\/cun-' \+ k \+ '\.webp'\)/);
  assert.equal((sec.match(/stroke="#ffff55"/g) || []).length >= 7, true, '黃色量尺線');
  assert.doesNotMatch(html, /data-r-ziwu|data-r-flow/);
  const js = read('js/meridian-pwa.js');
  assert.doesNotMatch(js, /rulesFlow|data-r-ziwu|renderRules/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-cun-svg \{ display: block; width: 100%; max-width: 300px;/);
  assert.doesNotMatch(css, /\.mer-r-flow|\.mer-r-no\b/);
});

test('經絡規則頁：新增第六段「穴位方位：內外側與內外旋」，說明基準姿勢、橫向內外與陰陽面內外側面兩種用法、內旋外旋，快取升到 meridian-v33', () => {
  const html = read('meridian.html');
  const i = html.indexOf('六、穴位方位：內外側與內外旋');
  assert.ok(html.indexOf('五、手指量寸法（同身寸）') < i, '第六段接在手指量寸法之後');
  assert.ok(i < html.indexOf('<p class="mer-r-note">'), '第六段在頁尾註記之前');
  const sec = html.slice(i, html.indexOf('</article>', i));
  for (const t of ['基準姿勢（標準解剖姿勢）', '掌心朝前', '大拇指朝外、小指朝內', '不隨當下擺的姿勢改變',
    '兩種常見用法', '橫向「內／外」', '小指側（<b>尺側</b>）', '大拇指側（<b>橈側</b>）', '大腳趾側（<b>脛側</b>）', '小腳趾側（<b>腓側</b>）',
    '肘紋大筋<b>外</b>', '拇指側（橈側）', '大筋<b>內</b>', '小指側（尺側）',
    '陰陽面「內側面／外側面」', '掌面</b>（陰面', '手背面</b>（陽面', '朝身體中線側', 
    '內旋 vs 外旋', '往中線轉', '內八', '外八', '旋前', '旋後', '口語常稱內旋', '口語常稱外旋']) assert.ok(sec.includes(t), t);
  assert.equal((sec.match(/<table class="mer-r-table">/g) || []).length, 3, '三張對照表');
  assert.match(sec, /<h3 class="mer-r-sub">/);
  assert.doesNotMatch(html, /打卡/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-r-sub \{[^}]*color: var\(--m-green\)/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('#1863 經絡規則頁離線可用：規則頁就在 /meridian 裡（Service Worker 已預先快取 /meridian），快取升到 v15', () => {
  const sw = read('meridian-sw.js');
  assert.match(sw, /meridian-v37-/);
  assert.doesNotMatch(sw, /meridian-v17-/);
  assert.match(sw, /PRECACHE = \[\s*'\/meridian',/);
});

test('少府 HT8 手掌特寫：上移到遠端掌紋上、第 4、5 掌骨之間，在勞宮尺側且高度相近，文字不變', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const palm = (c) => byCode.get(c).marks.find((k) => k.view === 'hand-palm');
  const ht8 = palm('HT8');
  const pc8 = palm('PC8');
  const ht7 = palm('HT7');
  assert.equal(byCode.get('HT8').loc, '曲小指指尖掌紋上');
  // 小指在畫面左側：少府在勞宮的尺側（x 較小）
  assert.ok(ht8.x < pc8.x - 0.08, '少府在勞宮尺側：' + ht8.x + ' vs ' + pc8.x);
  assert.ok(Math.abs(ht8.y - pc8.y) < 0.03, '與勞宮高度相近：' + ht8.y + ' vs ' + pc8.y);
  assert.ok(ht8.y > 0.34 && ht8.y < 0.41, '在遠端掌紋高度，不在掌心偏腕處：' + ht8.y);
  assert.ok(ht8.y < ht7.y - 0.2, '遠離腕橫紋的神門');
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('#1871 三陰交 SP6：定位錯字改正，背面圖在內踝尖上約 3 寸（復溜 2 寸與築賓 5 寸之間），足內側在脛骨內側緣後方', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  assert.equal(byCode.get('SP6').loc, '內踝尖上3寸，脛骨內側緣後方');
  const back = (c) => byCode.get(c).marks.filter((k) => k.view === 'back').sort((a, b) => a.x - b.x);
  const sp6 = back('SP6');
  const ki3 = back('KI3');
  const ki7 = back('KI7');
  const ki9 = back('KI9');
  assert.equal(sp6.length, 2);
  for (let i = 0; i < 2; i++) {
    // 圖上 y 往下增加：SP6 在太谿（內踝後）上方，介於復溜（2 寸）與築賓（5 寸）之間
    assert.ok(sp6[i].y < ki7[i].y && sp6[i].y > ki9[i].y, 'SP6 在復溜與築賓之間：' + sp6[i].y);
    const cun = (ki3[i].y - ki7[i].y) / 2;
    const up = (ki3[i].y - sp6[i].y) / cun;
    assert.ok(up > 2.5 && up < 3.6, 'SP6 約在內踝尖上 3 寸：' + up.toFixed(2));
    assert.ok(Math.abs(sp6[i].x - ki3[i].x) < 0.012, '背面靠小腿內側緣，與太谿左右相近');
  }
  const fi = (c) => byCode.get(c).marks.find((k) => k.view === 'foot-inner');
  const f6 = fi('SP6');
  const f3 = fi('KI3');
  const f7 = fi('KI7');
  const f9 = fi('KI9');
  assert.ok(f6.y < f7.y && f6.y > f9.y, '足內側 SP6 在復溜與築賓之間');
  assert.ok(f6.x < f7.x - 0.04, '足內側 SP6 在腎經線前方（脛骨內側緣後方）');
  assert.ok(f6.x > 0.71, '足內側 SP6 已從脛骨前緣往後移：' + f6.x);
  assert.ok(Math.abs(f6.y - 0.1736) < 0.002, '高度維持內踝尖上 3 寸');
  const cun = (f3.y - f7.y) / 2;
  const up = (f3.y - f6.y) / cun;
  assert.ok(up > 2.5 && up < 3.8, '足內側 SP6 約在內踝尖上 3 寸：' + up.toFixed(2));
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('#1871 講義文字錯字：光明「除踝」、眼框、嘔心都已改正，全部穴位不再出現', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  assert.equal(byCode.get('GB37').loc, '外踝尖上5寸');
  assert.equal(byCode.get('ST1').loc, '下眼眶骨中央');
  assert.equal(byCode.get('ST2').loc, '眼眶骨下緣下1寸');
  for (const p of data.points) {
    for (const k of ['loc', 'fx', 'fxLine']) {
      assert.doesNotMatch(p[k] || '', /除踝|眼框|嘔心/, p.code + ' ' + k);
    }
  }
});

test('#1871 天谿 SP18 胸部正面：從軀幹側緣往內移到乳中與側緣之間，仍在天池外側並保持間距；正面全身圖不動', () => {
  const byCode = new Map(data.points.map((p) => [p.code, p]));
  const chest = (c) => byCode.get(c).marks.filter((k) => k.view === 'chest-front').sort((a, b) => a.x - b.x);
  const sp18 = chest('SP18');
  const pc1 = chest('PC1');
  const st17 = chest('ST17');
  assert.equal(sp18.length, 2);
  // 軀幹側緣約 x=0.1875（左）
  const edge = 90 / 480;
  for (const [i, side] of [[0, -1], [1, 1]]) {
    const e = side < 0 ? edge : 1 - edge;
    assert.ok(Math.abs(sp18[i].x - e) > 0.025, '天谿離開軀幹側緣：' + sp18[i].x);
    const mid = (st17[i].x + e) / 2;
    assert.ok(Math.abs(sp18[i].x - mid) < 0.03, '天谿約在乳中與側緣中間：' + sp18[i].x + ' vs ' + mid);
    assert.ok(Math.abs(sp18[i].y - st17[i].y) < 0.005, '與乳中同高');
    assert.ok(Math.hypot(sp18[i].x - pc1[i].x, sp18[i].y - pc1[i].y) >= 0.028, '與天池保持間距');
  }
  assert.ok(sp18[0].x < pc1[0].x && sp18[1].x > pc1[1].x, '天谿在天池外側');
  const front = byCode.get('SP18').marks.filter((k) => k.view === 'front').map((k) => k.x).sort();
  assert.deepEqual(front, [0.4248, 0.5771]);
});

test('#1932 經絡清單頁按 ← 回首頁；詳情與子午流注的 ←／→／Esc 不變', () => {
  const js = read('js/meridian-pwa.js');
  assert.ok(js.includes('if (detailView.hidden && zView.hidden) {'));
  assert.ok(js.includes("win.location.href = '/';"));
  assert.ok(js.includes("else if (e.key === 'ArrowLeft') player.prev();"));
  assert.ok(js.includes("else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));"));
  assert.ok(js.includes("e.key === 'Escape') leaveDetail();"));
});

test('#1936 經絡清單鍵盤：游標上下循環、分類 [/] 循環、1–3 對應三個分頁', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(mod.wrapCursor(0, 1, 5), 1);
  assert.equal(mod.wrapCursor(4, 1, 5), 0);
  assert.equal(mod.wrapCursor(0, -1, 5), 4);
  assert.equal(mod.wrapCursor(-1, 1, 5), 0);
  assert.equal(mod.wrapCursor(-1, -1, 5), 4);
  assert.equal(mod.wrapCursor(0, 1, 0), -1);
  const keys = ['', 'LU', 'LI', 'ST'];
  assert.equal(mod.cycleChipKey(keys, '', 1), 'LU');
  assert.equal(mod.cycleChipKey(keys, 'ST', 1), '');
  assert.equal(mod.cycleChipKey(keys, '', -1), 'ST');
  assert.equal(mod.cycleChipKey(keys, 'LU', -1), '');
  assert.equal(mod.cycleChipKey(keys, 'nope', 1), 'LU');
  assert.deepEqual(mod.TAB_KEYS, { 1: 'points', 2: 'ziwu', 3: 'rules', 4: 'nerves' });
});

test('#1936 經絡頁鍵盤操作：↑↓ 反白、→/Enter 開啟、[/] 分類、/ 搜尋、規則頁 ←／Esc 回清單，並有桌面快捷鍵提示', () => {
  const js = read('js/meridian-pwa.js');
  assert.ok(js.includes("scrollIntoView({ block: 'nearest' })"));
  assert.ok(js.includes("if (k === '/') { e.preventDefault(); searchEl.focus(); return; }"));
  assert.ok(js.includes("if (k === '[' || k === ']')"));
  assert.ok(js.includes('goHome();'), '規則頁是第 3 個分頁，←／Esc 回首頁');
  assert.ok(js.includes("e.key !== 'Enter' && e.key !== 'Escape' && e.key !== 'Esc'"));
  assert.ok(js.includes('if (isTyping(e.target) || isTyping(doc.activeElement) || overlayOpen()) return;'));
  // 既有行為保留
  assert.ok(js.includes("win.location.href = '/';"));
  assert.ok(js.includes("else if (e.key === 'ArrowLeft') player.prev();"));
  assert.ok(js.includes("else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));"));
  const html = read('meridian.html');
  assert.match(html, /data-mer-keys/);
  assert.match(html, /\[↑↓\]<\/b> 選穴/);
  assert.doesNotMatch(html, /打卡/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-row\.is-kbd/);
  assert.match(css, /\.mer-keys \{ display: none;/);
});

test('清單模式底部按鍵導覽只顯示清單自己那一行，不把詳情／子午流注／經絡規則的提示一起顯示出來', () => {
  const css = read('css/meridian-pwa.css');
  const desktop = css.slice(css.indexOf('@media (min-width: 760px) and (pointer: fine)'));
  assert.match(desktop, /\.mer-shell\[data-mode="list"\] \[data-mer-keys\] \{ display: inline;/);
  // 四組提示共用 class="mer-keys"，清單模式不可用 .mer-keys 一次全部顯示
  assert.doesNotMatch(css, /\.mer-shell\[data-mode="list"\]\s+\.mer-keys\b/);
  const html = read('meridian.html');
  for (const a of ['data-mer-keys-detail', 'data-mer-keys-ziwu', 'data-mer-keys-rules']) {
    assert.match(html, new RegExp('class="mer-keys" ' + a));
  }
});

test('經絡規則頁：1.5 寸與 3 寸之間補上 2 寸兩種量法（三指併攏＝2 寸、食指前兩節 ≈ 2 寸），照片預先快取', () => {
  const html = read('meridian.html');
  const sec = html.slice(html.indexOf('五、手指量寸法（同身寸）'), html.indexOf('<p class="mer-r-note">'));
  const order = ['two', 'three', 'index2', 'four'].map((k) => sec.indexOf('data-cun="' + k + '"'));
  assert.ok(order.every((v) => v >= 0));
  assert.deepEqual([...order].sort((a, b) => a - b), order, '順序：1.5 寸 → 三指 2 寸 → 食指前兩節 → 3 寸');
  for (const s of ['食指、中指、無名指三指併攏', '主流標準量法', '腕橫紋上 2 寸', '食指前兩節', '輔助量法', '三指橫寬為主']) assert.ok(sec.includes(s), s);
  assert.match(sec, />2 寸</);
  assert.match(sec, />約 2 寸</);
  const sw = read('meridian-sw.js');
  assert.match(sw, /CUN_PHOTOS = \[\'thumb\', \'middle\', \'two\', \'three\', \'index2\', \'four\'\]/);
});

test('子午流注／經絡規則／穴位詳情：桌面底部各有按鍵導覽列，手機隱藏；子午流注 Space 走一圈／暫停、Enter 看此經穴位', () => {
  const html = read('meridian.html');
  assert.match(html, /data-mer-keys-detail[^>]*><b>\[← \/ →\]<\/b> 上／下一個穴位 .*?<b>\[Esc\]<\/b> 回清單/);
  assert.match(html, /data-mer-keys-ziwu[^>]*><b>\[← \/ →\]<\/b> 切換時辰 <b>\[Space\]<\/b> 走一圈／暫停 <b>\[R\]<\/b> 重播本經 <b>\[Enter\]<\/b> 看此經穴位 <b>\[1-4\]<\/b> 分頁 <b>\[Esc\]<\/b> 回清單/);
  assert.match(html, /data-mer-keys-rules[^>]*><b>\[↑↓ \/ PgUp PgDn\]<\/b> 捲動 .*?<b>\[1-4\]<\/b> 分頁 <b>\[← \/ Esc\]<\/b> 回首頁/);
  const css = read('css/meridian-pwa.css');
  const desktop = css.slice(css.indexOf('@media (min-width: 760px) and (pointer: fine)'));
  assert.match(desktop, /\.mer-shell\[data-mode="ziwu"\] \[data-mer-keys-ziwu\]/);
  assert.match(desktop, /\.mer-shell\[data-mode="rules"\] \[data-mer-keys-rules\]/);
  assert.match(desktop, /\.mer-shell\[data-mode="detail"\] \[data-mer-keys-detail\]/);
  assert.match(css, /\.mer-keys \{ display: none;/);
  const js = read('js/meridian-pwa.js');
  const z = js.slice(js.indexOf('if (!zView.hidden) {', js.indexOf("doc.addEventListener('keydown'")));
  assert.match(z, /e\.key === ' ' \|\| e\.key === 'Spacebar'/);
  assert.match(z, /player\.toggle\(\);/);
  assert.match(z, /zOpenMeridian\(\);/);
  assert.match(z, /if \(e\.shiftKey \|\| focusedControl\(e\.target\)\) return;/);
  assert.match(js, /const focusedControl = /);
});

/* ───────── 經絡穴位頁統一分頁與快捷鍵（回首頁游標、1–4 共用分頁列、搜尋提示、詳情快捷鍵、規則頁捲動） ───────── */

function sectionOf(html, startMark, endMark) {
  const a = html.indexOf(startMark);
  assert.ok(a >= 0, startMark);
  const b = html.indexOf(endMark, a);
  assert.ok(b > a, endMark);
  return html.slice(a, b);
}

test('回首頁游標：從 /meridian 按 ← 或點「◀ 首頁」會記住 (J)，首頁 bbs-nav 讀一次就清掉', async () => {
  const mer = await loadPublicModule('meridian-pwa.js');
  const bbs = await loadPublicModule('bbs-nav.js');
  assert.equal(mer.HOME_CURSOR_KEY, bbs.HOME_CURSOR_KEY);
  const store = new Map();
  const storage = { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)), removeItem: (k) => store.delete(k) };
  const keys = ['d', 'c', 'j', 'm'];
  assert.equal(bbs.takeHomeCursor(storage, keys), -1, '一般造訪首頁：沒有紀錄，維持預設 (D)');
  mer.rememberHomeCursor(storage, 'j');
  assert.equal(store.get(bbs.HOME_CURSOR_KEY), 'j');
  assert.equal(bbs.takeHomeCursor(storage, keys), 2, '回到首頁停在 (J) 經絡穴位');
  assert.equal(bbs.takeHomeCursor(storage, keys), -1, '只套用一次，之後重新整理回 (D)');
  store.set(bbs.HOME_CURSOR_KEY, 'zz');
  assert.equal(bbs.takeHomeCursor(storage, keys), -1);
  assert.equal(bbs.takeHomeCursor(null, keys), -1);
  mer.rememberHomeCursor(null, 'j');
  const throwing = { getItem() { throw new Error('blocked'); }, setItem() { throw new Error('blocked'); }, removeItem() {} };
  mer.rememberHomeCursor(throwing, 'j');
  assert.equal(bbs.takeHomeCursor(throwing, keys), -1);

  const js = read('js/meridian-pwa.js');
  assert.ok(js.includes("rememberHomeCursor(store, 'j');"));
  assert.match(js, /function goHome\(\) \{[\s\S]*?win\.location\.href = '\/';/);
  assert.match(js, /homeLink\.addEventListener\('click', \(\) => \{[\s\S]*?rememberHomeCursor\(store, 'j'\);/);
  assert.match(read('meridian.html'), /<a class="mer-home" href="\/" data-mer-home/);
  assert.match(read('js/bbs-nav.js'), /const returned = takeHomeCursor\(/);
  assert.match(read('index.html'), /<li class="bbs-item is-active" data-bbs-key="d">/, '首頁預設仍是 (D)');
});

test('1–3 共用頂部三分頁列：分頁列移到 main 最上方、在四個畫面之外，3／4 不再有「◀ 回清單」', () => {
  const html = read('meridian.html');
  const main = html.indexOf('<main class="mer-main">');
  const tabs = html.indexOf('class="mer-mode" role="tablist"');
  const list = html.indexOf('data-mer-list-view');
  assert.ok(main < tabs && tabs < list, '分頁列在清單畫面之前、main 直屬');
  const listSec = sectionOf(html, 'data-mer-list-view', '</section>');
  assert.ok(!listSec.includes('role="tablist" aria-label="篩選方式"'), '分頁列不在清單畫面裡');
  assert.equal((html.match(/role="tablist" aria-label="篩選方式"/g) || []).length, 1);
  assert.doesNotMatch(html, /data-z-back|data-r-back/);
  const ziwu = sectionOf(html, 'data-mer-ziwu-view', 'data-mer-rules-view');
  const rules = html.slice(html.indexOf('data-mer-rules-view'), html.indexOf('</main>'));
  assert.ok(!ziwu.includes('◀ 回清單') && !rules.includes('◀ 回清單'), '子午流注／經絡規則不再是「回清單」子頁');
  assert.match(html, /data-mer-back>◀ 回清單</, '只有穴位詳情保留回清單');
  const js = read('js/meridian-pwa.js');
  assert.doesNotMatch(js, /data-z-back|data-r-back/);
  assert.match(js, /function syncTabs\(\)/);
  assert.match(js, /tabsEl\.hidden = mode === 'detail'/, '只有穴位詳情隱藏分頁列');
  assert.match(js, /if \(listView\.hidden\) switchTab\('points'\);/, '從 2／3 點 1 會切回清單');
  assert.match(read('css/meridian-pwa.css'), /\.mer-main > \.mer-mode \{/);
  // 底部 [1-4] 用詞統一為「分頁」
  assert.doesNotMatch(html, /切分頁/);
  for (const a of ['data-mer-keys ', 'data-mer-keys-ziwu', 'data-mer-keys-rules']) {
    const i = html.indexOf(a === 'data-mer-keys ' ? 'data-mer-keys aria' : a);
    assert.match(html.slice(i, html.indexOf('</span>', i)), /<b>\[1-4\]<\/b> 分頁/, a);
  }
  // 3 的 ← 仍切換時辰；4 的 ← 回首頁
  assert.match(html, /data-mer-keys-ziwu[^>]*><b>\[← \/ →\]<\/b> 切換時辰/);
  assert.match(js, /else if \(e\.key === 'ArrowLeft'\) player\.prev\(\);/);
});

test('搜尋框取得焦點時底部提示換成搜尋模式，離開後還原', () => {
  const html = read('meridian.html');
  assert.match(html, /<span class="mer-keys" data-mer-keys-search aria-hidden="true"><b>\[Enter \/ Esc\]<\/b> 離開搜尋<\/span>/);
  const js = read('js/meridian-pwa.js');
  assert.ok(js.includes("searchEl.addEventListener('focus', () => shell.setAttribute('data-search', 'on'));"));
  assert.ok(js.includes("searchEl.addEventListener('blur', () => shell.removeAttribute('data-search'));"));
  const css = read('css/meridian-pwa.css');
  const desktop = css.slice(css.indexOf('@media (min-width: 760px) and (pointer: fine)'));
  assert.match(desktop, /\.mer-shell\[data-mode="list"\]\[data-search="on"\] \[data-mer-keys\] \{ display: none; \}/);
  assert.match(desktop, /\.mer-shell\[data-mode="list"\]\[data-search="on"\] \[data-mer-keys-search\] \{ display: inline; \}/);
});

test('穴位詳情快捷鍵：[ / ] 上一經／下一經、V 切換視角、F 開關經絡流光，輸入框／下拉選單中不觸發', () => {
  const js = read('js/meridian-pwa.js');
  const kd = js.slice(js.indexOf("doc.addEventListener('keydown'"));
  const detail = kd.slice(kd.indexOf("if (e.key === 'ArrowRight') goTo(nextBtn"));
  assert.match(detail, /e\.key === '\[' \|\| e\.key === '\]'\) \{ e\.preventDefault\(\); stepJump\(e\.key === '\]' \? 1 : -1\); \}/);
  assert.match(detail, /e\.key === 'v' \|\| e\.key === 'V'\) \{ e\.preventDefault\(\); cycleDetailView\(\); \}/);
  assert.match(detail, /\(e\.key === 'f' \|\| e\.key === 'F'\) && routeBtn && !routeBtn\.hidden\) \{ e\.preventDefault\(\); routeBtn\.click\(\); \}/);
  // 詳情分支之前已擋掉輸入框
  assert.ok(kd.indexOf('if (isTyping(e.target)) return;') < kd.indexOf("if (e.key === 'ArrowRight') goTo(nextBtn"));
  assert.match(js, /function cycleDetailView\(\) \{[\s\S]*?viewsEl\.querySelectorAll\('\[data-view\]'\)/);
  const html = read('meridian.html');
  assert.ok(html.includes('<b>[[ / ]]</b> 上一經／下一經 <b>[V]</b> 切換視角 <b>[F]</b> 經絡流光 <span data-mer-keys-esc-list><b>[Esc]</b> 回清單</span>'));
});

test('經絡規則頁捲動快捷鍵：↑↓、PgUp／PgDn、Space／Shift+Space、Home／End，且底部有捲動提示', () => {
  const js = read('js/meridian-pwa.js');
  const kd = js.slice(js.indexOf("doc.addEventListener('keydown'"));
  const rules = kd.slice(kd.indexOf('if (onRules && docScroll)'), kd.indexOf('if (TAB_KEYS[k]'));
  for (const k of ["'ArrowDown'", "'ArrowUp'", "'PageDown'", "'PageUp'", "'Home'", "'End'", "' '"]) assert.ok(rules.includes(k), k);
  assert.match(rules, /e\.shiftKey/);
  assert.match(rules, /rScroll\.scrollBy/);
  assert.ok(rules.includes('rScroll.scrollTop = 0;') && rules.includes('rScroll.scrollTop = rScroll.scrollHeight;'));
  assert.match(read('meridian.html'), /data-mer-keys-rules[^>]*><b>\[↑↓ \/ PgUp PgDn\]<\/b> 捲動/);
});

/* ───────── 經絡穴位：「依經絡」「依部位」合併成單一「穴位」分頁，篩選列維持單排，左邊放依經絡／依部位切換鍵 ───────── */

test('穴位分頁合併：上方分頁精簡為穴位／子午流注／經絡規則三個，1–3 對應三分頁', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const html = read('meridian.html');
  const tabs = html.slice(html.indexOf('<div class="mer-mode" role="tablist"'), html.indexOf('</div>', html.indexOf('<div class="mer-mode" role="tablist"')));
  assert.equal((tabs.match(/role="tab"/g) || []).length, 4);
  const labels = [...tabs.matchAll(/<button[^>]*>([^<]+)<\/button>/g)].map((m) => m[1]);
  assert.deepEqual(labels, ['穴位', '子午流注', '經絡規則', '神經']);
  assert.deepEqual(mod.TAB_KEYS, { 1: 'points', 2: 'ziwu', 3: 'rules', 4: 'nerves' });
  assert.equal(mod.TAB_KEYS[4], 'nerves', '4 是神經分頁');
  assert.match(read('css/meridian-pwa.css'), /\.mer-mode \{ display: grid; grid-template-columns: repeat\(4, minmax\(0, 1fr\)\)/);
  assert.doesNotMatch(html, /\[1-5\]/);
  for (const a of ['data-mer-keys aria', 'data-mer-keys-ziwu', 'data-mer-keys-rules']) {
    const i = html.indexOf(a);
    assert.match(html.slice(i, html.indexOf('</span>', i)), /<b>\[1-4\]<\/b> 分頁/, a);
  }
});

test('穴位分頁：搜尋列下只有單排篩選列，最左邊是「依經絡 ⇄」切換鍵，右邊分類標籤可左右捲動', () => {
  const html = read('meridian.html');
  const list = html.slice(html.indexOf('data-mer-list-view'), html.indexOf('data-mer-detail-view'));
  assert.equal((list.match(/class="mer-filter-row"/g) || []).length, 1, '只有一排篩選列');
  assert.equal((list.match(/data-mer-chips/g) || []).length, 1);
  const row = list.slice(list.indexOf('class="mer-filter-row"'));
  assert.ok(row.indexOf('data-mer-filter-toggle') < row.indexOf('data-mer-chips'), '切換鍵在分類標籤左邊');
  assert.ok(list.indexOf('data-mer-search') < list.indexOf('class="mer-filter-row"'), '篩選列在搜尋列下方');
  assert.match(row, /data-mer-filter-label>依經絡<\/span>/);
  assert.match(row, /⇄/);
  assert.doesNotMatch(html, /打卡/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-filter-row \{ display: flex;/);
  assert.match(css, /\.mer-chips \{\s*flex: 1; min-width: 0;[^}]*overflow-x: auto;/);
  assert.match(css, /\.mer-filter-toggle \{[^}]*var\(--m-yellow\)/);
});

test('依經絡／依部位切換：兩種模式各自篩選穴位，切換後回到全部，M 鍵切換且不與既有快捷鍵衝突', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(mod.otherFilterMode('meridian'), 'region');
  assert.equal(mod.otherFilterMode('region'), 'meridian');
  assert.deepEqual(mod.FILTER_MODE_LABEL, { meridian: '依經絡', region: '依部位' });
  // 依經絡：肺經；依部位：腕關節（講義順序）
  const lu = mod.filterPoints(data, { mode: 'meridian', key: 'LU' });
  assert.ok(lu.length > 0 && lu.every((p) => p.meridianId === 'LU'));
  const wrist = data.regions.find((r) => /腕/.test(r.name));
  assert.ok(wrist);
  assert.deepEqual(mod.filterPoints(data, { mode: 'region', key: wrist.id }).map((p) => p.code), mod.regionOrder(data, wrist.id));
  // 切換後 key 清空＝全部
  assert.equal(mod.filterPoints(data, { mode: 'region', key: '' }).length, data.points.length);

  const js = read('js/meridian-pwa.js');
  assert.match(js, /function toggleFilterMode\(\) \{\s*state\.mode = otherFilterMode\(state\.mode\);\s*state\.key = '';/);
  assert.match(js, /filterToggle\.addEventListener\('click', toggleFilterMode\)/);
  assert.match(js, /if \(\(k === 'm' \|\| k === 'M'\) && !e\.shiftKey\) \{ e\.preventDefault\(\); toggleFilterMode\(\); return; \}/);
  assert.match(js, /filterLabel\.textContent = FILTER_MODE_LABEL\[state\.mode\]/);
  // M 只在清單頁作用：詳情頁的 V／F、子午流注的 Space 不受影響
  assert.equal((js.match(/toggleFilterMode\(\); return;/g) || []).length, 1);
  assert.match(read('meridian.html'), /<b>\[\[\/\]\]<\/b> 分類 <b>\[M\]<\/b> 依經絡／部位 <b>\[\/\]<\/b> 搜尋/);
});

test('共用三分頁列：清單、子午流注、經絡規則都用同一列，穴位清單不論依經絡或依部位都亮「穴位」', () => {
  const js = read('js/meridian-pwa.js');
  assert.match(js, /const cur = mode === 'ziwu' \? 'ziwu' : mode === 'rules' \? 'rules' : mode === 'nerves' \? 'nerves' : 'points';/);
  assert.match(js, /tabsEl\.hidden = mode === 'detail'/);
  // 從子午流注／經絡規則按 1 回穴位清單，保留原本的依經絡／依部位篩選
  const sw = js.slice(js.indexOf('function switchTab(tab)'), js.indexOf('function toggleFilterMode()'));
  assert.doesNotMatch(sw, /state\.mode = tab/);
  assert.match(js, /if \(TAB_KEYS\[e\.key\] && e\.key !== '2'\)/, '子午流注頁按 2 不重複切換');
});

test('舊分頁網址相容：#/region、#/parts、#/body、?tab=parts 落在穴位分頁的依部位；#/meridian 落在依經絡', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  for (const h of ['#/region', '#region', '#/parts', '#/part', '#/body', '#/依部位']) assert.equal(mod.legacyTabMode(h, ''), 'region', h);
  for (const h of ['#/meridian', '#/points', '#/穴位']) assert.equal(mod.legacyTabMode(h, ''), 'meridian', h);
  assert.equal(mod.legacyTabMode('', '?tab=parts'), 'region');
  assert.equal(mod.legacyTabMode('', '?mode=region'), 'region');
  assert.equal(mod.legacyTabMode('', '?view=body'), 'region');
  assert.equal(mod.legacyTabMode('', '?tab=%E4%BE%9D%E9%83%A8%E4%BD%8D'), 'region');
  assert.equal(mod.legacyTabMode('', '?tab=meridian'), 'meridian');
  // 穴位代碼、子午流注、經絡規則與空網址不受影響
  for (const h of ['', '#/', '#/LI4', '#/ziwu', '#/ziwu/GB', '#/rules', '#/EX-HN3']) assert.equal(mod.legacyTabMode(h, ''), null, h);
  assert.equal(mod.legacyTabMode('#/LI4', '?x=1'), null);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /function route\(\) \{\s*if \(!state\.data\) return;\s*applyLegacyTab\(\);/);
  assert.match(js, /win\.history\.replaceState\(null, '', win\.location\.pathname\);/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('全部 21 張人體圖（含 18 張局部特寫）皆使用深炭灰底 #23242a 並升級快取至 meridian-v30', () => {
  const css = read('css/meridian-pwa.css');
  const js = read('js/meridian-pwa.js');
  assert.match(css, /\.mer-stage\s*\{[^}]*background:\s*#23242a/);
  assert.match(css, /\.mer-fig\s*\{[^}]*background:\s*#23242a/);
  assert.match(js, /file\.startsWith\('figure-'\)/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('肘關節背面／正面改屈肘特寫：小海、天井與正面 4 穴重新對位，正面全身圖嘴部改平靜，快取升到 meridian-v30', () => {
  const P = (c) => data.points.find((p) => p.code === c);
  const m = (c, v) => P(c).marks.filter((k) => k.view === v);
  const back = data.points.filter((p) => p.marks.some((k) => k.view === 'elbow-back')).map((p) => p.code).sort();
  const front = data.points.filter((p) => p.marks.some((k) => k.view === 'elbow-front')).map((p) => p.code).sort();
  assert.deepEqual(back, ['SI8', 'TE10']);
  assert.deepEqual(front, ['HT3', 'LI11', 'LU5', 'PC3']);
  // 天井在肘尖上方（鷹嘴近端），小海在鷹嘴與內上髁之間、偏內側下方
  assert.ok(m('TE10', 'elbow-back')[0].y < m('SI8', 'elbow-back')[0].y);
  for (const v of ['elbow-back', 'elbow-front', 'front']) {
    const buf = readFileSync(join(publicRoot, 'meridian-data', 'figure-' + v + '.jpg'));
    assert.ok(buf.length > 5000, v);
  }
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('從十二時辰進來的詳情頁：底部提示列改為 [Esc / T] 回十二時辰，T 等同按「◀ 回十二時辰」', () => {
  const html = read('meridian.html');
  assert.match(html, /data-mer-keys-detail[^>]*><b>\[← \/ →\]<\/b> 上／下一個穴位 .*?<span data-mer-keys-esc-list><b>\[Esc\]<\/b> 回清單<\/span><span data-mer-keys-back-ziwu hidden><b>\[Esc \/ T\]<\/b> 回十二時辰<\/span><\/span>/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /if \(backZiKeyHint\) backZiKeyHint\.hidden = !state\.fromZiwu;/);
  assert.match(js, /\(e\.key === 't' \|\| e\.key === 'T'\) && !e\.shiftKey && backZiBtn && !backZiBtn\.hidden/);
  assert.match(js, /backZiBtn\.addEventListener\('click', leaveDetail\)/);
});

test('從十二時辰進來的詳情頁只留「◀ 回十二時辰」並藏起「◀ 回清單」；Esc 等同 T 回十二時辰；從清單進來維持「◀ 回清單」與 [Esc] 回清單', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const css = read('css/meridian-pwa.css');
  assert.match(html, /<div class="mer-bar-back">\s*<button type="button" class="mer-back" data-mer-back>◀ 回清單<\/button>\s*<button type="button" class="mer-back" data-mer-back-ziwu hidden>◀ 回十二時辰<\/button>/);
  assert.match(js, /const backListBtn = \$\('\[data-mer-back\]'\);/);
  // 詳情頁依來源切換：fromZiwu 時藏「◀ 回清單」、顯示「◀ 回十二時辰」，否則相反
  assert.match(js, /if \(backZiBtn\) backZiBtn\.hidden = !state\.fromZiwu;\s*if \(backListBtn\) backListBtn\.hidden = !!state\.fromZiwu;/);
  assert.match(css, /\[hidden\] \{ display: none !important; \}/);
  // 底部提示：fromZiwu 時不顯示 [Esc] 回清單，改顯示 [Esc / T] 回十二時辰
  assert.match(js, /if \(escListKeyHint\) escListKeyHint\.hidden = !!state\.fromZiwu;/);
  assert.match(js, /if \(backZiKeyHint\) backZiKeyHint\.hidden = !state\.fromZiwu;/);
  assert.match(html, /<span data-mer-keys-esc-list><b>\[Esc\]<\/b> 回清單<\/span><span data-mer-keys-back-ziwu hidden><b>\[Esc \/ T\]<\/b> 回十二時辰<\/span>/);
  assert.ok(!html.includes('<b>[T]</b> 回十二時辰'), '不再單獨列出 [T] 回十二時辰');
  // Esc：從十二時辰進來等同 T（leaveDetail 回到十二時辰），從清單進來回清單
  assert.match(js, /else if \(e\.key === 'Escape' \|\| e\.key === 'Esc'\) \{ if \(state\.fromZiwu\) leaveDetail\(\); else leaveToList\(\); \}/);
  assert.match(js, /function leaveToList\(\) \{\s*if \(!state\.fromZiwu\) \{ leaveDetail\(\); return; \}/);
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('全部 165 穴都有非空白的定位與主治', () => {
  assert.equal(data.points.length, 165);
  for (const p of data.points) {
    for (const k of ['loc', 'fx', 'fxLine']) {
      assert.equal(typeof p[k], 'string', p.code + ' ' + p.name + ' 缺 ' + k);
      assert.ok(p[k].trim().length > 0, p.code + ' ' + p.name + ' 的 ' + k + ' 是空白');
    }
  }
  const by = new Map(data.points.map((p) => [p.code, p]));
  assert.equal(by.get('KI23').fx, '咳嗽、氣喘、胸脅脹痛、乳癰、嘔吐');
  assert.equal(by.get('ST17').fx, '禁針禁灸，主要作為胸腹部取穴定位標誌');
});

test('胸部第 4 肋間五穴在胸部正面與正面同高，膝關節背面換成背面照並重對委中、陰谷', () => {
  const by = new Map(data.points.map((p) => [p.code, p]));
  for (const view of ['chest-front', 'front']) {
    const ys = new Set();
    for (const c of ['CV17', 'KI23', 'ST17', 'PC1', 'SP18']) {
      const ms = by.get(c).marks.filter((m) => m.view === view);
      assert.ok(ms.length, c + ' 在 ' + view + ' 有標點');
      for (const m of ms) ys.add(m.y);
    }
    assert.equal(ys.size, 1, view + ' 五穴同一水平：' + [...ys]);
    const y = [...ys][0];
    if (view === 'chest-front') assert.ok(y < 0.42 && y > 0.37, '胸部正面上移到胸中段 ' + y);
    if (view === 'front') assert.ok(y < 0.27 && y > 0.25, '正面上移到胸中段 ' + y);
  }
  const kb = (c) => by.get(c).marks.find((m) => m.view === 'knee-back');
  assert.ok(kb('BL40').x < kb('KI10').x, '畫面左腳的陰谷在委中內側（畫面右邊）');
  assert.ok(kb('BL40').x < 0.45, '標在畫面左邊那一腳');
  assert.match(read('meridian-sw.js'), /meridian-v37-/);
});

test('依部位模式：親手點視角（含 [V]）可切到全身正面／背面，未點時仍先開特寫', () => {
  return loadPublicModule('meridian-pwa.js').then((mod) => {
    const by = new Map(data.points.map((p) => [p.code, p]));
    const cases = [['chest', 'ST17', 'front'], ['buttock', 'GV2', 'back'], ['abdomen', 'CV8', 'front'], ['back', 'BL13', 'back']];
    for (const [rid, code, body] of cases) {
      const g = mod.groupMarks(by.get(code).marks);
      const cv = mod.regionCloseupViews(data, rid);
      assert.ok(g.some((x) => x.view === body), code + ' 有 ' + body);
      assert.ok(cv.includes(mod.pickView(g, null, cv).view), rid + ' 預設特寫');
      assert.ok(cv.includes(mod.pickView(g, body, cv, false).view), rid + ' 未親手選時仍特寫');
      assert.equal(mod.pickView(g, body, cv, true).view, body, rid + ' ' + code + ' 點 ' + body + ' 可切換');
    }
    const js = read('js/meridian-pwa.js');
    assert.match(js, /state\.explicitView = true;/);
    assert.match(js, /state\.explicitView = false;/);
  });
});

test('膝關節內側新視角：陰陵泉、曲泉改放內側，陰谷同時保留膝關節背面，依部位點進去預設開膝關節內側', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const by = new Map(data.points.map((p) => [p.code, p]));
  const v = data.views.find((x) => x.id === 'knee-medial');
  assert.ok(v && v.name === '膝關節內側' && v.file === 'figure-knee-medial.jpg');
  const ids = data.views.map((x) => x.id);
  assert.ok(ids.indexOf('knee-front') < ids.indexOf('knee-medial') && ids.indexOf('knee-medial') < ids.indexOf('knee-back'));
  assert.deepEqual(data.sets.find((s) => s.id === 'knee').views, ['knee-front', 'knee-medial', 'knee-back']);
  assert.deepEqual(mod.regionCloseupViews(data, 'knee'), ['knee-front', 'knee-medial', 'knee-back']);
  const sw = read('meridian-sw.js');
  assert.ok(sw.includes("'knee-medial'"), 'SW 預存 knee-medial');
  assert.match(sw, /meridian-v37-/);
  const viewsOf = (c) => by.get(c).marks.map((m) => m.view);
  for (const c of ['SP9', 'LR8']) {
    assert.ok(viewsOf(c).includes('knee-medial'), c + ' 有膝關節內側');
    assert.ok(!viewsOf(c).includes('knee-front'), c + ' 不再擠在膝關節正面邊緣');
    assert.ok(viewsOf(c).includes('front'), c + ' 保留正面全身圖');
  }
  for (const vw of ['knee-medial', 'knee-back', 'back']) assert.ok(viewsOf('KI10').includes(vw), '陰谷保留 ' + vw);
  const km = (c) => by.get(c).marks.find((m) => m.view === 'knee-medial');
  assert.ok(km('KI10').x < km('LR8').x, '陰谷在曲泉後方（畫面左邊、靠膕窩）');
  assert.ok(km('SP9').y > km('LR8').y && km('SP9').y > km('KI10').y, '陰陵泉在屈膝橫紋下方');
  const cv = mod.regionCloseupViews(data, 'knee');
  for (const c of ['SP9', 'LR8']) {
    assert.equal(mod.pickView(mod.groupMarks(by.get(c).marks), 'front', cv).view, 'knee-medial', c + ' 預設膝關節內側');
  }
  // 陰谷原本預設膝關節背面，維持不變；兩個膝部特寫都能切到
  assert.equal(mod.pickView(mod.groupMarks(by.get('KI10').marks), 'front', cv).view, 'knee-back');
  assert.equal(mod.pickView(mod.groupMarks(by.get('KI10').marks), 'knee-back', cv, true).view, 'knee-back', '陰谷仍可切到膝關節背面');
});

test('穴位卡片「解剖」列：165 穴都有解剖說明，使用者確認過的 7 穴文字正確，沒有 anatomy 的穴位不顯示', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const by = Object.fromEntries(data.points.map((p) => [p.code, p]));
  const expect = {
    LR8: ['曲泉', '大筋指中間寬厚的半膜肌腱，小筋指前方較細薄的縫匠肌／股薄肌肌腱；屈膝時跨過半膜肌腱往前，落在股骨內上髁後方的凹槽處。'],
    KI10: ['陰谷', '大筋指中間寬厚的半膜肌腱，小筋指最靠膝後、屈膝勾腳跟時像琴弦般凸出的半腱肌腱；穴位即卡在這兩條膕旁肌腱中間的縫。'],
    LI15: ['肩髃', '手臂外展約 90° 時肩峰前緣下方出現的前窩，位在三角肌前束與中束交界；深層正對肩峰下滑囊與棘上肌肌腱止點附近，進到肩峰下空間的前窗口。'],
    TE14: ['肩髎', '手臂外展約 90° 時肩峰後角下方出現的後窩，位在三角肌中束與後束交界；深層對應肩關節囊後上方與棘下肌／小圓肌肌腱附著區（再深處有腋神經與旋肱後血管經過）。'],
    LU5: ['尺澤', '大筋指肘窩正中央最粗硬的肱二頭肌腱；手掌朝上微屈肘用力即可摸到，穴位在肘橫紋上、緊貼肱二頭肌腱靠大拇指一側（橈側）的凹陷處。'],
    PC3: ['曲澤', '肘橫紋上、緊貼肱二頭肌腱靠小指一側（尺側）的凹陷處，與尺澤一內一外夾著肱二頭肌腱，深層鄰近肱動脈與正中神經。'],
    ST7: ['下關', '位在耳屏前約一橫指、顴骨弓（zygomatic arch）下緣正下方的下頷切跡（下頷骨髁突與冠狀突之間的凹槽）；閉口時髁突退後而摸起來呈凹陷，一張口髁突往前滑就會把凹槽頂起。'],
  };
  for (const [code, [name, text]] of Object.entries(expect)) {
    assert.equal(by[code].name, name);
    assert.equal(by[code].anatomy, text, code);
    assert.equal(mod.anatomyText(by[code]), text, code);
  }
  assert.equal(data.points.length, 165);
  for (const p of data.points) {
    assert.equal(typeof p.anatomy, 'string', p.code + ' 應有解剖說明');
    assert.ok(p.anatomy.trim().length >= 4 && p.anatomy.length <= 100, p.code + ' 解剖說明長度');
    assert.doesNotMatch(p.anatomy, /打卡/);
  }
  // 沒有 anatomy（或空白）時不顯示「解剖」列
  assert.equal(mod.anatomyText({ code: 'X' }), '');
  assert.equal(mod.anatomyText({ anatomy: '   ' }), '');
  assert.equal(mod.anatomyText({ anatomy: 1 }), '');
  assert.equal(mod.anatomyText(null), '');

  const html = read('meridian.html');
  assert.match(html, /<dt>主治<\/dt><dd data-d="fx"><\/dd><dt data-d="anatLabel" hidden><button type="button" class="mer-anat-toggle" data-mer-anat-toggle aria-expanded="false"[^>]*>.* 解剖<\/button><\/dt><dd data-d="anatomy" id="mer-anatomy" hidden><\/dd><\/dl>/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /const text = anatomyText\(p\);/);
  assert.match(js, /el\.hidden = !text;/);
});

test('下關 ST7 在頭頸側面的點位往前下方修正到耳屏前約一橫指', () => {
  const st7 = data.points.find((p) => p.code === 'ST7');
  const side = st7.marks.filter((m) => m.view === 'head-side');
  assert.equal(side.length, 1);
  assert.ok(side[0].x > 0.6 && side[0].x < 0.62, '往前（面向右，x 變大）：' + side[0].x);
  assert.ok(side[0].y > 0.35 && side[0].y < 0.36, '略往下（y 變大）：' + side[0].y);
  const si19 = data.points.find((p) => p.code === 'SI19').marks.find((m) => m.view === 'head-side');
  assert.ok(side[0].x - si19.x > 0.06, '與耳屏前的聽宮拉開距離');
});

test('穴位資訊卡在手機固定高度並在卡片內捲動，切換穴位時人體圖不會忽大忽小', () => {
  const css = read('css/meridian-pwa.css');
  const start = css.indexOf('@media (max-width: 759px) {\n  .mer-d-info {');
  assert.ok(start >= 0, '手機版 .mer-d-info 固定高度規則');
  const block = css.slice(start, css.indexOf('\n}', start));
  assert.match(block, /height:\s*12\.5rem/);
  assert.match(block, /max-height:\s*min\(12\.5rem,\s*34vh\)/);
  assert.match(block, /max-height:\s*min\(12\.5rem,\s*34dvh\)/);
  // 基本規則仍可在卡片內捲動
  assert.match(css, /\.mer-d-info \{[^}]*overflow-y:\s*auto/);
  // 桌機左右並排，資訊卡維持原本高度（不套固定高度）
  const desktop = css.slice(css.indexOf('@media (min-width: 760px) {'));
  const desktopInfo = desktop.slice(desktop.indexOf('.mer-d-info {'), desktop.indexOf('}', desktop.indexOf('.mer-d-info {')));
  assert.doesNotMatch(desktopInfo, /(^|[^-])height:/);
  // 切換穴位時資訊卡捲回頂端
  const js = read('js/meridian-pwa.js');
  assert.match(js, /const infoEl = \$\('\.mer-d-info'\);/);
  assert.match(js, /if \(infoEl && infoEl\.scrollTop\) infoEl\.scrollTop = 0;/);
});

test('解剖說明預設收合，點「▶ 解剖」展開，換穴位時自動收回並捲回頂端', () => {
  const html = read('meridian.html');
  // 開關是按鈕，預設 aria-expanded=false，解剖文字預設 hidden
  assert.match(html, /<button type="button" class="mer-anat-toggle" data-mer-anat-toggle aria-expanded="false" aria-controls="mer-anatomy"/);
  assert.match(html, /<span aria-hidden="true" data-mer-anat-caret>▶<\/span> 解剖<\/button>/);
  assert.match(html, /<dd data-d="anatomy" id="mer-anatomy" hidden><\/dd>/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /let anatomyOpen = false;/);
  // 每次顯示穴位都先收合
  const render = js.slice(js.indexOf('function renderAnatomy(p) {'), js.indexOf('function setText(name, text)'));
  assert.match(render, /if \(code !== anatomyCode\) \{ anatomyOpen = false; anatomyCode = code; \}/);
  assert.match(render, /applyAnatomyOpen\(!!text\);/);
  // 點開關切換展開／收合，並更新 aria-expanded 與箭頭
  assert.match(js, /anatToggle\.addEventListener\('click', \(\) => \{\s*anatomyOpen = !anatomyOpen;/);
  assert.match(js, /const dd = field\('anatomy'\);\s*if \(dd\) dd\.hidden = !open;/);
  assert.match(js, /anatToggle\.setAttribute\('aria-expanded', open \? 'true' : 'false'\)/);
  assert.match(js, /anatCaret\.textContent = open \? '▼' : '▶';/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-anat-toggle \{[^}]*background:\s*var\(--m-cyan\)/);
});

test('經絡主功能摘要：15 條經絡都有繁中 summary，且不提打卡', async () => {
  const expected = {
    LU: '呼吸、咳嗽、氣喘、胸悶、鼻咽與皮膚過敏',
    LI: '排便、腸胃積熱、牙痛、喉嚨痛、肩臂外側痛',
    ST: '消化吸收、胃痛腹脹、面癱牙痛、膝與小腿前側痛',
    SP: '運化水濕、氣血生化、水腫、疲倦、腹瀉與婦科調理',
    HT: '心悸、失眠、焦慮、胸痛、口舌生瘡',
    SI: '消化吸收、肩頸與肩胛痠痛、耳鳴、落枕',
    BL: '排毒與水液代謝、腰背痠痛、感冒風寒與背俞臟腑調節',
    KI: '先天精力、腰膝痠軟、耳鳴、水腫與泌尿生殖機能',
    PC: '保護心臟、情緒壓力、胸悶噁心、失眠與掌心發熱',
    TE: '水液代謝與氣機通暢、偏頭痛、耳部問題、肩臂外側痛',
    GB: '疏泄與決斷、偏頭痛、脅肋脹痛、口苦、大腿外側緊繃',
    LR: '情緒疏泄與藏血、眼乾疲勞、抽筋、頭痛與婦科調理',
    CV: '總管全身陰血、胸腹消化、泌尿與生殖保養',
    GV: '總管全身陽氣、脊柱腰背、大腦與提神醒腦',
    EX: '不歸屬十四經的常用特效穴，各具專長（如印堂、太陽、魚腰）',
  };
  assert.equal(data.meridians.length, 15);
  for (const m of data.meridians) {
    assert.equal(typeof m.summary, 'string', m.id + ' 缺少 summary');
    assert.ok(m.summary.trim().length > 0, m.id + ' summary 不可空白');
    assert.match(m.summary, /[\u4e00-\u9fff]/, m.id + ' summary 應為中文');
    assert.doesNotMatch(m.summary, /打卡/);
    assert.equal(m.summary, expected[m.id], m.id);
  }
});

test('經絡主功能摘要：只有依經絡且選了特定經絡才顯示，全部與依部位隱藏', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.deepEqual(mod.meridianSummaryFor(data, 'meridian', 'LU'), { name: '手太陰肺經', summary: '呼吸、咳嗽、氣喘、胸悶、鼻咽與皮膚過敏' });
  assert.equal(mod.meridianSummaryFor(data, 'meridian', 'BL').name, '足太陽膀胱經');
  assert.equal(mod.meridianSummaryFor(data, 'meridian', ''), null);
  assert.equal(mod.meridianSummaryFor(data, 'meridian', null), null);
  assert.equal(mod.meridianSummaryFor(data, 'region', 'head'), null);
  assert.equal(mod.meridianSummaryFor(data, 'region', ''), null);
  assert.equal(mod.meridianSummaryFor(data, 'meridian', 'NOPE'), null);
  const html = read('meridian.html');
  const scroll = html.indexOf('data-mer-list-scroll');
  const banner = html.indexOf('data-mer-meridian-summary');
  const list = html.indexOf('data-mer-list ');
  assert.ok(scroll >= 0 && banner > scroll && list > banner, '摘要橫幅應在清單捲動區內、穴位清單上方');
  assert.match(html, /data-mer-meridian-summary hidden/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /function renderList\(\) \{\s*renderMeridianSummary\(\);/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-meridian-summary\[hidden\] \{ display: none; \}/);
});

/* ───────── 神經速查分頁 ───────── */

test('神經速查：上方分頁列有第 4 個「神經」分頁（role=tab、aria-selected），網址 #/nerves，且不提打卡', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  assert.match(html, /<button type="button" role="tab" class="mer-mode-btn" data-mer-nerves-open aria-selected="false"[^>]*>神經<\/button>/);
  assert.match(html, /<section class="mer-nerves-view mer-rules-view" data-mer-nerves-view hidden>/);
  assert.match(html, /data-mer-nerves-body/);
  assert.match(js, /win\.location\.hash = '#\/nerves'/);
  assert.equal(mod.isNervesHash('#/nerves'), true);
  assert.equal(mod.isNervesHash('#/nerves/x'), false);
  for (const h of ['#/rules', '#/ziwu', '#/LU1', '']) assert.equal(mod.isNervesHash(h), false, h);
  assert.equal(mod.isRulesHash('#/nerves'), false);
  assert.equal(mod.parseZiwuHash('#/nerves'), null);
  assert.equal(mod.legacyTabMode('#/nerves', ''), null);
  assert.equal(mod.TAB_KEYS[4], 'nerves');
  for (const t of [html, js, read('css/meridian-pwa.css')]) assert.doesNotMatch(t, /打卡/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-mode \{ display: grid; grid-template-columns: repeat\(4, minmax\(0, 1fr\)\)/);
  assert.match(css, /\.mer-shell\[data-mode="nerves"\] \.mer-pager/);
});

test('神經速查：三大類簡介與三組神經齊全，每個對應穴位代碼都存在於 acupoints.json', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  for (const t of ['12 對腦神經', '31 對脊神經', '自律神經']) assert.ok(mod.NERVE_INTRO.includes(t), t);
  assert.deepEqual(mod.NERVE_GROUPS.map((g) => g.title), ['自律與腦神經', '頭頸與上肢', '軀幹與下肢']);
  const names = mod.NERVE_GROUPS.flatMap((g) => g.nerves.map((n) => n.name));
  for (const n of ['迷走神經', '自律神經', '三叉神經', '顏面神經', '枕大神經', '正中神經', '尺神經', '橈神經', '肋間神經', '坐骨神經', '腓總神經／脛神經']) assert.ok(names.includes(n), n);
  const codes = new Set(data.points.map((p) => p.code));
  let count = 0;
  for (const g of mod.NERVE_GROUPS) for (const n of g.nerves) {
    assert.ok(n.path && n.sym && n.pts.length >= 3, n.name);
    assert.equal(new Set(n.pts).size, n.pts.length, n.name + ' 穴位重複');
    for (const c of n.pts) { assert.ok(codes.has(c), n.name + ' 引用了不存在的穴位 ' + c); count++; }
  }
  assert.ok(count >= 50);
  const htmlOut = mod.nervesHtml(data);
  const chips = [...htmlOut.matchAll(/data-nerve-point="([^"]+)"/g)].map((m) => m[1]);
  assert.equal(chips.length, count);
  for (const c of chips) assert.ok(codes.has(c), c);
  assert.match(htmlOut, /data-nerve="迷走神經"[\s\S]*?data-nerve-point="PC6"[^>]*>內關<\/button>/);
  assert.doesNotMatch(htmlOut, /打卡/);
  // 不存在的代碼不會畫成按鈕
  const fake = mod.nervesHtml(data, [{ title: 'x', nerves: [{ name: 'y', path: 'p', sym: 's', pts: ['TE6', 'PC6'] }] }]);
  assert.deepEqual([...fake.matchAll(/data-nerve-point="([^"]+)"/g)].map((m) => m[1]), ['PC6']);
});

test('神經速查：路由處理 #/nerves，點穴位按鈕進詳情並可用上一頁／回清單回到神經頁', () => {
  const js = read('js/meridian-pwa.js');
  assert.match(js, /if \(isNervesHash\(win\.location\.hash\) && nView\)/);
  assert.match(js, /function openNervePoint\(code\)[\s\S]*?state\.fromList = true;[\s\S]*?win\.location\.hash = '#\/' \+ encodeURIComponent\(code\);/);
  assert.match(js, /closest\('\[data-nerve-point\]'\)/);
  assert.match(js, /if \(state\.fromList && win\.history\.length > 1\) \{\s*win\.history\.back\(\);/);
});

test('神經走向圖：11 條神經都有走向圖定義，視角存在、路徑座標在 0..1，且該視角至少標出 2 個以上對應穴位', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const nerves = mod.NERVE_GROUPS.flatMap((g) => g.nerves);
  assert.equal(nerves.length, 11);
  const views = new Set(data.views.map((v) => v.id));
  const inUnit = (v) => typeof v === 'number' && v >= 0 && v <= 1;
  for (const n of nerves) {
    const dg = mod.NERVE_DIAGRAMS[n.name];
    assert.ok(dg, n.name + ' 缺少走向圖');
    assert.ok(views.has(dg.view), n.name + ' 視角不存在 ' + dg.view);
    assert.ok(Array.isArray(dg.paths) && dg.paths.length >= 1, n.name + ' 沒有神經路徑');
    for (const path of dg.paths) {
      assert.ok(path.length >= 2, n.name + ' 路徑點太少');
      for (const [x, y] of path) assert.ok(inUnit(x) && inUnit(y), n.name + ' 路徑座標超出 0..1');
    }
    if (dg.crop) {
      const [x0, y0, x1, y1] = dg.crop;
      assert.ok([x0, y0, x1, y1].every(inUnit) && x0 < x1 && y0 < y1, n.name + ' 裁切範圍不合法');
      for (const path of dg.paths) for (const [x, y] of path) {
        assert.ok(x >= x0 && x <= x1 && y >= y0 && y <= y1, n.name + ' 路徑超出裁切範圍');
      }
    }
    const marks = mod.nerveDiagramMarks(data, n, dg);
    const codes = new Set(marks.map((m) => m.code));
    assert.ok(codes.size >= 2, n.name + ' 在 ' + dg.view + ' 只標到 ' + codes.size + ' 個對應穴位');
    for (const m of marks) {
      assert.ok(n.pts.includes(m.code));
      if (dg.crop) assert.ok(m.x >= dg.crop[0] && m.x <= dg.crop[2] && m.y >= dg.crop[1] && m.y <= dg.crop[3], n.name + ' 穴位 ' + m.code + ' 超出裁切範圍');
    }
  }
  assert.equal(Object.keys(mod.NERVE_DIAGRAMS).length, 11);
  // 尺神經在任何單一視角最多只有 2 個對應穴位；其餘至少 3 個
  for (const n of nerves) {
    const codes = new Set(mod.nerveDiagramMarks(data, n, mod.NERVE_DIAGRAMS[n.name]).map((m) => m.code));
    if (n.name !== '尺神經') assert.ok(codes.size >= 3, n.name + ' 對應穴位少於 3 個');
  }
});

test('神經走向圖：預設收合（aria-expanded=false、圖區 hidden 且不載入圖片），按鈕文字為「▶ 看走向圖」', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const html = mod.nervesHtml(data);
  const toggles = [...html.matchAll(/<button type="button" class="[^"]*mer-n-diag-toggle" data-nerve-diagram="([^"]+)" aria-expanded="false">([^<]+)<\/button>/g)];
  assert.equal(toggles.length, 11);
  for (const t of toggles) assert.equal(t[2], '▶ 看走向圖');
  assert.equal([...html.matchAll(/<div class="mer-n-diag-box" data-nerve-diagram-box hidden><\/div>/g)].length, 11);
  assert.doesNotMatch(html, /<img/);
  assert.equal(mod.nerveDiagramHtml('不存在的神經'), '');
  assert.equal(mod.NERVE_DIAGRAM_CLOSE_LABEL, '▼ 收起圖');
  const js = read('js/meridian-pwa.js');
  assert.match(js, /function toggleNerveDiagram\(btn\)[\s\S]*?aria-expanded[\s\S]*?box\.hidden = !open;/);
  assert.match(js, /closest\('\[data-nerve-diagram\]'\)/);
  assert.match(js, /data-nerve-point=/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-n-diag-box\[hidden\] \{ display: none; \}/);
  assert.doesNotMatch(html, /打卡/);
});

test('神經走向圖：穴名標籤避讓後彼此不重疊，也不超出圖框', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const marks = [
    { code: 'GB20', name: '風池', x: 120, y: 200 }, { code: 'GB20', name: '風池', x: 200, y: 200 },
    { code: 'BL10', name: '天柱', x: 140, y: 214 }, { code: 'BL10', name: '天柱', x: 180, y: 214 },
    { code: 'GV20', name: '百會', x: 160, y: 40 },
  ];
  const W = 320; const H = 300; const fs = 14;
  const L = mod.placeNerveLabels(marks, W, H, fs);
  const rects = marks.map((m, i) => {
    const w = m.name.length * fs * 1.02; const l = L[i];
    const x0 = l.anchor === 'start' ? l.lx : l.anchor === 'end' ? l.lx - w : l.lx - w / 2;
    return { x0, x1: x0 + w, y0: l.ly - fs * 0.85, y1: l.ly + fs * 0.25 };
  });
  for (const r of rects) assert.ok(r.x0 >= 0 && r.x1 <= W && r.y0 >= 0 && r.y1 <= H, JSON.stringify(r));
  for (let i = 0; i < rects.length; i++) for (let j = i + 1; j < rects.length; j++) {
    const a = rects[i]; const b = rects[j];
    const hit = a.x0 < b.x1 && b.x0 < a.x1 && a.y0 < b.y1 && b.y0 < a.y1;
    assert.ok(!hit, '標籤重疊 ' + marks[i].name + '/' + marks[j].name);
  }
});
