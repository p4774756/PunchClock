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
  float: 2600,
  rise: 1100,
  hop: 850,
  walkBack: 1200,
  reducedFloat: 2400
};

export function diveTimeline(fromLounge, reduced) {
  if (reduced) return [{ name: 'float', ms: DIVE_MS.reducedFloat }];
  const list = [];
  if (fromLounge) {
    list.push({ name: 'standup', ms: DIVE_MS.standup });
    list.push({ name: 'walk', ms: DIVE_MS.walk });
  }
  list.push({ name: 'prep', ms: DIVE_MS.prep });
  list.push({ name: 'jump', ms: DIVE_MS.jump });
  list.push({ name: 'sink', ms: DIVE_MS.sink });
  list.push({ name: 'float', ms: DIVE_MS.float });
  list.push({ name: 'rise', ms: DIVE_MS.rise });
  list.push({ name: 'hop', ms: DIVE_MS.hop });
  if (fromLounge) list.push({ name: 'walkBack', ms: DIVE_MS.walkBack });
  return list;
}

export function diveTotalMs(fromLounge, reduced) {
  return diveTimeline(fromLounge, reduced).reduce((sum, seg) => sum + seg.ms, 0);
}

/** 點「上岸」時直接跳到浮起階段。回傳該階段的起點毫秒；已在之後則回傳 null。 */
export function diveRiseStartMs(fromLounge, reduced) {
  const tl = diveTimeline(fromLounge, reduced);
  let t = 0;
  for (let i = 0; i < tl.length; i++) {
    if (tl[i].name === 'rise') return t;
    t += tl[i].ms;
  }
  return null;
}

export function diveSkipElapsedMs(elapsedMs, fromLounge, reduced) {
  const rise = diveRiseStartMs(fromLounge, reduced);
  if (rise == null) {
    const total = diveTotalMs(fromLounge, reduced);
    return Math.max(Number(elapsedMs) || 0, total - 600);
  }
  return Math.max(Number(elapsedMs) || 0, rise);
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

/**
 * @param {number} elapsedMs
 * @param {object} g geom：startX/startZ/fromLounge/reduced 與 DIVE_GEOM_DEFAULTS
 * @returns {{phase:string,x:number,z:number,feetY:number,rotZ:number,sprite:string,submerge:number,done:boolean}}
 */
export function secretaryDiveStateAt(elapsedMs, g) {
  const geom = Object.assign({}, DIVE_GEOM_DEFAULTS, g || {});
  const fromLounge = !!geom.fromLounge;
  const startX = Number.isFinite(geom.startX) ? geom.startX : geom.edgeX;
  const startZ = Number.isFinite(geom.startZ) ? geom.startZ : geom.edgeZ;
  const tl = diveTimeline(fromLounge, !!geom.reduced);
  let t = Number(elapsedMs);
  if (!Number.isFinite(t) || t < 0) t = 0;
  let name = 'done';
  let u = 1;
  for (let i = 0; i < tl.length; i++) {
    if (t < tl[i].ms) {
      name = tl[i].name;
      u = tl[i].ms > 0 ? t / tl[i].ms : 1;
      break;
    }
    t -= tl[i].ms;
  }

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
    sprite = u < 0.55 ? 'plunge' : 'idle';
    const e = easeOutCubic(u);
    x = lerp(geom.landX, geom.landX - 0.06, e);
    z = geom.landZ;
    feetY = lerp(water, deep, e);
    rotZ = 0.22 * Math.sin(u * Math.PI);
  } else if (name === 'float') {
    x = geom.landX - 0.06 + 0.04 * Math.sin(u * Math.PI * 2);
    z = geom.landZ;
    feetY = (geom.reduced ? afloat : deep) + 0.05 * Math.sin(u * Math.PI * 3);
    rotZ = 0.1 * Math.sin(u * Math.PI * 2);
  } else if (name === 'rise') {
    // 上浮：水下維持游泳圖，快到水面換成站起的泳裝圖（不再用帶椅子的揮手圖）。
    sprite = u < 0.5 ? 'idle' : 'standup';
    const e = easeInOut(u);
    x = lerp(geom.landX - 0.06, geom.landX, e);
    z = geom.landZ;
    feetY = lerp(deep, afloat, e);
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
  }
  if (geom.reduced && name === 'float') {
    x = geom.landX;
    z = geom.landZ;
    rotZ = 0;
  }

  const submerge = clamp01((water - feetY) / geom.spriteH);
  // 毛巾：從沙發出發時，走到池邊放下（預備到上岸），走回時撿起來。
  const towel = fromLounge && !geom.reduced && ['prep', 'jump', 'sink', 'float', 'rise', 'hop'].indexOf(name) !== -1;
  return { phase: name, x, z, feetY, rotZ, sprite, flipX, towel, submerge, done: name === 'done' };
}

/** 水下時是否該冒氣泡（頭低於水面）。 */
export function diveIsUnderwater(state, g) {
  const spriteH = g && Number.isFinite(g.spriteH) ? g.spriteH : DIVE_GEOM_DEFAULTS.spriteH;
  const water = g && Number.isFinite(g.waterY) ? g.waterY : DIVE_GEOM_DEFAULTS.waterY;
  return !!state && state.feetY + spriteH < water;
}
