/**
 * 像素水族箱佛系養成純邏輯（#1214）：成長門檻、解鎖魚種、珍珠／青苔／擺飾。
 * 常數與後端 AquariumStore 對齊；不碰 DOM。
 */

import {
  addUnlockFish, clamp, spawnBubble
} from './pixel-aquarium-sim.js';

export const XP_PER_FEED = 4;
export const XP_PER_SCRUB = 6;
export const PEARLS_PER_SCRUB = 1;
export const PEARL_CHANCE_ON_FEED = 0.28;
export const MAX_UNCOLLECTED_PEARLS = 6;
export const MAX_ALGAE = 6;
export const PEARL_HIT_RADIUS = 8;
export const ALGAE_HIT_RADIUS = 10;
export const HEART_LIFE = 1.15;
export const FLOAT_LIFE = 0.9;
export const HAPPY_TIME = 3.2;

export const STARTER_SPECIES = Object.freeze(['clown', 'tang', 'tetra', 'shrimp', 'jelly']);

export const UNLOCK_SPECIES = Object.freeze([
  Object.freeze({ id: 'puffer', name: '像素河豚', xp: 24 }),
  Object.freeze({ id: 'angelfish', name: '神仙魚', xp: 60 }),
  Object.freeze({ id: 'turtle', name: '小海龜', xp: 120 })
]);

export const DECOR_CATALOG = Object.freeze([
  Object.freeze({ id: 'treasure_chest', name: '像素寶箱', cost: 6 }),
  Object.freeze({ id: 'glowing_coral', name: '發光珊瑚', cost: 8 }),
  Object.freeze({ id: 'shell_lamp', name: '貝殼夜燈', cost: 10 }),
  Object.freeze({ id: 'mini_shipwreck', name: '迷你沉船', cost: 14 })
]);

export function levelForXp(xp) {
  const n = Number(xp) || 0;
  if (n >= 120) return 4;
  if (n >= 60) return 3;
  if (n >= 24) return 2;
  return 1;
}

export function growthStageForXp(xp) {
  const n = Number(xp) || 0;
  if (n >= 60) return 'mature';
  if (n >= 24) return 'growing';
  return 'fry';
}

export function growthStageName(stage) {
  if (stage === 'mature') return '成熟';
  if (stage === 'growing') return '成長';
  return '幼魚';
}

export function growthScaleForXp(xp) {
  const n = Number(xp) || 0;
  if (n >= 60) return 1.08;
  if (n >= 24) return 0.94;
  return 0.82;
}

export function unlockedSpeciesForXp(xp) {
  const n = Number(xp) || 0;
  return UNLOCK_SPECIES.filter((s) => n >= s.xp).map((s) => s.id);
}

export function emptyRaisingSnapshot() {
  return {
    success: true,
    xp: 0,
    level: 1,
    feedCount: 0,
    pearls: 0,
    growthStage: 'fry',
    growthStageName: '幼魚',
    growthScale: 0.82,
    unlockedSpecies: [],
    unlockedDecor: [],
    activeDecor: [],
    pearlsOnSand: [],
    algae: [],
    catalog: {
      species: UNLOCK_SPECIES.map((s) => ({ id: s.id, name: s.name, xp: s.xp })),
      decor: DECOR_CATALOG.map((d) => ({ id: d.id, name: d.name, cost: d.cost })),
      starters: STARTER_SPECIES.slice()
    },
    updatedAt: 0,
    events: []
  };
}

