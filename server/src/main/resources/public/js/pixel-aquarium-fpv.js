/**
 * #1301 潛水艇第一人稱視角（駕駛艙）：Doom 式 2.5D 射線投射＋看板精靈，不引入 3D 引擎。
 * 這支只放「世界、移動、投影」的純邏輯（可在 node 直接測試）；畫面在 pixel-aquarium-fpv-view.js。
 *
 * 世界：把側視的水族箱撐成有深度的長方體。x＝缸寬、z＝缸深、y＝缸內高度（跟 2D 一樣，往下變大）。
 * 魚／蝦／水母的 (x, y) 沿用 2D 模擬；z 由每隻生物固定的雜湊決定，再加一點慢慢飄的起伏。
 * 不能上下看（地平線固定），但可以上浮／下潛；遠近高低用看板投影，天然有視差。
 * 只在本機；進出駕駛艙不會同步給別人，也不寫入共養數值。
 */
import { setSubmarine } from './pixel-aquarium-dodge.js';
import { PUFF_TIME, decorSlots, shrimpGround, fishScale, ALWAYS_DECOR, critterSize } from './pixel-aquarium-sim.js';
import { reactFish, SUB_W, SUB_H } from './pixel-aquarium-sub.js';

export const FPV_FOV_DEG = 70;
export const FPV_MAX_SPEED = 38;
export const FPV_ACCEL = 70;
export const FPV_DRAG = 1.8;
export const FPV_TURN_SPEED = 1.9;
export const FPV_RISE_SPEED = 22;
export const FPV_MARGIN = 7;
export const FPV_NEAR = 5;

function clamp(v, lo, hi) { return v < lo ? lo : v > hi ? hi : v; }

/** 穩定的 0..1 雜湊（同一個 seed 永遠同一個值）。 */
export function hash01(n) {
  let h = Math.imul((n | 0) ^ 0x9e3779b9, 0x85ebca6b);
  h ^= h >>> 13;
  h = Math.imul(h, 0xc2b2ae35);
  h ^= h >>> 16;
  return ((h >>> 0) % 100000) / 100000;
}

/** 水族箱長方體：寬沿用 2D，深度約半個寬。 */
export function fpvWorld(layout) {
  const W = layout.width;
  return {
    W,
    D: Math.round(Math.max(140, W * 0.5)),
    surface: layout.surface,
    sandTop: layout.sandTop
  };
}

/** 實體按鍵 → 駕駛軸向；跟潛水艇一樣先看 code（注音輸入法下 key 會變成別的字）。 */
export function fpvAxis(code, key) {
  switch (code) {
    case 'ArrowUp': case 'KeyW': return 'forward';
    case 'ArrowDown': case 'KeyS': return 'back';
    case 'ArrowLeft': case 'KeyA': return 'left';
    case 'ArrowRight': case 'KeyD': return 'right';
    case 'KeyQ': case 'PageUp': case 'Space': return 'rise';
    case 'KeyE': case 'PageDown': case 'ShiftLeft': case 'ShiftRight': return 'dive';
    default: break;
  }
  if (code) return null;
  switch (String(key || '').toLowerCase()) {
    case 'arrowup': case 'w': return 'forward';
    case 'arrowdown': case 's': return 'back';
    case 'arrowleft': case 'a': return 'left';
    case 'arrowright': case 'd': return 'right';
    case 'q': case 'pageup': return 'rise';
    case 'e': case 'pagedown': return 'dive';
    default: return null;
  }
}

export function createFpvInput() {
  return { forward: false, back: false, left: false, right: false, rise: false, dive: false, turn: 0 };
}

export function createFpv() {
  return { active: false, x: 0, y: 0, z: 0, ang: 0, speed: 0, vy: 0, yawVel: 0, t: 0, bob: 0 };
}

export function enterFpv(fpv, state) {
  const w = fpvWorld(state.layout);
  const sub = state.sub;
  fpv.active = true;
  fpv.x = clamp(sub.x, FPV_MARGIN, w.W - FPV_MARGIN);
  fpv.y = clamp(sub.y, w.surface + 6, w.sandTop - 8);
  fpv.z = w.D * 0.5;
  // 朝缸裡比較長的那一邊看
  fpv.ang = fpv.x < w.W / 2 ? 0 : Math.PI;
  fpv.speed = 0; fpv.vy = 0; fpv.yawVel = 0; fpv.t = 0;
  return fpv;
}

