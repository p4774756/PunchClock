import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

await loadPublicModule('dash-tab.js');
const {
  resolveInitialDashTab,
  resolveGuestInitialDashTab,
  isAuthOnlyDashTab,
  isRemovedDashTab,
  buildConsoleLoginNextPath,
  buildConsoleLoginHref
} = globalThis.PunchclockDashTab;

test('預設開裝置（#1491），不再還原上次記住的分頁', () => {
  assert.equal(globalThis.PunchclockDashTab.defaultTab, 'devices');
  assert.equal(resolveInitialDashTab(null, ''), 'devices');
  assert.equal(resolveInitialDashTab(undefined, undefined), 'devices');
  assert.equal(resolveInitialDashTab('', ''), 'devices');
  assert.equal(resolveInitialDashTab('   ', '#'), 'devices');
  assert.equal(resolveInitialDashTab('gallery', ''), 'devices', '上次停在圖庫，這次仍先看裝置');
});

test('簡報牆、伺服器或施工進度的舊 hash 改開預設分頁', () => {
  assert.equal(resolveInitialDashTab('photos', ''), 'devices');
  assert.equal(resolveInitialDashTab('', '#photos'), 'devices');
  assert.equal(resolveInitialDashTab('', '#panel-photos'), 'devices');
  assert.equal(resolveInitialDashTab('', '#system'), 'devices');
  assert.equal(resolveInitialDashTab('', '#panel-system'), 'devices');
  assert.equal(resolveInitialDashTab('', '#roadmap'), 'devices');
  assert.equal(resolveInitialDashTab('', '#panel-roadmap'), 'devices');
  assert.equal(resolveInitialDashTab('gallery', '#system'), 'devices');
  assert.equal(isRemovedDashTab('#photos'), true);
  assert.equal(isRemovedDashTab('#system'), true);
  assert.equal(isRemovedDashTab('system'), true);
  assert.equal(isRemovedDashTab('#roadmap'), true);
});

test('hash 明確指定時可開圖庫分頁（登入後導回 #gallery）', () => {
  assert.equal(resolveInitialDashTab('', '#devices'), 'devices');
  assert.equal(resolveInitialDashTab('', '#panel-devices'), 'devices');
  assert.equal(resolveInitialDashTab('', '#gallery'), 'gallery');
  assert.equal(resolveInitialDashTab('', '#about'), 'about');
  assert.equal(resolveInitialDashTab('about', ''), 'devices', '上次停在關於我，這次仍先看裝置');
  assert.equal(resolveInitialDashTab('gallery', '#'), 'devices');
});

test('open= 參數可指定分頁，hash 優先於參數', () => {
  assert.equal(resolveInitialDashTab('', '', '?open=devices'), 'devices');
  assert.equal(resolveInitialDashTab('', '', '?open=gallery'), 'gallery');
  assert.equal(resolveInitialDashTab('', '', '?open=roadmap'), 'devices');
  assert.equal(resolveInitialDashTab('', '#devices', '?open=gallery'), 'devices');
  assert.equal(resolveInitialDashTab('', '', '?open=photos'), 'devices');
});

test('未知分頁沒有可用值時預設開裝置', () => {
  assert.equal(resolveInitialDashTab('nope', ''), 'devices');
  assert.equal(resolveInitialDashTab('', '#nope'), 'devices');
  assert.equal(resolveInitialDashTab('nope', '#ghost'), 'devices');
  assert.equal(isRemovedDashTab(''), false);
});

test('訪客兩個分頁都不能開：不開任何分頁，只標示登入提示要寫的分頁名稱', () => {
  assert.equal(isAuthOnlyDashTab('devices'), true);
  assert.equal(isAuthOnlyDashTab('gallery'), true);
  assert.equal(isAuthOnlyDashTab('about'), true);
  assert.equal(isAuthOnlyDashTab('roadmap'), false);
  assert.deepEqual(resolveGuestInitialDashTab(''), { tab: '', loginHintTab: 'devices' });
  assert.deepEqual(resolveGuestInitialDashTab('#roadmap'), { tab: '', loginHintTab: 'devices' });
  assert.deepEqual(resolveGuestInitialDashTab('#devices'), { tab: '', loginHintTab: 'devices' });
  assert.deepEqual(resolveGuestInitialDashTab('#gallery'), { tab: '', loginHintTab: 'gallery' });
  assert.deepEqual(resolveGuestInitialDashTab('#about'), { tab: '', loginHintTab: 'about' });
  assert.deepEqual(resolveGuestInitialDashTab('', '?open=gallery'), { tab: '', loginHintTab: 'gallery' });
  assert.deepEqual(resolveGuestInitialDashTab('', '?open=roadmap'), { tab: '', loginHintTab: 'devices' });
});

test('分頁順序為裝置、關於我、圖庫（#1623）', () => {
  assert.deepEqual(globalThis.PunchclockDashTab.zones, ['devices', 'about', 'gallery', 'private-gallery', 'accounts']);
});

test('登入 next 預設為 /console，僅 auth 分頁 hash 才帶回', () => {
  assert.equal(buildConsoleLoginNextPath(''), '/console');
  assert.equal(buildConsoleLoginNextPath('#roadmap'), '/console');
  assert.equal(buildConsoleLoginNextPath('#devices'), '/console#devices');
  assert.equal(buildConsoleLoginNextPath('#gallery'), '/console#gallery');
  assert.equal(buildConsoleLoginNextPath('#about'), '/console#about');
  assert.equal(buildConsoleLoginHref(''), '/login?next=%2Fconsole');
  assert.equal(buildConsoleLoginHref('#devices'), '/login?next=%2Fconsole%23devices');
});

test('#1926 帳號分頁可用 hash 開啟且需要登入', () => {
  assert.equal(resolveInitialDashTab(null, '#accounts'), 'accounts');
  assert.equal(isAuthOnlyDashTab('accounts'), true);
  assert.equal(buildConsoleLoginNextPath('#accounts'), '/console#accounts');
});
