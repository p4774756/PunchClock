import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const art = await loadPublicModule('pixel-aquarium-art.js');
const page = await loadPublicModule('pixel-aquarium.js');

function run(state, seconds, dt = 1 / 30) {
  const n = Math.round(seconds / dt);
  for (let i = 0; i < n; i++) sim.stepAquarium(state, dt);
  return state;
}

function tank(seed = 9) {
  const s = sim.createAquarium({ width: 320, height: 180, seed });
  s.fish = [];
  s.shrimp = [];
  return s;
}

function tapAt(s, x, y) {
  const touch = sim.createTouchController(s);
  touch.begin(x, y, 0);
  return touch.end(x, y, 60);
}

function center(s, id) {
  const slot = sim.decorSlots(s.layout)[id];
  return { x: slot.x, y: slot.y - slot.h / 2 };
}

test('擺飾精靈尺寸與點擊判定一致，寶箱與貝殼燈放大到看得出來', () => {
  for (const id of sim.ALWAYS_DECOR) {
    for (const f of [0, 1]) {
      const g = art.spriteGrid(id, f);
      assert.equal(g.length, sim.DECOR_SIZE[id].h, id + ' 高');
      assert.equal(g[0].length, sim.DECOR_SIZE[id].w, id + ' 寬');
    }
  }
  assert.ok(sim.DECOR_SIZE.treasure_chest.w >= 14);
  assert.ok(sim.DECOR_SIZE.shell_lamp.w >= 12);
  assert.notDeepEqual(art.spriteGrid('treasure_chest', 0), art.spriteGrid('treasure_chest', 1), '寶箱有開／關兩格');
});

test('點寶箱：打開、冒金泡泡，冷卻中再點不會狂冒', () => {
  const s = tank();
  const c = center(s, 'treasure_chest');
  const before = s.bubbles.filter((b) => b.gold).length;
  const r = tapAt(s, c.x, c.y);
  assert.equal(r.action, 'decor');
  assert.equal(r.id, 'treasure_chest');
  assert.equal(r.effect, 'open');
  assert.equal(s.pellets.length, 0, '點擺飾不灑飼料');
  assert.ok(s.decorFx.chestOpen > 0);
  assert.ok(s.bubbles.filter((b) => b.gold).length > before, '冒金泡泡');
  const again = tapAt(s, c.x, c.y);
  assert.equal(again.effect, 'cooldown');
  run(s, sim.CHEST_OPEN_TIME + 0.2);
  assert.equal(s.decorFx.chestOpen, 0, '過一下自己闔上');
  run(s, sim.CHEST_COOLDOWN);
  assert.equal(tapAt(s, c.x, c.y).effect, 'open', '冷卻過後可以再開');
});

test('寶箱偶爾冒出珍珠，往上飄後消失', () => {
  let sawPearl = false;
  for (let seed = 1; seed < 40 && !sawPearl; seed++) {
    const s = tank(seed);
    const c = center(s, 'treasure_chest');
    tapAt(s, c.x, c.y);
    if (s.decorFx.pearls.length) {
      sawPearl = true;
      const y0 = s.decorFx.pearls[0].y;
      run(s, 0.5);
      assert.ok(s.decorFx.pearls[0].y < y0);
      run(s, sim.PEARL_LIFE);
      assert.equal(s.decorFx.pearls.length, 0);
    }
  }
  assert.ok(sawPearl);
});

test('點貝殼燈：切換夜燈（本機），再點切回來', () => {
  const s = tank();
  const c = center(s, 'shell_lamp');
  assert.equal(s.decorFx.night, false);
  assert.equal(tapAt(s, c.x, c.y).effect, 'night');
  assert.equal(s.decorFx.night, true);
  assert.equal(tapAt(s, c.x, c.y).effect, 'day');
  assert.equal(s.decorFx.night, false);
});

test('點發光珊瑚：脈動一下', () => {
  const s = tank();
  const c = center(s, 'glowing_coral');
  const r = tapAt(s, c.x, c.y);
  assert.equal(r.id, 'glowing_coral');
  assert.ok(s.decorFx.coralPulse > 0);
  run(s, sim.CORAL_PULSE_TIME + 0.1);
  assert.equal(s.decorFx.coralPulse, 0);
});

test('觸控：手指稍微點偏（判定區外擴）也點得到；長按仍是吐泡泡', () => {
  const s = tank();
  const slot = sim.decorSlots(s.layout).treasure_chest;
  const r = tapAt(s, slot.x + slot.w / 2 + sim.DECOR_HIT_PAD - 0.5, slot.y - 2);
  assert.equal(r.action, 'decor');
  const touch = sim.createTouchController(s);
  touch.begin(slot.x, slot.y - 3, 0);
  const held = touch.end(slot.x, slot.y - 3, sim.POINTER_HOLD_MS + 50);
  assert.equal(held.action, 'bubbles');
});

test('擺飾旁邊的水面還是照常灑飼料', () => {
  const s = tank();
  const slot = sim.decorSlots(s.layout).treasure_chest;
  const r = tapAt(s, slot.x, 30);
  assert.equal(r.action, 'feed');
});

test('夜燈喜好存在本機，讀不到時預設關', () => {
  const store = new Map();
  const win = { localStorage: { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, v) } };
  assert.equal(page.loadNightLight(win), false);
  page.saveNightLight(win, true);
  assert.equal(page.loadNightLight(win), true);
  page.saveNightLight(win, false);
  assert.equal(page.loadNightLight(win), false);
  assert.equal(page.loadNightLight({ get localStorage() { throw new Error('denied'); } }), false);
});
