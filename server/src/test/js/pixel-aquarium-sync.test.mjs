import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const sync = await loadPublicModule('pixel-aquarium-sync.js');
const sim = await loadPublicModule('pixel-aquarium-sim.js');
const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

const ME = 'me-tab-00000001';
const OTHER = 'other-tab-0000002';

/** 假 EventSource：可手動觸發事件。 */
function makeFakeES() {
  const instances = [];
  class FakeES {
    constructor(url) {
      this.url = url;
      this.closed = false;
      this.listeners = {};
      instances.push(this);
    }
    addEventListener(name, fn) { (this.listeners[name] = this.listeners[name] || []).push(fn); }
    close() { this.closed = true; }
    emit(name, data) { for (const fn of this.listeners[name] || []) fn({ data: typeof data === 'string' ? data : JSON.stringify(data) }); }
    open() { if (this.onopen) this.onopen({}); }
    fail() { if (this.onerror) this.onerror({}); }
  }
  return { FakeES, instances };
}

function makeTimers() {
  const pending = [];
  let id = 0;
  return {
    setTimeout(fn, ms) { id += 1; pending.push({ id, fn, ms }); return id; },
    clearTimeout(i) { const k = pending.findIndex((p) => p.id === i); if (k >= 0) pending.splice(k, 1); },
    pending,
    runNext() { const p = pending.shift(); if (p) p.fn(); return p; }
  };
}

function mount(extra) {
  const { FakeES, instances } = makeFakeES();
  const timers = makeTimers();
  const calls = [];
  const actions = [];
  const viewers = [];
  let clock = 1000;
  const api = sync.mountAquariumSync(Object.assign({
    win: null,
    doc: null,
    clientId: ME,
    EventSource: FakeES,
    fetchFn: (url, init) => { calls.push({ url, init }); return Promise.resolve({ ok: true }); },
    setTimeout: timers.setTimeout,
    clearTimeout: timers.clearTimeout,
    random: () => 0.5,
    now: () => clock,
    onAction: (a) => actions.push(a),
    onViewers: (n) => viewers.push(n)
  }, extra || {}));
  return { api, instances, timers, calls, actions, viewers, tick(ms) { clock += ms; } };
}

test('clientId：隨機、合法格式、每次不同且不含個資', () => {
  const a = sync.generateClientId({ crypto: { randomUUID: () => '3f2b8c1e-9d4a-4b7e-8a11-0c5d6e7f8a90' } });
  assert.ok(sync.isValidClientId(a));
  const b = sync.generateClientId({});
  const c = sync.generateClientId({});
  assert.ok(sync.isValidClientId(b));
  assert.notEqual(b, c);
  const d = sync.generateClientId({ crypto: { getRandomValues(buf) { buf.fill(171); return buf; } } });
  assert.match(d, /^[0-9a-f]{32}$/);
  assert.equal(sync.isValidClientId('x'), false);
  assert.equal(sync.isValidClientId('has space in it'), false);
  assert.equal(sync.isValidClientId(null), false);
  const m = mount({ clientId: undefined });
  assert.ok(sync.isValidClientId(m.api.clientId));
});

test('clientId 去重：自己送出的事件被忽略，別人的才播；非法事件丟掉', () => {
  assert.equal(sync.parseRemoteAction({ clientId: ME, type: 'feed', x: 0.5, y: 0.5 }, ME), null);
  assert.deepEqual(
    sync.parseRemoteAction('{"clientId":"' + OTHER + '","type":"feed","x":0.25,"y":0.75}', ME),
    { clientId: OTHER, type: 'feed', x: 0.25, y: 0.75 }
  );
  assert.equal(sync.parseRemoteAction({ clientId: OTHER, type: 'explode', x: 0.5, y: 0.5 }, ME), null);
  assert.equal(sync.parseRemoteAction({ clientId: 'bad id', type: 'feed', x: 0.5, y: 0.5 }, ME), null);
  assert.equal(sync.parseRemoteAction({ clientId: OTHER, type: 'feed', x: 'a', y: 0.5 }, ME), null);
  assert.equal(sync.parseRemoteAction('not json', ME), null);
  assert.equal(sync.parseRemoteAction(null, ME), null);
  assert.deepEqual(sync.parseRemoteAction({ clientId: OTHER, type: 'poke', x: -4, y: 9 }, ME), { clientId: OTHER, type: 'poke', x: 0, y: 1 });

  const m = mount();
  const es = m.instances[0];
  es.open();
  es.emit('action', { clientId: ME, type: 'feed', x: 0.1, y: 0.1 });
  es.emit('action', { clientId: OTHER, type: 'bubble', x: 0.2, y: 0.3 });
  assert.equal(m.actions.length, 1);
  assert.equal(m.actions[0].type, 'bubble');
});

