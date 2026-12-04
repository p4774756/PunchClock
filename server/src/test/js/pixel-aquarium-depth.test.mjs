import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const depth = await loadPublicModule('pixel-aquarium-depth.js');

function run(state, seconds, dt = 1 / 30) {
  const n = Math.round(seconds / dt);
  for (let i = 0; i < n; i++) sim.stepAquarium(state, dt);
  return state;
}

test('三層：遠景同向小幅、中景不動、近景反向較大', () => {
  const t = depth.parallaxTarget(1, 1, false);
  assert.equal(t.mid.x, 0);
  assert.equal(t.mid.y, 0);
  assert.equal(t.far.x, depth.PARALLAX_FAR);
  assert.equal(t.near.x, -depth.PARALLAX_NEAR);
  assert.ok(Math.abs(t.near.x) > Math.abs(t.far.x), '近景位移比遠景大');
  assert.equal(t.far.y, depth.PARALLAX_FAR * depth.PARALLAX_Y_RATIO, '垂直幅度減半');
});

test('視差夾限：滑鼠座標超出 -1..1 或亂值也不會超過最大幅度', () => {
  const t = depth.parallaxTarget(9, -9, false);
  assert.equal(t.far.x, depth.PARALLAX_FAR);
  assert.equal(t.near.y, depth.PARALLAX_NEAR * depth.PARALLAX_Y_RATIO);
  const z = depth.parallaxTarget(NaN, 'x', false);
  assert.equal(z.far.x, 0);
  const c = depth.clampOffset({ x: 99, y: -99 }, 5);
  assert.deepEqual(c, { x: 5, y: -2.5 });
});

test('prefers-reduced-motion：視差固定為 0', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 2 });
  depth.setReducedMotion(s, true);
  depth.setParallaxPointer(s, 1, 1);
  run(s, 2);
  assert.deepEqual(s.depth.offset.far, { x: 0, y: 0 });
  assert.deepEqual(s.depth.offset.near, { x: 0, y: 0 });
});

test('平滑跟上滑鼠，離開畫面時慢慢回中', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 2 });
  depth.setParallaxPointer(s, 1, 0);
  sim.stepAquarium(s, 1 / 30);
  const first = s.depth.offset.near.x;
  assert.ok(first < 0 && first > -1, '第一幀只動一點點：' + first);
  run(s, 3);
  assert.ok(Math.abs(s.depth.offset.near.x + depth.PARALLAX_NEAR) < 0.05, '幾秒後到位');
  depth.setParallaxPointer(s, null, null);
  sim.stepAquarium(s, 1 / 30);
  const back1 = s.depth.offset.near.x;
  assert.ok(back1 < -depth.PARALLAX_NEAR * 0.9, '回中比跟上慢：' + back1);
  run(s, 6);
  assert.ok(Math.abs(s.depth.offset.near.x) < 0.05, '最後回到中間');
});

test('遠景魚體型小、速度慢、游出畫面會從另一邊回來', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 4 });
  const d = s.depth;
  assert.equal(d.farFish.length, depth.FAR_FISH_COUNT);
  for (const f of d.farFish) {
    assert.ok(f.w <= 6, '遠景魚很小');
    assert.ok(f.speed <= 5, '遠景魚游得慢');
  }
  const f = d.farFish[0];
  f.x = s.layout.width + 9.9;
  f.dir = 1;
  run(s, 0.5);
  assert.ok(f.x < 0, '從左邊回來');
});

test('近景大氣泡會冒出來並往上飄走；遠景礁石鋪滿寬度', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 6 });
  s.depth.bubbleTimer = 0;
  sim.stepAquarium(s, 1 / 30);
  assert.equal(s.depth.bubbles.length, 1);
  const b = s.depth.bubbles[0];
  const y0 = b.y;
  run(s, 1);
  assert.ok(b.y < y0, '往上飄');
  const reefs = s.depth.reefs;
  const last = reefs[reefs.length - 1];
  assert.ok(reefs[0].x <= 0 && last.x + last.w >= s.layout.width, '礁石從左鋪到右');
});

test('中景座標不受視差影響：點魚、餵食位置一樣', () => {
  const a = sim.createAquarium({ width: 320, height: 180, seed: 9 });
  const b = sim.createAquarium({ width: 320, height: 180, seed: 9 });
  depth.setParallaxPointer(b, 1, -1);
  run(a, 5);
  run(b, 5);
  const sa = sim.snapshotAquarium(a);
  const sb = sim.snapshotAquarium(b);
  assert.deepEqual(sa.fish, sb.fish);
  assert.deepEqual(sa.pellets, sb.pellets);
});

test('視窗尺寸改變會重建景深層，保留滑鼠與 reduced motion 設定', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 9 });
  depth.setParallaxPointer(s, 0.5, 0.5);
  depth.setReducedMotion(s, true);
  sim.resizeAquarium(s, 640, 360);
  assert.equal(s.depth.reduced, true);
  assert.deepEqual(s.depth.pointer, { x: 0.5, y: 0.5 });
  const last = s.depth.reefs[s.depth.reefs.length - 1];
  assert.ok(last.x + last.w >= 640);
});
