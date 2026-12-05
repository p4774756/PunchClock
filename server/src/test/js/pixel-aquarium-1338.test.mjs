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

test('#1338b 遠景三層：越近越深、視差倍率越大、各層只有不透明/透明', () => {
  const L = sim.tankLayout(320, 180);
  const layers = art.buildFarLayers(L, 3);
  assert.equal(layers.length, 3);
  const lum = (l) => {
    let n = 0; let s = 0;
    for (let i = 0; i < l.data.length; i += 4) { if (!l.data[i + 3]) continue; n++; s += l.data[i] + l.data[i + 1] + l.data[i + 2]; assert.equal(l.data[i + 3], 255); }
    return { n, avg: s / Math.max(1, n) };
  };
  const stats = layers.map(lum);
  stats.forEach((st) => assert.ok(st.n > 1500, '每層都有剪影'));
  assert.ok(stats[0].avg > stats[1].avg && stats[1].avg > stats[2].avg, '近層比遠層深');
  assert.ok(layers[0].par < layers[1].par && layers[1].par < layers[2].par);
  assert.ok(layers[2].par * 2 <= art.FAR_MARGIN, '最大視差位移不會露出邊緣');
});

test('#1338b 生物明暗更明顯：背暗腹亮、上緣亮邊、外框很深，景深更藍更小', () => {
  const fr = shade.creatureFrames('clown', art.spriteGrid)[0];
  const lumOf = (hex) => { const h = hex.replace('#', ''); return parseInt(h.slice(0, 2), 16) * 0.3 + parseInt(h.slice(2, 4), 16) * 0.59 + parseInt(h.slice(4, 6), 16) * 0.11; };
  let outline = 0; let rim = 0;
  for (const row of fr) for (const c of row) { if (!c) continue; const l = lumOf(c); if (l < 40) outline++; if (l > 200) rim++; }
  assert.ok(outline >= 12, '深色外框夠多');
  assert.ok(rim >= 3, '亮邊與眼睛高光');
  const lv = shade.DEPTH_LEVELS;
  assert.ok(lv[2].fog >= 0.45 && lv[2].scale <= 0.8);
  // 擺尾位移更大
  const g = [['#fff', '#fff', '#fff', '#fff'], ['#fff', '#fff', '#fff', '#fff'], ['#fff', '#fff', '#fff', '#fff'], ['#fff', '#fff', '#fff', '#fff']].map((r) => r.map((c) => c));
  const sh = shade.shearTail(g, 4, 1);
  let moved = 0; for (let y = 0; y < 4; y++) if (sh[y][0] === null) moved++;
  assert.ok(moved >= 2, '尾端至少位移 2 格');
});

test('#1338b 潛水艇發光與頭燈：drawSubLights 只用 fillRect、探照燈夜晚更強、停著有細小氣泡', () => {
  const calls = [];
  const ctx = { fillRect: (...a) => calls.push(a), globalAlpha: 1, fillStyle: '', globalCompositeOperation: 'source-over' };
  const s = sim.createAquarium({ width: 320, height: 180, seed: 7 });
  s.sub = sub.createSub(s.layout);
  sub.drawSubLights(ctx, s);
  assert.ok(calls.length >= 10, '三扇暖窗＋頭燈亮點都有畫');
  assert.equal(ctx.globalCompositeOperation, 'source-over', '畫完還原混色模式');
  let bubbles = 0;
  s.spawnSubBubble = () => { bubbles++; };
  for (let i = 0; i < 240; i++) { s.t = i / 30; sub.stepSub(s, 1 / 30, null); }
  assert.ok(bubbles >= 2, '停著也會冒氣泡');
});
