import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  PIPELINE_CHAINS,
  PIPELINE_GATES,
  chainFromStatus,
  gateIndexForStage,
  mergePipelineWorkStage,
  pipelinePadStatusText,
  pipelineSummaryText,
  isPipelineOkiOwner,
  pipelineTagText,
  pipelineQueuePreview,
  pipelineWorkLabelText,
  pipelineWorkPreview,
  pipelineWorkStageText,
  pipelinePadGates,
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
  assert.equal(pipelineTagText(1116, '#1114 老鼠移到牆角'), '#1116 老鼠移到牆角');
  assert.equal(pipelineTagText(1116, 'fix(office): 修正 Oki 排隊指令 JSON'), '#1116 修正 Oki 排隊指令 JSON');
  assert.equal(pipelineTagText(1116, '#1114 fix(office): 老鼠移到牆角'), '#1116 老鼠移到牆角');
  assert.equal(pipelineTagText(0, '#1114 老鼠移到牆角'), '#1114 老鼠移到牆角');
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

test('Oki 控制台列出多張進行中與排隊；不混進四象浮台', () => {
  const v = pipelineViewFromOffice({ active: [] }, {
    active: true,
    issue: 1109,
    note: '#1109 Oki狀態多單列表',
    items: [
      { issue: 1106, title: '#1106 二樓首次載入加速', stage: '等 CI' },
      { issue: 1109, title: '#1109 Oki狀態多單列表', stage: '開發中' }
    ],
    queue: [{ issue: 1110, title: '#1110 排隊單' }]
  });
  assert.equal(v.oki.active, true);
  assert.equal(v.oki.work.length, 2);
  assert.equal(v.oki.queue.length, 1);
  assert.equal(v.oki.queue[0].issue, 1110);
  assert.ok(v.pads.every((p) => p.queue.length === 0 && p.work.length === 0));
});

test('四象浮台列出排隊中的單，超過 3 張顯示 +N', () => {
  const preview = pipelineQueuePreview([
    { issue: 1, title: 'A' },
    { issue: 2, title: 'B' },
    { issue: 3, title: 'C' },
    { issue: 4, title: 'D' }
  ], 3);
  assert.equal(preview.shown.length, 3);
  assert.equal(preview.extra, 1);
  const v = pipelineViewFromOffice({
    active: [{ chain: '青龍', issue: 10, title: '進行中', stage: '開發中' }],
    queue: [
      { chain: '青龍', issue: 11, title: '下一張' },
      { chain: '白虎', issue: 21, title: '白虎排隊' },
      { issue: 12, title: '跟在 10 後面', waitingFor: 10 }
    ]
  }, null);
  const qing = v.pads.find((p) => p.id === 'qinglong');
  const bai = v.pads.find((p) => p.id === 'baihu');
  assert.equal(qing.queue.map((q) => q.issue).join(','), '11,12');
  assert.equal(bai.queue[0].issue, 21);
  assert.equal(v.oki.queue.length, 0);
});

test('過期心跳不會把特助關卡留在開發，標籤也不會出現兩個 #N', () => {
  const v = pipelineViewFromOffice({
    status: '待命中',
    active: [{
      phrase: 'fix(office): 修正 Oki 排隊指令 JSON，狀態標題拿掉 fix()/feat() 前綴',
      title: 'fix(office): 修正 Oki 排隊指令 JSON，狀態標題拿掉 fix()/feat() 前綴',
      issue: 1116,
      stage: '等 CI',
      owner: '特助 Oki',
      ownerStaff: 'g',
      pr: 1117
    }]
  }, {
    active: true,
    note: '#1114 老鼠移到牆角',
    issue: 1114,
    pr: 1115,
    stage: '開發中',
    items: [{
      issue: 1116,
      owner: '特助 Oki',
      title: '#1116 排隊JSON與標題前綴',
      note: '#1116 排隊JSON與標題前綴',
      stage: '等 CI',
      pr: 1117
    }]
  });
  assert.equal(v.oki.active, true);
  assert.equal(v.oki.work.length, 1);
  assert.equal(v.oki.work[0].issue, 1116);
  assert.equal(v.oki.gate, 2);
  assert.equal(pipelinePadStatusText(v.oki), 'CI中');
  assert.deepEqual(pipelinePadGates(v.oki), [2]);
  assert.equal(v.oki.tag.startsWith('#1116 '), true);
  assert.equal(v.oki.tag.includes('#1114'), false);
  assert.equal(v.oki.tag.includes('fix(office):'), false);
});

