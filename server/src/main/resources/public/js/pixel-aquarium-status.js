/** 水族箱左上角「Oki 上工中」即時狀態小卡（#1209）。
 * 資料來源：公開的 /api/office/public（已含 Oki 親自開發與四聖獸進行中清單，
 * 不含 token／密鑰）。未登入訪客可讀。
 */

import { formatRelativeTime, formatTaipeiDateTime } from './relative-time.js';

export const STATUS_URL = '/api/office/public';
export const STATUS_POLL_MS = 20000;
/** #1326 待做清單：伺服器已快取 /api/roadmap（約 90 秒），展開卡才抓、最多每分鐘一次。 */
export const ROADMAP_URL = '/api/roadmap';
export const TODO_REFRESH_MS = 60000;
export const TODO_LIMIT = 3;
export const WORKING_LABEL = 'Oki 上工中';
export const IDLE_LABEL = 'Oki 待命中';

/** 左上角頭像姿勢（#1248）。路徑不含 cache query，套用時再接上 ?v=。 */
export const OKI_POSE = Object.freeze({
  default: '/img/oki-avatar.webp',
  idle: '/img/oki-pose-idle.webp',
  coffee: '/img/oki-pose-coffee.webp',
  working: '/img/oki-pose-working.webp',
  done: '/img/oki-pose-done.webp'
});
export const OKI_IDLE_POSE_KEYS = Object.freeze(['default', 'idle', 'coffee']);
export const OKI_ALL_POSE_KEYS = Object.freeze(['default', 'idle', 'coffee', 'working', 'done']);
export const OKI_IDLE_CYCLE_MIN_MS = 45000;
export const OKI_IDLE_CYCLE_MAX_MS = 90000;
export const OKI_DONE_BURST_MS = 10 * 60 * 1000;
export const OKI_MANUAL_HOLD_MS = 20000;

/** 魚缸 Oki 小卡輪播的寫實秘書肖像（OKI-378）。待命與上工中共用，剛收尾仍用 done 姿勢。 */
export const OKI_PORTRAIT = Object.freeze({
  blouse: '/img/oki-portrait-blouse.webp',
  shirt: '/img/oki-portrait-shirt.webp',
  blazer: '/img/oki-portrait-blazer.webp'
});
export const OKI_PORTRAIT_KEYS = Object.freeze(['blouse', 'shirt', 'blazer']);
export const OKI_PORTRAIT_CYCLE_MS = 45000;


export function cacheQueryFromSrc(src) {
  const s = String(src == null ? '' : src);
  const q = s.indexOf('?');
  return q >= 0 ? s.slice(q) : '';
}

export function isPortraitKey(key) {
  return OKI_PORTRAIT_KEYS.indexOf(key) >= 0;
}

export function randomPortraitKey(randomFn) {
  const rnd = typeof randomFn === 'function' ? randomFn() : Math.random();
  const unit = Number.isFinite(rnd) ? Math.min(1, Math.max(0, rnd)) : 0;
  const idx = Math.min(OKI_PORTRAIT_KEYS.length - 1, Math.floor(unit * OKI_PORTRAIT_KEYS.length));
  return OKI_PORTRAIT_KEYS[idx];
}

export function nextPortraitKey(currentKey) {
  return nextPoseKey(isPortraitKey(currentKey) ? currentKey : OKI_PORTRAIT_KEYS[0], OKI_PORTRAIT_KEYS);
}

export function poseSrc(key, cacheQuery) {
  const path = (isPortraitKey(key) ? OKI_PORTRAIT[key] : null) || OKI_POSE[key] || OKI_POSE.default;
  return path + (cacheQuery || '');
}

export function poseKeyFromSrc(src) {
  const path = String(src == null ? '' : src).split('?')[0];
  for (const key of OKI_PORTRAIT_KEYS) {
    if (OKI_PORTRAIT[key] === path) return key;
  }
  for (const key of OKI_ALL_POSE_KEYS) {
    if (OKI_POSE[key] === path) return key;
  }
  return 'default';
}

export function nextPoseKey(currentKey, keys) {
  const list = keys && keys.length ? keys : OKI_ALL_POSE_KEYS;
  const i = list.indexOf(currentKey);
  const idx = i >= 0 ? (i + 1) % list.length : 0;
  return list[idx];
}

