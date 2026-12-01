// OKI-1050：管線室（3F）用的純資料：把 /api/office/public 的 tiger.active 與 okiDirect
// 整理成四座浮台＋Oki 控制台的狀態。進行中列的 owner／chain 與一樓狀態視窗相同，
// 不依賴現場心跳才點亮。不碰 three.js，單測直接跑。

import { stripConventionalCommitPrefix } from './private-team-oki-status.js';

const FORBIDDEN = /(?:ai\/issue-|\/Users\/|worktree|battery|charging|\.log\b)/i;

/** 四聖獸浮台（順序＝場景擺位：左前、左後、右後、右前）。color 為霓虹邊框主色。 */
export const PIPELINE_CHAINS = Object.freeze([
  Object.freeze({ id: 'qinglong', name: '青龍', color: 0x2ef2c8, css: '#2ef2c8' }),
  Object.freeze({ id: 'baihu', name: '白虎', color: 0xd8e4ff, css: '#d8e4ff' }),
  Object.freeze({ id: 'zhuque', name: '朱雀', color: 0xff4fa8, css: '#ff4fa8' }),
  Object.freeze({ id: 'xuanwu', name: '玄武', color: 0x3dffa0, css: '#3dffa0' })
]);

export const PIPELINE_OKI = Object.freeze({ id: 'oki', name: '特助 Oki', color: 0x9fd0ff, css: '#9fd0ff' });

/** 與一樓狀態視窗相同：進行中負責人「特助 Oki」（相容舊標籤）。 */
export const PIPELINE_OKI_OWNER_LABELS = Object.freeze(['特助 Oki', 'Oki 親自做']);

/** 環軌上的四道關卡（與秘書面板四段進度條同名）。 */
export const PIPELINE_GATES = Object.freeze(['開發', '審核', 'CI', '合併']);

const STAGE_TO_GATE = {
  '開發中': 0,
  '審查中': 1,
  '等 CI': 2,
  '修正中': 2,
  '有衝突': 2,
  '合併中': 3,
  '等合併': 3
};

export const PIPELINE_TAG_MAX = 22;

function safeText(raw) {
  if (raw == null) return '';
  const s = String(raw).replace(/\s+/g, ' ').trim();
  if (!s || FORBIDDEN.test(s)) return '';
  return s;
}

function clip(s, max) {
  const chars = Array.from(s);
  if (chars.length <= max) return s;
  return chars.slice(0, Math.max(1, max - 1)).join('') + '…';
}

function chainByName(name) {
  const n = name == null ? '' : String(name).trim();
  return PIPELINE_CHAINS.find((c) => c.name === n) || null;
}

/** 進行中列是否標為特助親自做（不看現場心跳）。 */
export function isPipelineOkiOwner(row) {
  if (!row || typeof row !== 'object') return false;
  const owner = row.owner == null ? '' : String(row.owner).trim();
  return PIPELINE_OKI_OWNER_LABELS.indexOf(owner) >= 0;
}

/** 秘書狀態字串只點名一隻時（例如「青龍結界展開中」）回傳那隻。 */
export function chainFromStatus(status) {
  const s = status == null ? '' : String(status).trim();
  for (const c of PIPELINE_CHAINS) {
    if (s === c.name + '結界展開中') return c;
  }
  return null;
}

/** 進行中 stage → 關卡索引 0..3。未知或缺 stage 視為「開發」。 */
export function gateIndexForStage(stage) {
  const s = stage == null ? '' : String(stage).trim();
  return STAGE_TO_GATE[s] == null ? 0 : STAGE_TO_GATE[s];
}

const LEADING_ISSUE_RE = /^#(\d+)\s*/;

/** 浮台 HUD 文字：「#N 標題」，太長截斷；沒 issue 就只放標題。 */
export function pipelineTagText(issue, title, max) {
  const n = Number(issue);
  const limit = Number.isFinite(max) && max > 4 ? max : PIPELINE_TAG_MAX;
  const head = Number.isInteger(n) && n > 0 ? '#' + n : '';
  let body = stripConventionalCommitPrefix(safeText(title));
  // 開頭不論是同一個或另一個 #N，都先拿掉，避免出現「#1116 #1114 …」。
  const leading = body.match(LEADING_ISSUE_RE);
  if (leading) body = stripConventionalCommitPrefix(body.slice(leading[0].length).trim());
  let text;
  if (head) text = body ? head + ' ' + body : head;
  else if (leading) text = body ? '#' + leading[1] + ' ' + body : '#' + leading[1];
  else text = body;
  return text ? clip(text, limit) : '';
}

