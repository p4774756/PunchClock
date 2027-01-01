import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

const mod = await loadPublicModule('meridian-3d.js');

test('外罩顏色：8 種流行色，預設象牙白', () => {
  assert.deepEqual(mod.COVERUP_COLORS.map((c) => c.label), ['象牙白', '燕麥杏', '乾燥玫瑰', '鼠尾草綠', '霧霾藍', '焦糖摩卡', '酒紅', '炭黑']);
  assert.equal(mod.DEFAULT_COVERUP_COLOR, 'ivory');
  assert.equal(mod.COVERUP_COLORS[0].hex, '#f6f1ea');
  for (const c of mod.COVERUP_COLORS) assert.match(c.hex, /^#[0-9a-f]{6}$/);
});

test('內衣褲：7 種顏色與 4 種材質，預設純白柔棉', () => {
  assert.deepEqual(mod.UNDERWEAR_COLORS.map((c) => c.label), ['純白', '裸膚', '柔霧粉', '霧藍', '酒紅', '墨綠', '曜石黑']);
  assert.deepEqual(mod.UNDERWEAR_FABRICS.map((f) => f.label), ['柔棉', '絲緞', '蕾絲', '羅紋']);
  assert.equal(mod.DEFAULT_UNDERWEAR_COLOR, 'white');
  assert.equal(mod.DEFAULT_UNDERWEAR_FABRIC, 'cotton');
});

test('無效或舊的儲存值回到預設', () => {
  for (const bad of [null, undefined, '', 'silk', 'IVORY', 3, {}, '"><x']) {
    assert.equal(mod.normalizeCoverupColor(bad), 'ivory');
    assert.equal(mod.normalizeUnderwearColor(bad), 'white');
    assert.equal(mod.normalizeUnderwearFabric(bad), 'cotton');
  }
  assert.equal(mod.normalizeCoverupColor('sage'), 'sage');
  assert.equal(mod.normalizeUnderwearColor('black'), 'black');
  assert.equal(mod.normalizeUnderwearFabric('lace'), 'lace');
});

test('localStorage 讀寫：正常值保留，無效值與無法存取時回到預設', () => {
  const data = new Map([
    ['meridian-coverup-color', 'wine'],
    ['meridian-underwear-color', 'green'],
    ['meridian-underwear-fabric', 'rib'],
  ]);
  const store = { getItem: (k) => (data.has(k) ? data.get(k) : null), setItem: (k, v) => data.set(k, v) };
  assert.deepEqual(mod.readOutfitStylePrefs(store), { coverupColor: 'wine', underwearColor: 'green', underwearFabric: 'rib', underwearStyle: 'classic' });
  data.set('meridian-coverup-color', 'neon');
  data.set('meridian-underwear-fabric', 'latex');
  assert.deepEqual(mod.readOutfitStylePrefs(store), { coverupColor: 'ivory', underwearColor: 'green', underwearFabric: 'cotton', underwearStyle: 'classic' });
  mod.writeOutfitStylePref(store, 'meridian-underwear-color', 'pink');
  assert.equal(data.get('meridian-underwear-color'), 'pink');
  const broken = { getItem: () => { throw new Error('denied'); }, setItem: () => { throw new Error('denied'); } };
  assert.deepEqual(mod.readOutfitStylePrefs(broken), { coverupColor: 'ivory', underwearColor: 'white', underwearFabric: 'cotton', underwearStyle: 'classic' });
  assert.doesNotThrow(() => mod.writeOutfitStylePref(broken, 'meridian-coverup-color', 'rose'));
  assert.deepEqual(mod.readOutfitStylePrefs(null), { coverupColor: 'ivory', underwearColor: 'white', underwearFabric: 'cotton', underwearStyle: 'classic' });
});

test('服裝面板：外罩顏色、內衣褲材質與顏色都在面板內，色票有 title 與 aria-label', () => {
  const html = read('meridian.html');
  const panel = html.slice(html.indexOf('data-mer-3d-outfit-panel'), html.indexOf('data-mer-3d-loading'));
  for (const c of mod.COVERUP_COLORS) {
    assert.ok(panel.includes('data-mer-3d-cover-color="' + c.id + '"'), c.id);
    assert.ok(panel.includes('aria-label="外罩顏色：' + c.label + '"'), c.label);
    assert.ok(panel.includes('style="--sw:' + c.hex + '"'), c.hex);
  }
  for (const c of mod.UNDERWEAR_COLORS) {
    assert.ok(panel.includes('data-mer-3d-uw-color="' + c.id + '"'), c.id);
    assert.ok(panel.includes('aria-label="內衣褲顏色：' + c.label + '"'), c.label);
  }
  for (const f of mod.UNDERWEAR_FABRICS) assert.ok(panel.includes('data-mer-3d-uw-fabric="' + f.id + '"'), f.id);
  assert.equal((panel.match(/data-mer-3d-cover-color="/g) || []).length, 8);
  assert.equal((panel.match(/data-mer-3d-uw-color="/g) || []).length, 7);
  assert.ok(panel.includes('mer-3d-credit'), '素材標示仍在服裝面板內');
  assert.ok(panel.indexOf('>外罩顏色<') < panel.indexOf('>外罩不透明度<'));
  assert.ok(panel.indexOf('內衣褲材質') < panel.indexOf('內衣褲顏色'));
  assert.ok(panel.indexOf('內衣褲顏色') < panel.indexOf('mer-3d-credit'));
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-3d-swatch\.is-on/);
  assert.match(css, /\.mer-3d-outfit-panel \{[^}]*max-height: calc\(100% - 0\.9rem\);[^}]*overflow-y: auto;/);
});

test('前端會記住並套用服裝顏色與內衣褲選擇，透明肩帶不換色', () => {
  const pwa = read('js/meridian-pwa.js');
  for (const k of ['meridian-coverup-color', 'meridian-underwear-color', 'meridian-underwear-fabric']) assert.ok(pwa.includes(k), k);
  assert.match(pwa, /applyOutfitStyleToViewer3d\(\);/);
  assert.match(pwa, /viewer3d\.setCoverupColor\(/);
  assert.match(pwa, /viewer3d\.setUnderwearFabric\(/);
  const js = read('js/meridian-3d.js');
  assert.match(js, /bikini_\(top\|bottom\)/);
  assert.match(js, /const MODEL_URL = '\/meridian-data\/model\/meridian-white-bikini-v19\.glb';/);
  assert.match(read('meridian-sw.js'), /meridian-v93-/);
  assert.match(read('meridian-sw.js'), /const MODEL_CACHE = 'meridian-model-v19';/);
});

function readGlbJson(p) {
  const buf = readFileSync(join(publicRoot, p));
  const len = buf.readUInt32LE(12);
  return JSON.parse(buf.subarray(20, 20 + len).toString('utf8'));
}

test('內衣褲造型：經典款、細帶三角、運動款、平口抹胸，預設經典款', () => {
  assert.deepEqual(mod.UNDERWEAR_STYLES.map((s) => s.id), ['classic', 'triangle', 'sport', 'bandeau']);
  assert.deepEqual(mod.UNDERWEAR_STYLES.map((s) => s.label), ['經典款', '細帶三角', '運動款', '平口抹胸']);
  assert.equal(mod.DEFAULT_UNDERWEAR_STYLE, 'classic');
  assert.deepEqual(mod.UNDERWEAR_STYLES.map((s) => s.straps), [true, true, false, false]);
  for (const bad of [null, undefined, '', 'Classic', 'bikini', 2, {}]) assert.equal(mod.normalizeUnderwearStyle(bad), 'classic');
  assert.equal(mod.normalizeUnderwearStyle('bandeau'), 'bandeau');
  assert.equal(mod.underwearStyleOfMesh('Human.bikini_top'), 'classic');
  assert.equal(mod.underwearStyleOfMesh('Human.bikini_bottom'), 'classic');
  assert.equal(mod.underwearStyleOfMesh('Human.bikini_top_triangle'), 'triangle');
  assert.equal(mod.underwearStyleOfMesh('Human.bikini_bottom_sport'), 'sport');
  assert.equal(mod.underwearStyleOfMesh('Human.bikini_top_bandeau'), 'bandeau');
  assert.equal(mod.underwearStyleOfMesh('Human.bikini_straps'), null);
  assert.equal(mod.underwearStyleOfMesh('Human.bikini_hardware'), null);
});

test('內衣褲造型記住在 localStorage，與顏色、材質分開保存', () => {
  assert.equal(mod.OUTFIT_STYLE_STORAGE_KEYS.underwearStyle, 'meridian-underwear-style');
  const data = new Map([['meridian-underwear-style', 'sport'], ['meridian-underwear-fabric', 'lace']]);
  const store = { getItem: (k) => (data.has(k) ? data.get(k) : null), setItem: (k, v) => data.set(k, v) };
  assert.deepEqual(mod.readOutfitStylePrefs(store), { coverupColor: 'ivory', underwearColor: 'white', underwearFabric: 'lace', underwearStyle: 'sport' });
  data.set('meridian-underwear-style', 'thong');
  assert.equal(mod.readOutfitStylePrefs(store).underwearStyle, 'classic');
  const pwa = read('js/meridian-pwa.js');
  assert.ok(pwa.includes("underwearStyle: 'meridian-underwear-style'"));
  assert.match(pwa, /data-mer-3d-uw-style/);
  assert.match(pwa, /viewer3d\.setUnderwearStyle\(/);
});

test('服裝面板：內衣褲造型選項排在內衣褲材質上方，四款都有按鈕', () => {
  const html = read('meridian.html');
  const panel = html.slice(html.indexOf('data-mer-3d-outfit-panel'), html.indexOf('data-mer-3d-loading'));
  for (const s of mod.UNDERWEAR_STYLES) {
    assert.ok(panel.includes('data-mer-3d-uw-style="' + s.id + '"'), s.id);
    assert.ok(panel.includes('>' + s.label + '</button>'), s.label);
  }
  assert.equal((panel.match(/data-mer-3d-uw-style="/g) || []).length, 4);
  assert.ok(panel.indexOf('內衣褲造型') < panel.indexOf('內衣褲材質'));
  assert.ok(panel.indexOf('內衣褲材質') < panel.indexOf('內衣褲顏色'));
  for (const f of mod.UNDERWEAR_FABRICS) assert.ok(panel.includes('data-mer-3d-uw-fabric="' + f.id + '"'), f.id);
});

test('v19 模型含三款新的內衣褲網格，沿用綁定與內衣褲材質，舊 v17、v18 模型已移除', () => {
  const g = readGlbJson('meridian-data/model/meridian-white-bikini-v19.glb');
  const names = g.meshes.map((m) => m.name);
  for (const n of ['Human.bikini_top', 'Human.bikini_bottom']) assert.ok(names.includes(n), n);
  const classicMat = g.meshes[names.indexOf('Human.bikini_top')].primitives[0].material;
  for (const st of ['triangle', 'sport', 'bandeau']) {
    for (const part of ['top', 'bottom']) {
      const n = 'Human.bikini_' + part + '_' + st;
      assert.ok(names.includes(n), n);
      const mesh = g.meshes[names.indexOf(n)];
      const node = g.nodes.find((nd) => nd.name === n);
      assert.ok(node && node.skin === 0, n + ' 綁定骨架');
      for (const pr of mesh.primitives) {
        assert.equal(pr.material, classicMat, n + ' 使用內衣褲材質');
        for (const a of ['POSITION', 'NORMAL', 'TEXCOORD_0', 'JOINTS_0', 'WEIGHTS_0']) assert.ok(a in pr.attributes, n + ' ' + a);
        const tris = g.accessors[pr.indices].count / 3;
        assert.ok(tris > 500 && tris < 12000, n + ' 三角形數 ' + tris);
      }
    }
  }
  assert.ok(g.images.every((im) => !im.uri || im.uri.startsWith('meridian-white-bikini-v19/')));
  assert.equal(existsSync(join(publicRoot, 'meridian-data/model/meridian-white-bikini-v17.glb')), false);
  assert.match(read('js/meridian-3d.js'), /const MODEL_URL = '\/meridian-data\/model\/meridian-white-bikini-v19\.glb';/);
  assert.match(read('meridian-sw.js'), /const MODEL_CACHE = 'meridian-model-v19';/);
  assert.match(read('meridian-sw.js'), /meridian-v93-/);
});

test('切換造型時只顯示該款內衣褲，運動款與平口抹胸隱藏肩帶，且內衣褲仍不寫入深度', () => {
  const js = read('js/meridian-3d.js');
  assert.match(js, /um\.visible = \(\(um\.userData && um\.userData\.underwearStyle\) \|\| 'classic'\) === underwearStyle;/);
  assert.match(js, /for \(const sm of underwearStrapMeshes\) sm\.visible = !!def\.straps;/);
  assert.match(js, /applyUnderwearStyle\(\);\s*applyUnderwearVisibility\(\);/);
  const styleFn = js.slice(js.indexOf('function applyUnderwearStyle()'), js.indexOf('function applyUnderwearVisibility()'));
  assert.match(styleFn, /for \(const um of underwearMeshes\)/);
  assert.equal((styleFn.match(/mat\.depthWrite = false;/g) || []).length, 2, '蕾絲分支與最後都關閉深度寫入');
  assert.ok(styleFn.lastIndexOf('mat.depthWrite = false;') > styleFn.lastIndexOf('mat.depthWrite = true;'));
});

test('姿勢與服裝浮動面板改為半透明且不加模糊，文字加上陰影保持清楚', () => {
  const css = read('css/meridian-pwa.css');
  const rule = css.match(/\.mer-3d-pose-panel \{[^}]*\}/)[0];
  const bg = rule.match(/background: rgba\(8, 12, 22, ([0-9.]+)\);/);
  assert.ok(bg, '面板使用半透明深色底');
  assert.ok(Number(bg[1]) >= 0.3 && Number(bg[1]) <= 0.45, '透明度 ' + bg[1]);
  assert.match(rule, /backdrop-filter: none;/);
  assert.doesNotMatch(rule, /backdrop-filter: blur/);
  assert.match(rule, /text-shadow: 0 1px 3px rgba\(0, 0, 0, 0\.85\);/);
  assert.match(css, /\.mer-3d-pose-panel \.mer-3d-chip \{\s*background: rgba\(10, 14, 24, 0\.58\);/);
  assert.match(css, /\.mer-3d-pose-panel \.mer-3d-chip\.is-on \{/);
});