export function latestCompletionMs(body) {
  const tiger = tigerFromPublic(body);
  const list = tiger && Array.isArray(tiger.completedToday) ? tiger.completedToday : [];
  let latest = 0;
  for (const row of list) {
    if (!row || typeof row !== 'object') continue;
    let t = 0;
    if (typeof row.at === 'number' && Number.isFinite(row.at)) t = row.at;
    else if (typeof row.at === 'string' && row.at) t = Date.parse(row.at);
    if (Number.isFinite(t) && t > latest) latest = t;
  }
  return latest;
}

export function isCompletedRecently(body, now, windowMs) {
  const t = latestCompletionMs(body);
  const at = typeof now === 'number' && Number.isFinite(now) ? now : Date.now();
  const win = windowMs == null ? OKI_DONE_BURST_MS : windowMs;
  return t > 0 && at - t >= 0 && at - t < win;
}

/** 決定目前該顯示哪一個姿勢。手動切換在 hold 期間優先於狀態姿勢。
 * 待命與上工中都輪播寫實肖像；剛收尾的 done 姿勢與既有 fallback 不變。
 */
export function resolveOkiPoseKey(opts) {
  const o = opts && typeof opts === 'object' ? opts : {};
  const now = typeof o.now === 'number' && Number.isFinite(o.now) ? o.now : Date.now();
  if (o.manualKey && (OKI_POSE[o.manualKey] || OKI_PORTRAIT[o.manualKey])
      && (o.manualUntil == null || now < o.manualUntil)) {
    return o.manualKey;
  }
  if (typeof o.doneUntil === 'number' && now < o.doneUntil && !o.active) return 'done';
  if (o.completedRecently && !o.active) return 'done';
  return isPortraitKey(o.portraitKey) ? o.portraitKey : OKI_PORTRAIT_KEYS[0];
}

export function prefersReducedMotion(win) {
  if (!win || typeof win.matchMedia !== 'function') return false;
  try {
    const q = win.matchMedia('(prefers-reduced-motion: reduce)');
    return !!(q && q.matches);
  } catch (_err) {
    return false;
  }
}

export function nextIdleCycleDelay(randomFn) {
  const rnd = typeof randomFn === 'function' ? randomFn() : Math.random();
  const unit = Number.isFinite(rnd) ? Math.min(1, Math.max(0, rnd)) : 0;
  const span = OKI_IDLE_CYCLE_MAX_MS - OKI_IDLE_CYCLE_MIN_MS;
  return OKI_IDLE_CYCLE_MIN_MS + Math.min(span, Math.floor(unit * (span + 1)));
}

export function preloadOkiPoses(cacheQuery, ImageCtor) {
  if (typeof ImageCtor !== 'function') return [];
  const created = [];
  const keys = OKI_PORTRAIT_KEYS.concat(OKI_ALL_POSE_KEYS.filter((k) => k !== 'default'));
  for (const key of keys) {
    const im = new ImageCtor();
    if (!im) continue;
    try { im.decoding = 'async'; } catch (_err) {}
    im.src = poseSrc(key, cacheQuery);
    created.push(im);
  }
  return created;
}

function avatarImages(root) {
  if (!root || typeof root.querySelector !== 'function') return [];
  return [
    root.querySelector('[data-aquarium-avatar]'),
    root.querySelector('[data-aquarium-avatar-lg]')
  ].filter(Boolean);
}

export function applyOkiPose(root, key, cacheQuery, opts) {
  if (!root) return;
  const src = poseSrc(key, cacheQuery);
  const animate = !!(opts && opts.animate);
  const win = opts && opts.win;
  for (const img of avatarImages(root)) {
    const current = (img.getAttribute && img.getAttribute('src')) || img.src || '';
    if (current === src) continue;
    if (img.setAttribute) img.setAttribute('src', src);
    if ('src' in img) img.src = src;
    if (animate && img.classList && typeof img.classList.add === 'function') {
      img.classList.add('is-swapping');
      const drop = () => {
        if (img.classList && typeof img.classList.remove === 'function') {
          img.classList.remove('is-swapping');
        }
      };
      if (win && typeof win.requestAnimationFrame === 'function') {
        win.requestAnimationFrame(() => win.requestAnimationFrame(drop));
      } else if (win && typeof win.setTimeout === 'function') {
        win.setTimeout(drop, 160);
      } else {
        drop();
      }
    }
  }
}

