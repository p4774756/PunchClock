import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const art = await loadPublicModule('pixel-aquarium-art.js');

function run(state, seconds, dt = 1 / 60) {
  const n = Math.round(seconds / dt);
  for (let i = 0; i < n; i++) sim.stepAquarium(state, dt);
  return state;
}

test('新魚種精靈格尺寸對齊模擬且有擺尾／划水動畫，擺飾與愛心青苔都畫得到', () => {
  for (const kind of ['puffer', 'angelfish', 'turtle']) {
    const g0 = art.spriteGrid(kind, 0);
    const g1 = art.spriteGrid(kind, 1);
    assert.equal(g0.length, sim.FISH_SPECS[kind].h, kind + ' 高');
    assert.equal(g0[0].length, sim.FISH_SPECS[kind].w, kind + ' 寬');
    assert.notDeepEqual(g0, g1, kind + ' 要有兩格動畫');
    const colors = g0.flat().filter(Boolean);
    assert.ok(colors.length > 10, kind + ' 要畫到身體');
  }
  assert.ok(art.spriteGrid('puffer', 0).flat().includes('#f4d27a'), '河豚是暖黃');
  assert.ok(art.spriteGrid('angelfish', 0).flat().includes('#d9e7ff'), '神仙魚有銀白');
  assert.ok(art.spriteGrid('turtle', 0).flat().includes('#6dbf5a'), '小海龜是綠色');
  for (const kind of ['heart', 'algae', 'treasure_chest', 'glowing_coral', 'shell_lamp']) {
    const g = art.spriteGrid(kind, 0);
    assert.ok(g.length >= 4 && g[0].length >= 4, kind);
    assert.ok(g.flat().some(Boolean), kind + ' 不是空的');
  }
});

test('點水面灑飼料，吃飽會冒小愛心或小泡泡，沒有 +1 或珍珠', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 5 });
  const fish = s.fish.find((f) => f.kind === 'clown');
  s.fish = [fish];
  s.shrimp = [];
  fish.cx = 60;
  fish.cy = 70;
  fish.vx = -8;
  fish.dir = -1;
  const dropped = s.dropped;
  const made = sim.dropFood(s, 110, 66);
  assert.ok(made.length >= 3 && made.length <= 5);
  assert.ok(s.dropped > dropped);
  assert.equal(s.pearlsOnSand == null || s.pearlsOnSand.length === 0, true);
  run(s, 8);
  assert.ok(s.eaten >= 3);
  if (s.pellets.length) {
    assert.equal(sim.isFull(fish), true, '剩下的飼料是因為魚暫時吃飽才不繼續搶');
  }
  assert.ok((s.hearts && s.hearts.length > 0) || s.eaten >= sim.FULL_BITES, '吃飽要有愛心或已達飽食次數');
  assert.equal((s.floats || []).length, 0, '不該跳出 +1');
});

test('長按或拖曳會吐一串氣泡且不灑飼料，附近的魚會游過去追', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 8 });
  const fish = s.fish.find((f) => f.kind === 'tang');
  s.fish = [fish];
  s.shrimp = [];
  fish.cx = 50;
  fish.cy = 70;
  fish.vx = 0;
  fish.vy = 0;
  fish.dir = 1;
  const touch = sim.createTouchController(s);
  const dropped = s.dropped;
  const bubbles0 = s.bubbles.length;
  touch.begin(130, 60, 0);
  touch.tick(sim.POINTER_HOLD_MS);
  assert.equal(touch.session.mode, 'bubbles');
  touch.tick(sim.POINTER_HOLD_MS + 80);
  const result = touch.end(132, 58, sim.POINTER_HOLD_MS + 100);
  assert.equal(result.action, 'bubbles');
  assert.equal(s.dropped, dropped, '長按不可灑飼料');
  assert.ok(s.bubbles.length > bubbles0, '要冒出氣泡');
  assert.ok(fish.curious > 0, '附近的魚要好奇');
  const x0 = fish.cx;
  run(s, 1.2);
  assert.ok(fish.cx > x0 + 2, '魚要往泡泡那邊游，x ' + x0 + ' -> ' + fish.cx);
});

test('拖曳不到長按門檻也會改為吐泡泡、不餵食', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 9 });
  const touch = sim.createTouchController(s);
  const dropped = s.dropped;
  touch.begin(80, 50, 0);
  touch.move(80 + sim.POINTER_DRAG + 1, 50, 40);
  assert.equal(touch.session.mode, 'bubbles');
  const result = touch.end(90, 52, 80);
  assert.equal(result.action, 'bubbles');
  assert.equal(s.dropped, dropped);
});

