import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const M = await loadPublicModule('gallery-panel.js');
await loadPublicModule('dash-tab.js');

test('圖庫：大小格式與上下移動（#1368）', () => {
  assert.equal(M.formatBytes(512), '512 B');
  assert.equal(M.formatBytes(260252), '254 KB');
  assert.equal(M.formatBytes(3 * 1024 * 1024), '3.0 MB');
  assert.deepEqual(M.moveId(['a', 'b', 'c'], 'b', -1), ['b', 'a', 'c']);
  assert.deepEqual(M.moveId(['a', 'b', 'c'], 'b', 1), ['a', 'c', 'b']);
  assert.deepEqual(M.moveId(['a', 'b', 'c'], 'a', -1), ['a', 'b', 'c']);
  assert.deepEqual(M.moveId(['a', 'b', 'c'], 'x', 1), ['a', 'b', 'c']);
});

test('主控台可直接用 #gallery 開圖庫分頁', () => {
  assert.equal(globalThis.PunchclockDashTab.resolveInitialDashTab('', '#gallery'), 'gallery');
});

test('圖庫按「設為首頁照片」的提示指向「關於我」分頁（#1623）', () => {
  assert.match(M.PICK_OK_TEXT, /已設為首頁照片/);
  assert.match(M.PICK_OK_TEXT, /「關於我」分頁/);
  assert.equal(globalThis.PunchclockDashTab.resolveInitialDashTab('', '#about'), 'about');
});
