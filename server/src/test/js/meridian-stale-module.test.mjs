import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

function mem() {
  const m = new Map();
  return {
    getItem: (k) => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => m.set(k, String(v)),
  };
}

test('舊模組載入失敗：第一次重新整理，短時間內再次失敗改顯示按鈕', async () => {
  const m = await loadPublicModule('meridian-stale-module.js');
  const s = mem();
  assert.equal(m.decideStaleModuleRecovery(s, 1000), 'reload');
  assert.equal(m.decideStaleModuleRecovery(s, 5000), 'prompt');
  assert.equal(m.decideStaleModuleRecovery(s, 1000 + m.STALE_RELOAD_WINDOW_MS + 1), 'reload');
  assert.equal(m.isStaleModuleError(new Error('Failed to fetch dynamically imported module: /js/meridian-3d.js')), true);
  assert.equal(m.isStaleModuleError(new Error('network down')), false);
});
