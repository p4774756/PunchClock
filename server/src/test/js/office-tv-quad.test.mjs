import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  OFFICE_TV_INWALL_MIN_WIDTH,
  OFFICE_TV_INWALL_LAYOUT,
  OFFICE_TV_FLOATING_SCALE,
  OFFICE_TV_FLOATING_FORWARD,
  officeTvPosterLocalCorners,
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
