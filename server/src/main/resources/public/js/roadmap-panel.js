// 施工進度分頁：即時 GitHub Issues 清單。不依賴 Three.js。

import {
  applyGithubSourceLabel,
  createGithubLink,
  parseRoadmapSearchQuery
} from './dev-machines-format.js';

function finiteCount(value) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? n : 0;
}

function updatedMs(issue) {
  if (!issue) return 0;
  const raw = issue.updatedAt != null ? issue.updatedAt : issue.updated_at;
  const n = Number(raw);
  if (Number.isFinite(n) && n > 0) return n;
  const parsed = Date.parse(String(raw == null ? '' : raw));
  return Number.isFinite(parsed) ? parsed : 0;
}

/** closed / in_progress / queued */
export function issueProgress(issue) {
  if (!issue) return 'queued';
  if (issue.state === 'closed' || issue.status === 'closed') return 'closed';
  if (issue.status === 'in_progress' || issue.active === true) return 'in_progress';
  return 'queued';
}

export function countRoadmapIssues(doc) {
  const issues = doc && Array.isArray(doc.issues) ? doc.issues : [];
  if (issues.length) {
    let inProgress = 0;
    let queued = 0;
    let closed = 0;
    issues.forEach((issue) => {
      const progress = issueProgress(issue);
      if (progress === 'in_progress') inProgress += 1;
      else if (progress === 'closed') closed += 1;
      else queued += 1;
    });
    return { inProgress, queued, closed };
  }
  if (doc && (doc.inProgressCount != null || doc.queuedCount != null)) {
    return {
      inProgress: finiteCount(doc.inProgressCount),
      queued: finiteCount(doc.queuedCount),
      closed: finiteCount(doc.closedCount)
    };
  }
  return {
    inProgress: 0,
    queued: finiteCount(doc && doc.openCount),
    closed: finiteCount(doc && doc.closedCount)
  };
}

export function summaryCopy(doc) {
  const counts = countRoadmapIssues(doc);
  return '進行中 ' + counts.inProgress + ' 張 · 待開發 ' + counts.queued + ' 張 · 近期已完成 ' + counts.closed + ' 張';
}

/** #1443 窄螢幕摘要：一行小字，不含「張」。timeLabel 是台北時分，例如 05:43。 */
export function compactSummaryCopy(doc, timeLabel) {
  const counts = countRoadmapIssues(doc);
  let line = '進行中 ' + counts.inProgress + '・待開發 ' + counts.queued + '・近期完成 ' + counts.closed;
  const clock = timeLabel == null ? '' : String(timeLabel).trim();
  if (clock) {
    line += '・' + clock + ' 更新';
  }
  return line;
}

export function defaultRoadmapFilter(doc) {
  const counts = countRoadmapIssues(doc);
  if (counts.inProgress > 0) return 'in_progress';
  if (counts.queued > 0) return 'queued';
  if (counts.closed > 0) return 'closed';
  return 'all';
}

export function sortRoadmapIssues(issues) {
  const list = Array.isArray(issues) ? issues.slice() : [];
  const rank = { in_progress: 0, queued: 1, closed: 2 };
  list.sort((a, b) => {
    const ra = rank[issueProgress(a)] ?? 3;
    const rb = rank[issueProgress(b)] ?? 3;
    if (ra !== rb) return ra - rb;
    return updatedMs(b) - updatedMs(a);
  });
  return list;
}

/** #1322 排序方式：編號新→舊（預設）、編號舊→新、最近更新、施工順序。 */
export const ROADMAP_SORTS = [
  { id: 'newest', label: '編號新→舊' },
  { id: 'oldest', label: '編號舊→新' },
  { id: 'updated', label: '最近更新' },
  { id: 'build', label: '施工順序' }
];
export const ROADMAP_SORT_KEY = 'punchclock.roadmap.sort';

export function normalizeRoadmapSort(mode) {
  return ROADMAP_SORTS.some((s) => s.id === mode) ? mode : 'newest';
}

