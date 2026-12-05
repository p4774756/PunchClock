/**
 * 首頁像素水族箱的美術（#1202）：全部用整數像素格產生，不畫任何反鋸齒向量。
 * 這裡只產生「顏色格」與 RGBA 緩衝，真正貼上 canvas 由 pixel-aquarium.js 負責，
 * 因此可以在 node 裡單元測試。
 */

export const WATER_BANDS = [
  '#2b7fb0', '#226fa1', '#1b6090', '#16537f', '#12466f',
  '#0f3b61', '#0c3153', '#0a2846', '#08203b', '#061931'
];
/** #1338 水色細階：把 10 階水色內插成 40 階，再用 8×8 Bayer 抖色，避免一條一條的色帶。 */
export const WATER_RAMP_STEPS = 64;
let waterRampCache = null;
export function waterRamp() {
  if (waterRampCache) return waterRampCache;
  const bands = WATER_BANDS.map(hexToRgb);
  const out = [];
  for (let i = 0; i < WATER_RAMP_STEPS; i++) {
    const f = (i / (WATER_RAMP_STEPS - 1)) * (bands.length - 1);
    const a = Math.min(bands.length - 2, Math.floor(f));
    const t = f - a;
    // #1338b 中段多提亮一點（上下兩端不動），遠景剪影才有底色可以襯
    const lift = Math.sin(Math.PI * (i / (WATER_RAMP_STEPS - 1))) * 0.14;
    const lt = [70, 160, 210];
    out.push([0, 1, 2].map((k) => {
      const c = bands[a][k] + (bands[a + 1][k] - bands[a][k]) * t;
      return Math.round(c + (lt[k] - c) * lift);
    }));
  }
  waterRampCache = out;
  return out;
}
const BAYER8 = (() => {
  const m = [];
  for (let y = 0; y < 8; y++) {
    const row = [];
    for (let x = 0; x < 8; x++) {
      let v = 0;
      for (let b = 0; b < 3; b++) {
        const bx = (x >> b) & 1;
        const by = ((y >> b) & 1) ^ bx;
        v = (v << 2) | (by << 1) | bx;
      }
      row.push(v);
    }
    m.push(row);
  }
  return m;
})();
export function waterRampIndex(x, y, layout) {
  const span = Math.max(1, layout.sandTop + 4 - layout.surface);
  // #1338b 讓亮水色往下多撐一段（u^1.4），中段更藍更亮，剪影才襯得出來
  const u = Math.pow(Math.min(1, Math.max(0, (y - layout.surface) / span)), 1.4);
  const edge = Math.abs(x / Math.max(1, layout.width - 1) - 0.5) * 2;
  const f = Math.min(WATER_RAMP_STEPS - 1.001, (u + edge * edge * 0.09) * (WATER_RAMP_STEPS - 1));
  const i0 = Math.floor(f);
  const threshold = (BAYER8[y & 7][x & 7] + 0.5) / 64;
  return f - i0 > threshold ? i0 + 1 : i0;
}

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
  // #1338b 讓亮水色往下多撐一段（u^1.4），中段更藍更亮，剪影才襯得出來
  const u = Math.pow(Math.min(1, Math.max(0, (y - layout.surface) / span)), 1.4);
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
  const water = waterRamp();
  const sand = SAND.map(hexToRgb);
  const pebble = PEBBLE.map(hexToRgb);
  const sandH = Math.max(1, H - layout.sandTop);
  for (let x = 0; x < W; x++) {
    const top = sandTopAt(x, layout);
    for (let y = 0; y < H; y++) {
      if (y < top) {
        putPixel(buf, W, H, x, y, water[waterRampIndex(x, y, layout)]);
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
  // #1338 中景壓暗並往水色靠一點，讓前景的魚、水草、潛水艇更跳出來
  for (let i = 0; i < buf.length; i += 4) {
    if (!buf[i + 3]) continue;
    buf[i] = buf[i] * 0.86 + 6;
    buf[i + 1] = buf[i + 1] * 0.88 + 10;
    buf[i + 2] = buf[i + 2] * 0.92 + 20;
  }
  return buf;
}

/** #1338 遠景邊界：比畫面左右各多 FAR_MARGIN 格，給微視差位移用。 */
export const FAR_MARGIN = 8;

/**
 * #1338b 遠景三層（由遠到近）：顏色、與水色混合量、視差倍率。
 * 越遠越淡越藍、越近越深越清楚，視差倍率也越近越大。
 */
export const FAR_LAYER_SPECS = Object.freeze([
  Object.freeze({ k: 0.62, par: 0.45, rock: [24, 80, 136], kelpCol: [26, 96, 124], hMul: 0.78, hills: 6, kelp: 6, kelpH: 0.52, spires: 2 }),
  Object.freeze({ k: 0.82, par: 0.85, rock: [12, 50, 96], kelpCol: [12, 62, 98], hMul: 0.72, hills: 6, kelp: 9, kelpH: 0.46, spires: 3 }),
  Object.freeze({ k: 0.96, par: 1.4, rock: [6, 26, 58], kelpCol: [6, 40, 66], hMul: 0.64, hills: 5, kelp: 10, kelpH: 0.4, spires: 2 })
]);

/**
 * #1338b 遠景三層，各自一張（不透明像素＋透明背景），繪製端用不同視差倍率貼。
 * 兩側的礁岩特別高、中間留一塊開闊的水（像示意圖那樣框住畫面）。
 */
export function buildFarLayers(layout, seed) {
  const W = layout.width + FAR_MARGIN * 2;
  const H = layout.height;
  const ramp = waterRamp();
  const top = layout.swimTop;
  const base = layout.sandTop;
  const span = Math.max(8, base - top);
  const sd = (seed | 0) + 5;
  return FAR_LAYER_SPECS.map((L, li) => {
    const buf = new Uint8ClampedArray(W * H * 4);
    const put = (x, y, col, boost) => {
      if (x < 0 || x >= W || y < 0 || y >= H) return;
      // 越靠水面越淡（霧由下往上變濃），用 8×8 Bayer 抖色做 12 階，不會有一條條色帶
      const hf = Math.max(0, Math.min(1, (y - top) / span));
      const kk = Math.min(1, L.k * (0.62 + 0.38 * hf) * (boost || 1));
      const q = Math.floor(kk * 12 + (BAYER8[y & 7][x & 7] + 0.5) / 64) / 12;
      const wx = Math.min(layout.width - 1, Math.max(0, x - FAR_MARGIN));
      const water = ramp[waterRampIndex(wx, y, layout)];
      const i = (y * W + x) * 4;
      buf[i] = water[0] + (col[0] - water[0]) * q;
      buf[i + 1] = water[1] + (col[1] - water[1]) * q;
      buf[i + 2] = water[2] + (col[2] - water[2]) * q;
      buf[i + 3] = 255;
    };
    // 礁岩丘：圓丘，左右邊緣更高，部分挖成拱門
    for (let a = 0; a < L.hills; a++) {
      const u = (a + 0.25 + hash2(a, li, sd) * 0.5) / L.hills;
      const cx = Math.round(u * W);
      const edge = Math.abs(u - 0.5) * 2; // 0 中間 → 1 兩側
      const rx = Math.round(W * (0.07 + hash2(a, li + 9, sd) * 0.07) * (1 + edge * 0.35));
      const ry = Math.round(span * L.hMul * (0.45 + hash2(a, li + 17, sd) * 0.4) * (0.5 + edge * 0.95));
      const arch = a % 3 === 1 && ry > 16;
      const innerR = arch ? rx * 0.4 : 0;
      for (let x = cx - rx; x <= cx + rx; x++) {
        const dx = (x - cx) / rx;
        if (Math.abs(dx) > 1) continue;
        const colTop = Math.round(base - ry * Math.pow(1 - dx * dx, 0.62) * (0.84 + 0.16 * Math.sin(x * 0.7 + a * 2)));
        for (let y = colTop; y <= base + 1; y++) {
          if (arch) {
            const ax = x - cx;
            const ay = (y - base) * (rx / ry) * 0.9;
            if (ax * ax + ay * ay < innerR * innerR && y < base - 1) continue;
          }
          put(x, y, L.rock, 1);
        }
        // 丘頂一圈略淡的亮邊，輪廓才清楚
        put(x, colTop, L.rock, 0.72);
      }
    }
    // 岩柱／尖塔：窄而高，頂端斜切
    for (let a = 0; a < L.spires; a++) {
      const cx = Math.round(hash2(a, li + 70, sd) * W);
      const w = 3 + Math.round(hash2(a, li + 71, sd) * 4);
      const h = Math.round(span * L.hMul * (0.55 + hash2(a, li + 72, sd) * 0.4));
      for (let x = cx - w; x <= cx + w; x++) {
        const t = Math.abs(x - cx) / w;
        const colTop = Math.round(base - h * (1 - t * t * 0.55) + (x < cx ? 2 : 0));
        for (let y = colTop; y <= base + 1; y++) put(x, y, L.rock, 1);
      }
    }
    // 海草林：細高剪影，頂端微彎，粗細不一
    for (let a = 0; a < L.kelp; a++) {
      const x0 = Math.round(hash2(a, li + 40, sd) * W);
      const h = Math.round(span * L.kelpH * (0.55 + hash2(a, li + 50, sd) * 0.45));
      const ph = hash2(a, li + 60, sd) * 6;
      const thick = 1 + (a % 3 === 0 ? 1 : 0);
      for (let k = 0; k < h; k++) {
        const bend = Math.round(Math.sin(k * 0.12 + ph) * (k / h) * 3);
        for (let tx = 0; tx < thick; tx++) put(x0 + bend + tx, base - k, L.kelpCol, 0.9);
        // 葉片：每隔幾格長出一小片
        if (k % 9 === 4 && k < h - 4) put(x0 + bend + thick + (a % 2), base - k, L.kelpCol, 0.8);
      }
    }
    return { width: W, height: H, data: buf, par: L.par };
  });
}

/** 三層合成一張（遠到近依序覆蓋）：給測試與不分層的繪製端用。 */
export function buildFarPixels(layout, seed) {
  const layers = buildFarLayers(layout, seed);
  const out = new Uint8ClampedArray(layers[0].data.length);
  for (const L of layers) {
    for (let i = 0; i < out.length; i += 4) {
      if (!L.data[i + 3]) continue;
      out[i] = L.data[i]; out[i + 1] = L.data[i + 1]; out[i + 2] = L.data[i + 2]; out[i + 3] = 255;
    }
  }
  return { width: layers[0].width, height: layers[0].height, data: out };
}

// ---------- 生物精靈（面向右，左右翻面由繪製端處理） ----------

const C = {
  K: '#14161c', o: '#f27a1d', O: '#b84c0c', h: '#ffa24a', W: '#ffffff', w: '#d6dde6',
  Y: '#ffd21f', y: '#ffec70', d: '#e0a20c', D: '#9c6c00',
  c: '#45f0ff', b: '#2a9cff', r: '#ff3d6e', s: '#dbe6f2', n: '#2c4a78', t: '#8fb4d8',
  p: '#ff6a3d', P: '#c9432a', a: '#ffb48c',
  u: '#f4d27a', U: '#d8a848', q: '#fff3c4', m: '#c46a2a',
  g: '#6dbf5a', G: '#3e8a3a', e: '#2f6a32', v: '#c8f0a8',
  z: '#d9e7ff', Z: '#7aa4e6', i: '#f7c86a',
  l: '#e8c27a', L: '#b8873a', x: '#ffd98a', j: '#ff8ad8', J: '#c45ec4',
  A: '#8fd46a', B: '#4e8a3a', F: '#5a3a1c', f: '#8b5a2b',
  H: '#f28a3c', k: '#ffc27a', E: '#a8521c',
  R: '#e8442e', Q: '#8e2416', V: '#ff9a7a'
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


/** #1235 海馬：直立、捲尾巴，背鰭兩格輕拍。 */
function seahorseGrid(frame) {
  return rowsToGrid([
    '....EE...',
    '...EHHE..',
    '...HHkKH.',
    '....HHHHE',
    '...EHH...',
    frame ? '.kEHkH...' : '..EHkH...',
    frame ? 'kkEHHH...' : '.kEHHH...',
    '.EkHHE...',
    '.EHHHE...',
    '..EHHE...',
    '...EHE...',
    '....EHE..',
    '...EHE...',
    '....EE...'
  ]);
}

/** #1235 小蟹：橫著走，兩隻小鉗子一開一合。 */
function crabGrid(frame) {
  return rowsToGrid(frame ? [
    '.Q......Q.',
    'QVQ....QVQ',
    '..RKRRKR..',
    '.RRRVVRRR.',
    '.QRRRRRRQ.',
    '.Q.Q..Q.Q.'
  ] : [
    'Q.Q....Q.Q',
    '.Q......Q.',
    '..RKRRKR..',
    '.RRRVVRRR.',
    '.QRRRRRRQ.',
    'Q.Q....Q.Q'
  ]);
}

/** #1305 寄居蟹：背著螺旋小殼，眼柄朝上，兩隻小腳交替（面向右）。 */
function hermitGrid(frame) {
  return rowsToGrid(frame ? [
    '........K.K.',
    '...UUU..Q.Q.',
    '..UqumU.Q.Q.',
    '.UuUmmuURRV.',
    '.UumUuuRRRQV',
    '.UUuuUURRRV.',
    '..UUUURRQ.Q.',
    '....Q.RQ..Q.'
  ] : [
    '........K.K.',
    '...UUU..Q.Q.',
    '..UqumU.Q.Q.',
    '.UuUmmuURRV.',
    '.UumUuuRRRVQ',
    '.UUuuUURRRQV',
    '..UUUURRQ.Q.',
    '...RQ.Q.Q...'
  ]);
}

/** #1300 蘋果螺：金黃螺殼帶咖啡色螺紋，灰褐色腹足貼地，觸角朝前（面向右）。 */
function snailGrid(frame) {
  return rowsToGrid(frame ? [
    '...DDDD....',
    '..DYyyYD...',
    '.DYdDDdYD..',
    '.DyDyYDyD.L',
    '.DYdDDdYDL.',
    '.LDDDDDDLLL',
    'llllllllll.'
  ] : [
    '...DDDD....',
    '..DYyyYD..L',
    '.DYdDDdYD.L',
    '.DyDyYDyDL.',
    '.DYdDDdYDL.',
    'lLDDDDDDLLL',
    '.lllllllll.'
  ]);
}

/** 格子順時針轉 90 度：原本貼地的腹足轉到左邊（貼左玻璃）。 */
export function rotateGridCW(grid) {
  const h = grid.length;
  const w = grid[0].length;
  const out = [];
  for (let y = 0; y < w; y++) {
    const row = [];
    for (let x = 0; x < h; x++) row.push(grid[h - 1 - x][y]);
    out.push(row);
  }
  return out;
}

export function flipGridV(grid) {
  return grid.slice().reverse().map((row) => row.slice());
}

export function flipGridH(grid) {
  return grid.map((row) => row.slice().reverse());
}

/** 貼在玻璃上的蘋果螺：side -1 左牆／1 右牆，up 為頭朝上。 */
export function snailWallGrid(frame, side, up) {
  // 順時針轉後腹足在左、頭朝下；頭朝上就上下翻；右牆再左右翻
  let g = rotateGridCW(snailGrid(frame));
  if (up) g = flipGridV(g);
  if (side > 0) g = flipGridH(g);
  return g;
}

function rowsToGrid(rows) {
  return rows.map((row) => row.split('').map((ch) => (ch === '.' ? null : (C[ch] || null))));
}

function pufferGrid(frame) {
  const w = 14;
  const h = 12;
  const rx = frame ? 6.3 : 5.7;
  const ry = frame ? 5.1 : 4.6;
  const grid = [];
  for (let y = 0; y < h; y++) {
    const row = [];
    for (let x = 0; x < w; x++) {
      let c = null;
      const body = inEllipse(x, y, 7.2, 6, rx, ry);
      const fin = x <= 2 && Math.abs(y - 6 - (frame ? 0.6 : -0.4)) <= 1.2 + (2 - x) * 0.7;
      if (body) {
        const edge = !inEllipse(x, y - 1, 7.2, 6, rx, ry) || !inEllipse(x, y + 1, 7.2, 6, rx, ry)
          || !inEllipse(x - 1, y, 7.2, 6, rx, ry) || !inEllipse(x + 1, y, 7.2, 6, rx, ry);
        if (edge) c = 'U';
        else if (y >= 8) c = 'q';
        else c = 'u';
        if ((x === 5 && y === 5) || (x === 8 && y === 4) || (x === 6 && y === 7)) c = 'm';
        if (x === 11 && y === 5) c = 'K';
        if (x === 10 && y === 6) c = 'a';
        if (edge && ((x + y + frame) % 5 === 0) && y <= 5) c = 'D';
      } else if (fin) {
        c = (y === 5 || y === 7) ? 'D' : 'U';
      } else if (y === 2 && (x === 5 || x === 9)) {
        c = 'D';
      } else if (y === 10 && x >= 8 && x <= 10) {
        c = 'U';
      }
      row.push(c ? C[c] : null);
    }
    grid.push(row);
  }
  return grid;
}

function angelfishGrid(frame) {
  const w = 12;
  const h = 16;
  const grid = [];
  for (let y = 0; y < h; y++) {
    const row = [];
    for (let x = 0; x < w; x++) {
      const mid = 7.5;
      const flare = y < 4 ? (4 - y) * 0.9 : y > 11 ? (y - 11) * 0.85 : 0;
      const bodyW = 3.2 + flare;
      const cy = 8;
      const inBody = Math.abs(x + 0.5 - mid) <= bodyW && y >= 1 && y <= 14
        && Math.abs(y + 0.5 - cy) / 7.4 + Math.abs(x + 0.5 - mid) / 5.2 <= 1.05;
      const tail = x <= 2 && Math.abs(y - 8 - (frame ? 0.5 : -0.3)) <= 1.1 + (2 - x) * 0.8;
      let c = null;
      if (inBody) {
        if (Math.abs(x + 0.5 - mid) >= bodyW - 0.7 || y <= 2 || y >= 13) c = 'Z';
        else if (x === 6 || x === 8) c = 'i';
        else c = 'z';
        if (x === 10 && y === 7) c = 'K';
        if (x === 9 && y === 8) c = 'W';
      } else if (tail) {
        c = 'Z';
      }
      row.push(c ? C[c] : null);
    }
    grid.push(row);
  }
  return grid;
}

function turtleGrid(frame) {
  const w = 18;
  const h = 11;
  const grid = [];
  for (let y = 0; y < h; y++) {
    const row = [];
    for (let x = 0; x < w; x++) {
      let c = null;
      const shell = inEllipse(x, y, 9.2, 5.4, 6.2, 3.8);
      const head = inEllipse(x, y, 15.2, 5, 2.3, 1.8);
      const flip = frame
        ? (x <= 3 && y >= 5 && y <= 8 && x + (y - 5) <= 4)
        : (x <= 3 && y >= 3 && y <= 6 && (3 - x) + Math.abs(y - 4) <= 4);
      const rear = frame
        ? (x >= 3 && x <= 5 && y >= 2 && y <= 4)
        : (x >= 3 && x <= 5 && y >= 7 && y <= 9);
      if (shell) {
        const edge = !inEllipse(x, y - 1, 9.2, 5.4, 6.2, 3.8) || !inEllipse(x, y + 1, 9.2, 5.4, 6.2, 3.8)
          || !inEllipse(x - 1, y, 9.2, 5.4, 6.2, 3.8) || !inEllipse(x + 1, y, 9.2, 5.4, 6.2, 3.8);
        if (edge) c = 'e';
        else if ((x + y) % 3 === 0) c = 'G';
        else c = 'g';
        if (!edge && y <= 4 && x >= 7 && x <= 11) c = 'v';
      } else if (head) {
        c = (x === 16 && y === 4) ? 'K' : (y >= 6 ? 'G' : 'g');
        if (x === 16 && y === 5) c = 'a';
      } else if (flip || rear) {
        c = 'e';
      }
      row.push(c ? C[c] : null);
    }
    grid.push(row);
  }
  return grid;
}

function pearlGrid(frame) {
  return rowsToGrid(frame
    ? ['..W..', '.wcw.', 'wcyWw', '.wcw.', '..w..']
    : ['.w...', '.wcw.', 'wcyWw', '.wcw.', '...w.']);
}

function heartGrid() {
  return rowsToGrid(['.r.r.', 'rrrrr', '.rrr.', '..r..']);
}

function plusOneGrid() {
  return rowsToGrid(['.W.WW', 'WWW.W', '.W.WW', '...W.', '...WW']);
}

function algaeGrid(frame) {
  return rowsToGrid(frame
    ? ['..A.B.', '.ABA..', 'BAAAB.', '.AABAB', '..BA..']
    : ['.A..B.', 'ABAA..', '.AAAB.', 'BAABA.', '..A.B.']);
}

/** #1306 寶箱（14×11）：frame 0 闔上、frame 1 掀蓋露出金幣。 */
function treasureChestGrid(frame) {
  return rowsToGrid(frame ? [
    '..FFFFFFFFFF..',
    '.FffffffffffF.',
    '.FxxxxxxxxxxF.',
    '..FFFFFFFFFF..',
    '.FyYqyYyYqyYF.',
    '.FxxxxiixxxxF.',
    '.FffffiiffffF.',
    '.FfxffffffxfF.',
    '.FffffffffffF.',
    '.FxxxxxxxxxxF.',
    '.FFFFFFFFFFFF.'
  ] : [
    '..............',
    '..............',
    '...FFFFFFFF...',
    '..FffffffffF..',
    '.FfxffffffxfF.',
    '.FxxxxiixxxxF.',
    '.FffffiiffffF.',
    '.FfxffffffxfF.',
    '.FffffffffffF.',
    '.FxxxxxxxxxxF.',
    '.FFFFFFFFFFFF.'
  ]);
}

function glowingCoralGrid(frame) {
  return rowsToGrid(frame ? [
    '..j..j..',
    '.jJj..j.',
    '..J..jJ.',
    '...JJJ..',
    '..JJ.JJ.',
    '...JJJ..',
    '....G...',
    '....e...'
  ] : [
    '..J..J..',
    '.JjJ..J.',
    '..j..Jj.',
    '...JJJ..',
    '..JJ.JJ.',
    '...JJJ..',
    '....G...',
    '....e...'
  ]);
}

/** #1306 貝殼燈（12×9）：扇貝殼上頂著一顆會微微閃的燈珠。 */
function shellLampGrid(frame) {
  const bulb = frame ? ['.....ii.....', '....iWWi....', '....iWWi....'] : ['.....xx.....', '....xWWx....', '....xiix....'];
  return rowsToGrid(bulb.concat([
    '..aaaxxaaa..',
    '.aqaVaaVaqa.',
    'aqaVaqqaVaqa',
    'aaVaqaaqaVaa',
    '.PaaaaaaaaP.',
    '..PPPPPPPP..'
  ]));
}

function miniShipwreckGrid() {
  return rowsToGrid([
    '......................',
    '..........i...........',
    '.........Fi...........',
    '...FFFFFFFFxxx........',
    '..FffffffffffF........',
    '.FffffffffffffF.......',
    'FfffFfffffFffffF......',
    '.FFFFFFFFFFFFFF.......',
    '..eee..eee..ee........'
  ]);
}

/** 取得精靈格：魚種、珍珠、愛心、青苔或擺飾，frame = 0 | 1。 */
export function spriteGrid(kind, frame) {
  const f = frame ? 1 : 0;
  if (kind === 'clown') return clownGrid(f);
  if (kind === 'tang') return tangGrid(f);
  if (kind === 'tetra') return tetraGrid(f);
  if (kind === 'shrimp') return shrimpGrid(f);
  if (kind === 'puffer') return pufferGrid(f);
  if (kind === 'angelfish') return angelfishGrid(f);
  if (kind === 'turtle') return turtleGrid(f);
  if (kind === 'seahorse') return seahorseGrid(f);
  if (kind === 'crab') return crabGrid(f);
  if (kind === 'hermit') return hermitGrid(f);
  if (kind === 'snail') return snailGrid(f);
  if (kind === 'pearl') return pearlGrid(f);
  if (kind === 'heart') return heartGrid();
  if (kind === 'plusOne') return plusOneGrid();
  if (kind === 'algae') return algaeGrid(f);
  if (kind === 'treasure_chest') return treasureChestGrid(f);
  if (kind === 'glowing_coral') return glowingCoralGrid(f);
  if (kind === 'shell_lamp') return shellLampGrid(f);
  if (kind === 'mini_shipwreck') return miniShipwreckGrid();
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
  const bw = 15 - Math.round(c * 4);
  const bh = 7 + Math.round(c * 3);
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
  sparkle: '#fff6c8', sparkleCore: '#ffffff',
  pearlGlow: '#9cf6ff', heart: '#ff3d6e', algae: '#5a8a2e',
  lampGlow: '#ffe08a', coralGlow: '#ff8ad8',
  shrimpFood: '#ff8a6a', shrimpFoodHi: '#ffd0b8', algaeTab: '#4f8a2e', algaeTabHi: '#a6e07a',
  hermitEye: '#ffffff', hermitPupil: '#14161c', hermitStalk: '#8e2416', hermitFeeler: '#ff9a7a',
  nightShade: '#020a1e',
  goldBubble: '#ffd86a', goldBubbleHi: '#fff6c8', shinyGlow: '#fff0a8', visitorGlow: '#9cf6ff'
});
