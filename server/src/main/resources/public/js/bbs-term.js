/**
 * #1791 網頁版茶水間 BBS：終端機核心（不碰 DOM，Node 可直接測）。
 * - cellWidth：跟伺服器 BbsText／SysHelper BBS 外掛同一份字寬規則（中文、全形與歧義寬度符號佔 2 格）。
 * - Terminal：80x24 ANSI（VT100 子集）螢幕：游標移動、清除、SGR 16 色、粗體（亮色）、反白、底線。
 * - encodeKey／splitForSend：把鍵盤事件與手機輸入列文字轉成送給 /ws/bbs 的字串。
 */

export const COLS = 80;
export const ROWS = 24;
/** 單一 frame 最多送這麼多字（伺服器一次最多收 8192 字，留一點餘裕）。 */
export const MAX_SEND_CHARS = 4000;

export function cellWidth(cp) {
  if (cp < 0x20 || (cp >= 0x7f && cp < 0xa0)) return 0;
  return isWide(cp) ? 2 : 1;
}

export function isWide(cp) {
  if (cp < 0xa7) return false;
  return cp === 0xa7 || cp === 0xb0 || cp === 0xb1 || cp === 0xd7 || cp === 0xf7
    || (cp >= 0x1100 && cp <= 0x115f)
    || (cp >= 0x2010 && cp <= 0x2027)
    || (cp >= 0x2030 && cp <= 0x203e)
    || cp === 0x2103 || cp === 0x2105 || cp === 0x2116 || cp === 0x2121
    || (cp >= 0x2160 && cp <= 0x217f)
    || (cp >= 0x2190 && cp <= 0x22ff)
    || (cp >= 0x2460 && cp <= 0x27bf)
    || (cp >= 0x2e80 && cp <= 0x303e)
    || (cp >= 0x3041 && cp <= 0x33ff)
    || (cp >= 0x3400 && cp <= 0x4dbf)
    || (cp >= 0x4e00 && cp <= 0x9fff)
    || (cp >= 0xa000 && cp <= 0xa4cf)
    || (cp >= 0xac00 && cp <= 0xd7a3)
    || (cp >= 0xf900 && cp <= 0xfaff)
    || (cp >= 0xfe10 && cp <= 0xfe19)
    || (cp >= 0xfe30 && cp <= 0xfe6f)
    || (cp >= 0xff00 && cp <= 0xff60)
    || (cp >= 0xffe0 && cp <= 0xffe6)
    || (cp >= 0x1f300 && cp <= 0x1f64f)
    || (cp >= 0x1f900 && cp <= 0x1f9ff)
    || (cp >= 0x20000 && cp <= 0x3fffd);
}

/** 標準 16 色（前 8 個普通色、後 8 個亮色）。 */
export const PALETTE = [
  '#000000', '#aa0000', '#00aa00', '#aa5500', '#0000aa', '#aa00aa', '#00aaaa', '#c0c0c0',
  '#555555', '#ff5555', '#55ff55', '#ffff55', '#5555ff', '#ff55ff', '#55ffff', '#ffffff'
];
export const DEFAULT_FG = 7;
export const DEFAULT_BG = 0;

const FLAG_BOLD = 1;
const FLAG_UNDERLINE = 2;
const FLAG_BLINK = 4;
const FLAG_INVERSE = 8;
export const FLAGS = { BOLD: FLAG_BOLD, UNDERLINE: FLAG_UNDERLINE, BLINK: FLAG_BLINK, INVERSE: FLAG_INVERSE };

function blankCell() {
  return { ch: ' ', w: 1, fg: DEFAULT_FG, bg: DEFAULT_BG, flags: 0 };
}

export class Terminal {
  constructor(cols, rows) {
    this.cols = cols || COLS;
    this.rows = rows || ROWS;
    this.reset();
  }

