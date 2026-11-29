/** 秘書跳水：純時間軸（可 node:test）。座標為世界座標，feetY 為腳底高度。 */

export const DIVE_GEOM_DEFAULTS = {
  edgeX: 0.98,
  edgeZ: 0.64,
  landX: 0.3,
  landZ: 0.42,
  floorY: 0.05,
  waterY: 0.028,
  /** 完全沒入水中時的腳底高度（頭頂也在水面下）。 */
  deepFeetY: -1.25,
  /** 浮出水面時的腳底高度（頭肩露出水面）。 */
  floatFeetY: -0.82,
  spriteH: 1.19
};

/** OKI-234：跳水專用貼圖（泳裝，各服裝共用）：起身 → 抱毛巾走到池邊 → 預備 → 垂直入水。 */
export const DIVE_SPRITE_URLS = {
  standup: '/assets/private-team/secretary-dive-standup.webp',
  walkTowel: '/assets/private-team/secretary-dive-walk-towel.webp',
  ready: '/assets/private-team/secretary-dive-ready.webp',
  plunge: '/assets/private-team/secretary-dive-plunge.webp'
};

/** 毛巾放在池邊的位置（世界座標，相對跳水起跳點）。 */
export const DIVE_TOWEL_OFFSET = { x: 0.14, z: 0.2 };

export const DIVE_MS = {
  standup: 650,
  walk: 1500,
  prep: 650,
  jump: 800,
  sink: 1300,
  swim: Infinity,
  rise: 1100,
  hop: 850,
  walkBack: 1200
};

/** 入水前的時間軸；入水後停在 swim，直到「上岸」才走 exit。 */
export function diveEnterTimeline(fromLounge, reduced) {
  if (reduced) return [{ name: 'swim', ms: Infinity }];
  const list = [];
  if (fromLounge) {
    list.push({ name: 'standup', ms: DIVE_MS.standup });
    list.push({ name: 'walk', ms: DIVE_MS.walk });
  }
  list.push({ name: 'prep', ms: DIVE_MS.prep });
  list.push({ name: 'jump', ms: DIVE_MS.jump });
  list.push({ name: 'sink', ms: DIVE_MS.sink });
  list.push({ name: 'swim', ms: Infinity });
  return list;
}

/** 與 diveEnterTimeline 相同，保留舊名給既有測試與呼叫端。 */
export function diveTimeline(fromLounge, reduced) {
  return diveEnterTimeline(fromLounge, reduced);
}

export function diveExitTimeline(fromLounge, reduced) {
  if (reduced) return [];
  const list = [{ name: 'rise', ms: DIVE_MS.rise }, { name: 'hop', ms: DIVE_MS.hop }];
  if (fromLounge) list.push({ name: 'walkBack', ms: DIVE_MS.walkBack });
  return list;
}

export function diveEnterMsBeforeSwim(fromLounge, reduced) {
  return diveEnterTimeline(fromLounge, reduced).reduce((sum, seg) => {
    const ms = Number(seg.ms);
    if (!Number.isFinite(ms)) return sum;
    return sum + ms;
  }, 0);
}

export function diveExitTotalMs(fromLounge, reduced) {
  return diveExitTimeline(fromLounge, reduced).reduce((sum, seg) => sum + seg.ms, 0);
}

/** @deprecated 入水後會停在游泳階段，總時長不再是有限值。改用 diveEnterMsBeforeSwim 或 diveExitTotalMs。 */
export function diveTotalMs(fromLounge, reduced) {
  return diveEnterMsBeforeSwim(fromLounge, reduced);
}

export function diveSkipElapsedMs(elapsedMs, fromLounge, reduced) {
  const start = diveEnterMsBeforeSwim(fromLounge, reduced);
  return Math.max(Number(elapsedMs) || 0, start);
}

function clamp01(v) {
  return v < 0 ? 0 : v > 1 ? 1 : v;
}
function lerp(a, b, u) {
  return a + (b - a) * u;
}
function easeOutCubic(u) {
  return 1 - Math.pow(1 - u, 3);
}
function easeInOut(u) {
  return u < 0.5 ? 2 * u * u : 1 - Math.pow(-2 * u + 2, 2) / 2;
}

function pickPhase(tl, elapsedMs) {
  let t = Number(elapsedMs);
  if (!Number.isFinite(t) || t < 0) t = 0;
  let name = 'done';
  let u = 1;
  for (let i = 0; i < tl.length; i++) {
    const ms = Number(tl[i].ms);
    if (!Number.isFinite(ms) || t < ms) {
      name = tl[i].name;
      u = Number.isFinite(ms) && ms > 0 ? t / ms : 0;
      break;
    }
    t -= ms;
  }
  return { name, u };
}

/**
 * @param {number} elapsedMs
 * @param {object} g geom：startX/startZ/fromLounge/reduced/track 與 DIVE_GEOM_DEFAULTS
 * @returns {{phase:string,x:number,z:number,feetY:number,rotZ:number,sprite:string,submerge:number,done:boolean}}
 */
