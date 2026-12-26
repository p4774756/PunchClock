/**
 * 八段錦 3D 示範：骨骼關鍵幀資料與播放狀態（不碰 DOM、不依賴 Three.js，方便單元測試）。
 *
 * 每個關鍵幀的 bones 以「模型空間（世界軸）」的旋轉描述：
 *   模型面向 -Z、+Y 向上、角色左手在 +X。
 *   x：手臂／前臂 +x 往前擺（-Z）；脊椎／頸／頭 -x 往前彎、+x 往後仰；大腿 +x 往前抬、小腿 -x 往後屈膝；腳掌 +x 蹠屈（踮腳尖）。
 *   z：左上臂 +z 向外側抬高、右上臂 -z 向外側抬高；左大腿 +z 外展、右大腿 -z 外展；脊椎 -z 向左側彎、+z 向右側彎。
 *   y：頭／頸／脊椎 由上往下看逆時針為正；頭 +y 轉向角色左側（+X）。
 * 旋轉依序套用（後者在模型空間左乘），由 meridian-3d.js 轉成四元數並沿骨架階層累積。
 * pelvisY：骨盆沿世界 Y 的位移（公尺），負值下蹲、正值踮腳抬高。
 */

export const QIGONG_BONES = Object.freeze([
  'pelvis', 'spine_01', 'spine_02', 'spine_03', 'neck_01', 'head',
  'clavicle_l', 'upperarm_l', 'lowerarm_l', 'hand_l',
  'clavicle_r', 'upperarm_r', 'lowerarm_r', 'hand_r',
  'thigh_l', 'calf_l', 'foot_l', 'ball_l',
  'thigh_r', 'calf_r', 'foot_r', 'ball_r',
  'index_01_l', 'index_02_l', 'index_03_l', 'middle_01_l', 'middle_02_l', 'middle_03_l',
  'ring_01_l', 'ring_02_l', 'ring_03_l', 'pinky_01_l', 'pinky_02_l', 'pinky_03_l',
  'thumb_01_l', 'thumb_02_l', 'thumb_03_l',
  'index_01_r', 'index_02_r', 'index_03_r', 'middle_01_r', 'middle_02_r', 'middle_03_r',
  'ring_01_r', 'ring_02_r', 'ring_03_r', 'pinky_01_r', 'pinky_02_r', 'pinky_03_r',
  'thumb_01_r', 'thumb_02_r', 'thumb_03_r',
]);

const BONE_SET = new Set(QIGONG_BONES);

export const QIGONG_SPEEDS = Object.freeze([0.5, 1, 1.5]);

const D = Math.PI / 180;

export function easeInOutSine(t) {
  const x = t < 0 ? 0 : (t > 1 ? 1 : t);
  return 0.5 - 0.5 * Math.cos(Math.PI * x);
}

function axisQuat(axis, deg) {
  const h = deg * D * 0.5;
  const s = Math.sin(h);
  if (axis === 'x') return [s, 0, 0, Math.cos(h)];
  if (axis === 'y') return [0, s, 0, Math.cos(h)];
  return [0, 0, s, Math.cos(h)];
}

export function quatMul(a, b) {
  const [ax, ay, az, aw] = a;
  const [bx, by, bz, bw] = b;
  return [
    aw * bx + ax * bw + ay * bz - az * by,
    aw * by - ax * bz + ay * bw + az * bx,
    aw * bz + ax * by - ay * bx + az * bw,
    aw * bw - ax * bx - ay * by - az * bz,
  ];
}

export function quatNormalize(q) {
  const n = Math.hypot(q[0], q[1], q[2], q[3]);
  if (!Number.isFinite(n) || n < 1e-12) return [0, 0, 0, 1];
  return [q[0] / n, q[1] / n, q[2] / n, q[3] / n];
}

export function quatSlerp(a, b, t) {
  let bx = b[0], by = b[1], bz = b[2], bw = b[3];
  let cos = a[0] * bx + a[1] * by + a[2] * bz + a[3] * bw;
  if (cos < 0) { cos = -cos; bx = -bx; by = -by; bz = -bz; bw = -bw; }
  let s0, s1;
  if (cos > 0.9995) {
    s0 = 1 - t; s1 = t;
  } else {
    const theta = Math.acos(Math.min(1, cos));
    const sin = Math.sin(theta);
    s0 = Math.sin((1 - t) * theta) / sin;
    s1 = Math.sin(t * theta) / sin;
  }
  return quatNormalize([s0 * a[0] + s1 * bx, s0 * a[1] + s1 * by, s0 * a[2] + s1 * bz, s0 * a[3] + s1 * bw]);
}

/** 把 { x, y, z }（度）依 x → y → z 順序組成模型空間四元數。 */
export function rotToQuat(rot) {
  let q = [0, 0, 0, 1];
  if (!rot) return q;
  for (const axis of ['x', 'y', 'z']) {
    const v = Number(rot[axis]);
    if (Number.isFinite(v) && Math.abs(v) > 1e-6) q = quatMul(axisQuat(axis, v), q);
  }
  return quatNormalize(q);
}

const NEUTRAL = Object.freeze({});

// ── 常用姿勢片段 ──
const HORSE = Object.freeze({
  thigh_l: { z: 24, x: 28 }, thigh_r: { z: -24, x: 28 },
  calf_l: { x: -58 }, calf_r: { x: -58 },
  foot_l: { x: 30, z: -7 }, foot_r: { x: 30, z: 7 },
});
const HORSE_DROP = -0.15;

function merge(...parts) {
  const out = {};
  for (const p of parts) for (const k of Object.keys(p || {})) out[k] = Object.assign({}, out[k], p[k]);
  return out;
}

function mirrorRot(rot) {
  const o = {};
  if (rot.x !== undefined) o.x = rot.x;
  if (rot.y !== undefined) o.y = -rot.y;
  if (rot.z !== undefined) o.z = -rot.z;
  return o;
}

/** 左右鏡像：左右骨互換並反轉 y／z 旋轉，中央骨只反轉 y／z。 */
export function mirrorBones(bones) {
  const out = {};
  for (const [name, rot] of Object.entries(bones || {})) {
    const swapped = name.endsWith('_l') ? name.slice(0, -2) + '_r' : (name.endsWith('_r') ? name.slice(0, -2) + '_l' : name);
    out[swapped] = mirrorRot(rot);
  }
  return out;
}

// 第一式
const F1_FRONT = {
  clavicle_l: { x: -4 }, clavicle_r: { x: -4 },
  upperarm_l: { x: 28, z: -18 }, upperarm_r: { x: 28, z: 18 },
  lowerarm_l: { x: 78, z: -8 }, lowerarm_r: { x: 78, z: 8 },
  hand_l: { x: -12 }, hand_r: { x: -12 },
};
const F1_LIFT = {
  clavicle_l: { z: 6 }, clavicle_r: { z: -6 },
  upperarm_l: { x: 36, z: 42 }, upperarm_r: { x: 36, z: -42 },
  lowerarm_l: { x: 48 }, lowerarm_r: { x: 48 },
  hand_l: { x: -10 }, hand_r: { x: -10 },
};
const F1_UP = {
  clavicle_l: { z: 8 }, clavicle_r: { z: -8 },
  upperarm_l: { z: 158, x: 4 }, upperarm_r: { z: -158, x: 4 },
  lowerarm_l: { z: 2 }, lowerarm_r: { z: -2 },
  hand_l: { x: -18 }, hand_r: { x: -18 },
  spine_02: { x: 4 }, spine_03: { x: 4 }, neck_01: { x: 8 }, head: { x: 10 },
};
const F1_SIDE_UP = {
  clavicle_l: { z: 14 }, clavicle_r: { z: -14 },
  upperarm_l: { z: 128 }, upperarm_r: { z: -128 },
};
const F1_SIDE_MID = {
  upperarm_l: { z: 62 }, upperarm_r: { z: -62 },
};

