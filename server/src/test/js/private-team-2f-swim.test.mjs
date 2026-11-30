import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import {
  SWIM_COLORS,
  SWIM_DEFAULT,
  SWIM_STORAGE_KEY,
  SWIM_STYLES,
  loadSwimChoice,
  normalizeSwimChoice,
  saveSwimChoice,
  swimColor,
  swimMaskUrl,
  swimStyle
} from '../../main/resources/public/js/private-team-2f-swim.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('預設與唯一選項是 E 款酒紅', () => {
  assert.deepEqual(SWIM_DEFAULT, { style: 'E', color: 'wine' });
  assert.equal(SWIM_STYLES.length, 1);
  assert.equal(SWIM_STYLES[0].id, 'E');
  assert.equal(SWIM_STYLES[0].label, '高領短上衣+高腰褲');
  assert.deepEqual(SWIM_COLORS.map((c) => c.id), ['wine']);
  assert.equal(swimColor('wine').label, '酒紅');
  assert.deepEqual(swimColor('wine').rgb, [122, 28, 48]);
  assert.equal(swimStyle('E').id, 'E');
  const swimSrc = readFileSync(join(root, 'js/private-team-2f-swim.js'), 'utf8');
  assert.doesNotMatch(swimSrc, /SWIM_EDGE_SHADE/);
  assert.doesNotMatch(swimSrc, /1 - rim/);
  assert.match(swimSrc, /單一顏色/);
  assert.doesNotMatch(swimSrc, /swimPickerHtml/);
});

test('舊的款式與顏色會被改成 E 款酒紅', () => {
  assert.deepEqual(normalizeSwimChoice({ style: 'A', color: 'teal' }), SWIM_DEFAULT);
  assert.deepEqual(normalizeSwimChoice({ style: 'I', color: 'white' }), SWIM_DEFAULT);
  assert.deepEqual(normalizeSwimChoice({ style: 'E', color: 'navy' }), SWIM_DEFAULT);
  assert.deepEqual(normalizeSwimChoice({ style: 'E', color: 'wine' }), { style: 'E', color: 'wine' });
  assert.deepEqual(normalizeSwimChoice(null), SWIM_DEFAULT);
  assert.equal(swimMaskUrl('E'), '/assets/private-team/2f/swim/mask-e.webp?v=1082');
  assert.equal(swimMaskUrl('A'), '/assets/private-team/2f/swim/mask-e.webp?v=1082');
  assert.equal(swimMaskUrl('nope'), '/assets/private-team/2f/swim/mask-e.webp?v=1082');
  const swimUrlSrc = readFileSync(join(root, 'js/private-team-2f-swim.js'), 'utf8');
  assert.match(swimUrlSrc, /SWIM_MASK_CACHE = '1082'/);
});

test('localStorage 讀寫，舊資料會被遷移，壞資料回預設', () => {
  const mem = new Map();
  const store = {
    getItem: (k) => (mem.has(k) ? mem.get(k) : null),
    setItem: (k, v) => { mem.set(k, String(v)); }
  };
  assert.deepEqual(loadSwimChoice(store), SWIM_DEFAULT);
  const saved = saveSwimChoice(store, { style: 'E', color: 'wine' });
  assert.deepEqual(saved, SWIM_DEFAULT);
  assert.equal(store.getItem(SWIM_STORAGE_KEY), JSON.stringify(SWIM_DEFAULT));
  assert.deepEqual(loadSwimChoice(store), SWIM_DEFAULT);
  store.setItem(SWIM_STORAGE_KEY, JSON.stringify({ style: 'A', color: 'teal' }));
  assert.deepEqual(loadSwimChoice(store), SWIM_DEFAULT);
  assert.equal(store.getItem(SWIM_STORAGE_KEY), JSON.stringify(SWIM_DEFAULT));
  store.setItem(SWIM_STORAGE_KEY, '{not json');
  assert.deepEqual(loadSwimChoice(store), SWIM_DEFAULT);
});

test('二樓不再插入挑選面板，服裝鈕會隱藏；一樓秘書鈕仍在', () => {
  const page = readFileSync(join(root, 'js/private-team-page.js'), 'utf8');
  assert.match(page, /data-pt-secretary-outfit-btn/);
  assert.match(page, /outfit\.hidden = floor === 2/);
  assert.doesNotMatch(page, /data-pt-2f-swim-picker/);
  assert.doesNotMatch(page, /swimPickerHtml|paintSwimPicker|setSwimPickerOpen/);
  assert.match(page, /一樓：循環切換秘書服裝/);
  const girl = readFileSync(join(root, 'js/private-team-2f-girl.js'), 'utf8');
  assert.match(girl, /setMeridianSwim/);
  assert.match(girl, /private-team-2f-swim\.js/);
  assert.match(girl, /MeshPhysicalMaterial|MeshStandardMaterial/);
  assert.match(girl, /emissiveMap:\s*swimTex/);
  assert.match(girl, /generateMipmaps = true/);
  assert.match(girl, /LinearMipmapLinearFilter/);
  assert.match(girl, /anisotropy = 8/);
  assert.match(girl, /emissive:\s*new THREE\.Color\(0xffffff\)/);
  assert.doesNotMatch(girl, /0x4a2a1c/);
  assert.match(girl, /emissiveIntensity = night \? \(coarse \? 0\.5/);
  const css = readFileSync(join(root, 'css/private-team.css'), 'utf8');
  assert.doesNotMatch(css, /\.pt-2f-swim-picker/);
  assert.doesNotMatch(css, /\.pt-hud-br\s*\{[^}]*position:\s*relative/);
  assert.match(girl, /function startTurn[\s\S]*dirtyScene\(\)/);
  assert.match(girl, /frameCurrent\(\);\s*dirtyScene\(\);/);
});

test('資產目錄只留下 mask-e.webp', () => {
  const dir = join(root, 'assets/private-team/2f/swim');
  const names = readdirSync(dir).filter((n) => n.endsWith('.webp')).sort();
  assert.deepEqual(names, ['mask-e.webp']);
  const buf = readFileSync(join(dir, 'mask-e.webp'));
  assert.ok(buf.length > 400);
  assert.equal(buf[0], 0x52); // RIFF / webp
});
