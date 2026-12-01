/**
 * 首頁復古像素風水族箱的純邏輯（#1202）：不碰 DOM，座標單位都是「虛擬像素」。
 * 魚群巡游、點擊灑飼料、魚轉向搶食、氣泡上升、水母漂浮、小蝦在沙地散步。
 * 同一個 seed 與同一串 dt 會得到完全相同的結果，方便單元測試。
 */

export const FISH_SPECS = Object.freeze({
  clown: Object.freeze({ w: 16, h: 9, cruise: 9, dash: 24, detect: 85, steer: 2.2 }),
  tang: Object.freeze({ w: 16, h: 13, cruise: 7, dash: 20, detect: 90, steer: 1.8 }),
  tetra: Object.freeze({ w: 9, h: 4, cruise: 11, dash: 26, detect: 60, steer: 3.2 }),
  puffer: Object.freeze({ w: 14, h: 12, cruise: 5.5, dash: 14, detect: 70, steer: 1.6 }),
  angelfish: Object.freeze({ w: 12, h: 16, cruise: 6.5, dash: 16, detect: 80, steer: 1.7 }),
  turtle: Object.freeze({ w: 18, h: 11, cruise: 4.2, dash: 10, detect: 55, steer: 1.3 })
});

export const SHRIMP_SIZE = Object.freeze({ w: 8, h: 5 });
export const JELLY_SIZE = Object.freeze({ w: 15, h: 30 });
export const MAX_PELLETS = 60;
export const MAX_BUBBLES = 90;
export const PELLET_SINK_SPEED = 5.5;
export const PELLET_LAND_LIFE = 14;
export const EAT_RADIUS = 3.5;
export const EAT_COOLDOWN = 0.35;
export const SPARKLE_LIFE = 0.55;
export const MAX_DT = 0.1;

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
  const s = fish && fish.scale;
  return s > 0 ? s : 1;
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

function makeShrimp(state, x, lane) {
  const r = state.rng;
  return {
    x, lane, dir: r() < 0.5 ? -1 : 1, speed: 2.5 + r() * 2.5,
    mode: 'walk', timer: 1 + r() * 3, hop: 0, hopVy: 0, anim: r() * 10
  };
}

export function shrimpGround(state, shrimp) {
  return state.layout.sandTop + 3 + shrimp.lane;
}

