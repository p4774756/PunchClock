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

export const OKI_STAFF_DEFAULT_BUBBLE = 'Oki 親自上工';
export const OKI_STAFF_HUD_LABEL = 'Oki 親自上工中';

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

/**
 * 解析 /api/office/public 的 okiDirect；沒有欄位或格式不對一律視為「沒有親自開發」（隱藏）。
 * staff 缺少時依台北時間補上。
 */
export function okiDirectFromPublic(body, nowMs) {
  const raw = body && typeof body === 'object' ? body.okiDirect : null;
  const fallbackStaff = okiStaffIdForTaipeiHour(taipeiHour(nowMs));
  if (!raw || typeof raw !== 'object') {
    return { active: false, staff: fallbackStaff, note: '', since: null };
  }
  const staff = raw.staff === 'f' || raw.staff === 'g' ? raw.staff : fallbackStaff;
  const active = raw.active === true;
  const note = active && typeof raw.note === 'string' ? raw.note.trim().slice(0, 24) : '';
  const since = active && typeof raw.since === 'string' ? raw.since : null;
  return { active, staff, note, since };
}

/** 3D 泡泡文字：有備註就顯示備註，否則顯示預設字樣。 */
export function okiStaffBubbleText(view) {
  if (!view || !view.active) return '';
  return view.note ? view.note : OKI_STAFF_DEFAULT_BUBBLE;
}

/** HUD 小卡的 aria-label。 */
export function okiStaffHudAriaLabel(view) {
  if (!view || !view.active) return '';
  const staff = okiStaffById(view.staff);
  const extra = view.note ? '：' + view.note : '';
  return OKI_STAFF_HUD_LABEL + '，' + staff.shiftLabel + '秘書 ' + staff.name + extra;
}