export function secretaryDiveStateAt(elapsedMs, g) {
  const geom = Object.assign({}, DIVE_GEOM_DEFAULTS, g || {});
  const fromLounge = !!geom.fromLounge;
  const startX = Number.isFinite(geom.startX) ? geom.startX : geom.edgeX;
  const startZ = Number.isFinite(geom.startZ) ? geom.startZ : geom.edgeZ;
  const exitTrack = geom.track === 'exit';
  const tl = exitTrack ? diveExitTimeline(fromLounge, !!geom.reduced) : diveEnterTimeline(fromLounge, !!geom.reduced);
  const picked = pickPhase(tl, elapsedMs);
  const name = picked.name;
  const u = picked.u;

  const water = geom.waterY;
  const floor = geom.floorY;
  const deep = geom.deepFeetY;
  const afloat = geom.floatFeetY;
  let x = geom.edgeX;
  let z = geom.edgeZ;
  let feetY = floor;
  let rotZ = 0;
  let sprite = 'idle';
  let flipX = false;

  if (name === 'standup') {
    sprite = 'standup';
    x = startX;
    z = startZ;
    feetY = floor + 0.03 * Math.sin(u * Math.PI);
  } else if (name === 'walk') {
    sprite = 'walkTowel';
    const e = easeInOut(u);
    x = lerp(startX, geom.edgeX, e);
    z = lerp(startZ, geom.edgeZ, e);
    feetY = floor + Math.abs(Math.sin(u * Math.PI * 3)) * 0.05;
  } else if (name === 'prep') {
    sprite = 'ready';
    feetY = floor - 0.025 * Math.sin(u * Math.PI);
  } else if (name === 'jump') {
    // 垂直入水：貼圖本身頭下腳上，平面底端（雙手）劃一道弧落到水面。
    sprite = 'plunge';
    x = lerp(geom.edgeX, geom.landX, u);
    z = lerp(geom.edgeZ, geom.landZ, u);
    // 弧度壓低：倒立的身形本身就高，抬太高會像飛在半空。
    feetY = lerp(floor, water, u) + 0.32 * 4 * u * (1 - u);
    rotZ = 0.08 * Math.sin(u * Math.PI);
  } else if (name === 'sink') {
    sprite = u < 0.55 ? 'plunge' : 'swim';
    const e = easeOutCubic(u);
    x = lerp(geom.landX, geom.landX - 0.06, e);
    z = geom.landZ;
    feetY = lerp(water, deep, e);
    rotZ = 0.22 * Math.sin(u * Math.PI);
  } else if (name === 'swim') {
    sprite = geom.swimFrame === 'b' ? 'swimB' : 'swim';
    x = Number.isFinite(geom.swimX) ? geom.swimX : geom.landX - 0.06;
    z = Number.isFinite(geom.swimZ) ? geom.swimZ : geom.landZ;
    feetY = Number.isFinite(geom.swimY) ? geom.swimY : deep;
    rotZ = geom.reduced ? 0 : 0.08 * Math.sin(u * Math.PI * 2);
    if (geom.flipX) flipX = true;
  } else if (name === 'rise') {
    // 上浮：水下維持游泳圖，快到水面換成站起的泳裝圖（不要用帶椅子的坐姿圖）。
    sprite = u < 0.55 ? 'swim' : 'standup';
    const e = easeInOut(u);
    const fromX = Number.isFinite(geom.exitX) ? geom.exitX : geom.landX - 0.06;
    const fromZ = Number.isFinite(geom.exitZ) ? geom.exitZ : geom.landZ;
    const fromY = Number.isFinite(geom.exitY) ? geom.exitY : deep;
    x = lerp(fromX, geom.landX, e);
    z = lerp(fromZ, geom.landZ, e);
    feetY = lerp(fromY, afloat, e);
  } else if (name === 'hop') {
    sprite = 'standup';
    x = lerp(geom.landX, geom.edgeX, u);
    z = lerp(geom.landZ, geom.edgeZ, u);
    feetY = lerp(afloat, floor, easeOutCubic(u)) + 0.7 * 4 * u * (1 - u);
    rotZ = 0.3 * Math.sin(u * Math.PI);
  } else if (name === 'walkBack') {
    // 撿起毛巾走回沙發：同一張走路圖左右翻轉，面向走的方向。
    sprite = 'walkTowel';
    flipX = true;
    const e = easeInOut(u);
    x = lerp(geom.edgeX, startX, e);
    z = lerp(geom.edgeZ, startZ, e);
    feetY = floor + Math.abs(Math.sin(u * Math.PI * 3)) * 0.05;
  } else {
    x = fromLounge ? startX : geom.edgeX;
    z = fromLounge ? startZ : geom.edgeZ;
    if (exitTrack && geom.reduced) {
      x = fromLounge ? startX : (Number.isFinite(geom.startX) ? startX : geom.edgeX);
      z = fromLounge ? startZ : (Number.isFinite(geom.startZ) ? startZ : geom.edgeZ);
    }
  }

  const submerge = clamp01((water - feetY) / geom.spriteH);
  // 毛巾：從沙發出發時，走到池邊放下（預備到上岸），走回時撿起來。
  const towel = fromLounge && !geom.reduced && ['prep', 'jump', 'sink', 'swim', 'rise', 'hop'].indexOf(name) !== -1;
  return { phase: name, x, z, feetY, rotZ, sprite, flipX, towel, submerge, done: name === 'done' };
}

export function isDiveSwimPhase(state) {
  return !!state && state.phase === 'swim';
}

/** 水下時是否該冒氣泡（頭低於水面）。 */
export function diveIsUnderwater(state, g) {
  const spriteH = g && Number.isFinite(g.spriteH) ? g.spriteH : DIVE_GEOM_DEFAULTS.spriteH;
  const water = g && Number.isFinite(g.waterY) ? g.waterY : DIVE_GEOM_DEFAULTS.waterY;
  return !!state && state.feetY + spriteH < water;
}
