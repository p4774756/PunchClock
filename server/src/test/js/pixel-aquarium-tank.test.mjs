import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const tank = await loadPublicModule('pixel-aquarium-tank.js');
const sim = await loadPublicModule('pixel-aquarium-sim.js');
const sync = await loadPublicModule('pixel-aquarium-sync.js');

const OTHER = 'other-tab-0000002';

function creature(id, species, extra) {
  return Object.assign({
    id, species, generation: 1, bornAt: 0, lifespanHours: 200, mealsFed: 0, favoriteMealsFed: 0,
    variantSeed: 0, stage: 'adult', age: 0.4, shiny: false, visitor: false
  }, extra || {});
}

function tankJson(creatures, extra) {
  return Object.assign({
    success: true, now: 1, cap: 14, count: creatures.filter((c) => !c.visitor).length,
    water: { clarity: 72, clear: false },
    creatures,
    species: [
      { id: 'tetra', label: '燈魚', cap: 6, count: 0, generation: 1 },
      { id: 'clown', label: '小丑魚', cap: 3, count: 0, generation: 2 },
      { id: 'angelfish', label: '神仙魚', cap: 2, count: 0, generation: 1 },
      { id: 'tang', label: '黃倒吊', cap: 2, count: 0, generation: 1 },
      { id: 'seahorse', label: '海馬', cap: 2, count: 0, generation: 1 },
      { id: 'puffer', label: '河豚', cap: 2, count: 0, generation: 1 },
      { id: 'jelly', label: '水母', cap: 2, count: 0, generation: 1 },
      { id: 'turtle', label: '海龜', cap: 2, count: 0, generation: 1 },
      { id: 'shrimp', label: '小蝦', cap: 3, count: 0, generation: 1 },
      { id: 'crab', label: '小蟹', cap: 2, count: 0, generation: 1 }
    ]
  }, extra || {});
}

/** 簡易假 DOM 元素：屬性、事件、classList、children。 */
function makeEl(tag) {
  const attrs = new Map();
  const listeners = {};
  const classes = new Set();
  return {
    tagName: tag || 'div',
    hidden: false, disabled: false, textContent: '', title: '', style: {}, children: [],
    setAttribute(k, v) { attrs.set(k, String(v)); },
    getAttribute(k) { return attrs.has(k) ? attrs.get(k) : null; },
    removeAttribute(k) { attrs.delete(k); },
    hasAttribute(k) { return attrs.has(k); },
    addEventListener(n, f) { (listeners[n] = listeners[n] || []).push(f); },
    removeEventListener(n, f) { listeners[n] = (listeners[n] || []).filter((x) => x !== f); },
    dispatch(n, ev) { for (const f of listeners[n] || []) f(ev || { stopPropagation() {} }); },
    listenerCount(n) { return (listeners[n] || []).length; },
    appendChild(c) { this.children.push(c); return c; },
    querySelector: () => null,
    classList: {
      add(c) { classes.add(c); }, remove(c) { classes.delete(c); }, contains(c) { return classes.has(c); }, toggle() {}
    }
  };
}

function makePanelDom() {
  const els = {
    root: makeEl('section'), toggle: makeEl('button'), panel: makeEl('div'), count: makeEl('span'),
    list: makeEl('div'), msg: makeEl('p'), toast: makeEl('div')
  };
  els.panel.hidden = true;
  els.msg.hidden = true;
  els.toast.hidden = true;
  const foods = ['flake', 'shrimp', 'algae'].map((f) => {
    const b = makeEl('button');
    b.setAttribute('data-aquarium-food', f);
    return b;
  });
  const map = {
    '[data-aquarium-raise]': els.root,
    '[data-aquarium-raise-toggle]': els.toggle,
    '[data-aquarium-raise-panel]': els.panel,
    '[data-aquarium-release-count]': els.count,
    '[data-aquarium-release-list]': els.list,
    '[data-aquarium-raise-msg]': els.msg,
    '[data-aquarium-toast]': els.toast
  };
  const docListeners = {};
  const doc = {
    querySelector: (sel) => map[sel] || null,
    querySelectorAll: (sel) => (sel === '[data-aquarium-food]' ? foods : []),
    createElement: (tag) => makeEl(tag),
    addEventListener(n, f) { docListeners[n] = f; },
    removeEventListener(n) { delete docListeners[n]; },
    key(k) { if (docListeners.keydown) docListeners.keydown({ key: k }); }
  };
  return { doc, els, foods };
}

test('物種、飼料與階段縮放：幼魚小、成魚標準、長老魚略大', () => {
  assert.deepEqual(tank.SPECIES.map((s) => s.id),
    ['tetra', 'clown', 'angelfish', 'tang', 'seahorse', 'puffer', 'jelly', 'turtle', 'shrimp', 'crab']);
  assert.deepEqual(tank.FOODS.map((f) => f.id), ['flake', 'shrimp', 'algae']);
  assert.deepEqual([...sim.FOOD_TYPES], ['flake', 'shrimp', 'algae']);
  assert.ok(tank.stageScale('fry') < 0.8);
  assert.equal(tank.stageScale('adult'), 1);
  assert.ok(tank.stageScale('elder') > 1);
  assert.equal(tank.stageScale('nope'), 1);
  for (const s of tank.SPECIES) {
    if (s.habitat === 'fish') assert.ok(sim.FISH_SPECS[s.id], s.id + ' 有游泳參數');
  }
});

