import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');
const outfits = await loadPublicModule('meridian-outfits.js');

test('職業外罩：護士、學生制服、上班族套裝、醫師白袍、空服員、瑜珈老師', () => {
  assert.deepEqual(outfits.OCCUPATION_OUTFITS.map((o) => o.label), ['護士', '學生制服', '上班族套裝', '醫師白袍', '空服員', '瑜珈老師']);
  assert.equal(outfits.DEFAULT_OCCUPATION, 'nurse');
  assert.equal(outfits.occupationOf('student').opaque, true);
  for (const o of outfits.OCCUPATION_OUTFITS) {
    if (o.id !== 'student') assert.equal(o.opaque, false, o.id);
    assert.ok(outfits.OCCUPATION_PALETTES[o.id].length >= 3, o.id + ' 有顏色選擇');
  }
});

test('舊外罩 id 與舊顏色會對應到職業服裝', () => {
  assert.equal(outfits.normalizeOccupation('dress'), 'nurse');
  assert.equal(outfits.normalizeOccupation('shirt'), 'student');
  assert.equal(outfits.normalizeOccupation('cardigan'), 'office');
  assert.equal(outfits.normalizeOccupation('wrap'), 'flight');
  assert.equal(outfits.normalizeOccupation('unknown'), 'nurse');
  assert.equal(outfits.normalizeOccupation(null), 'nurse');
  assert.equal(outfits.normalizeOccupationColor('nurse', 'ivory'), 'white');
  assert.equal(outfits.normalizeOccupationColor('office', 'charcoal'), 'charcoal');
  assert.equal(outfits.normalizeOccupationColor('student', 'rose'), 'navy');
  assert.equal(outfits.normalizeOccupationColor('yoga', 'sage'), 'sage');
});

test('服裝面板分成外罩與內衣褲，學生制服會鎖住不透明度，離線快取包含新模組', () => {
  const html = read('meridian.html');
  const panel = html.slice(html.indexOf('data-mer-3d-outfit-panel'), html.indexOf('data-mer-3d-layers-panel'));
  assert.match(panel, /data-mer-3d-cloth-tab="outer"[^>]*>外罩</);
  assert.match(panel, /data-mer-3d-cloth-tab="inner"[^>]*>內衣褲</);
  for (const label of ['護士', '學生制服', '上班族套裝', '醫師白袍', '空服員', '瑜珈老師']) assert.ok(panel.includes(label), label);
  assert.doesNotMatch(panel, /洋裝|針織裙|絲緞裹裙/);
  assert.match(panel, /elvs_50s_updo by Elvaerwyn/);
  assert.match(panel, /CC-BY/);
  assert.match(panel, /共 364 穴/);
  const pwa = read('js/meridian-pwa.js');
  assert.match(pwa, /meridian-outfit/);
  assert.match(pwa, /occupationOf\(activeOutfit3d\)\.opaque/);
  const js = read('js/meridian-3d.js');
  assert.match(js, /outfitOpacityLocked/);
  assert.match(js, /mat\.depthWrite = opaque;/, '不透明外罩須遮住底下的經絡與穴位');
  assert.match(js, /mat\.stencilWrite = opaque;/, '外罩標記被衣物覆蓋的區域');
  const sw = read('meridian-sw.js');
  assert.match(sw, /meridian-v111-/);
  assert.ok(sw.includes("JS_BASE + '/meridian-outfits.js',"));
  assert.ok(sw.includes("url.pathname === JS_BASE + '/meridian-outfits.js'"));
});

test('各職業外罩皆採立體剪裁幾何且拉桿與短視窗面板樣式完整', () => {
  const outfitsJs = readFileSync(new URL('../../main/resources/public/js/meridian-outfits.js', import.meta.url), 'utf8');
  for (const fn of ['buildDrapedTorso', 'buildSleeves', 'buildStraightTrousers', 'buildSkirt', 'buildSchoolBow', 'buildLapels', 'buildFlightScarf']) {
    assert.match(outfitsJs, new RegExp('function ' + fn), '缺少立體服裝建構函式：' + fn);
  }
  const m3dJs = readFileSync(new URL('../../main/resources/public/js/meridian-3d.js', import.meta.url), 'utf8');
  assert.match(m3dJs, /vertexColors:\s*true/, '職業服裝應啟用頂點色 AO 陰影');
  assert.match(m3dJs, /THREE\.BackSide[\s\S]*THREE\.FrontSide/, '寬鬆衣片應分層繪製內襯與外殼避免穿透');
  const css = readFileSync(new URL('../../main/resources/public/css/meridian-pwa.css', import.meta.url), 'utf8');
  assert.match(css, /\.mer-3d-outfit-panel \.mer-3d-slider \{[\s\S]*?flex:\s*0 0 auto;/, '不透明度拉桿在直向區塊中不可被 flex 拉高');
  assert.match(css, /::-webkit-slider-runnable-track/, '不透明度拉桿應有高對比軌道樣式');
  assert.match(css, /\.mer-3d-outfit-panel \{[\s\S]*?overflow-y:\s*auto;/, '短視窗時服裝面板應整塊可捲動避免裁切按鈕');
});

test('不透明外罩遮住經絡與穴位，半透明外罩保留變淡的線條', () => {
  const js = read('js/meridian-3d.js');
  const sync = js.slice(js.indexOf('function syncCoverupVisibility()'), js.indexOf('function applyCoverupOpacity('));
  assert.match(sync, /const opaque = show && op >= 0\.995;/);
  assert.match(sync, /cm\.renderOrder = show && !opaque \? 22 \+ baseOrder : baseOrder;/);
  const occlusion = js.slice(js.indexOf('function syncClothingOcclusion()'), js.indexOf('function renderOnce()'));
  assert.match(occlusion, /\[lineGroup, markerGroup\]/);
  assert.match(occlusion, /THREE\.EqualStencilFunc/);
  assert.match(occlusion, /throughCloth/);
  assert.match(js, /syncClothingOcclusion\(\);\s*renderer\.render/);
});
