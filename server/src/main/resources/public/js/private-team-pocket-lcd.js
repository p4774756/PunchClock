/** 160×144 Game Boy Color 風 LCD（窗邊預覽與彈窗共用繪製）。 */

import {
  MARY_PHASE,
  POCKET_MARY_RING,
  POCKET_MARY_RING_LEN,
  POCKET_MARY_SYMBOL_COUNT,
  createMaryState,
  maryPreviewState,
  maryTotalBet
} from './private-team-pocket-mary.js';

export const POCKET_LCD_W = 160;
export const POCKET_LCD_H = 144;

const PAL = {
  bg: '#efe6c4',
  bgHi: '#e4d9b0',
  ink: '#2a2018',
  inkLo: '#6a5840',
  gold: '#e6c44a',
  goldHi: '#f8e07a',
  goldLo: '#b88918',
  panel: '#f7edd0',
  select: '#6a4a18'
};

/** 12×12 像素圖：每格約 4 色（1–4），對應 PX_PAL。 */
const PX = {
  apple: [
    '....11......',
    '...122......',
    '....2.33....',
    '...333333...',
    '..33333333..',
    '..33443333..',
    '..33444333..',
    '..33344333..',
    '..33333333..',
    '...333333...',
    '....3333....',
    '............'
  ],
  orange: [
    '......11....',
    '.....122....',
    '...222222...',
    '..22333322..',
    '..23333332..',
    '..23344332..',
    '..23344332..',
    '..23333332..',
    '..22333322..',
    '...222222...',
    '....2..2....',
    '............'
  ],
  lemon: [
    '............',
    '.....13.....',
    '...111111...',
    '..11441111..',
    '.1111111111.',
    '111111111111',
    '111111111111',
    '.1111111111.',
    '..11111111..',
    '...122221...',
    '.....22.....',
    '............'
  ],
  bell: [
    '.....11.....',
    '....1221....',
    '...122221...',
    '...122221...',
    '..12222221..',
    '..12222221..',
    '..12222221..',
    '.1222222221.',
    '..11111111..',
    '.11..44..11.',
    '.....44.....',
    '............'
  ],
  watermelon: [
    '............',
    '.1111111111.',
    '122222222221',
    '123333333321',
    '123434343321',
    '.1233333321.',
    '.1122222211.',
    '..11111111..',
    '...1....1...',
    '............',
    '............',
    '............'
  ],
  star: [
    '.....22.....',
    '.....22.....',
    '....2222....',
    '222222222222',
    '.2222112222.',
    '..22222222..',
    '..22222222..',
    '.2222..2222.',
    '.333....333.',
    '33........33',
    '3..........3',
    '............'
  ],
  seven: [
    '.1111111111.',
    '11111111111.',
    '11222222211.',
    '........11..',
    '.......11...',
    '......11....',
    '.....11.....',
    '....11......',
    '...11.......',
    '..11........',
    '.11.........',
    '............'
  ],
  bar: [
    '............',
    '111111111111',
    '1..........1',
    '1.22.2.222.1',
    '1.2.2.2.2.21',
    '1.22.2.222.1',
    '1.2.2.2.2.2.',
    '1.22.2.2.22.',
    '1..........1',
    '111111111111',
    '............',
    '............'
  ],
  lucky: [
    '............',
    '.....11.....',
    '....1221....',
    '...122221...',
    '..12233221..',
    '.1223333221.',
    '.1233333321.',
    '..12333321..',
    '...123321...',
    '....1221....',
    '.....11.....',
    '............'
  ],
  again: [
    '....1111....',
    '...1....2...',
    '..1......2..',
    '.1........2.',
    '.1......11..',
    '.1.....1111.',
    '.2........1.',
    '..........1.',
    '.2........1.',
    '..2......1..',
    '...2....1...',
    '....2222....'
  ]
};

const PX_PAL = {
  apple: { '1': '#2d5a1e', '2': '#4a8c2a', '3': '#d22a2a', '4': '#f0c8c0' },
  orange: { '1': '#2d6a1e', '2': '#e87818', '3': '#c05808', '4': '#f0b040' },
  lemon: { '1': '#f0d030', '2': '#c8a010', '3': '#6a8c20', '4': '#fff4a0' },
  bell: { '1': '#e8c430', '2': '#b88810', '3': '#fff4d0', '4': '#c82020' },
  watermelon: { '1': '#1a6a28', '2': '#5aab40', '3': '#d23040', '4': '#2a1810' },
  star: { '1': '#fff8d0', '2': '#f0c430', '3': '#d09010', '4': '#ffe878' },
  seven: { '1': '#d01818', '2': '#fff0f0', '3': '#8a1010', '4': '#ffd0d0' },
  bar: { '1': '#1a2040', '2': '#f0f0f8', '3': '#c01818', '4': '#8890b0' },
  lucky: { '1': '#e8f4ff', '2': '#40c0f0', '3': '#1868c8', '4': '#0a3878' },
  again: { '1': '#20a848', '2': '#0e6a28', '3': '#e8ffe8', '4': '#f0d060' }
};

