import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  resolveConsoleKey,
  nextCursorIndex,
  isTypingTarget,
  hasNestedModalOpen,
  CONSOLE_KEY_TABS,
  wireConsoleKeys
} = await loadPublicModule('console-keys.js');

const base = { authenticated: true, currentTab: 'devices', availableTabs: CONSOLE_KEY_TABS.slice() };

test('#1964 ↑ / ↓ 在裝置分頁移動選取游標', () => {
  assert.deepEqual(resolveConsoleKey({ key: 'ArrowDown' }, base), { type: 'move', delta: 1 });
  assert.deepEqual(resolveConsoleKey({ key: 'ArrowUp' }, base), { type: 'move', delta: -1 });
  assert.equal(resolveConsoleKey({ key: 'ArrowDown' }, { ...base, currentTab: 'gallery' }), null);
});

test('#1964 游標索引：沒選時 ↓ 從第一台、↑ 從最後一台，頭尾停住', () => {
  assert.equal(nextCursorIndex(3, -1, 1), 0);
  assert.equal(nextCursorIndex(3, -1, -1), 2);
  assert.equal(nextCursorIndex(3, 0, -1), 0);
  assert.equal(nextCursorIndex(3, 2, 1), 2);
  assert.equal(nextCursorIndex(3, 1, 1), 2);
  assert.equal(nextCursorIndex(0, -1, 1), -1);
});

test('#1964 Enter / → 展開或收合選取的裝置', () => {
  assert.deepEqual(resolveConsoleKey({ key: 'Enter' }, base), { type: 'toggle' });
  assert.deepEqual(resolveConsoleKey({ key: 'ArrowRight' }, base), { type: 'toggle' });
  // 焦點在裝置標題列時 Enter 由原本的折疊處理，不再切一次
  assert.equal(resolveConsoleKey({ key: 'Enter' }, { ...base, onDeviceHead: true }), null);
  assert.deepEqual(resolveConsoleKey({ key: 'ArrowRight' }, { ...base, onDeviceHead: true }), { type: 'toggle' });
  // 焦點在按鈕上時 Enter 交給按鈕
  assert.equal(resolveConsoleKey({ key: 'Enter' }, { ...base, onActivatable: true }), null);
  assert.equal(resolveConsoleKey({ key: 'Enter' }, { ...base, currentTab: 'about' }), null);
});

test('#1964 1–5 切換五個頂部分頁', () => {
  assert.deepEqual(resolveConsoleKey({ key: '1' }, base), { type: 'tab', tab: 'devices' });
  assert.deepEqual(resolveConsoleKey({ key: '2' }, { ...base, currentTab: 'gallery' }), { type: 'tab', tab: 'about' });
  assert.deepEqual(resolveConsoleKey({ key: '3' }, base), { type: 'tab', tab: 'gallery' });
  assert.deepEqual(resolveConsoleKey({ key: '4' }, base), { type: 'tab', tab: 'private-gallery' });
  assert.deepEqual(resolveConsoleKey({ key: '5' }, base), { type: 'tab', tab: 'accounts' });
  // 一般帳號看不到的分頁不切換
  assert.equal(resolveConsoleKey({ key: '3' }, { ...base, availableTabs: ['devices'] }), null);
  assert.equal(resolveConsoleKey({ key: '6' }, base), null);
  assert.equal(resolveConsoleKey({ key: '4' }, { ...base, availableTabs: ['devices'] }), null);
});

test('#1964 輸入框打字、子視窗開著、未登入或有修飾鍵時不搶按鍵', () => {
  for (const key of ['ArrowDown', 'ArrowUp', 'Enter', 'ArrowRight', '1', '4']) {
    assert.equal(resolveConsoleKey({ key }, { ...base, typing: true }), null, key + ' typing');
    assert.equal(resolveConsoleKey({ key }, { ...base, nestedModal: true }), null, key + ' nested');
    assert.equal(resolveConsoleKey({ key }, { ...base, authenticated: false }), null, key + ' guest');
    assert.equal(resolveConsoleKey({ key, ctrlKey: true }, base), null, key + ' ctrl');
    assert.equal(resolveConsoleKey({ key, metaKey: true }, base), null, key + ' meta');
  }
  assert.equal(isTypingTarget({ tagName: 'INPUT' }), true);
  assert.equal(isTypingTarget({ tagName: 'TEXTAREA' }), true);
  assert.equal(isTypingTarget({ tagName: 'SELECT' }), true);
  assert.equal(isTypingTarget({ tagName: 'DIV', isContentEditable: true }), true);
  assert.equal(isTypingTarget({ tagName: 'DIV', getAttribute: () => 'true' }), true);
  assert.equal(isTypingTarget({ tagName: 'DIV', getAttribute: () => null }), false);
  assert.equal(isTypingTarget(null), false);
});

