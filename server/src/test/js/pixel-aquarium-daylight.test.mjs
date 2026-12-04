import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const dl = await loadPublicModule('pixel-aquarium-daylight.js');

test('四個時段：清晨、白天、黃昏、夜晚', () => {
  assert.equal(dl.daylightAt(6).phase, 'dawn');
  assert.equal(dl.daylightAt(6).label, '清晨');
  assert.equal(dl.daylightAt(12).phase, 'day');
  assert.equal(dl.daylightAt(12).alpha, 0, '白天自然透亮，不加濾色');
  assert.equal(dl.daylightAt(17.5).phase, 'dusk');
  assert.equal(dl.daylightAt(23).phase, 'night');
  assert.equal(dl.daylightAt(2).phase, 'night');
});

test('色溫：清晨偏藍、黃昏偏暖、夜晚深藍', () => {
  const dawn = dl.daylightAt(6).rgb;
  assert.ok(dawn[2] > dawn[0], '清晨藍大於紅');
  const dusk = dl.daylightAt(17.5).rgb;
  assert.ok(dusk[0] > dusk[2], '黃昏紅大於藍');
  const night = dl.daylightAt(22);
  assert.ok(night.alpha >= 0.25, '夜晚有深藍罩');
  assert.ok(night.rgb[2] > night.rgb[0], '夜晚偏藍');
  assert.ok(dl.daylightAt(17.5).tint > dl.daylightAt(6).tint, '黃昏暖光比清晨濃');
  assert.ok(dl.daylightAt(17.5).shaft > 1, '黃昏斜光稍強');
  assert.ok(dl.daylightAt(22).shaft < 0.5, '夜晚光束變淡');
});

test('平滑漸層：相鄰 5 分鐘的濃度差很小，且全天都不超過上限', () => {
  let prev = dl.daylightAt(0);
  for (let m = 5; m <= 24 * 60; m += 5) {
    const cur = dl.daylightAt(m / 60);
    assert.ok(Math.abs(cur.alpha - prev.alpha) <= 0.02, 'alpha 跳太大 @' + m);
    assert.ok(Math.abs(cur.tint - prev.tint) <= 0.03, 'tint 跳太大 @' + m);
    for (let k = 0; k < 3; k++) assert.ok(Math.abs(cur.rgb[k] - prev.rgb[k]) <= 16, 'rgb 跳太大 @' + m);
    assert.ok(cur.alpha <= dl.DAYLIGHT_MAX_ALPHA, '可讀性上限');
    prev = cur;
  }
});

test('跨午夜與異常值', () => {
  assert.deepEqual(dl.daylightAt(24), dl.daylightAt(0));
  assert.deepEqual(dl.daylightAt(-1), dl.daylightAt(23));
  assert.equal(dl.daylightAt('x').phase, 'day');
});

test('本地小時與每 30 秒才重算一次', () => {
  assert.equal(dl.localHour(new Date(2026, 11, 5, 18, 30, 0)), 18.5);
  const state = {};
  const first = dl.refreshDaylight(state, 1000, () => new Date(2026, 11, 5, 12, 0, 0));
  assert.equal(first.phase, 'day');
  const same = dl.refreshDaylight(state, 20000, () => new Date(2026, 11, 5, 22, 0, 0));
  assert.equal(same.phase, 'day', '30 秒內沿用');
  const later = dl.refreshDaylight(state, 40000, () => new Date(2026, 11, 5, 22, 0, 0));
  assert.equal(later.phase, 'night');
});
