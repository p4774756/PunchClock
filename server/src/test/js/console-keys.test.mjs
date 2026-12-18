import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  resolveConsoleKey,
  nextCursorIndex,
  isTypingTarget,
  hasNestedModalOpen,
  CONSOLE_KEY_TABS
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

test('#1964 1–4 切換四個頂部分頁', () => {
  assert.deepEqual(resolveConsoleKey({ key: '1' }, base), { type: 'tab', tab: 'devices' });
  assert.deepEqual(resolveConsoleKey({ key: '2' }, { ...base, currentTab: 'gallery' }), { type: 'tab', tab: 'about' });
  assert.deepEqual(resolveConsoleKey({ key: '3' }, base), { type: 'tab', tab: 'gallery' });
  assert.deepEqual(resolveConsoleKey({ key: '4' }, base), { type: 'tab', tab: 'accounts' });
  // 一般帳號看不到的分頁不切換
  assert.equal(resolveConsoleKey({ key: '3' }, { ...base, availableTabs: ['devices'] }), null);
  assert.equal(resolveConsoleKey({ key: '5' }, base), null);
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
