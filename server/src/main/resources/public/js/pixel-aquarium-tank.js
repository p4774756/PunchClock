/**
 * 首頁像素水族箱「全站共養」簡易養成（#1235）。
 * 後端保存同一缸生物（物種、世代、出生、壽命、餵食次數、花色、死亡時間），這裡負責：
 *  - 解析 /api/aquarium/state 與 SSE tank 事件，把共養生物對應到本機模擬（魚、蝦蟹、水母）；
 *  - 幼魚（小、淡色）／成魚／長老魚（深色、游得慢、細節斑點與鬍鬚）的外觀、閃亮微光、世代與剩餘壽命說明；
 *  - #1440 死亡時間軸：翻白肚上浮 → 水面停留 → 變骨頭沉到沙上 → 消失（階段由伺服器決定，網頁與 App 一致）；
 *  - 角落收合的迷你選單（3 種飼料、人工放魚）與一行輕量提示。
 * 沒有經驗條與數值 HUD；後端不可用時保持原本的本機魚缸。
 */

import {
  CRAB_SIZE, FISH_SPECS, FOOD_TYPES, JELLY_SIZE, MAX_JELLIES, SHRIMP_SIZE, createCritter, createFish, createJelly, critterSize,
  hitFish, isFull, normalizeFoodType, shrimpGround, spawnBubble, spawnGoldBubbles, spawnHearts
} from './pixel-aquarium-sim.js';

export const STATE_PATH = '/api/aquarium/state';
export const FISH_PATH = '/api/aquarium/fish';
export const DEFAULT_CAP = 14;
/** SSE 斷線時的備援輪詢間隔。 */
export const REFRESH_MS = 5 * 60 * 1000;
export const FOOD_STORAGE_KEY = 'aq-food-type';
/** 與伺服器 AquariumTankStore.CLEAR_AT 一致。 */
export const CLEAR_AT = 80;
/** 水質 0 時混濁 overlay 的最大 alpha（0–255），80 以上為 0。 */
export const MURK_MAX_ALPHA = 80;
export const MURK_COLOR = '#665824';
export const TOAST_MS = 3800;

/** 放魚選單的物種（順序即選單順序）；habitat：fish 游泳、bottom 底棲、jelly 水母。 */
export const SPECIES = Object.freeze([
  Object.freeze({ id: 'tetra', label: '燈魚', habitat: 'fish' }),
  Object.freeze({ id: 'clown', label: '小丑魚', habitat: 'fish' }),
  Object.freeze({ id: 'angelfish', label: '神仙魚', habitat: 'fish' }),
  Object.freeze({ id: 'tang', label: '黃倒吊', habitat: 'fish' }),
  Object.freeze({ id: 'seahorse', label: '海馬', habitat: 'fish' }),
  Object.freeze({ id: 'puffer', label: '河豚', habitat: 'fish' }),
  Object.freeze({ id: 'jelly', label: '水母', habitat: 'jelly' }),
  Object.freeze({ id: 'turtle', label: '海龜', habitat: 'fish', notFish: true }),
  Object.freeze({ id: 'shrimp', label: '小蝦', habitat: 'bottom' }),
  Object.freeze({ id: 'crab', label: '小蟹', habitat: 'bottom' })
]);

export const FOODS = Object.freeze([
  Object.freeze({ id: 'flake', label: '薄片', hint: '大家都吃' }),
  Object.freeze({ id: 'shrimp', label: '豐年蝦', hint: '魚類最愛' }),
  Object.freeze({ id: 'algae', label: '海藻錠', hint: '沉底・水更清' })
]);

export const STAGE_SCALE = Object.freeze({ fry: 0.62, adult: 1, elder: 1.08 });
/** #1440 階段外觀：幼魚淡色、長老魚深色帶斑點；游速倍率（長老魚慢）。 */
export const STAGE_LOOK = Object.freeze({ fry: 'pale', adult: null, elder: 'dark' });
export const STAGE_SPEED = Object.freeze({ fry: 1.12, adult: 1, elder: 0.7 });
const STAGES = ['fry', 'adult', 'elder'];
/** #1440 死亡階段（與伺服器 AquariumTankStore 一致）。 */
export const DEATH_PHASES = Object.freeze(['dying', 'surface', 'bones']);

export function speciesInfo(id) {
  return SPECIES.find((s) => s.id === id) || null;
}

export function speciesLabel(id) {
  const s = speciesInfo(id);
  return s ? s.label : '小生物';
}

export function stageScale(stage) {
  return STAGE_SCALE[stage] || 1;
}

/** 階段名稱：魚類「幼魚／成魚／長老魚」，其他生物「幼體／成體／長老」。 */
export function stageLabel(stage, speciesId, shiny) {
  const info = speciesInfo(speciesId);
  const fishLike = !info || (info.habitat === 'fish' && !info.notFish);
  if (stage === 'fry') return fishLike ? '幼魚' : '幼體';
  if (stage === 'elder') {
    if (shiny) return fishLike ? '閃亮長老魚' : '閃亮長老';
    return fishLike ? '長老魚' : '長老';
  }
  return fishLike ? '成魚' : '成體';
}

/** 剩餘壽命的口語：「約 2 天」「約 5 小時」「不到 1 小時」。ms 為剩餘毫秒。 */
export function remainingLabel(ms) {
  const h = Number(ms) / 3_600_000;
  if (!Number.isFinite(h) || h <= 0) return '快走完一生了';
  if (h >= 24) return '約 ' + Math.max(1, Math.round(h / 24)) + ' 天';
  if (h >= 1) return '約 ' + Math.max(1, Math.round(h)) + ' 小時';
  return '不到 1 小時';
}