// 第二式：左開弓（左手向左推出，右手拉弦至胸前，頭向左轉看左手）
const F2_READY = merge(HORSE, {
  upperarm_l: { x: 42, z: -8 }, upperarm_r: { x: 42, z: 8 },
  lowerarm_l: { x: 70, z: -30 }, lowerarm_r: { x: 70, z: 30 },
});
const F2_LEFT = merge(HORSE, {
  clavicle_l: { y: 8 }, clavicle_r: { y: 22 },
  upperarm_l: { z: 86, x: 4 }, lowerarm_l: { z: 2 }, hand_l: { y: 0 },
  upperarm_r: { x: 36, z: -28 }, lowerarm_r: { x: 108, z: 18 },
  spine_02: { y: 8 }, spine_03: { y: 12 }, neck_01: { y: 14 }, head: { y: 12 },
});

// 第三式：左手上舉、右手下按
const F3_PREP = {
  upperarm_l: { x: 30, z: -6 }, upperarm_r: { x: 30, z: 6 },
  lowerarm_l: { x: 62, z: -30 }, lowerarm_r: { x: 62, z: 30 },
};
const F3_LEFT_UP = {
  clavicle_l: { z: 20 },
  upperarm_l: { z: 168, x: 4 }, lowerarm_l: { z: 4 }, hand_l: { z: -60 },
  upperarm_r: { x: 6, z: 8 }, lowerarm_r: { x: 8 }, hand_r: { x: -55 },
  spine_02: { x: 3 }, head: { x: 4 },
};

// 第四式：往後瞧
const F4_OPEN = {
  upperarm_l: { z: 14, y: 18 }, upperarm_r: { z: -14, y: -18 },
  lowerarm_l: { y: 25 }, lowerarm_r: { y: -25 },
  spine_03: { x: 3 },
};
const F4_LEFT = merge(F4_OPEN, {
  spine_02: { y: 10 }, spine_03: { y: 14 }, neck_01: { y: 14 }, head: { y: 12 },
});

// 第五式：搖頭擺尾
const F5_HORSE = merge(HORSE, {
  upperarm_l: { z: 10, x: 6 }, upperarm_r: { z: -10, x: 6 },
  lowerarm_l: { x: 6 }, lowerarm_r: { x: 6 },
});
const F5_LEFT = merge(F5_HORSE, {
  spine_01: { z: -14, y: 8 }, spine_02: { z: -12, y: 8 }, spine_03: { z: -8, y: 6 },
  neck_01: { z: -8, y: 14 }, head: { z: -8, y: 16 },
});
const F5_FRONT = merge(F5_HORSE, {
  spine_01: { x: -16 }, spine_02: { x: -12 }, spine_03: { x: -8 }, neck_01: { x: -6 }, head: { x: 4 },
});
const F5_RIGHT = mirrorBones(F5_LEFT);

// 第六式：兩手攀足
const F6_UP = {
  clavicle_l: { z: 20 }, clavicle_r: { z: -20 },
  upperarm_l: { z: 166, x: 4 }, upperarm_r: { z: -166, x: 4 },
  spine_02: { x: 4 },
};
const F6_CHEST = {
  clavicle_l: { z: 4 }, clavicle_r: { z: -4 },
  upperarm_l: { z: 150, x: 6 }, upperarm_r: { z: -150, x: 6 },
  spine_01: { x: -6 },
};
const F6_BEND = {
  spine_01: { x: -66 }, spine_02: { x: -38 }, spine_03: { x: -16 }, neck_01: { x: 8 }, head: { x: 12 },
  thigh_l: { x: 36 }, thigh_r: { x: 36 },
  calf_l: { x: -72 }, calf_r: { x: -72 },
  foot_l: { x: 36 }, foot_r: { x: 36 },
  upperarm_l: { x: 96, z: -6 }, upperarm_r: { x: 96, z: 6 },
  lowerarm_l: { x: 4 }, lowerarm_r: { x: 4 },
};

// 第七式：攢拳怒目
const F7_GUARD = merge(HORSE, {
  upperarm_l: { x: 8, z: 6 }, upperarm_r: { x: 8, z: -6 },
  lowerarm_l: { x: 128, z: -18 }, lowerarm_r: { x: 128, z: 18 },
});
const F7_LEFT = merge(F7_GUARD, {
  clavicle_l: { y: -6 },
  upperarm_l: { x: 84, z: -4 }, lowerarm_l: { x: 6 },
  spine_03: { y: -6 }, head: { y: -4 },
});
const F7_RIGHT = mirrorBones(F7_LEFT);

// 第八式：背後七顛
const F8_RISE = {
  foot_l: { x: 32 }, foot_r: { x: 32 },
  ball_l: { x: -32 }, ball_r: { x: -32 },
  upperarm_l: { z: 4 }, upperarm_r: { z: -4 },
};
const F8_UP = 0.045;

function kf(t, cue, bones, pelvisY = 0) {
  return { t, cue, bones: bones || NEUTRAL, pelvisY };
}