test('世代提示：第 N 代＋階段，閃亮長老與稀客另有說法', () => {
  assert.equal(tank.creatureCaption(creature('c1', 'clown', { generation: 3 })), '第 3 代小丑魚・成魚');
  assert.equal(tank.creatureCaption(creature('c2', 'tetra', { stage: 'fry' })), '第 1 代燈魚・幼魚');
  assert.equal(tank.creatureCaption(creature('c3', 'tang', { stage: 'elder', shiny: true, generation: 2 })), '第 2 代黃倒吊・閃亮長老魚');
  assert.equal(tank.creatureCaption(creature('c4', 'turtle', { stage: 'elder' })), '第 1 代海龜・長老');
  assert.equal(tank.creatureCaption(creature('c5', 'shrimp', { stage: 'fry' })), '第 1 代小蝦・幼體');
  assert.equal(tank.creatureCaption(creature('c6', 'seahorse', { visitor: true })), '稀客海馬・來串門子');
  assert.equal(tank.creatureCaption(null), '');
  assert.equal(tank.creatureCaption(creature('c7', 'clown', { stage: 'fry', full: 30 })), '第 1 代小丑魚・幼魚・吃飽了');
  assert.equal(tank.creatureCaption(creature('c8', 'turtle', { stage: 'adult', generation: 3, full: 12 })), '第 3 代海龜・成體・吃飽了');
  assert.equal(tank.creatureCaption(creature('c9', 'seahorse', { visitor: true, full: 8 })), '稀客海馬・來串門子・吃飽了');
  assert.equal(tank.creatureCaption(creature('c7b', 'clown', { stage: 'fry', full: 0 })), '第 1 代小丑魚・幼魚');
});

test('parseTankState：丟掉未知物種、重複與壞 id；閃亮只給長老；空包回 null', () => {
  const t = tank.parseTankState(tankJson([
    creature('c1', 'clown', { stage: 'elder', shiny: true }),
    creature('c1', 'clown'),
    creature('c2', 'dragon'),
    creature('BAD', 'tetra'),
    creature('c3', 'tetra', { stage: 'fry', shiny: true, generation: -4 }),
    creature('c4', 'jelly', { visitor: true, stage: 'weird' })
  ]));
  assert.deepEqual(t.creatures.map((c) => c.id), ['c1', 'c3', 'c4']);
  assert.equal(t.creatures[0].shiny, true);
  assert.equal(t.creatures[1].shiny, false, '幼魚不會閃亮');
  assert.equal(t.creatures[1].generation, 1);
  assert.equal(t.creatures[2].stage, 'adult');
  assert.equal(t.count, 2, '稀客不算缸內數量');
  assert.equal(t.cap, 14);
  assert.equal(t.speciesCaps.clown.generation, 2);
  assert.equal(tank.parseTankState('not json'), null);
  assert.equal(tank.parseTankState({}), null);
  assert.ok(tank.parseTankState(JSON.stringify(tankJson([]))));
});

test('放魚選單：顯示 9 / 14、滿了全停用、單一物種上限、離線與送出中', () => {
  const nine = [];
  for (let i = 0; i < 9; i++) nine.push(creature('c' + (i + 1), i < 3 ? 'clown' : 'tetra'));
  const t9 = tank.parseTankState(tankJson(nine));
  const m9 = tank.releaseMenuState(t9);
  assert.equal(m9.text, '9 / 14');
  assert.equal(m9.full, false);
  const clown = m9.options.find((o) => o.id === 'clown');
  assert.equal(clown.disabled, true, '小丑魚已 3 隻');
  assert.equal(clown.reason, 'species');
  const tang = m9.options.find((o) => o.id === 'tang');
  assert.equal(tang.disabled, false);

  const full = [];
  for (let i = 0; i < 14; i++) full.push(creature('c' + (i + 1), 'tetra'));
  const m14 = tank.releaseMenuState(tank.parseTankState(tankJson(full)));
  assert.equal(m14.text, '14 / 14');
  assert.equal(m14.full, true);
  assert.ok(m14.options.every((o) => o.disabled && o.reason === 'full'));

  const off = tank.releaseMenuState(null);
  assert.equal(off.ready, false);
  assert.ok(off.options.every((o) => o.reason === 'offline'));
  const busy = tank.releaseMenuState(t9, { busy: true });
  assert.equal(busy.options.find((o) => o.id === 'tang').reason, 'busy');
});

test('飼料切換：選單狀態、偏好記住、三種飼料的落下與誰會吃', () => {
  assert.deepEqual(tank.foodMenuState('shrimp').map((f) => f.pressed), [false, true, false]);
  assert.deepEqual(tank.foodMenuState('???').map((f) => f.pressed), [true, false, false]);
  const store = new Map();
  const win = { localStorage: { getItem: (k) => store.get(k) || null, setItem: (k, v) => store.set(k, v) } };
  assert.equal(tank.loadFoodPreference(win), 'flake');
  tank.saveFoodPreference(win, 'algae');
  assert.equal(tank.loadFoodPreference(win), 'algae');
  assert.equal(tank.loadFoodPreference({ get localStorage() { throw new Error('denied'); } }), 'flake');

  const s = sim.createAquarium({ width: 256, height: 160, seed: 7 });
  s.foodType = 'algae';
  const tabs = sim.dropFood(s, 120, 40);
  assert.ok(tabs.length >= 2 && tabs.length <= 3);
  assert.ok(tabs.every((p) => p.food === 'algae'));
  const flakes = sim.dropFood(s, 60, 40, 'flake');
  assert.ok(flakes.every((p) => p.food === 'flake'));
  assert.equal(sim.dropFood(s, 60, 40, 'bogus')[0].food, 'flake');
  const clown = s.fish.find((f) => f.kind === 'clown');
  const turtle = s.fish.find((f) => f.kind === 'turtle');
  assert.equal(sim.canEat(clown, tabs[0]), false, '海藻錠魚不吃');
  assert.equal(sim.canEat(turtle, tabs[0]), true, '海龜吃海藻錠');
  assert.equal(sim.canEat(clown, flakes[0]), true);
  // 海藻錠沉得比薄片快
  s.pellets = [];
  const a = sim.dropFood(s, 100, 30, 'algae')[0];
  const f = sim.dropFood(s, 140, 30, 'flake')[0];
  s.fish = [];
  s.shrimp = [];
  const ay = a.y;
  const fy = f.y;
  for (let i = 0; i < 20; i++) sim.stepAquarium(s, 0.05);
  assert.ok(a.y - ay > f.y - fy, '海藻錠下沉較快');
});