export function normalizeSnapshot(raw) {
  const base = emptyRaisingSnapshot();
  if (!raw || typeof raw !== 'object') return base;
  const xp = Math.max(0, Number(raw.xp) || 0);
  const unlocked = Array.isArray(raw.unlockedSpecies)
    ? raw.unlockedSpecies.filter((id) => UNLOCK_SPECIES.some((s) => s.id === id))
    : unlockedSpeciesForXp(xp);
  for (const id of unlockedSpeciesForXp(xp)) {
    if (!unlocked.includes(id)) unlocked.push(id);
  }
  const unlockedDecor = Array.isArray(raw.unlockedDecor)
    ? raw.unlockedDecor.filter((id) => DECOR_CATALOG.some((d) => d.id === id))
    : [];
  const activeDecor = Array.isArray(raw.activeDecor)
    ? raw.activeDecor.filter((id) => unlockedDecor.includes(id))
    : [];
  return {
    ...base,
    ...raw,
    success: raw.success !== false,
    xp,
    level: levelForXp(xp),
    feedCount: Math.max(0, Number(raw.feedCount) || 0),
    pearls: Math.max(0, Number(raw.pearls) || 0),
    growthStage: growthStageForXp(xp),
    growthStageName: growthStageName(growthStageForXp(xp)),
    growthScale: growthScaleForXp(xp),
    unlockedSpecies: unlocked,
    unlockedDecor,
    activeDecor,
    pearlsOnSand: sanitizeTokens(raw.pearlsOnSand),
    algae: sanitizeTokens(raw.algae)
  };
}

function sanitizeTokens(list) {
  if (!Array.isArray(list)) return [];
  const out = [];
  const seen = new Set();
  for (const t of list) {
    if (!t || typeof t.id !== 'string' || !/^[a-zA-Z0-9_-]{1,40}$/.test(t.id) || seen.has(t.id)) continue;
    seen.add(t.id);
    out.push({
      id: t.id,
      x: clamp(Number(t.x) || 0, 0, 1),
      y: clamp(Number(t.y) || 0, 0, 1)
    });
  }
  return out;
}

export function tokenPixelPos(state, token) {
  const L = state.layout;
  return {
    x: clamp((Number(token.x) || 0) * L.width, 2, L.width - 3),
    y: clamp((Number(token.y) || 0) * L.height, L.surface + 1, L.height - 2)
  };
}

export function tokenFromPixel(state, x, y) {
  const L = state.layout;
  return {
    x: clamp((Number(x) || 0) / Math.max(1, L.width), 0, 1),
    y: clamp((Number(y) || 0) / Math.max(1, L.height), 0, 1)
  };
}

function ensureArrays(state) {
  if (!state.pearlsOnSand) state.pearlsOnSand = [];
  if (!state.algae) state.algae = [];
  if (!state.hearts) state.hearts = [];
  if (!state.floats) state.floats = [];
}

export function applyGrowthToFish(state, xp) {
  const scale = growthScaleForXp(xp);
  const stage = growthStageForXp(xp);
  for (const f of state.fish) {
    f.scale = scale;
    f.stage = stage;
  }
  return state;
}

/** 依養成快照把解鎖魚種、成長比例、珍珠／青苔／擺飾同步進模擬狀態。 */
export function applyRaisingToAquarium(state, raw) {
  const snap = normalizeSnapshot(raw);
  ensureArrays(state);
  state.raising = snap;
  ensureUnlockedFish(state, snap.unlockedSpecies);
  applyGrowthToFish(state, snap.xp);
  syncTokens(state, state.pearlsOnSand, snap.pearlsOnSand, 'pearl');
  syncTokens(state, state.algae, snap.algae, 'algae');
  state.activeDecor = snap.activeDecor.slice();
  return snap;
}

export function ensureUnlockedFish(state, ids) {
  for (const id of ids || []) addUnlockFish(state, id);
  return state;
}

function syncTokens(state, local, remote, kind) {
  const keep = new Map(local.map((t) => [t.id, t]));
  const next = [];
  for (const t of remote) {
    const prev = keep.get(t.id);
    const pos = tokenPixelPos(state, t);
    if (prev) {
      prev.x = pos.x;
      prev.y = pos.y;
      prev.fx = t.x;
      prev.fy = t.y;
      next.push(prev);
    } else {
      next.push({
        id: t.id,
        kind,
        x: pos.x,
        y: pos.y,
        fx: t.x,
        fy: t.y,
        glow: state.rng ? state.rng() : 0,
        age: 0
      });
    }
  }
  local.length = 0;
  for (const t of next) local.push(t);
}

export function hitToken(list, x, y, radius) {
  let best = null;
  let bestD = radius * radius;
  for (const t of list || []) {
    const dx = t.x - x;
    const dy = t.y - y;
    const d = dx * dx + dy * dy;
    if (d <= bestD) {
      bestD = d;
      best = t;
    }
  }
  return best;
}

