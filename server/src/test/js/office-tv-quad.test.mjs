import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  OFFICE_TV_INWALL_MIN_WIDTH,
  OFFICE_TV_INWALL_LAYOUT,
  OFFICE_TV_FLOATING_SCALE,
  OFFICE_TV_FLOATING_FORWARD,
  officeTvPosterLocalCorners,
  officeTvFloatingViewportBox,
  officeTvQuadOverflow,
  officeTvWallFacingYaw,
  OFFICE_TV_FLOATING_MARGIN_NARROW,
  fitOfficeTvFloatingOrbit,
  isOfficeTvMobileViewport,
  shouldUseOfficeTvModalFallback,
  quadScreenSize,
  rectangleToQuadMatrix3d,
  applyPointByMatrix3d
} = await loadPublicModule('office-tv-quad.js');

test('只有手機、而且投影寬度太窄時才改開浮窗', () => {
  assert.equal(isOfficeTvMobileViewport(412), true);
  assert.equal(isOfficeTvMobileViewport(1280), false);
  assert.equal(shouldUseOfficeTvModalFallback({ isMobile: false, screenWidth: 80 }), false);
  assert.equal(shouldUseOfficeTvModalFallback({
    isMobile: true,
    screenWidth: OFFICE_TV_INWALL_MIN_WIDTH - 1
  }), true);
  assert.equal(shouldUseOfficeTvModalFallback({
    isMobile: true,
    screenWidth: OFFICE_TV_INWALL_MIN_WIDTH
  }), false);
});

test('矩形對到自己時，四個角會對回去', () => {
  const w = OFFICE_TV_INWALL_LAYOUT.width;
  const h = OFFICE_TV_INWALL_LAYOUT.height;
  const tl = { x: 0, y: 0 };
  const tr = { x: w, y: 0 };
  const br = { x: w, y: h };
  const bl = { x: 0, y: h };
  const mapped = rectangleToQuadMatrix3d(w, h, tl, tr, br, bl);
  assert.equal(mapped.ok, true);
  const p0 = applyPointByMatrix3d(mapped.matrix3d, 0, 0);
  const p1 = applyPointByMatrix3d(mapped.matrix3d, w, 0);
  const p2 = applyPointByMatrix3d(mapped.matrix3d, w, h);
  const p3 = applyPointByMatrix3d(mapped.matrix3d, 0, h);
  assert.ok(Math.abs(p0.x - 0) < 1e-6 && Math.abs(p0.y - 0) < 1e-6);
  assert.ok(Math.abs(p1.x - w) < 1e-6 && Math.abs(p1.y - 0) < 1e-6);
  assert.ok(Math.abs(p2.x - w) < 1e-6 && Math.abs(p2.y - h) < 1e-6);
  assert.ok(Math.abs(p3.x - 0) < 1e-6 && Math.abs(p3.y - h) < 1e-6);
});

test('矩形對到平移與梯形時，四個角會對到目標', () => {
  const w = 640;
  const h = 360;
  const tl = { x: 40, y: 80 };
  const tr = { x: 280, y: 60 };
  const br = { x: 300, y: 220 };
  const bl = { x: 20, y: 200 };
  const mapped = rectangleToQuadMatrix3d(w, h, tl, tr, br, bl);
  assert.equal(mapped.ok, true);
  const pts = [
    [0, 0, tl],
    [w, 0, tr],
    [w, h, br],
    [0, h, bl]
  ];
  for (const [x, y, dest] of pts) {
    const p = applyPointByMatrix3d(mapped.matrix3d, x, y);
    assert.ok(Math.abs(p.x - dest.x) < 0.02, `x ${p.x} vs ${dest.x}`);
    assert.ok(Math.abs(p.y - dest.y) < 0.02, `y ${p.y} vs ${dest.y}`);
  }
  const size = quadScreenSize(tl, tr, br, bl);
  assert.ok(size.width > 200 && size.height > 100);
});