test('心跳對得上其中一張時主標用它，但其他單的關卡也要點亮', () => {
  const v = pipelineViewFromOffice({ active: [] }, {
    active: true,
    issue: 1109,
    note: '#1109 Oki狀態多單列表',
    items: [
      { issue: 1106, title: '#1106 二樓首次載入加速', stage: '等 CI' },
      { issue: 1109, title: '#1109 Oki狀態多單列表', stage: '開發中' }
    ]
  });
  assert.equal(v.oki.work[0].issue, 1109);
  assert.equal(v.oki.gate, 0);
  assert.equal(v.oki.tag, '#1109 Oki狀態多單列表');
  assert.equal(pipelinePadStatusText(v.oki), '2 張進行中');
  assert.deepEqual(pipelinePadGates(v.oki).slice().sort(), [0, 2]);
});

test('多張混合階段時摘要為「N 張進行中」，單張顯示該單實際階段', () => {
  const mixed = pipelineViewFromOffice({ active: [] }, {
    active: true,
    issue: 1175,
    note: '#1175 小寶貝滾輪捲動加速',
    stage: '開發中',
    items: [
      { issue: 1175, title: '#1175 小寶貝滾輪捲動加速', stage: '開發中' },
      { issue: 1173, title: '#1173 二樓經絡區域面板調窄', stage: '審查中' },
      { issue: 1166, title: '#1166 桌寵吃太飽拒吃專屬動畫', stage: '等 CI' }
    ]
  });
  assert.equal(mixed.oki.work.length, 3);
  assert.equal(pipelinePadStatusText(mixed.oki), '3 張進行中');
  assert.deepEqual(mixed.oki.work.map((w) => pipelineWorkStageText(w)), ['開發中', '審核中', 'CI中']);
  assert.deepEqual(pipelinePadGates(mixed.oki).slice().sort(), [0, 1, 2]);
  assert.equal(pipelineWorkLabelText(mixed.oki.work[0], 40), '#1175 小寶貝滾輪捲動加速 · 開發中');
  assert.equal(pipelineWorkLabelText(mixed.oki.work[1], 40), '#1173 二樓經絡區域面板調窄 · 審核中');
  assert.equal(pipelineWorkLabelText(mixed.oki.work[2], 40), '#1166 桌寵吃太飽拒吃專屬動畫 · CI中');
  assert.equal(pipelineWorkLabelText(mixed.oki.work[2]).endsWith(' · CI中'), true);
  const preview = pipelineWorkPreview(mixed.oki.work, 2);
  assert.equal(preview.shown.length, 2);
  assert.equal(preview.extra, 1);
  assert.equal(preview.shown[1].stage, '審查中');

  const single = pipelineViewFromOffice({ active: [] }, {
    active: true,
    issue: 1166,
    items: [{ issue: 1166, title: '#1166 桌寵吃太飽拒吃專屬動畫', stage: '等 CI' }]
  });
  assert.equal(pipelinePadStatusText(single.oki), 'CI中');
  assert.equal(pipelineWorkLabelText(single.oki.work[0], 22).includes('CI中'), true);
});

test('列文案過長時裁標題、保留階段可見', () => {
  const text = pipelineWorkLabelText({
    issue: 1175,
    title: '小寶貝滾輪捲動加速而且標題非常非常的長',
    tag: '#1175 小寶貝滾輪捲動加速而且標題非常非常的長',
    stage: '等 CI',
    gate: 2,
    failed: false,
    conflict: false,
    waiting: false
  }, 18);
  assert.equal(text.endsWith(' · CI中'), true);
  assert.ok(Array.from(text).length <= 18);
  assert.ok(text.includes('…'));
});

test('okiDirect.items 的較後關卡會蓋過已有列的預設開發中', () => {
  const dest = {
    issue: 1116,
    title: '排隊 JSON',
    tag: '#1116 排隊 JSON',
    stage: '開發中',
    gate: 0,
    failed: false,
    conflict: false,
    waiting: false
  };
  mergePipelineWorkStage(dest, {
    issue: 1116,
    title: '排隊 JSON',
    tag: '#1116 排隊 JSON',
    stage: '等 CI',
    gate: 2,
    failed: false,
    conflict: false,
    waiting: false
  });
  assert.equal(dest.gate, 2);
  assert.equal(dest.stage, '等 CI');
  assert.equal(pipelineWorkStageText(dest), 'CI中');

  const v = pipelineViewFromOffice({
    active: [{ owner: '特助 Oki', issue: 1116, title: '排隊 JSON', stage: '開發中' }]
  }, {
    active: true,
    issue: 1116,
    stage: '開發中',
    items: [{ issue: 1116, title: '排隊 JSON', stage: '等 CI' }]
  });
  assert.equal(v.oki.work.length, 1);
  assert.equal(v.oki.work[0].gate, 2);
  assert.equal(pipelinePadStatusText(v.oki), 'CI中');
  assert.deepEqual(pipelinePadGates(v.oki), [2]);
});