/** 建立一缸新的水族箱。 */
export function createAquarium(opts) {
  const o = opts || {};
  const layout = tankLayout(o.width || 256, o.height || 160);
  const rng = createRng(o.seed == null ? 1202 : o.seed);
  const state = {
    t: 0, rng, layout, scene: sceneLayout(layout),
    fish: [], school: null, pellets: [], bubbles: [], sparkles: [], shrimp: [], jelly: null,
    emitterTimers: [], eaten: 0, dropped: 0,
    pearlsOnSand: [], algae: [], hearts: [], floats: [], activeDecor: [], raising: null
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
    vx: 0, vy: 0, phase: rng() * 6, pulse: 0
  };
  clampJelly(state);
  state.shrimp.push(makeShrimp(state, W * 0.36, 1));
  state.shrimp.push(makeShrimp(state, W * 0.5, 4));
  state.shrimp.push(makeShrimp(state, W * 0.66, 2));
  state.emitterTimers = state.scene.emitters.map((e) => e.every * rng());
  // 開場先放幾顆已在半路的氣泡，畫面一打開就有東西在冒。
  for (let i = 0; i < 10; i++) {
    const e = state.scene.emitters[i % state.scene.emitters.length];
    spawnBubble(state, e.x, layout.surface + 4 + (e.y - layout.surface - 4) * rng());
  }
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

/** 點擊／觸控：在點擊處灑下 3–5 顆飼料，回傳新增的飼料。 */
export function dropFood(state, x, y) {
  const L = state.layout;
  const r = state.rng;
  const n = 3 + Math.floor(r() * 3);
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
      variant: Math.floor(r() * 3)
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

export function nearestPellet(state, x, y, radius) {
  let best = null;
  let bestD = radius * radius;
  for (const p of state.pellets) {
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

function eatPellet(state, p) {
  removePellet(state, p);
  state.eaten += 1;
  state.sparkles.push({ x: p.x, y: p.y, age: 0, life: SPARKLE_LIFE });
  spawnBubble(state, p.x, p.y - 2, 0);
}

function stepPellets(state, dt) {
  for (let i = state.pellets.length - 1; i >= 0; i--) {
    const p = state.pellets[i];
    p.age += dt;
    if (!p.landed) {
      p.vy += (PELLET_SINK_SPEED - p.vy) * Math.min(1, dt * 1.5);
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
  let target = f.cooldown <= 0 ? nearestPellet(state, mouthX(f), f.cy, spec.detect) : null;
  let tx;
  let ty;
  let speed;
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
  }
  if (f.happy > 0) {
    f.happy = Math.max(0, f.happy - dt);
    if (!target) speed *= 1.35;
  }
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
  if (f.vx > 0.8) f.dir = 1;
  else if (f.vx < -0.8) f.dir = -1;
  f.anim += dt * (f.chasing ? 3.2 : 1.4 + Math.min(1.5, Math.abs(f.vx) / spec.cruise));
  if (target) {
    const mx = mouthX(f);
    if (Math.abs(target.x - mx) <= EAT_RADIUS && Math.abs(target.y - f.cy) <= spec.h / 2 + 1) {
      eatPellet(state, target);
      f.cooldown = EAT_COOLDOWN;
      f.chasing = false;
      f.wander = 0;
    }
  }
}

function stepShrimp(state, s, dt) {
  const L = state.layout;
  s.anim += dt * (s.mode === 'walk' ? 6 : 1);
  s.timer -= dt;
  if (s.mode === 'walk') {
    s.x += s.dir * s.speed * dt;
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
    s.x += s.dir * s.speed * 1.6 * dt;
    s.hopVy += 40 * dt;
    s.hop += s.hopVy * dt;
    if (s.hop >= 0) {
      s.hop = 0;
      s.hopVy = 0;
      s.mode = 'walk';
      s.timer = 1 + state.rng() * 2;
    }
  }
  const minX = 4;
  const maxX = L.width - 4 - SHRIMP_SIZE.w;
  if (s.x < minX) { s.x = minX; s.dir = 1; }
  if (s.x > maxX) { s.x = maxX; s.dir = -1; }
  const ground = shrimpGround(state, s);
  const mx = s.dir > 0 ? s.x + SHRIMP_SIZE.w - 1 : s.x;
  for (const p of state.pellets) {
    if (p.landed && Math.abs(p.x - mx) <= 3 && Math.abs(p.y - (ground - 2)) <= 4 && s.hop === 0) {
      eatPellet(state, p);
      s.mode = 'pause';
      s.timer = 0.6;
      break;
    }
  }
}

function clampJelly(state) {
  const L = state.layout;
  const j = state.jelly;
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
  const j = state.jelly;
  const p = state.t * 1.1 + j.phase;
  const c = Math.max(0, Math.sin(p));
  j.pulse = c * c;
  const { maxY } = clampJelly(state);
  const nearBottom = j.cy > maxY - 6;
  j.vy = -j.pulse * (nearBottom ? 14 : 9) + 2.2;
  j.vx = 2.2 * Math.sin(state.t * 0.07 + j.phase);
  j.cx += j.vx * dt;
  j.cy += j.vy * dt;
  clampJelly(state);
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
  for (const s of state.shrimp) stepShrimp(state, s, dt);
  stepJelly(state, dt);
  stepBubbles(state, dt);
  stepSparkles(state, dt);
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
  state.jelly.cx *= sx; state.jelly.cy = mapY(state.jelly.cy); clampJelly(state);
  for (const sh of state.shrimp) sh.x = clamp(sh.x * sx, 4, next.width - 4 - SHRIMP_SIZE.w);
  for (const p of state.pellets) {
    p.baseX = clamp(p.baseX * sx, 2, next.width - 3);
    p.x = p.baseX;
    p.floor = next.sandTop - 1 + (p.floor - (old.sandTop - 1));
    p.y = p.landed ? p.floor : clamp(mapY(p.y), next.surface + 1, p.floor);
  }
  for (const b of state.bubbles) { b.baseX *= sx; b.x *= sx; b.y = mapY(b.y); }
  for (const sp of state.sparkles) { sp.x *= sx; sp.y = mapY(sp.y); }
  for (const list of [state.pearlsOnSand, state.algae, state.hearts, state.floats]) {
    if (!list) continue;
    for (const t of list) {
      t.x *= sx;
      t.y = mapY(t.y);
    }
  }
  state.emitterTimers = state.scene.emitters.map((e, i) => (state.emitterTimers[i] != null ? state.emitterTimers[i] : e.every));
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
    jelly: [round(state.jelly.cx), round(state.jelly.cy)],
    eaten: state.eaten,
    fishKinds: state.fish.map((f) => f.kind),
    scales: state.fish.map((f) => round(f.scale == null ? 1 : f.scale)),
    pearls: (state.pearlsOnSand || []).map((p) => [p.id, round(p.x), round(p.y)]),
    algae: (state.algae || []).map((a) => [a.id, round(a.x), round(a.y)])
  };
}
