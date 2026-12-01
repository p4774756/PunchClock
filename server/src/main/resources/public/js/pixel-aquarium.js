/** 首頁：滿版復古像素風水族箱（#1202）。純掛網看魚，點一下灑飼料。 */

import {
  FISH_SPECS, JELLY_SIZE, SHRIMP_SIZE, createAquarium, dropFood, pixelScaleFor,
  resizeAquarium, shrimpGround, stepAquarium
} from './pixel-aquarium-sim.js';
import {
  PALETTE, buildBackgroundPixels, buildSceneryPixels, gridToPixels, jellyBellRows, spriteGrid
} from './pixel-aquarium-art.js';
import { mountAquariumStatus, shouldDropFoodFromEvent } from './pixel-aquarium-status.js';

/** 舊書籤（/?open=tasks、/?open=download）導到新位置。 */
export function legacyRedirectTarget(search) {
  const q = String(search || '');
  if (/[?&]open=tasks\b/.test(q)) return '/console.html';
  if (/[?&]open=download\b/.test(q)) return '/download';
  return null;
}

function makeCanvas(doc, w, h) {
  const c = doc.createElement('canvas');
  c.width = w;
  c.height = h;
  return c;
}

function pixelsToCanvas(doc, w, h, data) {
  const c = makeCanvas(doc, w, h);
  const cx = c.getContext('2d');
  const img = cx.createImageData(w, h);
  img.data.set(data);
  cx.putImageData(img, 0, 0);
  return c;
}

function buildSprites(doc) {
  const out = {};
  for (const kind of ['clown', 'tang', 'tetra', 'shrimp']) {
    out[kind] = [0, 1].map((frame) => {
      const grid = spriteGrid(kind, frame);
      const right = gridToPixels(grid, false);
      const left = gridToPixels(grid, true);
      return {
        right: pixelsToCanvas(doc, right.width, right.height, right.data),
        left: pixelsToCanvas(doc, left.width, left.height, left.data)
      };
    });
  }
  return out;
}

function rect(ctx, color, x, y, w, h) {
  ctx.fillStyle = color;
  ctx.fillRect(Math.round(x), Math.round(y), w, h);
}

function drawShafts(ctx, state) {
  const L = state.layout;
  const t = state.t;
  for (const s of state.scene.shafts) {
    const flicker = 0.75 + 0.25 * Math.sin(t * 0.5 + s.phase);
    const sway = Math.sin(t * 0.21 + s.phase) * 4;
    for (let y = L.surface; y < L.sandTop; y += 2) {
      const fade = 1 - (y - L.surface) / (L.sandTop - L.surface);
      const a = Math.round(fade * fade * 0.13 * flicker * 40) / 40;
      if (a <= 0) continue;
      ctx.globalAlpha = a;
      rect(ctx, PALETTE.shaft, s.x + sway + (y - L.surface) * s.slant, y, s.width, 2);
    }
  }
  ctx.globalAlpha = 1;
}

function drawSurface(ctx, state) {
  const L = state.layout;
  const t = state.t;
  for (let y = 0; y <= L.surface; y++) {
    for (let x = 0; x < L.width; x++) {
      const v = Math.sin(x * 0.42 + t * 2.1 + y * 0.9) + Math.sin(x * 0.17 - t * 1.3 + y * 1.7);
      if (y === L.surface) {
        if (v > 1.25) rect(ctx, PALETTE.surfaceMid, x, y, 1, 1);
        continue;
      }
      let col = PALETTE.surfaceLo;
      if (v > 1.3) col = PALETTE.surfaceHi;
      else if (v > 0.45) col = PALETTE.surfaceMid;
      ctx.globalAlpha = y === 0 ? 0.95 : 0.85 - y * 0.08;
      rect(ctx, col, x, y, 1, 1);
    }
  }
  ctx.globalAlpha = 1;
  // 水面下閃爍的小光點
  for (let i = 0; i < 14; i++) {
    const x = (i * 37 + Math.floor(t * 6 + i * 3)) % L.width;
    const y = L.surface + 2 + ((i * 13) % 9);
    const on = Math.sin(t * 3 + i * 1.7) > 0.55;
    if (on) {
      ctx.globalAlpha = 0.45;
      rect(ctx, PALETTE.surfaceHi, x, y, 2, 1);
    }
  }
  ctx.globalAlpha = 1;
}

