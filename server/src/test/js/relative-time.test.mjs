import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const M = await loadPublicModule('relative-time.js');
const NOW = Date.parse('2026-12-05T04:00:00Z');

test('相對時間：剛剛、N 分鐘前、N 小時前、N 天前', () => {
  assert.equal(M.formatRelativeTime(NOW - 5 * 1000, NOW), '剛剛');
  assert.equal(M.formatRelativeTime(NOW - 59 * 1000, NOW), '剛剛');
  assert.equal(M.formatRelativeTime(NOW - 60 * 1000, NOW), '1 分鐘前');
  assert.equal(M.formatRelativeTime(NOW - 59 * 60 * 1000, NOW), '59 分鐘前');
  assert.equal(M.formatRelativeTime(NOW - 2 * 3600 * 1000 - 5000, NOW), '2 小時前');
  assert.equal(M.formatRelativeTime(NOW - 23 * 3600 * 1000, NOW), '23 小時前');
  assert.equal(M.formatRelativeTime(NOW - 3 * 86400 * 1000, NOW), '3 天前');
});

test('相對時間：ISO 字串、未來時間視為剛剛、壞值回空字串', () => {
  assert.equal(M.formatRelativeTime('2026-12-05T01:30:00Z', NOW), '2 小時前');
  assert.equal(M.formatRelativeTime(NOW + 30000, NOW), '剛剛');
  assert.equal(M.formatRelativeTime('', NOW), '');
  assert.equal(M.formatRelativeTime('not a date', NOW), '');
  assert.equal(M.formatRelativeTime(null, NOW), '');
});

test('完整時間固定台北', () => {
  assert.equal(M.formatTaipeiDateTime('2026-12-04T18:17:53Z'), '2026/12/05 02:17');
  assert.equal(M.formatTaipeiShort('2026-12-02T12:44:00Z'), '12/02 20:44');
  assert.equal(M.formatTaipeiDateTime('x'), '');
});

test('refreshRelativeTimes 更新文字與 title', () => {
  const attrs = { datetime: '2026-12-05T01:00:00Z', 'data-rel-time': '', 'data-rel-prefix': '更新於 ', 'data-rel-title': '部署於 ' };
  const el = {
    textContent: '',
    getAttribute: (k) => (k in attrs ? attrs[k] : null),
    setAttribute: (k, v) => { attrs[k] = v; }
  };
  const root = { querySelectorAll: () => [el] };
  assert.equal(M.refreshRelativeTimes(root, NOW), 1);
  assert.equal(el.textContent, '更新於 3 小時前');
  assert.equal(attrs.title, '部署於 2026/12/05 09:00 台北');
  assert.equal(M.refreshRelativeTimes(null, NOW), 0);
});