test('座標正規化／還原：不同螢幕尺寸對得上，並夾在 0..1', () => {
  assert.deepEqual(sync.normalizePoint(128, 40, 256, 160), { x: 0.5, y: 0.25 });
  assert.deepEqual(sync.normalizePoint(-5, 999, 256, 160), { x: 0, y: 1 });
  assert.deepEqual(sync.normalizePoint(10, 10, 0, 0).x, 1);
  const n = sync.normalizePoint(100, 50, 400, 200);
  const back = sync.denormalizePoint(n.x, n.y, 160, 100);
  assert.deepEqual(back, { x: 40, y: 25 });
  assert.deepEqual(sync.denormalizePoint(2, -1, 100, 50), { x: 100, y: 0 });
  assert.deepEqual(sync.denormalizePoint('x', NaN, 100, 50), { x: 0, y: 0 });
});

test('節流：泡泡 160ms、其他 120ms，合計每秒不超過 7 次', () => {
  const t = sync.createSendThrottle();
  assert.equal(t.allow('bubble', 0), true);
  assert.equal(t.allow('bubble', 90), false);
  assert.equal(t.allow('bubble', 170), true);
  assert.equal(t.allow('feed', 171), true);
  assert.equal(t.allow('feed', 200), false);
  assert.equal(t.allow('feed', 300), true);
  const burst = sync.createSendThrottle({ minGapMs: { a: 0, b: 0, c: 0, d: 0, e: 0, f: 0, g: 0, h: 0 } });
  let ok = 0;
  for (let i = 0; i < 20; i++) if (burst.allow('abcdefgh'[i % 8], 5000 + i * 10)) ok++;
  assert.equal(ok, sync.SEND_MAX_PER_SECOND);
  assert.equal(burst.allow('a', 6500), true, '過了一秒又可以送');
});

test('send：沒連線或只有自己時不送；有人同缸才送並帶 clientId、type、相對座標', () => {
  const m = mount();
  const es = m.instances[0];
  assert.equal(m.api.send('feed', 0.5, 0.5), false, '尚未連線');
  es.open();
  assert.equal(m.api.send('feed', 0.5, 0.5), false, '只有自己，省流量');
  es.emit('viewers', { count: 2 });
  m.tick(500);
  assert.equal(m.api.send('feed', 0.25, 2), true);
  assert.equal(m.calls.length, 1);
  assert.equal(m.calls[0].url, '/api/aquarium/events');
  assert.equal(m.calls[0].init.method, 'POST');
  assert.deepEqual(JSON.parse(m.calls[0].init.body), { clientId: ME, type: 'feed', x: 0.25, y: 1 });
  assert.equal(m.api.send('feed', 0.25, 0.5), false, '同類型 120ms 內被節流');
  assert.equal(m.api.send('explode', 0.5, 0.5), false);
  assert.equal(m.calls.length, 1);
  assert.match(es.url, /^\/api\/aquarium\/stream\?clientId=me-tab-00000001$/);
});

test('fetch 失敗或丟例外不影響本機互動', async () => {
  const m = mount({ fetchFn: () => Promise.reject(new Error('offline')) });
  m.instances[0].open();
  m.instances[0].emit('viewers', { count: 2 });
  assert.equal(m.api.send('poke', 0.1, 0.1), true);
  await new Promise((r) => setImmediate(r));
  const m2 = mount({ fetchFn: () => { throw new Error('sync boom'); } });
  m2.instances[0].open();
  m2.instances[0].emit('viewers', { count: 3 });
  assert.equal(m2.api.send('poke', 0.1, 0.1), true);
});