export const BADUANJIN_FORMS = Object.freeze([
  {
    id: 1, title: '第一式 兩手托天理三焦', short: '兩手托天理三焦', meridian: 'TE', duration: 9,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.16, '兩手腹前交叉，掌心向上', F1_FRONT),
      kf(0.28, '兩手由腹前向上托起', F1_LIFT),
      kf(0.40, '緩緩上托至頭頂，翻掌向上', F1_UP, 0.012),
      kf(0.56, '稍作停留，抬頭看手背', F1_UP, 0.012),
      kf(0.70, '兩手分開，由兩側下落', F1_SIDE_UP),
      kf(0.84, '兩手繼續下落', F1_SIDE_MID),
      kf(1, '回到預備勢', NEUTRAL),
    ],
  },
  {
    id: 2, title: '第二式 左右開弓似射雕', short: '左右開弓似射雕', meridian: 'LU', duration: 10,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.12, '下蹲成馬步，兩手胸前交叉', F2_READY, HORSE_DROP),
      kf(0.32, '左開弓：左手向左推出，右手拉弦', F2_LEFT, HORSE_DROP),
      kf(0.44, '左開弓，目視左手', F2_LEFT, HORSE_DROP),
      kf(0.54, '收回胸前', F2_READY, HORSE_DROP),
      kf(0.74, '右開弓：右手向右推出，左手拉弦', mirrorBones(F2_LEFT), HORSE_DROP),
      kf(0.84, '右開弓，目視右手', mirrorBones(F2_LEFT), HORSE_DROP),
      kf(0.92, '收回胸前', F2_READY, HORSE_DROP),
      kf(1, '回到預備勢', NEUTRAL),
    ],
  },
  {
    id: 3, title: '第三式 調理脾胃須單舉', short: '調理脾胃須單舉', meridian: 'SP', duration: 10,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.10, '兩手腹前，掌心向上', F3_PREP),
      kf(0.30, '左手上舉翻掌，右手下按', F3_LEFT_UP),
      kf(0.42, '左上舉、右下按，稍作停留', F3_LEFT_UP),
      kf(0.52, '兩手回到腹前', F3_PREP),
      kf(0.72, '右手上舉翻掌，左手下按', mirrorBones(F3_LEFT_UP)),
      kf(0.84, '右上舉、左下按，稍作停留', mirrorBones(F3_LEFT_UP)),
      kf(1, '回到預備勢', NEUTRAL),
    ],
  },
  {
    id: 4, title: '第四式 五勞七傷往後瞧', short: '五勞七傷往後瞧', meridian: 'BL', duration: 9,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.12, '兩臂微開，掌心向外', F4_OPEN),
      kf(0.32, '頭慢慢向左轉，往後瞧', F4_LEFT),
      kf(0.46, '往左後方瞧，稍作停留', F4_LEFT),
      kf(0.58, '回到正前方', F4_OPEN),
      kf(0.76, '頭慢慢向右轉，往後瞧', mirrorBones(F4_LEFT)),
      kf(0.88, '往右後方瞧，稍作停留', mirrorBones(F4_LEFT)),
      kf(1, '回到預備勢', NEUTRAL),
    ],
  },
  {
    id: 5, title: '第五式 搖頭擺尾去心火', short: '搖頭擺尾去心火', meridian: 'HT', duration: 10,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.12, '下蹲成馬步，兩手扶大腿', F5_HORSE, HORSE_DROP),
      kf(0.30, '重心左移，頭與上身向左擺', F5_LEFT, HORSE_DROP),
      kf(0.46, '經前方向右擺', F5_FRONT, HORSE_DROP),
      kf(0.62, '重心右移，頭與上身向右擺', F5_RIGHT, HORSE_DROP),
      kf(0.76, '回到中間', F5_HORSE, HORSE_DROP),
      kf(1, '回到預備勢', NEUTRAL),
    ],
  },
  {
    id: 6, title: '第六式 兩手攀足固腎腰', short: '兩手攀足固腎腰', meridian: 'KI', duration: 10,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.18, '兩手由兩側上舉至頭頂', F6_UP),
      kf(0.32, '兩手沿面前下落至胸前', F6_CHEST),
      kf(0.52, '上身前屈，兩手沿腿下攀', F6_BEND, -0.13),
      kf(0.64, '攀足，稍作停留', F6_BEND, -0.13),
      kf(0.82, '慢慢直腰，兩手回到頭頂', F6_UP),
      kf(1, '兩手由兩側落下，回到預備勢', NEUTRAL),
    ],
  },
  {
    id: 7, title: '第七式 攢拳怒目增氣力', short: '攢拳怒目增氣力', meridian: 'LR', duration: 10,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.12, '下蹲成馬步，兩拳抱於腰側', F7_GUARD, HORSE_DROP),
      kf(0.30, '左拳向前衝出', F7_LEFT, HORSE_DROP),
      kf(0.42, '左拳衝出，稍作停留', F7_LEFT, HORSE_DROP),
      kf(0.52, '左拳收回腰側', F7_GUARD, HORSE_DROP),
      kf(0.70, '右拳向前衝出', F7_RIGHT, HORSE_DROP),
      kf(0.82, '右拳衝出，稍作停留', F7_RIGHT, HORSE_DROP),
      kf(0.90, '右拳收回腰側', F7_GUARD, HORSE_DROP),
      kf(1, '回到預備勢', NEUTRAL),
    ],
  },
  {
    id: 8, title: '第八式 背後七顛百病消', short: '背後七顛百病消', meridian: 'GV', duration: 8,
    frames: [
      kf(0, '預備勢', NEUTRAL),
      kf(0.16, '兩腳跟提起', F8_RISE, F8_UP),
      kf(0.28, '腳跟下落，輕震地面', NEUTRAL, -0.006),
      kf(0.40, '兩腳跟提起', F8_RISE, F8_UP),
      kf(0.52, '腳跟下落，輕震地面', NEUTRAL, -0.006),
      kf(0.64, '兩腳跟提起', F8_RISE, F8_UP),
      kf(0.76, '腳跟下落，輕震地面', NEUTRAL, -0.006),
      kf(1, '回到預備勢', NEUTRAL),
    ],
  },
].map((f) => Object.freeze(Object.assign(f, { frames: Object.freeze(f.frames.map((k) => Object.freeze(k))) }))));

export function getBaduanjinForm(id) {
  const n = Number(id);
  return BADUANJIN_FORMS.find((f) => f.id === n) || null;
}

/** 檢查所有關鍵幀只用已知骨頭、時間遞增且頭尾為 0／1。 */
export function validateBaduanjinForms(forms = BADUANJIN_FORMS) {
  const errors = [];
  if (!Array.isArray(forms) || forms.length !== 8) errors.push('八段錦應有 8 式');
  (forms || []).forEach((f, i) => {
    if (f.id !== i + 1) errors.push('式次不連續：' + f.id);
    if (!(f.duration >= 6 && f.duration <= 12)) errors.push(f.title + ' 長度不在 6～12 秒');
    if (!f.meridian) errors.push(f.title + ' 缺少對應經絡');
    const fr = f.frames || [];
    if (fr.length < 3) errors.push(f.title + ' 關鍵幀太少');
    if (fr.length && (fr[0].t !== 0 || fr[fr.length - 1].t !== 1)) errors.push(f.title + ' 頭尾時間應為 0 與 1');
    for (let k = 1; k < fr.length; k++) if (!(fr[k].t > fr[k - 1].t)) errors.push(f.title + ' 關鍵幀時間未遞增');
    for (const k of fr) {
      if (!Number.isFinite(k.pelvisY) || Math.abs(k.pelvisY) > 0.25) errors.push(f.title + ' 骨盆位移超出範圍');
      for (const [bone, rot] of Object.entries(k.bones || {})) {
        if (!BONE_SET.has(bone)) errors.push(f.title + ' 未知骨頭 ' + bone);
        for (const [ax, v] of Object.entries(rot || {})) {
          if (!['x', 'y', 'z'].includes(ax) || !Number.isFinite(v) || Math.abs(v) > 180) errors.push(f.title + ' ' + bone + ' 旋轉不合法');
        }
      }
    }
  });
  return errors;
}

function frameQuats(frame) {
  const out = {};
  for (const bone of QIGONG_BONES) out[bone] = rotToQuat(frame.bones ? frame.bones[bone] : null);
  return out;
}

const frameCache = new WeakMap();
function cachedQuats(frame) {
  let q = frameCache.get(frame);
  if (!q) { q = frameQuats(frame); frameCache.set(frame, q); }
  return q;
}

/**
 * 取某一式在進度 u（0～1）的姿勢。
 * 回傳 { quats: { bone: [x,y,z,w] }, pelvisY, cue, form, u }；四元數為模型空間、相對綁定姿勢的旋轉。
 */
export function sampleBaduanjinPose(formId, u) {
  const form = getBaduanjinForm(formId);
  if (!form) return null;
  const t = Math.max(0, Math.min(1, Number(u) || 0));
  const fr = form.frames;
  let i = 0;
  while (i < fr.length - 2 && t > fr[i + 1].t) i++;
  const a = fr[i];
  const b = fr[i + 1];
  const span = b.t - a.t;
  const raw = span > 0 ? (t - a.t) / span : 0;
  const e = easeInOutSine(raw);
  const qa = cachedQuats(a);
  const qb = cachedQuats(b);
  const quats = {};
  for (const bone of QIGONG_BONES) quats[bone] = quatSlerp(qa[bone], qb[bone], e);
  const pelvisY = a.pelvisY + (b.pelvisY - a.pelvisY) * e;
  const cue = raw < 0.5 ? a.cue : b.cue;
  return { quats, pelvisY, cue, form: form.id, title: form.title, meridian: form.meridian, u: t };
}

