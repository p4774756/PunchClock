/**
 * 首頁復古像素風水族箱的純邏輯（#1202／#1221）：不碰 DOM，座標單位都是「虛擬像素」。
 * 魚群巡游、點水面灑飼料、長按／拖曳吐泡泡、點魚逗牠、偶爾刷青苔。
 * #1238：短時間連吃幾口後會暫時吃飽，悠哉慢游不搶食，過一會兒再恢復。
 * 同一個 seed 與同一串 dt 會得到完全相同的結果，方便單元測試。
 * #1305：破罐子裡住一隻寄居蟹（邏輯在 pixel-aquarium-hermit.js，用自己的亂數）。
 */

import { createHermit, hitHermit, resizeHermit, scareHermit, stepHermit } from './pixel-aquarium-hermit.js';
import { createSnail, resizeSnail, stepSnail } from './pixel-aquarium-snail.js';
import { stepSubmarineInteractions } from './pixel-aquarium-dodge.js';
import { createDepth, resizeDepth, stepDepth } from './pixel-aquarium-depth.js';

export const FISH_SPECS = Object.freeze({
  clown: Object.freeze({ w: 16, h: 9, cruise: 9, dash: 24, detect: 85, steer: 2.2 }),
  tang: Object.freeze({ w: 16, h: 13, cruise: 7, dash: 20, detect: 90, steer: 1.8 }),
  tetra: Object.freeze({ w: 9, h: 4, cruise: 11, dash: 26, detect: 60, steer: 3.2 }),
  puffer: Object.freeze({ w: 14, h: 12, cruise: 5.5, dash: 14, detect: 70, steer: 1.6 }),
  angelfish: Object.freeze({ w: 12, h: 16, cruise: 6.5, dash: 16, detect: 80, steer: 1.7 }),
  turtle: Object.freeze({ w: 18, h: 11, cruise: 4.2, dash: 10, detect: 55, steer: 1.3 }),
  seahorse: Object.freeze({ w: 9, h: 14, cruise: 3.6, dash: 10, detect: 55, steer: 1.4 })
});

export const SHRIMP_SIZE = Object.freeze({ w: 8, h: 5 });
export const CRAB_SIZE = Object.freeze({ w: 10, h: 6 });
/** #1235 三種飼料：一般薄片（全體吃）、豐年蝦（魚類最愛）、海藻沉底錠（沉到底給海龜／蝦／蟹）。 */
export const FOOD_TYPES = Object.freeze(['flake', 'shrimp', 'algae']);
export const MAX_JELLIES = 3;
export const JELLY_SIZE = Object.freeze({ w: 15, h: 30 });
export const MAX_PELLETS = 60;
export const MAX_BUBBLES = 90;
export const PELLET_SINK_SPEED = 5.5;
export const PELLET_LAND_LIFE = 14;
export const EAT_RADIUS = 3.5;
export const EAT_COOLDOWN = 0.35;
export const SPARKLE_LIFE = 0.55;
export const MAX_DT = 0.1;
export const MAX_ALGAE = 4;
export const ALGAE_INTERVAL = 28;
export const ALGAE_HIT_RADIUS = 10;
export const HEART_LIFE = 1.15;
export const HAPPY_TIME = 3.2;
export const PUFF_TIME = 1.35;
export const PUFF_SCALE = 1.45;
export const TURTLE_BOOST_TIME = 2.2;
export const POINTER_HOLD_MS = 220;
export const POINTER_DRAG = 5;
export const BUBBLE_CHASE_RADIUS = 96;
export const FULL_BITES = 2;
/** #1238 暫時吃飽：短時間內連吃幾口就滿足一下，過一會兒再恢復搶食。沒有飽食條，也不會撐死。 */
export const FULL_MEALS = 3;
export const FULL_WINDOW = 30;
export const FULL_TIME_MIN = 25;
export const FULL_TIME_MAX = 40;
export const FULL_SPEED_MUL = 0.72;
export const FULL_BOB = 2.4;
export const FULL_BUBBLE_MIN = 3.6;
export const FULL_BUBBLE_SPAN = 3.2;
export const ALWAYS_DECOR = Object.freeze(['treasure_chest', 'glowing_coral', 'shell_lamp']);
/** #1306 擺飾互動：寶箱打開多久、冷卻多久，珊瑚脈動多久，珍珠機率。 */
export const CHEST_OPEN_TIME = 2.6;
export const CHEST_COOLDOWN = 8;
export const CORAL_PULSE_TIME = 1.4;
export const PEARL_CHANCE = 0.3;
export const PEARL_LIFE = 2.4;
/** 擺飾精靈尺寸（虛擬像素），點擊判定與繪製共用。 */
export const DECOR_SIZE = Object.freeze({
  treasure_chest: Object.freeze({ w: 14, h: 11 }),
  glowing_coral: Object.freeze({ w: 8, h: 8 }),
  shell_lamp: Object.freeze({ w: 12, h: 9 })
});
/** 點擊判定往外多留幾格，手指也點得到。 */
export const DECOR_HIT_PAD = 3;
export const RESIDENT_FISH = Object.freeze(['puffer', 'angelfish', 'turtle']);

const TETRA_SLOTS = [[0, 0], [-10, -5], [-10, 5], [-20, -1], [8, -7], [6, 7]];