/** 還能活多久（毫秒）；沒有出生／壽命資料或沒有 nowMs 回傳 null。 */
export function remainingMs(c, nowMs) {
  if (!c || !Number.isFinite(nowMs)) return null;
  const born = Number(c.bornAt);
  const life = Number(c.lifespanHours);
  if (!(born > 0) || !(life > 0)) return null;
  return born + life * 3_600_000 - nowMs;
}

/** 伺服器時間（毫秒）：本機時間加上最近一次狀態算出的時差。 */
export function tankNowMs(state) {
  return Date.now() + (state && Number.isFinite(state.tankSkew) ? state.tankSkew : 0);
}

const PHASE_CAPTION = Object.freeze({ dying: '翻白肚了', surface: '安息在水面', bones: '只剩骨頭了' });

/**
 * 滑鼠移過／輕點魚時浮現的一行字，例如「第 3 代小丑魚・成魚・還能活約 2 天」；吃飽時自然接上「・吃飽了」。
 * nowMs（伺服器時間）有給才會加上剩餘壽命；死去的生物顯示目前的死亡階段。
 */
export function creatureCaption(c, nowMs) {
  if (!c) return '';
  const species = c.species || c.kind;
  const label = speciesLabel(species);
  if (c.phase && PHASE_CAPTION[c.phase]) return label + '・' + PHASE_CAPTION[c.phase];
  const suffix = isFull(c) ? '・吃飽了' : '';
  if (c.visitor) return '稀客' + label + '・來串門子' + suffix;
  const gen = Math.max(1, Math.floor(Number(c.generation) || 1));
  const rare = rareVariantInfo(c.variantSeed);
  const rareTag = rare ? '・稀有色違（' + rare.label + '）' : '';
  const left = remainingMs(c, nowMs);
  const life = left == null ? '' : '・還能活' + remainingLabel(left);
  return '第 ' + gen + ' 代' + label + rareTag + '・' + stageLabel(c.stage, species, c.shiny) + life + suffix;
}

function finiteOr(v, d) {
  const n = Number(v);
  return Number.isFinite(n) ? n : d;
}

/** 驗證並正規化後端的魚缸狀態；不認得的物種、壞資料直接丟掉。整包不合法回傳 null。 */
export function parseTankState(raw) {
  let o = raw;
  if (typeof raw === 'string') {
    try { o = JSON.parse(raw); } catch (_e) { return null; }
  }
  if (!o || typeof o !== 'object' || !Array.isArray(o.creatures)) return null;
  const creatures = [];
  const seen = new Set();
  for (const c of o.creatures) {
    if (!c || typeof c.id !== 'string' || !/^c[0-9a-z]{1,12}$/.test(c.id) || seen.has(c.id)) continue;
    if (!speciesInfo(c.species)) continue;
    seen.add(c.id);
    const stage = STAGES.indexOf(c.stage) >= 0 ? c.stage : 'adult';
    creatures.push({
      id: c.id,
      species: c.species,
      generation: Math.max(1, Math.floor(finiteOr(c.generation, 1))),
      bornAt: finiteOr(c.bornAt, 0),
      lifespanHours: finiteOr(c.lifespanHours, 0),
      mealsFed: Math.max(0, Math.floor(finiteOr(c.mealsFed, 0))),
      favoriteMealsFed: Math.max(0, Math.floor(finiteOr(c.favoriteMealsFed, 0))),
      variantSeed: Math.max(0, Math.floor(finiteOr(c.variantSeed, 0))),
      stage,
      age: Math.max(0, Math.min(1, finiteOr(c.age, 0))),
      shiny: !!c.shiny && stage === 'elder',
      visitor: !!c.visitor,
      phase: DEATH_PHASES.indexOf(c.phase) >= 0 ? c.phase : null,
      diedAt: Math.max(0, finiteOr(c.diedAt, 0))
    });
  }
  const cap = Math.max(1, Math.floor(finiteOr(o.cap, DEFAULT_CAP)));
  const residents = creatures.filter((c) => !c.visitor && !c.phase).length;
  const water = o.water && typeof o.water === 'object' ? o.water : {};
  const speciesCaps = {};
  if (Array.isArray(o.species)) {
    for (const s of o.species) {
      if (s && speciesInfo(s.id)) {
        speciesCaps[s.id] = {
          cap: Math.max(0, Math.floor(finiteOr(s.cap, 0))),
          generation: Math.max(1, Math.floor(finiteOr(s.generation, 1)))
        };
      }
    }
  }
  return {
    cap,
    serverNow: finiteOr(o.now, 0),
    count: residents,
    clarity: Math.max(0, Math.min(100, finiteOr(water.clarity, 70))),
    clear: Object.prototype.hasOwnProperty.call(water, 'clear')
      ? !!water.clear
      : Math.max(0, Math.min(100, finiteOr(water.clarity, 70))) >= CLEAR_AT,
    creatures,
    speciesCaps
  };
}

/** 放魚選單狀態：數量「9 / 14」、滿了或該物種已夠多時停用。 */
export function releaseMenuState(tank, opts) {
  const o = opts || {};
  const cap = tank ? tank.cap : DEFAULT_CAP;
  const count = tank ? tank.count : 0;
  const full = !!tank && count >= cap;
  const busy = !!o.busy;
  const counts = {};
  if (tank) for (const c of tank.creatures) if (!c.visitor && !c.phase) counts[c.species] = (counts[c.species] || 0) + 1;
  const options = SPECIES.map((s) => {
    const info = tank && tank.speciesCaps ? tank.speciesCaps[s.id] : null;
    const speciesCap = info ? info.cap : Infinity;
    const have = counts[s.id] || 0;
    let reason = '';
    if (!tank) reason = 'offline';
    else if (full) reason = 'full';
    else if (have >= speciesCap) reason = 'species';
    else if (busy) reason = 'busy';
    return {
      id: s.id,
      label: s.label,
      count: have,
      cap: speciesCap,
      generation: info ? info.generation : 1,
      disabled: reason !== '',
      reason
    };
  });
  return { count, cap, text: count + ' / ' + cap, full, ready: !!tank, options };
}

