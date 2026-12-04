import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const sim = await loadPublicModule('pixel-aquarium-sim.js');
const sub = await loadPublicModule('pixel-aquarium-sub.js');
const fpvMod = await loadPublicModule('pixel-aquarium-fpv.js');
const view = await loadPublicModule('pixel-aquarium-fpv-view.js');

function setup(w = 320, h = 180) {
  const s = sim.createAquarium({ width: w, height: h, seed: 7 });
  s.sub = sub.createSub(s.layout);
  const f = fpvMod.createFpv();
  fpvMod.enterFpv(f, s);
  return { s, f };
}

test('駕駛艙按鍵：先看實體 code（注音輸入法下 WASD 也能用），沒有 code 才退回 key', () => {
  assert.equal(fpvMod.fpvAxis('KeyW', 'ㄊ'), 'forward');
  assert.equal(fpvMod.fpvAxis('KeyA', 'ㄇ'), 'left');
  assert.equal(fpvMod.fpvAxis('KeyS', 'ㄋ'), 'back');
  assert.equal(fpvMod.fpvAxis('KeyD', 'ㄎ'), 'right');
  assert.equal(fpvMod.fpvAxis('ArrowUp', 'ArrowUp'), 'forward');
  assert.equal(fpvMod.fpvAxis('KeyQ', 'q'), 'rise');
  assert.equal(fpvMod.fpvAxis('KeyE', 'e'), 'dive');
  assert.equal(fpvMod.fpvAxis('', 'w'), 'forward');
  assert.equal(fpvMod.fpvAxis('KeyZ', 'z'), null);
  assert.equal(fpvMod.fpvAxis(undefined, 'x'), null);
});

test('射線打到缸壁：距離與落點正確，四個方向都有解', () => {
  const world = { W: 300, D: 150, surface: 5, sandTop: 150 };
  const east = fpvMod.castBox(world, 100, 50, 0);
  assert.equal(east.side, 'xW');
  assert.ok(Math.abs(east.dist - 200) < 1e-6);
  assert.ok(Math.abs(east.u - 50) < 1e-6);
  const west = fpvMod.castBox(world, 100, 50, Math.PI);
  assert.equal(west.side, 'x0');
  assert.ok(Math.abs(west.dist - 100) < 1e-6);
  const south = fpvMod.castBox(world, 100, 50, Math.PI / 2);
  assert.equal(south.side, 'zD');
  assert.ok(Math.abs(south.dist - 100) < 1e-6);
  const north = fpvMod.castBox(world, 100, 50, -Math.PI / 2);
  assert.equal(north.side, 'z0');
  assert.ok(Math.abs(north.dist - 50) < 1e-6);
  for (let a = 0; a < Math.PI * 2; a += 0.17) {
    const h = fpvMod.castBox(world, 150, 75, a);
    assert.ok(h.dist > 0 && h.dist < 400);
  }
});

test('進入駕駛艙：從 2D 潛水艇的位置出發，z 在缸中間', () => {
  const { s, f } = setup();
  assert.equal(f.active, true);
  assert.ok(Math.abs(f.x - s.sub.x) < 0.001);
  const w = fpvMod.fpvWorld(s.layout);
  assert.equal(f.z, w.D * 0.5);
});

test('前進、轉向、上浮下潛都會動，而且撞不出缸壁', () => {
  const { s, f } = setup();
  const input = fpvMod.createFpvInput();
  const w = fpvMod.fpvWorld(s.layout);
  f.ang = 0;
  const x0 = f.x;
  input.forward = true;
  for (let i = 0; i < 60; i++) fpvMod.stepFpv(f, s, 1 / 30, input);
  assert.ok(f.x > x0 + 5, '前進會沿朝向移動');
  // 一直開到撞牆
  for (let i = 0; i < 600; i++) fpvMod.stepFpv(f, s, 1 / 30, input);
  assert.ok(f.x <= w.W - fpvMod.FPV_MARGIN + 1e-6);
  assert.ok(f.z >= fpvMod.FPV_MARGIN && f.z <= w.D - fpvMod.FPV_MARGIN);
  input.forward = false;
  input.right = true;
  const a0 = f.ang;
  for (let i = 0; i < 30; i++) fpvMod.stepFpv(f, s, 1 / 30, input);
  assert.ok(f.ang > a0 + 0.5, '右轉角度增加');
  input.right = false;
  input.dive = true;
  const y0 = f.y;
  for (let i = 0; i < 30; i++) fpvMod.stepFpv(f, s, 1 / 30, input);
  assert.ok(f.y > y0, '下潛 y 變大');
  input.dive = false;
  input.rise = true;
  for (let i = 0; i < 900; i++) fpvMod.stepFpv(f, s, 1 / 30, input);
  assert.ok(f.y >= w.surface + 2 && f.y <= w.sandTop, '上浮不會衝出水面');
});

