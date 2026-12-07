import { adminFetch, fetchCsrfFromSession } from './admin-session.js';
import { GRAFFITI_SIG_KEY, mountConfirmEdit, readStored, writeStored } from './confirm-edit.js';

// 簽到本純邏輯（不依賴 Three.js）。署名整理、空白畫布、牆面格子供 node:test。
// 面板本身用 pointer events，手機上畫的時候不讓頁面跟著捲。

export const GRAFFITI_WIDTH = 512;
export const GRAFFITI_HEIGHT = 256;
export const WALL_SLOTS = 12;
export const SIGNATURE_MAX = 12;
export const ANONYMOUS_SIGNATURE = '路過的旅人';
export const GRAFFITI_COLORS = Object.freeze([
  '#1f2430', '#f06a2a', '#1f4d73', '#f4a0c0', '#7ec8ea', '#9fd9b4', '#f6d35a', '#ffffff'
]);
export const GRAFFITI_BRUSHES = Object.freeze([4, 14, 28]);

export function normalizeSignature(raw) {
  const cleaned = String(raw == null ? '' : raw).replace(/[\u0000-\u001F\u007F]/g, '').trim();
  if (!cleaned) return ANONYMOUS_SIGNATURE;
  if (Array.from(cleaned).length > SIGNATURE_MAX) return null;
  return cleaned;
}

export function isBlankCanvas(imageData) {
  const data = imageData && imageData.data;
  if (!data || !data.length) return true;
  for (let i = 3; i < data.length; i += 4) {
    if (data[i] !== 0) return false;
  }
  return true;
}

/** 最新的一批貼上牆，不足的格子是 null（空白磚）。 */
export function wallSlots(items, count) {
  const n = count == null ? WALL_SLOTS : count;
  const list = items || [];
  const slots = [];
  for (let i = 0; i < n; i++) slots.push(list[i] || null);
  return slots;
}

export function formatGraffitiDate(ms) {
  const date = new Date(ms);
  if (Number.isNaN(date.getTime())) return '';
  const p = (n) => String(n).padStart(2, '0');
  return date.getFullYear() + '-' + p(date.getMonth() + 1) + '-' + p(date.getDate())
    + ' ' + p(date.getHours()) + ':' + p(date.getMinutes());
}

/** 字串雜湊（只求穩定分散，同一個 id 永遠得到同一個數字）。 */
function hashId(id) {
  const text = String(id == null ? '' : id);
  let h = 2166136261;
  for (let i = 0; i < text.length; i++) {
    h ^= text.charCodeAt(i);
    h = Math.imul(h, 16777619) >>> 0;
  }
  return h >>> 0;
}

export const CARD_PIN_COLORS = Object.freeze(['#d6403a', '#e8b923', '#2f6fb5', '#3f9a58']);
export const CARD_TAPE_COUNT = 4;

/** 每張拍立得的微旋轉與固定方式只看 id，重整頁面不會變。 */
export function cardLook(id) {
  const h = hashId(id);
  const tilt = ((h % 61) - 30) / 10; // -3.0 ~ +3.0 度
  const pinned = ((h >>> 6) % 2) === 0;
  return {
    tilt,
    kind: pinned ? 'pin' : 'tape',
    pinColor: CARD_PIN_COLORS[(h >>> 9) % CARD_PIN_COLORS.length],
    tape: (h >>> 12) % CARD_TAPE_COUNT,
    lift: (h >>> 15) % 3
  };
}

