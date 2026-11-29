import * as THREE from './vendor/three.module.min.js';

export const PRIVATE_TEAM_ZOOM_MIN = 0.72;
export const PRIVATE_TEAM_ZOOM_MAX = 2.05;

/** 鍵盤托盤上緣（與原桌面高度相近） */
export const PRIVATE_TEAM_TRAY_SURFACE_Y = 0.058;

/** 浴缸水面高度：略低於地板面（地板頂約 0.047），浴缸與地板齊平不突出。 */
export const PRIVATE_TEAM_WATER_Y = 0.028;
/** 浴缸整體相對舊版（水面 0.468）下沉的高度，秘書／靠枕／對話泡泡一起下移。 */
export const PRIVATE_TEAM_TUB_SINK = 0.44;

export function clampPrivateTeamZoom(z) {
  const n = Number(z);
  if (!Number.isFinite(n)) return 1;
  return Math.min(PRIVATE_TEAM_ZOOM_MAX, Math.max(PRIVATE_TEAM_ZOOM_MIN, n));
}

/** 窄螢幕直向（含手機直立） */
export function privateTeamNarrowPortrait(width, height) {
  const w = Number(width);
  const h = Number(height);
  if (!(w > 0) || !(h > 0)) return false;
  return w < 640 && h > w;
}

/** 預設垂直視野角；窄螢幕直向略加大，讓窗台掌機與秘書同時入鏡 */
export const PRIVATE_TEAM_CAMERA_FOV = 42;
export const PRIVATE_TEAM_CAMERA_FOV_NARROW_PORTRAIT = 50;
/** 窄螢幕直向預設略向左轉（弧度），把右緣窗台與掌機收進畫面 */
export const PRIVATE_TEAM_DEFAULT_YAW_NARROW_PORTRAIT = -0.25;

export function privateTeamDefaultFov(width, height) {
  const w = Number(width);
  const h = Number(height);
  if (!(w > 0) || !(h > 0)) return PRIVATE_TEAM_CAMERA_FOV;
  if (privateTeamNarrowPortrait(w, h)) return PRIVATE_TEAM_CAMERA_FOV_NARROW_PORTRAIT;
  return PRIVATE_TEAM_CAMERA_FOV;
}

export function privateTeamDefaultYaw(width, height) {
  const w = Number(width);
  const h = Number(height);
  if (!(w > 0) || !(h > 0)) return 0;
  if (privateTeamNarrowPortrait(w, h)) return PRIVATE_TEAM_DEFAULT_YAW_NARROW_PORTRAIT;
  return 0;
}

/** 首次載入預設鏡頭距離：窄螢幕直向拉遠，桌面／橫向維持約 1 */
export function privateTeamDefaultZoom(width, height) {
  const w = Number(width);
  const h = Number(height);
  if (!(w > 0) || !(h > 0)) return 1;
  if (privateTeamNarrowPortrait(w, h)) return clampPrivateTeamZoom(1.52);
  return 1;
}

/** 雙指捏合縮放倍率（距離變大＝拉近，變小＝拉遠） */
export function privateTeamPinchZoomFactor(pinchStartZoom, pinchStartDist, dist) {
  if (!(pinchStartDist > 0) || !(dist > 0)) return pinchStartZoom;
  return pinchStartZoom * (pinchStartDist / dist);
}

/** 水平拖曳視角左右上限（度） */
export const PRIVATE_TEAM_YAW_MAX_DEG = 35;
/** 窄螢幕直向加大偏航，讓左右牆面與銅人可滑進畫面 */
export const PRIVATE_TEAM_YAW_MAX_DEG_NARROW_PORTRAIT = 52;
export const PRIVATE_TEAM_DRAG_THRESHOLD_PX = 6;
export const PRIVATE_TEAM_PAN_HINT_DISMISS_KEY = 'punchclock-pt-pan-seen';

/** localStorage：左牆海報輪播索引（0–3 對應第 1–4 張）。 */
export const PRIVATE_TEAM_LEFT_POSTER_IDX_KEY = 'punchclock.office.leftPosterIdx';

export const LEFT_WALL_POSTER_URLS = [
  '/assets/private-team/posters/poster-1-beach-sunset.webp',
  '/assets/private-team/posters/poster-2-infinity-pool.webp',
  '/assets/private-team/posters/poster-3-resort-terrace.webp',
  '/assets/private-team/posters/poster-4-retro-neon.webp'
];

