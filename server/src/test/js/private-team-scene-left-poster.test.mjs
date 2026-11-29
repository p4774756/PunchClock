import assert from 'node:assert/strict';
import test from 'node:test';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule, readPrivateTeamSceneBundle } from './load-public-module.mjs';

const testDir = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(testDir, '../../main/resources/public');
const sceneSrc = readPrivateTeamSceneBundle();
const posterDir = join(publicRoot, 'assets/private-team/posters');

const {
  PRIVATE_TEAM_LEFT_POSTER_IDX_KEY,
  LEFT_WALL_POSTER_URLS,
  parseLeftPosterIndex,
  nextLeftPosterIndex,
  readLeftPosterIndexFromStorage,
  formatLeftPosterIndexForStorage
} = await loadPublicModule('private-team-scene.js');

test('左牆海報索引：預設、輪播與 localStorage', () => {
  assert.equal(PRIVATE_TEAM_LEFT_POSTER_IDX_KEY, 'punchclock.office.leftPosterIdx');
  assert.equal(parseLeftPosterIndex(undefined), 0);
  assert.equal(parseLeftPosterIndex(''), 0);
  assert.equal(parseLeftPosterIndex('2'), 2);
  assert.equal(parseLeftPosterIndex('4'), 0);
  assert.equal(parseLeftPosterIndex('x'), 0);
  assert.equal(nextLeftPosterIndex(0), 1);
  assert.equal(nextLeftPosterIndex(3), 0);
  assert.equal(readLeftPosterIndexFromStorage(() => null), 0);
  assert.equal(readLeftPosterIndexFromStorage(() => '3'), 3);
  assert.equal(readLeftPosterIndexFromStorage(() => '9'), 0);
  assert.equal(formatLeftPosterIndexForStorage(2), '2');
  assert.equal(formatLeftPosterIndexForStorage('bad'), '0');
});

test('左牆海報靜態資源與場景掛載', () => {
  assert.equal(LEFT_WALL_POSTER_URLS.length, 4);
  for (let i = 0; i < LEFT_WALL_POSTER_URLS.length; i++) {
    const url = LEFT_WALL_POSTER_URLS[i];
    const rel = url.replace('/assets/', 'assets/');
    assert.ok(existsSync(join(publicRoot, rel)), url);
  }
  const src = sceneSrc;
  assert.match(src, /leftWallPoster/);
  assert.match(src, /pickRole = 'leftPoster'/);
  assert.match(src, /leftPosterPlayBadge/);
  assert.match(src, /applyLeftPosterHighlight/);
  assert.match(src, /PRIVATE_TEAM_LEFT_POSTER_IDX_KEY/);
  assert.match(src, /clickables\.push\(windowSillHandheld\.group, bubble, leftPosterGroup, journalBoard\.group(, vinylTurntable)?\)/);
  assert.match(src, /target === 'leftPoster'/);
  assert.match(src, /ensurePosterTexture/);
  assert.match(src, /LEFT_POSTER_MARGIN = 0\.07/);
  assert.match(src, /LEFT_POSTER_W = FLOOR_SIZE \* \(1 - 2 \* LEFT_POSTER_MARGIN\)/);
  assert.match(src, /leftPosterGroup\.position\.set\(leftX \+ WALL_THICK \+ 0\.02, wallY, 0\)/);
  assert.match(src, /brassPic/);
});