function issueNumber(issue) {
  const n = Number(issue && issue.number);
  return Number.isFinite(n) ? n : 0;
}

/** 施工順序：GitHub label「順序:N」的 N；沒有回 null。 */
export function issueBuildOrder(issue) {
  const n = Number(issue && issue.order);
  return Number.isFinite(n) && n > 0 ? n : null;
}

const PROGRESS_RANK = { in_progress: 0, queued: 1, closed: 2 };

/**
 * 「全部」篩選時仍分組：進行中 → 待開發 → 已完成；組內依選的方式排。
 * 施工順序：組內依「順序:N」由小到大，沒有順序的排最後、再依編號由小到大。
 */
export function sortRoadmapIssuesBy(issues, mode) {
  const list = Array.isArray(issues) ? issues.filter(Boolean) : [];
  const want = normalizeRoadmapSort(mode);
  const within = {
    newest: (a, b) => issueNumber(b) - issueNumber(a),
    oldest: (a, b) => issueNumber(a) - issueNumber(b),
    updated: (a, b) => (updatedMs(b) - updatedMs(a)) || (issueNumber(b) - issueNumber(a)),
    build: (a, b) => {
      const oa = issueBuildOrder(a);
      const ob = issueBuildOrder(b);
      if (oa !== ob) {
        if (oa == null) return 1;
        if (ob == null) return -1;
        return oa - ob;
      }
      return issueNumber(a) - issueNumber(b);
    }
  }[want];
  list.sort((a, b) => {
    const ra = PROGRESS_RANK[issueProgress(a)] ?? 3;
    const rb = PROGRESS_RANK[issueProgress(b)] ?? 3;
    return (ra - rb) || within(a, b);
  });
  return list;
}

export function loadRoadmapSort(storage) {
  try {
    return normalizeRoadmapSort(storage && storage.getItem(ROADMAP_SORT_KEY));
  } catch (e) {
    return 'newest';
  }
}

export function saveRoadmapSort(storage, mode) {
  try {
    if (storage) storage.setItem(ROADMAP_SORT_KEY, normalizeRoadmapSort(mode));
  } catch (e) {
    /* 私密模式存不了就算了 */
  }
}

export function normalizeRoadmapFilter(filter) {
  if (filter === 'closed' || filter === 'all' || filter === 'queued' || filter === 'in_progress' || filter === 'open') {
    return filter;
  }
  return 'in_progress';
}

