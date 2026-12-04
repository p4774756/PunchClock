import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const dodge = await loadPublicModule('pixel-aquarium-dodge.js');
const hermit = await loadPublicModule('pixel-aquarium-hermit.js');

function tankWithOneFish() {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 3 });
  s.fish = s.fish.slice(0, 1);
  const f = s.fish[0];
  f.cx = 160;
  f.cy = 90;
  f.vx = 0;
  f.vy = 0;
  return { s, f };
}

test('沒有潛水艇時什麼都不做', () => {
  const { s } = tankWithOneFish();
  assert.equal(s.submarine == null, true);
  assert.equal(dodge.stepSubmarineInteractions(s, 1 / 30), null);
  assert.equal(dodge.setSubmarine(s, { x: NaN, y: 1 }), null);
});

test('潛水艇靠近：魚往反方向游開（閃避為主）', () => {
  const { s, f } = tankWithOneFish();
  dodge.setSubmarine(s, { x: 140, y: 90, w: 18, h: 10 });
  const d0 = Math.hypot(f.cx - 140, f.cy - 90);
  for (let i = 0; i < 30; i++) sim.stepAquarium(s, 1 / 30);
  const d1 = Math.hypot(f.cx - 140, f.cy - 90);
  assert.ok(d1 > d0 + 4, '距離變大：' + d0 + ' → ' + d1);
  assert.ok(f.tx > f.cx - 1, '新的目的地在遠離潛水艇的那一邊');
});

test('真的碰到：輕輕推到艇身外、冒泡、潛水艇小晃一下，魚不會受傷', () => {
  const { s, f } = tankWithOneFish();
  const before = { meals: f.mealsFed, full: f.full, scale: f.scale, stage: f.stage };
  dodge.setSubmarine(s, { x: 160, y: 90, w: 18, h: 10 });
  const bubbles0 = s.bubbles.length;
  const r = dodge.dodgeFish(s, f, 1 / 30, 4, 2, sim.spawnBubble);
  assert.equal(r, 'bump');
  const c = dodge.subContact(s.submarine, f, 4, 2);
  assert.equal(c.overlap, false, '推到外緣，不再重疊');
  assert.ok(s.bubbles.length > bubbles0, '冒一串泡泡');
  assert.ok(s.submarine.wobble > 0, '潛水艇小晃一下');
  assert.deepEqual({ meals: f.mealsFed, full: f.full, scale: f.scale, stage: f.stage }, before, '魚的狀態完全不變');
  assert.equal(s.fish.length, 1, '魚還在');
});

test('連續碰撞有冷卻，不會一直冒泡', () => {
  const { s, f } = tankWithOneFish();
  dodge.setSubmarine(s, { x: 160, y: 90 });
  dodge.dodgeFish(s, f, 1 / 30, 4, 2, sim.spawnBubble);
  const n = s.bubbles.length;
  f.cx = 160;
  f.cy = 90;
  dodge.dodgeFish(s, f, 1 / 30, 4, 2, sim.spawnBubble);
  assert.equal(s.bubbles.length, n, '冷卻中不再冒泡');
});

test('潛水艇開到破罐子洞口：寄居蟹縮回去（scareHermit）', () => {
  const s = sim.createAquarium({ width: 320, height: 180, seed: 5 });
  assert.equal(s.hermit.mode, 'peek');
  const home = hermit.hermitHome(s.scene, s.layout);
  dodge.setSubmarine(s, { x: home.x + 60, y: home.peekY - 30 });
  sim.stepAquarium(s, 1 / 30);
  assert.equal(s.hermit.mode, 'peek', '離很遠不會嚇到');
  dodge.setSubmarine(s, { x: home.x + 8, y: home.peekY - 4 });
  sim.stepAquarium(s, 1 / 30);
  assert.equal(s.hermit.mode, 'hide');
  assert.ok(s.hermit.hideFor > 0);
});
