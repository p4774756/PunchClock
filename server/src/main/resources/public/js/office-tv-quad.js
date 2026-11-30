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

/** 空中投影與視窗邊緣的最小留白（px）。桌面維持 10；窄螢幕直向約 12–16。 */
export const OFFICE_TV_FLOATING_MARGIN = 10;
export const OFFICE_TV_FLOATING_MARGIN_NARROW = 14;

/** 鏡頭基準與注視點（與 private-team-scene-controls 相同），用來算出正對左牆的偏航。 */
const CINEMA_CAM_BASE = { x: 3.25, y: 3.5, z: 4.15 };
const CINEMA_CAM_LOOK = { x: 0, y: 0.92, z: -0.08 };

/** 把相機轉到左牆法線方向（沿 −X 正視投影）所需的偏航。setOrbit 會再依視窗夾限。 */
export function officeTvWallFacingYaw(camBase, camLook) {
  const base = camBase && Number.isFinite(Number(camBase.x)) && Number.isFinite(Number(camBase.z))
    ? camBase
    : CINEMA_CAM_BASE;
  const look = camLook && Number.isFinite(Number(camLook.x)) && Number.isFinite(Number(camLook.z))
    ? camLook
    : CINEMA_CAM_LOOK;
  const dx = Number(base.x) - Number(look.x);
  const dz = Number(base.z) - Number(look.z);
  if (!Number.isFinite(dx) || !Number.isFinite(dz) || (dx === 0 && dz === 0)) return 0;
  return Math.atan2(dz, dx);
}

/** 全螢幕時投影要落在這個框內（底部再扣控制列高度）。 */
export function officeTvFloatingViewportBox(vw, vh, opts) {
  const width = Number(vw);
  const height = Number(vh);
  const marginRaw = Number(opts && opts.margin);
  const margin = Number.isFinite(marginRaw) && marginRaw >= 0 ? marginRaw : OFFICE_TV_FLOATING_MARGIN;
  const barRaw = Number(opts && opts.barHeight);
  const barH = Number.isFinite(barRaw) && barRaw > 0 ? barRaw : 0;
  const pad = 8;
  const left = margin;
  const top = margin;
  const right = (width > 0 ? width : 0) - margin;
  const bottom = (height > 0 ? height : 0) - (barH > 0 ? barH + pad : margin);
  return {
    left,
    top,
    right: Math.max(left + 1, right),
    bottom: Math.max(top + 1, bottom)
  };
}

/** 投影四角超出 box 的像素（只計正值）。 */
export function officeTvQuadOverflow(quad, box) {
  const empty = { left: 0, right: 0, top: 0, bottom: 0, total: 0 };
  if (!quad || !quad.tl || !quad.tr || !quad.br || !quad.bl || !box) return empty;
  const xs = [quad.tl.x, quad.tr.x, quad.br.x, quad.bl.x].map(Number);
  const ys = [quad.tl.y, quad.tr.y, quad.br.y, quad.bl.y].map(Number);
  if (xs.some((n) => !Number.isFinite(n)) || ys.some((n) => !Number.isFinite(n))) return empty;
  const minX = Math.min.apply(null, xs);
  const maxX = Math.max.apply(null, xs);
  const minY = Math.min.apply(null, ys);
  const maxY = Math.max.apply(null, ys);
  const left = Math.max(0, Number(box.left) - minX);
  const right = Math.max(0, maxX - Number(box.right));
  const top = Math.max(0, Number(box.top) - minY);
  const bottom = Math.max(0, maxY - Number(box.bottom));
  return { left, right, top, bottom, total: left + right + top + bottom };
}

export function officeTvQuadBounds(quad) {
  const empty = { minX: 0, maxX: 0, minY: 0, maxY: 0, width: 0, height: 0 };
  if (!quad || !quad.tl || !quad.tr || !quad.br || !quad.bl) return empty;
  const xs = [quad.tl.x, quad.tr.x, quad.br.x, quad.bl.x].map(Number);
  const ys = [quad.tl.y, quad.tr.y, quad.br.y, quad.bl.y].map(Number);
  if (xs.some((n) => !Number.isFinite(n)) || ys.some((n) => !Number.isFinite(n))) return empty;
  const minX = Math.min.apply(null, xs);
  const maxX = Math.max.apply(null, xs);
  const minY = Math.min.apply(null, ys);
  const maxY = Math.max.apply(null, ys);
  return { minX, maxX, minY, maxY, width: maxX - minX, height: maxY - minY };
}

/** 溢出很重罰，已入畫則獎勵較大的畫面，避免收成一條窄側影。 */
export function officeTvFloatingFitScore(overflow, bounds) {
  const over = overflow && Number.isFinite(Number(overflow.total)) ? Number(overflow.total) : 0;
  const w = bounds && Number.isFinite(Number(bounds.width)) ? Number(bounds.width) : 0;
  const h = bounds && Number.isFinite(Number(bounds.height)) ? Number(bounds.height) : 0;
  return over * 5000 - w * h * 0.01;
}

