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
  AQUARIUM_OCTOPUS_HINT,
  AQUARIUM_OCTOPUS_NAME,
  AQUARIUM_OCTOPUS_COLOR,
  AQUARIUM_OCTOPUS_POSITION,
  AQUARIUM_OCTOPUS_HINT_LOCAL_Y,
  buildAquariumOctopus,
  updateAquariumOctopus,
  applyAquariumOctopusHighlight,
  aquariumOctopusPickRadius
} = await loadPublicModule('private-team-scene-octopus.js');
const { PRIVATE_TEAM_FISH_SCHOOLS, PRIVATE_TEAM_TUB_RIM_TOP_Y } = await loadPublicModule('private-team-scene-aquarium.js');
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

test('小章魚有珊瑚粉色、大眼睛、觸手、命中盒與下載提示', () => {
  const parent = new THREE.Group();
  const oct = buildAquariumOctopus(parent);
  assert.equal(oct.group.name, AQUARIUM_OCTOPUS_NAME);
  assert.equal(oct.group.userData.pickRole, AQUARIUM_OCTOPUS_PICK_ROLE);
  assert.equal(AQUARIUM_OCTOPUS_PICK_ROLE, 'downloadOctopus');
  assert.equal(oct.group.userData.hint, AQUARIUM_OCTOPUS_HINT);
  assert.equal(AQUARIUM_OCTOPUS_HINT, '下載小寶貝 App');
  assert.equal(typeof oct.group.userData.applyHighlight, 'function');
  assert.equal(parent.children.includes(oct.group), true);

  assert.ok(findByName(oct.group, 'aquariumOctopusHead'));
  assert.ok(findByName(oct.group, 'aquariumOctopusGlow'));
  assert.equal(oct.tentacles.length, 8);
  assert.equal(countByName(oct.group, 'aquariumOctopusEye'), 2);
  assert.equal(countByName(oct.group, 'aquariumOctopusPupil'), 2);
  assert.equal(countByName(oct.group, 'aquariumOctopusEyeShine'), 2);
  assert.ok(oct.bubbles.length >= 3);
  assert.ok(findByName(oct.group, 'aquariumOctopusHint'));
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

test('小章魚位置在浴缸開口近水面，避開礁石與磚框', () => {
  const p = AQUARIUM_OCTOPUS_POSITION;
  // 與 private-team-scene-build-tub.js 的 TUB_CX／TUB_CZ／IN_HW／IN_HD 對齊。
  const TUB_CX = 0;
  const TUB_CZ = 0.64;
  const IN_HW = 0.79;
  const IN_HD = 0.47;
  const MARGIN = 0.18;
  assert.ok(Math.abs(p.x - TUB_CX) < IN_HW - MARGIN, 'x 要在開口內、離開磚框');
  assert.ok(Math.abs(p.z - TUB_CZ) < IN_HD - MARGIN, 'z 要在開口內、離開磚框');
  assert.ok(p.y < PRIVATE_TEAM_WATER_Y - 0.08, '整隻潛在水面下');
  assert.ok(p.y > -0.5, '要夠淺，斜俯視才不會透視到磚框底下');
  for (const rf of PRIVATE_TEAM_REEFS) {
    const dx = p.x - rf.x;
    const dz = p.z - rf.z;
    const dist = Math.hypot(dx, dz);
    // 近水面的章魚只要水平距離不要直接插進礁心；礁頂約在 -2.2 以下。
    assert.ok(dist > 0.15, `離礁心太近: reef(${rf.x},${rf.z}) dist=${dist}`);
  }
});

test('下載提示牌在水面／磚框之上，且不被地板深度裁切', () => {
  const oct = buildAquariumOctopus(new THREE.Group());
  const hint = oct.hint;
  assert.equal(hint.material.depthTest, false);
  assert.ok(hint.renderOrder >= 10);
  assert.equal(AQUARIUM_OCTOPUS_HINT_LOCAL_Y, hint.position.y);
  const bottomY = AQUARIUM_OCTOPUS_POSITION.y + hint.position.y - hint.scale.y / 2;
  assert.ok(bottomY > PRIVATE_TEAM_TUB_RIM_TOP_Y, `提示牌下緣 ${bottomY} 必須高於磚框頂`);
  assert.ok(bottomY > PRIVATE_TEAM_WATER_Y, `提示牌下緣必須高於水面`);
  updateAquariumOctopus(oct, 1.7);
  const bottomY2 = AQUARIUM_OCTOPUS_POSITION.y + oct.hint.position.y - oct.hint.scale.y / 2;
  assert.ok(bottomY2 > PRIVATE_TEAM_TUB_RIM_TOP_Y);
  updateAquariumOctopus(oct, 2.4, { reducedMotion: true });
  const bottomY3 = AQUARIUM_OCTOPUS_POSITION.y + oct.hint.position.y - oct.hint.scale.y / 2;
  assert.ok(bottomY3 > PRIVATE_TEAM_TUB_RIM_TOP_Y);
});

test('觸手與身體會隨時間輕輕擺動，reducedMotion 時停在原處', () => {
  const oct = buildAquariumOctopus(new THREE.Group());
  updateAquariumOctopus(oct, 0);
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
  const mid = oct.visual.position.clone();
  updateAquariumOctopus(oct, 2.5, { reducedMotion: true });
  // t 被忽略，回到 t=0 的靜姿
  updateAquariumOctopus(oct, 0);
  const rest = oct.visual.position.clone();
  updateAquariumOctopus(oct, 9, { reducedMotion: true });
  assert.ok(oct.visual.position.distanceTo(rest) < 1e-9);
  void mid;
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
  assert.match(src, /hover === 'downloadOctopus'\) canvas\.title = octHint/);
  assert.match(page, /target === 'downloadOctopus'/);
  assert.match(page, /if \(openDownload\) openDownload\(canvas\)/);
  assert.doesNotMatch(page, /data-pt-open-download/);
  assert.match(page, /if \(!isDownloadHudVisibleForFloor\(cur\) && closeDownload\) closeDownload\(\)/);
});
