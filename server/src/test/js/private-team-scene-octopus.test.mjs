import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule, readPrivateTeamSceneBundle } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const THREE = await loadPublicModule('vendor/three.module.min.js');
const {
  AQUARIUM_OCTOPUS_PICK_ROLE,
  AQUARIUM_OCTOPUS_NAME,
  AQUARIUM_OCTOPUS_COLOR,
  AQUARIUM_OCTOPUS_POSITION,
  AQUARIUM_OCTOPUS_SWIM_BOUNDS,
  aquariumOctopusDriftPosition,
  buildAquariumOctopus,
  updateAquariumOctopus,
  applyAquariumOctopusHighlight,
  aquariumOctopusPickRadius
} = await loadPublicModule('private-team-scene-octopus.js');
const { PRIVATE_TEAM_FISH_SCHOOLS } = await loadPublicModule('private-team-scene-aquarium.js');
const { PRIVATE_TEAM_REEFS } = await loadPublicModule('private-team-scene-reef.js');
const { PRIVATE_TEAM_WATER_Y } = await loadPublicModule('private-team-scene-controls.js');

function findByName(root, name) {
  let found = null;
  root.traverse((o) => {
    if (!found && o.name === name) found = o;
  });
  return found;
}

function countByName(root, name) {
  let n = 0;
  root.traverse((o) => {
    if (o.name === name) n += 1;
  });
  return n;
}

test('小章魚有珊瑚粉色、大眼睛、觸手與命中盒，沒有常駐標牌', () => {
  const parent = new THREE.Group();
  const oct = buildAquariumOctopus(parent);
  assert.equal(oct.group.name, AQUARIUM_OCTOPUS_NAME);
  assert.equal(oct.group.userData.pickRole, AQUARIUM_OCTOPUS_PICK_ROLE);
  assert.equal(AQUARIUM_OCTOPUS_PICK_ROLE, 'downloadOctopus');
  assert.equal(oct.group.userData.hint, undefined);
  assert.equal(typeof oct.group.userData.applyHighlight, 'function');
  assert.equal(parent.children.includes(oct.group), true);

  assert.ok(findByName(oct.group, 'aquariumOctopusHead'));
  assert.ok(findByName(oct.group, 'aquariumOctopusGlow'));
  assert.equal(oct.tentacles.length, 8);
  assert.equal(countByName(oct.group, 'aquariumOctopusEye'), 2);
  assert.equal(countByName(oct.group, 'aquariumOctopusPupil'), 2);
  assert.equal(countByName(oct.group, 'aquariumOctopusEyeShine'), 2);
  assert.ok(oct.bubbles.length >= 3);
  assert.equal(findByName(oct.group, 'aquariumOctopusHint'), null);
  assert.equal(oct.hint, undefined);
  assert.equal(oct.pick.name, 'aquariumOctopusPick');
  assert.equal(oct.pick.userData.pickRole, AQUARIUM_OCTOPUS_PICK_ROLE);
  const pickGeo = oct.pick.geometry;
  assert.ok(aquariumOctopusPickRadius() >= 0.25, '命中盒要比頭大一圈，手機也好點');
  assert.ok(pickGeo.parameters && pickGeo.parameters.radius >= 0.25);

  const fishColors = new Set(PRIVATE_TEAM_FISH_SCHOOLS.map((s) => s.color));
  assert.equal(fishColors.has(AQUARIUM_OCTOPUS_COLOR), false, '章魚顏色不可跟魚群一樣');
  assert.notEqual(AQUARIUM_OCTOPUS_COLOR, 0xff8a2a);
  assert.notEqual(AQUARIUM_OCTOPUS_COLOR, 0xff4a3a);
});

