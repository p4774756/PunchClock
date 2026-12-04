import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const sub = await loadPublicModule('pixel-aquarium-sub.js');

function tank() {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 7 });
  s.sub = sub.createSub(s.layout);
  s.spawnSubBubble = sim.spawnBubble;
  return s;
}

function run(s, input, secs) {
  for (let t = 0; t < secs; t += 1 / 30) {
    sub.stepSub(s, 1 / 30, input);
    sim.stepAquarium(s, 1 / 30);
  }
}

test('平常停在左下沙地旁', () => {
  const s = tank();
  const p = sub.subParkSpot(s.layout);
  assert.ok(p.x < s.layout.width * 0.2);
  assert.ok(p.y < s.layout.sandTop && p.y > s.layout.sandTop - 12);
  run(s, sub.createSubInput(), 1);
  assert.ok(Math.abs(s.sub.x - p.x) < 1.5 && Math.abs(s.sub.y - p.y) < 1.5);
  assert.ok(s.submarine, '要把位置交給閃避模組');
});

test('方向鍵對應與 WASD', () => {
  assert.equal(sub.keyAxis('ArrowUp'), 'up');
  assert.equal(sub.keyAxis('d'), 'right');
  assert.equal(sub.keyAxis('S'), 'down');
  assert.equal(sub.keyAxis('Enter'), null);
});

test('注音輸入法：key 是注音字元或 Process 時，靠實體按鍵 code 仍可駕駛', () => {
  assert.equal(sub.keyAxis('KeyW', 'ㄊ'), 'up');
  assert.equal(sub.keyAxis('KeyA', 'ㄇ'), 'left');
  assert.equal(sub.keyAxis('KeyS', 'Process'), 'down');
  assert.equal(sub.keyAxis('KeyD', 'ㄎ'), 'right');
  assert.equal(sub.keyAxis('ArrowLeft', 'ArrowLeft'), 'left');
  assert.equal(sub.keyAxis('', 'w'), 'up', '沒有 code 退回 key');
  assert.equal(sub.keyAxis(undefined, 'D'), 'right');
  assert.equal(sub.keyAxis('KeyQ', 'q'), null);
  assert.equal(sub.keyAxis('Enter', 'Enter'), null);
});

test('按右鍵往右開、轉向，放開後滑行減速', () => {
  const s = tank();
  const input = sub.createSubInput();
  const x0 = s.sub.x;
  input.right = true;
  run(s, input, 1.5);
  assert.ok(s.sub.x > x0 + 20, '要往右開');
  assert.equal(s.sub.dir, 1);
  assert.ok(s.sub.beam > 0.5, '開動時探照燈亮');
  const v1 = s.sub.vx;
  input.right = false;
  run(s, input, 0.5);
  assert.ok(s.sub.vx > 0 && s.sub.vx < v1, '放開後慢慢減速而不是立刻停');
  input.left = true;
  run(s, input, 2);
  assert.equal(s.sub.dir, -1);
});

test('不會開出水面或鑽進沙裡', () => {
  const s = tank();
  const input = sub.createSubInput();
  input.up = true;
  run(s, input, 6);
  assert.ok(s.sub.y - sub.SUB_H / 2 > s.layout.surface);
  input.up = false;
  input.down = true;
  input.left = true;
  run(s, input, 6);
  assert.ok(s.sub.y + sub.SUB_H / 2 <= s.layout.sandTop);
  assert.ok(s.sub.x - sub.SUB_W / 2 >= 0);
});

test('拖著開：艇會往手指的位置靠過去', () => {
  const s = tank();
  const input = sub.createSubInput();
  input.target = { x: 200, y: 80 };
  run(s, input, 7);
  assert.ok(Math.hypot(s.sub.x - 200, s.sub.y - 80) < 12);
});

test('移動時尾巴吐氣泡', () => {
  const s = tank();
  const input = sub.createSubInput();
  input.right = true;
  const before = s.bubbles.length;
  run(s, input, 1);
  assert.ok(s.bubbles.length > before);
});

test('靠近河豚會鼓起來，有冷卻', () => {
  const s = tank();
  const f = s.fish[0];
  f.kind = 'puffer';
  f.puff = 0;
  f.cx = s.sub.x + 12;
  f.cy = s.sub.y;
  assert.equal(sub.reactFish(s, 1 / 30, 10, sim.PUFF_TIME), 1);
  assert.ok(f.puff > 0);
  f.puff = 0;
  assert.equal(sub.reactFish(s, 1 / 30, 10, sim.PUFF_TIME), 0, '冷卻中不重複鼓');
});

test('沒人開一陣子會開回停泊點', () => {
  const s = tank();
  const input = sub.createSubInput();
  input.target = { x: 220, y: 70 };
  run(s, input, 3);
  input.target = null;
  run(s, input, sub.SUB_IDLE_RETURN + 40);
  const p = sub.subParkSpot(s.layout);
  assert.ok(Math.hypot(s.sub.x - p.x, s.sub.y - p.y) < 4);
});

test('探照燈夜晚比白天亮；停著時不亮', () => {
  const s = tank();
  assert.equal(sub.beamStrength(s), 0);
  s.sub.beam = 1;
  s.daylight = { phase: 'day' };
  const day = sub.beamStrength(s);
  s.daylight = { phase: 'night' };
  assert.ok(sub.beamStrength(s) > day);
});

test('點中判定：觸控範圍比較寬', () => {
  const s = tank();
  const x = s.sub.x + sub.SUB_W / 2 + 6;
  assert.equal(sub.hitSub(s.sub, x, s.sub.y, false), false);
  assert.equal(sub.hitSub(s.sub, x, s.sub.y, true), true);
});

test('像素格大小與左右翻轉一致', () => {
  for (const fr of [0, 1]) {
    const g = sub.subGrid(fr);
    assert.equal(g.length, sub.SUB_H);
    for (const row of g) assert.equal(row.length, sub.SUB_W);
  }
});