test('短點空白水面才灑飼料', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 2 });
  const touch = sim.createTouchController(s);
  const dropped = s.dropped;
  touch.begin(100, 40, 0);
  const result = touch.end(101, 41, 80);
  assert.equal(result.action, 'feed');
  assert.ok(s.dropped > dropped);
});

test('點河豚會短暫鼓成圓球，點海龜會擺鰭加速，點其他魚轉身吐泡或愛心，且都不灑飼料', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 12 });
  const puffer = s.fish.find((f) => f.kind === 'puffer');
  const turtle = s.fish.find((f) => f.kind === 'turtle');
  const clown = s.fish.find((f) => f.kind === 'clown');
  puffer.cx = 80; puffer.cy = 70;
  turtle.cx = 140; turtle.cy = 100;
  clown.cx = 200; clown.cy = 60;
  const touch = sim.createTouchController(s);
  const dropped = s.dropped;

  assert.equal(sim.hitFish(s, puffer.cx, puffer.cy).kind, 'puffer');
  const r1 = touch.end ? null : null;
  touch.begin(puffer.cx, puffer.cy, 0);
  const pokePuffer = touch.end(puffer.cx, puffer.cy, 50);
  assert.equal(pokePuffer.action, 'poke');
  assert.equal(pokePuffer.target.kind, 'puffer');
  assert.ok(puffer.puff > 1, '河豚要鼓起來');
  const scale = sim.fishScale(puffer);
  assert.ok(scale > 1.2, '鼓起時要比原本圓大，實際=' + scale);
  assert.equal(s.dropped, dropped);

  touch.begin(turtle.cx, turtle.cy, 200);
  const pokeTurtle = touch.end(turtle.cx, turtle.cy, 240);
  assert.equal(pokeTurtle.action, 'poke');
  assert.ok(turtle.boost > 0, '海龜要加速擺鰭');
  assert.ok(s.hearts.length > 0, '海龜開心冒愛心');

  const dir0 = clown.dir;
  const bubbles0 = s.bubbles.length;
  touch.begin(clown.cx, clown.cy, 400);
  const pokeClown = touch.end(clown.cx, clown.cy, 450);
  assert.equal(pokeClown.action, 'poke');
  assert.equal(clown.dir, -dir0, '其他魚要轉身');
  assert.ok(s.bubbles.length > bubbles0 || s.hearts.length > 0, '要吐泡泡或愛心');
  assert.equal(s.dropped, dropped, '點魚不可灑飼料');

  run(s, sim.PUFF_TIME + 0.2);
  assert.equal(puffer.puff, 0);
  assert.equal(sim.fishScale(puffer), 1);
});

test('刷青苔會冒氣泡與愛心、附近的魚開心，但沒有分數或 +1', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 4 });
  const patch = sim.spawnAlgae(s);
  assert.ok(patch);
  assert.equal(s.algae.length, 1);
  s.fish[0].cx = patch.x + 4;
  s.fish[0].cy = patch.y;
  const bubbles0 = s.bubbles.length;
  const touch = sim.createTouchController(s);
  const dropped = s.dropped;
  touch.begin(patch.x, patch.y, 0);
  const result = touch.end(patch.x, patch.y, 40);
  assert.equal(result.action, 'scrub');
  assert.equal(s.algae.length, 0);
  assert.ok(s.bubbles.length > bubbles0, '要冒氣泡');
  assert.ok(s.hearts.length >= 5, '要冒愛心');
  assert.ok(s.fish[0].happy > 0, '附近的魚要開心');
  assert.equal((s.floats || []).length, 0, '不可跳出 +1');
  assert.equal(s.dropped, dropped);
  run(s, 1.6);
  assert.equal(s.hearts.length, 0, '愛心會慢慢消失');
});

test('青苔會偶爾從缸壁邊緣長出來，最多 MAX_ALGAE 片', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 6 });
  assert.equal(s.algae.length, 0);
  run(s, sim.ALGAE_INTERVAL * 3 + 1, 0.2);
  assert.ok(s.algae.length >= 1);
  assert.ok(s.algae.length <= sim.MAX_ALGAE);
  const L = s.layout;
  for (const a of s.algae) {
    const nearEdge = a.x <= 14 || a.x >= L.width - 14 || a.y <= L.surface + 16 || a.y >= L.sandTop - 16;
    assert.ok(nearEdge, '青苔要長在邊緣 ' + a.x + ',' + a.y);
  }
  for (let i = 0; i < 20; i++) sim.spawnAlgae(s);
  assert.equal(s.algae.length, sim.MAX_ALGAE);
});
