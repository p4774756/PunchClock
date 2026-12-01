import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

test('loadPublicModule 載入含相對 import 的模組且第二次走快取', async () => {
  const t0 = Date.now();
  const first = await loadPublicModule('pixel-aquarium.js');
  const firstMs = Date.now() - t0;
  assert.equal(typeof first.mountPixelAquarium, 'function');
  assert.equal(typeof first.legacyRedirectTarget, 'function');
  const t1 = Date.now();
  const second = await loadPublicModule('pixel-aquarium.js');
  const secondMs = Date.now() - t1;
  assert.equal(first, second);
  assert.ok(firstMs < 20000, '首次載入過慢：' + firstMs + 'ms');
  assert.ok(secondMs < 50, '快取載入過慢：' + secondMs + 'ms');
});

test('loadPublicModule 擋掉不合理的模組名稱', async () => {
  await assert.rejects(() => loadPublicModule('../secret.js'));
});
