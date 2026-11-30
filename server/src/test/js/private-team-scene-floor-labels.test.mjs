import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  floorBoundLabelVisible,
  effectiveOfficeFloor,
  okiStaffLabelFlags
} = await loadPublicModule('private-team-scene-floor-labels.js');

describe('floorBoundLabelVisible', () => {
  test('一樓標籤只在一樓顯示，二樓或超時空都隱藏', () => {
    assert.equal(floorBoundLabelVisible(1, 1), true);
    assert.equal(floorBoundLabelVisible(1, 2), false);
    assert.equal(floorBoundLabelVisible(1, 3), false);
  });

  test('二樓標籤只在二樓顯示，不漏到一樓或超時空', () => {
    assert.equal(floorBoundLabelVisible(2, 2), true);
    assert.equal(floorBoundLabelVisible(2, 1), false);
    assert.equal(floorBoundLabelVisible(2, 3), false);
  });
});

describe('effectiveOfficeFloor', () => {
  test('超時空開著時視為 3，否則用 currentFloor', () => {
    assert.equal(effectiveOfficeFloor(null), 1);
    assert.equal(effectiveOfficeFloor({ currentFloor: 1 }), 1);
    assert.equal(effectiveOfficeFloor({ currentFloor: 2 }), 2);
    assert.equal(effectiveOfficeFloor({ currentFloor: 1, pipelineOpen: true }), 3);
    assert.equal(effectiveOfficeFloor({ currentFloor: 2, pipelineOpen: true }), 3);
  });
});

describe('okiStaffLabelFlags', () => {
  test('一樓上工顯示泡泡，休息顯示休息中；二樓兩者都關', () => {
    assert.deepEqual(okiStaffLabelFlags({ active: true, summoned: false, floor: 1 }), { restLabel: false, bubble: true });
    assert.deepEqual(okiStaffLabelFlags({ active: false, summoned: false, floor: 1 }), { restLabel: true, bubble: false });
    assert.deepEqual(okiStaffLabelFlags({ active: false, summoned: true, floor: 1 }), { restLabel: false, bubble: true });
    assert.deepEqual(okiStaffLabelFlags({ active: true, summoned: false, floor: 2 }), { restLabel: false, bubble: false });
    assert.deepEqual(okiStaffLabelFlags({ active: false, summoned: false, floor: 2 }), { restLabel: false, bubble: false });
    assert.deepEqual(okiStaffLabelFlags({ active: true, summoned: false, floor: 3 }), { restLabel: false, bubble: false });
  });
});
