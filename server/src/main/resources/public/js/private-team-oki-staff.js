// OKI-225：Oki 親自在小秘書上開發時出現的輪班秘書（F 白班、G 夜班）。純資料與判斷，不碰 three.js，2D HUD 與 3D 場景共用。

const ASSET_BASE = '/assets/private-team';

/** 白班（F）開始、結束的台北整點；與伺服器 OkiDirectStore 相同。 */
export const OKI_STAFF_DAY_START_HOUR = 8;
export const OKI_STAFF_DAY_END_HOUR = 20;

export const OKI_STAFF = {
  f: {
    id: 'f',
    name: 'F',
    shiftLabel: '白班',
    sprite: ASSET_BASE + '/secretary-oki-f.webp',
    avatar: ASSET_BASE + '/secretary-oki-f-avatar.webp',
    /** 立繪只到大腿：站在工作桌後方，桌面擋住裁切處。 */
    behindDesk: true
  },
  g: {
    id: 'g',
    name: 'G',
    shiftLabel: '夜班',
    sprite: ASSET_BASE + '/secretary-oki-g.webp',
    avatar: ASSET_BASE + '/secretary-oki-g-avatar.webp',
    /** 全身立繪：站在工作桌旁邊。 */
    behindDesk: false
  }
};


/** 上架的 4 套造型。伺服器 staff 仍是 f／g（白班／夜班），畫面用這裡的造型。 */
export const OKI_LOOKS = {
  suit: {
    id: 'suit',
    name: '日間西裝',
    shiftLabel: '白班',
    sprite: ASSET_BASE + '/secretary-oki-suit.webp',
    avatar: ASSET_BASE + '/secretary-oki-suit-avatar.webp',
    behindDesk: false
  },
  casual: {
    id: 'casual',
    name: '外出休閒',
    shiftLabel: '外出',
    sprite: ASSET_BASE + '/secretary-oki-casual.webp',
    avatar: ASSET_BASE + '/secretary-oki-casual-avatar.webp',
    behindDesk: false
  },
  knit: {
    id: 'knit',
    name: '夜班洋裝',
    shiftLabel: '夜班',
    sprite: ASSET_BASE + '/secretary-oki-knit.webp',
    avatar: ASSET_BASE + '/secretary-oki-knit-avatar.webp',
    behindDesk: false
  },
  lounge: {
    id: 'lounge',
    name: '居家',
    shiftLabel: '休息',
    sprite: ASSET_BASE + '/secretary-oki-lounge.webp',
    avatar: ASSET_BASE + '/secretary-oki-lounge-avatar.webp',
    behindDesk: false
  }
};

export const OKI_STAFF_DEFAULT_BUBBLE = 'Oki 親自上工';
export const OKI_STAFF_HUD_LABEL = 'Oki 上工中';
export const OKI_STAFF_IDLE_LABEL = 'Oki 休息中';
export const OKI_SUMMON_BUBBLE = '休息中，有事叫我';
/** 與伺服器 OkiDirectStore.MAX_NOTE_CHARS 相同。 */
export const OKI_STAFF_NOTE_MAX = 80;
/** 泡泡最多兩行，這裡只做安全上限，實際截斷交給 makeBubbleDrawer。 */
export const OKI_STAFF_BUBBLE_MAX = 40;


/** 台北時間的小時（0–23）。 */
export function taipeiHour(nowMs) {
  const t = Number.isFinite(nowMs) ? nowMs : Date.now();
  return new Date(t + 8 * 3600 * 1000).getUTCHours();
}

export function okiStaffIdForTaipeiHour(hour) {
  const h = Number(hour);
  return h >= OKI_STAFF_DAY_START_HOUR && h < OKI_STAFF_DAY_END_HOUR ? 'f' : 'g';
}

export function okiStaffById(id) {
  return id === 'g' ? OKI_STAFF.g : OKI_STAFF.f;
}


/** 台北星期（0 日–6 六），用 UTC+8 換算，不依賴主機時區。 */
export function taipeiWeekday(nowMs) {
  const t = Number.isFinite(nowMs) ? nowMs : Date.now();
  return new Date(t + 8 * 3600 * 1000).getUTCDay();
}

export function isTaipeiWeekend(nowMs) {
  const d = taipeiWeekday(nowMs);
  return d === 0 || d === 6;
}

/**
 * 畫面造型：休息或叫出來時用居家；夜班上工用針織洋裝；
 * 白天上工平日用西裝、週末用外出休閒。
 */
