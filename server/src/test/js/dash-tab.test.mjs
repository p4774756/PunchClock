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

test('預設開施工進度（#1290），不再還原上次記住的分頁', () => {
  assert.equal(globalThis.PunchclockDashTab.defaultTab, 'roadmap');
  assert.equal(resolveInitialDashTab(null, ''), 'roadmap');
  assert.equal(resolveInitialDashTab(undefined, undefined), 'roadmap');
  assert.equal(resolveInitialDashTab('', ''), 'roadmap');
  assert.equal(resolveInitialDashTab('   ', '#'), 'roadmap');
  assert.equal(resolveInitialDashTab('devices', ''), 'roadmap', '上次停在裝置，這次仍先看施工進度');
});

test('簡報牆或伺服器的舊 hash 改開預設分頁', () => {
  assert.equal(resolveInitialDashTab('photos', ''), 'roadmap');
  assert.equal(resolveInitialDashTab('', '#photos'), 'roadmap');
  assert.equal(resolveInitialDashTab('', '#panel-photos'), 'roadmap');
  assert.equal(resolveInitialDashTab('', '#system'), 'roadmap');
  assert.equal(resolveInitialDashTab('', '#panel-system'), 'roadmap');
  assert.equal(resolveInitialDashTab('devices', '#system'), 'roadmap');
  assert.equal(isRemovedDashTab('#photos'), true);
  assert.equal(isRemovedDashTab('#system'), true);
  assert.equal(isRemovedDashTab('system'), true);
});

test('hash 明確指定時仍可開裝置分頁（登入後導回 #devices）', () => {
  assert.equal(resolveInitialDashTab('', '#devices'), 'devices');
  assert.equal(resolveInitialDashTab('', '#panel-devices'), 'devices');
  assert.equal(resolveInitialDashTab('devices', '#'), 'roadmap');
});

test('open= 參數可指定分頁，hash 優先於參數', () => {
  assert.equal(resolveInitialDashTab('', '', '?open=devices'), 'devices');
  assert.equal(resolveInitialDashTab('', '', '?open=gallery'), 'gallery');
  assert.equal(resolveInitialDashTab('', '', '?open=roadmap'), 'roadmap');
  assert.equal(resolveInitialDashTab('', '#devices', '?open=gallery'), 'devices');
  assert.equal(resolveInitialDashTab('', '', '?open=photos'), 'roadmap');
});

test('hash 可還原施工進度分頁', () => {
  assert.equal(resolveInitialDashTab('', '#roadmap'), 'roadmap');
  assert.equal(resolveInitialDashTab('', '#panel-roadmap'), 'roadmap');
  assert.equal(resolveInitialDashTab('devices', '#roadmap'), 'roadmap');
});

test('未知分頁沒有可用值時預設開施工進度', () => {
  assert.equal(resolveInitialDashTab('nope', ''), 'roadmap');
  assert.equal(resolveInitialDashTab('', '#nope'), 'roadmap');
  assert.equal(resolveInitialDashTab('nope', '#ghost'), 'roadmap');
  assert.equal(isRemovedDashTab(''), false);
});

test('訪客僅能開施工進度，裝置與圖庫 hash 改回預設並標示需登入', () => {
  assert.equal(isAuthOnlyDashTab('devices'), true);
  assert.equal(isAuthOnlyDashTab('gallery'), true);
  assert.equal(isAuthOnlyDashTab('roadmap'), false);
  assert.deepEqual(resolveGuestInitialDashTab(''), { tab: 'roadmap', loginHintTab: '' });
  assert.deepEqual(resolveGuestInitialDashTab('#roadmap'), { tab: 'roadmap', loginHintTab: '' });
  assert.deepEqual(resolveGuestInitialDashTab('#devices'), { tab: 'roadmap', loginHintTab: 'devices' });
  assert.deepEqual(resolveGuestInitialDashTab('#gallery'), { tab: 'roadmap', loginHintTab: 'gallery' });
  assert.deepEqual(resolveGuestInitialDashTab('', '?open=devices'), { tab: 'roadmap', loginHintTab: 'devices' });
  assert.deepEqual(resolveGuestInitialDashTab('', '?open=roadmap'), { tab: 'roadmap', loginHintTab: '' });
});

test('分頁順序為施工進度、裝置、圖庫', () => {
  assert.deepEqual(globalThis.PunchclockDashTab.zones, ['roadmap', 'devices', 'gallery']);
});

test('登入 next 預設為 /console，僅 auth 分頁 hash 才帶回', () => {
  assert.equal(buildConsoleLoginNextPath(''), '/console');
  assert.equal(buildConsoleLoginNextPath('#roadmap'), '/console');
  assert.equal(buildConsoleLoginNextPath('#devices'), '/console#devices');
  assert.equal(buildConsoleLoginNextPath('#gallery'), '/console#gallery');
  assert.equal(buildConsoleLoginHref(''), '/login?next=%2Fconsole');
  assert.equal(buildConsoleLoginHref('#devices'), '/login?next=%2Fconsole%23devices');
});