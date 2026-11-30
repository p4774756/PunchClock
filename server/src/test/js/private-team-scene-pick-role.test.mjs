import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const { isFloor2PropRole, isFloor2PickRole, isSharedStairRole, preferFloor2PickRole, preferOfficePickRole, pickRoleForFloor } = await loadPublicModule('private-team-scene-pick-role.js');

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

describe('pickRoleForFloor：點擊只作用在目前樓層', () => {
  test('二樓點地板不能命中一樓海報或電視', () => {
    assert.equal(pickRoleForFloor(2, null, ['leftPoster']), null);
    assert.equal(pickRoleForFloor(2, null, ['leftPoster', 'monitor', 'secretary']), null);
    assert.equal(pickRoleForFloor(2, null, ['windowVista', 'journal']), null);
  });

  test('二樓仍可點書架、時鐘、樓梯、傳送門與穴位，即使射線後面有一樓物件', () => {
    assert.equal(pickRoleForFloor(2, null, ['leftPoster', '2f:ziwu-clock']), '2f:ziwu-clock');
    assert.equal(pickRoleForFloor(2, null, ['2f:bamboo-shelf', 'journal']), '2f:bamboo-shelf');
    assert.equal(pickRoleForFloor(2, '2f:acu:ST36', ['leftPoster']), '2f:acu:ST36');
    assert.equal(pickRoleForFloor(2, '2f:girl', ['2f:stairs', 'vinyl']), '2f:stairs');
    assert.equal(pickRoleForFloor(2, '2f:girl', ['2f:pipeline-portal', 'leftPoster']), '2f:pipeline-portal');
    assert.equal(isFloor2PropRole('2f:pipeline-portal'), true);
  });

  test('一樓只點辦公室物件，忽略二樓角色', () => {
    assert.equal(pickRoleForFloor(1, '2f:girl', ['journal']), 'journal');
    assert.equal(pickRoleForFloor(1, '2f:bamboo-shelf', ['leftPoster']), 'leftPoster');
    assert.equal(pickRoleForFloor(1, null, ['2f:ziwu-clock', 'vinyl']), 'vinyl');
    assert.equal(pickRoleForFloor(1, '2f:pipeline-portal', ['pipeline-portal']), 'pipeline-portal');
    assert.equal(pickRoleForFloor(1, null, ['2f:pipeline-portal']), null);
  });

  test('一樓可點旋轉梯上樓，不讓後方的留言板或二樓角色搶走', () => {
    assert.equal(isSharedStairRole('2f:stairs'), true);
    assert.equal(isSharedStairRole('2f:bamboo-shelf'), false);
    assert.equal(pickRoleForFloor(1, null, ['2f:stairs']), '2f:stairs');
    assert.equal(pickRoleForFloor(1, '2f:girl', ['2f:stairs']), '2f:stairs');
    assert.equal(pickRoleForFloor(1, null, ['2f:stairs', 'journal']), '2f:stairs');
    assert.equal(pickRoleForFloor(1, null, ['journal', '2f:stairs']), '2f:stairs');
    assert.equal(pickRoleForFloor(2, '2f:girl', ['2f:stairs', '2f:bamboo-shelf']), '2f:stairs');
    assert.equal(pickRoleForFloor(3, null, ['2f:stairs']), null);
  });

  test('超時空不點一樓或二樓物件', () => {
    assert.equal(pickRoleForFloor(3, '2f:girl', ['leftPoster']), null);
    assert.equal(pickRoleForFloor(3, null, ['journal', '2f:stairs']), null);
    assert.equal(pickRoleForFloor(3, null, ['pipeline-portal', '2f:pipeline-portal']), null);
  });

  test('二樓角色辨識', () => {
    assert.equal(isFloor2PickRole('2f:ziwu-clock'), true);
    assert.equal(isFloor2PickRole('leftPoster'), false);
  });
});
