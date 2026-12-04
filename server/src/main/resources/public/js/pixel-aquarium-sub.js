/**
 * #1293 可駕駛的 2D 迷你黃色像素潛水艇。
 * - 平常停在左下沙地旁，輕輕上下晃；沒人開一陣子會慢慢開回停泊點。
 * - 方向鍵／WASD 駕駛（點一下潛水艇或直接按鍵即可），放開後帶水阻滑行減速。
 * - 手機：按住潛水艇拖著走，艇會跟著手指開，放手後滑行。
 * - 移動時螺旋槳轉、尾巴吐小氣泡，艇頭打出像素點陣探照燈（夜晚更亮）。
 * - 魚的閃避／輕碰冒泡由 pixel-aquarium-dodge.js 處理；這裡補「好奇轉頭」與「河豚鼓起來」。
 * 只在本機，不同步給其他訪客，也不寫入任何共養數值。
 */
import { setSubmarine } from './pixel-aquarium-dodge.js';
import { PUFF_TIME } from './pixel-aquarium-sim.js';

export const SUB_W = 22;
export const SUB_H = 13;
export const SUB_ACCEL = 70;
export const SUB_MAX_SPEED = 42;
export const SUB_DRAG = 1.6;
export const SUB_IDLE_RETURN = 20;
export const SUB_PARK_SPEED = 9;
export const SUB_BEAM_LEN = 46;
export const SUB_PUFF_RADIUS = 26;
export const SUB_PUFF_COOLDOWN = 4;
export const SUB_CURIOUS_RADIUS = 60;
export const SUB_TOUCH_SLOP = 8;

export function subParkSpot(layout) {
  return { x: Math.round(layout.width * 0.13), y: layout.sandTop - Math.ceil(SUB_H / 2) - 2 };
}

export function createSub(layout) {
  const p = subParkSpot(layout);
  return {
    x: p.x, y: p.y, vx: 0, vy: 0, dir: 1,
    prop: 0, bubbleCd: 0, idle: SUB_IDLE_RETURN + 1, beam: 0, bob: 0,
    driving: false, target: null
  };
}

function clamp(v, lo, hi) {
  return v < lo ? lo : v > hi ? hi : v;
}

/**
 * 方向鍵／WASD → 軸向；回傳 null 代表不是駕駛鍵。
 * 優先看實體按鍵 code（KeyW／ArrowUp…），中文注音等輸入法開著時 key 會變成注音字元或 Process，
 * code 不受影響；沒有 code 才退回 key。
 */
export function keyAxis(codeOrKey, key) {
  const fromCode = axisOf(String(codeOrKey || ''));
  if (fromCode) return fromCode;
  const k = key === undefined ? String(codeOrKey || '') : String(key || '');
  switch (k.toLowerCase()) {
    case 'arrowup': case 'w': return 'up';
    case 'arrowdown': case 's': return 'down';
    case 'arrowleft': case 'a': return 'left';
    case 'arrowright': case 'd': return 'right';
    default: return null;
  }
}

function axisOf(code) {
  switch (code) {
    case 'ArrowUp': case 'KeyW': return 'up';
    case 'ArrowDown': case 'KeyS': return 'down';
    case 'ArrowLeft': case 'KeyA': return 'left';
    case 'ArrowRight': case 'KeyD': return 'right';
    default: return null;
  }
}

export function createSubInput() {
  return { up: false, down: false, left: false, right: false, target: null };
}

export function inputVector(input) {
  if (!input) return { x: 0, y: 0, active: false };
  let x = (input.right ? 1 : 0) - (input.left ? 1 : 0);
  let y = (input.down ? 1 : 0) - (input.up ? 1 : 0);
  if (x || y) {
    const n = Math.hypot(x, y);
    return { x: x / n, y: y / n, active: true };
  }
  return { x: 0, y: 0, active: false };
}

