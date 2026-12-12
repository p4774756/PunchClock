/**
 * #1791 網頁版茶水間 BBS（/bbs）：直接連同站 /ws/bbs，用 canvas 畫 80x24 ANSI 畫面。
 * 電腦用實體鍵盤；手機用底部快捷鍵列與「中文輸入列」（先在輸入框用注音／手寫組好句子再送出）。
 * 不連任何外部站台。
 */
import {
  COLS, ROWS, PALETTE, FLAGS, Terminal, cellWidth, encodeKey, splitForSend, SHORTCUTS
} from './bbs-term.js';

const FONT_STACK = '"Noto Sans Mono CJK TC","Sarasa Mono TC","MingLiU","細明體","PMingLiU","Menlo","Consolas",'
  + '"PingFang TC","Microsoft JhengHei","Noto Sans TC",monospace';

export function bbsSocketUrl(loc) {
  const l = loc || window.location;
  return (l.protocol === 'https:' ? 'wss://' : 'ws://') + l.host + '/ws/bbs';
}

/** 依可用空間算出每格寬度與列高（整個 80 欄一定放得進去，不會橫向溢出）。 */
export function fitCell(availW, availH, narrow) {
  const byW = availW / COLS;
  const cw = Math.max(3, Math.min(byW, availH / (ROWS * 2), 14));
  // 手機直向：寬度吃緊、高度有餘，列距最多拉大到 3.2 倍格寬（字形只微幅拉高），整個畫面比較好讀
  const lineRatio = narrow ? Math.max(2, Math.min(3.2, availH / (ROWS * cw))) : 2;
  return { cw, ch: cw * lineRatio, lineRatio };
}

