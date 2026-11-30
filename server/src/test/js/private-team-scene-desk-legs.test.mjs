import assert from 'node:assert/strict';
import test from 'node:test';
import { existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule, readPrivateTeamSceneBundle } from './load-public-module.mjs';

const {
  SECRETARY_DESK_LEGS_URL,
  SECRETARY_DESK_SPRITE_PX,
  SECRETARY_DESK_LEGS_PX,
  secretaryDeskLegsShouldShow,
  secretaryDeskLegsLayout,
  syncSecretaryDeskLegs
} = await loadPublicModule('private-team-scene-desk-legs.js');
const { UNDERWATER_TINT_FADE_DESK, underwaterTintCacheKey } = await loadPublicModule(
  'private-team-scene-room.js'
);

const here = dirname(fileURLToPath(import.meta.url));
const asset = join(
  here,
  '../../main/resources/public/assets/private-team/secretary-desk-legs.webp'
);

test('腿部貼圖存在且路徑正確', () => {
  assert.equal(SECRETARY_DESK_LEGS_URL, '/assets/private-team/secretary-desk-legs.webp');
  assert.equal(existsSync(asset), true);
});

test('水池、沙發與潛水都不顯示椅腳補腿，只有明確的桌邊坐姿才顯示', () => {
  assert.equal(secretaryDeskLegsShouldShow({ inLoungePose: false, divePlayback: false }), false);
  assert.equal(secretaryDeskLegsShouldShow({ inLoungePose: false, divePlayback: false, inPoolPose: true }), false);
  assert.equal(secretaryDeskLegsShouldShow({ inLoungePose: true, divePlayback: false }), false);
  assert.equal(secretaryDeskLegsShouldShow({ inLoungePose: false, divePlayback: true }), false);
  assert.equal(secretaryDeskLegsShouldShow({ inLoungePose: true, divePlayback: true }), false);
  assert.equal(secretaryDeskLegsShouldShow({ atDesk: true, inLoungePose: false, divePlayback: false }), true);
  assert.equal(secretaryDeskLegsShouldShow({ atDesk: true, inPoolPose: true }), false);
});

test('腿部平面對準立繪裁切線，並往下延伸', () => {
  const H = 1.42;
  const baseY = H / 2 + 0.02;
  const layout = secretaryDeskLegsLayout(H, baseY);
  assert.ok(layout.width > 0 && layout.height > 0);
  const unit = H / SECRETARY_DESK_SPRITE_PX.h;
  const spriteW = H * (SECRETARY_DESK_SPRITE_PX.w / SECRETARY_DESK_SPRITE_PX.h);
  const spriteTop = baseY + H / 2;
  const legsTop = layout.y + layout.height / 2;
  const legsBottom = layout.y - layout.height / 2;
  const expectedTop = spriteTop - SECRETARY_DESK_LEGS_PX.originY * unit;
  assert.ok(Math.abs(legsTop - expectedTop) < 1e-9);
  // 貼圖上緣略疊在裁切線上（originY < 768），下緣低於立繪底。
  assert.ok(SECRETARY_DESK_LEGS_PX.originY < SECRETARY_DESK_SPRITE_PX.h);
  const spriteBottom = baseY - H / 2;
  assert.ok(legsBottom < spriteBottom - 0.2);
  const cx = -spriteW / 2 + (SECRETARY_DESK_LEGS_PX.originX + SECRETARY_DESK_LEGS_PX.w / 2) * unit;
  assert.ok(Math.abs(layout.x - cx) < 1e-9);
  assert.deepEqual(secretaryDeskLegsLayout(NaN, baseY), { width: 0, height: 0, x: 0, y: 0 });
});

test('sync 會跟著立繪翻轉，腿垂直下垂並只繞 Y 對鏡頭', () => {
  const H = 1.42;
  const baseY = H / 2 + 0.02;
  const layout = secretaryDeskLegsLayout(H, baseY, H * (624 / 768));
  const sprite = {
    position: { x: 0, y: baseY, z: 0.01 },
    scale: { x: -1, y: 1, z: 1 },
    quaternion: { _x: 0.3, _y: 0.2, _z: 0, _w: 1 },
    geometry: { parameters: { width: H * (624 / 768), height: H } }
  };
  const looked = [];
  const legs = {
    visible: true,
    position: { set(x, y, z) { this.x = x; this.y = y; this.z = z; } },
    scale: { set(x, y, z) { this.x = x; this.y = y; this.z = z; } },
    quaternion: { identity() { this.reset = true; } },
    getWorldPosition(t) { t.y = 0.1; return t; },
    lookAt(x, y, z) { looked.push([x, y, z]); }
  };
  syncSecretaryDeskLegs(legs, sprite, H, baseY, { x: 3.25, y: 3.5, z: 4.15 });
  assert.equal(legs.scale.x, -1);
  assert.ok(Math.abs(legs.position.x - layout.x * -1) < 1e-9);
  assert.ok(Math.abs(legs.position.y - layout.y) < 1e-9);
  assert.equal(legs.position.z, 0);
  assert.equal(looked.length, 1);
  assert.equal(looked[0][0], 3.25);
  assert.equal(looked[0][2], 4.15);
  assert.equal(looked[0][1], 0.1);
});

test('一樓俯視關閉 depthTest，從地下室往上看則打開', () => {
  const H = 1.42;
  const baseY = H / 2 + 0.02;
  function makeLegs() {
    return {
      visible: true,
      position: { set(x, y, z) { this.x = x; this.y = y; this.z = z; } },
      scale: { set(x, y, z) { this.x = x; this.y = y; this.z = z; } },
      material: { depthTest: true },
      getWorldPosition(t) { t.y = 0.1; return t; },
      lookAt() {}
    };
  }
  const sprite = {
    position: { x: 0, y: baseY, z: 0 },
    scale: { x: 1, y: 1, z: 1 },
    geometry: { parameters: { width: H * (624 / 768), height: H } }
  };
  const fromAbove = makeLegs();
  syncSecretaryDeskLegs(fromAbove, sprite, H, baseY, { x: 3.25, y: 3.5, z: 4.15 });
  assert.equal(fromAbove.material.depthTest, false);
  const fromBelow = makeLegs();
  syncSecretaryDeskLegs(fromBelow, sprite, H, baseY, { x: 0.2, y: -1.4, z: 1.1 });
  assert.equal(fromBelow.material.depthTest, true);
  const noCam = makeLegs();
  syncSecretaryDeskLegs(noCam, sprite, H, baseY);
  assert.equal(noCam.material.depthTest, true);
});

test('前台淡出比預設更慢，裁切線附近不會立刻消失', () => {
  const desk = UNDERWATER_TINT_FADE_DESK;
  assert.ok(desk.alphaStart > 0.2);
  assert.ok(desk.alphaEnd > desk.alphaStart);
  assert.ok(desk.alphaStart > 0.12);
  assert.match(underwaterTintCacheKey(desk), /^secretary-underwater-tint-v3:/);
});

test('場景有接上前台腿部模組，且不會重開預設泡澡腿', () => {
  const src = readPrivateTeamSceneBundle();
  assert.match(src, /secretaryDeskLegsShouldShow/);
  assert.match(src, /syncSecretaryDeskLegs/);
  assert.match(src, /SECRETARY_DESK_LEGS_URL/);
  assert.match(src, /UNDERWATER_TINT_FADE_DESK/);
  assert.match(src, /PRIVATE_TEAM_BATH_LEGS_VISIBLE/);
});