/**
 * 窄螢幕正視投影的分數：先罰溢出與側影，再讓寬度尽量填滿框（左右約 12–16px）。
 */
export function officeTvFloatingCinemaScore(overflow, bounds, box) {
  const over = overflow && Number.isFinite(Number(overflow.total)) ? Number(overflow.total) : 0;
  const w = bounds && Number.isFinite(Number(bounds.width)) ? Number(bounds.width) : 0;
  const h = bounds && Number.isFinite(Number(bounds.height)) ? Number(bounds.height) : 0;
  const aspect = h > 1 ? w / h : 0;
  const boxW = box ? Math.max(1, Number(box.right) - Number(box.left)) : 1;
  const shortfall = Math.max(0, boxW - w);
  const sliverPen = aspect < 0.5 ? (0.5 - aspect) * 20000 : 0;
  return over * 8000 + sliverPen + shortfall * 12 - w * 0.05;
}

const CINEMA_ZOOM_MIN = 0.72;
const CINEMA_ZOOM_MAX = 2.05;

/**
 * 嘗試微調鏡頭，讓空中投影完整入畫。
 * 窄螢幕直向：直接轉到正對電視牆，再只搜尋距離，避免選到側視窄梯形。
 * 其他情況：若一開始就已入畫則不改；否則微調偏航／拉遠。
 * 離開全螢幕時要用回傳的 start 還原。
 */
export function fitOfficeTvFloatingOrbit(opts) {
  const getOrbit = opts && opts.getOrbit;
  const setOrbit = opts && opts.setOrbit;
  const getQuad = opts && opts.getQuad;
  const box = opts && opts.box;
  const narrow = !!(opts && opts.narrowPortrait);
  if (typeof getOrbit !== 'function' || typeof setOrbit !== 'function' || typeof getQuad !== 'function') {
    return { changed: false, start: null, orbit: null, overflow: officeTvQuadOverflow(null, box) };
  }
  const startRaw = getOrbit() || { yaw: 0, pitch: 0, zoom: 1 };
  function snapshot(o) {
    return {
      yaw: Number(o && o.yaw) || 0,
      pitch: Number(o && o.pitch) || 0,
      zoom: Number(o && o.zoom) || 1
    };
  }
  function measure(o) {
    setOrbit(o);
    const quad = getQuad();
    const overflow = officeTvQuadOverflow(quad, box);
    const bounds = officeTvQuadBounds(quad);
    const score = narrow
      ? officeTvFloatingCinemaScore(overflow, bounds, box)
      : officeTvFloatingFitScore(overflow, bounds);
    return { orbit: snapshot(o), overflow, bounds, score };
  }
  function valid(cand) {
    return cand.bounds.width > 40 && cand.bounds.height > 40;
  }
  const start = snapshot(startRaw);
  let best = measure(start);
  if (!narrow && best.overflow.total <= 0.5) {
    setOrbit(start);
    return { changed: false, start, orbit: snapshot(start), overflow: best.overflow };
  }
  if (narrow) {
    const cinemaYaw = officeTvWallFacingYaw(opts.camBase, opts.camLook);
    const pitch = start.pitch;
    best = measure({ yaw: cinemaYaw, pitch, zoom: start.zoom });
    const zoomStep = 0.04;
    for (let zoom = CINEMA_ZOOM_MIN; zoom <= CINEMA_ZOOM_MAX + 1e-9; zoom += zoomStep) {
      const cand = measure({ yaw: cinemaYaw, pitch, zoom });
      if (!valid(cand)) continue;
      if (cand.score < best.score - 0.01) best = cand;
    }
  } else {
    const yawSpan = 0.85;
    const yawStep = 0.05;
    const zoomMax = CINEMA_ZOOM_MAX;
    const zoomStep = 0.1;
    for (let yaw = start.yaw - yawSpan; yaw <= start.yaw + yawSpan + 1e-9; yaw += yawStep) {
      for (let zoom = start.zoom; zoom <= zoomMax + 1e-9; zoom += zoomStep) {
        const cand = measure({
          yaw,
          pitch: start.pitch,
          zoom
        });
        if (!valid(cand)) continue;
        if (cand.score < best.score - 0.01) best = cand;
      }
    }
  }
  setOrbit(best.orbit);
  return {
    changed: Math.abs(best.orbit.yaw - start.yaw) > 1e-6
      || Math.abs(best.orbit.zoom - start.zoom) > 1e-6
      || Math.abs(best.orbit.pitch - start.pitch) > 1e-6,
    start,
    orbit: best.orbit,
    overflow: best.overflow
  };
}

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