function assertInsideOpeningAndWater(p, label) {
  // 與 private-team-scene-build-tub.js 的 TUB_CX／TUB_CZ／IN_HW／IN_HD 對齊。
  const TUB_CX = 0;
  const TUB_CZ = 0.64;
  const IN_HW = 0.79;
  const IN_HD = 0.47;
  const MARGIN = 0.18;
  assert.ok(Math.abs(p.x - TUB_CX) < IN_HW - MARGIN, `${label}: x 要在開口內、離開磚框`);
  assert.ok(Math.abs(p.z - TUB_CZ) < IN_HD - MARGIN, `${label}: z 要在開口內、離開磚框`);
  assert.ok(p.y < PRIVATE_TEAM_WATER_Y - 0.2, `${label}: 整隻潛在水面下，並離開缸頂`);
  assert.ok(p.y > -2.0, `${label}: 要留在中上層，不要沉到珊瑚床`);
  const b = AQUARIUM_OCTOPUS_SWIM_BOUNDS;
  assert.ok(p.x >= b.xMin - 1e-9 && p.x <= b.xMax + 1e-9, `${label}: x 在漂游範圍`);
  assert.ok(p.y >= b.yMin - 1e-9 && p.y <= b.yMax + 1e-9, `${label}: y 在漂游範圍`);
  assert.ok(p.z >= b.zMin - 1e-9 && p.z <= b.zMax + 1e-9, `${label}: z 在漂游範圍`);
  for (const rf of PRIVATE_TEAM_REEFS) {
    const top = -3.068 + rf.h;
    if (p.y > top + 0.15) continue;
    const dist = Math.hypot(p.x - rf.x, p.z - rf.z);
    assert.ok(dist > rf.r + 0.08, `${label}: 離礁石太近 reef(${rf.x},${rf.z}) dist=${dist}`);
  }
}

test('休姿在浴缸開口的中上層水域，避開礁石與磚框', () => {
  assertInsideOpeningAndWater(AQUARIUM_OCTOPUS_POSITION, 'home');
  assert.ok(AQUARIUM_OCTOPUS_POSITION.y < -0.6, '休姿不可再釘在缸頂');
  assert.ok(AQUARIUM_OCTOPUS_POSITION.y > -1.4, '休姿維持中上層，1F 俯視也看得到');
});

test('飄游路徑會隨時間在缸裡移動，並一直留在安全範圍內', () => {
  const b = AQUARIUM_OCTOPUS_SWIM_BOUNDS;
  assert.ok(b.yMax - b.yMin >= 1.0, 'Y 要有足夠水柱可以上下飄');
  const p0 = aquariumOctopusDriftPosition(0);
  const p1 = aquariumOctopusDriftPosition(9);
  assertInsideOpeningAndWater(p0, 't=0');
  assertInsideOpeningAndWater(p1, 't=9');
  assert.ok(Math.hypot(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z) > 0.2, '一段時間後要明顯換位置');

  let minY = Infinity;
  let maxY = -Infinity;
  let minX = Infinity;
  let maxX = -Infinity;
  let minZ = Infinity;
  let maxZ = -Infinity;
  for (let t = 0; t <= 120; t += 0.5) {
    const p = aquariumOctopusDriftPosition(t);
    assertInsideOpeningAndWater(p, `t=${t}`);
    minY = Math.min(minY, p.y);
    maxY = Math.max(maxY, p.y);
    minX = Math.min(minX, p.x);
    maxX = Math.max(maxX, p.x);
    minZ = Math.min(minZ, p.z);
    maxZ = Math.max(maxZ, p.z);
  }
  assert.ok(maxY - minY > 0.8, `Y 要在水柱裡上下走，span=${maxY - minY}`);
  assert.ok(maxX - minX > 0.5, `X 要左右飄，span=${maxX - minX}`);
  assert.ok(maxZ - minZ > 0.25, `Z 要前後飄，span=${maxZ - minZ}`);
  assert.ok(maxY < -0.3, '最高點仍要離開缸頂');
  assert.ok(minY > -2.0, '最低點不可掉進珊瑚床');
});

test('沒有常駐下載標牌，互動與窗邊滑鼠一樣不寫 canvas.title', () => {
  const oct = buildAquariumOctopus(new THREE.Group());
  assert.equal(findByName(oct.group, 'aquariumOctopusHint'), null);
  assert.equal(oct.hint, undefined);
  let sprites = 0;
  oct.group.traverse((o) => {
    if (o.isSprite) sprites += 1;
  });
  assert.equal(sprites, 0, '不應再掛 3D 標牌 Sprite');
  const src = readPrivateTeamSceneBundle();
  assert.doesNotMatch(src, /hover === 'downloadOctopus'\) canvas\.title = octHint/);
  assert.doesNotMatch(src, /canvas\.title = octHint/);
  // 滑鼠（handheld）同樣只靠 pointer／高亮，不寫 title
  assert.doesNotMatch(src, /hover === 'handheld'\) canvas\.title/);
});

