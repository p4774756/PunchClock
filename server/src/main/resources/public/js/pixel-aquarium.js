/**
 * 首頁：滿版復古像素風水族箱（#1202／#1221）。掛網看魚，點水面灑飼料、長按吐泡泡、點魚逗牠。
 * #1235：全站共養（同一缸魚、自然壽命世代交替、3 種飼料、放想放的魚）。
 * #1238：吃飽的魚會暫時悠哉慢游，標籤自然接上「・吃飽了」。
 */

import {
  ALWAYS_DECOR, CORAL_PULSE_TIME, FISH_SPECS, POINTER_HOLD_MS, decorSlots,
  createAquarium, createTouchController, critterSize, dropFood, fishScale, pixelScaleFor,
  resizeAquarium, shrimpGround, spawnBubble, stepAquarium
} from './pixel-aquarium-sim.js';
import {
  createSub, createSubInput, drawSub, drawSubBeam, hitSub, keyAxis, resizeSub, stepSub, drawSubLights, subParkSpot
} from './pixel-aquarium-sub.js';
import { createSubSync } from './pixel-aquarium-subsync.js';
import {
  REFRESH_MS, applyTankToAquarium, creatureCaption, fetchTankState, hitCreature, loadFoodPreference,
  mountRaisingPanel, mountToast, parseTankState, releaseFish, saveFoodPreference, stepRaisingFx,
  tintPixels, lookPixels, normalizeSpriteVariant, waterText, fillMurk, drawBones, boneWidth, corpseBob, tankNowMs
} from './pixel-aquarium-tank.js';
import {
  PALETTE, buildBackgroundPixels, buildFarLayers, FAR_MARGIN, buildSceneryPixels, gridToPixels, jellyBellRows, spriteGrid, snailWallGrid
} from './pixel-aquarium-art.js';
import { mountAquariumStatus, shouldDropFoodFromEvent } from './pixel-aquarium-status.js';
import { mountAquariumOverlay, isAquariumOverlayOpen } from './pixel-aquarium-overlay.js';
import { mountAquariumAudio } from './pixel-aquarium-audio.js';
import { mountAuthorCard } from './pixel-aquarium-author.js';
import { hermitVisual } from './pixel-aquarium-hermit.js';
import { CREATURE_KINDS, creatureFrames, fogPixels, DEPTH_LEVELS, depthLevelOf } from './pixel-aquarium-shade.js';
import { createFpv, createFpvInput, enterFpv, leaveFpv, stepFpv, fpvAxis } from './pixel-aquarium-fpv.js';
import { mountFpvView } from './pixel-aquarium-fpv-view.js';
import { snailVisual } from './pixel-aquarium-snail.js';
import { refreshDaylight } from './pixel-aquarium-daylight.js';
import {
  createLight, drawDust, drawLightCaustics, drawLightRays, resizeLight, stepLight
} from './pixel-aquarium-light.js';
import {
  FAR_FISH_COLORS, FAR_REEF_COLOR, FAR_REEF_LIGHT, NEAR_FROND_COLOR, NEAR_FROND_LIGHT,
  setParallaxPointer, setReducedMotion
} from './pixel-aquarium-depth.js';
import {
  applyRemoteAction, applyViewersBadge, denormalizePoint, mountAquariumSync, normalizePoint
} from './pixel-aquarium-sync.js';

/** #1300 蘋果螺：在底砂上左右爬，或貼在左右玻璃上上下爬。 */
function drawSnail(ctx, state, sprites) {
  if (!state.snail) return;
  const v = snailVisual(state);
  if (v.surface === 'wall') {
    const set = sprites.snailWall && sprites.snailWall[v.frame ? 1 : 0];
    const img = set && set[(v.side < 0 ? 'left' : 'right') + (v.up ? 'Up' : 'Down')];
    if (!img) return;
    const x = v.side < 0 ? Math.round(v.x - 1) : Math.round(v.x - img.width + 1);
    ctx.drawImage(img, x, Math.round(v.y - img.height / 2));
    return;
  }
  const set = sprites.snail && sprites.snail[v.frame ? 1 : 0];
  if (!set) return;
  const img = v.dir < 0 ? set.left : set.right;
  ctx.drawImage(img, Math.round(v.x - img.width / 2), Math.round(v.ground - img.height + 1));
}

/** #1300 真實時間日夜燈光：整缸蓋一層很淡的色溫（夜燈模式開著時讓給夜燈）。 */
function drawDaylight(ctx, state) {
  const d = state.daylight;
  if (!d || !(d.alpha > 0 || d.tint > 0)) return;
  if (state.decorFx && state.decorFx.night) return;
  const L = state.layout;
  if (d.tint > 0) {
    // 色溫用柔光疊色：黃昏暖金、清晨微藍，不會把畫面洗成灰
    const prev = ctx.globalCompositeOperation;
    ctx.globalCompositeOperation = 'soft-light';
    ctx.globalAlpha = d.tint;
    rect(ctx, d.color, 0, 0, L.width, L.height);
    ctx.globalCompositeOperation = prev || 'source-over';
  }
  if (d.alpha > 0) {
    ctx.globalAlpha = d.alpha;
    rect(ctx, d.shadeColor, 0, 0, L.width, L.height);
  }
  ctx.globalAlpha = 1;
}

/** #1306 夜燈模式調暗的程度；喜好記在本機。 */
export const NIGHT_SHADE_ALPHA = 0.42;
export const NIGHT_LIGHT_KEY = 'punchclock.aquarium.nightLight';

export function loadNightLight(win) {
  try {
    return !!(win && win.localStorage && win.localStorage.getItem(NIGHT_LIGHT_KEY) === '1');
  } catch (err) {
    return false;
  }
}

export function saveNightLight(win, on) {
  try {
    if (win && win.localStorage) win.localStorage.setItem(NIGHT_LIGHT_KEY, on ? '1' : '0');
  } catch (err) {
    /* 無痕模式等不能存就算了 */
  }
}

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
  'clown', 'tang', 'tetra', 'shrimp', 'puffer', 'angelfish', 'turtle', 'seahorse', 'crab', 'hermit', 'snail',
  'heart', 'algae',
  'treasure_chest', 'glowing_coral', 'shell_lamp', 'pearl'
];

/** #1440 階段／死亡外觀（pale 幼魚、dark 長老魚、ghost 翻白肚）；沒有 look 原樣回傳。 */
function withLook(data, look, width) {
  return look ? lookPixels(data, look, width) : data;
}

function buildSprites(doc) {
  const out = {};
  const raw = {};
  for (const kind of SPRITE_KINDS) {
    raw[kind] = [];
    // #1338 生物加明暗／外框／亮邊／眼睛反光，魚類 4 格擺尾；載入時做一次，之後都是快取
    const grids = CREATURE_KINDS.indexOf(kind) >= 0 ? creatureFrames(kind, spriteGrid) : [0, 1].map((f) => spriteGrid(kind, f));
    out[kind] = grids.map((grid, frame) => {
      const right = gridToPixels(grid, false);
      const left = gridToPixels(grid, true);
      raw[kind][frame] = { right, left };
      return {
        right: pixelsToCanvas(doc, right.width, right.height, right.data),
        left: pixelsToCanvas(doc, left.width, left.height, left.data)
      };
    });
  }
  // #1300 蘋果螺貼玻璃的四種方向
  out.snailWall = [0, 1].map((frame) => {
    const o = {};
    for (const side of [-1, 1]) {
      for (const up of [true, false]) {
        const px = gridToPixels(snailWallGrid(frame, side, up), false);
        o[(side < 0 ? 'left' : 'right') + (up ? 'Up' : 'Down')] = pixelsToCanvas(doc, px.width, px.height, px.data);
      }
    }
    return o;
  });
  // #1338 景深：遠處的生物偏藍帶霧（第一次用到才做，之後快取）
  Object.defineProperty(out, 'fogged', {
    enumerable: false,
    value(kind, level, variant, look) {
      const lv = DEPTH_LEVELS[level];
      if (!lv || !lv.fog || !raw[kind]) return out.variant && (variant || look) ? out.variant(kind, variant, look) : out[kind];
      const v = normalizeSpriteVariant(variant);
      const key = '__f' + level + ':' + (v || '') + ':' + (look || '') + ':' + kind;
      if (!out[key]) {
        out[key] = raw[kind].map((px) => {
          const rd = withLook(v ? tintPixels(px.right.data, v) : px.right.data, look, px.right.width);
          const ld = withLook(v ? tintPixels(px.left.data, v) : px.left.data, look, px.left.width);
          return {
            right: pixelsToCanvas(doc, px.right.width, px.right.height, fogPixels(rd, lv.fog)),
            left: pixelsToCanvas(doc, px.left.width, px.left.height, fogPixels(ld, lv.fog))
          };
        });
      }
      return out[key];
    }
  });
  // #1235 花色變化：第一次用到才做色相微調，之後快取
  Object.defineProperty(out, 'variant', {
    enumerable: false,
    value(kind, variant, look) {
      const v = normalizeSpriteVariant(variant);
      if ((!v && !look) || !raw[kind]) return out[kind];
      const key = '__v' + v + ':' + (look || '') + ':' + kind;
      if (!out[key]) {
        out[key] = raw[kind].map((px) => ({
          right: pixelsToCanvas(doc, px.right.width, px.right.height, withLook(v ? tintPixels(px.right.data, v) : px.right.data, look, px.right.width)),
          left: pixelsToCanvas(doc, px.left.width, px.left.height, withLook(v ? tintPixels(px.left.data, v) : px.left.data, look, px.left.width))
        }));
      }
      return out[key];
    }
  });
  return out;
}

