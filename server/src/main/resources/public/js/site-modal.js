/** #1528 首頁彈窗共用開關：淡入淡出、✕／Esc／點背景關閉，關閉後焦點回到原本的按鈕。
 *  #1932 彈窗開著時按 ← 也關閉（焦點在輸入框時除外，左鍵仍移動文字游標）。 */

export const FADE_MS = 180;

const stack = [];
const returnFocus = new WeakMap();
let keyBound = false;

function docOf(el) {
  return (el && el.ownerDocument) || (typeof document !== 'undefined' ? document : null);
}

function winOf(doc) {
  return (doc && doc.defaultView) || (typeof window !== 'undefined' ? window : null);
}

function reducedMotion(win) {
  try {
    return !!(win && win.matchMedia && win.matchMedia('(prefers-reduced-motion: reduce)').matches);
  } catch (_e) {
    return false;
  }
}

export function isModalOpen(el) {
  return !!el && !el.hidden && el.classList.contains('is-open');
}

export function topModal() {
  return stack.length ? stack[stack.length - 1] : null;
}

function isTypingTarget(el) {
  if (!el || !el.tagName) return false;
  const tag = String(el.tagName).toLowerCase();
  if (tag === 'input' || tag === 'textarea' || tag === 'select') return true;
  return !!el.isContentEditable;
}

function onKey(ev) {
  if (!ev) return;
  const esc = ev.key === 'Escape' || ev.key === 'Esc';
  const left = ev.key === 'ArrowLeft' || ev.key === 'Left';
  if (!esc && !left) return;
  if (left) {
    if (ev.defaultPrevented || ev.ctrlKey || ev.metaKey || ev.altKey || ev.shiftKey) return;
    const doc = typeof document !== 'undefined' ? document : null;
    if (isTypingTarget(ev.target) || isTypingTarget(doc && doc.activeElement)) return;
  }
  const top = topModal();
  if (!top) return;
  // 其他浮層自己處理 Esc；只有最上層是我們的彈窗才關
  ev.preventDefault();
  closeModal(top);
}

export function wireModal(el, opts) {
  if (!el || el.getAttribute('data-site-modal-wired') === 'yes') return el;
  el.setAttribute('data-site-modal-wired', 'yes');
  const o = opts || {};
  el.addEventListener('click', (ev) => {
    const target = ev.target;
    if (target === el) {
      closeModal(el);
      return;
    }
    const closer = target && typeof target.closest === 'function' ? target.closest('[data-site-modal-close]') : null;
    if (closer && el.contains(closer)) {
      ev.preventDefault();
      closeModal(el);
    }
  });
  if (typeof o.onClose === 'function') el.__siteModalOnClose = o.onClose;
  const doc = docOf(el);
  const win = winOf(doc);
  if (!keyBound && win) {
    keyBound = true;
    win.addEventListener('keydown', onKey);
  }
  return el;
}

export function openModal(el, opener) {
  if (!el) return false;
  const doc = docOf(el);
  const win = winOf(doc);
  wireModal(el);
  if (opener) returnFocus.set(el, opener);
  if (stack.indexOf(el) < 0) stack.push(el);
  el.hidden = false;
  el.removeAttribute('hidden');
  el.setAttribute('aria-hidden', 'false');
  if (doc && doc.body) doc.body.classList.add('site-modal-open');
  const show = () => el.classList.add('is-open');
  if (win && typeof win.requestAnimationFrame === 'function' && !reducedMotion(win)) {
    win.requestAnimationFrame(() => win.requestAnimationFrame(show));
  } else {
    show();
  }
  const focusTarget = el.querySelector('[data-site-modal-focus]') || el.querySelector('[data-site-modal-close]');
  if (focusTarget && typeof focusTarget.focus === 'function') {
    try { focusTarget.focus({ preventScroll: true }); } catch (_e) { focusTarget.focus(); }
  }
  return true;
}

export function closeModal(el) {
  if (!el || el.hidden) return false;
  const doc = docOf(el);
  const win = winOf(doc);
  const idx = stack.indexOf(el);
  if (idx >= 0) stack.splice(idx, 1);
  el.classList.remove('is-open');
  el.setAttribute('aria-hidden', 'true');
  const finish = () => {
    if (el.classList.contains('is-open')) return;
    el.hidden = true;
    el.setAttribute('hidden', '');
  };
  if (win && typeof win.setTimeout === 'function' && !reducedMotion(win)) {
    win.setTimeout(finish, FADE_MS);
  } else {
    finish();
  }
  if (doc && doc.body && !stack.length) doc.body.classList.remove('site-modal-open');
  const back = returnFocus.get(el);
  if (back && typeof back.focus === 'function') {
    try { back.focus({ preventScroll: true }); } catch (_e) { back.focus(); }
  }
  if (typeof el.__siteModalOnClose === 'function') el.__siteModalOnClose();
  return true;
}
