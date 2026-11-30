import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const { isFloor2PropRole, preferFloor2PickRole, preferOfficePickRole } = await loadPublicModule('private-team-scene-pick-role.js');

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

describe('preferOfficePickRole', () => {
  test('留言板優先於窗景玻璃與秘書泡泡', () => {
    assert.equal(preferOfficePickRole(['windowVista', 'journal']), 'journal');
    assert.equal(preferOfficePickRole(['secretary', 'journal']), 'journal');
    assert.equal(preferOfficePickRole(['journal']), 'journal');
  });

  test('掌機仍最優先', () => {
    assert.equal(preferOfficePickRole(['windowVista', 'journal', 'handheld']), 'handheld');
  });

  test('唱片機仍優先於秘書泡泡', () => {
    assert.equal(preferOfficePickRole(['secretary', 'vinyl']), 'vinyl');
  });

  test('沒有留言板時維持由近到遠', () => {
    assert.equal(preferOfficePickRole(['windowVista', 'monitor']), 'windowVista');
    assert.equal(preferOfficePickRole([null, 'okiStaff']), 'okiStaff');
    assert.equal(preferOfficePickRole([]), null);
  });
});