/** 飼料選單狀態（目前選的那一顆 aria-pressed）。 */
export function foodMenuState(selected) {
  const cur = normalizeFoodType(selected);
  return FOODS.map((f) => ({ id: f.id, label: f.label, hint: f.hint, pressed: f.id === cur }));
}

export function loadFoodPreference(win) {
  try {
    const v = win && win.localStorage ? win.localStorage.getItem(FOOD_STORAGE_KEY) : null;
    return FOOD_TYPES.indexOf(v) >= 0 ? v : 'flake';
  } catch (_e) {
    return 'flake';
  }
}

export function saveFoodPreference(win, food) {
  try {
    if (win && win.localStorage) win.localStorage.setItem(FOOD_STORAGE_KEY, normalizeFoodType(food));
  } catch (_e) { /* 私密模式等存不了就算了 */ }
}

/** 「水質 64」或「水質清澈」，與 App AquariumPanel.waterText 同一套用詞。 */
export function waterText(tank) {
  if (!tank) return '';
  if (tank.clear) return '水質清澈';
  if (Number.isFinite(tank.clarity)) return '水質 ' + Math.floor(tank.clarity);
  return '水質偏混濁';
}

/**
 * 混濁濃度 0–255：水質 80 以上為 0，越低越濁。
 * tank.clear 為真時一律為 0；沒有數字時當中等混濁。
 */
export function murkAlpha(tank) {
  if (!tank || tank.clear) return 0;
  const c = Number.isFinite(tank.clarity) ? Math.max(0, Math.min(100, tank.clarity)) : 40;
  if (c >= CLEAR_AT) return 0;
  return Math.round((CLEAR_AT - c) / CLEAR_AT * MURK_MAX_ALPHA);
}

/** 在畫布上鋪一層偏綠褐的薄霧；回傳用到的 alpha，便於測試。 */
export function fillMurk(ctx, width, height, tank) {
  const a = murkAlpha(tank);
  if (!ctx || a <= 0) return a;
  const w = Math.max(0, Number(width) || 0);
  const h = Math.max(0, Number(height) || 0);
  ctx.save();
  ctx.globalAlpha = a / 255;
  ctx.fillStyle = MURK_COLOR;
  ctx.fillRect(0, 0, w, h);
  ctx.restore();
  return a;
}

/** 花色變化：variantSeed 決定 0..3（0 = 原色，其餘為細微色相／亮度變化）。 */
export function variantOf(seed) {
  const n = Math.floor(Number(seed) || 0);
  return ((n % 4) + 4) % 4;
}

/**
 * #1300 稀有色違：出生時的 variantSeed 有約 1/RARE_ODDS 機率是稀有花色。
 * 由種子決定，所以後端存的 variantSeed 就是持久化，不用另外加欄位，每位觀看者看到的都一樣。
 */
export const RARE_ODDS = 40;
export const RARE_VARIANTS = Object.freeze([
  Object.freeze({ id: 'melanistic', label: '黑雪' }),
  Object.freeze({ id: 'ice', label: '冰藍' }),
  Object.freeze({ id: 'gold', label: '金鱗' })
]);
/** 精靈花色編號：0..3 一般花色，4..6 稀有色違。 */
export const RARE_SPRITE_BASE = 4;
export const MAX_SPRITE_VARIANT = RARE_SPRITE_BASE + RARE_VARIANTS.length - 1;

function seedMix(seed) {
  const n = Math.floor(Number(seed) || 0) >>> 0;
  let h = Math.imul(n ^ 0x51ed1300, 0x9e3779b1) >>> 0;
  h ^= h >>> 15;
  h = Math.imul(h, 0x85ebca6b) >>> 0;
  h ^= h >>> 13;
  return h >>> 0;
}

/** 0 = 不是稀有；1..3 = RARE_VARIANTS 的第幾種。 */
export function rareVariantOf(seed) {
  if (seed == null || !Number.isFinite(Number(seed))) return 0;
  const h = seedMix(seed);
  if (h % RARE_ODDS !== 0) return 0;
  return 1 + (Math.floor(h / RARE_ODDS) % RARE_VARIANTS.length);
}

export function rareVariantInfo(seed) {
  const r = rareVariantOf(seed);
  return r ? RARE_VARIANTS[r - 1] : null;
}

/** 畫圖用的花色編號：稀有色違優先，其次一般花色。 */
export function spriteVariantOf(seed) {
  const r = rareVariantOf(seed);
  return r ? RARE_SPRITE_BASE + r - 1 : variantOf(seed);
}

/** 正規化精靈花色編號（0..MAX_SPRITE_VARIANT）。 */
export function normalizeSpriteVariant(v) {
  const n = Math.floor(Number(v) || 0);
  if (n >= 0 && n <= MAX_SPRITE_VARIANT) return n;
  return variantOf(n);
}

function rgbToHsl(r, g, b) {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h;
  if (max === rn) h = (gn - bn) / d + (gn < bn ? 6 : 0);
  else if (max === gn) h = (bn - rn) / d + 2;
  else h = (rn - gn) / d + 4;
  return [h * 60, s, l];
}

function hslToRgb(h, s, l) {
  const hh = ((h % 360) + 360) % 360 / 360;
  if (s === 0) {
    const v = Math.round(l * 255);
    return [v, v, v];
  }
  const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
  const p = 2 * l - q;
  const f = (t) => {
    let x = t;
    if (x < 0) x += 1;
    if (x > 1) x -= 1;
    if (x < 1 / 6) return p + (q - p) * 6 * x;
    if (x < 1 / 2) return q;
    if (x < 2 / 3) return p + (q - p) * (2 / 3 - x) * 6;
    return p;
  };
  return [Math.round(f(hh + 1 / 3) * 255), Math.round(f(hh) * 255), Math.round(f(hh - 1 / 3) * 255)];
}

