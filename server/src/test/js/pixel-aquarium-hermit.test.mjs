import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const hermit = await loadPublicModule('pixel-aquarium-hermit.js');
const sync = await loadPublicModule('pixel-aquarium-sync.js');

function run(state, seconds, dt = 1 / 30) {
  const n = Math.round(seconds / dt);
  for (let i = 0; i < n; i++) sim.stepAquarium(state, dt);
  return state;
}

/** 只留寄居蟹，免得魚把飼料吃光。 */
function quietTank(seed = 7) {
  const s = sim.createAquarium({ width: 320, height: 180, seed });
  s.fish = [];
  s.shrimp = [];
  return s;
}

test('開缸寄居蟹躲在破罐子洞口探頭（只露眼睛）', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 1 });
  assert.ok(s.hermit);
  assert.equal(s.hermit.mode, 'peek');
  const home = hermit.hermitHome(s.scene, s.layout);
  assert.ok(Math.abs(s.hermit.x - home.x) < 1e-9);
  assert.ok(home.x > s.scene.pot.cx - s.scene.pot.r && home.x < s.scene.pot.cx, '洞口在罐子前左側');
  const v = hermit.hermitVisual(s);
  assert.equal(v.kind, 'eyes');
  assert.ok(v.y < s.layout.sandTop, '眼睛在沙地上方的洞口');
});

test('偶爾眨眼', () => {
  const s = quietTank();
  let blinked = false;
  for (let i = 0; i < 30 * 12; i++) {
    sim.stepAquarium(s, 1 / 30);
    if (hermit.hermitVisual(s).blink) { blinked = true; break; }
  }
  assert.ok(blinked);
});

test('飼料落到罐子附近：爬出來吃掉，吃完縮回罐子', () => {
  const s = quietTank();
  const home = hermit.hermitHome(s.scene, s.layout);
  sim.dropFood(s, home.x - 22, s.layout.sandTop - 20);
  const dropped = s.pellets.length;
  let sawOut = false;
  let sawEat = false;
  for (let i = 0; i < 30 * 30; i++) {
    sim.stepAquarium(s, 1 / 30);
    if (s.hermit.mode === 'out') sawOut = true;
    if (s.hermit.mode === 'eat') sawEat = true;
    if (sawEat && s.hermit.mode === 'peek') break;
  }
  assert.ok(sawOut, '要爬出來');
  assert.ok(sawEat, '要夾飼料吃');
  assert.ok(s.hermit.meals >= 1);
  assert.ok(s.pellets.length < dropped, '吃掉了飼料');
  assert.equal(s.hermit.mode, 'peek', '吃完回罐子');
  assert.ok(Math.abs(s.hermit.x - home.x) < 1e-6);
});

test('飼料掉在遠處不會引出來', () => {
  const s = quietTank();
  sim.dropFood(s, 30, s.layout.sandTop - 20);
  for (let i = 0; i < 30 * 8; i++) {
    sim.stepAquarium(s, 1 / 30);
    assert.notEqual(s.hermit.mode, 'out');
  }
});

test('太久沒人餵：自己出來散步一小段再回去', () => {
  const s = quietTank();
  s.hermit.wanderAfter = 2;
  let sawWander = false;
  let back = false;
  for (let i = 0; i < 30 * 20; i++) {
    sim.stepAquarium(s, 1 / 30);
    if (s.hermit.mode === 'wander') sawWander = true;
    if (sawWander && s.hermit.mode === 'peek') { back = true; break; }
  }
  assert.ok(sawWander);
  assert.ok(back);
  const home = hermit.hermitHome(s.scene, s.layout);
  assert.ok(Math.abs(s.hermit.x - home.x) < 1e-6);
});

test('被嚇到（潛水艇開近／被點）就縮回罐子躲一陣子', () => {
  const s = quietTank();
  const home = hermit.hermitHome(s.scene, s.layout);
  sim.dropFood(s, home.x - 30, s.layout.sandTop - 20);
  for (let i = 0; i < 30 * 30 && s.hermit.mode !== 'out'; i++) sim.stepAquarium(s, 1 / 30);
  run(s, 1);
  assert.ok(s.hermit.mode === 'out' || s.hermit.mode === 'eat');
  sim.scareHermit(s);
  assert.equal(s.hermit.mode, 'flee');
  run(s, 3);
  assert.equal(s.hermit.mode, 'hide');
  assert.equal(hermit.hermitVisual(s), null, '完全躲起來');
  run(s, hermit.HERMIT_SCARE_HIDE);
  assert.notEqual(s.hermit.mode, 'hide');
});

test('點到寄居蟹只嚇牠回去，不灑飼料', () => {
  const s = quietTank();
  const home = hermit.hermitHome(s.scene, s.layout);
  const touch = sim.createTouchController(s);
  touch.begin(home.x, home.peekY, 0);
  const r = touch.end(home.x, home.peekY, 50);
  assert.equal(r.action, 'hermit');
  assert.equal(s.pellets.length, 0);
  assert.equal(s.hermit.mode, 'hide');
});

test('共養魚缸：別人的餵食同步過來落在罐子旁，一樣會把寄居蟹引出來', () => {
  const s = quietTank(11);
  const home = hermit.hermitHome(s.scene, s.layout);
  // 遠端送來的是正規化座標，轉回本機畫布座標後重播
  const p = sync.denormalizePoint((home.x - 18) / s.layout.width, (s.layout.sandTop - 30) / s.layout.height,
    s.layout.width, s.layout.height);
  assert.equal(sync.applyRemoteAction(s, 'feed', p.x, p.y, 'flake'), 'feed');
  let sawOut = false;
  for (let i = 0; i < 30 * 15; i++) {
    sim.stepAquarium(s, 1 / 30);
    if (s.hermit.mode === 'out' || s.hermit.mode === 'eat') { sawOut = true; break; }
  }
  assert.ok(sawOut);
});

test('視窗縮放後寄居蟹跟著回到新的洞口', () => {
  const s = quietTank();
  sim.resizeAquarium(s, 200, 140);
  const home = hermit.hermitHome(s.scene, s.layout);
  assert.ok(Math.abs(s.hermit.x - home.x) < 1e-6);
});

test('寄居蟹用自己的亂數，不影響主模擬決定性', () => {
  const a = sim.createAquarium({ width: 320, height: 180, seed: 5 });
  const b = sim.createAquarium({ width: 320, height: 180, seed: 5 });
  run(a, 20);
  run(b, 20);
  assert.deepEqual(sim.snapshotAquarium(a), sim.snapshotAquarium(b));
});

test('寄居蟹夾定快落地的那顆，魚蝦不搶；嚇跑時放手', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 3 });
  const home = hermit.hermitHome(s.scene, s.layout);
  const [p] = sim.dropFood(s, home.x - 12, s.layout.sandTop - 10);
  s.pellets = [p];
  for (let i = 0; i < 30 * 6 && !p.hermitClaim; i++) sim.stepAquarium(s, 1 / 30);
  assert.ok(p.hermitClaim, '快落地時被寄居蟹夾定');
  const fish = s.fish[0];
  assert.equal(sim.canEat(fish, p), false);
  sim.scareHermit(s);
  assert.equal(p.hermitClaim, false);
  assert.equal(sim.canEat(fish, p), true);
});