/** 點中潛水艇（觸控給比較寬的範圍）。 */
export function hitSub(sub, x, y, touch) {
  if (!sub) return false;
  const pad = touch ? 8 : 3;
  return Math.abs(x - sub.x) <= SUB_W / 2 + pad && Math.abs(y - sub.y) <= SUB_H / 2 + pad;
}

function subBounds(layout) {
  return {
    minX: SUB_W / 2 + 1,
    maxX: layout.width - SUB_W / 2 - 1,
    minY: layout.surface + SUB_H / 2 + 3,
    maxY: layout.sandTop - SUB_H / 2 - 1
  };
}

/** 推進潛水艇一步；回傳本步是否有人在駕駛。 */
export function stepSub(state, dt, input) {
  const sub = state.sub;
  if (!sub || !(dt > 0)) return false;
  const L = state.layout;
  const b = subBounds(L);
  let ax = 0;
  let ay = 0;
  let driving = false;
  let steered = false;
  const v = inputVector(input);
  if (v.active) {
    ax = v.x * SUB_ACCEL;
    ay = v.y * SUB_ACCEL;
    driving = true;
  } else if (input && input.target) {
    const dx = input.target.x - sub.x;
    const dy = input.target.y - sub.y;
    const d = Math.hypot(dx, dy);
    // 跟手指：把速度轉向「朝手指、越近越慢」，到了就自然停住不會來回晃
    const want = Math.min(SUB_MAX_SPEED, d * 1.8);
    const k = Math.min(1, dt * 3);
    const wx = d > 0.5 ? (dx / d) * want : 0;
    const wy = d > 0.5 ? (dy / d) * want : 0;
    sub.vx += (wx - sub.vx) * k;
    sub.vy += (wy - sub.vy) * k;
    if (Math.abs(dx) > 3) ax = dx;
    driving = true;
  }
  if (driving) sub.idle = 0;
  else sub.idle += dt;
  if (!driving && sub.idle > SUB_IDLE_RETURN) {
    // 沒人開一陣子：慢慢開回停泊點
    const p = subParkSpot(L);
    const dx = p.x - sub.x;
    const dy = p.y - sub.y;
    const d = Math.hypot(dx, dy);
    steered = true;
    if (d > 1.5) {
      const want = Math.min(SUB_PARK_SPEED, d);
      sub.vx += ((dx / d) * want - sub.vx) * Math.min(1, dt * 1.5);
      sub.vy += ((dy / d) * want - sub.vy) * Math.min(1, dt * 1.5);
    } else {
      sub.vx *= 0.8;
      sub.vy *= 0.8;
    }
  }
  if (v.active) {
    sub.vx += ax * dt;
    sub.vy += ay * dt;
  }
  const drag = steered || (input && input.target && !v.active) ? 1 : Math.exp(-SUB_DRAG * dt);
  sub.vx *= drag;
  sub.vy *= drag;
  const sp = Math.hypot(sub.vx, sub.vy);
  if (sp > SUB_MAX_SPEED) {
    sub.vx = (sub.vx / sp) * SUB_MAX_SPEED;
    sub.vy = (sub.vy / sp) * SUB_MAX_SPEED;
  }
  sub.x += sub.vx * dt;
  sub.y += sub.vy * dt;
  if (sub.x < b.minX || sub.x > b.maxX) { sub.x = clamp(sub.x, b.minX, b.maxX); sub.vx *= -0.2; }
  if (sub.y < b.minY || sub.y > b.maxY) { sub.y = clamp(sub.y, b.minY, b.maxY); sub.vy *= -0.2; }
  if (Math.abs(sub.vx) > 1.2) sub.dir = sub.vx > 0 ? 1 : -1;
  else if (driving && ax) sub.dir = ax > 0 ? 1 : -1;
  const speed = Math.hypot(sub.vx, sub.vy);
  // #1338 起步噴氣：從靜止／慢速開始加速時，尾部噴一串氣泡並輕輕抖一下
  const thrust = driving && speed < SUB_MAX_SPEED * 0.9 && (Math.abs(ax) > 1 || Math.abs(ay) > 1 || !!(input && input.target));
  if (thrust && !sub.thrusting && speed < 14) {
    sub.burst = 0.3;
    if (typeof state.spawnSubBubble === 'function') {
      for (let n = 0; n < 4; n++) state.spawnSubBubble(state, sub.x - sub.dir * (SUB_W / 2 + 1 + n), sub.y + 1 + (n % 2), 1);
    }
  }
  sub.thrusting = thrust;
  if (sub.burst > 0) sub.burst = Math.max(0, sub.burst - dt);
  sub.prop += dt * (2 + speed * 0.9);
  sub.driving = driving;
  // 探照燈：有人開或還在滑行時亮，停下來慢慢收
  const want = driving || speed > 5 ? 1 : 0;
  sub.beam += (want - sub.beam) * Math.min(1, dt * (want ? 4 : 1.2));
  const reduced = !!(state.depth && state.depth.reduced);
  sub.bob = reduced || speed > 3 ? 0 : Math.sin(state.t * 1.4) * 0.6;
  sub.bubbleCd -= dt;
  if (speed > 6 && sub.bubbleCd <= 0 && typeof state.spawnSubBubble === 'function') {
    sub.bubbleCd = 0.14;
    state.spawnSubBubble(state, sub.x - sub.dir * (SUB_W / 2 + 1), sub.y + 1, speed > 20 ? 1 : 0);
  }
  setSubmarine(state, { x: sub.x, y: sub.y + sub.bob, w: SUB_W - 2, h: SUB_H - 2 });
  reactFish(state, dt, speed, PUFF_TIME);
  return driving;
}