const VARIANT_SHIFT = [[0, 0], [9, 0.02], [-8, 0], [0, 0.05]];

/** 依花色把精靈像素做細微色相／亮度位移；輪廓黑、眼白等低彩度像素不動。回傳新陣列。 */
export function tintPixels(data, variant) {
  const out = new Uint8ClampedArray(data);
  const v = normalizeSpriteVariant(variant);
  if (v === 0) return out;
  if (v >= RARE_SPRITE_BASE) return rarePixels(out, v - RARE_SPRITE_BASE);
  const [dh, dl] = VARIANT_SHIFT[v];
  for (let i = 0; i < out.length; i += 4) {
    if (out[i + 3] === 0) continue;
    const [h, s, l] = rgbToHsl(out[i], out[i + 1], out[i + 2]);
    if (s < 0.18 || l < 0.12 || l > 0.94) continue;
    const [r, g, b] = hslToRgb(h + dh, s, Math.min(0.92, l + dl));
    out[i] = r;
    out[i + 1] = g;
    out[i + 2] = b;
  }
  return out;
}

/**
 * #1440 階段／死亡外觀（在花色之後套）：
 *  - pale：幼魚，彩度降低、整體偏亮；
 *  - dark：長老魚，變暗一點並加幾顆深色小斑點（位置由座標雜湊決定，每個精靈固定）；
 *  - ghost：翻白肚時的灰白色。
 * 輪廓（很暗的像素）與眼白（很亮低彩度）盡量不動。回傳新陣列。
 */
export function lookPixels(data, look, width) {
  const out = new Uint8ClampedArray(data);
  if (look !== 'pale' && look !== 'dark' && look !== 'ghost') return out;
  const w = Math.max(1, Math.floor(Number(width) || 1));
  for (let i = 0; i < out.length; i += 4) {
    if (out[i + 3] === 0) continue;
    const [h, s, l] = rgbToHsl(out[i], out[i + 1], out[i + 2]);
    if (l < 0.12) continue;
    let rgb;
    if (look === 'pale') {
      if (s < 0.1 && l > 0.9) continue;
      rgb = hslToRgb(h, s * 0.5, l + (1 - l) * 0.3);
    } else if (look === 'ghost') {
      rgb = hslToRgb(h, s * 0.15, Math.min(0.92, 0.42 + l * 0.5));
    } else {
      if (s < 0.1 && l > 0.9) continue;
      const px = (i / 4) % w;
      const py = Math.floor(i / 4 / w);
      const spot = ((px * 7 + py * 13 + px * py) % 11) === 0 && l > 0.2 && l < 0.85;
      rgb = hslToRgb(h, s * 0.8, spot ? l * 0.5 : l * 0.76);
    }
    out[i] = rgb[0];
    out[i + 1] = rgb[1];
    out[i + 2] = rgb[2];
  }
  return out;
}

/** 稀有色違的調色：0 黑雪（彩色轉炭黑、白紋保留）、1 冰藍半透明、2 金鱗。輪廓與眼睛不動。 */
function rarePixels(out, idx) {
  for (let i = 0; i < out.length; i += 4) {
    if (out[i + 3] === 0) continue;
    const [h, s, l] = rgbToHsl(out[i], out[i + 1], out[i + 2]);
    if (l < 0.12) continue;
    let rgb;
    if (idx === 0) {
      if (s < 0.18 || l > 0.94) continue;
      rgb = hslToRgb(220, 0.12, 0.13 + l * 0.18);
    } else if (idx === 1) {
      rgb = hslToRgb(192, s < 0.18 ? 0.25 : Math.min(0.75, s * 0.8), Math.min(0.9, 0.55 + l * 0.38));
      out[i + 3] = Math.min(out[i + 3], 205);
    } else {
      if (s < 0.18 && l > 0.85) continue;
      rgb = hslToRgb(44 + (h % 12), Math.max(0.82, s), Math.min(0.78, l + 0.06));
    }
    out[i] = rgb[0];
    out[i + 1] = rgb[1];
    out[i + 2] = rgb[2];
  }
  return out;
}

function applyLook(obj, c) {
  obj.uid = c.id;
  obj.species = c.species;
  obj.generation = c.generation;
  obj.stage = c.stage;
  obj.shiny = c.shiny;
  obj.visitor = c.visitor;
  obj.variant = spriteVariantOf(c.variantSeed);
  obj.variantSeed = c.variantSeed;
  obj.rare = rareVariantOf(c.variantSeed);
  obj.bornAt = c.bornAt;
  obj.lifespanHours = c.lifespanHours;
  obj.look = STAGE_LOOK[c.stage] || null;
  obj.speedMul = c.visitor ? 1 : (STAGE_SPEED[c.stage] || 1);
  obj.caption = creatureCaption(obj);
  obj.scale = stageScale(c.stage);
}

// ---------------------------------------------------------------- #1440 死亡：翻白肚、浮上水面、變骨頭

/** 上浮、下沉速度（像素／秒）與翻身時間（秒）。 */
export const CORPSE_RISE = 7;
export const CORPSE_SINK = 10;
export const CORPSE_FLIP_S = 1.2;

function hashId(id) {
  let h = 2166136261;
  for (let i = 0; i < String(id).length; i++) h = Math.imul(h ^ String(id).charCodeAt(i), 16777619) >>> 0;
  return h >>> 0;
}