/** 進行中的主要那張：心跳對得上就用它，否則用關卡最前面的。 */
export function pickPrimaryPipelineWork(work, preferredIssue) {
  const list = Array.isArray(work) ? work.filter(Boolean) : [];
  if (!list.length) return null;
  const want = Number(preferredIssue);
  if (Number.isInteger(want) && want > 0) {
    const hit = list.find((w) => w.issue === want);
    if (hit) return hit;
  }
  return list.reduce((best, w) => (w.gate > best.gate ? w : best), list[0]);
}

function applyPadWork(pad, preferredIssue, idleTag) {
  if (!pad.work.length && !pad.queue.length) return;
  pad.active = pad.work.length > 0;
  if (!pad.work.length) return;
  const primary = pickPrimaryPipelineWork(pad.work, preferredIssue) || pad.work[0];
  if (primary && pad.work[0] !== primary) {
    pad.work = [primary].concat(pad.work.filter((w) => w !== primary));
  }
  pad.tag = primary.tag || idleTag;
  pad.gate = primary.gate;
}

/** 這座浮台應該點亮的關卡（所有進行中的單，不只主標那張）。 */
export function pipelinePadGates(pad) {
  if (!pad || !pad.active) return [];
  const fromWork = Array.isArray(pad.work)
    ? pad.work.map((w) => (w && w.gate >= 0 ? w.gate : -1)).filter((g) => g >= 0)
    : [];
  const unique = [];
  for (const g of fromWork) {
    if (unique.indexOf(g) < 0) unique.push(g);
  }
  if (!unique.length && pad.gate >= 0) unique.push(pad.gate);
  return unique;
}

export const PIPELINE_QUEUE_PREVIEW = 3;

function queueFromRow(row) {
  if (!row || typeof row !== 'object') return null;
  const issue = Number(row.issue);
  const title = safeText(row.title) || safeText(row.note) || safeText(row.phrase);
  if (!(Number.isInteger(issue) && issue > 0) && !title) return null;
  return {
    issue: Number.isInteger(issue) && issue > 0 ? issue : 0,
    title,
    tag: pipelineTagText(issue, title)
  };
}

/** 浮台排隊預覽：最多 max 筆，其餘以 extra 表示。 */
export function pipelineQueuePreview(queue, max) {
  const list = Array.isArray(queue) ? queue.map(queueFromRow).filter(Boolean) : [];
  const limit = Number.isFinite(max) && max > 0 ? max : PIPELINE_QUEUE_PREVIEW;
  return { shown: list.slice(0, limit), extra: Math.max(0, list.length - limit) };
}

function workFromRow(row) {
  const issue = Number(row.issue);
  const title = safeText(row.title) || safeText(row.phrase);
  const stage = row.stage == null ? '' : String(row.stage).trim();
  const gate = gateIndexForStage(stage);
  const failed = row.failed === true || (gate === 2 && String(row.verdict || '').trim() === 'FAIL');
  return {
    issue: Number.isInteger(issue) && issue > 0 ? issue : 0,
    title,
    stage: stage || '開發中',
    gate,
    failed,
    conflict: stage === '有衝突',
    waiting: stage === '等合併',
    tag: pipelineTagText(issue, title)
  };
}

/** 用 PR＋CI 推導出的較後關卡更新已有列，避免心跳預設「開發中」蓋掉實際階段。 */
export function mergePipelineWorkStage(dest, src) {
  if (!dest || !src) return dest;
  if (src.failed && !dest.failed) dest.failed = true;
  if (src.conflict) dest.conflict = true;
  if (src.waiting && !dest.conflict) dest.waiting = true;
  const destGate = Number.isInteger(dest.gate) ? dest.gate : 0;
  const srcGate = Number.isInteger(src.gate) ? src.gate : 0;
  if (srcGate > destGate || (src.failed && destGate <= 2)) {
    dest.stage = src.stage || dest.stage;
    dest.gate = srcGate;
    dest.conflict = src.conflict;
    dest.waiting = src.waiting;
  }
  if (src.title && !dest.title) {
    dest.title = src.title;
    dest.tag = src.tag || dest.tag;
  }
  return dest;
}

