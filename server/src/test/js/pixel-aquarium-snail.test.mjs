import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const snail = await loadPublicModule('pixel-aquarium-snail.js');
const art = await loadPublicModule('pixel-aquarium-art.js');

function run(state, seconds, dt = 1 / 30) {
  const n = Math.round(seconds / dt);
  for (let i = 0; i < n; i++) sim.stepAquarium(state, dt);
  return state;
}

/** 只留蘋果螺：魚、蝦拿掉，寄居蟹嚇回罐子，青苔先清空。 */
function quietTank(seed = 11) {
  const s = sim.createAquarium({ width: 320, height: 180, seed });
  s.fish = [];
  s.shrimp = [];
  s.algae = [];
  s.algaeTimer = -1e9;
  s.hermit.hideFor = 1e9;
  s.hermit.mode = 'hide';
  return s;
}

function landedPellet(s, x) {
  const p = { x, baseX: x, y: s.layout.sandTop - 2, floor: s.layout.sandTop - 2, vy: 0, age: 0, phase: 0,
    landed: true, landedFor: 0, food: 'flake', variant: 0 };
  s.pellets.push(p);
  return p;
}

test('開缸就有一隻蘋果螺在底砂上', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 3 });
  assert.ok(s.snail);
  assert.equal(s.snail.surface, 'floor');
  assert.equal(s.snail.y, s.layout.sandTop);
  const v = snail.snailVisual(s);
  assert.equal(v.surface, 'floor');
  assert.ok(v.x > 0 && v.x < s.layout.width);
});

test('慢慢爬：每秒不超過 SNAIL_SPEED 像素', () => {
  const s = quietTank();
  let prev = s.snail.x;
  for (let i = 0; i < 300; i++) {
    sim.stepAquarium(s, 1 / 30);
    assert.ok(Math.abs(s.snail.x - prev) <= snail.SNAIL_SPEED / 30 + 1e-9);
    prev = s.snail.x;
  }
});

test('沉底的飼料：爬過去慢慢吃掉', () => {
  const s = quietTank();
  const p = landedPellet(s, s.snail.x + 24);
  run(s, 6);
  assert.ok(['food', 'eat'].includes(s.snail.mode), '正往飼料爬或在吃：' + s.snail.mode);
  run(s, 12);
  assert.equal(s.pellets.indexOf(p), -1, '飼料被吃掉了');
  assert.equal(s.snail.meals, 1);
});

test('飼料被搶走就放棄，回去巡邏', () => {
  const s = quietTank();
  const p = landedPellet(s, s.snail.x + 3);
  run(s, 1.5);
  assert.equal(s.snail.mode, 'eat');
  s.pellets.splice(s.pellets.indexOf(p), 1);
  run(s, 0.2);
  assert.equal(s.snail.mode, 'crawl');
  assert.equal(s.snail.meals, 0);
});

test('寄居蟹已經夾定的飼料，蘋果螺不搶', () => {
  const s = quietTank();
  const p = landedPellet(s, s.snail.x + 10);
  p.hermitClaim = true;
  assert.equal(snail.snailFoodTarget(s, s.snail), null);
});

test('玻璃下半段的青苔：爬到牆邊再爬上去啃乾淨', () => {
  const s = quietTank();
  const L = s.layout;
  const patch = { id: 'a-1', kind: 'algae', x: 6, y: L.sandTop - 20, age: 0 };
  s.algae.push(patch);
  const spot = snail.reachableAlgae(s, patch);
  assert.equal(spot.surface, 'wall');
  assert.equal(spot.side, -1);
  let sawWall = false;
  for (let i = 0; i < 30 * 160 && s.algae.length; i++) {
    sim.stepAquarium(s, 1 / 30);
    if (s.snail.surface === 'wall') sawWall = true;
  }
  assert.ok(sawWall, '有爬上玻璃');
  assert.equal(s.algae.length, 0, '青苔被啃乾淨');
  assert.equal(s.snail.cleaned, 1);
  const v = snail.snailVisual(s);
  assert.equal(v.surface, 'wall');
  run(s, 40);
  assert.equal(s.snail.surface, 'floor', '吃完會爬回底砂');
});

test('水面附近或玻璃上半段的青苔爬不到，留給大家刷', () => {
  const s = quietTank();
  const L = s.layout;
  assert.equal(snail.reachableAlgae(s, { x: 160, y: L.surface + 6 }), null);
  assert.equal(snail.reachableAlgae(s, { x: 5, y: L.swimTop + 2 }), null);
  const floor = snail.reachableAlgae(s, { x: 150, y: L.sandTop - 8 });
  assert.equal(floor.surface, 'floor');
});

test('偶爾自己爬上玻璃散步，再下來', () => {
  const s = quietTank();
  s.snail.nextClimb = 0;
  s.snail.pause = 0;
  let maxUp = 0;
  for (let i = 0; i < 30 * 200; i++) {
    sim.stepAquarium(s, 1 / 30);
    maxUp = Math.max(maxUp, s.layout.sandTop - s.snail.y);
  }
  assert.ok(maxUp > 10, '有往上爬：' + maxUp);
});

test('視窗變大：蘋果螺跟著搬，仍在底砂上', () => {
  const s = quietTank();
  const x = s.snail.x;
  sim.resizeAquarium(s, 640, 360);
  assert.equal(s.snail.y, s.layout.sandTop);
  assert.ok(Math.abs(s.snail.x - x * 2) < 1.5);
});

test('蘋果螺像素圖：轉 90 度後腹足貼著玻璃', () => {
  const g = art.spriteGrid('snail', 0);
  const w = g[0].length;
  const h = g.length;
  const left = art.snailWallGrid(0, -1, true);
  assert.equal(left.length, w);
  assert.equal(left[0].length, h);
  // 腹足（原本最底列）轉到左邊那一欄
  const footColor = g[h - 1].find(Boolean);
  assert.ok(left.some((row) => row[0] === footColor));
  const right = art.snailWallGrid(0, 1, true);
  assert.ok(right.some((row) => row[row.length - 1] === footColor));
});

test('決定性：同 seed 兩次跑出同樣的蘋果螺位置', () => {
  const a = run(sim.createAquarium({ width: 320, height: 180, seed: 5 }), 20);
  const b = run(sim.createAquarium({ width: 320, height: 180, seed: 5 }), 20);
  assert.deepEqual(sim.snapshotAquarium(a).snail, sim.snapshotAquarium(b).snail);
});
