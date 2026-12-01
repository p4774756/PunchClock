/** 首頁：滿版復古像素風水族箱（#1202／#1214）。掛網看魚、餵食養成，點一下灑飼料。 */

import {
  FISH_SPECS, JELLY_SIZE, SHRIMP_SIZE, createAquarium, dropFood, fishScale, pixelScaleFor,
  resizeAquarium, shrimpGround, stepAquarium
} from './pixel-aquarium-sim.js';
import {
  PALETTE, buildBackgroundPixels, buildSceneryPixels, gridToPixels, jellyBellRows, spriteGrid
} from './pixel-aquarium-art.js';
import { mountAquariumStatus, shouldDropFoodFromEvent } from './pixel-aquarium-status.js';
import {
  applyRaisingToAquarium, collectPearlLocal, emptyRaisingSnapshot, hitAlgae, hitPearl,
  scrubAlgaeLocal, stepRaisingFx
} from './pixel-aquarium-raising.js';
import { mountAquariumDrawer } from './pixel-aquarium-drawer.js';

export const AQUARIUM_API = '/api/aquarium';
export const AQUARIUM_ACTION_API = '/api/aquarium/action';
export const AQUARIUM_POLL_MS = 15000;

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

const SPRITE_KINDS = [
  'clown', 'tang', 'tetra', 'shrimp', 'puffer', 'angelfish', 'turtle',
  'pearl', 'heart', 'plusOne', 'algae',
  'treasure_chest', 'glowing_coral', 'shell_lamp', 'mini_shipwreck'
];

