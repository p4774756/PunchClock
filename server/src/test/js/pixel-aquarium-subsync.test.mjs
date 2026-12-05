import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const sub = await loadPublicModule('pixel-aquarium-sub.js');
const ss = await loadPublicModule('pixel-aquarium-subsync.js');
const sync = await loadPublicModule('pixel-aquarium-sync.js');

const L = { width: 320, height: 180, surface: 20, sandTop: 150 };

function snapOf(o) {
  return { role: 'other', seq: 1, hasPose: true, nx: 0.5, u: 0.5, vx: 0, vy: 0, dir: 1, at: 1000, releasedAt: 0, now: 1000, ...o };
}

test('座標互轉：像素 ↔ 相對座標', () => {
  const n = ss.subToNorm({ x: 160, y: 85, vx: 32, vy: -13, dir: -1 }, L);
  assert.equal(n.nx, 0.5);
  assert.equal(n.u, 0.5);
  assert.equal(n.vx, 0.1);
  assert.equal(n.vy, -0.1);
  assert.equal(n.dir, -1);
  const p = ss.normToPx(n, L);
  assert.equal(p.x, 160);
  assert.equal(p.y, 85);
});

test('parseSubSnapshot：角色與數值驗證、夾限', () => {
  assert.equal(ss.parseSubSnapshot('壞'), null);
  assert.equal(ss.parseSubSnapshot({ role: 'boss', seq: 1 }), null);
  assert.equal(ss.parseSubSnapshot({ role: 'me' }), null);
  const p = ss.parseSubSnapshot(JSON.stringify({ role: 'other', seq: 3, hasPose: true, nx: 9, u: -1, vx: 99, dir: -4 }));
  assert.equal(p.nx, 1);
  assert.equal(p.u, 0);
  assert.equal(p.vx, 3);
  assert.equal(p.dir, -1);
});

test('sampleSub：有人駕駛時用速度短暫外插，且不會無限外插', () => {
  const park = { nx: 0.13, u: 0.9 };
  const s = snapOf({ nx: 0.4, vx: 0.2, at: 1000 });
  const a = ss.sampleSub(s, 1100, park);
  assert.ok(a.driving);
  assert.ok(Math.abs(a.nx - 0.42) < 1e-9);
  const b = ss.sampleSub(s, 9000, park);
  assert.ok(Math.abs(b.nx - 0.45) < 1e-9, '最多外插 0.25 秒');
});

test('sampleSub：沒人駕駛時從最後位置平滑開回停泊點，所有視窗在同一伺服器時間算出同一點', () => {
  const park = { nx: 0.13, u: 0.9 };
  const s = snapOf({ role: 'free', nx: 0.8, u: 0.3, releasedAt: 5000 });
  const T = ss.glideSeconds(s, park) * 1000;
  const start = ss.sampleSub(s, 5000, park);
  assert.ok(Math.abs(start.nx - 0.8) < 1e-9);
  assert.ok(!start.driving && !start.parked);
  const mid = ss.sampleSub(s, 5000 + T / 2, park);
  assert.ok(mid.nx < 0.8 && mid.nx > 0.13);
  assert.equal(mid.dir, -1, '往左開就朝左');
  const again = ss.sampleSub({ ...s }, 5000 + T / 2, park);
  assert.deepEqual(mid, again);
  const end = ss.sampleSub(s, 5000 + T + 10, park);
  assert.ok(end.parked);
  assert.equal(end.nx, 0.13);
  assert.equal(end.dir, 1);
  // 單調：越晚越靠近停泊點
  let prev = 1;
  for (let t = 0; t <= T; t += T / 20) {
    const x = ss.sampleSub(s, 5000 + t, park).nx;
    assert.ok(x <= prev + 1e-9);
    prev = x;
  }
});

test('sampleSub：伺服器剛啟動（沒有位置）就是停在停泊點', () => {
  const park = { nx: 0.13, u: 0.9 };
  const s = ss.sampleSub(snapOf({ role: 'free', hasPose: false }), 100, park);
  assert.ok(s.parked);
  assert.equal(s.nx, 0.13);
  assert.ok(ss.sampleSub(null, 0, park).parked);
});

function fakeClock() {
  const c = { t: 100000 };
  c.now = () => c.t;
  return c;
}

function makeSync(role, extra) {
  const clock = fakeClock();
  const sent = [];
  const roles = [];
  const s = ss.createSubSync({
    now: clock.now,
    send: (action, payload) => { sent.push({ action, payload }); return Promise.resolve(null); },
    onRole: (n, p) => roles.push([n, p])
  });
  if (role) s.applySnapshot({ ...snapOf({ role, seq: 1, now: clock.t }), ...(extra || {}) });
  return { s, clock, sent, roles };
}

