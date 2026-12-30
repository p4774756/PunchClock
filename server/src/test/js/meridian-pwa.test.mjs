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
  // 2D 平面照片詳情頁與神經分頁移除後，人體圖不再預先快取（檔案本身仍保留在伺服器）
  for (const v of data.views) assert.ok(!sw.includes("'" + v.file.replace(/^figure-|\.jpg$/g, '') + "'"), '不再預先快取人體圖 ' + v.file);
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
  for (const hook of ['data-mer-shell', 'data-mer-3d-prev', 'data-mer-3d-next', 'class="mer-foot"']) {
    assert.ok(html.includes(hook), hook);
  }
  // 2D 平面照片詳情頁已移除
  for (const hook of ['data-mer-detail-view', 'data-mer-pager', 'data-mer-img', 'data-mer-svg', 'data-mer-route']) {
    assert.ok(!html.includes(hook), hook + ' 應已移除');
  }
  const css = read('css/meridian-pwa.css');
  assert.match(css, /height: 100dvh/);
  assert.match(css, /overflow: hidden/);
  assert.match(css, /@media \(min-width: 760px\)/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /preferredView/);
  assert.match(js, /getAttribute\('data-file'\) === file/, '同一張圖不碰 img.src');
  assert.match(js, /history\.replaceState/, '上一個／下一個不新增瀏覽紀錄');
  assert.doesNotMatch(js, /win\.scrollTo\(|window\.scrollTo\(/, '換穴位不強制捲動');
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
  assert.ok(!html.includes('data-mer-jump'), '2D 詳情頁下拉選單已隨詳情頁移除');
  const js = read('js/meridian-pwa.js');
  assert.match(js, /<optgroup label="' \+ label/);  
  assert.match(js, /grp\('經絡', o\.meridians\) \+ grp\('部位', o\.regions\)/);
  assert.match(js, /jumpSel\.addEventListener\('change', \(\) => jumpTo\(jumpSel\.value\)\)/);
});

test('經絡線與穴位點常駐：開關只控制流光，按鈕改叫「經絡流光」；依部位時部位穴位另外標色', () => {
  const js = read('js/meridian-pwa.js');
  const html = read('meridian.html');
  assert.ok(!html.includes('經絡流光'), '2D 詳情頁的經絡流光按鈕已移除');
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

test('#1837 肘關節與頭頸背面特寫：依部位時預設用該部位特寫，仍保留全身圖標點', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const P = (c) => data.points.find((p) => p.code === c);
  for (const v of ['elbow-front', 'elbow-back', 'head-back']) {
    assert.ok(data.views.some((x) => x.id === v), v);
    assert.doesNotMatch(read('meridian-sw.js'), new RegExp("'" + v + "'"));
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
  assert.equal(names('back'), '大杼 風門 肺俞 厥陰俞 膏肓 天宗 秉風 肩貞 心俞 督俞 膈俞 肝俞 膽俞 脾俞 胃俞 三焦俞 腎俞');
  assert.equal(names('waist'), '命門 腎俞 志室');
  assert.equal(names('buttock'), '腰俞 下髎 白環俞 秩邊');
  assert.equal(names('shoulder'), '肩髃 肩髎 臑俞');
  assert.equal(names('elbow'), '尺澤 曲澤 少海 曲池 天井 小海');
  assert.equal(names('wrist'), '太淵 大陵 神門 陽谿 陽池 陽谷');
  assert.equal(names('hip'), '環跳 衝門');
  assert.equal(names('knee'), '犢鼻 陽陵泉 委中 陰陵泉 曲泉 陰谷');
  assert.equal(names('ankle'), '解谿 丘墟 崑崙 中封 商丘 太谿');
  const sw = read('meridian-sw.js');
  assert.match(sw, /meridian-v86-/);
  for (const v of ['chest-front', 'abdomen-front', 'upper-back', 'shoulder-side', 'knee-front', 'knee-back']) {
    assert.ok(data.views.some((x) => x.id === v && x.file === 'figure-' + v + '.jpg'), v);
    assert.ok(!sw.includes("'" + v + "'"), 'SW 不再預存 ' + v);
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
  assert.match(sw, /meridian-v86-/);
});


/* ───────────── 已移除的子午流注舊網址 ───────────── */

test('舊分頁已移除：舊網址 #/ziwu、#/ziwu/GB 會改回穴位清單，一般穴位網址不受影響', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  for (const h of ['#/ziwu', '#/ziwu/GB', '#/ziwu/gb', '#ziwu', '#/ziwu/XX']) assert.equal(mod.isLegacyZiwuHash(h), true, h);
  for (const h of ['#/LI4', '', '#/', '#/rules', '#/nerves', '#/ziwux']) assert.equal(mod.isLegacyZiwuHash(h), false, h);
  assert.equal(mod.parseZiwuHash, undefined);
  const js = read('js/meridian-pwa.js');
  // 清單頁移除後，舊網址 #/ziwu、#/nerves 與其他未知網址一樣直接開預設的 3D，並清掉網址
  assert.match(js, /const h = parseHash\(win\.location\.hash\);\s*if \(h\) \{\s*win\.history\.replaceState\(null, '', win\.location\.pathname \+ win\.location\.search\);/);
  assert.match(js, /view3d\.hidden = false;\s*setMode\('3d'\);\s*enter3d\(null\);/);
  for (const t of [read('meridian.html'), js, read('css/meridian-pwa.css')]) {
    assert.doesNotMatch(t, /子午流注|十二時辰|data-mer-ziwu|data-z-|mer-z-|fromZiwu/);
  }
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

test('流光：pointAlong 沿線取位置', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const pts = [{ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 10, y: 10 }];
  assert.deepEqual(mod.pointAlong(pts, 0), { x: 0, y: 0 });
  assert.deepEqual(mod.pointAlong(pts, 0.5), { x: 10, y: 0 });
  assert.deepEqual(mod.pointAlong(pts, 0.75), { x: 10, y: 5 });
  assert.deepEqual(mod.pointAlong(pts, 1), { x: 10, y: 10 });
  assert.equal(mod.pointAlong([], 0.5), null);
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

test('走向改講義寫法「X走Y」：十二經對應正確，詳情頁的走向標籤在經絡名旁', async () => {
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
  // 3D 穴位卡片：經絡名旁邊有走向標籤
  assert.match(html, /data-mer-3d-c="meridian"><\/span>\s*<span class="mer-dir-tag" data-mer-3d-c="direction" hidden>/);
  assert.match(read('js/meridian-pwa.js'), /dirEl\.textContent = dir;/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-dir-tag \{[^}]*border: 2px solid var\(--m-yellow\)/);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
    // 天柱背面內移到斜方肌外側（左右相距約 0.046），仍須左右分開、不疊在中線
    assert.ok(Math.abs(xs[0] - xs[1]) > 0.04, c + ' 左右分開，不疊在中線');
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
  assert.ok(!html.includes('data-mer-jump-prev') && !html.includes('data-mer-jump-next'), '2D 詳情頁的上一經／下一經已移除');
  const js = read('js/meridian-pwa.js');
  assert.match(js, /jumpPrev\.addEventListener\('click', \(\) => stepJump\(-1\)\)/);
  assert.match(js, /jumpNext\.addEventListener\('click', \(\) => stepJump\(1\)\)/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-jump-step[^}]*min-height: 40px/);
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

test('#1863 經絡規則：網址 #/rules 與舊分頁、穴位網址互不干擾', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.equal(mod.isRulesHash('#/rules'), true);
  assert.equal(mod.isRulesHash('#/ziwu'), false);
  assert.equal(mod.isRulesHash('#/LU1'), false);
  assert.equal(mod.isRulesHash(''), false);
  assert.equal(mod.isLegacyZiwuHash('#/rules'), false);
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
  assert.match(js, /function openMeridianList\(id\)[\s\S]*?win\.location\.hash = '#\/3d\/m\/' \+ encodeURIComponent\(id\);/, '規則頁點經絡名稱改在 3D 顯示該經絡');
  assert.match(js, /win\.location\.hash = '#\/rules'/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-mode \{ display: grid; grid-template-columns: repeat\(3, minmax\(0, 1fr\)\)/);
  assert.match(css, /\.mer-shell\[data-mode="rules"\] \.mer-pager[^{]*\{ display: none; \}/);
});

test('經絡規則頁：第五段改為「手指量寸法（同身寸）」，四種量法各用真人手照片（webp）加黃色量尺線 SVG，照片放自家靜態資源並預先快取，離線可用', () => {
  const html = read('meridian.html');
  const sec = html.slice(html.indexOf('五、手指量寸法（同身寸）'), html.indexOf('data-mer-baduanjin-view'));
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
  assert.ok(i < html.indexOf('data-mer-baduanjin-view'), '第六段在頁尾註記之前');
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

test('#1863 經絡規則頁離線可用：規則頁就在 /meridian 裡（Service Worker 已預先快取 /meridian），快取升到 v15', () => {
  const sw = read('meridian-sw.js');
  assert.match(sw, /meridian-v86-/);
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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

test('#1932 經絡頁按 ← 不再回首頁；詳情的 ←／→／Esc 不變', () => {
  const js = read('js/meridian-pwa.js');
  assert.ok(js.includes('if (detailView.hidden) {'));
  assert.ok(!js.includes("location.href = '/';"), '← 不再導回首頁');
  assert.ok(!js.includes('goHome'));
  assert.ok(js.includes("else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));"));
  assert.ok(js.includes("e.key === 'Esc') leaveDetail();"));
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
  assert.deepEqual(mod.TAB_KEYS, { 1: '3d', 2: 'rules', 3: 'qigong' });
});

test('#1936 經絡頁鍵盤操作：↑↓ 反白、→/Enter 開啟、[/] 分類、/ 搜尋、規則頁 ←／Esc 回清單，並有桌面快捷鍵提示', () => {
  const js = read('js/meridian-pwa.js');
  assert.ok(js.includes("scrollIntoView({ block: 'nearest' })"));
  assert.ok(js.includes("if (k === '/') { e.preventDefault(); searchEl.focus(); return; }"));
  assert.ok(js.includes("if (k === '[' || k === ']')"));
  assert.ok(!js.includes('goHome'), '規則頁與八段錦的 ←／Esc 不再回首頁');
  assert.ok(js.includes("e.key !== 'Enter' && e.key !== 'Escape' && e.key !== 'Esc'"));
  assert.ok(js.includes('if (isTyping(e.target) || isTyping(doc.activeElement) || overlayOpen()) return;'));
  // 既有行為保留
  assert.ok(!js.includes("location.href = '/';"));
  assert.ok(js.includes("else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));"));
  const html = read('meridian.html');
  assert.match(html, /data-mer-keys/);
  assert.match(html, /\[↑↓\]<\/b> 選穴/);
  assert.doesNotMatch(html, /打卡/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-row\.is-kbd/);
  assert.match(css, /\.mer-keys \{ display: none;/);
});

test('清單模式底部按鍵導覽只顯示清單自己那一行，不把詳情／經絡規則／神經的提示一起顯示出來', () => {
  const css = read('css/meridian-pwa.css');
  const desktop = css.slice(css.indexOf('@media (min-width: 760px) and (pointer: fine)'));
  assert.match(desktop, /\.mer-shell\[data-mode="list"\] \[data-mer-keys\] \{ display: inline;/);
  // 四組提示共用 class="mer-keys"，清單模式不可用 .mer-keys 一次全部顯示
  assert.doesNotMatch(css, /\.mer-shell\[data-mode="list"\]\s+\.mer-keys\b/);
  const html = read('meridian.html');
  for (const a of ['data-mer-keys-3d', 'data-mer-keys-rules']) {
    assert.match(html, new RegExp('class="mer-keys" ' + a));
  }
});

test('經絡規則頁：1.5 寸與 3 寸之間補上 2 寸兩種量法（三指併攏＝2 寸、食指前兩節 ≈ 2 寸），照片預先快取', () => {
  const html = read('meridian.html');
  const sec = html.slice(html.indexOf('五、手指量寸法（同身寸）'), html.indexOf('data-mer-baduanjin-view'));
  const order = ['two', 'three', 'index2', 'four'].map((k) => sec.indexOf('data-cun="' + k + '"'));
  assert.ok(order.every((v) => v >= 0));
  assert.deepEqual([...order].sort((a, b) => a - b), order, '順序：1.5 寸 → 三指 2 寸 → 食指前兩節 → 3 寸');
  for (const s of ['食指、中指、無名指三指併攏', '主流標準量法', '腕橫紋上 2 寸', '食指前兩節', '輔助量法', '三指橫寬為主']) assert.ok(sec.includes(s), s);
  assert.match(sec, />2 寸</);
  assert.match(sec, />約 2 寸</);
  const sw = read('meridian-sw.js');
  assert.match(sw, /CUN_PHOTOS = \[\'thumb\', \'middle\', \'two\', \'three\', \'index2\', \'four\'\]/);
});

test('經絡規則／神經／穴位詳情：桌面底部各有按鍵導覽列，手機隱藏', () => {
  const html = read('meridian.html');
  assert.match(html, /data-mer-keys-3d[^>]*><b>\[拖曳\]<\/b> 旋轉 .*?<b>\[Esc\]<\/b> 關閉穴位資訊/);
  assert.ok(!html.includes('data-mer-keys-detail'));
  assert.doesNotMatch(html, /data-mer-keys-ziwu/);
  assert.match(html, /data-mer-keys-rules[^>]*><b>\[↑↓ \/ PgUp PgDn\]<\/b> 捲動 .*?<b>\[1-3\]<\/b> 分頁<\/span>/);
  assert.doesNotMatch(html, /回首頁/);
  const css = read('css/meridian-pwa.css');
  const desktop = css.slice(css.indexOf('@media (min-width: 760px) and (pointer: fine)'));
  assert.doesNotMatch(desktop, /data-mer-keys-ziwu/);
  assert.match(desktop, /\.mer-shell\[data-mode="rules"\] \[data-mer-keys-rules\]/);
  assert.match(desktop, /\.mer-shell\[data-mode="3d"\] \[data-mer-keys-3d\]/);
  assert.match(css, /\.mer-keys \{ display: none;/);
});

/* ───────── 經絡穴位頁統一分頁與快捷鍵（回首頁游標、1–4 共用分頁列、搜尋提示、詳情快捷鍵、規則頁捲動） ───────── */

function sectionOf(html, startMark, endMark) {
  const a = html.indexOf(startMark);
  assert.ok(a >= 0, startMark);
  const b = html.indexOf(endMark, a);
  assert.ok(b > a, endMark);
  return html.slice(a, b);
}

test('/meridian 不再有任何回首頁的連結或快捷鍵：← 與 Esc 不會導回 /，底部提示也不再寫回首頁', async () => {
  const mer = await loadPublicModule('meridian-pwa.js');
  const bbs = await loadPublicModule('bbs-nav.js');
  assert.equal(mer.HOME_CURSOR_KEY, undefined);
  assert.equal(mer.rememberHomeCursor, undefined);
  assert.equal(bbs.HOME_CURSOR_KEY, undefined);
  assert.equal(bbs.takeHomeCursor, undefined);

  const js = read('js/meridian-pwa.js');
  assert.doesNotMatch(js, /goHome|rememberHomeCursor|bbs-home-cursor/);
  assert.doesNotMatch(js, /location\.href\s*=\s*['"]\/['"]|location\.(assign|replace)\(\s*['"]\/['"]/);
  assert.doesNotMatch(read('js/bbs-nav.js'), /takeHomeCursor|bbs-home-cursor/);
  const html = read('meridian.html');
  assert.doesNotMatch(html, /回首頁|◀ 首頁|mer-home|data-mer-home|href="\/"/);
  assert.match(html, /<span class="mer-top-left" aria-hidden="true"><\/span>\s*<strong class="mer-title">經絡穴位<\/strong>/);
  assert.match(read('index.html'), /<li class="bbs-item is-active" data-bbs-key="d">/, '首頁預設仍是 (D)');

  // 詳情與 3D 的 ←／→ 仍是上一穴／下一穴，Esc 仍是關閉穴位資訊
  assert.ok(js.includes("else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));"));
  assert.ok(js.includes("step3dPoint(e.key === 'ArrowLeft' ? -1 : 1);"));
});

test('共用頂部三分頁列：分頁列移到 main 最上方、在各畫面之外，經絡規則／神經不再有「◀ 回清單」', () => {
  const html = read('meridian.html');
  const main = html.indexOf('<main class="mer-main">');
  const tabs = html.indexOf('class="mer-mode" role="tablist"');
  const list = html.indexOf('data-mer-list-view');
  assert.ok(main < tabs && tabs < list, '分頁列在各畫面之前、main 直屬');
  assert.equal((html.match(/role="tablist" aria-label="分頁"/g) || []).length, 1);
  assert.doesNotMatch(html, /data-z-back|data-r-back/);
  const rules = html.slice(html.indexOf('data-mer-rules-view'), html.indexOf('data-mer-3d-view'));
  assert.ok(!rules.includes('◀ 回清單'), '經絡規則／神經不再是「回清單」子頁');
  assert.doesNotMatch(html, /回清單/, '清單頁移除後不再有「回清單」');
  assert.ok(!html.includes('data-mer-detail-view'), '2D 平面照片詳情頁已移除');
  const js = read('js/meridian-pwa.js');
  assert.doesNotMatch(js, /data-z-back|data-r-back/);
  assert.match(js, /function syncTabs\(\)/);
  assert.match(js, /tabsEl\.hidden = false;/, '分頁列在 3D 也顯示');
  assert.match(read('css/meridian-pwa.css'), /\.mer-main > \.mer-mode \{/);
  // 底部 [1-3] 用詞統一為「分頁」
  assert.doesNotMatch(html, /切分頁/);
  for (const a of ['data-mer-keys ', 'data-mer-keys-rules']) {
    const i = html.indexOf(a === 'data-mer-keys ' ? 'data-mer-keys aria' : a);
    assert.match(html.slice(i, html.indexOf('</span>', i)), /<b>\[1-3\]<\/b> 分頁/, a);
  }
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

test('3D 快捷鍵：Esc 回清單、←／→ 上一穴／下一穴，輸入框中不觸發', () => {
  const js = read('js/meridian-pwa.js');
  const kd = js.slice(js.indexOf("doc.addEventListener('keydown'"));
  assert.match(kd, /if \(e\.key === 'Escape' \|\| e\.key === 'Esc'\) \{\s*e\.preventDefault\(\);\s*escape3d\(\);/);
  assert.match(kd, /e\.key === 'ArrowLeft' \|\| e\.key === 'ArrowRight'\) && !e\.shiftKey && active3dCode/);
  assert.ok(kd.indexOf('if (isTyping(e.target)) return;') < kd.indexOf('escape3d();'));
  const html = read('meridian.html');
  assert.ok(html.includes('<b>[← / →]</b> 上一穴／下一穴 <b>[Esc]</b> 關閉穴位資訊'));
});

test('經絡規則頁捲動快捷鍵：↑↓、PgUp／PgDn、Space／Shift+Space、Home／End，且底部有捲動提示', () => {
  const js = read('js/meridian-pwa.js');
  const kd = js.slice(js.indexOf("doc.addEventListener('keydown'"));
  const rules = kd.slice(kd.indexOf('if (onDoc && docScroll)'), kd.indexOf('if (TAB_KEYS[k]'));
  for (const k of ["'ArrowDown'", "'ArrowUp'", "'PageDown'", "'PageUp'", "'Home'", "'End'", "' '"]) assert.ok(rules.includes(k), k);
  assert.match(rules, /e\.shiftKey/);
  assert.match(rules, /rScroll\.scrollBy/);
  assert.ok(rules.includes('rScroll.scrollTop = 0;') && rules.includes('rScroll.scrollTop = rScroll.scrollHeight;'));
  assert.match(read('meridian.html'), /data-mer-keys-rules[^>]*><b>\[↑↓ \/ PgUp PgDn\]<\/b> 捲動/);
});

/* ───────── 經絡穴位：「依經絡」「依部位」合併成單一「穴位」分頁，篩選列維持單排，左邊放依經絡／依部位切換鍵 ───────── */

test('分頁移除：上方分頁為穴位／經絡規則／神經三個，1–3 對應三分頁', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const html = read('meridian.html');
  const tabs = html.slice(html.indexOf('<div class="mer-mode" role="tablist"'), html.indexOf('</div>', html.indexOf('<div class="mer-mode" role="tablist"')));
  assert.equal((tabs.match(/role="tab"/g) || []).length, 3);
  const labels = [...tabs.matchAll(/<button[^>]*>([^<]+)<\/button>/g)].map((m) => m[1]);
  assert.deepEqual(labels, ['3D', '經絡規則', '養生功法']);
  assert.deepEqual(mod.TAB_KEYS, { 1: '3d', 2: 'rules', 3: 'qigong' });
  assert.equal(mod.TAB_KEYS[3], 'qigong', '第 3 個分頁是養生功法');
  assert.equal(mod.TAB_KEYS[4], undefined, '沒有第 4 個分頁');
  assert.match(read('css/meridian-pwa.css'), /\.mer-mode \{ display: grid; grid-template-columns: repeat\(3, minmax\(0, 1fr\)\)/);
  assert.doesNotMatch(html, /\[1-5\]/);
  for (const a of ['data-mer-keys aria', 'data-mer-keys-rules']) {
    const i = html.indexOf(a);
    assert.match(html.slice(i, html.indexOf('</span>', i)), /<b>\[1-3\]<\/b> 分頁/, a);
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
  // M 只在清單頁作用：詳情頁的 V／F 不受影響
  assert.equal((js.match(/toggleFilterMode\(\); return;/g) || []).length, 1);
  assert.match(read('meridian.html'), /<b>\[\[\/\]\]<\/b> 分類 <b>\[M\]<\/b> 依經絡／部位 <b>\[\/\]<\/b> 搜尋/);
});

test('共用三分頁列：清單、經絡規則、神經都用同一列，穴位清單不論依經絡或依部位都亮「穴位」', () => {
  const js = read('js/meridian-pwa.js');
  assert.match(js, /const cur = mode === 'rules' \? 'rules' : mode === 'qigong' \? 'qigong' : '3d';/);
  assert.match(js, /tabsEl\.hidden = false;/, '3D 也顯示同一列分頁');
  // 從經絡規則／神經按 1 回穴位清單，保留原本的依經絡／依部位篩選
  const sw = js.slice(js.indexOf('function switchTab(tab)'), js.indexOf('function toggleFilterMode()'));
  assert.doesNotMatch(sw, /state\.mode = tab/);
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
  // 穴位代碼、舊子午流注網址、經絡規則與空網址不受影響
  for (const h of ['', '#/', '#/LI4', '#/ziwu', '#/ziwu/GB', '#/rules', '#/EX-HN3']) assert.equal(mod.legacyTabMode(h, ''), null, h);
  assert.equal(mod.legacyTabMode('#/LI4', '?x=1'), null);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /function route\(\) \{\s*if \(!state\.data\) return;\s*applyLegacyTab\(\);/);
  assert.match(js, /win\.history\.replaceState\(null, '', win\.location\.pathname\);/);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

test('全部 21 張人體圖（含 18 張局部特寫）皆使用深炭灰底 #23242a 並升級快取至 meridian-v30', () => {
  const css = read('css/meridian-pwa.css');
  const js = read('js/meridian-pwa.js');
  assert.match(css, /\.mer-stage\s*\{[^}]*background:\s*#23242a/);
  assert.match(css, /\.mer-fig\s*\{[^}]*background:\s*#23242a/);
  assert.match(js, /file\.startsWith\('figure-'\)/);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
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
  assert.ok(!sw.includes("'knee-medial'"), 'SW 不再預存 knee-medial');
  assert.match(sw, /meridian-v86-/);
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
  assert.match(html, /<dt>主治<\/dt><dd data-mer-3d-c="fx"><\/dd>\s*<dt data-mer-3d-c="anatRow" hidden><button type="button" class="mer-3d-anat-toggle"[^>]*aria-expanded="false"/);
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
  // 2D 詳情頁已移除，解剖開關改由 3D 卡片負責（另有專門測試）
  assert.ok(!html.includes('data-mer-anat-toggle'));
  assert.match(html, /data-mer-3d-anat-toggle aria-expanded="false" aria-controls="mer-3d-anatomy"/);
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

test('神經分頁已移除：上方只剩穴位／經絡規則兩欄，神經頁、走向圖與相關程式都拿掉，舊 #/nerves 回穴位清單', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const css = read('css/meridian-pwa.css');
  assert.ok(!html.includes('data-mer-nerves-open') && !html.includes('data-mer-nerves-view') && !html.includes('>神經<'));
  assert.ok(!html.includes('data-mer-keys-nerves'));
  assert.doesNotMatch(js, /NERVE_|nervesHtml|nerveDiagram|data-nerve|nView/);
  assert.doesNotMatch(css, /\.mer-n-|data-mode="nerves"/);
  for (const name of ['NERVE_GROUPS', 'NERVE_DIAGRAMS', 'nervesHtml', 'isNervesHash']) assert.equal(mod[name], undefined, name);
  for (const h of ['#/nerves', '#nerves', '#/nerves/vagus', '#/NERVES']) assert.equal(mod.isLegacyNervesHash(h), true, h);
  for (const h of ['#/LU1', '', '#/', '#/rules', '#/nervesx', '#/3d/LU1']) assert.equal(mod.isLegacyNervesHash(h), false, h);
  // 清單頁移除後，舊網址 #/ziwu、#/nerves 與其他未知網址一樣直接開預設的 3D，並清掉網址
  assert.match(js, /const h = parseHash\(win\.location\.hash\);\s*if \(h\) \{\s*win\.history\.replaceState\(null, '', win\.location\.pathname \+ win\.location\.search\);/);
  assert.match(js, /view3d\.hidden = false;\s*setMode\('3d'\);\s*enter3d\(null\);/);
  assert.match(css, /\.mer-mode \{ display: grid; grid-template-columns: repeat\(3, minmax\(0, 1fr\)\)/);
});

test('3D 不再有回清單：卡片與錯誤畫面都沒有「◀ 回清單」，Esc 關閉搜尋或穴位資訊；舊 #/代碼 網址轉到 #/3d/代碼', () => {
  const js = read('js/meridian-pwa.js');
  const html = read('meridian.html');
  const sw = read('meridian-sw.js');
  assert.match(sw, /meridian-v86-/);
  assert.doesNotMatch(html, /data-mer-3d-back-list|回清單/);
  assert.doesNotMatch(js, /leave3dToList|backListBtns3d|showListFromToggle/);
  assert.match(js, /function escape3d\(\) \{[\s\S]*?close3dSearch\(true\);[\s\S]*?show3dCard\(null\);[\s\S]*?win\.history\.back\(\);/);
  assert.match(js, /function redirectLegacyPointHash\(\) \{[\s\S]*?#\/3d\/' \+ encodeURIComponent\(code\)/);
  assert.doesNotMatch(js, /exit3dTo2d|cardOpen2d|btn2d/);
  assert.doesNotMatch(html, /data-mer-list-toggle|>清單</);
  assert.doesNotMatch(html, />2D</);
  assert.doesNotMatch(html, /看 2D 詳情|2D 人體圖/);
});

test('3D 手機按鈕不卡青色 hover 框，且同經絡切換穴位不重建經絡線並快取', () => {
  const css = read('css/meridian-pwa.css');
  const sw = read('meridian-sw.js');
  const js3d = read('js/meridian-3d.js');
  assert.match(sw, /meridian-v86-/);
  assert.match(css, /@media \(hover: hover\) \{\s*\.mer-3d-chip:hover \{/);
  assert.match(css, /\.mer-3d-chip:active:not\(:disabled\) \{/);
  assert.doesNotMatch(css, /^\.mer-3d-chip:hover \{/m);
  assert.match(js3d, /let meridianLineCache = new Map\(\);/);
  assert.match(js3d, /if \(key === renderedLineMeridian\) return;/);
  assert.match(js3d, /const cached = meridianLineCache\.get\(key\);[\s\S]*?cached\.visible = true;\s*return;/);
  assert.match(js3d, /function disposeLineCache\(\)/);
  assert.match(js3d, /refreshHighlights\(\{ skipRender: optsFocus\.moveCamera !== false \}\)/);
  assert.match(js3d, /if \(!opts\.skipRender\) renderOnce\(\);/);
});

test('3D 篩選支援 12 個身體部位分類，且 SI12 秉風納入背部並維持部位內上下穴步進', () => {
  const back = data.regions.find((r) => r.id === 'back');
  assert.ok(back, '必須有 back 部部位');
  assert.ok(back.codes.includes('SI12'), 'back 應包含 SI12 秉風');
  assert.equal(back.codes.indexOf('SI12'), back.codes.indexOf('SI11') + 1, 'SI12 應緊接在 SI11 後面');
  const html = read('meridian.html');
  assert.match(html, /data-mer-3d-meridian[^>]*aria-label="篩選經絡或部位"/);
  const pwa = read('js/meridian-pwa.js');
  assert.match(pwa, /merGroup\.label = '依經絡';/);
  assert.match(pwa, /regGroup\.label = '依部位';/);
  assert.match(pwa, /o\.value = 'region:' \+ r\.id;/);
  assert.match(pwa, /function get3dRegion\(val\)/);
  assert.match(pwa, /const activeReg = get3dRegion\(merSel3d && merSel3d\.value\);/);
  const js3d = read('js/meridian-3d.js');
  assert.match(js3d, /const REGION_PRESETS = \{/);
  for (const r of data.regions) {
    assert.ok(js3d.includes("'" + r.id + "'") || js3d.includes(r.id + ':'), 'REGION_PRESETS 缺少 ' + r.id);
  }
  assert.match(js3d, /function setRegion\(regionId, codes, optsFocus = \{\}\)/);
  assert.match(js3d, /rebuildMeridianLines\(hasRegion \? '' : activeMeridian\);/);
});

test('3D 外罩滑桿標籤統一為「外罩不透明度」（保留 100%=套裝、0%=比基尼）', () => {
  const html = read('meridian.html');
  assert.match(html, />外罩不透明度<\/label>/);
  assert.match(html, /aria-label="不透明度快速切換"/);
  assert.doesNotMatch(html, /外罩透明度|"透明度快速切換/);
  assert.match(html, /data-mer-3d-op-preset="100">套裝 100%</);
  assert.match(html, /data-mer-3d-op-preset="45">半透 45%</);
  assert.match(html, /data-mer-3d-op-preset="0">比基尼 0%</);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

test('3D 髮型素材 CC-BY 標示移進「服裝」面板底部，改為低調灰字、不底線，不再常駐在 3D 畫面底部', () => {
  const css = read('css/meridian-pwa.css');
  const html = read('meridian.html');
  const credit = css.match(/\.mer-3d-credit \{[^}]*\}/)[0];
  assert.match(credit, /color: #6f7782;/);
  const link = css.match(/\.mer-3d-credit a \{[^}]*\}/)[0];
  assert.match(link, /text-decoration: none;/);
  assert.doesNotMatch(link, /--m-cyan/);
  assert.match(css, /\.mer-3d-credit-nowrap \{[^}]*white-space: nowrap;/);
  assert.match(html, /elvs_50s_updo by Elvaerwyn<\/a>（CC-BY）｜共 165 穴<span class="mer-3d-credit-nowrap">（303 點位）<\/span><\/p>/);
  const panel = html.slice(html.indexOf('data-mer-3d-outfit-panel'), html.indexOf('data-mer-3d-loading'));
  assert.ok(panel.includes('class="mer-3d-credit"'), '素材標示在服裝面板內');
  assert.equal((html.match(/class="mer-3d-credit"/g) || []).length, 1);
  assert.doesNotMatch(html, /class="mer-3d-controls"/, '底部不再有常駐的服裝控制列');
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

test('3D 底部穴位卡片「解剖」預設收合，點開關展開，換穴位或關閉卡片後重新收合', () => {
  const html = read('meridian.html');
  assert.match(html, /<dt data-mer-3d-c="anatRow" hidden><button type="button" class="mer-3d-anat-toggle" data-mer-3d-anat-toggle aria-expanded="false" aria-controls="mer-3d-anatomy"><span aria-hidden="true" data-mer-3d-anat-caret>▶<\/span> 解剖<span class="mer-3d-anat-hint" data-mer-3d-anat-hint>點擊展開<\/span><\/button><\/dt><dd data-mer-3d-c="anatomy" id="mer-3d-anatomy" hidden><\/dd>/);
  // 2D 詳細頁已移除，不再有舊的解剖開關
  assert.ok(!html.includes('data-mer-anat-toggle'));
  const js = read('js/meridian-pwa.js');
  assert.match(js, /let anatomy3dOpen = false;/);
  const show = js.slice(js.indexOf('function show3dCard(code) {'), js.indexOf('function step3dPoint(dir)'));
  assert.match(show, /const anat = anatomyText\(p\);/);
  assert.match(show, /if \(p\.code !== anatomy3dCode\) \{ anatomy3dOpen = false; anatomy3dCode = p\.code; \}/);
  assert.match(show, /c3d\('anatRow'\)\.hidden = !anat;/);
  assert.match(show, /anatomy3dOpen = false;\s*anatomy3dCode = null;/);
  assert.match(js, /anatToggle3d\.addEventListener\('click', \(\) => \{\s*anatomy3dOpen = !anatomy3dOpen;/);
  assert.match(js, /anatHint3d\.textContent = open \? '收合' : '點擊展開';/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-3d-anat-toggle \{[^}]*min-height: 36px;/);
  assert.match(css, /@media \(hover: hover\) \{\s*\.mer-3d-anat-toggle:hover/);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

// ---- 3D 模型獨立快取桶 ----
import vm from 'node:vm';

function makeSwEnv(initialKeys = []) {
  const store = new Map();
  for (const k of initialKeys) store.set(k, new Map());
  const listeners = {};
  const fetched = [];
  const keyOf = (req) => (typeof req === 'string' ? req : req.url).replace(/^https?:\/\/[^/]+/, '');
  const caches = {
    keys: async () => [...store.keys()],
    delete: async (k) => store.delete(k),
    open: async (k) => {
      if (!store.has(k)) store.set(k, new Map());
      const m = store.get(k);
      return {
        addAll: async (urls) => { for (const u of urls) m.set(u, { url: u, ok: true }); },
        put: async (req, res) => { m.set(keyOf(req), res); },
        match: async (req) => m.get(keyOf(req)),
      };
    },
    match: async (req) => {
      for (const m of store.values()) if (m.has(keyOf(req))) return m.get(keyOf(req));
      return undefined;
    },
  };
  const self = {
    location: { origin: 'https://example.test' },
    addEventListener: (type, fn) => { listeners[type] = fn; },
    skipWaiting: async () => {},
    clients: { claim: async () => {} },
  };
  const fetchImpl = async (req) => {
    fetched.push(keyOf(req));
    return { ok: true, url: keyOf(req), clone() { return { ...this }; } };
  };
  const src = read('meridian-sw.js')
    .replace('{{SERVER_ASSET_QUERY}}', 'test-build')
    .replace('{{SERVER_JS_BASE}}', '/js/v-test');
  vm.runInNewContext(src, { self, caches, fetch: fetchImpl, URL, Response: { error: () => ({ error: true }) } });
  const dispatch = async (type, extra = {}) => {
    const waits = [];
    listeners[type]({ ...extra, waitUntil: (p) => waits.push(p) });
    await Promise.all(waits);
  };
  const request = async (path, mode = 'cors') => {
    let responded;
    listeners.fetch({
      request: { url: 'https://example.test' + path, method: 'GET', mode },
      respondWith: (p) => { responded = p; },
    });
    if (responded) await responded;
    await new Promise((r) => setTimeout(r, 0));
    return responded !== undefined;
  };
  const entries = (k) => [...(store.get(k) || new Map()).keys()];
  return { store, dispatch, request, entries, fetched };
}

test('3D 模型獨立快取：activate 保留 CACHE 與 meridian-model-v19，刪除舊版程式快取與舊模型快取', async () => {
  const env = makeSwEnv(['meridian-v50-old', 'meridian-v86-test-build', 'meridian-model-v19', 'meridian-model-v14', 'other-cache']);
  await env.dispatch('activate');
  assert.deepEqual([...env.store.keys()].sort(), ['meridian-model-v19', 'meridian-v86-test-build', 'other-cache']);

  const sw = read('meridian-sw.js');
  assert.match(sw, /const MODEL_CACHE = 'meridian-model-v19';/);
  assert.doesNotMatch(sw.slice(sw.indexOf('const PRECACHE'), sw.indexOf('function isModelAsset')), /model\//);
});

test('3D 模型獨立快取：glb 與 v19 貼圖存進 meridian-model-v19，不存進程式快取；穴位座標仍走程式快取', async () => {
  const env = makeSwEnv();
  await env.dispatch('install');
  await env.dispatch('activate');
  const app = 'meridian-v86-test-build';
  assert.ok(env.entries(app).includes('/meridian'));
  assert.ok(!env.store.has('meridian-model-v19') || env.entries('meridian-model-v19').length === 0);

  assert.equal(await env.request('/meridian-data/model/meridian-white-bikini-v19.glb'), true);
  for (let i = 0; i < 11; i++) {
    const name = 't' + String(i).padStart(2, '0') + '.webp';
    assert.equal(await env.request('/meridian-data/model/meridian-white-bikini-v19/' + name), true);
  }
  const model = env.entries('meridian-model-v19');
  assert.equal(model.length, 12);
  assert.ok(model.includes('/meridian-data/model/meridian-white-bikini-v19.glb'));
  assert.ok(model.includes('/meridian-data/model/meridian-white-bikini-v19/t10.webp'));
  assert.ok(!env.entries(app).some((k) => k.startsWith('/meridian-data/model/')));

  // 第二次請求模型直接讀模型快取，不再連網
  const before = env.fetched.length;
  await env.request('/meridian-data/model/meridian-white-bikini-v19.glb');
  assert.equal(env.fetched.length, before);

  // 授權說明與穴位座標不進模型快取
  await env.request('/meridian-data/model/HAIR_LICENSE_ATTRIBUTION.txt');
  await env.request('/meridian-data/acupoints-3d.json');
  await env.request('/meridian-data/acupoints.json');
  assert.equal(env.entries('meridian-model-v19').length, 12);
  assert.ok(env.entries(app).includes('/meridian-data/acupoints-3d.json'));
  assert.ok(env.entries(app).includes('/meridian-data/acupoints.json'));

  // 模擬下一次部署：新版 SW 啟用後模型快取仍在
  const next = makeSwEnv([...env.store.keys(), 'meridian-v86-next']);
  await next.dispatch('activate');
  assert.ok(next.store.has('meridian-model-v19'));
});

test('3D 載入提示不再寫死約 3.8 MB，下載進度百分比維持', () => {
  const js = read('js/meridian-3d.js');
  assert.doesNotMatch(js, /約 3\.8 MB/);
  assert.match(js, /onProgress\('載入 3D 人體模型…'\)/);
  assert.match(js, /onProgress\('載入 3D 人體模型… ' \+ pct \+ '%'\)/);
});


test('3D 雙指手勢：雙指同時縮放＋平移、畫面座標平移、平移範圍限制', async () => {
  const mod = await loadPublicModule('meridian-3d.js');
  assert.equal(mod.TOUCH_GESTURE.enablePan, true);
  assert.equal(mod.TOUCH_GESTURE.screenSpacePanning, true);
  assert.equal(mod.TOUCH_GESTURE.touches.ONE, 'ROTATE');
  assert.equal(mod.TOUCH_GESTURE.touches.TWO, 'DOLLY_PAN');
  assert.ok(mod.TOUCH_GESTURE.panSpeed > 0);

  // 正面（yaw 0、pitch 0）：手指往右，目標往 -X 的反方向…畫面右方是 -X，所以目標往 +X；手指往下，目標往 +Y
  const right = mod.screenPanDelta(100, 0, 0, 0, 3, 600);
  assert.ok(right.x > 0, 'front: drag right moves target +x');
  assert.ok(Math.abs(right.y) < 1e-9 && Math.abs(right.z) < 1e-9);
  const down = mod.screenPanDelta(0, 100, 0, 0, 3, 600);
  assert.ok(down.y > 0, 'front: drag down moves target +y (model follows finger down)');
  assert.ok(Math.abs(down.x) < 1e-9 && Math.abs(down.z) < 1e-9);
  // 背面（yaw π）：畫面右方是 +X，手指往右目標往 -X
  const backRight = mod.screenPanDelta(100, 0, Math.PI, 0, 3, 600);
  assert.ok(backRight.x < 0);
  // 側面（yaw π/2）：水平平移沿 Z
  const sideRight = mod.screenPanDelta(100, 0, Math.PI / 2, 0, 3, 600);
  assert.ok(Math.abs(sideRight.x) < 1e-9 && Math.abs(sideRight.z) > 0);
  // 有俯角時，垂直平移仍沿畫面上方（含些許前後分量），不是只沿地面
  const tilted = mod.screenPanDelta(0, 100, 0, 0.6, 3, 600);
  assert.ok(tilted.y > 0 && tilted.z > 0);
  // 距離越近，同樣像素位移對應的世界位移越小
  assert.ok(mod.screenPanDelta(0, 100, 0, 0, 0.6, 600).y < down.y);

  const t = { x: 2, y: 3, z: -2 };
  const d = mod.clampPanTarget(t);
  assert.deepEqual(t, { x: 0.65, y: 1.85, z: -0.65 });
  assert.ok(Math.abs(d.x - (0.65 - 2)) < 1e-12 && Math.abs(d.y - (1.85 - 3)) < 1e-12 && Math.abs(d.z - (-0.65 + 2)) < 1e-12);
  const low = { x: -1, y: -0.5, z: 0.1 };
  mod.clampPanTarget(low);
  assert.deepEqual(low, { x: -0.65, y: 0, z: 0.1 });
  const inside = { x: 0.1, y: 0.9, z: -0.1 };
  assert.deepEqual(mod.clampPanTarget(inside), { x: 0, y: 0, z: 0 });
  assert.ok(mod.PAN_BOUNDS.minY <= 0.05 && mod.PAN_BOUNDS.maxY >= 1.65, '上下可平移到腳與頭');

  const js3d = read('js/meridian-3d.js');
  assert.match(js3d, /twoFingerMid = mid;/);
  assert.match(js3d, /panTargetBy\(screenPanDelta\(mid\.x - twoFingerMid\.x, mid\.y - twoFingerMid\.y/);
  assert.match(js3d, /!dragStart\.moved && !multiTouchGesture && pointers\.size === 0/);
  assert.match(js3d, /canvas\.dataset\.merEnablePan = String\(TOUCH_GESTURE\.enablePan\)/);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
});

/* ───────────── 八段錦分頁 ───────────── */

test('八段錦：網址 #/baduanjin 與經絡規則、穴位、3D 網址互不干擾', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  for (const h of ['#/baduanjin', '#baduanjin']) assert.equal(mod.isBaduanjinHash(h), true, h);
  for (const h of ['', '#/', '#/rules', '#/LU1', '#/3d/LU1', '#/baduanjinx', '#/nerves']) assert.equal(mod.isBaduanjinHash(h), false, h);
  assert.equal(mod.isRulesHash('#/baduanjin'), false);
  assert.equal(mod.isLegacyNervesHash('#/baduanjin'), false);
  assert.equal(mod.isLegacyZiwuHash('#/baduanjin'), false);
  assert.equal(mod.legacyTabMode('#/baduanjin', ''), null);
});

test('養生功法：上方分頁列為穴位／經絡規則／養生功法三欄，點養生功法開上次的子分頁，目前分頁亮黃色', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const css = read('css/meridian-pwa.css');
  const tabs = html.slice(html.indexOf('<div class="mer-mode" role="tablist"'), html.indexOf('</div>', html.indexOf('<div class="mer-mode" role="tablist"')));
  const labels = [...tabs.matchAll(/<button[^>]*>([^<]+)<\/button>/g)].map((m) => m[1]);
  assert.deepEqual(labels, ['3D', '經絡規則', '養生功法']);
  assert.match(tabs, /data-mer-qigong-open aria-selected="false"[^>]*>養生功法<\/button>/);
  assert.match(css, /\.mer-mode \{ display: grid; grid-template-columns: repeat\(3, minmax\(0, 1fr\)\)/);
  assert.match(css, /\.mer-mode-btn\.is-on \{ background: var\(--m-yellow\)/);
  assert.match(js, /bdjOpen\.addEventListener\('click', \(\) => \{[\s\S]*?win\.location\.hash = '#\/qigong';/);
  assert.match(js, /const qgTab = qigongTabFromHash\(win\.location\.hash\);/);
  assert.match(js, /setMode\('qigong'\)/);
  assert.match(js, /b\.hasAttribute\('data-mer-qigong-open'\) \? 'qigong'/);
  // 右上角清單／3D 切換已移除；上方分頁第一欄就是 3D
  assert.doesNotMatch(html, /data-mer-list-toggle|data-mer-3d-toggle|mer-dim-switch/);
  assert.match(html, /data-mer-3d-open aria-selected="true">3D<\/button>/);
  assert.match(js, /btn3dOpen\.addEventListener\('click'/);
  assert.match(js, /if \(bView && !bView\.hidden\) leaveBaduanjin\(\);/);
  // 桌面底部提示
  assert.match(html, /data-mer-keys-qigong[^>]*><b>\[↑↓ \/ PgUp PgDn\]<\/b> 捲動/);
  assert.match(css, /\.mer-shell\[data-mode="qigong"\] \[data-mer-keys-qigong\]/);
  assert.doesNotMatch(html, /打卡/);
});

test('八段錦：口訣總覽、練習要點、預備勢、八式與收勢齊全', () => {
  const html = read('meridian.html');
  assert.match(html, /<section class="mer-rules-view mer-bdj-view" data-mer-baduanjin-view hidden/);
  const view = html.slice(html.indexOf('data-qg-panel="baduanjin"'), html.indexOf('data-qg-panel="yijinjing"'));
  const poem = ['兩手托天理三焦', '左右開弓似射雕', '調理脾胃須單舉', '五勞七傷往後瞧', '搖頭擺尾去心火', '兩手攀足固腎腰', '攢拳怒目增氣力', '背後七顛百病消'];
  const overview = view.slice(view.indexOf('mer-bdj-poem'), view.indexOf('</ol>', view.indexOf('mer-bdj-poem')));
  assert.deepEqual([...overview.matchAll(/<span class="mer-bdj-jump-text">([^<]+)<\/span>/g)].map((m) => m[1]), poem);
  for (const t of ['每式做 6～8 次', '動作緩慢均勻', '鼻吸口呼', '飯後 30 分鐘內不宜練習']) assert.ok(view.includes(t), t);
  const ids = [...view.matchAll(/data-bdj-form="([^"]+)"/g)].map((m) => m[1]);
  assert.deepEqual(ids, ['prep', '1', '2', '3', '4', '5', '6', '7', '8', 'end']);
  const titles = [...view.matchAll(/<article class="mer-r-sec mer-bdj-card"[^>]*>\s*<h2 class="mer-r-h">([^<]+)<\/h2>/g)].map((m) => m[1]);
  assert.equal(titles.length, 10);
  assert.equal(titles[0], '預備勢');
  assert.equal(titles[9], '收勢');
  const nums = ['一', '二', '三', '四', '五', '六', '七', '八'];
  poem.forEach((line, i) => assert.equal(titles[i + 1], '第' + nums[i] + '式 · ' + line));
  const cards = view.split('<article class="mer-r-sec mer-bdj-card"').slice(1);
  for (const card of cards) {
    const merged = card.includes('mer-bdj-meridians');
    assert.ok(card.includes(merged ? '<span class="mer-bdj-label">功效</span>' : '調理重點'), '調理重點或功效');
    assert.ok(card.includes('動作要領'), '動作要領');
    assert.ok(card.includes('呼吸配合'), '呼吸配合');
    assert.ok(card.includes(merged ? '<span class="mer-bdj-label">對應經絡</span>' : '關聯經絡'), '對應經絡或關聯經絡');
    assert.ok(!card.includes('關聯穴位'), '不再列單點關聯穴位');
    const steps = card.slice(card.indexOf('mer-bdj-steps'), card.indexOf('</ol>', card.indexOf('mer-bdj-steps')));
    const n = (steps.match(/<li>/g) || []).length;
    assert.ok(n >= 2 && n <= 3, '動作要領 2～3 步，實際 ' + n);
  }
  // 內容就在 /meridian 裡，Service Worker 已預先快取 /meridian，離線可用
  assert.match(read('meridian-sw.js'), /'\/meridian',/);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
  assert.match(read('meridian-sw.js'), /const MODEL_CACHE = 'meridian-model-v19';/);
});

test('八段錦：每張卡片的關聯經絡都是 1～2 個經絡按鈕，連到 #/3d/m/經絡代碼並顯示經絡全名', () => {
  const html = read('meridian.html');
  const view = html.slice(html.indexOf('data-qg-panel="baduanjin"'), html.indexOf('data-qg-panel="yijinjing"'));
  assertQgMeridians(view, 'data-bdj-form=', 10);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /closest\('\[data-qg-meridian\]'\)[\s\S]*?if \(a\) state\.fromList = true;/);
  assert.ok(js.includes('#\\/3d\\/m\\/([A-Za-z]+)'), '解析 #/3d/m/經絡代碼');
  assert.match(js, /const merWanted = parse3dMeridian\(win\.location\.hash\);/);
});

test('v16 外罩切換、透明肩帶、姿勢骨架與即時皮膚綁定穴位', async () => {
  const mod = await loadPublicModule('meridian-3d.js');

  // 1) 4 套可切換外罩（預設 dress 洋裝）
  assert.equal(mod.DEFAULT_OUTFIT, 'dress');
  assert.deepEqual(
    mod.OUTFIT_DEFS.map((o) => [o.id, o.label]),
    [['dress', '洋裝'], ['shirt', '襯衫'], ['cardigan', '針織裙'], ['wrap', '絲緞裹裙']]
  );
  // 0% 時點選外罩自動拉回 100%，其餘不透明度維持原值
  assert.equal(mod.nextOpacityOnOutfitSwitch(0), 1.0);
  assert.equal(mod.nextOpacityOnOutfitSwitch(0.001), 1.0);
  assert.equal(mod.nextOpacityOnOutfitSwitch(0.45), 0.45);
  assert.equal(mod.nextOpacityOnOutfitSwitch(1), 1);

  // 2) 姿勢滑桿上下限、鎖骨跟隨與快捷姿勢
  assert.deepEqual(mod.POSE_PRESETS.neutral, { id: 'neutral', label: '自然', armRaise: 0, armForward: 0, legSpread: 0, kneeBend: 0, elbowFlex: 0, armRotate: 0 });
  assert.equal(mod.POSE_PRESETS.arms.armRaise, 112);
  assert.equal(mod.POSE_PRESETS.legs.legSpread, 28);
  assert.deepEqual(
    mod.clampPoseState({ armRaise: 999, armForward: -999, legSpread: 99, kneeBend: -5 }),
    { armRaise: 150, armForward: -25, legSpread: 40, kneeBend: 0, elbowFlex: 0, armRotate: 0 }
  );
  assert.equal(mod.computeClavicleRaiseDeg(0), 0);
  assert.ok(mod.computeClavicleRaiseDeg(100) > 25 && mod.computeClavicleRaiseDeg(100) <= 28);
  assert.equal(mod.computeClavicleRaiseDeg(150), 28);

  // 3) HTML 含外罩切換列與預設收合的姿勢面板
  const html = read('meridian.html');
  for (const id of ['dress', 'shirt', 'cardigan', 'wrap']) {
    assert.match(html, new RegExp('data-mer-3d-outfit="' + id + '"'));
  }
  assert.match(html, /data-mer-3d-outfit="dress" aria-pressed="true">洋裝</);
  assert.match(html, /data-mer-3d-pose-toggle aria-expanded="false" aria-controls="mer-3d-pose-panel"/);
  assert.match(html, /id="mer-3d-pose-panel" data-mer-3d-pose-panel hidden/);
  for (const p of ['neutral', 'arms', 'legs', 'open']) {
    assert.match(html, new RegExp('data-mer-3d-pose-preset="' + p + '"'));
  }
  for (const s of ['armRaise', 'armForward', 'legSpread', 'kneeBend']) {
    assert.match(html, new RegExp('data-mer-3d-pose-slider="' + s + '"'));
  }

  // 4) JS 材質含透明 TPU 肩帶與即時皮膚綁定邏輯
  const js3d = read('js/meridian-3d.js');
  assert.match(js3d, /MODEL_URL = '\/meridian-data\/model\/meridian-white-bikini-v19\.glb'/);
  assert.match(js3d, /SKIN_BIND_URL = '\/meridian-data\/acupoints-3d-skin-v16\.json'/);
  assert.match(js3d, /bikini_clear_strap/);
  assert.match(js3d, /bikini_strap_ring/);
  assert.match(js3d, /primMesh\.getVertexPosition\(i0, _tv0\)/);
  assert.match(js3d, /model\.getWorldQuaternion\(_tqModelInv\)\.invert\(\)/);
  assert.match(js3d, /setOutfit,/);
  assert.match(js3d, /setPose: applySkeletonPose,/);
  assert.match(js3d, /setPosePreset:/);

  // 5) 皮膚綁定 JSON 涵蓋全部 165 穴／303 點位且結構合法
  const bind = JSON.parse(read('meridian-data/acupoints-3d-skin-v16.json'));
  const coords = JSON.parse(read('meridian-data/acupoints-3d.json'));
  assert.equal(bind.version, 16);
  assert.equal(bind.model, 'meridian-white-bikini-v19.glb');
  assert.equal(bind.pointCount, 165);
  assert.equal(bind.totalSites, 303);
  for (const pt of coords.points) {
    const arr = bind.bindings[pt.code];
    assert.ok(Array.isArray(arr) && arr.length === pt.pts.length, pt.code + ' site count matches');
    for (const rec of arr) {
      assert.equal(rec.length, 8);
      const [mi, i0, i1, i2, u, v, w] = rec;
      assert.ok(mi >= 0 && mi < bind.mats.length);
      assert.ok(i0 >= 0 && i1 >= 0 && i2 >= 0);
      assert.ok(Math.abs((u + v + w) - 1) < 0.002, pt.code + ' barycentric sums to 1');
    }
  }

});

/* ───────────── 養生功法：八段錦／易筋經／六字訣／五禽戲 ───────────── */

test('養生功法：#/qigong 開頁首，#/qigong/<功法>、#/baduanjin、#/yijinjing、#/liuzijue、#/wuqinxi 開養生功法並指出該套功法，與其他網址互不干擾', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  assert.deepEqual(mod.QIGONG_TABS, ['baduanjin', 'yijinjing', 'liuzijue', 'wuqinxi', 'zuoshi', 'mawangdui', 'shierduanjin']);
  assert.deepEqual(mod.QIGONG_LABEL, { baduanjin: '八段錦', yijinjing: '易筋經', liuzijue: '六字訣', wuqinxi: '五禽戲', zuoshi: '坐式八段錦', mawangdui: '馬王堆導引術', shierduanjin: '十二段錦' });
  for (const h of ['#/qigong', '#/qigong/', '#qigong']) {
    assert.equal(mod.qigongTabFromHash(h), 'qigong', h);
    assert.equal(mod.isQigongHash(h), true, h);
  }
  for (const set of ['baduanjin', 'yijinjing', 'liuzijue', 'wuqinxi', 'zuoshi', 'mawangdui', 'shierduanjin']) {
    for (const h of ['#/' + set, '#' + set, '#/qigong/' + set, '#/qigong/' + set + '/']) {
      assert.equal(mod.qigongTabFromHash(h), set, h);
      assert.equal(mod.isQigongHash(h), true, h);
    }
  }
  for (const h of ['', '#/', '#/rules', '#/LU1', '#/3d/LU1', '#/yijinjingx', '#/liuzijue/1', '#/qigongx', '#/qigong/other', '#/nerves', '#/wuqinxix', '#/wuqinxi/1', '#/qigong/wuqinxi/2', '#/zuoshix', '#/zuoshi/1', '#/qigong/zuoshi/2', '#/seated-baduanjinx', '#/qigong/seated-baduanjin/1', '#/mawangduix', '#/mawangdui/1', '#/qigong/mawangdui/2', '#/shierduanjinx', '#/shierduanjin/1', '#/qigong/shierduanjin/2']) {
    assert.equal(mod.qigongTabFromHash(h), null, h);
    assert.equal(mod.isQigongHash(h), false, h);
  }
  assert.equal(mod.isBaduanjinHash('#/yijinjing'), false);
  assert.equal(mod.isRulesHash('#/liuzijue'), false);
  assert.equal(mod.legacyTabMode('#/yijinjing', ''), null);
  assert.equal(mod.legacyTabMode('#/liuzijue', ''), null);
  assert.equal(mod.qigongTabFromHash('#/qigong/wuqinxi'), 'wuqinxi');
  assert.equal(mod.qigongTabFromHash('#/wuqinxi'), 'wuqinxi');
  assert.equal(mod.legacyTabMode('#/wuqinxi', ''), null);
  for (const h of ['#/qigong/zuoshi', '#/zuoshi', '#/zuoshi/', '#/qigong/seated-baduanjin', '#/seated-baduanjin', '#/QIGONG/Zuoshi']) {
    assert.equal(mod.qigongTabFromHash(h), 'zuoshi', h);
    assert.equal(mod.isQigongHash(h), true, h);
  }
  assert.equal(mod.legacyTabMode('#/zuoshi', ''), null);
  for (const h of ['#/mawangdui', '#/qigong/mawangdui', '#/mawangdui/', '#/QIGONG/Mawangdui']) assert.equal(mod.qigongTabFromHash(h), 'mawangdui', h);
  assert.equal(mod.legacyTabMode('#/mawangdui', ''), null);
  for (const h of ['#/shierduanjin', '#/qigong/shierduanjin', '#/shierduanjin/', '#/QIGONG/Shierduanjin']) assert.equal(mod.qigongTabFromHash(h), 'shierduanjin', h);
  assert.equal(mod.legacyTabMode('#/shierduanjin', ''), null);
});

test('養生功法：沒有八段錦／易筋經／六字訣／五禽戲子分頁列，四套功法同一頁由上往下排列，點上方養生功法開 #/qigong，右上角顯示養生功法', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  assert.doesNotMatch(html, /mer-qg-sub|data-qg-sub=/);
  assert.match(html, /易筋經/);
  assert.match(html, /六字訣/);
  assert.match(html, /養生功法/);
  for (const k of ['baduanjin', 'yijinjing', 'liuzijue', 'wuqinxi', 'zuoshi', 'mawangdui', 'shierduanjin']) assert.ok(html.includes('id="qigong-' + k + '"'), k);
  assert.ok(html.indexOf('id="qigong-wuqinxi"') < html.indexOf('id="qigong-zuoshi"'));
  assert.ok(html.indexOf('id="qigong-zuoshi"') < html.indexOf('id="qigong-mawangdui"'));
  assert.ok(html.indexOf('id="qigong-mawangdui"') < html.indexOf('id="qigong-shierduanjin"'));
  assert.ok(html.indexOf('id="qigong-baduanjin"') < html.indexOf('id="qigong-yijinjing"'));
  assert.ok(html.indexOf('id="qigong-yijinjing"') < html.indexOf('id="qigong-liuzijue"'));
  assert.ok(html.indexOf('id="qigong-liuzijue"') < html.indexOf('id="qigong-wuqinxi"'));
  assert.match(html, /data-yjj-form="12"/);
  assert.match(html, /data-lz-form="6"/);
  assert.match(html, /data-mer-baduanjin-view hidden aria-label="養生功法"/);
  assert.match(js, /enterBaduanjin\(qgTab\)/);
  assert.match(js, /win\.location\.hash = '#\/qigong';/);
  assert.match(js, /countEl\.textContent = '養生功法';/);
  assert.match(js, /doc\.title = '養生功法｜經絡穴位';/);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
  assert.match(read('meridian-sw.js'), /const MODEL_CACHE = 'meridian-model-v19';/);
  assert.doesNotMatch(html, /打卡/);
});

test('八段錦口訣：八條口訣都是往下跳到該式說明的按鈕，樣式有可點提示', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const css = read('css/meridian-pwa.css');
  const jumps = [...html.matchAll(/<button type="button" class="mer-bdj-jump" data-bdj-jump="([1-8])" aria-label="[^"]+，跳到動作說明">/g)].map((m) => m[1]);
  assert.deepEqual(jumps, ['1', '2', '3', '4', '5', '6', '7', '8']);
  assert.match(js, /closest\('\[data-bdj-jump\]'\)/);
  assert.match(js, /function jumpToBaduanjinForm\(form\)/);
  assert.match(css, /\.mer-bdj-card\[data-bdj-form\] \{ scroll-margin-top/);
  assert.match(css, /\.mer-bdj-jump-text \{[^}]*text-decoration: underline/);
});

function qgPanel(html, id, next) {
  const a = html.indexOf('data-qg-panel="' + id + '"');
  const b = next ? html.indexOf('data-qg-panel="' + next + '"') : html.indexOf('data-mer-3d-view');
  assert.ok(a >= 0 && b > a, id + ' 面板存在');
  return html.slice(a, b);
}

function assertQgMeridians(panel, cardAttr, cardCount) {
  const merName = new Map(data.meridians.map((m) => [m.id, m.full || m.name]));
  const cards = panel.split('<article class="mer-r-sec mer-bdj-card"').slice(1);
  assert.equal(cards.length, cardCount);
  const out = [];
  for (const card of cards) {
    assert.ok(card.includes(cardAttr), cardAttr);
    if (card.includes('mer-bdj-meridians')) {
      assert.ok(card.includes('<span class="mer-bdj-label">對應經絡</span>'), '對應經絡');
      assert.ok(!card.includes('關聯經絡'), '不再重複關聯經絡');
    } else {
      assert.ok(card.includes('關聯經絡'), '關聯經絡');
    }
    assert.ok(!card.includes('關聯穴位'), '不再列單點關聯穴位');
    assert.ok(!card.includes('data-qg-point=') && !card.includes('data-bdj-point='), '不再有單點穴位標籤');
    const chips = [...card.matchAll(/<a class="mer-bdj-chip mer-qg-mer" href="([^"]+)" data-qg-meridian="([^"]+)">([^<]+)<\/a>/g)];
    assert.ok(chips.length >= 1 && chips.length <= 2, '每張卡片 1～2 條關聯經絡，實際 ' + chips.length);
    for (const [, href, id, text] of chips) {
      assert.ok(merName.has(id), id + ' 不是 acupoints.json 的經絡代碼');
      assert.equal(href, '#/3d/m/' + id);
      assert.equal(text.trim(), id + ' ' + merName.get(id));
    }
    out.push(chips.map((c) => c[2]));
  }
  return out;
}

test('3D 姿勢：新增屈肘 0°–130° 與旋轉手臂 -90°–90°，自然／快捷姿勢會歸零，尺澤與曲澤改到肘橫紋正確位置', async () => {
  const mod = await loadPublicModule('meridian-3d.js');
  assert.deepEqual(mod.POSE_LIMITS.elbowFlex, { min: 0, max: 130, default: 0, label: '屈肘' });
  assert.deepEqual(mod.POSE_LIMITS.armRotate, { min: -90, max: 90, default: 0, label: '旋轉手臂' });
  for (const id of ['neutral', 'arms', 'legs', 'open']) {
    assert.equal(mod.POSE_PRESETS[id].elbowFlex, 0, id + ' 屈肘歸零');
    assert.equal(mod.POSE_PRESETS[id].armRotate, 0, id + ' 旋轉手臂歸零');
  }
  assert.deepEqual(
    mod.clampPoseState({ elbowFlex: 200, armRotate: -200 }),
    { armRaise: 0, armForward: 0, legSpread: 0, kneeBend: 0, elbowFlex: 130, armRotate: -90 }
  );
  assert.equal(mod.clampPoseState({ elbowFlex: -10, armRotate: 120 }).elbowFlex, 0);
  assert.equal(mod.clampPoseState({ elbowFlex: -10, armRotate: 120 }).armRotate, 90);
  assert.equal(mod.clampPoseState({ elbowFlex: 80, armRotate: 45 }).elbowFlex, 80);

  const html = read('meridian.html');
  assert.match(html, /<span>屈肘<\/span><input type="range" min="0" max="130" step="1" value="0" data-mer-3d-pose-slider="elbowFlex"/);
  assert.match(html, /<span>旋轉手臂<\/span><input type="range" min="-90" max="90" step="1" value="0" data-mer-3d-pose-slider="armRotate"/);
  assert.match(html, /內旋 ← 0° → 外旋/);

  const js3d = read('js/meridian-3d.js');
  assert.match(js3d, /applyElbowFlex\(poseState\.elbowFlex \* deg\)/);
  assert.match(js3d, /applyArmRotate\(poseState\.armRotate \* deg\)/);
  assert.match(js3d, /rotateBoneByWorldQuat\('lowerarm_' \+ side, _tq1\)/);
  // 前方為 -Z：屈肘取負號，前臂才會往身體前方彎，而不是往背後反折
  assert.match(js3d, /_tq1\.setFromAxisAngle\(_boneAxis, -flexRad\)/);
  assert.match(js3d, /rotateBoneByWorldQuat\('upperarm_' \+ side, _tq1\)/);

  // 尺澤在肱二頭肌腱橈側（靠曲池）、曲澤在肌腱尺側（靠少海），兩者左右對稱且仍貼在皮膚上
  const coords = JSON.parse(read('meridian-data/acupoints-3d.json'));
  const by = Object.fromEntries(coords.points.map((p) => [p.code, p.pts]));
  assert.deepEqual(by.LU5[0].slice(0, 3), [0.22, 1.072, -0.0535]);
  assert.deepEqual(by.LU5[1].slice(0, 3), [-0.22, 1.072, -0.0535]);
  assert.deepEqual(by.PC3[0].slice(0, 3), [0.202, 1.072, -0.054]);
  assert.deepEqual(by.PC3[1].slice(0, 3), [-0.202, 1.072, -0.054]);
  const order = ['LI11', 'LU5', 'PC3', 'HT3'].map((c) => by[c][0][0]);
  for (let i = 1; i < order.length; i++) assert.ok(order[i - 1] > order[i], '肘橫紋由橈側到尺側：曲池、尺澤、曲澤、少海');
  assert.ok(by.LU5[0][0] - by.PC3[0][0] > 0.008, '尺澤與曲澤分居肌腱兩側');
  assert.ok(by.PC3[0][0] - by.HT3[0][0] > 0.015, '曲澤與少海保持距離');
  assert.ok(by.LI11[0][0] - by.LU5[0][0] > 0.008, '尺澤在曲池內側');

  const bind = JSON.parse(read('meridian-data/acupoints-3d-skin-v16.json'));
  assert.deepEqual(bind.bindings.LU5[0].slice(1, 4), [55430, 33339, 5118]);
  assert.deepEqual(bind.bindings.PC3[0].slice(1, 4), [33338, 37624, 56076]);
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
  assert.match(read('meridian-sw.js'), /MODEL_CACHE = 'meridian-model-v19'/);
});

test('OKI-738 預設進 3D：上方分頁為 3D／經絡規則／養生功法，移除清單／3D 切換與穴位分頁', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  assert.match(html, /data-mer-shell data-mode="3d"/);
  assert.match(html, /<section class="mer-3d-view" data-mer-3d-view aria-label/, '3D 畫面預設顯示');
  assert.match(html, /<section class="mer-list-view" data-mer-list-view hidden>/, '舊清單畫面預設隱藏');
  assert.doesNotMatch(html, /mer-dim-switch|data-mer-list-toggle|data-mer-3d-toggle|data-mer-mode="points"/);
  const tabs = html.slice(html.indexOf('<div class="mer-mode" role="tablist"'), html.indexOf('</div>', html.indexOf('<div class="mer-mode" role="tablist"')));
  assert.deepEqual([...tabs.matchAll(/<button[^>]*>([^<]+)<\/button>/g)].map((m) => m[1]), ['3D', '經絡規則', '養生功法']);
  assert.doesNotMatch(read('css/meridian-pwa.css'), /\.mer-home/, '左上「◀ 首頁」樣式已移除');
  assert.match(read('css/meridian-pwa.css'), /\.mer-top \{[^}]*grid-template-columns: 1fr auto 1fr;/, '左右等寬，標題置中');
  assert.match(read('css/meridian-pwa.css'), /\.mer-top-right \{ justify-self: end; \}/, '「共 N 穴」靠右');
  // 沒有 hash、#/、#/list、舊分頁與未知網址都落到 3D
  assert.equal(mod.isLegacyListHash('#/list'), true);
  assert.equal(mod.isLegacyListHash('#/rules'), false);
  const route = js.slice(js.indexOf('function route() {'));
  const tail = route.slice(route.indexOf('// 預設畫面是 3D'));
  assert.match(tail, /view3d\.hidden = false;\s*setMode\('3d'\);\s*enter3d\(null\);/);
  assert.doesNotMatch(js, /listView\.hidden = false;/, '清單畫面不再顯示');
  assert.match(read('meridian-sw.js'), /meridian-v86-/);
  assert.match(read('meridian-sw.js'), /const MODEL_CACHE = 'meridian-model-v19';/);
});

test('OKI-738 深連結：#/3d/p/代碼、#/p/代碼、#/m/經絡 與 #/qigong 都能正確解析', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const js = read('js/meridian-pwa.js');
  assert.match(js, /const m = \/\^#\\\/3d\\\/\(\?:p\\\/\)\?\(\[\^\/\?#\]\+\)\\\/\?\$\/i\.exec/);
  const re = /^#\/3d\/(?:p\/)?([^/?#]+)\/?$/i;
  assert.equal(re.exec('#/3d/p/LU5')[1], 'LU5');
  assert.equal(re.exec('#/3d/LU5')[1], 'LU5');
  assert.equal(re.exec('#/3d/m/LU'), null, '經絡網址不當成穴位代碼');
  assert.match(js, /const mm = \/\^m\\\/\(\[A-Za-z\]\+\)\\\/\?\$\/\.exec\(h\);[\s\S]*?'#\/3d\/m\/' \+ id/);
  assert.match(js, /const m = \/\^\(\?:point\|p\)\\\/\(\.\+\)\$\/i\.exec\(h\);/);
  assert.equal(mod.qigongTabFromHash('#/qigong'), 'qigong');
  assert.equal(mod.isQigongHash('#/qigong'), true);
});

test('OKI-738 3D 搜尋：代碼、穴名、症狀、定位都能找到，結果依代碼／穴名優先排序', async () => {
  const mod = await loadPublicModule('meridian-pwa.js');
  const pts = data.points;
  assert.equal(mod.search3dPoints(pts, 'LU5')[0].code, 'LU5');
  assert.equal(mod.search3dPoints(pts, 'lu5')[0].code, 'LU5');
  assert.equal(mod.search3dPoints(pts, '尺澤')[0].code, 'LU5');
  assert.equal(mod.search3dPoints(pts, '合谷')[0].code, 'LI4');
  const head = mod.search3dPoints(pts, '頭痛').map((p) => p.code);
  assert.ok(head.length > 3, '頭痛有多個結果');
  for (const c of head) {
    const p = pts.find((x) => x.code === c);
    assert.ok(mod.normalize([p.name, p.fx, p.loc, p.meridian].join('|')).includes('頭痛'), c);
  }
  assert.ok(mod.search3dPoints(pts, '咳嗽').length > 0);
  assert.ok(mod.search3dPoints(pts, '肘紋').some((p) => p.code === 'LU5'), '定位「肘紋」可找到尺澤');
  assert.equal(mod.search3dPoints(pts, '').length, 0);
  assert.equal(mod.search3dPoints(pts, '完全不存在xyz').length, 0);
  assert.ok(mod.search3dPoints(pts, '痛', 5).length <= 5);
  const html = read('meridian.html');
  const box = html.slice(html.indexOf('data-mer-3d-search-box'), html.indexOf('data-mer-3d-edge-rail'));
  assert.match(box, /data-mer-3d-search /);
  assert.match(box, /data-mer-3d-search-clear aria-label="清除搜尋" hidden>×</);
  assert.match(box, /data-mer-3d-search-results[^>]*hidden/);
  const js = read('js/meridian-pwa.js');
  assert.match(js, /function pick3dSearchResult\(code\) \{[\s\S]*?close3dSearch\(true\);[\s\S]*?show3dCard\(code\);[\s\S]*?viewer3d\.focusCode\(code, \{ syncMeridian: false \}\);/);
});

test('OKI-738 回到頂部：長頁往下捲超過 240px 顯示浮動 ↑，3D 不顯示，點了平滑捲回頂端', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const css = read('css/meridian-pwa.css');
  assert.match(html, /<button type="button" class="mer-to-top" data-mer-to-top aria-label="回到頂部"[^>]*hidden>↑<\/button>/);
  assert.ok(html.indexOf('data-mer-to-top') < html.indexOf('<footer class="mer-foot">'));
  assert.match(js, /toTopBtn\.hidden = !\(el && el\.scrollTop > 240\);/);
  assert.match(js, /function activeScrollEl\(\) \{\s*if \(view3d && !view3d\.hidden\) return null;/);
  assert.match(js, /behavior: reduceMotion\(\) \? 'auto' : 'smooth'/);
  const rule = css.match(/\.mer-to-top \{[^}]*\}/)[0];
  assert.match(rule, /position: fixed;/);
  assert.match(rule, /bottom: calc\(env\(safe-area-inset-bottom, 0px\) \+ 3\.1rem\);/);
});

test('OKI-738 經絡規則底部不再重複「僅供學習參考」，養生功法與底部狀態列保留', () => {
  const html = read('meridian.html');
  const rules = html.slice(html.indexOf('data-mer-rules-view'), html.indexOf('data-mer-baduanjin-view'));
  assert.ok(!rules.includes('僅供學習參考'), '經絡規則內容區不再重複免責文字');
  assert.equal((html.match(/<p class="mer-r-note">僅供學習參考，身體不適請就醫<\/p>/g) || []).length, 0, '八段錦內容區也不再重複免責文字');
  assert.match(html, /<span class="mer-note">僅供學習參考，身體不適請就醫<\/span>/);
});

test('OKI-738 服裝面板：外罩、不透明度與素材標示收進「服裝」浮動面板，預設收合，與姿勢面板互斥', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  assert.match(html, /data-mer-3d-pose-toggle aria-expanded="false" aria-controls="mer-3d-pose-panel"[^>]*>姿勢<\/button>\s*<button type="button" class="mer-3d-edge-btn" data-mer-3d-outfit-toggle aria-expanded="false" aria-controls="mer-3d-outfit-panel"[^>]*>服裝<\/button>/);
  assert.match(html, /id="mer-3d-outfit-panel" data-mer-3d-outfit-panel hidden/);
  const stage = html.slice(html.indexOf('data-mer-3d-stage'), html.indexOf('</section>', html.indexOf('data-mer-3d-stage')));
  for (const k of ['data-mer-3d-outfit="dress"', 'data-mer-3d-opacity', 'data-mer-3d-op-preset="0"', 'mer-3d-credit']) assert.ok(stage.includes(k), k + ' 在 3D 舞台內的服裝面板');
  assert.match(html, /data-mer-3d-outfit-close aria-label="收合服裝面板"/);
  assert.match(js, /function setPosePanelOpen\(open\) \{[\s\S]*?if \(open\) setOutfitPanelOpen\(false\);/);
  assert.match(js, /outfitToggleBtn3d\.addEventListener\('click', \(\) => \{[\s\S]*?if \(open\) setPosePanelOpen\(false\);\s*setOutfitPanelOpen\(open\);/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-3d-view \{\s*display: grid;\s*grid-template-rows: auto minmax\(0, 1fr\);/);
});

/* ── OKI-751：3D 控制區改版（上方單列經絡＋搜尋，視角／圖層／姿勢／服裝為 3D 右上邊緣半透明浮動鍵） ── */
test('OKI-751 上方只留一列：經絡下拉＋搜尋切換鍵，沒有獨立搜尋列與橫向按鈕列', () => {
  const html = read('meridian.html');
  const css = read('css/meridian-pwa.css');
  const view = html.slice(html.indexOf('<section class="mer-3d-view"'), html.indexOf('data-mer-3d-stage'));
  assert.match(view, /class="mer-3d-bar mer-3d-toprow" data-mer-3d-toprow/);
  assert.match(view, /<select class="mer-3d-select" data-mer-3d-meridian[\s\S]*?<button type="button" class="mer-3d-search-toggle" data-mer-3d-search-toggle aria-label="搜尋穴位" aria-expanded="false"/);
  assert.ok(!view.includes('data-mer-3d-search '), '搜尋框不再常駐於上方');
  assert.ok(!html.includes('mer-3d-angles'), '橫向按鈕列已移除');
  assert.equal((view.match(/<button/g) || []).length, 1, '上方單列只有搜尋切換鍵');
  assert.match(css, /\.mer-3d-view \{\s*display: grid;\s*grid-template-rows: auto minmax\(0, 1fr\);/);
  assert.match(css, /\.mer-3d-toprow \.mer-3d-select \{[^}]*flex: 1 1 auto;[^}]*min-width: 0;/);
  const overlay = html.slice(html.indexOf('data-mer-3d-search-box'), html.indexOf('data-mer-3d-edge-rail'));
  assert.match(html, /class="mer-3d-search mer-3d-search-overlay" id="mer-3d-search-box" data-mer-3d-search-box hidden/, '搜尋浮層預設收合');
  assert.ok(html.indexOf('data-mer-3d-stage') < html.indexOf('data-mer-3d-search-box'), '搜尋浮層位於 3D 舞台內');
  assert.match(overlay, /data-mer-3d-search /);
  assert.match(overlay, /data-mer-3d-search-results/);
  assert.match(overlay, /data-mer-3d-search-close aria-label="關閉搜尋">×</);
});

test('OKI-751 右側 4 顆半透明浮動鍵：視角／圖層／姿勢／服裝，頭髮收進服裝面板', () => {
  const html = read('meridian.html');
  const css = read('css/meridian-pwa.css');
  const rail = html.slice(html.indexOf('data-mer-3d-edge-rail'), html.indexOf('</div>', html.indexOf('data-mer-3d-edge-rail')));
  const order = ['data-mer-3d-view-toggle', 'data-mer-3d-layers-toggle', 'data-mer-3d-pose-toggle', 'data-mer-3d-outfit-toggle'].map((k) => rail.indexOf(k));
  assert.ok(order.every((i) => i >= 0) && order.every((v, i) => i === 0 || v > order[i - 1]), '浮動鍵順序：視角、圖層、姿勢、服裝');
  assert.equal((rail.match(/<button/g) || []).length, 4);
  for (const t of ['視角', '圖層', '姿勢', '服裝']) assert.ok(rail.includes('>' + t + '</button>'), t);
  assert.ok(!rail.includes('data-mer-3d-hair'), '頭髮不再是獨立按鈕');
  const outfit = html.slice(html.indexOf('data-mer-3d-outfit-panel'), html.indexOf('data-mer-3d-layers-panel'));
  assert.match(outfit, /<span class="mer-3d-outfit-label">頭髮<\/span>[\s\S]*?data-mer-3d-hair data-mer-3d-hair-toggle aria-pressed="true"[^>]*>開<\/button>/);
  assert.equal((html.match(/data-mer-3d-hair-toggle/g) || []).length, 1);
  const btn = css.match(/\.mer-3d-edge-btn \{[^}]*\}/)[0];
  assert.match(btn, /background: rgba\(10, 16, 28, 0\.72\);/);
  assert.match(btn, /backdrop-filter: blur\(6px\);/);
  assert.match(btn, /min-height: 36px;/);
  const railCss = css.match(/\.mer-3d-edge-rail \{[^}]*\}/)[0];
  assert.match(railCss, /position: absolute;/);
  assert.match(railCss, /right: 0\.45rem;/);
  assert.match(railCss, /top: 0\.45rem;/);
  assert.match(railCss, /flex-direction: column;/);
});

test('OKI-751 視角浮動面板含 6 個預設視角，選了就自動收合', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  assert.match(html, /id="mer-3d-view-panel" data-mer-3d-view-panel hidden/);
  const panel = html.slice(html.indexOf('data-mer-3d-view-panel hidden'), html.indexOf('data-mer-3d-pose-panel'));
  for (const v of ['full', 'front', 'back', 'left', 'right', 'head']) {
    assert.match(panel, new RegExp('data-mer-3d-preset="' + v + '" data-mer-3d-view="' + v + '"'));
  }
  assert.match(panel, /data-mer-3d-view-close aria-label="收合視角面板"/);
  assert.match(js, /viewer3d\.setPreset\(pBtn\.getAttribute\('data-mer-3d-preset'\)\);[\s\S]*?setViewPanelOpen\(false\);/);
});

test('OKI-751 四個浮動面板互斥，打開搜尋浮層也會收合面板；選搜尋結果後收合浮層', () => {
  const js = read('js/meridian-pwa.js');
  const fn = (name) => { const a = js.indexOf('function ' + name + '(open) {'); assert.ok(a >= 0, name); return js.slice(a, js.indexOf('\n  }', a)); };
  const view = fn('setViewPanelOpen');
  for (const c of ['setLayersPanelOpen(false)', 'setOutfitPanelOpen(false)', 'setPosePanelOpen(false)', 'set3dSearchOpen(false)']) assert.ok(view.includes(c), '視角打開時 ' + c);
  const search = fn('set3dSearchOpen');
  for (const c of ['setLayersPanelOpen(false)', 'setOutfitPanelOpen(false)', 'setPosePanelOpen(false)', 'setViewPanelOpen(false)']) assert.ok(search.includes(c), '搜尋打開時 ' + c);
  for (const name of ['setLayersPanelOpen', 'setOutfitPanelOpen', 'setPosePanelOpen']) {
    const body = fn(name);
    assert.ok(body.includes('setViewPanelOpen(false)'), name + ' 打開時收合視角面板');
    assert.ok(body.includes('set3dSearchOpen(false)'), name + ' 打開時收合搜尋浮層');
  }
  assert.match(js, /function pick3dSearchResult\(code\) \{[\s\S]*?set3dSearchOpen\(false\);[\s\S]*?show3dCard\(code\);/);
  assert.match(js, /search3dToggle\.addEventListener\('click'/);
});

test('曲澤在肘橫紋上介於尺澤與少海之間，並落在肱二頭肌腱尺側；少府留在掌面，少衝在小指橈側指甲旁', () => {
  const coords = JSON.parse(read('meridian-data/acupoints-3d.json'));
  const by = Object.fromEntries(coords.points.map((p) => [p.code, p.pts]));
  for (const side of [0, 1]) {
    const sign = side === 0 ? 1 : -1;
    const lu5 = by.LU5[side][0] * sign;
    const pc3 = by.PC3[side][0] * sign;
    const ht3 = by.HT3[side][0] * sign;
    assert.ok(lu5 > pc3 && pc3 > ht3, '曲澤在尺澤與少海之間');
    assert.ok(pc3 < 0.205, '曲澤在肱二頭肌腱遠端尺側緣的尺側');
    assert.ok(Math.abs(by.PC3[side][1] - 1.072) < 0.002, '曲澤仍在肘橫紋');
  }
  const ht = coords.meridians.find((m) => m.id === 'HT');
  assert.deepEqual(ht.paths, [['HT3', 'HT7', 'HT8', 'HTW1', 'HTW2', 'HTW3', 'HT9']]);
  const bind = JSON.parse(read('meridian-data/acupoints-3d-skin-v16.json'));
  assert.ok(bind.bindings.HTW1 && bind.bindings.HTW2 && bind.bindings.HTW3, '少府到少衝有貼膚導引點');
  assert.deepEqual(bind.bindings.HT8[0].slice(1, 4), [21254, 29345, 55704]);
  assert.deepEqual(bind.bindings.HT9[0].slice(1, 4), [37207, 29084, 3840]);
  assert.match(read('js/meridian-3d.js'), /\['PCW1', 'PCW2', 'HTW1', 'HTW2', 'HTW3'\]/);
});

// 讀 GLB 的關節權重，用骨頭名稱（不是畫面位置）判斷穴位綁在哪一根手指。
function readGlbSkin(rel) {
  const buf = readFileSync(join(publicRoot, rel));
  const jsonLen = buf.readUInt32LE(12);
  const g = JSON.parse(buf.subarray(20, 20 + jsonLen).toString('utf8'));
  const bin = buf.subarray(20 + jsonLen + 8);
  const CT = { 5121: [Uint8Array, 1], 5123: [Uint16Array, 2], 5126: [Float32Array, 4] };
  const NC = { SCALAR: 1, VEC3: 3, VEC4: 4 };
  const acc = (i) => {
    const a = g.accessors[i];
    const bv = g.bufferViews[a.bufferView];
    const [T, sz] = CT[a.componentType];
    const n = NC[a.type];
    const start = (bv.byteOffset || 0) + (a.byteOffset || 0);
    const out = new T(a.count * n);
    const stride = bv.byteStride || sz * n;
    for (let k = 0; k < a.count; k++) for (let c = 0; c < n; c++) {
      const off = start + k * stride + c * sz;
      out[k * n + c] = T === Float32Array ? bin.readFloatLE(off) : T === Uint16Array ? bin.readUInt16LE(off) : bin.readUInt8(off);
    }
    return out;
  };
  const node = g.nodes.find((nd) => nd.name === 'Human');
  const prim = g.meshes[node.mesh].primitives.find((pr) => g.materials[pr.material].name === 'Human.body');
  const joints = g.skins[0].joints.map((j) => g.nodes[j].name);
  return { J: acc(prim.attributes.JOINTS_0), W: acc(prim.attributes.WEIGHTS_0), joints };
}

test('少衝與少澤綁在小指遠端兩側，分居小指橈側與尺側指甲旁', () => {
  const skin = readGlbSkin('meridian-data/model/meridian-white-bikini-v19.glb');
  const bind = JSON.parse(read('meridian-data/acupoints-3d-skin-v16.json'));
  const coords = JSON.parse(read('meridian-data/acupoints-3d.json'));
  const by = Object.fromEntries(coords.points.map((p) => [p.code, p.pts]));
  const boneWeights = (rec) => {
    const [, i0, i1, i2, u, v, w] = rec;
    const out = {};
    for (const [vi, bw] of [[i0, u], [i1, v], [i2, w]]) {
      for (let c = 0; c < 4; c++) {
        const name = skin.joints[skin.J[vi * 4 + c]];
        out[name] = (out[name] || 0) + skin.W[vi * 4 + c] * bw;
      }
    }
    return out;
  };
  for (const side of [0, 1]) {
    const sfx = side === 0 ? '_l' : '_r';
    for (const code of ['HT9', 'SI1']) {
      const w = boneWeights(bind.bindings[code][side]);
      // 模型骨架中名為 middle_* 的指骨其實是小指（最短、最靠尺側的那根）
      const little = ['middle_01', 'middle_02', 'middle_03'].reduce((a, b) => a + (w[b + sfx] || 0), 0);
      const distal = ['middle_02', 'middle_03'].reduce((a, b) => a + (w[b + sfx] || 0), 0);
      assert.ok(little > 0.9, code + ' 綁在小指上 ' + JSON.stringify(w));
      assert.ok(distal > 0.6, code + ' 綁在小指遠端 ' + JSON.stringify(w));
    }
    // 小指橈側朝無名指（z 較小），尺側朝外（z 較大）：少衝在橈側，少澤在尺側
    assert.ok(by.HT9[side][2] < by.SI1[side][2] - 0.004, '少衝在小指橈側、少澤在尺側');
    assert.ok(by.HT9[side][5] < 0 && by.SI1[side][5] > 0, '少衝法線偏橈側、少澤法線偏尺側');
    assert.ok(Math.abs(by.HT9[side][1] - by.SI1[side][1]) < 0.003, '少衝與少澤同在指甲旁高度');
  }
  // 少府不動
  assert.deepEqual(bind.bindings.HT8[0].slice(1, 4), [21254, 29345, 55704]);
  assert.deepEqual(by.HT8[0].slice(0, 3), [0.2397, 0.798, -0.006]);
});

test('心經少府到少衝的導引點左右兩側都綁在真實三角形上，且左右對稱', () => {
  const buf = readFileSync(join(publicRoot, 'meridian-data/model/meridian-white-bikini-v19.glb'));
  const jsonLen = buf.readUInt32LE(12);
  const g = JSON.parse(buf.subarray(20, 20 + jsonLen).toString('utf8'));
  const bin = buf.subarray(20 + jsonLen + 8);
  const node = g.nodes.find((nd) => nd.name === 'Human');
  const prim = g.meshes[node.mesh].primitives.find((pr) => g.materials[pr.material].name === 'Human.body');
  const ia = g.accessors[prim.indices];
  const ibv = g.bufferViews[ia.bufferView];
  const start = (ibv.byteOffset || 0) + (ia.byteOffset || 0);
  const tris = new Set();
  for (let k = 0; k < ia.count; k += 3) {
    const t = [0, 1, 2].map((c) => ia.componentType === 5125 ? bin.readUInt32LE(start + (k + c) * 4) : bin.readUInt16LE(start + (k + c) * 2));
    tris.add(t.sort((a, b) => a - b).join(','));
  }
  const bind = JSON.parse(read('meridian-data/acupoints-3d-skin-v16.json'));
  for (const code of ['HTW1', 'HTW2', 'HTW3']) {
    for (const side of [0, 1]) {
      const key = bind.bindings[code][side].slice(1, 4).sort((a, b) => a - b).join(',');
      assert.ok(tris.has(key), code + ' 第 ' + side + ' 側綁定的三個頂點必須是同一個三角形');
    }
  }
});