test('沒有 EventSource：完全降級成本機模式，不丟錯也不送任何請求', () => {
  const calls = [];
  const m = sync.mountAquariumSync({
    win: {}, doc: null, clientId: ME, EventSource: undefined,
    fetchFn: (u) => { calls.push(u); return Promise.resolve(); }
  });
  assert.equal(m.supported, false);
  assert.equal(m.isConnected(), false);
  assert.equal(m.getViewers(), 0);
  assert.equal(m.send('feed', 0.5, 0.5), false);
  assert.equal(calls.length, 0);
  m.destroy();
  const m2 = sync.mountAquariumSync({ win: {}, doc: null, EventSource: null });
  assert.equal(m2.supported, false);
  // new EventSource 丟例外也不會炸
  const m3 = sync.mountAquariumSync({
    win: {}, doc: null, EventSource: function Boom() { throw new Error('blocked'); },
    setTimeout: () => 1, clearTimeout: () => {}
  });
  assert.equal(m3.isConnected(), false);
});

test('斷線：自己關掉後以指數退避重連，成功後重置；人數歸零', () => {
  const m = mount();
  const first = m.instances[0];
  first.open();
  first.emit('viewers', { count: 2 });
  assert.equal(m.api.getViewers(), 2);
  first.fail();
  assert.equal(first.closed, true);
  assert.equal(m.api.getViewers(), 0);
  assert.equal(m.viewers.at(-1), 0);
  assert.equal(m.timers.pending.length, 1);
  const waits = [m.timers.pending[0].ms];
  m.timers.runNext();
  assert.equal(m.instances.length, 2);
  m.instances[1].fail();
  waits.push(m.timers.pending[0].ms);
  m.timers.runNext();
  m.instances[2].fail();
  waits.push(m.timers.pending[0].ms);
  assert.deepEqual(waits, [1000, 2000, 4000]);
  m.timers.runNext();
  m.instances[3].open();
  m.instances[3].fail();
  assert.equal(m.timers.pending[0].ms, 1000, '連上之後退避歸零');
  assert.equal(sync.reconnectDelay(0, () => 0.5), 1000);
  assert.equal(sync.reconnectDelay(3, () => 0.5), 8000);
  assert.equal(sync.reconnectDelay(99, () => 1), 30000);
  assert.ok(sync.reconnectDelay(2, () => 0) < sync.reconnectDelay(2, () => 1));
});

test('分頁隱藏過寬限時間才斷線、回來重連；離線時暫停、上線恢復；舊連線事件不會誤觸', () => {
  const listeners = {};
  const doc = {
    hidden: false,
    addEventListener(n, f) { listeners['doc:' + n] = f; },
    removeEventListener(n) { delete listeners['doc:' + n]; }
  };
  const win = {
    addEventListener(n, f) { listeners['win:' + n] = f; },
    removeEventListener(n) { delete listeners['win:' + n]; }
  };
  const m = mount({ doc, win });
  const es = m.instances[0];
  es.open();
  doc.hidden = true;
  listeners['doc:visibilitychange']();
  assert.equal(es.closed, false, '短暫切換不斷線');
  assert.equal(m.timers.pending[0].ms, sync.HIDDEN_GRACE_MS);
  m.timers.runNext();
  assert.equal(es.closed, true);
  doc.hidden = false;
  listeners['doc:visibilitychange']();
  assert.equal(m.instances.length, 2, '回到前景重新連線');
  es.emit('viewers', { count: 9 });
  assert.equal(m.api.getViewers(), 0, '已關閉的舊連線事件被忽略');
  listeners['win:offline']();
  assert.equal(m.instances[1].closed, true);
  listeners['win:online']();
  assert.equal(m.instances.length, 3);
  m.api.destroy();
  assert.equal(m.instances[2].closed, true);
  assert.deepEqual(Object.keys(listeners), []);
});