/** 將 localStorage 字串正規為 0–3；缺鍵或非法值回 0（第 1 張）。 */
export function parseLeftPosterIndex(raw) {
  if (raw == null || raw === '') return 0;
  const n = Number.parseInt(String(raw), 10);
  if (!Number.isFinite(n) || n < 0 || n > 3) return 0;
  return n;
}

export function nextLeftPosterIndex(current) {
  const cur = parseLeftPosterIndex(current);
  return (cur + 1) % LEFT_WALL_POSTER_URLS.length;
}

export function readLeftPosterIndexFromStorage(getItem) {
  let raw = null;
  try {
    if (typeof getItem === 'function') {
      raw = getItem(PRIVATE_TEAM_LEFT_POSTER_IDX_KEY);
    }
  } catch (_e) {
    return 0;
  }
  return parseLeftPosterIndex(raw);
}

export function formatLeftPosterIndexForStorage(index) {
  return String(parseLeftPosterIndex(index));
}

const PRIVATE_TEAM_YAW_MAX_RAD = (PRIVATE_TEAM_YAW_MAX_DEG * Math.PI) / 180;

export function privateTeamYawMaxRadians(width, height) {
  const deg = privateTeamNarrowPortrait(width, height)
    ? PRIVATE_TEAM_YAW_MAX_DEG_NARROW_PORTRAIT
    : PRIVATE_TEAM_YAW_MAX_DEG;
  return (deg * Math.PI) / 180;
}

export function clampPrivateTeamYaw(radians) {
  const n = Number(radians);
  if (!Number.isFinite(n)) return 0;
  return Math.min(PRIVATE_TEAM_YAW_MAX_RAD, Math.max(-PRIVATE_TEAM_YAW_MAX_RAD, n));
}

export function clampPrivateTeamYawViewport(radians, width, height) {
  const n = Number(radians);
  if (!Number.isFinite(n)) return 0;
  const max = privateTeamYawMaxRadians(width, height);
  return Math.min(max, Math.max(-max, n));
}

/** 位移未超過門檻時仍視為點擊（不觸發旋轉） */
export function privateTeamDragExceedsThreshold(dx, dy) {
  return Math.hypot(Number(dx), Number(dy)) > PRIVATE_TEAM_DRAG_THRESHOLD_PX;
}

/** 依水平拖曳距離與畫布寬度換算繞 camLook 的偏航角 */
export function privateTeamYawFromDragDelta(deltaX, canvasWidth, startYaw, canvasHeight) {
  const w = Math.max(Number(canvasWidth), 1);
  const h = Number(canvasHeight);
  const base = Number(startYaw);
  const maxRad =
    Number.isFinite(h) && h > 0 ? privateTeamYawMaxRadians(w, h) : PRIVATE_TEAM_YAW_MAX_RAD;
  const scale = (2 * maxRad) / w;
  const next = (Number.isFinite(base) ? base : 0) - Number(deltaX) * scale;
  if (Number.isFinite(h) && h > 0) return clampPrivateTeamYawViewport(next, w, h);
  return clampPrivateTeamYaw(next);
}

export function privateTeamPanHintShouldShow(narrowPortrait, dismissed) {
  return !!narrowPortrait && !dismissed;
}

/** 拖曳釋放後的慣性（rad/ms）；reduced motion 時應略過 */
export function privateTeamYawDragVelocityRadPerMs(deltaPx, dtMs, canvasWidth, canvasHeight) {
  const dt = Number(dtMs);
  const dx = Number(deltaPx);
  if (!Number.isFinite(dt) || dt < 12 || !Number.isFinite(dx)) return 0;
  const w = Math.max(Number(canvasWidth), 1);
  const h = Number(canvasHeight);
  if (!(h > 0)) return 0;
  const maxRad = privateTeamYawMaxRadians(w, h);
  const scale = (2 * maxRad) / w;
  return (-dx / dt) * scale * 0.38;
}

