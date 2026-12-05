// /meridian 穴位搜尋與鍵盤走穴的純函式（無 DOM／THREE 依賴，可供 node 測試）。

const TONE_RE = /[\u02C7\u02CA\u02CB\u02D9ˊˇˋ˙]/g;
const SPACE_RE = /\s+/g;

export function normalizeQuery(q) {
  return String(q == null ? '' : q).trim();
}

/** 注音比對用：去掉空白與聲調符號。 */
export function normalizeZhuyin(s) {
  return String(s == null ? '' : s).replace(TONE_RE, '').replace(SPACE_RE, '');
}

/** 代碼比對用：大寫、去掉空白。 */
export function normalizeCode(s) {
  return String(s == null ? '' : s).toUpperCase().replace(SPACE_RE, '');
}

/**
 * 以穴名（三陰交）、注音（ㄙㄢ）或代碼（SP6，不分大小寫）比對。
 * 空字串視為全部通過。
 */
export function pointMatchesQuery(point, query) {
  const q = normalizeQuery(query);
  if (!q) return true;
  if (!point) return false;
  const name = String(point.name || '');
  if (name.includes(q)) return true;
  const qz = normalizeZhuyin(q);
  if (qz && normalizeZhuyin(point.zhuyin).includes(qz)) return true;
  const qc = normalizeCode(q);
  if (qc && normalizeCode(point.code).includes(qc)) return true;
  return false;
}

export function filterPoints(points, query) {
  const list = Array.isArray(points) ? points : [];
  const q = normalizeQuery(query);
  if (!q) return list.slice();
  return list.filter((p) => pointMatchesQuery(p, q));
}

/**
 * 在搜尋結果裡挑最合適的一筆：完整穴名或代碼優先，再來完整注音，否則第一筆。
 */
export function bestSearchMatch(points, query) {
  const hits = filterPoints(points, query);
  if (!hits.length) return null;
  const q = normalizeQuery(query);
  const qc = normalizeCode(q);
  const qz = normalizeZhuyin(q);
  const exactName = hits.find((p) => p.name === q);
  if (exactName) return exactName;
  const exactCode = qc ? hits.find((p) => normalizeCode(p.code) === qc) : null;
  if (exactCode) return exactCode;
  const exactZy = qz ? hits.find((p) => normalizeZhuyin(p.zhuyin) === qz) : null;
  if (exactZy) return exactZy;
  return hits[0];
}

export function stepIndex(cur, dir, length) {
  const n = Number(length) || 0;
  if (n <= 0) return -1;
  const d = dir < 0 ? -1 : 1;
  const c = Number(cur);
  if (!Number.isInteger(c) || c < 0) return d > 0 ? 0 : n - 1;
  return (c + d + n) % n;
}

export function isTextInput(el) {
  if (!el || !el.tagName) return false;
  const tag = String(el.tagName).toLowerCase();
  if (tag === 'input' || tag === 'textarea' || tag === 'select') return true;
  if (el.isContentEditable) return true;
  return false;
}

/**
 * 經絡頁鍵盤動作。八段錦覆蓋層開著、或焦點在輸入框時不處理。
 * 回傳 'prev' | 'next' | 'clear' | null。
 */
export function meridianKeyAction(ev, opts) {
  if (!ev) return null;
  const o = opts || {};
  if (o.overlayOpen) return null;
  if (o.inputFocused) return null;
  const key = ev.key || '';
  if (key === 'ArrowLeft') return 'prev';
  if (key === 'ArrowRight') return 'next';
  if (key === 'Escape') return 'clear';
  return null;
}
