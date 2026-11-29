/** Oki 特助自己的工作狀態：小卡文案、面板內容、本機叫出來（不送心跳）。 */

import { OKI_STAFF_HUD_LABEL, OKI_STAFF_IDLE_LABEL, OKI_SUMMON_BUBBLE } from './private-team-oki-staff.js';

export { OKI_STAFF_HUD_LABEL, OKI_STAFF_IDLE_LABEL, OKI_SUMMON_BUBBLE };

export const OKI_STATUS_TITLE = 'Oki 特助・工作狀態';
export const OKI_SUMMON_MS = 2 * 60 * 1000;
export const OKI_IDLE_LINE = '現在沒有在做事，有需要再叫我。';
export const OKI_SUMMON_BTN = '叫 Oki 出來';
export const OKI_DISMISS_BTN = '讓她休息';

const ISSUE_RE = /#(\d+)/;

export function parseOkiIssueRef(text) {
  const m = String(text == null ? '' : text).match(ISSUE_RE);
  if (!m) return 0;
  const n = Number(m[1]);
  return Number.isInteger(n) && n > 0 ? n : 0;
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
  const active = !!(view && view.active);
  const remembered = rememberOkiWork(cache, view);
  const note = active ? (view.note || '') : (remembered.note || '');
  return {
    active,
    title: active ? OKI_STAFF_HUD_LABEL : OKI_STAFF_IDLE_LABEL,
    sub: note,
    ariaLabel: active
      ? (note ? OKI_STAFF_HUD_LABEL + '：' + note : OKI_STAFF_HUD_LABEL)
      : (note ? OKI_STAFF_IDLE_LABEL + '：上次 ' + note : OKI_STAFF_IDLE_LABEL)
  };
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
  return {
    active,
    summoned: !active && !!summoned,
    staff: view && (view.staff === 'f' || view.staff === 'g') ? view.staff : 'f',
    statusLabel: active ? '上工中' : '休息中',
    note,
    since,
    elapsed: formatOkiElapsed(since, nowMs),
    issue,
    issueUrl,
    pr,
    prUrl,
    stage,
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
  let title = String(note == null ? '' : note).trim();
  if (issue > 0) {
    title = title.replace(new RegExp('^#?' + issue + '\\s*'), '').trim();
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

export function fillOkiStatusCard(bodyEl, view, opts) {
  if (!bodyEl) return;
  const summoned = !!(view && view.summoned);
  const active = !!(view && view.active);
  const parts = [];
  parts.push('<div class="pt-oki-status-head">');
  parts.push('<p class="pt-oki-status-state' + (active ? ' is-on' : ' is-off') + '">' + escapeHtml(view.statusLabel || (active ? '上工中' : '休息中')) + '</p>');
  if (active && view.elapsed) {
    parts.push('<p class="pt-oki-status-elapsed">' + escapeHtml(view.elapsed) + '</p>');
  }
  parts.push('</div>');
  if (active) {
    parts.push('<section class="pt-oki-status-current" aria-label="正在進行">');
    parts.push('<h3 class="pt-oki-status-h">正在進行</h3>');
    parts.push('<div class="pt-oki-status-work">' + issueLinkHtml(view.issue, view.issueUrl, view.note) + '</div>');
    if (view.pr > 0 && view.prUrl) {
      parts.push('<p class="pt-oki-status-pr">PR <a href="' + escapeHtml(view.prUrl) + '" target="_blank" rel="noopener noreferrer">#' + view.pr + '</a></p>');
    }
    if (view.stage) {
      parts.push('<div class="pt-oki-status-pipeline" data-pt-oki-stage></div>');
    }
    parts.push('</section>');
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
  const stageMount = bodyEl.querySelector('[data-pt-oki-stage]');
  const fillPipeline = opts && typeof opts.fillPipeline === 'function' ? opts.fillPipeline : null;
  if (stageMount && fillPipeline && view.stage) fillPipeline(stageMount, view.stage);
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
