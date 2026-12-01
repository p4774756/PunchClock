import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  officeWorkViewFromPublic,
  isOfficeOkiOwner
} = await loadPublicModule('private-team-office-work.js');

test('現場心跳已停、帳本仍有未完成單：特助面板與超時空仍顯示，秘書進行中不列出', () => {
  const body = {
    success: true,
    characters: {
      tiger: { status: '待命中', active: [], completedToday: [], queue: [] }
    },
    okiDirect: {
      active: true,
      staff: 'f',
      note: '#1076 二樓泳褲剪裁',
      since: '2026-11-30T08:03:15.027Z',
      issue: 1076,
      issueUrl: 'https://github.com/p4774756/PunchClock/issues/1076',
      items: [{ issue: 1076, title: '#1076 二樓泳褲剪裁', owner: '特助 Oki', ownerStaff: 'f' }]
    }
  };
  const work = officeWorkViewFromPublic(body, Date.parse('2026-11-30T08:10:00Z'));
  assert.equal(work.okiActive, true);
  assert.equal(work.okiDirect.active, true);
  assert.equal(work.okiItems.length, 1);
  assert.equal(work.okiItems[0].issue, 1076);
  assert.equal(isOfficeOkiOwner(work.okiItems[0]), true);
  assert.equal(work.tiger.active.length, 0);
  assert.equal(work.pipeline.oki.active, true);
  assert.equal(work.pipeline.oki.gate, 0);
  assert.ok(String(work.pipeline.oki.tag).includes('#1076'));
  assert.equal(work.pipeline.activeCount, 1);
  assert.equal(work.pipeline.pads.every((p) => !p.active), true);
});

test('進行中心跳只有 note／issue、沒有 items：仍顯示為特助進行中', () => {
  const body = {
    success: true,
    characters: {
      tiger: { status: '待命中', active: [], completedToday: [], queue: [] }
    },
    okiDirect: {
      active: true,
      staff: 'f',
      note: '#1134 修特助跨日殘留上工中',
      since: '2026-12-01T00:30:00.000Z',
      issue: 1134,
      issueUrl: 'https://github.com/p4774756/PunchClock/issues/1134'
    }
  };
  const work = officeWorkViewFromPublic(body, Date.parse('2026-12-01T00:40:00Z'));
  assert.equal(work.okiActive, true);
  assert.equal(work.okiDirect.active, true);
  assert.equal(work.okiItems.length, 1);
  assert.equal(work.okiItems[0].issue, 1134);
  assert.equal(work.okiItems[0].title, '#1134 修特助跨日殘留上工中');
});

test('跨日後 completedToday 清空，已結束的 lastNote 不可復活成上工中', () => {
  const body = {
    success: true,
    characters: {
      tiger: { status: '待命中', active: [], completedToday: [], queue: [] }
    },
    okiDirect: {
      active: false,
      staff: 'f',
      lastNote: '#1132 部署後計時',
      lastSince: '2026-11-30T15:21:14.563Z',
      issue: 1132,
      pr: 1133
    }
  };
  const work = officeWorkViewFromPublic(body, Date.parse('2026-11-30T16:10:00Z'));
  assert.equal(work.okiActive, false);
  assert.equal(work.okiItems.length, 0);
  assert.equal(work.okiDirect.active, false);
  assert.equal(work.okiDirect.lastNote, '#1132 部署後計時');
  assert.equal(work.okiDirect.issue, 1132);
  assert.equal(work.pipeline.oki.active, false);
  assert.equal(work.pipeline.activeCount, 0);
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
  assert.equal(work.tiger.active.map((i) => i.issue).join(','), '1001');
  assert.equal(work.tiger.active[0].owner, '青龍');
  assert.equal(work.tiger.completedToday.length, 1);
  assert.equal(work.tiger.completedToday[0].issue, 1071);
  assert.equal(work.pipeline.activeCount, 2);
  assert.equal(work.pipeline.oki.work.length, 2);
  assert.equal(work.pipeline.oki.gate, 2);
  const qing = work.pipeline.pads.find((p) => p.id === 'qinglong');
  assert.equal(qing.active, true);
  assert.equal(qing.gate, 1);
});