export function issueMatchesSearch(query, issue) {
  if (!query || query.kind === 'none') return true;
  if (!issue) return false;
  const number = issue.number != null ? Number(issue.number) : null;
  const title = (issue.title == null ? '' : String(issue.title)).toLowerCase();
  if (query.kind === 'issue' || query.kind === 'pr') {
    return number === query.n;
  }
  if (query.kind === 'text') {
    const needle = query.text;
    if (!needle) return true;
    if (title.includes(needle)) return true;
    if (number != null && String(number).includes(needle.replace(/^#/, ''))) return true;
    if (number != null && ('#' + number).includes(needle)) return true;
    return false;
  }
  return false;
}

export function filterIssues(issues, filter, query) {
  const list = Array.isArray(issues) ? issues : [];
  const want = normalizeRoadmapFilter(filter);
  return list.filter((issue) => {
    if (!issue) return false;
    const progress = issueProgress(issue);
    if (want === 'in_progress' && progress !== 'in_progress') return false;
    if (want === 'queued' && progress !== 'queued') return false;
    if (want === 'closed' && progress !== 'closed') return false;
    if (want === 'open' && progress === 'closed') return false;
    return issueMatchesSearch(query, issue);
  });
}

export const ROADMAP_PAGE_SIZE = 10;
export const ROADMAP_MOBILE_PAGE_SIZE = 5;
export const ROADMAP_MOBILE_MAX_WIDTH = 640;

export function roadmapPageSize(win) {
  const w = win || globalThis;
  if (w && typeof w.matchMedia === 'function') {
    try {
      if (w.matchMedia('(max-width: ' + ROADMAP_MOBILE_MAX_WIDTH + 'px)').matches) {
        return ROADMAP_MOBILE_PAGE_SIZE;
      }
      return ROADMAP_PAGE_SIZE;
    } catch (err) {
      // 忽略不相容的 matchMedia
    }
  }
  const width = w && typeof w.innerWidth === 'number' ? w.innerWidth : 0;
  if (width > 0 && width <= ROADMAP_MOBILE_MAX_WIDTH) return ROADMAP_MOBILE_PAGE_SIZE;
  return ROADMAP_PAGE_SIZE;
}

function positiveInt(value, fallback) {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return fallback;
  return Math.floor(n);
}

/** 總頁數：0 筆為 0 頁，其餘無條件進位。 */
export function roadmapPageCount(total, pageSize) {
  const size = positiveInt(pageSize, ROADMAP_PAGE_SIZE);
  const n = Number(total);
  const safe = Number.isFinite(n) && n > 0 ? n : 0;
  return Math.ceil(safe / size);
}

export function clampRoadmapPage(page, totalPages) {
  const pages = Number(totalPages);
  const safePages = Number.isFinite(pages) && pages > 0 ? Math.floor(pages) : 0;
  if (safePages <= 0) return 1;
  const p = Number(page);
  const safe = Number.isFinite(p) && p >= 1 ? Math.floor(p) : 1;
  return Math.min(safe, safePages);
}

export function sliceRoadmapPage(items, page, pageSize) {
  const list = Array.isArray(items) ? items : [];
  const size = positiveInt(pageSize, ROADMAP_PAGE_SIZE);
  const total = list.length;
  const totalPages = roadmapPageCount(total, size);
  const current = clampRoadmapPage(page, totalPages);
  const start = totalPages === 0 ? 0 : (current - 1) * size;
  return {
    items: list.slice(start, start + size),
    page: current,
    pageSize: size,
    total,
    totalPages,
    hasPrev: current > 1,
    hasNext: totalPages > 0 && current < totalPages
  };
}

export function roadmapPagerLabel(page, totalPages) {
  const pages = Number(totalPages);
  const safePages = Number.isFinite(pages) && pages > 0 ? Math.floor(pages) : 0;
  const current = clampRoadmapPage(page, safePages);
  return '第 ' + current + ' / ' + Math.max(safePages, 1) + ' 頁';
}

export function roadmapScrollBehavior(win) {
  const w = win || globalThis;
  if (w && w.navigator && w.navigator.webdriver) return 'auto';
  if (w && typeof w.matchMedia === 'function') {
    try {
      if (w.matchMedia('(prefers-reduced-motion: reduce)').matches) return 'auto';
    } catch (err) {
      // 忽略不相容的 matchMedia
    }
  }
  return 'smooth';
}

export function scrollRoadmapToTop(el, win) {
  if (!el || typeof el.scrollIntoView !== 'function') return;
  el.scrollIntoView({
    block: 'start',
    inline: 'nearest',
    behavior: roadmapScrollBehavior(win)
  });
}

/** 台北時間（Asia/Taipei），接受毫秒或 ISO 字串，附「台北」標籤。 */
export function formatTaipeiTime(value) {
  if (value == null || value === '') return '';
  let n = Number(value);
  if (!Number.isFinite(n) || n <= 0) {
    const parsed = Date.parse(String(value));
    if (!Number.isFinite(parsed)) return '';
    n = parsed;
  }
  const d = new Date(n);
  const parts = new Intl.DateTimeFormat('zh-TW', {
    timeZone: 'Asia/Taipei',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false
  }).formatToParts(d);
  const get = (type) => {
    const hit = parts.find((p) => p.type === type);
    return hit ? hit.value : '';
  };
  return get('year') + '/' + get('month') + '/' + get('day') + ' ' + get('hour') + ':' + get('minute') + ' 台北';
}

/** 台北時區的時:分，給窄螢幕摘要用。 */
export function formatTaipeiClock(value) {
  const full = formatTaipeiTime(value);
  const hit = full.match(/(\d{2}:\d{2})/);
  return hit ? hit[1] : '';
}

export function emptyDevStatusMessage(data) {
  if (!data) return '暫時讀不到開發進度';
  if (data.message) return String(data.message);
  if (data.stale) return '顯示的是上次讀到的開發進度';
  return '';
}

function clipDevText(text, maxLen) {
  const s = text == null ? '' : String(text);
  if (s.length <= maxLen) return s;
  return s.slice(0, Math.max(1, maxLen - 1)) + '…';
}

/** 研發樓螢幕單行排版：pair 後的中日文標題按字元截斷，不在空白處整段砍掉。 */
export function fitCanvasLine(ctx, text, maxW) {
  if (!text || !ctx || typeof ctx.measureText !== 'function') return text || '';
  if (ctx.measureText(text).width <= maxW) return text;
  const ell = '…';
  const headMatch = /^(.*[：:]\s*(?:i\d+|p\d+|\([^)]*\))[^\s]*\s*)/.exec(text);
  const minKeep = headMatch ? headMatch[1].length : 0;
  let fit = text.length;
  while (fit > minKeep && ctx.measureText(text.slice(0, fit) + ell).width > maxW) fit -= 1;
  if (fit < 1) return ell;
  let cut = fit;
  if (fit < text.length) {
    const chunk = text.slice(0, fit);
    const sp = chunk.lastIndexOf(' ');
    const keepHead = sp > minKeep && ctx.measureText(text.slice(0, sp) + ell).width <= maxW;
    if (keepHead) cut = sp;
  }
  return text.slice(0, cut) + ell;
}

function devFocusLine(label, item) {
  if (!item) return label + '：目前沒有';
  const pair = item.pair || '';
  const title = clipDevText(item.title || '', 16);
  const status = item.status ? '（' + item.status + '）' : '';
  const head = pair ? pair + ' ' : '';
  return label + '：' + head + title + status;
}

function normalizeCurrentList(raw) {
  if (Array.isArray(raw)) {
    return raw.filter((row) => row && (row.pair || row.title || row.issue));
  }
  if (raw && (raw.pair || raw.title || raw.issue)) {
    return [raw];
  }
  return [];
}

/** 研發樓室內螢幕用的純文字行（Canvas 繪製，不含 DOM）。 */
export function formatLabDevScreenLines(data, opts) {
  const maxQueue = (opts && opts.maxQueue) || 3;
  const detailHint = '詳細進度請到主島施工告示牌';
  if (!data || data.success === false) {
    const msg = emptyDevStatusMessage(data) || '開發進度暫時讀不到';
    return ['【開發進度】', '', msg, '', detailHint];
  }
  const now = data.now || {};
  const currentList = normalizeCurrentList(now.current);
  const hasCurrent = currentList.length > 0;
  const hasNext = !!(now.next && (now.next.pair || now.next.title));
  const queue = Array.isArray(now.queue) ? now.queue : [];
  const hasQueue = queue.some((entry) => entry && (entry.pair || entry.title));
  const stats = data.stats || {};
  if (!hasCurrent && !hasNext && !hasQueue) {
    const msg = emptyDevStatusMessage(data) || '開發進度暫時讀不到';
    return ['【開發進度】', '', msg, '', detailHint];
  }
  const lines = [];
  const staleNote = data.stale ? '（快取）' : '';
  lines.push('【開發進度】' + staleNote);
  lines.push('');
  if (hasCurrent) {
    lines.push('現在在做：');
    currentList.forEach((item) => {
      const pair = item.pair ? item.pair + ' ' : '';
      const title = clipDevText(item.title || '', 16);
      const status = item.status ? '（' + item.status + '）' : '';
      lines.push('  ' + pair + title + status);
    });
  } else {
    lines.push('現在在做：目前沒有');
  }
  lines.push(devFocusLine('下一張', now.next));
  lines.push('');
  lines.push('排隊：');
  if (!hasQueue) {
    lines.push('  尚無排隊標籤');
  } else {
    const slice = queue.slice(0, maxQueue);
    for (let i = 0; i < slice.length; i++) {
      const entry = slice[i] || {};
      const order = entry.order != null ? entry.order + '. ' : '';
      const pair = entry.pair || '';
      const title = clipDevText(entry.title || '', 12);
      const status = entry.status ? ' · ' + entry.status : '';
      lines.push('  ' + order + pair + ' ' + title + status);
    }
    if (queue.length > maxQueue) {
      lines.push('  …還有 ' + (queue.length - maxQueue) + ' 項');
    }
  }
  if (stats.mergedThisWeek != null || stats.openIssues != null) {
    lines.push('');
    const merged = stats.mergedThisWeek != null ? stats.mergedThisWeek : 0;
    const open = stats.openIssues != null ? stats.openIssues : 0;
    lines.push('本週合併 ' + merged + ' · 未關 issue ' + open);
  }
  lines.push('');
  lines.push(detailHint);
  return lines;
}

function textEl(doc, tag, className, text) {
  const el = doc.createElement(tag);
  if (className) el.className = className;
  el.textContent = text == null ? '' : String(text);
  return el;
}

function statusLabel(issue) {
  const progress = issueProgress(typeof issue === 'string' ? { state: issue, status: issue } : issue);
  if (progress === 'closed') return '已完成';
  if (progress === 'in_progress') return '進行中';
  return '待開發';
}

function emptyFilterMessage(filter, query) {
  if (query && query.kind && query.kind !== 'none') return '找不到';
  if (filter === 'in_progress') return '目前沒有正在開發中的項目';
  if (filter === 'queued') return '目前沒有待開發的項目';
  if (filter === 'closed') return '目前沒有已完成的項目';
  return '目前沒有 Issues';
}

export function createRoadmapController(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const hooks = Object.assign({}, (opts && opts.hooks) || {});
  if (typeof hooks.onChange !== 'function' && opts && typeof opts.onChange === 'function') {
    hooks.onChange = opts.onChange;
  }
  const root = doc && doc.getElementById ? doc.getElementById('roadmapBoard') : null;
  const headline = root && root.querySelector('[data-roadmap-headline]');
  const updatedEl = root && root.querySelector('[data-roadmap-updated]');
  const compactEl = root && root.querySelector('[data-roadmap-compact-summary]');
  const listEl = root && root.querySelector('[data-roadmap-list]');
  const noteEl = root && root.querySelector('[data-roadmap-note]');
  const sourceEl = root && root.querySelector('[data-roadmap-source]');
  const searchInput = root && root.querySelector('[data-roadmap-search]');
  const searchClear = root && root.querySelector('[data-roadmap-search-clear]');
  const searchEmpty = root && root.querySelector('[data-roadmap-search-empty]');
  const filterBtns = root && root.querySelectorAll
    ? Array.from(root.querySelectorAll('[data-roadmap-filter]'))
    : [];
  const pagerEl = root && root.querySelector('[data-roadmap-pager]');
  const pageStatus = root && root.querySelector('[data-roadmap-page-status]');
  const prevBtn = root && root.querySelector('[data-roadmap-page="prev"]');
  const nextBtn = root && root.querySelector('[data-roadmap-page="next"]');
  const win = (opts && opts.win) || globalThis;
  const sortSelect = root && root.querySelector('[data-roadmap-sort]');
  const storage = (opts && 'storage' in opts) ? opts.storage : (win && win.localStorage);
  let sortMode = loadRoadmapSort(storage);
  if (sortSelect) sortSelect.value = sortMode;
  let latest = null;
  let searchRaw = '';
  let filter = null;
  let userFilter = false;
  let page = 1;

  function activeFilter() {
    return filter || 'in_progress';
  }

  function currentPageSize() {
    return roadmapPageSize(win);
  }

  function searchQuery() {
    return parseRoadmapSearchQuery(searchRaw);
  }

  function updateSearchChrome() {
    const active = searchRaw.trim().length > 0;
    if (searchClear) searchClear.hidden = !active;
  }

  function updateFilterChrome() {
    const current = activeFilter();
    filterBtns.forEach((btn) => {
      const on = btn.getAttribute('data-roadmap-filter') === current;
      btn.classList.toggle('is-active', on);
      btn.setAttribute('aria-pressed', on ? 'true' : 'false');
    });
  }

  function updatePager(slice) {
    if (pagerEl) pagerEl.hidden = !(slice && slice.totalPages > 1);
    if (pageStatus) {
      pageStatus.textContent = slice ? roadmapPagerLabel(slice.page, slice.totalPages) : '';
    }
    if (prevBtn) {
      const on = !!(slice && slice.hasPrev);
      prevBtn.disabled = !on;
      prevBtn.setAttribute('aria-disabled', on ? 'false' : 'true');
    }
    if (nextBtn) {
      const on = !!(slice && slice.hasNext);
      nextBtn.disabled = !on;
      nextBtn.setAttribute('aria-disabled', on ? 'false' : 'true');
    }
  }

  function visibleIssues() {
    const sorted = sortRoadmapIssuesBy((latest && latest.issues) || [], sortMode);
    return filterIssues(sorted, activeFilter(), searchQuery());
  }

  function goToPage(nextPage) {
    const sliced = sliceRoadmapPage(visibleIssues(), nextPage, currentPageSize());
    if (sliced.page === page) return;
    page = sliced.page;
    if (latest) apply(latest);
    scrollRoadmapToTop(listEl || root, win);
  }

  function apply(data) {
    latest = data || null;
    if (!userFilter) {
      filter = defaultRoadmapFilter(latest);
    } else {
      filter = normalizeRoadmapFilter(filter);
    }
    const copy = summaryCopy(latest);
    if (headline) headline.textContent = copy;
    const stamp = latest && (latest.fetchedAt || latest.updatedAt);
    if (updatedEl) {
      const label = formatTaipeiTime(stamp);
      updatedEl.textContent = label ? ('更新於 ' + label) : '';
    }
    if (compactEl) {
      compactEl.textContent = compactSummaryCopy(latest, formatTaipeiClock(stamp));
    }
    if (noteEl) {
      if (latest && latest.message && (!latest.issues || !latest.issues.length)) {
        noteEl.textContent = latest.message;
      } else if (latest && latest.stale) {
        noteEl.textContent = '顯示的是上次讀到的進度';
      } else {
        noteEl.textContent = '';
      }
    }
    if (sourceEl) {
      const href = latest && latest.source
        ? latest.source
        : 'https://github.com/p4774756/PunchClock/issues';
      applyGithubSourceLabel(doc, sourceEl, href, true);
      sourceEl.textContent = '資料來源：GitHub Issues';
    }
    const query = searchQuery();
    const visible = visibleIssues();
    const sliced = sliceRoadmapPage(visible, page, currentPageSize());
    page = sliced.page;
    updateFilterChrome();
    updatePager(sliced);
    if (listEl) {
      while (listEl.firstChild) listEl.removeChild(listEl.firstChild);
      sliced.items.forEach((issue) => {
        const href = issue.htmlUrl || ('https://github.com/p4774756/PunchClock/issues/' + issue.number);
        const card = createGithubLink(doc, {
          className: 'roadmap-issue',
          href: href,
          text: '',
          canLink: true
        });
        card.setAttribute('target', '_blank');
        card.setAttribute('rel', 'noopener noreferrer');
        const top = doc.createElement('div');
        top.className = 'roadmap-issue-top';
        top.appendChild(textEl(doc, 'span', 'roadmap-issue-num', '#' + issue.number));
        const progress = issueProgress(issue);
        const badge = textEl(doc, 'span', 'roadmap-badge is-' + progress, statusLabel(issue));
        top.appendChild(badge);
        card.appendChild(top);
        card.appendChild(textEl(doc, 'div', 'roadmap-issue-title', issue.title || ''));
        const order = issueBuildOrder(issue);
        if (order != null && progress !== 'closed') {
          card.appendChild(textEl(doc, 'div', 'roadmap-issue-order', '第 ' + order + ' 順位'));
        }
        const when = formatTaipeiTime(issue.updatedAt);
        if (when) {
          card.appendChild(textEl(doc, 'div', 'roadmap-issue-time', '更新於 ' + when));
        }
        listEl.appendChild(card);
      });
    }
    if (searchEmpty) {
      const noHits = visible.length === 0;
      searchEmpty.hidden = !noHits;
      searchEmpty.textContent = noHits ? emptyFilterMessage(activeFilter(), query) : '';
    }
    if (typeof hooks.onData === 'function') hooks.onData(latest, copy);
  }

  if (searchInput) {
    searchInput.addEventListener('input', () => {
      searchRaw = searchInput.value || '';
      page = 1;
      updateSearchChrome();
      if (latest) apply(latest);
    });
  }
  if (searchClear) {
    searchClear.addEventListener('click', () => {
      searchRaw = '';
      page = 1;
      if (searchInput) searchInput.value = '';
      updateSearchChrome();
      if (searchEmpty) searchEmpty.hidden = true;
      if (latest) apply(latest);
      if (searchInput && typeof searchInput.focus === 'function') searchInput.focus();
    });
  }
  filterBtns.forEach((btn) => {
    btn.addEventListener('click', () => {
      const next = btn.getAttribute('data-roadmap-filter') || 'in_progress';
      filter = normalizeRoadmapFilter(next);
      userFilter = true;
      page = 1;
      updateFilterChrome();
      if (latest) apply(latest);
    });
  });
  if (sortSelect) {
    sortSelect.addEventListener('change', () => {
      sortMode = normalizeRoadmapSort(sortSelect.value);
      saveRoadmapSort(storage, sortMode);
      page = 1;
      if (latest) apply(latest);
    });
  }
  if (win && typeof win.addEventListener === 'function') {
    win.addEventListener('resize', () => {
      if (latest) apply(latest);
    });
  }
  if (prevBtn) {
    prevBtn.addEventListener('click', () => { goToPage(page - 1); });
  }
  if (nextBtn) {
    nextBtn.addEventListener('click', () => { goToPage(page + 1); });
  }
  updateSearchChrome();
  updateFilterChrome();

  function currentTab() {
    const chrome = win && win.PunchclockConsoleChrome;
    if (chrome && typeof chrome.currentTab === 'function') return chrome.currentTab();
    return '';
  }

  function switchTab(tabId) {
    const chrome = win && win.PunchclockConsoleChrome;
    if (chrome && typeof chrome.switchTab === 'function') {
      chrome.switchTab(tabId);
      return;
    }
    if (typeof hooks.onChange === 'function') hooks.onChange({ open: tabId === 'roadmap' });
  }

  function refresh() {
    const fetchFn = (opts && opts.fetch) || (globalThis.fetch ? globalThis.fetch.bind(globalThis) : null);
    if (!fetchFn) return;
    fetchFn('/api/roadmap').then((res) => res.json()).then((body) => {
      apply(body);
    }).catch(() => {
      apply({ success: false, issues: [], openCount: 0, closedCount: 0, message: '暫時讀不到施工進度', stale: false });
    });
  }

  return {
    root,
    open() { switchTab('roadmap'); refresh(); },
    close() { switchTab('devices'); },
    isOpen() { return currentTab() === 'roadmap'; },
    refresh: refresh,
    apply: apply,
    sortMode() { return sortMode; }
  };
}
