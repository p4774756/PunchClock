import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');

function run(state, seconds, dt = 1 / 60) {
  const n = Math.round(seconds / dt);
  for (let i = 0; i < n; i++) sim.stepAquarium(state, dt);
  return state;
}

function inFishBounds(state, f) {
  const b = sim.fishBounds(state, f, true);
  return f.cx >= b.minX - 1e-6 && f.cx <= b.maxX + 1e-6 && f.cy >= b.minY - 1e-6 && f.cy <= b.maxY + 1e-6;
}

test('開缸就有小丑魚、黃三角、燈魚群、水母、小蝦，以及常駐的河豚、神仙魚與小海龜', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 1 });
  const kinds = s.fish.map((f) => f.kind);
  assert.equal(kinds.filter((k) => k === 'clown').length, 2);
  assert.equal(kinds.filter((k) => k === 'tang').length, 1);
  assert.ok(kinds.filter((k) => k === 'tetra').length >= 5);
  assert.equal(kinds.filter((k) => k === 'puffer').length, 1);
  assert.equal(kinds.filter((k) => k === 'angelfish').length, 1);
  assert.equal(kinds.filter((k) => k === 'turtle').length, 1);
  assert.ok(s.jelly);
  assert.ok(s.shrimp.length >= 2 && s.shrimp.length <= 3);
  assert.ok(s.bubbles.length > 0, '開場就要有氣泡');
  assert.deepEqual(s.activeDecor, [...sim.ALWAYS_DECOR]);
  assert.equal(s.activeDecor.includes('mini_shipwreck'), false);
  for (const f of s.fish) assert.ok(inFishBounds(s, f), f.kind + ' 出界');
});

test('同一個 seed、同一串 dt 結果完全一致（決定性）', () => {
  const a = sim.createAquarium({ width: 256, height: 160, seed: 42 });
  const b = sim.createAquarium({ width: 256, height: 160, seed: 42 });
  run(a, 3);
  run(b, 3);
  sim.dropFood(a, 120, 40);
  sim.dropFood(b, 120, 40);
  run(a, 6);
  run(b, 6);
  assert.deepEqual(sim.snapshotAquarium(a), sim.snapshotAquarium(b));
  const c = sim.createAquarium({ width: 256, height: 160, seed: 43 });
  run(c, 9);
  assert.notDeepEqual(sim.snapshotAquarium(a).fish, sim.snapshotAquarium(c).fish);
});

test('點一下灑 3–5 顆飼料，夾在水裡、最多 MAX_PELLETS 顆', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 7 });
  const made = sim.dropFood(s, 128, 50);
  assert.ok(made.length >= 3 && made.length <= 5);
  for (const p of made) {
    assert.ok(Math.abs(p.x - 128) <= 4.01);
    assert.ok(Math.abs(p.y - 50) <= 2.01);
    assert.equal(p.landed, false);
  }
  const top = sim.dropFood(s, -40, -40);
  for (const p of top) {
    assert.ok(p.x >= 2 && p.y >= s.layout.surface + 1, '點到畫面外也要落在水裡');
  }
  for (let i = 0; i < 40; i++) sim.dropFood(s, 10 + i * 5, 30);
  assert.ok(s.pellets.length <= sim.MAX_PELLETS);
});

test('飼料會慢慢下沉、左右微晃，最後落在沙上並過一陣子消失', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 9 });
  s.fish = [];
  s.shrimp = [];
  const [p] = sim.dropFood(s, 128, 30);
  const y0 = p.y;
  const xs = [];
  for (let i = 0; i < 60; i++) {
    sim.stepAquarium(s, 1 / 60);
    xs.push(p.x);
  }
  assert.ok(p.y > y0, '要往下沉');
  assert.ok(p.y - y0 < sim.PELLET_SINK_SPEED * 1.2, '下沉不能太快');
  assert.ok(Math.max(...xs) - Math.min(...xs) > 0.2, '要左右微晃');
  run(s, 40);
  assert.equal(p.landed, true);
  assert.ok(p.y >= s.layout.sandTop - 1 && p.y <= s.layout.sandTop + 2);
  run(s, sim.PELLET_LAND_LIFE + 1, 0.05);
  assert.equal(s.pellets.length, 0, '沙上的飼料過一陣子要消失');
});