/** 河豚被靠近會鼓起來；慢慢靠近的時候，稍遠的魚會好奇轉頭看。 */
export function reactFish(state, dt, speed, puffTime) {
  const sub = state.sub;
  if (!sub) return 0;
  let puffs = 0;
  for (const f of state.fish || []) {
    f.subPuffCd = Math.max(0, (f.subPuffCd || 0) - dt);
    const dx = f.cx - sub.x;
    const dy = f.cy - sub.y;
    const d = Math.hypot(dx, dy);
    if (f.kind === 'puffer' && d < SUB_PUFF_RADIUS + SUB_W / 2 && f.subPuffCd <= 0 && (f.puff || 0) <= 0) {
      f.puff = puffTime || 1.35;
      f.subPuffCd = SUB_PUFF_COOLDOWN;
      puffs++;
      continue;
    }
    if (speed < 6 && d > 38 && d < SUB_CURIOUS_RADIUS && Math.abs(dx) > 2) {
      // 好奇：轉頭面向潛水艇（不改目的地，只是看一眼）
      f.dir = dx > 0 ? -1 : 1;
    }
  }
  return puffs;
}

/** 依可視光線決定探照燈濃度：夜晚或夜燈模式更亮。 */
export function beamStrength(state) {
  const sub = state.sub;
  if (!sub || sub.beam <= 0.02) return 0;
  const night = (state.decorFx && state.decorFx.night) || (state.daylight && state.daylight.phase === 'night');
  return sub.beam * (night ? 0.5 : 0.2);
}

const C = {
  O: '#3a2508', Y: '#f4c430', H: '#fff08a', L: '#fffbd0', y: '#c48a1a', d: '#9a6410', k: '#7a4e0c',
  W: '#7fd8ff', w: '#f2fdff', G: '#ffd98a', g: '#ffb347', P: '#9aa0aa', p: '#5b6170', R: '#6b7280', Q: '#3e4350'
};

export const SUB_PROP_FRAMES = 4;

/**
 * 面向右的像素格（22×13）：上亮下暗的立體打光、頂緣亮邊、鉚釘、帶玻璃反光與暖光的圓窗、
 * 指揮塔與潛望鏡；frame 0–3 是螺旋槳四格。
 */
