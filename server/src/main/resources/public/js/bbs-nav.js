/**
 * #1712 首頁 BBS 選單：游標列（↑／↓ 移動）、Enter／→ 進入、A/D/C/M 快速鍵、底部狀態列時鐘。
 * 彈窗（下載、主控台）開著或焦點在輸入框時不攔截按鍵；Esc 由 site-modal.js 處理。
 * 滑鼠與觸控本來就能直接點整列（連結撐滿該列），這裡只負責游標列反白與鍵盤。
 */
import { topModal } from './site-modal.js';

export function wrapIndex(current, delta, length) {
  if (!length) return -1;
  const base = current < 0 ? (delta > 0 ? -1 : 0) : current;
  return (((base + delta) % length) + length) % length;
}

export function findKeyIndex(keys, key) {
  if (!key || key.length !== 1) return -1;
  return keys.indexOf(String(key).toLowerCase());
}

const WEEKDAYS = ['日', '一', '二', '三', '四', '五', '六'];

export function formatClock(date) {
  const p = (n) => String(n).padStart(2, '0');
  return '[' + p(date.getMonth() + 1) + '/' + p(date.getDate()) + ' 星期' + WEEKDAYS[date.getDay()]
    + ' ' + p(date.getHours()) + ':' + p(date.getMinutes()) + ']';
}

function isTypingTarget(el) {
  if (!el || !el.tagName) return false;
  const tag = String(el.tagName).toLowerCase();
  if (tag === 'input' || tag === 'textarea' || tag === 'select') return true;
  return !!el.isContentEditable;
}

export function mountBbsMenu(opts) {
  const o = opts || {};
  const doc = o.doc || (typeof document !== 'undefined' ? document : null);
  const win = o.win || (typeof window !== 'undefined' ? window : null);
  if (!doc) return null;
  const menu = doc.querySelector('[data-bbs-menu]');
  if (!menu) return null;
  const items = Array.from(menu.querySelectorAll('.bbs-item'));
  if (!items.length) return null;
  const keys = items.map((li) => String(li.getAttribute('data-bbs-key') || '').toLowerCase());
  const isModalOpen = o.isModalOpen || (() => !!topModal());
  let active = Math.max(0, items.findIndex((li) => li.classList.contains('is-active')));

  function controlOf(li) {
    return li.querySelector('.bbs-link');
  }

  function setActive(idx, focus) {
    if (idx < 0 || idx >= items.length) return;
    active = idx;
    items.forEach((li, i) => {
      const on = i === idx;
      li.classList.toggle('is-active', on);
      const ctl = controlOf(li);
      if (ctl) {
        if (on) ctl.setAttribute('aria-current', 'true');
        else ctl.removeAttribute('aria-current');
      }
    });
    if (focus) {
      const ctl = controlOf(items[idx]);
      if (ctl && typeof ctl.focus === 'function') {
        try { ctl.focus({ preventScroll: true }); } catch (_e) { ctl.focus(); }
      }
    }
  }

  function activate(idx) {
    const li = items[idx];
    const ctl = li && controlOf(li);
    if (!ctl) return;
    setActive(idx, false);
    if (typeof ctl.click === 'function') ctl.click();
  }

  function onKey(ev) {
    if (!ev || ev.defaultPrevented) return;
    if (ev.ctrlKey || ev.metaKey || ev.altKey) return;
    if (isModalOpen() || isTypingTarget(ev.target)) return;
    const key = ev.key;
    if (key === 'ArrowDown' || key === 'Down') {
      ev.preventDefault();
      setActive(wrapIndex(active, 1, items.length), true);
    } else if (key === 'ArrowUp' || key === 'Up') {
      ev.preventDefault();
      setActive(wrapIndex(active, -1, items.length), true);
    } else if (key === 'Home') {
      ev.preventDefault();
      setActive(0, true);
    } else if (key === 'End') {
      ev.preventDefault();
      setActive(items.length - 1, true);
    } else if (key === 'ArrowRight' || key === 'Right') {
      ev.preventDefault();
      activate(active);
    } else if (key === 'Enter') {
      // 焦點在連結／按鈕上時，Enter 本來就會點它；其餘（焦點在 body）才由這裡送出
      const t = ev.target;
      const tag = t && t.tagName ? String(t.tagName).toLowerCase() : '';
      if (tag === 'a' || tag === 'button' || tag === 'summary') return;
      ev.preventDefault();
      activate(active);
    } else if (key.length === 1) {
      const idx = findKeyIndex(keys, key);
      if (idx >= 0) {
        ev.preventDefault();
        activate(idx);
      }
    }
  }

  function showCard() {
    const card = doc.getElementById('bbs-card');
    if (!card) return;
    if (typeof card.scrollIntoView === 'function') card.scrollIntoView({ block: 'nearest' });
    if (typeof card.focus === 'function') card.focus({ preventScroll: true });
    card.classList.add('is-flash');
    if (win && typeof win.setTimeout === 'function') win.setTimeout(() => card.classList.remove('is-flash'), 900);
  }

  items.forEach((li, i) => {
    li.addEventListener('mouseenter', () => setActive(i, false));
    const ctl = controlOf(li);
    if (ctl) ctl.addEventListener('focus', () => setActive(i, false));
    if (ctl && ctl.hasAttribute('data-bbs-about')) {
      ctl.addEventListener('click', (ev) => {
        ev.preventDefault();
        setActive(i, false);
        showCard();
      });
    }
  });
  setActive(active, false);
  doc.addEventListener('keydown', onKey);

  const clock = doc.querySelector('[data-bbs-clock]');
  let timer = null;
  function tick() {
    if (clock) clock.textContent = formatClock(new Date());
  }
  tick();
  if (clock && win && typeof win.setInterval === 'function') timer = win.setInterval(tick, 15000);

  return {
    getActive: () => active,
    setActive,
    activate,
    destroy() {
      doc.removeEventListener('keydown', onKey);
      if (timer && win && typeof win.clearInterval === 'function') win.clearInterval(timer);
    }
  };
}

if (typeof document !== 'undefined' && document.querySelector('[data-bbs-menu]')) {
  mountBbsMenu();
}
