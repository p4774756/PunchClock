import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  officeWorkViewFromPublic,
  isOfficeOkiOwner
} = await loadPublicModule('private-team-office-work.js');

test('現場心跳已停、只剩 lastNote 的未完成單：三個畫面共用同一份進行中資料', () => {
  const body = {
    success: true,
    characters: {
      tiger: { status: '待命中', active: [], completedToday: [], queue: [] }
    },
    okiDirect: {
      active: false,
      staff: 'f',
      lastNote: '#1076 二樓泳褲剪裁',
      lastSince: '2026-11-30T08:03:15.027Z',
      issue: 1076,
      issueUrl: 'https://github.com/p4774756/PunchClock/issues/1076'
    }
  };
  const work = officeWorkViewFromPublic(body, Date.parse('2026-11-30T08:10:00Z'));
  assert.equal(work.okiActive, true);
  assert.equal(work.okiDirect.active, true);
  assert.equal(work.okiItems.length, 1);
  assert.equal(work.okiItems[0].issue, 1076);
  assert.equal(isOfficeOkiOwner(work.okiItems[0]), true);
  assert.equal(work.tiger.active.length, 1);
  assert.equal(work.tiger.active[0].owner, '特助 Oki');
  assert.equal(work.pipeline.oki.active, true);
  assert.equal(work.pipeline.oki.gate, 0);
  assert.ok(String(work.pipeline.oki.tag).includes('#1076'));
  assert.equal(work.pipeline.activeCount, 1);
  assert.equal(work.pipeline.pads.every((p) => !p.active), true);
});

test('可同時掛多筆特助的單，已完成的不會再出現', () => {
  const body = {
    success: true,
    characters: {
      tiger: {
        status: '待命中',
        active: [
          { owner: '特助 Oki', ownerStaff: 'f', issue: 1076, title: '泳褲剪裁', stage: '等 CI', pr: 1080 },
          { owner: '特助 Oki', ownerStaff: 'f', issue: 1078, title: '進行中狀態統一資料源', stage: '開發中' },
          { chain: '青龍', owner: '青龍', issue: 1001, title: '某單', stage: '審查中' }
        ],
        completedToday: [{ issue: 1071, title: '捲軸' }],
        queue: []
      }
    },
    okiDirect: {
      active: false,
      staff: 'f',
      lastNote: '#1071 捲軸',
      issue: 1071,
      items: [{ issue: 1071, title: '#1071 捲軸' }]
    }
  };
  const work = officeWorkViewFromPublic(body, Date.now());
  assert.equal(work.okiItems.map((i) => i.issue).join(','), '1076,1078');
  assert.equal(work.okiActive, true);
  assert.equal(work.pipeline.activeCount, 2);
  assert.equal(work.pipeline.oki.work.length, 2);
  assert.equal(work.pipeline.oki.gate, 2);
  const qing = work.pipeline.pads.find((p) => p.id === 'qinglong');
  assert.equal(qing.active, true);
  assert.equal(qing.gate, 1);
});
