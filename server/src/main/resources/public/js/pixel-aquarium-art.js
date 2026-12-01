/**
 * 首頁像素水族箱的美術（#1202）：全部用整數像素格產生，不畫任何反鋸齒向量。
 * 這裡只產生「顏色格」與 RGBA 緩衝，真正貼上 canvas 由 pixel-aquarium.js 負責，
 * 因此可以在 node 裡單元測試。
 */

export const WATER_BANDS = [
  '#2b7fb0', '#226fa1', '#1b6090', '#16537f', '#12466f',
  '#0f3b61', '#0c3153', '#0a2846', '#08203b', '#061931'
];
const SAND = ['#e2d3a8', '#d2c094', '#c0ab7f', '#a8936a', '#8b7955', '#6e6044'];
const PEBBLE = ['#7a838e', '#5b6470', '#3f4753', '#2c333d'];
const ROCK = ['#151d27', '#1f2a37', '#2b3848', '#3a4a5e', '#4d6078', '#62789a'];
const MOSS = ['#2f5420', '#3f6a26', '#5a8a2e', '#7aab3a', '#9cc94e'];
const CORAL = ['#2a1d52', '#3b2a6e', '#5a3f9c', '#7a5cc4', '#9c82e0', '#c0aaf2'];
const POT = ['#141c26', '#253242', '#344558', '#47607a', '#5d7a96', '#7896b0', '#93b0c8'];
const RUST = ['#6a4c34', '#8a6646', '#a8835a'];

const BAYER4 = [
  [0, 8, 2, 10],
  [12, 4, 14, 6],
  [3, 11, 1, 9],
  [15, 7, 13, 5]
];

export function hexToRgb(hex) {
  const h = hex.replace('#', '');
  return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
}

/** 決定性雜湊 → [0,1)，給石頭紋理、沙粒與苔蘚用。 */
export function hash2(x, y, seed) {
  let h = (Math.imul(x | 0, 374761393) + Math.imul(y | 0, 668265263) + Math.imul((seed | 0) + 1, 1442695041)) | 0;
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  h ^= h >>> 16;
  return (h >>> 0) / 4294967296;
}

/** 水色：由上而下 10 階藍綠，用 4×4 Bayer 抖色過渡，兩側略暗。 */
export function waterBandIndex(x, y, layout) {
  const span = Math.max(1, layout.sandTop + 4 - layout.surface);
  const u = Math.min(1, Math.max(0, (y - layout.surface) / span));
  const edge = Math.abs(x / Math.max(1, layout.width - 1) - 0.5) * 2;
  const f = Math.min(WATER_BANDS.length - 1.001, u * (WATER_BANDS.length - 1) + edge * edge * 0.9);
  const i0 = Math.floor(f);
  const frac = f - i0;
  const threshold = (BAYER4[y & 3][x & 3] + 0.5) / 16;
  return frac > threshold ? i0 + 1 : i0;
}

export function sandTopAt(x, layout) {
  return layout.sandTop + Math.round(Math.sin(x * 0.07) * 1.5 + Math.sin(x * 0.19 + 1) * 1);
}

function putPixel(buf, W, H, x, y, rgb, a) {
  if (x < 0 || y < 0 || x >= W || y >= H) return;
  const i = (y * W + x) * 4;
  buf[i] = rgb[0];
  buf[i + 1] = rgb[1];
  buf[i + 2] = rgb[2];
  buf[i + 3] = a == null ? 255 : a;
}

