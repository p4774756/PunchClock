/**
 * 二樓經絡流注：十二經沿循行方向的穴位順序、弧長取樣與目前經過的穴。
 * 只顯示繁中與注音，不放拼音。
 */

import { ACUPOINT_DATA, ACUPOINT_MERIDIANS, acupointMeridian } from './private-team-2f-acupoints.js';

/** 十二正經（不含任督）。 */
export const TWELVE_MERIDIAN_IDS = Object.freeze([
  'LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE', 'GB', 'LR'
]);

export const MERIDIAN_ARM_YIN = Object.freeze(['LU', 'PC', 'HT']); // 胸走手
export const MERIDIAN_ARM_YANG = Object.freeze(['LI', 'TE', 'SI']); // 手走頭
export const MERIDIAN_LEG_YANG = Object.freeze(['ST', 'GB', 'BL']); // 頭走足
export const MERIDIAN_LEG_YIN = Object.freeze(['SP', 'LR', 'KI']); // 足走腹胸

export const FLOW_DIRECTION = Object.freeze({
  LU: '胸走手',
  PC: '胸走手',
  HT: '胸走手',
  LI: '手走頭',
  TE: '手走頭',
  SI: '手走頭',
  ST: '頭走足',
  GB: '頭走足',
  BL: '頭走足',
  SP: '足走腹胸',
  LR: '足走腹胸',
  KI: '足走腹胸'
});

const MERIDIAN_ZHUYIN = Object.freeze({
  LU: { short: '肺經', shortZy: 'ㄈㄟˋ ㄐㄧㄥ', name: '手太陰肺經', nameZy: 'ㄕㄡˇ ㄊㄞˋ ㄧㄣ ㄈㄟˋ ㄐㄧㄥ' },
  LI: { short: '大腸經', shortZy: 'ㄉㄚˋ ㄔㄤˊ ㄐㄧㄥ', name: '手陽明大腸經', nameZy: 'ㄕㄡˇ ㄧㄤˊ ㄇㄧㄥˊ ㄉㄚˋ ㄔㄤˊ ㄐㄧㄥ' },
  ST: { short: '胃經', shortZy: 'ㄨㄟˋ ㄐㄧㄥ', name: '足陽明胃經', nameZy: 'ㄗㄨˊ ㄧㄤˊ ㄇㄧㄥˊ ㄨㄟˋ ㄐㄧㄥ' },
  SP: { short: '脾經', shortZy: 'ㄆㄧˊ ㄐㄧㄥ', name: '足太陰脾經', nameZy: 'ㄗㄨˊ ㄊㄞˋ ㄧㄣ ㄆㄧˊ ㄐㄧㄥ' },
  HT: { short: '心經', shortZy: 'ㄒㄧㄣ ㄐㄧㄥ', name: '手少陰心經', nameZy: 'ㄕㄡˇ ㄕㄠˇ ㄧㄣ ㄒㄧㄣ ㄐㄧㄥ' },
  SI: { short: '小腸經', shortZy: 'ㄒㄧㄠˇ ㄔㄤˊ ㄐㄧㄥ', name: '手太陽小腸經', nameZy: 'ㄕㄡˇ ㄊㄞˋ ㄧㄤˊ ㄒㄧㄠˇ ㄔㄤˊ ㄐㄧㄥ' },
  BL: { short: '膀胱經', shortZy: 'ㄆㄤˊ ㄍㄨㄤ ㄐㄧㄥ', name: '足太陽膀胱經', nameZy: 'ㄗㄨˊ ㄊㄞˋ ㄧㄤˊ ㄆㄤˊ ㄍㄨㄤ ㄐㄧㄥ' },
  KI: { short: '腎經', shortZy: 'ㄕㄣˋ ㄐㄧㄥ', name: '足少陰腎經', nameZy: 'ㄗㄨˊ ㄕㄠˇ ㄧㄣ ㄕㄣˋ ㄐㄧㄥ' },
  PC: { short: '心包經', shortZy: 'ㄒㄧㄣ ㄅㄠ ㄐㄧㄥ', name: '手厥陰心包經', nameZy: 'ㄕㄡˇ ㄐㄩㄝˊ ㄧㄣ ㄒㄧㄣ ㄅㄠ ㄐㄧㄥ' },
  TE: { short: '三焦經', shortZy: 'ㄙㄢ ㄐㄧㄠ ㄐㄧㄥ', name: '手少陽三焦經', nameZy: 'ㄕㄡˇ ㄕㄠˇ ㄧㄤˊ ㄙㄢ ㄐㄧㄠ ㄐㄧㄥ' },
  GB: { short: '膽經', shortZy: 'ㄉㄢˇ ㄐㄧㄥ', name: '足少陽膽經', nameZy: 'ㄗㄨˊ ㄕㄠˇ ㄧㄤˊ ㄉㄢˇ ㄐㄧㄥ' },
  LR: { short: '肝經', shortZy: 'ㄍㄢ ㄐㄧㄥ', name: '足厥陰肝經', nameZy: 'ㄗㄨˊ ㄐㄩㄝˊ ㄧㄣ ㄍㄢ ㄐㄧㄥ' }
});

