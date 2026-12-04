/**
 * #1300 真實時間日夜燈光：依訪客本地時間，平滑切換水體色溫與光束強弱。
 * 清晨清亮微藍、白天自然透亮、黃昏暖金斜光、夜晚柔和深藍。
 * 只畫在 canvas 上，文字與按鈕是 DOM，不受影響；最深的夜晚也保留足夠亮度。
 */

/**
 * 關鍵時刻（小時，0..24）：tint 是柔光（soft-light）色溫與濃度，shade 是夜晚深藍罩的濃度，
 * shaft 是光束倍率；中間線性內插。
 */
export const DAYLIGHT_KEYS = Object.freeze([
  { h: 0, phase: 'night', rgb: [120, 150, 255], tint: 0.1, shade: 0.3, shaft: 0.35 },
  { h: 4.5, phase: 'night', rgb: [120, 150, 255], tint: 0.1, shade: 0.3, shaft: 0.35 },
  { h: 6, phase: 'dawn', rgb: [160, 215, 255], tint: 0.35, shade: 0.04, shaft: 0.9 },
  { h: 8, phase: 'day', rgb: [255, 255, 255], tint: 0, shade: 0, shaft: 1 },
  { h: 16, phase: 'day', rgb: [255, 255, 255], tint: 0, shade: 0, shaft: 1 },
  { h: 17.5, phase: 'dusk', rgb: [255, 140, 40], tint: 0.5, shade: 0.05, shaft: 1.15 },
  { h: 19, phase: 'night', rgb: [120, 150, 255], tint: 0.1, shade: 0.3, shaft: 0.35 },
  { h: 24, phase: 'night', rgb: [120, 150, 255], tint: 0.1, shade: 0.3, shaft: 0.35 }
]);

export const NIGHT_RGB = Object.freeze([8, 22, 70]);

export const DAYLIGHT_LABELS = Object.freeze({ night: '夜晚', dawn: '清晨', day: '白天', dusk: '黃昏' });
/** 夜晚深藍罩最濃不超過這個值，魚和擺飾還看得清楚。 */
export const DAYLIGHT_MAX_ALPHA = 0.32;
export const DAYLIGHT_REFRESH_MS = 30000;

function lerp(a, b, t) {
  return a + (b - a) * t;
}

/** 本地時間的小時（含小數）；給測試可傳固定 Date。 */
export function localHour(date) {
  const d = date instanceof Date ? date : new Date(date == null ? Date.now() : date);
  if (!Number.isFinite(d.getTime())) return 12;
  return d.getHours() + d.getMinutes() / 60 + d.getSeconds() / 3600;
}

/** 某個小時的光線：{ phase, label, rgb, alpha, shaft, color }。 */
export function daylightAt(hour) {
  let h = Number(hour);
  if (!Number.isFinite(h)) h = 12;
  h = ((h % 24) + 24) % 24;
  let i = 0;
  while (i < DAYLIGHT_KEYS.length - 2 && h >= DAYLIGHT_KEYS[i + 1].h) i++;
  const a = DAYLIGHT_KEYS[i];
  const b = DAYLIGHT_KEYS[i + 1];
  const t = b.h > a.h ? Math.min(1, Math.max(0, (h - a.h) / (b.h - a.h))) : 0;
  const rgb = a.rgb.map((v, k) => Math.round(lerp(v, b.rgb[k], t)));
  const tint = Math.round(lerp(a.tint, b.tint, t) * 1000) / 1000;
  const alpha = Math.min(DAYLIGHT_MAX_ALPHA, Math.round(lerp(a.shade, b.shade, t) * 1000) / 1000);
  const shaft = Math.round(lerp(a.shaft, b.shaft, t) * 1000) / 1000;
  // 標籤取較接近的那一端，例如 17:00 已偏黃昏
  const phase = t < 0.5 ? a.phase : b.phase;
  return {
    phase,
    label: DAYLIGHT_LABELS[phase],
    rgb,
    tint,
    alpha,
    shaft,
    color: 'rgb(' + rgb.join(',') + ')',
    shadeColor: 'rgb(' + NIGHT_RGB.join(',') + ')'
  };
}

export function daylightNow(date) {
  return daylightAt(localHour(date));
}

/** 每 30 秒重算一次就夠（變化很慢）；回傳 state.daylight。 */
export function refreshDaylight(state, nowMs, dateFn) {
  const now = Number.isFinite(nowMs) ? nowMs : Date.now();
  if (state.daylight && state.daylightAt && now - state.daylightAt < DAYLIGHT_REFRESH_MS) return state.daylight;
  state.daylight = daylightNow(typeof dateFn === 'function' ? dateFn(now) : new Date(now));
  state.daylightAt = now;
  return state.daylight;
}
