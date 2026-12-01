import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  OKI_STATUS_TITLE,
  OKI_SUMMON_BTN,
  OKI_DISMISS_BTN,
  OKI_IDLE_LINE,
  OKI_SUMMON_MS,
  parseOkiIssueRef,
  stripConventionalCommitPrefix,
  formatOkiElapsed,
  rememberOkiWork,
  okiPillView,
  okiStatusView,
  okiStatusItems,
  okiStatusQueue,
  fillOkiStatusCard
} = await loadPublicModule('private-team-oki-status.js');

test('從備註解析 #單號', () => {
  assert.equal(parseOkiIssueRef('#984 泡泡'), 984);
  assert.equal(parseOkiIssueRef('修 #935 再看'), 935);
  assert.equal(parseOkiIssueRef('沒有單號'), 0);
});

test('經過時間與小卡文案：上工／休息', () => {
  assert.equal(OKI_SUMMON_MS, 120000);
  assert.equal(formatOkiElapsed('2026-11-29T15:00:00+08:00', Date.parse('2026-11-29T15:12:00+08:00')), '已進行 12 分鐘');
  const on = okiPillView({ active: true, note: '#984 泡泡' }, null);
  assert.equal(on.title, 'Oki 上工中');
  assert.equal(on.sub, '#984 泡泡');
  assert.match(on.ariaLabel, /上工中/);
  const cache = rememberOkiWork(null, { active: true, note: '#984 泡泡', since: '2026-11-29T15:00:00+08:00', issue: 984 });
  const off = okiPillView({ active: false }, cache);
  assert.equal(off.title, 'Oki 休息中');
  assert.equal(off.sub, '#984 泡泡');
});

