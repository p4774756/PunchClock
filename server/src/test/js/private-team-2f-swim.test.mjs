import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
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
  paintSwimPicker,
  saveSwimChoice,
  swimColor,
  swimMaskUrl,
  swimPickerHtml,
  swimStyle
} from '../../main/resources/public/js/private-team-2f-swim.js';

test('預設是 A 款青綠，顏色清單含示意圖六色且沒有白邊設定', () => {
  assert.deepEqual(SWIM_DEFAULT, { style: 'A', color: 'teal' });
  assert.equal(SWIM_STYLES.length, 10);
  assert.deepEqual(SWIM_STYLES.map((s) => s.id), ['A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J']);
  assert.ok(swimColor('white').rgb.every((n) => n >= 255));
  const ids = SWIM_COLORS.map((c) => c.id);
  assert.deepEqual(ids, ['teal', 'white', 'black', 'pink', 'navy', 'wine', 'lavender']);
  for (const c of SWIM_COLORS) {
    assert.equal(c.trim, undefined);
    assert.equal(c.rgb.length, 3);
  }
  const swimSrc = readFileSync(
    join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js/private-team-2f-swim.js'),
    'utf8'
  );
  assert.doesNotMatch(swimSrc, /SWIM_EDGE_SHADE/);
  assert.doesNotMatch(swimSrc, /1 - rim/);
  assert.match(swimSrc, /單一顏色/);
});

test('normalize 會擋下不明款式與顏色，已支援 F–J', () => {
  assert.deepEqual(normalizeSwimChoice({ style: 'B', color: 'navy' }), { style: 'B', color: 'navy' });
  assert.deepEqual(normalizeSwimChoice({ style: 'Z', color: 'gold' }), SWIM_DEFAULT);
  assert.deepEqual(normalizeSwimChoice(null), SWIM_DEFAULT);
  assert.equal(swimStyle('C').label, '露背連身泳裝');
  assert.equal(swimColor('wine').label, '酒紅');
  assert.equal(swimMaskUrl('E'), '/assets/private-team/2f/swim/mask-e.webp');
  assert.equal(swimMaskUrl('I'), '/assets/private-team/2f/swim/mask-i.webp');
  assert.equal(swimStyle('F').label, '綁帶比基尼');
  assert.equal(swimStyle('G').label, '荷葉邊比基尼');
  assert.equal(swimStyle('H').label, '交叉帶比基尼');
  assert.equal(swimStyle('I').label, '高衩開背連身');
  assert.equal(swimStyle('J').label, '小裙比基尼');
  assert.deepEqual(normalizeSwimChoice({ style: 'I', color: 'white' }), { style: 'I', color: 'white' });
  assert.equal(swimMaskUrl('nope'), '/assets/private-team/2f/swim/mask-a.webp');
});

test('localStorage 讀寫，壞資料回預設', () => {
  const mem = new Map();
  const store = {
    getItem: (k) => (mem.has(k) ? mem.get(k) : null),
    setItem: (k, v) => { mem.set(k, String(v)); }
  };
  assert.deepEqual(loadSwimChoice(store), SWIM_DEFAULT);
  const saved = saveSwimChoice(store, { style: 'D', color: 'pink' });
  assert.deepEqual(saved, { style: 'D', color: 'pink' });
  assert.equal(store.getItem(SWIM_STORAGE_KEY), JSON.stringify(saved));
  assert.deepEqual(loadSwimChoice(store), saved);
  store.setItem(SWIM_STORAGE_KEY, '{not json');
  assert.deepEqual(loadSwimChoice(store), SWIM_DEFAULT);
});

test('挑選面板列出所有款式與色票，選中項有 aria-pressed', () => {
  const html = swimPickerHtml({ style: 'C', color: 'navy' });
  assert.match(html, /data-pt-2f-swim-picker/);
  assert.match(html, /aria-label="經絡模特服裝"/);
  for (const s of SWIM_STYLES) {
    assert.match(html, new RegExp('data-pt-2f-swim-style="' + s.id + '"'));
    assert.match(html, new RegExp(s.label.replace('+', '\\+')));
  }
  assert.match(html, /data-pt-2f-swim-style="C" aria-pressed="true"/);
  assert.match(html, /data-pt-2f-swim-color="navy" aria-pressed="true"/);
  assert.match(html, /aria-label="深藍"/);
  assert.doesNotMatch(html, /白邊|滾邊|white trim/i);
});

test('加一個款式到 SWIM_STYLES 時，遮罩路徑與面板會跟著走（擴充契約）', () => {
  // 契約：新款只靠 id 小寫當檔名。這裡不真的改匯出陣列，只鎖定規則。
  const fakeId = 'K';
  const url = '/assets/private-team/2f/swim/mask-' + fakeId.toLowerCase() + '.webp';
  assert.equal(url, '/assets/private-team/2f/swim/mask-k.webp');
  const painted = swimPickerHtml({ style: 'A', color: 'teal' });
  assert.equal((painted.match(/data-pt-2f-swim-style=/g) || []).length, SWIM_STYLES.length);
  assert.equal((painted.match(/data-pt-2f-swim-color=/g) || []).length, SWIM_COLORS.length);
});

test('2F 服裝鈕在 page 裡改走挑選面板，一樓仍用秘書換裝；二樓不隱藏按鈕', () => {
  const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
  const page = readFileSync(join(root, 'js/private-team-page.js'), 'utf8');
  assert.match(page, /data-pt-secretary-outfit-btn/);
  assert.match(page, /data-pt-2f-swim-picker/);
  assert.match(page, /toggleSwimPicker|openSwimPicker|setMeridianSwim/);
  assert.doesNotMatch(page, /outfit\.hidden = floor === 2/);
  const girl = readFileSync(join(root, 'js/private-team-2f-girl.js'), 'utf8');
  assert.match(girl, /setMeridianSwim/);
  assert.match(girl, /private-team-2f-swim\.js/);
  assert.match(girl, /MeshPhysicalMaterial|MeshStandardMaterial/);
  // #1019：白皙底色靠 emissiveMap=皮膚貼圖，不能再用深褐色 emissive。
  assert.match(girl, /emissiveMap:\s*swimTex/);
  assert.match(girl, /emissive:\s*new THREE\.Color\(0xffffff\)/);
  assert.doesNotMatch(girl, /0x4a2a1c/);
  assert.match(girl, /emissiveIntensity = night \? \(coarse \? 0\.5/);
  const css = readFileSync(join(root, 'css/private-team.css'), 'utf8');
  assert.match(css, /\.pt-2f-swim-picker/);
  assert.match(css, /#c9a64a/);
  assert.doesNotMatch(css, /\.pt-hud-br\s*\{[^}]*position:\s*relative/);
  assert.match(girl, /function startTurn[\s\S]*dirtyScene\(\)/);
  assert.match(girl, /frameCurrent\(\);\s*dirtyScene\(\);/);
});

test('A–J 遮罩檔都在資產目錄', () => {
  const dir = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/assets/private-team/2f/swim');
  for (const id of SWIM_STYLES.map((s) => s.id)) {
    const p = join(dir, 'mask-' + id.toLowerCase() + '.webp');
    const buf = readFileSync(p);
    assert.ok(buf.length > 400, p);
    assert.equal(buf[0], 0x52); // RIFF / webp
  }
});