const SYM_KEYS = ['apple', 'orange', 'lemon', 'bell', 'watermelon', 'star', 'seven', 'bar'];

function drawScanlines(ctx) {
  ctx.fillStyle = PAL.bg;
  ctx.fillRect(0, 0, POCKET_LCD_W, POCKET_LCD_H);
  ctx.fillStyle = PAL.bgHi;
  for (let y = 0; y < POCKET_LCD_H; y += 4) {
    if (y % 8 === 0) ctx.fillRect(0, y, POCKET_LCD_W, 1);
  }
}

/** 外圈 24 格：上 8、右 4、下 8、左 4，等大正方格、順時針自左上起。 */
const RING_CELL = 14;
const RING_COLS = 8;
const RING_ROWS_SIDE = 4;
const RING_OX = (POCKET_LCD_W - RING_COLS * RING_CELL) / 2;
const RING_OY = 16;

export function pocketMaryRingPos(i) {
  const idx = ((Math.floor(Number(i)) % POCKET_MARY_RING_LEN) + POCKET_MARY_RING_LEN) % POCKET_MARY_RING_LEN;
  let x;
  let y;
  if (idx < 8) {
    x = RING_OX + idx * RING_CELL;
    y = RING_OY;
  } else if (idx < 12) {
    x = RING_OX + (RING_COLS - 1) * RING_CELL;
    y = RING_OY + RING_CELL + (idx - 8) * RING_CELL;
  } else if (idx < 20) {
    x = RING_OX + (19 - idx) * RING_CELL;
    y = RING_OY + RING_CELL + RING_ROWS_SIDE * RING_CELL;
  } else {
    x = RING_OX;
    y = RING_OY + RING_CELL + (23 - idx) * RING_CELL;
  }
  return { x: x + RING_CELL / 2, y: y + RING_CELL / 2 };
}

function ringPos(i) {
  return pocketMaryRingPos(i);
}

export function pocketMaryRingHoleCenter() {
  return {
    x: POCKET_LCD_W / 2,
    y: RING_OY + RING_CELL + (RING_ROWS_SIDE * RING_CELL) / 2
  };
}

function spriteKey(cell) {
  if (!cell) return null;
  if (cell.t === 'lucky') return 'lucky';
  if (cell.t === 'again') return 'again';
  const id = Math.floor(cell.id);
  if (id >= 0 && id < SYM_KEYS.length) return SYM_KEYS[id];
  return 'apple';
}

function drawPixelSprite(ctx, key, cx, cy) {
  const rows = PX[key];
  const pal = PX_PAL[key];
  if (!rows || !pal) return;
  const sz = rows.length;
  const x0 = Math.round(cx - sz / 2);
  const y0 = Math.round(cy - sz / 2);
  for (let y = 0; y < rows.length; y++) {
    const row = rows[y];
    for (let x = 0; x < row.length; x++) {
      const c = row[x];
      if (c === '.' || !pal[c]) continue;
      ctx.fillStyle = pal[c];
      ctx.fillRect(x0 + x, y0 + y, 1, 1);
    }
  }
}

function drawRingCell(ctx, i, lit, flashOn) {
  const p = ringPos(i);
  const cell = POCKET_MARY_RING[i];
  const on = lit === i;
  const w = RING_CELL;
  const h = RING_CELL;
  const x = p.x - w / 2;
  const y = p.y - h / 2;
  if (on) {
    ctx.fillStyle = flashOn ? PAL.goldHi : PAL.gold;
    ctx.fillRect(x - 1, y - 1, w + 2, h + 2);
    ctx.fillStyle = '#fff6c8';
    ctx.fillRect(x, y, w, h);
    ctx.strokeStyle = PAL.goldLo;
    ctx.lineWidth = 2;
    ctx.strokeRect(x + 0.5, y + 0.5, w - 1, h - 1);
  } else {
    ctx.fillStyle = PAL.bgHi;
    ctx.fillRect(x, y, w, h);
    ctx.strokeStyle = PAL.ink;
    ctx.lineWidth = 1;
    ctx.strokeRect(x, y, w, h);
  }
  drawPixelSprite(ctx, spriteKey(cell), p.x, p.y);
}

function drawMaryTitle(ctx, cx, cy, frame) {
  const fr = frame % 48;
  const shift = fr < 8 ? 0 : fr < 16 ? 1 : 0;
  ctx.fillStyle = PAL.ink;
  ctx.font = 'bold 11px monospace';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText('小瑪莉', cx - shift, cy - 14);
}