export function privateTeamYawMomentumTick(yaw, velRadPerMs, dtMs, canvasWidth, canvasHeight) {
  const dt = Number(dtMs);
  let v = Number(velRadPerMs);
  let y = Number(yaw);
  if (!Number.isFinite(y) || !Number.isFinite(v) || !(dt > 0)) return { yaw: 0, vel: 0 };
  const w = Math.max(Number(canvasWidth), 1);
  const h = Number(canvasHeight);
  if (!(h > 0)) return { yaw: y, vel: 0 };
  y = clampPrivateTeamYawViewport(y + v * dt, w, h);
  v *= Math.exp(-5.2 * (dt / 1000));
  const maxRad = privateTeamYawMaxRadians(w, h);
  if (Math.abs(y) >= maxRad - 1e-5) v = 0;
  if (Math.abs(v) < 1e-5) v = 0;
  return { yaw: y, vel: v };
}

/** 與 private-team-scene.js 的 camLook／camBase 保持相同。 */
export const PRIVATE_TEAM_CAM_LOOK = Object.freeze({ x: 0, y: 0.92, z: -0.08 });
export const PRIVATE_TEAM_CAM_BASE = Object.freeze({ x: 3.25, y: 3.5, z: 4.15 });

/** 上下俯仰上限（度，相對基準鏡頭 camBase→camLook）：上拉平視、下拉俯瞰 */
export const PRIVATE_TEAM_PITCH_MAX_UP_DEG = 24;
/**
 * 離天頂至少保留的角度。#831 曾把下俯上限設為 78°，
 * 但基準鏡位到天頂只有約 64°，超過後 lookAt 會翻轉 180°。
 */
export const PRIVATE_TEAM_PITCH_ZENITH_MARGIN_DEG = 12;

function privateTeamVec3(v, fallback) {
  if (!v || !Number.isFinite(Number(v.x)) || !Number.isFinite(Number(v.y)) || !Number.isFinite(Number(v.z))) {
    return fallback;
  }
  return v;
}

/** 基準鏡頭相對注視點的仰角（水平為 0、天頂為 90°） */
export function privateTeamBaseElevationRadians(camBase, camLook) {
  const base = privateTeamVec3(camBase, PRIVATE_TEAM_CAM_BASE);
  const look = privateTeamVec3(camLook, PRIVATE_TEAM_CAM_LOOK);
  const dy = Number(base.y) - Number(look.y);
  const horiz = Math.hypot(Number(base.x) - Number(look.x), Number(base.z) - Number(look.z));
  if (!(horiz > 1e-9) || !Number.isFinite(dy)) return 0;
  return Math.atan2(dy, horiz);
}

/** 不會越過天頂的最大下俯角（弧度） */
export function privateTeamPitchMaxDownRadians(camBase, camLook) {
  const elev = privateTeamBaseElevationRadians(camBase, camLook);
  const margin = (PRIVATE_TEAM_PITCH_ZENITH_MARGIN_DEG * Math.PI) / 180;
  return Math.max(0, Math.PI / 2 - margin - elev);
}

/** 安全下俯上限（約 52°；仍大於水族箱水面減淡所需的約 47°） */
export const PRIVATE_TEAM_PITCH_MAX_DOWN_RAD = privateTeamPitchMaxDownRadians();
export const PRIVATE_TEAM_PITCH_MAX_DOWN_DEG =
  (PRIVATE_TEAM_PITCH_MAX_DOWN_RAD * 180) / Math.PI;
const PRIVATE_TEAM_PITCH_MAX_UP_RAD = (PRIVATE_TEAM_PITCH_MAX_UP_DEG * Math.PI) / 180;

function rotateVecAroundAxis(x, y, z, ax, ay, az, angle) {
  const len = Math.hypot(ax, ay, az);
  if (!(len > 1e-12) || !Number.isFinite(angle) || angle === 0) return { x, y, z };
  ax /= len;
  ay /= len;
  az /= len;
  const c = Math.cos(angle);
  const s = Math.sin(angle);
  const kdot = ax * x + ay * y + az * z;
  return {
    x: x * c + (ay * z - az * y) * s + ax * kdot * (1 - c),
    y: y * c + (az * x - ax * z) * s + ay * kdot * (1 - c),
    z: z * c + (ax * y - ay * x) * s + az * kdot * (1 - c)
  };
}

/**
 * 套用偏航再俯仰後，鏡頭相對注視點的偏移（倍率 1，與 applyCameraView 相同順序）。
 */