function corpseSize(c) {
  const info = speciesInfo(c.species);
  if (info && info.habitat === 'bottom') return c.species === 'crab' ? CRAB_SIZE : SHRIMP_SIZE;
  if (c.species === 'jelly') return JELLY_SIZE;
  return FISH_SPECS[c.species] || { w: 10, h: 6 };
}

function boneRestY(state, corpse) {
  return state.layout.sandTop + 2 + (hashId(corpse.uid) % 4);
}

function corpseFromLive(state, c, obj, habitat) {
  const size = corpseSize(c);
  const sc = stageScale(c.stage);
  let x;
  let y;
  if (habitat === 'bottom') {
    x = obj.x + size.w / 2;
    y = shrimpGround(state, obj) - size.h / 2;
  } else if (habitat === 'jelly') {
    x = obj.cx;
    y = obj.cy + JELLY_SIZE.h / 2;
  } else {
    x = obj.cx;
    y = obj.cy;
  }
  return { x, y, dir: obj.dir >= 0 ? 1 : -1, size, sc };
}

function makeCorpse(state, c, live, habitat) {
  const L = state.layout;
  const h = hashId(c.id);
  const base = live ? corpseFromLive(state, c, live, habitat) : null;
  const size = base ? base.size : corpseSize(c);
  const sc = base ? base.sc : stageScale(c.stage);
  const corpse = {
    uid: c.id,
    species: c.species,
    kind: c.species,
    habitat: habitat || (speciesInfo(c.species) || {}).habitat || 'fish',
    phase: c.phase,
    stage: c.stage,
    generation: c.generation,
    variant: spriteVariantOf(c.variantSeed),
    variantSeed: c.variantSeed,
    scale: sc,
    size,
    dir: base ? base.dir : ((h & 1) ? 1 : -1),
    x: base ? base.x : 12 + (h % 1000) / 1000 * Math.max(1, L.width - 24),
    y: 0,
    flip: base ? 0 : 1,
    t: 0
  };
  if (base) corpse.y = base.y;
  else if (c.phase === 'bones') corpse.y = boneRestY(state, corpse);
  else if (c.phase === 'surface') corpse.y = L.surface + 3;
  else corpse.y = L.swimTop + ((h >>> 8) % 1000) / 1000 * Math.max(4, L.swimBottom - L.swimTop - 12);
  corpse.caption = creatureCaption(corpse);
  return corpse;
}

/** 推進死亡動畫：翻白肚 → 上浮 → 水面微晃 → 骨頭下沉 → 躺在沙上。階段由伺服器決定。 */
export function stepCorpses(state, dt) {
  if (!state || !Array.isArray(state.corpses) || !state.layout) return;
  const L = state.layout;
  for (const c of state.corpses) {
    c.t += dt;
    if (c.phase === 'dying') {
      c.flip = Math.min(1, c.flip + dt / CORPSE_FLIP_S);
      const top = L.surface + 3;
      if (c.y > top) c.y = Math.max(top, c.y - CORPSE_RISE * dt);
      c.x += Math.sin(c.t * 0.8 + (hashId(c.uid) % 7)) * 1.2 * dt;
    } else if (c.phase === 'surface') {
      c.flip = 1;
      const top = L.surface + 3;
      if (c.y > top + 1) c.y = Math.max(top, c.y - CORPSE_RISE * dt);
    } else {
      c.flip = 1;
      const rest = boneRestY(state, c);
      if (c.y < rest) c.y = Math.min(rest, c.y + CORPSE_SINK * dt);
    }
    c.x = Math.max(4, Math.min(L.width - 4, c.x));
  }
}

/** 水面停留時的輕微上下晃動（像素）；其他階段 0。 */
export function corpseBob(c, t) {
  return c && c.phase === 'surface' ? Math.round(Math.sin(t * 1.3 + (hashId(c.uid) % 5)) * 0.9) : 0;
}

/** 骨頭的像素寬度（依物種與體型）。 */
export function boneWidth(c) {
  const w = c && c.size ? c.size.w : 10;
  return Math.max(7, Math.min(22, Math.round(w * (c && c.scale > 0 ? c.scale : 1) * 0.95)));
}

export const BONE_COLOR = '#ece6d2';
export const BONE_SHADE = '#9a927a';
export const BONE_EYE = '#3a362c';

/**
 * 畫一副像素魚骨（頭骨、脊椎、肋骨、尾鰭），cx、cy 是中心，dir 為頭朝向（1 右、-1 左）。
 * 回傳畫了幾個像素矩形（便於測試）。
 */
export function drawBones(ctx, cx, cy, width, dir) {
  const d = dir < 0 ? -1 : 1;
  const w = Math.max(7, Math.round(width));
  const x0 = Math.round(cx - w / 2);
  const y = Math.round(cy);
  let n = 0;
  const px = (color, gx, gy, gw, gh) => {
    // gx 以「尾→頭」為正；dir 為 -1 時鏡射
    const rx = d > 0 ? x0 + gx : x0 + w - gx - gw;
    ctx.fillStyle = color;
    ctx.fillRect(rx, y + gy, gw, gh);
    n++;
  };
  // 陰影
  px(BONE_SHADE, 1, 2, w - 2, 1);
  // 脊椎
  px(BONE_COLOR, 3, 0, w - 7, 1);
  // 肋骨：每隔一格上下各一格
  for (let i = 4; i < w - 4; i += 2) {
    px(BONE_COLOR, i, -1, 1, 1);
    px(BONE_COLOR, i, 1, 1, 1);
  }
  // 頭骨 3×3，眼洞
  px(BONE_COLOR, w - 4, -1, 3, 3);
  px(BONE_EYE, w - 3, 0, 1, 1);
  px(BONE_COLOR, w - 1, 0, 1, 1);
  // 尾鰭分叉
  px(BONE_COLOR, 0, -1, 1, 1);
  px(BONE_COLOR, 1, 0, 1, 1);
  px(BONE_COLOR, 0, 1, 1, 1);
  px(BONE_COLOR, 2, 0, 1, 1);
  return n;
}