/** 解析 #/3d/baduanjin/<1..8|all>；不是示範網址時回傳 null。 */
export function parseBaduanjinDemoHash(hash) {
  const m = /^#\/3d\/baduanjin(?:\/([^/?#]*))?\/?$/i.exec(String(hash || '').trim());
  if (!m) return null;
  const seg = (m[1] || '').toLowerCase();
  if (seg === 'all') return { form: 1, all: true };
  if (/^[1-8]$/.test(seg)) return { form: Number(seg), all: false };
  return null;
}

export function baduanjinDemoHash(form, all) {
  if (all) return '#/3d/baduanjin/all';
  const n = Math.max(1, Math.min(8, Number(form) || 1));
  return '#/3d/baduanjin/' + n;
}

/**
 * 播放狀態機：時間以秒計，由呼叫端餵入經過時間。
 * mode: 'single' 單式循環｜'all' 全套連播（第八式後回到第一式）。
 */
export function createBaduanjinPlayer(opts = {}) {
  const st = {
    form: Math.max(1, Math.min(8, Number(opts.form) || 1)),
    mode: opts.all ? 'all' : 'single',
    playing: opts.playing !== false,
    speed: QIGONG_SPEEDS.includes(opts.speed) ? opts.speed : 1,
    time: 0,
  };
  function duration() { return getBaduanjinForm(st.form).duration; }
  function advance(dt) {
    if (!st.playing) return;
    const d = Number(dt);
    if (!Number.isFinite(d) || d <= 0) return;
    st.time += d * st.speed;
    let guard = 0;
    while (st.time >= duration() && guard++ < 64) {
      if (st.mode === 'all') {
        st.time -= duration();
        st.form = st.form >= 8 ? 1 : st.form + 1;
      } else {
        st.time -= duration();
      }
    }
  }
  return {
    state: () => Object.assign({}, st, { progress: st.time / duration() }),
    advance,
    play() { st.playing = true; },
    pause() { st.playing = false; },
    toggle() { st.playing = !st.playing; return st.playing; },
    next() { st.form = st.form >= 8 ? 1 : st.form + 1; st.time = 0; },
    prev() { st.form = st.form <= 1 ? 8 : st.form - 1; st.time = 0; },
    goto(form, all) {
      st.form = Math.max(1, Math.min(8, Number(form) || 1));
      if (all !== undefined) st.mode = all ? 'all' : 'single';
      st.time = 0;
      st.playing = true;
    },
    seek(u) { st.time = Math.max(0, Math.min(0.9999, Number(u) || 0)) * duration(); },
    cycleSpeed() {
      const i = QIGONG_SPEEDS.indexOf(st.speed);
      st.speed = QIGONG_SPEEDS[(i + 1) % QIGONG_SPEEDS.length];
      return st.speed;
    },
    toggleMode() { st.mode = st.mode === 'all' ? 'single' : 'all'; return st.mode; },
    sample() { return sampleBaduanjinPose(st.form, st.time / duration()); },
  };
}

// ══════════ 易筋經（12 勢）與六字訣（6 訣）3D 示範 ══════════
// 沿用八段錦的骨骼軸向、馬步、踮腳與前彎姿勢片段；左右交替的勢以 mirrorBones 產生另一邊。

const STAND = NEUTRAL;
// 兩掌在胸前合十（韋馱獻杵第一勢）
const PRAY = {
  clavicle_l: { x: -4 }, clavicle_r: { x: -4 },
  upperarm_l: { x: 30, z: -16 }, upperarm_r: { x: 30, z: 16 },
  lowerarm_l: { x: 92, z: -22 }, lowerarm_r: { x: 92, z: 22 },
  hand_l: { x: -10, z: -30 }, hand_r: { x: -10, z: 30 },
};
// 兩臂向前平舉
const ARMS_FWD = {
  upperarm_l: { x: 84, z: -4 }, upperarm_r: { x: 84, z: 4 },
  lowerarm_l: { x: 4 }, lowerarm_r: { x: 4 },
};
// 兩臂向左右平舉，與肩同高，掌心向外推
const ARMS_SIDE = {
  clavicle_l: { z: 4 }, clavicle_r: { z: -4 },
  upperarm_l: { z: 86 }, upperarm_r: { z: -86 },
  lowerarm_l: { y: -10 }, lowerarm_r: { y: 10 },
  hand_l: { y: 80 }, hand_r: { y: -80 },
};
// 兩臂上托至頭頂（雙手平行，不交叉）
const ARMS_UP = {
  clavicle_l: { z: 8 }, clavicle_r: { z: -8 },
  upperarm_l: { z: 158, x: 4 }, upperarm_r: { z: -158, x: 4 },
  lowerarm_l: { z: 2 }, lowerarm_r: { z: -2 },
  hand_l: { x: -18 }, hand_r: { x: -18 },
  spine_02: { x: 3 }, spine_03: { x: 3 }, neck_01: { x: 6 }, head: { x: 8 },
};
const ARMS_SIDE_MID = {
  upperarm_l: { z: 70, x: 6 }, upperarm_r: { z: -70, x: 6 },
  lowerarm_l: { x: 6 }, lowerarm_r: { x: 6 },
};
// 踮腳：腳跟提起
const HEEL_UP = { foot_l: { x: 32 }, foot_r: { x: 32 }, ball_l: { x: -32 }, ball_r: { x: -32 } };
const HEEL_RISE = F8_UP;
// 兩拳抱於腰側
const FISTS_WAIST = {
  upperarm_l: { x: 4, z: 8 }, upperarm_r: { x: 4, z: -8 },
  lowerarm_l: { x: 118, z: -22 }, lowerarm_r: { x: 118, z: 22 },
};
// 兩掌收在腰側（出爪亮翅）
const PALMS_WAIST = FISTS_WAIST;
// 兩掌向前推出，指尖向上
const PALMS_PUSH = {
  clavicle_l: { x: -4 }, clavicle_r: { x: -4 },
  upperarm_l: { x: 70, z: -8 }, upperarm_r: { x: 70, z: 8 },
  lowerarm_l: { x: 16, z: -6 }, lowerarm_r: { x: 16, z: 6 },
  hand_l: { x: -70 }, hand_r: { x: -70 },
};
// 兩手在胸前，掌心相對（六字訣起手）
const CHEST_PALMS = {
  clavicle_l: { x: -3 }, clavicle_r: { x: -3 },
  upperarm_l: { x: 34, z: -14 }, upperarm_r: { x: 34, z: 14 },
  lowerarm_l: { x: 86, z: -16 }, lowerarm_r: { x: 86, z: 16 },
  hand_l: { z: -20 }, hand_r: { z: 20 },
};
// 兩手腹前，掌心向上
const BELLY_PALMS = {
  upperarm_l: { x: 26, z: -6 }, upperarm_r: { x: 26, z: 6 },
  lowerarm_l: { x: 64, z: -28 }, lowerarm_r: { x: 64, z: 28 },
  hand_l: { x: -20 }, hand_r: { x: -20 },
};
// 微屈膝
const SOFT_KNEES = {
  thigh_l: { x: 12 }, thigh_r: { x: 12 },
  calf_l: { x: -24 }, calf_r: { x: -24 },
  foot_l: { x: 12 }, foot_r: { x: 12 },
};
const SOFT_DROP = -0.035;

// 弓步：前腳（左）屈膝，後腳伸直
const BOW_L = {
  thigh_l: { x: 40, z: 6 }, calf_l: { x: -62 }, foot_l: { x: 22, z: -3 },
  thigh_r: { x: -16, z: -4 }, calf_r: { x: -6 }, foot_r: { x: 8 },
};
const BOW_DROP = -0.11;

