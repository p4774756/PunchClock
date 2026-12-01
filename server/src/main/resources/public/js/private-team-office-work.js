/**
 * 一樓晶片／泡泡、秘書「正在進行」、超時空浮台的同一份進行中工作視圖。
 * 不只看現場心跳：已標特助負責人或帳本裡尚未完成的單都算進行中，可同時多筆。
 * 休息時的 lastNote 只是上一筆紀錄，不可再開成進行中。
 */
import { OKI_OWNER_LABEL, isWorkingStatus, tigerFromPublic } from './private-team-office.js';
import { okiDirectFromPublic } from './private-team-oki-staff.js';
import { pipelineViewFromOffice } from './private-team-pipeline-status.js';

export const OFFICE_OKI_OWNER_LABELS = Object.freeze(['特助 Oki', 'Oki 親自做']);

export function isOfficeOkiOwner(row) {
  if (!row || typeof row !== 'object') return false;
  const owner = row.owner == null ? '' : String(row.owner).trim();
  return OFFICE_OKI_OWNER_LABELS.indexOf(owner) >= 0;
}

function completedIssueSet(tiger) {
  const out = new Set();
  const list = tiger && Array.isArray(tiger.completedToday) ? tiger.completedToday : [];
  for (const row of list) {
    const issue = row && Number(row.issue);
    if (Number.isInteger(issue) && issue > 0) out.add(issue);
  }
  return out;
}

function asIssue(row) {
  const n = row && Number(row.issue);
  return Number.isInteger(n) && n > 0 ? n : 0;
}

/** @param {object|null} body /api/office/public
 *  @param {number} [nowMs]
 */
export function officeWorkViewFromPublic(body, nowMs) {
  const tiger = tigerFromPublic(body) || { status: '', active: [], completedToday: [], queue: [] };
  const okiDirect = okiDirectFromPublic(body, nowMs);
  const done = completedIssueSet(tiger);
  const items = [];
  const seen = new Set();
  const push = (row) => {
    if (!row || typeof row !== 'object') return;
    const issue = asIssue(row);
    if (issue > 0 && (done.has(issue) || seen.has(issue))) return;
    if (issue > 0) seen.add(issue);
    items.push(row);
  };
  const actives = Array.isArray(tiger.active) ? tiger.active : [];
  for (const row of actives) push(row);
  const extras = okiDirect && Array.isArray(okiDirect.items) ? okiDirect.items : [];
  for (const row of extras) {
    push({
      ...row,
      owner: row.owner || OKI_OWNER_LABEL,
      ownerStaff: row.ownerStaff || okiDirect.staff || 'f'
    });
  }
  // lastNote 只是休息紀錄。未完成的單由後端放進 items，並把 active 設成 true。
  const fallbackTitle = (okiDirect.note && String(okiDirect.note).trim())
    || (okiDirect.active && okiDirect.lastNote && String(okiDirect.lastNote).trim())
    || '';
  if (okiDirect.active && okiDirect.issue > 0 && !seen.has(okiDirect.issue) && !done.has(okiDirect.issue)) {
    push({
      owner: OKI_OWNER_LABEL,
      ownerStaff: okiDirect.staff || 'f',
      issue: okiDirect.issue,
      issueUrl: okiDirect.issueUrl,
      title: fallbackTitle,
      note: fallbackTitle,
      stage: okiDirect.stage || '開發中',
      pr: okiDirect.pr,
      prUrl: okiDirect.prUrl
    });
  }
  const okiItems = items.filter(isOfficeOkiOwner);
  const okiActive = okiItems.length > 0;
  const primary = okiItems[0] || null;
  const okiIssues = okiIssueSet(okiItems, okiDirect);
  const okiView = {
    ...okiDirect,
    active: okiActive,
    note: okiActive
      ? (okiDirect.note || okiDirect.lastNote || (primary && (primary.title || primary.note)) || '')
      : (okiDirect.note || ''),
    since: okiActive ? (okiDirect.since || okiDirect.lastSince) : okiDirect.since,
    issue: primary && primary.issue ? primary.issue : okiDirect.issue,
    issueUrl: (primary && primary.issueUrl) || okiDirect.issueUrl,
    pr: (primary && primary.pr) || okiDirect.pr,
    prUrl: (primary && primary.prUrl) || okiDirect.prUrl,
    stage: (primary && primary.stage) || okiDirect.stage,
    items: okiItems
  };
  // 秘書面板只看四象鏈上的單；特助的單走 okiView／超時空 Oki 浮台。
  const secretaryActive = items.filter((row) => !isSecretaryOkiWork(row, okiIssues));
  const secretaryQueue = secretaryQueueWithoutOki(tiger.queue, okiIssues);
  let secretaryStatus = tiger.status;
  if (secretaryActive.length === 0 && isWorkingStatus(secretaryStatus)) {
    secretaryStatus = '待命中';
  }
  const tigerView = {
    ...tiger,
    status: secretaryStatus,
    active: secretaryActive,
    queue: secretaryQueue
  };
  return {
    tiger: tigerView,
    okiDirect: okiView,
    items,
    okiItems,
    okiActive,
    pipeline: pipelineViewFromOffice(tigerView, okiView)
  };
}

/** 特助進行中與排隊中的單號，用來從秘書列表剔除。 */
export function okiIssueSet(okiItems, okiDirect) {
  const out = new Set();
  const add = (value) => {
    const issue = Number(value);
    if (Number.isInteger(issue) && issue > 0) out.add(issue);
  };
  (Array.isArray(okiItems) ? okiItems : []).forEach((row) => add(row && row.issue));
  if (okiDirect && typeof okiDirect === 'object') {
    add(okiDirect.issue);
    (Array.isArray(okiDirect.items) ? okiDirect.items : []).forEach((row) => add(row && row.issue));
    (Array.isArray(okiDirect.queue) ? okiDirect.queue : []).forEach((row) => add(row && row.issue));
  }
  return out;
}

export function isSecretaryOkiWork(row, okiIssues) {
  if (isOfficeOkiOwner(row)) return true;
  const issue = asIssue(row);
  return issue > 0 && okiIssues instanceof Set && okiIssues.has(issue);
}

export function secretaryQueueWithoutOki(queue, okiIssues) {
  return (Array.isArray(queue) ? queue : []).filter((row) => !isSecretaryOkiWork(row, okiIssues));
}
