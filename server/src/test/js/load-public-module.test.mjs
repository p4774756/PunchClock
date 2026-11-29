import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

test('loadPublicModule 載入場景模組且第二次走快取', async () => {
  const t0 = Date.now();
  const first = await loadPublicModule('private-team-scene.js');
  const firstMs = Date.now() - t0;
  assert.equal(typeof first.clampPrivateTeamYaw, 'function');
  assert.equal(typeof first.privateTeamWindowPeriodFromTaipeiDate, 'function');
  const t1 = Date.now();
  const second = await loadPublicModule('private-team-scene.js');
  const secondMs = Date.now() - t1;
  assert.equal(first, second);
  assert.ok(firstMs < 20000, '首次載入過慢：' + firstMs + 'ms');
  assert.ok(secondMs < 50, '快取載入過慢：' + secondMs + 'ms');
});