test('空中投影角點與牆平行：同一朝向，只有放大與往前偏移', () => {
  const w = 2.0;
  const h = 1.125;
  const wall = officeTvPosterLocalCorners(w, h);
  assert.equal(wall.tl.z, 0);
  assert.equal(wall.tr.z, 0);
  assert.equal(wall.br.z, 0);
  assert.equal(wall.bl.z, 0);
  assert.equal(wall.tl.x, -1);
  assert.equal(wall.tr.x, 1);
  assert.equal(wall.tl.y, wall.tr.y);
  assert.equal(wall.bl.y, wall.br.y);

  const opts = { scale: OFFICE_TV_FLOATING_SCALE, forward: OFFICE_TV_FLOATING_FORWARD };
  const float = officeTvPosterLocalCorners(w, h, opts);
  // 四角同一 forward，沒有側轉（沒有左右不同的 z）。
  assert.equal(float.tl.z, OFFICE_TV_FLOATING_FORWARD);
  assert.equal(float.tr.z, OFFICE_TV_FLOATING_FORWARD);
  assert.equal(float.br.z, OFFICE_TV_FLOATING_FORWARD);
  assert.equal(float.bl.z, OFFICE_TV_FLOATING_FORWARD);
  assert.equal(float.tl.x, -float.tr.x);
  assert.equal(float.bl.x, -float.br.x);
  assert.equal(float.tl.y, float.tr.y);
  assert.equal(float.bl.y, float.br.y);
  assert.ok(Math.abs(float.tr.x - wall.tr.x * OFFICE_TV_FLOATING_SCALE) < 1e-10);
  assert.ok(Math.abs(float.tl.y - wall.tl.y * OFFICE_TV_FLOATING_SCALE) < 1e-10);
  // 放大後仍應窄於房間寬 3.6（牆上畫約 3.6×0.86×0.7）。
  const posterW = 3.6 * (1 - 2 * 0.07) * 0.7;
  assert.ok(posterW * OFFICE_TV_FLOATING_SCALE < 3.6);
  assert.ok(OFFICE_TV_FLOATING_FORWARD > 0);
});

test('空中投影超出視窗的量，以及收進畫面的鏡頭微調', () => {
  const box = officeTvFloatingViewportBox(412, 860, { barHeight: 96, margin: 10 });
  assert.equal(box.left, 10);
  assert.equal(box.top, 10);
  assert.equal(box.right, 402);
  assert.equal(box.bottom, 860 - 96 - 8);

  const clipped = {
    tl: { x: -80, y: 120 },
    tr: { x: 260, y: 110 },
    br: { x: 250, y: 700 },
    bl: { x: -90, y: 710 }
  };
  const over = officeTvQuadOverflow(clipped, box);
  assert.ok(over.left > 80);
  assert.ok(over.total > 80);

  const inside = {
    tl: { x: 20, y: 40 },
    tr: { x: 380, y: 40 },
    br: { x: 380, y: 700 },
    bl: { x: 20, y: 700 }
  };
  assert.equal(officeTvQuadOverflow(inside, box).total, 0);

  let yaw = 0;
  let zoom = 1;
  const start = { yaw: 0, pitch: 0, zoom: 1 };
  const result = fitOfficeTvFloatingOrbit({
    getOrbit: () => ({ yaw, pitch: 0, zoom }),
    setOrbit: (o) => { yaw = o.yaw; zoom = o.zoom; },
    getQuad: () => {
      // 模擬：偏航越大，左緣越進入畫面。
      const left = -80 + yaw * 2000;
      return {
        tl: { x: left, y: 80 },
        tr: { x: left + 300, y: 80 },
        br: { x: left + 300, y: 500 },
        bl: { x: left, y: 500 }
      };
    },
    box,
    maxSteps: 24
  });
  assert.equal(result.start.yaw, 0);
  assert.ok(result.changed);
  assert.ok(result.orbit.yaw > 0);
  assert.ok(result.overflow.total <= 0.5);
  assert.ok(yaw === result.orbit.yaw);
});


test('正對左牆的偏航約把相機轉到 +X 軸', () => {
  const yaw = officeTvWallFacingYaw({ x: 3.25, y: 3.5, z: 4.15 }, { x: 0, y: 0.92, z: -0.08 });
  const expected = Math.atan2(4.15 - (-0.08), 3.25 - 0);
  assert.ok(Math.abs(yaw - expected) < 1e-10);
  assert.ok(yaw > 0.85);
  assert.ok(yaw < 1.0);
  assert.equal(OFFICE_TV_FLOATING_MARGIN_NARROW, 14);
});

test('窄螢幕會選正視大畫面，而不是已入畫的側視窄梯形', () => {
  const box = officeTvFloatingViewportBox(412, 860, { barHeight: 96, margin: OFFICE_TV_FLOATING_MARGIN_NARROW });
  assert.equal(box.left, 14);
  assert.equal(box.right, 398);

  let yaw = -0.25;
  let zoom = 1.52;
  const cinema = officeTvWallFacingYaw();
  const result = fitOfficeTvFloatingOrbit({
    getOrbit: () => ({ yaw, pitch: 0, zoom }),
    setOrbit: (o) => { yaw = o.yaw; zoom = o.zoom; },
    getQuad: () => {
      const frontal = yaw > 0.6;
      const left = frontal ? 14 : -90;
      const w = frontal ? 384 : 170;
      return {
        tl: { x: left, y: 80 },
        tr: { x: left + w, y: 80 },
        br: { x: left + w, y: 400 },
        bl: { x: left, y: 400 }
      };
    },
    box,
    narrowPortrait: true
  });
  assert.equal(result.start.yaw, -0.25);
  assert.ok(result.changed);
  assert.ok(Math.abs(result.orbit.yaw - cinema) < 1e-6);
  assert.ok(result.overflow.total <= 0.5);
  assert.ok(yaw === result.orbit.yaw);
});