test('附近的魚會轉向游過去吃掉飼料，吃完冒小閃光再回去悠游', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 5 });
  const fish = s.fish.find((f) => f.kind === 'clown');
  s.fish = [fish];
  s.shrimp = [];
  fish.cx = 60;
  fish.cy = 70;
  fish.vx = -8;
  fish.dir = -1;
  sim.dropFood(s, 110, 66);
  const before = Math.hypot(s.pellets[0].x - fish.cx, s.pellets[0].y - fish.cy);
  run(s, 0.6);
  assert.equal(fish.dir, 1, '要轉身面向飼料');
  assert.equal(fish.chasing, true);
  const after = Math.hypot(s.pellets[0].x - fish.cx, s.pellets[0].y - fish.cy);
  assert.ok(after < before, '要游近飼料');
  let sawSparkle = false;
  for (let i = 0; i < 60 * 20 && s.pellets.length; i++) {
    sim.stepAquarium(s, 1 / 60);
    if (s.sparkles.length) sawSparkle = true;
    if (sim.isFull(fish) && s.eaten >= 3) break;
  }
  assert.ok(s.eaten >= 3, '附近的飼料要被吃掉');
  assert.ok(sawSparkle, '吃到要有閃光');
  if (s.pellets.length) {
    assert.equal(sim.isFull(fish), true, '剩下的飼料是因為魚暫時吃飽才不繼續搶');
  }
  run(s, 1);
  assert.equal(fish.chasing, false, '吃完回去悠游');
  assert.equal(s.sparkles.length, 0, '閃光會淡出');
});

test('遠處的飼料不會吸引魚（偵測半徑）', () => {
  const s = sim.createAquarium({ width: 400, height: 160, seed: 3 });
  const fish = s.fish.find((f) => f.kind === 'tang');
  s.fish = [fish];
  s.shrimp = [];
  fish.cx = 20;
  fish.cy = 60;
  sim.dropFood(s, 390, 30);
  sim.stepAquarium(s, 1 / 60);
  assert.equal(fish.chasing, false);
});

test('小蝦會吃沙上的飼料', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 11 });
  s.fish = [];
  const sh = s.shrimp[0];
  sh.mode = 'walk';
  sh.timer = 99;
  sh.dir = 1;
  sh.x = 100;
  const [p] = sim.dropFood(s, 100 + sim.SHRIMP_SIZE.w + 3, s.layout.sandTop - 10);
  s.pellets = [p];
  run(s, 6);
  assert.equal(s.pellets.length, 0);
});

test('長時間巡游：魚、水母、小蝦、氣泡都待在缸裡', () => {
  for (const [w, h] of [[256, 160], [130, 282], [64, 64]]) {
    const s = sim.createAquarium({ width: w, height: h, seed: 99 });
    for (let i = 0; i < 60 * 60; i++) {
      sim.stepAquarium(s, 1 / 60);
      if (i % 240 === 0) sim.dropFood(s, (i * 7) % w, (i * 3) % h);
    }
    for (const f of s.fish) assert.ok(inFishBounds(s, f), w + 'x' + h + ' ' + f.kind + ' 出界');
    const L = s.layout;
    assert.ok(s.jelly.cy >= L.swimTop && s.jelly.cy + sim.JELLY_SIZE.h <= L.sandTop + 1);
    assert.ok(s.jelly.cx >= 0 && s.jelly.cx <= L.width);
    for (const sh of s.shrimp) assert.ok(sh.x >= 4 && sh.x <= L.width - 4 - sim.SHRIMP_SIZE.w);
    for (const b of s.bubbles) {
      assert.ok(b.y >= L.surface && b.y <= L.height, '氣泡在水裡');
      assert.ok(b.x >= 1 && b.x <= L.width - 2);
    }
    assert.ok(s.bubbles.length > 0 && s.bubbles.length <= sim.MAX_BUBBLES);
  }
});

test('氣泡會往上冒並微微左右晃，到水面就消失', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 21 });
  s.bubbles = [];
  const b = sim.spawnBubble(s, 100, 140, 1);
  const xs = [];
  for (let i = 0; i < 60; i++) {
    sim.stepAquarium(s, 1 / 60);
    xs.push(b.x);
  }
  assert.ok(b.y < 140 - 5);
  assert.ok(Math.max(...xs) - Math.min(...xs) > 0.3);
  run(s, 30);
  assert.equal(s.bubbles.includes(b), false);
});

test('分頁切回來的大 dt 會被截斷、不會瞬移', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 2 });
  sim.stepAquarium(s, 30);
  assert.ok(Math.abs(s.t - sim.MAX_DT) < 1e-9);
  sim.stepAquarium(s, -1);
  sim.stepAquarium(s, NaN);
  assert.ok(Math.abs(s.t - sim.MAX_DT) < 1e-9);
});