test('豐年蝦是魚類最愛：吃到會冒愛心', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 3 });
  const fish = s.fish.find((f) => f.kind === 'clown');
  s.fish = [fish];
  s.shrimp = [];
  s.pellets = [];
  fish.cooldown = 0;
  const p = sim.dropFood(s, fish.cx + fish.dir * 6, fish.cy, 'shrimp')[0];
  s.pellets = [p];
  p.x = sim.mouthX(fish);
  p.baseX = p.x;
  p.y = fish.cy;
  const hearts = (s.hearts || []).length;
  for (let i = 0; i < 10 && s.pellets.length; i++) sim.stepAquarium(s, 0.02);
  assert.equal(s.pellets.length, 0, '吃掉了');
  assert.ok(s.hearts.length > hearts, '冒愛心');
  assert.ok(fish.favorite >= 1);
});

test('迷你選單：預設收合、點開才渲染放魚按鈕、切飼料與放魚回呼、Esc 收合', () => {
  const { doc, els, foods } = makePanelDom();
  const picked = [];
  const released = [];
  const panel = tank.mountRaisingPanel({ doc, win: null, food: 'flake', onFood: (f) => picked.push(f), onRelease: (s) => released.push(s) });
  assert.ok(panel);
  assert.equal(els.panel.hidden, true, '預設收合');
  assert.equal(els.toggle.getAttribute('aria-expanded'), 'false');
  assert.equal(foods[0].getAttribute('aria-pressed'), 'true');
  els.toggle.dispatch('click');
  assert.equal(els.panel.hidden, false);
  assert.equal(els.toggle.getAttribute('aria-expanded'), 'true');
  assert.equal(els.list.children.length, 10, '10 種可放');
  assert.equal(els.count.textContent, '— / 14', '還沒連上');
  assert.ok(els.list.children.every((b) => b.disabled));

  const t = tank.parseTankState(tankJson([creature('c1', 'clown'), creature('c2', 'tetra'), creature('c3', 'tetra')]));
  panel.setTank(t);
  assert.equal(els.count.textContent, '3 / 14');
  const clownBtn = els.list.children.find((b) => b.getAttribute('data-aquarium-release') === 'clown');
  assert.equal(clownBtn.disabled, false);
  assert.match(clownBtn.title, /第 2 代小丑魚幼魚/);
  clownBtn.dispatch('click', { stopPropagation() {} });
  assert.deepEqual(released, ['clown']);
  panel.setBusy(true);
  assert.equal(clownBtn.disabled, true, '送出中先停用');
  clownBtn.dispatch('click', { stopPropagation() {} });
  assert.deepEqual(released, ['clown']);
  panel.setBusy(false);

  foods[1].dispatch('click', { stopPropagation() {} });
  assert.deepEqual(picked, ['shrimp']);
  assert.equal(panel.getFood(), 'shrimp');
  assert.equal(foods[1].getAttribute('aria-pressed'), 'true');
  assert.equal(foods[0].getAttribute('aria-pressed'), 'false');

  panel.showMessage('魚缸滿了');
  assert.equal(els.msg.hidden, false);
  assert.equal(els.msg.textContent, '魚缸滿了');
  doc.key('Escape');
  assert.equal(els.panel.hidden, true, 'Esc 收合');
  assert.ok(els.root.listenerCount('pointerdown') > 0, '選單點擊不會穿透到魚缸');
  panel.destroy();
  assert.equal(els.toggle.listenerCount('click'), 0);
});

test('applyTankToAquarium：第一次換成共養魚、新魚從陶罐游出來、離開的化成金色氣泡', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 11 });
  const first = tank.parseTankState(tankJson([
    creature('c1', 'clown', { stage: 'fry', generation: 2 }),
    creature('c2', 'tetra'), creature('c3', 'tetra'),
    creature('c4', 'tang', { stage: 'elder', shiny: true }),
    creature('c5', 'jelly', { stage: 'fry' }),
    creature('c6', 'shrimp'), creature('c7', 'crab', { variantSeed: 5 }),
    creature('c8', 'seahorse', { visitor: true })
  ]));
  const r1 = tank.applyTankToAquarium(s, first);
  assert.equal(r1.added.length, 8);
  assert.equal(s.tankApplied, true);
  assert.deepEqual(s.fish.map((f) => f.kind).sort(), ['clown', 'seahorse', 'tang', 'tetra', 'tetra']);
  assert.deepEqual(s.shrimp.map((x) => x.kind).sort(), ['crab', 'shrimp']);
  assert.equal(s.jellies.length, 1);
  assert.equal(s.jelly, s.jellies[0]);
  const clown = s.fish.find((f) => f.uid === 'c1');
  assert.ok(sim.fishScale(clown) < 0.8, '幼魚體型小');
  assert.equal(clown.caption, '第 2 代小丑魚・幼魚');
  const tang = s.fish.find((f) => f.uid === 'c4');
  assert.ok(sim.fishScale(tang) > 1, '長老略大');
  assert.equal(tang.shiny, true);
  assert.ok(s.jelly.scale < 1, '幼水母也小');
  assert.equal(s.shrimp.find((x) => x.uid === 'c7').variant, 1, '花色 5 % 4 = 1');
  assert.deepEqual(s.fish.filter((f) => f.kind === 'tetra').map((f) => f.slot), [0, 1], '燈魚排隊形');

  // 長大、新放一隻、黃倒吊老去
  const bubbles = s.bubbles.length;
  const next = tank.parseTankState(tankJson([
    creature('c1', 'clown', { stage: 'adult', generation: 2 }),
    creature('c2', 'tetra'), creature('c3', 'tetra'),
    creature('c5', 'jelly'), creature('c6', 'shrimp'), creature('c7', 'crab'),
    creature('c8', 'seahorse', { visitor: true }),
    creature('c9', 'puffer', { stage: 'fry', generation: 3 })
  ]));
  const r2 = tank.applyTankToAquarium(s, next);
  assert.deepEqual(r2.removed, ['c4']);
  assert.deepEqual(r2.added, ['c9']);
  assert.ok(r2.updated.includes('c1'));
  assert.equal(sim.fishScale(s.fish.find((f) => f.uid === 'c1')), 1, '幼魚長成成魚');
  assert.ok(s.bubbles.some((b) => b.gold), '老去化成金色氣泡');
  assert.ok(s.bubbles.length > bubbles);
  const puffer = s.fish.find((f) => f.uid === 'c9');
  assert.ok(Math.abs(puffer.cx - s.scene.pot.cx) < 20, '新幼魚從陶罐口游出來');
  assert.equal(puffer.caption, '第 3 代河豚・幼魚');
  assert.equal(s.tank, next);

  // 稀客回家：一般氣泡（不是金色）
  s.bubbles = [];
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson(next.creatures.filter((c) => c.id !== 'c8'))));
  assert.equal(s.fish.some((f) => f.uid === 'c8'), false);
  assert.ok(s.bubbles.length > 0 && s.bubbles.every((b) => !b.gold));
  assert.deepEqual(tank.applyTankToAquarium(null, next), { added: [], removed: [], updated: [] });
});

