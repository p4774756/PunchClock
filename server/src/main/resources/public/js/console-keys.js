/**
 * #1964 裝置管理（首頁「裝置主控台」彈窗、/console）的 BBS 鍵盤操控：
 * ↑ / ↓ 選裝置、Enter / → 展開或收合選取的裝置、1–5 切換頂部分頁。
 * 鍵盤游標反白只在按過 ↑／↓ 後出現；觸控／滑鼠點擊、切分頁或關閉彈窗後收起。
 * ← / Esc 關閉彈窗由 site-modal.js（首頁彈窗）與 embed-close.js（iframe／?embed=1 內嵌）處理。
 * 在輸入框打字、或有子視窗（登入／確認）開著時不搶按鍵。
 */

export const CONSOLE_KEY_TABS = ['devices', 'about', 'gallery', 'private-gallery', 'accounts'];
export const DEVICE_CURSOR_CLASS = 'is-key-cursor';

export function isTypingTarget(el) {
  if (!el || !el.tagName) return false;
  const tag = String(el.tagName).toLowerCase();
  if (tag === 'input' || tag === 'textarea' || tag === 'select') return true;
  if (el.isContentEditable) return true;
  if (typeof el.getAttribute === 'function') {
    const ce = el.getAttribute('contenteditable');
    if (ce != null && ce !== 'false') return true;
  }
  return false;
}

function isShown(el) {
  if (!el) return false;
  if (el.hidden === true) return false;
  if (typeof el.hasAttribute === 'function' && el.hasAttribute('hidden')) return false;
  return true;
}

/** 子視窗：登入小視窗、其他 dialog／aria-modal（裝置主控台自己的彈窗不算）。 */
export function hasNestedModalOpen(doc) {
  if (!doc) return false;
  if (doc.body && doc.body.classList && typeof doc.body.classList.contains === 'function'
      && doc.body.classList.contains('console-login-open')) {
    return true;
  }
  const login = doc.getElementById && doc.getElementById('consoleLoginModal');
  if (login && isShown(login)) return true;
  if (typeof doc.querySelectorAll !== 'function') return false;
  const dialogs = doc.querySelectorAll('dialog[open], [aria-modal="true"]');
  for (const el of Array.from(dialogs || [])) {
    if (!isShown(el)) continue;
    // 首頁「下載」彈窗的卡片本身沒有 hidden，關著時外層 .site-modal 才是 hidden
    const host = typeof el.closest === 'function' ? el.closest('.site-modal, [hidden]') : null;
    if (host && host !== el && !isShown(host)) continue;
    if (typeof el.getClientRects === 'function' && el.getClientRects().length === 0) continue;
    if (el.id === 'consoleModal') continue;
    if (typeof el.closest === 'function' && el.closest('#consoleModal') && el.hasAttribute && el.hasAttribute('data-console-mount')) continue;
    if (el.hasAttribute && el.hasAttribute('data-console-mount')) continue;
    return true;
  }
  return false;
}

function isActivatable(el, root) {
  if (!el || typeof el.closest !== 'function') return false;
  // 只看主控台裡面的按鈕／連結；從首頁用鍵盤打開彈窗時，焦點還留在首頁的「裝置主控台」連結上
  if (root && typeof root.contains === 'function' && !root.contains(el)) return false;
  return !!el.closest('button, a[href], summary, [role="button"]:not(.device-head), [role="tab"], [role="link"]');
}

function tabButtonAvailable(doc, tab) {
  const btn = doc.querySelector && doc.querySelector('.console-tab[data-tab="' + tab + '"]');
  if (!btn) return false;
  if (btn.hidden) return false;
  const win = doc.defaultView;
  if (win && typeof win.getComputedStyle === 'function') {
    try {
      if (win.getComputedStyle(btn).display === 'none') return false;
    } catch (_e) { /* ignore */ }
  }
  return true;
}

/**
 * 純判斷：這顆鍵在目前狀態下要做什麼。回傳 { type, ... } 或 null（不處理）。
 * state: { authenticated, currentTab, isAdmin, typing, nestedModal, onActivatable, onDeviceHead }
 */
