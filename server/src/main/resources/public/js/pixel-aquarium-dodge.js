/**
 * #1301 魚與潛水艇（#1293）：以閃避為主，真的碰到時輕輕推開、冒一串泡泡，潛水艇小晃一下。
 * 魚不會受傷（不動飽足度、不扣任何數值），共養魚缸的魚是大家一起養的。
 * 潛水艇開近破罐子時會嚇到寄居蟹（#1305 的 scareHermit）。
 * 潛水艇本身由 #1293 提供：把 state.submarine 設成 { x, y, w, h }（虛擬像素，中心點）即可。
 */
import { hermitHome, scareHermit } from './pixel-aquarium-hermit.js';

export const SUB_DODGE_RADIUS = 28;
export const SUB_DODGE_PUSH = 34;
export const SUB_BUMP_PUSH = 10;
export const SUB_BUMP_COOLDOWN = 1.2;
export const SUB_WOBBLE_TIME = 0.45;
export const SUB_HERMIT_RADIUS = 24;

export function setSubmarine(state, sub) {
  if (!sub || !Number.isFinite(sub.x) || !Number.isFinite(sub.y)) {
    state.submarine = null;
    return null;
  }
  const prev = state.submarine;
  state.submarine = {
    x: sub.x,
    y: sub.y,
    w: Number.isFinite(sub.w) ? sub.w : 18,
    h: Number.isFinite(sub.h) ? sub.h : 10,
    wobble: prev && prev.wobble > 0 ? prev.wobble : 0
  };
  return state.submarine;
}

/** 魚和潛水艇的距離資訊：d 是中心距離，overlap 是有沒有真的碰到（橢圓近似）。 */
export function subContact(sub, fish, halfW, halfH) {
  const dx = fish.cx - sub.x;
  const dy = fish.cy - sub.y;
  const d = Math.hypot(dx, dy);
  const rx = sub.w / 2 + (halfW || 3);
  const ry = sub.h / 2 + (halfH || 2);
  const e = (dx * dx) / (rx * rx) + (dy * dy) / (ry * ry);
  return { dx, dy, d, overlap: e < 1, e, rx, ry };
}

/**
 * 一隻魚對潛水艇的反應：在閃避半徑內往外加速；重疊時輕推到艇身外緣並冒泡（有冷卻）。
 * 回傳 'bump' | 'dodge' | null。
 */
export function dodgeFish(state, fish, dt, halfW, halfH, spawn) {
  const sub = state.submarine;
  if (!sub || !fish) return null;
  const c = subContact(sub, fish, halfW, halfH);
  if (c.d > SUB_DODGE_RADIUS + Math.max(sub.w, sub.h) / 2) return null;
  const nx = c.d > 0.001 ? c.dx / c.d : (fish.dir || 1);
  const ny = c.d > 0.001 ? c.dy / c.d : 0;
  const near = 1 - Math.min(1, c.d / (SUB_DODGE_RADIUS + Math.max(sub.w, sub.h) / 2));
  fish.vx += nx * SUB_DODGE_PUSH * near * dt * 3;
  fish.vy += ny * SUB_DODGE_PUSH * near * dt * 2;
  // 換個遠離潛水艇的目的地，像被嚇到一樣游開
  fish.tx = fish.cx + nx * 30;
  fish.ty = fish.cy + ny * 12;
  fish.wander = 2;
  fish.bumpCd = Math.max(0, (fish.bumpCd || 0) - dt);
  if (!c.overlap) return 'dodge';
  // 輕碰：推到外緣（不傷魚）
  // 沿著「潛水艇中心 → 魚」的方向推到橢圓外緣再多一點點
  const reach = 1 / Math.sqrt((nx * nx) / (c.rx * c.rx) + (ny * ny) / (c.ry * c.ry));
  fish.cx = sub.x + nx * reach * 1.05;
  fish.cy = sub.y + ny * reach * 1.05;
  fish.vx += nx * SUB_BUMP_PUSH;
  fish.vy += ny * SUB_BUMP_PUSH * 0.6;
  if (fish.bumpCd <= 0) {
    fish.bumpCd = SUB_BUMP_COOLDOWN;
    sub.wobble = SUB_WOBBLE_TIME;
    if (typeof spawn === 'function') {
      for (let i = 0; i < 4; i++) spawn(state, fish.cx + (i - 1.5), fish.cy - 1 - i, i % 2);
    }
  }
  return 'bump';
}

/** 潛水艇開到破罐子洞口附近：寄居蟹縮回去（已經躲著就不重複嚇）。 */
export function maybeScareHermit(state) {
  const sub = state.submarine;
  if (!sub || !state.hermit || !state.scene) return false;
  const home = hermitHome(state.scene, state.layout);
  const hx = state.hermit.mode === 'peek' || state.hermit.mode === 'hide' ? home.x : state.hermit.x;
  const hy = state.hermit.mode === 'peek' || state.hermit.mode === 'hide' ? home.peekY : state.layout.sandTop - 3;
  const d = Math.hypot(sub.x - hx, sub.y - hy);
  if (d > SUB_HERMIT_RADIUS + sub.w / 2) return false;
  if (state.hermit.mode === 'hide' && state.hermit.hideFor > 0.5) return false;
  scareHermit(state);
  return true;
}

export function stepSubmarineInteractions(state, dt, sizeOf, spawn) {
  const sub = state.submarine;
  if (!sub) return null;
  if (sub.wobble > 0) sub.wobble = Math.max(0, sub.wobble - dt);
  let bumps = 0;
  let dodges = 0;
  for (const f of state.fish || []) {
    const size = typeof sizeOf === 'function' ? sizeOf(f) : null;
    const r = dodgeFish(state, f, dt, size ? size.halfW : 4, size ? size.halfH : 2, spawn);
    if (r === 'bump') bumps++;
    else if (r === 'dodge') dodges++;
  }
  const scared = maybeScareHermit(state);
  return { bumps, dodges, scared };
}