export function hitPearl(state, x, y) {
  ensureArrays(state);
  return hitToken(state.pearlsOnSand, x, y, PEARL_HIT_RADIUS);
}

export function hitAlgae(state, x, y) {
  ensureArrays(state);
  return hitToken(state.algae, x, y, ALGAE_HIT_RADIUS);
}

export function spawnFloat(state, x, y, text) {
  ensureArrays(state);
  state.floats.push({ x, y, text: text || '+1', age: 0, life: FLOAT_LIFE });
}

export function spawnHearts(state, x, y, count) {
  ensureArrays(state);
  const n = count == null ? 5 : count;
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
    const d = Math.hypot(f.cx - x, f.cy - y);
    if (d < 70) f.happy = Math.max(f.happy || 0, HAPPY_TIME);
  }
}

export function collectPearlLocal(state, pearl) {
  if (!pearl) return false;
  ensureArrays(state);
  const i = state.pearlsOnSand.indexOf(pearl);
  if (i < 0) return false;
  state.pearlsOnSand.splice(i, 1);
  spawnFloat(state, pearl.x, pearl.y, '+1');
  spawnHearts(state, pearl.x, pearl.y, 2);
  if (state.raising) state.raising.pearls = (Number(state.raising.pearls) || 0) + 1;
  return true;
}

export function scrubAlgaeLocal(state, patch) {
  if (!patch) return false;
  ensureArrays(state);
  const i = state.algae.indexOf(patch);
  if (i < 0) return false;
  state.algae.splice(i, 1);
  for (let k = 0; k < 6; k++) spawnBubble(state, patch.x + (k - 2.5), patch.y - 1, k % 3);
  spawnHearts(state, patch.x, patch.y, 6);
  spawnFloat(state, patch.x, patch.y - 2, '+1');
  cheerNearbyFish(state, patch.x, patch.y);
  if (state.raising) {
    state.raising.xp = (Number(state.raising.xp) || 0) + XP_PER_SCRUB;
    state.raising.pearls = (Number(state.raising.pearls) || 0) + PEARLS_PER_SCRUB;
    state.raising.growthStage = growthStageForXp(state.raising.xp);
    state.raising.growthStageName = growthStageName(state.raising.growthStage);
    state.raising.growthScale = growthScaleForXp(state.raising.xp);
    state.raising.level = levelForXp(state.raising.xp);
  }
  applyGrowthToFish(state, state.raising ? state.raising.xp : 0);
  return true;
}

export function stepRaisingFx(state, dt) {
  ensureArrays(state);
  for (const p of state.pearlsOnSand) p.age = (p.age || 0) + dt;
  for (const a of state.algae) a.age = (a.age || 0) + dt;
  for (let i = state.hearts.length - 1; i >= 0; i--) {
    const h = state.hearts[i];
    h.age += dt;
    h.x += h.vx * dt;
    h.y += h.vy * dt;
    h.vy += 4 * dt;
    if (h.age >= h.life) state.hearts.splice(i, 1);
  }
  for (let i = state.floats.length - 1; i >= 0; i--) {
    const f = state.floats[i];
    f.age += dt;
    f.y -= 12 * dt;
    if (f.age >= f.life) state.floats.splice(i, 1);
  }
}

export function drawerViewModel(raw) {
  const snap = normalizeSnapshot(raw);
  const species = UNLOCK_SPECIES.map((s) => ({
    id: s.id,
    name: s.name,
    xp: s.xp,
    unlocked: snap.unlockedSpecies.includes(s.id)
  }));
  const decor = DECOR_CATALOG.map((d) => ({
    id: d.id,
    name: d.name,
    cost: d.cost,
    unlocked: snap.unlockedDecor.includes(d.id),
    active: snap.activeDecor.includes(d.id),
    canAfford: snap.pearls >= d.cost
  }));
  return {
    level: snap.level,
    xp: snap.xp,
    pearls: snap.pearls,
    feedCount: snap.feedCount,
    growthStage: snap.growthStage,
    growthStageName: snap.growthStageName,
    species,
    decor
  };
}