export function resolveConsoleKey(ev, state) {
  if (!ev || ev.defaultPrevented) return null;
  if (ev.ctrlKey || ev.metaKey || ev.altKey) return null;
  const s = state || {};
  if (!s.authenticated) return null;
  if (s.typing || s.nestedModal) return null;
  const key = ev.key;
  if (/^[1-5]$/.test(key) && !ev.shiftKey) {
    const tab = CONSOLE_KEY_TABS[Number(key) - 1];
    if (Array.isArray(s.availableTabs) && s.availableTabs.indexOf(tab) < 0) return null;
    return { type: 'tab', tab };
  }
  if (key === 'ArrowUp' || key === 'Up') return s.currentTab === 'devices' ? { type: 'move', delta: -1 } : null;
  if (key === 'ArrowDown' || key === 'Down') return s.currentTab === 'devices' ? { type: 'move', delta: 1 } : null;
  if (key === 'Enter' || key === 'ArrowRight' || key === 'Right') {
    if (s.currentTab !== 'devices') return null;
    if (ev.shiftKey) return null;
    if (s.onActivatable) return null;
    // 裝置標題列上按 Enter 已由原本的折疊處理，避免切兩次
    if (key === 'Enter' && s.onDeviceHead) return null;
    return { type: 'toggle' };
  }
  return null;
}

/** 下一個選取索引；沒有選取時 ↓ 從第一個、↑ 從最後一個開始，到頭尾停住。 */
export function nextCursorIndex(count, index, delta) {
  if (!count) return -1;
  if (index == null || index < 0 || index >= count) return delta < 0 ? count - 1 : 0;
  const next = index + delta;
  if (next < 0) return 0;
  if (next >= count) return count - 1;
  return next;
}