export function leaveFpv(fpv, state) {
  fpv.active = false;
  fpv.speed = 0;
  if (state && state.sub) {
    state.sub.idle = 0;
    state.sub.vx = 0;
    state.sub.vy = 0;
  }
}

/** 射線打到長方體缸壁：回傳 { dist, side, u }（u＝沿壁的位置，給貼圖用）。 */
export function castBox(world, x, z, ang) {
  const dx = Math.cos(ang);
  const dz = Math.sin(ang);
  let best = Infinity;
  let side = 'xW';
  if (dx > 1e-9) { const t = (world.W - x) / dx; if (t < best) { best = t; side = 'xW'; } }
  if (dx < -1e-9) { const t = (0 - x) / dx; if (t < best) { best = t; side = 'x0'; } }
  if (dz > 1e-9) { const t = (world.D - z) / dz; if (t < best) { best = t; side = 'zD'; } }
  if (dz < -1e-9) { const t = (0 - z) / dz; if (t < best) { best = t; side = 'z0'; } }
  if (!(best < Infinity)) best = 1;
  best = Math.max(0.01, best);
  const u = side === 'xW' || side === 'x0' ? z + dz * best : x + dx * best;
  return { dist: best, side, u };
}

/** 往前走一步（上浮／下潛／轉向／前後），並把結果同步回 2D 潛水艇讓魚照常閃避。 */
export function stepFpv(fpv, state, dt, input) {
  if (!fpv.active || !state || !state.sub || !(dt > 0)) return;
  const w = fpvWorld(state.layout);
  const inp = input || createFpvInput();
  fpv.t += dt;
  // 轉向：鍵盤＋觸控拖曳的類比值，平滑追上目標角速度
  const turnIn = clamp((inp.right ? 1 : 0) - (inp.left ? 1 : 0) + (inp.turn || 0), -1, 1);
  const wantYaw = turnIn * FPV_TURN_SPEED;
  fpv.yawVel += (wantYaw - fpv.yawVel) * Math.min(1, dt * 9);
  fpv.ang += fpv.yawVel * dt;
  // 前後：沿著朝向加速，水阻減速
  const thrust = (inp.forward ? 1 : 0) - (inp.back ? 1 : 0);
  fpv.speed += thrust * FPV_ACCEL * dt;
  fpv.speed *= Math.exp(-FPV_DRAG * dt);
  fpv.speed = clamp(fpv.speed, -FPV_MAX_SPEED * 0.6, FPV_MAX_SPEED);
  const nx = fpv.x + Math.cos(fpv.ang) * fpv.speed * dt;
  const nz = fpv.z + Math.sin(fpv.ang) * fpv.speed * dt;
  fpv.x = clamp(nx, FPV_MARGIN, w.W - FPV_MARGIN);
  fpv.z = clamp(nz, FPV_MARGIN, w.D - FPV_MARGIN);
  if (fpv.x !== nx || fpv.z !== nz) fpv.speed *= 0.5; // 撞到缸壁：減速，不彈飛
  // 上浮／下潛
  const vyWant = ((inp.dive ? 1 : 0) - (inp.rise ? 1 : 0)) * FPV_RISE_SPEED;
  fpv.vy += (vyWant - fpv.vy) * Math.min(1, dt * 6);
  const minY = w.surface + SUB_H / 2 + 4;
  const maxY = w.sandTop - SUB_H / 2 - 1;
  const ny = fpv.y + fpv.vy * dt;
  fpv.y = clamp(ny, minY, maxY);
  if (fpv.y !== ny) fpv.vy = 0;
  const moving = Math.abs(fpv.speed) > 2 || Math.abs(fpv.vy) > 2 || Math.abs(fpv.yawVel) > 0.1;
  fpv.bob = moving ? 0 : Math.sin(fpv.t * 1.3) * 0.5;
  syncSub(fpv, state, dt, moving);
}