function randomSwimPoint(state, kind) {
  const L = state.layout;
  const r = state.rng;
  const spec = FISH_SPECS[kind];
  const pad = spec ? spec.w : 10;
  const x = pad + r() * Math.max(1, L.width - pad * 2);
  let y = L.swimTop + 6 + r() * Math.max(4, L.swimBottom - L.swimTop - 12);
  if (kind === 'turtle') y = L.swimBottom - 6 - r() * 10;
  return { x, y };
}

function potMouth(state) {
  const pot = state.scene && state.scene.pot;
  if (pot) return { x: pot.cx, y: pot.cy - pot.r - 2 };
  return { x: state.layout.width / 2, y: state.layout.swimBottom - 4 };
}

function localPosition(obj, kind) {
  if (kind === 'bottom') return { x: obj.x + 4, y: 0 };
  return { x: obj.cx, y: obj.cy };
}

/**
 * 把後端的共養狀態對應到本機模擬：新的生物加進來（第一次載入散布在缸內，
 * 之後新放的從陶罐口游出來）、不見的化成金色氣泡（稀客則冒一般氣泡回家）、
 * 其餘更新世代、階段、閃亮與花色。回傳 { added, removed, updated } 的 id 清單。
 */
export function applyTankToAquarium(state, tank) {
  const result = { added: [], removed: [], updated: [] };
  if (!state || !state.layout || !tank || !Array.isArray(tank.creatures)) return result;
  const first = !state.tankApplied;
  if (first) {
    state.fish = [];
    state.shrimp = [];
    state.jellies = [];
    state.jelly = null;
  }
  if (!Array.isArray(state.jellies)) state.jellies = state.jelly ? [state.jelly] : [];
  if (!Array.isArray(state.corpses)) state.corpses = [];
  if (Number.isFinite(tank.serverNow) && tank.serverNow > 0) state.tankSkew = tank.serverNow - Date.now();
  const want = new Map(tank.creatures.filter((c) => !c.phase).map((c) => [c.id, c]));
  const dead = new Map(tank.creatures.filter((c) => c.phase).map((c) => [c.id, c]));

  const dropMissing = (list, habitat) => {
    for (let i = list.length - 1; i >= 0; i--) {
      const obj = list[i];
      if (obj.uid && want.has(obj.uid)) continue;
      list.splice(i, 1);
      if (!obj.uid) continue;
      result.removed.push(obj.uid);
      const d = dead.get(obj.uid);
      if (d) {
        // #1440 老死：留下遺體，翻白肚往上浮
        state.corpses.push(makeCorpse(state, d, obj, habitat));
        continue;
      }
      const p = localPosition(obj, habitat);
      const y = habitat === 'bottom' ? shrimpGround(state, obj) - 3 : p.y;
      if (obj.visitor) {
        for (let k = 0; k < 4; k++) spawnBubble(state, p.x + (k - 1.5) * 2, y - 1, k % 2);
      } else {
        spawnGoldBubbles(state, p.x, y);
      }
    }
  };
  dropMissing(state.fish, 'fish');
  dropMissing(state.shrimp, 'bottom');
  dropMissing(state.jellies, 'jelly');

  const have = new Map();
  for (const f of state.fish) if (f.uid) have.set(f.uid, f);
  for (const s of state.shrimp) if (s.uid) have.set(s.uid, s);
  for (const j of state.jellies) if (j.uid) have.set(j.uid, j);

  // 遺體：伺服器還記得的更新階段，沒了就消失
  const keptCorpses = [];
  for (const k of state.corpses) {
    const d = dead.get(k.uid);
    if (!d) continue;
    if (d.phase !== k.phase) {
      k.phase = d.phase;
      result.updated.push(k.uid);
    }
    k.stage = d.stage;
    keptCorpses.push(k);
  }
  state.corpses = keptCorpses;
  const haveCorpse = new Set(state.corpses.map((k) => k.uid));

  const mouth = potMouth(state);
  for (const c of tank.creatures) {
    if (c.phase) {
      if (!haveCorpse.has(c.id)) {
        state.corpses.push(makeCorpse(state, c, null, null));
        haveCorpse.add(c.id);
        result.added.push(c.id);
      }
      continue;
    }
    const existing = have.get(c.id);
    if (existing) {
      const before = existing.stage + (existing.shiny ? '*' : '') + existing.generation;
      applyLook(existing, c);
      if (before !== existing.stage + (existing.shiny ? '*' : '') + existing.generation) result.updated.push(c.id);
      continue;
    }
    const info = speciesInfo(c.species);
    let obj = null;
    if (info.habitat === 'bottom') {
      const x = first ? 8 + state.rng() * Math.max(1, state.layout.width - 24) : mouth.x - 4;
      obj = createCritter(state, c.species, x);
      state.shrimp.push(obj);
    } else if (info.habitat === 'jelly') {
      if (state.jellies.length >= MAX_JELLIES) continue;
      const p = first ? randomSwimPoint(state, 'jelly') : { x: mouth.x, y: mouth.y - JELLY_SIZE.h };
      obj = createJelly(state, p.x, first ? null : p.y);
      if (first && state.jellies.length > 0) obj.cy += 10 * state.jellies.length;
      state.jellies.push(obj);
    } else {
      const p = first ? randomSwimPoint(state, c.species) : mouth;
      obj = createFish(state, c.species, p.x, p.y, -1);
      if (!obj) continue;
      state.fish.push(obj);
    }
    applyLook(obj, c);
    result.added.push(c.id);
    if (!first) {
      const p = info.habitat === 'bottom' ? { x: obj.x + 4, y: shrimpGround(state, obj) - 4 } : { x: obj.cx, y: obj.cy };
      for (let k = 0; k < 5; k++) spawnBubble(state, p.x + (k - 2) * 1.5, p.y - 1, k % 3);
      spawnHearts(state, p.x, p.y - 3, 2);
    }
  }
  // 燈魚維持小魚群隊形
  let slot = 0;
  for (const f of state.fish) {
    if (f.kind === 'tetra') f.slot = slot++;
  }
  state.jelly = state.jellies[0] || null;
  state.tankApplied = true;
  state.tank = tank;
  return result;
}

