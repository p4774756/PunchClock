/**
 * #1925 設備紀錄顯示：任務狀態變化把新狀態放最前面並上色。
 * 伺服器新版直接產生「【成功】任務【x】（原：等待中）｜原因」；部署前留在記憶體的舊格式
 * （任務【x】 等待中 → 成功；原因：…）在這裡轉成新格式再顯示。輸出一律先跳脫再包標籤，不會有 XSS。
 */

const STATUS_CLASS = {
  '成功': 'success',
  '失敗': 'failed',
  '等待中': 'scheduled',
  '執行中': 'running',
  '已取消': 'cancelled',
  '待命中': 'pending'
};

export function escapeLogHtml(s) {
  return String(s == null ? '' : s)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function reasonSuffix(reason) {
  const text = reason == null ? '' : String(reason).trim();
  return text ? '｜' + text : '';
}

const LEGACY_TRANSITION = /^任務【(.+?)】\s*(\S+?)\s*→\s*(\S+?)\s*(?:[；;]?\s*原因：([\s\S]*))?$/;
const LEGACY_RESULT = /^任務【(.+?)】回報執行結果：(\S+?)\s*(?:[；;]?\s*原因：([\s\S]*))?$/;
const LEGACY_REPORTED = /^任務【(.+?)】上報狀態：(\S+?)(（[^）]*）)?$/;

/** 舊格式的任務紀錄轉新格式；其他文字原樣回傳。 */
export function normalizeTaskLogText(text) {
  const raw = text == null ? '' : String(text);
  let m = raw.match(LEGACY_TRANSITION);
  if (m) return '【' + m[3] + '】任務【' + m[1] + '】（原：' + m[2] + '）' + reasonSuffix(m[4]);
  m = raw.match(LEGACY_RESULT);
  if (m) return '【' + m[2] + '】任務【' + m[1] + '】回報執行結果' + reasonSuffix(m[3]);
  m = raw.match(LEGACY_REPORTED);
  if (m) return '【' + m[2] + '】任務【' + m[1] + '】上報狀態' + (m[3] || '');
  return raw;
}

/** 拆出開頭的「[時間] 」與後面的文字。 */
function splitClock(line) {
  const m = String(line == null ? '' : line).match(/^(\[[^\]]*\]\s*)([\s\S]*)$/);
  return m ? { clock: m[1], text: m[2] } : { clock: '', text: String(line == null ? '' : line) };
}

/** 一行設備紀錄轉成純文字（新格式）。 */
export function formatDeviceLogLine(line) {
  const parts = splitClock(line);
  return parts.clock + normalizeTaskLogText(parts.text);
}

/** 開頭的【狀態】對應的顏色 class；不是任務狀態就回空字串。 */
export function statusClassForLabel(label) {
  return STATUS_CLASS[label] || '';
}

/** 一行設備紀錄轉成 HTML：跳脫後只把開頭的【狀態】包成上色標籤。 */
export function formatDeviceLogLineHtml(line) {
  const parts = splitClock(line);
  const text = normalizeTaskLogText(parts.text);
  const m = text.match(/^【([^】]{1,8})】/);
  const cls = m ? statusClassForLabel(m[1]) : '';
  if (!cls) return escapeLogHtml(parts.clock + text);
  return escapeLogHtml(parts.clock)
    + '<span class="log-status log-status-' + cls + '">' + escapeLogHtml(m[0]) + '</span>'
    + escapeLogHtml(text.slice(m[0].length));
}

export function formatDeviceLogHtml(lines) {
  return (Array.isArray(lines) ? lines : []).map(formatDeviceLogLineHtml).join('<br>');
}
