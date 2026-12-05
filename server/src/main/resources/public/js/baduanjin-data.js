// 八段錦：八式動作資料與純函式時間軸（不依賴 THREE，可直接用 node 測試）。
// 姿勢以「語意關節角」描述（單位：度）。左右對稱：abd 正值＝手/腳往身體外側。
//   root:  { dy: 重心升降(公尺), yaw }
//   spine: { pitch: 前彎+, roll: 側彎, yaw: 轉體 }    neck: { pitch: 低頭+, yaw }
//   armL/armR: { flex: 前舉+, abd: 外展+, elbow: 屈肘+, twist: 掌心旋轉, wrist: 手腕背屈+（掌心翻上） }
//   legL/legR: { flex: 抬腿+, abd: 外展+, knee: 屈膝+, heel: 踮腳+ }

export const JOINT_DEFAULTS = Object.freeze({
  root: { dy: 0, yaw: 0 },
  spine: { pitch: 0, roll: 0, yaw: 0 },
  neck: { pitch: 0, yaw: 0 },
  armL: { flex: 0, abd: 6, elbow: 6, twist: 0, wrist: 0 },
  armR: { flex: 0, abd: 6, elbow: 6, twist: 0, wrist: 0 },
  legL: { flex: 0, abd: 4, knee: 0, heel: 0 },
  legR: { flex: 0, abd: 4, knee: 0, heel: 0 }
});

export const JOINT_NAMES = Object.keys(JOINT_DEFAULTS);

export const MERIDIAN_NAMES = Object.freeze({
  lung: '手太陰肺經',
  largeIntestine: '手陽明大腸經',
  stomach: '足陽明胃經',
  spleen: '足太陰脾經',
  heart: '手少陰心經',
  smallIntestine: '手太陽小腸經',
  bladder: '足太陽膀胱經',
  kidney: '足少陰腎經',
  pericardium: '手厥陰心包經',
  tripleBurner: '手少陽三焦經',
  gallbladder: '足少陽膽經',
  liver: '足厥陰肝經',
  du: '督脈',
  ren: '任脈'
});

const HORSE = { abd: 30, knee: 48 };
const horseLegs = { legL: { ...HORSE }, legR: { ...HORSE }, root: { dy: -0.17 } };

function mirrorArm(a) { return a; }