function idlePad(def) {
  return { id: def.id, name: def.name, color: def.color, css: def.css, active: false, work: [], queue: [], tag: '', gate: -1 };
}

/**
 * @param {{ active?: any[], status?: string }|null} tiger tigerFromPublic() 的結果
 * @param {{ active?: boolean, note?: string, issue?: number }|null} okiDirect okiDirectFromPublic() 的結果
 */
export function pipelineViewFromOffice(tiger, okiDirect) {
  const pads = PIPELINE_CHAINS.map(idlePad);
  const byId = new Map(pads.map((p) => [p.id, p]));
  const oki = idlePad(PIPELINE_OKI);
  const loose = [];
  const rows = tiger && Array.isArray(tiger.active) ? tiger.active : [];
  for (const row of rows) {
    if (!row || typeof row !== 'object') continue;
    const chain = chainByName(row.chain) || chainByName(row.owner);
    const work = workFromRow(row);
    if (chain) byId.get(chain.id).work.push(work);
    else if (isPipelineOkiOwner(row)) oki.work.push(work);
    else loose.push(work);
  }
  // 只有一單、沒標負責人，但秘書狀態點名某隻：交給那隻。
  const named = chainFromStatus(tiger && tiger.status);
  if (named && loose.length && byId.get(named.id).work.length === 0) {
    byId.get(named.id).work.push(loose.shift());
  }
  const od = okiDirect && typeof okiDirect === 'object' ? okiDirect : null;
  if (od && od.active === true) {
    const okiIssue = Number.isInteger(od.issue) && od.issue > 0 ? od.issue : 0;
    const mine = [];
    const rest = [];
    for (const w of loose) {
      if (okiIssue && w.issue === okiIssue) mine.push(w);
      else rest.push(w);
    }
    loose.length = 0;
    // 心跳對得上的未標單歸特助；若特助尚無工作，其餘未標單也先掛在她身上（舊行為）。
    if (mine.length) {
      oki.work.push(...mine);
      loose.push(...rest);
    } else if (!oki.work.length && rest.length) {
      oki.work.push(...rest);
    } else {
      loose.push(...rest);
    }
    // 心跳工作列與 tag／gate 等 items 合併後再決定，避免過期心跳把關卡釘在「開發」。
  }
  if (od && Array.isArray(od.items)) {
    const byIssue = new Map(oki.work.filter((w) => w && w.issue).map((w) => [w.issue, w]));
    const seen = new Set(byIssue.keys());
    for (const row of od.items) {
      const work = workFromRow(row);
      if (!work) continue;
      if (work.issue && seen.has(work.issue)) {
        mergePipelineWorkStage(byIssue.get(work.issue), work);
        continue;
      }
      if (work.issue) {
        seen.add(work.issue);
        byIssue.set(work.issue, work);
      }
      oki.work.push(work);
    }
  }
  if (od && Array.isArray(od.queue)) {
    const busy = new Set(oki.work.map((w) => w.issue).filter(Boolean));
    for (const row of od.queue) {
      const q = queueFromRow(row);
      if (!q || (q.issue && busy.has(q.issue))) continue;
      oki.queue.push(q);
    }
  }
  const tigerQueue = tiger && Array.isArray(tiger.queue) ? tiger.queue : [];
  const claimed = new Set();
  for (const p of pads) {
    for (const w of p.work) {
      if (w && w.issue) claimed.add(w.issue);
    }
  }
  const leftover = [];
  for (const row of tigerQueue) {
    const q = queueFromRow(row);
    if (!q) continue;
    if (q.issue && claimed.has(q.issue)) continue;
    const chain = chainByName(row && row.chain);
    if (chain) {
      byId.get(chain.id).queue.push(q);
      if (q.issue) claimed.add(q.issue);
    } else {
      leftover.push({ q, waitingFor: Number(row && row.waitingFor) });
    }
  }
  for (const row of leftover) {
    let dest = null;
    const wait = Number.isInteger(row.waitingFor) && row.waitingFor > 0 ? row.waitingFor : 0;
    if (wait) {
      dest = pads.find((p) => p.work.some((w) => w.issue === wait));
    }
    if (dest) {
      dest.queue.push(row.q);
      if (row.q.issue) claimed.add(row.q.issue);
    }
  }
  if (od && od.active === true && !oki.work.length) {
    const okiIssue = Number.isInteger(od.issue) && od.issue > 0 ? od.issue : 0;
    const note = safeText(od.note);
    const stage = od.stage == null ? '' : String(od.stage).trim();
    oki.work.push({
      issue: okiIssue,
      title: note,
      stage: stage || '開發中',
      gate: gateIndexForStage(stage),
      failed: false,
      conflict: stage === '有衝突',
      waiting: stage === '等合併',
      tag: pipelineTagText(okiIssue, note) || '親自開發中'
    });
  }
  const okiPreferred = od && od.active === true && Number.isInteger(od.issue) && od.issue > 0 ? od.issue : 0;
  applyPadWork(oki, okiPreferred, '親自開發中');
  for (const p of pads) applyPadWork(p, 0, p.name + '開發中');
  const activeCount = pads.filter((p) => p.active).length + (oki.active ? 1 : 0);
  return { pads, oki, activeCount, loose };
}

