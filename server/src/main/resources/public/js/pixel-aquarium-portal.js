/**
 * #1372 首頁魚缸沙地上的隱藏像素銅人：點一下經水波轉場前往 /meridian。
 * 不加入擺飾清單，點到它不可搶走潛水艇駕駛權。
 */
import { playPortalRipple } from './page-portal-ripple.js';

/** 位於貝殼燈（0.33）左側、靠近 0.27 的前景小石頭與 0.17 的岩石之間。 */
export const TONGREN_FX = 0.205;
export const TONGREN_SIZE = Object.freeze({ w: 5, h: 11, bury: 3 });
export const TONGREN_HIT_PAD = 3;
export const TONGREN_TIP = '經絡';
export const TONGREN_HREF = '/meridian';
export const TONGREN_LABEL = '前往經絡頁';

/** 復古像素銅人（5×11）：深銅描邊、胸前一點穴位亮點；下三列半埋進沙子。 */
const TONGREN_COLORS = Object.freeze({
  K: [72, 44, 22],
  F: [118, 74, 32],
  f: [166, 108, 48],
  L: [196, 148, 72],
  l: [222, 186, 110],
  i: [236, 208, 128]
});

const TONGREN_ROWS = Object.freeze([
  '..K..',
  '.KlK.',
  '.KfK.',
  'KfLfK',
  '.KFK.',
  'KfiFK',
  '.KfK.',
  '.KfK.',
  '.KfK.',
  '.K.K.',
  '.K.K.'
]);

export function tongrenGrid() {
  return TONGREN_ROWS.map((row) => row.split('').map((ch) => (ch === '.' ? null : (TONGREN_COLORS[ch] || null))));
}

export function portalSlot(layout) {
  const W = layout.width;
  const S = layout.sandTop;
  const { w, h, bury } = TONGREN_SIZE;
  return {
    x: Math.round(W * TONGREN_FX),
    y: S + bury - 1,
    w,
    h,
    bury
  };
}

/** 點到可見的上半身（含一點沙子交界），不含埋在沙裡的腳。 */
export function hitPortal(layout, x, y) {
  if (!layout || x == null || y == null) return false;
  const s = portalSlot(layout);
  const pad = TONGREN_HIT_PAD;
  if (Math.abs(x - s.x) > s.w / 2 + pad) return false;
  const top = s.y - s.h - pad;
  const bottom = s.y - s.bury + pad + 1;
  return y >= top && y <= bottom;
}

export function drawPortal(ctx, layout, sprite) {
  if (!ctx || !layout) return;
  const s = portalSlot(layout);
  const x = Math.round(s.x - s.w / 2);
  const y = Math.round(s.y - s.h);
  if (sprite) {
    ctx.globalAlpha = 1;
    ctx.drawImage(sprite, x, y);
    return;
  }
  const grid = tongrenGrid();
  for (let row = 0; row < grid.length; row++) {
    for (let col = 0; col < grid[row].length; col++) {
      const c = grid[row][col];
      if (!c) continue;
      ctx.fillStyle = 'rgb(' + c[0] + ',' + c[1] + ',' + c[2] + ')';
      ctx.fillRect(x + col, y + row, 1, 1);
    }
  }
}

export function makePortalSprite(doc) {
  if (!doc || typeof doc.createElement !== 'function') return null;
  const grid = tongrenGrid();
  const h = grid.length;
  const w = grid[0].length;
  const canvas = doc.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const cx = canvas.getContext && canvas.getContext('2d');
  if (!cx || typeof cx.createImageData !== 'function') return null;
  const img = cx.createImageData(w, h);
  const data = img.data;
  for (let row = 0; row < h; row++) {
    for (let col = 0; col < w; col++) {
      const c = grid[row][col];
      if (!c) continue;
      const i = (row * w + col) * 4;
      data[i] = c[0];
      data[i + 1] = c[1];
      data[i + 2] = c[2];
      data[i + 3] = 255;
    }
  }
  cx.putImageData(img, 0, 0);
  return canvas;
}

/** 把虛擬像素座標換成按鈕在畫面上的 CSS 像素（相對 canvas 的 offset parent 時用 getBoundingClientRect）。 */
export function portalCssRect(canvas, layout) {
  if (!canvas || !layout || typeof canvas.getBoundingClientRect !== 'function') return null;
  const box = canvas.getBoundingClientRect();
  if (!box.width || !box.height) return null;
  const s = portalSlot(layout);
  const sx = box.width / layout.width;
  const sy = box.height / layout.height;
  const visH = s.h - s.bury + 1;
  return {
    left: box.left + (s.x - s.w / 2) * sx,
    top: box.top + (s.y - s.h) * sy,
    width: Math.max(8, s.w * sx),
    height: Math.max(8, visH * sy)
  };
}

export function goToMeridian(opts) {
  const o = opts || {};
  return playPortalRipple({
    win: o.win,
    doc: o.doc,
    href: o.href || TONGREN_HREF,
    assign: o.assign
  });
}

/**
 * 在銅人上方放一個視覺低調、可聚焦的透明按鈕（鍵盤與點擊用）。
 * 回傳 { button, sync, destroy }。
 */
export function mountTongrenButton(opts) {
  const o = opts || {};
  const doc = o.doc || (o.win && o.win.document);
  const win = o.win || globalThis;
  const canvas = o.canvas;
  const getLayout = o.getLayout;
  if (!doc || !canvas) return null;
  let button = doc.querySelector && doc.querySelector('[data-aq-tongren]');
  if (!button) {
    button = doc.createElement('button');
    button.type = 'button';
    button.className = 'aq-tongren';
    button.setAttribute('data-aq-tongren', '');
    button.setAttribute('aria-label', TONGREN_LABEL);
    button.setAttribute('title', TONGREN_TIP);
    const parent = canvas.parentNode || doc.body;
    if (parent && parent.appendChild) parent.appendChild(button);
  }
  function sync() {
    const layout = getLayout && getLayout();
    const r = portalCssRect(canvas, layout);
    if (!r) return;
    button.style.left = Math.round(r.left) + 'px';
    button.style.top = Math.round(r.top) + 'px';
    button.style.width = Math.round(r.width) + 'px';
    button.style.height = Math.round(r.height) + 'px';
  }
  function onClick(ev) {
    if (ev && typeof ev.preventDefault === 'function') ev.preventDefault();
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    goToMeridian({ win, doc, assign: o.assign });
  }
  function onHover() {
    if (typeof o.onHover === 'function') o.onHover(button);
    else if (typeof o.onFocus === 'function') o.onFocus(button);
  }
  function onLeave() {
    if (typeof o.onLeave === 'function') o.onLeave(button);
  }
  if (button.addEventListener) {
    button.addEventListener('click', onClick);
    button.addEventListener('focus', onHover);
    button.addEventListener('pointerenter', onHover);
    button.addEventListener('pointerleave', onLeave);
    button.addEventListener('blur', onLeave);
  }
  sync();
  return {
    button,
    sync,
    destroy() {
      if (button.removeEventListener) {
        button.removeEventListener('click', onClick);
        button.removeEventListener('focus', onHover);
        button.removeEventListener('pointerenter', onHover);
        button.removeEventListener('pointerleave', onLeave);
        button.removeEventListener('blur', onLeave);
      }
      if (button.parentNode && button.parentNode.removeChild) button.parentNode.removeChild(button);
    }
  };
}
