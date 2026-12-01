/** 水族箱左上角「Oki 上工中」即時狀態小卡（#1209）。
 * 資料來源：公開的 /api/office/public（已含 Oki 親自開發與四聖獸進行中清單，
 * 不含 token／密鑰）。未登入訪客可讀。
 */

export const STATUS_URL = '/api/office/public';
export const STATUS_POLL_MS = 20000;
export const WORKING_LABEL = 'Oki 上工中';
export const IDLE_LABEL = 'Oki 待命中';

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
    return { active: false, note: '', issue: 0, issueUrl: '', items: [], queue: [], since: null, lastNote: '' };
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
export function formatStatusBadge(body) {
  const items = workItemsFromPublic(body && typeof body === 'object' ? body : null);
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
  return {
    active,
    title,
    note,
    count,
    items,
    ariaLabel: aria
  };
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
  const expanded = !!(opts && opts.expanded && data.active && data.items.length);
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
    setHidden(noteEl, !data.note);
  }
  if (toggle) {
    toggle.setAttribute('aria-label', data.ariaLabel);
    toggle.setAttribute('aria-expanded', expanded ? 'true' : 'false');
    toggle.disabled = !data.active;
  }
  if (panel) setHidden(panel, !expanded);
  if (listEl) {
    listEl.replaceChildren();
    if (expanded) {
      for (const item of data.items) {
        const li = root.ownerDocument.createElement('li');
        li.className = 'aq-status-item';
        const line = formatItemLine(item);
        if (item.ownerHint) {
          const tag = root.ownerDocument.createElement('span');
          tag.className = 'aq-status-owner';
          tag.textContent = item.ownerHint;
          li.appendChild(tag);
        }
        const text = root.ownerDocument.createElement('span');
        text.className = 'aq-status-item-text';
        text.textContent = line;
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

export function mountAquariumStatus(opts) {
  const doc = (opts && opts.doc) || document;
  const win = (opts && opts.win) || window;
  const root = doc.querySelector('[data-aquarium-status]');
  if (!root) return null;
  const fetchFn = (opts && opts.fetchFn) || (win.fetch ? win.fetch.bind(win) : null);
  const intervalMs = Number(opts && opts.intervalMs) > 0 ? Number(opts.intervalMs) : STATUS_POLL_MS;
  let view = formatStatusBadge(null);
  let expanded = false;
  let timer = 0;
  let closed = false;

  function paint() {
    renderStatusBadge(root, view, { expanded });
  }

  function onToggle(ev) {
    stopBadgeEvent(ev);
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    if (!view.active) {
      expanded = false;
      paint();
      return;
    }
    expanded = !expanded;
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
  if (win && typeof win.addEventListener === 'function') {
    win.addEventListener('pointerdown', onOutside);
  }
  paint();

  async function refresh() {
    if (closed || !fetchFn) return view;
    const body = await readPublicStatus(fetchFn);
    if (closed) return view;
    if (body) {
      view = formatStatusBadge(body);
      if (!view.active) expanded = false;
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
    destroy() {
      this.stop();
    },
    stop() {
      closed = true;
      if (timer && win && typeof win.clearInterval === 'function') win.clearInterval(timer);
      timer = 0;
      root.removeEventListener('pointerdown', onInside);
      root.removeEventListener('click', onInside);
      if (toggle) toggle.removeEventListener('click', onToggle);
      if (win && typeof win.removeEventListener === 'function') {
        win.removeEventListener('pointerdown', onOutside);
      }
    }
  };
}