const mySub = { x: 100, y: 80, vx: 0, vy: 0, dir: 1 };

test('狀態機：沒有伺服器快照時是 local，維持單機行為不送任何東西', () => {
  const { s, sent } = makeSync(null);
  assert.equal(s.status(), 'local');
  assert.equal(s.requestDrive(mySub, L), true);
  assert.equal(sent.length, 0);
  assert.equal(s.frame(1, mySub, L, true), false);
});

test('狀態機：沒人開就樂觀領取並送 claim；別人在開就被擋', () => {
  const free = makeSync('free');
  assert.equal(free.s.requestDrive(mySub, L), true);
  assert.equal(free.s.status(), 'me');
  assert.equal(free.sent[0].action, 'claim');
  assert.equal(free.sent[0].payload.nx, 0.3125);

  const busy = makeSync('other');
  assert.equal(busy.s.requestDrive(mySub, L), false, '第二位駕駛被擋');
  assert.equal(busy.s.status(), 'other');
  assert.equal(busy.sent.length, 0);
});

test('狀態機：領取後等確認期間，舊的「free」快照不會把駕駛權弄丟；伺服器確認 me 之後才算數', () => {
  const { s, clock } = makeSync('free');
  s.requestDrive(mySub, L);
  s.applySnapshot(snapOf({ role: 'free', seq: 2, now: clock.t }));
  assert.equal(s.status(), 'me');
  s.applySnapshot(snapOf({ role: 'me', seq: 3, now: clock.t }));
  assert.equal(s.status(), 'me');
  // 之後伺服器說 free（閒置交還）就真的失去駕駛權
  s.applySnapshot(snapOf({ role: 'free', seq: 4, now: clock.t }));
  assert.equal(s.status(), 'free');
});

test('狀態機：領取被拒（別人搶先）→ 回到 other，並通知失去駕駛權', async () => {
  const clock = fakeClock();
  const roles = [];
  let s;
  s = ss.createSubSync({
    now: clock.now,
    send: () => Promise.resolve({ status: 409, body: { success: false, sub: snapOf({ role: 'other', seq: 5, now: clock.t }) } }),
    onRole: (n, p) => roles.push([n, p])
  });
  s.applySnapshot(snapOf({ role: 'free', seq: 1, now: clock.t }));
  assert.equal(s.requestDrive(mySub, L), true);
  await new Promise((r) => setTimeout(r, 5));
  assert.equal(s.status(), 'other');
  assert.deepEqual(roles.slice(-1)[0], ['other', 'me']);
});

test('狀態機：忽略比較舊的快照（seq 倒退）', () => {
  const { s, clock } = makeSync('other', { seq: 10 });
  assert.equal(s.applySnapshot(snapOf({ role: 'free', seq: 9, now: clock.t })), false);
  assert.equal(s.status(), 'other');
});

test('駕駛端節流：有人同缸約 8 Hz、只有自己 1 Hz；有操作 input=true；停下來補一個最後位置', () => {
  const { s, sent } = makeSync('free');
  s.requestDrive(mySub, L);
  sent.length = 0;
  s.setViewers(2);
  const moving = { x: 100, y: 80, vx: 20, vy: 0, dir: 1 };
  let sentCount = 0;
  for (let t = 0; t < 1000; t += 16) {
    if (s.frame(t + 1000, moving, L, true)) sentCount++;
  }
  assert.ok(sentCount >= 7 && sentCount <= 9, '約 8Hz：' + sentCount);
  assert.ok(sent.every((m) => m.action === 'pose' && m.payload.input === true));
  // 放開鍵：滑行中 input=false；完全停下後再補一筆，之後不再送
  sent.length = 0;
  s.frame(3000, moving, L, false);
  assert.equal(sent[0].payload.input, false);
  s.frame(3200, { ...moving, vx: 0 }, L, false);
  assert.equal(sent.length, 2, '停下來補一個最後位置');
  s.frame(3400, { ...moving, vx: 0 }, L, false);
  assert.equal(sent.length, 2);
  // 只有自己：1 Hz
  s.setViewers(1);
  sent.length = 0;
  for (let t = 0; t < 3000; t += 16) s.frame(10000 + t, moving, L, true);
  assert.ok(sent.length >= 2 && sent.length <= 4, '1Hz：' + sent.length);
});

