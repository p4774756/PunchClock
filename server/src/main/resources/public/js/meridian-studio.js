// /meridian 的自由軌道鏡頭與視角預設（純函式，無 THREE 依賴，可直接用 node 測試）。
// 約定：yaw = 鏡頭方位角相對基準方位（可無限旋轉）；pitch 往「平視／仰視」為正，elev = baseElev - pitch。

const DEG = Math.PI / 180;
export const STUDIO_ELEV_MAX = 82 * DEG; // 頭頂俯瞰
export const STUDIO_ELEV_MIN = -72 * DEG; // 從腳底往上看
export const STUDIO_FRONT_AZ = 0.42; // 模特面向方位（與 girlAnchor.rotation.y 相同）
export const STUDIO_DRAG_THRESHOLD_PX = 6;

export function wrapAngle(a) {
  const n = Number(a);
  if (!Number.isFinite(n)) return 0;
  let x = (n + Math.PI) % (2 * Math.PI);
  if (x < 0) x += 2 * Math.PI;
  return x - Math.PI;
}

export function shortestAngleDelta(from, to) {
  return wrapAngle(to - from);
}

export function baseOrbit(camBase, camLook) {
  const dx = camBase.x - camLook.x;
  const dy = camBase.y - camLook.y;
  const dz = camBase.z - camLook.z;
  const horiz = Math.hypot(dx, dz);
  return { az: Math.atan2(dx, dz), elev: Math.atan2(dy, horiz), dist: Math.hypot(dx, dy, dz) };
}

export function clampStudioPitch(pitch, baseElev) {
  const n = Number(pitch);
  if (!Number.isFinite(n)) return 0;
  return Math.min(baseElev - STUDIO_ELEV_MIN, Math.max(baseElev - STUDIO_ELEV_MAX, n));
}

/** 鏡頭相對注視點的偏移（倍率 dist）。 */
export function studioCameraOffset(base, yaw, pitch, dist) {
  const elev = base.elev - clampStudioPitch(pitch, base.elev);
  const az = base.az + yaw;
  const ce = Math.cos(elev);
  return { x: Math.sin(az) * ce * dist, y: Math.sin(elev) * dist, z: Math.cos(az) * ce * dist, elev };
}

/** 水平拖曳：整個畫面寬 ≈ 270°，沒有角度上限。 */
export function studioYawFromDrag(startYaw, deltaX, canvasWidth) {
  const w = Math.max(Number(canvasWidth) || 0, 240);
  return startYaw - Number(deltaX) * ((2 * Math.PI) / (w * 1.3));
}

export function studioPitchFromDrag(startPitch, deltaY, canvasHeight, baseElev) {
  const h = Math.max(Number(canvasHeight) || 0, 240);
  const range = STUDIO_ELEV_MAX - STUDIO_ELEV_MIN;
  return clampStudioPitch(startPitch - Number(deltaY) * (range / h), baseElev);
}

export function studioYawVelocity(deltaPx, dtMs, canvasWidth) {
  const dt = Number(dtMs);
  if (!Number.isFinite(dt) || dt < 8 || !Number.isFinite(Number(deltaPx))) return 0;
  const w = Math.max(Number(canvasWidth) || 0, 240);
  const v = (-Number(deltaPx) / dt) * ((2 * Math.PI) / (w * 1.3)) * 0.9;
  return Math.max(-0.006, Math.min(0.006, v));
}

export function studioPitchVelocity(deltaPx, dtMs, canvasHeight) {
  const dt = Number(dtMs);
  if (!Number.isFinite(dt) || dt < 8 || !Number.isFinite(Number(deltaPx))) return 0;
  const h = Math.max(Number(canvasHeight) || 0, 240);
  const v = (-Number(deltaPx) / dt) * ((STUDIO_ELEV_MAX - STUDIO_ELEV_MIN) / h) * 0.9;
  return Math.max(-0.004, Math.min(0.004, v));
}

const DAMP = 4.4;
export function studioYawMomentum(yaw, vel, dtMs) {
  const dt = Number(dtMs);
  if (!(dt > 0)) return { yaw, vel: 0 };
  let v = vel * Math.exp(-DAMP * (dt / 1000));
  if (Math.abs(v) < 2e-5) v = 0;
  return { yaw: yaw + vel * dt, vel: v };
}