test('hitCreature：魚、蝦蟹、水母都能點到並給說明；閃亮長老會冒星光', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 5 });
  assert.equal(tank.hitCreature(s, 10, 10), null, '還沒套共養狀態時不給說明');
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson([
    creature('c1', 'angelfish', { stage: 'elder', shiny: true }), creature('c2', 'crab'), creature('c3', 'jelly')
  ])));
  const fish = s.fish[0];
  assert.equal(tank.hitCreature(s, fish.cx, fish.cy).uid, 'c1');
  const crab = s.shrimp[0];
  const g = sim.shrimpGround(s, crab);
  assert.equal(tank.hitCreature(s, crab.x + 4, g - 2).uid, 'c2');
  const j = s.jellies[0];
  assert.equal(tank.hitCreature(s, j.cx, j.cy + 4).uid, 'c3');
  const sparkles = s.sparkles.length;
  for (let i = 0; i < 40; i++) tank.stepRaisingFx(s, 0.1);
  assert.ok(s.sparkles.length > sparkles, '閃亮長老冒星光');
});

test('tintPixels：花色只做細微變化，輪廓黑與透明像素不動', () => {
  const data = new Uint8ClampedArray([
    242, 122, 29, 255,
    20, 22, 28, 255,
    10, 200, 10, 0,
    255, 255, 255, 255
  ]);
  const same = tank.tintPixels(data, 0);
  assert.deepEqual([...same], [...data]);
  assert.notEqual(same, data, '回傳新陣列');
  const v1 = tank.tintPixels(data, 1);
  assert.notDeepEqual([...v1.slice(0, 3)], [...data.slice(0, 3)], '橘色有微調');
  assert.ok(Math.abs(v1[0] - data[0]) < 60 && Math.abs(v1[1] - data[1]) < 60, '只是細微變化');
  assert.deepEqual([...v1.slice(4, 16)], [...data.slice(4, 16)]);
  assert.equal(tank.variantOf(7), 3);
  assert.equal(tank.variantOf(-1), 3);
  assert.equal(tank.variantOf('x'), 0);
});

test('fetchTankState／releaseFish：解析回應、失敗與錯誤訊息', async () => {
  const calls = [];
  const ok = await tank.fetchTankState(async (url, init) => {
    calls.push({ url, init });
    return { ok: true, json: async () => tankJson([creature('c1', 'clown')]) };
  });
  assert.equal(calls[0].url, '/api/aquarium/state');
  assert.equal(ok.creatures.length, 1);
  assert.equal(await tank.fetchTankState(async () => ({ ok: false })), null);
  assert.equal(await tank.fetchTankState(async () => { throw new Error('net'); }), null);
  assert.equal(await tank.fetchTankState(null), null);

  const posts = [];
  const r = await tank.releaseFish(async (url, init) => {
    posts.push({ url, init });
    return { ok: true, status: 201, json: async () => ({ success: true, id: 'c9', message: '第 2 代小丑魚幼魚游進魚缸了', state: tankJson([creature('c9', 'clown')]) }) };
  }, 'clown', 'me-tab-00000001');
  assert.equal(posts[0].url, '/api/aquarium/fish');
  assert.equal(posts[0].init.method, 'POST');
  assert.deepEqual(JSON.parse(posts[0].init.body), { species: 'clown', clientId: 'me-tab-00000001' });
  assert.equal(r.ok, true);
  assert.equal(r.id, 'c9');
  assert.equal(r.tank.creatures[0].id, 'c9');
  const full = await tank.releaseFish(async () => ({ ok: false, status: 409, json: async () => ({ success: false, message: '魚缸滿了，等等再放' }) }), 'clown');
  assert.equal(full.ok, false);
  assert.equal(full.status, 409);
  assert.equal(full.message, '魚缸滿了，等等再放');
  const down = await tank.releaseFish(async () => { throw new Error('x'); }, 'clown');
  assert.equal(down.ok, false);
  assert.match(down.message, /連不上/);
});

test('toast：一行提示依序播放、幾秒後消失', () => {
  const { doc, els } = makePanelDom();
  const timers = [];
  const win = { setTimeout: (fn) => { timers.push(fn); return timers.length; }, clearTimeout() {} };
  const t = tank.mountToast({ doc, win });
  t.show('第 1 代燈魚去大海旅行了');
  t.show('水好清澈，稀客海馬來串門子了');
  assert.equal(els.toast.hidden, false);
  assert.equal(els.toast.textContent, '第 1 代燈魚去大海旅行了');
  timers.shift()();
  assert.equal(els.toast.textContent, '水好清澈，稀客海馬來串門子了');
  timers.shift()();
  assert.equal(els.toast.hidden, true);
  const none = tank.mountToast({ doc: { querySelector: () => null } });
  none.show('x');
});

