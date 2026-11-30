import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const {
  DESK_CHAIR_SPRITE_URL,
  SWIM_CAM_MAX_PITCH_ABS,
  SWIM_CAM_LOOK_Y,
  SWIM_CAM_LOOK_Y_MAX,
  SWIM_CAM_OFFICE_BASE,
  SWIM_CAM_PITCH,
  SWIM_CAM_PITCH_NARROW,
  SWIM_CAM_RISE,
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

test('鍵盤輸入：WASD／方向鍵上浮下潛與左右，E／Q 游遠游近；輸入框不搶鍵', () => {
  const keys = new Set(['KeyW', 'KeyA']);
  const i = swimInputFromKeySet(keys);
  assert.equal(i.y, 1);
  assert.equal(i.x, -1);
  assert.equal(i.z, 0);
  assert.equal(swimInputFromKeySet(new Set(['ArrowUp'])).y, 1);
  assert.equal(swimInputFromKeySet(new Set(['KeyS'])).y, -1);
  assert.equal(swimInputFromKeySet(new Set(['ArrowDown'])).y, -1);
  assert.equal(swimInputFromKeySet(new Set(['Space'])).y, 1);
  assert.equal(swimInputFromKeySet(new Set(['ShiftLeft'])).y, -1);
  assert.equal(swimInputFromKeySet(new Set(['KeyE'])).z, 1);
  assert.equal(swimInputFromKeySet(new Set(['KeyE'])).y, 0);
  assert.equal(swimInputFromKeySet(new Set(['KeyQ'])).z, -1);
  assert.equal(swimInputFromKeySet(new Set(['KeyQ'])).y, 0);
  assert.equal(swimInputFromKeySet(new Set(['KeyW'])).z, 0);
  assert.equal(isEditableKeyboardTarget({ tagName: 'INPUT' }), true);
  assert.equal(isEditableKeyboardTarget({ tagName: 'DIV' }), false);
  assert.equal(swimStrokeFrame(0, true), 'a');
  assert.equal(swimStrokeFrame(280, true), 'b');
  assert.equal(swimFlipFromVelocity(-0.2, 0, { x: 1, z: 0 }, false), true);
  assert.equal(swimFlipFromVelocity(0.2, 0, { x: 1, z: 0 }, true), false);
});

const HOME_LOOK = { x: 0, y: 0.92, z: -0.08 };

test('潛水鏡頭平視水族箱：相機降到缸高，方位維持正面 3/4，俯仰幾乎水平', () => {
  const deep = { x: 0.4, y: -2.4, z: 0.2 };
  const framing = swimCameraFraming(deep, HOME_LOOK, { narrowPortrait: false, defaultYaw: 0, defaultZoom: 1 });
  assert.ok(framing.pitch <= -0.05 && framing.pitch >= -0.12, 'pitch ' + framing.pitch);
  assert.ok(framing.look.y < 0 && framing.look.y >= -2.2);
  assert.ok(framing.look.y <= SWIM_CAM_LOOK_Y_MAX);
  assert.ok(framing.base.y < 0, 'camera must sit below the 1F floor, got base.y=' + framing.base.y);
  assert.ok(framing.base.y > framing.look.y, 'camera a bit above the look point');
  assert.ok(Math.abs(framing.base.y - (framing.look.y + SWIM_CAM_RISE)) < 1e-9);
  // Same 3/4 azimuth as the office rig (xz from look to base).
  const officeDx = SWIM_CAM_OFFICE_BASE.x - HOME_LOOK.x;
  const officeDz = SWIM_CAM_OFFICE_BASE.z - HOME_LOOK.z;
  const swimDx = framing.base.x - framing.look.x;
  const swimDz = framing.base.z - framing.look.z;
  assert.ok(Math.abs(swimDx / swimDz - officeDx / officeDz) < 1e-6);
  assert.equal(framing.look.x, HOME_LOOK.x + deep.x * 0.16);
  // Gentle y follow, not the old swimmer-tracking look (pos.y + 0.42 or min(home, pos.y+0.55)).
  assert.notEqual(framing.look.y, deep.y + 0.42);
  assert.notEqual(framing.look.y, Math.min(HOME_LOOK.y, deep.y + 0.55));
  // Mid-depth swimmer must not be framed like the old "look at pos.y + 0.55" formula.
  const midPos = { x: 0.4, y: -1.0, z: 0.2 };
  const midFrame = swimCameraFraming(midPos, HOME_LOOK, { narrowPortrait: false });
  assert.ok(Math.abs(midFrame.look.y - (midPos.y + 0.55)) > 0.4);

  const mid = swimCameraFraming({ x: 0.4, y: -1.45, z: 0.2 }, HOME_LOOK, { narrowPortrait: false });
  const low = swimCameraFraming({ x: 0.4, y: -2.2, z: 0.2 }, HOME_LOOK, { narrowPortrait: false });
  assert.ok(low.look.y < mid.look.y, 'should gently follow swimmer depth');

  const mobile = swimCameraFraming(deep, HOME_LOOK, {
    narrowPortrait: true,
    defaultYaw: -0.25,
    defaultZoom: 1.52
  });
  assert.ok(mobile.pitch <= -0.05 && mobile.pitch >= -0.12);
  assert.equal(mobile.yaw, -0.25);
  assert.equal(mobile.zoom, 1);
  assert.ok(mobile.base.y < 0);
  const deskDist = Math.hypot(framing.base.x - framing.look.x, framing.base.z - framing.look.z);
  const mobDist = Math.hypot(mobile.base.x - mobile.look.x, mobile.base.z - mobile.look.z);
  assert.ok(mobDist > deskDist, '412 should sit farther back to fit tank width');

  const look = swimLookTarget(deep, HOME_LOOK);
  assert.equal(look.y, framing.look.y);
});

test('潛水鏡頭：未手動環視時輕跟並降下機位；已環視則不覆寫；上岸回辦公室高度', () => {
  let state = {
    look: { ...HOME_LOOK },
    base: { ...SWIM_CAM_OFFICE_BASE },
    pitch: 0,
    yaw: 0,
    zoom: 1,
    userAdjustedOrbit: false,
    userAdjustedZoom: false,
    active: false
  };
  const deep = { x: 1.2, y: -2.5, z: -0.8 };
  const opts = { dtMs: 50, narrowPortrait: false, defaultYaw: 0, defaultZoom: 1, camBaseHome: SWIM_CAM_OFFICE_BASE };
  for (let i = 0; i < 80; i++) {
    state = stepSwimCamera(state, deep, HOME_LOOK, opts);
  }
  assert.equal(state.active, true);
  assert.ok(state.pitch <= -0.05 && state.pitch >= -0.12);
  assert.ok(state.look.y < 0 && state.look.y >= -2.2);
  assert.ok(state.base.y < 0, 'settled camera below the 1F floor, got ' + state.base.y);
  assert.ok(Math.abs(state.look.x - (HOME_LOOK.x + deep.x * 0.16)) < 0.02);

  const heldPitch = -0.7;
  state.userAdjustedOrbit = true;
  state.pitch = heldPitch;
  const heldLook = { ...state.look };
  const heldBase = { ...state.base };
  state = stepSwimCamera(state, deep, HOME_LOOK, { ...opts, dtMs: 200 });
  assert.equal(state.pitch, heldPitch);
  assert.equal(state.look.x, heldLook.x);
  assert.equal(state.look.y, heldLook.y);
  assert.equal(state.base.y, heldBase.y);

  for (let i = 0; i < 80; i++) {
    state = stepSwimCamera(state, null, HOME_LOOK, opts);
  }
  assert.equal(state.active, false);
  assert.equal(state.pitch, 0);
  assert.equal(state.look.y, HOME_LOOK.y);
  assert.equal(state.base.y, SWIM_CAM_OFFICE_BASE.y);
  assert.equal(state.userAdjustedOrbit, false);
});
