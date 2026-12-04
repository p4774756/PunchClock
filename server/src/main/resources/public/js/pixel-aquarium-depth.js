/**
 * #1301 2.5D 景深：遠／中／近三層與柔和滑鼠微視差。純邏輯（不碰 DOM），座標是水族箱虛擬像素。
 * - 遠景：淡淡的礁石輪廓、慢慢游的小遠景魚、後層光束；跟滑鼠同方向小幅位移。
 * - 中景：原本的魚、水草、擺飾、蘋果螺（不位移，點魚、餵食的座標完全不變）。
 * - 近景：半透明前景水草、貼近玻璃的大氣泡；跟滑鼠反方向位移較多。
 * prefers-reduced-motion 時視差固定為 0。用自己的亂數，不影響主模擬的決定性結果。
 */

export const PARALLAX_FAR = 2;
export const PARALLAX_NEAR = 5;
/** 垂直方向的幅度只有水平的一半，比較不暈。 */
export const PARALLAX_Y_RATIO = 0.5;
/** 跟上滑鼠的速度（每秒），離開畫面時用較慢的速度回中。 */
export const PARALLAX_FOLLOW = 3;
export const PARALLAX_RETURN = 1.1;
export const FAR_FISH_COUNT = 5;
export const FAR_FISH_SCALE = 0.45;
export const NEAR_BUBBLE_EVERY = 7;