test('駕駛艙會把位置同步回 2D 潛水艇，魚照樣閃避', () => {
  const { s, f } = setup();
  const input = fpvMod.createFpvInput();
  input.forward = true;
  f.ang = 0;
  for (let i = 0; i < 40; i++) fpvMod.stepFpv(f, s, 1 / 30, input);
  assert.equal(s.sub.x, f.x);
  assert.equal(s.sub.y, f.y);
  assert.equal(s.sub.driving, true);
  assert.equal(s.sub.idle, 0);
  assert.ok(s.sub.vx > 0);
  assert.ok(s.sub.beam > 0.5);
});

test('離開後不再受控：active 關閉、速度歸零，潛水艇停在原地', () => {
  const { s, f } = setup();
  f.speed = 20;
  fpvMod.leaveFpv(f, s);
  assert.equal(f.active, false);
  assert.equal(s.sub.vx, 0);
  const x = s.sub.x;
  fpvMod.stepFpv(f, s, 0.1, fpvMod.createFpvInput());
  assert.equal(s.sub.x, x);
});

test('看板投影：正前方在畫面中央，右邊的在右邊，背後的看不到，越遠越小', () => {
  const f = { x: 0, y: 50, z: 0, ang: 0 };
  const v = fpvMod.makeView(100);
  const mid = fpvMod.project(f, v, 100, 50, 0);
  assert.ok(Math.abs(mid.sx - 50) < 1e-6 && Math.abs(mid.sy - 50) < 1e-6);
  const right = fpvMod.project(f, v, 100, 50, -30); // 朝 +x 看時右手邊是 -z
  assert.ok(right.sx > 50);
  const left = fpvMod.project(f, v, 100, 50, 30);
  assert.ok(left.sx < 50);
  assert.equal(fpvMod.project(f, v, -50, 50, 0), null);
  const far = fpvMod.project(f, v, 200, 50, 0);
  assert.ok(far.scale < mid.scale);
  const higher = fpvMod.project(f, v, 100, 20, 0); // y 越小越高
  assert.ok(higher.sy < 50);
  // 轉 90 度朝 +z 看時，原本的右邊（-z）變成背後
  const turned = { ...f, ang: Math.PI / 2 };
  assert.equal(fpvMod.project(turned, v, 100, 50, -30), null);
});

test('看板收集：魚、蝦蟹、水母、擺飾、水草都帶深度，z 固定且在缸內', () => {
  const { s } = setup();
  const w = fpvMod.fpvWorld(s.layout);
  const mk = () => ({ width: 8, height: 6 });
  const sprites = new Proxy({}, {
    get: (_t, kind) => (kind === 'variant' ? undefined : [{ left: mk(), right: mk() }, { left: mk(), right: mk() }])
  });
  const a = fpvMod.gatherBillboards(s, w, sprites, 1);
  assert.ok(a.some((e) => e.kind === 'fish'));
  assert.ok(a.some((e) => e.kind === 'crit'));
  assert.ok(a.some((e) => e.kind === 'decor'));
  assert.ok(a.some((e) => e.kind === 'frond'));
  for (const e of a) {
    assert.ok(e.z >= -6 && e.z <= w.D + 6, e.kind + ' z=' + e.z);
  }
  const b = fpvMod.gatherBillboards(s, w, sprites, 1);
  const fa = a.filter((e) => e.kind === 'fish').map((e) => e.z);
  const fb = b.filter((e) => e.kind === 'fish').map((e) => e.z);
  assert.deepEqual(fa, fb, '同一時間同一隻魚的深度不變');
});

test('看板朝向：魚往螢幕右邊游就用朝右的圖，側面最寬、迎面變窄', () => {
  const side = fpvMod.billboardFacing({ ang: Math.PI / 2 }, 1);
  assert.equal(side.sign, 1);
  assert.ok(Math.abs(side.widthK - 1) < 1e-9);
  const side2 = fpvMod.billboardFacing({ ang: Math.PI / 2 }, -1);
  assert.equal(side2.sign, -1);
  const head = fpvMod.billboardFacing({ ang: 0 }, 1);
  assert.ok(head.widthK < 0.5);
});

