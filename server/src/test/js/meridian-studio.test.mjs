import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  STUDIO_ELEV_MAX, STUDIO_ELEV_MIN, STUDIO_VIEWS, baseOrbit, clampStudioPitch, lerpView,
  platformOpacity, shortestAngleDelta, studioCameraOffset, studioFocusPreset, studioPitchMomentum,
  studioViewPreset, studioYawFromDrag, studioYawMomentum, studioYawVelocity, wrapAngle
} from '../../main/resources/public/js/meridian-studio.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const base = baseOrbit({ x: 3.25, y: 3.5, z: 4.15 }, { x: 0, y: 0.92, z: -0.08 });
const read = (f) => readFileSync(join(root, f), 'utf8');

test('水平拖曳沒有角度上限：連續拖兩次可超過 360°', () => {
  let yaw = 0;
  for (let i = 0; i < 4; i++) yaw = studioYawFromDrag(yaw, -300, 390);
  assert.ok(Math.abs(yaw) > 2 * Math.PI);
});

test('wrapAngle 與最短路徑', () => {
  assert.ok(Math.abs(wrapAngle(3 * Math.PI) - Math.PI) < 1e-9 || Math.abs(wrapAngle(3 * Math.PI) + Math.PI) < 1e-9);
  assert.ok(Math.abs(shortestAngleDelta(3.0, -3.0)) < 0.3);
});

test('俯仰可從頭頂到腳底，且不越過天頂', () => {
  const up = clampStudioPitch(-10, base.elev);
  const down = clampStudioPitch(10, base.elev);
  assert.ok(Math.abs(base.elev - up - STUDIO_ELEV_MAX) < 1e-9);
  assert.ok(Math.abs(base.elev - down - STUDIO_ELEV_MIN) < 1e-9);
  const sole = studioCameraOffset(base, 0, down, 2);
  assert.ok(sole.y < 0, '腳底視角鏡頭在地面以下');
  const top = studioCameraOffset(base, 0, up, 2);
  assert.ok(top.y > 1.9 && top.elev < Math.PI / 2);
});

test('慣性放開後逐漸停下，不會超出俯仰範圍', () => {
  let y = { yaw: 0, vel: studioYawVelocity(-80, 16, 390) };
  assert.ok(y.vel > 0);
  let t = 0;
  while (y.vel && t < 5000) { y = studioYawMomentum(y.yaw, y.vel, 16); t += 16; }
  assert.equal(y.vel, 0);
  assert.ok(t > 200 && t < 3000);
  let p = { pitch: clampStudioPitch(10, base.elev), vel: 0.003 };
  p = studioPitchMomentum(p.pitch, p.vel, 16, base.elev);
  assert.equal(p.vel, 0);
  assert.ok(Math.abs(base.elev - p.pitch - STUDIO_ELEV_MIN) < 1e-9);
});

test('平台在鏡頭低於地平線時完全淡出，高處完全顯示', () => {
  assert.equal(platformOpacity(-0.5), 0);
  assert.equal(platformOpacity(1.0), 1);
  const mid = platformOpacity(0.15);
  assert.ok(mid > 0 && mid < 1);
});

test('視角預設：正/背/側/腳底/頭頂', () => {
  assert.deepEqual(STUDIO_VIEWS.map((v) => v.id), ['front', 'back', 'side', 'sole', 'top']);
  const f = studioViewPreset('front', base);
  const b = studioViewPreset('back', base);
  assert.ok(Math.abs(Math.abs(b.yaw - f.yaw) - Math.PI) < 1e-9);
  const sole = studioViewPreset('sole', base);
  assert.ok(base.elev - sole.pitch < 0, '腳底視角仰角為負');
  assert.ok(sole.lookRel < 0.2);
  assert.ok(base.elev - studioViewPreset('top', base).pitch > 1.2);
});

test('穴位聚焦：腳底穴位（法線朝下）轉到下方，背面穴位轉到背後', () => {
  const sole = studioFocusPreset({ x: 0, y: -1, z: 0 }, 0.02, base);
  assert.ok(base.elev - sole.pitch < -0.8);
  const back = studioFocusPreset({ x: 0, y: 0, z: -1 }, 1.0, base);
  assert.ok(Math.abs(Math.abs(wrapAngle(back.yaw + base.az)) - Math.PI) < 1e-9);
});