/** 讓 2D 潛水艇跟著動：魚的閃避／好奇／河豚鼓起、尾巴冒泡都沿用既有邏輯。 */
export function syncSub(fpv, state, dt, moving) {
  const sub = state.sub;
  const dx = Math.cos(fpv.ang) * fpv.speed;
  sub.vx = dx;
  sub.vy = fpv.vy;
  sub.x = fpv.x;
  sub.y = fpv.y;
  if (Math.abs(Math.cos(fpv.ang)) > 0.2) sub.dir = Math.cos(fpv.ang) > 0 ? 1 : -1;
  sub.idle = 0;
  sub.driving = true;
  const speed = Math.hypot(fpv.speed, fpv.vy);
  sub.prop += dt * (2 + speed * 0.9);
  sub.beam += (1 - sub.beam) * Math.min(1, dt * 4);
  sub.bubbleCd -= dt;
  if (speed > 6 && sub.bubbleCd <= 0 && typeof state.spawnSubBubble === 'function') {
    sub.bubbleCd = 0.14;
    state.spawnSubBubble(state, sub.x - sub.dir * (SUB_W / 2 + 1), sub.y + 1, speed > 20 ? 1 : 0);
  }
  setSubmarine(state, { x: sub.x, y: sub.y, w: SUB_W - 2, h: SUB_H - 2 });
  reactFish(state, dt, Math.hypot(dx, sub.vy), PUFF_TIME);
  return moving;
}

/** 看板投影：世界點 → 畫面（view 為正方形 size）。看不見回 null。 */
export function project(fpv, view, px, py, pz) {
  const dx = px - fpv.x;
  const dz = pz - fpv.z;
  const ca = Math.cos(fpv.ang);
  const sa = Math.sin(fpv.ang);
  const fwd = dx * ca + dz * sa;
  if (fwd < FPV_NEAR) return null;
  const rgt = dx * sa - dz * ca;
  const k = view.focal / fwd;
  const sx = view.size / 2 + rgt * k;
  const sy = view.size / 2 + (py - fpv.y) * k;
  return { sx, sy, scale: k, dist: fwd, rgt };
}

export function makeView(size) {
  const half = (FPV_FOV_DEG * Math.PI) / 360;
  return { size, focal: size / 2 / Math.tan(half) };
}

/** 每隻生物固定的深度（z）：第一次見到才抽，之後不變，加上一點慢慢飄。 */
function zOf(world, obj, idx, salt, t) {
  if (obj.fpvH == null) obj.fpvH = hash01(idx * 7919 + salt * 104729 + 17);
  const base = world.D * (0.12 + 0.76 * obj.fpvH);
  return base + Math.sin(t * 0.33 + obj.fpvH * 40) * 4;
}

/**
 * 收集這一幀要畫的看板（世界座標＋貼圖）。sprites 是 art.sprites。
 * 回傳陣列元素：{ kind, x, y, z, img, w, h, dir, glow?, foot? }
 */
