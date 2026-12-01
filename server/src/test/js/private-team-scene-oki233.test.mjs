import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule, readPrivateTeamSceneBundle } from './load-public-module.mjs';

const sceneSrc = readPrivateTeamSceneBundle();
const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const THREE = await loadPublicModule('vendor/three.module.min.js');
const { secretaryBubbleAnchorFromHead, SECRETARY_BUBBLE_HEAD_GAP } = await loadPublicModule('private-team-scene-secretary.js');
const { HANDHELD_CORNER_STAND, addCornerHandheldStand, placeHandheldOnCornerStand } =
  await loadPublicModule('private-team-scene-room.js');
const { JOURNAL_BOARD_YAW, JOURNAL_BOARD_WALL_OFFSET } = await loadPublicModule('private-team-scene-build-desk.js');
const { sofaLampSpillOpacity, SOFA_LAMP_SPILL } = await loadPublicModule('private-team-scene-lounge.js');
const { privateTeamSceneLighting } = await loadPublicModule('private-team-scene-window.js');

test('待命中泡泡掛在秘書頭頂上方，往鏡頭挪一點', () => {
  const head = { x: 1.2, y: 1.1, z: -0.3 };
  const a = secretaryBubbleAnchorFromHead(head, { x: 1.2, y: 3, z: 3.7 });
  assert.ok(a.y > head.y + SECRETARY_BUBBLE_HEAD_GAP && a.y > head.y);
  assert.ok(Math.abs(a.x - head.x) < 1e-9);
  assert.ok(a.z > head.z && a.z - head.z < 0.3);
  assert.match(sceneSrc, /secretaryBubbleAnchorFromHead\(bubbleHeadWorld/);
});

test('掌機改放牆角展示架（壁畫與落地窗之間），仍可點', () => {
  assert.ok(HANDHELD_CORNER_STAND.x < -1.4 && HANDHELD_CORNER_STAND.z < -1.4);
  assert.ok(HANDHELD_CORNER_STAND.topY > 0.86, '高過 F/G 辦公桌才看得到');
  const root = new THREE.Group();
  const hh = { group: new THREE.Group() };
  hh.group.userData.pickRole = 'handheld';
  const stand = addCornerHandheldStand(root);
  placeHandheldOnCornerStand(hh);
  assert.equal(stand.name, 'handheldCornerStand');
  assert.equal(hh.group.userData.pickRole, 'handheld');
  assert.ok(Math.abs(hh.group.position.x - HANDHELD_CORNER_STAND.x) < 1e-9);
  assert.ok(hh.group.position.y > HANDHELD_CORNER_STAND.topY);
  assert.match(sceneSrc, /placeHandheldOnCornerStand\(windowSillHandheld\)/);
});

test('留言板側轉朝房間中央，離牆夠遠不穿牆', () => {
  assert.ok(JOURNAL_BOARD_YAW > 0.4 && JOURNAL_BOARD_YAW < 0.8);
  const halfW = ((0.56 + 0.064) * 1.45) / 2;
  assert.ok(JOURNAL_BOARD_WALL_OFFSET > halfW * Math.sin(JOURNAL_BOARD_YAW));
});

test('立燈往下灑光：晚上明顯、白天淡', () => {
  const night = privateTeamSceneLighting('night');
  const day = privateTeamSceneLighting('day');
  assert.ok(sofaLampSpillOpacity(SOFA_LAMP_SPILL.cone, night.galleryMul) > sofaLampSpillOpacity(SOFA_LAMP_SPILL.cone, day.galleryMul) * 2);
  assert.match(sceneSrc, /sofaFloorLampCone/);
  assert.match(sceneSrc, /sofaFloorLampFloorPool/);
  assert.match(sceneSrc, /sofaFloorLampArmPool/);
});

test('白天燈光地面光斑比之前亮一點', () => {
  const day = privateTeamSceneLighting('day');
  assert.ok(day.galleryPoolMul > 0.08);
  assert.ok(day.galleryMul > 0.1 && day.galleryMul < 0.2);
});

test('HUD：右上只留樓層鈕，跳水與服裝在右下分開放', () => {
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  const tr = js.slice(js.indexOf('class="pt-hud-actions"'), js.indexOf('class="pt-hud-br"'));
  assert.doesNotMatch(tr, /data-pt-open-download/);
  assert.match(tr, /data-pt-floor-btn/);
  assert.doesNotMatch(tr, /data-pt-dive-btn|data-pt-secretary-outfit-btn/);
  const br = js.slice(js.indexOf('class="pt-hud-br"'));
  assert.match(br, /data-pt-dive-btn/);
  assert.match(br, /data-pt-secretary-outfit-btn/);
  const rule = css.slice(css.indexOf('.pt-hud-br {'), css.indexOf('}', css.indexOf('.pt-hud-br {')));
  assert.match(rule, /bottom:/);
  assert.match(rule, /right:/);
  const gap = Number((rule.match(/gap:\s*(\d+)px/) || [])[1]);
  assert.ok(gap >= 16, '兩顆按鈕要分開');
});