test('面板：上工列出正在進行；休息可叫出來或讓她休息', () => {
  const now = Date.parse('2026-11-29T15:20:00+08:00');
  const working = okiStatusView({
    active: true,
    note: '#984 泡泡',
    since: '2026-11-29T15:00:00+08:00',
    issue: 984,
    issueUrl: 'https://github.com/p4774756/PunchClock/issues/984',
    stage: '開發中'
  }, null, now, false);
  assert.equal(working.statusLabel, '上工中');
  assert.equal(working.issue, 984);
  assert.match(working.elapsed, /20 分鐘/);

  const ev = {};
  const body = {
    html: '',
    set innerHTML(v) { this.html = v; },
    get innerHTML() { return this.html; },
    querySelectorAll(sel) {
      if (sel === '[data-pt-oki-stage]' && this.html.includes('data-pt-oki-stage')) {
        const n = (this.html.match(/data-pt-oki-stage/g) || []).length;
        return Array.from({ length: n }, (_, i) => ({
          getAttribute() { return String(i); },
          appendChild() {}
        }));
      }
      return [];
    },
    querySelector(sel) {
      if (sel === '[data-pt-oki-stage]' && this.html.includes('data-pt-oki-stage')) {
        return { getAttribute() { return '0'; }, appendChild() {} };
      }
      if (sel === '[data-pt-oki-summon]' && this.html.includes('data-pt-oki-summon')) {
        return { addEventListener(type, fn) { ev.summon = fn; } };
      }
      if (sel === '[data-pt-oki-dismiss]' && this.html.includes('data-pt-oki-dismiss')) {
        return { addEventListener(type, fn) { ev.dismiss = fn; } };
      }
      return null;
    }
  };

  let pipeline = 0;
  fillOkiStatusCard(body, working, { fillPipeline() { pipeline += 1; } });
  assert.match(body.html, /正在進行/);
  assert.match(body.html, /#984/);
  assert.match(body.html, /issues\/984/);
  assert.match(body.html, /pt-oki-status-pill is-issue/);
  assert.match(body.html, /pt-oki-status-item-title/);
  assert.match(body.html, /pt-oki-status-live/);
  assert.match(body.html, /pt-oki-status-time/);
  assert.match(body.html, /已進行 20 分鐘/);
  assert.doesNotMatch(body.html, /pt-oki-status-elapsed/);
  assert.doesNotMatch(body.html, /pt-oki-status-count/);
  assert.equal(pipeline, 1);
  assert.doesNotMatch(body.html, new RegExp(OKI_SUMMON_BTN));

  const idle = okiStatusView({ active: false, lastNote: '#984 泡泡' }, null, now, false);
  assert.equal(idle.statusLabel, '休息中');
  assert.equal(idle.note, '#984 泡泡');
  fillOkiStatusCard(body, idle, {
    onSummon() { ev.calledSummon = true; }
  });
  assert.match(body.html, new RegExp(OKI_IDLE_LINE));
  assert.match(body.html, new RegExp(OKI_SUMMON_BTN));
  ev.summon({ preventDefault() {} });
  assert.equal(ev.calledSummon, true);

  const summoned = okiStatusView({ active: false }, { note: '#984 泡泡' }, now, true);
  fillOkiStatusCard(body, summoned, {
    onDismiss() { ev.calledDismiss = true; }
  });
  assert.match(body.html, new RegExp(OKI_DISMISS_BTN));
  ev.dismiss({ preventDefault() {} });
  assert.equal(ev.calledDismiss, true);
  assert.equal(OKI_STATUS_TITLE, 'Oki 特助・工作狀態');
});

test('同時進行多張與排隊中，小卡顯示張數', () => {
  const view = {
    active: true,
    note: '#1109 Oki狀態多單列表',
    issue: 1109,
    items: [
      { issue: 1106, note: '#1106 二樓首次載入加速', issueUrl: 'https://github.com/p4774756/PunchClock/issues/1106', pr: 1108, prUrl: 'https://github.com/p4774756/PunchClock/pull/1108', stage: '等 CI' },
      { issue: 1109, note: '#1109 Oki狀態多單列表', issueUrl: 'https://github.com/p4774756/PunchClock/issues/1109', stage: '開發中' }
    ],
    queue: [{ issue: 1110, note: '#1110 排隊單', issueUrl: 'https://github.com/p4774756/PunchClock/issues/1110' }]
  };
  assert.equal(okiStatusItems(view).length, 2);
  assert.equal(okiStatusQueue(view).length, 1);
  const pill = okiPillView(view, null);
  assert.equal(pill.title, 'Oki 上工中 · 2 張');
  assert.equal(pill.sub, '#1109 Oki狀態多單列表');
  const now = Date.parse('2026-11-30T19:40:00+08:00');
  const status = okiStatusView(view, null, now, false);
  assert.match(status.statusLabel, /2 張/);
  assert.equal(status.items.length, 2);
  assert.equal(status.queue.length, 1);
  const body = {
    html: '',
    set innerHTML(v) { this.html = v; },
    get innerHTML() { return this.html; },
    querySelectorAll(sel) {
      if (sel === '[data-pt-oki-stage]' && this.html.includes('data-pt-oki-stage')) {
        return [{ getAttribute() { return '0'; } }, { getAttribute() { return '1'; } }];
      }
      return [];
    },
    querySelector() { return null; }
  };
  let pipeline = 0;
  fillOkiStatusCard(body, status, { fillPipeline() { pipeline += 1; } });
  assert.match(body.html, /正在進行/);
  assert.match(body.html, /#1106/);
  assert.match(body.html, /#1109/);
  assert.match(body.html, /pt-oki-status-pill is-issue/);
  assert.match(body.html, /pt-oki-status-pill is-pr/);
  assert.match(body.html, /PR #1108/);
  assert.match(body.html, /pull\/1108/);
  assert.match(body.html, /pt-oki-status-count">2</);
  assert.match(body.html, /排隊中/);
  assert.match(body.html, /#1110/);
  assert.match(body.html, /pt-oki-status-item is-queue/);
  assert.equal((body.html.match(/pt-oki-status-item"/g) || []).length, 2);
  assert.equal(pipeline, 2);
});

test('顯示標題會拿掉 fix()/feat() 這類前綴，保留 #N', () => {
  assert.equal(stripConventionalCommitPrefix('fix(office): 一樓老鼠移到真實牆角'), '一樓老鼠移到真實牆角');
  assert.equal(stripConventionalCommitPrefix('#1114 fix(office): 一樓老鼠移到真實牆角'), '#1114 一樓老鼠移到真實牆角');
  assert.equal(stripConventionalCommitPrefix('feat: 加一個按鈕'), '加一個按鈕');
  assert.equal(stripConventionalCommitPrefix('perf(office): 加速第一次上樓'), '加速第一次上樓');
  assert.equal(stripConventionalCommitPrefix('#984 泡泡'), '#984 泡泡');
  assert.equal(stripConventionalCommitPrefix('修燈'), '修燈');

  const pill = okiPillView({
    active: true,
    note: 'fix(office): 一樓老鼠移到真實牆角',
    items: [{ issue: 1114, title: 'fix(office): 一樓老鼠移到真實牆角，拿掉懸空踢腳板' }]
  }, null);
  assert.equal(pill.sub, '一樓老鼠移到真實牆角，拿掉懸空踢腳板');

  const body = {
    html: '',
    set innerHTML(v) { this.html = v; },
    get innerHTML() { return this.html; },
    querySelectorAll() { return []; },
    querySelector() { return null; }
  };
  const status = okiStatusView({
    active: true,
    note: '#1114 fix(office): 一樓老鼠移到真實牆角',
    issue: 1114,
    issueUrl: 'https://github.com/p4774756/PunchClock/issues/1114',
    items: [{
      issue: 1114,
      note: '#1114 fix(office): 一樓老鼠移到真實牆角，拿掉懸空踢腳板',
      issueUrl: 'https://github.com/p4774756/PunchClock/issues/1114',
      stage: '開發中'
    }]
  }, null, Date.now(), false);
  fillOkiStatusCard(body, status, {});
  assert.match(body.html, /一樓老鼠移到真實牆角，拿掉懸空踢腳板/);
  assert.match(body.html, /pt-oki-status-item-title/);
  assert.doesNotMatch(body.html, /fix\(office\):/);
});

test('進行中子卡用徽章與時間晶片，單筆不重複標頭經過時間，危險字元會跳脫', () => {
  const now = Date.parse('2026-12-01T10:04:00+08:00');
  const status = okiStatusView({
    active: true,
    note: '#1146 README 截圖更新',
    since: '2026-12-01T10:00:00+08:00',
    issue: 1146,
    issueUrl: 'https://github.com/p4774756/PunchClock/issues/1146',
    items: [{
      issue: 1146,
      note: '#1146 README 截圖更新：對齊線上辦公室與現行小寶貝 App <script>alert(1)</script>',
      issueUrl: 'https://github.com/p4774756/PunchClock/issues/1146',
      pr: 1147,
      prUrl: 'https://github.com/p4774756/PunchClock/pull/1147',
      stage: '開發中',
      since: '2026-12-01T10:00:00+08:00'
    }]
  }, null, now, false);
  const body = {
    html: '',
    set innerHTML(v) { this.html = v; },
    get innerHTML() { return this.html; },
    querySelectorAll() { return []; },
    querySelector() { return null; }
  };
  fillOkiStatusCard(body, status, {});
  assert.match(body.html, /pt-oki-status-pill is-issue"[^>]*>#1146/);
  assert.match(body.html, /issues\/1146/);
  assert.match(body.html, /pt-oki-status-pill is-pr"[^>]*>PR #1147/);
  assert.match(body.html, /pull\/1147/);
  assert.match(body.html, /pt-oki-status-item-title/);
  assert.match(body.html, /README 截圖更新：對齊線上辦公室與現行小寶貝 App/);
  assert.match(body.html, /pt-oki-status-time/);
  assert.match(body.html, /已進行 4 分鐘/);
  assert.doesNotMatch(body.html, /<p class="pt-oki-status-elapsed"/);
  assert.doesNotMatch(body.html, /is-item/);
  assert.doesNotMatch(body.html, /<script>/);
  assert.match(body.html, /&lt;script&gt;alert\(1\)&lt;\/script&gt;/);
});
