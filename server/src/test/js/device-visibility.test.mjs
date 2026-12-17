import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const mod = await loadPublicModule('device-visibility.js');
const clients = [
  { clientId: 'office', owner: 'admin' },
  { clientId: 'legacy' },
  { clientId: 'amy-pc', owner: 'amy' },
  { clientId: 'bob-pc', owner: 'bob' }
];

test('#1926 admin 預設只看自己的裝置（沒標 owner 的舊資料也算 admin）', () => {
  const ids = mod.visibleDevices(clients, { isAdmin: true, showAll: false }).map((c) => c.clientId);
  assert.deepEqual(ids, ['office', 'legacy']);
});

test('#1926 admin 打開「顯示全部裝置」看到全部，並標其他帳號', () => {
  const all = mod.visibleDevices(clients, { isAdmin: true, showAll: true });
  assert.equal(all.length, 4);
  assert.equal(mod.ownerBadgeText(clients[2], { isAdmin: true }), 'amy');
  assert.equal(mod.ownerBadgeText(clients[0], { isAdmin: true }), '');
  assert.equal(mod.ownerBadgeText(clients[1], { isAdmin: true }), '');
  assert.equal(mod.otherAccountDeviceCount(clients), 2);
});

test('#1926 一般帳號照伺服器給的清單顯示、不標帳號', () => {
  const mine = [{ clientId: 'amy-pc', owner: 'amy' }];
  assert.deepEqual(mod.visibleDevices(mine, { isAdmin: false, showAll: false }), mine);
  assert.equal(mod.ownerBadgeText(mine[0], { isAdmin: false }), '');
  assert.deepEqual(mod.visibleDevices(null, {}), []);
});