/** 背景（水＋沙地），完全不透明，回傳 Uint8ClampedArray RGBA。 */
export function buildBackgroundPixels(layout) {
  const W = layout.width;
  const H = layout.height;
  const buf = new Uint8ClampedArray(W * H * 4);
  const water = WATER_BANDS.map(hexToRgb);
  const sand = SAND.map(hexToRgb);
  const pebble = PEBBLE.map(hexToRgb);
  const sandH = Math.max(1, H - layout.sandTop);
  for (let x = 0; x < W; x++) {
    const top = sandTopAt(x, layout);
    for (let y = 0; y < H; y++) {
      if (y < top) {
        putPixel(buf, W, H, x, y, water[waterBandIndex(x, y, layout)]);
        continue;
      }
      const d = y - top;
      let lvl = Math.min(SAND.length - 1, 1 + Math.floor((d / sandH) * 4.2));
      const n = hash2(x, y, 7);
      if (d === 0) lvl = 0;
      if (n < 0.14) lvl = Math.min(SAND.length - 1, lvl + 1);
      else if (n > 0.93) lvl = Math.max(0, lvl - 1);
      // 斑駁光影：上層沙偶爾一小塊亮斑
      if (d < 5 && hash2(x >> 2, y >> 1, 9) > 0.82) lvl = Math.max(0, lvl - 1);
      putPixel(buf, W, H, x, y, sand[lvl]);
    }
  }
  // 小石子
  const count = Math.round(W * 0.22);
  for (let i = 0; i < count; i++) {
    const px = Math.floor(hash2(i, 1, 31) * W);
    const py = layout.sandTop + 2 + Math.floor(hash2(i, 2, 31) * Math.max(1, sandH - 3));
    const c = Math.floor(hash2(i, 3, 31) * 3);
    const big = hash2(i, 4, 31) > 0.6;
    putPixel(buf, W, H, px, py, pebble[c]);
    putPixel(buf, W, H, px + 1, py, pebble[Math.min(3, c + 1)]);
    if (big) {
      putPixel(buf, W, H, px, py - 1, pebble[Math.max(0, c - 1)]);
      putPixel(buf, W, H, px + 1, py - 1, pebble[c]);
    }
  }
  return buf;
}

function rockInside(x, y, r) {
  const dx = (x + 0.5 - r.cx) / r.rx;
  const dy = (y + 0.5 - r.base) / r.ry;
  const wob = (hash2(Math.floor(x / 2), Math.floor(y / 2), r.seed) - 0.5) * 0.22;
  return y <= r.base + 1 && dx * dx + dy * dy <= 1 + wob;
}

function paintRock(buf, W, H, r) {
  const rock = ROCK.map(hexToRgb);
  const moss = MOSS.map(hexToRgb);
  const sand = hexToRgb(SAND[4]);
  // 沙地陰影
  for (let x = r.cx - r.rx - 2; x <= r.cx + r.rx + 2; x++) {
    for (let y = r.base - 1; y <= r.base + 2; y++) {
      if (!rockInside(x, y, r) && hash2(x, y, r.seed + 5) > 0.35) putPixel(buf, W, H, x, y, sand);
    }
  }
  for (let x = r.cx - r.rx - 1; x <= r.cx + r.rx + 1; x++) {
    for (let y = r.base - r.ry - 1; y <= r.base + 1; y++) {
      if (!rockInside(x, y, r)) continue;
      const edge = !rockInside(x - 1, y, r) || !rockInside(x + 1, y, r) || !rockInside(x, y - 1, r) || !rockInside(x, y + 1, r);
      const above = !rockInside(x, y - 1, r) || !rockInside(x, y - 2, r) || !rockInside(x, y - 3, r);
      const dx = (x + 0.5 - r.cx) / r.rx;
      const dy = (y + 0.5 - r.base) / r.ry;
      const n = hash2(x, y, r.seed);
      let shade = 0.55 - dx * 0.35 + (dy + 0.5) * -0.6 + (n - 0.5) * 0.5;
      if (r.back) shade -= 0.35;
      let idx = Math.max(1, Math.min(ROCK.length - 1, Math.round(1 + shade * 3)));
      let col = rock[idx];
      if (edge && !above) col = rock[0];
      if (above && n > 0.18 && !(r.back && n < 0.5)) {
        const mi = Math.max(0, Math.min(MOSS.length - 1, Math.round(1 + (0.5 - dx * 0.4) * 2 + (n - 0.5) * 2 - (r.back ? 1 : 0))));
        col = moss[mi];
      } else if (n > 0.93 && !edge) {
        col = moss[1];
      }
      putPixel(buf, W, H, x, y, col);
    }
  }
}