export function subGrid(frame) {
  const g = [];
  for (let y = 0; y < SUB_H; y++) g.push(new Array(SUB_W).fill('.'));
  const cx = 12.5;
  const cy = 8.4;
  const rx = 8.8;
  const ry = 4.3;
  const inside = (x, y) => ((x + 0.5 - cx) ** 2) / (rx * rx) + ((y + 0.5 - cy) ** 2) / (ry * ry) <= 1;
  for (let y = 0; y < SUB_H; y++) {
    for (let x = 0; x < SUB_W; x++) {
      if (!inside(x, y)) continue;
      const edge = !inside(x - 1, y) || !inside(x + 1, y) || !inside(x, y - 1) || !inside(x, y + 1);
      if (edge) { g[y][x] = 'O'; continue; }
      const top = !inside(x, y - 1) || !inside(x, y - 2);
      if (!inside(x, y - 1) || (top && y < 7)) g[y][x] = 'L';
      else if (y <= 6) g[y][x] = 'H';
      else if (y <= 9) g[y][x] = 'Y';
      else if (y <= 11) g[y][x] = 'y';
      else g[y][x] = 'd';
    }
  }
  // 指揮塔（帶亮邊）與潛望鏡
  for (let x = 10; x <= 15; x++) { g[3][x] = 'O'; }
  for (let x = 10; x <= 15; x++) { g[4][x] = x === 10 || x === 15 ? 'O' : (x === 11 ? 'L' : 'H'); }
  for (let x = 11; x <= 14; x++) g[5][x] = x === 11 ? 'H' : 'Y';
  g[4][12] = 'W'; g[4][13] = 'W'; g[4][11] = 'w';
  g[2][13] = 'P'; g[1][13] = 'P'; g[0][13] = 'P'; g[0][14] = 'p'; g[0][15] = 'p'; g[1][14] = 'p'; g[2][14] = 'p';
  g[3][13] = 'O';
  // 艇身鉚釘（兩排）
  for (const rx2 of [6, 8, 10, 12, 14, 16, 18, 20]) { if (g[10][rx2] === 'y' || g[10][rx2] === 'Y') g[10][rx2] = 'k'; }
  g[6][20] = 'k'; g[6][19] = g[6][19] === 'H' ? 'Y' : g[6][19];
  // 圓窗：3×3 金屬圈、玻璃、左上反光、中心暖光
  for (const wx of [8, 12, 16]) {
    g[7][wx] = 'p'; g[7][wx + 1] = 'P'; g[7][wx + 2] = 'p';
    g[8][wx] = 'P'; g[8][wx + 1] = 'G'; g[8][wx + 2] = 'w';
    g[9][wx] = 'p'; g[9][wx + 1] = 'W'; g[9][wx + 2] = 'p';
  }
  // 艇首探照燈罩
  g[8][20] = 'w'; g[8][21] = 'O'; g[9][21] = 'O';
  // 尾舵與螺旋槳（四格）
  g[8][3] = 'O'; g[8][2] = 'p'; g[7][3] = 'p'; g[9][3] = 'p';
  g[5][4] = 'p'; g[4][4] = 'O'; g[5][3] = 'O'; // 尾翼
  const bl = [
    [[5, 0], [6, 0], [10, 0], [11, 0], [7, 1], [9, 1]],
    [[6, 0], [7, 1], [8, 1], [9, 1], [10, 0], [4, 1]],
    [[7, 0], [8, 0], [9, 0], [5, 1], [11, 1], [8, 1]],
    [[6, 1], [8, 0], [10, 1], [5, 0], [11, 0], [8, 1]]
  ][((frame % 4) + 4) % 4];
  for (const [y, x] of bl) g[y + 0][x] = 'R';
  g[8][1] = 'Q'; g[8][0] = 'Q';
  return g.map((row) => row.join(''));
}

function px(ctx, color, x, y, w, h) {
  ctx.fillStyle = color;
  ctx.fillRect(x, y, w, h);
}

