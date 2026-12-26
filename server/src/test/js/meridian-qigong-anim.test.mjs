import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

const anim = () => loadPublicModule('meridian-qigong-anim.js');

test('八段錦 3D 示範：8 式都有定義、只用已知骨頭、時間遞增', async () => {
  const m = await anim();
  assert.deepEqual(m.validateBaduanjinForms(), []);
  assert.equal(m.BADUANJIN_FORMS.length, 8);
  assert.deepEqual(m.BADUANJIN_FORMS.map((f) => f.short), [
    '兩手托天理三焦', '左右開弓似射雕', '調理脾胃須單舉', '五勞七傷往後瞧',
    '搖頭擺尾去心火', '兩手攀足固腎腰', '攢拳怒目增氣力', '背後七顛百病消',
  ]);
  assert.deepEqual(m.BADUANJIN_FORMS.map((f) => f.meridian), ['TE', 'LU', 'SP', 'BL', 'HT', 'KI', 'LR', 'GV']);
  for (const f of m.BADUANJIN_FORMS) {
    assert.ok(f.frames.length >= 5, f.title + ' 應有多個關鍵幀');
    assert.ok(f.duration >= 6 && f.duration <= 10, f.title + ' 一輪約 6～10 秒');
  }
  // 驗證器能抓到未知骨頭
  const bad = JSON.parse(JSON.stringify(m.BADUANJIN_FORMS));
  bad[0].frames[1].bones.tail_01 = { x: 10 };
  assert.ok(m.validateBaduanjinForms(bad).some((e) => e.includes('tail_01')));
});

test('八段錦 3D 示範：取樣得到有限的單位四元數，頭尾回到預備勢', async () => {
  const m = await anim();
  for (const f of m.BADUANJIN_FORMS) {
    for (let i = 0; i <= 40; i++) {
      const s = m.sampleBaduanjinPose(f.id, i / 40);
      assert.equal(s.form, f.id);
      assert.ok(Number.isFinite(s.pelvisY) && Math.abs(s.pelvisY) <= 0.25);
      assert.ok(typeof s.cue === 'string' && s.cue.length > 0);
      for (const bone of m.QIGONG_BONES) {
        const q = s.quats[bone];
        assert.equal(q.length, 4);
        assert.ok(q.every((v) => Number.isFinite(v)), f.title + ' ' + bone + ' 四元數非有限值');
        assert.ok(Math.abs(Math.hypot(...q) - 1) < 1e-6, f.title + ' ' + bone + ' 不是單位四元數');
      }
    }
    for (const u of [0, 1]) {
      const s = m.sampleBaduanjinPose(f.id, u);
      assert.ok(Math.abs(s.pelvisY) < 1e-9);
      for (const bone of m.QIGONG_BONES) assert.ok(Math.abs(Math.abs(s.quats[bone][3]) - 1) < 1e-6, f.title + ' 起訖應為預備勢');
    }
  }
  assert.equal(m.sampleBaduanjinPose(9, 0.5), null);
  // 超出範圍的進度會被夾在 0～1
  assert.equal(m.sampleBaduanjinPose(1, -3).u, 0);
  assert.equal(m.sampleBaduanjinPose(1, 7).u, 1);
});

test('八段錦 3D 示範：相鄰取樣之間姿勢連續（無跳動）', async () => {
  const m = await anim();
  for (const f of m.BADUANJIN_FORMS) {
    let prev = m.sampleBaduanjinPose(f.id, 0);
    for (let i = 1; i <= 400; i++) {
      const cur = m.sampleBaduanjinPose(f.id, i / 400);
      for (const bone of m.QIGONG_BONES) {
        const a = prev.quats[bone];
        const b = cur.quats[bone];
        const dot = Math.abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]);
        assert.ok(dot > 0.995, f.title + ' ' + bone + ' 在第 ' + i + ' 步跳動');
      }
      assert.ok(Math.abs(cur.pelvisY - prev.pelvisY) < 0.02);
      prev = cur;
    }
  }
});

test('八段錦 3D 示範：左右交替的式次左右對稱', async () => {
  const m = await anim();
  const angle = (q) => 2 * Math.acos(Math.min(1, Math.abs(q[3])));
  for (const [id, uL, uR] of [[2, 0.38, 0.79], [3, 0.36, 0.78], [7, 0.36, 0.76]]) {
    const L = m.sampleBaduanjinPose(id, uL);
    const R = m.sampleBaduanjinPose(id, uR);
    for (const bone of m.QIGONG_BONES.filter((b) => b.endsWith('_l'))) {
      const other = bone.slice(0, -2) + '_r';
      assert.ok(Math.abs(angle(L.quats[bone]) - angle(R.quats[other])) < 1e-6, id + ' ' + bone + ' 左右不對稱');
      assert.ok(Math.abs(angle(L.quats[other]) - angle(R.quats[bone])) < 1e-6, id + ' ' + other + ' 左右不對稱');
    }
  }
  const mirrored = m.mirrorBones({ upperarm_l: { z: 80, x: 10, y: 5 }, head: { y: 30 }, thigh_r: { z: -20 } });
  assert.deepEqual(mirrored, { upperarm_r: { z: -80, x: 10, y: -5 }, head: { y: -30 }, thigh_l: { z: 20 } });
});