function paintCoral(buf, W, H, coral) {
  const pal = CORAL.map(hexToRgb);
  const knobs = [];
  const s = coral.size;
  for (let k = 0; k < 14; k++) {
    knobs.push({
      x: coral.cx + (hash2(k, 1, 77) - 0.5) * s * 2.2,
      y: coral.base - 2 - hash2(k, 2, 77) * s * 1.5,
      r: 1.4 + hash2(k, 3, 77) * (s * 0.28)
    });
  }
  knobs.sort((a, b) => a.y - b.y);
  for (const kn of knobs) {
    const R = Math.ceil(kn.r) + 1;
    for (let x = Math.floor(kn.x - R); x <= kn.x + R; x++) {
      for (let y = Math.floor(kn.y - R); y <= kn.y + R; y++) {
        const dx = x + 0.5 - kn.x;
        const dy = y + 0.5 - kn.y;
        const d = Math.sqrt(dx * dx + dy * dy);
        if (d > kn.r) continue;
        let idx = d > kn.r - 0.9 ? 1 : Math.round(3 - (dx + dy) / Math.max(1, kn.r) * 1.2);
        if (hash2(x, y, 79) > 0.85) idx += 1;
        putPixel(buf, W, H, x, y, pal[Math.max(0, Math.min(pal.length - 1, idx))]);
      }
    }
    // 小莖
    for (let y = Math.round(kn.y); y <= coral.base; y++) {
      if (hash2(Math.round(kn.x), y, 81) > 0.5) putPixel(buf, W, H, Math.round(kn.x), y, pal[1]);
    }
  }
}

function potBody(x, y, pot) {
  const dx = (x + 0.5 - pot.cx) / (pot.r * 1.06);
  const dy = (y + 0.5 - pot.cy) / pot.r;
  return dx * dx + dy * dy <= 1;
}

function potNeck(x, y, pot) {
  const top = pot.cy - pot.r - 3;
  const halfW = pot.r * 0.55;
  return y >= top && y <= pot.cy - pot.r + 3 && Math.abs(x + 0.5 - pot.cx) <= halfW;
}

function potHole(x, y, pot) {
  const dx = (x + 0.5 - (pot.cx - pot.r * 0.2)) / (pot.r * 0.46);
  const dy = (y + 0.5 - (pot.cy + pot.r * 0.18)) / (pot.r * 0.5);
  return dx * dx + dy * dy;
}

function paintPot(buf, W, H, pot) {
  const pal = POT.map(hexToRgb);
  const rust = RUST.map(hexToRgb);
  const moss = MOSS.map(hexToRgb);
  const R = pot.r + 4;
  const rimY = pot.cy - pot.r - 3;
  for (let x = pot.cx - R - 2; x <= pot.cx + R + 2; x++) {
    for (let y = rimY - 2; y <= pot.cy + pot.r + 1; y++) {
      const inBody = potBody(x, y, pot);
      const inNeck = potNeck(x, y, pot);
      const rdx = (x + 0.5 - pot.cx) / (pot.r * 0.78);
      const rdy = (y + 0.5 - rimY) / 2.2;
      const inRim = rdx * rdx + rdy * rdy <= 1;
      if (!inBody && !inNeck && !inRim) continue;
      const n = hash2(x, y, 101);
      const dx = (x + 0.5 - pot.cx) / pot.r;
      const dy = (y + 0.5 - pot.cy) / pot.r;
      let shade = 0.6 - dx * 0.45 - dy * 0.45 + (n - 0.5) * 0.3;
      let col = pal[Math.max(1, Math.min(pal.length - 1, Math.round(1 + shade * 3.2)))];
      if (inRim) {
        const odx = (x + 0.5 - pot.cx) / (pot.r * 0.52);
        const ody = (y + 0.5 - rimY) / 1.2;
        if (odx * odx + ody * ody <= 1) col = pal[0];
        else col = pal[Math.max(3, Math.min(6, Math.round(5 - dx * 1.5)))];
      } else {
        const hd = potHole(x, y, pot);
        if (hd <= 1) {
          col = hd > 0.7 ? pal[1] : pal[0];
          if (hd > 0.86 && dy < 0.18) col = pal[2];
        } else {
          const edge = !(potBody(x - 1, y, pot) || potNeck(x - 1, y, pot))
            || !(potBody(x + 1, y, pot) || potNeck(x + 1, y, pot))
            || !(potBody(x, y + 1, pot) || potNeck(x, y + 1, pot));
          if (edge) col = pal[1];
          const rn = hash2(Math.floor(x / 2), Math.floor(y / 2), 103);
          if (!edge && rn > 0.86) col = rust[Math.floor(n * 3)];
          if (!edge && hash2(x, y, 107) > 0.965) col = pal[1];
          const shoulder = dy < -0.55 && dy > -0.95 && n > 0.35;
          const foot = dy > 0.8 && n > 0.4;
          if (shoulder || foot) col = moss[Math.min(MOSS.length - 1, 1 + Math.floor(n * 3))];
        }
      }
      putPixel(buf, W, H, x, y, col);
    }
  }
}

