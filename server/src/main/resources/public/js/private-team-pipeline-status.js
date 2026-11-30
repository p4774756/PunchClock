// OKI-1050：管線室（3F）用的純資料：把 /api/office/public 的 tiger.active 與 okiDirect
// 整理成四座浮台＋Oki 控制台的狀態。不碰 three.js，單測直接跑。

const FORBIDDEN = /(?:ai\/issue-|\/Users\/|worktree|battery|charging|\.log\b)/i;

/** 四聖獸浮台（順序＝場景擺位：左前、左後、右後、右前）。color 為霓虹邊框主色。 */
export const PIPELINE_CHAINS = Object.freeze([
  Object.freeze({ id: 'qinglong', name: '青龍', color: 0x2ef2c8, css: '#2ef2c8' }),
  Object.freeze({ id: 'baihu', name: '白虎', color: 0xd8e4ff, css: '#d8e4ff' }),
  Object.freeze({ id: 'zhuque', name: '朱雀', color: 0xff4fa8, css: '#ff4fa8' }),
  Object.freeze({ id: 'xuanwu', name: '玄武', color: 0x3dffa0, css: '#3dffa0' })
]);

export const PIPELINE_OKI = Object.freeze({ id: 'oki', name: '特助 Oki', color: 0x9fd0ff, css: '#9fd0ff' });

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

/** 浮台 HUD 文字：「#N 標題」，太長截斷；沒 issue 就只放標題。 */
export function pipelineTagText(issue, title, max) {
  const n = Number(issue);
  const t = safeText(title);
  const limit = Number.isFinite(max) && max > 4 ? max : PIPELINE_TAG_MAX;
  const head = Number.isInteger(n) && n > 0 ? '#' + n : '';
  // 備註本身已是「#N 標題」就不要再加一次。
  const body = head && t.startsWith(head) ? t.slice(head.length).trim() : t;
  const text = head ? (body ? head + ' ' + body : head) : body;
  return text ? clip(text, limit) : '';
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

function idlePad(def) {
  return { id: def.id, name: def.name, color: def.color, css: def.css, active: false, work: [], tag: '', gate: -1 };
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
    else loose.push(work);
  }
  // 只有一單、沒標負責人，但秘書狀態點名某隻：交給那隻。
  const named = chainFromStatus(tiger && tiger.status);
  if (named && loose.length && byId.get(named.id).work.length === 0) {
    byId.get(named.id).work.push(loose.shift());
  }
  const od = okiDirect && typeof okiDirect === 'object' ? okiDirect : null;
  if (od && od.active === true) {
    oki.active = true;
    const okiIssue = Number.isInteger(od.issue) && od.issue > 0 ? od.issue : 0;
    const note = safeText(od.note);
    const mine = loose.filter((w) => okiIssue && w.issue === okiIssue);
    oki.work = mine.length ? mine : loose.slice();
    oki.tag = pipelineTagText(okiIssue, note) || (oki.work[0] ? oki.work[0].tag : '親自開發中');
    oki.gate = oki.work.length ? oki.work[0].gate : 0;
  }
  for (const p of pads) {
    if (!p.work.length) continue;
    p.active = true;
    p.tag = p.work[0].tag || p.name + '開發中';
    p.gate = p.work[0].gate;
  }
  const activeCount = pads.filter((p) => p.active).length + (oki.active ? 1 : 0);
  return { pads, oki, activeCount, loose: od && od.active ? [] : loose };
}

/** HUD 上方摘要。 */
export function pipelineSummaryText(view) {
  const v = view || {};
  const n = Number(v.activeCount) || 0;
  if (n <= 0) return '全員待命中';
  return n + ' 條管線運轉中';
}

/** 浮台狀態列（工作中顯示關卡，待命顯示「待命」）。 */
export function pipelinePadStatusText(pad) {
  if (!pad || !pad.active) return '待命';
  const w = pad.work && pad.work[0];
  if (!w) return '開發中';
  if (w.failed) return 'CI 失敗';
  if (w.conflict) return '有衝突';
  if (w.waiting) return '等合併';
  return PIPELINE_GATES[w.gate] + '中';
}