function gridPixels(grid, flip) {
  const data = new Uint8ClampedArray(SUB_W * SUB_H * 4);
  for (let y = 0; y < SUB_H; y++) {
    for (let x = 0; x < SUB_W; x++) {
      const ch = grid[y][flip ? SUB_W - 1 - x : x];
      if (ch === '.' || !C[ch]) continue;
      const hex = C[ch];
      const i = (y * SUB_W + x) * 4;
      data[i] = parseInt(hex.slice(1, 3), 16);
      data[i + 1] = parseInt(hex.slice(3, 5), 16);
      data[i + 2] = parseInt(hex.slice(5, 7), 16);
      data[i + 3] = 255;
    }
  }
  return data;
}

function makeCanvas(doc, w, h, data) {
  const c = doc.createElement('canvas');
  c.width = w;
  c.height = h;
  const cx = c.getContext && c.getContext('2d');
  if (!cx || !cx.putImageData || typeof ImageData === 'undefined') return null;
  cx.putImageData(new ImageData(data, w, h), 0, 0);
  return c;
}

/** 預先畫好艇身（4 格螺旋槳 × 左右）與探照燈錐，之後每幀只 drawImage。測試環境沒有 canvas 就回傳 null。 */
export function buildSubArt(doc) {
  if (!doc || typeof doc.createElement !== 'function') return null;
  const body = [];
  for (let f = 0; f < SUB_PROP_FRAMES; f++) {
    const grid = subGrid(f);
    const right = makeCanvas(doc, SUB_W, SUB_H, gridPixels(grid, false));
    const left = makeCanvas(doc, SUB_W, SUB_H, gridPixels(grid, true));
    if (!right || !left) return null;
    body.push({ right, left });
  }
  // 探照燈錐：往右、alpha 內濃外淡、外圈棋盤抖色；實際濃度用 globalAlpha 調
  const len = SUB_BEAM_LEN;
  const hh = Math.round(1 + len * 0.28) * 2 + 3;
  const mid = (hh - 1) / 2;
  const cone = new Uint8ClampedArray(len * hh * 4);
  for (let i = 0; i < len; i++) {
    const half = Math.round(1 + (i + 1) * 0.28);
    const fade = 1 - (i + 1) / len;
    for (let dy = -half; dy <= half; dy++) {
      const edge = Math.abs(dy) / Math.max(1, half);
      if (edge > 0.55 && ((i + dy) & 1)) continue;
      const o = (Math.round(mid + dy) * len + i) * 4;
      cone[o] = 255; cone[o + 1] = 246; cone[o + 2] = 200;
      cone[o + 3] = Math.round(255 * fade * (1 - edge * 0.6));
    }
  }
  const beam = makeCanvas(doc, len, hh, cone);
  if (!beam) return null;
  return { body, beam, beamMid: mid };
}

function drawSubPixels(ctx, grid, left, top, dir) {
  for (let y = 0; y < SUB_H; y++) {
    const row = grid[y];
    for (let x = 0; x < SUB_W; x++) {
      const ch = row[x];
      if (ch === '.') continue;
      const gx = dir >= 0 ? x : SUB_W - 1 - x;
      px(ctx, C[ch], left + gx, top + y, 1, 1);
    }
  }
}

/** 航行燈：左紅右綠（艇首／艇尾頂），交錯閃爍，附一圈淡淡的光暈。 */
function drawNavLights(ctx, state, left, top, dir) {
  const t = state.t || 0;
  const at = (gx) => left + (dir >= 0 ? gx : SUB_W - 1 - gx);
  const red = (t % 1.6) < 0.35;
  const green = ((t + 0.8) % 1.6) < 0.35;
  if (red) {
    ctx.globalAlpha = 0.28; px(ctx, '#ff4a4a', at(4) - 1, top + 3, 3, 3);
    ctx.globalAlpha = 1; px(ctx, '#ff3b3b', at(4), top + 4, 1, 1);
  }
  if (green) {
    ctx.globalAlpha = 0.28; px(ctx, '#4aff7a', at(19) - 1, top + 5, 3, 3);
    ctx.globalAlpha = 1; px(ctx, '#3bff6a', at(19), top + 6, 1, 1);
  }
  ctx.globalAlpha = 1;
}