test('霧：越遠越濃、越深越濁，介於 0~1', () => {
  const w = { surface: 5, sandTop: 105 };
  assert.equal(fpvMod.fogAmount(0, 50, w), 0);
  assert.ok(fpvMod.fogAmount(100, 50, w) < fpvMod.fogAmount(200, 50, w));
  assert.ok(fpvMod.fogAmount(150, 100, w) > fpvMod.fogAmount(150, 10, w));
  assert.equal(fpvMod.fogAmount(99999, 50, w), 1);
});

test('聲納只顯示範圍內的生物，並換成相對朝向的座標', () => {
  const { s, f } = setup();
  const w = fpvMod.fpvWorld(s.layout);
  const blips = fpvMod.sonarBlips(s, f, w, 120, 0);
  for (const b of blips) assert.ok(b.d <= 120 + 1e-6);
  const none = fpvMod.sonarBlips(s, f, w, 0.001, 0);
  assert.equal(none.length, 0);
});

function fakeDoc() {
  const mkCtx = () => ({
    createImageData: (w, h) => ({ width: w, height: h, data: new Uint8ClampedArray(w * h * 4) }),
    putImageData() {}, fillRect() {}, drawImage() {}, save() {}, restore() {}, beginPath() {}, arc() {}, clip() {},
    set fillStyle(_v) {}, set globalAlpha(_v) {}, set imageSmoothingEnabled(_v) {}
  });
  return { createElement: () => ({ width: 0, height: 0, getContext: () => mkCtx() }) };
}

test('駕駛艙版面：橫向 256x144、直向 144x256，舷窗圓完整放得進畫面', () => {
  for (const portrait of [false, true]) {
    const L = view.cockpitLayout(portrait);
    assert.equal(L.portrait, portrait);
    assert.ok(L.port.cx - L.port.rout >= 0 && L.port.cx + L.port.rout <= L.w);
    assert.ok(L.port.cy - L.port.rout >= 0 && L.port.cy + L.port.rout <= L.h);
    for (const d of [L.dial, L.sonar]) {
      assert.ok(d.cx - d.r - 3 >= 0 && d.cx + d.r + 3 <= L.w);
      assert.ok(d.cy - d.r - 3 >= 0 && d.cy + d.r + 3 <= L.h);
    }
  }
  assert.equal(view.cockpitLayout(false).w, 256);
  assert.equal(view.cockpitLayout(true).h, 256);
});

test('駕駛艙畫面可以在無 DOM 環境畫出一幀（不丟錯、牆距都是有限數）', () => {
  const { s, f } = setup();
  const doc = fakeDoc();
  const L = view.cockpitLayout(false);
  assert.ok(view.buildCockpitBackground(doc, L));
  const S = L.port.rin * 2;
  const vctx = doc.createElement('canvas').getContext('2d');
  const img = vctx.createImageData(S, S);
  const buf = new Uint32Array(img.data.buffer);
  const zbuf = new Float32Array(S);
  const v = fpvMod.makeView(S);
  const world = fpvMod.fpvWorld(s.layout);
  view.renderWorld(vctx, img, buf, zbuf, s, f, v, world, 0.5);
  for (const d of zbuf) assert.ok(Number.isFinite(d) && d > 0);
  assert.ok(buf.some((px) => px !== 0), '有畫出像素');
});

test('接線：pixel-aquarium.js 有 F 鍵／雙擊／圖示入口、Esc 離開，駕駛艙時不畫主畫面', async () => {
  const { readFileSync } = await import('node:fs');
  const { dirname, join } = await import('node:path');
  const { fileURLToPath } = await import('node:url');
  const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
  const src = readFileSync(join(root, 'js/pixel-aquarium.js'), 'utf8');
  assert.match(src, /KeyF/);
  assert.match(src, /openCockpit/);
  assert.match(src, /data-aquarium-fpv-open/);
  assert.match(src, /if \(fpv\.active\) stepFpv/);
  assert.match(src, /fpvView\.render/);
  const css = readFileSync(join(root, 'css/pixel-aquarium.css'), 'utf8');
  assert.match(css, /\.aq-fpv \{/);
  assert.match(css, /is-touch \.aq-fpv-pad/);
});
