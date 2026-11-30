import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const { isFloor2PropRole, preferFloor2PickRole } = await loadPublicModule('private-team-scene-pick-role.js');

describe('preferFloor2PickRole', () => {
  test('穴位仍最優先', () => {
    assert.equal(preferFloor2PickRole('2f:acu:3', '2f:ziwu-clock'), '2f:acu:3');
  });

  test('時鐘與書架優先於模特翻面', () => {
    assert.equal(preferFloor2PickRole('2f:girl', '2f:ziwu-clock'), '2f:ziwu-clock');
    assert.equal(preferFloor2PickRole('2f:girl', '2f:bamboo-shelf'), '2f:bamboo-shelf');
    assert.equal(preferFloor2PickRole('2f:girl', '2f:stairs'), '2f:stairs');
  });

  test('沒點到道具時維持原命中', () => {
    assert.equal(preferFloor2PickRole('2f:girl', 'secretary'), '2f:girl');
    assert.equal(preferFloor2PickRole(null, 'vinyl'), 'vinyl');
    assert.equal(preferFloor2PickRole(null, null), null);
  });

  test('道具角色辨識', () => {
    assert.equal(isFloor2PropRole('2f:ziwu-clock'), true);
    assert.equal(isFloor2PropRole('2f:girl'), false);
  });
});