test('SSE：tank／notice 事件交給回呼；feed 帶 foodType，persistFeed 時一個人也會送', () => {
  const instances = [];
  class FakeES {
    constructor(url) { this.url = url; this.listeners = {}; instances.push(this); }
    addEventListener(n, f) { (this.listeners[n] = this.listeners[n] || []).push(f); }
    close() {}
    emit(n, d) { for (const f of this.listeners[n] || []) f({ data: typeof d === 'string' ? d : JSON.stringify(d) }); }
  }
  const tanks = [];
  const notices = [];
  const posts = [];
  let opened = 0;
  let clock = 1000;
  const api = sync.mountAquariumSync({
    clientId: 'me-tab-00000001', EventSource: FakeES,
    fetchFn: (url, init) => { posts.push({ url, init }); return Promise.resolve({ ok: true }); },
    setTimeout: () => 1, clearTimeout() {}, now: () => clock,
    persistFeed: true,
    onTank: (t) => tanks.push(t), onNotice: (n) => notices.push(n), onOpen: () => { opened++; }
  });
  const es = instances[0];
  es.onopen({});
  assert.equal(opened, 1, '連上時通知（頁面會重抓狀態）');
  es.emit('tank', tankJson([creature('c1', 'clown')]));
  es.emit('tank', 'not json');
  es.emit('notice', { kind: 'passed', text: '第 1 代小丑魚去大海旅行了' });
  es.emit('notice', { kind: 'passed' });
  assert.equal(tanks.length, 1);
  assert.equal(notices.length, 1);
  assert.equal(notices[0].text, '第 1 代小丑魚去大海旅行了');

  assert.equal(api.send('feed', 0.5, 0.5, { foodType: 'shrimp' }), true, '一個人也記進共養');
  assert.deepEqual(JSON.parse(posts[0].init.body), { clientId: 'me-tab-00000001', type: 'feed', x: 0.5, y: 0.5, foodType: 'shrimp' });
  clock += 500;
  assert.equal(api.send('poke', 0.5, 0.5), false, '其他互動仍只在有人同缸時送');
  assert.equal(api.send('feed', 0.2, 0.2, { foodType: 'weird' }), true);
  assert.equal(JSON.parse(posts[1].init.body).foodType, 'flake');

  assert.deepEqual(sync.parseRemoteAction({ clientId: OTHER, type: 'feed', x: 0.1, y: 0.2, foodType: 'algae' }, 'me-tab-00000001'),
    { clientId: OTHER, type: 'feed', x: 0.1, y: 0.2, foodType: 'algae' });
  assert.equal(sync.parseRemoteAction({ clientId: OTHER, type: 'feed', x: 0.1, y: 0.2, foodType: 'gold' }, 'x').foodType, 'flake');
  const s = sim.createAquarium({ width: 256, height: 160, seed: 2 });
  s.pellets = [];
  assert.equal(sync.applyRemoteAction(s, 'feed', 100, 40, 'algae'), 'feed');
  assert.ok(s.pellets.length && s.pellets.every((p) => p.food === 'algae'), '遠端灑的飼料種類一致');
  api.destroy();
});

test('整合：整頁掛載會讀共養狀態、SSE tank 更新魚群、notice 顯示提示、點擊餵食帶選的飼料', async () => {
  const instances = [];
  class FakeES {
    constructor(url) { this.url = url; this.listeners = {}; instances.push(this); }
    addEventListener(n, f) { (this.listeners[n] = this.listeners[n] || []).push(f); }
    close() {}
    emit(n, d) { for (const f of this.listeners[n] || []) f({ data: typeof d === 'string' ? d : JSON.stringify(d) }); }
  }
  const page = await loadPublicModule('pixel-aquarium.js');
  const { doc: panelDoc, els, foods } = makePanelDom();
  const canvasListeners = {};
  const ctx2d = new Proxy({}, {
    get: (t, k) => (k === 'createImageData' ? (w, h) => ({ data: new Uint8ClampedArray(w * h * 4) }) : () => {}),
    set: () => true
  });
  const canvas = makeEl('canvas');
  canvas.getContext = () => ctx2d;
  canvas.addEventListener = (n, f) => { canvasListeners[n] = f; };
  canvas.getBoundingClientRect = () => ({ left: 0, top: 0, width: 512, height: 320 });
  canvas.setPointerCapture = () => {};
  const tip = makeEl('div');
  tip.hidden = true;
  const doc = {
    hidden: false,
    documentElement: { clientWidth: 512, clientHeight: 320 },
    createElement: (tag) => {
      const el = makeEl(tag);
      el.getContext = () => ctx2d;
      return el;
    },
    querySelector: (sel) => (sel === '[data-aquarium-canvas]' ? canvas : sel === '[data-aquarium-tip]' ? tip : panelDoc.querySelector(sel)),
    querySelectorAll: (sel) => panelDoc.querySelectorAll(sel),
    addEventListener() {}, removeEventListener() {},
    body: makeEl('body')
  };
  const calls = [];
  const state1 = tankJson([creature('c1', 'clown', { stage: 'fry' }), creature('c2', 'turtle')]);
  const win = {
    innerWidth: 512, innerHeight: 320, devicePixelRatio: 1,
    addEventListener() {}, removeEventListener() {},
    setTimeout: () => 1, clearTimeout() {}, setInterval: () => 1, clearInterval() {},
    requestAnimationFrame() {},
    performance: { now: () => 0 }
  };
  const mounted = page.mountPixelAquarium({
    doc, win, EventSource: FakeES,
    fetchFn: (url, init) => {
      calls.push({ url, init });
      if (url === '/api/aquarium/state') return Promise.resolve({ ok: true, json: async () => state1 });
      return Promise.resolve({ ok: true, json: async () => ({}) });
    }
  });
  assert.ok(mounted);
  await mounted.refreshTank();
  assert.ok(calls.some((c) => c.url === '/api/aquarium/state'), '開頁讀共養狀態');
  const st = mounted.getState();
  assert.deepEqual(st.fish.map((f) => f.uid).sort(), ['c1', 'c2'], '換成全站共用的魚');
  assert.equal(els.count.textContent, '2 / 14');

  const es = instances[0];
  es.onopen({});
  es.emit('tank', tankJson([creature('c1', 'clown', { stage: 'adult' }), creature('c2', 'turtle'), creature('c3', 'tetra', { stage: 'fry', generation: 4 })]));
  assert.deepEqual(st.fish.map((f) => f.uid).sort(), ['c1', 'c2', 'c3']);
  assert.equal(st.fish.find((f) => f.uid === 'c1').scale, 1, '跨裝置看到成長');
  assert.equal(els.count.textContent, '3 / 14');
  es.emit('notice', { kind: 'passed', species: 'tang', id: 'c0', text: '第 1 代黃倒吊去大海旅行了' });
  assert.equal(els.toast.textContent, '第 1 代黃倒吊去大海旅行了');

  // 切到海藻錠再點空水面：本機落海藻錠、送出 feed + foodType
  foods[2].dispatch('click', { stopPropagation() {} });
  st.fish = [];
  st.algae = [];
  st.pellets = [];
  canvasListeners.pointerdown({ pointerId: 1, clientX: 256, clientY: 80, timeStamp: 0, button: 0, target: canvas, preventDefault() {} });
  canvasListeners.pointerup({ pointerId: 1, clientX: 256, clientY: 80, timeStamp: 40, preventDefault() {} });
  assert.ok(st.pellets.length > 0 && st.pellets.every((p) => p.food === 'algae'));
  const feeds = calls.filter((c) => c.url === '/api/aquarium/events');
  assert.equal(feeds.length, 1, '只有自己也送 feed（記進共養）');
  assert.equal(JSON.parse(feeds[0].init.body).foodType, 'algae');

  // 滑鼠移過魚：浮現一行說明
  es.emit('tank', tankJson([creature('c5', 'angelfish', { generation: 3 })]));
  const fish = st.fish.find((f) => f.uid === 'c5');
  canvasListeners.pointermove({ pointerId: 9, pointerType: 'mouse', clientX: fish.cx * 2, clientY: fish.cy * 2 });
  assert.equal(tip.hidden, false);
  assert.equal(tip.textContent, '第 3 代神仙魚・成魚');
  canvasListeners.pointermove({ pointerId: 9, pointerType: 'mouse', clientX: 2, clientY: 318 });
  assert.equal(tip.hidden, true);

  // 手機輕點魚：說明要留著；觸控 pointerup 後緊跟的 pointerleave 不能把它收掉
  fish.vx = 0; fish.vy = 0;
  const tx = fish.cx * 2, ty = fish.cy * 2;
  canvasListeners.pointerdown({ pointerId: 3, pointerType: 'touch', clientX: tx, clientY: ty, timeStamp: 1000, button: 0, target: canvas, preventDefault() {} });
  canvasListeners.pointerup({ pointerId: 3, pointerType: 'touch', clientX: tx, clientY: ty, timeStamp: 1040, preventDefault() {} });
  canvasListeners.pointerleave({ pointerId: 3, pointerType: 'touch' });
  assert.equal(tip.hidden, false, '輕點後說明不會一閃即逝');
  assert.equal(tip.textContent, '第 3 代神仙魚・成魚');
  mounted.destroy();
});


