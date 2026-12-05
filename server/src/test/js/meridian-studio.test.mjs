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

test('#1366 側欄：點穴位展開說明，看原文是說明底下的展開，回清單全部收起', async () => {
  const { sideDetail, nextTab } = await import('../../main/resources/public/js/meridian-controls.js');
  assert.equal(nextTab, undefined);
  assert.deepEqual(sideDetail({}), { detail: false, passage: false });
  assert.deepEqual(sideDetail({ pointOpen: true }), { detail: true, passage: false });
  assert.deepEqual(sideDetail({ pointOpen: true, showPassage: true }), { detail: true, passage: true });
  // 沒選穴位也可以只看已選經絡的原文
  assert.deepEqual(sideDetail({ pointOpen: false, showPassage: true }), { detail: true, passage: true });
  // 回清單優先，全部收起
  assert.deepEqual(sideDetail({ pointOpen: true, showPassage: true, back: true }), { detail: false, passage: false });
});

test('#1366 版面：沒有三個分頁與左上角重複按鈕；改為回清單、看原文、側欄切換', () => {
  const ui = read('js/meridian-controls.js');
  assert.match(ui, /mc-views/);
  assert.match(ui, /mc-switch/);
  assert.match(ui, /role', 'switch'/);
  assert.match(ui, /data-mc-back/);
  assert.match(ui, /data-mc-look-text/);
  assert.match(ui, /data-mc-meridian-text/);
  assert.match(ui, /data-mc-side-toggle/);
  assert.match(ui, /pt-2f-neijing-card/);
  assert.doesNotMatch(ui, /data-mc-tab/);
  assert.doesNotMatch(ui, /data-mc-list-open/);
  const page = read('js/meridian-page.js');
  assert.doesNotMatch(page, /pt-hud-br|data-pt-meridian-period|cycleMeridianPeriodMode/);
  const css = read('css/meridian.css');
  assert.match(css, /\.mc-side \{/);
  assert.match(css, /@media \(max-width: 720px\)[\s\S]*\.mc-side \{[^}]*height: 46vh/);
  assert.match(css, /\.mc-side-open \.mc-root \{ display: none/);
  assert.match(css, /\.mc-side-toggle \{/);
  const acu = read('js/private-team-2f-acupoints.js');
  assert.match(acu, /十二正經＋任脈、督脈/);
  assert.match(acu, /督脈為講義第 15～26 頁/);
  assert.doesNotMatch(acu, /舊研習室資料（督脈/);
});

test('#1366 原文：區域模式也能依穴位所屬經絡顯示，任脈督脈有說明', async () => {
  const { passageFor, passageCardHtmlFromId, shouldShowPassageCard } = await import('../../main/resources/public/js/private-team-2f-neijing.js');
  assert.ok(passageFor('HT') && passageFor('HT').text);
  assert.ok(passageFor('BL') && passageFor('BL').text);
  assert.ok(passageFor('CV') && passageFor('CV').plain);
  assert.ok(passageFor('GV') && passageFor('GV').plain);
  const html = passageCardHtmlFromId('HT');
  assert.match(html, /手少陰心經|心經/);
  assert.doesNotMatch(html, /data-pt-2f-neijing-close/);
  // 舊 API 在區域模式仍不自動顯示；新 API 不看模式
  assert.equal(shouldShowPassageCard({ mode: 'region', region: 'arm', meridian: null }), false);
  assert.ok(passageCardHtmlFromId('HT').length > 0);
});