  reset() {
    this.cells = [];
    for (let y = 0; y < this.rows; y++) this.cells.push(this._blankRow());
    this.x = 0;
    this.y = 0;
    this.wrapPending = false;
    this.cursorVisible = true;
    this.fg = DEFAULT_FG;
    this.bg = DEFAULT_BG;
    this.flags = 0;
    this._state = 'ground';
    this._params = '';
    this.version = 0;
  }

  _blankRow() {
    const row = [];
    for (let x = 0; x < this.cols; x++) row.push(blankCell());
    return row;
  }

  /** 目前這一格實際要畫的前景／背景（含粗體變亮、反白）。 */
  colors(cell) {
    let fg = cell.fg;
    let bg = cell.bg;
    if (cell.flags & FLAG_BOLD && fg < 8) fg += 8;
    if (cell.flags & FLAG_INVERSE) {
      const t = fg;
      fg = bg;
      bg = t;
    }
    return { fg, bg };
  }

  /** 螢幕上的純文字（測試與除錯用），每列去掉尾端空白。 */
  lines() {
    return this.cells.map((row) => row.map((c) => (c.w === 0 ? '' : c.ch)).join('').replace(/\s+$/, ''));
  }

  write(text) {
    for (const ch of String(text)) this._feed(ch);
    this.version++;
  }

  _feed(ch) {
    const cp = ch.codePointAt(0);
    switch (this._state) {
      case 'esc':
        if (ch === '[') {
          this._state = 'csi';
          this._params = '';
        } else if (ch === ']') {
          this._state = 'osc';
        } else if (ch === '(' || ch === ')') {
          this._state = 'charset';
        } else {
          this._state = 'ground';
          if (ch === 'c') this.reset();
        }
        return;
      case 'charset':
        this._state = 'ground';
        return;
      case 'osc':
        if (cp === 7) this._state = 'ground';
        else if (cp === 0x1b) this._state = 'osc-esc';
        return;
      case 'osc-esc':
        this._state = 'ground';
        return;
      case 'csi':
        if (cp >= 0x30 && cp <= 0x3f) {
          this._params += ch;
        } else if (cp >= 0x20 && cp <= 0x2f) {
          this._params += ch;
        } else {
          this._state = 'ground';
          this._csi(ch, this._params);
        }
        return;
      default:
        break;
    }
    if (cp === 0x1b) {
      this._state = 'esc';
    } else if (cp === 0x0d) {
      this.x = 0;
      this.wrapPending = false;
    } else if (cp === 0x0a) {
      this._lineFeed();
    } else if (cp === 0x08) {
      if (this.x > 0) this.x--;
      this.wrapPending = false;
    } else if (cp === 0x09) {
      this.x = Math.min(this.cols - 1, (Math.floor(this.x / 8) + 1) * 8);
      this.wrapPending = false;
    } else if (cp < 0x20 || (cp >= 0x7f && cp < 0xa0)) {
      // 其他控制字元（含 BEL）：忽略，保持靜音
    } else {
      this._put(ch, cellWidth(cp));
    }
  }

  _lineFeed() {
    if (this.y >= this.rows - 1) {
      this.cells.shift();
      this.cells.push(this._blankRow());
    } else {
      this.y++;
    }
  }

  _put(ch, w) {
    if (this.wrapPending || this.x + w > this.cols) {
      this.x = 0;
      this._lineFeed();
      this.wrapPending = false;
    }
    const row = this.cells[this.y];
    // 蓋到寬字的其中一半時，另一半也清成空白
    this._breakWide(row, this.x);
    if (w === 2) this._breakWide(row, this.x + 1);
    row[this.x] = { ch, w, fg: this.fg, bg: this.bg, flags: this.flags };
    if (w === 2) row[this.x + 1] = { ch: '', w: 0, fg: this.fg, bg: this.bg, flags: this.flags };
    this.x += w;
    if (this.x >= this.cols) {
      this.x = this.cols - 1;
      this.wrapPending = true;
    }
  }

  _breakWide(row, x) {
    if (x < 0 || x >= this.cols) return;
    const c = row[x];
    if (c.w === 2 && x + 1 < this.cols) row[x + 1] = blankCell();
    if (c.w === 0 && x - 1 >= 0) row[x - 1] = blankCell();
    if (c.w !== 1) row[x] = blankCell();
  }