// ── 易筋經第四勢：摘星換斗（右側手臂上舉過頭，左手握拳貼腰後）──
const STAR_R = {
  clavicle_r: { z: -10 },
  upperarm_r: { z: -150, x: 14 }, lowerarm_r: { z: -14, x: 10 }, hand_r: { x: 30 },
  upperarm_l: { x: -32, z: -14 }, lowerarm_l: { x: 48, y: 40 },
  spine_02: { y: -6, x: 3 }, spine_03: { y: -6, x: 3 }, neck_01: { x: 8, y: -6 }, head: { x: 12, y: -8 },
};
// ── 第五勢：倒拽九牛尾（左弓步，左拳在前下收，右拳在後上拉）──
const OX_READY_L = merge(BOW_L, {
  upperarm_l: { x: 70, z: 10 }, lowerarm_l: { x: 20 },
  upperarm_r: { x: -30, z: -12 }, lowerarm_r: { x: 16 },
  spine_03: { y: 6 }, head: { y: 6 },
});
const OX_PULL_L = merge(BOW_L, {
  upperarm_l: { x: 34, z: -6 }, lowerarm_l: { x: 78, z: -10 },
  upperarm_r: { x: -34, z: -22 }, lowerarm_r: { x: 70 },
  spine_02: { y: 8 }, spine_03: { y: 10 }, neck_01: { y: 10 }, head: { y: 10 },
});
// ── 第七勢：九鬼拔馬刀（右手繞過頭頂按頸後，左手在背後上托，頭向左轉）──
const BLADE_R = {
  clavicle_r: { z: -8 },
  upperarm_r: { z: -146, x: -16 }, lowerarm_r: { z: -70, x: 20 }, hand_r: { x: 10 },
  upperarm_l: { x: -34, z: -14 }, lowerarm_l: { x: 52, y: 40 },
  spine_02: { y: -8, x: 2 }, spine_03: { y: -8, x: 3 }, neck_01: { y: 12 }, head: { y: 12 },
};
// ── 第八勢：三盤落地 ──
const SQUAT_PRESS = merge(HORSE, {
  upperarm_l: { x: 30, z: 10 }, upperarm_r: { x: 30, z: -10 },
  lowerarm_l: { x: 14 }, lowerarm_r: { x: 14 },
  hand_l: { x: -40 }, hand_r: { x: -40 },
});
const RISE_LIFT = {
  upperarm_l: { x: 30, z: 6 }, upperarm_r: { x: 30, z: -6 },
  lowerarm_l: { x: 50, z: -20 }, lowerarm_r: { x: 50, z: 20 },
  hand_l: { x: -10 }, hand_r: { x: -10 },
};
const WIDE_STAND = {
  thigh_l: { z: 12 }, thigh_r: { z: -12 },
};
// ── 第九勢：青龍探爪（右手前伸再向右下探）──
const CLAW_FWD_R = {
  upperarm_l: { x: 4, z: 8 }, lowerarm_l: { x: 118, z: -22 },
  clavicle_r: { y: 10 },
  upperarm_r: { x: 80, z: 24 }, lowerarm_r: { x: 8 },
  spine_02: { y: 6 }, spine_03: { y: 8 }, head: { y: 6 },
};
const CLAW_SIDE_R = {
  upperarm_l: { x: 4, z: 8 }, lowerarm_l: { x: 118, z: -22 },
  upperarm_r: { x: 40, z: -60 }, lowerarm_r: { x: 10 },
  spine_01: { y: -8, z: 6 }, spine_02: { y: -10, z: 6 }, spine_03: { y: -8 }, neck_01: { y: -8 }, head: { y: -8, x: -6 },
};
// ── 第十勢：臥虎撲食（左弓步前撲）──
const TIGER_UP_L = merge(BOW_L, {
  upperarm_l: { x: 120, z: -6 }, upperarm_r: { x: 120, z: 6 },
  lowerarm_l: { x: 10 }, lowerarm_r: { x: 10 },
});
const TIGER_POUNCE_L = merge(BOW_L, {
  spine_01: { x: -30 }, spine_02: { x: -18 }, spine_03: { x: -8 }, neck_01: { x: 10 }, head: { x: 12 },
  upperarm_l: { x: 62, z: -8 }, upperarm_r: { x: 62, z: 8 },
  lowerarm_l: { x: 6 }, lowerarm_r: { x: 6 },
  hand_l: { x: -20 }, hand_r: { x: -20 },
});
// ── 第十一勢：打躬（兩掌掩耳，前屈）──
const EARS = {
  clavicle_l: { z: 6 }, clavicle_r: { z: -6 },
  upperarm_l: { z: 118, x: -14 }, upperarm_r: { z: -118, x: -14 },
  lowerarm_l: { z: -118, x: 30 }, lowerarm_r: { z: 118, x: 30 },
};
const BOW_BEND = merge(EARS, SOFT_KNEES, {
  spine_01: { x: -50 }, spine_02: { x: -32 }, spine_03: { x: -14 }, neck_01: { x: -6 }, head: { x: -4 },
});
// ── 第十二勢：掉尾（十指交叉前屈下按，左右擺）──
const TAIL_BEND = merge(SOFT_KNEES, {
  spine_01: { x: -60 }, spine_02: { x: -36 }, spine_03: { x: -14 }, neck_01: { x: 10 }, head: { x: 14 },
  upperarm_l: { x: 92, z: -14 }, upperarm_r: { x: 92, z: 14 },
  lowerarm_l: { x: 4 }, lowerarm_r: { x: 4 },
});
const TAIL_LEFT = merge(TAIL_BEND, {
  spine_01: { z: -12 }, spine_02: { z: -8 },
  upperarm_l: { x: 80, z: -30 }, upperarm_r: { x: 100, z: 4 },
});
const TAIL_RIGHT = mirrorBones(TAIL_LEFT);

function kff(t, cue, bones, pelvisY = 0, fist = 0) {
  return { t, cue, bones: bones || NEUTRAL, pelvisY, fist };
}

const freezeForms = (arr) => Object.freeze(arr.map((f) => Object.freeze(Object.assign(f, { frames: Object.freeze(f.frames.map((k) => Object.freeze(k))) }))));