/** 造景（石頭、陶罐、珊瑚），透明背景的 RGBA。 */
export function buildSceneryPixels(layout, scene) {
  const W = layout.width;
  const H = layout.height;
  const buf = new Uint8ClampedArray(W * H * 4);
  scene.rocks.filter((r) => r.back).forEach((r) => paintRock(buf, W, H, r));
  paintPot(buf, W, H, scene.pot);
  scene.rocks.filter((r) => !r.back).forEach((r) => paintRock(buf, W, H, r));
  paintCoral(buf, W, H, scene.coral);
  return buf;
}

// ---------- 生物精靈（面向右，左右翻面由繪製端處理） ----------

const C = {
  K: '#14161c', o: '#f27a1d', O: '#b84c0c', h: '#ffa24a', W: '#ffffff', w: '#d6dde6',
  Y: '#ffd21f', y: '#ffec70', d: '#e0a20c', D: '#9c6c00',
  c: '#45f0ff', b: '#2a9cff', r: '#ff3d6e', s: '#dbe6f2', n: '#2c4a78', t: '#8fb4d8',
  p: '#ff6a3d', P: '#c9432a', a: '#ffb48c'
};

function inEllipse(x, y, cx, cy, rx, ry) {
  const dx = (x + 0.5 - cx) / rx;
  const dy = (y + 0.5 - cy) / ry;
  return dx * dx + dy * dy <= 1;
}

function clownGrid(frame) {
  const w = 16;
  const h = 9;
  const body = (x, y) => inEllipse(x, y, 9.6, 4.5, 6.4, 3.8);
  const tail = (x, y) => x <= 3 && Math.abs(y + 0.5 - 4.5) <= 0.7 + (3.5 - x) * (frame ? 0.62 : 0.95);
  const grid = [];
  for (let y = 0; y < h; y++) {
    const row = [];
    for (let x = 0; x < w; x++) {
      let c = null;
      if (body(x, y)) {
        const edge = !body(x, y - 1) || !body(x, y + 1) || !body(x + 1, y);
        if (x === 4 || x === 7 || x === 10 || x === 12) c = 'K';
        else if (x === 5 || x === 6 || x === 11) c = edge ? 'w' : 'W';
        else c = edge ? 'O' : (y <= 2 ? 'h' : 'o');
        if (x === 14 && y === 3) c = 'K';
      } else if (tail(x, y)) {
        if (x === 0) c = 'K';
        else if (!tail(x, y - 1) || !tail(x, y + 1)) c = 'O';
        else c = 'o';
      } else if (y === 0 && x >= 8 && x <= 11) {
        c = x === 8 || x === 11 ? 'K' : 'o';
      } else if (y === 8 && x >= 9 && x <= 10) {
        c = 'K';
      }
      row.push(c ? C[c] : null);
    }
    grid.push(row);
  }
  return grid;
}

function tangGrid(frame) {
  const w = 16;
  const h = 13;
  const body = (x, y) => inEllipse(x, y, 8.6, 6.5, 5.7, 4.6)
    || (x >= 4 && x <= 12 && Math.abs(y + 0.5 - 6.5) <= 4.6 + 1.6 * Math.sin(Math.PI * (x - 3.5) / 9.5))
    || (x >= 13 && x <= 15 && y >= 6 && y <= 7 && x - 13 <= (y === 7 ? 2 : 1));
  const tail = (x, y) => x <= 3 && Math.abs(y + 0.5 - 6.5 - (frame ? 0.5 : 0)) <= 0.6 + (3.5 - x) * (frame ? 0.55 : 0.85);
  const grid = [];
  for (let y = 0; y < h; y++) {
    const row = [];
    for (let x = 0; x < w; x++) {
      let c = null;
      if (body(x, y)) {
        const edge = !body(x, y - 1) || !body(x, y + 1) || !body(x + 1, y) || !body(x - 1, y);
        if (edge) c = 'D';
        else if (y <= 4 && x <= 10) c = 'y';
        else if (y >= 9) c = 'd';
        else c = 'Y';
        if (x === 12 && y === 5) c = 'K';
        if (x === 4 && y === 7) c = 'W';
      } else if (tail(x, y)) {
        c = (!tail(x, y - 1) || !tail(x, y + 1)) ? 'D' : 'Y';
      }
      row.push(c ? C[c] : null);
    }
    grid.push(row);
  }
  return grid;
}