function depthRng(seed) {
  let a = (seed >>> 0) || 0x1301;
  return function next() {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function clampUnit(v) {
  const n = Number(v);
  if (!Number.isFinite(n)) return 0;
  return n < -1 ? -1 : n > 1 ? 1 : n;
}

/** 滑鼠在畫面上的位置（-1..1）對應的各層目標位移；中景永遠是 0。 */
export function parallaxTarget(nx, ny, reduced) {
  if (reduced) return { far: { x: 0, y: 0 }, mid: { x: 0, y: 0 }, near: { x: 0, y: 0 } };
  const x = clampUnit(nx);
  const y = clampUnit(ny);
  return {
    far: { x: x * PARALLAX_FAR, y: y * PARALLAX_FAR * PARALLAX_Y_RATIO },
    mid: { x: 0, y: 0 },
    near: { x: -x * PARALLAX_NEAR, y: -y * PARALLAX_NEAR * PARALLAX_Y_RATIO }
  };
}

/** 位移夾在最大幅度內（給畫圖前最後保險）。 */
export function clampOffset(off, max) {
  const m = Math.abs(max);
  const ym = m * PARALLAX_Y_RATIO;
  const cx = Number.isFinite(off && off.x) ? off.x : 0;
  const cy = Number.isFinite(off && off.y) ? off.y : 0;
  return { x: Math.max(-m, Math.min(m, cx)), y: Math.max(-ym, Math.min(ym, cy)) };
}

function farReefs(layout, rng) {
  const W = layout.width;
  const out = [];
  let x = -4;
  while (x < W + 4) {
    const w = Math.round(W * (0.12 + rng() * 0.14));
    const h = Math.round((layout.sandTop - layout.swimTop) * (0.12 + rng() * 0.16));
    out.push({ x, w, h, bumps: 2 + Math.floor(rng() * 3), seed: Math.floor(rng() * 1000) });
    x += Math.round(w * (0.7 + rng() * 0.4));
  }
  return out;
}

function makeFarFish(layout, rng) {
  const top = layout.swimTop + (layout.sandTop - layout.swimTop) * 0.15;
  const span = (layout.sandTop - layout.swimTop) * 0.5;
  return {
    x: rng() * layout.width,
    y: top + rng() * span,
    dir: rng() < 0.5 ? -1 : 1,
    speed: 2.5 + rng() * 2.5,
    w: 4 + Math.floor(rng() * 3),
    phase: rng() * 6,
    hue: Math.floor(rng() * 3)
  };
}

function nearFronds(layout) {
  const W = layout.width;
  const H = layout.sandTop - layout.swimTop;
  return [
    { x: Math.round(W * 0.045), h: Math.round(H * 0.46), phase: 0.3, thick: 4, amp: 3 },
    { x: Math.round(W * 0.125), h: Math.round(H * 0.3), phase: 1.4, thick: 3, amp: 2 },
    { x: Math.round(W * 0.935), h: Math.round(H * 0.4), phase: 2.2, thick: 4, amp: 3 }
  ];
}

export function createDepth(state, seed) {
  const rng = depthRng(seed == null ? 1301 : seed);
  const L = state.layout;
  const fish = [];
  for (let i = 0; i < FAR_FISH_COUNT; i++) fish.push(makeFarFish(L, rng));
  return {
    rng,
    reefs: farReefs(L, rng),
    farFish: fish,
    fronds: nearFronds(L),
    bubbles: [],
    bubbleTimer: rng() * NEAR_BUBBLE_EVERY,
    pointer: null,
    reduced: false,
    offset: parallaxTarget(0, 0, true),
    t: 0
  };
}

export function ensureDepth(state) {
  if (!state.depth) state.depth = createDepth(state, (state.layout.width * 13 + 1301) | 0);
  return state.depth;
}

/** 頁面把滑鼠位置換成 -1..1 傳進來；null 代表離開畫面。 */
export function setParallaxPointer(state, nx, ny) {
  const d = ensureDepth(state);
  d.pointer = nx == null || ny == null ? null : { x: clampUnit(nx), y: clampUnit(ny) };
  return d.pointer;
}

export function setReducedMotion(state, reduced) {
  const d = ensureDepth(state);
  d.reduced = !!reduced;
  if (d.reduced) d.offset = parallaxTarget(0, 0, true);
}

function approach(cur, target, k) {
  return cur + (target - cur) * k;
}

export function stepDepth(state, dt) {
  const d = ensureDepth(state);
  const L = state.layout;
  d.t += dt;
  const p = d.pointer;
  const target = parallaxTarget(p ? p.x : 0, p ? p.y : 0, d.reduced);
  const k = Math.min(1, dt * (p ? PARALLAX_FOLLOW : PARALLAX_RETURN));
  for (const layer of ['far', 'near']) {
    d.offset[layer].x = approach(d.offset[layer].x, target[layer].x, k);
    d.offset[layer].y = approach(d.offset[layer].y, target[layer].y, k);
  }
  d.offset.far = clampOffset(d.offset.far, PARALLAX_FAR);
  d.offset.near = clampOffset(d.offset.near, PARALLAX_NEAR);
  // 遠景小魚：慢慢游、游出畫面就從另一邊回來
  for (const f of d.farFish) {
    f.x += f.dir * f.speed * dt;
    f.phase += dt;
    if (f.x < -10) f.x = L.width + 8;
    if (f.x > L.width + 10) f.x = -8;
  }
  // 近景大氣泡：偶爾從玻璃邊緣冒一顆，慢慢往上飄
  d.bubbleTimer -= dt;
  if (d.bubbleTimer <= 0) {
    d.bubbleTimer = NEAR_BUBBLE_EVERY * (0.7 + d.rng() * 0.8);
    const left = d.rng() < 0.5;
    d.bubbles.push({
      x: left ? 6 + d.rng() * L.width * 0.1 : L.width * (0.9 + d.rng() * 0.08),
      y: L.sandTop - 2,
      r: 3 + Math.floor(d.rng() * 2),
      phase: d.rng() * 6
    });
  }
  for (let i = d.bubbles.length - 1; i >= 0; i--) {
    const b = d.bubbles[i];
    b.y -= (9 + b.r) * dt;
    b.phase += dt * 1.6;
    if (b.y < L.surface - 4) d.bubbles.splice(i, 1);
  }
  return d;
}

export function resizeDepth(state) {
  const old = state.depth;
  const fresh = createDepth(state, (state.layout.width * 13 + 1301) | 0);
  if (old) {
    fresh.pointer = old.pointer;
    fresh.reduced = old.reduced;
  }
  state.depth = fresh;
  return fresh;
}

/** 遠景魚的顏色：帶水色、偏淡（離越遠越接近水色）。 */
export const FAR_FISH_COLORS = Object.freeze(['#5f8fb4', '#6e9cbc', '#7aa7c2']);
export const FAR_REEF_COLOR = '#1b4566';
/** 近景水草：貼近鏡頭、帶點失焦感的深色剪影。 */
export const NEAR_FROND_COLOR = '#0c2a1e';
export const NEAR_FROND_LIGHT = '#2f5e3a';
export const FAR_REEF_LIGHT = '#245478';
