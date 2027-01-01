import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import {
  OLD_TASK_MS, HIDDEN_TASKS_KEY, taskTime, taskResult, latestTaskTime,
  taskBadgeLabel, taskHideKey, taskGroup, readHiddenTasks, writeHiddenTasks
} from '../../main/resources/public/js/dashboard-tasks.js';

const now = taskTime('2027-01-01 19:34:00').getTime();
const gogoResult = '[成功] 執行成功！(觸發: 2026-12-24 09:24:14, 完成: 2026-12-24 09:24:36, 耗時: 21.5秒)';

test('已結束任務從結果訊息取得真正執行時間', () => {
  const t = { status: 'SUCCESS', targetTime: '2026-12-17 18:38:00', actualTime: '2026-12-17 18:38:00', message: gogoResult };
  assert.deepEqual(taskResult(t), {
    message: gogoResult, runTime: '2026-12-24 09:24:14', finishTime: '2026-12-24 09:24:36'
  });
  assert.equal(latestTaskTime(t).getTime(), taskTime('2026-12-24 09:24:36').getTime());

  const failed = taskResult({ status: 'FAILED', message: '[失敗] 逾時 (觸發: 2027-01-01 10:00:03, 耗時: 5.0秒)' });
  assert.equal(failed.runTime, '2027-01-01 10:00:03');
  assert.equal(failed.finishTime, '');

  const missed = taskResult({
    status: 'CANCELLED', message: '已錯過，未執行',
    lastResultStatus: 'SUCCESS', lastResultMessage: gogoResult
  });
  assert.equal(missed.runTime, '');
  assert.equal(missed.message, '已錯過，未執行');
  assert.equal(taskResult({ status: 'PENDING', message: '' }).runTime, '');
  assert.equal(taskResult({ status: 'SUCCESS', message: '', lastResultStatus: 'SUCCESS', lastResultMessage: gogoResult }).runTime,
    '2026-12-24 09:24:14');
});

test('超過三天的已結束與閒置任務收合，以較晚的預計或執行時間計算', () => {
  const empty = new Set();
  const base = { id: 'work-in', status: 'SUCCESS', targetTime: '2026-12-17 18:38:00', actualTime: '2026-12-17 18:38:00', message: gogoResult };
  assert.equal(taskGroup('pc', base, empty, taskTime('2026-12-26 12:00:00').getTime()), 'current');
  assert.equal(taskGroup('pc', base, empty, now), 'older');

  for (const status of ['SUCCESS', 'FAILED', 'CANCELLED', 'PENDING']) {
    const t = { id: 'schedule-once', status, targetTime: '2026-12-30 18:21:00', actualTime: '2026-12-30 18:21:00' };
    const at = taskTime(t.targetTime).getTime();
    assert.equal(taskGroup('pc', t, empty, at + OLD_TASK_MS), 'current', status);
    assert.equal(taskGroup('pc', t, empty, at + OLD_TASK_MS + 1), 'older', status);
  }
  for (const status of ['SCHEDULED', 'CHECKING_IN']) {
    const t = { id: 'work-in', status, targetTime: '2026-12-01 09:00:00' };
    assert.equal(taskGroup('pc', t, new Set([taskHideKey('pc', t)]), now), 'current', status);
  }
  assert.equal(taskGroup('pc', { id: 'schedule-once', status: 'PENDING', targetTime: '' }, empty, now), 'older');
});

test('待命任務顯示中文，時間已過顯示未啟用', () => {
  assert.equal(taskBadgeLabel({ status: 'PENDING', targetTime: '2027-01-02 09:00:00' }, now), '待命中');
  assert.equal(taskBadgeLabel({ status: 'PENDING', targetTime: '2026-12-30 18:21:00' }, now), '未啟用（時間已過）');
  assert.equal(taskBadgeLabel({ status: 'PENDING', targetTime: '' }, now), '未啟用');
  assert.equal(taskBadgeLabel({ status: 'CANCELLED', message: '已錯過，未執行' }, now), '已錯過');
  assert.equal(taskBadgeLabel({ status: 'CANCELLED', message: '單次排程已停用' }, now), '');
  assert.equal(taskBadgeLabel({ status: 'SUCCESS' }, now), '');
});

test('隱藏紀錄依裝置、任務與時間區分，新的一次執行會重新顯示', () => {
  const t = { id: 'work-in', status: 'SUCCESS', targetTime: '2027-01-01 09:00:00', actualTime: '2027-01-01 09:00:00', message: '' };
  const key = taskHideKey('pc-1', t);
  const hidden = new Set([key]);
  const storage = { getItem: (k) => k === HIDDEN_TASKS_KEY ? writeHiddenTasks(hidden) : null };
  const restored = readHiddenTasks(storage);
  assert.equal(taskGroup('pc-1', t, restored, now), 'hidden');
  assert.equal(taskGroup('pc-2', t, restored, now), 'current');
  assert.equal(taskGroup('pc-1', { ...t, id: 'other' }, restored, now), 'current');
  assert.equal(taskGroup('pc-1', { ...t, targetTime: '2027-01-01 10:00:00', actualTime: '2027-01-01 10:00:00' }, restored, now), 'current');
  assert.equal(taskGroup('pc-1', { ...t, message: '[成功] 執行成功！(觸發: 2027-01-01 11:00:00, 耗時: 1.0秒)' }, restored, now), 'current');

  assert.deepEqual([...readHiddenTasks({ getItem() { throw new Error('blocked'); } }, hidden)], [key]);
  assert.deepEqual([...readHiddenTasks({ getItem: () => '{bad' }, new Set())], []);
  const many = new Set(Array.from({ length: 250 }, (_, i) => String(i)));
  assert.equal(JSON.parse(writeHiddenTasks(many)).length, 200);
});

test('初次繪製與即時更新共用分區，共用徽章函式不改語意', () => {
  const src = readFileSync(new URL('../../main/resources/public/js/dashboard.js', import.meta.url), 'utf8');
  const shared = src.slice(src.indexOf('function getStatusBadgeHtml'), src.indexOf('function getStatusColor'));
  assert.doesNotMatch(shared, /待命中/);
  const badge = src.slice(src.indexOf('function buildTaskStatusBadgeHtml'), src.indexOf('let hiddenTasksMemory'));
  assert.match(badge, /taskBadgeLabel/);
  assert.match(src, /data-task-ids="' \+ escapeHtml\(taskLayoutKey\(c\)\)/);
  const patch = src.slice(src.indexOf('function patchTaskListHost'), src.indexOf('function refreshAgedTaskLists'));
  assert.match(patch, /taskLayoutKey\(c\)/);
  assert.match(patch, /buildTaskListInnerHtml\(c, isConnected\)/);
  assert.match(src, /<dt>預計觸發<\/dt>/);
  assert.doesNotMatch(src, /<dt>實際觸發<\/dt>/);
  assert.match(src, /取消等待中與執行中的任務/);
});
