/** 網頁主控台任務卡：解析執行結果、判斷閒置與較早的任務。 */

export const OLD_TASK_MS = 3 * 24 * 60 * 60 * 1000;
export const HIDDEN_TASKS_KEY = 'syshelper.dashboard.hiddenTasks.v1';
const MAX_HIDDEN = 200;

export function taskTime(value) {
  if (!value) return null;
  const m = String(value).match(/^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2})(?::(\d{2}))?/);
  if (m) {
    const d = new Date(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +(m[6] || 0));
    return Number.isNaN(d.getTime()) ? null : d;
  }
  return null;
}

export function isActiveTask(t) {
  return !!t && (t.status === 'SCHEDULED' || t.status === 'CHECKING_IN');
}

export function isFinishedTask(t) {
  return !!t && (t.status === 'SUCCESS' || t.status === 'FAILED' || t.status === 'CANCELLED');
}

export function taskResult(t) {
  if (!isFinishedTask(t)) return { message: '', runTime: '', finishTime: '' };
  let message = t.message ? String(t.message) : '';
  if (!message && t.lastResultMessage && t.lastResultStatus === t.status) {
    message = String(t.lastResultMessage);
  }
  const run = message.match(/觸發[:：]\s*(\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2})/);
  const finish = message.match(/完成[:：]\s*(\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2})/);
  return { message, runTime: run ? run[1] : '', finishTime: finish ? finish[1] : '' };
}

export function latestTaskTime(t) {
  if (!t) return null;
  const result = taskResult(t);
  let latest = null;
  const values = [t.targetTime, t.actualTime, result.runTime, result.finishTime];
  // 手動執行後若又取消，上次結果仍代表較晚的一次執行；只用來計算保留時間。
  if (!isActiveTask(t) && t.lastResultMessage) {
    const m = String(t.lastResultMessage).match(/(?:觸發|完成)[:：]\s*(\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2})/g);
    if (m) values.push(...m.map((x) => x.replace(/^(?:觸發|完成)[:：]\s*/, '')));
  }
  for (const value of values) {
    const d = taskTime(value);
    if (d && (!latest || d.getTime() > latest.getTime())) latest = d;
  }
  return latest;
}

export function taskBadgeLabel(t, now = Date.now()) {
  if (!t) return '';
  if (t.status === 'CANCELLED') {
    const msg = String(t.message || '');
    if (msg.includes('已錯過') || msg.includes('單次已過期')) return '已錯過';
    return '';
  }
  if (t.status !== 'PENDING') return '';
  const planned = taskTime(t.actualTime || t.targetTime);
  if (planned && now >= planned.getTime()) return '未啟用（時間已過）';
  if (!planned || String(t.message || '').startsWith('未啟用')) return '未啟用';
  return '待命中';
}

export function taskHideKey(clientId, t) {
  const result = taskResult(t);
  return JSON.stringify([
    String(clientId == null ? '' : clientId),
    String(t && t.id != null ? t.id : ''),
    String((t && t.targetTime) || ''),
    String((t && t.actualTime) || ''),
    result.runTime || result.finishTime || ''
  ]);
}

export function taskGroup(clientId, t, hidden, now = Date.now()) {
  if (isActiveTask(t)) return 'current';
  if (hidden && hidden.has(taskHideKey(clientId, t))) return 'hidden';
  if (isFinishedTask(t) || t.status === 'PENDING') {
    const latest = latestTaskTime(t);
    if (latest && now - latest.getTime() > OLD_TASK_MS) return 'older';
    // 清除舊結果後、尚未啟用且沒有時間的單次草稿
    if (!latest && t.status === 'PENDING' && t.id === 'schedule-once') return 'older';
  }
  return 'current';
}

export function readHiddenTasks(storage, fallback = new Set()) {
  try {
    const raw = storage.getItem(HIDDEN_TASKS_KEY);
    if (!raw) return new Set();
    const list = JSON.parse(raw);
    return new Set(Array.isArray(list) ? list.filter((x) => typeof x === 'string') : []);
  } catch (e) {
    return new Set(fallback);
  }
}

export function writeHiddenTasks(keys) {
  return JSON.stringify([...keys].slice(-MAX_HIDDEN));
}
