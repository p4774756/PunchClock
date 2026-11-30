/** 把矩形對到牆上電視四角，以及手機畫面太小時改用浮窗的判斷。 */

/** 手機上天視投影寬度低於此值時改開浮窗（只在手機）。 */
export const OFFICE_TV_INWALL_MIN_WIDTH = 200;

/** 用來判斷「手機版」的視窗寬度上限（含 412px 測試）。 */
export const OFFICE_TV_MOBILE_MAX_WIDTH = 600;

/** 牆上播放器用的固定 16:9 版面，實際大小交給 matrix3d 去對齊四角。 */
export const OFFICE_TV_INWALL_LAYOUT = { width: 640, height: 360 };

/** 全螢幕空中投影：與牆平行放大，沿海報 local +Z（房間內）往前浮出。
 *  scale 要讓寬度仍小於房間 FLOOR_SIZE（3.6；牆上畫約 3.6×0.86×0.7）。 */
export const OFFICE_TV_FLOATING_SCALE = 1.48;
export const OFFICE_TV_FLOATING_FORWARD = 1.05;

/** 牆上 16:9 平面的四個角（海報 local 座標）。opts.scale／opts.forward 給空中投影用。 */
export function officeTvPosterLocalCorners(width, height, opts) {
  const w = Number(width);
  const h = Number(height);
  const scale = Number(opts && opts.scale) > 0 ? Number(opts.scale) : 1;
  const forwardRaw = Number(opts && opts.forward);
  const z = Number.isFinite(forwardRaw) ? forwardRaw : 0;
  if (!(w > 0) || !(h > 0)) {
    return {
      tl: { x: 0, y: 0, z },
      tr: { x: 0, y: 0, z },
      br: { x: 0, y: 0, z },
      bl: { x: 0, y: 0, z }
    };
  }
  const hw = (w * scale) / 2;
  const hh = (h * scale) / 2;
  return {
    tl: { x: -hw, y: hh, z },
    tr: { x: hw, y: hh, z },
    br: { x: hw, y: -hh, z },
    bl: { x: -hw, y: -hh, z }
  };
}

export function isOfficeTvMobileViewport(width) {
  return Number(width) <= OFFICE_TV_MOBILE_MAX_WIDTH;
}

export function shouldUseOfficeTvModalFallback(opts) {
  const isMobile = !!(opts && opts.isMobile);
  const screenWidth = Number(opts && opts.screenWidth);
  if (!isMobile) return false;
  if (!Number.isFinite(screenWidth) || screenWidth <= 0) return true;
  return screenWidth < OFFICE_TV_INWALL_MIN_WIDTH;
}

export function distance2(a, b) {
  if (!a || !b) return 0;
  const dx = Number(a.x) - Number(b.x);
  const dy = Number(a.y) - Number(b.y);
  return Math.hypot(dx, dy);
}

export function quadScreenSize(tl, tr, br, bl) {
  const width = (distance2(tl, tr) + distance2(bl, br)) / 2;
  const height = (distance2(tl, bl) + distance2(tr, br)) / 2;
  return { width, height };
}

function solveLinearSystem(A, b) {
  const n = b.length;
  const M = [];
  for (let i = 0; i < n; i++) {
    const row = A[i].slice();
    row.push(b[i]);
    M.push(row);
  }
  for (let i = 0; i < n; i++) {
    let max = i;
    for (let r = i + 1; r < n; r++) {
      if (Math.abs(M[r][i]) > Math.abs(M[max][i])) max = r;
    }
    if (Math.abs(M[max][i]) < 1e-10) return null;
    if (max !== i) {
      const tmp = M[i];
      M[i] = M[max];
      M[max] = tmp;
    }
    const div = M[i][i];
    for (let c = i; c <= n; c++) M[i][c] /= div;
    for (let r = 0; r < n; r++) {
      if (r === i) continue;
      const f = M[r][i];
      for (let c = i; c <= n; c++) M[r][c] -= f * M[i][c];
    }
  }
  return M.map((row) => row[n]);
}

function cssNumber(n) {
  if (!Number.isFinite(n)) return '0';
  if (Math.abs(n) < 1e-12) return '0';
  return String(Math.round(n * 1e8) / 1e8);
}

/**
 * 回傳 CSS matrix3d，把寬 w、高 h、左上為原點的矩形對到 tl/tr/br/bl（同一座標系，y 向下）。
 */
export function rectangleToQuadMatrix3d(w, h, tl, tr, br, bl) {
  if (!(w > 0) || !(h > 0) || !tl || !tr || !br || !bl) {
    return { ok: false, matrix3d: 'none' };
  }
  const src = [
    { x: 0, y: 0 },
    { x: w, y: 0 },
    { x: w, y: h },
    { x: 0, y: h }
  ];
  const dst = [tl, tr, br, bl];
  const A = [];
  const b = [];
  for (let i = 0; i < 4; i++) {
    const s = src[i];
    const d = dst[i];
    A.push([s.x, s.y, 1, 0, 0, 0, -s.x * d.x, -s.y * d.x]);
    b.push(d.x);
    A.push([0, 0, 0, s.x, s.y, 1, -s.x * d.y, -s.y * d.y]);
    b.push(d.y);
  }
  const h8 = solveLinearSystem(A, b);
  if (!h8) return { ok: false, matrix3d: 'none' };
  const h00 = h8[0];
  const h01 = h8[1];
  const h02 = h8[2];
  const h10 = h8[3];
  const h11 = h8[4];
  const h12 = h8[5];
  const h20 = h8[6];
  const h21 = h8[7];
  const vals = [
    h00, h10, 0, h20,
    h01, h11, 0, h21,
    0, 0, 1, 0,
    h02, h12, 0, 1
  ].map(cssNumber);
  return { ok: true, matrix3d: 'matrix3d(' + vals.join(', ') + ')' };
}

export function applyPointByMatrix3d(matrix3d, x, y) {
  const m = String(matrix3d || '').match(/matrix3d\(([^)]+)\)/);
  if (!m) return null;
  const v = m[1].split(',').map((s) => Number(s.trim()));
  if (v.length !== 16) return null;
  // column-major
  const x2 = v[0] * x + v[4] * y + v[12];
  const y2 = v[1] * x + v[5] * y + v[13];
  const w2 = v[3] * x + v[7] * y + v[15];
  if (!w2) return null;
  return { x: x2 / w2, y: y2 / w2 };
}