test('吃飽了標籤會隨狀態刷新：hover 文案跟著 fullness 增減，沒有數值條', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 33 });
  const parsed = tank.parseTankState(tankJson([
    creature('c1', 'clown', { stage: 'fry', generation: 1 })
  ]));
  tank.applyTankToAquarium(s, parsed);
  const fish = s.fish.find((f) => f.uid === 'c1') || s.fish.find((f) => f.kind === 'clown');
  assert.ok(fish);
  assert.equal(tank.creatureCaption(fish), '第 1 代小丑魚・幼魚');
  sim.feedCreature(s, fish, 'flake');
  sim.feedCreature(s, fish, 'flake');
  sim.feedCreature(s, fish, 'flake');
  assert.equal(sim.isFull(fish), true);
  assert.equal(tank.creatureCaption(fish), '第 1 代小丑魚・幼魚・吃飽了');
  tank.stepRaisingFx(s, 0);
  assert.equal(fish.caption, '第 1 代小丑魚・幼魚・吃飽了');
  fish.full = 0;
  tank.stepRaisingFx(s, 0);
  assert.equal(tank.creatureCaption(fish), '第 1 代小丑魚・幼魚');
  assert.equal(fish.caption, '第 1 代小丑魚・幼魚');
});

test('#1435 水質文字與混濁濃度：80 以上清澈、越低越濁', () => {
  assert.equal(tank.CLEAR_AT, 80);
  assert.equal(tank.waterText({ clear: true, clarity: 92 }), '水質清澈');
  assert.equal(tank.waterText({ clear: false, clarity: 64.7 }), '水質 64');
  assert.equal(tank.waterText({ clear: false }), '水質偏混濁');
  assert.equal(tank.murkAlpha({ clear: true, clarity: 40 }), 0);
  assert.equal(tank.murkAlpha({ clear: false, clarity: 80 }), 0);
  assert.equal(tank.murkAlpha({ clear: false, clarity: 100 }), 0);
  assert.equal(tank.murkAlpha({ clear: false, clarity: 0 }), tank.MURK_MAX_ALPHA);
  assert.equal(tank.murkAlpha({ clear: false, clarity: 40 }), tank.MURK_MAX_ALPHA / 2);
  assert.ok(tank.murkAlpha({ clear: false, clarity: 20 }) > tank.murkAlpha({ clear: false, clarity: 60 }));
  const parsedClear = tank.parseTankState({ water: { clarity: 85.2 }, creatures: [], cap: 14, species: [] });
  assert.equal(parsedClear.clear, true, '沒有 clear 欄位時用 80 門檻');
  assert.equal(tank.waterText(parsedClear), '水質清澈');
  const parsedMurky = tank.parseTankState({ water: { clarity: 40, clear: false }, creatures: [], cap: 14, species: [] });
  assert.equal(tank.waterText(parsedMurky), '水質 40');

  const ops = [];
  const ctx = {
    globalAlpha: 1,
    fillStyle: '',
    save() { ops.push('save'); },
    restore() { ops.push('restore'); },
    fillRect(x, y, w, h) { ops.push({ a: this.globalAlpha, style: this.fillStyle, w, h }); }
  };
  assert.equal(tank.fillMurk(ctx, 100, 60, { clear: true, clarity: 90 }), 0);
  assert.equal(ops.length, 0, '清澈時不鋪薄霧');
  const alpha = tank.fillMurk(ctx, 100, 60, { clear: false, clarity: 40 });
  assert.equal(alpha, tank.MURK_MAX_ALPHA / 2);
  assert.equal(ops[0], 'save');
  assert.equal(ops[1].style, tank.MURK_COLOR);
  assert.ok(Math.abs(ops[1].a - alpha / 255) < 1e-9);
  assert.deepEqual([ops[1].w, ops[1].h], [100, 60]);
  assert.equal(ops[2], 'restore');
});

// ---------------------------------------------------------------- #1440 生命週期

