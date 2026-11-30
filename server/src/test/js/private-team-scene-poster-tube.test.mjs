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

test('換海報捲軸橫躺在旋轉梯與水池之間的地上，不擋樓梯、水池、盆栽、全息面板或特助桌', () => {
  const tubeJs = read('js/private-team-scene-build-poster.js');
  const twoF = read('js/private-team-scene-2f.js');
  const oki = read('js/private-team-scene-oki-staff.js');
  assert.match(tubeJs, /x: -1\.18,/);
  assert.match(tubeJs, /z: 0\.2\n/);
  assert.match(tubeJs, /stick\.rotation\.x = Math\.PI \/ 2/, '捲軸要橫躺');
  const x = -1.18;
  const z = 0.2;
  const halfLen = 0.39; // 點擊盒半長（含轉角），保守估計
  assert.ok(x < -1.0 && z > -0.2 && z < 0.9, '要在房間左前方、電視牆下方');
  const hole = /FLOOR2_STAIR_HOLE = \{ x0: -FLOOR_HALF, x1: ([-\d.]+), z0: ([-\d.]+), z1: FLOOR_HALF \}/.exec(twoF);
  assert.ok(hole, 'stair hole constants');
  assert.ok(z + halfLen < Number(hole[2]), '不能伸進樓梯井');
  assert.ok(x + 0.25 < -0.9, '不能碰到水池');
  assert.ok(Math.hypot(x - -1.15, z - 0.82) > 0.4, '離盆栽要有距離');
  assert.ok(Math.hypot(x - -0.96, z - 0.94) > 0.6, '離全息面板要有距離');
  const desk = /OKI_STAFF_DESK_POSITION = \{ x: ([-\d.]+), z: ([-\d.]+) \}/.exec(oki);
  assert.ok(desk);
  assert.ok(Math.hypot(x - Number(desk[1]), z - Number(desk[2])) > 1.0, '要離特助的桌子夠遠，不會再被她擋住');
  assert.ok(x - 0.25 > -1.8 + 0.1, '不能穿進左牆');
});
