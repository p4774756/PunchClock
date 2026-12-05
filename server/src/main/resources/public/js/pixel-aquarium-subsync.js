/**
 * #1360 潛水艇全站同步（純邏輯，可在 node 直接測試）。
 * 伺服器為準：同一時間只有一位駕駛，位置由駕駛節流上傳（約 8 Hz），伺服器經 SSE 推給所有人；
 * 沒人駕駛時各視窗用同一個閉式函數（伺服器時鐘校正）從最後位置開回停泊點，軌跡一致。
 * 座標一律用相對值：nx＝x／缸寬，u＝(y－水面)／(沙地頂－水面)。
 */

/** 有別人同缸時的位置上傳間隔（約 8 Hz）。 */
export const POSE_INTERVAL_MS = 125;
/** 只有自己時降到 1 Hz（只為了讓之後才進來的人知道位置）。 */
export const POSE_INTERVAL_ALONE_MS = 1000;
/** 樂觀領取後等伺服器確認的最長時間。 */
export const CLAIM_PENDING_MS = 3000;
/** 外插位置時最多信任多久的速度（避免封包斷了還一直飄）。 */
export const EXTRAPOLATE_MAX_S = 0.25;
export const PARK_NX = 0.13;

function clamp(v, lo, hi) { return v < lo ? lo : v > hi ? hi : v; }
function num(v, d) { const n = Number(v); return Number.isFinite(n) ? n : d; }

function range(layout) { return Math.max(1, layout.sandTop - layout.surface); }

/** 本機像素座標 → 相對座標。 */
export function subToNorm(sub, layout) {
  const H = range(layout);
  const W = Math.max(1, layout.width);
  return {
    nx: Math.round(clamp(sub.x / W, 0, 1) * 10000) / 10000,
    u: Math.round(clamp((sub.y - layout.surface) / H, 0, 1) * 10000) / 10000,
    vx: Math.round((sub.vx / W) * 10000) / 10000,
    vy: Math.round((sub.vy / H) * 10000) / 10000,
    dir: sub.dir < 0 ? -1 : 1
  };
}

/** 相對座標 → 本機像素座標。 */
export function normToPx(n, layout) {
  return { x: n.nx * layout.width, y: layout.surface + n.u * range(layout) };
}

/** 停泊點（相對座標）；y 沿用 sub.js 的 subParkSpot 換算。 */
export function parkNorm(layout, parkSpot) {
  return { nx: parkSpot.x / Math.max(1, layout.width), u: clamp((parkSpot.y - layout.surface) / range(layout), 0, 1), dir: 1 };
}

/** 解析 SSE／回應裡的快照；不合法回 null。 */
export function parseSubSnapshot(data) {
  let o = data;
  if (typeof data === 'string') {
    try { o = JSON.parse(data); } catch (_e) { return null; }
  }
  if (!o || typeof o !== 'object') return null;
  if (o.role !== 'me' && o.role !== 'other' && o.role !== 'free') return null;
  const seq = Number(o.seq);
  if (!Number.isFinite(seq)) return null;
  return {
    role: o.role,
    seq,
    hasPose: !!o.hasPose,
    nx: clamp(num(o.nx, 0), 0, 1),
    u: clamp(num(o.u, 0), 0, 1),
    vx: clamp(num(o.vx, 0), -3, 3),
    vy: clamp(num(o.vy, 0), -3, 3),
    dir: Number(o.dir) < 0 ? -1 : 1,
    at: num(o.at, 0),
    releasedAt: num(o.releasedAt, 0),
    now: num(o.now, 0),
    idleMs: num(o.idleMs, 25000)
  };
}

function smooth(s) { return s * s * (3 - 2 * s); }

/** 沒人駕駛時從最後位置開回停泊點所需秒數（相對距離越遠越久）。 */
export function glideSeconds(from, park) {
  const d = Math.hypot(park.nx - from.nx, park.u - from.u);
  return clamp(d * 20, 2.5, 12);
}

/**
 * 取樣：給定快照與「伺服器時間」，算出潛水艇應該在哪。
 * 有人駕駛：最後位置＋短暫外插；沒人駕駛：依 releasedAt 平滑開回停泊點（所有視窗結果相同）。
 */
export function sampleSub(snap, serverNowMs, park) {
  const parked = { nx: park.nx, u: park.u, vx: 0, vy: 0, dir: 1, driving: false, parked: true };
  if (!snap) return parked;
  if (snap.role !== 'free') {
    if (!snap.hasPose) return { ...parked, driving: true, parked: false };
    const dt = clamp((serverNowMs - snap.at) / 1000, 0, EXTRAPOLATE_MAX_S);
    return {
      nx: clamp(snap.nx + snap.vx * dt, 0, 1),
      u: clamp(snap.u + snap.vy * dt, 0, 1),
      vx: snap.vx, vy: snap.vy, dir: snap.dir, driving: true, parked: false
    };
  }
  if (!snap.hasPose || !snap.releasedAt) return parked;
  const T = glideSeconds(snap, park);
  const s = clamp((serverNowMs - snap.releasedAt) / 1000 / T, 0, 1);
  if (s >= 1) return parked;
  const e = smooth(s);
  const de = (6 * s * (1 - s)) / T;
  const dx = park.nx - snap.nx;
  const du = park.u - snap.u;
  return {
    nx: snap.nx + dx * e,
    u: snap.u + du * e,
    vx: dx * de,
    vy: du * de,
    dir: Math.abs(dx) > 0.01 ? (dx > 0 ? 1 : -1) : snap.dir,
    driving: false,
    parked: false
  };
}

