/**
 * 右下角復古像素圖鑑／擺飾小抽屜（#1214）。
 * 只負責 DOM，養成資料走 pixel-aquarium-raising.js。
 */

import { drawerViewModel, DECOR_CATALOG, UNLOCK_SPECIES } from './pixel-aquarium-raising.js';

export function eventHitsRaisingChrome(ev) {
  const t = ev && ev.target;
  if (!t || typeof t.closest !== 'function') return false;
  return !!(t.closest('[data-aquarium-book]')
    || t.closest('[data-aquarium-drawer]'));
}

function setHidden(el, hidden) {
  if (!el) return;
  if (hidden) el.setAttribute('hidden', '');
  else el.removeAttribute('hidden');
}

function text(doc, tag, className, value) {
  const el = doc.createElement(tag);
  if (className) el.className = className;
  el.textContent = value == null ? '' : String(value);
  return el;
}

/** 把等級、珍珠、圖鑑與擺飾畫進抽屜；字都走 textContent。 */
export function renderAquariumDrawer(root, raw, opts) {
  if (!root) return drawerViewModel(raw);
  const doc = root.ownerDocument || (opts && opts.doc);
  const view = drawerViewModel(raw);
  const stats = root.querySelector('[data-aquarium-drawer-stats]');
  const species = root.querySelector('[data-aquarium-drawer-species]');
  const decor = root.querySelector('[data-aquarium-drawer-decor]');
  if (stats && doc) {
    stats.replaceChildren(
      text(doc, 'span', 'aq-drawer-stat', '等級 ' + view.level),
      text(doc, 'span', 'aq-drawer-stat', '成長 ' + view.growthStageName),
      text(doc, 'span', 'aq-drawer-stat', 'XP ' + view.xp),
      text(doc, 'span', 'aq-drawer-stat', '珍珠 ' + view.pearls)
    );
  } else if (stats) {
    stats.textContent = '等級 ' + view.level + '　' + view.growthStageName + '　XP ' + view.xp + '　珍珠 ' + view.pearls;
  }
  if (species && doc) {
    const nodes = view.species.map((s) => {
      const li = doc.createElement('li');
      li.className = 'aq-codex-item' + (s.unlocked ? ' is-on' : ' is-off');
      li.setAttribute('data-species', s.id);
      const name = text(doc, 'span', 'aq-codex-name', s.unlocked ? s.name : '？？？');
      const hint = text(doc, 'span', 'aq-codex-hint', s.unlocked ? '已邂逅' : 'XP ' + s.xp + ' 解鎖');
      li.appendChild(name);
      li.appendChild(hint);
      return li;
    });
    species.replaceChildren(...nodes);
  }
  if (decor && doc) {
    const nodes = view.decor.map((d) => {
      const li = doc.createElement('li');
      li.className = 'aq-decor-item' + (d.unlocked ? (d.active ? ' is-on' : ' is-off') : ' is-locked');
      li.setAttribute('data-decor', d.id);
      const name = text(doc, 'span', 'aq-decor-name', d.name);
      const action = doc.createElement('button');
      action.type = 'button';
      action.className = 'aq-decor-btn';
      action.setAttribute('data-decor-action', d.id);
      if (!d.unlocked) {
        action.textContent = d.cost + ' 珍珠解鎖';
        action.disabled = !d.canAfford;
      } else {
        action.textContent = d.active ? '收起來' : '放到缸裡';
        action.disabled = false;
      }
      li.appendChild(name);
      li.appendChild(action);
      return li;
    });
    decor.replaceChildren(...nodes);
  }
  return view;
}

export function mountAquariumDrawer(opts) {
  const o = opts || {};
  const doc = o.doc;
  if (!doc) return null;
  const root = o.root || doc.querySelector('[data-aquarium-drawer]');
  const book = o.book || doc.querySelector('[data-aquarium-book]');
  const closeBtn = root && root.querySelector('[data-aquarium-drawer-close]');
  let open = false;
  let snapshot = o.snapshot || null;

  function setOpen(next) {
    open = !!next;
    if (root) setHidden(root, !open);
    if (book) {
      book.setAttribute('aria-expanded', open ? 'true' : 'false');
      book.classList.toggle('is-open', open);
    }
  }

  function render(raw) {
    if (raw) snapshot = raw;
    return renderAquariumDrawer(root, snapshot, { doc });
  }

  function onBook(ev) {
    if (ev && typeof ev.preventDefault === 'function') ev.preventDefault();
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    setOpen(!open);
    if (open) render(snapshot);
    if (typeof o.onToggle === 'function') o.onToggle(open);
  }

  function onClose(ev) {
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    setOpen(false);
    if (typeof o.onToggle === 'function') o.onToggle(false);
  }

  function onRoot(ev) {
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    const t = ev && ev.target;
    if (!t || typeof t.closest !== 'function') return;
    const btn = t.closest('[data-decor-action]');
    if (!btn || btn.disabled) return;
    const id = btn.getAttribute('data-decor-action');
    const item = (drawerViewModel(snapshot).decor || []).find((d) => d.id === id);
    if (!item) return;
    if (!item.unlocked) {
      if (typeof o.onUnlock === 'function') o.onUnlock(id);
    } else if (typeof o.onToggleDecor === 'function') {
      o.onToggleDecor(id);
    }
  }

  if (book) {
    book.addEventListener('click', onBook);
    book.addEventListener('pointerdown', (ev) => {
      if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    });
  }
  if (closeBtn) closeBtn.addEventListener('click', onClose);
  if (root) {
    root.addEventListener('click', onRoot);
    root.addEventListener('pointerdown', (ev) => {
      if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    });
  }
  setOpen(false);
  if (snapshot) render(snapshot);

  return {
    isOpen: () => open,
    open: () => setOpen(true),
    close: () => setOpen(false),
    render,
    getSnapshot: () => snapshot
  };
}

export { DECOR_CATALOG, UNLOCK_SPECIES };
