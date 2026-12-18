import assert from 'node:assert/strict';
import test from 'node:test';
import { readFile } from 'node:fs/promises';
import { loadPublicModule } from './load-public-module.mjs';

const M = await loadPublicModule('device-remove.js');

test('#1970 管理員：在線裝置也顯示「移除裝置」', () => {
  const html = M.buildDeviceRemoveHtml({ clientId: 'AA123', isConnected: true, isAdmin: true });
  assert.match(html, /移除裝置/);
  assert.match(html, /data-device-remove="ask"/);
  assert.match(html, /data-client-id="AA123"/);
});

test('#1970 管理員：離線裝置一樣顯示「移除裝置」', () => {
  const html = M.buildDeviceRemoveHtml({ clientId: 'yes123', isConnected: false, isAdmin: true });
  assert.match(html, /data-device-remove="ask"/);
});

test('#1970 管理員：確認中顯示行內「確定移除？」＋確定移除＋取消', () => {
  const html = M.buildDeviceRemoveHtml({ clientId: 'AA123', isConnected: true, isAdmin: true, confirming: true });
  assert.match(html, /確定移除？/);
  assert.match(html, /data-device-remove="confirm"/);
  assert.match(html, /data-device-remove="cancel"/);
  assert.doesNotMatch(html, /data-device-remove="ask"/);
});

test('#1970 一般帳號：維持只在離線時顯示「移除」', () => {
  assert.equal(M.buildDeviceRemoveHtml({ clientId: 'x', isConnected: true, isAdmin: false }), '');
  const off = M.buildDeviceRemoveHtml({ clientId: 'x', isConnected: false, isAdmin: false });
  assert.match(off, /data-device-remove="offline"/);
  assert.match(off, />移除</);
});

test('#1970 裝置 ID 會被跳脫', () => {
  const html = M.buildDeviceRemoveHtml({ clientId: '"><img src=x>', isConnected: true, isAdmin: true });
  assert.doesNotMatch(html, /<img/);
  assert.match(html, /&quot;&gt;&lt;img/);
});

test('#1970 dashboard 接上行內確認、不觸發展開收合、移除後立刻刷新', async () => {
  const dash = await readFile(new URL('../../main/resources/public/js/dashboard.js', import.meta.url), 'utf8');
  assert.match(dash, /import \{ buildDeviceRemoveHtml \} from '\.\/device-remove\.js'/);
  assert.match(dash, /bindDeviceRemoveButtons\(\);/);
  assert.match(dash, /closest\('\.device-head-right button'\)\) return;/);
  assert.match(dash, /method: 'DELETE'/);
  assert.match(dash, /await fetchStatus\(\);/);
  const css = await readFile(new URL('../../main/resources/public/css/bbs-console.css', import.meta.url), 'utf8');
  assert.match(css, /is-key-cursor \.device-head \.device-head-right \.btn/);
});

test('裝置列「移除裝置」按鈕縮小並靠右（手機上原本又大又靠左）', async () => {
  const css = await readFile(new URL('../../main/resources/public/css/bbs-console.css', import.meta.url), 'utf8');
  assert.match(css, /\.console-root \.device-head-right \.btn \{[^}]*border-width: 1px;[^}]*\}/);
  assert.match(css, /\.console-root \.device-head-right > \.btn,[\s\S]*?margin-left: auto;/);
  assert.match(css, /@media \(max-width: 700px\) \{\s*\.console-root \.device-head-right \{\s*grid-template-columns: auto minmax\(0, 1fr\);/);
});