const ISSUE_RE = /#(\d+)/;
const CONVENTIONAL_COMMIT_RE = /^(#\d+\s*)?(?:feat|fix|perf|chore|docs|style|refactor|test|build|ci|revert)(\([^)]*\))?:\s*/i;
const OKI_OWNER_LABELS = Object.freeze(['特助 Oki', 'Oki 親自做']);

/** 顯示用：拿掉 conventional commit 前綴，保留開頭的 #N。 */
export function stripConventionalCommitPrefix(text) {
  const raw = String(text == null ? '' : text).trim();
  const m = raw.match(CONVENTIONAL_COMMIT_RE);
  if (!m) return raw;
  return ((m[1] || '') + raw.slice(m[0].length)).trim();
}

export function parseIssueRef(text) {
  const m = String(text == null ? '' : text).match(ISSUE_RE);
  if (!m) return 0;
  const n = Number(m[1]);
  return Number.isInteger(n) && n > 0 ? n : 0;
}

function asPositiveIssue(value) {
  const n = Number(value);
  return Number.isInteger(n) && n > 0 ? n : 0;
}

function titleWithoutIssuePrefix(note, issue) {
  let title = stripConventionalCommitPrefix(note);
  if (issue > 0) {
    title = title.replace(new RegExp('^#?' + issue + '\\s*'), '').trim();
    title = stripConventionalCommitPrefix(title);
  }
  return title;
}

function isOkiOwner(row) {
  if (!row || typeof row !== 'object') return false;
  const owner = row.owner == null ? '' : String(row.owner).trim();
  return OKI_OWNER_LABELS.indexOf(owner) >= 0 || !!(row.ownerStaff);
}

export function formatItemLine(item) {
  if (!item || typeof item !== 'object') return '';
  const issue = asPositiveIssue(item.issue);
  const raw = item.note || item.title || item.phrase || '';
  const title = titleWithoutIssuePrefix(raw, issue);
  if (issue > 0 && title) return '#' + issue + ' ' + title;
  if (issue > 0) return '#' + issue;
  return title;
}

function itemOwnerHint(item) {
  if (!item || typeof item !== 'object') return '';
  const chain = item.chain == null ? '' : String(item.chain).trim();
  if (chain === '青龍' || chain === '白虎' || chain === '朱雀' || chain === '玄武') return chain;
  if (isOkiOwner(item)) return 'Oki';
  return '';
}

function sinceMs(row) {
  if (!row || row.since == null) return 0;
  if (typeof row.since === 'number' && Number.isFinite(row.since)) return row.since;
  const t = Date.parse(String(row.since));
  return Number.isFinite(t) ? t : 0;
}

function normalizeWorkItem(row) {
  if (!row || typeof row !== 'object') return null;
  const issue = asPositiveIssue(row.issue) || parseIssueRef(row.note || row.title || row.phrase || '');
  const note = String(row.note || row.title || row.phrase || '').trim();
  if (!issue && !note) return null;
  return {
    issue,
    issueUrl: typeof row.issueUrl === 'string' ? row.issueUrl : '',
    note,
    title: typeof row.title === 'string' && row.title.trim() ? row.title.trim() : note,
    phrase: typeof row.phrase === 'string' ? row.phrase : '',
    pr: asPositiveIssue(row.pr),
    prUrl: typeof row.prUrl === 'string' ? row.prUrl : '',
    stage: row.stage != null && row.stage !== '' ? row.stage : null,
    since: typeof row.since === 'string' || typeof row.since === 'number' ? row.since : null,
    owner: typeof row.owner === 'string' ? row.owner : '',
    ownerStaff: row.ownerStaff || null,
    chain: typeof row.chain === 'string' ? row.chain : '',
    ownerHint: itemOwnerHint(row)
  };
}

function completedIssueSet(tiger) {
  const out = new Set();
  const list = tiger && Array.isArray(tiger.completedToday) ? tiger.completedToday : [];
  for (const row of list) {
    const issue = asPositiveIssue(row && row.issue);
    if (issue) out.add(issue);
  }
  return out;
}

function tigerFromPublic(body) {
  const chars = body && body.characters && typeof body.characters === 'object' ? body.characters : null;
  return chars && chars.tiger && typeof chars.tiger === 'object' ? chars.tiger : null;
}

function okiDirectFromPublic(body) {
  const raw = body && typeof body === 'object' ? body.okiDirect : null;
  if (!raw || typeof raw !== 'object') {
    return { active: false, note: '', issue: 0, issueUrl: '', items: [], queue: [], since: null, lastNote: '', lastBeat: null };
  }
  return {
    active: raw.active === true,
    note: typeof raw.note === 'string' ? raw.note : '',
    issue: asPositiveIssue(raw.issue),
    issueUrl: typeof raw.issueUrl === 'string' ? raw.issueUrl : '',
    items: Array.isArray(raw.items) ? raw.items : [],
    queue: Array.isArray(raw.queue) ? raw.queue : [],
    since: raw.since || null,
    lastNote: typeof raw.lastNote === 'string' ? raw.lastNote : '',
    lastBeat: typeof raw.lastBeat === 'string' || typeof raw.lastBeat === 'number' ? raw.lastBeat : null,
    owner: '特助 Oki',
    ownerStaff: raw.staff || 'f',
    pr: asPositiveIssue(raw.pr),
    prUrl: typeof raw.prUrl === 'string' ? raw.prUrl : '',
    stage: raw.stage || null
  };
}

function isWorkingTigerStatus(status) {
  const s = String(status || '');
  return s === '工作中' || /結界展開中$/.test(s);
}

/** 合併 Oki 親自開發與四聖獸進行中清單，依單號去重。 */
export function workItemsFromPublic(body) {
  const tiger = tigerFromPublic(body);
  const oki = okiDirectFromPublic(body);
  const done = completedIssueSet(tiger);
  const items = [];
  const seen = new Set();
  const push = (row, fallbackOwner) => {
    const item = normalizeWorkItem(row);
    if (!item) return;
    if (item.issue > 0 && (done.has(item.issue) || seen.has(item.issue))) return;
    if (item.issue > 0) seen.add(item.issue);
    if (!item.ownerHint && fallbackOwner) item.ownerHint = fallbackOwner;
    items.push(item);
  };
  const actives = tiger && Array.isArray(tiger.active) ? tiger.active : [];
  for (const row of actives) push(row, '');
  for (const row of oki.items) {
    push({
      ...row,
      owner: row.owner || '特助 Oki',
      ownerStaff: row.ownerStaff || oki.ownerStaff
    }, 'Oki');
  }
  if (oki.active && oki.issue > 0 && !seen.has(oki.issue) && !done.has(oki.issue)) {
    push({
      owner: '特助 Oki',
      ownerStaff: oki.ownerStaff,
      issue: oki.issue,
      issueUrl: oki.issueUrl,
      title: oki.note,
      note: oki.note,
      since: oki.since,
      pr: oki.pr,
      prUrl: oki.prUrl,
      stage: oki.stage
    }, 'Oki');
  } else if (oki.active && !oki.issue && oki.note && items.length === 0) {
    push({
      owner: '特助 Oki',
      ownerStaff: oki.ownerStaff,
      note: oki.note,
      title: oki.note,
      since: oki.since
    }, 'Oki');
  }
  items.sort((a, b) => {
    const ds = sinceMs(b) - sinceMs(a);
    if (ds) return ds;
    return (b.issue || 0) - (a.issue || 0);
  });
  return items;
}

/** 把 /api/office/public 的 JSON 編成小卡文案。 */
export function formatStatusBadge(body, now) {
  const items = workItemsFromPublic(body && typeof body === 'object' ? body : null);
  const at = typeof now === 'number' && Number.isFinite(now) ? now : Date.now();
  const oki = okiDirectFromPublic(body);
  const tiger = tigerFromPublic(body);
  const tigerBusy = !!(tiger && isWorkingTigerStatus(tiger.status) && Array.isArray(tiger.active) && tiger.active.length);
  const active = items.length > 0 || oki.active || tigerBusy;
  const count = items.length;
  let title = IDLE_LABEL;
  if (active) {
    title = count > 1 ? WORKING_LABEL + ' · ' + count + ' 張' : WORKING_LABEL;
  }
  const primary = items[0] || null;
  const note = active && primary ? formatItemLine(primary) : '';
  const aria = active
    ? (note ? title + '：' + note : title)
    : IDLE_LABEL;
  const lastCompletedAt = latestCompletionMs(body && typeof body === 'object' ? body : null);
  const recentlyDone = !active && lastCompletedAt > 0 && at - lastCompletedAt >= 0
    && at - lastCompletedAt < OKI_DONE_BURST_MS;
  const completed = completedRowsFromPublic(tiger);
  const primarySince = primary ? sinceMs(primary) : 0;
  const lastBeatAt = toMs(oki.lastBeat);
  return {
    active,
    title,
    note,
    count,
    items,
    ariaLabel: aria,
    lastCompletedAt,
    recentlyDone,
    primarySince: primarySince > 0 ? primarySince : 0,
    doneToday: completed.length,
    recentDone: completed.slice(0, RECENT_DONE_LIMIT),
    lastBeatAt: lastBeatAt > 0 ? lastBeatAt : 0,
    now: at
  };
}

export const RECENT_DONE_LIMIT = 3;

/**
 * 待做清單：未完成、不是進行中、也不是 Oki 手上這幾張的 issue，
 * 依「施工順序」排（順序:N 由小到大，沒有的排後面、再依編號），取前 limit 張。
 * 回 { total, next:[{issue,title,order}] }；資料不可用回 null。
 */
export function todoFromRoadmap(doc, busyIssues, limit) {
  const issues = doc && Array.isArray(doc.issues) ? doc.issues : null;
  if (!issues) return null;
  const busy = new Set((Array.isArray(busyIssues) ? busyIssues : []).map(Number));
  const queued = [];
  for (const row of issues) {
    if (!row || typeof row !== 'object') continue;
    const number = Number(row.number);
    if (!Number.isFinite(number) || number <= 0) continue;
    if (row.state === 'closed' || row.status === 'closed') continue;
    if (row.status === 'in_progress' || row.active === true) continue;
    if (busy.has(number)) continue;
    const order = Number(row.order);
    queued.push({
      issue: number,
      title: titleWithoutIssuePrefix(String(row.title || ''), number),
      order: Number.isFinite(order) && order > 0 ? order : null
    });
  }
  queued.sort((a, b) => {
    if (a.order !== b.order) {
      if (a.order == null) return 1;
      if (b.order == null) return -1;
      return a.order - b.order;
    }
    return a.issue - b.issue;
  });
  const max = Number(limit) > 0 ? Number(limit) : TODO_LIMIT;
  return { total: queued.length, next: queued.slice(0, max) };
}
/** 小卡寬度約可放的字數；超過就在展開卡補完整標題。 */
export const LONG_NOTE_CHARS = 20;

function toMs(value) {
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  if (typeof value === 'string' && value) {
    const t = Date.parse(value);
    return Number.isFinite(t) ? t : 0;
  }
  return 0;
}

/** 今天完成的單，新的在前；給展開卡「最近完成」用（#1326）。 */
export function completedRowsFromPublic(tiger) {
  const list = tiger && Array.isArray(tiger.completedToday) ? tiger.completedToday : [];
  const rows = [];
  for (const row of list) {
    if (!row || typeof row !== 'object') continue;
    const issue = asPositiveIssue(row.issue);
    const title = titleWithoutIssuePrefix(String(row.title || row.note || ''), issue);
    if (!issue && !title) continue;
    rows.push({ issue, title, at: toMs(row.at) });
  }
  rows.sort((a, b) => (b.at - a.at) || (b.issue - a.issue));
  return rows;
}

/** 「12 分鐘」「1 小時 5 分」；不足 1 分鐘回「不到 1 分鐘」。 */
export function formatDuration(ms) {
  const n = Number(ms);
  if (!Number.isFinite(n) || n < 60000) return '不到 1 分鐘';
  const mins = Math.floor(n / 60000);
  if (mins < 60) return mins + ' 分鐘';
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  return m ? h + ' 小時 ' + m + ' 分' : h + ' 小時';
}

/** 展開卡有沒有東西可看：上工中、今天有完成或曾收到心跳就能點開。 */
export function hasStatusDetails(view) {
  if (!view || typeof view !== 'object') return false;
  return !!(view.active || view.doneToday > 0 || view.lastBeatAt > 0);
}

/** 展開卡的列（全是小卡上沒有的新資訊）：kind/label/text/title。 */
export function statusDetailRows(view) {
  const v = view && typeof view === 'object' ? view : {};
  const now = typeof v.now === 'number' ? v.now : Date.now();
  const rows = [];
  // 小卡放不下的長標題才在展開卡完整換行顯示，短標題不重複（#1326）
  if (v.active && v.note && String(v.note).length > LONG_NOTE_CHARS) {
    rows.push({ kind: 'title', label: '', text: v.note, title: '' });
  }
  if (v.active && v.primarySince > 0) {
    rows.push({
      kind: 'stat',
      label: '這張已做',
      text: formatDuration(now - v.primarySince),
      title: '開始於 ' + formatTaipeiDateTime(v.primarySince) + ' 台北'
    });
  }
  const items = Array.isArray(v.items) ? v.items : [];
  for (const item of items.slice(1)) {
    // 特助換下一張後，上一張仍會在 10 分鐘心跳視窗內，標成「上一張」避免被當成同時開發。
    const previous = item.ownerHint === 'Oki';
    rows.push({
      kind: 'item',
      label: previous ? '上一張' : (item.ownerHint || '同時'),
      text: formatItemLine(item),
      title: previous ? formatItemLine(item) + '（特助剛換張，這張的心跳還在 10 分鐘視窗內）' : formatItemLine(item)
    });
  }
  rows.push({ kind: 'stat', label: '今天完成', text: (v.doneToday || 0) + ' 張', title: '' });
  for (const done of Array.isArray(v.recentDone) ? v.recentDone : []) {
    const line = done.issue > 0 ? ('#' + done.issue + (done.title ? ' ' + done.title : '')) : done.title;
    rows.push({
      kind: 'done',
      label: done.at > 0 ? formatRelativeTime(done.at, now) : '',
      text: line,
      title: done.at > 0 ? '完成於 ' + formatTaipeiDateTime(done.at) + ' 台北' : ''
    });
  }
  const todo = v.todo && typeof v.todo === 'object' ? v.todo : null;
  if (todo && todo.total > 0) {
    rows.push({ kind: 'stat', label: '待做', text: todo.total + ' 張', title: '依施工順序排列，進行中的不算' });
    for (const next of Array.isArray(todo.next) ? todo.next : []) {
      rows.push({
        kind: 'todo',
        label: next.order ? '順序 ' + next.order : '',
        text: '#' + next.issue + (next.title ? ' ' + next.title : ''),
        title: '#' + next.issue + (next.title ? ' ' + next.title : '')
      });
    }
  }
  if (v.lastBeatAt > 0) {
    rows.push({
      kind: 'stat',
      label: '最後心跳',
      text: formatRelativeTime(v.lastBeatAt, now),
      title: formatTaipeiDateTime(v.lastBeatAt) + ' 台北'
    });
  }
  return rows;
}

export function eventHitsStatusBadge(ev) {
  const t = ev && ev.target;
  if (!t || typeof t.closest !== 'function') return false;
  return !!t.closest('[data-aquarium-status]');
}

/** 點在狀態卡、齒輪、下載、喇叭或浮層上時不要灑飼料。 */
export function eventHitsAquariumChrome(ev) {
  const t = ev && ev.target;
  if (!t || typeof t.closest !== 'function') return false;
  return !!(t.closest('[data-aquarium-status]')
    || t.closest('[data-aquarium-corner]')
    || t.closest('[data-aquarium-gear]')
    || t.closest('[data-aquarium-download]')
    || t.closest('[data-aquarium-speaker]')
    || t.closest('[data-aquarium-overlay]'));
}

export function shouldDropFoodFromEvent(ev) {
  return !eventHitsAquariumChrome(ev);
}

function stopBadgeEvent(ev) {
  if (!ev) return;
  if (typeof ev.stopPropagation === 'function') ev.stopPropagation();
  if (typeof ev.stopImmediatePropagation === 'function') ev.stopImmediatePropagation();
}

function setHidden(el, hidden) {
  if (!el) return;
  if (hidden) el.setAttribute('hidden', '');
  else el.removeAttribute('hidden');
}

/** 用 textContent 更新小卡，避免 XSS。 */
export function renderStatusBadge(root, view, opts) {
  if (!root) return;
  const data = view && typeof view === 'object' ? view : formatStatusBadge(null);
  const expanded = !!(opts && opts.expanded && hasStatusDetails(data));
  root.classList.toggle('is-on', !!data.active);
  root.classList.toggle('is-idle', !data.active);
  root.classList.toggle('is-open', expanded);
  const toggle = root.querySelector('[data-aquarium-status-toggle]')
    || root.querySelector('[data-aquarium-status-btn]');
  const titleEl = root.querySelector('[data-aquarium-status-title]');
  const noteEl = root.querySelector('[data-aquarium-status-note]')
    || root.querySelector('[data-aquarium-status-sub]');
  const listEl = root.querySelector('[data-aquarium-status-list]');
  const panel = root.querySelector('[data-aquarium-status-panel]');
  if (titleEl) titleEl.textContent = data.title;
  if (noteEl) {
    noteEl.textContent = data.note || '';
    // 小卡用「…」截斷，完整標題放 title 提示（#1326）
    if (data.note) noteEl.setAttribute('title', data.note);
    else noteEl.removeAttribute('title');
    setHidden(noteEl, !data.note);
  }
  if (toggle) {
    toggle.setAttribute('aria-label', data.ariaLabel);
    toggle.setAttribute('aria-expanded', expanded ? 'true' : 'false');
    toggle.disabled = false;
  }
  if (panel) setHidden(panel, !expanded);
  if (listEl) {
    listEl.replaceChildren();
    if (expanded) {
      const doc = root.ownerDocument;
      for (const row of statusDetailRows(data)) {
        const li = doc.createElement('li');
        li.className = 'aq-status-item aq-status-row-' + row.kind;
        if (row.title) li.setAttribute('title', row.title);
        if (row.label) {
          const tag = doc.createElement('span');
          tag.className = 'aq-status-owner';
          tag.textContent = row.label;
          li.appendChild(tag);
        }
        const text = doc.createElement('span');
        text.className = 'aq-status-item-text';
        text.textContent = row.text;
        li.appendChild(text);
        listEl.appendChild(li);
      }
    }
    setHidden(listEl, !expanded);
  }
}

async function readPublicStatus(fetchFn) {
  try {
    const res = await fetchFn(STATUS_URL, { cache: 'no-store', headers: { Accept: 'application/json' } });
    if (!res || !res.ok) return null;
    const body = typeof res.json === 'function' ? await res.json() : null;
    if (!body || body.success !== true) return null;
    return body;
  } catch (_err) {
    return null;
  }
}

async function readRoadmap(fetchFn) {
  try {
    const res = await fetchFn(ROADMAP_URL, { headers: { Accept: 'application/json' } });
    if (!res || !res.ok) return null;
    const body = typeof res.json === 'function' ? await res.json() : null;
    return body && body.success === true ? body : null;
  } catch (_err) {
    return null;
  }
}

export function mountAquariumStatus(opts) {
  const doc = (opts && opts.doc) || document;
  const win = (opts && opts.win) || window;
  const root = doc.querySelector('[data-aquarium-status]');
  if (!root) return null;
  const fetchFn = (opts && opts.fetchFn) || (win.fetch ? win.fetch.bind(win) : null);
  const intervalMs = Number(opts && opts.intervalMs) > 0 ? Number(opts.intervalMs) : STATUS_POLL_MS;
  const nowFn = (opts && typeof opts.nowFn === 'function') ? opts.nowFn : () => Date.now();
  const randomFn = (opts && typeof opts.randomFn === 'function') ? opts.randomFn : Math.random;
  const ImageCtor = (opts && opts.ImageCtor) || (win && win.Image) || null;
  let view = formatStatusBadge(null, nowFn());
  let expanded = false;
  let timer = 0;
  let portraitTimer = 0;
  let closed = false;
  let portraitKey = randomPortraitKey(randomFn);
  let nextPortraitAt = 0;
  let doneUntil = 0;
  let manualKey = '';
  let manualUntil = 0;
  let roadmapDoc = null;
  let todoAt = 0;
  let todoLoading = false;

  async function refreshTodo() {
    if (closed || !fetchFn || todoLoading) return;
    const now = nowFn();
    if (todoAt && now - todoAt < TODO_REFRESH_MS) return;
    todoLoading = true;
    todoAt = now;
    try {
      const doc = await readRoadmap(fetchFn);
      if (closed) return;
      if (doc) {
        roadmapDoc = doc;
        view.todo = todoFromRoadmap(roadmapDoc, (view.items || []).map((i) => i.issue));
        paint();
      }
    } finally {
      todoLoading = false;
    }
  }

  const firstAvatar = root.querySelector('[data-aquarium-avatar]');
  const cacheQuery = cacheQueryFromSrc(
    (firstAvatar && firstAvatar.getAttribute && firstAvatar.getAttribute('src'))
      || (firstAvatar && firstAvatar.src)
      || ''
  );
  preloadOkiPoses(cacheQuery, ImageCtor);

  function currentKey() {
    return resolveOkiPoseKey({
      active: !!(view && view.active),
      doneUntil,
      completedRecently: !!(view && view.recentlyDone),
      portraitKey,
      manualKey,
      manualUntil,
      now: nowFn()
    });
  }

  function clearPortraitTimer() {
    if (portraitTimer && win && typeof win.clearTimeout === 'function') win.clearTimeout(portraitTimer);
    portraitTimer = 0;
  }

  function schedulePortraitCycle() {
    clearPortraitTimer();
    if (closed || !win || typeof win.setTimeout !== 'function') return;
    const now = nowFn();
    if (manualKey && now < manualUntil) {
      portraitTimer = win.setTimeout(() => {
        manualKey = '';
        manualUntil = 0;
        paint();
      }, Math.max(0, manualUntil - now));
      return;
    }
    if (currentKey() === 'done' && doneUntil > now) {
      portraitTimer = win.setTimeout(() => { paint(); }, Math.max(0, doneUntil - now));
      return;
    }
    if (prefersReducedMotion(win)) return;
    if (!nextPortraitAt || nextPortraitAt <= now) nextPortraitAt = now + OKI_PORTRAIT_CYCLE_MS;
    portraitTimer = win.setTimeout(() => {
      portraitKey = nextPortraitKey(portraitKey);
      nextPortraitAt = nowFn() + OKI_PORTRAIT_CYCLE_MS;
      paint();
    }, Math.max(0, nextPortraitAt - now));
  }

  function paint() {
    renderStatusBadge(root, view, { expanded });
    applyOkiPose(root, currentKey(), cacheQuery, {
      animate: !prefersReducedMotion(win),
      win
    });
    schedulePortraitCycle();
  }

  function onToggle(ev) {
    stopBadgeEvent(ev);
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    if (!hasStatusDetails(view)) {
      expanded = false;
      paint();
      return;
    }
    expanded = !expanded;
    paint();
    if (expanded) refreshTodo();
  }

  function onAvatarClick(ev) {
    stopBadgeEvent(ev);
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    const now = nowFn();
    portraitKey = nextPortraitKey(portraitKey);
    nextPortraitAt = now + OKI_PORTRAIT_CYCLE_MS;
    manualKey = portraitKey;
    manualUntil = now + OKI_MANUAL_HOLD_MS;
    paint();
  }

  function onInside(ev) {
    stopBadgeEvent(ev);
  }

  function onOutside(ev) {
    if (!expanded) return;
    if (eventHitsStatusBadge(ev)) return;
    expanded = false;
    paint();
  }

  root.addEventListener('pointerdown', onInside);
  root.addEventListener('click', onInside);
  const toggle = root.querySelector('[data-aquarium-status-toggle]')
    || root.querySelector('[data-aquarium-status-btn]');
  if (toggle) toggle.addEventListener('click', onToggle);
  const avatars = avatarImages(root);
  for (const img of avatars) {
    if (img && typeof img.addEventListener === 'function') {
      img.addEventListener('click', onAvatarClick);
    }
  }
  if (win && typeof win.addEventListener === 'function') {
    win.addEventListener('pointerdown', onOutside);
  }
  paint();

  async function refresh() {
    if (closed || !fetchFn) return view;
    const body = await readPublicStatus(fetchFn);
    if (closed) return view;
    if (body) {
      const wasActive = !!(view && view.active);
      view = formatStatusBadge(body, nowFn());
      // 進行中那幾張不算待做（狀態輪詢比待做清單更新得快，所以每次用最新 items 重算）
      if (roadmapDoc) view.todo = todoFromRoadmap(roadmapDoc, (view.items || []).map((i) => i.issue));
      if (!hasStatusDetails(view)) expanded = false;
      const now = nowFn();
      if (wasActive && !view.active) {
        doneUntil = Math.max(doneUntil, now + OKI_DONE_BURST_MS);
      }
      if (view.lastCompletedAt) {
        doneUntil = Math.max(doneUntil, view.lastCompletedAt + OKI_DONE_BURST_MS);
      }
      paint();
    }
    return view;
  }

  refresh();
  if (win && typeof win.setInterval === 'function') {
    timer = win.setInterval(refresh, intervalMs);
  }

  return {
    refresh,
    getView: () => view,
    isExpanded: () => expanded,
    getPoseKey: () => currentKey(),
    destroy() {
      this.stop();
    },
    stop() {
      closed = true;
      clearPortraitTimer();
      if (timer && win && typeof win.clearInterval === 'function') win.clearInterval(timer);
      timer = 0;
      root.removeEventListener('pointerdown', onInside);
      root.removeEventListener('click', onInside);
      if (toggle) toggle.removeEventListener('click', onToggle);
      for (const img of avatars) {
        if (img && typeof img.removeEventListener === 'function') {
          img.removeEventListener('click', onAvatarClick);
        }
      }
      if (win && typeof win.removeEventListener === 'function') {
        win.removeEventListener('pointerdown', onOutside);
      }
    }
  };
}