test('觸手與身體會隨時間輕輕擺動，本體也會在缸裡換位置；reducedMotion 時停在休姿', () => {
  const oct = buildAquariumOctopus(new THREE.Group());
  updateAquariumOctopus(oct, 0);
  const group0 = oct.group.position.clone();
  const head0 = oct.visual.position.clone();
  const rot0 = oct.visual.rotation.y;
  const ten0 = oct.tentacles[0].rotation.clone();
  updateAquariumOctopus(oct, 1.7);
  assert.ok(oct.visual.position.distanceTo(head0) > 0.001, '會上下或左右浮動');
  assert.notEqual(oct.visual.rotation.y, rot0);
  assert.ok(
    Math.abs(oct.tentacles[0].rotation.x - ten0.x) > 0.001 ||
      Math.abs(oct.tentacles[0].rotation.z - ten0.z) > 0.001,
    '觸手會擺'
  );
  updateAquariumOctopus(oct, 18);
  assertInsideOpeningAndWater(oct.group.position, 'update t=18');
  assert.ok(oct.group.position.distanceTo(group0) > 0.15, '本體要在缸裡換位置，不能只在原地晃');
  const y0 = group0.y;
  const y1 = oct.group.position.y;
  assert.ok(Math.abs(y1 - y0) > 0.08, 'Y 也要離開原本貼缸頂／定點的高度');

  updateAquariumOctopus(oct, 9, { reducedMotion: true });
  const rest = oct.visual.position.clone();
  const restRotY = oct.visual.rotation.y;
  assert.ok(oct.group.position.distanceTo(new THREE.Vector3(
    AQUARIUM_OCTOPUS_POSITION.x,
    AQUARIUM_OCTOPUS_POSITION.y,
    AQUARIUM_OCTOPUS_POSITION.z
  )) < 1e-9, 'reducedMotion 本體停在中層休姿');
  updateAquariumOctopus(oct, 40, { reducedMotion: true });
  assert.ok(oct.visual.position.distanceTo(rest) < 1e-9, 'reducedMotion 忽略時間，身體停在靜姿');
  assert.equal(oct.visual.rotation.y, restRotY);
  assert.ok(oct.group.position.distanceTo(new THREE.Vector3(
    AQUARIUM_OCTOPUS_POSITION.x,
    AQUARIUM_OCTOPUS_POSITION.y,
    AQUARIUM_OCTOPUS_POSITION.z
  )) < 1e-9);
});

test('hover 會微放大並加強輪廓光，離開後恢復', () => {
  const oct = buildAquariumOctopus(new THREE.Group());
  const s0 = oct.visual.scale.x;
  const g0 = oct.glow.material.opacity;
  applyAquariumOctopusHighlight(oct, true);
  assert.ok(oct.visual.scale.x > s0);
  assert.ok(oct.glow.material.opacity > g0);
  assert.equal(oct.hovered, true);
  applyAquariumOctopusHighlight(oct, false);
  assert.equal(oct.visual.scale.x, s0);
  assert.equal(oct.glow.material.opacity, g0);
  assert.equal(oct.hovered, false);
  oct.group.userData.applyHighlight(true);
  assert.ok(oct.visual.scale.x > s0);
});

test('場景會把章魚組進水族箱，預建時推進 clickables，點擊走下載流程', () => {
  const src = readPrivateTeamSceneBundle();
  const page = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const aqua = readFileSync(join(publicRoot, 'js/private-team-scene-aquarium.js'), 'utf8');
  assert.match(aqua, /buildAquariumOctopus\(group\)/);
  assert.match(aqua, /updateAquariumOctopus\(state\.octopus/);
  assert.match(src, /clickables\.push\(octopusGroup\)/);
  assert.match(src, /applyOctopusHover\(hover === 'downloadOctopus'\)/);
  assert.doesNotMatch(src, /canvas\.title = octHint/);
  assert.match(page, /target === 'downloadOctopus'/);
  assert.match(page, /if \(openDownload\) openDownload\(canvas\)/);
  assert.doesNotMatch(page, /data-pt-open-download/);
  assert.match(page, /if \(!isDownloadHudVisibleForFloor\(cur\) && closeDownload\) closeDownload\(\)/);
});