function drawFrond(ctx, state, f) {
  const base = state.layout.sandTop + 2;
  const t = state.t;
  const dark = f.back ? PALETTE.kelpBackDark : PALETTE.kelpDark;
  const main = f.back ? PALETTE.kelpBack : PALETTE.kelp;
  const light = f.back ? PALETTE.kelpBackLight : PALETTE.kelpLight;
  for (let k = 0; k < f.h; k++) {
    const u = k / f.h;
    const sway = Math.sin(t * 0.8 + f.phase + k * 0.09) * Math.pow(u, 1.3) * f.amp
      + Math.sin(t * 1.7 + k * 0.2 + f.phase) * 0.6 * u;
    const x = Math.round(f.x + sway);
    const y = base - k;
    const thick = k > f.h - 6 ? 1 : f.thick;
    rect(ctx, main, x, y, thick, 1);
    rect(ctx, dark, x + thick, y, 1, 1);
    if (thick > 1) rect(ctx, light, x, y, 1, 1);
    if (k > 3 && k < f.h - 3 && k % 5 === 0) {
      const side = (k / 5) % 2 === 0 ? 1 : -1;
      if (side > 0) {
        rect(ctx, main, x + thick + 1, y - 1, 2, 1);
        rect(ctx, light, x + thick + 1, y - 2, 1, 1);
      } else {
        rect(ctx, main, x - 2, y - 1, 2, 1);
        rect(ctx, light, x - 2, y - 2, 1, 1);
      }
    }
  }
}

function drawTufts(ctx, state) {
  const t = state.t;
  const base = state.layout.sandTop + 3;
  for (const tuft of state.scene.tufts) {
    for (let b = 0; b < tuft.blades; b++) {
      const bx = tuft.x + b * 2 - tuft.blades;
      const bh = tuft.h + ((b * 3) % 4);
      for (let k = 0; k < bh; k++) {
        const u = k / bh;
        const sway = Math.round(Math.sin(t * 1.1 + tuft.phase + b) * u * 1.6 + (b - tuft.blades / 2) * u * 0.8);
        const col = k > bh - 2 ? PALETTE.grassLight : k < 2 ? PALETTE.grassDark : PALETTE.grass;
        rect(ctx, col, bx + sway, base - k, 1, 1);
      }
    }
  }
}

function drawSprite(ctx, sprites, kind, frame, dir, x, y) {
  const set = sprites[kind][frame ? 1 : 0];
  ctx.drawImage(dir < 0 ? set.left : set.right, Math.round(x), Math.round(y));
}

function drawFish(ctx, state, sprites) {
  const order = state.fish.slice().sort((a, b) => FISH_SPECS[a.kind].h - FISH_SPECS[b.kind].h);
  for (const f of order) {
    const spec = FISH_SPECS[f.kind];
    const frame = Math.floor(f.anim * 2) % 2;
    drawSprite(ctx, sprites, f.kind, frame, f.dir, f.cx - spec.w / 2, f.cy - spec.h / 2);
  }
}

function drawShrimp(ctx, state, sprites) {
  for (const s of state.shrimp) {
    const frame = s.mode === 'walk' ? Math.floor(s.anim) % 2 : 0;
    const y = shrimpGround(state, s) - SHRIMP_SIZE.h + Math.round(s.hop);
    drawSprite(ctx, sprites, 'shrimp', frame, s.dir, s.x, y);
  }
}