// keys: [{ u: 0..1, pose }]，最後一格回到第一格形成循環。
export const MOVEMENTS = [
  {
    id: 'tuotian',
    no: 1,
    name: '雙手托天理三焦',
    short: '托天',
    seconds: 12,
    tipStarts: [0, 0.3, 0.62],
    mantra: '兩足分開，雙手交叉抱於小腹，緩緩上托，如撐天地。',
    tips: [
      '雙手十指交叉，掌心向上，由小腹前慢慢上托。',
      '上托過頭時掌心朝天，抬頭看手背，腳跟微微提起。',
      '下落時鬆手，兩臂分開畫圓回到小腹前，膝微屈。'
    ],
    benefit: '拉長身體兩側與胸腹，疏通上、中、下三焦的氣機，改善久坐的肩頸與腰背緊繃。',
    meridians: ['tripleBurner', 'pericardium', 'du', 'ren'],
    breath: [[0, 0.1, '停'], [0.1, 0.5, '吸'], [0.5, 0.62, '停'], [0.62, 1, '吐']],
    keys: [
      { u: 0, pose: { armL: { flex: 38, abd: -6, elbow: 30, twist: 90 }, armR: { flex: 38, abd: -6, elbow: 30, twist: 90 } } },
      { u: 0.5, pose: { root: { dy: 0.035 }, spine: { pitch: -8 }, neck: { pitch: -18 }, armL: { flex: 172, abd: 8, elbow: 4, twist: 180, wrist: 85 }, armR: { flex: 172, abd: 8, elbow: 4, twist: 180, wrist: 85 }, legL: { heel: 30 }, legR: { heel: 30 } } },
      { u: 0.62, pose: { root: { dy: 0.035 }, spine: { pitch: -8 }, neck: { pitch: -18 }, armL: { flex: 172, abd: 8, elbow: 4, twist: 180, wrist: 85 }, armR: { flex: 172, abd: 8, elbow: 4, twist: 180, wrist: 85 }, legL: { heel: 30 }, legR: { heel: 30 } } },
      { u: 0.82, pose: { root: { dy: -0.02 }, armL: { flex: 52, abd: 44, elbow: 20 }, armR: { flex: 52, abd: 44, elbow: 20 }, legL: { knee: 14 }, legR: { knee: 14 } } },
      { u: 1, pose: { armL: { flex: 38, abd: -6, elbow: 30, twist: 90 }, armR: { flex: 38, abd: -6, elbow: 30, twist: 90 } } }
    ]
  },
  {
    id: 'kaigong',
    no: 2,
    name: '左右開弓似射雕',
    short: '開弓',
    seconds: 14,
    mantra: '馬步半蹲，雙手胸前交叉，一手如拉弓、一手如推山，左右輪流。',
    tips: [
      '開步成馬步，膝蓋對著腳尖，上身保持直立。',
      '雙臂胸前交叉後，一手食指朝上、拇指撐開向外側推，另一手握拳屈肘向外拉。',
      '眼睛看著推出去的那隻手，左右各一次。'
    ],
    benefit: '擴胸展肩、帶動肩胛，刺激肺與大腸經，改善圓肩駝背、胸悶，也鍛鍊大腿。',
    meridians: ['lung', 'largeIntestine', 'tripleBurner'],
    breath: [[0, 0.12, '吸'], [0.12, 0.38, '吐'], [0.38, 0.5, '吸'], [0.5, 0.62, '吸'], [0.62, 0.88, '吐'], [0.88, 1, '吸']],
    keys: [
      { u: 0, pose: { ...horseLegs, armL: { flex: 80, abd: -14, elbow: 70 }, armR: { flex: 85, abd: -14, elbow: 60 } } },
      { u: 0.25, pose: { ...horseLegs, neck: { yaw: 70 }, armL: { flex: 12, abd: 88, elbow: 4, twist: 0 }, armR: { flex: 70, abd: 38, elbow: 125 } } },
      { u: 0.5, pose: { ...horseLegs, armL: { flex: 80, abd: -14, elbow: 60 }, armR: { flex: 85, abd: -14, elbow: 70 } } },
      { u: 0.75, pose: { ...horseLegs, neck: { yaw: -70 }, armR: { flex: 12, abd: 88, elbow: 4 }, armL: { flex: 70, abd: 38, elbow: 125 } } },
      { u: 1, pose: { ...horseLegs, armL: { flex: 80, abd: -14, elbow: 70 }, armR: { flex: 85, abd: -14, elbow: 60 } } }
    ]
  },
  {
    id: 'danju',
    no: 3,
    name: '調理脾胃須單舉',
    short: '單舉',
    seconds: 12,
    mantra: '一手上托、一手下按，上下對拉，左右交替。',
    tips: [
      '一手翻掌上舉過頭，指尖朝向另一側；另一手掌心向下、指尖朝前按在髖旁。',
      '上舉與下按同時用力，像把身體從中間拉長。',
      '換手時雙手在胸前經過，左右各一次。'
    ],
    benefit: '上下對拉牽動腹部與兩肋，按摩脾胃，有助消化、緩解脹氣。',
    meridians: ['spleen', 'stomach', 'pericardium'],
    breath: [[0, 0.35, '吸'], [0.35, 0.5, '停'], [0.5, 0.85, '吸'], [0.85, 1, '吐']],
    keys: [
      { u: 0, pose: { armL: { flex: 40, abd: -4, elbow: 70 }, armR: { flex: 40, abd: -4, elbow: 70 } } },
      { u: 0.25, pose: { spine: { roll: -6 }, neck: { pitch: -8 }, armL: { flex: 160, abd: 20, elbow: 12, twist: 90 }, armR: { flex: 8, abd: 22, elbow: 20, twist: -30 } } },
      { u: 0.5, pose: { armL: { flex: 40, abd: -4, elbow: 70 }, armR: { flex: 40, abd: -4, elbow: 70 } } },
      { u: 0.75, pose: { spine: { roll: 6 }, neck: { pitch: -8 }, armR: { flex: 160, abd: 20, elbow: 12, twist: 90 }, armL: { flex: 8, abd: 22, elbow: 20, twist: -30 } } },
      { u: 1, pose: { armL: { flex: 40, abd: -4, elbow: 70 }, armR: { flex: 40, abd: -4, elbow: 70 } } }
    ]
  },
  {
    id: 'wangshou',
    no: 4,
    name: '五勞七傷往後瞧',
    short: '後瞧',
    seconds: 12,
    mantra: '兩臂伸直外旋，掌心向外，頭慢慢向後轉，目視後方。',
    tips: [
      '雙臂自然伸直，掌心向外（拇指朝後），肩膀放鬆下沉。',
      '胸口微挺，頭與上身慢慢向一側轉，眼睛盡量看向後方。',
      '轉回正面時放鬆，再換另一側。'
    ],
    benefit: '轉動頸椎與上背，放鬆肩頸、舒緩眼睛疲勞，對久坐低頭族最有感。',
    meridians: ['du', 'bladder', 'liver'],
    breath: [[0, 0.3, '吸'], [0.3, 0.5, '吐'], [0.5, 0.8, '吸'], [0.8, 1, '吐']],
    keys: [
      { u: 0, pose: { armL: { flex: -6, abd: 14, elbow: 0, twist: 90 }, armR: { flex: -6, abd: 14, elbow: 0, twist: 90 } } },
      { u: 0.25, pose: { spine: { yaw: 28 }, neck: { yaw: 70 }, armL: { flex: -14, abd: 20, elbow: 0, twist: 90 }, armR: { flex: -14, abd: 20, elbow: 0, twist: 90 } } },
      { u: 0.5, pose: { armL: { flex: -6, abd: 14, elbow: 0, twist: 90 }, armR: { flex: -6, abd: 14, elbow: 0, twist: 90 } } },
      { u: 0.75, pose: { spine: { yaw: -28 }, neck: { yaw: -70 }, armL: { flex: -14, abd: 20, elbow: 0, twist: 90 }, armR: { flex: -14, abd: 20, elbow: 0, twist: 90 } } },
      { u: 1, pose: { armL: { flex: -6, abd: 14, elbow: 0, twist: 90 }, armR: { flex: -6, abd: 14, elbow: 0, twist: 90 } } }
    ]
  },
  {
    id: 'yaotou',
    no: 5,
    name: '搖頭擺尾去心火',
    short: '擺尾',
    seconds: 14,
    mantra: '馬步俯身，雙手扶膝，頭與尾閭在身體兩側劃圓。',
    tips: [
      '馬步下蹲，雙手虎口朝內扶在大腿上，上身微前傾。',
      '重心先移向一側，上身順勢劃弧，頭朝同側膝蓋方向擺。',
      '動作要柔，像水一樣畫圓，左右交替。'
    ],
    benefit: '放鬆脊椎與腰側，牽動心經與小腸經，傳統說法有助「去心火」、安神緩壓。',
    meridians: ['heart', 'smallIntestine', 'du'],
    breath: [[0, 0.2, '吸'], [0.2, 0.5, '吐'], [0.5, 0.7, '吸'], [0.7, 1, '吐']],
    keys: [
      { u: 0, pose: { ...horseLegs, spine: { pitch: 22 }, armL: { flex: 30, abd: 22, elbow: 40 }, armR: { flex: 30, abd: 22, elbow: 40 } } },
      { u: 0.25, pose: { ...horseLegs, root: { dy: -0.2, yaw: 0 }, spine: { pitch: 42, roll: -30, yaw: 8 }, neck: { pitch: 12, yaw: 20 }, armL: { flex: 30, abd: 22, elbow: 40 }, armR: { flex: 30, abd: 22, elbow: 40 } } },
      { u: 0.5, pose: { ...horseLegs, spine: { pitch: 22 }, armL: { flex: 30, abd: 22, elbow: 40 }, armR: { flex: 30, abd: 22, elbow: 40 } } },
      { u: 0.75, pose: { ...horseLegs, root: { dy: -0.2 }, spine: { pitch: 42, roll: 30, yaw: -8 }, neck: { pitch: 12, yaw: -20 }, armL: { flex: 30, abd: 22, elbow: 40 }, armR: { flex: 30, abd: 22, elbow: 40 } } },
      { u: 1, pose: { ...horseLegs, spine: { pitch: 22 }, armL: { flex: 30, abd: 22, elbow: 40 }, armR: { flex: 30, abd: 22, elbow: 40 } } }
    ]
  },
  {
    id: 'panzu',
    no: 6,
    name: '兩手攀足固腎腰',
    short: '攀足',
    seconds: 14,
    mantra: '雙手上舉後仰，再沿背後向下，彎腰攀足，起身還原。',
    tips: [
      '雙手高舉、掌心相對，身體微微後仰。',
      '俯身時雙手沿大腿後側向下，膝蓋盡量伸直，量力而為。',
      '起身時手從腳邊貼腿慢慢拉起，頭最後才抬。有腰椎問題者幅度減小。'
    ],
    benefit: '前後屈伸脊柱、拉伸腿後側，牽動膀胱經與腎經，強化腰背與下肢柔軟度。',
    meridians: ['bladder', 'kidney', 'du'],
    breath: [[0, 0.3, '吸'], [0.3, 0.7, '吐'], [0.7, 1, '吸']],
    keys: [
      { u: 0, pose: {} },
      { u: 0.22, pose: { spine: { pitch: -10 }, neck: { pitch: -12 }, armL: { flex: 172, abd: 8, elbow: 0, twist: 45 }, armR: { flex: 172, abd: 8, elbow: 0, twist: 45 } } },
      { u: 0.62, pose: { root: { dy: 0 }, spine: { pitch: 88 }, neck: { pitch: 20 }, armL: { flex: 70, abd: 6, elbow: 0 }, armR: { flex: 70, abd: 6, elbow: 0 } } },
      { u: 0.75, pose: { spine: { pitch: 88 }, neck: { pitch: 20 }, armL: { flex: 92, abd: 6, elbow: 0 }, armR: { flex: 92, abd: 6, elbow: 0 } } },
      { u: 0.9, pose: { spine: { pitch: 30 }, neck: { pitch: 10 }, armL: { flex: 25, abd: 8, elbow: 0 }, armR: { flex: 25, abd: 8, elbow: 0 } } },
      { u: 1, pose: {} }
    ]
  },
  {
    id: 'cuanquan',
    no: 7,
    name: '攢拳怒目增氣力',
    short: '攢拳',
    seconds: 12,
    mantra: '馬步握拳，拳放腰側，怒目圓睜，左右輪流向前衝拳。',
    tips: [
      '馬步站穩，雙拳放在腰側，拳心向上。',
      '一拳向前旋轉擊出，拳心轉向下，眼睛瞪大看拳。',
      '收回時拳心轉回向上，左右交替。'
    ],
    benefit: '練肩背與下肢力量，肝主筋、開竅於目，怒目與握拳用力有助調動肝氣。',
    meridians: ['liver', 'gallbladder'],
    breath: [[0, 0.2, '吸'], [0.2, 0.4, '吐'], [0.4, 0.5, '吸'], [0.5, 0.7, '吐'], [0.7, 0.8, '吸'], [0.8, 1, '停']],
    keys: [
      { u: 0, pose: { ...horseLegs, armL: { flex: -8, abd: 18, elbow: 140 }, armR: { flex: -8, abd: 18, elbow: 140 } } },
      { u: 0.25, pose: { ...horseLegs, spine: { yaw: -12 }, armR: { flex: 90, abd: 6, elbow: 0, twist: 90 }, armL: { flex: -10, abd: 18, elbow: 140 } } },
      { u: 0.5, pose: { ...horseLegs, armL: { flex: -8, abd: 18, elbow: 140 }, armR: { flex: -8, abd: 18, elbow: 140 } } },
      { u: 0.75, pose: { ...horseLegs, spine: { yaw: 12 }, armL: { flex: 90, abd: 6, elbow: 0, twist: 90 }, armR: { flex: -10, abd: 18, elbow: 140 } } },
      { u: 1, pose: { ...horseLegs, armL: { flex: -8, abd: 18, elbow: 140 }, armR: { flex: -8, abd: 18, elbow: 140 } } }
    ]
  },
  {
    id: 'qidian',
    no: 8,
    name: '背後七顛百病消',
    short: '七顛',
    seconds: 10,
    mantra: '腳跟提起，輕輕落地震動，自然呼吸，共做七次。',
    tips: [
      '雙腳併攏，兩手自然下垂，腳跟提起、頭頂上懸。',
      '腳跟輕輕落地，利用微微的震動放鬆全身。',
      '落地不要太用力，膝蓋保持放鬆；整套收尾可做這式。'
    ],
    benefit: '輕震全身、放鬆肌肉與內臟，整套收功用，也能活絡督脈。',
    meridians: ['du', 'bladder', 'kidney'],
    breath: [[0, 0.5, '吸'], [0.5, 1, '吐']],
    keys: [
      { u: 0, pose: { legL: { abd: 0 }, legR: { abd: 0 } } },
      { u: 0.25, pose: { root: { dy: 0.04 }, neck: { pitch: -8 }, armL: { flex: -6, abd: 10 }, armR: { flex: -6, abd: 10 }, legL: { abd: 0, heel: 38 }, legR: { abd: 0, heel: 38 } } },
      { u: 0.34, pose: { root: { dy: 0 }, legL: { abd: 0, knee: 8 }, legR: { abd: 0, knee: 8 } } },
      { u: 0.5, pose: { root: { dy: 0.04 }, neck: { pitch: -8 }, legL: { abd: 0, heel: 38 }, legR: { abd: 0, heel: 38 } } },
      { u: 0.59, pose: { root: { dy: 0 }, legL: { abd: 0, knee: 8 }, legR: { abd: 0, knee: 8 } } },
      { u: 0.75, pose: { root: { dy: 0.04 }, neck: { pitch: -8 }, legL: { abd: 0, heel: 38 }, legR: { abd: 0, heel: 38 } } },
      { u: 0.84, pose: { root: { dy: 0 }, legL: { abd: 0, knee: 8 }, legR: { abd: 0, knee: 8 } } },
      { u: 1, pose: { legL: { abd: 0 }, legR: { abd: 0 } } }
    ]
  }
];