test('#1440 首頁有放魚選單與數量，並保留 3 種飼料', async () => {
  const { readFileSync } = await import('node:fs');
  const html = readFileSync(new URL('../../main/resources/public/index.html', import.meta.url), 'utf8');
  assert.match(html, /data-aquarium-release-list/);
  assert.match(html, /data-aquarium-release-count/);
  assert.equal((html.match(/data-aquarium-food="/g) || []).length, 3);
});

test('#1440 剩餘壽命口語：天、小時、不到 1 小時、快走完', () => {
  const H = 3_600_000;
  assert.equal(tank.remainingLabel(2 * 24 * H), '約 2 天');
  assert.equal(tank.remainingLabel(30 * H), '約 1 天');
  assert.equal(tank.remainingLabel(5 * H), '約 5 小時');
  assert.equal(tank.remainingLabel(0.5 * H), '不到 1 小時');
  assert.equal(tank.remainingLabel(0), '快走完一生了');
  assert.equal(tank.remainingLabel(-5), '快走完一生了');
});

test('#1440 hover 說明：物種・階段・還能活約 N 天；沒有時間資料就不加', () => {
  const H = 3_600_000;
  const now = 1_800_000_000_000;
  const c = { species: 'clown', generation: 1, stage: 'adult', bornAt: now - 70 * H, lifespanHours: 118 };
  assert.equal(tank.creatureCaption(c, now), '第 1 代小丑魚・成魚・還能活約 2 天');
  assert.equal(tank.creatureCaption(c), '第 1 代小丑魚・成魚', '沒給時間不加剩餘壽命（相容舊呼叫）');
  assert.match(tank.creatureCaption(Object.assign({}, c, { stage: 'elder', bornAt: now - 100 * H, lifespanHours: 105 }), now),
    /長老魚・還能活約 5 小時/);
  assert.match(tank.creatureCaption(Object.assign({}, c, { stage: 'fry' }), now), /幼魚・還能活/);
  assert.equal(tank.creatureCaption({ species: 'clown', phase: 'dying' }, now), '小丑魚・翻白肚了');
  assert.equal(tank.creatureCaption({ species: 'tang', phase: 'surface' }, now), '黃倒吊・安息在水面');
  assert.equal(tank.creatureCaption({ species: 'crab', phase: 'bones' }, now), '小蟹・只剩骨頭了');
});

test('#1440 解析死亡欄位：死去的不算缸內數量也不佔放魚名額', () => {
  const t = tank.parseTankState(tankJson([
    creature('c1', 'clown'),
    creature('c2', 'clown', { phase: 'dying', diedAt: 123 }),
    creature('c3', 'tetra', { phase: 'bones', diedAt: 99 }),
    creature('c4', 'tang', { phase: 'bogus' })
  ]));
  assert.equal(t.count, 2, '活的：c1、c4');
  assert.equal(t.creatures.find((c) => c.id === 'c2').phase, 'dying');
  assert.equal(t.creatures.find((c) => c.id === 'c3').diedAt, 99);
  assert.equal(t.creatures.find((c) => c.id === 'c4').phase, null, '不認得的階段當活著');
  const menu = tank.releaseMenuState(t, {});
  assert.equal(menu.options.find((o) => o.id === 'clown').count, 1);
  assert.equal(menu.text, '2 / 14');
});

test('#1440 階段外觀：幼魚淡色且小、長老魚深色且游得慢', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 5 });
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson([
    creature('c1', 'clown', { stage: 'fry' }),
    creature('c2', 'clown', { stage: 'adult' }),
    creature('c3', 'clown', { stage: 'elder' }),
    creature('c4', 'crab', { stage: 'elder' })
  ])));
  const by = (id) => s.fish.concat(s.shrimp).find((f) => f.uid === id);
  assert.equal(by('c1').look, 'pale');
  assert.equal(by('c2').look, null);
  assert.equal(by('c3').look, 'dark');
  assert.ok(by('c1').scale < by('c2').scale && by('c2').scale <= by('c3').scale);
  assert.ok(by('c3').speedMul < 1 && by('c1').speedMul > 1 && by('c2').speedMul === 1);
  assert.ok(by('c4').speedMul < 1, '蝦蟹長老也慢');
});

test('#1440 長老魚真的游得比較慢（同一種子、同一缸比較移動距離）', () => {
  function run(stage) {
    const s = sim.createAquarium({ width: 256, height: 160, seed: 9 });
    tank.applyTankToAquarium(s, tank.parseTankState(tankJson([creature('c1', 'tang', { stage })])));
    const f = s.fish[0];
    f.cx = 100; f.cy = 60; f.tx = 220; f.ty = 60; f.wander = 100;
    const x0 = f.cx;
    for (let i = 0; i < 100; i++) sim.stepAquarium(s, 0.05);
    return Math.abs(f.cx - x0);
  }
  assert.ok(run('elder') < run('adult') * 0.9, '長老魚比成魚慢');
});

test('#1440 lookPixels：pale 變亮變淡、dark 變暗並有斑點、ghost 灰白；輪廓不動', () => {
  const w = 16;
  const data = new Uint8ClampedArray(w * 8 * 4);
  for (let i = 0; i < w * 8; i++) {
    data.set([220, 120, 40, 255], i * 4); // 橘色身體
  }
  data.set([10, 10, 20, 255], 0); // 輪廓
  const lum = (arr, i) => arr[i * 4] + arr[i * 4 + 1] + arr[i * 4 + 2];
  const pale = tank.lookPixels(data, 'pale', w);
  const dark = tank.lookPixels(data, 'dark', w);
  const ghost = tank.lookPixels(data, 'ghost', w);
  assert.ok(lum(pale, 5) > lum(data, 5), '幼魚更亮');
  assert.ok(pale[5 * 4] - pale[5 * 4 + 2] < data[5 * 4] - data[5 * 4 + 2], '幼魚彩度更低');
  assert.ok(lum(dark, 5) < lum(data, 5), '長老魚更暗');
  let spots = 0;
  const base = lum(dark, 1);
  for (let i = 1; i < w * 8; i++) if (lum(dark, i) < base * 0.8) spots++;
  assert.ok(spots >= 3, '有幾顆深色小斑點：' + spots);
  const spread = Math.max(...[0, 1, 2].map((k) => ghost[5 * 4 + k])) - Math.min(...[0, 1, 2].map((k) => ghost[5 * 4 + k]));
  assert.ok(spread < 60, '翻白肚幾乎沒有色彩');
  for (const out of [pale, dark, ghost]) assert.deepEqual(Array.from(out.slice(0, 4)), [10, 10, 20, 255], '輪廓不動');
  assert.deepEqual(Array.from(tank.lookPixels(data, null, w)), Array.from(data), '沒有 look 原樣');
  assert.notEqual(tank.lookPixels(data, null, w), data, '回傳新陣列');
});