export function mountBbsWeb(doc) {
  const d = doc || document;
  const canvas = d.querySelector('[data-bbs-canvas]');
  const stage = d.querySelector('[data-bbs-stage]');
  const statusEl = d.querySelector('[data-bbs-status]');
  const hiddenInput = d.querySelector('[data-bbs-keys]');
  const imeForm = d.querySelector('[data-bbs-ime]');
  const imeInput = d.querySelector('[data-bbs-ime-input]');
  const keybar = d.querySelector('[data-bbs-keybar]');
  if (!canvas || !stage) return null;
  const ctx2d = canvas.getContext('2d');
  const term = new Terminal(COLS, ROWS);
  const decoder = new TextDecoder('utf-8');

  let ws = null;
  let state = 'idle';
  let dirty = true;
  let blinkOn = true;
  let metrics = { cw: 8, ch: 16, dpr: 1, asciiFont: 14, wideFont: 15 };
  let lastKey = '';

  function setStatus(kind, text) {
    state = kind;
    if (statusEl) {
      statusEl.textContent = text;
      statusEl.setAttribute('data-state', kind);
    }
    d.documentElement.setAttribute('data-bbs-conn', kind);
  }

  // ---- 連線 ----
  function connect() {
    if (ws && (ws.readyState === 0 || ws.readyState === 1)) {
      try { ws.close(1000, 'reconnect'); } catch (_e) { /* ignore */ }
    }
    term.reset();
    dirty = true;
    setStatus('connecting', '連線中…');
    let sock;
    try {
      sock = new WebSocket(bbsSocketUrl());
    } catch (_e) {
      setStatus('closed', '無法連線，請按「重連」');
      return;
    }
    sock.binaryType = 'arraybuffer';
    ws = sock;
    sock.onopen = () => { if (ws === sock) setStatus('open', '已連線'); };
    sock.onmessage = (ev) => {
      if (ws !== sock) return;
      const text = typeof ev.data === 'string' ? ev.data : decoder.decode(ev.data, { stream: true });
      term.write(text);
      dirty = true;
    };
    sock.onclose = () => { if (ws === sock) setStatus('closed', '連線已結束，請按「重連」'); };
    sock.onerror = () => { if (ws === sock) setStatus('closed', '連線失敗，請按「重連」'); };
  }

  function send(text) {
    if (!text) return false;
    if (!ws || ws.readyState !== 1) {
      if (state !== 'connecting') setStatus('closed', '尚未連線，請按「重連」');
      return false;
    }
    for (const part of splitForSend(text)) ws.send(part);
    return true;
  }

  // ---- 版面與繪製 ----
  function layout() {
    const rect = stage.getBoundingClientRect();
    const availW = Math.max(120, Math.floor(rect.width) - 4);
    const availH = Math.max(80, Math.floor(rect.height) - 4);
    const narrow = availW < 640;
    const dpr = Math.max(1, Math.min(3, window.devicePixelRatio || 1));
    const fit = fitCell(availW, availH, narrow);
    // 格子大小取整數「裝置像素」，色塊之間才不會出現細縫
    const cw = Math.max(3, Math.floor(fit.cw * dpr));
    const ch = Math.max(6, Math.round(cw * fit.lineRatio));
    canvas.width = cw * COLS;
    canvas.height = ch * ROWS;
    canvas.style.width = (canvas.width / dpr) + 'px';
    canvas.style.height = (canvas.height / dpr) + 'px';
    // 讓 ASCII 剛好 1 格寬、全形字剛好 2 格寬：先量這組字型一個 ASCII 字的寬度比
    ctx2d.setTransform(1, 0, 0, 1, 0, 0);
    ctx2d.font = '100px ' + FONT_STACK;
    const adv = ctx2d.measureText('M').width / 100 || 0.6;
    const sy = 1 + (fit.lineRatio / 2 - 1) * 0.85;
    metrics = { cw, ch, dpr, sy, asciiFont: cw / adv, wideFont: Math.min(cw * 2 * 0.94, ch * 0.92 / sy) };
    dirty = true;
  }

  /** 畫一個字：ASCII 1 格寬、全形 2 格寬；列距比較大時字形只微幅拉高（sy）。 */
  function glyph(chr, wide, px, py, color) {
    const { cw, ch, sy } = metrics;
    ctx2d.fillStyle = color;
    ctx2d.textAlign = 'center';
    ctx2d.font = (wide ? metrics.wideFont : metrics.asciiFont) + 'px ' + FONT_STACK;
    const baseline = ch / 2 + 0.31 * metrics.wideFont * sy;
    ctx2d.save();
    ctx2d.translate(px + (wide ? cw : cw / 2), py + baseline);
    ctx2d.scale(1, sy);
    if (wide) ctx2d.fillText(chr, 0, 0, cw * 2);
    else ctx2d.fillText(chr, 0, 0);
    ctx2d.restore();
  }

  function underline(px, py, wpx, color) {
    const t = Math.max(1, Math.round(metrics.ch * 0.07));
    ctx2d.fillStyle = color;
    ctx2d.fillRect(px, py + metrics.ch - t - 1, wpx, t);
  }

  function drawCell(x, y, cell) {
    const { cw, ch } = metrics;
    const { fg, bg } = term.colors(cell);
    const px = x * cw;
    const py = y * ch;
    const wpx = cell.w === 2 ? cw * 2 : cw;
    if (bg !== 0) {
      ctx2d.fillStyle = PALETTE[bg];
      ctx2d.fillRect(px, py, wpx, ch);
    }
    if (cell.ch !== ' ' && cell.w !== 0) glyph(cell.ch, cell.w === 2, px, py, PALETTE[fg]);
    if (cell.flags & FLAGS.UNDERLINE && cell.w !== 0) underline(px, py, wpx, PALETTE[fg]);
  }

  function paint() {
    const { cw, ch } = metrics;
    ctx2d.setTransform(1, 0, 0, 1, 0, 0);
    ctx2d.fillStyle = PALETTE[0];
    ctx2d.fillRect(0, 0, cw * COLS, ch * ROWS);
    ctx2d.textBaseline = 'alphabetic';
    for (let y = 0; y < ROWS; y++) {
      const row = term.cells[y];
      for (let x = 0; x < COLS; x++) {
        const cell = row[x];
        if (cell.w === 0) continue;
        drawCell(x, y, cell.flags & FLAGS.BLINK && !blinkOn ? { ...cell, ch: ' ' } : cell);
      }
    }
    if (term.cursorVisible && blinkOn && state === 'open') {
      const cell = term.cells[term.y][term.x];
      const wide = !!cell && cell.w === 2;
      ctx2d.fillStyle = 'rgba(200,200,200,0.75)';
      ctx2d.fillRect(term.x * cw, term.y * ch, cw * (wide ? 2 : 1), ch);
      // 游標壓在字上：字改用黑色再畫一次
      if (cell && cell.ch && cell.ch !== ' ' && cell.w !== 0) glyph(cell.ch, wide, term.x * cw, term.y * ch, '#000');
    }
  }

  function frame() {
    if (dirty) {
      dirty = false;
      paint();
    }
    window.requestAnimationFrame(frame);
  }

  // ---- 輸入 ----
  function focusTerminal() {
    const coarse = window.matchMedia && window.matchMedia('(pointer: coarse)').matches;
    if (coarse) {
      if (imeInput) imeInput.focus({ preventScroll: true });
    } else if (hiddenInput) {
      hiddenInput.focus({ preventScroll: true });
    }
  }

  if (hiddenInput) {
    hiddenInput.addEventListener('keydown', (ev) => {
      const out = encodeKey(ev);
      if (out === null) return;
      ev.preventDefault();
      lastKey = out;
      send(out);
    });
    // 電腦輸入法（注音等）組字完成：把整段送出
    hiddenInput.addEventListener('compositionend', (ev) => {
      if (ev.data) send(ev.data);
      window.setTimeout(() => { hiddenInput.value = ''; }, 0);
    });
    // 沒有 keydown 可用的輸入（部分行動鍵盤、貼上）
    hiddenInput.addEventListener('input', (ev) => {
      if (ev.isComposing) return;
      const v = hiddenInput.value;
      hiddenInput.value = '';
      if (v) send(v);
    });
    hiddenInput.addEventListener('paste', (ev) => {
      ev.preventDefault();
      const t = (ev.clipboardData && ev.clipboardData.getData('text')) || '';
      if (t) send(t);
    });
  }
  stage.addEventListener('pointerdown', () => { window.setTimeout(focusTerminal, 0); });

  // 手機底部快捷鍵列
  function buildKeybar() {
    if (!keybar) return;
    keybar.textContent = '';
    for (const k of SHORTCUTS) {
      const b = d.createElement('button');
      b.type = 'button';
      b.className = 'bbs-key-btn bbs-key-' + k.id;
      b.textContent = k.label;
      b.title = k.title || k.label;
      b.setAttribute('data-key', k.id);
      b.setAttribute('aria-label', k.title || k.label);
      keybar.appendChild(b);
      // 按下去不要搶走焦點（手機鍵盤才不會一直收起來）
      b.addEventListener('mousedown', (ev) => ev.preventDefault());
      let delay = 0;
      let rep = 0;
      const stop = () => { window.clearTimeout(delay); window.clearInterval(rep); delay = 0; rep = 0; };
      const fire = () => {
        if (k.action === 'reconnect') connect();
        else send(k.send);
      };
      b.addEventListener('pointerdown', (ev) => {
        if (ev.button > 0) return;
        ev.preventDefault();
        b.setAttribute('data-down', '1');
        fire();
        if (k.repeat) {
          stop();
          delay = window.setTimeout(() => { rep = window.setInterval(fire, 90); }, 420);
        }
      });
      for (const t of ['pointerup', 'pointercancel', 'pointerleave']) {
        b.addEventListener(t, () => { b.removeAttribute('data-down'); stop(); });
      }
      // 鍵盤（Enter／空白）按到按鈕時才走 click，避免觸控重複送出
      b.addEventListener('click', (ev) => { if (ev.detail === 0) fire(); });
    }
  }

  // 中文輸入列
  let imeComposing = false;
  function submitIme(withEnter) {
    if (!imeInput) return;
    const text = imeInput.value;
    if (text) send(text);
    if (withEnter) send('\r');
    imeInput.value = '';
    imeInput.focus({ preventScroll: true });
  }
  if (imeForm && imeInput) {
    imeInput.addEventListener('compositionstart', () => { imeComposing = true; });
    imeInput.addEventListener('compositionend', () => { imeComposing = false; });
    imeForm.addEventListener('submit', (ev) => { ev.preventDefault(); });
    imeInput.addEventListener('keydown', (ev) => {
      if (ev.key === 'Enter') {
        if (ev.isComposing || imeComposing || ev.keyCode === 229) return; // 選字用的 Enter
        ev.preventDefault();
        submitIme(true);
      }
    });
    for (const btn of imeForm.querySelectorAll('[data-ime-send]')) {
      btn.addEventListener('mousedown', (ev) => ev.preventDefault());
      btn.addEventListener('click', () => submitIme(btn.getAttribute('data-ime-send') === 'enter'));
    }
  }

  buildKeybar();
  layout();
  if (typeof ResizeObserver === 'function') new ResizeObserver(layout).observe(stage);
  window.addEventListener('resize', layout);
  window.setInterval(() => { blinkOn = !blinkOn; dirty = true; }, 530);
  window.requestAnimationFrame(frame);
  connect();
  if (!(window.matchMedia && window.matchMedia('(pointer: coarse)').matches) && hiddenInput) hiddenInput.focus();

  return {
    term,
    connect,
    send,
    layout,
    get state() { return state; },
    get lastKey() { return lastKey; },
    cellWidth
  };
}

if (typeof document !== 'undefined' && document.querySelector('[data-bbs-canvas]')) {
  window.__bbsWeb = mountBbsWeb(document);
}
