import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  TWELVE_MERIDIAN_IDS,
  MERIDIAN_ARM_YIN,
  MERIDIAN_ARM_YANG,
  MERIDIAN_LEG_YANG,
  MERIDIAN_LEG_YIN,
  FLOW_DIRECTION,
  isTwelveMeridian,
  meridianFlowCodes,
  meridianFlowMeta,
  pointHeight,
  accumulateFlowPath,
  sampleFlowPath,
  flowAcupointAt,
  flowDistanceAtTime,
  flowLoopDurationSec,
  flowCaptionHtml,
  flowInfoText
} = await loadPublicModule('private-team-2f-flow.js');

const EXPECTED_ENDS = {
  LU: { first: 'LU1', last: 'LU11', firstName: '中府', lastName: '少商' },
  LI: { first: 'LI1', last: 'LI20', firstName: '商陽', lastName: '迎香' },
  ST: { first: 'ST1', last: 'ST45', firstName: '承泣', lastName: '厲兌' },
  SP: { first: 'SP1', last: 'SP18' },
  HT: { first: 'HT3', last: 'HT9' },
  SI: { first: 'SI1', last: 'SI19' },
  BL: { first: 'BL1', last: 'BL67', firstName: '睛明', lastName: '至陰' },
  KI: { first: 'KI1', last: 'KI23' },
  PC: { first: 'PC1', last: 'PC9' },
  TE: { first: 'TE1', last: 'TE23' },
  GB: { first: 'GB1', last: 'GB44' },
  LR: { first: 'LR1', last: 'LR14' }
};

describe('十二經流注順序與方向', () => {
  test('涵蓋十二正經，不含任督', () => {
    assert.equal(TWELVE_MERIDIAN_IDS.length, 12);
    assert.equal(isTwelveMeridian('LU'), true);
    assert.equal(isTwelveMeridian('GV'), false);
    assert.equal(isTwelveMeridian('CV'), false);
    assert.deepEqual(meridianFlowCodes('GV'), []);
    assert.deepEqual(meridianFlowCodes('CV'), []);
  });

  test('每條經都有固定循行方向，與手三陰／陽、足三陰／陽一致', () => {
    for (const id of MERIDIAN_ARM_YIN) assert.equal(FLOW_DIRECTION[id], '胸走手');
    for (const id of MERIDIAN_ARM_YANG) assert.equal(FLOW_DIRECTION[id], '手走頭');
    for (const id of MERIDIAN_LEG_YANG) assert.equal(FLOW_DIRECTION[id], '頭走足');
    for (const id of MERIDIAN_LEG_YIN) assert.equal(FLOW_DIRECTION[id], '足走腹胸');
  });

  test('流注主幹從現有起穴走到止穴，順序不倒', () => {
    for (const id of TWELVE_MERIDIAN_IDS) {
      const meta = meridianFlowMeta(id);
      const want = EXPECTED_ENDS[id];
      assert.ok(meta, id);
      assert.equal(meta.codes[0], want.first, id + ' 起穴');
      assert.equal(meta.codes[meta.codes.length - 1], want.last, id + ' 止穴');
      assert.equal(meta.first && meta.first.code, want.first);
      assert.equal(meta.last && meta.last.code, want.last);
      if (want.firstName) assert.equal(meta.first.name, want.firstName);
      if (want.lastName) assert.equal(meta.last.name, want.lastName);
      assert.equal(meta.direction, FLOW_DIRECTION[id]);
      // 代碼數字沿循行遞增（現有資料如此）
      const nums = meta.codes.map((c) => Number((/(\d+)/.exec(c) || [0, 0])[1]));
      for (let i = 1; i < nums.length; i++) {
        assert.ok(nums[i] >= nums[i - 1], id + ' 順序 ' + meta.codes[i - 1] + ' → ' + meta.codes[i]);
      }
    }
  });

  test('肺經從中府經雲門走到少商；大腸經從商陽走到迎香', () => {
    const lu = meridianFlowCodes('LU');
    assert.deepEqual(lu, ['LU1', 'LU2', 'LU5', 'LU6', 'LU7', 'LU9', 'LU10', 'LU11']);
    assert.equal(lu[0], 'LU1');
    assert.equal(lu[lu.length - 1], 'LU11');
    const li = meridianFlowCodes('LI');
    assert.equal(li[0], 'LI1');
    assert.equal(li[li.length - 1], 'LI20');
  });

  test('胃經主幹從頭走到足：承泣接到厲兌，不走回下關岔路當終點', () => {
    const st = meridianFlowCodes('ST');
    assert.equal(st[0], 'ST1');
    assert.equal(st[st.length - 1], 'ST45');
    assert.ok(st.indexOf('ST4') < st.indexOf('ST9'));
    assert.ok(st.indexOf('ST9') < st.indexOf('ST36'));
    assert.ok(!st.includes('ST7') || st.indexOf('ST7') < st.indexOf('ST9'));
  });

  test('膀胱經主幹用第一側線，終點是至陰，不含第二側線當終點', () => {
    const bl = meridianFlowCodes('BL');
    assert.equal(bl[0], 'BL1');
    assert.equal(bl[bl.length - 1], 'BL67');
    assert.ok(!bl.includes('BL43') && !bl.includes('BL54'));
  });

  test('高度符合陰升陽降：手三陰胸高於手，手三陽頭高於手，足三陽頭高於足，足三陰胸腹高於足', () => {
    for (const id of MERIDIAN_ARM_YIN) {
      const m = meridianFlowMeta(id);
      assert.ok(pointHeight(m.first) > pointHeight(m.last), id + ' 應胸／肘高於手指');
    }
    for (const id of MERIDIAN_ARM_YANG) {
      const m = meridianFlowMeta(id);
      assert.ok(pointHeight(m.last) > pointHeight(m.first), id + ' 應頭面高於手指');
    }
    for (const id of MERIDIAN_LEG_YANG) {
      const m = meridianFlowMeta(id);
      assert.ok(pointHeight(m.first) > pointHeight(m.last), id + ' 應頭高於足');
    }
    for (const id of MERIDIAN_LEG_YIN) {
      const m = meridianFlowMeta(id);
      assert.ok(pointHeight(m.last) > pointHeight(m.first), id + ' 應腹胸高於足');
    }
  });
});