test('改變視窗大小：等比例搬動、仍在邊界內', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 4 });
  sim.dropFood(s, 200, 40);
  run(s, 2);
  sim.resizeAquarium(s, 130, 282);
  assert.equal(s.layout.width, 130);
  assert.equal(s.layout.height, 282);
  for (const f of s.fish) assert.ok(inFishBounds(s, f));
  for (const p of s.pellets) assert.ok(p.x >= 2 && p.x <= 127 && p.y <= p.floor);
  run(s, 5);
  for (const f of s.fish) assert.ok(inFishBounds(s, f));
});

test('像素倍率：桌機約 256×160、手機約 130×282，永遠是整數', () => {
  const desk = sim.pixelScaleFor(1280, 800, 1);
  assert.equal(desk, 5);
  assert.equal(Math.ceil(1280 / desk), 256);
  assert.equal(Math.ceil(800 / desk), 160);
  const phone = sim.pixelScaleFor(390, 844, 3);
  assert.equal(phone, 9);
  assert.equal(Math.ceil((390 * 3) / phone), 130);
  assert.ok(Number.isInteger(sim.pixelScaleFor(1366, 768, 1.25)));
  assert.ok(sim.pixelScaleFor(200, 120, 1) >= 2);
});


test('連續進食：短時間內吃滿 3 口會暫時吃飽，間隔太長則不會', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 8 });
  const fish = s.fish.find((f) => f.kind === 'clown');
  s.fish = [fish];
  s.shrimp = [];
  assert.equal(sim.isFull(fish), false);
  sim.feedCreature(s, fish, 'flake');
  sim.feedCreature(s, fish, 'flake');
  assert.equal(sim.isFull(fish), false, '兩口還不會飽');
  const heartsBefore = (s.hearts || []).length;
  const bubblesBefore = s.bubbles.length;
  sim.feedCreature(s, fish, 'flake');
  assert.equal(sim.isFull(fish), true);
  assert.ok(fish.full >= sim.FULL_TIME_MIN && fish.full <= sim.FULL_TIME_MAX);
  assert.ok((s.hearts || []).length > heartsBefore, '剛吃飽要冒滿足愛心');
  assert.ok(s.bubbles.length > bubblesBefore, '剛吃飽要冒小泡泡');
  assert.ok(s.sparkles.some((sp) => sp.kind === 'content'), '要有滿足光點');

  const other = sim.createAquarium({ width: 256, height: 160, seed: 18 }).fish.find((f) => f.kind === 'tang');
  const t = sim.createAquarium({ width: 256, height: 160, seed: 19 });
  t.fish = [other];
  t.shrimp = [];
  sim.feedCreature(t, other, 'flake');
  sim.feedCreature(t, other, 'flake');
  run(t, sim.FULL_WINDOW + 1, 0.05);
  sim.feedCreature(t, other, 'flake');
  assert.equal(sim.isFull(other), false, '間隔超過視窗，舊的進食不算');
  sim.feedCreature(t, other, 'flake');
  sim.feedCreature(t, other, 'flake');
  assert.equal(sim.isFull(other), true, '視窗內再連吃三口就會飽');
});

test('吃飽期間不追飼料、游速放慢；其他還沒吃飽的魚照常搶食', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 12 });
  const fullFish = s.fish.find((f) => f.kind === 'clown');
  const hungry = s.fish.find((f) => f.kind === 'tang');
  s.fish = [fullFish, hungry];
  s.shrimp = [];
  sim.feedCreature(s, fullFish, 'flake');
  sim.feedCreature(s, fullFish, 'flake');
  sim.feedCreature(s, fullFish, 'flake');
  assert.equal(sim.isFull(fullFish), true);
  fullFish.happy = 0;
  fullFish.cx = 80;
  fullFish.cy = 70;
  fullFish.vx = 0;
  fullFish.vy = 0;
  fullFish.dir = 1;
  hungry.cx = 95;
  hungry.cy = 70;
  hungry.vx = 0;
  hungry.cooldown = 0;
  const made = sim.dropFood(s, 110, 70);
  assert.ok(made.length >= 3);
  const pelletCount = s.pellets.length;
  const eatenBefore = s.eaten;
  const ys = [];
  sim.stepAquarium(s, 1 / 60);
  assert.equal(fullFish.chasing, false, '吃飽的魚不再追飼料');
  assert.equal(hungry.chasing, true, '還沒吃飽的魚照常去搶');
  for (let i = 0; i < 240 && s.pellets.length === pelletCount; i++) {
    sim.stepAquarium(s, 1 / 60);
    ys.push(fullFish.cy);
  }
  while (ys.length < 90) {
    sim.stepAquarium(s, 1 / 60);
    ys.push(fullFish.cy);
  }
  const speed = Math.hypot(fullFish.vx, fullFish.vy);
  assert.ok(speed <= sim.FISH_SPECS.clown.cruise * sim.FULL_SPEED_MUL + 1.5, '吃飽游速要放慢，實際 ' + speed);
  assert.ok(Math.max(...ys) - Math.min(...ys) > 0.4, '吃飽時要微微上下搖擺');
  assert.ok(s.pellets.length < pelletCount || s.eaten > eatenBefore, '飼料有被還沒吃飽的魚吃掉');
  assert.equal(sim.isFull(fullFish), true);
});