test('視角補間走最短路徑', () => {
  const v = lerpView({ yaw: 3, pitch: 0, look: 0, zoomMul: 1 }, { yaw: -3, pitch: 0, look: 1, zoomMul: 1 }, 0.5);
  assert.ok(Math.abs(Math.abs(v.yaw) - Math.PI) < 0.2);
});

test('場景已移除房間、限制轉角與預設流光', () => {
  const scene = read('js/private-team-meridian-scene.js');
  assert.doesNotMatch(scene, /clampPrivateTeamYawViewport/);
  assert.match(scene, /studioYawFromDrag/);
  const f2 = read('js/private-team-scene-2f.js');
  assert.match(f2, /standalone \? buildStudio\(group\)/);
  assert.match(f2, /if \(!standalone\) buildWalls2f/);
  const girl = read('js/private-team-2f-girl.js');
  assert.match(girl, /flowOpts = \{ enabled: false/);
  assert.match(girl, /if \(!flowOpts\.enabled \|\| !active/);
});

test('觸控 CSS：canvas touch-action none、清單可捲動', () => {
  const css = read('css/meridian.css');
  assert.match(css, /\.private-team-canvas \{[^}]*touch-action: none/);
  assert.match(css, /\.mc-pane \{[^}]*overflow-y: auto/);
  const ui = read('js/meridian-controls.js');
  assert.match(ui, /data-mc-flow/);
  assert.match(ui, /data-mc-view/);
  assert.match(ui, /selectCode/);
});

test('#1347 側欄：模特往側欄反方向讓出一半寬（桌機）或高（手機）', async () => {
  const { sideShift } = await import('../../main/resources/public/js/meridian-controls.js');
  assert.deepEqual(sideShift({ narrow: false, panelW: 352, panelH: 700 }), { x: -176, y: 0 });
  assert.deepEqual(sideShift({ narrow: true, panelW: 380, panelH: 400 }), { x: 0, y: -200 });
});

test('#1347 側欄分頁：新出現的說明卡／原文卡自動切過去，卡片關閉就退回', async () => {
  const { nextTab } = await import('../../main/resources/public/js/meridian-controls.js');
  const none = { pointOpen: false, textOpen: false, pointOpened: false, textOpened: false };
  assert.equal(nextTab('list', none), 'list');
  assert.equal(nextTab('list', { ...none, pointOpen: true, pointOpened: true }), 'point');
  assert.equal(nextTab('list', { ...none, textOpen: true, textOpened: true }), 'text');
  // 同時出現：優先看穴位說明
  assert.equal(nextTab('list', { pointOpen: true, textOpen: true, pointOpened: true, textOpened: true }), 'point');
  // 使用者手動切到清單後，不會被已開著的卡拉走
  assert.equal(nextTab('list', { ...none, pointOpen: true, textOpen: true }), 'list');
  // 看著說明卡時卡被關掉：改看原文，沒有原文就回清單
  assert.equal(nextTab('point', { ...none, textOpen: true }), 'text');
  assert.equal(nextTab('point', none), 'list');
  assert.equal(nextTab('text', none), 'list');
  assert.equal(nextTab('bogus', none), 'list');
});

test('#1347 版面：視角分段條、流光開關、清單入口在左上面板、右下光影鈕已移除', () => {
  const ui = read('js/meridian-controls.js');
  assert.match(ui, /mc-views/);
  assert.match(ui, /mc-switch/);
  assert.match(ui, /role', 'switch'/);
  assert.match(ui, /pt-2f-mer/);
  assert.match(ui, /pt-2f-neijing-card/);
  const page = read('js/meridian-page.js');
  assert.doesNotMatch(page, /pt-hud-br|data-pt-meridian-period|cycleMeridianPeriodMode/);
  const css = read('css/meridian.css');
  assert.match(css, /\.mc-side \{/);
  assert.match(css, /@media \(max-width: 720px\)[\s\S]*\.mc-side \{[^}]*height: 46vh/);
  assert.match(css, /\.mc-side-open \.mc-root \{ display: none/);
});