test('左牆畫燈：兩盞向下 SpotLight、燈罩 emissive、可見光錐', () => {
  const src = sceneSrc;
  const start = src.indexOf("leftPosterGroup.name = 'leftWallPoster'");
  const end = src.indexOf('root.add(leftPosterGroup)');
  assert.ok(start >= 0 && end > start, '左牆海報區塊');
  const block = src.slice(start, end);
  assert.match(block, /function addPicLampHead/);
  assert.equal((block.match(/^  addPicLampHead\(/gm) || []).length, 2, '應掛兩盞畫燈');
  assert.match(
    block,
    /picLampSpot = new THREE\.SpotLight\(0xffc888[\s\S]*?Math\.PI \/ 3\.4/
  );
  assert.doesNotMatch(block, /\bposterSpot\b/);
  assert.doesNotMatch(block, /\bposterPicLight\b/);
  assert.doesNotMatch(block, /\bposterWarmWash\b/);
  assert.doesNotMatch(block, /\bposterConeWash\b/);
  const shadeEmissive = block.match(/shade\.material\.emissiveIntensity\s*=\s*([\d.]+)/g) || [];
  assert.ok(shadeEmissive.length >= 1, '燈罩應設定 emissiveIntensity');
  for (const line of shadeEmissive) {
    const m = line.match(/=\s*([\d.]+)/);
    assert.ok(m && Number(m[1]) >= 0.8, `燈罩 emissiveIntensity 應 >= 0.8，實際 ${m && m[1]}`);
  }
  assert.match(block, /ConeGeometry/);
  assert.match(block, /posterPicLampCone/);
  assert.match(block, /AdditiveBlending/);
  // 光源離牆 0.5 再往下打，整幅畫都被洗亮（舊版貼牆窄光束只亮燈下一小塊，#929）。
  assert.match(block, /picLampSpot\.position\.set\(xOff, posterFrameTopY \+ 0\.16, 0\.52\)/);
  assert.match(block, /picLampSpotTarget\.position\.set\(xOff \* 0\.35, -LEFT_POSTER_H \* 0\.04/);
});

test('左牆壁畫：分離月光洗牆與畫布深度，避免手機 z-fighting 整片閃爍', () => {
  const src = sceneSrc;
  assert.match(src, /LEFT_MOON_WASH_GAP = LEFT_POSTER_W \+ 0\.04/);
  assert.match(src, /addLeftMoonWashSide\('windowMoonlightLeftWall'/);
  assert.match(src, /mesh\.renderOrder = 1/);
  assert.doesNotMatch(src, /lampPoint\.intensity = lampPointBase \* lampPulse/);
  assert.match(src, /posterPlane\.position\.set\(0, 0, 0\.036\)/);
  assert.match(src, /posterPlane\.renderOrder = 3/);
  assert.match(src, /polygonOffset:\s*true/);
  assert.match(src, /picLampCone\.renderOrder = 5/);
  const start = src.indexOf("leftPosterGroup.name = 'leftWallPoster'");
  const end = src.indexOf('root.add(leftPosterGroup)');
  const block = src.slice(start, end);
  assert.doesNotMatch(block, /,\s*0\.018\s*\)/);
  assert.match(block, /,\s*0\.01\s*\)/);
});
test('落地窗接近地板到天花板、左牆畫縮到 0.7 倍', () => {
  const src = readPrivateTeamSceneBundle();
  assert.match(src, /const winBottom = 0\.07;/);
  const h = Number(/const winH = ([0-9.]+);/.exec(src)[1]);
  const wallH = Number(/const wallH = ([0-9.]+);/.exec(src)[1]);
  assert.ok(0.07 + h <= wallH && wallH - (0.07 + h) < 0.15, 'window top should reach near ceiling');
  assert.match(src, /LEFT_POSTER_SCALE = 0\.7/);
  assert.match(src, /LEFT_POSTER_W \*= LEFT_POSTER_SCALE/);
});

test('場景可把左牆電視四角投到螢幕，並隱藏播放鈕', () => {
  const sceneJs = readFileSync(join(publicRoot, 'js/private-team-scene.js'), 'utf8');
  const posterJs = readFileSync(join(publicRoot, 'js/private-team-scene-build-poster.js'), 'utf8');
  assert.match(posterJs, /leftWallPosterPlane/);
  assert.match(sceneJs, /projectLeftPosterQuad\(/);
  assert.match(sceneJs, /setLeftPosterPlaying\(/);
});