function drawJelly(ctx, state) {
  const j = state.jelly;
  const bell = jellyBellRows(j.pulse);
  const top = Math.round(j.cy);
  const cx = Math.round(j.cx);
  const t = state.t;
  // 階梯式像素光暈
  ctx.globalAlpha = 0.06;
  rect(ctx, PALETTE.jellyGlow, cx - bell.width / 2 - 6, top - 4, bell.width + 12, bell.height + 10);
  ctx.globalAlpha = 0.07;
  rect(ctx, PALETTE.jellyGlow, cx - bell.width / 2 - 3, top - 2, bell.width + 6, bell.height + 5);
  // 觸手
  const rimY = top + bell.height;
  const strands = [-5, -3, -1, 1, 3, 5];
  strands.forEach((sx, i) => {
    const len = 13 + ((i * 5) % 8) - Math.round(j.pulse * 3);
    for (let k = 0; k < len; k++) {
      const wave = Math.round(Math.sin(t * 1.6 + i * 1.3 + k * 0.35) * (k / len) * 2.5);
      ctx.globalAlpha = 0.85 - (k / len) * 0.65;
      rect(ctx, k % 4 === 0 ? PALETTE.jellyLight : PALETTE.jellyFill, cx + sx + wave, rimY + k, 1, 1);
    }
  });
  [-1, 1].forEach((sx, i) => {
    const len = 9 - Math.round(j.pulse * 2);
    for (let k = 0; k < len; k++) {
      const wave = Math.round(Math.sin(t * 1.2 + i * 2 + k * 0.4) * (k / len) * 1.5);
      ctx.globalAlpha = 0.8 - (k / len) * 0.4;
      rect(ctx, PALETTE.jellyArm, cx + sx + wave - (sx < 0 ? 1 : 0), rimY + k, 2, 1);
    }
  });
  // 鐘體
  for (let r = 0; r < bell.height; r++) {
    const hw = bell.rows[r];
    const y = top + r;
    ctx.globalAlpha = 0.78;
    rect(ctx, PALETTE.jellyFill, cx - hw, y, hw * 2, 1);
    ctx.globalAlpha = 0.95;
    rect(ctx, PALETTE.jellyOutline, cx - hw, y, 1, 1);
    rect(ctx, PALETTE.jellyOutline, cx + hw - 1, y, 1, 1);
    if (r === 0) rect(ctx, PALETTE.jellyOutline, cx - hw, y, hw * 2, 1);
    if (r === 1 || r === 2) rect(ctx, PALETTE.jellyLight, cx - hw + 2, y, Math.max(1, Math.round(hw * 0.6)), 1);
    if (r === bell.height - 1) {
      for (let x = -hw; x < hw; x += 2) rect(ctx, PALETTE.jellyOutline, cx + x, y + 1, 1, 1);
    }
  }
  ctx.globalAlpha = 0.9;
  rect(ctx, PALETTE.jellyDots, cx - 2, top + 3, 1, 1);
  rect(ctx, PALETTE.jellyDots, cx + 2, top + 4, 1, 1);
  rect(ctx, PALETTE.jellyDots, cx, top + 2, 1, 1);
  ctx.globalAlpha = 1;
}

function drawPellets(ctx, state) {
  for (const p of state.pellets) {
    const x = Math.round(p.x);
    const y = Math.round(p.y);
    const fade = p.landed && p.landedFor > 10 ? 0.5 : 1;
    ctx.globalAlpha = fade;
    rect(ctx, p.landed ? PALETTE.pelletDark : PALETTE.pellet, x, y, 2, 2);
    rect(ctx, PALETTE.pelletDark, x + 1, y + 1, 1, 1);
    if (!p.landed && p.variant !== 2) rect(ctx, PALETTE.pelletHi, x, y, 1, 1);
  }
  ctx.globalAlpha = 1;
}