export function privateTeamOrbitOffset(yawRadians, pitchRadians, camBase, camLook) {
  const base = privateTeamVec3(camBase, PRIVATE_TEAM_CAM_BASE);
  const look = privateTeamVec3(camLook, PRIVATE_TEAM_CAM_LOOK);
  let x = Number(base.x) - Number(look.x);
  let y = Number(base.y) - Number(look.y);
  let z = Number(base.z) - Number(look.z);
  const yawed = rotateVecAroundAxis(x, y, z, 0, 1, 0, Number(yawRadians) || 0);
  // 俯仰軸 = Y × 方向 = (z, 0, -x)，與場景中 crossVectors(camYawAxis, camOrbitDir) 一致
  const pitched = rotateVecAroundAxis(
    yawed.x,
    yawed.y,
    yawed.z,
    yawed.z,
    0,
    -yawed.x,
    Number(pitchRadians) || 0
  );
  return pitched;
}

/** 水平投影與基準鏡位的點積；越過天頂後為負（畫面會左右對調） */
export function privateTeamOrbitHorizontalDot(yawRadians, pitchRadians, camBase, camLook) {
  const a = privateTeamOrbitOffset(0, 0, camBase, camLook);
  const b = privateTeamOrbitOffset(yawRadians, pitchRadians, camBase, camLook);
  return a.x * b.x + a.z * b.z;
}

export function clampPrivateTeamPitch(radians) {
  const n = Number(radians);
  if (!Number.isFinite(n)) return 0;
  return Math.min(
    PRIVATE_TEAM_PITCH_MAX_UP_RAD,
    Math.max(-PRIVATE_TEAM_PITCH_MAX_DOWN_RAD, n)
  );
}

/** 依垂直拖曳與畫布高度換算俯仰；往上拖為正（平視窗外／秘書） */
export function privateTeamPitchFromDragDelta(deltaY, canvasHeight, startPitch) {
  const h = Math.max(Number(canvasHeight), 1);
  const base = Number(startPitch);
  const range = PRIVATE_TEAM_PITCH_MAX_UP_RAD + PRIVATE_TEAM_PITCH_MAX_DOWN_RAD;
  const scale = range / h;
  const next = (Number.isFinite(base) ? base : 0) - Number(deltaY) * scale;
  return clampPrivateTeamPitch(next);
}

export function privateTeamPitchDragVelocityRadPerMs(deltaPx, dtMs, canvasHeight) {
  const dt = Number(dtMs);
  const dy = Number(deltaPx);
  if (!Number.isFinite(dt) || dt < 12 || !Number.isFinite(dy)) return 0;
  const h = Math.max(Number(canvasHeight), 1);
  if (!(h > 0)) return 0;
  const range = PRIVATE_TEAM_PITCH_MAX_UP_RAD + PRIVATE_TEAM_PITCH_MAX_DOWN_RAD;
  const scale = range / h;
  return (-dy / dt) * scale * 0.38;
}

export function privateTeamPitchMomentumTick(pitch, velRadPerMs, dtMs, canvasHeight) {
  const dt = Number(dtMs);
  let v = Number(velRadPerMs);
  let p = Number(pitch);
  if (!Number.isFinite(p) || !Number.isFinite(v) || !(dt > 0)) return { pitch: 0, vel: 0 };
  const h = Math.max(Number(canvasHeight), 1);
  if (!(h > 0)) return { pitch: p, vel: 0 };
  p = clampPrivateTeamPitch(p + v * dt);
  v *= Math.exp(-5.2 * (dt / 1000));
  const up = PRIVATE_TEAM_PITCH_MAX_UP_RAD;
  const down = PRIVATE_TEAM_PITCH_MAX_DOWN_RAD;
  if (Math.abs(p - up) < 1e-5 || Math.abs(p + down) < 1e-5) v = 0;
  if (Math.abs(v) < 1e-5) v = 0;
  return { pitch: p, vel: v };
}

export const PRIVATE_TEAM_SCENE_TARGET_FPS = 60;

export function privateTeamSceneFrameIntervalMs(fps) {
  const f = Number(fps);
  const rate = Number.isFinite(f) && f > 0 ? f : PRIVATE_TEAM_SCENE_TARGET_FPS;
  return 1000 / rate;
}