test('同缸人數標：>= 2 才顯示「N 人同缸」，1 人或 0 人完全隱藏', () => {
  assert.deepEqual(sync.viewersBadgeState(0), { visible: false, text: '' });
  assert.deepEqual(sync.viewersBadgeState(1), { visible: false, text: '' });
  assert.deepEqual(sync.viewersBadgeState(2), { visible: true, text: '2 人同缸' });
  assert.deepEqual(sync.viewersBadgeState(12), { visible: true, text: '12 人同缸' });
  assert.equal(sync.viewersBadgeState('x').visible, false);
  const attrs = {};
  const el = {
    hidden: true, textContent: '',
    setAttribute(k, v) { attrs[k] = v; },
    removeAttribute(k) { delete attrs[k]; }
  };
  sync.applyViewersBadge(el, 2);
  assert.equal(el.hidden, false);
  assert.equal(el.textContent, '2 人同缸');
  assert.equal(attrs['aria-label'], '2 人同缸');
  sync.applyViewersBadge(el, 1);
  assert.equal(el.hidden, true);
  assert.equal(el.textContent, '');
  assert.equal(attrs['aria-label'], undefined);
  assert.doesNotThrow(() => sync.applyViewersBadge(null, 2));
  assert.equal(sync.parseViewers('{"count":3}'), 3);
  assert.equal(sync.parseViewers({ count: -1 }), null);
  assert.equal(sync.parseViewers('oops'), null);
  const m = mount();
  m.instances[0].emit('viewers', '{"count":2}');
  m.instances[0].emit('viewers', '{"count":1}');
  assert.deepEqual(m.viewers, [2, 1]);
});

test('首頁有隱藏的同缸人數標，CSS 放右上角且不擋點擊', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(html, /<div class="aq-sync" data-aquarium-sync[^>]*\shidden>/);
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  const block = css.slice(css.indexOf('.aq-sync {'));
  assert.match(block, /top: max\(10px/);
  assert.match(block, /right: max\(10px/);
  assert.match(block, /pointer-events: none/);
  assert.match(css, /\.aq-sync\[hidden\]\s*\{\s*display: none/);
});

test('重播別人的互動：飼料、泡泡、逗魚、刷青苔都在對應位置發生', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 11 });
  const p = sync.denormalizePoint(0.5, 0.4, s.layout.width, s.layout.height);

  const pellets = s.pellets.length;
  assert.equal(sync.applyRemoteAction(s, 'feed', p.x, p.y), 'feed');
  assert.ok(s.pellets.length >= pellets + 3);

  const bubbles = s.bubbles.length;
  assert.equal(sync.applyRemoteAction(s, 'bubble', p.x, p.y), 'bubble');
  assert.ok(s.bubbles.length > bubbles);

  const fish = s.fish.find((f) => f.kind === 'puffer');
  fish.cx = p.x;
  fish.cy = p.y;
  assert.equal(sync.applyRemoteAction(s, 'poke', p.x, p.y), 'poke');
  assert.ok(fish.puff > 0, '對到河豚會鼓起來');
  s.fish = [];
  const hearts = (s.hearts || []).length;
  assert.equal(sync.applyRemoteAction(s, 'poke', 10, 60), 'poke');
  assert.ok(s.hearts.length > hearts, '沒魚也有愛心效果');

  const patch = sim.spawnAlgae(s);
  assert.equal(sync.applyRemoteAction(s, 'scrub', patch.x + 3, patch.y), 'scrub');
  assert.equal(s.algae.includes(patch), false, '靠近的青苔被刷掉');
  const before = s.hearts.length;
  assert.equal(sync.applyRemoteAction(s, 'scrub', 5, 70), 'scrub');
  assert.ok(s.hearts.length > before, '附近沒青苔也有效果');

  assert.equal(sync.applyRemoteAction(s, 'explode', 1, 1), null);
  assert.equal(sync.applyRemoteAction(null, 'feed', 1, 1), null);
});