test('非駕駛者不送任何位置', () => {
  const { s, sent } = makeSync('other');
  s.setViewers(5);
  for (let t = 0; t < 1000; t += 16) s.frame(t, { x: 1, y: 1, vx: 50, vy: 0, dir: 1 }, L, true);
  assert.equal(sent.length, 0);
});

test('release：只有駕駛送 release，之後狀態是 free', () => {
  const { s, sent } = makeSync('free');
  assert.equal(s.release(), false);
  s.requestDrive(mySub, L);
  sent.length = 0;
  assert.equal(s.release(), true);
  assert.equal(sent[0].action, 'release');
  assert.equal(s.status(), 'free');
});

test('stepSub remote：非駕駛視窗跟著目標內插；位置、方向、探照燈與駕駛端一致', () => {
  const st = sim.createAquarium({ width: 320, height: 180, seed: 7 });
  st.sub = sub.createSub(st.layout);
  st.spawnSubBubble = sim.spawnBubble;
  const Ls = st.layout;
  const target = { nx: 0.7, u: 0.4, vx: 0, vy: 0, dir: -1, driving: true, first: true };
  sub.stepSub(st, 1 / 30, null, target);
  const px = ss.normToPx(target, Ls);
  assert.ok(Math.abs(st.sub.x - px.x) < 1e-6, '第一次直接就位');
  assert.equal(st.sub.dir, -1);
  // 目標移動後 0.5 秒內追上
  target.first = false;
  target.nx = 0.75;
  for (let i = 0; i < 15; i++) sub.stepSub(st, 1 / 30, null, target);
  assert.ok(Math.abs(st.sub.x - 0.75 * Ls.width) < 1.0);
  assert.ok(st.sub.beam > 0.3, '有人駕駛時探照燈亮');
  assert.ok(st.submarine, '魚的閃避位置也交給 dodge 模組');
  // 沒人駕駛（停泊）時探照燈慢慢收、不會自己回港覆蓋位置
  const parked = { nx: 0.13, u: 0.9, vx: 0, vy: 0, dir: 1, driving: false };
  for (let i = 0; i < 300; i++) sub.stepSub(st, 1 / 30, null, parked);
  assert.ok(st.sub.beam < 0.2);
  assert.ok(Math.abs(st.sub.x - 0.13 * Ls.width) < 1.0);
});

test('stepSub：連線時 subNoReturn 讓駕駛端不在本機自己回港', () => {
  const st = sim.createAquarium({ width: 320, height: 180, seed: 7 });
  st.sub = sub.createSub(st.layout);
  st.spawnSubBubble = sim.spawnBubble;
  st.sub.x = 200;
  st.sub.idle = 0;
  st.subNoReturn = true;
  for (let i = 0; i < 30 * 40; i++) sub.stepSub(st, 1 / 30, sub.createSubInput());
  assert.ok(Math.abs(st.sub.x - 200) < 1, '伺服器端才決定回港');
  st.subNoReturn = false;
  for (let i = 0; i < 30 * 60; i++) sub.stepSub(st, 1 / 30, sub.createSubInput());
  assert.ok(st.sub.x < 100, '單機模式照舊回港');
});

class FakeES {
  static last = null;
  constructor(url) { this.url = url; this.listeners = {}; FakeES.last = this; }
  addEventListener(t, f) { this.listeners[t] = f; }
  close() {}
  emit(t, data) { this.listeners[t]({ data: JSON.stringify(data) }); }
}

test('SSE：sub 事件交給 onSub；sendSub 送出 clientId、action 並解析回應；連線關閉時通知 onClose', async () => {
  const got = [];
  let closed = 0;
  const calls = [];
  const m = sync.mountAquariumSync({
    EventSource: FakeES,
    fetchFn: (url, init) => {
      calls.push({ url, init });
      return Promise.resolve({ status: 409, json: () => Promise.resolve({ success: false, sub: { role: 'other' } }) });
    },
    onSub: (s) => got.push(s),
    onClose: () => { closed++; },
    setTimeout: () => 0,
    clearTimeout: () => {}
  });
  FakeES.last.onopen();
  FakeES.last.emit('sub', { role: 'free', seq: 1 });
  assert.equal(got.length, 1);
  const res = await m.sendSub('claim', { nx: 0.2 });
  assert.equal(calls[0].url, '/api/aquarium/sub');
  const body = JSON.parse(calls[0].init.body);
  assert.equal(body.action, 'claim');
  assert.equal(body.clientId, m.clientId);
  assert.equal(body.nx, 0.2);
  assert.equal(res.status, 409);
  assert.equal(res.body.sub.role, 'other');
  FakeES.last.onerror();
  assert.equal(closed, 1);
});
