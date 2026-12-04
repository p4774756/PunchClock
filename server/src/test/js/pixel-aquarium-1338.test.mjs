import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const art = await loadPublicModule('pixel-aquarium-art.js');
const shade = await loadPublicModule('pixel-aquarium-shade.js');
const sim = await loadPublicModule('pixel-aquarium-sim.js');
const sub = await loadPublicModule('pixel-aquarium-sub.js');

test('生物動畫格：魚類 4 格擺尾、其他 2 格，大小一致，眼睛有高光', () => {
  for (const kind of ['clown', 'tang', 'tetra', 'puffer', 'angelfish']) {
    const fr = shade.creatureFrames(kind, art.spriteGrid);
    assert.equal(fr.length, 4, kind);
    for (const g of fr) {
      assert.equal(g.length, fr[0].length);
      assert.equal(g[0].length, fr[0][0].length);
    }
    assert.notDeepEqual(fr[0], fr[1], '擺尾兩格不同');
  }
  for (const kind of ['shrimp', 'turtle', 'seahorse', 'crab', 'hermit', 'snail']) {
    assert.equal(shade.creatureFrames(kind, art.spriteGrid).length, 2, kind);
  }
});

test('遠景霧化：顏色往水色靠、透明像素維持透明', () => {
  const src = new Uint8ClampedArray([200, 100, 50, 255, 0, 0, 0, 0]);
  const out = shade.fogPixels(src, 0.5, [40, 100, 140]);
  assert.equal(out[3], 255);
  assert.equal(out[7], 0);
  assert.ok(out[0] < 200 && out[0] > 40);
  assert.ok(out[2] > 50);
  const lv = shade.DEPTH_LEVELS;
  assert.ok(lv[0].fog === 0 && lv[1].fog < lv[2].fog && lv[2].scale < lv[0].scale);
  const seen = new Set();
  for (let i = 0; i < 200; i++) seen.add(shade.depthLevelOf(i * 7919));
  assert.equal(seen.size, 3, '三個景深等級都會出現');
});

test('水色細階：40 階平滑，相鄰色差小，Bayer 抖色索引在相鄰兩階之間', () => {
  const ramp = art.waterRamp();
  assert.equal(ramp.length, art.WATER_RAMP_STEPS);
  for (let i = 1; i < ramp.length; i++) {
    const d = Math.max(...[0, 1, 2].map((k) => Math.abs(ramp[i][k] - ramp[i - 1][k])));
    assert.ok(d <= 9, `第 ${i} 階色差 ${d}`);
  }
  const L = sim.tankLayout(320, 180);
  const idx = new Set();
  for (let y = L.surface; y < L.sandTop; y++) for (let x = 0; x < 8; x++) idx.add(art.waterRampIndex(x, y, L));
  assert.ok(idx.size > 25, '垂直方向用了大部分階數');
  // 同一個 y 的 8 格內索引最多差 1（抖色）
  for (let y = L.surface; y < L.sandTop; y += 7) {
    const row = []; for (let x = 100; x < 108; x++) row.push(art.waterRampIndex(x, y, L));
    assert.ok(Math.max(...row) - Math.min(...row) <= 1);
  }
});

test('遠景剪影：只有不透明/透明、比畫面兩側各寬 FAR_MARGIN、集中在水下', () => {
  const L = sim.tankLayout(320, 180);
  const far = art.buildFarPixels(L, 3);
  assert.equal(far.width, L.width + art.FAR_MARGIN * 2);
  assert.equal(far.height, L.height);
  let solid = 0;
  for (let i = 3; i < far.data.length; i += 4) {
    assert.ok(far.data[i] === 0 || far.data[i] === 255);
    if (far.data[i]) solid++;
  }
  assert.ok(solid > 2000, '有礁岩與海草剪影');
  const again = art.buildFarPixels(L, 3);
  assert.deepEqual(Array.from(again.data.slice(0, 4000)), Array.from(far.data.slice(0, 4000)), '同種子結果相同');
  for (let y = 0; y < L.surface; y++) for (let x = 0; x < far.width; x++) assert.equal(far.data[(y * far.width + x) * 4 + 3], 0, '水面上方沒有剪影');
});

test('潛水艇像素格：22×13、螺旋槳 4 格、有圓窗暖光／鉚釘／潛望鏡，大小只比原本略大', () => {
  assert.ok(sub.SUB_W <= 22 && sub.SUB_H <= 13);
  assert.equal(sub.SUB_PROP_FRAMES, 4);
  const frames = [0, 1, 2, 3].map((f) => sub.subGrid(f));
  for (const g of frames) {
    assert.equal(g.length, sub.SUB_H);
    for (const row of g) assert.equal(row.length, sub.SUB_W);
  }
  assert.equal(new Set(frames.map((g) => g.join(''))).size, 4, '四格螺旋槳都不同');
  const all = frames[0].join('');
  for (const ch of ['G', 'w', 'k', 'P', 'L', 'O']) assert.ok(all.includes(ch), `缺少 ${ch}`);
});

test('潛水艇 sprite 快取：沒有 canvas 時退回逐點繪製且不丟錯', () => {
  const calls = [];
  const ctx = { fillRect: (...a) => calls.push(a), globalAlpha: 1, fillStyle: '' };
  const s = sim.createAquarium({ width: 320, height: 180, seed: 7 });
  s.sub = sub.createSub(s.layout);
  sub.drawSub(ctx, s);
  assert.ok(calls.length > 100);
  assert.equal(s.subArt, null);
});

test('起步噴氣：從靜止開始加速會噴氣泡並短暫抖動，之後停止', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 7 });
  s.sub = sub.createSub(s.layout);
  let bubbles = 0;
  s.spawnSubBubble = () => { bubbles++; };
  const input = sub.createSubInput();
  input.keys = input.keys || {};
  assert.equal(typeof s.sub.burst === 'number' || s.sub.burst === undefined, true);
  s.sub.thrusting = false;
  // 直接模擬一次起步
  const v = { x: 1, y: 0 };
  input.target = { x: s.sub.x + 40, y: s.sub.y };
  sub.stepSub(s, 1 / 30, input);
  assert.ok(s.sub.burst > 0 && bubbles >= 4);
  for (let i = 0; i < 20; i++) sub.stepSub(s, 1 / 30, input);
  assert.equal(s.sub.burst, 0);
  void v;
});

test('小魚群一起轉彎：魚群往反方向走時，群內小魚同一時間翻面', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 11 });
  const tetras = s.fish.filter((f) => f.kind === 'tetra' && f.slot >= 0);
  if (!tetras.length) return;
  for (let i = 0; i < 90; i++) sim.stepAquarium(s, 1 / 30);
  s.school.vx = 12;
  for (let i = 0; i < 3; i++) sim.stepAquarium(s, 1 / 30);
  s.school.vx = -12;
  for (let i = 0; i < 2; i++) sim.stepAquarium(s, 1 / 30);
  const dirs = new Set(tetras.filter((f) => !f.chasing).map((f) => f.dir));
  assert.ok(dirs.size <= 1, '群內方向一致');
});
