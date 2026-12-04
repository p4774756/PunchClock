import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const light = await loadPublicModule('pixel-aquarium-light.js');

function tank(w = 320, h = 180, opts) {
  const s = sim.createAquarium({ width: w, height: h, seed: 5 });
  s.light = light.createLight(s.layout, opts);
  return s;
}

function fakeCtx() {
  const calls = { rects: 0, alphas: new Set() };
  return {
    calls,
    set fillStyle(v) {},
    set globalAlpha(v) { calls.alphas.add(v); },
    get globalAlpha() { return 1; },
    fillRect() { calls.rects++; }
  };
}

test('抖色：level 0 不畫、1 全畫、中間約等比例', () => {
  assert.equal(light.ditherOn(3, 3, 0), false);
  assert.equal(light.ditherOn(3, 3, 1), true);
  let on = 0;
  for (let y = 0; y < 4; y++) for (let x = 0; x < 4; x++) if (light.ditherOn(x, y, 0.5)) on++;
  assert.equal(on, 8);
});

test('桌面：4 道光束＋46 顆浮塵；手機 lite 減量', () => {
  const full = tank();
  assert.equal(full.light.rays.length, light.RAY_COUNT);
  assert.equal(full.light.dust.length, light.DUST_COUNT);
  assert.equal(full.light.lite, false);
  const lite = tank(320, 180, { lite: true });
  assert.ok(lite.light.lite);
  assert.ok(lite.light.rays.length < full.light.rays.length);
  assert.ok(lite.light.dust.length < full.light.dust.length);
  const narrow = tank(130, 282);
  assert.ok(narrow.light.lite, '窄畫面自動走 lite');
});

test('光影跟日夜走：夜晚光束更淡、色偏藍，黃昏偏暖', () => {
  const s = tank();
  s.daylight = { phase: 'day', shaft: 1 };
  const day = light.lightMood(s);
  s.daylight = { phase: 'night', shaft: 0.35 };
  const night = light.lightMood(s);
  s.daylight = { phase: 'dusk', shaft: 1.15 };
  const dusk = light.lightMood(s);
  assert.ok(night.ray < day.ray);
  assert.ok(night.caustic < day.caustic);
  assert.notEqual(night.rayColor, day.rayColor);
  assert.notEqual(dusk.rayColor, day.rayColor);
  s.daylight = { phase: 'day', shaft: 1 };
  s.decorFx = { night: true };
  assert.ok(light.lightMood(s).ray < day.ray, '夜燈模式更收斂');
});

test('浮塵會往下飄、出界或到底就從上面重生，數量不變', () => {
  const s = tank();
  const n = s.light.dust.length;
  const y0 = s.light.dust.map((p) => p.y);
  for (let i = 0; i < 30; i++) light.stepLight(s, 1 / 30);
  assert.equal(s.light.dust.length, n);
  assert.ok(s.light.dust.some((p, i) => p.y > y0[i]));
  for (let i = 0; i < 30 * 120; i++) light.stepLight(s, 1 / 30);
  for (const p of s.light.dust) {
    assert.ok(p.y < s.layout.sandTop && p.y > s.layout.surface - 1);
    assert.ok(p.x > -3 && p.x < s.layout.width + 3);
  }
});

test('reduced-motion：完全靜止', () => {
  const s = tank();
  s.depth = { reduced: true };
  const before = JSON.stringify(s.light.dust);
  for (let i = 0; i < 60; i++) light.stepLight(s, 1 / 30);
  assert.equal(JSON.stringify(s.light.dust), before);
  assert.equal(s.light.t, 0);
});

test('三個繪製函式都會畫東西，夜晚焦散更少', () => {
  const s = tank();
  s.daylight = { phase: 'day', shaft: 1 };
  const a = fakeCtx(); light.drawLightRays(a, s);
  const b = fakeCtx(); light.drawDust(b, s);
  const c = fakeCtx(); light.drawLightCaustics(c, s);
  assert.ok(a.calls.rects > 100);
  assert.ok(b.calls.rects > 5);
  assert.ok(c.calls.rects > 20);
  const lite = tank(320, 180, { lite: true });
  lite.daylight = { phase: 'day', shaft: 1 };
  const d = fakeCtx(); light.drawLightCaustics(d, lite);
  assert.ok(d.calls.rects < c.calls.rects, 'lite 格子較粗、畫得少');
});

test('光束寬度往下變窄、位置隨斜度右移', () => {
  const s = tank();
  const ray = s.light.rays[0];
  const top = light.rayAt(s.layout, ray, s.layout.surface + 2, 0, true);
  const bot = light.rayAt(s.layout, ray, s.layout.sandTop - 2, 0, true);
  assert.ok(bot.w < top.w);
  assert.ok(bot.cx > top.cx);
});

test('視窗縮放：浮塵照比例搬位置', () => {
  const s = tank();
  const old = s.layout;
  const p = s.light.dust[0];
  const fx = p.x / old.width;
  sim.resizeAquarium(s, 200, 300);
  light.resizeLight(s, old);
  assert.ok(Math.abs(s.light.dust[0].x / s.layout.width - fx) < 0.01);
});