function spriteSet(sprites, kind, variant, look) {
  if ((variant || look) && typeof sprites.variant === 'function') return sprites.variant(kind, variant, look);
  return sprites[kind];
}

function drawSpriteScaled(ctx, sprites, kind, frame, dir, cx, cy, scale, variant, level, squeeze, look, flipY) {
  const sets = level > 0 && typeof sprites.fogged === 'function' ? sprites.fogged(kind, level, variant, look) : spriteSet(sprites, kind, variant, look);
  const set = sets && sets[(frame | 0) % sets.length];
  if (!set) return;
  const img = dir < 0 ? set.left : set.right;
  const s = scale > 0 ? scale : 1;
  const w = Math.max(1, Math.round(img.width * s * (squeeze > 0 ? squeeze : 1)));
  const h = Math.max(1, Math.round(img.height * s));
  if (flipY) {
    // #1440 翻白肚：上下顛倒
    ctx.save();
    ctx.translate(0, Math.round(cy));
    ctx.scale(1, -1);
    ctx.drawImage(img, Math.round(cx - w / 2), -Math.round(h / 2), w, h);
    ctx.restore();
    return;
  }
  ctx.drawImage(img, Math.round(cx - w / 2), Math.round(cy - h / 2), w, h);
}

function rect(ctx, color, x, y, w, h) {
  ctx.fillStyle = color;
  ctx.fillRect(Math.round(x), Math.round(y), w, h);
}

/** #1301 遠景層：淡淡的礁石輪廓與帶水色的小遠景魚，跟滑鼠同方向小幅位移。 */
function drawFarLayer(ctx, state, art) {
  const d = state.depth;
  if (!d) return;
  const ox = Math.round(d.offset.far.x);
  const oy = Math.round(d.offset.far.y);
  // #1338 霧化剪影是載入時一次畫好的（三層礁岩拱門＋海草林），這裡只貼圖＋視差位移
  // #1338b 三層各用不同視差倍率（越近動越多），遠到近依序貼
  if (art && art.farLayers) {
    for (const fl of art.farLayers) ctx.drawImage(fl.canvas, -FAR_MARGIN + Math.round(d.offset.far.x * fl.par), Math.round(d.offset.far.y * fl.par));
  } else if (art && art.far) ctx.drawImage(art.far, -FAR_MARGIN + ox, oy);
  ctx.globalAlpha = 0.55;
  for (const f of d.farFish) {
    const col = FAR_FISH_COLORS[f.hue % FAR_FISH_COLORS.length];
    const x = Math.round(f.x) + ox;
    const y = Math.round(f.y + Math.sin(f.phase * 0.9) * 1.2) + oy;
    rect(ctx, col, x - Math.floor(f.w / 2), y, f.w, 2);
    const tail = f.dir > 0 ? x - Math.floor(f.w / 2) - 1 : x + Math.ceil(f.w / 2);
    rect(ctx, col, tail, y - (Math.floor(f.phase * 3) % 2), 1, 2);
  }
  ctx.globalAlpha = 1;
}

/** #1301 後層光束：較寬、較淡、擺得較慢，跟遠景一起位移；與日夜燈光倍率一起調。 */
function drawBackShafts(ctx, state) {
  const L = state.layout;
  const t = state.t;
  const d = state.depth;
  const ox = d ? d.offset.far.x : 0;
  const boost = state.daylight && Number.isFinite(state.daylight.shaft) ? state.daylight.shaft : 1;
  for (const s of state.scene.shafts) {
    const sway = Math.sin(t * 0.12 + s.phase * 1.3) * 6;
    const flicker = 0.8 + 0.2 * Math.sin(t * 0.3 + s.phase);
    for (let y = L.surface; y < L.sandTop; y += 3) {
      const fade = 1 - (y - L.surface) / (L.sandTop - L.surface);
      const a = Math.round(fade * 0.11 * flicker * boost * 40) / 40;
      if (a <= 0) continue;
      ctx.globalAlpha = a;
      rect(ctx, PALETTE.shaft, s.x + 7 + sway + ox + (y - L.surface) * s.slant * 0.7, y, Math.round(s.width * 1.8), 3);
    }
  }
  ctx.globalAlpha = 1;
}

/** #1301 近景層：半透明前景水草與貼近玻璃的大氣泡，跟滑鼠反方向位移較多。 */
function drawNearLayer(ctx, state) {
  const d = state.depth;
  if (!d) return;
  const L = state.layout;
  const ox = Math.round(d.offset.near.x);
  const oy = Math.round(d.offset.near.y);
  const t = state.t;
  ctx.globalAlpha = 0.6;
  for (const f of d.fronds) {
    const base = L.sandTop + 6 + oy;
    for (let k = 0; k < f.h; k++) {
      const u = k / f.h;
      const sway = Math.sin(t * 0.6 + f.phase + k * 0.08) * Math.pow(u, 1.2) * f.amp;
      const x = Math.round(f.x + sway) + ox;
      const thick = k > f.h - 5 ? 1 : f.thick;
      rect(ctx, NEAR_FROND_COLOR, x, base - k, thick, 1);
      rect(ctx, NEAR_FROND_LIGHT, x, base - k, 1, 1);
      if (k % 5 === 0 && k > 3 && k < f.h - 3) {
        const side = (k / 5) % 2 === 0;
        rect(ctx, NEAR_FROND_COLOR, side ? x + thick : x - 3, base - k - 1, 3, 2);
      }
    }
  }
  for (const b of d.bubbles) {
    const x = Math.round(b.x + Math.sin(b.phase) * 1.5) + ox;
    const y = Math.round(b.y) + oy;
    const r = b.r;
    ctx.globalAlpha = 0.5;
    rect(ctx, PALETTE.bubbleRim, x - r + 1, y - r, r * 2 - 2, 1);
    rect(ctx, PALETTE.bubbleRim, x - r + 1, y + r - 1, r * 2 - 2, 1);
    rect(ctx, PALETTE.bubbleRim, x - r, y - r + 1, 1, r * 2 - 2);
    rect(ctx, PALETTE.bubbleRim, x + r - 1, y - r + 1, 1, r * 2 - 2);
    ctx.globalAlpha = 0.8;
    rect(ctx, PALETTE.bubbleHi, x - r + 2, y - r + 2, 1, 1);
  }
  ctx.globalAlpha = 1;
}

