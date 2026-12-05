/**
 * #1338 生物像素後製（純函式，可在 node 測試）：
 * 在原本手繪的像素格上補「背暗腹亮」的明暗、統一的深色外框、上緣亮邊、眼睛反光，
 * 並整體往同一組冷色調靠；再用擺尾位移把兩格動畫擴成四格。
 * 這些都在載入時「一次性」做完、快取成 sprite，繪製時不再逐格計算。
 */

function hexToRgb(hex) {
  const h = String(hex).replace('#', '');
  return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
}
function toHex(c) {
  const v = (n) => Math.max(0, Math.min(255, Math.round(n))).toString(16).padStart(2, '0');
  return '#' + v(c[0]) + v(c[1]) + v(c[2]);
}
function saturate(c, k) {
  const l = c[0] * 0.3 + c[1] * 0.59 + c[2] * 0.11;
  return [l + (c[0] - l) * k, l + (c[1] - l) * k, l + (c[2] - l) * k];
}
function mix(a, b, t) { return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t]; }

/** 統一色調：所有生物往這組冷色靠一點點，整體才不會各畫各的。 */
export const UNIFY_TINT = Object.freeze([92, 128, 168]);
export const UNIFY_AMOUNT = 0.04;
/** #1338b 近處的魚要鮮豔：先把飽和度拉高一點，再上明暗。 */
export const VIVID = 1.18;
export const OUTLINE_COLOR = Object.freeze([8, 14, 28]);

/** 每種生物「面向右」時的眼睛位置（格座標）。 */
export const EYES = Object.freeze({
  clown: [14, 3], tang: [12, 5], tetra: [8, 1], shrimp: [6, 2], puffer: [11, 5],
  angelfish: [10, 7], turtle: [16, 4], seahorse: [6, 2]
});

/** 有尾巴、適合做四格擺尾的魚（尾巴在左側）；值＝尾巴寬度（格）。 */
export const TAIL_COLUMNS = Object.freeze({ clown: 4, tang: 4, tetra: 3, puffer: 3, angelfish: 3 });

export const CREATURE_KINDS = Object.freeze([
  'clown', 'tang', 'tetra', 'shrimp', 'puffer', 'angelfish', 'turtle', 'seahorse', 'crab', 'hermit', 'snail'
]);

function inMask(grid, x, y) {
  return y >= 0 && y < grid.length && x >= 0 && x < grid[0].length && !!grid[y][x];
}
function isEdge(grid, x, y) {
  return inMask(grid, x, y) && (!inMask(grid, x - 1, y) || !inMask(grid, x + 1, y) || !inMask(grid, x, y - 1) || !inMask(grid, x, y + 1));
}

/** 回傳加上明暗、外框、亮邊、眼睛反光的新格（不改動輸入）。 */
export function shadeGrid(grid, opts) {
  const o = opts || {};
  const h = grid.length;
  const w = grid[0].length;
  const out = grid.map((row) => row.slice());
  const eye = o.eye || null;
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      const src = grid[y][x];
      if (!src) continue;
      let c = saturate(hexToRgb(src), VIVID);
      const edge = isEdge(grid, x, y);
      const t = (y + 0.5) / h;
      if (!edge) {
        // 背暗腹亮：背上明顯壓暗，肚子打亮偏暖白
        if (t < 0.46) c = mix(c, [0, 8, 30], ((0.46 - t) / 0.46) * 0.36);
        else if (t > 0.58) c = mix(c, [255, 248, 228], ((t - 0.58) / 0.42) * 0.3);
        // 上緣 1px 亮邊（rim light）：正上方是外框的那一格
        if (isEdge(grid, x, y - 1) && !inMask(grid, x, y - 2)) c = mix(c, [255, 255, 255], 0.5);
        // 下緣內側稍微壓暗，讓輪廓更扎實
        else if (isEdge(grid, x, y + 1) && !inMask(grid, x, y + 2)) c = mix(c, [0, 8, 30], 0.18);
      } else {
        c = mix(c, OUTLINE_COLOR, 0.82);
      }
      c = mix(c, UNIFY_TINT, UNIFY_AMOUNT);
      out[y][x] = toHex(c);
    }
  }
  if (eye) {
    const [ex, ey] = eye;
    // 眼睛反光：眼珠上方（或前方）那格改成亮白點
    const spots = [[ex, ey - 1], [ex - 1, ey]];
    for (const [sx, sy] of spots) {
      if (inMask(grid, sx, sy) && !isEdge(grid, sx, sy) && (sx !== ex || sy !== ey)) {
        out[sy][sx] = '#ffffff';
        break;
      }
    }
  }
  return out;
}

/** 擺尾：把尾巴區的每一欄上下位移（越靠尾端位移越大）。 */
export function shearTail(grid, tailW, dy) {
  const h = grid.length;
  const w = grid[0].length;
  const out = grid.map((row) => row.map(() => null));
  for (let x = 0; x < w; x++) {
    const k = x < tailW ? Math.round(dy * ((tailW - x) / tailW) * 2.2) : 0;
    for (let y = 0; y < h; y++) {
      const c = grid[y][x];
      if (!c) continue;
      const ny = y + k;
      if (ny >= 0 && ny < h) out[ny][x] = c;
    }
  }
  return out;
}

/** 一種生物的所有動畫格（已加明暗）。魚類 4 格擺尾，其他維持原本 2 格。 */
export function creatureFrames(kind, gridFn) {
  const eye = EYES[kind] || null;
  const f0 = gridFn(kind, 0);
  const f1 = gridFn(kind, 1);
  const tailW = TAIL_COLUMNS[kind];
  const raw = tailW ? [f0, shearTail(f0, tailW, 1), f1, shearTail(f1, tailW, -1)] : [f0, f1];
  return raw.map((g) => shadeGrid(g, { eye }));
}

/** 遠處的生物：往水色（偏藍的霧）混一點，k=0..1。直接處理 RGBA 緩衝。 */
export function fogPixels(data, k, fog) {
  const f = fog || [30, 84, 140];
  const out = new Uint8ClampedArray(data.length);
  for (let i = 0; i < data.length; i += 4) {
    out[i + 3] = data[i + 3];
    if (!data[i + 3]) continue;
    out[i] = data[i] + (f[0] - data[i]) * k;
    out[i + 1] = data[i + 1] + (f[1] - data[i + 1]) * k;
    out[i + 2] = data[i + 2] + (f[2] - data[i + 2]) * k;
  }
  return out;
}

/** 景深等級：每隻生物依雜湊分到 0=近（清楚）、1=中、2=遠（偏藍帶霧、略小）。 */
export const DEPTH_LEVELS = Object.freeze([
  Object.freeze({ fog: 0, scale: 1.0 }),
  Object.freeze({ fog: 0.24, scale: 0.9 }),
  Object.freeze({ fog: 0.5, scale: 0.78 })
]);

export function depthLevelOf(seed) {
  const h = (Math.imul((seed | 0) ^ 0x2f1b3a5d, 0x9e3779b1) >>> 0) / 4294967296;
  return h < 0.5 ? 0 : h < 0.8 ? 1 : 2;
}