export function privateTeamSceneRenderDue(lastRenderMs, now, fps) {
  const t = Number(now);
  if (!Number.isFinite(t)) return false;
  const last = Number(lastRenderMs);
  if (!Number.isFinite(last) || last <= 0) return true;
  return t - last >= privateTeamSceneFrameIntervalMs(fps);
}

export function privateTeamSceneAnimationPaused(modalPaused, pageHidden) {
  return !!(modalPaused || pageHidden);
}

/** 數秒沒輸入後降到此幀率；手機前景閒置也用這個上限。 */
export const PRIVATE_TEAM_SCENE_IDLE_FPS = 30;
/** 沒有指標／觸控／鍵盤／滾輪後，開始降幀的時間。 */
export const PRIVATE_TEAM_SCENE_IDLE_MS = 3000;
/** 再久一點改成有變化才畫。 */
export const PRIVATE_TEAM_SCENE_HOLD_MS = 15000;
/** 窗外燈塔、飛機 canvas 重畫並上傳的幀率。 */
export const PRIVATE_TEAM_WINDOW_OVERLAY_FPS = 12;
export const PRIVATE_TEAM_SCENE_MOBILE_PIXEL_RATIO_CAP = 1.25;
export const PRIVATE_TEAM_SCENE_DESKTOP_PIXEL_RATIO_CAP = 2;
export const PRIVATE_TEAM_SCENE_NARROW_WIDTH = 640;

export function privateTeamSceneIsCoarseOrNarrow(win, width) {
  const w = Number.isFinite(Number(width)) ? Number(width) : (win && Number(win.innerWidth)) || 1024;
  const narrow = w < PRIVATE_TEAM_SCENE_NARROW_WIDTH;
  const coarse =
    !!(win && typeof win.matchMedia === 'function' && win.matchMedia('(pointer: coarse)').matches);
  return !!(coarse || narrow);
}

export function privateTeamSceneAntialiasEnabled(win, width) {
  return !privateTeamSceneIsCoarseOrNarrow(win, width);
}

export function privateTeamScenePixelRatio(win, width) {
  const dpr = (win && Number(win.devicePixelRatio)) || 1;
  const cap = privateTeamSceneIsCoarseOrNarrow(win, width)
    ? PRIVATE_TEAM_SCENE_MOBILE_PIXEL_RATIO_CAP
    : PRIVATE_TEAM_SCENE_DESKTOP_PIXEL_RATIO_CAP;
  const n = Number.isFinite(dpr) && dpr > 0 ? dpr : 1;
  return Math.min(n, cap);
}

export function privateTeamSceneIdlePhase(idleMs) {
  const n = Number(idleMs);
  if (!Number.isFinite(n) || n < PRIVATE_TEAM_SCENE_IDLE_MS) return 'active';
  if (n < PRIVATE_TEAM_SCENE_HOLD_MS) return 'idle';
  return 'hold';
}

export function privateTeamSceneTargetFpsForPhase(phase) {
  return phase === 'active' ? PRIVATE_TEAM_SCENE_TARGET_FPS : PRIVATE_TEAM_SCENE_IDLE_FPS;
}

/**
 * 是否該畫這一幀。hidden／浮窗暫停時不畫；
 * hold 階段沒有必須播放的動畫、也沒有髒標記時不畫；
 * 其餘依階段幀率節流。
 */
export function privateTeamSceneShouldRender(opts) {
  const o = opts || {};
  if (o.hidden || o.paused) return false;
  const phase = o.phase || 'active';
  const mustShow = !!o.mustShow;
  const dirty = !!o.dirty;
  if (phase === 'hold' && !mustShow && !dirty) return false;
  if (phase === 'hold' && dirty && !mustShow) return true;
  const fps = privateTeamSceneTargetFpsForPhase(mustShow && phase === 'hold' ? 'idle' : phase);
  return privateTeamSceneRenderDue(o.lastRenderMs, o.now, fps);
}

export function privateTeamWindowOverlayDue(lastMs, now, fps) {
  const rate = Number(fps);
  return privateTeamSceneRenderDue(lastMs, now, Number.isFinite(rate) && rate > 0 ? rate : PRIVATE_TEAM_WINDOW_OVERLAY_FPS);
}