test('#1964 子視窗判斷：登入小視窗開著算，主控台自己的彈窗不算', () => {
  const shown = (extra) => Object.assign({ hidden: false, hasAttribute: () => false }, extra);
  const mk = (login, dialogs, bodyClasses = []) => ({
    body: { classList: { contains: (c) => bodyClasses.includes(c) } },
    getElementById: (id) => (id === 'consoleLoginModal' ? login : null),
    querySelectorAll: () => dialogs
  });
  assert.equal(hasNestedModalOpen(mk(null, [])), false);
  assert.equal(hasNestedModalOpen(mk(shown({}), [])), true);
  assert.equal(hasNestedModalOpen(mk({ hidden: true, hasAttribute: () => true }, [])), false);
  assert.equal(hasNestedModalOpen(mk(null, [], ['console-login-open'])), true);
  assert.equal(hasNestedModalOpen(mk(null, [shown({ id: 'consoleModal' })])), false);
  assert.equal(hasNestedModalOpen(mk(null, [shown({ id: '', hasAttribute: (n) => n === 'data-console-mount' })])), false);
  assert.equal(hasNestedModalOpen(mk(null, [shown({ id: 'otherDialog' })])), true);
});

// ── 鍵盤游標只在按 ↑／↓ 後顯示 ──

function fakeClassList() {
  const set = new Set();
  return {
    contains: (c) => set.has(c),
    toggle: (c, on) => { if (on) set.add(c); else set.delete(c); },
    add: (c) => set.add(c),
    remove: (c) => set.delete(c)
  };
}

function fakeDevice(id) {
  const attrs = { 'data-client-id': id };
  const head = {
    className: 'device-head',
    setAttribute: (k, v) => { attrs['head:' + k] = v; },
    removeAttribute: (k) => { delete attrs['head:' + k]; },
    getAttribute: (k) => (('head:' + k) in attrs ? attrs['head:' + k] : null)
  };
  return {
    id,
    classList: fakeClassList(),
    head,
    getAttribute: (k) => (k === 'data-client-id' ? id : null),
    querySelector: (sel) => (sel === '.device-head' ? head : null),
    scrollIntoView: () => {}
  };
}

function setupConsole(ids, opts = {}) {
  const listeners = {};
  const observers = [];
  let list = ids.map(fakeDevice);
  const container = {
    listeners: {},
    addEventListener(t, fn) { (this.listeners[t] ||= []).push(fn); },
    querySelectorAll: () => list.slice()
  };
  const rootAttrs = {};
  const root = {
    getAttribute: (k) => rootAttrs[k] ?? null,
    setAttribute: (k, v) => { rootAttrs[k] = v; },
    contains: () => true
  };
  const modal = opts.modal ? { hidden: false } : null;
  const body = { classList: { contains: (c) => c === 'is-authenticated' } };
  const doc = {
    body,
    activeElement: null,
    defaultView: null,
    getElementById: (id) => (id === 'clientContainer' ? container : id === 'consoleModal' ? modal : null),
    querySelector: (sel) => (sel === '.console-root' ? root : (String(sel).startsWith('.console-tab') ? { hidden: false } : null)),
    querySelectorAll: () => [],
    addEventListener(t, fn, cap) { (listeners[t] ||= []).push({ fn, cap }); }
  };
  const win = {
    PointerEvent: function () {},
    addEventListener(t, fn, cap) { (listeners['win:' + t] ||= []).push({ fn, cap }); },
    MutationObserver: function (cb) {
      this.cb = cb;
      this.observe = (target) => { observers.push({ cb, target }); };
      this.disconnect = () => {};
    }
  };
  doc.defaultView = win;
  doc.activeElement = body;
  const toggled = [];
  let tab = 'devices';
  const api = wireConsoleKeys({
    doc,
    win,
    isAuthenticated: () => true,
    currentTab: () => tab,
    switchTab: (t) => { tab = t; },
    toggleCollapse: (id) => { toggled.push(id); }
  });
  const fire = (type, ev) => { for (const l of listeners[type] || []) l.fn(ev); };
  const key = (k) => fire('win:keydown', { key: k, target: body, preventDefault() {} });
  const highlighted = () => list.filter((d) => d.classList.contains('is-key-cursor')).map((d) => d.id);
  const rerender = () => {
    // 模擬輪詢重新繪製：換成全新的節點
    list = list.map((d) => fakeDevice(d.id));
    for (const o of observers) if (o.target === container) o.cb([]);
  };
  const closeModal = () => {
    if (!modal) return;
    modal.hidden = true;
    for (const o of observers) if (o.target === modal) o.cb([]);
    modal.hidden = false;
  };
  return { api, key, fire, highlighted, rerender, closeModal, toggled, listeners, list: () => list };
}