test('秘書面板不列出特助直接做的單，Oki 面板與超時空浮台仍保留', () => {
  const body = {
    success: true,
    characters: {
      tiger: {
        status: '青龍結界展開中',
        active: [
          { owner: '特助 Oki', ownerStaff: 'f', issue: 1122, title: '中府雲門', stage: '開發中' },
          { owner: 'Oki 親自做', ownerStaff: 'f', issue: 1123, title: '二樓加速', stage: '等 CI', pr: 1124 },
          { chain: '白虎', owner: '白虎', issue: 1100, title: '四象的單', stage: '審查中' }
        ],
        completedToday: [
          { issue: 1118, title: '老鼠位置' },
          { issue: 1121, title: '超時空標籤' }
        ],
        queue: [
          { owner: '特助 Oki', issue: 1129, title: '特助排隊' },
          { issue: 1131, title: '四象排隊' }
        ]
      }
    },
    okiDirect: {
      active: true,
      staff: 'f',
      note: '#1122 中府雲門',
      issue: 1122,
      items: [
        { issue: 1122, title: '中府雲門', stage: '開發中' },
        { issue: 1123, title: '二樓加速', stage: '等 CI', pr: 1124 }
      ],
      queue: [{ issue: 1129, title: '特助排隊' }]
    }
  };
  const work = officeWorkViewFromPublic(body, Date.now());
  assert.equal(work.tiger.active.map((i) => i.issue).join(','), '1100');
  assert.equal(work.tiger.active[0].owner, '白虎');
  assert.equal(work.tiger.active.some((i) => i.owner && String(i.owner).includes('Oki')), false);
  assert.equal(work.tiger.queue.map((i) => i.issue).join(','), '1131');
  assert.equal(work.tiger.completedToday.map((i) => i.issue).join(','), '1118,1121');
  assert.equal(work.okiItems.map((i) => i.issue).join(','), '1122,1123');
  assert.equal(work.okiDirect.active, true);
  assert.equal(work.okiDirect.items.length, 2);
  assert.equal(work.pipeline.oki.active, true);
  assert.equal(work.pipeline.oki.work.length, 2);
  assert.equal(work.pipeline.oki.queue.some((i) => i.issue === 1129), true);
  const baihu = work.pipeline.pads.find((p) => p.id === 'baihu');
  assert.equal(baihu.active, true);
});

test('秘書進行中只剩 Oki 的單時，狀態不要再顯示工作中', () => {
  const body = {
    success: true,
    characters: {
      tiger: {
        status: '工作中',
        active: [
          { owner: '特助 Oki', ownerStaff: 'f', issue: 1150, title: 'README 移除施工進度', stage: '審核中', pr: 1151 }
        ],
        completedToday: [],
        queue: [{ owner: '特助 Oki', issue: 1154, title: '整理工作狀態' }]
      }
    },
    okiDirect: {
      active: true,
      staff: 'f',
      note: '#1150 README 移除施工進度',
      issue: 1150,
      items: [{ issue: 1150, title: 'README 移除施工進度', owner: '特助 Oki' }],
      queue: [{ issue: 1154, title: '整理工作狀態' }]
    }
  };
  const work = officeWorkViewFromPublic(body, Date.now());
  assert.equal(work.tiger.active.length, 0);
  assert.equal(work.tiger.queue.length, 0);
  assert.equal(work.tiger.status, '待命中');
  assert.equal(work.okiActive, true);
  assert.equal(work.okiItems[0].issue, 1150);
});

test('秘書還有四象的單時，即使同時有 Oki 的單也保持原本工作狀態', () => {
  const body = {
    success: true,
    characters: {
      tiger: {
        status: '白虎結界展開中',
        active: [
          { owner: '特助 Oki', issue: 1150, title: 'Oki 的單' },
          { chain: '白虎', owner: '白虎', issue: 1100, title: '四象的單' }
        ],
        completedToday: [],
        queue: []
      }
    },
    okiDirect: { active: true, issue: 1150, items: [{ issue: 1150, owner: '特助 Oki' }] }
  };
  const work = officeWorkViewFromPublic(body, Date.now());
  assert.equal(work.tiger.active.map((i) => i.issue).join(','), '1100');
  assert.equal(work.tiger.status, '白虎結界展開中');
});