export function wireConsoleKeys(opts) {
  const o = opts || {};
  const doc = o.doc || (typeof document !== 'undefined' ? document : null);
  const win = o.win || (doc && doc.defaultView) || (typeof window !== 'undefined' ? window : null);
  if (!doc || !win) return null;
  const root = (doc.querySelector && doc.querySelector('.console-root')) || doc.body;
  if (!root) return null;
  if (root.getAttribute && root.getAttribute('data-console-keys') === 'yes') return null;
  if (root.setAttribute) root.setAttribute('data-console-keys', 'yes');

  let cursorId = null;
  // 鍵盤游標只在真的按了 ↑／↓ 之後才顯示反白；剛載入、切分頁、重新打開或用觸控／滑鼠點過都不顯示，
  // 手機上只有一台裝置時才不會整張變青綠。
  let cursorActive = false;

  const isAuthenticated = () => (typeof o.isAuthenticated === 'function'
    ? !!o.isAuthenticated()
    : !!(doc.body && doc.body.classList && doc.body.classList.contains('is-authenticated')));
  const currentTab = () => (typeof o.currentTab === 'function' ? o.currentTab() : 'devices');

  function devices() {
    const container = doc.getElementById('clientContainer');
    if (!container) return [];
    return Array.from(container.querySelectorAll('.device[data-client-id]'));
  }

  function paint(scroll) {
    const list = devices();
    if (!list.length) {
      cursorId = null;
      return;
    }
    if (cursorActive && cursorId != null && !list.some((d) => d.getAttribute('data-client-id') === cursorId)) {
      cursorId = list[0].getAttribute('data-client-id');
    }
    for (const d of list) {
      const on = cursorActive && cursorId != null && d.getAttribute('data-client-id') === cursorId;
      d.classList.toggle(DEVICE_CURSOR_CLASS, on);
      const head = d.querySelector('.device-head');
      if (head) {
        if (on) head.setAttribute('data-key-cursor', 'yes');
        else head.removeAttribute('data-key-cursor');
      }
    }
    if (scroll && cursorId != null) {
      const sel = list.find((d) => d.getAttribute('data-client-id') === cursorId);
      if (sel && typeof sel.scrollIntoView === 'function') {
        try { sel.scrollIntoView({ block: 'nearest' }); } catch (_e) { sel.scrollIntoView(); }
      }
    }
  }

  function move(delta) {
    const list = devices();
    if (!list.length) return false;
    const idx = !cursorActive || cursorId == null ? -1 : list.findIndex((d) => d.getAttribute('data-client-id') === cursorId);
    let next;
    if (idx < 0) {
      // 還沒有游標：↓ 從第一台、↑ 從最後一台開始
      next = delta < 0 ? list.length - 1 : 0;
    } else {
      next = nextCursorIndex(list.length, idx, delta);
    }
    cursorId = list[next].getAttribute('data-client-id');
    cursorActive = true;
    paint(true);
    return true;
  }

  function toggle() {
    // 還沒用 ↑／↓ 選過裝置時，Enter／→ 不動作，也不會憑空亮起第一台
    if (!cursorActive) return false;
    if (cursorId == null) {
      const list = devices();
      if (!list.length) return false;
      cursorId = list[0].getAttribute('data-client-id');
    }
    paint(false);
    if (typeof o.toggleCollapse === 'function') o.toggleCollapse(cursorId);
    paint(false);
    return true;
  }

  function onKey(ev) {
    if (!ev) return;
    const target = ev.target;
    const active = doc.activeElement;
    const container = doc.getElementById('clientContainer');
    // 主控台不在畫面上（例如首頁彈窗已關閉）就不處理
    const modal = doc.getElementById('consoleModal');
    if (modal && modal.hidden) return;
    if (!container && !doc.querySelector('.console-root')) return;
    const availableTabs = CONSOLE_KEY_TABS.filter((t) => tabButtonAvailable(doc, t));
    const action = resolveConsoleKey(ev, {
      authenticated: isAuthenticated(),
      currentTab: currentTab(),
      typing: isTypingTarget(target) || isTypingTarget(active),
      nestedModal: hasNestedModalOpen(doc),
      onActivatable: ev.key === 'Enter' && (isActivatable(target, root) || !!(active && active !== doc.body && isActivatable(active, root))),
      onDeviceHead: !!(target && typeof target.closest === 'function' && target.closest('.device-head')),
      availableTabs
    });
    if (!action) return;
    if (action.type === 'tab') {
      if (typeof o.switchTab === 'function') o.switchTab(action.tab);
      // 切分頁後回到裝置分頁時不保留反白
      clearCursor();
    } else if (action.type === 'move') {
      move(action.delta);
    } else if (action.type === 'toggle') {
      toggle();
    }
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
  }

  function clearCursor() {
    if (!cursorActive && cursorId == null) return;
    cursorActive = false;
    cursorId = null;
    paint(false);
  }

  // 用觸控或滑鼠點任何地方（點裝置、切分頁、關視窗）就收起鍵盤游標，回到觸控／滑鼠操作
  function onPointerDown() {
    clearCursor();
  }

  win.addEventListener('keydown', onKey);
  const pointerTarget = typeof doc.addEventListener === 'function' ? doc : win;
  if (typeof pointerTarget.addEventListener === 'function') {
    pointerTarget.addEventListener('pointerdown', onPointerDown, true);
    // 不支援 pointer 事件的舊瀏覽器才退回 mousedown／touchstart
    if (!('PointerEvent' in win)) {
      pointerTarget.addEventListener('mousedown', onPointerDown, true);
      pointerTarget.addEventListener('touchstart', onPointerDown, true);
    }
  }
  const MO = win.MutationObserver;
  const container = doc.getElementById('clientContainer');
  if (container && typeof MO === 'function') {
    // 裝置清單重新繪製（WebSocket 更新）後補回游標樣式；用鍵盤選取中才會補
    const mo = new MO(() => { if (cursorActive) paint(false); });
    mo.observe(container, { childList: true });
  }
  // 首頁「裝置主控台」彈窗關閉後重新打開，不保留上一次的鍵盤反白
  const modal = doc.getElementById('consoleModal');
  if (modal && typeof MO === 'function') {
    const modalMo = new MO(() => { if (modal.hidden) clearCursor(); });
    modalMo.observe(modal, { attributes: true, attributeFilter: ['hidden'] });
  }
  return { onKey, move, toggle, paint, clearCursor, cursor: () => (cursorActive ? cursorId : null) };
}
