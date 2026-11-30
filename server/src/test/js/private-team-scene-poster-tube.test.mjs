import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

function read(rel) {
  return readFileSync(join(publicRoot, rel), 'utf8');
}

test('一樓後左角有可點的海報捲筒，點了呼叫 cycleLeftPoster', () => {
  const tubeJs = read('js/private-team-scene-build-poster.js');
  const inputJs = read('js/private-team-scene-build-input.js');
  const sceneJs = read('js/private-team-scene.js');
  const pageJs = read('js/private-team-page.js');

  assert.match(tubeJs, /export const POSTER_TUBE_POSITION/);
  assert.match(tubeJs, /export const POSTER_TUBE_HINT = '換海報'/);
  assert.match(tubeJs, /pickRole = 'posterTube'/);
  assert.match(tubeJs, /name = 'posterTube'/);
  assert.match(tubeJs, /posterTubeBucket/);
  assert.match(tubeJs, /posterTubeRoll/);
  assert.match(tubeJs, /posterTubePlaque/);
  assert.match(sceneJs, /buildPosterTube/);
  assert.match(sceneJs, /from '\.\/private-team-scene-build-poster\.js'/);
  assert.match(sceneJs, /buildPosterTube\(\{ root \}\)/);
  assert.match(sceneJs, /clickables\.push\(posterTubeGroup\)/);
  assert.match(inputJs, /if \(target === 'posterTube'\)/);
  assert.match(inputJs, /cycleLeftPoster\(\)/);
  assert.match(inputJs, /if \(tube\) canvas\.title = tubeHint;/);
  assert.match(inputJs, /hover === 'okiStaff' && okiHint/);
  assert.match(inputJs, /hover === 'journal'[\s\S]{0,80}canvas\.title = '留言板'/);
  assert.match(inputJs, /'換海報'/);
  assert.match(inputJs, /applyPosterTubeHover/);
  assert.doesNotMatch(inputJs, /from '\.\/private-team-scene-build-poster-tube\.js'/);
  // 點捲筒不要打開狀態卡或電視。
  const start = inputJs.indexOf("if (target === 'posterTube')");
  assert.ok(start >= 0);
  const block = inputJs.slice(start, inputJs.indexOf("if (target === 'vinyl')", start));
  assert.match(block, /cycleLeftPoster\(\)/);
  assert.doesNotMatch(block, /onActivate/);
  // 點電視仍直接播影片。
  assert.match(pageJs, /if \(target === 'leftPoster'\)/);
  assert.match(pageJs, /tvPlayer\.openFromPoster/);
  assert.match(inputJs, /function cycleLeftPoster\(/);
});

test('海報捲筒放在後左角，不擋樓梯、浴缸、沙發或電視', () => {
  const tubeJs = read('js/private-team-scene-build-poster.js');
  const twoF = read('js/private-team-scene-2f.js');
  // 位置常數寫在 private-team-scene-build-poster.js
  assert.match(tubeJs, /x: -1\.18/);
  assert.match(tubeJs, /z: -1\.22/);
  const x = -1.18;
  const z = -1.22;
  assert.ok(x < -1.0 && z < -1.0, 'should sit in the back-left area');
  const hole = /FLOOR2_STAIR_HOLE = \{ x0: -FLOOR_HALF, x1: ([-\d.]+), z0: ([-\d.]+), z1: FLOOR_HALF \}/.exec(twoF);
  assert.ok(hole, 'stair hole constants');
  const x1 = Number(hole[1]);
  const z0 = Number(hole[2]);
  const inStair = x >= -1.8 && x <= x1 && z >= z0 && z <= 1.8;
  assert.equal(inStair, false, 'must not sit in the front-left stair well');
  const inTub = Math.abs(x - 0) <= 0.9 && z >= 0.08 && z <= 1.22;
  assert.equal(inTub, false, 'must not overlap the aquarium');
  const sofaX = 1.28;
  const sofaZ = -0.3;
  assert.ok(Math.hypot(x - sofaX, z - sofaZ) > 1.2, 'must stay clear of the sofa');
  // 電視在左牆 z=0、約 y=1.22；捲筒在地面後左角，不蓋住畫面。
  assert.ok(Math.abs(z - 0) > 1.0, 'must not sit under the TV centre');
  const standX = -1.42;
  const standZ = -1.64;
  assert.ok(Math.hypot(x - standX, z - standZ) > 0.4, 'must stay clear of the handheld corner stand');
});

