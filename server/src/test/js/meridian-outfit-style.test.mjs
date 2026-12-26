import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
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
  assert.deepEqual(mod.readOutfitStylePrefs(store), { coverupColor: 'wine', underwearColor: 'green', underwearFabric: 'rib' });
  data.set('meridian-coverup-color', 'neon');
  data.set('meridian-underwear-fabric', 'latex');
  assert.deepEqual(mod.readOutfitStylePrefs(store), { coverupColor: 'ivory', underwearColor: 'green', underwearFabric: 'cotton' });
  mod.writeOutfitStylePref(store, 'meridian-underwear-color', 'pink');
  assert.equal(data.get('meridian-underwear-color'), 'pink');
  const broken = { getItem: () => { throw new Error('denied'); }, setItem: () => { throw new Error('denied'); } };
  assert.deepEqual(mod.readOutfitStylePrefs(broken), { coverupColor: 'ivory', underwearColor: 'white', underwearFabric: 'cotton' });
  assert.doesNotThrow(() => mod.writeOutfitStylePref(broken, 'meridian-coverup-color', 'rose'));
  assert.deepEqual(mod.readOutfitStylePrefs(null), { coverupColor: 'ivory', underwearColor: 'white', underwearFabric: 'cotton' });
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
  assert.match(js, /const MODEL_URL = '\/meridian-data\/model\/meridian-white-bikini-v17\.glb';/);
  assert.match(read('meridian-sw.js'), /meridian-v66-/);
  assert.match(read('meridian-sw.js'), /const MODEL_CACHE = 'meridian-model-v17';/);
});