function drawBubbles(ctx, state) {
  for (const b of state.bubbles) {
    const x = Math.round(b.x);
    const y = Math.round(b.y);
    if (b.size === 0) {
      ctx.globalAlpha = 0.75;
      rect(ctx, PALETTE.bubbleRim, x, y, 1, 1);
    } else if (b.size === 1) {
      ctx.globalAlpha = 0.35;
      rect(ctx, PALETTE.bubbleFill, x, y, 2, 2);
      ctx.globalAlpha = 0.9;
      rect(ctx, PALETTE.bubbleRim, x + 1, y + 1, 1, 1);
      rect(ctx, PALETTE.bubbleHi, x, y, 1, 1);
    } else {
      ctx.globalAlpha = 0.3;
      rect(ctx, PALETTE.bubbleFill, x, y, 3, 3);
      ctx.globalAlpha = 0.85;
      rect(ctx, PALETTE.bubbleRim, x + 1, y - 1, 1, 1);
      rect(ctx, PALETTE.bubbleRim, x + 1, y + 3, 1, 1);
      rect(ctx, PALETTE.bubbleRim, x - 1, y + 1, 1, 1);
      rect(ctx, PALETTE.bubbleRim, x + 3, y + 1, 1, 1);
      rect(ctx, PALETTE.bubbleRim, x, y, 1, 1);
      rect(ctx, PALETTE.bubbleRim, x + 2, y + 2, 1, 1);
      rect(ctx, PALETTE.bubbleHi, x, y, 1, 1);
    }
  }
  ctx.globalAlpha = 1;
}

function drawSparkles(ctx, state) {
  for (const s of state.sparkles) {
    const u = s.age / s.life;
    const x = Math.round(s.x);
    const y = Math.round(s.y);
    const r = u < 0.33 ? 1 : u < 0.7 ? 2 : 1;
    ctx.globalAlpha = 1 - u * 0.6;
    rect(ctx, PALETTE.sparkleCore, x, y, 1, 1);
    for (let k = 1; k <= r; k++) {
      rect(ctx, PALETTE.sparkle, x + k, y, 1, 1);
      rect(ctx, PALETTE.sparkle, x - k, y, 1, 1);
      rect(ctx, PALETTE.sparkle, x, y + k, 1, 1);
      rect(ctx, PALETTE.sparkle, x, y - k, 1, 1);
    }
    if (u > 0.3 && u < 0.75) {
      rect(ctx, PALETTE.sparkle, x + 2, y - 2, 1, 1);
      rect(ctx, PALETTE.sparkle, x - 2, y + 2, 1, 1);
    }
  }
  ctx.globalAlpha = 1;
}

function drawCaustics(ctx, state) {
  const L = state.layout;
  const t = state.t;
  ctx.globalAlpha = 0.28;
  for (let i = 0; i < Math.round(L.width / 6); i++) {
    const x = (i * 23) % L.width;
    const y = L.sandTop + 1 + ((i * 7) % 4);
    if (Math.sin(t * 0.9 + i * 2.3) > 0.4) rect(ctx, '#fff2c4', x + Math.round(Math.sin(t * 0.5 + i) * 2), y, 2, 1);
  }
  ctx.globalAlpha = 1;
}

export function renderAquarium(ctx, state, art) {
  ctx.imageSmoothingEnabled = false;
  ctx.drawImage(art.background, 0, 0);
  drawCaustics(ctx, state);
  drawShafts(ctx, state);
  for (const f of state.scene.fronds) if (f.back) drawFrond(ctx, state, f);
  ctx.drawImage(art.scenery, 0, 0);
  for (const f of state.scene.fronds) if (!f.back) drawFrond(ctx, state, f);
  drawJelly(ctx, state);
  drawFish(ctx, state, art.sprites);
  drawShrimp(ctx, state, art.sprites);
  drawPellets(ctx, state);
  drawBubbles(ctx, state);
  drawTufts(ctx, state);
  drawSparkles(ctx, state);
  drawSurface(ctx, state);
}

