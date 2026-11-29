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
  formatOkiElapsed,
  rememberOkiWork,
  okiPillView,
  okiStatusView,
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
    querySelector(sel) {
      if (sel === '[data-pt-oki-stage]' && this.html.includes('data-pt-oki-stage')) {
        return { appendChild() {} };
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
