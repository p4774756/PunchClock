// 共用相對時間格式（#1323）：網站標題列「更新於 N 小時前」與裝置卡「最後連線 N 分鐘前」。
// 完整時間一律以台北時間顯示（Render 容器與訪客瀏覽器時區都不一定是台北）。

const MINUTE = 60 * 1000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

function toMs(value) {
  if (value instanceof Date) return value.getTime();
  if (typeof value === 'number') return value;
  if (typeof value === 'string' && value.trim()) return Date.parse(value);
  return NaN;
}

/** 剛剛（1 分鐘內）、N 分鐘前、N 小時前、N 天前；未來時間（時鐘誤差）視為剛剛。 */
export function formatRelativeTime(value, now = Date.now()) {
  const ms = toMs(value);
  if (!Number.isFinite(ms)) return '';
  const diff = Math.max(0, toMs(now) - ms);
  if (diff < MINUTE) return '剛剛';
  if (diff < HOUR) return Math.floor(diff / MINUTE) + ' 分鐘前';
  if (diff < DAY) return Math.floor(diff / HOUR) + ' 小時前';
  return Math.floor(diff / DAY) + ' 天前';
}

/** 2026/12/05 02:17（台北）。 */
export function formatTaipeiDateTime(value) {
  const ms = toMs(value);
  if (!Number.isFinite(ms)) return '';
  const d = new Date(ms + 8 * HOUR);
  const p = (n) => String(n).padStart(2, '0');
  return d.getUTCFullYear() + '/' + p(d.getUTCMonth() + 1) + '/' + p(d.getUTCDate())
    + ' ' + p(d.getUTCHours()) + ':' + p(d.getUTCMinutes());
}

/** 12/02 20:44（台北，省略年份）。 */
export function formatTaipeiShort(value) {
  const full = formatTaipeiDateTime(value);
  return full ? full.slice(5) : '';
}

/**
 * 更新所有 [data-rel-time] 元素：datetime 屬性放 ISO 時間，
 * data-rel-prefix 放「更新於 」之類前綴，data-rel-title 放 title 前綴（例如「部署於 」）。
 */
export function refreshRelativeTimes(root, now = Date.now()) {
  if (!root || typeof root.querySelectorAll !== 'function') return 0;
  const nodes = root.querySelectorAll('[data-rel-time]');
  let count = 0;
  for (const el of nodes) {
    const iso = el.getAttribute('datetime') || el.getAttribute('data-rel-time');
    const rel = formatRelativeTime(iso, now);
    if (!rel) continue;
    el.textContent = (el.getAttribute('data-rel-prefix') || '') + rel;
    const titlePrefix = el.getAttribute('data-rel-title');
    if (titlePrefix != null) {
      el.setAttribute('title', titlePrefix + formatTaipeiDateTime(iso) + ' 台北');
    }
    count++;
  }
  return count;
}

let ticker = null;

/** 每分鐘刷新一次；重複呼叫只會有一個計時器。 */
export function startRelativeTimeTicker(root, intervalMs = MINUTE) {
  refreshRelativeTimes(root);
  if (ticker || typeof setInterval !== 'function') return;
  ticker = setInterval(() => refreshRelativeTimes(root), intervalMs);
}

const api = { formatRelativeTime, formatTaipeiDateTime, formatTaipeiShort, refreshRelativeTimes, startRelativeTimeTicker };

if (typeof globalThis !== 'undefined') {
  globalThis.PunchclockRelativeTime = api;
  if (typeof document !== 'undefined' && document.documentElement) {
    startRelativeTimeTicker(document);
  }
}