test('鍵盤游標：剛載入時沒有任何裝置顯示 is-key-cursor', async () => {
  const c = setupConsole(['a', 'b', 'c']);
  assert.ok(c.api);
  assert.deepEqual(c.highlighted(), []);
  assert.equal(c.api.cursor(), null);
  // 清單輪詢重繪也不會憑空亮起
  c.rerender();
  assert.deepEqual(c.highlighted(), []);
});

test('鍵盤游標：按 ↓ 才亮起第一台，↑↓ 繼續移動，Enter／→ 展開收合選取的裝置', async () => {
  const c = setupConsole(['a', 'b', 'c']);
  // 還沒按 ↑／↓ 時 Enter／→ 不動作、也不亮起
  c.key('Enter');
  c.key('ArrowRight');
  assert.deepEqual(c.toggled, []);
  assert.deepEqual(c.highlighted(), []);

  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['a']);
  assert.equal(c.list()[0].head.getAttribute('data-key-cursor'), 'yes');
  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['b']);
  c.key('ArrowUp');
  assert.deepEqual(c.highlighted(), ['a']);
  c.key('Enter');
  c.key('ArrowRight');
  assert.deepEqual(c.toggled, ['a', 'a']);
  assert.deepEqual(c.highlighted(), ['a']);
});

test('鍵盤游標：還沒啟用時按 ↑ 從最後一台開始', async () => {
  const c = setupConsole(['a', 'b', 'c']);
  c.key('ArrowUp');
  assert.deepEqual(c.highlighted(), ['c']);
  const one = setupConsole(['only']);
  one.key('ArrowUp');
  assert.deepEqual(one.highlighted(), ['only']);
});

test('鍵盤游標：用鍵盤選取中，輪詢重繪後仍保留反白', async () => {
  const c = setupConsole(['a', 'b', 'c']);
  c.key('ArrowDown');
  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['b']);
  c.rerender();
  assert.deepEqual(c.highlighted(), ['b']);
  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['c']);
});

test('鍵盤游標：pointerdown（觸控／滑鼠）後收起反白，再按 ↓ 從第一台重新開始', async () => {
  const c = setupConsole(['a', 'b', 'c']);
  c.key('ArrowDown');
  c.key('ArrowDown');
  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['c']);
  assert.ok((c.listeners.pointerdown || []).some((l) => l.cap === true), 'pointerdown 以 capture 監聽');
  c.fire('pointerdown', { target: null });
  assert.deepEqual(c.highlighted(), []);
  assert.equal(c.list()[2].head.getAttribute('data-key-cursor'), null);
  c.rerender();
  assert.deepEqual(c.highlighted(), []);
  // 點過之後 Enter 不再動作
  c.key('Enter');
  assert.deepEqual(c.toggled, []);
  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['a']);
});

test('鍵盤游標：切分頁或關閉彈窗後不保留反白', async () => {
  const c = setupConsole(['a', 'b'], { modal: true });
  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['a']);
  c.key('2');
  assert.deepEqual(c.highlighted(), []);
  c.key('1');
  assert.deepEqual(c.highlighted(), []);

  c.key('ArrowDown');
  assert.deepEqual(c.highlighted(), ['a']);
  c.closeModal();
  assert.deepEqual(c.highlighted(), []);
});
