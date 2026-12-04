/**
 * #1300 缸底清道夫：一隻慢吞吞的蘋果螺。純邏輯（不碰 DOM），座標是水族箱虛擬像素。
 * - 平常沿著底砂慢慢巡邏，偶爾爬上左右玻璃一小段再下來。
 * - 看到沉底沒人吃的飼料會慢慢爬過去吃掉（魚搶走了就算了）。
 * - 底砂上方、或玻璃下半段的青苔會過去慢慢啃乾淨。
 * - 用自己的亂數，不影響主模擬的決定性結果；不需要同步，每位觀看者各自養一隻。
 */

export const SNAIL_SIZE = Object.freeze({ w: 9, h: 7 });
export const SNAIL_SPEED = 3;
export const SNAIL_EAT_TIME = 2.4;
export const SNAIL_ALGAE_TIME = 4.5;
export const SNAIL_WALL_INSET = 4;
/** 玻璃上的青苔要在下半段（離底砂多高以內）蘋果螺才會爬上去啃。 */
export const SNAIL_WALL_REACH = 0.55;
/** 底砂附近的青苔：離底砂多高以內算是爬得到。 */
export const SNAIL_FLOOR_ALGAE_REACH = 18;

function snailRng(seed) {
  let a = (seed >>> 0) || 0x1300;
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

export function createSnail(state, seed) {
  const rng = snailRng(seed == null ? 1300 : seed);
  const W = state.layout.width;
  return {
    rng,
    mode: 'crawl',
    surface: 'floor',
    x: clampNum(W * (0.18 + rng() * 0.2), 8, W - 8),
    y: state.layout.sandTop,
    dir: rng() < 0.5 ? -1 : 1,
    anim: 0,
    targetX: null,
    targetY: null,
    target: null,
    timer: 0,
    pause: 1 + rng() * 2,
    nextClimb: 50 + rng() * 60,
    meals: 0,
    cleaned: 0
  };
}

export function ensureSnail(state) {
  if (!state.snail) state.snail = createSnail(state, (state.layout.width * 17 + 1300) | 0);
  return state.snail;
}

function wallX(state, side) {
  return side < 0 ? SNAIL_WALL_INSET : state.layout.width - SNAIL_WALL_INSET;
}

/** 沉底、沒被寄居蟹夾定的飼料裡，離蘋果螺最近的一顆。 */
export function snailFoodTarget(state, s) {
  let best = null;
  let bestD = Infinity;
  for (const p of state.pellets || []) {
    if (!p.landed || p.hermitClaim) continue;
    const d = Math.abs(p.x - s.x);
    if (d < bestD) {
      bestD = d;
      best = p;
    }
  }
  return best;
}

/** 爬得到的青苔：底砂上方一小段，或左右玻璃的下半段。 */
export function reachableAlgae(state, patch) {
  if (!patch) return null;
  const L = state.layout;
  const W = L.width;
  if (patch.y >= L.sandTop - SNAIL_FLOOR_ALGAE_REACH && patch.y <= L.sandTop + 2) {
    return { surface: 'floor', x: clampNum(patch.x, 6, W - 6), y: L.sandTop };
  }
  const wallZone = 14;
  const minY = L.sandTop - (L.sandTop - L.swimTop) * SNAIL_WALL_REACH;
  if (patch.y >= minY && patch.y < L.sandTop) {
    if (patch.x <= wallZone) return { surface: 'wall', side: -1, x: wallX(state, -1), y: patch.y };
    if (patch.x >= W - wallZone) return { surface: 'wall', side: 1, x: wallX(state, 1), y: patch.y };
  }
  return null;
}

export function snailAlgaeTarget(state, s) {
  let best = null;
  let bestD = Infinity;
  for (const a of state.algae || []) {
    const spot = reachableAlgae(state, a);
    if (!spot) continue;
    const d = Math.abs(spot.x - s.x) + Math.abs(spot.y - s.y);
    if (d < bestD) {
      bestD = d;
      best = { patch: a, spot };
    }
  }
  return best;
}

function crawlToward(s, tx, dt, speed) {
  const dx = tx - s.x;
  const step = speed * dt;
  s.anim += dt * 2.5;
  if (Math.abs(dx) <= step) {
    s.x = tx;
    return true;
  }
  s.dir = dx > 0 ? 1 : -1;
  s.x += s.dir * step;
  return false;
}

function climbToward(s, ty, dt, speed) {
  const dy = ty - s.y;
  const step = speed * dt;
  s.anim += dt * 2.5;
  if (Math.abs(dy) <= step) {
    s.y = ty;
    return true;
  }
  s.up = dy < 0;
  s.y += (dy > 0 ? 1 : -1) * step;
  return false;
}

/** 走到地板上的 x：在玻璃上就先爬下來。回傳是否已到達。 */
function goFloor(state, s, tx, dt) {
  const ground = state.layout.sandTop;
  if (s.surface === 'wall') {
    if (climbToward(s, ground, dt, SNAIL_SPEED * 1.2)) {
      s.surface = 'floor';
      s.y = ground;
    }
    return false;
  }
  s.y = ground;
  return crawlToward(s, tx, dt, SNAIL_SPEED);
}

/** 走到某面玻璃的 y：先在地板爬到牆角再往上。 */
function goWall(state, s, side, ty, dt) {
  const wx = wallX(state, side);
  if (s.surface === 'wall' && s.side === side) {
    return climbToward(s, ty, dt, SNAIL_SPEED);
  }
  if (s.surface === 'wall') {
    goFloor(state, s, wx, dt);
    return false;
  }
  if (crawlToward(s, wx, dt, SNAIL_SPEED)) {
    s.surface = 'wall';
    s.side = side;
    s.dir = side;
  }
  return false;
}

function finishMeal(state, s, pellet) {
  const i = state.pellets.indexOf(pellet);
  if (i >= 0) state.pellets.splice(i, 1);
  if (state.sparkles) state.sparkles.push({ x: pellet.x, y: pellet.y - 1, age: 0, life: 0.5 });
  s.meals++;
}

function finishAlgae(state, s, patch) {
  const i = (state.algae || []).indexOf(patch);
  if (i >= 0) state.algae.splice(i, 1);
  if (state.sparkles) state.sparkles.push({ x: patch.x, y: patch.y, age: 0, life: 0.6 });
  s.cleaned++;
}

export function stepSnail(state, dt) {
  const s = ensureSnail(state);
  const r = s.rng;
  const L = state.layout;
  const W = L.width;
  s.nextClimb -= dt;

  // 吃東西中：時間到才吃掉；東西被搶走就放棄
  if (s.mode === 'eat' || s.mode === 'scrub') {
    const list = s.mode === 'eat' ? state.pellets : state.algae;
    if (!s.target || !list || list.indexOf(s.target) < 0) {
      s.mode = 'crawl';
      s.target = null;
      s.pause = 0.8;
      return s;
    }
    s.timer -= dt;
    s.anim += dt * 0.8;
    if (s.timer <= 0) {
      if (s.mode === 'eat') finishMeal(state, s, s.target);
      else finishAlgae(state, s, s.target);
      s.target = null;
      s.mode = 'crawl';
      s.pause = 1.5 + r() * 2;
    }
    return s;
  }

  const food = snailFoodTarget(state, s);
  if (food) {
    s.mode = 'food';
    s.target = food;
    if (goFloor(state, s, clampNum(food.x, 6, W - 6), dt) && Math.abs(food.x - s.x) <= 2) {
      s.mode = 'eat';
      s.timer = SNAIL_EAT_TIME;
    }
    return s;
  }
  const algae = snailAlgaeTarget(state, s);
  if (algae) {
    s.mode = 'algae';
    s.target = algae.patch;
    const spot = algae.spot;
    const arrived = spot.surface === 'floor'
      ? goFloor(state, s, spot.x, dt)
      : goWall(state, s, spot.side, spot.y, dt);
    if (arrived) {
      s.mode = 'scrub';
      s.timer = SNAIL_ALGAE_TIME;
    }
    return s;
  }

  if (s.mode === 'food' || s.mode === 'algae') {
    s.mode = 'crawl';
    s.target = null;
    s.pause = 0.6;
  }
  if (s.pause > 0) {
    s.pause -= dt;
    return s;
  }
  if (s.mode === 'climb') {
    if (goWall(state, s, s.side || -1, s.targetY, dt)) {
      s.mode = 'crawl';
      s.targetX = clampNum(W * (0.15 + r() * 0.7), 8, W - 8);
      s.pause = 2 + r() * 3;
    }
    return s;
  }
  if (s.nextClimb <= 0 && s.surface === 'floor') {
    s.nextClimb = 70 + r() * 80;
    s.mode = 'climb';
    s.side = s.x < W / 2 ? -1 : 1;
    s.targetY = L.sandTop - (L.sandTop - L.swimTop) * (0.18 + r() * 0.22);
    return s;
  }
  if (s.targetX == null) s.targetX = clampNum(W * (0.12 + r() * 0.76), 8, W - 8);
  if (goFloor(state, s, s.targetX, dt)) {
    s.targetX = null;
    s.pause = 2 + r() * 4;
  }
  return s;
}

export function resizeSnail(state, sx) {
  const s = state.snail;
  if (!s) return;
  const L = state.layout;
  if (s.surface === 'wall') {
    s.x = wallX(state, s.side || -1);
    s.y = clampNum(s.y, L.swimTop, L.sandTop);
  } else {
    s.x = clampNum(s.x * sx, 6, L.width - 6);
    s.y = L.sandTop;
  }
  if (s.targetX != null) s.targetX = clampNum(s.targetX * sx, 6, L.width - 6);
}

/** 畫面要畫什麼：在地板（朝左右）或貼在玻璃上（朝上下）。 */
export function snailVisual(state) {
  const s = ensureSnail(state);
  const frame = Math.floor(s.anim) % 2;
  if (s.surface === 'wall') {
    return { surface: 'wall', side: s.side || -1, x: s.x, y: s.y, up: s.up !== false, frame, eating: s.mode === 'scrub' };
  }
  return { surface: 'floor', x: s.x, ground: s.y, dir: s.dir, frame, eating: s.mode === 'eat' || s.mode === 'scrub' };
}
