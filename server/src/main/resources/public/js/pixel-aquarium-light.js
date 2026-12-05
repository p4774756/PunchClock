/**
 * #1338 Lightfall 風格光影：從水面斜灑下的體積光束（像素抖色漸層）、在光束裡閃爍的浮塵、
 * 沙地與岩壁上流動的焦散光網。三者都跟日夜燈光走（白天明亮、黃昏暖金、夜晚冷藍月光）。
 * - 手機／低階（lite）：光束少一層、浮塵減半、焦散格子變粗。
 * - prefers-reduced-motion：全部靜止（只畫一張固定的光影）。
 * 用自己的亂數，不影響主模擬的決定性結果；整個模組只讀 state，不寫共養數值。
 */

export const BAYER4 = Object.freeze([
  0, 8, 2, 10,
  12, 4, 14, 6,
  3, 11, 1, 9,
  15, 7, 13, 5
]);

export const DUST_COUNT = 46;
export const DUST_COUNT_LITE = 20;
export const RAY_COUNT = 4;
export const LITE_WIDTH = 170;

function mulberry(seed) {
  let a = seed >>> 0;
  return function () {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** 閾值抖色：level 0..1 對應 4×4 Bayer 矩陣，回傳這個像素要不要畫。 */
export function ditherOn(x, y, level) {
  if (level <= 0) return false;
  if (level >= 1) return true;
  return (BAYER4[((y & 3) << 2) | (x & 3)] + 0.5) / 16 < level;
}

/** 依日夜燈光算出光影參數：光束亮度、顏色、浮塵亮度、焦散亮度。 */
export function lightMood(state) {
  const d = state && state.daylight;
  const nightMode = !!(state && state.decorFx && state.decorFx.night);
  const phase = d && d.phase ? d.phase : 'day';
  const boost = d && Number.isFinite(d.shaft) ? d.shaft : 1;
  let ray = 0.22;
  let color = '#c8ecff';
  let dust = 1;
  let caustic = 1;
  if (phase === 'dusk') {
    color = '#ffcf8a';
    ray = 0.26;
    caustic = 0.95;
  } else if (phase === 'dawn') {
    color = '#bfe6ff';
    ray = 0.2;
    caustic = 0.8;
  } else if (phase === 'night') {
    color = '#8fb2ff';
    ray = 0.1;
    dust = 0.7;
    caustic = 0.35;
  }
  // 夜燈模式整體再收斂一點，保持低調安靜
  const calm = nightMode ? 0.6 : 1;
  return {
    phase,
    rayColor: color,
    ray: ray * Math.min(1.3, 0.5 + boost * 0.5) * calm,
    dust: dust * calm,
    caustic: caustic * calm
  };
}

export function createLight(layout, opts) {
  const lite = !!(opts && opts.lite) || layout.width < LITE_WIDTH;
  const r = mulberry((opts && opts.seed) || 1338);
  const rays = [];
  const n = lite ? Math.max(2, RAY_COUNT - 1) : RAY_COUNT;
  for (let i = 0; i < n; i++) {
    rays.push({
      fx: 0.12 + (0.76 * (i + 0.3 + r() * 0.4)) / n,
      w: 9 + r() * 10,
      slant: 0.16 + r() * 0.22,
      phase: r() * 6.28,
      drift: 0.05 + r() * 0.05
    });
  }
  const count = lite ? DUST_COUNT_LITE : DUST_COUNT;
  const dust = [];
  for (let i = 0; i < count; i++) dust.push(newDust(layout, r, true));
  return { lite, rays, dust, seed: (opts && opts.seed) || 1338, rng: r, t: 0 };
}

function newDust(layout, r, anywhere) {
  const top = layout.surface + 4;
  const bottom = layout.sandTop - 4;
  return {
    x: r() * layout.width,
    y: anywhere ? top + r() * (bottom - top) : top + r() * 10,
    vx: (r() - 0.5) * 2.2,
    vy: 1.2 + r() * 2.4,
    phase: r() * 6.28,
    tw: 0.6 + r() * 1.2,
    big: r() < 0.18
  };
}

/** 一條光束在水深 y 處的中心 x 與寬度（水面寬、往下漸窄再漸淡）。 */
export function rayAt(layout, ray, y, t, reduced) {
  const depth = (y - layout.surface) / Math.max(1, layout.sandTop - layout.surface);
  const sway = reduced ? 0 : Math.sin(t * ray.drift * 3 + ray.phase) * 5;
  const cx = layout.width * ray.fx + sway + (y - layout.surface) * ray.slant;
  const w = ray.w * (1 - depth * 0.35);
  return { cx, w, depth };
}

export function stepLight(state, dt) {
  const light = state.light;
  if (!light || !(dt > 0)) return;
  const reduced = !!(state.depth && state.depth.reduced);
  if (reduced) return;
  light.t += dt;
  const L = state.layout;
  for (let i = 0; i < light.dust.length; i++) {
    const p = light.dust[i];
    p.x += (p.vx + Math.sin(light.t * 0.5 + p.phase) * 1.2) * dt;
    p.y += p.vy * dt;
    if (p.y > L.sandTop - 3 || p.x < -2 || p.x > L.width + 2) {
      light.dust[i] = newDust(L, light.rng, false);
    }
  }
}

export function resizeLight(state, oldLayout) {
  const light = state.light;
  if (!light || !oldLayout) return;
  const L = state.layout;
  for (const p of light.dust) {
    p.x = (p.x / Math.max(1, oldLayout.width)) * L.width;
    const u = (p.y - oldLayout.surface) / Math.max(1, oldLayout.sandTop - oldLayout.surface);
    p.y = L.surface + Math.min(1, Math.max(0, u)) * (L.sandTop - L.surface);
  }
}

function rect(ctx, color, x, y, w, h) {
  ctx.fillStyle = color;
  ctx.fillRect(x, y, w, h);
}

/** 體積光束：中央實心漸層，兩側用 Bayer 抖色做柔邊。畫在魚的後面。 */
export function drawLightRays(ctx, state) {
  const light = state.light;
  if (!light) return;
  const L = state.layout;
  const mood = lightMood(state);
  const reduced = !!(state.depth && state.depth.reduced);
  const t = light.t;
  ctx.fillStyle = mood.rayColor;
  for (const ray of light.rays) {
    const pulse = reduced ? 1 : 0.82 + 0.18 * Math.sin(t * 0.35 + ray.phase);
    for (let y = L.surface + 1; y < L.sandTop; y++) {
      const g = rayAt(L, ray, y, t, reduced);
      const fade = Math.pow(1 - g.depth, 1.5);
      const level = mood.ray * fade * pulse;
      if (level < 0.012) continue;
      const half = g.w / 2;
      const x0 = Math.round(g.cx - half);
      const x1 = Math.round(g.cx + half);
      // 核心：整條半透明；邊緣各 3px 用抖色逐漸淡出
      const coreA = Math.round(level * 24) / 24;
      ctx.globalAlpha = coreA;
      ctx.fillRect(x0 + 3, y, Math.max(1, x1 - x0 - 6), 1);
      ctx.globalAlpha = Math.min(0.5, coreA * 1.6);
      for (let k = 0; k < 3; k++) {
        const edge = (k + 1) / 4;
        if (ditherOn(x0 + k, y, edge)) ctx.fillRect(x0 + k, y, 1, 1);
        if (ditherOn(x1 - k - 1, y, edge)) ctx.fillRect(x1 - k - 1, y, 1, 1);
      }
    }
  }
  ctx.globalAlpha = 1;
}

/** 浮塵：在光束裡亮、在外面幾乎看不見；大的偶爾閃一下。 */
export function drawDust(ctx, state) {
  const light = state.light;
  if (!light) return;
  const L = state.layout;
  const mood = lightMood(state);
  const reduced = !!(state.depth && state.depth.reduced);
  const t = light.t;
  for (const p of light.dust) {
    let inside = 0;
    for (const ray of light.rays) {
      const g = rayAt(L, ray, p.y, t, reduced);
      const d = Math.abs(p.x - g.cx) / (g.w / 2);
      if (d < 1) inside = Math.max(inside, (1 - d) * (1 - g.depth * 0.6));
    }
    const tw = reduced ? 1 : 0.65 + 0.35 * Math.sin(t * p.tw * 2 + p.phase);
    const a = (0.12 + inside * 0.7) * tw * mood.dust;
    if (a < 0.05) continue;
    ctx.globalAlpha = Math.min(0.95, a);
    const x = Math.round(p.x);
    const y = Math.round(p.y);
    rect(ctx, mood.phase === 'night' ? '#cfe0ff' : '#fff7d6', x, y, 1, 1);
    if (p.big && inside > 0.45) {
      ctx.globalAlpha = Math.min(0.5, a * 0.5);
      rect(ctx, '#ffffff', x - 1, y, 3, 1);
      rect(ctx, '#ffffff', x, y - 1, 1, 3);
    }
  }
  ctx.globalAlpha = 1;
}

/** 焦散光網：兩組正弦干涉出亮線，鋪在沙地與水底背景；lite 時格子變粗。 */
export function drawLightCaustics(ctx, state) {
  const light = state.light;
  if (!light) return;
  const L = state.layout;
  const mood = lightMood(state);
  if (mood.caustic <= 0.02) return;
  const reduced = !!(state.depth && state.depth.reduced);
  const t = reduced ? 0 : light.t;
  const stride = light.lite ? 3 : 2;
  const band = light.lite ? 9 : 16;
  const top = L.sandTop - 3;
  ctx.fillStyle = '#fff2c4';
  for (let y = top; y < L.height; y += stride) {
    const rowFade = Math.max(0, 1 - (y - top) / (band + 8));
    if (rowFade <= 0) break;
    for (let x = 0; x < L.width; x += stride) {
      const v = Math.sin(x * 0.21 + t * 0.9 + Math.sin(y * 0.4 + t * 0.6) * 1.4)
        + Math.sin(x * 0.13 - t * 0.7 + y * 0.35);
      const line = 1 - Math.min(1, Math.abs(v) * 1.6);
      if (line < 0.45) continue;
      ctx.globalAlpha = Math.min(0.58, (line - 0.4) * 0.95 * rowFade * mood.caustic);
      ctx.fillRect(x, y, stride - 1 > 0 ? stride - 1 : 1, 1);
    }
  }
  ctx.globalAlpha = 1;
}
