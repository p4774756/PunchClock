import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  PIPELINE_CHAINS,
  PIPELINE_GATES,
  chainFromStatus,
  gateIndexForStage,
  pipelinePadStatusText,
  pipelineSummaryText,
  isPipelineOkiOwner,
  pipelineTagText,
  pipelineViewFromOffice
} = await loadPublicModule('private-team-pipeline-status.js');

test('四聖獸浮台順序與關卡', () => {
  assert.deepEqual(PIPELINE_CHAINS.map((c) => c.name), ['青龍', '白虎', '朱雀', '玄武']);
  assert.deepEqual([...PIPELINE_GATES], ['開發', '審核', 'CI', '合併']);
});

test('stage 對應關卡', () => {
  assert.equal(gateIndexForStage('開發中'), 0);
  assert.equal(gateIndexForStage('審查中'), 1);
  assert.equal(gateIndexForStage('等 CI'), 2);
  assert.equal(gateIndexForStage('有衝突'), 2);
  assert.equal(gateIndexForStage('等合併'), 3);
  assert.equal(gateIndexForStage('奇怪'), 0);
  assert.equal(gateIndexForStage(null), 0);
});

test('HUD 文字：#N 標題，不重複 #N、會截斷、擋私密字串', () => {
  assert.equal(pipelineTagText(12, '修正按鈕'), '#12 修正按鈕');
  assert.equal(pipelineTagText(12, '#12 修正按鈕'), '#12 修正按鈕');
  assert.equal(pipelineTagText(0, '只有標題'), '只有標題');
  const long = pipelineTagText(1050, '一二三四五六七八九十一二三四五六七八九十');
  assert.ok(Array.from(long).length <= 22);
  assert.ok(long.endsWith('…'));
  assert.equal(pipelineTagText(0, 'ai/issue-12 在 /Users/x'), '');
  assert.equal(pipelineTagText(7, '/Users/tina/x'), '#7');
});

test('沒有資料：全員待命', () => {
  const v = pipelineViewFromOffice(null, null);
  assert.equal(v.activeCount, 0);
  assert.ok(v.pads.every((p) => !p.active && p.gate === -1));
  assert.equal(v.oki.active, false);
  assert.equal(pipelineSummaryText(v), '全員待命中');
  assert.equal(pipelinePadStatusText(v.pads[0]), '待命');
});

test('依 chain 分到各浮台，Oki 讀 okiDirect', () => {
  const tiger = {
    status: '二聖獸結界展開中',
    active: [
      { chain: '青龍', issue: 1, title: 'A', stage: '審查中' },
      { owner: '玄武', issue: 2, title: 'B', stage: '等合併' },
      { issue: 9, title: 'Oki 的單', stage: '等 CI' }
    ]
  };
  const v = pipelineViewFromOffice(tiger, { active: true, note: '#9 Oki 的單', issue: 9 });
  const by = Object.fromEntries(v.pads.map((p) => [p.id, p]));
  assert.equal(by.qinglong.active, true);
  assert.equal(by.qinglong.gate, 1);
  assert.equal(by.qinglong.tag, '#1 A');
  assert.equal(pipelinePadStatusText(by.qinglong), '審核中');
  assert.equal(by.xuanwu.gate, 3);
  assert.equal(pipelinePadStatusText(by.xuanwu), '等合併');
  assert.equal(by.baihu.active, false);
  assert.equal(v.oki.active, true);
  assert.equal(v.oki.tag, '#9 Oki 的單');
  assert.equal(v.oki.gate, 2);
  assert.equal(v.activeCount, 3);
  assert.equal(pipelineSummaryText(v), '3 條管線運轉中');
});

test('沒標負責人但秘書狀態點名某隻', () => {
  assert.equal(chainFromStatus('朱雀結界展開中').id, 'zhuque');
  const v = pipelineViewFromOffice({ status: '朱雀結界展開中', active: [{ issue: 5, title: 'X', stage: '開發中' }] }, null);
  const zq = v.pads.find((p) => p.id === 'zhuque');
  assert.equal(zq.active, true);
  assert.equal(zq.tag, '#5 X');
  assert.equal(v.loose.length, 0);
});

test('CI 失敗與衝突的狀態列', () => {
  const v = pipelineViewFromOffice({ active: [
    { chain: '白虎', issue: 3, title: 'C', stage: '等 CI', verdict: 'FAIL' },
    { chain: '朱雀', issue: 4, title: 'D', stage: '有衝突' }
  ] }, null);
  assert.equal(pipelinePadStatusText(v.pads[1]), 'CI 失敗');
  assert.equal(pipelinePadStatusText(v.pads[2]), '有衝突');
});

test('進行中標「特助 Oki」時，即使沒有心跳也要點亮特助與對應關卡', () => {
  assert.equal(isPipelineOkiOwner({ owner: '特助 Oki' }), true);
  assert.equal(isPipelineOkiOwner({ owner: 'Oki 親自做' }), true);
  assert.equal(isPipelineOkiOwner({ owner: '青龍' }), false);
  const v = pipelineViewFromOffice({
    active: [{
      owner: '特助 Oki',
      ownerStaff: 'f',
      issue: 1058,
      title: '一樓點擊與特助狀態',
      stage: '等 CI',
      pr: 1059
    }]
  }, { active: false });
  assert.equal(v.oki.active, true);
  assert.equal(v.oki.gate, 2);
  assert.equal(v.oki.tag, '#1058 一樓點擊與特助狀態');
  assert.equal(pipelinePadStatusText(v.oki), 'CI中');
  assert.equal(pipelineSummaryText(v), '1 條管線運轉中');
  assert.ok(v.pads.every((p) => !p.active));
  assert.equal(v.loose.length, 0);
});

test('相容舊標籤「Oki 親自做」，可與四聖獸同時運轉', () => {
  const v = pipelineViewFromOffice({
    active: [
      { owner: 'Oki 親自做', ownerStaff: 'f', issue: 1058, title: '一樓點擊與特助狀態', stage: '等 CI' },
      { chain: '青龍', owner: '青龍', issue: 1040, title: '某單', stage: '審查中' }
    ]
  }, null);
  assert.equal(v.oki.active, true);
  assert.equal(v.oki.gate, 2);
  const qing = v.pads.find((p) => p.id === 'qinglong');
  assert.equal(qing.active, true);
  assert.equal(qing.gate, 1);
  assert.equal(qing.tag, '#1040 某單');
  assert.equal(pipelineSummaryText(v), '2 條管線運轉中');
});

test('心跳與進行中負責人同時存在時不重複掛單', () => {
  const v = pipelineViewFromOffice({
    active: [{ owner: '特助 Oki', issue: 9, title: 'Oki 的單', stage: '等 CI' }]
  }, { active: true, note: '#9 Oki 的單', issue: 9 });
  assert.equal(v.oki.work.length, 1);
  assert.equal(v.oki.gate, 2);
  assert.equal(v.oki.tag, '#9 Oki 的單');
  assert.equal(v.activeCount, 1);
});