/** 長老閃亮魚偶爾冒一點小星光（純視覺，不影響模擬決定性以外的東西）。順便刷新吃飽標籤。 */
export function stepRaisingFx(state, dt) {
  if (!state || !state.tankApplied) return;
  const now = tankNowMs(state);
  for (const list of [state.fish, state.shrimp, state.jellies, state.corpses]) {
    if (!list) continue;
    for (const o of list) {
      if (o && (o.uid || o.species)) o.caption = creatureCaption(o, now);
    }
  }
  stepCorpses(state, dt);
  state.shinyTimer = (state.shinyTimer || 0) + dt;
  if (state.shinyTimer < 0.7) return;
  state.shinyTimer = 0;
  for (const f of state.fish) {
    // #1300 稀有色違也會偶爾冒細微閃光，比閃亮長老低調
    if (!f.shiny && !f.rare) continue;
    if (state.rng() < (f.shiny ? 0.45 : 0.28)) {
      const spec = FISH_SPECS[f.kind];
      const w = spec ? spec.w * (f.scale || 1) : 10;
      state.sparkles.push({ x: f.cx + (state.rng() - 0.5) * w, y: f.cy - 2 - state.rng() * 4, age: 0, life: 0.5 });
    }
  }
}

/** 找出畫布座標下的共養生物（魚、蝦蟹、水母）；沒有回傳 null。 */
export function hitCreature(state, x, y) {
  if (!state || !state.tankApplied) return null;
  const fish = hitFish(state, x, y);
  if (fish && fish.uid) return fish;
  for (const k of state.corpses || []) {
    const w = k.phase === 'bones' ? boneWidth(k) : k.size.w * k.scale;
    const h = k.phase === 'bones' ? 5 : k.size.h * k.scale;
    if (Math.abs(x - k.x) <= w / 2 + 2 && Math.abs(y - k.y) <= h / 2 + 2) return k;
  }
  for (const s of state.shrimp || []) {
    if (!s.uid) continue;
    const size = critterSize(s);
    const sc = s.scale || 1;
    const ground = shrimpGround(state, s);
    const top = ground - size.h * sc + (s.hop || 0) - 2;
    if (x >= s.x - 2 && x <= s.x + size.w * sc + 2 && y >= top && y <= ground + 2) return s;
  }
  for (const j of state.jellies || []) {
    if (!j.uid) continue;
    const sc = j.scale || 1;
    if (Math.abs(x - j.cx) <= JELLY_SIZE.w * sc / 2 + 2 && y >= j.cy - 3 && y <= j.cy + JELLY_SIZE.h * sc) return j;
  }
  return null;
}

/** GET /api/aquarium/state；失敗回 null。 */
export async function fetchTankState(fetchFn) {
  if (typeof fetchFn !== 'function') return null;
  try {
    const res = await fetchFn(STATE_PATH, { headers: { Accept: 'application/json' }, cache: 'no-store' });
    if (!res || !res.ok || typeof res.json !== 'function') return null;
    return parseTankState(await res.json());
  } catch (_e) {
    return null;
  }
}

/** POST /api/aquarium/fish；回傳 { ok, id, status, message, tank }。 */
export async function releaseFish(fetchFn, species, clientId) {
  if (typeof fetchFn !== 'function') return { ok: false, status: 0, message: '目前連不上魚缸', tank: null };
  try {
    const res = await fetchFn(FISH_PATH, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify(clientId ? { species, clientId } : { species })
    });
    let body = null;
    try { body = res && typeof res.json === 'function' ? await res.json() : null; } catch (_e) { body = null; }
    const ok = !!(res && res.ok && body && body.success);
    return {
      ok,
      id: ok && typeof body.id === 'string' ? body.id : null,
      status: res ? res.status : 0,
      message: body && typeof body.message === 'string' ? body.message : (ok ? '' : '放魚失敗，等等再試'),
      tank: ok && body.state ? parseTankState(body.state) : null
    };
  } catch (_e) {
    return { ok: false, status: 0, message: '目前連不上魚缸', tank: null };
  }
}

function setPressed(el, on) {
  if (el && typeof el.setAttribute === 'function') el.setAttribute('aria-pressed', on ? 'true' : 'false');
}

/**
 * 角落收合的迷你選單。預設收合；點開後選飼料、放魚。
 * 選項：doc、win、onFood(food)、onRelease(species)。
 */