function drawShafts(ctx, state) {
  const L = state.layout;
  const t = state.t;
  // #1300 日夜：夜晚光束變淡、黃昏稍強
  const boost = state.daylight && Number.isFinite(state.daylight.shaft) ? state.daylight.shaft : 1;
  for (const s of state.scene.shafts) {
    const flicker = 0.75 + 0.25 * Math.sin(t * 0.5 + s.phase);
    const sway = Math.sin(t * 0.21 + s.phase) * 4;
    for (let y = L.surface; y < L.sandTop; y += 2) {
      const fade = 1 - (y - L.surface) / (L.sandTop - L.surface);
      const a = Math.round(fade * fade * 0.2 * flicker * boost * 40) / 40;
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
  const set = sprites[kind][(frame | 0) % sprites[kind].length];
  ctx.drawImage(dir < 0 ? set.left : set.right, Math.round(x), Math.round(y));
}

function drawFish(ctx, state, sprites) {
  for (const f of state.fish) {
    // #1338 每隻魚固定分到遠／中／近（偏藍帶霧的遠魚略小），只影響畫面不影響碰撞
    if (f.dlv == null) { state.dlvSeq = (state.dlvSeq || 0) + 1; f.dlv = depthLevelOf(state.dlvSeq * 7919); }
  }
  const order = state.fish.slice().sort((a, b) => (b.dlv - a.dlv) || (FISH_SPECS[a.kind].h - FISH_SPECS[b.kind].h));
  for (const f of order) {
    const frame = Math.floor(f.anim * 3) % 4;
    const lv = DEPTH_LEVELS[f.dlv] || DEPTH_LEVELS[0];
    const sc = fishScale(f) * lv.scale;
    const spec = FISH_SPECS[f.kind];
    // #1338 轉身：翻面時身體先壓扁再撐開，不再瞬間左右翻
    if (f.dirSeen != null && f.dirSeen !== f.dir) f.turnUntil = state.t + 0.24;
    f.dirSeen = f.dir;
    const tk = f.turnUntil > state.t ? 1 - (f.turnUntil - state.t) / 0.24 : 1;
    const squeeze = tk < 1 ? 0.3 + 0.7 * tk : 1;
    // 海馬輕輕上下浮動
    const bob = f.kind === 'seahorse' ? Math.round(Math.sin(state.t * 2.6 + (f.anim || 0) * 0.5) * 2.6) : 0;
    if ((f.shiny || f.visitor) && f.dlv < 2) {
      // #1235 吃得多的長老魚／稀客：淡淡的像素微光，一明一暗
      const pulse = 0.14 + 0.06 * Math.sin(state.t * 2.2 + (f.anim || 0));
      drawPixelHalo(ctx, f.visitor ? PALETTE.visitorGlow : PALETTE.shinyGlow, f.cx, f.cy,
        spec.w * sc * 0.75, spec.h * sc * 0.8, pulse);
    }
    drawSpriteScaled(ctx, sprites, f.kind, frame, f.dir, f.cx, f.cy + bob, sc, f.variant, f.dlv, squeeze, f.look);
    if (f.look === 'dark' && f.dlv < 2) drawWhiskers(ctx, f, spec, sc);
  }
}

/** #1440 長老魚的細鬍鬚：嘴邊兩根淡色小像素。 */
function drawWhiskers(ctx, f, spec, sc) {
  const d = f.dir < 0 ? -1 : 1;
  const hx = Math.round(f.cx + d * (spec.w * sc / 2 - 1));
  const hy = Math.round(f.cy + spec.h * sc * 0.12);
  ctx.globalAlpha = 0.85;
  rect(ctx, '#d6dce6', d > 0 ? hx : hx - 1, hy, 2, 1);
  rect(ctx, '#d6dce6', d > 0 ? hx + 1 : hx - 3, hy + 2, 2, 1);
  ctx.globalAlpha = 1;
}

/** #1440 遺體：翻白肚的魚（上下顛倒、灰白）浮上水面，之後變成骨頭沉到沙上。 */
function drawCorpses(ctx, state, sprites) {
  const t = state.t || 0;
  for (const k of state.corpses || []) {
    const bob = corpseBob(k, t);
    if (k.phase === 'bones') {
      drawBones(ctx, k.x, k.y, boneWidth(k), k.dir);
      continue;
    }
    const y = k.y + bob;
    if (k.species === 'jelly') {
      drawJellyCorpse(ctx, k.x, y, k.scale);
    } else if (sprites[k.kind]) {
      // 翻身過程：先把身體壓扁（側躺）再上下顛倒
      const squeeze = k.flip < 1 ? Math.max(0.35, Math.abs(1 - k.flip * 2)) : 1;
      drawSpriteScaled(ctx, sprites, k.kind, 0, k.dir, k.x, y, k.scale, k.variant, 0, squeeze, 'ghost', k.flip >= 0.5);
      if (squeeze < 1) {
        // 翻身途中的小氣泡
        rect(ctx, '#bfe9ff', Math.round(k.x + k.dir * 3), Math.round(y - 4 - (k.flip * 6)), 1, 1);
      }
    }
  }
}

function drawJellyCorpse(ctx, cx, cy, scale) {
  const sc = scale > 0 ? scale : 1;
  const w = Math.max(5, Math.round(9 * sc));
  const x = Math.round(cx - w / 2);
  const y = Math.round(cy);
  ctx.globalAlpha = 0.75;
  rect(ctx, '#d4dbe6', x, y, w, 1);
  rect(ctx, '#bcc6d4', x + 1, y + 1, w - 2, 1);
  rect(ctx, '#bcc6d4', x + 1, y - 1, 1, 1);
  rect(ctx, '#bcc6d4', x + w - 2, y - 1, 1, 1);
  rect(ctx, '#bcc6d4', x + Math.floor(w / 2), y - 2, 1, 2);
  ctx.globalAlpha = 1;
}

function drawShrimp(ctx, state, sprites) {
  for (const s of state.shrimp) {
    const kind = s.kind === 'crab' ? 'crab' : 'shrimp';
    const size = critterSize(s);
    const frame = s.mode === 'walk' ? Math.floor(s.anim) % 2 : 0;
    const sc = s.scale > 0 ? s.scale : 1;
    const ground = shrimpGround(state, s);
    if (sc === 1 && !s.variant && !s.look) {
      drawSprite(ctx, sprites, kind, frame, s.dir, s.x, ground - size.h + Math.round(s.hop));
    } else {
      const cx = s.x + size.w / 2;
      const cy = ground - (size.h * sc) / 2 + Math.round(s.hop);
      drawSpriteScaled(ctx, sprites, kind, frame, s.dir, cx, cy, sc, s.variant, 0, 1, s.look);
    }
    if (s.shiny && Math.sin(state.t * 2 + s.anim) > 0.6) {
      ctx.globalAlpha = 0.7;
      rect(ctx, PALETTE.shinyGlow, s.x + size.w / 2, ground - size.h * sc - 2, 1, 1);
      ctx.globalAlpha = 1;
    }
  }
}

/** #1305 寄居蟹：躲著時只在罐子洞口露出眼睛和觸角，爬出來時畫整隻。 */
function drawHermit(ctx, state, sprites) {
  const v = hermitVisual(state);
  if (!v) return;
  if (v.kind === 'eyes') {
    const y = Math.round(v.y);
    const x = Math.round(v.x);
    for (const ex of [x - 2, x + 1]) {
      rect(ctx, PALETTE.hermitStalk, ex, y, 1, 2);
      if (v.blink) {
        rect(ctx, PALETTE.hermitPupil, ex - 0, y - 1, 2, 1);
      } else {
        rect(ctx, PALETTE.hermitEye, ex, y - 2, 2, 2);
        rect(ctx, PALETTE.hermitPupil, ex + (ex < x ? 0 : 1), y - 1, 1, 1);
      }
    }
    // 觸角輕輕晃
    rect(ctx, PALETTE.hermitFeeler, x - 4, y - 3 - v.sway, 1, 1);
    rect(ctx, PALETTE.hermitFeeler, x - 5, y - 4 - v.sway, 1, 1);
    rect(ctx, PALETTE.hermitFeeler, x + 4, y - 3 - (1 - v.sway), 1, 1);
    rect(ctx, PALETTE.hermitFeeler, x + 5, y - 4 - (1 - v.sway), 1, 1);
    return;
  }
  const set = sprites.hermit && sprites.hermit[v.frame ? 1 : 0];
  if (!set) return;
  const img = v.dir < 0 ? set.left : set.right;
  const bob = v.eating && v.frame ? 1 : 0;
  ctx.drawImage(img, Math.round(v.x - img.width / 2), Math.round(v.ground - img.height + 1 + bob));
}

function drawJellies(ctx, state) {
  const list = Array.isArray(state.jellies) && state.jellies.length ? state.jellies : (state.jelly ? [state.jelly] : []);
  for (const j of list) drawJelly(ctx, state, j);
}

function drawJelly(ctx, state, jelly) {
  const j = jelly || state.jelly;
  if (!j) return;
  const sc = j.scale > 0 ? j.scale : 1;
  const bell0 = jellyBellRows(j.pulse);
  const bell = sc === 1 ? bell0 : {
    width: Math.max(5, Math.round(bell0.width * sc)),
    height: Math.max(3, Math.round(bell0.height * sc)),
    rows: []
  };
  if (sc !== 1) {
    for (let r = 0; r < bell.height; r++) {
      const src = bell0.rows[Math.min(bell0.rows.length - 1, Math.floor(r / sc))];
      bell.rows.push(Math.max(1, Math.round(src * sc)));
    }
  }
  const top = Math.round(j.cy);
  const cx = Math.round(j.cx);
  const t = state.t;
  // 階梯式像素光暈（稀客發光水母／閃亮長老更亮一點）
  const glow = j.visitor ? PALETTE.visitorGlow : j.shiny ? PALETTE.shinyGlow : PALETTE.jellyGlow;
  const boost = j.visitor || j.shiny ? 2 : 1;
  ctx.globalAlpha = 0.025 * boost;
  rect(ctx, glow, cx - bell.width / 2 - 6, top - 4, bell.width + 12, bell.height + 10);
  ctx.globalAlpha = 0.03 * boost;
  rect(ctx, glow, cx - bell.width / 2 - 3, top - 2, bell.width + 6, bell.height + 5);
  // 觸手
  const rimY = top + bell.height;
  const strands = sc < 0.8 ? [-3, -1, 1, 3] : [-5, -3, -1, 1, 3, 5];
  strands.forEach((sx, i) => {
    const len = Math.round((13 + ((i * 5) % 8)) * sc) - Math.round(j.pulse * 3 * sc);
    for (let k = 0; k < len; k++) {
      const wave = Math.round(Math.sin(t * 2.2 + i * 1.3 + k * 0.35) * (k / len) * 3.6);
      ctx.globalAlpha = 0.85 - (k / len) * 0.65;
      rect(ctx, k % 4 === 0 ? PALETTE.jellyLight : PALETTE.jellyFill, cx + sx + wave, rimY + k, 1, 1);
    }
  });
  [-1, 1].forEach((sx, i) => {
    const len = Math.round(9 * sc) - Math.round(j.pulse * 2);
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
  // #1338 鐘體明暗：下緣亮、左上一道亮邊、中間一點內光
  for (let r = Math.max(0, bell.height - 3); r < bell.height; r++) {
    ctx.globalAlpha = 0.28;
    rect(ctx, PALETTE.jellyLight, cx - bell.rows[r] + 1, top + r, Math.max(1, bell.rows[r] * 2 - 2), 1);
  }
  // #1338b 鐘體頂緣 1px 亮邊
  ctx.globalAlpha = 0.95;
  rect(ctx, PALETTE.jellyLight, cx - Math.max(1, bell.rows[0] - 1), top + 1, Math.max(2, bell.rows[0] * 2 - 2), 1);
  ctx.globalAlpha = 0.85;
  for (let r = 1; r < Math.min(4, bell.height); r++) rect(ctx, PALETTE.jellyLight, cx - bell.rows[r] + 1, top + r, 1, 1);
  ctx.globalAlpha = 0.3 + 0.2 * Math.sin(t * 2.4 + (j.phase || 0));
  rect(ctx, PALETTE.jellyGlow, cx - 2, top + 2, 4, Math.max(1, bell.height - 4));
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
    if (p.food === 'shrimp') {
      // 豐年蝦：粉紅小蝦 3×2，下沉時擺尾
      const flip = !p.landed && Math.sin((p.phase || 0) + (p.age || 0) * 8) >= 0;
      rect(ctx, PALETTE.shrimpFood, x, y, 3, 1);
      rect(ctx, PALETTE.shrimpFood, x + (flip ? 0 : 2), y + 1, 1, 1);
      if (!p.landed) rect(ctx, PALETTE.shrimpFoodHi, x + 1, y, 1, 1);
      continue;
    }
    if (p.food === 'algae') {
      // 海藻沉底錠：比較大的深綠圓錠
      rect(ctx, PALETTE.algaeTab, x - 1, y, 4, 3);
      rect(ctx, PALETTE.algaeTab, x, y - 1, 2, 1);
      rect(ctx, PALETTE.algaeTabHi, x - 1, y, 1, 1);
      continue;
    }
    // 薄片：淺黃扁片，寬大於高
    const flake = p.landed ? PALETTE.pelletDark : (PALETTE.pelletHi || PALETTE.pellet);
    rect(ctx, flake, x, y, 3, 1);
    rect(ctx, PALETTE.pelletDark, x, y + 1, 3, 1);
    if (!p.landed) rect(ctx, PALETTE.pelletHi, x, y, 1, 1);
  }
  ctx.globalAlpha = 1;
}

function drawBubbles(ctx, state) {
  for (const b of state.bubbles) {
    const x = Math.round(b.x);
    const y = Math.round(b.y);
    if (b.gold) {
      // #1235 溫柔老去：金色氣泡往水面飄
      ctx.globalAlpha = 0.85;
      rect(ctx, PALETTE.goldBubble, x, y, b.size >= 2 ? 3 : 2, b.size >= 2 ? 3 : 2);
      rect(ctx, PALETTE.goldBubbleHi, x, y, 1, 1);
      continue;
    }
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
  ctx.globalAlpha = 0.45;
  for (let i = 0; i < Math.round(L.width / 5); i++) {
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
  const t = state.t;
  const fx = state.decorFx || {};
  const active = (state.activeDecor && state.activeDecor.length) ? state.activeDecor : ALWAYS_DECOR;
  const slots = decorSlots(state.layout);
  for (const id of ALWAYS_DECOR) {
    if (active.indexOf(id) < 0) continue;
    const s = slots[id];
    let frame = 0;
    if (id === 'treasure_chest') frame = fx.chestOpen > 0 ? 1 : 0;
    else if (id === 'shell_lamp') frame = Math.sin(t * 2.2) > 0 ? 1 : 0;
    else frame = Math.sin(t * (fx.coralPulse > 0 ? 9 : 1.4)) > 0 ? 1 : 0;
    const set = sprites[id] && sprites[id][frame];
    if (!set) continue;
    const img = set.right;
    const imgCy = s.y - img.height / 2;
    if (id === 'shell_lamp') {
      const glow = fx.night ? 0.42 : 0.22;
      const k = fx.night ? 1.6 : 0.95;
      drawPixelHalo(ctx, PALETTE.lampGlow, s.x, imgCy - 2, img.width * k, img.height * k, glow);
    }
    if (id === 'glowing_coral') {
      const pulse = fx.coralPulse > 0 ? Math.sin((fx.coralPulse / CORAL_PULSE_TIME) * Math.PI) : 0;
      drawPixelHalo(ctx, PALETTE.coralGlow, s.x, imgCy, img.width * (0.85 + pulse * 0.9), img.height * (0.8 + pulse * 0.9),
        0.2 + pulse * 0.3);
    }
    if (id === 'treasure_chest' && fx.chestOpen > 0) {
      drawPixelHalo(ctx, PALETTE.goldBubble, s.x, s.y - img.height + 4, img.width * 0.7, 5, 0.3);
    }
    ctx.globalAlpha = 1;
    ctx.drawImage(img, Math.round(s.x - img.width / 2), Math.round(s.y - img.height));
  }
}

/** #1306 寶箱偶爾冒出的珍珠：慢慢往上飄、淡出。 */
function drawPearls(ctx, state, sprites) {
  const fx = state.decorFx;
  if (!fx || !fx.pearls || !fx.pearls.length) return;
  const set = sprites.pearl && sprites.pearl[Math.floor(state.t * 4) % 2];
  for (const p of fx.pearls) {
    ctx.globalAlpha = Math.max(0, 1 - p.age / p.life);
    if (set) ctx.drawImage(set.right, Math.round(p.x - set.right.width / 2), Math.round(p.y - set.right.height / 2));
    else rect(ctx, PALETTE.pearlGlow, Math.round(p.x), Math.round(p.y), 2, 2);
  }
  ctx.globalAlpha = 1;
}

/** #1306 夜燈模式：整缸調暗，只剩貝殼燈的光暈亮著（只影響自己的畫面）。 */
function drawNightShade(ctx, state) {
  const fx = state.decorFx;
  if (!fx || !fx.night) return;
  const L = state.layout;
  ctx.globalAlpha = NIGHT_SHADE_ALPHA;
  rect(ctx, PALETTE.nightShade, 0, 0, L.width, L.height);
  ctx.globalAlpha = 1;
  const lamp = decorSlots(L).shell_lamp;
  drawPixelHalo(ctx, PALETTE.lampGlow, lamp.x, lamp.y - lamp.h, lamp.w * 2.4, lamp.h * 2.2, 0.28);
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


export function renderAquarium(ctx, state, art) {
  ctx.imageSmoothingEnabled = false;
  ctx.drawImage(art.background, 0, 0);
  drawFarLayer(ctx, state, art);
  drawCaustics(ctx, state);
  drawLightCaustics(ctx, state);
  drawBackShafts(ctx, state);
  drawShafts(ctx, state);
  drawLightRays(ctx, state);
  for (const f of state.scene.fronds) if (f.back) drawFrond(ctx, state, f);
  ctx.drawImage(art.scenery, 0, 0);
  for (const f of state.scene.fronds) if (!f.back) drawFrond(ctx, state, f);
  drawDecor(ctx, state, art.sprites);
  drawAlgae(ctx, state, art.sprites);
  drawJellies(ctx, state);
  drawFish(ctx, state, art.sprites);
  drawCorpses(ctx, state, art.sprites);
  drawShrimp(ctx, state, art.sprites);
  drawHermit(ctx, state, art.sprites);
  drawSnail(ctx, state, art.sprites);
  drawSub(ctx, state);
  drawPellets(ctx, state);
  drawBubbles(ctx, state);
  drawTufts(ctx, state);
  drawNearLayer(ctx, state);
  drawDust(ctx, state);
  drawSparkles(ctx, state);
  drawHearts(ctx, state, art.sprites);
  drawPearls(ctx, state, art.sprites);
  drawSurface(ctx, state);
  drawDaylight(ctx, state);
  drawNightShade(ctx, state);
  // #1293 探照燈畫在夜色之後，晚上才會真的亮起來
  drawSubLights(ctx, state);
  drawSubBeam(ctx, state);
  // #1435 水質混濁薄霧：清澈（80 以上）不畫，越濁越明顯
  const L = state.layout || {};
  fillMurk(ctx, L.width || 0, L.height || 0, state.tank);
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
    const farLayers = buildFarLayers(L, state.seed || 0).map((fl) => ({ par: fl.par, canvas: pixelsToCanvas(doc, fl.width, fl.height, fl.data) }));
    art = {
      background: pixelsToCanvas(doc, L.width, L.height, buildBackgroundPixels(L)),
      farLayers,
      far: farLayers[0] && farLayers[0].canvas,
      scenery: pixelsToCanvas(doc, L.width, L.height, buildSceneryPixels(L, state.scene)),
      sprites
    };
  }

  function applySize() {
    const { W, H, dpr } = measure();
    if (!state) {
      state = createAquarium({ width: W, height: H, seed: (Date.now() & 0xffff) + 1202 });
      if (loadNightLight(win)) state.decorFx.night = true;
    } else {
      const old = state.layout;
      resizeAquarium(state, W, H);
      resizeSub(state.sub, old, state.layout);
      resizeLight(state, old);
    }
    const L = state.layout;
    if (!state.sub) state.sub = createSub(L);
    if (!state.light) {
      const coarse = !!(win.matchMedia && win.matchMedia('(pointer: coarse)').matches);
      state.light = createLight(L, { lite: coarse, seed: 1338 + (state.seed || 0) });
    }
    state.spawnSubBubble = spawnBubble;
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
  const audio = mountAquariumAudio({
    doc,
    win
  });
  const overlay = mountAquariumOverlay({
    doc,
    win,
    onOpen() { if (audio && typeof audio.setOverlayOpen === 'function') audio.setOverlayOpen(true); },
    onClose() { if (audio && typeof audio.setOverlayOpen === 'function') audio.setOverlayOpen(false); }
  });
  const author = mountAuthorCard({ doc, win });
  const touch = createTouchController(state);

  // #1235 全站共養：選的飼料、角落迷你選單、一行提示、滑過魚的說明
  state.foodType = loadFoodPreference(win);
  const toast = mountToast({ doc, win });
  const tipEl = doc.querySelector('[data-aquarium-tip]');
  const ownReleases = new Set();
  const shownNotices = new Set();
  let tipTimer = 0;
  let tipText = '';

  function hideTip() {
    if (!tipEl || !tipText) return;
    tipText = '';
    tipEl.hidden = true;
    tipEl.textContent = '';
  }

  function showTip(text, clientX, clientY, holdMs) {
    if (!tipEl || !text) return;
    const vw = Math.max(1, win.innerWidth || 1);
    if (tipText !== text) {
      tipText = text;
      tipEl.textContent = text;
    }
    tipEl.hidden = false;
    const half = Math.min(110, text.length * 6 + 12);
    const x = Math.max(half + 6, Math.min(vw - half - 6, Number(clientX) || 0));
    const y = Math.max(14, (Number(clientY) || 0) - 30);
    tipEl.style.left = Math.round(x) + 'px';
    tipEl.style.top = Math.round(y) + 'px';
    if (tipTimer && typeof win.clearTimeout === 'function') win.clearTimeout(tipTimer);
    tipTimer = 0;
    if (holdMs && typeof win.setTimeout === 'function') tipTimer = win.setTimeout(() => { tipTimer = 0; hideTip(); }, holdMs);
  }

  let raising = null;
  const waterEl = doc.querySelector('[data-aquarium-water]');
  function updateWaterLabel(tank) {
    if (!waterEl) return;
    if (!tank) {
      waterEl.hidden = true;
      waterEl.textContent = '';
      return;
    }
    const text = waterText(tank);
    waterEl.hidden = !text;
    waterEl.textContent = text;
    const clear = !!tank.clear;
    waterEl.classList.toggle('is-clear', clear);
    waterEl.classList.toggle('is-murky', !clear);
    waterEl.title = clear
      ? '水質 80 以上算清澈'
      : '水質 0–100，80 以上算清澈；餵海藻錠能讓水變清。';
  }

  function handleTank(raw) {
    const tank = raw && raw.creatures && raw.speciesCaps ? raw : parseTankState(raw);
    if (!tank) return null;
    applyTankToAquarium(state, tank);
    updateWaterLabel(tank);
    if (raising) raising.setTank(tank);
    return tank;
  }

  let refreshing = null;
  function refreshTank() {
    if (refreshing) return refreshing;
    refreshing = fetchTankState(fetchFn).then((tank) => {
      refreshing = null;
      return handleTank(tank);
    }, () => { refreshing = null; return null; });
    return refreshing;
  }

  // #1234 跨裝置同步：本機先照常播放，再節流送出相對座標；別人的事件在對應位置重播。
  const syncBadge = doc.querySelector('[data-aquarium-sync]');
  // #1360 潛水艇全站同步：subSync 在 sync 之後建立，事件回呼先用變數接著
  let subSync = null;
  const sync = (opts && opts.sync === false) ? null : mountAquariumSync({
    win,
    doc,
    fetchFn,
    EventSource: opts && opts.EventSource,
    persistFeed: true,
    onOpen() { if (subSync) subSync.reset(); refreshTank(); },
    onClose() { if (subSync) { subSync.release(); subSync.reset(); } },
    onSub(raw) { if (subSync) subSync.applySnapshot(raw); },
    onTank(raw) { handleTank(raw); },
    onNotice(n) {
      if (n.kind === 'released' && n.id) {
        if (ownReleases.has(n.id)) return;
        shownNotices.add(n.id);
      }
      toast.show(n.text);
    },
    onViewers(n) { applyViewersBadge(syncBadge, n); if (subSync) subSync.setViewers(n); },
    onAction(ev) {
      const L = state.layout;
      const p = denormalizePoint(ev.x, ev.y, L.width, L.height);
      const played = applyRemoteAction(state, ev.type, p.x, p.y, ev.foodType);
      if (!played || !audio) return;
      if (played === 'feed' && typeof audio.playFeed === 'function') audio.playFeed();
      else if (played === 'bubble' && typeof audio.playBubbles === 'function') audio.playBubbles();
      else if (played === 'poke' && typeof audio.playPoke === 'function') audio.playPoke();
      else if (played === 'scrub' && typeof audio.playScrub === 'function') audio.playScrub();
    }
  });
  if (syncBadge) applyViewersBadge(syncBadge, 0);

  // #1360 潛水艇駕駛提示（別人在開時顯示；空出來變成「接手駕駛」）
  const subChip = doc.querySelector('[data-aquarium-subchip]');
  let subChipTimer = 0;
  function setSubChip(mode) {
    if (!subChip) return;
    if (subChipTimer && typeof win.clearTimeout === 'function') win.clearTimeout(subChipTimer);
    subChipTimer = 0;
    subChip.classList.toggle('is-busy', mode === 'busy');
    subChip.classList.toggle('is-free', mode === 'free');
    if (mode === 'busy') {
      subChip.textContent = '有人正在駕駛潛水艇';
      subChip.setAttribute('aria-label', '有人正在駕駛潛水艇，閒置後可接手');
      subChip.hidden = false;
    } else if (mode === 'free') {
      subChip.textContent = '潛水艇空出來了・接手駕駛';
      subChip.setAttribute('aria-label', '潛水艇空出來了，點一下接手駕駛');
      subChip.hidden = false;
      if (typeof win.setTimeout === 'function') subChipTimer = win.setTimeout(() => setSubChip('none'), 12000);
    } else {
      subChip.hidden = true;
      subChip.textContent = '';
    }
  }
  let subToastAt = 0;
  function subNotice(text) {
    const t = Date.now();
    if (t - subToastAt < 2500) return;
    subToastAt = t;
    toast.show(text);
  }
  subSync = createSubSync({
    now: () => Date.now(),
    send: (action, payload) => (sync && sync.sendSub ? sync.sendSub(action, payload) : Promise.resolve(null)),
    onRole(next, prev) {
      if (next === 'other') setSubChip('busy');
      else if (next === 'free' && prev === 'other') setSubChip('free');
      else setSubChip('none');
      if (prev === 'me' && (next === 'other' || next === 'free')) {
        // 駕駛權沒了（閒置交還或被搶先）：放開所有操作，駕駛艙開著就退出
        clearSubKeys();
        subInput.target = null;
        subPointer = null;
        if (fpvView && fpvView.isActive()) fpvView.leave();
        subNotice(next === 'other' ? '有人接手駕駛潛水艇了' : '閒置太久，潛水艇已交還給大家');
      }
    }
  });
  function tryDrive() {
    const ok = subSync.requestDrive(state.sub, state.layout);
    if (!ok) subNotice('有人正在駕駛潛水艇，閒置後就能接手');
    return ok;
  }
  if (subChip) {
    subChip.addEventListener('click', () => {
      if (subSync.status() === 'other') { subNotice('對方閒置約 25 秒沒操作就能接手'); return; }
      if (tryDrive()) setSubChip('none');
    });
    subChip.addEventListener('pointerdown', (ev) => { if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation(); });
  }
  function subHasInput() {
    if (subInput.up || subInput.down || subInput.left || subInput.right || subInput.target) return true;
    if (fpv.active) {
      return !!(fpvInput.forward || fpvInput.back || fpvInput.left || fpvInput.right || fpvInput.rise || fpvInput.dive || fpvInput.turn);
    }
    return false;
  }
  const onPageHideSub = () => { if (subSync) subSync.release(); };
  win.addEventListener('pagehide', onPageHideSub);

  raising = mountRaisingPanel({
    doc,
    win,
    food: state.foodType,
    onFood(food) {
      state.foodType = food;
      saveFoodPreference(win, food);
    },
    onRelease(species) {
      raising.setBusy(true);
      releaseFish(fetchFn, species, sync ? sync.clientId : null).then((r) => {
        raising.setBusy(false);
        if (r.ok) {
          if (r.tank) handleTank(r.tank);
          if (r.id) ownReleases.add(r.id);
          if (r.message && !(r.id && shownNotices.has(r.id))) toast.show(r.message);
        } else {
          raising.showMessage(r.message);
          if (r.status === 409) refreshTank();
        }
      });
    }
  });
  refreshTank();
  let refreshTimer = 0;
  if (typeof win.setInterval === 'function') {
    refreshTimer = win.setInterval(() => {
      if (!sync || !sync.isConnected()) refreshTank();
    }, REFRESH_MS);
  }

  function emitSync(type, x, y) {
    if (!sync) return;
    const L = state.layout;
    const p = normalizePoint(x, y, L.width, L.height);
    sync.send(type, p.x, p.y, type === 'feed' ? { foodType: state.foodType } : undefined);
  }

  function emitBubbleSync() {
    if (touch.session.mode === 'bubbles') emitSync('bubble', touch.session.x, touch.session.y);
  }

  let holdTimer = 0;
  let bubbleTimer = 0;
  let activePointer = null;

  // #1293 潛水艇操控：方向鍵／WASD；輸入框、彈窗開著時不攔按鍵
  const subInput = createSubInput();
  let subPointer = null;
  let subTipShown = false;
  let lastSubDown = 0;
  function keyTargetIsField(ev) {
    const t = ev && ev.target;
    if (!t || !t.tagName) return false;
    const tag = String(t.tagName).toUpperCase();
    return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || !!t.isContentEditable;
  }
  // #1301 駕駛艙（第一人稱）：F 鍵、雙擊潛水艇或右下角小圖示進入；Esc／離開鈕出來
  const fpv = createFpv();
  const fpvInput = createFpvInput();
  const fpvView = mountFpvView({
    doc, win,
    getState: () => state,
    getArt: () => art,
    onLeave: () => {
      leaveFpv(fpv, state);
      for (const k of Object.keys(fpvInput)) fpvInput[k] = k === 'turn' ? 0 : false;
    }
  });
  function openCockpit() {
    if (fpvView.isActive() || (overlay && overlay.isOpen()) || isAquariumOverlayOpen(doc)) return;
    if (!tryDrive()) return;
    clearSubKeys();
    subInput.target = null;
    subPointer = null;
    enterFpv(fpv, state);
    fpvView.enter();
  }
  if (corner && typeof corner.insertBefore === 'function') {
    const openBtn = doc.createElement('button');
    openBtn.type = 'button';
    openBtn.className = 'aq-icon aq-fpv-open';
    openBtn.setAttribute('data-aquarium-fpv-open', '');
    openBtn.setAttribute('aria-label', '進入潛水艇駕駛艙');
    openBtn.title = '潛水艇駕駛艙（F）';
    openBtn.innerHTML = '<svg viewBox="0 0 17 17" width="17" height="17" shape-rendering="crispEdges" aria-hidden="true" focusable="false">' +
      '<path class="aq-icon-shadow" transform="translate(1 1)" d="M5 2h6v1h-6zM3 3h2v1h-2zM11 3h2v1h-2zM2 4h1v2h-1zM13 4h1v2h-1zM2 10h1v2h-1zM13 10h1v2h-1zM3 12h2v1h-2zM11 12h2v1h-2zM5 13h6v1h-6zM6 6h4v4h-4z"/>' +
      '<path class="aq-icon-face" d="M5 2h6v1h-6zM3 3h2v1h-2zM11 3h2v1h-2zM2 4h1v2h-1zM13 4h1v2h-1zM2 10h1v2h-1zM13 10h1v2h-1zM3 12h2v1h-2zM11 12h2v1h-2zM5 13h6v1h-6zM6 6h4v4h-4z"/></svg>';
    openBtn.addEventListener('click', openCockpit);
    corner.insertBefore(openBtn, corner.firstChild);
  }
  function setFpvAxis(axis, on) { if (axis in fpvInput) fpvInput[axis] = on; }
  for (const axis of Object.keys(fpvView.padBtns)) {
    const b = fpvView.padBtns[axis];
    b.addEventListener('pointerdown', (ev) => { ev.preventDefault(); setFpvAxis(axis, true); });
    for (const type of ['pointerup', 'pointercancel', 'pointerleave']) b.addEventListener(type, () => setFpvAxis(axis, false));
  }
  let fpvDrag = null;
  fpvView.canvas.addEventListener('pointerdown', (ev) => { fpvDrag = { id: ev.pointerId, x: ev.clientX }; });
  fpvView.canvas.addEventListener('pointermove', (ev) => {
    if (!fpvDrag || fpvDrag.id !== ev.pointerId) return;
    fpvInput.turn = Math.max(-1, Math.min(1, (ev.clientX - fpvDrag.x) / 60));
  });
  const endFpvDrag = () => { fpvDrag = null; fpvInput.turn = 0; };
  fpvView.canvas.addEventListener('pointerup', endFpvDrag);
  fpvView.canvas.addEventListener('pointercancel', endFpvDrag);

  function onSubKey(ev) {
    if (fpvView.isActive()) {
      const down = ev.type === 'keydown';
      if (ev.code === 'Escape' || ev.key === 'Escape') { if (down) fpvView.leave(); return; }
      if (down && (ev.ctrlKey || ev.metaKey || ev.altKey)) return;
      const fa = fpvAxis(ev && ev.code, ev && ev.key);
      if (!fa) return;
      setFpvAxis(fa, down);
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      return;
    }
    if (ev.type === 'keydown' && ev.code === 'KeyF' && !ev.repeat && !ev.ctrlKey && !ev.metaKey && !ev.altKey && !keyTargetIsField(ev)) {
      openCockpit();
      return;
    }
    const axis = keyAxis(ev && ev.code, ev && ev.key);
    if (!axis) return;
    const down = ev.type === 'keydown';
    if (down && (ev.ctrlKey || ev.metaKey || ev.altKey || keyTargetIsField(ev)
      || (overlay && overlay.isOpen()) || isAquariumOverlayOpen(doc))) return;
    if (down && !tryDrive()) return;
    subInput[axis] = down;
    if (down && typeof ev.preventDefault === 'function') ev.preventDefault();
  }
  function clearSubKeys() {
    subInput.up = subInput.down = subInput.left = subInput.right = false;
    for (const k of Object.keys(fpvInput)) fpvInput[k] = k === 'turn' ? 0 : false;
  }
  win.addEventListener('keydown', onSubKey);
  win.addEventListener('keyup', onSubKey);
  win.addEventListener('blur', clearSubKeys);

  function canvasXY(ev) {
    const r = canvas.getBoundingClientRect();
    if (!r.width || !r.height) return null;
    return {
      x: ((ev.clientX - r.left) / r.width) * state.layout.width,
      y: ((ev.clientY - r.top) / r.height) * state.layout.height
    };
  }

  function clearTouchTimers() {
    if (holdTimer && win && typeof win.clearTimeout === 'function') win.clearTimeout(holdTimer);
    if (bubbleTimer && win && typeof win.clearInterval === 'function') win.clearInterval(bubbleTimer);
    holdTimer = 0;
    bubbleTimer = 0;
  }

  function startBubbleRepeat() {
    if (bubbleTimer || !win || typeof win.setInterval !== 'function') return;
    bubbleTimer = win.setInterval(() => {
      const now = win.performance && win.performance.now ? win.performance.now() : Date.now();
      touch.tick(now);
      emitBubbleSync();
      if (audio && typeof audio.playBubbles === 'function') audio.playBubbles();
    }, 90);
  }

  function onPointerDown(ev) {
    if ((overlay && overlay.isOpen()) || isAquariumOverlayOpen(doc)) return;
    if (!shouldDropFoodFromEvent(ev)) return;
    const pos = canvasXY(ev);
    if (!pos) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    // #1293 按住潛水艇：拖著開（手機也能玩），不觸發餵食
    if (subSync.status() !== 'other' && hitSub(state.sub, pos.x, pos.y, ev.pointerType !== 'mouse')) {
      const nowT = win.performance && win.performance.now ? win.performance.now() : Date.now();
      if (nowT - lastSubDown < 380) { lastSubDown = 0; openCockpit(); return; }
      lastSubDown = nowT;
      if (!tryDrive()) return;
      subPointer = ev.pointerId;
      subInput.target = pos;
      if (typeof canvas.setPointerCapture === 'function') {
        try { canvas.setPointerCapture(ev.pointerId); } catch (err) { /* ignore */ }
      }
      if (!subTipShown) {
        subTipShown = true;
        showTip(ev.pointerType === 'mouse' ? '按住拖著開，方向鍵／WASD 駕駛，按 F 或雙擊進駕駛艙' : '按住潛水艇拖著走，放手會滑行；雙擊進駕駛艙', ev.clientX, ev.clientY, 2600);
      }
      return;
    }
    activePointer = ev.pointerId;
    if (typeof canvas.setPointerCapture === 'function') {
      try { canvas.setPointerCapture(ev.pointerId); } catch (err) { /* ignore */ }
    }
    const now = (ev.timeStamp != null ? ev.timeStamp : (win.performance && win.performance.now ? win.performance.now() : Date.now()));
    touch.begin(pos.x, pos.y, now);
    clearTouchTimers();
    if (win && typeof win.setTimeout === 'function') {
      holdTimer = win.setTimeout(() => {
        const t = win.performance && win.performance.now ? win.performance.now() : Date.now();
        touch.tick(t);
        emitBubbleSync();
        if (audio && typeof audio.playBubbles === 'function') audio.playBubbles();
        startBubbleRepeat();
      }, POINTER_HOLD_MS);
    }
  }

  function hoverAt(ev) {
    if (!ev || ev.pointerType === 'touch') return;
    const pos = canvasXY(ev);
    const overSub = !!(pos && subSync.status() !== 'other' && hitSub(state.sub, pos.x, pos.y, false));
    canvas.style.cursor = overSub ? 'grab' : '';
    const c = pos && !overSub ? hitCreature(state, pos.x, pos.y) : null;
    const tip = overSub ? '黃色潛水艇・方向鍵／WASD 或拖著開，按 F 進駕駛艙' : (c ? creatureCaption(c, tankNowMs(state)) : '');
    if (tip) showTip(tip, ev.clientX, ev.clientY);
    else if (!tipTimer) hideTip();
  }

  // #1301 柔和微視差：滑鼠位置換成 -1..1，離開畫面時慢慢回中；reduced motion 時關掉
  const reduceQuery = win.matchMedia ? win.matchMedia('(prefers-reduced-motion: reduce)') : null;
  setReducedMotion(state, !!(reduceQuery && reduceQuery.matches));
  if (reduceQuery && typeof reduceQuery.addEventListener === 'function') {
    reduceQuery.addEventListener('change', (e) => setReducedMotion(state, !!e.matches));
  }
  function updateParallax(ev) {
    if (!ev || (ev.pointerType && ev.pointerType !== 'mouse')) return;
    const rectBox = canvas.getBoundingClientRect();
    if (!rectBox.width || !rectBox.height) return;
    setParallaxPointer(state,
      ((ev.clientX - rectBox.left) / rectBox.width) * 2 - 1,
      ((ev.clientY - rectBox.top) / rectBox.height) * 2 - 1);
  }
  function onPointerMove(ev) {
    updateParallax(ev);
    if (subPointer != null) {
      if (ev.pointerId !== subPointer) return;
      const p = canvasXY(ev);
      if (p) subInput.target = p;
      return;
    }
    if (activePointer == null) { hoverAt(ev); return; }
    if (ev.pointerId !== activePointer) return;
    const pos = canvasXY(ev);
    if (!pos) return;
    const now = (ev.timeStamp != null ? ev.timeStamp : (win.performance && win.performance.now ? win.performance.now() : Date.now()));
    const before = touch.session.mode;
    touch.move(pos.x, pos.y, now);
    emitBubbleSync();
    if (touch.session.mode === 'bubbles' && before !== 'bubbles') {
      clearTouchTimers();
      if (audio && typeof audio.playBubbles === 'function') audio.playBubbles();
      startBubbleRepeat();
    }
  }

  function onPointerUp(ev) {
    if (subPointer != null && (ev.pointerId == null || ev.pointerId === subPointer)) {
      subPointer = null;
      subInput.target = null;
      return;
    }
    if (activePointer == null || (ev.pointerId != null && ev.pointerId !== activePointer)) return;
    const pos = canvasXY(ev) || { x: touch.session.x, y: touch.session.y };
    const now = (ev.timeStamp != null ? ev.timeStamp : (win.performance && win.performance.now ? win.performance.now() : Date.now()));
    clearTouchTimers();
    activePointer = null;
    const result = touch.end(pos.x, pos.y, now);
    if (result && result.action === 'decor' && result.id === 'shell_lamp') {
      saveNightLight(win, !!(state.decorFx && state.decorFx.night));
    }
    if (result && result.action === 'decor' && result.id === 'treasure_chest' && author && typeof author.open === 'function') {
      author.open();
    }
    if (result && (result.action === 'feed' || result.action === 'poke' || result.action === 'scrub')) {
      emitSync(result.action, result.x, result.y);
    }
    if (result && (result.action === 'poke' || result.action === 'feed')) {
      // 輕點魚（或蝦蟹、水母）時低調浮現一行「第 N 代○○・成魚」
      const who = result.target && (result.target.uid || result.target.species || result.target.caption)
        ? result.target : hitCreature(state, result.x, result.y);
      const tip = who ? creatureCaption(who, tankNowMs(state)) : '';
      if (tip) showTip(tip, ev.clientX, ev.clientY, 2200);
    }
    if (audio && result && result.action === 'feed' && typeof audio.playFeed === 'function') audio.playFeed();
    else if (audio && result && result.action === 'poke' && typeof audio.playPoke === 'function') audio.playPoke();
    else if (audio && result && result.action === 'scrub' && typeof audio.playScrub === 'function') audio.playScrub();
    else if (audio && result && result.action === 'bubbles' && typeof audio.playBubbles === 'function') audio.playBubbles();
  }

  function onPointerCancel(ev) {
    if (subPointer != null && (ev.pointerId == null || ev.pointerId === subPointer)) {
      subPointer = null;
      subInput.target = null;
      return;
    }
    if (activePointer == null || (ev.pointerId != null && ev.pointerId !== activePointer)) return;
    clearTouchTimers();
    activePointer = null;
    touch.cancel();
  }

  canvas.addEventListener('pointerdown', onPointerDown);
  canvas.addEventListener('pointermove', onPointerMove);
  canvas.addEventListener('pointerup', onPointerUp);
  canvas.addEventListener('pointercancel', onPointerCancel);
  canvas.addEventListener('lostpointercapture', onPointerCancel);
  // 觸控在 pointerup 後一定會跟著 pointerleave；只有滑鼠離開畫布才收起提示，免得輕點的說明一閃即逝
  function onPointerLeave(ev) {
    if (ev && ev.pointerType && ev.pointerType !== 'mouse') return;
    setParallaxPointer(state, null, null);
    if (!tipTimer) hideTip();
  }
  canvas.addEventListener('pointerleave', onPointerLeave);
  canvas.style.touchAction = 'none';

  // #1300 日夜燈光跟訪客本地時間走；網址加 ?aqHour=18 可預覽某個時段（除錯用）
  const hourParam = (() => {
    try {
      const q = new URLSearchParams((win.location && win.location.search) || '');
      const v = q.get('aqHour');
      const n = v == null || v === '' ? NaN : Number(v);
      return Number.isFinite(n) && n >= 0 && n < 24 ? n : null;
    } catch (_e) {
      return null;
    }
  })();
  const daylightDate = hourParam == null ? null : () => {
    const d = new Date();
    d.setHours(Math.floor(hourParam), Math.round((hourParam % 1) * 60), 0, 0);
    return d;
  };

  let last = 0;
  let fpvAcc = 0;
  const fpvEvery = (win.matchMedia && win.matchMedia('(pointer: coarse)').matches) ? 1 / 30 : 0;
  function frame(now) {
    const dt = last ? (now - last) / 1000 : 0;
    last = now;
    // 子步進讓 30fps 的手機也算得穩
    let left = Math.min(0.25, dt);
    // #1360 連上同步伺服器時只有駕駛在本機算潛水艇；其他人跟著伺服器位置走
    const remoteMode = !!(sync && sync.isConnected() && subSync.hasSnapshot());
    state.subNoReturn = remoteMode;
    const viewerMode = remoteMode && subSync.status() !== 'me';
    while (left > 0) {
      const step = Math.min(1 / 30, left);
      if (fpv.active) stepFpv(fpv, state, step, fpvInput);
      else if (viewerMode) {
        const target = subSync.sample(state.layout, subParkSpot(state.layout));
        target.phase = subSync.serverNow() / 1000;
        stepSub(state, step, null, target);
      } else stepSub(state, step, subInput);
      stepLight(state, step);
      stepAquarium(state, step);
      stepRaisingFx(state, step);
      left -= step;
    }
    if (remoteMode) subSync.frame(Date.now(), state.sub, state.layout, subHasInput());
    refreshDaylight(state, Date.now(), daylightDate);
    if (fpv.active) {
      // 駕駛艙開著時主畫面被蓋住，不用畫；手機降到約 30fps 省電
      fpvAcc += dt;
      if (fpvAcc >= fpvEvery) { fpvAcc = 0; fpvView.render(fpv, fpvInput, state.t); }
    } else {
      renderAquarium(ctx, state, art);
    }
    win.requestAnimationFrame(frame);
  }
  refreshDaylight(state, Date.now(), daylightDate);
  renderAquarium(ctx, state, art);
  win.requestAnimationFrame(frame);

  const status = mountAquariumStatus({
    doc,
    win,
    fetchFn,
    intervalMs: opts && opts.statusIntervalMs
  });

  return {
    getState: () => state,
    drop: (x, y) => dropFood(state, x, y),
    getStatus: () => status && status.getView ? status.getView() : null,
    getTouch: () => touch,
    getSubInput: () => subInput,
    getOverlay: () => overlay,
    getAuthor: () => author,
    openAuthorCard: () => { if (author && typeof author.open === 'function') author.open(); },
    getAudio: () => audio,
    getSync: () => sync,
    getSubSync: () => subSync,
    getRaising: () => raising,
    getTank: () => state.tank || null,
    refreshTank,
    destroy() {
      if (typeof updateWaterLabel === 'function') updateWaterLabel(null);
      clearTouchTimers();
      if (refreshTimer && typeof win.clearInterval === 'function') win.clearInterval(refreshTimer);
      if (tipTimer && typeof win.clearTimeout === 'function') win.clearTimeout(tipTimer);
      if (raising) raising.destroy();
      toast.destroy();
      canvas.removeEventListener('pointerleave', onPointerLeave);
      if (subSync) subSync.release();
      if (sync) sync.destroy();
      if (audio && typeof audio.destroy === 'function') audio.destroy();
      if (overlay && typeof overlay.destroy === 'function') overlay.destroy();
      if (author && typeof author.destroy === 'function') author.destroy();
      win.removeEventListener('keydown', onSubKey);
      win.removeEventListener('keyup', onSubKey);
      win.removeEventListener('blur', clearSubKeys);
      win.removeEventListener('pagehide', onPageHideSub);
      if (subChipTimer && typeof win.clearTimeout === 'function') win.clearTimeout(subChipTimer);
      canvas.removeEventListener('pointerdown', onPointerDown);
      canvas.removeEventListener('pointermove', onPointerMove);
      canvas.removeEventListener('pointerup', onPointerUp);
      canvas.removeEventListener('pointercancel', onPointerCancel);
      canvas.removeEventListener('lostpointercapture', onPointerCancel);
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