export function createGraffitiController(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis.window;
  const hooks = (opts && opts.hooks) || {};
  const root = doc.getElementById('graffitiBoard');
  const paint = root && root.querySelector('[data-graffiti-paint]');
  const signatureInput = root && root.querySelector('[data-graffiti-signature]');
  const statusEl = root && root.querySelector('[data-graffiti-status]');
  const listEl = root && root.querySelector('[data-graffiti-list]');
  const submitBtn = root && root.querySelector('[data-graffiti-submit]');
  const backBtn = root && root.querySelector('[data-graffiti-back]');
  const zoomEl = root && root.querySelector('[data-graffiti-zoom]');
  const zoomImg = zoomEl && zoomEl.querySelector('[data-graffiti-zoom-img]');
  const zoomWho = zoomEl && zoomEl.querySelector('[data-graffiti-zoom-who]');
  const zoomWhen = zoomEl && zoomEl.querySelector('[data-graffiti-zoom-when]');
  const zoomClose = zoomEl && zoomEl.querySelector('[data-graffiti-zoom-close]');
  // 留言牆最後一格的哨兵：手機上整張板子一起捲，靠它接續載入下一批。
  const sentinel = doc.createElement('div');
  sentinel.className = 'graffiti-sentinel';
  sentinel.setAttribute('aria-hidden', 'true');
  let observer = null;
  // 簽到本在首頁（頁面是公開快取的），站長身分打開時再向伺服器確認，才會出現「刪除」。
  const isAdmin = () => !!(win && win.PUNCHCLOCK_AUTHENTICATED);
  let openState = false;
  let color = GRAFFITI_COLORS[0];
  let brush = GRAFFITI_BRUSHES[1];
  let erasing = false;
  let drawing = false;
  let last = null;
  const undos = [];
  let nextBefore = null;
  let loading = false;
  let listDone = false;
  const seen = Object.create(null);

  let signatureEdit = null;
  if (signatureInput) {
    const stored = readStored(win && win.localStorage, GRAFFITI_SIG_KEY);
    if (stored) signatureInput.value = stored;
    signatureEdit = mountConfirmEdit(signatureInput, {
      max: SIGNATURE_MAX,
      initial: signatureInput.value,
      normalize: (raw) => String(raw == null ? '' : raw).trim(),
      canSave: (draft) => normalizeSignature(draft) != null,
      onConfirm: (value) => writeStored(win && win.localStorage, GRAFFITI_SIG_KEY, value)
    });
  }

  function setStatus(text) {
    if (statusEl) statusEl.textContent = text || '';
  }

  function ctx2d() {
    return paint ? paint.getContext('2d') : null;
  }

  function snapshot() {
    const ctx = ctx2d();
    if (!ctx) return;
    if (undos.length > 24) undos.shift();
    undos.push(ctx.getImageData(0, 0, paint.width, paint.height));
  }

  function blank() {
    const ctx = ctx2d();
    if (!ctx) return true;
    return isBlankCanvas(ctx.getImageData(0, 0, paint.width, paint.height));
  }

  function renderTools() {
    if (!root) return;
    root.querySelectorAll('[data-graffiti-color]').forEach((btn) => {
      const on = btn.getAttribute('data-graffiti-color') === color && !erasing;
      btn.setAttribute('aria-pressed', on ? 'true' : 'false');
    });
    root.querySelectorAll('[data-graffiti-brush]').forEach((btn) => {
      const on = Number(btn.getAttribute('data-graffiti-brush')) === brush && !erasing;
      btn.setAttribute('aria-pressed', on ? 'true' : 'false');
    });
    const eraser = root.querySelector('[data-graffiti-eraser]');
    if (eraser) eraser.setAttribute('aria-pressed', erasing ? 'true' : 'false');
  }

  function openZoom(item) {
    if (!zoomEl || !zoomImg) return;
    zoomImg.src = '/api/graffiti/' + encodeURIComponent(item.id) + '.png';
    if (zoomWho) zoomWho.textContent = item.signature || ANONYMOUS_SIGNATURE;
    if (zoomWhen) {
      zoomWhen.dateTime = String(item.createdAt || '');
      zoomWhen.textContent = formatGraffitiDate(item.createdAt);
    }
    zoomEl.hidden = false;
    if (zoomClose && win.requestAnimationFrame) win.requestAnimationFrame(() => zoomClose.focus());
  }

  function closeZoom() {
    if (!zoomEl || zoomEl.hidden) return false;
    zoomEl.hidden = true;
    if (zoomImg) zoomImg.removeAttribute('src');
    return true;
  }

  function setOpen(next) {
    const want = !!next;
    if (want === openState) return;
    if (!want) closeZoom();
    openState = want;
    if (root) {
      root.hidden = !want;
      root.setAttribute('aria-hidden', want ? 'false' : 'true');
    }
    if (doc.body) doc.body.classList.toggle('graffiti-open', want);
    if (typeof hooks.onChange === 'function') hooks.onChange({ open: want });
    if (want) {
      setStatus('');
      confirmAdmin().then(loadFirst);
      const focusEl = backBtn || paint;
      if (focusEl && win.requestAnimationFrame) {
        win.requestAnimationFrame(() => focusEl.focus());
      }
    }
  }

  function confirmAdmin() {
    if (isAdmin() || !win || typeof win.fetch !== 'function') return Promise.resolve();
    return Promise.resolve(fetchCsrfFromSession(win)).catch(() => '');
  }

  function pointOf(event) {
    const rect = paint.getBoundingClientRect();
    const sx = rect.width ? paint.width / rect.width : 1;
    const sy = rect.height ? paint.height / rect.height : 1;
    return {
      x: (event.clientX - rect.left) * sx,
      y: (event.clientY - rect.top) * sy
    };
  }

  function drawTo(point) {
    const ctx = ctx2d();
    if (!ctx || !last) return;
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.lineWidth = brush;
    ctx.globalCompositeOperation = erasing ? 'destination-out' : 'source-over';
    ctx.strokeStyle = color;
    ctx.beginPath();
    ctx.moveTo(last.x, last.y);
    ctx.lineTo(point.x, point.y);
    ctx.stroke();
    last = point;
  }

  function onTouchMove(event) {
    // 在畫布上畫的時候不讓頁面跟著捲（舊版 Safari 不完全吃 touch-action）。
    if (event.cancelable) event.preventDefault();
  }

  function onPointerDown(event) {
    if (!paint || event.button != null && event.button !== 0) return;
    event.preventDefault();
    if (paint.setPointerCapture) paint.setPointerCapture(event.pointerId);
    snapshot();
    drawing = true;
    last = pointOf(event);
    drawTo({ x: last.x + 0.01, y: last.y + 0.01 });
  }

  function onPointerMove(event) {
    if (!drawing) return;
    event.preventDefault();
    drawTo(pointOf(event));
  }

  function onPointerUp(event) {
    if (!drawing) return;
    drawing = false;
    last = null;
    if (event) event.preventDefault();
  }

  function undo() {
    const ctx = ctx2d();
    const prev = undos.pop();
    if (!ctx || !prev) return;
    ctx.putImageData(prev, 0, 0);
  }

  function clearPaint() {
    const ctx = ctx2d();
    if (!ctx) return;
    snapshot();
    ctx.clearRect(0, 0, paint.width, paint.height);
  }

  function itemNode(item, landing) {
    const look = cardLook(item.id);
    const card = doc.createElement('article');
    card.className = 'graffiti-card is-' + look.kind + (landing ? ' is-landing' : '');
    card.setAttribute('data-id', item.id);
    card.style.setProperty('--tilt', look.tilt + 'deg');
    card.style.setProperty('--pin', look.pinColor);
    card.setAttribute('data-lift', String(look.lift));
    if (look.kind === 'tape') card.setAttribute('data-tape', String(look.tape));
    const fix = doc.createElement('span');
    fix.className = look.kind === 'pin' ? 'graffiti-pin' : 'graffiti-card-tape';
    fix.setAttribute('aria-hidden', 'true');
    const who = item.signature || ANONYMOUS_SIGNATURE;
    const photo = doc.createElement('button');
    photo.type = 'button';
    photo.className = 'graffiti-card-photo';
    photo.setAttribute('aria-label', who + ' 的簽到，點擊看大圖');
    photo.title = '看大圖';
    const img = doc.createElement('img');
    img.alt = '';
    img.loading = 'lazy';
    img.src = '/api/graffiti/' + encodeURIComponent(item.id) + '.png';
    photo.appendChild(img);
    photo.addEventListener('click', () => openZoom(item));
    const meta = doc.createElement('div');
    meta.className = 'graffiti-card-meta';
    const name = doc.createElement('strong');
    name.textContent = who;
    const when = doc.createElement('time');
    when.dateTime = String(item.createdAt || '');
    when.textContent = formatGraffitiDate(item.createdAt);
    meta.appendChild(name);
    meta.appendChild(when);
    card.appendChild(fix);
    card.appendChild(photo);
    card.appendChild(meta);
    if (isAdmin()) {
      const del = doc.createElement('button');
      del.type = 'button';
      del.className = 'graffiti-delete';
      del.textContent = '刪除';
      del.title = '從簽到本移除（管理員）';
      del.addEventListener('click', () => removeItem(item.id, card));
      card.appendChild(del);
    }
    return card;
  }

  function appendNode(node) {
    if (sentinel.parentNode === listEl) listEl.insertBefore(node, sentinel);
    else listEl.appendChild(node);
  }

  function prependItem(item) {
    if (!listEl || !item || seen[item.id]) return;
    seen[item.id] = true;
    const empty = listEl.querySelector('[data-graffiti-empty]');
    if (empty) empty.remove();
    listEl.insertBefore(itemNode(item, true), listEl.firstChild);
  }

  function watchSentinel() {
    if (observer || !listEl || typeof win.IntersectionObserver !== 'function') return;
    observer = new win.IntersectionObserver((entries) => {
      if (entries.some((e) => e.isIntersecting) && openState && nextBefore != null) loadPage(nextBefore);
    }, { rootMargin: '0px 0px 160px 0px' });
    observer.observe(sentinel);
  }

  async function loadPage(before) {
    if (loading || listDone) return;
    loading = true;
    try {
      const query = before ? ('?limit=24&before=' + encodeURIComponent(before)) : '?limit=24';
      const res = await win.fetch('/api/graffiti' + query);
      const body = await res.json();
      const items = body && body.items || [];
      if (!listEl) return;
      if (!before && !items.length) {
        listEl.textContent = '';
        const empty = doc.createElement('p');
        empty.className = 'graffiti-empty';
        empty.setAttribute('data-graffiti-empty', '');
        empty.textContent = '簽到本還是空白的。';
        appendNode(empty);
      }
      items.forEach((item) => {
        if (!item || seen[item.id]) return;
        seen[item.id] = true;
        appendNode(itemNode(item));
      });
      nextBefore = body && body.nextBefore != null ? body.nextBefore : null;
      if (!nextBefore) listDone = true;
    } catch (err) {
      setStatus('簽到清單暫時讀不到');
    } finally {
      loading = false;
    }
  }

  function loadFirst() {
    nextBefore = null;
    listDone = false;
    loading = false;
    Object.keys(seen).forEach((key) => { delete seen[key]; });
    if (listEl) {
      listEl.textContent = '';
      listEl.appendChild(sentinel);
      watchSentinel();
    }
    loadPage(null);
  }

  async function removeItem(id, card) {
    if (!win.confirm('確定刪掉這則簽到？')) return;
    const res = await adminFetch(win, '/api/graffiti/' + encodeURIComponent(id), { method: 'DELETE' });
    if (!res.ok) {
      setStatus('沒能刪掉');
      return;
    }
    delete seen[id];
    if (card && card.parentNode) card.parentNode.removeChild(card);
    if (typeof hooks.onWallChange === 'function') hooks.onWallChange();
    setStatus('已從簽到本移除');
  }

  async function submit() {
    if (!paint || blank()) {
      setStatus('先在簽到本上畫一點再送出');
      return;
    }
    const name = signatureInput ? signatureInput.value : '';
    if (normalizeSignature(name) == null) {
      setStatus('署名最多 12 個字');
      return;
    }
    setStatus('送出中…');
    if (submitBtn) submitBtn.disabled = true;
    try {
      const blob = await new Promise((resolve) => paint.toBlob(resolve, 'image/png'));
      if (!blob) {
        setStatus('這幅畫沒能存成圖');
        return;
      }
      const form = new win.FormData();
      form.append('image', blob, 'graffiti.png');
      form.append('signature', name);
      const res = await win.fetch('/api/graffiti', { method: 'POST', body: form });
      const body = await res.json().catch(() => ({}));
      if (!res.ok) {
        setStatus(body && body.message ? body.message : '沒能貼上簽到本');
        return;
      }
      clearPaint();
      undos.length = 0;
      if (signatureEdit) signatureEdit.cancel();
      else if (signatureInput) signatureInput.value = '';
      if (body.item) prependItem(body.item);
      if (typeof hooks.onWallChange === 'function') hooks.onWallChange();
      setStatus('已貼上簽到本');
    } catch (err) {
      setStatus('沒能貼上簽到本');
    } finally {
      if (submitBtn) submitBtn.disabled = false;
    }
  }

  function onKey(event) {
    if (!openState || event.key !== 'Escape') return;
    event.preventDefault();
    if (closeZoom()) return;
    setOpen(false);
  }

  function onListScroll() {
    if (!listEl || listDone || loading || nextBefore == null) return;
    if (listEl.scrollTop + listEl.clientHeight > listEl.scrollHeight - 48) {
      loadPage(nextBefore);
    }
  }

  if (paint) {
    paint.width = GRAFFITI_WIDTH;
    paint.height = GRAFFITI_HEIGHT;
    const pointerOpts = { passive: false };
    paint.addEventListener('pointerdown', onPointerDown, pointerOpts);
    paint.addEventListener('pointermove', onPointerMove, pointerOpts);
    paint.addEventListener('pointerup', onPointerUp, pointerOpts);
    paint.addEventListener('pointercancel', onPointerUp, pointerOpts);
    paint.addEventListener('touchstart', onTouchMove, pointerOpts);
    paint.addEventListener('touchmove', onTouchMove, pointerOpts);
  }
  if (root) {
    root.querySelectorAll('[data-graffiti-color]').forEach((btn) => {
      btn.addEventListener('click', () => {
        color = btn.getAttribute('data-graffiti-color');
        erasing = false;
        renderTools();
      });
    });
    root.querySelectorAll('[data-graffiti-brush]').forEach((btn) => {
      btn.addEventListener('click', () => {
        brush = Number(btn.getAttribute('data-graffiti-brush'));
        erasing = false;
        renderTools();
      });
    });
    const eraser = root.querySelector('[data-graffiti-eraser]');
    if (eraser) eraser.addEventListener('click', () => { erasing = true; renderTools(); });
    const undoBtn = root.querySelector('[data-graffiti-undo]');
    if (undoBtn) undoBtn.addEventListener('click', undo);
    const clearBtn = root.querySelector('[data-graffiti-clear]');
    if (clearBtn) clearBtn.addEventListener('click', clearPaint);
    if (submitBtn) submitBtn.addEventListener('click', submit);
    if (backBtn) backBtn.addEventListener('click', () => setOpen(false));
    if (zoomEl) {
      zoomEl.addEventListener('click', (event) => {
        if (event.target === zoomEl || event.target === zoomClose || (zoomClose && zoomClose.contains(event.target))) closeZoom();
        else if (event.target && event.target.closest && event.target.closest('.graffiti-zoom-card')) closeZoom();
      });
    }
  }
  if (listEl) listEl.addEventListener('scroll', onListScroll);
  if (win) win.addEventListener('keydown', onKey);
  doc.querySelectorAll('[data-open-graffiti]').forEach((el) => {
    el.addEventListener('click', (event) => {
      event.preventDefault();
      setOpen(true);
    });
  });
  renderTools();
  if (root) {
    root.hidden = true;
    root.setAttribute('aria-hidden', 'true');
  }

  return {
    open: () => setOpen(true),
    close: () => setOpen(false),
    isOpen: () => openState,
    reload: () => { if (openState) loadFirst(); }
  };
}