export function studioPitchMomentum(pitch, vel, dtMs, baseElev) {
  const dt = Number(dtMs);
  if (!(dt > 0)) return { pitch, vel: 0 };
  const raw = pitch + vel * dt;
  const p = clampStudioPitch(raw, baseElev);
  let v = vel * Math.exp(-DAMP * (dt / 1000));
  if (p !== raw || Math.abs(v) < 2e-5) v = 0;
  return { pitch: p, vel: v };
}

/** 平台透明度：鏡頭仰角低於地平線時淡出（從下往上看腳底時不擋視線）。 */
export function platformOpacity(elev) {
  const lo = 2 * DEG;
  const hi = 16 * DEG;
  const t = Math.max(0, Math.min(1, (elev - lo) / (hi - lo)));
  return t * t * (3 - 2 * t);
}

export const STUDIO_VIEWS = Object.freeze([
  { id: 'front', label: '正面' },
  { id: 'back', label: '背面' },
  { id: 'side', label: '側面' },
  { id: 'sole', label: '腳底' },
  { id: 'top', label: '頭頂' }
]);

/**
 * 視角預設。lookRel 是注視點相對模特腳底的高度（公尺），zoomMul 對應場景的 floorZoomMul。
 */
export function studioViewPreset(id, base) {
  const toYawPitch = (az, elevDeg) => ({ yaw: az - base.az, pitch: base.elev - elevDeg * DEG });
  switch (id) {
    case 'back': return { ...toYawPitch(STUDIO_FRONT_AZ + Math.PI, 12), lookRel: 0.86, zoomMul: 0.62 };
    case 'side': return { ...toYawPitch(STUDIO_FRONT_AZ + Math.PI / 2, 12), lookRel: 0.86, zoomMul: 0.62 };
    case 'sole': return { ...toYawPitch(STUDIO_FRONT_AZ, -62), lookRel: 0.1, zoomMul: 0.3 };
    case 'top': return { ...toYawPitch(STUDIO_FRONT_AZ, 78), lookRel: 0.95, zoomMul: 0.6 };
    default: return { ...toYawPitch(STUDIO_FRONT_AZ, 14), lookRel: 0.86, zoomMul: 0.62 };
  }
}

/** 穴位聚焦：鏡頭轉到穴位法線方向（腳底穴位會自動轉到下方）。normal 為世界座標單位向量。 */
export function studioFocusPreset(normal, relY, base) {
  const ny = Math.max(-1, Math.min(1, Number(normal.y) || 0));
  let elev = Math.asin(ny) * 0.85 + 8 * DEG;
  elev = Math.max(STUDIO_ELEV_MIN + 4 * DEG, Math.min(70 * DEG, elev));
  let az = Math.atan2(normal.x, normal.z);
  if (Math.hypot(normal.x, normal.z) < 0.2) az = STUDIO_FRONT_AZ;
  return { yaw: az - base.az, pitch: base.elev - elev, lookRel: Math.max(0.04, Math.min(1.7, relY)), zoomMul: relY < 0.25 ? 0.38 : 0.46 };
}

/** 補間：yaw 走最短路徑。 */
export function lerpView(from, to, k) {
  return {
    yaw: from.yaw + shortestAngleDelta(from.yaw, to.yaw) * k,
    pitch: from.pitch + (to.pitch - from.pitch) * k,
    look: from.look + (to.look - from.look) * k,
    zoomMul: from.zoomMul + (to.zoomMul - from.zoomMul) * k
  };
}

export function easeInOut(t) {
  const x = Math.max(0, Math.min(1, t));
  return x < 0.5 ? 2 * x * x : 1 - Math.pow(-2 * x + 2, 2) / 2;
}

/**
 * 依區域穴位高度調整注視高度與距離（模型座標 y，單位公尺）。
 * lookRel 是相對模特腳底的高度；zoomMul 對應場景的 floorZoomMul。
 */
export function studioRegionFrame(midY, span) {
  const mid = Number.isFinite(midY) ? midY : 0.86;
  const s = Number.isFinite(span) ? span : 1;
  let zoomMul = 0.62;
  if (s < 0.35) zoomMul = 0.4;
  else if (s < 0.7) zoomMul = 0.5;
  return { lookRel: Math.max(0.2, Math.min(1.65, mid)), zoomMul };
}