test('八段錦 3D 示範：解析 #/3d/baduanjin/1..8 與 all', async () => {
  const m = await anim();
  for (let i = 1; i <= 8; i++) assert.deepEqual(m.parseBaduanjinDemoHash('#/3d/baduanjin/' + i), { form: i, all: false });
  assert.deepEqual(m.parseBaduanjinDemoHash('#/3d/baduanjin/all'), { form: 1, all: true });
  assert.deepEqual(m.parseBaduanjinDemoHash('#/3d/baduanjin/ALL'), { form: 1, all: true });
  for (const h of ['#/3d', '#/3d/LU1', '#/3d/baduanjin', '#/3d/baduanjin/0', '#/3d/baduanjin/9', '#/3d/baduanjin/x', '#/baduanjin', '']) {
    assert.equal(m.parseBaduanjinDemoHash(h), null, h);
  }
  assert.equal(m.baduanjinDemoHash(3, false), '#/3d/baduanjin/3');
  assert.equal(m.baduanjinDemoHash(3, true), '#/3d/baduanjin/all');
});

test('八段錦 3D 示範：播放狀態（暫停、速度、上一式／下一式、單式循環／全套連播）', async () => {
  const m = await anim();
  const p = m.createBaduanjinPlayer({ form: 2 });
  assert.deepEqual({ ...p.state(), progress: undefined }, { form: 2, mode: 'single', playing: true, speed: 1, time: 0, progress: undefined });
  const d2 = m.getBaduanjinForm(2).duration;
  p.advance(d2 / 2);
  assert.ok(Math.abs(p.state().progress - 0.5) < 1e-9);
  p.pause();
  p.advance(3);
  assert.ok(Math.abs(p.state().progress - 0.5) < 1e-9, '暫停時不前進');
  assert.equal(p.toggle(), true);
  p.advance(d2 / 2 + 0.01);
  assert.equal(p.state().form, 2, '單式循環回到同一式');
  assert.ok(p.state().time < 0.1);
  assert.equal(p.cycleSpeed(), 1.5);
  assert.equal(p.cycleSpeed(), 0.5);
  assert.equal(p.cycleSpeed(), 1);
  p.next();
  assert.equal(p.state().form, 3);
  p.prev();
  p.prev();
  assert.equal(p.state().form, 1);
  p.prev();
  assert.equal(p.state().form, 8);

  const all = m.createBaduanjinPlayer({ form: 8, all: true });
  assert.equal(all.state().mode, 'all');
  all.advance(m.getBaduanjinForm(8).duration + 0.5);
  assert.equal(all.state().form, 1, '全套連播第八式後回到第一式');
  assert.equal(all.toggleMode(), 'single');
  all.goto(5, false);
  assert.equal(all.state().form, 5);
  assert.equal(all.state().mode, 'single');
  all.seek(0.5);
  assert.ok(Math.abs(all.sample().u - 0.5) < 1e-9);
  // 速度影響前進量
  const slow = m.createBaduanjinPlayer({ speed: 0.5 });
  slow.advance(2);
  assert.ok(Math.abs(slow.state().time - 1) < 1e-9);
});

test('八段錦 3D 示範：頁面按鈕、播放列、3D 套用骨架與穴位連動', async () => {
  const html = read('meridian.html');
  for (let i = 1; i <= 8; i++) {
    assert.match(html, new RegExp('href="#/3d/baduanjin/' + i + '" data-bdj-demo="' + i + '">▶ 3D 示範<'));
  }
  assert.match(html, /href="#\/3d\/baduanjin\/all" data-bdj-demo="all">▶ 3D 連播全套</);
  for (const attr of ['data-mer-qigong-bar', 'data-mer-qigong-title', 'data-mer-qigong-cue', 'data-mer-qigong-toggle', 'data-mer-qigong-prev', 'data-mer-qigong-next', 'data-mer-qigong-speed', 'data-mer-qigong-mode', 'data-mer-qigong-close', 'data-mer-3d-qigong-start']) {
    assert.ok(html.includes(attr), '缺少 ' + attr);
  }
  assert.match(html, /data-mer-3d-qigong-start[^>]*>八段錦示範</);
  assert.doesNotMatch(html, /打卡/);
  const pwa = read('js/meridian-pwa.js');
  assert.match(pwa, /from '\.\/meridian-qigong-anim\.js'/);
  assert.match(pwa, /qgSyncRoute\(\)/);
  assert.match(pwa, /visibilitychange/);
  assert.doesNotMatch(pwa, /__anim/);
  const js3d = read('js/meridian-3d.js');
  assert.match(js3d, /function applyQigongPose/);
  assert.match(js3d, /applyQigongPose,\n\s*clearQigongPose,/);
  const body = js3d.slice(js3d.indexOf('function applyQigongPose'), js3d.indexOf('function clearQigongPose'));
  assert.match(body, /refreshSkinAndMarkers\(\)/);
  const refresh = js3d.slice(js3d.indexOf('function refreshSkinAndMarkers'), js3d.indexOf('function resetBonesToRest'));
  assert.match(refresh, /skeleton\.update\(\)/);
  assert.match(refresh, /updateAcupointPositions\(\)/);
  assert.match(refresh, /rebuildMeridianLines/);
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-3d-qigong-bar/);
  assert.match(css, /\.mer-bdj-demo/);
});