export function clone(obj) { return JSON.parse(JSON.stringify(obj)); }

export function fullPose(partial) {
  const out = clone(JOINT_DEFAULTS);
  if (partial) {
    for (const j of Object.keys(partial)) {
      if (!out[j]) continue;
      Object.assign(out[j], partial[j]);
    }
  }
  return out;
}

export function smoothstep(x) {
  const t = Math.max(0, Math.min(1, x));
  return t * t * (3 - 2 * t);
}

export function lerpPose(a, b, t) {
  const out = {};
  for (const j of JOINT_NAMES) {
    out[j] = {};
    for (const k of Object.keys(JOINT_DEFAULTS[j])) {
      out[j][k] = a[j][k] + (b[j][k] - a[j][k]) * t;
    }
  }
  return out;
}

/** 某一式在 u（0..1，自動循環）時的完整姿勢。 */
export function poseAtU(movement, u) {
  const keys = movement.keys;
  const x = ((u % 1) + 1) % 1;
  for (let i = 0; i < keys.length - 1; i++) {
    const k0 = keys[i];
    const k1 = keys[i + 1];
    if (x >= k0.u && x <= k1.u) {
      const span = k1.u - k0.u;
      const t = span <= 0 ? 1 : smoothstep((x - k0.u) / span);
      return lerpPose(fullPose(k0.pose), fullPose(k1.pose), t);
    }
  }
  return fullPose(keys[keys.length - 1].pose);
}