export function okiLookIdForView(view, nowMs) {
  if (!view || !view.active || view.summoned) return 'lounge';
  const staff = view.staff === 'g' || view.staff === 'f'
    ? view.staff
    : okiStaffIdForTaipeiHour(taipeiHour(nowMs));
  if (staff === 'g') return 'knit';
  return isTaipeiWeekend(nowMs) ? 'casual' : 'suit';
}

export function okiLookById(id) {
  return (id && OKI_LOOKS[id]) ? OKI_LOOKS[id] : OKI_LOOKS.suit;
}

export function okiLookForView(view, nowMs) {
  return okiLookById(okiLookIdForView(view, nowMs));
}


/**
 * 解析 /api/office/public 的 okiDirect；沒有欄位或格式不對一律視為「沒有親自開發」（隱藏）。
 * staff 缺少時依台北時間補上。
 */
export function okiDirectFromPublic(body, nowMs) {
  const raw = body && typeof body === 'object' ? body.okiDirect : null;
  const fallbackStaff = okiStaffIdForTaipeiHour(taipeiHour(nowMs));
  if (!raw || typeof raw !== 'object') {
    return emptyOkiDirect(fallbackStaff);
  }
  const staff = raw.staff === 'f' || raw.staff === 'g' ? raw.staff : fallbackStaff;
  const active = raw.active === true;
  const note = active && typeof raw.note === 'string' ? clipNote(raw.note.trim()) : '';
  const since = active && typeof raw.since === 'string' ? raw.since : null;
  const lastNote = !active && typeof raw.lastNote === 'string' ? clipNote(raw.lastNote.trim()) : '';
  const lastSince = !active && typeof raw.lastSince === 'string' ? raw.lastSince : null;
  const issue = Number.isInteger(raw.issue) && raw.issue > 0 ? raw.issue : 0;
  const issueUrl = typeof raw.issueUrl === 'string' ? raw.issueUrl : '';
  const pr = Number.isInteger(raw.pr) && raw.pr > 0 ? raw.pr : 0;
  const prUrl = typeof raw.prUrl === 'string' ? raw.prUrl : '';
  const stage = raw.stage && typeof raw.stage === 'object' ? raw.stage : (typeof raw.stage === 'string' ? raw.stage : null);
  const items = Array.isArray(raw.items) ? raw.items.filter((row) => row && typeof row === 'object') : [];
  const queue = Array.isArray(raw.queue) ? raw.queue.filter((row) => row && typeof row === 'object') : [];
  return { active, staff, note, since, lastNote, lastSince, issue, issueUrl, pr, prUrl, stage, items, queue };
}

function emptyOkiDirect(staff) {
  return {
    active: false,
    staff,
    note: '',
    since: null,
    lastNote: '',
    lastSince: null,
    issue: 0,
    issueUrl: '',
    pr: 0,
    prUrl: '',
    stage: null,
    items: [],
    queue: []
  };
}

/** 3D 泡泡文字：上工顯示備註；本機叫出來時顯示休息字樣。 */
export function okiStaffBubbleText(view) {
  if (view && view.active) return view.note ? view.note : OKI_STAFF_DEFAULT_BUBBLE;
  if (view && view.summoned) return OKI_SUMMON_BUBBLE;
  return '';
}

/** HUD 小卡的 aria-label。 */
export function okiStaffHudAriaLabel(view, nowMs) {
  if (!view) return OKI_STAFF_IDLE_LABEL;
  const look = okiLookForView(view, nowMs);
  if (!view.active) {
    return OKI_STAFF_IDLE_LABEL + '，' + look.name;
  }
  const extra = view.note ? '：' + view.note : '';
  return OKI_STAFF_HUD_LABEL + '，' + look.shiftLabel + ' ' + look.name + extra;
}

function clipNote(raw) {
  const s = String(raw || '');
  const chars = Array.from(s);
  if (chars.length <= OKI_STAFF_NOTE_MAX) return s;
  return chars.slice(0, OKI_STAFF_NOTE_MAX).join('');
}

function clipToChars(raw, max) {
  const s = String(raw || '');
  const chars = Array.from(s);
  if (chars.length <= max) return s;
  if (max <= 1) return '…';
  return chars.slice(0, max - 1).join('') + '…';
}

/** 3D 泡泡用的短標：畫不下就截斷，不影響 HUD 小卡全文。 */
export function okiStaffBubbleCanvasText(view) {
  return clipToChars(okiStaffBubbleText(view), OKI_STAFF_BUBBLE_MAX);
}
