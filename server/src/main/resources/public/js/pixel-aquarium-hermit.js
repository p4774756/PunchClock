/**
 * #1305 破罐子裡的寄居蟹：純邏輯（不碰 DOM），座標單位是水族箱的虛擬像素。
 * - 平常躲在罐子洞口，只露出眼睛和觸角張望（偶爾眨眼）。
 * - 飼料落到罐子附近沙地時慢慢爬出來夾著吃，吃完縮回去。
 * - 太久沒人餵時偶爾自己出來散步一小段。
 * - 被嚇到（scareHermit，例如潛水艇開近、有人點牠）就縮回罐子躲一下。
 * 飼料引出不另外同步：共養魚缸的「餵食」動作本來就會同步到每位觀看者，
 * 各自的寄居蟹看到飼料落在罐子旁就會出來。
 * 用自己的亂數，不影響主模擬的決定性結果。
 */

export const HERMIT_SIZE = Object.freeze({ w: 12, h: 8 });
export const HERMIT_SPEED = 7;
export const HERMIT_RETURN_SPEED = 10;
export const HERMIT_EAT_TIME = 1.1;
export const HERMIT_WANDER_MIN = 45;
export const HERMIT_WANDER_SPAN = 45;
export const HERMIT_SCARE_HIDE = 4;
export const HERMIT_BLINK_TIME = 0.16;
/** 飼料離洞口多近（水平）才會把寄居蟹引出來：罐子半徑的倍數，至少這麼多像素。 */
export const HERMIT_LURE_FACTOR = 3.4;
export const HERMIT_LURE_MIN = 30;