  _nums(params, def) {
    const clean = params.replace(/[^0-9;]/g, '');
    if (clean === '') return [def];
    return clean.split(';').map((s) => (s === '' ? def : parseInt(s, 10)));
  }

  _csi(final, params) {
    const priv = params.startsWith('?');
    const n = this._nums(params, 0);
    const a = n[0];
    switch (final) {
      case 'H':
      case 'f': {
        const r = (n[0] || 1) - 1;
        const c = ((n.length > 1 ? n[1] : 1) || 1) - 1;
        this.y = Math.min(this.rows - 1, Math.max(0, r));
        this.x = Math.min(this.cols - 1, Math.max(0, c));
        this.wrapPending = false;
        break;
      }
      case 'A': this.y = Math.max(0, this.y - (a || 1)); this.wrapPending = false; break;
      case 'B': this.y = Math.min(this.rows - 1, this.y + (a || 1)); this.wrapPending = false; break;
      case 'C': this.x = Math.min(this.cols - 1, this.x + (a || 1)); this.wrapPending = false; break;
      case 'D': this.x = Math.max(0, this.x - (a || 1)); this.wrapPending = false; break;
      case 'G': this.x = Math.min(this.cols - 1, Math.max(0, (a || 1) - 1)); this.wrapPending = false; break;
      case 'J': this._eraseDisplay(a); break;
      case 'K': this._eraseLine(a); break;
      case 'm': this._sgr(n); break;
      case 'h':
      case 'l':
        if (priv && n.includes(25)) this.cursorVisible = final === 'h';
        break;
      default:
        break;
    }
  }

  _eraseCells(y, from, to) {
    const row = this.cells[y];
    for (let x = from; x < to; x++) {
      this._breakWide(row, x);
      row[x] = { ch: ' ', w: 1, fg: DEFAULT_FG, bg: this.bg, flags: 0 };
    }
  }

  _eraseDisplay(mode) {
    if (mode === 2 || mode === 3) {
      for (let y = 0; y < this.rows; y++) this._eraseCells(y, 0, this.cols);
    } else if (mode === 1) {
      for (let y = 0; y < this.y; y++) this._eraseCells(y, 0, this.cols);
      this._eraseCells(this.y, 0, this.x + 1);
    } else {
      this._eraseCells(this.y, this.x, this.cols);
      for (let y = this.y + 1; y < this.rows; y++) this._eraseCells(y, 0, this.cols);
    }
  }

  _eraseLine(mode) {
    if (mode === 2) this._eraseCells(this.y, 0, this.cols);
    else if (mode === 1) this._eraseCells(this.y, 0, this.x + 1);
    else this._eraseCells(this.y, this.x, this.cols);
  }

  _sgr(codes) {
    for (const c of codes) {
      if (c === 0) {
        this.fg = DEFAULT_FG;
        this.bg = DEFAULT_BG;
        this.flags = 0;
      } else if (c === 1) this.flags |= FLAG_BOLD;
      else if (c === 4) this.flags |= FLAG_UNDERLINE;
      else if (c === 5) this.flags |= FLAG_BLINK;
      else if (c === 7) this.flags |= FLAG_INVERSE;
      else if (c === 22) this.flags &= ~FLAG_BOLD;
      else if (c === 24) this.flags &= ~FLAG_UNDERLINE;
      else if (c === 25) this.flags &= ~FLAG_BLINK;
      else if (c === 27) this.flags &= ~FLAG_INVERSE;
      else if (c >= 30 && c <= 37) this.fg = c - 30;
      else if (c === 39) this.fg = DEFAULT_FG;
      else if (c >= 40 && c <= 47) this.bg = c - 40;
      else if (c === 49) this.bg = DEFAULT_BG;
      else if (c >= 90 && c <= 97) this.fg = c - 90 + 8;
      else if (c >= 100 && c <= 107) this.bg = c - 100 + 8;
    }
  }
}