const DIRECTION_ZHUYIN = Object.freeze({
  胸走手: 'ㄒㄩㄥ ㄗㄡˇ ㄕㄡˇ',
  手走頭: 'ㄕㄡˇ ㄗㄡˇ ㄊㄡˊ',
  頭走足: 'ㄊㄡˊ ㄗㄡˇ ㄗㄨˊ',
  足走腹胸: 'ㄗㄨˊ ㄗㄡˇ ㄈㄨˋ ㄒㄩㄥ'
});

export function isTwelveMeridian(id) {
  return TWELVE_MERIDIAN_IDS.indexOf(id) >= 0;
}

function uniqueCodes(codes) {
  const out = [];
  const seen = new Set();
  for (const c of codes) {
    if (!c || seen.has(c)) continue;
    seen.add(c);
    out.push(c);
  }
  return out;
}

/**
 * 十二經流注主幹的穴位代碼，依循行方向。
 * 胃經把顏面段接到軀幹／下肢（承泣→厲兌）；膀胱經用第一側線（睛明→至陰）。
 * 模型沒有的穴不會出現，從現有第一穴走到最後一穴。肺經已補中府、雲門，從中府走到少商。
 */
export function meridianFlowCodes(meridianId, meridians) {
  if (!isTwelveMeridian(meridianId)) return [];
  const list = meridians || ACUPOINT_MERIDIANS;
  const m = list.find((x) => x.id === meridianId);
  if (!m || !m.paths || !m.paths.length) return [];
  if (meridianId === 'ST' && m.paths.length >= 2) {
    const face = m.paths[0];
    const body = m.paths[1];
    const join = body[0];
    const cut = face.indexOf(join);
    const head = cut >= 0 ? face.slice(0, cut + 1) : face;
    return uniqueCodes(head.concat(body.slice(1)));
  }
  return uniqueCodes(m.paths[0]);
}

export function meridianFlowZhuyin(meridianId) {
  return MERIDIAN_ZHUYIN[meridianId] || null;
}

export function meridianFlowMeta(meridianId, data, meridians) {
  if (!isTwelveMeridian(meridianId)) return null;
  const mer = acupointMeridian(meridianId) || (meridians || ACUPOINT_MERIDIANS).find((x) => x.id === meridianId);
  const zy = MERIDIAN_ZHUYIN[meridianId];
  const codes = meridianFlowCodes(meridianId, meridians);
  const src = data || ACUPOINT_DATA;
  const byCode = new Map(src.map((p) => [p.code, p]));
  const first = codes[0] ? byCode.get(codes[0]) : null;
  const last = codes.length ? byCode.get(codes[codes.length - 1]) : null;
  const direction = FLOW_DIRECTION[meridianId] || (mer && mer.direction) || '';
  return {
    id: meridianId,
    name: (zy && zy.name) || (mer && mer.name) || '',
    nameZy: (zy && zy.nameZy) || '',
    short: (zy && zy.short) || (mer && mer.short) || '',
    shortZy: (zy && zy.shortZy) || '',
    direction,
    directionZy: DIRECTION_ZHUYIN[direction] || '',
    color: mer && mer.color,
    codes,
    first,
    last
  };
}

export function pointHeight(p) {
  if (!p || !p.pts || !p.pts.length) return 0;
  return p.pts[0][1];
}

/** 一圈流注時間（秒）：依路徑長度，最短 6 秒、最長 14 秒。 */
export function flowLoopDurationSec(totalLen, speed = 0.22) {
  const t = (totalLen || 0) / Math.max(speed, 1e-6);
  return Math.min(14, Math.max(6, t));
}

export const FLOW_END_PAUSE_SEC = 0.55;

/**
 * 把折線點做成弧長表。每個點可帶 code（穴位座標點）。
 * pts: { x, y, z, code? }[]
 */
