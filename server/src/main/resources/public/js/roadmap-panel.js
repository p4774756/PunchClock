// 施工進度分頁：即時 GitHub Issues 清單。不依賴 Three.js。

import {
  applyGithubSourceLabel,
  createGithubLink,
  parseRoadmapSearchQuery
} from './dev-machines-format.js';

export function summaryCopy(doc) {
  const open = doc && doc.openCount != null ? Number(doc.openCount) : 0;
  const closed = doc && doc.closedCount != null ? Number(doc.closedCount) : 0;
  const openSafe = Number.isFinite(open) ? open : 0;
  const closedSafe = Number.isFinite(closed) ? closed : 0;
  return '進行中 ' + openSafe + ' 張 · 近期已完成 ' + closedSafe + ' 張';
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
  const want = filter === 'closed' || filter === 'all' ? filter : 'open';
  return list.filter((issue) => {
    if (!issue) return false;
    const state = issue.state === 'closed' ? 'closed' : 'open';
    if (want !== 'all' && state !== want) return false;
    return issueMatchesSearch(query, issue);
  });
}

export const ROADMAP_PAGE_SIZE = 10;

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

function statusLabel(state) {
  return state === 'closed' ? '已完成' : '進行中';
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
  let latest = null;
  let searchRaw = '';
  let filter = 'open';
  let page = 1;

  function searchQuery() {
    return parseRoadmapSearchQuery(searchRaw);
  }

  function updateSearchChrome() {
    const active = searchRaw.trim().length > 0;
    if (searchClear) searchClear.hidden = !active;
  }

  function updateFilterChrome() {
    filterBtns.forEach((btn) => {
      const on = btn.getAttribute('data-roadmap-filter') === filter;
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

  function goToPage(nextPage) {
    const visible = filterIssues((latest && latest.issues) || [], filter, searchQuery());
    const sliced = sliceRoadmapPage(visible, nextPage);
    if (sliced.page === page) return;
    page = sliced.page;
    if (latest) apply(latest);
    scrollRoadmapToTop(listEl || root, win);
  }

  function apply(data) {
    latest = data || null;
    const copy = summaryCopy(latest);
    if (headline) headline.textContent = copy;
    if (updatedEl) {
      const stamp = latest && (latest.fetchedAt || latest.updatedAt);
      const label = formatTaipeiTime(stamp);
      updatedEl.textContent = label ? ('更新於 ' + label) : '';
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
    const visible = filterIssues((latest && latest.issues) || [], filter, query);
    const sliced = sliceRoadmapPage(visible, page);
    page = sliced.page;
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
        const badge = textEl(doc, 'span', 'roadmap-badge is-' + (issue.state === 'closed' ? 'closed' : 'open'),
          statusLabel(issue.state));
        top.appendChild(badge);
        card.appendChild(top);
        card.appendChild(textEl(doc, 'div', 'roadmap-issue-title', issue.title || ''));
        const when = formatTaipeiTime(issue.updatedAt);
        if (when) {
          card.appendChild(textEl(doc, 'div', 'roadmap-issue-time', '更新於 ' + when));
        }
        listEl.appendChild(card);
      });
    }
    if (searchEmpty) {
      const q = searchQuery();
      const noHits = visible.length === 0 && !!(latest && latest.issues && latest.issues.length);
      searchEmpty.hidden = !noHits;
      searchEmpty.textContent = (q.kind !== 'none' || filter !== 'all') ? '找不到' : '目前沒有 Issues';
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
      const next = btn.getAttribute('data-roadmap-filter') || 'open';
      filter = next === 'closed' || next === 'all' ? next : 'open';
      page = 1;
      updateFilterChrome();
      if (latest) apply(latest);
    });
  });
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
    apply: apply
  };
}