export const YIJINJING_FORMS = freezeForms([
  {
    id: 1, title: '第一勢 韋馱獻杵第一勢', short: '韋馱獻杵第一勢', meridian: 'CV', duration: 9,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.22, '兩臂由兩側向前平舉，掌心向下', ARMS_FWD),
      kff(0.46, '屈肘，兩掌在胸前相合，指尖向上', PRAY),
      kff(0.70, '沉肩垂肘，寧心安神', PRAY),
      kff(1, '兩掌分開落下，回到預備勢', STAND),
    ],
  },
  {
    id: 2, title: '第二勢 韋馱獻杵第二勢', short: '韋馱獻杵第二勢', meridian: 'LU', duration: 9,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.16, '兩掌在胸前，掌心向前', PRAY),
      kff(0.40, '兩掌向左右推出，與肩同高，腳跟提起', merge(ARMS_SIDE, HEEL_UP), HEEL_RISE),
      kff(0.60, '兩掌外推，擴胸，稍作停留', merge(ARMS_SIDE, HEEL_UP), HEEL_RISE),
      kff(0.82, '兩掌慢慢收回，腳跟落地', PRAY),
      kff(1, '回到預備勢', STAND),
    ],
  },
  {
    id: 3, title: '第三勢 韋馱獻杵第三勢', short: '韋馱獻杵第三勢', meridian: 'TE', duration: 9,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.14, '兩掌在胸前，掌心向上', CHEST_PALMS),
      kff(0.38, '兩掌上托至頭頂上方，腳跟提起，抬頭看手背', merge(ARMS_UP, HEEL_UP), HEEL_RISE),
      kff(0.56, '上托，稍作停留', merge(ARMS_UP, HEEL_UP), HEEL_RISE),
      kff(0.76, '兩掌握拳，由兩側下落，腳跟落地', ARMS_SIDE_MID, 0, 1),
      kff(1, '鬆拳，回到預備勢', STAND),
    ],
  },
  {
    id: 4, title: '第四勢 摘星換斗勢', short: '摘星換斗勢', meridian: 'GB', duration: 11,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.12, '身體右轉，左手握拳貼腰後', NEUTRAL, 0, 1),
      kff(0.30, '右手上擺至頭的右前上方，眼看右手掌心', STAR_R, 0, 1),
      kff(0.42, '摘星換斗，稍作停留', STAR_R, 0, 1),
      kff(0.52, '慢慢還原', STAND),
      kff(0.70, '左手上擺至頭的左前上方，眼看左手掌心', mirrorBones(STAR_R), 0, 1),
      kff(0.82, '摘星換斗，稍作停留', mirrorBones(STAR_R), 0, 1),
      kff(1, '鬆拳，回到預備勢', STAND),
    ],
  },
  {
    id: 5, title: '第五勢 倒拽九牛尾勢', short: '倒拽九牛尾勢', meridian: 'LI', duration: 11,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.14, '左腳向前成左弓步，兩拳前後擺開', OX_READY_L, BOW_DROP, 1),
      kff(0.32, '左拳向內向下收，右拳向外向上拉，倒拽牛尾', OX_PULL_L, BOW_DROP, 1),
      kff(0.42, '前後對拉，稍作停留', OX_PULL_L, BOW_DROP, 1),
      kff(0.52, '收回，換右弓步', STAND),
      kff(0.64, '右腳向前成右弓步，兩拳前後擺開', mirrorBones(OX_READY_L), BOW_DROP, 1),
      kff(0.80, '右拳向內向下收，左拳向外向上拉，倒拽牛尾', mirrorBones(OX_PULL_L), BOW_DROP, 1),
      kff(0.90, '前後對拉，稍作停留', mirrorBones(OX_PULL_L), BOW_DROP, 1),
      kff(1, '鬆拳，回到預備勢', STAND),
    ],
  },
  {
    id: 6, title: '第六勢 出爪亮翅勢', short: '出爪亮翅勢', meridian: 'LU', duration: 9,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.14, '兩腳開立，兩手握拳收在腰側', PALMS_WAIST, 0, 1),
      kff(0.32, '變掌向前推出，指尖向上，像出爪一樣', PALMS_PUSH),
      kff(0.42, '推出，稍作停留', PALMS_PUSH),
      kff(0.56, '兩掌收回腰側', PALMS_WAIST, 0, 1),
      kff(0.72, '再次變掌向前推出', PALMS_PUSH),
      kff(0.82, '推出，稍作停留', PALMS_PUSH),
      kff(1, '兩掌收回，回到預備勢', STAND),
    ],
  },
  {
    id: 7, title: '第七勢 九鬼拔馬刀勢', short: '九鬼拔馬刀勢', meridian: 'GB', duration: 11,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.14, '身體右轉，右手擺到頭後，左手擺到背後', STAND),
      kff(0.32, '右手在頸後下按，左手在背後上托，頭向左轉', BLADE_R),
      kff(0.44, '拔馬刀，挺胸，稍作停留', BLADE_R),
      kff(0.54, '慢慢還原', STAND),
      kff(0.72, '左手在頸後下按，右手在背後上托，頭向右轉', mirrorBones(BLADE_R)),
      kff(0.84, '拔馬刀，挺胸，稍作停留', mirrorBones(BLADE_R)),
      kff(1, '回到預備勢', STAND),
    ],
  },
  {
    id: 8, title: '第八勢 三盤落地勢', short: '三盤落地勢', meridian: 'KI', duration: 10,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.12, '左腳向左開一步，兩腳約三腳寬', WIDE_STAND),
      kff(0.34, '屈膝下蹲，兩掌在兩側下按，上身正直', SQUAT_PRESS, HORSE_DROP),
      kff(0.46, '下蹲下按，稍作停留', SQUAT_PRESS, HORSE_DROP),
      kff(0.68, '兩腿伸直站起，翻掌向上托起', merge(WIDE_STAND, RISE_LIFT)),
      kff(0.84, '再次屈膝下蹲，兩掌下按', SQUAT_PRESS, HORSE_DROP),
      kff(1, '站起，回到預備勢', STAND),
    ],
  },
  {
    id: 9, title: '第九勢 青龍探爪勢', short: '青龍探爪勢', meridian: 'LR', duration: 11,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.12, '左手握拳收在腰側，右手變掌', { upperarm_l: { x: 4, z: 8 }, lowerarm_l: { x: 118, z: -22 } }, 0, 0.5),
      kff(0.26, '右手經身體左側向前伸出', CLAW_FWD_R, 0, 0.5),
      kff(0.40, '右手向右擺，變龍爪向右下方探出，身體隨之右轉', CLAW_SIDE_R, 0, 0.5),
      kff(0.50, '探爪，稍作停留', CLAW_SIDE_R, 0, 0.5),
      kff(0.58, '慢慢還原', STAND),
      kff(0.70, '左手經身體右側向前伸出', mirrorBones(CLAW_FWD_R), 0, 0.5),
      kff(0.82, '左手向左擺，變龍爪向左下方探出，身體隨之左轉', mirrorBones(CLAW_SIDE_R), 0, 0.5),
      kff(0.90, '探爪，稍作停留', mirrorBones(CLAW_SIDE_R), 0, 0.5),
      kff(1, '回到預備勢', STAND),
    ],
  },
  {
    id: 10, title: '第十勢 臥虎撲食勢', short: '臥虎撲食勢', meridian: 'GV', duration: 11,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.12, '左腳向前成左弓步，兩手握拳收在腰側', merge(BOW_L, FISTS_WAIST), BOW_DROP, 1),
      kff(0.24, '兩拳變掌，向前向上劃弧', TIGER_UP_L, BOW_DROP),
      kff(0.38, '兩掌向前下方撲按，上身隨之前俯', TIGER_POUNCE_L, BOW_DROP - 0.02),
      kff(0.46, '撲按，稍作停留', TIGER_POUNCE_L, BOW_DROP - 0.02),
      kff(0.54, '上身抬起，收回，換右弓步', STAND),
      kff(0.64, '右腳向前成右弓步，兩掌向前向上劃弧', mirrorBones(TIGER_UP_L), BOW_DROP),
      kff(0.78, '兩掌向前下方撲按，上身隨之前俯', mirrorBones(TIGER_POUNCE_L), BOW_DROP - 0.02),
      kff(0.86, '撲按，稍作停留', mirrorBones(TIGER_POUNCE_L), BOW_DROP - 0.02),
      kff(1, '回到預備勢', STAND),
    ],
  },
  {
    id: 11, title: '第十一勢 打躬勢', short: '打躬勢', meridian: 'KI', duration: 10,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.16, '兩手由兩側向上擺至頭頂上方', ARMS_UP),
      kff(0.28, '屈肘，兩掌掩住兩耳，兩手抱頭', EARS),
      kff(0.46, '上身慢慢向前彎，低頭，兩膝微屈', BOW_BEND, SOFT_DROP - 0.03),
      kff(0.56, '前屈，稍作停留', BOW_BEND, SOFT_DROP - 0.03),
      kff(0.72, '慢慢起身，兩手仍抱頭', EARS),
      kff(0.82, '再次向前彎', BOW_BEND, SOFT_DROP - 0.03),
      kff(0.92, '慢慢起身', EARS),
      kff(1, '兩手落下，回到預備勢', STAND),
    ],
  },
  {
    id: 12, title: '第十二勢 掉尾勢', short: '掉尾勢', meridian: 'BL', duration: 11,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.14, '兩手十指交叉，由胸前向上托到頭頂上方', ARMS_UP),
      kff(0.34, '兩手向前向下按，上身隨之向前彎', TAIL_BEND, SOFT_DROP - 0.04),
      kff(0.48, '上身向左擺動，像掉尾一樣', TAIL_LEFT, SOFT_DROP - 0.04),
      kff(0.62, '上身向右擺動，像掉尾一樣', TAIL_RIGHT, SOFT_DROP - 0.04),
      kff(0.72, '回到中間', TAIL_BEND, SOFT_DROP - 0.04),
      kff(0.88, '慢慢起身，兩手向上', ARMS_UP),
      kff(1, '兩手落下，回到預備勢', STAND),
    ],
  },
]);