export function mountRaisingPanel(opts) {
  const o = opts || {};
  const doc = o.doc;
  if (!doc || typeof doc.querySelector !== 'function') return null;
  const root = doc.querySelector('[data-aquarium-raise]');
  const toggle = doc.querySelector('[data-aquarium-raise-toggle]');
  const panel = doc.querySelector('[data-aquarium-raise-panel]');
  if (!root || !toggle || !panel) return null;
  const countEl = doc.querySelector('[data-aquarium-release-count]');
  const listEl = doc.querySelector('[data-aquarium-release-list]');
  const msgEl = doc.querySelector('[data-aquarium-raise-msg]');
  const foodBtns = typeof doc.querySelectorAll === 'function' ? Array.from(doc.querySelectorAll('[data-aquarium-food]')) : [];
  let tank = null;
  let food = normalizeFoodType(o.food);
  let busy = false;
  let open = false;
  const speciesBtns = new Map();

  const stop = (ev) => { if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation(); };
  root.addEventListener('pointerdown', stop);
  root.addEventListener('click', stop);

  function renderFood() {
    for (const b of foodBtns) {
      const id = b.getAttribute ? b.getAttribute('data-aquarium-food') : b.dataset && b.dataset.aquariumFood;
      setPressed(b, id === food);
    }
  }

  function ensureSpeciesButtons() {
    if (!listEl || speciesBtns.size || typeof doc.createElement !== 'function') return;
    for (const s of SPECIES) {
      const b = doc.createElement('button');
      b.type = 'button';
      b.className = 'aq-raise-fish';
      if (typeof b.setAttribute === 'function') b.setAttribute('data-aquarium-release', s.id);
      b.textContent = s.label;
      b.addEventListener('click', (ev) => {
        stop(ev);
        if (b.disabled || busy) return;
        if (typeof o.onRelease === 'function') o.onRelease(s.id);
      });
      listEl.appendChild(b);
      speciesBtns.set(s.id, b);
    }
  }

  function renderRelease() {
    ensureSpeciesButtons();
    const menu = releaseMenuState(tank, { busy });
    if (countEl) countEl.textContent = menu.ready ? menu.text : '— / ' + menu.cap;
    for (const opt of menu.options) {
      const b = speciesBtns.get(opt.id);
      if (!b) continue;
      b.disabled = opt.disabled;
      let title = '放一隻第 ' + opt.generation + ' 代' + opt.label + '幼魚';
      if (opt.reason === 'full') title = '魚缸滿了';
      else if (opt.reason === 'species') title = opt.label + '已經夠多了';
      else if (opt.reason === 'offline') title = '連上魚缸後就能放魚';
      b.title = title;
      if (typeof b.setAttribute === 'function') b.setAttribute('aria-label', title);
    }
    return menu;
  }

  function setOpen(next) {
    open = !!next;
    panel.hidden = !open;
    toggle.setAttribute('aria-expanded', open ? 'true' : 'false');
    if (root.classList) {
      if (open) root.classList.add('is-open');
      else root.classList.remove('is-open');
    }
    if (open) renderRelease();
  }

  function onToggle(ev) {
    stop(ev);
    setOpen(!open);
  }
  toggle.addEventListener('click', onToggle);

  const foodHandlers = [];
  for (const b of foodBtns) {
    const h = (ev) => {
      stop(ev);
      const id = b.getAttribute ? b.getAttribute('data-aquarium-food') : null;
      food = normalizeFoodType(id);
      renderFood();
      if (typeof o.onFood === 'function') o.onFood(food);
    };
    b.addEventListener('click', h);
    foodHandlers.push([b, h]);
  }

  function onKey(ev) {
    if (open && ev && ev.key === 'Escape') setOpen(false);
  }
  if (typeof doc.addEventListener === 'function') doc.addEventListener('keydown', onKey);

  let msgTimer = 0;
  function showMessage(text) {
    if (!msgEl) return;
    msgEl.textContent = text || '';
    msgEl.hidden = !text;
    const win = o.win;
    if (win && typeof win.clearTimeout === 'function' && msgTimer) win.clearTimeout(msgTimer);
    if (text && win && typeof win.setTimeout === 'function') {
      msgTimer = win.setTimeout(() => { msgEl.hidden = true; msgEl.textContent = ''; }, TOAST_MS);
    }
  }

  renderFood();
  renderRelease();
  setOpen(false);

  return {
    isOpen: () => open,
    open: () => setOpen(true),
    close: () => setOpen(false),
    getFood: () => food,
    setFood(next) { food = normalizeFoodType(next); renderFood(); },
    setTank(next) { tank = next || null; return renderRelease(); },
    setBusy(next) { busy = !!next; renderRelease(); },
    menu: () => releaseMenuState(tank, { busy }),
    showMessage,
    destroy() {
      toggle.removeEventListener('click', onToggle);
      for (const [b, h] of foodHandlers) b.removeEventListener('click', h);
      root.removeEventListener('pointerdown', stop);
      root.removeEventListener('click', stop);
      if (typeof doc.removeEventListener === 'function') doc.removeEventListener('keydown', onKey);
    }
  };
}

/** 一行輕量提示（例如「第 2 代小丑魚去大海旅行了」），幾秒後淡出，依序播放。 */
export function mountToast(opts) {
  const o = opts || {};
  const doc = o.doc;
  const win = o.win;
  const el = doc && typeof doc.querySelector === 'function' ? doc.querySelector('[data-aquarium-toast]') : null;
  if (!el) return { show() {}, destroy() {} };
  const queue = [];
  let timer = 0;
  function next() {
    timer = 0;
    const text = queue.shift();
    if (!text) {
      el.hidden = true;
      el.textContent = '';
      return;
    }
    el.textContent = text;
    el.hidden = false;
    if (win && typeof win.setTimeout === 'function') timer = win.setTimeout(next, o.ms || TOAST_MS);
  }
  return {
    show(text) {
      if (!text) return;
      if (queue.length >= 4) queue.shift();
      queue.push(String(text).slice(0, 60));
      if (!timer) next();
    },
    destroy() {
      if (timer && win && typeof win.clearTimeout === 'function') win.clearTimeout(timer);
      timer = 0;
    }
  };
}

export default {
  SPECIES, FOODS, parseTankState, releaseMenuState, foodMenuState, creatureCaption, stageScale,
  applyTankToAquarium, hitCreature, tintPixels, lookPixels, stepCorpses, drawBones, remainingLabel, mountRaisingPanel, mountToast,
  CLEAR_AT, waterText, murkAlpha, fillMurk
};