function drawBetRow(ctx, st, lit, flashOn, frame) {
  const yIcon = POCKET_LCD_H - 20;
  const yNum = POCKET_LCD_H - 7;
  const n = POCKET_MARY_SYMBOL_COUNT;
  const slotW = POCKET_LCD_W / n;
  const bets = st.bets || [];
  const fr = frame != null ? Math.floor(Number(frame)) : 0;
  for (let id = 0; id < n; id++) {
    const cx = slotW * id + slotW / 2;
    const cur = st.phase === MARY_PHASE.BET && st.cursor === id;
    if (cur) {
      // 金色外框＋深色內底，選中格在奶油底上對比較強。
      const x = Math.round(cx - 10);
      const y = yIcon - 8;
      const blink = fr % 16 < 10;
      ctx.fillStyle = blink ? PAL.goldHi : PAL.gold;
      ctx.fillRect(x, y, 20, 26);
      ctx.fillStyle = PAL.ink;
      ctx.fillRect(x + 2, y + 2, 16, 22);
    }
    drawPixelSprite(ctx, SYM_KEYS[id], cx, yIcon - 1);
    const amt = Math.max(0, Math.floor(bets[id] || 0));
    ctx.fillStyle = cur ? PAL.bg : PAL.ink;
    ctx.font = '7px monospace';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'top';
    ctx.fillText(String(amt), cx, yNum);
  }
}

export function drawPocketMaryLcd(ctx, state, frame) {
  if (!ctx) return;
  const st = state || createMaryState(0);
  const fr = frame != null ? Math.floor(Number(frame)) : 0;
  const flashOn = st.flash <= 0 || fr % 8 < 4;
  const lit = st.phase === MARY_PHASE.SPIN ? st.litIndex : st.stopIndex;

  ctx.imageSmoothingEnabled = false;

  drawScanlines(ctx);

  ctx.fillStyle = PAL.ink;
  ctx.font = 'bold 8px monospace';
  ctx.textAlign = 'left';
  ctx.textBaseline = 'top';
  ctx.fillText('CREDIT ' + Math.max(0, Math.floor(st.credit)), 4, 3);
  ctx.textAlign = 'right';
  ctx.fillText('WIN ' + Math.max(0, Math.floor(st.pendingWin)), POCKET_LCD_W - 4, 3);

  for (let i = 0; i < POCKET_MARY_RING_LEN; i++) {
    drawRingCell(ctx, i, lit, flashOn);
  }

  const { x: cx, y: cy } = pocketMaryRingHoleCenter();
  const panelHalfH = 24;
  const panelHalfW = 38;
  ctx.fillStyle = PAL.panel;
  ctx.fillRect(cx - panelHalfW, cy - panelHalfH, panelHalfW * 2, panelHalfH * 2);
  ctx.strokeStyle = PAL.ink;
  ctx.lineWidth = 1;
  ctx.strokeRect(cx - panelHalfW, cy - panelHalfH, panelHalfW * 2, panelHalfH * 2);

  drawMaryTitle(ctx, cx, cy, fr);

  ctx.fillStyle = PAL.ink;
  ctx.font = 'bold 10px monospace';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  const statusShort = st.status || '';
  ctx.fillText(statusShort.slice(0, 8), cx, cy);

  if (st.phase === MARY_PHASE.BET) {
    const total = maryTotalBet(st);
    ctx.font = 'bold 8px monospace';
    ctx.fillText('總注 ' + total, cx, cy + 12);
    ctx.font = '7px monospace';
    ctx.fillStyle = PAL.inkLo;
    ctx.fillText('PRESS A', cx, cy + 20);
  } else if (st.phase === MARY_PHASE.DOUBLE) {
    const hint = st.doublePick === 'small' ? '1-6小' : st.doublePick === 'big' ? '8-13大' : '左右押';
    ctx.font = 'bold 8px monospace';
    ctx.fillText(hint + ' A比', cx, cy + 15);
  } else if (st.phase === MARY_PHASE.WIN) {
    ctx.font = 'bold 8px monospace';
    ctx.fillText('A收 B比', cx, cy + 15);
  }

  drawBetRow(ctx, st, lit, flashOn, fr);
}

export function drawPocketIdleLcd(ctx, opts) {
  const chips = opts && opts.chips != null ? Math.max(0, Math.floor(Number(opts.chips))) : 0;
  const st = createMaryState(chips);
  const frame = opts && opts.frame != null ? Math.floor(Number(opts.frame)) : 0;
  const pressed = (opts && opts.pressedKeys) || {};
  drawPocketMaryLcd(ctx, st, frame);
  if (pressed.start || pressed.a) {
    /* 按鍵閃爍由外框處理 */
  }
}

export function drawPocketMaryPreviewLcd(ctx) {
  drawPocketMaryLcd(ctx, maryPreviewState(), 0);
}

export function makePocketLcdCanvas(doc, win) {
  const d = doc || globalThis.document;
  const c = d && d.createElement ? d.createElement('canvas') : null;
  if (!c) return null;
  c.width = POCKET_LCD_W;
  c.height = POCKET_LCD_H;
  return c;
}