export function accumulateFlowPath(pts) {
  const points = Array.isArray(pts) ? pts : [];
  const dist = [0];
  for (let i = 1; i < points.length; i++) {
    const a = points[i - 1];
    const b = points[i];
    const d = Math.hypot(b.x - a.x, b.y - a.y, b.z - a.z);
    dist.push(dist[i - 1] + d);
  }
  const total = dist.length ? dist[dist.length - 1] : 0;
  return { points, dist, total };
}

export function sampleFlowPath(path, distance) {
  if (!path || !path.points.length) return null;
  const total = path.total;
  if (total <= 1e-8) {
    const p = path.points[0];
    return { x: p.x, y: p.y, z: p.z, distance: 0, index: 0 };
  }
  let d = distance;
  if (d < 0) d = 0;
  if (d >= total) {
    const p = path.points[path.points.length - 1];
    return { x: p.x, y: p.y, z: p.z, distance: total, index: path.points.length - 1 };
  }
  const dist = path.dist;
  let lo = 0;
  let hi = dist.length - 1;
  while (lo < hi) {
    const mid = (lo + hi) >> 1;
    if (dist[mid] < d) lo = mid + 1;
    else hi = mid;
  }
  const i = Math.max(1, lo);
  const d0 = dist[i - 1];
  const d1 = dist[i];
  const t = d1 - d0 > 1e-8 ? (d - d0) / (d1 - d0) : 0;
  const a = path.points[i - 1];
  const b = path.points[i];
  return {
    x: a.x + (b.x - a.x) * t,
    y: a.y + (b.y - a.y) * t,
    z: a.z + (b.z - a.z) * t,
    distance: d,
    index: i - 1
  };
}

/** 目前已經通過（含）的最後一個穴位。起點 u=0 是第一穴，終點是最後一穴。 */
export function flowAcupointAt(path, distance) {
  if (!path || !path.points.length) return null;
  let last = null;
  const d = Math.max(0, distance);
  for (let i = 0; i < path.points.length; i++) {
    const p = path.points[i];
    if (!p.code) continue;
    if (path.dist[i] - 1e-6 <= d) last = p.code;
    else break;
  }
  if (last) return last;
  for (let i = 0; i < path.points.length; i++) {
    if (path.points[i].code) return path.points[i].code;
  }
  return null;
}

/**
 * 把一圈時間（含終點稍停）對應到路徑距離。
 * tSec 從 0 起算，循環。
 */
export function flowDistanceAtTime(totalLen, tSec, durationSec, pauseSec) {
  const dur = durationSec || flowLoopDurationSec(totalLen);
  const pause = pauseSec == null ? FLOW_END_PAUSE_SEC : pauseSec;
  const cycle = dur + pause;
  if (cycle <= 1e-8 || totalLen <= 1e-8) return 0;
  let t = tSec % cycle;
  if (t < 0) t += cycle;
  if (t >= dur) return totalLen;
  return (t / dur) * totalLen;
}

/** 在兩穴之間插入平滑中點（Catmull-Rom），再交給外層做體表投影。 */
export function catmullRom(p0, p1, p2, p3, t) {
  const t2 = t * t;
  const t3 = t2 * t;
  const out = [0, 0, 0];
  for (let i = 0; i < 3; i++) {
    const a = 2 * p1[i];
    const b = -p0[i] + p2[i];
    const c = 2 * p0[i] - 5 * p1[i] + 4 * p2[i] - p3[i];
    const d = -p0[i] + 3 * p1[i] - 3 * p2[i] + p3[i];
    out[i] = 0.5 * (a + b * t + c * t2 + d * t3);
  }
  return out;
}

export function flowCaptionHtml(meta, point, esc) {
  const e = typeof esc === 'function' ? esc : (s) => String(s == null ? '' : s);
  if (!meta) return '';
  const mer = '<span class="pt-2f-flow-mer"><ruby>' + e(meta.short) + '<rt>' + e(meta.shortZy) + '</rt></ruby></span>';
  const acu = point
    ? '<span class="pt-2f-flow-acu"><ruby>' + e(point.name) + '<rt>' + e(point.zhuyin || '') + '</rt></ruby></span>'
    : '';
  return mer + (acu ? '<span class="pt-2f-flow-sep">・</span>' + acu : '');
}

export function flowInfoText(meta, point) {
  if (!meta) return '';
  const mer = meta.name + '・' + meta.direction;
  if (!point) return mer;
  return mer + '・流注 ' + point.name + (point.zhuyin ? '　' + point.zhuyin : '');
}