export function poseAt(movement, seconds) {
  return poseAtU(movement, seconds / movement.seconds);
}

/** 目前呼吸提示：'吸' | '吐' | '停' */
export function breathAt(movement, u) {
  const x = ((u % 1) + 1) % 1;
  for (const [a, b, label] of movement.breath) {
    if (x >= a && x < b) return label;
  }
  return '停';
}

/** 目前進行到第幾個要領（0 起算）。可用 movement.tipStarts 指定每步起點，否則平均分配。 */
export function tipIndexAt(movement, u) {
  const n = movement.tips.length;
  const x = ((u % 1) + 1) % 1;
  const starts = Array.isArray(movement.tipStarts) && movement.tipStarts.length === n
    ? movement.tipStarts
    : movement.tips.map((_, i) => i / n);
  let idx = 0;
  for (let i = 0; i < n; i++) if (x >= starts[i]) idx = i;
  return idx;
}

/**
 * 呼吸圈縮放：吸氣時由小變大、吐氣時由大變小、停＝維持前一段結尾的大小。
 * 回傳 { label, scale }，scale 介於 0.85~1.25。
 */
export function breathScaleAt(movement, u) {
  const LO = 0.85; const HI = 1.25;
  const x = ((u % 1) + 1) % 1;
  const segs = movement.breath;
  let i = segs.findIndex(([a, b]) => x >= a && x < b);
  if (i < 0) i = segs.length - 1;
  const [a, b, label] = segs[i];
  if (label === '吸') return { label, scale: LO + (HI - LO) * ((x - a) / (b - a || 1)) };
  if (label === '吐') return { label, scale: HI - (HI - LO) * ((x - a) / (b - a || 1)) };
  // 停：沿用前一個非「停」段的結尾大小
  for (let k = 1; k <= segs.length; k++) {
    const prev = segs[(i - k + segs.length) % segs.length];
    if (prev[2] === '吸') return { label, scale: HI };
    if (prev[2] === '吐') return { label, scale: LO };
  }
  return { label, scale: 1 };
}

export const SPEEDS = [0.5, 0.75, 1, 1.5];

export function totalSeconds() {
  return MOVEMENTS.reduce((s, m) => s + m.seconds, 0);
}