test('整合：整頁掛載時別人的 feed 事件會在本機灑出飼料並顯示人數標，本機點擊會送出相對座標', async () => {
  const { FakeES, instances } = makeFakeES();
  const page = await loadPublicModule('pixel-aquarium.js');
  const badge = { hidden: true, textContent: '', setAttribute() {}, removeAttribute() {} };
  const canvasListeners = {};
  const ctx2d = new Proxy({}, {
    get: (t, k) => (k === 'createImageData' ? (w, h) => ({ data: new Uint8ClampedArray(w * h * 4) }) : () => {}),
    set: () => true
  });
  const makeEl = () => {
    const attrs = new Map();
    return {
      width: 0, height: 0, style: {}, children: [],
      getContext: () => ctx2d,
      addEventListener: (n, f) => { canvasListeners[n] = f; },
      removeEventListener() {},
      getBoundingClientRect: () => ({ left: 0, top: 0, width: 512, height: 320 }),
      setPointerCapture() {},
      setAttribute(k, v) { attrs.set(k, v); },
      removeAttribute(k) { attrs.delete(k); },
      hasAttribute(k) { return attrs.has(k); },
      appendChild(c) { this.children.push(c); return c; },
      querySelector: () => null,
      classList: { add() {}, remove() {}, contains: () => false, toggle() {} }
    };
  };
  const canvas = makeEl();
  const doc = {
    hidden: false,
    documentElement: { clientWidth: 512, clientHeight: 320 },
    createElement: () => makeEl(),
    querySelector: (sel) => (sel === '[data-aquarium-canvas]' ? canvas : sel === '[data-aquarium-sync]' ? badge : null),
    querySelectorAll: () => [],
    addEventListener() {}, removeEventListener() {},
    body: makeEl()
  };
  const posts = [];
  const win = {
    innerWidth: 512, innerHeight: 320, devicePixelRatio: 1,
    addEventListener() {}, removeEventListener() {},
    setTimeout: () => 1, clearTimeout() {}, setInterval: () => 1, clearInterval() {},
    requestAnimationFrame() {},
    performance: { now: () => 0 }
  };
  const mounted = page.mountPixelAquarium({
    doc, win, EventSource: FakeES,
    fetchFn: (url, init) => { posts.push({ url, init }); return Promise.resolve({ ok: true, json: async () => ({}) }); }
  });
  assert.ok(mounted, '掛載成功');
  const es = instances[0];
  assert.ok(es, '有開 SSE');
  es.open();
  assert.equal(badge.hidden, true, '1 人時隱藏');
  es.emit('viewers', { count: 2 });
  assert.equal(badge.hidden, false);
  assert.equal(badge.textContent, '2 人同缸');

  const L = mounted.getState().layout;
  const before = mounted.getState().pellets.length;
  es.emit('action', { clientId: OTHER, type: 'feed', x: 0.5, y: 0.3 });
  assert.ok(mounted.getState().pellets.length >= before + 3, '遠端飼料落在本機');
  const px = mounted.getState().pellets.at(-1).x;
  assert.ok(Math.abs(px - L.width * 0.5) < 8, '落點接近 x*width');
  // #1235 起首頁也會 GET /api/aquarium/state 讀共養狀態，這裡只看互動事件
  const eventPosts = () => posts.filter((p) => p.url === '/api/aquarium/events');
  assert.equal(eventPosts().length, 0, '重播遠端事件不會再回送');

  canvasListeners.pointerdown({ pointerId: 1, clientX: 128, clientY: 160, timeStamp: 0, button: 0, target: canvas, preventDefault() {} });
  canvasListeners.pointerup({ pointerId: 1, clientX: 128, clientY: 160, timeStamp: 50, preventDefault() {} });
  assert.equal(eventPosts().length, 1, '本機點擊送出一次事件');
  assert.equal(eventPosts()[0].url, '/api/aquarium/events');
  const body = JSON.parse(eventPosts()[0].init.body);
  assert.ok(sync.isValidClientId(body.clientId));
  assert.ok(['feed', 'poke', 'scrub'].includes(body.type));
  assert.ok(Math.abs(body.x - 0.25) < 0.02 && Math.abs(body.y - 0.5) < 0.02, '送的是 x/width、y/height: ' + JSON.stringify(body));

  es.emit('viewers', { count: 1 });
  assert.equal(badge.hidden, true, '回到 1 人又隱藏');
  mounted.destroy();
});