/**
 * 客戶端駕駛狀態機。
 * opts：send(action, payload) → Promise<{status, body}|null>；now()（本機毫秒）；onRole(newRole, oldRole)。
 * status()：'local'（沒有伺服器快照，維持本機單機）／'free'／'me'／'other'。
 */
export function createSubSync(opts) {
  const o = opts || {};
  const nowFn = typeof o.now === 'function' ? o.now : () => Date.now();
  const sendFn = typeof o.send === 'function' ? o.send : () => Promise.resolve(null);
  const onRole = typeof o.onRole === 'function' ? o.onRole : () => {};
  let snap = null;
  let role = 'local';
  let offset = 0;
  let haveOffset = false;
  let pendingUntil = 0;
  let lastSent = -1e9;
  let lastMoving = false;
  let viewers = 1;
  let firstSample = true;

  function setRole(next) {
    if (next === role) return;
    const prev = role;
    role = next;
    try { onRole(next, prev); } catch (_e) { /* ignore */ }
  }

  function applySnapshot(raw) {
    const p = parseSubSnapshot(raw);
    if (!p) return false;
    if (snap && p.seq < snap.seq) return false;
    if (p.now) {
      const off = p.now - nowFn();
      offset = haveOffset ? offset + (off - offset) * 0.2 : off;
      haveOffset = true;
    }
    let eff = p.role;
    if (pendingUntil > nowFn()) {
      if (eff === 'free') eff = 'me';
      else pendingUntil = 0;
    }
    snap = p;
    snap.role = eff;
    setRole(eff);
    return true;
  }

  function handleResponse(res) {
    if (!res) return;
    if (res.status === 409) pendingUntil = 0;
    if (res.body && res.body.sub) applySnapshot(res.body.sub);
  }

  function post(action, payload) {
    let p;
    try { p = sendFn(action, payload); } catch (_e) { return; }
    if (p && typeof p.then === 'function') p.then(handleResponse, () => {});
  }

  return {
    applySnapshot,
    hasSnapshot: () => snap !== null,
    status: () => (snap ? role : 'local'),
    snapshot: () => snap,
    setViewers(n) { viewers = Math.max(1, Number(n) || 1); if (viewers >= 2) lastSent = -1e9; },
    serverNow: () => nowFn() + offset,
    /** 要開始駕駛（按鍵、拖動、進駕駛艙、點接手）：回傳是否允許。別人在開就擋下。 */
    requestDrive(sub, layout) {
      if (!snap) return true;
      if (role === 'other') return false;
      if (role === 'me') return true;
      pendingUntil = nowFn() + CLAIM_PENDING_MS;
      setRole('me');
      lastSent = nowFn();
      post('claim', sub && layout ? subToNorm(sub, layout) : {});
      return true;
    },
    /** 每個畫面更新呼叫一次：我是駕駛才會送位置（節流），hasInput 為此刻是否有操作。 */
    frame(nowMs, sub, layout, hasInput) {
      if (!snap || role !== 'me') return false;
      const moving = Math.hypot(sub.vx, sub.vy) > 0.8;
      const gap = viewers >= 2 ? POSE_INTERVAL_MS : POSE_INTERVAL_ALONE_MS;
      const want = hasInput || moving || lastMoving;
      lastMoving = moving || hasInput;
      if (!want || nowMs - lastSent < gap) return false;
      lastSent = nowMs;
      post('pose', { ...subToNorm(sub, layout), input: !!hasInput });
      return true;
    },
    /** 主動交還（例如分頁要關了）。 */
    release() {
      if (!snap || role !== 'me') return false;
      pendingUntil = 0;
      setRole('free');
      post('release', {});
      return true;
    },
    sample(layout, parkSpot) {
      const s = sampleSub(snap, nowFn() + offset, parkNorm(layout, parkSpot));
      s.first = firstSample;
      firstSample = false;
      return s;
    },
    /** 本機斷線或重連時重置，下一次取樣直接就位。 */
    reset() { snap = null; pendingUntil = 0; firstSample = true; haveOffset = false; lastMoving = false; setRole('local'); }
  };
}

export default {
  subToNorm, normToPx, parkNorm, parseSubSnapshot, glideSeconds, sampleSub, createSubSync
};