test('最愛飼料讓剛吃飽的滿足特效更可愛；到期後恢復追食', () => {
  const fav = sim.createAquarium({ width: 256, height: 160, seed: 21 });
  const fish = fav.fish.find((f) => f.kind === 'clown');
  fav.fish = [fish];
  fav.shrimp = [];
  assert.equal(sim.isFavoriteFood(fish, 'shrimp'), true);
  assert.equal(sim.isFavoriteFood(fish, 'flake'), false);
  sim.feedCreature(fav, fish, 'shrimp');
  sim.feedCreature(fav, fish, 'shrimp');
  const heartsBefore = (fav.hearts || []).length;
  sim.feedCreature(fav, fish, 'shrimp');
  assert.equal(sim.isFull(fish), true);
  assert.ok((fav.hearts || []).length - heartsBefore >= 6, '最愛飼料的滿足愛心要更多');
  assert.ok(fav.sparkles.some((sp) => sp.kind === 'content-fav'), '最愛飼料要有加碼光點');

  const tank = sim.createAquarium({ width: 256, height: 160, seed: 22 });
  const tu = tank.fish.find((f) => f.kind === 'turtle');
  const sh = tank.shrimp[0];
  assert.equal(sim.isFavoriteFood(tu, 'algae'), true);
  assert.equal(sim.isFavoriteFood(sh, 'algae'), true);
  assert.equal(sim.isFavoriteFood(tu, 'shrimp'), false);

  // 到期後恢復追食
  const s = sim.createAquarium({ width: 256, height: 160, seed: 23 });
  const clown = s.fish.find((f) => f.kind === 'clown');
  s.fish = [clown];
  s.shrimp = [];
  sim.feedCreature(s, clown, 'flake');
  sim.feedCreature(s, clown, 'flake');
  sim.feedCreature(s, clown, 'flake');
  const duration = clown.full;
  assert.ok(duration >= sim.FULL_TIME_MIN);
  run(s, duration + 0.5, 0.05);
  assert.equal(sim.isFull(clown), false, '時間到要自動恢復');
  clown.cx = 60;
  clown.cy = 70;
  clown.vx = 0;
  sim.dropFood(s, 110, 70);
  run(s, 0.6);
  assert.equal(clown.chasing, true, '恢復後又會去追飼料');
});

test('吃飽期間偶爾吐滿足小泡泡；小蝦連吃三口也會暫時不吃沙上飼料', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 27 });
  const fish = s.fish.find((f) => f.kind === 'clown');
  s.fish = [fish];
  const sh = s.shrimp[0];
  s.shrimp = [sh];
  sim.feedCreature(s, fish, 'flake');
  sim.feedCreature(s, fish, 'flake');
  sim.feedCreature(s, fish, 'flake');
  s.bubbles = [];
  fish.fullBubble = 0.05;
  run(s, 0.4);
  assert.ok(s.bubbles.length >= 1, '吃飽休憩時偶爾要吐小泡泡');

  sh.mode = 'walk';
  sh.timer = 99;
  sh.hop = 0;
  sim.feedCreature(s, sh, 'algae');
  sim.feedCreature(s, sh, 'algae');
  sim.feedCreature(s, sh, 'algae');
  assert.equal(sim.isFull(sh), true);
  const [p] = sim.dropFood(s, sh.x + 2, s.layout.sandTop - 4, 'flake');
  p.y = p.floor;
  p.landed = true;
  s.pellets = [p];
  const eaten = s.eaten;
  run(s, 1);
  assert.equal(s.pellets.length, 1, '吃飽的小蝦暫時不吃沙上飼料');
  assert.equal(s.eaten, eaten);
});