// ── 六字訣 ──
const XU_LEFT = merge(CHEST_PALMS, {
  clavicle_l: { y: 6 },
  upperarm_l: { z: 80, x: 6 }, lowerarm_l: { z: 4 }, hand_l: { y: 70 },
  spine_03: { y: 8 }, neck_01: { y: 8 }, head: { y: 8 },
});
const HE_PUSH = {
  clavicle_l: { x: -4 }, clavicle_r: { x: -4 },
  upperarm_l: { x: 76, z: -6 }, upperarm_r: { x: 76, z: 6 },
  lowerarm_l: { x: 10 }, lowerarm_r: { x: 10 },
  hand_l: { x: -60 }, hand_r: { x: -60 },
};
const HE_DOWN = {
  upperarm_l: { x: 30, z: -4 }, upperarm_r: { x: 30, z: 4 },
  lowerarm_l: { x: 30 }, lowerarm_r: { x: 30 },
  hand_l: { x: 20 }, hand_r: { x: 20 },
};
// 呼字訣：左下按、右上托
const HU_LEFT = {
  upperarm_l: { x: 24, z: 4 }, lowerarm_l: { x: 30, z: -20 }, hand_l: { x: -30 },
  clavicle_r: { z: -6 },
  upperarm_r: { x: 40, z: -10 }, lowerarm_r: { x: 80, z: 20 }, hand_r: { x: -10 },
};
const XI_OPEN = {
  clavicle_l: { z: 4 }, clavicle_r: { z: -4 },
  upperarm_l: { z: 80, x: 10 }, upperarm_r: { z: -80, x: 10 },
  lowerarm_l: { x: 6 }, lowerarm_r: { x: 6 },
  hand_l: { y: 70 }, hand_r: { y: -70 },
  spine_03: { x: 3 },
};
const CHUI_SQUAT = merge(HORSE, {
  upperarm_l: { x: 24, z: 6 }, upperarm_r: { x: 24, z: -6 },
  lowerarm_l: { x: 10 }, lowerarm_r: { x: 10 },
  hand_l: { x: -30 }, hand_r: { x: -30 },
});

export const LIUZIJUE_FORMS = freezeForms([
  {
    id: 1, title: '第一訣 噓字訣', short: '噓字訣', meridian: 'LR', duration: 10,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.14, '兩手慢慢向前向上舉起，到胸前兩掌相對', CHEST_PALMS),
      kff(0.34, '左手向左推出，掌心向外，口吐「噓」字', XU_LEFT),
      kff(0.44, '吐「噓」，稍作停留', XU_LEFT),
      kff(0.54, '左手收回胸前', CHEST_PALMS),
      kff(0.72, '右手向右推出，掌心向外，口吐「噓」字', mirrorBones(XU_LEFT)),
      kff(0.82, '吐「噓」，稍作停留', mirrorBones(XU_LEFT)),
      kff(0.92, '兩手收回', CHEST_PALMS),
      kff(1, '兩手落下，回到預備勢', STAND),
    ],
  },
  {
    id: 2, title: '第二訣 呵字訣', short: '呵字訣', meridian: 'HT', duration: 9,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.16, '兩手慢慢向前向上舉起，到胸前兩掌相對', CHEST_PALMS),
      kff(0.38, '兩手慢慢向前推出，掌心向前，口吐「呵」字', HE_PUSH),
      kff(0.50, '吐「呵」，稍作停留', HE_PUSH),
      kff(0.66, '兩手慢慢收回胸前', CHEST_PALMS),
      kff(0.82, '翻掌向下，慢慢下落', HE_DOWN),
      kff(1, '回到預備勢', STAND),
    ],
  },
  {
    id: 3, title: '第三訣 呼字訣', short: '呼字訣', meridian: 'SP', duration: 10,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.14, '兩手慢慢向前向上舉起，到胸前兩掌相對', CHEST_PALMS),
      kff(0.34, '左手翻掌下按，右手翻掌上托，上下對拉，口吐「呼」字', HU_LEFT),
      kff(0.44, '吐「呼」，稍作停留', HU_LEFT),
      kff(0.54, '兩手收回', CHEST_PALMS),
      kff(0.72, '右手翻掌下按，左手翻掌上托，上下對拉，口吐「呼」字', mirrorBones(HU_LEFT)),
      kff(0.82, '吐「呼」，稍作停留', mirrorBones(HU_LEFT)),
      kff(0.92, '兩手收回', CHEST_PALMS),
      kff(1, '兩手落下，回到預備勢', STAND),
    ],
  },
  {
    id: 4, title: '第四訣 呬字訣', short: '呬字訣', meridian: 'LU', duration: 9,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.16, '兩手慢慢向前向上舉起，到胸前兩掌相對', CHEST_PALMS),
      kff(0.38, '兩手向左右分開推出，掌心向外，口吐「呬」字', XI_OPEN),
      kff(0.50, '吐「呬」，稍作停留', XI_OPEN),
      kff(0.66, '兩手慢慢收回胸前', CHEST_PALMS),
      kff(0.82, '翻掌向下，慢慢下落', HE_DOWN),
      kff(1, '回到預備勢', STAND),
    ],
  },
  {
    id: 5, title: '第五訣 吹字訣', short: '吹字訣', meridian: 'KI', duration: 10,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.16, '兩手慢慢向前向上舉起，到胸前兩掌相對', CHEST_PALMS),
      kff(0.40, '兩手掌心向下慢慢下落，兩膝彎曲下蹲，口吐「吹」字', CHUI_SQUAT, HORSE_DROP),
      kff(0.54, '吐「吹」，稍作停留', CHUI_SQUAT, HORSE_DROP),
      kff(0.80, '兩腿慢慢伸直站起，兩手回到身體兩側', STAND),
      kff(1, '回到預備勢', STAND),
    ],
  },
  {
    id: 6, title: '第六訣 嘻字訣', short: '嘻字訣', meridian: 'TE', duration: 9,
    frames: [
      kff(0, '預備勢', STAND),
      kff(0.16, '兩手慢慢向前向上舉起，到胸前兩掌相對', CHEST_PALMS),
      kff(0.38, '兩手繼續向上托到頭頂上方，口吐「嘻」字', ARMS_UP),
      kff(0.52, '吐「嘻」，稍作停留', ARMS_UP),
      kff(0.72, '兩手由身體兩側慢慢下落', ARMS_SIDE_MID),
      kff(1, '回到預備勢', STAND),
    ],
  },
]);