export function gatherBillboards(state, world, sprites, t) {
  const out = [];
  const pick = (kind, variant, frame, dir) => {
    const sets = variant && typeof sprites.variant === 'function' ? sprites.variant(kind, variant) : sprites[kind];
    const set = sets && sets[(frame | 0) % sets.length];
    if (!set) return null;
    return dir < 0 ? set.left : set.right;
  };
  const fish = state.fish || [];
  for (let i = 0; i < fish.length; i++) {
    const f = fish[i];
    const frame = Math.floor((f.anim || 0) * 3) % 4;
    const img = pick(f.kind, f.variant, frame, f.dir);
    if (!img) continue;
    const sc = fishScale(f);
    out.push({
      kind: 'fish', x: f.cx, y: f.cy, z: zOf(world, f, i, 1, t), img, w: img.width * sc, h: img.height * sc,
      dir: f.dir || 1, flip: true, glow: !!(f.shiny || f.visitor),
      alt: pick(f.kind, f.variant, frame, -(f.dir || 1))
    });
  }
  const crit = state.shrimp || [];
  for (let i = 0; i < crit.length; i++) {
    const s = crit[i];
    const frame = Math.floor((s.anim || 0) * 2) % 2;
    const img = pick(s.kind, null, frame, s.dir);
    if (!img) continue;
    const size = critterSize(s);
    const ground = shrimpGround(state, s);
    out.push({
      kind: 'crit', x: s.x + size.w / 2, y: ground - img.height / 2 - (s.hop || 0), z: zOf(world, s, i, 2, 0) * 0.9 + world.D * 0.05,
      img, w: img.width, h: img.height, dir: s.dir || 1, flip: true, alt: pick(s.kind, null, frame, -(s.dir || 1))
    });
  }
  const jel = state.jellies || [];
  for (let i = 0; i < jel.length; i++) {
    const j = jel[i];
    const sc = j.scale > 0 ? j.scale : 1;
    out.push({ kind: 'jelly', x: j.cx, y: j.cy, z: zOf(world, j, i, 3, t), img: null, w: 14 * sc, h: 12 * sc, pulse: j.pulse || 0, phase: j.phase || 0, dir: 1 });
  }
  // 擺飾（寶箱、貝殼燈、發光珊瑚）排在缸後半
  const active = state.activeDecor && state.activeDecor.length ? state.activeDecor : ALWAYS_DECOR;
  const slots = decorSlots(state.layout);
  let di = 0;
  for (const id of ALWAYS_DECOR) {
    di++;
    if (active.indexOf(id) < 0) continue;
    const s = slots[id];
    const img = pick(id, null, Math.sin(t * 1.6 + di) > 0 ? 1 : 0, 1);
    if (!img) continue;
    out.push({ kind: 'decor', id, x: s.x, y: s.y - img.height / 2, z: world.D * (0.3 + 0.18 * di), img, w: img.width, h: img.height, dir: 1, glow: id !== 'treasure_chest' });
  }
  // 水草：2D 的海草欄位各給一個固定的深度
  const fr = (state.scene && state.scene.fronds) || [];
  for (let i = 0; i < fr.length; i++) {
    const f = fr[i];
    out.push({
      kind: 'frond', x: f.x, y: world.sandTop - f.h / 2, z: world.D * (f.back ? 0.78 + 0.18 * hash01(i + 5) : 0.2 + 0.5 * hash01(i + 11)),
      img: null, w: Math.max(2, f.thick || 2), h: f.h, back: !!f.back, phase: f.phase || 0, amp: f.amp || 2, dir: 1
    });
  }
  // 飼料與氣泡：小點
  for (const p of state.pellets || []) out.push({ kind: 'dot', x: p.x, y: p.y, z: zOf(world, p, 0, 4, 0) + world.D * 0.0, w: 2, h: 2, color: '#e9c46a', dir: 1 });
  const bub = state.bubbles || [];
  for (let i = 0; i < bub.length; i++) {
    const b = bub[i];
    if (b.fpvH == null) b.fpvH = hash01(i * 31 + 9);
    out.push({ kind: 'dot', x: b.x, y: b.y, z: world.D * (0.1 + 0.8 * b.fpvH), w: 1 + (b.size || 0), h: 1 + (b.size || 0), color: '#bfe9ff', dir: 1, bubble: true });
  }
  return out;
}

/** 看板（相對鏡頭）朝向：魚頭朝向在螢幕的左或右；側面最寬、迎面／背面變窄。 */
export function billboardFacing(fpv, dir) {
  const lateral = dir * Math.sin(fpv.ang);
  return { sign: lateral >= 0 ? 1 : -1, widthK: 0.38 + 0.62 * Math.min(1, Math.abs(lateral)) };
}

/** 距離霧：0＝清楚、1＝完全淹沒。越深（y 越大）越混濁。 */
export function fogAmount(dist, depthY, world) {
  const deep = clamp((depthY - world.surface) / Math.max(1, world.sandTop - world.surface), 0, 1);
  const range = 280 - 90 * deep;
  return clamp(dist / range, 0, 1) ** 0.9;
}

/** 聲納點：把魚等生物換成相對潛水艇朝向的極座標，半徑內才顯示。 */
export function sonarBlips(state, fpv, world, range, t) {
  const out = [];
  const ca = Math.cos(fpv.ang);
  const sa = Math.sin(fpv.ang);
  const add = (x, z, kind) => {
    const dx = x - fpv.x;
    const dz = z - fpv.z;
    const fwd = dx * ca + dz * sa;
    const rgt = dx * sa - dz * ca;
    const d = Math.hypot(fwd, rgt);
    if (d > range) return;
    out.push({ fwd, rgt, d, kind });
  };
  const fish = state.fish || [];
  for (let i = 0; i < fish.length; i++) add(fish[i].cx, zOf(world, fish[i], i, 1, t), 'fish');
  const jel = state.jellies || [];
  for (let i = 0; i < jel.length; i++) add(jel[i].cx, zOf(world, jel[i], i, 3, t), 'jelly');
  return out;
}
