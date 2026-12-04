import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  MOVEMENTS, JOINT_DEFAULTS, JOINT_NAMES, MERIDIAN_NAMES, poseAt, poseAtU, breathAt, fullPose
} from '../../main/resources/public/js/baduanjin-data.js';
import { MERIDIAN_CHAINS } from '../../main/resources/public/js/baduanjin-rig.js';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('八段錦共八式，名稱與順序正確', () => {
  assert.deepEqual(MOVEMENTS.map((m) => m.name), [
    '雙手托天理三焦', '左右開弓似射雕', '調理脾胃須單舉', '五勞七傷往後瞧',
    '搖頭擺尾去心火', '兩手攀足固腎腰', '攢拳怒目增氣力', '背後七顛百病消'
  ]);
  assert.deepEqual(MOVEMENTS.map((m) => m.no), [1, 2, 3, 4, 5, 6, 7, 8]);
});

test('每一式的關鍵格完整、單調遞增、頭尾相接可循環', () => {
  for (const m of MOVEMENTS) {
    assert.ok(m.seconds >= 8 && m.seconds <= 20, m.name);
    assert.equal(m.keys[0].u, 0, m.name);
    assert.equal(m.keys[m.keys.length - 1].u, 1, m.name);
    for (let i = 1; i < m.keys.length; i++) assert.ok(m.keys[i].u >= m.keys[i - 1].u, m.name);
    assert.deepEqual(poseAtU(m, 0), poseAtU(m, 1), m.name + ' 首尾應相同');
    for (const k of m.keys) {
      for (const j of Object.keys(k.pose)) {
        assert.ok(JOINT_NAMES.includes(j), m.name + ' 未知關節 ' + j);
        for (const f of Object.keys(k.pose[j])) assert.ok(f in JOINT_DEFAULTS[j], m.name + ' 未知欄位 ' + j + '.' + f);
      }
    }
    assert.ok(m.tips.length >= 3 && m.mantra && m.benefit);
    for (const key of m.meridians) {
      assert.ok(MERIDIAN_NAMES[key], '經絡名 ' + key);
      assert.ok(MERIDIAN_CHAINS[key], '經絡線 ' + key);
    }
  }
});

test('姿勢插值連續：相鄰時間點的關節角變化很小', () => {
  for (const m of MOVEMENTS) {
    let prev = poseAt(m, 0);
    for (let t = 0.05; t <= m.seconds; t += 0.05) {
      const cur = poseAt(m, t);
      for (const j of JOINT_NAMES) {
        for (const f of Object.keys(JOINT_DEFAULTS[j])) {
          const step = Math.abs(cur[j][f] - prev[j][f]);
          const limit = f === 'dy' ? 0.05 : 12;
          assert.ok(step <= limit, `${m.name} ${j}.${f} 在 ${t.toFixed(2)}s 跳了 ${step}`);
        }
      }
      prev = cur;
    }
  }
});

test('poseAt 會循環，超過一輪等於回到開頭', () => {
  const m = MOVEMENTS[0];
  assert.deepEqual(poseAt(m, 3), poseAt(m, 3 + m.seconds));
});

test('第一式上托時雙臂高舉；第六式俯身時軀幹前彎', () => {
  const up = poseAtU(MOVEMENTS[0], 0.5);
  assert.ok(up.armL.flex > 150 && up.armR.flex > 150);
  const bend = poseAtU(MOVEMENTS[5], 0.7);
  assert.ok(bend.spine.pitch > 70);
});

test('呼吸提示只會是 吸/吐/停，且每式都有吸與吐', () => {
  for (const m of MOVEMENTS) {
    const seen = new Set();
    for (let u = 0; u < 1; u += 0.01) seen.add(breathAt(m, u));
    for (const s of seen) assert.ok(['吸', '吐', '停'].includes(s));
    assert.ok(seen.has('吸') && seen.has('吐'), m.name);
  }
});

test('fullPose 補齊預設關節', () => {
  const p = fullPose({ armL: { flex: 90 } });
  assert.equal(p.armL.flex, 90);
  assert.equal(p.armL.abd, JOINT_DEFAULTS.armL.abd);
  assert.ok(p.legR && p.neck);
});

test('/meridian 頁面載入八段錦入口，且樣式含手機版', () => {
  const page = readFileSync(join(publicRoot, 'js/meridian-page.js'), 'utf8');
  assert.match(page, /mountBaduanjin/);
  const ui = readFileSync(join(publicRoot, 'js/baduanjin-page.js'), 'utf8');
  assert.match(ui, /data-bdj-open/);
  assert.match(ui, /八段錦/);
  assert.match(ui, /data-bdj-play/);
  const css = readFileSync(join(publicRoot, 'css/meridian.css'), 'utf8');
  assert.match(css, /\.bdj-open/);
  assert.match(css, /@media \(max-width: 720px\)[\s\S]*\.bdj-panel/);
});

test('meridian.css 大括號成對（避免合併衝突後樣式整段失效）', () => {
  const css = readFileSync(join(publicRoot, 'css/meridian.css'), 'utf8');
  assert.equal(css.split('{').length, css.split('}').length);
});