// ---- 鍵盤 ----

const ESC = '\u001b';
export const SPECIAL_KEYS = {
  ArrowUp: ESC + '[A',
  ArrowDown: ESC + '[B',
  ArrowRight: ESC + '[C',
  ArrowLeft: ESC + '[D',
  Home: ESC + '[1~',
  Insert: ESC + '[2~',
  Delete: ESC + '[3~',
  End: ESC + '[4~',
  PageUp: ESC + '[5~',
  PageDown: ESC + '[6~',
  Enter: '\r',
  Backspace: '\u007f',
  Escape: ESC,
  Tab: '\t'
};

/**
 * 鍵盤事件轉成要送出的字串；不是終端機要處理的鍵（例如單獨的 Shift、瀏覽器快速鍵 Ctrl+T）回傳 null。
 * 輸入法組字中（isComposing／keyCode 229）一律回傳 null，等 compositionend 再送整段文字。
 */
export function encodeKey(ev) {
  if (!ev || ev.isComposing || ev.keyCode === 229) return null;
  const key = ev.key;
  if (ev.metaKey) return null;
  if (ev.ctrlKey && !ev.altKey) {
    if (key && key.length === 1) {
      const c = key.toLowerCase().charCodeAt(0);
      if (c >= 0x61 && c <= 0x7a) return String.fromCharCode(c - 0x60);
      if (key === '[') return ESC;
    }
    if (SPECIAL_KEYS[key]) return SPECIAL_KEYS[key];
    return null;
  }
  if (SPECIAL_KEYS[key]) return SPECIAL_KEYS[key];
  if (ev.altKey) return null;
  if (key && [...key].length === 1) return key;
  return null;
}

/** 把一長串文字切成不超過 max 字的段落（不拆開代理對），換行統一成 Enter（CR）。 */
export function splitForSend(text, max) {
  const limit = max || MAX_SEND_CHARS;
  const s = String(text == null ? '' : text).replace(/\r\n|\n/g, '\r');
  const out = [];
  let cur = '';
  for (const ch of s) {
    if (cur.length + ch.length > limit) {
      out.push(cur);
      cur = '';
    }
    cur += ch;
  }
  if (cur) out.push(cur);
  return out;
}

/** 手機底部快捷鍵：標籤與送出的內容（顯示順序即畫面順序）。repeat 代表按住會連發。 */
export const SHORTCUTS = [
  { id: 'up', label: '↑', send: SPECIAL_KEYS.ArrowUp, repeat: true, title: '上' },
  { id: 'down', label: '↓', send: SPECIAL_KEYS.ArrowDown, repeat: true, title: '下' },
  { id: 'left', label: '←', send: SPECIAL_KEYS.ArrowLeft, repeat: true, title: '左' },
  { id: 'right', label: '→', send: SPECIAL_KEYS.ArrowRight, repeat: true, title: '右' },
  { id: 'enter', label: 'Enter', send: '\r', title: '確定' },
  { id: 'pgup', label: 'PgUp', send: SPECIAL_KEYS.PageUp, repeat: true, title: '上一頁' },
  { id: 'pgdn', label: 'PgDn', send: SPECIAL_KEYS.PageDown, repeat: true, title: '下一頁' },
  { id: 'post', label: '^P 發文', send: '\u0010', title: 'Ctrl+P 發表文章' },
  { id: 'push', label: 'X 推文', send: 'X', title: '推文' },
  { id: 'save', label: '^X 存檔', send: '\u0018', title: 'Ctrl+X 存檔' },
  { id: 'sym', label: '^E 符號', send: '\u0005', title: 'Ctrl+E 符號快選' },
  { id: 'back', label: 'q 返回', send: 'q', title: '返回上一層' },
  { id: 'esc', label: 'Esc', send: ESC, title: 'Esc' },
  { id: 'bs', label: '⌫', send: SPECIAL_KEYS.Backspace, repeat: true, title: '退格' },
  { id: 'reconnect', label: '重連', action: 'reconnect', title: '重新連線' }
];