test('#1440 死亡：活魚變遺體→翻白肚上浮→水面停留→骨頭沉到沙上→消失', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 21 });
  const L = s.layout;
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson([creature('c1', 'clown'), creature('c2', 'crab'), creature('c3', 'tang')])));
  assert.equal((s.corpses || []).length, 0);
  const fish = s.fish.find((f) => f.uid === 'c1');
  fish.cy = L.swimBottom - 10;
  const startY = fish.cy;

  const dying = tank.parseTankState(tankJson([
    creature('c1', 'clown', { phase: 'dying', diedAt: 5 }), creature('c2', 'crab'), creature('c3', 'tang')]));
  const r = tank.applyTankToAquarium(s, dying);
  assert.deepEqual(r.removed, ['c1']);
  assert.deepEqual(s.fish.map((f) => f.uid).sort(), ['c3'], '遺體不再游動');
  assert.equal(s.corpses.length, 1);
  const k = s.corpses[0];
  assert.equal(k.uid, 'c1');
  assert.equal(k.phase, 'dying');
  assert.equal(Math.round(k.y), Math.round(startY), '從死去的位置開始');
  assert.equal(k.flip, 0);
  assert.equal(s.shiny, undefined);
  assert.equal(s.sparkles.length, 0, '安靜離開，不冒金色氣泡');

  // 翻身並上浮
  for (let i = 0; i < 20; i++) tank.stepCorpses(s, 0.1);
  assert.equal(k.flip, 1, '翻成肚皮朝上');
  assert.ok(k.y < startY, '往上浮');
  for (let i = 0; i < 400; i++) tank.stepCorpses(s, 0.1);
  assert.ok(Math.abs(k.y - (L.surface + 3)) < 1.5, '停在水面：' + k.y);

  // 水面停留 → 骨頭
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson([
    creature('c1', 'clown', { phase: 'surface', diedAt: 5 }), creature('c2', 'crab'), creature('c3', 'tang')])));
  assert.equal(k.phase, 'surface');
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson([
    creature('c1', 'clown', { phase: 'bones', diedAt: 5 }), creature('c2', 'crab'), creature('c3', 'tang')])));
  assert.equal(k.phase, 'bones');
  tank.stepCorpses(s, 0.5);
  assert.ok(k.y > L.surface + 3 + 3, '骨頭開始往下沉');
  for (let i = 0; i < 400; i++) tank.stepCorpses(s, 0.1);
  assert.ok(k.y >= L.sandTop + 2 && k.y <= L.sandTop + 6, '躺在沙上：' + k.y + ' / ' + L.sandTop);
  const rest = k.y;
  tank.stepCorpses(s, 1);
  assert.equal(k.y, rest, '躺著不再動');

  // 消失
  const gone = tank.applyTankToAquarium(s, tank.parseTankState(tankJson([creature('c2', 'crab'), creature('c3', 'tang')])));
  assert.equal(s.corpses.length, 0);
  assert.deepEqual(gone.removed, []);
});

test('#1440 重新整理時伺服器說已是骨頭／水面：直接擺在對應位置', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 3 });
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson([
    creature('c1', 'tetra', { phase: 'bones', diedAt: 1 }),
    creature('c2', 'jelly', { phase: 'surface', diedAt: 1 }),
    creature('c3', 'shrimp', { phase: 'dying', diedAt: 1 }),
    creature('c4', 'tang')
  ])));
  assert.equal(s.corpses.length, 3);
  const by = (id) => s.corpses.find((k) => k.uid === id);
  assert.ok(by('c1').y >= s.layout.sandTop + 2, '骨頭在沙上');
  assert.equal(by('c2').y, s.layout.surface + 3, '水面');
  assert.equal(by('c3').flip, 1);
  assert.equal(s.fish.length, 1);
  assert.equal(s.shrimp.length, 0);
  assert.equal(s.jellies.length, 0);
});

test('#1440 遺體可 hover：回傳死亡階段說明；骨頭畫得出來', () => {
  const s = sim.createAquarium({ width: 256, height: 160, seed: 3 });
  tank.applyTankToAquarium(s, tank.parseTankState(tankJson([creature('c1', 'clown', { phase: 'bones', diedAt: 1 })])));
  const k = s.corpses[0];
  const hit = tank.hitCreature(s, k.x, k.y);
  assert.equal(hit && hit.uid, 'c1');
  assert.equal(tank.creatureCaption(hit, Date.now()), '小丑魚・只剩骨頭了');
  assert.equal(tank.hitCreature(s, k.x + 60, k.y), null);

  const rects = [];
  const ctx = { fillRect: (...a) => rects.push([ctx.fillStyle, ...a]), fillStyle: '' };
  const n = tank.drawBones(ctx, 50, 100, 14, 1);
  assert.ok(n >= 10 && rects.length === n, '脊椎、肋骨、頭骨、尾鰭');
  assert.ok(rects.some((r) => r[0] === '#ece6d2') && rects.some((r) => r[0] === '#3a362c'), '骨色與眼洞');
  for (const r of rects) {
    assert.ok(r[1] >= 50 - 7 - 1 && r[1] <= 50 + 7 + 1, '不超出寬度：' + r[1]);
  }
  const left = [];
  const ctx2 = { fillRect: (...a) => left.push([ctx2.fillStyle, ...a]), fillStyle: '' };
  tank.drawBones(ctx2, 50, 100, 14, -1);
  const skullR = rects.find((r) => r[0] === '#3a362c');
  const skullL = left.find((r) => r[0] === '#3a362c');
  assert.ok(skullR[1] > 50 && skullL[1] < 50, '頭朝向左右鏡射');
});