export function drawSub(ctx, state) {
  const sub = state.sub;
  if (!sub) return;
  const frame = Math.floor(sub.prop * 3) % SUB_PROP_FRAMES;
  const burst = sub.burst > 0 ? Math.round(Math.sin(state.t * 90) * 1) : 0;
  const wob = (state.submarine && state.submarine.wobble > 0 ? Math.round(Math.sin(state.t * 40) * 1) : 0) + burst;
  const left = Math.round(sub.x - SUB_W / 2);
  const top = Math.round(sub.y + sub.bob - SUB_H / 2) + wob;
  ctx.globalAlpha = 1;
  if (state.subArt === undefined) {
    const doc = ctx.canvas && ctx.canvas.ownerDocument;
    state.subArt = doc ? buildSubArt(doc) : null;
  }
  const art = state.subArt;
  if (art) {
    const set = art.body[frame];
    ctx.drawImage(sub.dir >= 0 ? set.right : set.left, left, top);
  } else {
    drawSubPixels(ctx, subGrid(frame), left, top, sub.dir);
  }
  drawNavLights(ctx, state, left, top, sub.dir);
}

/** 艇頭像素點陣探照燈：越遠越淡越寬，用棋盤格抖色。 */
export function drawSubBeam(ctx, state) {
  const a = beamStrength(state);
  if (!(a > 0)) return;
  const sub = state.sub;
  const L = state.layout;
  const nx = Math.round(sub.x + sub.dir * (SUB_W / 2));
  const ny = Math.round(sub.y + sub.bob + 1);
  const art = state.subArt;
  if (art && art.beam) {
    // 預先畫好的光錐：整張貼上、不再逐點 fillRect
    const w = art.beam.width;
    const h = art.beam.height;
    ctx.save();
    ctx.beginPath();
    ctx.rect(0, L.surface + 1, L.width, L.sandTop + 2 - L.surface - 1);
    ctx.clip();
    ctx.globalAlpha = Math.min(1, a * 1.5);
    if (sub.dir >= 0) ctx.drawImage(art.beam, nx, Math.round(ny - art.beamMid));
    else {
      ctx.translate(nx, 0);
      ctx.scale(-1, 1);
      ctx.drawImage(art.beam, 0, Math.round(ny - art.beamMid));
    }
    ctx.restore();
    ctx.globalAlpha = 1;
    return;
  }
  ctx.fillStyle = '#fff6c8';
  for (let i = 1; i <= SUB_BEAM_LEN; i++) {
    const x = nx + sub.dir * i;
    if (x < 0 || x >= L.width) break;
    const half = Math.round(1 + i * 0.28);
    const fade = 1 - i / SUB_BEAM_LEN;
    for (let dy = -half; dy <= half; dy++) {
      const y = ny + dy;
      if (y <= L.surface || y >= L.sandTop + 2) continue;
      const edge = Math.abs(dy) / Math.max(1, half);
      if (edge > 0.55 && ((x + y) & 1)) continue;
      ctx.globalAlpha = a * fade * (1 - edge * 0.6);
      ctx.fillRect(x, y, 1, 1);
    }
  }
  ctx.globalAlpha = 1;
}

/** 視窗大小改變：照比例搬到新座標。 */
export function resizeSub(sub, oldLayout, layout) {
  if (!sub || !oldLayout) return;
  sub.x = (sub.x / Math.max(1, oldLayout.width)) * layout.width;
  const u = (sub.y - oldLayout.surface) / Math.max(1, oldLayout.sandTop - oldLayout.surface);
  sub.y = layout.surface + u * (layout.sandTop - layout.surface);
}
