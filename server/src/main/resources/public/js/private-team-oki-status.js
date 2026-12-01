/** Oki 特助自己的工作狀態：小卡文案、面板內容、本機叫出來（不送心跳）。 */

import { OKI_STAFF_HUD_LABEL, OKI_STAFF_IDLE_LABEL, OKI_SUMMON_BUBBLE } from './private-team-oki-staff.js';

export { OKI_STAFF_HUD_LABEL, OKI_STAFF_IDLE_LABEL, OKI_SUMMON_BUBBLE };

export const OKI_STATUS_TITLE = 'Oki 特助・工作狀態';
export const OKI_SUMMON_MS = 2 * 60 * 1000;
export const OKI_IDLE_LINE = '現在沒有在做事，有需要再叫我。';
export const OKI_SUMMON_BTN = '叫 Oki 出來';
export const OKI_DISMISS_BTN = '讓她休息';

const ISSUE_RE = /#(\d+)/;
const CONVENTIONAL_COMMIT_RE = /^(#\d+\s*)?(?:feat|fix|perf|chore|docs|style|refactor|test|build|ci|revert)(\([^)]*\))?:\s*/i;

/** 顯示用：拿掉 conventional commit 前綴（fix(office):、feat: 等），保留開頭的 #N。 */
export function stripConventionalCommitPrefix(text) {
  const raw = String(text == null ? '' : text).trim();
  const m = raw.match(CONVENTIONAL_COMMIT_RE);
  if (!m) return raw;
  return ((m[1] || '') + raw.slice(m[0].length)).trim();
}

export function parseOkiIssueRef(text) {
  const m = String(text == null ? '' : text).match(ISSUE_RE);
  if (!m) return 0;
  const n = Number(m[1]);
  return Number.isInteger(n) && n > 0 ? n : 0;
}

function asPositiveIssue(value) {
  const n = Number(value);
  return Number.isInteger(n) && n > 0 ? n : 0;
}

function normalizeOkiWorkItem(row) {
  if (!row || typeof row !== 'object') return null;
  const issue = asPositiveIssue(row.issue) || parseOkiIssueRef(row.note || row.title || '');
  const note = typeof row.note === 'string' && row.note.trim()
    ? row.note.trim()
    : (typeof row.title === 'string' ? row.title.trim() : '');
  if (!issue && !note) return null;
  return {
    issue,
    issueUrl: typeof row.issueUrl === 'string' ? row.issueUrl : '',
    note,
    title: typeof row.title === 'string' ? row.title : note,
    pr: asPositiveIssue(row.pr),
    prUrl: typeof row.prUrl === 'string' ? row.prUrl : '',
    stage: row.stage != null && row.stage !== '' ? row.stage : null,
    since: typeof row.since === 'string' ? row.since : null
  };
}

/** 進行中列表：優先用 items，沒有就退回單筆 note／issue。 */
export function okiStatusItems(view) {
  const rows = view && Array.isArray(view.items) ? view.items.map(normalizeOkiWorkItem).filter(Boolean) : [];
  const seen = new Set(rows.map((row) => row.issue).filter(Boolean));
  const fallback = normalizeOkiWorkItem(view);
  if (fallback && fallback.issue && !seen.has(fallback.issue)) {
    rows.push(fallback);
  } else if (fallback && !fallback.issue && !rows.length && fallback.note) {
    rows.push(fallback);
  }
  return rows;
}

export function okiStatusQueue(view) {
  const rows = view && Array.isArray(view.queue) ? view.queue.map(normalizeOkiWorkItem).filter(Boolean) : [];
  const busy = new Set(okiStatusItems(view).map((row) => row.issue).filter(Boolean));
  return rows.filter((row) => !row.issue || !busy.has(row.issue));
}

export function formatOkiElapsed(sinceIso, nowMs) {
  if (!sinceIso || !Number.isFinite(nowMs)) return '';
  const t = Date.parse(sinceIso);
  if (!Number.isFinite(t)) return '';
  const mins = Math.max(0, Math.floor((nowMs - t) / 60000));
  if (mins < 1) return '剛開始';
  if (mins < 60) return '已進行 ' + mins + ' 分鐘';
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  return m ? '已進行 ' + h + ' 小時 ' + m + ' 分鐘' : '已進行 ' + h + ' 小時';
}

/** 休息時記住最後一次工作，方便面板顯示。heartbeat 過期後伺服器會給 lastNote。 */
export function rememberOkiWork(cache, view) {
  const next = cache && typeof cache === 'object' ? { ...cache } : { note: '', since: null, issue: 0, issueUrl: '' };
  if (view && view.active) {
    if (view.note) next.note = view.note;
    if (view.since) next.since = view.since;
    const issue = Number(view.issue) > 0 ? Number(view.issue) : parseOkiIssueRef(view.note);
    if (issue > 0) {
      next.issue = issue;
      next.issueUrl = typeof view.issueUrl === 'string' && view.issueUrl ? view.issueUrl : next.issueUrl;
    }
  } else if (view && typeof view.lastNote === 'string' && view.lastNote.trim()) {
    next.note = view.lastNote.trim();
    next.since = typeof view.lastSince === 'string' ? view.lastSince : next.since;
    const issue = Number(view.issue) > 0 ? Number(view.issue) : parseOkiIssueRef(view.lastNote);
    if (issue > 0) {
      next.issue = issue;
      next.issueUrl = typeof view.issueUrl === 'string' && view.issueUrl ? view.issueUrl : next.issueUrl;
    }
  }
  return next;
}

export function okiPillView(view, cache) {
  const items = okiStatusItems(view);
  const queue = okiStatusQueue(view);
  const active = !!(view && view.active);
  const remembered = rememberOkiWork(cache, view);
  const newest = items.length ? items[items.length - 1] : null;
  const note = stripConventionalCommitPrefix(active
    ? ((newest && (newest.note || newest.title)) || view.note || '')
    : (remembered.note || ''));
  let title = active ? OKI_STAFF_HUD_LABEL : OKI_STAFF_IDLE_LABEL;
  if (active && items.length > 1) title = OKI_STAFF_HUD_LABEL + ' · ' + items.length + ' 張';
  else if (active && items.length === 0 && queue.length > 0) title = OKI_STAFF_HUD_LABEL + ' · 排隊 ' + queue.length + ' 張';
  const aria = active
    ? (note ? title + '：' + note : title)
    : (note ? OKI_STAFF_IDLE_LABEL + '：上次 ' + note : OKI_STAFF_IDLE_LABEL);
  return { active, title, sub: note, count: items.length, queued: queue.length, ariaLabel: aria };
}

export function okiStatusView(view, cache, nowMs, summoned) {
  const active = !!(view && view.active);
  const remembered = rememberOkiWork(cache, view);
  const note = active ? (view.note || '') : (remembered.note || '');
  const since = active ? (view.since || null) : (remembered.since || (view && view.lastSince) || null);
  const issue = Number(view && view.issue) > 0
    ? Number(view.issue)
    : (remembered.issue || parseOkiIssueRef(note));
  const issueUrl = (view && typeof view.issueUrl === 'string' && view.issueUrl)
    || remembered.issueUrl
    || '';
  const pr = Number(view && view.pr) > 0 ? Number(view.pr) : 0;
  const prUrl = view && typeof view.prUrl === 'string' ? view.prUrl : '';
  const stage = view && view.stage != null && view.stage !== '' ? view.stage : null;
  const items = okiStatusItems(view).map((row) => ({
    ...row,
    elapsed: formatOkiElapsed(row.since || since, nowMs)
  }));
  const queue = okiStatusQueue(view);
  const count = items.length;
  return {
    active,
    summoned: !active && !!summoned,
    staff: view && (view.staff === 'f' || view.staff === 'g') ? view.staff : 'f',
    statusLabel: active ? (count > 1 ? '上工中 · ' + count + ' 張' : '上工中') : '休息中',
    note,
    since,
    elapsed: formatOkiElapsed(since, nowMs),
    issue,
    issueUrl,
    pr,
    prUrl,
    stage,
    items,
    queue,
    idleLine: OKI_IDLE_LINE
  };
}

function escapeHtml(s) {
  return String(s == null ? '' : s)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function titleWithoutIssuePrefix(note, issue) {
  let title = stripConventionalCommitPrefix(note);
  if (issue > 0) {
    title = title.replace(new RegExp('^#?' + issue + '\\s*'), '').trim();
    title = stripConventionalCommitPrefix(title);
  }
  return title;
}

function issueLinkHtml(issue, issueUrl, note) {
  const label = issue > 0 ? '#' + issue : '';
  const title = titleWithoutIssuePrefix(note, issue) || (issue > 0 ? '' : String(note || ''));
  if (issue > 0 && issueUrl) {
    return '<a class="pt-oki-status-issue" href="' + escapeHtml(issueUrl) + '" target="_blank" rel="noopener noreferrer">'
      + escapeHtml(label) + '</a>'
      + (title ? ' <span class="pt-oki-status-note">' + escapeHtml(title) + '</span>' : '');
  }
  return '<span class="pt-oki-status-note">' + escapeHtml(title || label || '—') + '</span>';
}

function statusPillHtml(kind, label, url) {
  const cls = 'pt-oki-status-pill is-' + kind;
  if (url) {
    return '<a class="' + cls + '" href="' + escapeHtml(url) + '" target="_blank" rel="noopener noreferrer">'
      + escapeHtml(label) + '</a>';
  }
  return '<span class="' + cls + ' is-static">' + escapeHtml(label) + '</span>';
}

function sectionHeadingHtml(label, count, live) {
  let html = '<h3 class="pt-oki-status-h">';
  if (live) html += '<span class="pt-oki-status-live" aria-hidden="true"></span>';
  html += '<span class="pt-oki-status-h-text">' + escapeHtml(label) + '</span>';
  if (count > 1) html += '<span class="pt-oki-status-count">' + escapeHtml(String(count)) + '</span>';
  html += '</h3>';
  return html;
}

function itemTitleHtml(issue, issueUrl, note) {
  const title = titleWithoutIssuePrefix(note, issue);
  if (!title) return '';
  if (issueUrl) {
    return '<a class="pt-oki-status-item-title" href="' + escapeHtml(issueUrl) + '" target="_blank" rel="noopener noreferrer">'
      + escapeHtml(title) + '</a>';
  }
  return '<p class="pt-oki-status-item-title">' + escapeHtml(title) + '</p>';
}

function currentItemHtml(item, index) {
  const row = item && typeof item === 'object' ? item : {};
  const issue = row.issue > 0 ? row.issue : 0;
  const note = row.note || row.title || '';
  const parts = [];
  parts.push('<li class="pt-oki-status-item">');
  parts.push('<div class="pt-oki-status-item-top">');
  parts.push('<div class="pt-oki-status-pills">');
  if (issue > 0) parts.push(statusPillHtml('issue', '#' + issue, row.issueUrl || ''));
  if (row.pr > 0) parts.push(statusPillHtml('pr', 'PR #' + row.pr, row.prUrl || ''));
  parts.push('</div>');
  if (row.elapsed) {
    parts.push('<span class="pt-oki-status-time">' + escapeHtml(row.elapsed) + '</span>');
  }
  parts.push('</div>');
  parts.push(itemTitleHtml(issue, row.issueUrl, note));
  if (row.stage) {
    parts.push('<div class="pt-oki-status-pipeline" data-pt-oki-stage="' + index + '"></div>');
  }
  parts.push('</li>');
  return parts.join('');
}

function queueItemHtml(item) {
  const row = item && typeof item === 'object' ? item : {};
  const issue = row.issue > 0 ? row.issue : 0;
  const note = row.note || row.title || '';
  const parts = [];
  parts.push('<li class="pt-oki-status-item is-queue">');
  parts.push('<div class="pt-oki-status-queue-row">');
  if (issue > 0) parts.push(statusPillHtml('issue', '#' + issue, row.issueUrl || ''));
  parts.push(itemTitleHtml(issue, row.issueUrl, note));
  if (row.pr > 0) parts.push(statusPillHtml('pr', 'PR #' + row.pr, row.prUrl || ''));
  parts.push('</div></li>');
  return parts.join('');
}

export function fillOkiStatusCard(bodyEl, view, opts) {
  if (!bodyEl) return;
  const summoned = !!(view && view.summoned);
  const active = !!(view && view.active);
  const parts = [];
  parts.push('<div class="pt-oki-status-head">');
  parts.push('<p class="pt-oki-status-state' + (active ? ' is-on' : ' is-off') + '">' + escapeHtml(view.statusLabel || (active ? '上工中' : '休息中')) + '</p>');
  const items = view && Array.isArray(view.items) ? view.items : [];
  const queue = view && Array.isArray(view.queue) ? view.queue : [];
  const hideHeadElapsed = (items.length === 1 && !!(items[0] && items[0].elapsed))
    || (items.length === 0 && active && !!view.elapsed);
  if (active && view.elapsed && !hideHeadElapsed) {
    parts.push('<p class="pt-oki-status-elapsed">' + escapeHtml(view.elapsed) + '</p>');
  }
  parts.push('</div>');
  if (active || items.length || queue.length) {
    if (items.length) {
      parts.push('<section class="pt-oki-status-current" aria-label="正在進行">');
      parts.push(sectionHeadingHtml('正在進行', items.length, true));
      parts.push('<ul class="pt-oki-status-list">');
      items.forEach((item, index) => {
        parts.push(currentItemHtml(item, index));
      });
      parts.push('</ul></section>');
    } else if (active) {
      parts.push('<section class="pt-oki-status-current" aria-label="正在進行">');
      parts.push(sectionHeadingHtml('正在進行', 0, true));
      parts.push('<ul class="pt-oki-status-list">');
      parts.push(currentItemHtml({
        issue: view.issue,
        issueUrl: view.issueUrl,
        note: view.note,
        title: view.note,
        pr: view.pr,
        prUrl: view.prUrl,
        stage: view.stage,
        elapsed: view.elapsed
      }, 0));
      parts.push('</ul></section>');
    }
    if (queue.length) {
      parts.push('<section class="pt-oki-status-queue" aria-label="排隊中">');
      parts.push(sectionHeadingHtml('排隊中', queue.length, false));
      parts.push('<ul class="pt-oki-status-list is-queue">');
      queue.forEach((item) => {
        parts.push(queueItemHtml(item));
      });
      parts.push('</ul></section>');
    }
  } else {
    parts.push('<p class="pt-oki-status-idle">' + escapeHtml(view.idleLine || OKI_IDLE_LINE) + '</p>');
    if (view.note) {
      parts.push('<p class="pt-oki-status-last">上次：' + issueLinkHtml(view.issue, view.issueUrl, view.note) + '</p>');
    }
    parts.push('<div class="pt-oki-status-actions">');
    if (summoned) {
      parts.push('<button type="button" class="pt-oki-status-btn" data-pt-oki-dismiss>' + escapeHtml(OKI_DISMISS_BTN) + '</button>');
    } else {
      parts.push('<button type="button" class="pt-oki-status-btn" data-pt-oki-summon>' + escapeHtml(OKI_SUMMON_BTN) + '</button>');
    }
    parts.push('</div>');
  }
  bodyEl.innerHTML = parts.join('');
  const fillPipeline = opts && typeof opts.fillPipeline === 'function' ? opts.fillPipeline : null;
  if (fillPipeline) {
    const mounts = bodyEl.querySelectorAll ? bodyEl.querySelectorAll('[data-pt-oki-stage]') : [];
    const list = mounts.length != null ? mounts : (bodyEl.querySelector('[data-pt-oki-stage]') ? [bodyEl.querySelector('[data-pt-oki-stage]')] : []);
    list.forEach((mount) => {
      const index = Number(mount.getAttribute && mount.getAttribute('data-pt-oki-stage'));
      const item = items[index] || items[0] || view;
      if (item && item.stage) fillPipeline(mount, item);
    });
  }
  const summonBtn = bodyEl.querySelector('[data-pt-oki-summon]');
  const dismissBtn = bodyEl.querySelector('[data-pt-oki-dismiss]');
  if (summonBtn && opts && typeof opts.onSummon === 'function') {
    summonBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      opts.onSummon();
    });
  }
  if (dismissBtn && opts && typeof opts.onDismiss === 'function') {
    dismissBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      opts.onDismiss();
    });
  }
}

export const OKI_STATUS_CARD_MARKUP = '<section class="pt-status-card pt-oki-status-card" data-pt-oki-status-card hidden>'
  + '<div class="pt-status-card-head">'
  + '<img class="pt-status-avatar" data-pt-oki-status-avatar alt="" width="56" height="56" />'
  + '<div>'
  + '<p class="pt-status-kicker">私人女秘書</p>'
  + '<h2 id="pt-oki-status-title">' + OKI_STATUS_TITLE + '</h2>'
  + '</div>'
  + '<button type="button" class="pt-status-close" data-pt-oki-status-close aria-label="關閉">關閉</button>'
  + '</div>'
  + '<div class="pt-status-body" data-pt-oki-status-body></div>'
  + '</section>'
  + '<div class="pt-status-backdrop" data-pt-oki-status-backdrop hidden></div>';
