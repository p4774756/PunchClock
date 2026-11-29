import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const {
  DESK_CHAIR_SPRITE_URL,
  SWIM_CAM_MAX_PITCH_ABS,
  applySwimMovement,
  clampSwimPosition,
  defaultSwimBounds,
  secretarySwimSpriteUrl,
  secretarySwimSpriteUrlsForOutfit,
  shouldParkDeskChair,
  stepSwimCamera,
  swimCameraFraming,
  swimFlipFromVelocity,
  swimInputFromKeySet,
  swimLookTarget,
  swimStrokeFrame,
  isEditableKeyboardTarget
} = await loadPublicModule('private-team-scene-swim.js');

const { secretaryDiveStateAt, diveEnterMsBeforeSwim, DIVE_GEOM_DEFAULTS } = await loadPublicModule(
  'private-team-scene-dive.js'
);

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

function readWebp(rel) {
  const buf = readFileSync(join(publicRoot, rel.replace(/^\//, '')));
  assert.equal(buf.toString('ascii', 0, 4), 'RIFF');
  assert.equal(buf.toString('ascii', 8, 12), 'WEBP');
}

test('游泳姿勢不是 idle／坐姿，預設與舞台服都有兩幀貼圖', () => {
  const geom = Object.assign({}, DIVE_GEOM_DEFAULTS, { fromLounge: false });
  const swim = secretaryDiveStateAt(diveEnterMsBeforeSwim(false, false) + 80, geom);
  assert.equal(swim.phase, 'swim');
  assert.equal(swim.sprite, 'swim');
  assert.notEqual(swim.sprite, 'idle');
  for (const id of ['default', 'stage']) {
    const urls = secretarySwimSpriteUrlsForOutfit(id);
    assert.equal(urls.length, 2);
    assert.equal(urls[0], secretarySwimSpriteUrl(id, 'a'));
    assert.equal(urls[1], secretarySwimSpriteUrl(id, 'b'));
    urls.forEach(readWebp);
  }
});

test('從桌位跳水時椅子要留守；從沙發出發則不必再放椅子', () => {
  assert.equal(shouldParkDeskChair(false), true);
  assert.equal(shouldParkDeskChair(true), false);
  readWebp(DESK_CHAIR_SPRITE_URL);
  const page = readFileSync(join(publicRoot, 'js/private-team-scene-build-secretary.js'), 'utf8');
  assert.match(page, /setDeskChairVisible\(shouldParkDeskChair/);
  assert.match(page, /secretaryDeskChair/);
});

test('移動會被夾在水族箱範圍內，不會穿出缸壁或沉到缸底下面', () => {
  const bounds = defaultSwimBounds(0.028);
  assert.ok(bounds.maxX - bounds.minX > 2);
  assert.ok(bounds.maxY < 0.028);
  assert.ok(bounds.minY > -3.2);
  const outside = clampSwimPosition({ x: 20, y: 5, z: -20 }, bounds, 0.3);
  assert.ok(outside.x <= bounds.maxX - 0.3 + 1e-9);
  assert.ok(outside.x >= bounds.minX + 0.3 - 1e-9);
  assert.ok(outside.z <= bounds.maxZ - 0.3 + 1e-9);
  assert.ok(outside.y <= bounds.maxY + 1e-9);
  assert.ok(outside.y >= bounds.minY - 1e-9);

  const mid = { x: 0, y: -1.2, z: 0.04 };
  const left = applySwimMovement(mid, { x: -1, y: 0, z: 0 }, 0.2, bounds, {
    camForward: { x: 0, z: -1 },
    camRight: { x: 1, z: 0 },
    speed: 1,
    waterY: 0.028
  });
  assert.ok(left.x < mid.x);
  const long = applySwimMovement(mid, { x: 0, y: -1, z: 0 }, 8, bounds, {
    camForward: { x: 0, z: -1 },
    camRight: { x: 1, z: 0 },
    vSpeed: 2,
    waterY: 0.028
  });
  assert.ok(long.y >= bounds.minY - 1e-9);
  assert.ok(long.y <= mid.y);
});

test('鍵盤輸入：WASD／方向鍵與 Space、Shift、Q／E；輸入框不搶鍵', () => {
  const keys = new Set(['KeyW', 'KeyA']);
  const i = swimInputFromKeySet(keys);
  assert.equal(i.z, 1);
  assert.equal(i.x, -1);
  assert.equal(swimInputFromKeySet(new Set(['Space'])).y, 1);
  assert.equal(swimInputFromKeySet(new Set(['ShiftLeft'])).y, -1);
  assert.equal(swimInputFromKeySet(new Set(['KeyE'])).y, 1);
  assert.equal(swimInputFromKeySet(new Set(['KeyQ'])).y, -1);
  assert.equal(isEditableKeyboardTarget({ tagName: 'INPUT' }), true);
  assert.equal(isEditableKeyboardTarget({ tagName: 'DIV' }), false);
  assert.equal(swimStrokeFrame(0, true), 'a');
  assert.equal(swimStrokeFrame(280, true), 'b');
  assert.equal(swimFlipFromVelocity(-0.2, 0, { x: 1, z: 0 }, false), true);
  assert.equal(swimFlipFromVelocity(0.2, 0, { x: 1, z: 0 }, true), false);
});

const HOME_LOOK = { x: 0, y: 0.92, z: -0.08 };

test('潛水鏡頭對準水族箱：窄螢幕 look 降到缸中、拉遠，但不會變成舊的俯視算法', () => {
  const deep = { x: 0.4, y: -2.4, z: 0.2 };
  const framing = swimCameraFraming(deep, HOME_LOOK, { narrowPortrait: false, defaultYaw: 0, defaultZoom: 1 });
  assert.ok(Math.abs(framing.pitch) < SWIM_CAM_MAX_PITCH_ABS);
  assert.ok(framing.pitch > -0.3);
  assert.equal(framing.look.x, HOME_LOOK.x + deep.x * 0.12);
  assert.ok(framing.zoom > 1);
  const oldStyleY = Math.min(HOME_LOOK.y, deep.y + 0.55);
  assert.ok(framing.look.y > oldStyleY + 1, 'must not track swimmer depth the way the old camera did');

  const mobile = swimCameraFraming(deep, HOME_LOOK, {
    narrowPortrait: true,
    defaultYaw: -0.25,
    defaultZoom: 1.52
  });
  assert.ok(Math.abs(mobile.pitch) < SWIM_CAM_MAX_PITCH_ABS);
  assert.ok(mobile.pitch < 0);
  assert.equal(mobile.yaw, -0.25);
  assert.ok(mobile.zoom > 1.52);
  assert.ok(mobile.look.y < 0, 'mobile look should drop to tank mid, got ' + mobile.look.y);
  assert.ok(mobile.look.y > -2, 'must not drop as far as the old swimmer-tracking look');
  assert.ok(mobile.look.y > oldStyleY + 0.5);

  const look = swimLookTarget(deep, HOME_LOOK);
  assert.equal(look.y, framing.look.y);
  assert.notEqual(look.y, deep.y + 0.42);
});

test('潛水鏡頭：未手動環視時輕跟水平位置；已環視則不覆寫俯仰', () => {
  let state = {
    look: { ...HOME_LOOK },
    pitch: 0,
    yaw: 0,
    zoom: 1,
    userAdjustedOrbit: false,
    userAdjustedZoom: false,
    active: false
  };
  const deep = { x: 1.2, y: -2.5, z: -0.8 };
  for (let i = 0; i < 80; i++) {
    state = stepSwimCamera(state, deep, HOME_LOOK, { dtMs: 50, narrowPortrait: false, defaultYaw: 0, defaultZoom: 1 });
  }
  assert.equal(state.active, true);
  assert.ok(Math.abs(state.pitch) < SWIM_CAM_MAX_PITCH_ABS);
  assert.ok(state.look.y < HOME_LOOK.y);
  assert.ok(state.look.y > -1.2);
  assert.ok(Math.abs(state.look.x - (HOME_LOOK.x + deep.x * 0.12)) < 0.02);

  const heldPitch = -0.7;
  state.userAdjustedOrbit = true;
  state.pitch = heldPitch;
  const heldLook = { ...state.look };
  state = stepSwimCamera(state, deep, HOME_LOOK, { dtMs: 200, narrowPortrait: false, defaultYaw: 0, defaultZoom: 1 });
  assert.equal(state.pitch, heldPitch);
  assert.equal(state.look.x, heldLook.x);
  assert.equal(state.look.y, heldLook.y);

  // 上岸後回到辦公室預設鏡頭
  for (let i = 0; i < 80; i++) {
    state = stepSwimCamera(state, null, HOME_LOOK, { dtMs: 50, narrowPortrait: false, defaultYaw: 0, defaultZoom: 1 });
  }
  assert.equal(state.active, false);
  assert.equal(state.pitch, 0);
  assert.equal(state.look.y, HOME_LOOK.y);
  assert.equal(state.userAdjustedOrbit, false);
});