function buildSprites(doc) {
  const out = {};
  for (const kind of SPRITE_KINDS) {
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

function drawSpriteScaled(ctx, sprites, kind, frame, dir, cx, cy, scale) {
  const set = sprites[kind] && sprites[kind][frame ? 1 : 0];
  if (!set) return;
  const img = dir < 0 ? set.left : set.right;
  const s = scale > 0 ? scale : 1;
  const w = Math.max(1, Math.round(img.width * s));
  const h = Math.max(1, Math.round(img.height * s));
  ctx.drawImage(img, Math.round(cx - w / 2), Math.round(cy - h / 2), w, h);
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
    const frame = Math.floor(f.anim * 2) % 2;
    drawSpriteScaled(ctx, sprites, f.kind, frame, f.dir, f.cx, f.cy, fishScale(f));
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


/** 柔和的像素風橢圓光暈：依距離分階透明，避免出現方形光盒。 */
function drawPixelHalo(ctx, color, cx, cy, rx, ry, maxAlpha) {
  const ox = Math.round(cx);
  const oy = Math.round(cy);
  const hr = Math.max(2, Math.round(rx));
  const vr = Math.max(2, Math.round(ry));
  const steps = 4;
  for (let y = -vr; y <= vr; y++) {
    for (let x = -hr; x <= hr; x++) {
      const d = Math.hypot(x / hr, y / vr);
      if (d > 1) continue;
      const band = Math.round((1 - d) * steps) / steps;
      const a = (maxAlpha || 0.2) * band;
      if (a < 0.03) continue;
      ctx.globalAlpha = a;
      rect(ctx, color, ox + x, oy + y, 1, 1);
    }
  }
  ctx.globalAlpha = 1;
}

function drawDecor(ctx, state, sprites) {
  const L = state.layout;
  const S = L.sandTop;
  const W = L.width;
  const t = state.t;
  const active = state.activeDecor || [];
  const slot = {
    treasure_chest: { x: Math.round(W * 0.46), y: S - 1, kind: 'treasure_chest' },
    glowing_coral: { x: Math.round(W * 0.68), y: S - 1, kind: 'glowing_coral' },
    shell_lamp: { x: Math.round(W * 0.33), y: S - 1, kind: 'shell_lamp' },
    mini_shipwreck: { x: Math.round(W * 0.22), y: S + 2, kind: 'mini_shipwreck' }
  };
  for (const id of ['mini_shipwreck', 'treasure_chest', 'glowing_coral', 'shell_lamp']) {
    if (active.indexOf(id) < 0) continue;
    const s = slot[id];
    const frame = (id === 'shell_lamp' || id === 'glowing_coral' || id === 'treasure_chest')
      && Math.sin(t * (id === 'shell_lamp' ? 2.2 : 1.4)) > 0 ? 1 : 0;
    const set = sprites[s.kind] && sprites[s.kind][frame];
    if (!set) continue;
    const img = set.right;
    const imgCx = s.x;
    const imgCy = s.y - img.height / 2;
    if (id === 'shell_lamp') {
      drawPixelHalo(ctx, PALETTE.lampGlow, imgCx, imgCy - 1, img.width * 0.95, img.height * 0.9, 0.22);
    }
    if (id === 'glowing_coral') {
      drawPixelHalo(ctx, PALETTE.coralGlow, imgCx, imgCy, img.width * 0.85, img.height * 0.8, 0.2);
    }
    ctx.globalAlpha = 1;
    ctx.drawImage(img, Math.round(s.x - img.width / 2), Math.round(s.y - img.height));
  }
}

function drawPearls(ctx, state, sprites) {
  for (const p of state.pearlsOnSand || []) {
    const frame = Math.sin((state.t + (p.glow || 0)) * 4) > 0 ? 1 : 0;
    const set = sprites.pearl && sprites.pearl[frame];
    ctx.globalAlpha = 0.28;
    rect(ctx, PALETTE.pearlGlow, Math.round(p.x) - 3, Math.round(p.y) - 3, 7, 7);
    ctx.globalAlpha = 1;
    if (set) ctx.drawImage(set.right, Math.round(p.x - set.right.width / 2), Math.round(p.y - set.right.height / 2));
  }
}

function drawAlgae(ctx, state, sprites) {
  for (const a of state.algae || []) {
    const frame = Math.floor((a.age || 0) * 0.6) % 2;
    const set = sprites.algae && sprites.algae[frame];
    ctx.globalAlpha = 0.55;
    if (set) ctx.drawImage(set.right, Math.round(a.x - set.right.width / 2), Math.round(a.y - set.right.height / 2));
    else {
      rect(ctx, PALETTE.algae, Math.round(a.x) - 3, Math.round(a.y) - 2, 6, 4);
    }
  }
  ctx.globalAlpha = 1;
}

function drawHearts(ctx, state, sprites) {
  for (const h of state.hearts || []) {
    const set = sprites.heart && sprites.heart[0];
    ctx.globalAlpha = Math.max(0, 1 - h.age / h.life);
    if (set) ctx.drawImage(set.right, Math.round(h.x - set.right.width / 2), Math.round(h.y - set.right.height / 2));
    else {
      rect(ctx, PALETTE.heart, Math.round(h.x), Math.round(h.y), 2, 2);
    }
  }
  ctx.globalAlpha = 1;
}

function drawFloats(ctx, state, sprites) {
  for (const f of state.floats || []) {
    const set = sprites.plusOne && sprites.plusOne[0];
    ctx.globalAlpha = Math.max(0, 1 - f.age / f.life);
    if (set) ctx.drawImage(set.right, Math.round(f.x - set.right.width / 2), Math.round(f.y - set.right.height));
    else {
      ctx.fillStyle = PALETTE.sparkleCore;
      ctx.fillRect(Math.round(f.x), Math.round(f.y), 5, 5);
    }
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
  drawDecor(ctx, state, art.sprites);
  drawAlgae(ctx, state, art.sprites);
  drawJelly(ctx, state);
  drawFish(ctx, state, art.sprites);
  drawShrimp(ctx, state, art.sprites);
  drawPellets(ctx, state);
  drawPearls(ctx, state, art.sprites);
  drawBubbles(ctx, state);
  drawTufts(ctx, state);
  drawSparkles(ctx, state);
  drawHearts(ctx, state, art.sprites);
  drawFloats(ctx, state, art.sprites);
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

  const fetchFn = (opts && opts.fetchFn) || (win && typeof win.fetch === 'function' ? win.fetch.bind(win) : undefined);
  let raisingSnapshot = emptyRaisingSnapshot();
  let pollTimer = 0;
  const drawer = mountAquariumDrawer({
    doc,
    snapshot: raisingSnapshot,
    onUnlock: (id) => postAction('unlock_decor', { id }),
    onToggleDecor: (id) => postAction('toggle_decor', { id })
  });

  function applyRemote(body) {
    if (!body || body.success === false) return raisingSnapshot;
    raisingSnapshot = applyRaisingToAquarium(state, body);
    if (drawer && typeof drawer.render === 'function') drawer.render(raisingSnapshot);
    return raisingSnapshot;
  }

  async function refreshRaising() {
    if (typeof fetchFn !== 'function') return raisingSnapshot;
    try {
      const res = await fetchFn(AQUARIUM_API, { headers: { Accept: 'application/json' } });
      if (!res || !res.ok) return raisingSnapshot;
      const body = await res.json();
      return applyRemote(body);
    } catch (err) {
      return raisingSnapshot;
    }
  }

  async function postAction(action, extra) {
    if (typeof fetchFn !== 'function') return raisingSnapshot;
    const payload = Object.assign({ action }, extra || {});
    try {
      const res = await fetchFn(AQUARIUM_ACTION_API, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify(payload)
      });
      if (!res) return raisingSnapshot;
      const body = await res.json();
      if (body && body.success !== false) applyRemote(body);
      return body;
    } catch (err) {
      return raisingSnapshot;
    }
  }

  canvas.addEventListener('pointerdown', (ev) => {
    if (!shouldDropFoodFromEvent(ev)) return;
    const r = canvas.getBoundingClientRect();
    if (!r.width || !r.height) return;
    const x = ((ev.clientX - r.left) / r.width) * state.layout.width;
    const y = ((ev.clientY - r.top) / r.height) * state.layout.height;
    const pearl = hitPearl(state, x, y);
    if (pearl) {
      collectPearlLocal(state, pearl);
      postAction('collect_pearl', { id: pearl.id });
      return;
    }
    const algae = hitAlgae(state, x, y);
    if (algae) {
      scrubAlgaeLocal(state, algae);
      postAction('scrub_algae', { id: algae.id });
      return;
    }
    dropFood(state, x, y);
    postAction('feed', { x: x / state.layout.width, y: y / state.layout.height });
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
      stepRaisingFx(state, step);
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
    fetchFn,
    intervalMs: opts && opts.statusIntervalMs
  });
  const pollMs = (opts && opts.raisingIntervalMs) || AQUARIUM_POLL_MS;
  refreshRaising();
  if (win && typeof win.setInterval === 'function' && pollMs > 0) {
    pollTimer = win.setInterval(refreshRaising, pollMs);
  }

  return {
    getState: () => state,
    drop: (x, y) => dropFood(state, x, y),
    getStatus: () => status && status.getView ? status.getView() : null,
    getRaising: () => raisingSnapshot,
    refreshRaising,
    postAction,
    getDrawer: () => drawer,
    destroy() {
      if (pollTimer && win && typeof win.clearInterval === 'function') win.clearInterval(pollTimer);
      if (drawer && typeof drawer.close === 'function') drawer.close();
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