/** HUD 上方摘要。 */
export function pipelineSummaryText(view) {
  const v = view || {};
  const n = Number(v.activeCount) || 0;
  if (n <= 0) return '全員待命中';
  return n + ' 條管線運轉中';
}

/** 單張進行中工作的關卡文案（開發中／審核中／CI 中／合併中，以及失敗／衝突／等合併）。 */
export function pipelineWorkStageText(work) {
  if (!work) return '開發中';
  if (work.failed) return 'CI 失敗';
  if (work.conflict) return '有衝突';
  if (work.waiting) return '等合併';
  const gate = Number.isInteger(work.gate) && work.gate >= 0 ? work.gate : gateIndexForStage(work.stage);
  return (PIPELINE_GATES[gate] || PIPELINE_GATES[0]) + '中';
}

/** 浮台列拆成標題與階段；過長時裁標題、保留階段。 */
export function pipelineWorkLabelParts(work, max) {
  const stage = pipelineWorkStageText(work);
  if (!work) return { title: '', stage, text: stage };
  const tag = work.tag || pipelineTagText(work.issue, work.title);
  const limit = Number.isFinite(max) && max > 4 ? max : PIPELINE_TAG_MAX;
  const suffix = ' · ' + stage;
  const suffixLen = Array.from(suffix).length;
  if (!tag) return { title: '', stage, text: stage };
  const budget = Math.max(4, limit - suffixLen);
  const chars = Array.from(tag);
  const title = chars.length <= budget ? tag : chars.slice(0, Math.max(1, budget - 1)).join('') + '…';
  return { title, stage, text: title + suffix };
}

/** 浮台列：「#N 標題 · 階段」。過長時裁標題、保留階段。 */
export function pipelineWorkLabelText(work, max) {
  return pipelineWorkLabelParts(work, max).text;
}

/** 進行中預覽：保留 stage／gate，不要走會丟掉階段的 queueFromRow。 */
export function pipelineWorkPreview(work, max) {
  const list = Array.isArray(work) ? work.filter(Boolean) : [];
  const limit = Number.isFinite(max) && max > 0 ? max : PIPELINE_QUEUE_PREVIEW;
  return { shown: list.slice(0, limit), extra: Math.max(0, list.length - limit) };
}

/** 浮台狀態列：多張進行中顯示「N 張進行中」，單張顯示該單關卡；待命顯示「待命」。 */
export function pipelinePadStatusText(pad) {
  if (!pad || !pad.active) return '待命';
  const works = Array.isArray(pad.work) ? pad.work.filter(Boolean) : [];
  if (works.length > 1) return works.length + ' 張進行中';
  const w = works[0];
  if (!w) return '開發中';
  return pipelineWorkStageText(w);
}