describe('流注取樣與說明', () => {
  test('弧長取樣在端點與中段之間，經過的穴隨距離前進', () => {
    const path = accumulateFlowPath([
      { x: 0, y: 0, z: 0, code: 'A' },
      { x: 1, y: 0, z: 0 },
      { x: 2, y: 0, z: 0, code: 'B' }
    ]);
    assert.equal(path.total, 2);
    const start = sampleFlowPath(path, 0);
    const mid = sampleFlowPath(path, 1);
    const end = sampleFlowPath(path, 2);
    assert.equal(start.x, 0);
    assert.equal(mid.x, 1);
    assert.equal(end.x, 2);
    assert.equal(flowAcupointAt(path, 0), 'A');
    assert.equal(flowAcupointAt(path, 0.5), 'A');
    assert.equal(flowAcupointAt(path, 2), 'B');
  });

  test('一圈時間含終點稍停，然後回到起點', () => {
    assert.equal(flowDistanceAtTime(10, 0, 10, 1), 0);
    assert.equal(flowDistanceAtTime(10, 5, 10, 1), 5);
    assert.equal(flowDistanceAtTime(10, 10, 10, 1), 10);
    assert.equal(flowDistanceAtTime(10, 10.5, 10, 1), 10);
    assert.equal(flowDistanceAtTime(10, 11, 10, 1), 0);
  });

  test('時長有上下限', () => {
    assert.equal(flowLoopDurationSec(0.1), 6);
    assert.equal(flowLoopDurationSec(100), 14);
    assert.ok(flowLoopDurationSec(2) > 6);
    assert.ok(flowLoopDurationSec(2) < 14);
  });

  test('說明是繁中加注音，不含拼音', () => {
    const meta = meridianFlowMeta('LU');
    const html = flowCaptionHtml(meta, meta.first);
    const info = flowInfoText(meta, meta.first);
    assert.match(html, /肺經/);
    assert.match(html, /ㄈㄟˋ ㄐㄧㄥ/);
    assert.match(html, /中府/);
    assert.match(html, /ㄓㄨㄥ ㄈㄨˇ/);
    assert.match(info, /手太陰肺經/);
    assert.match(info, /胸走手/);
    assert.match(info, /中府/);
    assert.doesNotMatch(html + info + meta.nameZy + meta.shortZy, /[A-Za-z]{2,} jing|fei |dachang|weig jing|pinyin/i);
    for (const id of TWELVE_MERIDIAN_IDS) {
      const m = meridianFlowMeta(id);
      assert.ok(/[\u3105-\u3129]/.test(m.shortZy), id + ' 要有注音');
      assert.ok(m.name.indexOf('經') >= 0 || m.name.indexOf('脈') >= 0);
    }
  });
});