export function mountPixelAquarium(opts) {
  const doc = (opts && opts.doc) || document;
  const win = (opts && opts.win) || window;
  const canvas = doc.querySelector('[data-aquarium-canvas]');
  if (!canvas) return null;
  const ctx = canvas.getContext('2d', { alpha: false });
  const sprites = buildSprites(doc);
  let state = null;
  let art = null;
  let scale = 1;

  function measure() {
    const vw = Math.max(1, win.innerWidth || doc.documentElement.clientWidth || 1);
    const vh = Math.max(1, win.innerHeight || doc.documentElement.clientHeight || 1);
    const dpr = win.devicePixelRatio || 1;
    scale = pixelScaleFor(vw, vh, dpr);
    const W = Math.ceil((vw * dpr) / scale);
    const H = Math.ceil((vh * dpr) / scale);
    return { W, H, dpr };
  }

  function rebuildArt() {
    const L = state.layout;
    art = {
      background: pixelsToCanvas(doc, L.width, L.height, buildBackgroundPixels(L)),
      scenery: pixelsToCanvas(doc, L.width, L.height, buildSceneryPixels(L, state.scene)),
      sprites
    };
  }

  function applySize() {
    const { W, H, dpr } = measure();
    if (!state) state = createAquarium({ width: W, height: H, seed: (Date.now() & 0xffff) + 1202 });
    else resizeAquarium(state, W, H);
    const L = state.layout;
    canvas.width = L.width;
    canvas.height = L.height;
    canvas.style.width = (L.width * scale) / dpr + 'px';
    canvas.style.height = (L.height * scale) / dpr + 'px';
    rebuildArt();
  }

  applySize();

  let resizeTimer = 0;
  win.addEventListener('resize', () => {
    win.clearTimeout(resizeTimer);
    resizeTimer = win.setTimeout(applySize, 120);
  });

  const corner = doc.querySelector('[data-aquarium-corner]');
  if (corner) {
    const stop = (ev) => { if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation(); };
    corner.addEventListener('pointerdown', stop);
    corner.addEventListener('click', stop);
  }

  canvas.addEventListener('pointerdown', (ev) => {
    if (!shouldDropFoodFromEvent(ev)) return;
    const r = canvas.getBoundingClientRect();
    if (!r.width || !r.height) return;
    const x = ((ev.clientX - r.left) / r.width) * state.layout.width;
    const y = ((ev.clientY - r.top) / r.height) * state.layout.height;
    dropFood(state, x, y);
  });

  let last = 0;
  function frame(now) {
    const dt = last ? (now - last) / 1000 : 0;
    last = now;
    // 子步進讓 30fps 的手機也算得穩
    let left = Math.min(0.25, dt);
    while (left > 0) {
      const step = Math.min(1 / 30, left);
      stepAquarium(state, step);
      left -= step;
    }
    renderAquarium(ctx, state, art);
    win.requestAnimationFrame(frame);
  }
  renderAquarium(ctx, state, art);
  win.requestAnimationFrame(frame);

  const status = mountAquariumStatus({
    doc,
    win,
    fetchFn: (opts && opts.fetchFn) || (win && typeof win.fetch === 'function' ? win.fetch.bind(win) : undefined),
    intervalMs: opts && opts.statusIntervalMs
  });

  return {
    getState: () => state,
    drop: (x, y) => dropFood(state, x, y),
    getStatus: () => status && status.getView ? status.getView() : null,
    destroy() {
      if (!status) return;
      if (typeof status.stop === 'function') status.stop();
      else if (typeof status.destroy === 'function') status.destroy();
    }
  };
}

if (typeof window !== 'undefined' && typeof document !== 'undefined') {
  const target = legacyRedirectTarget(window.location && window.location.search);
  if (target) {
    window.location.replace(target);
  } else {
    window.PunchclockAquarium = mountPixelAquarium({ doc: document, win: window });
  }
}