function hermitRng(seed) {
  let a = (seed >>> 0) || 0x1305;
  return function next() {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function clampNum(v, lo, hi) {
  return v < lo ? lo : v > hi ? hi : v;
}

/** 罐子洞口（與 art 的 potHole 同一套比例）：寄居蟹的家。 */
export function hermitHome(scene, layout) {
  const pot = scene.pot;
  const rx = pot.r * 0.46;
  const ry = pot.r * 0.5;
  const x = pot.cx - pot.r * 0.2;
  const y = pot.cy + pot.r * 0.18;
  return { x, y, rx, ry, ground: layout.sandTop, peekY: Math.min(layout.sandTop - 2, Math.round(y + ry * 0.45)) };
}

export function lureRadius(scene) {
  return Math.max(HERMIT_LURE_MIN, scene.pot.r * HERMIT_LURE_FACTOR);
}

export function createHermit(state, seed) {
  const rng = hermitRng(seed == null ? 1305 : seed);
  const home = hermitHome(state.scene, state.layout);
  return {
    rng,
    mode: 'peek',
    x: home.x,
    dir: -1,
    anim: 0,
    blink: 0,
    blinkTimer: 1.5 + rng() * 3,
    antenna: rng() * 6,
    idle: 0,
    wanderAfter: HERMIT_WANDER_MIN + rng() * HERMIT_WANDER_SPAN,
    target: null,
    targetX: null,
    pause: 0,
    eating: 0,
    hideFor: 0,
    meals: 0
  };
}

function ensureHermit(state) {
  if (!state.hermit) state.hermit = createHermit(state, (state.layout.width * 31 + 1305) | 0);
  return state.hermit;
}

/** 罐子附近、已經落到沙地或正往下沉的飼料（離寄居蟹最近的那顆）。 */
export function hermitLurePellet(state) {
  const h = ensureHermit(state);
  const home = hermitHome(state.scene, state.layout);
  const radius = lureRadius(state.scene);
  // 飼料一撒下來、還在往下沉時就先出發，等落地剛好夾到（魚也會搶）。
  const floorZone = state.layout.swimTop + (state.layout.sandTop - state.layout.swimTop) * 0.35;
  let best = null;
  let bestD = Infinity;
  for (const p of state.pellets) {
    if (!p.landed && p.y < floorZone) continue;
    const d = Math.abs(p.x - home.x);
    if (d > radius) continue;
    const fromCrab = Math.abs(p.x - h.x);
    if (fromCrab < bestD) {
      bestD = fromCrab;
      best = p;
    }
  }
  return best;
}

/** 嚇到寄居蟹：馬上縮回罐子，躲一陣子才再探頭。 */
export function scareHermit(state) {
  const h = ensureHermit(state);
  h.hideFor = HERMIT_SCARE_HIDE;
  releaseClaim(h);
  h.target = null;
  h.targetX = null;
  h.eating = 0;
  if (h.mode === 'peek' || h.mode === 'hide') {
    h.mode = 'hide';
  } else {
    h.mode = 'flee';
  }
  return h;
}

/** 點到寄居蟹了嗎（露出來的部分）：給頁面點擊用。 */
export function hitHermit(state, x, y) {
  const h = ensureHermit(state);
  const home = hermitHome(state.scene, state.layout);
  if (h.mode === 'hide') return false;
  if (h.mode === 'peek') {
    return Math.abs(x - home.x) <= 5 && Math.abs(y - home.peekY) <= 5;
  }
  const g = state.layout.sandTop;
  return Math.abs(x - h.x) <= HERMIT_SIZE.w / 2 + 1 && y >= g - HERMIT_SIZE.h - 2 && y <= g + 2;
}

/** 夾定目標：快落地（或已落地）的那顆標記給寄居蟹，魚和蝦就不搶。 */
function claim(state, h, pellet) {
  if (h.target && h.target !== pellet) h.target.hermitClaim = false;
  h.target = pellet || null;
  if (pellet && (pellet.landed || pellet.y >= state.layout.sandTop - 16)) pellet.hermitClaim = true;
}

function releaseClaim(h) {
  if (h.target) h.target.hermitClaim = false;
}

function moveToward(h, tx, speed, dt) {
  const dx = tx - h.x;
  const step = speed * dt;
  if (Math.abs(dx) <= step) {
    h.x = tx;
    return true;
  }
  h.dir = dx > 0 ? 1 : -1;
  h.x += h.dir * step;
  h.anim += dt * 6;
  return false;
}

export function stepHermit(state, dt) {
  const h = ensureHermit(state);
  const r = h.rng;
  const home = hermitHome(state.scene, state.layout);
  const W = state.layout.width;
  h.antenna += dt * 3;
  if (h.blink > 0) h.blink = Math.max(0, h.blink - dt);
  h.blinkTimer -= dt;
  if (h.blinkTimer <= 0) {
    h.blink = HERMIT_BLINK_TIME;
    h.blinkTimer = 2 + r() * 4;
  }
  if (h.hideFor > 0) h.hideFor = Math.max(0, h.hideFor - dt);

  const lure = h.hideFor > 0 ? null : hermitLurePellet(state);
  switch (h.mode) {
    case 'hide':
      h.x = home.x;
      if (h.hideFor <= 0) h.mode = 'peek';
      break;
    case 'peek':
      h.x = home.x;
      h.idle += dt;
      if (lure) {
        h.mode = 'out';
        claim(state, h, lure);
        h.idle = 0;
      } else if (h.idle >= h.wanderAfter) {
        h.mode = 'wander';
        h.idle = 0;
        const side = r() < 0.5 ? -1 : 1;
        h.targetX = clampNum(home.x + side * (10 + r() * 16), 8, W - 8);
        h.wanderAfter = HERMIT_WANDER_MIN + r() * HERMIT_WANDER_SPAN;
      }
      break;
    case 'out': {
      if (!h.target || state.pellets.indexOf(h.target) < 0) {
        h.target = null;
        claim(state, h, lure);
        if (!h.target) {
          h.mode = 'return';
          break;
        }
      } else {
        claim(state, h, h.target);
      }
      const arrived = moveToward(h, h.target.x, HERMIT_SPEED, dt);
      if (arrived && h.target.landed) {
        h.mode = 'eat';
        h.eating = HERMIT_EAT_TIME;
      }
      break;
    }
    case 'eat':
      h.eating -= dt;
      h.anim += dt * 2;
      if (h.target && state.pellets.indexOf(h.target) < 0) {
        // 被魚搶走了：找下一顆或回家
        h.target = null;
        claim(state, h, lure);
        h.mode = lure ? 'out' : 'return';
        break;
      }
      if (h.eating <= 0) {
        if (h.target) {
          const i = state.pellets.indexOf(h.target);
          if (i >= 0) state.pellets.splice(i, 1);
          state.sparkles.push({ x: h.target.x, y: h.target.y - 1, age: 0, life: 0.55 });
        }
        h.meals++;
        h.target = null;
        const next = hermitLurePellet(state);
        h.mode = next ? 'out' : 'return';
        claim(state, h, next);
      }
      break;
    case 'wander':
      if (lure) {
        h.mode = 'out';
        claim(state, h, lure);
        break;
      }
      if (h.pause > 0) {
        h.pause -= dt;
        if (h.pause <= 0) h.mode = 'return';
        break;
      }
      if (moveToward(h, h.targetX, HERMIT_SPEED * 0.8, dt)) h.pause = 1.2 + r() * 1.5;
      break;
    case 'flee':
      if (moveToward(h, home.x, HERMIT_RETURN_SPEED * 1.8, dt)) h.mode = 'hide';
      break;
    case 'return':
    default:
      if (lure) {
        h.mode = 'out';
        claim(state, h, lure);
        break;
      }
      if (moveToward(h, home.x, HERMIT_RETURN_SPEED, dt)) {
        h.mode = 'peek';
        h.idle = 0;
      }
      break;
  }
  return h;
}

/** 視窗尺寸改變：在洞外的話等比例搬，躲著的話直接回新洞口。 */
export function resizeHermit(state, sx) {
  const h = state.hermit;
  if (!h) return;
  const home = hermitHome(state.scene, state.layout);
  if (h.mode === 'peek' || h.mode === 'hide') h.x = home.x;
  else h.x = clampNum(h.x * sx, 6, state.layout.width - 6);
  if (h.targetX != null) h.targetX = clampNum(h.targetX * sx, 6, state.layout.width - 6);
}

/** 畫面要畫什麼：'eyes'（洞口探頭）、'body'（爬出來）、null（完全躲起來）。 */
export function hermitVisual(state) {
  const h = ensureHermit(state);
  if (h.mode === 'hide') return null;
  const home = hermitHome(state.scene, state.layout);
  if (h.mode === 'peek') {
    return {
      kind: 'eyes', x: home.x, y: home.peekY, blink: h.blink > 0,
      sway: Math.sin(h.antenna) > 0.3 ? 1 : 0
    };
  }
  return {
    kind: 'body', x: h.x, ground: state.layout.sandTop, dir: h.dir,
    frame: Math.floor(h.anim) % 2, blink: h.blink > 0, eating: h.mode === 'eat'
  };
}