/** mulberry32：小而穩定的偽隨機。 */
export function createRng(seed) {
  let a = (seed >>> 0) || 0x9e3779b9;
  return function rng() {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function clamp(v, lo, hi) {
  return v < lo ? lo : v > hi ? hi : v;
}

/**
 * 一個虛擬像素要放大成幾個「裝置像素」：取整數倍才不會糊。
 * 桌機 1280×800 約 5 倍（256×160 虛擬像素）、手機 390×844 約 3 倍（130×282）。
 */
export function pixelScaleFor(viewW, viewH, dpr) {
  const ratio = dpr > 0 ? dpr : 1;
  const minSide = Math.max(1, Math.min(viewW, viewH));
  const cssScale = Math.max(2, Math.round(minSide / 150));
  return Math.max(1, Math.round(cssScale * ratio));
}

export function tankLayout(width, height) {
  const w = Math.max(64, Math.round(width));
  const h = Math.max(64, Math.round(height));
  const sandHeight = Math.max(16, Math.min(30, Math.round(h * 0.13)));
  const sandTop = h - sandHeight;
  const surface = 6;
  return { width: w, height: h, surface, sandTop, swimTop: surface + 8, swimBottom: sandTop - 3 };
}

/** 造景位置（石頭、陶罐、珊瑚、水草、光束、氣泡口），渲染與模擬共用。 */
export function sceneLayout(layout) {
  const W = layout.width;
  const S = layout.sandTop;
  const potR = Math.round(clamp(W * 0.075, 10, 20));
  const potCx = Math.round(W * 0.76);
  const potCy = S + 4 - potR;
  const rocks = [
    { cx: Math.round(W * 0.17), base: S + 5, rx: Math.round(clamp(W * 0.07, 8, 20)), seed: 11, back: true },
    { cx: Math.round(W * 0.86), base: S + 4, rx: Math.round(clamp(W * 0.06, 7, 17)), seed: 23, back: true },
    { cx: Math.round(W * 0.06), base: S + 6, rx: Math.round(clamp(W * 0.09, 10, 26)), seed: 37, back: false },
    { cx: Math.round(W * 0.27), base: S + 6, rx: Math.round(clamp(W * 0.04, 5, 11)), seed: 41, back: false },
    { cx: Math.round(W * 0.95), base: S + 6, rx: Math.round(clamp(W * 0.08, 9, 24)), seed: 53, back: false },
    { cx: Math.round(W * 0.58), base: S + 6, rx: Math.round(clamp(W * 0.025, 4, 7)), seed: 61, back: false }
  ];
  rocks.forEach((r) => { r.ry = Math.round(r.rx * 0.82); });
  const coral = { cx: Math.round(W * 0.13), base: S + 7, size: clamp(W * 0.035, 5, 10) };
  const pot = { cx: potCx, cy: potCy, r: potR };
  const kelpMax = Math.round(Math.min((S - layout.swimTop) * 0.82, 120));
  const fronds = [];
  const leftXs = [0.02, 0.06, 0.1, 0.15, 0.2];
  const rightXs = [0.8, 0.84, 0.89, 0.93, 0.975];
  const heightsL = [0.78, 0.95, 0.62, 0.85, 0.5];
  const heightsR = [0.55, 0.88, 0.7, 0.98, 0.66];
  leftXs.forEach((fx, i) => fronds.push({
    x: Math.round(W * fx), h: Math.max(14, Math.round(kelpMax * heightsL[i])),
    phase: i * 1.7, thick: i % 2 ? 2 : 3, back: i % 2 === 1, amp: 3 + (i % 3)
  }));
  rightXs.forEach((fx, i) => fronds.push({
    x: Math.round(W * fx), h: Math.max(14, Math.round(kelpMax * heightsR[i])),
    phase: 0.9 + i * 1.3, thick: i % 2 ? 3 : 2, back: i % 2 === 0, amp: 3 + ((i + 1) % 3)
  }));
  const tufts = [0.3, 0.44, 0.53, 0.66, 0.71, 0.9].map((fx, i) => ({
    x: Math.round(W * fx), blades: 3 + (i % 3), h: 4 + (i * 2) % 6, phase: i * 0.8
  }));
  const shafts = [0.16, 0.31, 0.47, 0.6, 0.77].map((fx, i) => ({
    x: Math.round(W * fx), width: 6 + (i * 5) % 10, phase: i * 1.9,
    slant: (fx - 0.5) * 0.55 + 0.18
  }));
  const emitters = [
    { x: potCx + Math.round(potR * 0.2), y: potCy - potR - 2, every: 0.8 },
    { x: Math.round(W * 0.09), y: S - 2, every: 1.7 },
    { x: Math.round(W * 0.42), y: S + 1, every: 2.6 },
    { x: Math.round(W * 0.62), y: S + 1, every: 3.4 }
  ];
  return { rocks, coral, pot, fronds, tufts, shafts, emitters };
}

export function fishScale(fish) {
  const base = fish && fish.scale > 0 ? fish.scale : 1;
  const puff = fish && fish.puff > 0 ? fish.puff : 0;
  if (puff <= 0) return base;
  const u = Math.min(1, puff / PUFF_TIME);
  const k = u > 0.22 ? 1 : u / 0.22;
  return base * (1 + (PUFF_SCALE - 1) * k);
}

export function fishBounds(state, fish, chasing) {
  const L = state.layout;
  const spec = FISH_SPECS[fish.kind];
  const scale = fishScale(fish);
  const halfW = spec.w * scale / 2;
  const halfH = spec.h * scale / 2;
  const minY = L.swimTop + halfH;
  const maxY = chasing ? L.sandTop - halfH : L.swimBottom - halfH;
  return {
    minX: halfW + 1,
    maxX: L.width - halfW - 1,
    minY,
    maxY: Math.max(minY, maxY)
  };
}

function fishHalfSize(fish) {
  const spec = FISH_SPECS[fish.kind];
  const scale = fishScale(fish);
  return spec ? { halfW: spec.w * scale / 2, halfH: spec.h * scale / 2 } : { halfW: 4, halfH: 2 };
}

export function mouthX(fish) {
  const spec = FISH_SPECS[fish.kind];
  const scale = fishScale(fish);
  return fish.cx + fish.dir * (spec.w * scale / 2 - 1);
}

function pickWanderTarget(state, fish) {
  const b = fishBounds(state, fish, false);
  const r = state.rng;
  fish.tx = b.minX + (b.maxX - b.minX) * r();
  const span = Math.max(0, b.maxY - b.minY);
  if (fish.preferBottom) fish.ty = b.maxY - span * 0.08 * r();
  else if (fish.preferTop) fish.ty = b.minY + span * (0.08 + 0.28 * r());
  else fish.ty = b.minY + span * (0.12 + 0.76 * r());
  fish.wander = 4 + r() * 7;
}

function makeFish(state, kind, cx, cy, slot) {
  const spec = FISH_SPECS[kind];
  const r = state.rng;
  const dir = r() < 0.5 ? -1 : 1;
  const fish = {
    kind, cx, cy, vx: dir * spec.cruise * 0.6, vy: 0, dir,
    tx: cx, ty: cy, wander: 0, cooldown: 0, anim: r() * 10, chasing: false, slot: slot == null ? -1 : slot,
    scale: 1, stage: 'fry', happy: 0,
    preferBottom: kind === 'turtle', preferTop: kind === 'angelfish'
  };
  pickWanderTarget(state, fish);
  clampFish(state, fish, false);
  return fish;
}

function clampFish(state, fish, chasing) {
  const b = fishBounds(state, fish, chasing);
  let hit = false;
  if (fish.cx < b.minX) { fish.cx = b.minX; fish.vx = Math.abs(fish.vx) * 0.3; hit = true; }
  if (fish.cx > b.maxX) { fish.cx = b.maxX; fish.vx = -Math.abs(fish.vx) * 0.3; hit = true; }
  if (fish.cy < b.minY) { fish.cy = b.minY; fish.vy = 0; hit = true; }
  if (fish.cy > b.maxY) { fish.cy = b.maxY; fish.vy = 0; hit = true; }
  return hit;
}

function makeShrimp(state, x, lane, kind) {
  const r = state.rng;
  const crab = kind === 'crab';
  return {
    kind: crab ? 'crab' : 'shrimp',
    x, lane, dir: r() < 0.5 ? -1 : 1, speed: crab ? 2 + r() * 2 : 2.5 + r() * 2.5,
    mode: 'walk', timer: 1 + r() * 3, hop: 0, hopVy: 0, anim: r() * 10, scale: 1
  };
}

/** 底棲小生物（蝦／蟹）的精靈尺寸。 */
export function critterSize(critter) {
  return critter && critter.kind === 'crab' ? CRAB_SIZE : SHRIMP_SIZE;
}

export function shrimpGround(state, shrimp) {
  return state.layout.sandTop + 3 + shrimp.lane;
}

/** #1235：依共養狀態建立一隻魚（不加進 state.fish，由呼叫端決定）。 */
export function createFish(state, kind, cx, cy, slot) {
  if (!FISH_SPECS[kind]) return null;
  return makeFish(state, kind, cx, cy, slot);
}

/** #1235：建立一隻底棲小生物（蝦或蟹）。 */
export function createCritter(state, kind, x, lane) {
  return makeShrimp(state, x, lane == null ? Math.floor(state.rng() * 5) : lane, kind);
}

/** #1235：建立一隻水母。 */
export function createJelly(state, cx, cy) {
  const L = state.layout;
  const j = {
    cx: cx == null ? L.width * 0.74 : cx,
    cy: cy == null ? L.swimTop + (L.sandTop - L.swimTop) * 0.28 : cy,
    vx: 0, vy: 0, phase: state.rng() * 6, pulse: 0, scale: 1
  };
  clampJelly(state, j);
  return j;
}

function jellyList(state) {
  if (Array.isArray(state.jellies)) return state.jellies;
  return state.jelly ? [state.jelly] : [];
}

/** 建立一缸新的水族箱。 */
export function createAquarium(opts) {
  const o = opts || {};
  const layout = tankLayout(o.width || 256, o.height || 160);
  const rng = createRng(o.seed == null ? 1202 : o.seed);
  const state = {
    t: 0, rng, layout, scene: sceneLayout(layout),
    fish: [], school: null, pellets: [], bubbles: [], sparkles: [], shrimp: [], jelly: null, jellies: [],
    foodType: 'flake',
    emitterTimers: [], eaten: 0, dropped: 0,
    algae: [], hearts: [], activeDecor: ALWAYS_DECOR.slice(), algaeTimer: 0,
    decorFx: freshDecorFx()
  };
  const W = layout.width;
  const midY = (layout.swimTop + layout.swimBottom) / 2;
  state.fish.push(makeFish(state, 'clown', W * 0.3, midY + 6));
  state.fish.push(makeFish(state, 'clown', W * 0.22, midY + 18));
  state.fish.push(makeFish(state, 'tang', W * 0.42, midY - 12));
  state.school = { x: W * 0.62, y: midY + 4, tx: W * 0.55, ty: midY, wander: 0, vx: 0, vy: 0 };
  pickSchoolTarget(state);
  for (let i = 0; i < TETRA_SLOTS.length; i++) {
    const [ox, oy] = TETRA_SLOTS[i];
    state.fish.push(makeFish(state, 'tetra', state.school.x + ox, state.school.y + oy, i));
  }
  state.jelly = {
    cx: W * 0.74, cy: layout.swimTop + (layout.sandTop - layout.swimTop) * 0.28,
    vx: 0, vy: 0, phase: rng() * 6, pulse: 0, scale: 1
  };
  state.jellies = [state.jelly];
  clampJelly(state, state.jelly);
  state.shrimp.push(makeShrimp(state, W * 0.36, 1));
  state.shrimp.push(makeShrimp(state, W * 0.5, 4));
  state.shrimp.push(makeShrimp(state, W * 0.66, 2));
  state.emitterTimers = state.scene.emitters.map((e) => e.every * rng());
  // 開場先放幾顆已在半路的氣泡，畫面一打開就有東西在冒。
  for (let i = 0; i < 10; i++) {
    const e = state.scene.emitters[i % state.scene.emitters.length];
    spawnBubble(state, e.x, layout.surface + 4 + (e.y - layout.surface - 4) * rng());
  }
  for (const kind of RESIDENT_FISH) addUnlockFish(state, kind);
  state.activeDecor = ALWAYS_DECOR.slice();
  state.hermit = createHermit(state, (o.seed == null ? 1202 : o.seed) + 1305);
  // #1300 缸底清道夫蘋果螺
  state.snail = createSnail(state, (o.seed == null ? 1202 : o.seed) + 1300);
  // #1301 遠／近景層（純裝飾，自己的亂數）
  state.depth = createDepth(state, (o.seed == null ? 1202 : o.seed) + 1301);
  return state;
}

/** 解鎖後加入一隻新像素生物（每種最多一隻，畫面才不會擁擠）。 */
export function addUnlockFish(state, kind) {
  if (!FISH_SPECS[kind]) return null;
  if (state.fish.some((f) => f.kind === kind)) return null;
  const L = state.layout;
  const midY = (L.swimTop + L.swimBottom) / 2;
  let cx = L.width * 0.5;
  let cy = midY;
  if (kind === 'puffer') { cx = L.width * 0.58; cy = midY - 8; }
  else if (kind === 'angelfish') { cx = L.width * 0.38; cy = midY - 18; }
  else if (kind === 'turtle') { cx = L.width * 0.52; cy = L.swimBottom - 6; }
  const fish = makeFish(state, kind, cx, cy);
  state.fish.push(fish);
  return fish;
}

function pickSchoolTarget(state) {
  const L = state.layout;
  const s = state.school;
  const r = state.rng;
  const mx = Math.min(30, L.width * 0.25);
  const my = 10;
  s.tx = mx + (L.width - 2 * mx) * r();
  s.ty = L.swimTop + my + Math.max(0, (L.swimBottom - L.swimTop - 2 * my)) * (0.15 + 0.7 * r());
  s.wander = 5 + r() * 6;
}

export function normalizeFoodType(foodType) {
  return FOOD_TYPES.indexOf(foodType) >= 0 ? foodType : 'flake';
}

/**
 * 點擊／觸控：在點擊處灑下飼料，回傳新增的飼料。
 * foodType 省略時用 state.foodType（預設薄片）；海藻沉底錠顆數少、沉得快。
 */
export function dropFood(state, x, y, foodType) {
  const L = state.layout;
  const r = state.rng;
  const food = normalizeFoodType(foodType == null ? state.foodType : foodType);
  const n = food === 'algae' ? 2 + Math.floor(r() * 2) : 3 + Math.floor(r() * 3);
  const cx = clamp(Number(x) || 0, 3, L.width - 4);
  const cy = clamp(Number(y) || 0, L.surface + 2, L.sandTop - 8);
  const made = [];
  for (let i = 0; i < n; i++) {
    const p = {
      x: cx + (r() - 0.5) * 8,
      y: cy + (r() - 0.5) * 4,
      vy: 1 + r() * 2,
      age: 0,
      phase: r() * Math.PI * 2,
      floor: L.sandTop - 1 + Math.floor(r() * 3),
      landed: false,
      landedFor: 0,
      variant: Math.floor(r() * 3),
      food
    };
    p.baseX = clamp(p.x, 2, L.width - 3);
    p.x = p.baseX;
    p.y = clamp(p.y, L.surface + 1, p.floor);
    state.pellets.push(p);
    made.push(p);
  }
  while (state.pellets.length > MAX_PELLETS) state.pellets.shift();
  state.dropped += n;
  return made;
}

export function nearestPellet(state, x, y, radius, fish) {
  let best = null;
  let bestD = radius * radius;
  for (const p of state.pellets) {
    if (fish && !canEat(fish, p)) continue;
    const dx = p.x - x;
    const dy = p.y - y;
    const d = dx * dx + dy * dy;
    if (d <= bestD) { bestD = d; best = p; }
  }
  return best;
}

function removePellet(state, p) {
  const i = state.pellets.indexOf(p);
  if (i >= 0) state.pellets.splice(i, 1);
}

/** 誰吃得到哪種飼料：海藻錠只有海龜（與底棲的蝦蟹）會吃；其他飼料大家都吃。 */
export function canEat(fish, pellet) {
  if (!fish || !pellet) return false;
  // #1305：寄居蟹已經夾定、快落地的那一顆，其他生物就不搶。
  if (pellet.hermitClaim) return false;
  if (pellet.food === 'algae') return fish.kind === 'turtle' || fish.kind === 'shrimp' || fish.kind === 'crab';
  return true;
}

/** 是否處於暫時吃飽、不搶食的滿足狀態。 */
export function isFull(creature) {
  return !!creature && (creature.full || 0) > 0;
}

/** 最愛的飼料：魚類是豐年蝦，海龜／蝦／蟹是海藻錠。 */
export function isFavoriteFood(creature, food) {
  if (!creature || !food) return false;
  const k = creature.kind;
  if (k === 'turtle' || k === 'shrimp' || k === 'crab') return food === 'algae';
  if (k === 'jelly') return false;
  return food === 'shrimp';
}

function contentOrigin(state, creature) {
  if (creature && creature.cx != null) return { x: creature.cx, y: creature.cy - 5 };
  if (!creature) return { x: 0, y: 0 };
  const size = critterSize(creature);
  const ground = state ? shrimpGround(state, creature) : (creature.y || 0);
  return { x: (creature.x || 0) + size.w / 2, y: ground - size.h - 2 };
}

function spawnContentBurst(state, creature, food) {
  const o = contentOrigin(state, creature);
  const fav = isFavoriteFood(creature, food);
  spawnHearts(state, o.x, o.y, fav ? 6 : 3);
  spawnBubble(state, o.x, o.y - 1, fav ? 1 : 0);
  spawnBubble(state, o.x + (fav ? 3 : 1), o.y - 4, 0);
  state.sparkles.push({ x: o.x, y: o.y - 2, age: 0, life: SPARKLE_LIFE + 0.25, kind: 'content' });
  if (fav) {
    state.sparkles.push({ x: o.x - 3, y: o.y - 4, age: 0, life: SPARKLE_LIFE + 0.2, kind: 'content-fav' });
    spawnHearts(state, o.x, o.y - 3, 2);
    spawnGoldBubbles(state, o.x, o.y, 2);
  }
}

/**
 * 記錄一口飼料。短時間內連吃 FULL_MEALS 口就進入暫時吃飽狀態，回傳是否剛吃飽。
 * 已經吃飽的生物不會再累計，也不會延長飽腹。
 */
export function noteMeal(state, creature, food) {
  if (!state || !creature || isFull(creature)) return false;
  const t = state.t || 0;
  const meals = Array.isArray(creature.meals) ? creature.meals.slice() : [];
  meals.push(t);
  creature.meals = meals.filter((ts) => t - ts <= FULL_WINDOW);
  if (creature.meals.length < FULL_MEALS) return false;
  const r = state.rng ? state.rng() : 0.5;
  creature.full = FULL_TIME_MIN + r * (FULL_TIME_MAX - FULL_TIME_MIN);
  creature.fullBubble = 1.1 + r * 1.4;
  creature.meals = [];
  spawnContentBurst(state, creature, food);
  return true;
}

function stepFullness(state, creature, dt) {
  if (!creature) return;
  if (!isFull(creature)) {
    creature.full = 0;
    return;
  }
  creature.full = Math.max(0, creature.full - dt);
  if (creature.full <= 0) {
    creature.full = 0;
    creature.fullBubble = 0;
    return;
  }
  creature.fullBubble = (creature.fullBubble || 0) - dt;
  if (creature.fullBubble <= 0) {
    const o = contentOrigin(state, creature);
    spawnBubble(state, o.x, o.y, 0);
    const r = state.rng ? state.rng() : 0.5;
    creature.fullBubble = FULL_BUBBLE_MIN + r * FULL_BUBBLE_SPAN;
  }
}

/** 測試與除錯用：讓指定生物立刻吃下一口（不經過游近）。已吃飽則不吃。 */
export function feedCreature(state, creature, foodType) {
  if (!state || !creature) return null;
  const o = contentOrigin(state, creature);
  const p = {
    x: o.x, y: o.y + 4, food: normalizeFoodType(foodType),
    landed: true, landedFor: 0, age: 0, baseX: o.x, vy: 0, floor: o.y + 4, phase: 0
  };
  eatPellet(state, p, creature);
  return creature;
}

function eatPellet(state, p, fish) {
  if (fish && isFull(fish)) return;
  removePellet(state, p);
  state.eaten += 1;
  state.sparkles.push({ x: p.x, y: p.y, age: 0, life: SPARKLE_LIFE });
  spawnBubble(state, p.x, p.y - 2, 0);
  if (!fish) return;
  if (p.food === 'shrimp') {
    // 豐年蝦是魚類最愛：每口都冒愛心、多一圈閃光
    fish.bites = (fish.bites || 0) + 1;
    fish.favorite = (fish.favorite || 0) + 1;
    spawnHearts(state, p.x, p.y - 2, 1);
    state.sparkles.push({ x: p.x + 2, y: p.y - 3, age: 0, life: SPARKLE_LIFE });
  }
  fish.bites = (fish.bites || 0) + 1;
  if (fish.bites >= FULL_BITES) {
    fish.bites = 0;
    fish.happy = Math.max(fish.happy || 0, HAPPY_TIME);
    spawnHearts(state, p.x, p.y - 2, 3);
    spawnBubble(state, p.x + 1, p.y - 4, 1);
  }
  noteMeal(state, fish, p.food);
}

function stepPellets(state, dt) {
  for (let i = state.pellets.length - 1; i >= 0; i--) {
    const p = state.pellets[i];
    p.age += dt;
    if (!p.landed) {
      const sink = p.food === 'algae' ? PELLET_SINK_SPEED * 1.8 : p.food === 'shrimp' ? PELLET_SINK_SPEED * 0.8 : PELLET_SINK_SPEED;
      p.vy += (sink - p.vy) * Math.min(1, dt * 1.5);
      p.y += p.vy * dt;
      p.x = p.baseX + Math.sin(p.phase + p.age * 2.6) * 1.2;
      if (p.y >= p.floor) {
        p.y = p.floor;
        p.landed = true;
      }
    } else {
      p.landedFor += dt;
      if (p.landedFor > PELLET_LAND_LIFE) state.pellets.splice(i, 1);
    }
  }
}

function stepSchool(state, dt) {
  const s = state.school;
  s.wander -= dt;
  const dx = s.tx - s.x;
  const dy = s.ty - s.y;
  const dist = Math.hypot(dx, dy);
  if (dist < 4 || s.wander <= 0) pickSchoolTarget(state);
  const speed = FISH_SPECS.tetra.cruise * 0.8;
  const dvx = dist > 0 ? (dx / dist) * speed : 0;
  const dvy = dist > 0 ? (dy / dist) * speed * 0.6 : 0;
  const k = Math.min(1, dt * 1.2);
  s.vx += (dvx - s.vx) * k;
  s.vy += (dvy - s.vy) * k;
  s.x += s.vx * dt;
  s.y += s.vy * dt;
  const L = state.layout;
  s.x = clamp(s.x, 12, L.width - 12);
  s.y = clamp(s.y, L.swimTop + 8, Math.max(L.swimTop + 8, L.swimBottom - 8));
}

function stepFish(state, f, dt) {
  const spec = FISH_SPECS[f.kind];
  f.cooldown = Math.max(0, f.cooldown - dt);
  f.puff = Math.max(0, (f.puff || 0) - dt);
  f.boost = Math.max(0, (f.boost || 0) - dt);
  f.curious = Math.max(0, (f.curious || 0) - dt);
  stepFullness(state, f, dt);
  const full = isFull(f);
  let target = !full && f.cooldown <= 0 ? nearestPellet(state, mouthX(f), f.cy, spec.detect, f) : null;
  let tx;
  let ty;
  let speed;
  let chasingFood = !!target;
  if (target) {
    f.chasing = true;
    const off = target.x >= f.cx ? -(spec.w / 2 - 1) : (spec.w / 2 - 1);
    tx = target.x + off;
    ty = target.y;
    speed = spec.dash;
  } else {
    f.chasing = false;
    if (f.kind === 'tetra' && state.school && f.slot >= 0) {
      const [ox, oy] = TETRA_SLOTS[f.slot % TETRA_SLOTS.length];
      tx = state.school.x + ox;
      ty = state.school.y + oy;
      const d = Math.hypot(tx - f.cx, ty - f.cy);
      speed = spec.cruise * (d > 12 ? 1.7 : 0.9);
    } else {
      f.wander -= dt;
      if (f.wander <= 0 || Math.hypot(f.tx - f.cx, f.ty - f.cy) < 4) pickWanderTarget(state, f);
      tx = f.tx;
      ty = f.ty;
      speed = spec.cruise;
    }
    if (f.curious > 0) {
      const bubble = nearestBubble(state, f.cx, f.cy, BUBBLE_CHASE_RADIUS, true)
        || nearestBubble(state, f.tx, f.ty, BUBBLE_CHASE_RADIUS, true);
      if (bubble || (f.tx != null && f.ty != null)) {
        f.chasing = true;
        tx = bubble ? bubble.x : f.tx;
        ty = bubble ? bubble.y : f.ty;
        speed = spec.cruise * 1.55;
      }
    }
  }
  if (f.happy > 0) f.happy = Math.max(0, f.happy - dt);
  if (full) {
    // 吃飽後改為悠哉慢游，並微微上下搖擺；先前「開心加速」先讓路。
    speed = spec.cruise * FULL_SPEED_MUL;
    ty += Math.sin(state.t * 1.4 + (f.anim || 0)) * FULL_BOB;
  } else if (f.happy > 0 && !chasingFood) {
    speed *= 1.35;
  }
  if (f.boost > 0) speed *= 1.85;
  // #1440 長老魚游得慢、幼魚稍快（由共養狀態的階段設定 speedMul）
  if (f.speedMul > 0) speed *= f.speedMul;
  const dx = tx - f.cx;
  const dy = ty - f.cy;
  const dist = Math.hypot(dx, dy);
  let dvx = 0;
  let dvy = 0;
  if (dist > 0.001) {
    const arrive = f.chasing ? 1 : Math.min(1, dist / 8);
    dvx = (dx / dist) * speed * arrive;
    dvy = (dy / dist) * speed * arrive * (f.chasing ? 1 : 0.55);
  }
  const k = Math.min(1, spec.steer * dt * (f.chasing ? 1.8 : 1));
  f.vx += (dvx - f.vx) * k;
  f.vy += (dvy - f.vy) * k;
  f.cx += f.vx * dt;
  f.cy += f.vy * dt;
  if (clampFish(state, f, f.chasing) && !f.chasing && f.kind !== 'tetra') f.wander = 0;
  if (f.kind === 'tetra' && state.school && f.slot >= 0 && !f.chasing && Math.abs(state.school.vx) > 1.4) {
    // #1338 小魚群一起轉彎：跟著魚群的前進方向一起翻面，不各翻各的
    f.dir = state.school.vx > 0 ? 1 : -1;
  } else if (f.vx > 0.8) f.dir = 1;
  else if (f.vx < -0.8) f.dir = -1;
  const flap = f.boost > 0 ? 4.4 : (f.chasing ? 3.2 : 1.4 + Math.min(1.5, Math.abs(f.vx) / spec.cruise));
  f.anim += dt * flap;
  if (target) {
    const mx = mouthX(f);
    if (Math.abs(target.x - mx) <= EAT_RADIUS && Math.abs(target.y - f.cy) <= spec.h / 2 + 1) {
      eatPellet(state, target, f);
      f.cooldown = EAT_COOLDOWN;
      f.chasing = false;
      f.wander = 0;
    }
  }
}

function stepShrimp(state, s, dt) {
  const L = state.layout;
  stepFullness(state, s, dt);
  const full = isFull(s);
  const pace = (full ? s.speed * FULL_SPEED_MUL : s.speed) * (s.speedMul > 0 ? s.speedMul : 1);
  s.anim += dt * (s.mode === 'walk' ? (full ? 3.6 : 6) : 1);
  s.timer -= dt;
  if (s.mode === 'walk') {
    s.x += s.dir * pace * dt;
    if (s.timer <= 0) {
      const r = state.rng();
      if (r < 0.25) {
        s.mode = 'hop';
        s.hopVy = -14;
        s.timer = 2;
      } else {
        s.mode = 'pause';
        s.timer = 0.8 + state.rng() * 2.4;
      }
    }
  } else if (s.mode === 'pause') {
    if (s.timer <= 0) {
      s.mode = 'walk';
      if (state.rng() < 0.4) s.dir = -s.dir;
      s.timer = 1.5 + state.rng() * 3.5;
    }
  } else {
    s.x += s.dir * pace * 1.6 * dt;
    s.hopVy += 40 * dt;
    s.hop += s.hopVy * dt;
    if (s.hop >= 0) {
      s.hop = 0;
      s.hopVy = 0;
      s.mode = 'walk';
      s.timer = 1 + state.rng() * 2;
    }
  }
  const size = critterSize(s);
  const minX = 4;
  const maxX = L.width - 4 - size.w;
  if (s.x < minX) { s.x = minX; s.dir = 1; }
  if (s.x > maxX) { s.x = maxX; s.dir = -1; }
  const ground = shrimpGround(state, s);
  const mx = s.dir > 0 ? s.x + size.w - 1 : s.x;
  if (!full) {
    for (const p of state.pellets) {
      if (p.landed && !p.hermitClaim && Math.abs(p.x - mx) <= 3 && Math.abs(p.y - (ground - 2)) <= 4 && s.hop === 0) {
        eatPellet(state, p, s);
        s.mode = 'pause';
        s.timer = 0.6;
        break;
      }
    }
  }
}

function clampJelly(state, jelly) {
  const L = state.layout;
  const j = jelly || state.jelly;
  if (!j) return { minY: 0, maxY: 0 };
  const minY = L.swimTop + 4;
  const maxY = Math.max(minY, L.sandTop - JELLY_SIZE.h - 6);
  const minX = JELLY_SIZE.w / 2 + 2;
  const maxX = L.width - JELLY_SIZE.w / 2 - 2;
  if (j.cy < minY) { j.cy = minY; j.vy = Math.max(0, j.vy); }
  if (j.cy > maxY) { j.cy = maxY; j.vy = Math.min(0, j.vy); }
  j.cx = clamp(j.cx, minX, maxX);
  return { minY, maxY };
}

function stepJelly(state, dt) {
  for (const j of jellyList(state)) {
    const p = state.t * 1.1 + j.phase;
    const c = Math.max(0, Math.sin(p));
    j.pulse = c * c;
    const { maxY } = clampJelly(state, j);
    const nearBottom = j.cy > maxY - 6;
    j.vy = -j.pulse * (nearBottom ? 14 : 9) + 2.2;
    j.vx = 2.2 * Math.sin(state.t * 0.07 + j.phase);
    j.cx += j.vx * dt;
    j.cy += j.vy * dt;
    clampJelly(state, j);
  }
}

/** #1235 壽命到了：化成一串金色氣泡往水面飄走。 */
export function spawnGoldBubbles(state, x, y, count) {
  const n = count == null ? 7 : count;
  const made = [];
  for (let i = 0; i < n; i++) {
    const b = spawnBubble(state, x + (state.rng() - 0.5) * 6, y + (state.rng() - 0.5) * 4, i % 3 === 0 ? 2 : 1);
    b.gold = true;
    b.vy = 5 + state.rng() * 4;
    made.push(b);
  }
  return made;
}

export function spawnBubble(state, x, y, size) {
  const r = state.rng;
  const b = {
    x, baseX: x, y,
    vy: 7 + r() * 6,
    size: size == null ? Math.floor(r() * 2.4) : size,
    phase: r() * Math.PI * 2,
    wobble: 0.5 + r() * 0.9
  };
  state.bubbles.push(b);
  while (state.bubbles.length > MAX_BUBBLES) state.bubbles.shift();
  return b;
}

function stepBubbles(state, dt) {
  const L = state.layout;
  const em = state.scene.emitters;
  for (let i = 0; i < em.length; i++) {
    state.emitterTimers[i] -= dt;
    if (state.emitterTimers[i] <= 0) {
      spawnBubble(state, em[i].x + Math.round((state.rng() - 0.5) * 2), em[i].y);
      state.emitterTimers[i] = em[i].every * (0.5 + state.rng());
    }
  }
  for (let i = state.bubbles.length - 1; i >= 0; i--) {
    const b = state.bubbles[i];
    b.vy = Math.min(18, b.vy + dt * 1.5);
    b.y -= b.vy * dt;
    b.x = clamp(b.baseX + Math.sin(b.phase + state.t * 3) * b.wobble, 1, L.width - 2);
    if (b.y < L.surface + 1) state.bubbles.splice(i, 1);
  }
}

function stepSparkles(state, dt) {
  for (let i = state.sparkles.length - 1; i >= 0; i--) {
    const s = state.sparkles[i];
    s.age += dt;
    if (s.age >= s.life) state.sparkles.splice(i, 1);
  }
}

/** 推進一步模擬；dt 單位秒，過大的 dt（分頁切回來）會被截到 MAX_DT。 */
export function stepAquarium(state, rawDt) {
  const dt = clamp(Number(rawDt) || 0, 0, MAX_DT);
  if (dt <= 0) return state;
  state.t += dt;
  stepPellets(state, dt);
  stepSchool(state, dt);
  for (const f of state.fish) stepFish(state, f, dt);
  // #1301 潛水艇（#1293 設定 state.submarine）開近時魚閃開、輕碰冒泡，寄居蟹縮回罐子
  if (state.submarine) stepSubmarineInteractions(state, dt, fishHalfSize, spawnBubble);
  for (const s of state.shrimp) stepShrimp(state, s, dt);
  stepHermit(state, dt);
  stepSnail(state, dt);
  stepJelly(state, dt);
  stepBubbles(state, dt);
  stepSparkles(state, dt);
  stepAlgaeGrowth(state, dt);
  stepFx(state, dt);
  stepDepth(state, dt);
  return state;
}

/** 視窗尺寸改變：等比例搬動所有生物，再夾回新的邊界。 */
export function resizeAquarium(state, width, height) {
  const old = state.layout;
  const next = tankLayout(width, height);
  if (next.width === old.width && next.height === old.height) return state;
  const sx = next.width / old.width;
  const mapY = (y) => {
    if (y >= old.sandTop) return next.sandTop + (y - old.sandTop);
    const u = (y - old.surface) / Math.max(1, old.sandTop - old.surface);
    return next.surface + u * (next.sandTop - next.surface);
  };
  state.layout = next;
  state.scene = sceneLayout(next);
  for (const f of state.fish) {
    f.cx *= sx; f.cy = mapY(f.cy); f.tx *= sx; f.ty = mapY(f.ty);
    clampFish(state, f, false);
  }
  const s = state.school;
  s.x *= sx; s.y = mapY(s.y); pickSchoolTarget(state);
  for (const j of jellyList(state)) { j.cx *= sx; j.cy = mapY(j.cy); clampJelly(state, j); }
  for (const sh of state.shrimp) sh.x = clamp(sh.x * sx, 4, next.width - 4 - critterSize(sh).w);
  for (const p of state.pellets) {
    p.baseX = clamp(p.baseX * sx, 2, next.width - 3);
    p.x = p.baseX;
    p.floor = next.sandTop - 1 + (p.floor - (old.sandTop - 1));
    p.y = p.landed ? p.floor : clamp(mapY(p.y), next.surface + 1, p.floor);
  }
  for (const b of state.bubbles) { b.baseX *= sx; b.x *= sx; b.y = mapY(b.y); }
  for (const sp of state.sparkles) { sp.x *= sx; sp.y = mapY(sp.y); }
  for (const list of [state.algae, state.hearts]) {
    if (!list) continue;
    for (const t of list) {
      t.x *= sx;
      t.y = mapY(t.y);
    }
  }
  state.emitterTimers = state.scene.emitters.map((e, i) => (state.emitterTimers[i] != null ? state.emitterTimers[i] : e.every));
  resizeHermit(state, sx);
  resizeSnail(state, sx);
  resizeDepth(state);
  return state;
}

/** 純資料快照（不含 rng），給測試比對決定性。 */
export function snapshotAquarium(state) {
  const round = (v) => Math.round(v * 1000) / 1000;
  return {
    t: round(state.t),
    fish: state.fish.map((f) => [f.kind, round(f.cx), round(f.cy), f.dir]),
    pellets: state.pellets.map((p) => [round(p.x), round(p.y), p.landed]),
    bubbles: state.bubbles.map((b) => [round(b.x), round(b.y), b.size]),
    shrimp: state.shrimp.map((s) => [round(s.x), round(s.hop), s.mode]),
    jelly: state.jelly ? [round(state.jelly.cx), round(state.jelly.cy)] : null,
    eaten: state.eaten,
    fishKinds: state.fish.map((f) => f.kind),
    scales: state.fish.map((f) => round(fishScale(f))),
    decor: (state.activeDecor || []).slice(),
    algae: (state.algae || []).map((a) => [a.id, round(a.x), round(a.y)]),
    hearts: (state.hearts || []).length,
    hermit: state.hermit ? [state.hermit.mode, round(state.hermit.x)] : null,
    snail: state.snail ? [state.snail.mode, state.snail.surface, round(state.snail.x), round(state.snail.y)] : null
  };
}

function freshDecorFx() {
  return { chestOpen: 0, chestCooldown: 0, coralPulse: 0, night: false, pearls: [] };
}

function ensureFx(state) {
  if (!state.decorFx) state.decorFx = freshDecorFx();
  if (!state.algae) state.algae = [];
  if (!state.hearts) state.hearts = [];
  if (!state.activeDecor || !state.activeDecor.length) state.activeDecor = ALWAYS_DECOR.slice();
}

export function nearestBubble(state, x, y, radius, onlyAttract) {
  let best = null;
  let bestD = radius * radius;
  for (const b of state.bubbles || []) {
    if (onlyAttract && !b.attract) continue;
    const dx = b.x - x;
    const dy = b.y - y;
    const d = dx * dx + dy * dy;
    if (d <= bestD) { bestD = d; best = b; }
  }
  return best;
}

export function spawnHearts(state, x, y, count) {
  ensureFx(state);
  const n = count == null ? 4 : count;
  const r = state.rng || Math.random;
  for (let i = 0; i < n; i++) {
    state.hearts.push({
      x: x + (r() - 0.5) * 10,
      y: y + (r() - 0.5) * 6,
      vx: (r() - 0.5) * 6,
      vy: -8 - r() * 8,
      age: 0,
      life: HEART_LIFE + r() * 0.25
    });
  }
}

export function cheerNearbyFish(state, x, y) {
  for (const f of state.fish) {
    if (Math.hypot(f.cx - x, f.cy - y) < 70) f.happy = Math.max(f.happy || 0, HAPPY_TIME);
  }
}

export function hitFish(state, x, y) {
  let best = null;
  let bestD = Infinity;
  for (const f of state.fish || []) {
    const spec = FISH_SPECS[f.kind];
    if (!spec) continue;
    const sc = fishScale(f);
    const hw = spec.w * sc / 2 + 1.5;
    const hh = spec.h * sc / 2 + 1.5;
    const dx = f.cx - x;
    const dy = f.cy - y;
    if (Math.abs(dx) <= hw && Math.abs(dy) <= hh) {
      const d = dx * dx + dy * dy;
      if (d < bestD) { bestD = d; best = f; }
    }
  }
  return best;
}

export function pokeFish(state, fish) {
  if (!fish) return false;
  fish.happy = Math.max(fish.happy || 0, HAPPY_TIME * 0.7);
  if (fish.kind === 'puffer') {
    fish.puff = PUFF_TIME;
  } else if (fish.kind === 'turtle') {
    fish.boost = TURTLE_BOOST_TIME;
    fish.anim += 1.2;
    spawnHearts(state, fish.cx, fish.cy - 4, 2);
  } else {
    const spec = FISH_SPECS[fish.kind];
    fish.dir = -fish.dir;
    fish.vx = fish.dir * (spec ? spec.dash : 20);
    fish.vy = ((state.rng ? state.rng() : Math.random()) - 0.5) * 10;
    fish.wander = 0.35;
    pickWanderTarget(state, fish);
    spawnBubble(state, fish.cx, fish.cy - 3, 1);
    if ((state.rng ? state.rng() : Math.random()) < 0.55) spawnHearts(state, fish.cx, fish.cy - 2, 1);
  }
  return true;
}

export function blowBubbles(state, x, y, count) {
  const L = state.layout;
  const r = state.rng || Math.random;
  const cx = clamp(Number(x) || 0, 2, L.width - 3);
  const cy = clamp(Number(y) || 0, L.surface + 2, L.sandTop - 2);
  const n = count == null ? 1 + Math.floor(r() * 2) : count;
  const made = [];
  for (let i = 0; i < n; i++) {
    const b = spawnBubble(state, cx + (r() - 0.5) * 3, cy + (r() - 0.5) * 2);
    b.attract = true;
    made.push(b);
  }
  attractFishTo(state, cx, cy);
  return made;
}

export function attractFishTo(state, x, y) {
  for (const f of state.fish) {
    if (Math.hypot(f.cx - x, f.cy - y) < BUBBLE_CHASE_RADIUS) {
      f.curious = Math.max(f.curious || 0, 1.8);
      f.tx = x;
      f.ty = y;
    }
  }
}

function hitToken(list, x, y, radius) {
  let best = null;
  let bestD = radius * radius;
  for (const t of list || []) {
    const dx = t.x - x;
    const dy = t.y - y;
    const d = dx * dx + dy * dy;
    if (d <= bestD) { bestD = d; best = t; }
  }
  return best;
}

export function hitAlgae(state, x, y) {
  ensureFx(state);
  return hitToken(state.algae, x, y, ALGAE_HIT_RADIUS);
}

export function spawnAlgae(state) {
  ensureFx(state);
  if (state.algae.length >= MAX_ALGAE) return null;
  const L = state.layout;
  const r = state.rng || Math.random;
  const edge = Math.floor(r() * 4);
  let x;
  let y;
  if (edge === 0) {
    x = 3 + r() * 8;
    y = L.swimTop + r() * Math.max(8, L.swimBottom - L.swimTop);
  } else if (edge === 1) {
    x = L.width - 11 + r() * 8;
    y = L.swimTop + r() * Math.max(8, L.swimBottom - L.swimTop);
  } else if (edge === 2) {
    x = L.width * 0.12 + r() * L.width * 0.76;
    y = L.surface + 4 + r() * 10;
  } else {
    x = L.width * 0.12 + r() * L.width * 0.76;
    y = L.sandTop - 6 - r() * 10;
  }
  const patch = {
    id: 'a-' + Math.floor((state.t || 0) * 1000) + '-' + Math.floor(r() * 1e6),
    kind: 'algae',
    x: clamp(x, 2, L.width - 3),
    y: clamp(y, L.surface + 2, L.height - 3),
    age: 0
  };
  state.algae.push(patch);
  return patch;
}

export function scrubAlgae(state, patch) {
  if (!patch) return false;
  ensureFx(state);
  const i = state.algae.indexOf(patch);
  if (i < 0) return false;
  state.algae.splice(i, 1);
  for (let k = 0; k < 6; k++) spawnBubble(state, patch.x + (k - 2.5), patch.y - 1, k % 3);
  spawnHearts(state, patch.x, patch.y, 6);
  cheerNearbyFish(state, patch.x, patch.y);
  return true;
}

function stepAlgaeGrowth(state, dt) {
  ensureFx(state);
  state.algaeTimer = (state.algaeTimer || 0) + dt;
  while (state.algae.length < MAX_ALGAE && state.algaeTimer >= ALGAE_INTERVAL) {
    state.algaeTimer -= ALGAE_INTERVAL;
    spawnAlgae(state);
  }
  for (const a of state.algae) a.age = (a.age || 0) + dt;
}

export { scareHermit, hitHermit };

/** #1306 擺飾位置（底部中心 x、底線 y 與尺寸）。 */
export function decorSlots(layout) {
  const W = layout.width;
  const S = layout.sandTop;
  const slot = (id, fx) => ({ id, x: Math.round(W * fx), y: S - 1, w: DECOR_SIZE[id].w, h: DECOR_SIZE[id].h });
  return {
    treasure_chest: slot('treasure_chest', 0.46),
    glowing_coral: slot('glowing_coral', 0.68),
    shell_lamp: slot('shell_lamp', 0.33)
  };
}

/** 點到哪個擺飾（只算目前擺出來的）；沒有回 null。 */
export function hitDecor(state, x, y) {
  ensureFx(state);
  const slots = decorSlots(state.layout);
  const active = state.activeDecor && state.activeDecor.length ? state.activeDecor : ALWAYS_DECOR;
  let best = null;
  let bestD = Infinity;
  for (const id of ALWAYS_DECOR) {
    if (active.indexOf(id) < 0) continue;
    const s = slots[id];
    const pad = DECOR_HIT_PAD;
    if (Math.abs(x - s.x) > s.w / 2 + pad) continue;
    if (y < s.y - s.h - pad || y > s.y + pad + 1) continue;
    const d = Math.abs(x - s.x) + Math.abs(y - (s.y - s.h / 2));
    if (d < bestD) { bestD = d; best = id; }
  }
  return best;
}

/**
 * 點擊擺飾（只影響自己的畫面，不同步）：
 * 寶箱打開冒金泡泡、偶爾一顆珍珠（有冷卻）；貝殼燈切換夜燈；珊瑚發光脈動。
 * 回傳 { id, effect }，effect 為 'open' | 'cooldown' | 'night' | 'day' | 'pulse'。
 */
export function clickDecor(state, id) {
  ensureFx(state);
  const fx = state.decorFx;
  const slot = decorSlots(state.layout)[id];
  if (!slot) return null;
  if (id === 'treasure_chest') {
    if (fx.chestCooldown > 0) return { id, effect: 'cooldown' };
    fx.chestOpen = CHEST_OPEN_TIME;
    fx.chestCooldown = CHEST_COOLDOWN;
    spawnGoldBubbles(state, slot.x, slot.y - slot.h + 2, 6);
    if (state.rng() < PEARL_CHANCE) {
      fx.pearls.push({ x: slot.x, y: slot.y - slot.h + 1, age: 0, life: PEARL_LIFE });
    }
    return { id, effect: 'open' };
  }
  if (id === 'shell_lamp') {
    fx.night = !fx.night;
    return { id, effect: fx.night ? 'night' : 'day' };
  }
  if (id === 'glowing_coral') {
    fx.coralPulse = CORAL_PULSE_TIME;
    return { id, effect: 'pulse' };
  }
  return null;
}

function stepDecorFx(state, dt) {
  const fx = state.decorFx;
  fx.chestOpen = Math.max(0, fx.chestOpen - dt);
  fx.chestCooldown = Math.max(0, fx.chestCooldown - dt);
  fx.coralPulse = Math.max(0, fx.coralPulse - dt);
  for (let i = fx.pearls.length - 1; i >= 0; i--) {
    const p = fx.pearls[i];
    p.age += dt;
    p.y -= dt * 6;
    if (p.age >= p.life) fx.pearls.splice(i, 1);
  }
}

export function stepFx(state, dt) {
  ensureFx(state);
  stepDecorFx(state, dt);
  for (let i = state.hearts.length - 1; i >= 0; i--) {
    const h = state.hearts[i];
    h.age += dt;
    h.x += h.vx * dt;
    h.y += h.vy * dt;
    h.vy += 4 * dt;
    if (h.age >= h.life) state.hearts.splice(i, 1);
  }
}

/** 觸控手勢：短點餵食／逗魚／刷青苔，長按或拖曳則吐泡泡（不灑飼料）。 */
export function createTouchController(state) {
  const session = { mode: 'idle', x: 0, y: 0, startX: 0, startY: 0, startT: 0 };
  function begin(x, y, now) {
    session.mode = 'pending';
    session.x = session.startX = x;
    session.y = session.startY = y;
    session.startT = now || 0;
    return session;
  }
  function maybeStartBubbles(now) {
    if (session.mode !== 'pending') return false;
    const held = (now || 0) - session.startT >= POINTER_HOLD_MS;
    const dragged = Math.hypot(session.x - session.startX, session.y - session.startY) >= POINTER_DRAG;
    if (!held && !dragged) return false;
    session.mode = 'bubbles';
    blowBubbles(state, session.x, session.y);
    return true;
  }
  function move(x, y, now) {
    if (session.mode === 'idle') return session;
    session.x = x;
    session.y = y;
    maybeStartBubbles(now);
    if (session.mode === 'bubbles') blowBubbles(state, x, y);
    return session;
  }
  function tick(now) {
    if (session.mode === 'pending') maybeStartBubbles(now);
    else if (session.mode === 'bubbles') blowBubbles(state, session.x, session.y);
    return session;
  }
  function end(x, y, now) {
    if (x != null) session.x = x;
    if (y != null) session.y = y;
    maybeStartBubbles(now);
    const mode = session.mode;
    const px = session.x;
    const py = session.y;
    session.mode = 'idle';
    if (mode === 'bubbles') return { action: 'bubbles', x: px, y: py };
    if (mode !== 'pending') return { action: 'idle', x: px, y: py };
    const algae = hitAlgae(state, px, py);
    if (algae) {
      scrubAlgae(state, algae);
      return { action: 'scrub', x: px, y: py, target: algae };
    }
    const fish = hitFish(state, px, py);
    if (fish) {
      pokeFish(state, fish);
      return { action: 'poke', x: px, y: py, target: fish };
    }
    const decor = hitDecor(state, px, py);
    if (decor) {
      // 點擺飾只觸發本機效果，不灑飼料、不同步
      const fx = clickDecor(state, decor);
      return { action: 'decor', x: px, y: py, id: decor, effect: fx ? fx.effect : null };
    }
    if (hitHermit(state, px, py)) {
      // 點到寄居蟹只會把牠嚇回罐子（本機效果，不灑飼料、不同步）
      scareHermit(state);
      return { action: 'hermit', x: px, y: py };
    }
    dropFood(state, px, py);
    return { action: 'feed', x: px, y: py };
  }
  function cancel() {
    session.mode = 'idle';
    return session;
  }
  return { begin, move, tick, end, cancel, session };
}