export const QIGONG_SETS = Object.freeze({
  baduanjin: Object.freeze({ id: 'baduanjin', label: '八段錦', unit: '式', forms: BADUANJIN_FORMS }),
  yijinjing: Object.freeze({ id: 'yijinjing', label: '易筋經', unit: '勢', forms: YIJINJING_FORMS }),
  liuzijue: Object.freeze({ id: 'liuzijue', label: '六字訣', unit: '訣', forms: LIUZIJUE_FORMS }),
});

export function getQigongSet(setId) {
  return QIGONG_SETS[String(setId || '').toLowerCase()] || null;
}

export function getQigongForm(setId, formId) {
  const set = getQigongSet(setId);
  if (!set) return null;
  const n = Number(formId);
  return set.forms.find((f) => f.id === n) || null;
}

/** 檢查易筋經／六字訣關鍵幀：式數、只用已知骨頭、時間遞增、頭尾預備勢、握拳權重 0～1。 */
export function validateQigongForms(setId) {
  const set = getQigongSet(setId);
  const errors = [];
  if (!set) return ['未知功法 ' + setId];
  const expect = { baduanjin: 8, yijinjing: 12, liuzijue: 6 }[set.id];
  if (set.forms.length !== expect) errors.push(set.label + '應有 ' + expect + ' ' + set.unit);
  set.forms.forEach((f, i) => {
    if (f.id !== i + 1) errors.push('式次不連續：' + f.id);
    if (!(f.duration >= 6 && f.duration <= 12)) errors.push(f.title + ' 長度不在 6～12 秒');
    if (!f.meridian) errors.push(f.title + ' 缺少對應經絡');
    const fr = f.frames || [];
    if (fr.length < 3) errors.push(f.title + ' 關鍵幀太少');
    if (fr.length && (fr[0].t !== 0 || fr[fr.length - 1].t !== 1)) errors.push(f.title + ' 頭尾時間應為 0 與 1');
    for (let k = 1; k < fr.length; k++) if (!(fr[k].t > fr[k - 1].t)) errors.push(f.title + ' 關鍵幀時間未遞增');
    for (const k of fr) {
      if (!Number.isFinite(k.pelvisY) || Math.abs(k.pelvisY) > 0.25) errors.push(f.title + ' 骨盆位移超出範圍');
      if (k.fist !== undefined && !(k.fist >= 0 && k.fist <= 1)) errors.push(f.title + ' 握拳權重超出範圍');
      for (const [bone, rot] of Object.entries(k.bones || {})) {
        if (!BONE_SET.has(bone)) errors.push(f.title + ' 未知骨頭 ' + bone);
        for (const [ax, v] of Object.entries(rot || {})) {
          if (!['x', 'y', 'z'].includes(ax) || !Number.isFinite(v) || Math.abs(v) > 180) errors.push(f.title + ' ' + bone + ' 旋轉不合法');
        }
      }
    }
  });
  return errors;
}

function sampleForm(form, u, setId) {
  const t = Math.max(0, Math.min(1, Number(u) || 0));
  const fr = form.frames;
  let i = 0;
  while (i < fr.length - 2 && t > fr[i + 1].t) i++;
  const a = fr[i];
  const b = fr[i + 1];
  const span = b.t - a.t;
  const raw = span > 0 ? (t - a.t) / span : 0;
  const e = easeInOutSine(raw);
  const qa = cachedQuats(a);
  const qb = cachedQuats(b);
  const quats = {};
  for (const bone of QIGONG_BONES) quats[bone] = quatSlerp(qa[bone], qb[bone], e);
  const pelvisY = a.pelvisY + (b.pelvisY - a.pelvisY) * e;
  const cue = raw < 0.5 ? a.cue : b.cue;
  const fa = Number(a.fist) || 0;
  const fb = Number(b.fist) || 0;
  return { quats, pelvisY, cue, form: form.id, title: form.title, meridian: form.meridian, u: t, set: setId, fist: fa + (fb - fa) * e };
}

/** 取易筋經／六字訣／八段錦某一式在進度 u 的姿勢（含 set 與握拳權重 fist）。 */
export function sampleQigongPose(setId, formId, u) {
  const form = getQigongForm(setId, formId);
  if (!form) return null;
  return sampleForm(form, u, getQigongSet(setId).id);
}

/** 解析 #/3d/<baduanjin|yijinjing|liuzijue>/<編號|all>；不是示範網址時回傳 null。 */
export function parseQigongDemoHash(hash) {
  const m = /^#\/3d\/(baduanjin|yijinjing|liuzijue)(?:\/([^/?#]*))?\/?$/i.exec(String(hash || '').trim());
  if (!m) return null;
  const set = m[1].toLowerCase();
  const count = QIGONG_SETS[set].forms.length;
  const seg = (m[2] || '').toLowerCase();
  if (seg === 'all') return { set, form: 1, all: true };
  if (/^\d{1,2}$/.test(seg)) {
    const n = Number(seg);
    if (n >= 1 && n <= count && String(n) === seg) return { set, form: n, all: false };
  }
  return null;
}

export function qigongDemoHash(setId, form, all) {
  const set = getQigongSet(setId) || QIGONG_SETS.baduanjin;
  if (all) return '#/3d/' + set.id + '/all';
  const n = Math.max(1, Math.min(set.forms.length, Number(form) || 1));
  return '#/3d/' + set.id + '/' + n;
}

/**
 * 任一功法的播放狀態機。mode: 'single' 單式循環｜'all' 全套連播（最後一式後回到第一式）。
 */
export function createQigongPlayer(opts = {}) {
  let setId = getQigongSet(opts.set) ? String(opts.set).toLowerCase() : 'baduanjin';
  const count = () => QIGONG_SETS[setId].forms.length;
  const clampForm = (f) => Math.max(1, Math.min(count(), Number(f) || 1));
  const st = {
    form: clampForm(opts.form),
    mode: opts.all ? 'all' : 'single',
    playing: opts.playing !== false,
    speed: QIGONG_SPEEDS.includes(opts.speed) ? opts.speed : 1,
    time: 0,
  };
  function duration() { return getQigongForm(setId, st.form).duration; }
  function advance(dt) {
    if (!st.playing) return;
    const d = Number(dt);
    if (!Number.isFinite(d) || d <= 0) return;
    st.time += d * st.speed;
    let guard = 0;
    while (st.time >= duration() && guard++ < 64) {
      st.time -= duration();
      if (st.mode === 'all') st.form = st.form >= count() ? 1 : st.form + 1;
    }
  }
  return {
    state: () => Object.assign({ set: setId }, st, { progress: st.time / duration() }),
    advance,
    play() { st.playing = true; },
    pause() { st.playing = false; },
    toggle() { st.playing = !st.playing; return st.playing; },
    next() { st.form = st.form >= count() ? 1 : st.form + 1; st.time = 0; },
    prev() { st.form = st.form <= 1 ? count() : st.form - 1; st.time = 0; },
    goto(form, all, set) {
      if (set !== undefined && getQigongSet(set)) setId = String(set).toLowerCase();
      st.form = clampForm(form);
      if (all !== undefined) st.mode = all ? 'all' : 'single';
      st.time = 0;
      st.playing = true;
    },
    seek(u) { st.time = Math.max(0, Math.min(0.9999, Number(u) || 0)) * duration(); },
    cycleSpeed() {
      const i = QIGONG_SPEEDS.indexOf(st.speed);
      st.speed = QIGONG_SPEEDS[(i + 1) % QIGONG_SPEEDS.length];
      return st.speed;
    },
    toggleMode() { st.mode = st.mode === 'all' ? 'single' : 'all'; return st.mode; },
    sample() { return sampleQigongPose(setId, st.form, st.time / duration()); },
  };
}