function tetraGrid(frame) {
  const rows = frame
    ? ['..nnnnn..', 'tbccccbcK', 'trrrrsss.', '..rrss...']
    : ['..nnnnn..', 'tccbcccbK', 'trrrrsss.', '..rrss...'];
  const map = { n: 'n', t: 't', b: 'b', c: 'c', r: 'r', s: 's', K: 'K' };
  return rows.map((r, y) => r.split('').map((ch, x) => {
    if (ch === '.') return null;
    if (x === 0 && ((frame && y === 2) || (!frame && y === 1))) return C.t;
    return C[map[ch]];
  }));
}

function shrimpGrid(frame) {
  const rows = frame
    ? ['......a.', '..ppp..a', 'pppppPKp', '.PPPPP..', '.l.l.l..']
    : ['.....a..', '..ppp.a.', 'pppppPKp', '.PPPPP..', '..l.l.l.'];
  return rows.map((r) => r.split('').map((ch) => {
    if (ch === '.') return null;
    if (ch === 'l') return C.P;
    return C[ch];
  }));
}

/** 取得生物精靈格：kind = clown | tang | tetra | shrimp，frame = 0 | 1。 */
export function spriteGrid(kind, frame) {
  const f = frame ? 1 : 0;
  if (kind === 'clown') return clownGrid(f);
  if (kind === 'tang') return tangGrid(f);
  if (kind === 'tetra') return tetraGrid(f);
  if (kind === 'shrimp') return shrimpGrid(f);
  throw new Error('unknown sprite ' + kind);
}

export function gridToPixels(grid, flip) {
  const h = grid.length;
  const w = grid[0].length;
  const buf = new Uint8ClampedArray(w * h * 4);
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      const col = grid[y][flip ? w - 1 - x : x];
      if (!col) continue;
      putPixel(buf, w, h, x, y, hexToRgb(col));
    }
  }
  return { width: w, height: h, data: buf };
}

/** 水母：依收縮程度 pulse（0..1）算出鐘體每列的半寬。 */
export function jellyBellRows(pulse) {
  const c = Math.max(0, Math.min(1, pulse || 0));
  const bw = 15 - Math.round(c * 3);
  const bh = 7 + Math.round(c * 2);
  const rows = [];
  for (let r = 0; r < bh; r++) {
    const u = (bh - r - 0.5) / bh;
    rows.push(Math.max(1, Math.round((bw / 2) * Math.sqrt(Math.max(0, 1 - u * u * 0.92)))));
  }
  return { width: bw, height: bh, rows };
}

export const PALETTE = Object.freeze({
  jellyOutline: '#8a5fd6', jellyFill: '#c4a3ff', jellyLight: '#f2e6ff', jellyDots: '#e7d4ff',
  jellyArm: '#e7a8ff', jellyGlow: '#b48cff',
  kelpDark: '#24431f', kelp: '#3f6e2a', kelpMid: '#4f8233', kelpLight: '#79b046',
  kelpBackDark: '#1c3527', kelpBack: '#2a4d33', kelpBackLight: '#3d6a3c',
  grass: '#5f9a34', grassLight: '#8fca4e', grassDark: '#3a6a24',
  shaft: '#a8e1ff', surfaceHi: '#d9f4ff', surfaceMid: '#8fd0f2', surfaceLo: '#3a8fc0',
  bubbleRim: '#a8e4ff', bubbleHi: '#ffffff', bubbleFill: '#4a9ccc',
  pelletDark: '#7e4a1c', pellet: '#c98a3c', pelletHi: '#f0c070',
  sparkle: '#fff6c8', sparkleCore: '#ffffff'
});
