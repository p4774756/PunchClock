import * as THREE from './vendor/three.module.min.js';
import { GLTFLoader } from './vendor/GLTFLoader.js';
import { mergeGeometries } from './vendor/BufferGeometryUtils.js';
import { buildGarmentGeometry } from './meridian-garments.js';
import { buildOccupationPieces, normalizeOccupation, occupationOf, occupationColorHex, normalizeOccupationColor, DEFAULT_OCCUPATION, OCCUPATION_OUTFITS, OCCUPATION_GLB_CONFIG } from './meridian-outfits.js';

const MODEL_URL = '/meridian-data/model/meridian-white-bikini-v19.glb';
// gzip 傳輸常沒有 Content-Length（或只給壓縮後大小），瀏覽器收到的是解壓後的位元組，因此以已知的原始大小為準。
export const MODEL_FILE_BYTES = 7384348;

/** 下載佔整體進度 5%–85%；其餘留給解析模型、建立穴位與第一次繪製。 */
export function modelDownloadProgress(xhr, knownBytes = MODEL_FILE_BYTES) {
  const loaded = Math.max(0, Number(xhr && xhr.loaded) || 0);
  const reported = xhr && xhr.lengthComputable !== false ? Number(xhr.total) : 0;
  let total = Number.isFinite(reported) && reported > 0 ? reported : 0;
  if (knownBytes > 0 && total !== knownBytes) total = knownBytes;
  if (!total) return { stage: 'download', percent: null, loaded, total: 0 };
  const fraction = Math.min(1, loaded / total);
  return { stage: 'download', percent: Math.min(85, 5 + Math.floor(fraction * 80)), loaded: Math.min(loaded, total), total, fraction };
}

function yieldToPaint() {
  return new Promise((resolve) => {
    let done = false;
    const finish = () => { if (!done) { done = true; resolve(); } };
    setTimeout(finish, 60);
    if (typeof requestAnimationFrame === 'function') requestAnimationFrame(() => setTimeout(finish, 0));
  });
}
const COORDS_URL = '/meridian-data/acupoints-3d.json';
const SKIN_BIND_URL = '/meridian-data/acupoints-3d-skin-v16.json';
export const ANATOMY_URLS = Object.freeze({
  muscles: '/meridian-data/model/anatomy-muscles-v2.glb',
  skeleton: '/meridian-data/model/anatomy-skeleton-v3.glb',
  organs: '/meridian-data/model/anatomy-organs-v1.glb',
});
export const SKIN_MODES = Object.freeze(['opaque', 'translucent', 'hidden']);
export const DEFAULT_SKIN_MODE = 'opaque';
export const TRANSLUCENT_SKIN_OPACITY = 0.28;

export function normalizeSkinMode(val) {
  return typeof val === 'string' && SKIN_MODES.includes(val) ? val : DEFAULT_SKIN_MODE;
}

export function isAnatomyModeActive(state) {
  if (!state || typeof state !== 'object') return false;
  return Boolean(state.muscles || state.skeleton || state.organs || normalizeSkinMode(state.skin) !== 'opaque');
}

export function nextAnatomyLayerState(prev, patch) {
  const cur = {
    skin: normalizeSkinMode(prev && prev.skin),
    muscles: Boolean(prev && prev.muscles),
    skeleton: Boolean(prev && prev.skeleton),
    organs: Boolean(prev && prev.organs),
  };
  const p = patch && typeof patch === 'object' ? patch : {};
  const next = {
    skin: p.skin !== undefined ? normalizeSkinMode(p.skin) : cur.skin,
    muscles: p.muscles !== undefined ? Boolean(p.muscles) : cur.muscles,
    skeleton: p.skeleton !== undefined ? Boolean(p.skeleton) : cur.skeleton,
    organs: p.organs !== undefined ? Boolean(p.organs) : cur.organs,
  };
  const turnedOnLayer = (!cur.muscles && next.muscles) || (!cur.skeleton && next.skeleton) || (!cur.organs && next.organs);
  if (turnedOnLayer && p.skin === undefined && next.skin === 'opaque') {
    next.skin = 'translucent';
  }
  return next;
}

export const OUTFIT_DEFS = Object.freeze([
  Object.freeze({ id: 'dress',    label: '洋裝',     meshes: Object.freeze(['Human.coverup_dress']) }),
  Object.freeze({ id: 'shirt',    label: '襯衫',     meshes: Object.freeze(['Human.coverup_shirt']) }),
  Object.freeze({ id: 'cardigan', label: '針織裙',   meshes: Object.freeze(['Human.coverup_cardigan_top', 'Human.coverup_cardigan_skirt']) }),
  Object.freeze({ id: 'wrap',     label: '絲緞裹裙', meshes: Object.freeze(['Human.coverup_wrap_top', 'Human.coverup_wrap_skirt']) }),
]);
export const DEFAULT_OUTFIT = DEFAULT_OCCUPATION;
export { OCCUPATION_OUTFITS, normalizeOccupation };
const OUTFIT_IDS = new Set(OUTFIT_DEFS.map((o) => o.id));
const MESH_TO_OUTFIT = new Map();
for (const def of OUTFIT_DEFS) {
  for (const m of def.meshes) MESH_TO_OUTFIT.set(m, def.id);
}

export const POSE_LIMITS = Object.freeze({
  armRaise:   Object.freeze({ min: 0,   max: 150, default: 0, label: '雙手抬高' }),
  armForward: Object.freeze({ min: -25, max: 95,  default: 0, label: '手臂前擺' }),
  legSpread:  Object.freeze({ min: 0,   max: 40,  default: 0, label: '雙腿張開' }),
  kneeBend:   Object.freeze({ min: 0,   max: 55,  default: 0, label: '膝蓋微彎' }),
  elbowFlex:  Object.freeze({ min: 0,   max: 130, default: 0, label: '屈肘' }),
  armRotate:  Object.freeze({ min: -90, max: 90,  default: 0, label: '旋轉手臂' }),
});

export const POSE_PRESETS = Object.freeze({
  neutral: Object.freeze({ id: 'neutral', label: '自然', armRaise: 0,   armForward: 0,  legSpread: 0,  kneeBend: 0, elbowFlex: 0, armRotate: 0 }),
  arms:    Object.freeze({ id: 'arms',    label: '抬手', armRaise: 112, armForward: 10, legSpread: 0,  kneeBend: 0, elbowFlex: 0, armRotate: 0 }),
  legs:    Object.freeze({ id: 'legs',    label: '分腿', armRaise: 0,   armForward: 0,  legSpread: 28, kneeBend: 8, elbowFlex: 0, armRotate: 0 }),
  open:    Object.freeze({ id: 'open',    label: '全開', armRaise: 112, armForward: 10, legSpread: 28, kneeBend: 8, elbowFlex: 0, armRotate: 0 }),
});

export function clampPoseState(pose) {
  const src = pose && typeof pose === 'object' ? pose : {};
  return {
    armRaise:   clamp(Number.isFinite(Number(src.armRaise))   ? Number(src.armRaise)   : 0, POSE_LIMITS.armRaise.min,   POSE_LIMITS.armRaise.max),
    armForward: clamp(Number.isFinite(Number(src.armForward)) ? Number(src.armForward) : 0, POSE_LIMITS.armForward.min, POSE_LIMITS.armForward.max),
    legSpread:  clamp(Number.isFinite(Number(src.legSpread))  ? Number(src.legSpread)  : 0, POSE_LIMITS.legSpread.min,  POSE_LIMITS.legSpread.max),
    kneeBend:   clamp(Number.isFinite(Number(src.kneeBend))   ? Number(src.kneeBend)   : 0, POSE_LIMITS.kneeBend.min,   POSE_LIMITS.kneeBend.max),
    elbowFlex:  clamp(Number.isFinite(Number(src.elbowFlex))  ? Number(src.elbowFlex)  : 0, POSE_LIMITS.elbowFlex.min,  POSE_LIMITS.elbowFlex.max),
    armRotate:  clamp(Number.isFinite(Number(src.armRotate))  ? Number(src.armRotate)  : 0, POSE_LIMITS.armRotate.min,  POSE_LIMITS.armRotate.max),
  };
}

export function computeClavicleRaiseDeg(armRaiseDeg) {
  return clamp(Number(armRaiseDeg || 0) * 0.28, 0, 28);
}

/** 切換外罩款式時：目前若是比基尼 0%（全透明），自動拉回 100% 讓使用者立刻看到剛點的外罩；其他不透明度保持原值。 */
export function nextOpacityOnOutfitSwitch(currentOpacity) {
  const v = Number(currentOpacity);
  return (!Number.isFinite(v) || v <= 0.005) ? 1.0 : clamp(v, 0, 1);
}

// 預設與快速視角（以 Blender Z-up -> Three.js Y-up 換算，模型面向 -Z）
const PRESETS = {
  full:  { yaw: 0,           pitch: 0.05,  dist: 3.65, target: [0, 0.85, 0] },
  front: { yaw: 0,           pitch: 0.04,  dist: 2.95, target: [0, 0.96, 0] },
  back:  { yaw: Math.PI,     pitch: 0.05,  dist: 2.95, target: [0, 0.96, 0] },
  left:  { yaw: Math.PI / 2, pitch: 0.04,  dist: 3.05, target: [0, 0.94, 0] },
  right: { yaw: -Math.PI / 2,pitch: 0.04,  dist: 3.05, target: [0, 0.94, 0] },
  head:  { yaw: 0.22,        pitch: 0.04,  dist: 0.68, target: [0, 1.53, -0.02] },
};

// 12 身體部位的預設 3D 取景（模型面向 -Z，+X 位於 camera -sin(yaw) 負方向故取負 yaw 轉向該側肢體）
const REGION_PRESETS = {
  'head-neck': { yaw: 0.22,            pitch: 0.04, dist: 0.88, target: [0, 1.51, -0.02] },
  chest:       { yaw: 0,               pitch: 0.05, dist: 0.88, target: [0, 1.204, -0.02] },
  abdomen:     { yaw: 0,               pitch: 0.04, dist: 0.88, target: [0, 1.009, -0.02] },
  back:        { yaw: Math.PI,         pitch: 0.08, dist: 1.18, target: [0, 1.18, 0.04] },
  waist:       { yaw: Math.PI,         pitch: 0.06, dist: 0.88, target: [0, 0.999, 0.04] },
  buttock:     { yaw: Math.PI,         pitch: 0.04, dist: 0.90, target: [0, 0.857, 0.06] },
  shoulder:    { yaw: -Math.PI * 0.56, pitch: 0.08, dist: 0.78, target: [0.14, 1.33, 0] },
  elbow:       { yaw: -Math.PI * 0.36, pitch: 0.05, dist: 0.75, target: [0.21, 1.077, -0.02] },
  wrist:       { yaw: -Math.PI * 0.38, pitch: 0.06, dist: 0.70, target: [0.25, 0.85, -0.02] },
  hip:         { yaw: -Math.PI * 0.50, pitch: 0.04, dist: 0.92, target: [0.10, 0.845, -0.02] },
  knee:        { yaw: 0.24,            pitch: 0.04, dist: 0.95, target: [0, 0.447, -0.02] },
  ankle:       { yaw: 0.38,            pitch: 0.16, dist: 0.82, target: [0, 0.07, -0.02] },
};

const DEFAULT_MERIDIAN_COLOR = '#f5d061';
const DOT_SURFACE_OFFSET = 0.0036;
const LINE_SURFACE_OFFSET = 0.0052;
const OPP_SUFFIX = '@opp';
const OVERVIEW_RADIUS = 0.0017;
const OVERVIEW_EXTRA_RADIUS = 0.0010;
const HIT_RADIUS = 0.0155;

/** 新版座標與皮膚綁定必須一致；舊 Service Worker 可能仍回傳之前快取的綁定。 */
export function skinBindingsCoverPaths(coords, bind) {
  if (!bind || !bind.bindings || !Array.isArray(bind.mats)) return false;
  const pts = new Map((coords.points || []).map((pt) => [pt.code, pt]));
  const checked = new Set();
  for (const m of coords.meridians || []) {
    for (const path of m.paths || []) {
      for (const raw of path) {
        const s = String(raw == null ? '' : raw);
        const code = s.endsWith(OPP_SUFFIX) ? s.slice(0, -OPP_SUFFIX.length) : s;
        if (checked.has(code)) continue;
        checked.add(code);
        const arr = bind.bindings[code];
        const pt = pts.get(code);
        if (!Array.isArray(arr) || !arr.length || (pt && arr.length !== pt.pts.length)) return false;
        for (const rec of arr) {
          if (!Array.isArray(rec) || rec.length < 8 || !rec.slice(0, 8).every(Number.isFinite) || !bind.mats[rec[0]]) return false;
        }
      }
    }
  }
  return true;
}

export async function refreshIncompleteSkinBindings(coords, bind, fetchImpl = fetch) {
  if (skinBindingsCoverPaths(coords, bind)) return bind;
  try {
    // 不同的查詢參數可繞過仍在運作的舊 Service Worker 快取。
    const suffix = Date.now().toString(36) + Math.random().toString(36).slice(2);
    const res = await fetchImpl(SKIN_BIND_URL + '?refresh=' + suffix, { cache: 'reload' });
    if (res && res.ok) {
      const fresh = await res.json();
      if (skinBindingsCoverPaths(coords, fresh)) return fresh;
    }
  } catch (e) { /* 離線或重取失敗：繪製時略過無法定位的導引點 */ }
  return bind;
}

function hexColor(s, fallback = DEFAULT_MERIDIAN_COLOR) {
  try { return new THREE.Color(s || fallback); } catch (e) { return new THREE.Color(fallback); }
}

function clamp(v, lo, hi) { return v < lo ? lo : (v > hi ? hi : v); }

function easeOutCubic(t) { return 1 - Math.pow(1 - t, 3); }

// 雙指手勢：單指旋轉、雙指同時縮放＋平移（概念同 OrbitControls 的 touches.TWO = DOLLY_PAN）。
// screenSpacePanning：雙指上下移動時沿畫面上下平移，而不是沿著地面前後移動。
export const TOUCH_GESTURE = Object.freeze({
  enablePan: true,
  screenSpacePanning: true,
  panSpeed: 0.85,
  touches: Object.freeze({ ONE: 'ROTATE', TWO: 'DOLLY_PAN' }),
});

// 平移範圍：上下可從腳看到頭，左右／前後不讓模型整個跑出畫面。
export const PAN_BOUNDS = Object.freeze({ minX: -0.65, maxX: 0.65, minY: 0.0, maxY: 1.85, minZ: -0.65, maxZ: 0.65 });

/** 把平移目標限制在 PAN_BOUNDS 內，回傳實際套用的位移量（呼叫端要把相機同步位移，避免縮放或傾斜跳動）。 */
export function clampPanTarget(target) {
  const ox = target.x;
  const oy = target.y;
  const oz = target.z;
  target.x = clamp(ox, PAN_BOUNDS.minX, PAN_BOUNDS.maxX);
  target.y = clamp(oy, PAN_BOUNDS.minY, PAN_BOUNDS.maxY);
  target.z = clamp(oz, PAN_BOUNDS.minZ, PAN_BOUNDS.maxZ);
  return { x: target.x - ox, y: target.y - oy, z: target.z - oz };
}

/**
 * 依畫面位移（像素，dx 向右、dy 向下）算出「抓住模型拖曳」時觀察目標要移動的世界座標位移。
 * 相機位於 target - dist*(sin yaw*cos pitch, -sin pitch, cos yaw*cos pitch)，
 * 所以畫面右方 = (-cos yaw, 0, sin yaw)、畫面上方 = (sin yaw*sin pitch, cos pitch, cos yaw*sin pitch)。
 * 手指往右拖，目標往畫面左方移（模型跟著手指往右）；手指往下拖，目標往畫面上方移。
 */
export function screenPanDelta(dxPx, dyPx, yaw, pitch, dist, viewportHeight, fovDeg = 28, panSpeed = TOUCH_GESTURE.panSpeed) {
  const h = Math.max(1, viewportHeight || 1);
  const worldPerPx = (2 * dist * Math.tan((fovDeg * Math.PI) / 360)) / h * panSpeed;
  const cp = Math.cos(pitch);
  const sp = Math.sin(pitch);
  const right = [-Math.cos(yaw), 0, Math.sin(yaw)];
  const up = TOUCH_GESTURE.screenSpacePanning
    ? [Math.sin(yaw) * sp, cp, Math.cos(yaw) * sp]
    : [0, 1, 0];
  return {
    x: (-dxPx * right[0] + dyPx * up[0]) * worldPerPx,
    y: (-dxPx * right[1] + dyPx * up[1]) * worldPerPx,
    z: (-dxPx * right[2] + dyPx * up[2]) * worldPerPx,
  };
}

function normalizeAngleDelta(from, to) {
  let d = (to - from) % (Math.PI * 2);
  if (d > Math.PI) d -= Math.PI * 2;
  if (d < -Math.PI) d += Math.PI * 2;
  return d;
}

function detectWebGL() {
  try {
    const c = document.createElement('canvas');
    return !!(window.WebGLRenderingContext && (c.getContext('webgl2') || c.getContext('webgl')));
  } catch (e) {
    return false;
  }
}

// v15 暖色棚拍環境光：與核准的實驗室渲染（方案 A）相同的柔光箱配置
function createStudioSoftboxEnv(renderer) {
  const pmrem = new THREE.PMREMGenerator(renderer);
  const envScene = new THREE.Scene();
  envScene.background = new THREE.Color(0x1f2024);

  const addPanel = (col, inten, pos, scale, rot) => {
    const mesh = new THREE.Mesh(
      new THREE.PlaneGeometry(1, 1),
      new THREE.MeshBasicMaterial({ color: new THREE.Color(col).multiplyScalar(inten), side: THREE.DoubleSide })
    );
    mesh.position.set(...pos); mesh.scale.set(...scale); mesh.rotation.set(...rot);
    envScene.add(mesh);
  };

  addPanel(0xfff4e6, 1.55, [0, 6.5, -1.5], [7, 5.5, 1], [Math.PI / 2, 0, 0]);
  addPanel(0xffefe0, 2.25, [4.5, 2.6, -5.0], [5.0, 6.0, 1], [0.22, -0.72, 0]);
  addPanel(0xdbe8ff, 0.90, [-5.2, 1.8, -3.5], [5.5, 5.5, 1], [0.1, 0.92, 0]);
  addPanel(0xffe9d4, 1.85, [-3.8, 2.5, 4.8], [2.2, 6.5, 1], [0, -2.5, 0]);
  addPanel(0xe6eeff, 1.45, [3.6, 2.2, 4.8], [2.4, 6.2, 1], [0, 2.5, 0]);
  addPanel(0xffe4d6, 0.65, [0, -2.4, -3.2], [6.5, 3.8, 1], [-0.9, 0, 0]);
  addPanel(0xfff0e4, 0.85, [0, 1.4, 6.5], [6.5, 5.5, 1], [0, Math.PI, 0]);

  const rt = pmrem.fromScene(envScene, 0.045);
  pmrem.dispose();
  envScene.traverse((o) => {
    if (o.geometry) o.geometry.dispose();
    if (o.material) o.material.dispose();
  });
  return rt.texture;
}

function createMicroSkinNoiseCanvas() {
  const s = 256;
  const c = document.createElement('canvas'); c.width = s; c.height = s;
  const ctx = c.getContext('2d');
  const img = ctx.createImageData(s, s);
  let seed = 4219;
  const rand = () => { seed = (seed * 16807) % 2147483647; return (seed - 1) / 2147483646; };
  for (let i = 0; i < img.data.length; i += 4) {
    const n = (rand() - 0.5) * 16 + (rand() - 0.5) * 10;
    const v = Math.max(138, Math.min(202, Math.round(170 + n)));
    img.data[i] = v; img.data[i + 1] = v; img.data[i + 2] = v; img.data[i + 3] = 255;
  }
  ctx.putImageData(img, 0, 0);
  const tex = new THREE.CanvasTexture(c);
  tex.wrapS = THREE.RepeatWrapping; tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(8, 8);
  tex.colorSpace = THREE.NoColorSpace;
  return tex;
}

function createSubtleSkinTintCanvas(srcImage) {
  const w = srcImage.width || 1024, h = srcImage.height || 1024;
  const c = document.createElement('canvas'); c.width = w; c.height = h;
  const ctx = c.getContext('2d');
  ctx.drawImage(srcImage, 0, 0, w, h);
  const id = ctx.getImageData(0, 0, w, h);
  const d = id.data;
  // 256 色查找表，結果與逐像素計算相同。
  const tables = [1.015, 0.992, 0.968].map((factor) => {
    const t = new Uint8Array(256);
    for (let v = 0; v < 256; v++) t[v] = Math.round(Math.min(1, (v / 255) * factor) * 255);
    return t;
  });
  const [tr, tg, tb] = tables;
  for (let i = 0; i < d.length; i += 4) {
    // 輕微暖蜜桃／象牙白棚拍色調，不洗掉高光
    d[i] = tr[d[i]];
    d[i + 1] = tg[d[i + 1]];
    d[i + 2] = tb[d[i + 2]];
  }
  ctx.putImageData(id, 0, 0);
  const tex = new THREE.CanvasTexture(c);
  tex.flipY = false; tex.colorSpace = THREE.SRGBColorSpace; tex.needsUpdate = true;
  return tex;
}


// ── 服裝顏色與內衣褲材質（程序貼圖，不改 GLB） ─────────────────────────────
// 外罩顏色：參考台日韓近年常見的莫蘭迪／靜奢日常色，預設象牙白維持原本外觀。
export const COVERUP_COLORS = Object.freeze([
  Object.freeze({ id: 'ivory',    label: '象牙白',   hex: '#f6f1ea' }),
  Object.freeze({ id: 'oatmeal',  label: '燕麥杏',   hex: '#dfd1be' }),
  Object.freeze({ id: 'rose',     label: '乾燥玫瑰', hex: '#c88e96' }),
  Object.freeze({ id: 'sage',     label: '鼠尾草綠', hex: '#8fa592' }),
  Object.freeze({ id: 'mistblue', label: '霧霾藍',   hex: '#7c95ad' }),
  Object.freeze({ id: 'mocha',    label: '焦糖摩卡', hex: '#8d654d' }),
  Object.freeze({ id: 'wine',     label: '酒紅',     hex: '#7a2433' }),
  Object.freeze({ id: 'charcoal', label: '炭黑',     hex: '#26282e' }),
]);
export const DEFAULT_COVERUP_COLOR = 'ivory';

// 內衣褲顏色：參考常見內衣品牌與日常基本色。
export const UNDERWEAR_COLORS = Object.freeze([
  Object.freeze({ id: 'white',    label: '純白',   hex: '#f7f4f0' }),
  Object.freeze({ id: 'nude',     label: '裸膚',   hex: '#d8b39c' }),
  Object.freeze({ id: 'pink',     label: '柔霧粉', hex: '#d99ca6' }),
  Object.freeze({ id: 'blue',     label: '霧藍',   hex: '#7a91aa' }),
  Object.freeze({ id: 'wine',     label: '酒紅',   hex: '#761f2e' }),
  Object.freeze({ id: 'green',    label: '墨綠',   hex: '#28463c' }),
  Object.freeze({ id: 'black',    label: '曜石黑', hex: '#202228' }),
]);
export const DEFAULT_UNDERWEAR_COLOR = 'white';

export const UNDERWEAR_FABRICS = Object.freeze([
  Object.freeze({ id: 'cotton', label: '柔棉' }),
  Object.freeze({ id: 'satin',  label: '絲緞' }),
  Object.freeze({ id: 'lace',   label: '蕾絲' }),
  Object.freeze({ id: 'rib',    label: '羅紋' }),
]);
export const DEFAULT_UNDERWEAR_FABRIC = 'cotton';

// 內衣褲造型：四款剪裁不同的 3D 網格（經典款沿用原模型，其餘三款由身體表面外推產生）。
export const UNDERWEAR_STYLES = Object.freeze([
  Object.freeze({ id: 'classic',  label: '經典款',   straps: true }),
  Object.freeze({ id: 'triangle', label: '細帶三角', straps: true }),
  Object.freeze({ id: 'sport',    label: '運動款',   straps: false }),
  Object.freeze({ id: 'bandeau',  label: '平口抹胸', straps: false }),
]);
export const DEFAULT_UNDERWEAR_STYLE = 'classic';
const UNDERWEAR_STYLE_MESH = /bikini_(top|bottom)(?:_(triangle|sport|bandeau))?(?!\w)/;
/** 由網格名稱判斷屬於哪一款內衣褲；不是內衣褲上下身則回傳 null。 */
export function underwearStyleOfMesh(name) {
  const m = UNDERWEAR_STYLE_MESH.exec(String(name || '').toLowerCase());
  if (!m) return null;
  return m[2] || 'classic';
}

export const OUTFIT_STYLE_STORAGE_KEYS = Object.freeze({
  coverupColor: 'meridian-coverup-color',
  underwearColor: 'meridian-underwear-color',
  underwearFabric: 'meridian-underwear-fabric',
  underwearStyle: 'meridian-underwear-style',
});

function pickId(list, value, fallback) {
  return (typeof value === 'string' && list.some((o) => o.id === value)) ? value : fallback;
}
export function normalizeCoverupColor(v) { return pickId(COVERUP_COLORS, v, DEFAULT_COVERUP_COLOR); }
export function normalizeUnderwearColor(v) { return pickId(UNDERWEAR_COLORS, v, DEFAULT_UNDERWEAR_COLOR); }
export function normalizeUnderwearFabric(v) { return pickId(UNDERWEAR_FABRICS, v, DEFAULT_UNDERWEAR_FABRIC); }
export function normalizeUnderwearStyle(v) { return pickId(UNDERWEAR_STYLES, v, DEFAULT_UNDERWEAR_STYLE); }

/** 從 localStorage 讀回服裝選擇；沒存過、值無效或無法存取（無痕模式）時回到預設。 */
export function readOutfitStylePrefs(storage) {
  const get = (k) => { try { return storage ? storage.getItem(k) : null; } catch (e) { return null; } };
  return {
    coverupColor: normalizeCoverupColor(get(OUTFIT_STYLE_STORAGE_KEYS.coverupColor)),
    underwearColor: normalizeUnderwearColor(get(OUTFIT_STYLE_STORAGE_KEYS.underwearColor)),
    underwearFabric: normalizeUnderwearFabric(get(OUTFIT_STYLE_STORAGE_KEYS.underwearFabric)),
    underwearStyle: normalizeUnderwearStyle(get(OUTFIT_STYLE_STORAGE_KEYS.underwearStyle)),
  };
}
export function writeOutfitStylePref(storage, key, value) {
  try { if (storage) storage.setItem(key, value); } catch (e) { /* 無痕模式略過 */ }
}

function hexOf(list, id) { return (list.find((o) => o.id === id) || list[0]).hex; }

// 各外罩款式的布料個性：上色後仍保留原本的質感差異。
const COVERUP_FABRIC = Object.freeze({
  dress:    Object.freeze({ kind: 'drape', roughness: 0.74, sheen: 0.30, sheenRoughness: 0.62, clearcoat: 0.05, clearcoatRoughness: 0.50, env: 0.32, normal: 0.22 }),
  shirt:    Object.freeze({ kind: 'linen', roughness: 0.92, sheen: 0.12, sheenRoughness: 0.90, clearcoat: 0.00, clearcoatRoughness: 0.50, env: 0.22, normal: 0.10 }),
  cardigan: Object.freeze({ kind: 'knit',  roughness: 0.84, sheen: 0.42, sheenRoughness: 0.68, clearcoat: 0.00, clearcoatRoughness: 0.50, env: 0.28, normal: 0.70 }),
  wrap:     Object.freeze({ kind: 'satin', roughness: 0.36, sheen: 0.62, sheenRoughness: 0.34, clearcoat: 0.30, clearcoatRoughness: 0.24, env: 0.72, normal: 0.10 }),
});

function seededRand(seed) {
  let s = seed >>> 0;
  return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; };
}

function makeCanvas(w, h) {
  const c = document.createElement('canvas');
  c.width = w; c.height = h || w;
  return c;
}

/** 由高度場產生可平鋪的法線貼圖。 */
function heightToNormalTexture(height, s, strength) {
  const c = makeCanvas(s);
  const ctx = c.getContext('2d');
  const img = ctx.createImageData(s, s);
  const at = (x, y) => height[((y + s) % s) * s + ((x + s) % s)];
  for (let y = 0; y < s; y++) {
    for (let x = 0; x < s; x++) {
      const dx = (at(x + 1, y) - at(x - 1, y)) * strength;
      const dy = (at(x, y + 1) - at(x, y - 1)) * strength;
      const len = Math.hypot(dx, dy, 1);
      const i = (y * s + x) * 4;
      img.data[i] = Math.round((-dx / len * 0.5 + 0.5) * 255);
      img.data[i + 1] = Math.round((dy / len * 0.5 + 0.5) * 255);
      img.data[i + 2] = Math.round((1 / len * 0.5 + 0.5) * 255);
      img.data[i + 3] = 255;
    }
  }
  ctx.putImageData(img, 0, 0);
  const tex = new THREE.CanvasTexture(c);
  tex.wrapS = THREE.RepeatWrapping; tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.NoColorSpace;
  return tex;
}

function grayTexture(values, s, srgb) {
  const c = makeCanvas(s);
  const ctx = c.getContext('2d');
  const img = ctx.createImageData(s, s);
  for (let i = 0; i < s * s; i++) {
    const v = Math.max(0, Math.min(255, Math.round(values[i])));
    img.data[i * 4] = v; img.data[i * 4 + 1] = v; img.data[i * 4 + 2] = v; img.data[i * 4 + 3] = 255;
  }
  ctx.putImageData(img, 0, 0);
  const tex = new THREE.CanvasTexture(c);
  tex.wrapS = THREE.RepeatWrapping; tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = srgb ? THREE.SRGBColorSpace : THREE.NoColorSpace;
  return tex;
}

const fabricTexCache = new Map();
function cachedTex(key, build) {
  if (!fabricTexCache.has(key)) {
    try { fabricTexCache.set(key, build()); } catch (e) { fabricTexCache.set(key, null); }
  }
  return fabricTexCache.get(key);
}

/** 外罩布料法線：洋裝細緻垂墜紋、襯衫平織亞麻、針織裙直向羅紋、絲緞裹裙極細緞面。 */

const phTexLoader = new THREE.TextureLoader();
const phFabricNorCache = new Map();
const PH_FABRIC_URL = {
  knit: '/meridian-data/textures/fabric-knit-nor.webp',
  suit: '/meridian-data/textures/fabric-wool-nor.webp',
  drape: '/meridian-data/textures/fabric-suit-nor.webp',
  linen: '/meridian-data/textures/fabric-knit-nor.webp',
  cotton: '/meridian-data/textures/fabric-knit-nor.webp',
  satin: '/meridian-data/textures/fabric-satin-nor.webp',
};
function occupationNormalTexture(kind) {
  const url = PH_FABRIC_URL[kind] || PH_FABRIC_URL.linen;
  if (!phFabricNorCache.has(url)) {
    const tex = phTexLoader.load(url);
    tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
    tex.repeat.set(7, 7);
    phFabricNorCache.set(url, tex);
  }
  return phFabricNorCache.get(url);
}

function coverupNormalTexture(kind) {
  return cachedTex('cover-' + kind, () => {
    const s = 256;
    const h = new Float32Array(s * s);
    const rnd = seededRand(kind.length * 977 + 17);
    for (let y = 0; y < s; y++) {
      for (let x = 0; x < s; x++) {
        const u = x / s, v = y / s;
        let val = 0;
        if (kind === 'linen') {
          // 平織：經緯交錯，加上紗線粗細不均
          const warp = Math.sin(u * Math.PI * 2 * 28);
          const weft = Math.sin(v * Math.PI * 2 * 28);
          const over = ((Math.floor(u * 28) + Math.floor(v * 28)) % 2) === 0;
          val = (over ? warp : weft) * 0.55 + (rnd() - 0.5) * 0.25;
        } else if (kind === 'knit') {
          // 羅紋針織：直向凸條，每條內有細小的 V 形針目
          const rib = Math.sin(u * Math.PI * 2 * 24);
          const stitch = Math.cos(v * Math.PI * 2 * 48) * (0.35 + 0.25 * Math.cos(u * Math.PI * 2 * 48));
          val = rib * 0.8 + stitch * 0.25 + (rnd() - 0.5) * 0.08;
        } else if (kind === 'satin') {
          val = Math.sin(v * Math.PI * 2 * 96) * 0.12 + (rnd() - 0.5) * 0.05;
        } else {
          // 垂墜布：細斜紋與柔和雜訊
          val = Math.sin((u + v) * Math.PI * 2 * 72) * 0.25 + (rnd() - 0.5) * 0.18;
        }
        h[y * s + x] = val;
      }
    }
    return heightToNormalTexture(h, s, kind === 'knit' ? 2.2 : 1.4);
  });
}

/** 內衣褲材質貼圖組：{ normal, rough, color, alpha } */
function underwearFabricTextures(kind) {
  return cachedTex('uw-' + kind, () => {
    const s = 256;
    const h = new Float32Array(s * s);
    const rough = new Float32Array(s * s);
    const rnd = seededRand(kind.length * 613 + 5);
    if (kind === 'lace') {
      // 蕾絲：以畫布描繪細緻花卉網眼，花朵與葉片為實心線，底網半透明，花心鏤空
      const col = makeCanvas(s);
      const alp = makeCanvas(s);
      const cc = col.getContext('2d');
      const ac = alp.getContext('2d');
      cc.fillStyle = '#d9d9d9'; cc.fillRect(0, 0, s, s);
      ac.fillStyle = '#5a5a5a'; ac.fillRect(0, 0, s, s); // 底網：半透明
      const cell = s / 4;
      const drawMotif = (ctx, ox, oy, stroke, fill) => {
        ctx.save();
        ctx.translate(ox, oy);
        ctx.strokeStyle = stroke; ctx.fillStyle = fill;
        ctx.lineWidth = 2.2;
        // 六片花瓣
        for (let k = 0; k < 6; k++) {
          ctx.save();
          ctx.rotate((k / 6) * Math.PI * 2);
          ctx.beginPath();
          ctx.ellipse(0, -cell * 0.24, cell * 0.11, cell * 0.19, 0, 0, Math.PI * 2);
          ctx.fill(); ctx.stroke();
          ctx.restore();
        }
        // 花心鏤空
        ctx.beginPath(); ctx.arc(0, 0, cell * 0.07, 0, Math.PI * 2);
        ctx.fillStyle = fill === '#ffffff' ? '#5a5a5a' : '#bdbdbd';
        ctx.fill();
        // 葉片連到相鄰花朵
        ctx.fillStyle = fill; ctx.strokeStyle = stroke;
        for (let k = 0; k < 4; k++) {
          ctx.save();
          ctx.rotate(Math.PI / 4 + (k / 4) * Math.PI * 2);
          ctx.beginPath();
          ctx.ellipse(0, -cell * 0.5, cell * 0.06, cell * 0.13, 0, 0, Math.PI * 2);
          ctx.fill();
          ctx.restore();
        }
        ctx.restore();
      };
      // 底網格線
      ac.strokeStyle = '#9a9a9a'; ac.lineWidth = 1;
      cc.strokeStyle = '#cfcfcf'; cc.lineWidth = 1;
      for (let i = 0; i <= 16; i++) {
        const p = (i / 16) * s;
        for (const ctx of [ac, cc]) {
          ctx.beginPath(); ctx.moveTo(p, 0); ctx.lineTo(p, s); ctx.stroke();
          ctx.beginPath(); ctx.moveTo(0, p); ctx.lineTo(s, p); ctx.stroke();
        }
      }
      for (let gy = -1; gy <= 4; gy++) {
        for (let gx = -1; gx <= 4; gx++) {
          const ox = gx * cell + ((gy % 2 + 2) % 2) * cell * 0.5;
          const oy = gy * cell;
          drawMotif(cc, ox, oy, '#f2f2f2', '#f6f6f6');
          drawMotif(ac, ox, oy, '#ffffff', '#ffffff');
        }
      }
      const mk = (canvas, srgb) => {
        const t = new THREE.CanvasTexture(canvas);
        t.wrapS = THREE.RepeatWrapping; t.wrapT = THREE.RepeatWrapping;
        t.colorSpace = srgb ? THREE.SRGBColorSpace : THREE.NoColorSpace;
        return t;
      };
      // 由透明度畫布亮度當高度，產生蕾絲浮雕
      const ad = ac.getImageData(0, 0, s, s).data;
      for (let i = 0; i < s * s; i++) h[i] = ad[i * 4] / 255;
      return { color: mk(col, true), alpha: mk(alp, false), normal: heightToNormalTexture(h, s, 2.4), rough: null };
    }
    for (let y = 0; y < s; y++) {
      for (let x = 0; x < s; x++) {
        const u = x / s, v = y / s;
        let hv = 0, rv = 0;
        if (kind === 'rib') {
          const rib = Math.sin(u * Math.PI * 2 * 9);
          hv = rib * 0.85 + Math.cos(v * Math.PI * 2 * 64) * 0.18 * rib + (rnd() - 0.5) * 0.08;
          rv = 215 + rib * 10 + (rnd() - 0.5) * 8;
        } else if (kind === 'satin') {
          hv = Math.sin(v * Math.PI * 2 * 120) * 0.08 + (rnd() - 0.5) * 0.04;
          rv = 110 + Math.sin(v * Math.PI * 2 * 6) * 6 + (rnd() - 0.5) * 6;
        } else {
          // 柔棉：細小平織
          const warp = Math.sin(u * Math.PI * 2 * 80);
          const weft = Math.sin(v * Math.PI * 2 * 80);
          hv = (((Math.floor(u * 80) + Math.floor(v * 80)) % 2) === 0 ? warp : weft) * 0.4 + (rnd() - 0.5) * 0.2;
          rv = 225 + (rnd() - 0.5) * 10;
        }
        h[y * s + x] = hv;
        rough[y * s + x] = rv;
      }
    }
    return {
      normal: heightToNormalTexture(h, s, kind === 'rib' ? 2.0 : (kind === 'satin' ? 0.6 : 1.1)),
      rough: grayTexture(rough, s, false),
      color: null,
      alpha: null,
    };
  });
}

export function createMeridian3DViewer(opts) {
  const {
    container,
    onSelectPoint,
    onReady,
    onError,
    onProgress,
    onOpacityChange,
    onOutfitChange,
    onPoseChange,
    initialOutfit,
  } = opts;

  let disposed = false;
  let ready = false;
  let deferInitialRender = false;
  let loadingPromise = null;
  let rafId = 0;

  let renderer = null;
  let scene = null;
  let camera = null;
  let model = null;
  let bodyMeshes = [];
  let coverupMeshes = [];
  let underwearMeshes = [];
  const underwearBase = new Map();
  let outfitMeshMap = new Map(); // outfitId -> Mesh[]
  let hairMeshes = [];
  let skinnedMeshes = [];
  let skinPrimByMat = new Map(); // origMatName -> SkinnedMesh
  let boneMap = new Map(); // boneName -> Bone
  let boneRestLocal = new Map(); // boneName -> Quaternion
  let boneRestModel = new Map(); // boneName -> Quaternion (in model root space)
  let raycaster = null;
  let bodyRaycaster = null;

  let coordsData = null;
  let skinBindData = null;
  let byCode = new Map();
  let merColorMap = new Map();
  let merPathMap = new Map();
  let merCodeSetMap = new Map();
  let overviewWaitingAccel = false;
  let merExtraSet = new Set(); // 奇經八脈中的衝、帶、陰維、陽維、陰蹺、陽蹺
  let markers = []; // { code, meridianId, side, pos, normal, mesh, hitMesh }
  let markerGroup = null;
  let lineGroup = null;
  let meridianLineCache = new Map();
  let renderedLineMeridian = null;
  let selectRing = null;
  let hitMeshes = [];

  let activeMeridian = 'all';
  let activeRegionCodes = null;
  let activeCode = null;
  let coverupOpacity = 1.0;
  let activeOutfit = initialOutfit ? normalizeOccupation(initialOutfit) : DEFAULT_OUTFIT;
  let coverupColor = DEFAULT_COVERUP_COLOR;
  let underwearColor = DEFAULT_UNDERWEAR_COLOR;
  let underwearFabric = DEFAULT_UNDERWEAR_FABRIC;
  let underwearStyle = DEFAULT_UNDERWEAR_STYLE;
  let underwearStrapMeshes = [];
  let hairVisible = true;
  let skinSurfaceMeshes = [];
  let skinFaceDetailMeshes = [];
  let anatomyState = { skin: DEFAULT_SKIN_MODE, muscles: false, skeleton: false, organs: false };
  let anatomyActive = false;
  const anatomyGroup = new THREE.Group();
  anatomyGroup.name = 'AnatomyLayers';
  const anatomyModels = { muscles: null, skeleton: null, organs: null };
  const anatomyLoading = { muscles: null, skeleton: null, organs: null };
  let poseState = clampPoseState(POSE_PRESETS.neutral);
  const _tv0 = new THREE.Vector3();
  const _tv1 = new THREE.Vector3();
  const _tv2 = new THREE.Vector3();
  const _te1 = new THREE.Vector3();
  const _te2 = new THREE.Vector3();
  const _tn = new THREE.Vector3();
  const _tp = new THREE.Vector3();
  const _tq1 = new THREE.Quaternion();
  const _tq2 = new THREE.Quaternion();
  const _tqParent = new THREE.Quaternion();
  const _tqModelInv = new THREE.Quaternion();
  const _tqDesired = new THREE.Quaternion();
  const _axisX = new THREE.Vector3(1, 0, 0);
  const _axisZ = new THREE.Vector3(0, 0, 1);

  // Orbit state (relative to target)
  const orbit = {
    yaw: PRESETS.full.yaw,
    pitch: PRESETS.full.pitch,
    dist: PRESETS.full.dist,
    target: new THREE.Vector3(...PRESETS.full.target),
  };
  let anim = null; // { startMs, dur, from, to }

  // Pointer & touch gesture state
  const pointers = new Map();
  let dragStart = null;
  let pinchStartDist = 0;
  let pinchStartCamDist = 0;
  let twoFingerMid = null; // 雙指中點（上一幀），用來算平移量
  let multiTouchGesture = false; // 這輪手勢曾出現雙指：放開時不可當成點選穴位
  let lastTapMs = 0;

  const resizeObserver = typeof ResizeObserver === 'function' ? new ResizeObserver(() => resize()) : null;

  function applyCamera() {
    if (!camera) return;
    const cp = Math.cos(orbit.pitch);
    const sp = Math.sin(orbit.pitch);
    camera.position.set(
      orbit.target.x - orbit.dist * Math.sin(orbit.yaw) * cp,
      orbit.target.y + orbit.dist * sp,
      orbit.target.z - orbit.dist * Math.cos(orbit.yaw) * cp
    );
    camera.lookAt(orbit.target);
    camera.updateMatrixWorld();
  }

  function resize() {
    if (!renderer || !camera || !container) return;
    const rect = container.getBoundingClientRect();
    const w = Math.max(10, Math.round(rect.width));
    const h = Math.max(10, Math.round(rect.height));
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
    renderer.setSize(w, h, false);
    applyPosePanelInset();
    renderOnce();
  }

  let posePanelInset = 0;
  function applyPosePanelInset() {
    if (!renderer || !camera) return;
    const size = renderer.getSize(new THREE.Vector2());
    const w = Math.max(1, size.x);
    const h = Math.max(1, size.y);
    if (posePanelInset > 1) {
      camera.setViewOffset(w, h, 0, -posePanelInset, w, h);
    } else {
      camera.clearViewOffset();
    }
  }

  const _clothPoint = new THREE.Vector3();
  const _clothNormal = new THREE.Vector3();
  let clothSelectedMarker = null;

  function syncClothingOcclusion() {
    const occlude = !anatomyActive && effectiveCoverupOpacity() >= 0.995
      && occupationMeshes.some((m) => m.visible);
    function maskOverlay(o) {
      if (!o.isMesh || !o.material) return;
      const mat = o.material;
      if (mat.visible === false || o.userData.throughCloth) return;
      mat.stencilWrite = occlude;
      if (occlude) {
        mat.stencilWriteMask = 0;
        mat.stencilRef = 0;
        mat.stencilFunc = THREE.EqualStencilFunc;
        mat.stencilFail = THREE.KeepStencilOp;
        mat.stencilZFail = THREE.KeepStencilOp;
        mat.stencilZPass = THREE.KeepStencilOp;
      }
    }
    for (const group of [lineGroup, markerGroup]) {
      if (!group) continue;
      group.traverse((o) => {
        if (o.visible) maskOverlay(o);
      });
    }
    if (selectRing) {
      let ghost = selectRing.children.find((c) => c.userData.throughCloth);
      if (!ghost) {
        ghost = new THREE.Mesh(selectRing.geometry, new THREE.MeshBasicMaterial({
          color: 0xfff3a6,
          side: THREE.DoubleSide,
          transparent: true,
          opacity: 0.42,
          depthTest: false,
          depthWrite: false,
          stencilWrite: true,
          stencilWriteMask: 0,
          stencilRef: 1,
          stencilFunc: THREE.EqualStencilFunc,
        }));
        ghost.userData.throughCloth = true;
        ghost.renderOrder = 40;
        ghost.raycast = () => {};
        selectRing.add(ghost);
      }
      let facing = false;
      if (occlude && selectRing.visible && clothSelectedMarker) {
        selectRing.getWorldPosition(_clothPoint);
        _clothNormal.copy(clothSelectedMarker.normal)
          .transformDirection(markerGroup.matrixWorld);
        facing = _clothNormal.dot(_clothPoint.subVectors(camera.position, _clothPoint).normalize()) > 0.15;
      }
      ghost.visible = facing;
    }
  }

  function renderOnce() {
    if (!renderer || !scene || !camera || disposed || deferInitialRender) return;
    if (selectRing && selectRing.visible) {
      selectRing.lookAt(camera.position);
    }
    syncClothingOcclusion();
    renderer.render(scene, camera);
  }

  function startAnim(to, dur = 420) {
    anim = {
      startMs: performance.now(),
      dur,
      from: {
        yaw: orbit.yaw,
        pitch: orbit.pitch,
        dist: orbit.dist,
        target: orbit.target.clone(),
      },
      to: {
        yaw: orbit.yaw + normalizeAngleDelta(orbit.yaw, to.yaw),
        pitch: clamp(to.pitch, -1.18, 1.32),
        dist: clamp(to.dist, 0.36, 5.2),
        target: to.target instanceof THREE.Vector3 ? to.target.clone() : new THREE.Vector3(...to.target),
      },
    };
    tick();
  }

  function tick() {
    if (rafId || disposed) return;
    rafId = requestAnimationFrame(step);
  }

  function step(now) {
    rafId = 0;
    if (disposed) return;
    if (anim) {
      const t = clamp((now - anim.startMs) / anim.dur, 0, 1);
      const e = easeOutCubic(t);
      orbit.yaw = anim.from.yaw + (anim.to.yaw - anim.from.yaw) * e;
      orbit.pitch = anim.from.pitch + (anim.to.pitch - anim.from.pitch) * e;
      orbit.dist = anim.from.dist + (anim.to.dist - anim.from.dist) * e;
      orbit.target.lerpVectors(anim.from.target, anim.to.target, e);
      applyCamera();
      renderOnce();
      if (t >= 1) anim = null;
      else tick();
      return;
    }
    renderOnce();
  }

  const occupationMeshes = [];
  let displayedOutfit = activeOutfit;
  const builtOccupations = new Set();
  const occupationLoadPromises = new Map();

  function outfitOpacityLocked() {
    return !!occupationOf(activeOutfit).opaque;
  }

  function effectiveCoverupOpacity() {
    return outfitOpacityLocked() ? 1 : coverupOpacity;
  }

  function syncCoverupVisibility() {
    const op = effectiveCoverupOpacity();
    const show = !anatomyActive && op > 0.005;
    for (const cm of coverupMeshes) cm.visible = false;
    // 切換服裝時，新服裝尚未準備好就先保留上一套。
    if (builtOccupations.has(activeOutfit)) displayedOutfit = activeOutfit;
    for (const cm of occupationMeshes) {
      const oId = cm.userData && cm.userData.outfitId;
      cm.visible = show && oId === displayedOutfit;
      cm.material.transparent = op < 0.995;
      cm.material.opacity = op;
      // 不透明外罩寫入深度並標記模板緩衝區，遮住衣服底下的經絡線與穴位。
      // 內衣褲維持原本設定，保留其上的穴位與經絡線。
      const opaque = show && op >= 0.995;
      const mat = cm.material;
      mat.depthWrite = opaque;
      mat.stencilWrite = opaque;
      mat.stencilWriteMask = 255;
      mat.stencilRef = 1;
      mat.stencilFunc = THREE.AlwaysStencilFunc;
      mat.stencilFail = THREE.KeepStencilOp;
      mat.stencilZFail = THREE.KeepStencilOp;
      mat.stencilZPass = THREE.ReplaceStencilOp;
      if (cm.userData && cm.userData.baseRenderOrder == null) cm.userData.baseRenderOrder = cm.renderOrder;
      const baseOrder = cm.userData && cm.userData.baseRenderOrder != null ? cm.userData.baseRenderOrder : cm.renderOrder;
      // 半透明外罩畫在經絡線與穴位之後，讓被布料覆蓋的線條自然變淡，露出的皮膚維持原樣。
      cm.renderOrder = show && !opaque ? 22 + baseOrder : baseOrder;
      cm.material.needsUpdate = true;
    }
  }

  function applyCoverupOpacity(op) {
    const v = clamp(Number(op), 0, 1);
    coverupOpacity = outfitOpacityLocked() ? 1 : v;
    syncCoverupVisibility();
    if (typeof onOpacityChange === 'function') onOpacityChange(effectiveCoverupOpacity());
    renderOnce();
  }

  function setOutfit(outfitId) {
    const next = normalizeOccupation(outfitId);
    activeOutfit = next;
    let nextOp = nextOpacityOnOutfitSwitch(coverupOpacity);
    if (outfitOpacityLocked()) nextOp = 1;
    const opChanged = Math.abs(nextOp - coverupOpacity) > 1e-4;
    coverupOpacity = nextOp;
    ensureOccupationMeshes();
    loadOccupationGlb(activeOutfit);
    syncCoverupVisibility();
    applyOccupationColors();
    if (opChanged && typeof onOpacityChange === 'function') onOpacityChange(effectiveCoverupOpacity());
    if (typeof onOutfitChange === 'function') onOutfitChange(activeOutfit);
    renderOnce();
  }

  function occupationMaterial(role, fabric, isBack) {
    const white = role === 'white';
    const isSatin = fabric === 'satin';
    const isKnit = fabric === 'knit';
    const mat = new THREE.MeshPhysicalMaterial({
      color: new THREE.Color(white ? '#f6f4ef' : '#d8d2c8'),
      emissive: new THREE.Color(white ? '#f6f4ef' : '#d8d2c8'),
      emissiveIntensity: isBack ? 0.03 : (white ? 0.09 : 0.07),
      roughness: isSatin ? 0.48 : (isKnit ? 0.90 : (white ? 0.84 : 0.86)),
      metalness: 0,
      sheen: isSatin ? 0.35 : (isKnit ? 0.22 : 0.28),
      sheenRoughness: isSatin ? 0.45 : 0.78,
      sheenColor: new THREE.Color(white ? '#ffffff' : '#e6e0d8'),
      normalMap: occupationNormalTexture(fabric || 'linen'),
      normalScale: new THREE.Vector2(isBack ? 0.15 : 0.42, isBack ? 0.15 : 0.42),
      vertexColors: true,
      side: isBack ? THREE.BackSide : THREE.FrontSide,
      transparent: false,
      opacity: 1,
      depthWrite: false,
      envMapIntensity: 0.22,
    });
    return mat;
  }


  const occupationGlbCache = new Map(); // url -> Promise<Array<pieceDef>>
  const occupationGlbApplied = new Set(); // outfitId

  function loadGlbPieces(url) {
    if (!occupationGlbCache.has(url)) {
      occupationGlbCache.set(url, new Promise((resolve) => {
        const loader = new GLTFLoader();
        loader.load(url, (gltf) => {
          const list = [];
          gltf.scene.traverse((obj) => {
            if (!obj.isMesh || !obj.geometry) return;
            const ex = (obj.userData && obj.userData.role) ? obj.userData : (obj.geometry.userData || {});
            list.push({
              name: obj.name || 'garment',
              role: ex.role || 'main',
              layer: ex.layer == null ? 1 : ex.layer,
              fabric: ex.fabric || 'suit',
              hasBack: ex.hasBack !== false,
              geometry: obj.geometry,
            });
          });
          resolve(list);
        }, undefined, () => resolve([]));
      }));
    }
    return occupationGlbCache.get(url);
  }


  function boneKind(name) {
    const n = name || '';
    if (/^(upperarm|lowerarm|hand|index|middle|pinky|ring|thumb)/i.test(n)) return 'arm';
    if (/^clavicle/i.test(n)) return 'clav';
    if (/^(thigh|calf|foot|ball)/i.test(n)) return 'leg';
    return 'torso';
  }

  function repairOccupationSkinWeights(geometry, skeleton) {
    if (!geometry || !skeleton || geometry.userData.skinRepaired) return;
    const si = geometry.attributes.skinIndex;
    const sw = geometry.attributes.skinWeight;
    const pos = geometry.attributes.position;
    if (!si || !sw || !pos) return;
    geometry.userData.skinRepaired = true;
    const bones = skeleton.bones;
    const kinds = bones.map((b) => boneKind(b.name));
    const n = pos.count;
    const armW = new Float32Array(n);
    for (let i = 0; i < n; i++) {
      for (let k = 0; k < 4; k++) {
        if (kinds[si.getComponent(i, k)] === 'arm') armW[i] += sw.getComponent(i, k);
      }
    }

    const keyOf = (i) => Math.round(pos.getX(i) * 100000) + ',' + Math.round(pos.getY(i) * 100000) + ',' + Math.round(pos.getZ(i) * 100000);
    const parent = new Int32Array(n);
    for (let i = 0; i < n; i++) parent[i] = i;
    const find = (a) => { while (parent[a] !== a) { parent[a] = parent[parent[a]]; a = parent[a]; } return a; };
    const unite = (a, b) => { const ra = find(a), rb = find(b); if (ra !== rb) parent[rb] = ra; };
    const weld = new Map();
    for (let i = 0; i < n; i++) {
      const key = keyOf(i);
      if (weld.has(key)) unite(weld.get(key), i);
      else weld.set(key, i);
    }
    const index = geometry.index;
    const triCount = index ? index.count / 3 : n / 3;
    const vid = (t, c) => index ? index.getX(t * 3 + c) : t * 3 + c;
    for (let t = 0; t < triCount; t++) {
      const a = vid(t, 0), b = vid(t, 1), c = vid(t, 2);
      unite(a, b); unite(b, c);
    }
    const comps = new Map();
    for (let i = 0; i < n; i++) {
      const r = find(i);
      if (!comps.has(r)) comps.set(r, []);
      comps.get(r).push(i);
    }

    const nbr = Array.from({ length: n }, () => []);
    const addEdge = (a, b) => {
      if (a === b) return;
      nbr[a].push(b);
      nbr[b].push(a);
    };
    const groups = new Map();
    for (let i = 0; i < n; i++) {
      const key = keyOf(i);
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(i);
    }
    for (const g of groups.values()) {
      for (let a = 0; a < g.length; a++) for (let b = a + 1; b < g.length; b++) addEdge(g[a], g[b]);
    }
    for (let t = 0; t < triCount; t++) {
      const a = vid(t, 0), b = vid(t, 1), c = vid(t, 2);
      addEdge(a, b); addEdge(b, c); addEdge(c, a);
    }
    for (const g of groups.values()) {
      if (g.length < 2) continue;
      const union = new Set();
      for (const a of g) for (const b of nbr[a]) union.add(b);
      for (const a of g) {
        const have = new Set(nbr[a]);
        for (const b of union) if (b !== a && !have.has(b)) nbr[a].push(b);
      }
    }

    const idxOf = (name) => Math.max(0, bones.findIndex((b) => b.name === name));
    const spine = idxOf('spine_02');
    const pelvis = idxOf('pelvis');
    const upper = { l: idxOf('upperarm_l'), r: idxOf('upperarm_r') };

    const writeWeights = (i, pairs) => {
      let sum = 0;
      for (const p of pairs) sum += p[1];
      if (sum <= 1e-6) return;
      for (let k = 0; k < 4; k++) {
        const p = pairs[k];
        si.setComponent(i, k, p ? p[0] : 0);
        sw.setComponent(i, k, p ? p[1] / sum : 0);
      }
    };
    const collect = (i, allowed, fallback) => {
      const pairs = [];
      for (let k = 0; k < 4; k++) {
        const j = si.getComponent(i, k);
        const w = sw.getComponent(i, k);
        if (w > 1e-4 && allowed(kinds[j], bones[j] ? bones[j].name : '')) pairs.push([j, w]);
      }
      if (!pairs.length) pairs.push(fallback(i));
      pairs.sort((a, b) => b[1] - a[1]);
      return pairs;
    };

    const dist = (a, b) => Math.hypot(pos.getX(a) - pos.getX(b), pos.getY(a) - pos.getY(b), pos.getZ(a) - pos.getZ(b));
    const dijkstra = (seeds, members) => {
      const d = new Float64Array(n);
      d.fill(Infinity);
      const heap = [];
      const push = (item) => {
        heap.push(item);
        let i = heap.length - 1;
        while (i > 0) {
          const p = (i - 1) >> 1;
          if (heap[p][0] <= heap[i][0]) break;
          const tmp = heap[p]; heap[p] = heap[i]; heap[i] = tmp;
          i = p;
        }
      };
      const pop = () => {
        const top = heap[0];
        const last = heap.pop();
        if (heap.length) {
          heap[0] = last;
          let i = 0;
          while (true) {
            let s = i;
            const l = i * 2 + 1, r = l + 1;
            if (l < heap.length && heap[l][0] < heap[s][0]) s = l;
            if (r < heap.length && heap[r][0] < heap[s][0]) s = r;
            if (s === i) break;
            const tmp = heap[s]; heap[s] = heap[i]; heap[i] = tmp;
            i = s;
          }
        }
        return top;
      };
      for (const s of seeds) { d[s] = 0; push([0, s]); }
      while (heap.length) {
        const cur = pop();
        const du = cur[0], u = cur[1];
        if (du > d[u]) continue;
        for (const v of nbr[u]) {
          if (!members[v]) continue;
          const nd = du + dist(u, v);
          if (nd < d[v]) { d[v] = nd; push([nd, v]); }
        }
      }
      return d;
    };

    const influence = new Float32Array(n);
    const rewrite = new Uint8Array(n);
    let changed = false;
    for (const verts of comps.values()) {
      let minX = Infinity, maxX = -Infinity, armSum = 0;
      for (const i of verts) {
        minX = Math.min(minX, pos.getX(i));
        maxX = Math.max(maxX, pos.getX(i));
        armSum += armW[i];
      }
      const oneSide = minX > 0.08 || maxX < -0.08;
      if (oneSide && armSum / verts.length > 0.45) continue;
      const members = new Uint8Array(n);
      const sleeveSeeds = [];
      const torsoSeeds = [];
      for (const i of verts) {
        members[i] = 1;
        const x = pos.getX(i), y = pos.getY(i);
        const ax = Math.abs(x);
        if (ax > 0.18 && y > 1.10) sleeveSeeds.push(i);
        if (ax < 0.07 || y < 0.95 || (ax > 0.10 && ax < 0.17 && y < 1.04)) torsoSeeds.push(i);
      }
      if (!sleeveSeeds.length) continue;
      const ds = dijkstra(sleeveSeeds, members);
      const dt = dijkstra(torsoSeeds, members);
      const power = 1.6;
      for (const i of verts) {
        const a = ds[i], b = dt[i];
        let t = 0;
        if (!Number.isFinite(a) && !Number.isFinite(b)) t = 0;
        else if (!Number.isFinite(b)) t = 1;
        else if (!Number.isFinite(a)) t = 0;
        else {
          const ratio = b / (a + b + 1e-9);
          const rp = Math.pow(ratio, power);
          t = rp / (rp + Math.pow(1 - ratio, power));
        }
        influence[i] = t;
        rewrite[i] = 1;
        changed = true;
      }
    }
    if (!changed) return;

    // 袖管本身（含袖底、後側）要整段跟著手臂；只靠測地距離時，袖底會被判成軀幹而留在原地，
    // 和已經抬起的袖面拉成一片。從外側袖子沿「原本就有手臂權重」的頂點擴張，
    // 並擋住袖口以下的側縫，避免側縫被拉去手臂。
    const sleeve = new Uint8Array(n);
    for (const verts of comps.values()) {
      let minX = Infinity, maxX = -Infinity, armSum = 0;
      for (const i of verts) {
        minX = Math.min(minX, pos.getX(i));
        maxX = Math.max(maxX, pos.getX(i));
        armSum += armW[i];
      }
      const oneSide = minX > 0.08 || maxX < -0.08;
      if (oneSide && armSum / verts.length > 0.45) {
        for (const i of verts) sleeve[i] = 1;
        continue;
      }
      const members = new Uint8Array(n);
      const stack = [];
      for (const i of verts) {
        members[i] = 1;
        if (Math.abs(pos.getX(i)) > 0.17 && pos.getY(i) > 1.10) stack.push(i);
      }
      const seen = new Uint8Array(n);
      while (stack.length) {
        const u = stack.pop();
        if (seen[u]) continue;
        seen[u] = 1;
        sleeve[u] = 1;
        for (const v of nbr[u]) {
          if (!members[v] || seen[v]) continue;
          if (armW[v] < 0.35) continue;
          if (pos.getY(v) < 1.116 && Math.abs(pos.getX(v)) < 0.165) continue;
          stack.push(v);
        }
      }
    }
    for (let i = 0; i < n; i++) {
      if (sleeve[i] && rewrite[i]) influence[i] = 1;
    }
    for (let i = 0; i < n; i++) {
      if (!rewrite[i] || sleeve[i]) continue;
      let near = false;
      for (const v of nbr[i]) if (sleeve[v]) { near = true; break; }
      if (near) influence[i] = Math.max(influence[i], 0.38);
    }
    const armPairs = new Array(n);
    const torsoPairs = new Array(n);
    for (let i = 0; i < n; i++) {
      if (!rewrite[i]) continue;
      const side = pos.getX(i) >= 0 ? 'l' : 'r';
      armPairs[i] = collect(i, (kind) => kind === 'arm' || kind === 'clav', () => [upper[side], 1]);
      torsoPairs[i] = collect(i, (kind) => kind !== 'arm', () => [pos.getY(i) < 0.95 ? pelvis : spine, 1]);
    }
    for (let i = 0; i < n; i++) {
      if (!rewrite[i]) continue;
      const t = influence[i];
      const acc = new Map();
      for (const p of armPairs[i]) acc.set(p[0], (acc.get(p[0]) || 0) + p[1] * t);
      for (const p of torsoPairs[i]) acc.set(p[0], (acc.get(p[0]) || 0) + p[1] * (1 - t));
      const pairs = [...acc.entries()].map(([j, w]) => [j, w]).sort((a, b) => b[1] - a[1]).slice(0, 4);
      writeWeights(i, pairs);
    }
    si.needsUpdate = true;
    sw.needsUpdate = true;
  }

  function addOccupationPieceMeshes(body, outfitId, pieces, tag) {
    for (const piece of pieces) {
      const layer = piece.layer == null ? 1 : piece.layer;
      const passes = piece.hasBack === false ? [false] : [true, false];
      for (const isBack of passes) {
        const mesh = new THREE.SkinnedMesh(piece.geometry, occupationMaterial(piece.role, piece.fabric, isBack));
        mesh.name = 'occupation_' + outfitId + '_' + piece.role + (isBack ? '_in' : '');
        mesh.frustumCulled = false;
        mesh.renderOrder = isBack ? (1 + Math.min(layer, 1)) : (3 + layer);
        mesh.userData = { outfitId, role: piece.role, isBack, source: tag };
        repairOccupationSkinWeights(piece.geometry, body.skeleton);
        mesh.bind(body.skeleton, body.bindMatrix);
        mesh.position.copy(body.position);
        mesh.quaternion.copy(body.quaternion);
        mesh.scale.copy(body.scale);
        (body.parent || model).add(mesh);
        occupationMeshes.push(mesh);
      }
    }
  }

  function loadOccupationGlb(outfitId) {
    const id = normalizeOccupation(outfitId);
    if (builtOccupations.has(id)) return Promise.resolve();
    if (occupationLoadPromises.has(id)) return occupationLoadPromises.get(id);
    const body = bodyMeshes[0];
    if (!body || !body.isSkinnedMesh || !body.skeleton) return Promise.resolve();
    const cfg = OCCUPATION_GLB_CONFIG[id] || [];
    const finish = () => {
      builtOccupations.add(id);
      occupationGlbApplied.add(id);
      syncCoverupVisibility();
      applyOccupationColors();
      renderOnce();
    };
    if (!cfg.length) {
      addOccupationPieceMeshes(body, id, buildOccupationPieces(body, id), 'proc');
      finish();
      return Promise.resolve();
    }
    const promise = Promise.all(cfg.map((entry) => loadGlbPieces(entry.url).then((list) =>
      list.map((p) => entry.roleOverride ? { ...p, role: entry.roleOverride } : p)
    ))).then((groups) => {
      occupationLoadPromises.delete(id);
      if (disposed || id !== activeOutfit) return;
      const glbPieces = groups.flat();
      if (glbPieces.length) {
        addOccupationPieceMeshes(body, id, glbPieces, 'glb');
        const overlays = buildOccupationPieces(body, id, { withGlb: true });
        addOccupationPieceMeshes(body, id, overlays, 'overlay');
      } else {
        // 只在服裝檔無法載入時，為目前選擇的服裝建立程序式替代衣片。
        addOccupationPieceMeshes(body, id, buildOccupationPieces(body, id), 'proc');
      }
      finish();
    });
    occupationLoadPromises.set(id, promise);
    return promise;
  }

  function ensureOccupationMeshes() {
    return loadOccupationGlb(activeOutfit);
  }

  function applyOccupationColors() {
    const hex = occupationColorHex(activeOutfit, coverupColor);
    const base = new THREE.Color(hex);
    for (const cm of occupationMeshes) {
      if (displayedOutfit !== activeOutfit && cm.userData && cm.userData.outfitId === displayedOutfit) continue;
      const role = cm.userData && cm.userData.role;
      const isBack = !!(cm.userData && cm.userData.isBack);
      const col = cm.material.color;
      if (role === 'white') {
        if (activeOutfit === 'doctor') col.copy(base);
        else col.set('#f5f3ee');
      } else if (role === 'accent') {
        if (activeOutfit === 'student') col.set('#8f283a');
        else if (activeOutfit === 'flight') col.set('#c84458');
        else if (activeOutfit === 'office') col.set('#6d2b3a');
        else if (activeOutfit === 'nurse') col.set('#eef5fb');
        else col.copy(base);
      } else if (role === 'secondary') {
        if (activeOutfit === 'doctor') col.set('#86a4c2');
        else if (activeOutfit === 'yoga') col.set('#2c303a').lerp(base, 0.14);
        else if (activeOutfit === 'nurse') col.copy(base).multiplyScalar(0.86);
        else if (activeOutfit === 'office') col.copy(base).multiplyScalar(0.80);
        else col.copy(base);
      } else if (role === 'trim') {
        if (activeOutfit === 'doctor') col.set('#2b303a');
        else col.copy(base).multiplyScalar(0.72);
      } else {
        col.copy(base);
      }
      if (isBack) col.multiplyScalar(0.62);
      if (cm.material.emissive) cm.material.emissive.copy(col);
    }
  }

  function resolveMeshOutfitId(obj) {
    if (MESH_TO_OUTFIT.has(obj.name)) return MESH_TO_OUTFIT.get(obj.name);
    if (obj.parent && MESH_TO_OUTFIT.has(obj.parent.name)) return MESH_TO_OUTFIT.get(obj.parent.name);
    const n = (obj.name || '').toLowerCase();
    const pn = ((obj.parent && obj.parent.name) || '').toLowerCase();
    const combo = n + ' ' + pn;
    if (combo.includes('coverup_dress')) return 'dress';
    if (combo.includes('coverup_shirt')) return 'shirt';
    if (combo.includes('coverup_cardigan')) return 'cardigan';
    if (combo.includes('coverup_wrap')) return 'wrap';
    return null;
  }

  function applyV16Materials(root) {
    coverupMeshes = [];
    underwearMeshes = [];
    underwearStrapMeshes = [];
    underwearBase.clear();
    outfitMeshMap = new Map();
    hairMeshes = [];
    bodyMeshes = [];
    skinSurfaceMeshes = [];
    skinFaceDetailMeshes = [];
    skinnedMeshes = [];
    skinPrimByMat = new Map();
    const skinRoughMap = createMicroSkinNoiseCanvas();
    let enhancedSkinMap = null;

    // 先從身體貼圖產生暖色調版本，確保嘴唇（與身體共用皮膚貼圖）也套用同一張
    root.traverse((o) => {
      if (!o.isMesh || !o.material || enhancedSkinMap) return;
      const m = o.material;
      if (/^human\.body$/.test((m.name || '').toLowerCase()) && m.map && m.map.image) {
        try { enhancedSkinMap = createSubtleSkinTintCanvas(m.map.image); } catch (e) { enhancedSkinMap = null; }
      }
    });

    root.traverse((o) => {
      if (!o.isMesh) return;
      if (o.isSkinnedMesh) {
        o.frustumCulled = false;
        skinnedMeshes.push(o);
      }
      const m = o.material;
      if (!m) return;
      const origMatName = m.name || '';
      const nl = origMatName.toLowerCase();

      const isHumanNode = o.name === 'Human' || (o.parent && o.parent.name === 'Human');
      if (isHumanNode && o.isSkinnedMesh && origMatName) {
        skinPrimByMat.set(origMatName, o);
      }

      const outfitId = resolveMeshOutfitId(o);
      if (outfitId || /coverup/.test(nl)) {
        const fabric = COVERUP_FABRIC[outfitId || DEFAULT_OUTFIT] || COVERUP_FABRIC.dress;
        const isSkirt = /skirt|dress/.test(nl) || /skirt|dress/.test((o.name || '').toLowerCase());
        o.material = new THREE.MeshPhysicalMaterial({
          name: origMatName,
          map: m.map || null,
          normalMap: coverupNormalTexture(fabric.kind),
          normalScale: new THREE.Vector2(fabric.normal, fabric.normal),
          color: new THREE.Color(hexOf(COVERUP_COLORS, coverupColor)),
          roughness: fabric.roughness,
          metalness: 0.0,
          sheen: fabric.sheen,
          sheenColor: new THREE.Color(0xffffff),
          sheenRoughness: fabric.sheenRoughness,
          clearcoat: fabric.clearcoat,
          clearcoatRoughness: fabric.clearcoatRoughness,
          transparent: coverupOpacity < 0.995,
          opacity: coverupOpacity,
          depthWrite: coverupOpacity >= 0.98,
          side: THREE.DoubleSide,
          envMapIntensity: fabric.env,
        });
        o.renderOrder = isSkirt ? 3 : 2;
        o.userData = Object.assign({}, o.userData, { outfitId: outfitId || DEFAULT_OUTFIT });
        coverupMeshes.push(o);
        if (outfitId) {
          if (!outfitMeshMap.has(outfitId)) outfitMeshMap.set(outfitId, []);
          outfitMeshMap.get(outfitId).push(o);
        }
      } else if (/human\.(body|ears|fingernails|toenails)$/.test(nl)) {
        const isNail = /nail/.test(nl);
        o.material = new THREE.MeshPhysicalMaterial({
          name: m.name,
          map: enhancedSkinMap || m.map,
          color: isNail ? 0xffffff : 0xfff8f3,
          roughness: isNail ? 0.30 : 1.0,
          roughnessMap: isNail ? null : skinRoughMap,
          metalness: 0.0,
          envMapIntensity: isNail ? 0.65 : 0.34,
          sheen: isNail ? 0.0 : 0.38,
          sheenColor: new THREE.Color(0xffc0aa),
          sheenRoughness: 0.66,
          clearcoat: isNail ? 0.50 : 0.05,
          clearcoatRoughness: isNail ? 0.20 : 0.54,
        });
        if (/human\.body$/.test(nl)) bodyMeshes.push(o);
        skinSurfaceMeshes.push(o);
      } else if (/lips/.test(nl)) {
        // 自然唇：柔霧玫瑰裸粉，低反光
        o.material = new THREE.MeshPhysicalMaterial({
          name: m.name,
          map: enhancedSkinMap || m.map,
          color: 0xfff8f4,
          roughness: 0.72,
          metalness: 0.0,
          roughnessMap: skinRoughMap,
          clearcoat: 0.09,
          clearcoatRoughness: 0.44,
          envMapIntensity: 0.28,
          sheen: 0.32,
          sheenColor: new THREE.Color(0xf2b4ae),
          sheenRoughness: 0.62,
        });
        skinSurfaceMeshes.push(o);
      } else if (/bikini_clear_strap/.test(nl)) {
        underwearStrapMeshes.push(o);
        // 透明 TPU 肩帶：低不透明度＋高光澤清漆層＋不寫深度，露出下方肩部穴位
        o.material = new THREE.MeshPhysicalMaterial({
          name: origMatName,
          color: new THREE.Color(0xf4f8ff),
          transparent: true,
          opacity: 0.24,
          roughness: 0.12,
          metalness: 0.0,
          clearcoat: 0.85,
          clearcoatRoughness: 0.10,
          envMapIntensity: 0.85,
          depthWrite: false,
          side: THREE.DoubleSide,
        });
        o.renderOrder = 4;
      } else if (/bikini_strap_ring/.test(nl)) {
        underwearStrapMeshes.push(o);
        // 霧透銀白肩帶調節環：搭配透明肩帶不顯突兀
        o.material = new THREE.MeshPhysicalMaterial({
          name: origMatName,
          color: new THREE.Color(0xdce3ec),
          transparent: true,
          opacity: 0.44,
          roughness: 0.20,
          metalness: 0.55,
          clearcoat: 0.65,
          clearcoatRoughness: 0.18,
          envMapIntensity: 0.80,
          depthWrite: false,
          side: THREE.DoubleSide,
        });
        o.renderOrder = 4;
      } else if (/bikini_gold/.test(nl)) {
        underwearStrapMeshes.push(o);
        o.material = new THREE.MeshStandardMaterial({
          name: origMatName,
          color: new THREE.Color(0xe0be7a),
          metalness: 0.90,
          roughness: 0.22,
          envMapIntensity: 1.0,
        });
      } else if (/bikini/.test(nl)) {
        o.material = new THREE.MeshPhysicalMaterial({
          name: m.name,
          map: m.map,
          normalMap: m.normalMap,
          normalScale: new THREE.Vector2(0.32, 0.32),
          color: 0xf5f0ed,
          roughness: 0.86,
          metalness: 0.0,
          sheen: 0.26,
          sheenColor: new THREE.Color(0xffffff),
          sheenRoughness: 0.80,
          envMapIntensity: 0.28,
          side: THREE.DoubleSide,
        });
        // 只替內衣褲上下身換色與換材質；透明肩帶、調節環與金屬件維持原樣
        const uwName = ((o.name || '') + ' ' + ((o.parent && o.parent.name) || '')).toLowerCase();
        const uwStyle = underwearStyleOfMesh(o.name) || underwearStyleOfMesh(o.parent && o.parent.name);
        if (uwStyle) {
          o.userData = Object.assign({}, o.userData, { underwearStyle: uwStyle });
          underwearMeshes.push(o);
          underwearBase.set(o, { map: m.map || null, normalMap: m.normalMap || null });
        }
      } else if (/updo_hairpin|hairpin_wood/.test(nl)) {
        o.material = new THREE.MeshPhysicalMaterial({
          name: m.name,
          map: m.map,
          color: 0xffffff,
          roughness: 0.34,
          metalness: 0.0,
          clearcoat: 0.42,
          clearcoatRoughness: 0.24,
          envMapIntensity: 0.80,
        });
        hairMeshes.push(o);
      } else if (/updo_twist/.test(nl)) {
        o.material = new THREE.MeshPhysicalMaterial({
          name: m.name,
          map: m.map,
          normalMap: m.normalMap,
          normalScale: new THREE.Vector2(0.40, 0.40),
          color: 0xffffff,
          roughness: 0.72,
          metalness: 0.0,
          sheen: 0.22,
          sheenColor: new THREE.Color(0x7c5840),
          sheenRoughness: 0.72,
          envMapIntensity: 0.32,
          side: THREE.DoubleSide,
        });
        hairMeshes.push(o);
      } else if (/updo_|hazel_hair/.test(nl)) {
        o.material = new THREE.MeshPhysicalMaterial({
          name: m.name,
          map: m.map,
          normalMap: m.normalMap,
          normalScale: new THREE.Vector2(0.38, 0.38),
          color: 0xffffff,
          roughness: 0.70,
          metalness: 0.0,
          alphaTest: 0.16,
          side: THREE.DoubleSide,
          sheen: 0.22,
          sheenColor: new THREE.Color(0x7c5840),
          sheenRoughness: 0.72,
          envMapIntensity: 0.36,
        });
        o.renderOrder = 3;
        hairMeshes.push(o);
      } else if (/inner_scalp/.test(nl)) {
        o.material = new THREE.MeshStandardMaterial({
          name: m.name,
          map: m.map || null,
          color: m.map ? 0xd8c8be : 0x261a14,
          roughness: 0.94,
          metalness: 0.0,
          envMapIntensity: 0.15,
          side: THREE.DoubleSide,
        });
        o.renderOrder = 1;
        hairMeshes.push(o);
      } else if (/hair_parting/.test(nl)) {
        o.material = new THREE.MeshStandardMaterial({
          name: m.name,
          map: m.map,
          color: 0xffffff,
          transparent: true,
          depthWrite: false,
          opacity: 0.65,
          roughness: 0.85,
          metalness: 0.0,
          side: THREE.DoubleSide,
        });
        o.renderOrder = 5;
        hairMeshes.push(o);
      } else if (/eyebrow|eyelash/.test(nl)) {
        o.material = new THREE.MeshStandardMaterial({
          name: m.name,
          map: m.map,
          color: 0xf2e8e2,
          transparent: true,
          opacity: 0.96,
          depthWrite: false,
          side: THREE.DoubleSide,
          roughness: 0.72,
          metalness: 0.0,
          envMapIntensity: 0.30,
        });
        o.renderOrder = 1;
        skinFaceDetailMeshes.push(o);
      } else if (/high-poly|eye/.test(nl)) {
        o.material = new THREE.MeshPhysicalMaterial({
          name: m.name,
          map: m.map,
          color: 0xffffff,
          roughness: 0.03,
          metalness: 0.0,
          clearcoat: 1.0,
          clearcoatRoughness: 0.02,
          envMapIntensity: 1.35,
        });
        skinFaceDetailMeshes.push(o);
      }
    });
  }

  function captureRestSkeleton(root) {
    boneMap = new Map();
    boneRestLocal = new Map();
    boneRestModel = new Map();
    if (!root) return;
    root.updateMatrixWorld(true);
    const rootWorldInv = new THREE.Matrix4().copy(root.matrixWorld).invert();
    root.traverse((o) => {
      if (!o.isBone) return;
      boneMap.set(o.name, o);
      boneRestLocal.set(o.name, o.quaternion.clone());
      const matInModel = new THREE.Matrix4().multiplyMatrices(rootWorldInv, o.matrixWorld);
      const q = new THREE.Quaternion().setFromRotationMatrix(matInModel);
      boneRestModel.set(o.name, q);
    });
  }

  function applyWorldDeltaToBone(boneName, deltaQuat) {
    const bone = boneMap.get(boneName);
    const restModel = boneRestModel.get(boneName);
    if (!bone || !restModel || !model) return;
    model.updateMatrixWorld(true);
    model.getWorldQuaternion(_tqModelInv).invert();
    _tqDesired.multiplyQuaternions(deltaQuat, restModel);
    if (bone.parent) {
      bone.parent.getWorldQuaternion(_tqParent);
      _tqParent.premultiply(_tqModelInv);
      bone.quaternion.multiplyQuaternions(_tqParent.invert(), _tqDesired);
    } else {
      bone.quaternion.copy(_tqDesired);
    }
    bone.updateMatrixWorld(true);
  }

  function isPoseNeutral() {
    return Math.abs(poseState.armRaise) < 0.05
      && Math.abs(poseState.armForward) < 0.05
      && Math.abs(poseState.legSpread) < 0.05
      && Math.abs(poseState.kneeBend) < 0.05
      && Math.abs(poseState.elbowFlex) < 0.05
      && Math.abs(poseState.armRotate) < 0.05;
  }

  // 在骨頭目前的世界方向上再疊加一個世界空間旋轉（不會像 applyWorldDeltaToBone 那樣回到靜止姿勢重算）
  const _rwWorld = new THREE.Quaternion();
  const _rwParent = new THREE.Quaternion();
  const _rwDesired = new THREE.Quaternion();
  function rotateBoneByWorldQuat(boneName, deltaWorld) {
    const bone = boneMap.get(boneName);
    if (!bone) return;
    bone.updateMatrixWorld(true);
    bone.getWorldQuaternion(_rwWorld);
    _rwDesired.multiplyQuaternions(deltaWorld, _rwWorld);
    if (bone.parent) {
      bone.parent.getWorldQuaternion(_rwParent);
      bone.quaternion.copy(_rwParent.invert().multiply(_rwDesired));
    } else {
      bone.quaternion.copy(_rwDesired);
    }
    bone.updateMatrixWorld(true);
  }

  const _bonePosA = new THREE.Vector3();
  const _bonePosB = new THREE.Vector3();
  const _boneAxis = new THREE.Vector3();
  const _boneQuat = new THREE.Quaternion();

  /** 屈肘：前臂繞肘關節的鉸鏈軸往身體前方彎。鉸鏈軸取前臂骨目前的局部 X 軸（靜止時約為左右方向），會跟著上臂抬高／前擺一起轉動。 */
  function applyElbowFlex(flexRad) {
    if (Math.abs(flexRad) < 1e-4) return;
    for (const side of ['l', 'r']) {
      const elbow = boneMap.get('lowerarm_' + side);
      if (!elbow) continue;
      elbow.getWorldQuaternion(_boneQuat);
      _boneAxis.set(1, 0, 0).applyQuaternion(_boneQuat).normalize();
      // 本模型前方為 -Z；局部 X 軸左右臂同向，正角度會把前臂帶往身體後方（反折），故取負號讓正值往身體前方彎
      _tq1.setFromAxisAngle(_boneAxis, -flexRad);
      rotateBoneByWorldQuat('lowerarm_' + side, _tq1);
    }
  }

  /** 旋轉手臂：整條手臂繞上臂縱軸旋轉。正值外旋、負值內旋；左右鏡像所以旋轉方向相反。 */
  function applyArmRotate(rotRad) {
    if (Math.abs(rotRad) < 1e-4) return;
    for (const side of ['l', 'r']) {
      const upper = boneMap.get('upperarm_' + side);
      const elbow = boneMap.get('lowerarm_' + side);
      if (!upper || !elbow) continue;
      upper.getWorldPosition(_bonePosA);
      elbow.getWorldPosition(_bonePosB);
      _boneAxis.subVectors(_bonePosA, _bonePosB); // 由肘指向肩，沿上臂縱軸向上
      if (_boneAxis.lengthSq() < 1e-8) continue;
      _boneAxis.normalize();
      // 目前軸向：正值讓掌心轉向後方（內旋），故取負號，使正值＝外旋（掌心轉向前方）、負值＝內旋
      const sign = side === 'l' ? -1 : 1;
      _tq1.setFromAxisAngle(_boneAxis, sign * rotRad);
      rotateBoneByWorldQuat('upperarm_' + side, _tq1);
    }
  }

  function applySkeletonPose(nextPose) {
    poseState = anatomyActive ? clampPoseState(POSE_PRESETS.neutral) : clampPoseState(nextPose);
    if (!model || boneMap.size === 0) {
      if (typeof onPoseChange === 'function') onPoseChange(Object.assign({}, poseState));
      return;
    }

    resetBonesToRest();
    model.updateMatrixWorld(true);

    const deg = Math.PI / 180;
    const armRaiseDeg = poseState.armRaise;
    const clavDeg = computeClavicleRaiseDeg(armRaiseDeg);
    const armFwdRad = poseState.armForward * deg;
    const armRaiseRad = armRaiseDeg * deg;
    const clavRad = clavDeg * deg;
    const legSpreadRad = poseState.legSpread * deg;
    const kneeBendRad = poseState.kneeBend * deg;

    if (clavRad > 1e-4) {
      _tq1.setFromAxisAngle(_axisZ, clavRad);
      applyWorldDeltaToBone('clavicle_l', _tq1);
      _tq1.setFromAxisAngle(_axisZ, -clavRad);
      applyWorldDeltaToBone('clavicle_r', _tq1);
    }

    if (Math.abs(armRaiseRad) > 1e-4 || Math.abs(armFwdRad) > 1e-4) {
      _tq1.setFromAxisAngle(_axisZ, armRaiseRad);
      _tq2.setFromAxisAngle(_axisX, armFwdRad);
      _tq1.multiply(_tq2);
      applyWorldDeltaToBone('upperarm_l', _tq1);

      _tq1.setFromAxisAngle(_axisZ, -armRaiseRad);
      _tq2.setFromAxisAngle(_axisX, armFwdRad);
      _tq1.multiply(_tq2);
      applyWorldDeltaToBone('upperarm_r', _tq1);
    }

    // applyWorldDeltaToBone 以休息姿勢為基準覆寫骨頭，因此分腿與屈膝必須合成同一個旋轉，
    // 否則後面的屈膝會把雙腿張開的旋轉蓋掉，分腿看起來和自然站姿一樣。
    const spreadRad = legSpreadRad > 1e-4 ? legSpreadRad : 0;
    const hipRad = kneeBendRad > 1e-4 ? kneeBendRad * 0.5 : 0;
    if (spreadRad > 1e-4 || hipRad > 1e-4) {
      _tq1.setFromAxisAngle(_axisZ, spreadRad);
      _tq2.setFromAxisAngle(_axisX, hipRad);
      _tq1.multiply(_tq2);
      applyWorldDeltaToBone('thigh_l', _tq1);
      _tq1.setFromAxisAngle(_axisZ, -spreadRad);
      _tq2.setFromAxisAngle(_axisX, hipRad);
      _tq1.multiply(_tq2);
      applyWorldDeltaToBone('thigh_r', _tq1);
    }

    if (spreadRad > 1e-4 && kneeBendRad <= 1e-4) {
      const footComp = spreadRad * 0.72;
      _tq1.setFromAxisAngle(_axisZ, spreadRad - footComp);
      applyWorldDeltaToBone('foot_l', _tq1);
      _tq1.setFromAxisAngle(_axisZ, -(spreadRad - footComp));
      applyWorldDeltaToBone('foot_r', _tq1);
    }

    if (kneeBendRad > 1e-4) {
      // 站姿屈膝：髖向前屈約一半、膝向後屈、踝背屈讓腳掌維持貼地，骨盆隨之下沉。

      _tq1.setFromAxisAngle(_axisX, -hipRad);
      applyWorldDeltaToBone('calf_l', _tq1);
      applyWorldDeltaToBone('calf_r', _tq1);

      // 腳掌回到接近水平；若同時分腿，保留原本的左右腳掌補償
      const footSpread = legSpreadRad > 1e-4 ? legSpreadRad * 0.72 : 0;
      _tq1.setFromAxisAngle(_axisZ, footSpread);
      applyWorldDeltaToBone('foot_l', _tq1);
      _tq1.setFromAxisAngle(_axisZ, -footSpread);
      applyWorldDeltaToBone('foot_r', _tq1);

      const drop = (0.4107 + 0.4057) * (1 - Math.cos(hipRad));
      shiftPelvisY(-drop);
    }

    model.updateMatrixWorld(true);
    applyElbowFlex(poseState.elbowFlex * deg);
    applyArmRotate(poseState.armRotate * deg);

    model.updateMatrixWorld(true);
    const seenSkel = new Set();
    for (const sm of skinnedMeshes) {
      if (sm.skeleton && !seenSkel.has(sm.skeleton)) {
        seenSkel.add(sm.skeleton);
        sm.skeleton.update();
      }
    }

    updateAcupointPositions();
    const prevKey = renderedLineMeridian;
    disposeLineCache();
    if (prevKey) rebuildMeridianLines(prevKey);

    if (typeof onPoseChange === 'function') onPoseChange(Object.assign({}, poseState));
    renderOnce();
  }

  let pelvisRestPos = null;
  const _qp = new THREE.Quaternion();
  const _qv = new THREE.Vector3();


  function shiftPelvisY(dy) {
    const pelvis = boneMap.get('pelvis');
    if (!pelvis || !Number.isFinite(dy) || Math.abs(dy) < 1e-5) return;
    if (!pelvisRestPos) pelvisRestPos = pelvis.position.clone();
    const clamped = clamp(dy, -0.25, 0.08);
    pelvis.position.copy(pelvisRestPos);
    if (pelvis.parent) {
      pelvis.parent.updateMatrixWorld(true);
      const o = _qv.set(0, 0, 0);
      const up = _tp.set(0, clamped, 0);
      const inv = new THREE.Matrix4().copy(pelvis.parent.matrixWorld).invert();
      o.applyMatrix4(inv);
      up.applyMatrix4(inv);
      pelvis.position.add(up.sub(o));
    } else {
      pelvis.position.y += clamped;
    }
  }

  /** 手肘只能往前屈：若前臂相對上臂往背後折（過度伸直），把彎曲方向翻到身體前方。 */
  function correctElbowHyperextension() {
    if (!model) return;
    model.updateMatrixWorld(true);
    const invModel = new THREE.Matrix4().copy(model.matrixWorld).invert();
    const toModel = (bone) => new THREE.Vector3().setFromMatrixPosition(bone.matrixWorld).applyMatrix4(invModel);
    for (const side of ['l', 'r']) {
      const shoulder = boneMap.get('upperarm_' + side);
      const elbow = boneMap.get('lowerarm_' + side);
      const wrist = boneMap.get('hand_' + side);
      if (!shoulder || !elbow || !wrist) continue;
      const sh = toModel(shoulder);
      const el = toModel(elbow);
      const wr = toModel(wrist);
      const ua = el.clone().sub(sh);
      const fa = wr.clone().sub(el);
      if (ua.lengthSq() < 1e-8 || fa.lengthSq() < 1e-8) continue;
      ua.normalize();
      const bend = ua.angleTo(fa);
      if (bend < 8 * Math.PI / 180) continue;
      const dev = fa.clone().sub(ua.clone().multiplyScalar(fa.dot(ua)));
      const forward = new THREE.Vector3(0, 0, -1);
      let flex = forward.sub(ua.clone().multiplyScalar(forward.dot(ua)));
      if (flex.lengthSq() < 1e-4) {
        flex = new THREE.Vector3(0, 1, 0).sub(ua.clone().multiplyScalar(ua.y));
      }
      if (flex.lengthSq() < 1e-6 || dev.lengthSq() < 1e-8) continue;
      flex.normalize();
      const along = dev.dot(flex);
      if (along >= -0.004) continue;
      const devFixed = dev.clone().addScaledVector(flex, -2 * along);
      const desired = ua.clone().multiplyScalar(fa.dot(ua)).add(devFixed).normalize();
      const faDir = fa.clone().normalize();
      const q = new THREE.Quaternion().setFromUnitVectors(faDir, desired);
      const worldQ = new THREE.Quaternion();
      elbow.getWorldQuaternion(worldQ);
      const modelQ = new THREE.Quaternion();
      model.getWorldQuaternion(modelQ);
      // q is in model space; convert to world
      const worldRot = modelQ.clone().multiply(q).multiply(modelQ.clone().invert());
      const desiredWorld = worldRot.multiply(worldQ);
      const parentQ = new THREE.Quaternion();
      if (elbow.parent) elbow.parent.getWorldQuaternion(parentQ);
      elbow.quaternion.copy(parentQ.invert().multiply(desiredWorld));
      elbow.updateMatrixWorld(true);
    }
  }

  function refreshSkinAndMarkers(forceLines) {
    model.updateMatrixWorld(true);
    const seenSkel = new Set();
    for (const sm of skinnedMeshes) {
      if (sm.skeleton && !seenSkel.has(sm.skeleton)) {
        seenSkel.add(sm.skeleton);
        sm.skeleton.update();
      }
    }
    updateAcupointPositions();
    const prevKey = renderedLineMeridian;
    disposeLineCache();
    if (prevKey) rebuildMeridianLines(prevKey);
  }

  function resetBonesToRest() {
    for (const [name, qRest] of boneRestLocal.entries()) {
      const b = boneMap.get(name);
      if (b) b.quaternion.copy(qRest);
    }
    const pelvis = boneMap.get('pelvis');
    if (pelvis && pelvisRestPos) pelvis.position.copy(pelvisRestPos);
  }

  function setBoneWorldFromModel(bone, desiredModelQ) {
    model.getWorldQuaternion(_tqModelInv).invert();
    if (bone.parent) {
      bone.parent.getWorldQuaternion(_tqParent);
      _tqParent.premultiply(_tqModelInv);
      bone.quaternion.multiplyQuaternions(_tqParent.invert(), desiredModelQ);
    } else {
      bone.quaternion.copy(desiredModelQ);
    }
    bone.updateMatrixWorld(true);
  }

  function updateAcupointPositions() {
    if (!markers.length || !skinBindData || !skinBindData.bindings || skinPrimByMat.size === 0) return;
    const matList = skinBindData.mats || [];
    let selMarker = null;

    for (const mk of markers) {
      const codeArr = skinBindData.bindings[mk.code];
      const rec = codeArr && codeArr[mk.side];
      if (!rec) continue;
      const [matIdx, i0, i1, i2, u, v, w, signedN] = rec;
      const primMesh = skinPrimByMat.get(matList[matIdx]);
      if (!primMesh || typeof primMesh.getVertexPosition !== 'function') continue;

      primMesh.getVertexPosition(i0, _tv0).applyMatrix4(primMesh.matrixWorld);
      primMesh.getVertexPosition(i1, _tv1).applyMatrix4(primMesh.matrixWorld);
      primMesh.getVertexPosition(i2, _tv2).applyMatrix4(primMesh.matrixWorld);

      _tp.set(
        _tv0.x * u + _tv1.x * v + _tv2.x * w,
        _tv0.y * u + _tv1.y * v + _tv2.y * w,
        _tv0.z * u + _tv1.z * v + _tv2.z * w
      );

      if (!Number.isFinite(_tp.x) || !Number.isFinite(_tp.y) || !Number.isFinite(_tp.z)) continue;
      _te1.subVectors(_tv1, _tv0);
      _te2.subVectors(_tv2, _tv0);
      _tn.crossVectors(_te1, _te2);
      if (_tn.lengthSq() > 1e-12) {
        _tn.normalize();
        mk.normal.copy(_tn);
      }
      mk.surface.copy(_tp).addScaledVector(mk.normal, signedN);
      mk.pos.copy(mk.surface).addScaledVector(mk.normal, DOT_SURFACE_OFFSET);
      mk.resolved = true;
      mk.mesh.position.copy(mk.pos);
      mk.hitMesh.position.copy(mk.pos);
      if (mk.code === activeCode && !selMarker) selMarker = mk;
    }

    clothSelectedMarker = selMarker;
    if (selectRing && selMarker) {
      selectRing.position.copy(selMarker.pos);
      selectRing.visible = true;
    }
  }

  function buildMarkers() {
    if (!coordsData || !scene) return;
    if (markerGroup) scene.remove(markerGroup);
    disposeLineCache();
    if (lineGroup) scene.remove(lineGroup);
    markerGroup = new THREE.Group();
    lineGroup = new THREE.Group();
    scene.add(lineGroup);
    scene.add(markerGroup);

    markers = [];
    hitMeshes = [];
    byCode = new Map();
    merColorMap = new Map();
    merPathMap = new Map();
    merCodeSetMap = new Map();

    for (const m of coordsData.meridians || []) {
      merColorMap.set(m.id, m.color || DEFAULT_MERIDIAN_COLOR);
      merPathMap.set(m.id, m.paths || []);
      const codeSet = new Set(Array.isArray(m.codes) ? m.codes : []);
      for (const path of m.paths || []) {
        for (const c of path) codeSet.add(pathNodeCode(c));
      }
      if (m.extraordinary) merExtraSet.add(m.id);
      merCodeSetMap.set(m.id, codeSet);
    }
    merColorMap.set('EX', DEFAULT_MERIDIAN_COLOR);

    const dotGeo = new THREE.SphereGeometry(0.0046, 12, 8);
    const hitGeo = new THREE.SphereGeometry(HIT_RADIUS, 8, 6);
    const hitMat = new THREE.MeshBasicMaterial({ visible: false });

    for (const pt of coordsData.points || []) {
      byCode.set(pt.code, pt);
      const col = hexColor(merColorMap.get(pt.meridianId));
      const mat = new THREE.MeshBasicMaterial({
        color: col,
        transparent: true,
        opacity: 0.95,
        depthWrite: true,
      });

      for (let side = 0; side < pt.pts.length; side++) {
        const [x, y, z, nx, ny, nz] = pt.pts[side];
        const normal = new THREE.Vector3(nx, ny, nz).normalize();
        const surface = new THREE.Vector3(x, y, z);
        const pos = surface.clone().addScaledVector(normal, DOT_SURFACE_OFFSET);

        const dot = new THREE.Mesh(dotGeo, mat.clone());
        dot.position.copy(pos);
        dot.renderOrder = 10;
        markerGroup.add(dot);

        const hit = new THREE.Mesh(hitGeo, hitMat);
        hit.position.copy(pos);
        hit.userData = { code: pt.code, meridianId: pt.meridianId, side };
        markerGroup.add(hit);
        hitMeshes.push(hit);

        markers.push({
          code: pt.code,
          meridianId: pt.meridianId,
          side,
          surface,
          pos,
          normal,
          baseColor: col,
          mesh: dot,
          hitMesh: hit,
        });
      }
    }

    // 各經絡路線使用的貼膚導引點（不顯示、不可點），讓經絡線依標準經絡圖貼膚彎曲並隨姿勢變形。
    const guideMat = new THREE.MeshBasicMaterial({ visible: false });
    const guideSeen = new Set();
    for (const m of coordsData.meridians || []) {
      for (const path of m.paths || []) {
        for (const rawCode of path) {
          const code = pathNodeCode(rawCode);
          if (byCode.has(code) || guideSeen.has(code)) continue;
          guideSeen.add(code);
          const bindArr = skinBindData && skinBindData.bindings && skinBindData.bindings[code];
          const sides = bindArr ? bindArr.length : ((m.id === 'CV' || m.id === 'GV') ? 1 : 2);
          for (let side = 0; side < sides; side++) {
            const dot = new THREE.Mesh(dotGeo, guideMat);
            dot.visible = false;
            markerGroup.add(dot);
            markers.push({
              code,
              meridianId: m.id,
              side,
              surface: new THREE.Vector3(),
              pos: new THREE.Vector3(),
              normal: new THREE.Vector3(0, 0, -1),
              baseColor: 0xffffff,
              mesh: dot,
              hitMesh: dot,
              guide: true,
            });
          }
        }
      }
    }

    // Selected point glow ring
    const ringGeo = new THREE.RingGeometry(0.0085, 0.0135, 28);
    const ringMat = new THREE.MeshBasicMaterial({
      color: 0xffff55,
      side: THREE.DoubleSide,
      transparent: true,
      opacity: 0.96,
      depthTest: true,
    });
    selectRing = new THREE.Mesh(ringGeo, ringMat);
    selectRing.renderOrder = 20;
    selectRing.visible = false;
    markerGroup.add(selectRing);

    refreshHighlights();
  }

  function disposeLineCache() {
    for (const grp of meridianLineCache.values()) {
      grp.traverse((ch) => {
        if (ch.geometry) ch.geometry.dispose();
        if (ch.material) ch.material.dispose();
      });
    }
    meridianLineCache.clear();
    renderedLineMeridian = null;
    if (lineGroup) {
      while (lineGroup.children.length) lineGroup.children.pop();
    }
  }

  /* ── 裸身表面加速結構：把中立姿勢的身體三角形烘成世界座標，建立 BVH，
     讓經絡線貼膚 raycast 不必每次都逐一對 9 萬多個帶骨架變形的三角形做測試。 ── */
  let bodyAccel = null;
  const _bvhHit = new THREE.Vector3();

  let bodyAccelJob = null;
  let bodyAccelFailed = false;
  let bodyAccelPumping = false;
  const bodyAccelWaiters = [];

  function createBodyAccelJob() {
    return {
      phase: 'bake',
      meshIndex: 0,
      tri: 0,
      chunks: [],
      current: null,
      total: 0,
      a: new THREE.Vector3(),
      b: new THREE.Vector3(),
      c: new THREE.Vector3(),
    };
  }

  function bakeBodyMeshChunk(job, mesh) {
    mesh.updateWorldMatrix(true, false);
    if (mesh.skeleton && typeof mesh.skeleton.update === 'function') mesh.skeleton.update();
    const geo = mesh.geometry;
    const index = geo.index;
    const triCount = Math.floor((index ? index.count : geo.attributes.position.count) / 3);
    return {
      mesh, geo, index, triCount,
      arr: new Float32Array(triCount * 9),
      mw: mesh.matrixWorld,
      hasSkin: !!mesh.isSkinnedMesh && typeof mesh.getVertexPosition === 'function',
      side: mesh.material && !Array.isArray(mesh.material) ? mesh.material.side : THREE.FrontSide,
    };
  }

  /** 進行一小段加速結構建置；回傳是否已完成。 */
  function stepBodyAccelJob(deadline) {
    const job = bodyAccelJob;
    const a = job.a, b = job.b, c = job.c;
    if (job.phase === 'bake') {
      while (job.meshIndex < bodyMeshes.length) {
        if (!job.current) {
          job.current = bakeBodyMeshChunk(job, bodyMeshes[job.meshIndex]);
          job.tri = 0;
        }
        const cur = job.current;
        const { geo, index, arr, mw, hasSkin } = cur;
        let t = job.tri;
        while (t < cur.triCount) {
          const end = Math.min(cur.triCount, t + 1500);
          for (; t < end; t++) {
            const i0 = index ? index.getX(t * 3) : t * 3;
            const i1 = index ? index.getX(t * 3 + 1) : t * 3 + 1;
            const i2 = index ? index.getX(t * 3 + 2) : t * 3 + 2;
            if (hasSkin) {
              cur.mesh.getVertexPosition(i0, a);
              cur.mesh.getVertexPosition(i1, b);
              cur.mesh.getVertexPosition(i2, c);
            } else {
              a.fromBufferAttribute(geo.attributes.position, i0);
              b.fromBufferAttribute(geo.attributes.position, i1);
              c.fromBufferAttribute(geo.attributes.position, i2);
            }
            a.applyMatrix4(mw);
            b.applyMatrix4(mw);
            c.applyMatrix4(mw);
            const o = t * 9;
            arr[o] = a.x; arr[o + 1] = a.y; arr[o + 2] = a.z;
            arr[o + 3] = b.x; arr[o + 4] = b.y; arr[o + 5] = b.z;
            arr[o + 6] = c.x; arr[o + 7] = c.y; arr[o + 8] = c.z;
          }
          if (performance.now() >= deadline && t < cur.triCount) { job.tri = t; return false; }
        }
        job.chunks.push({ arr, triCount: cur.triCount, side: cur.side });
        job.total += cur.triCount;
        job.current = null;
        job.meshIndex++;
        if (performance.now() >= deadline && job.meshIndex < bodyMeshes.length) return false;
      }
      job.phase = 'prep';
      if (performance.now() >= deadline) return false;
    }
    if (job.phase === 'prep') {
      const total = job.total;
      const verts = new Float32Array(total * 9);
      const sides = new Uint8Array(total); // 0 FrontSide, 1 BackSide, 2 DoubleSide
      let off = 0;
      for (const ch of job.chunks) {
        verts.set(ch.arr, off * 9);
        sides.fill(ch.side === THREE.DoubleSide ? 2 : ch.side === THREE.BackSide ? 1 : 0, off, off + ch.triCount);
        off += ch.triCount;
      }
      job.chunks = null;
      const order = new Uint32Array(total);
      for (let i = 0; i < total; i++) order[i] = i;
      const cx = new Float32Array(total);
      const cy = new Float32Array(total);
      const cz = new Float32Array(total);
      for (let i = 0; i < total; i++) {
        const o = i * 9;
        cx[i] = (verts[o] + verts[o + 3] + verts[o + 6]) / 3;
        cy[i] = (verts[o + 1] + verts[o + 4] + verts[o + 7]) / 3;
        cz[i] = (verts[o + 2] + verts[o + 5] + verts[o + 8]) / 3;
      }
      Object.assign(job, {
        verts, sides, order, cx, cy, cz,
        nb: [], nl: [], nr: [], ns: [], nc: [],
        stack: total > 0 ? [{ start: 0, end: total, parent: -1, side: 0 }] : [],
        phase: 'tree',
      });
      if (performance.now() >= deadline) return false;
    }
    if (job.phase === 'tree') {
      const { verts, sides, order, cx, cy, cz, nb, nl, nr, ns, nc, stack } = job;
      const LEAF = 6;
      let sinceCheck = 0;
      while (stack.length) {
        const task = stack.pop();
        const { start, end } = task;
        const id = nl.length;
        let minx = Infinity, miny = Infinity, minz = Infinity, maxx = -Infinity, maxy = -Infinity, maxz = -Infinity;
        for (let i = start; i < end; i++) {
          const o = order[i] * 9;
          for (let k = 0; k < 9; k += 3) {
            const x = verts[o + k], y = verts[o + k + 1], z = verts[o + k + 2];
            if (x < minx) minx = x; if (x > maxx) maxx = x;
            if (y < miny) miny = y; if (y > maxy) maxy = y;
            if (z < minz) minz = z; if (z > maxz) maxz = z;
          }
        }
        nb.push(minx, miny, minz, maxx, maxy, maxz);
        nl.push(-1); nr.push(-1); ns.push(start); nc.push(end - start);
        if (task.parent >= 0) {
          if (task.side === 0) nl[task.parent] = id; else nr[task.parent] = id;
        }
        if (end - start > LEAF) {
          let cminx = Infinity, cminy = Infinity, cminz = Infinity, cmaxx = -Infinity, cmaxy = -Infinity, cmaxz = -Infinity;
          for (let i = start; i < end; i++) {
            const t = order[i];
            if (cx[t] < cminx) cminx = cx[t]; if (cx[t] > cmaxx) cmaxx = cx[t];
            if (cy[t] < cminy) cminy = cy[t]; if (cy[t] > cmaxy) cmaxy = cy[t];
            if (cz[t] < cminz) cminz = cz[t]; if (cz[t] > cmaxz) cmaxz = cz[t];
          }
          const ex = cmaxx - cminx, ey = cmaxy - cminy, ez = cmaxz - cminz;
          const axis = ex >= ey && ex >= ez ? cx : ey >= ez ? cy : cz;
          const mid = (start + end) >> 1;
          medianPartition(order, start, end, mid, axis);
          nc[id] = 0;
          // 先處理左子樹（堆疊後進先出）
          stack.push({ start: mid, end, parent: id, side: 1 });
          stack.push({ start, end: mid, parent: id, side: 0 });
        }
        if (++sinceCheck >= 1) {
          sinceCheck = 0;
          if (performance.now() >= deadline && stack.length) return false;
        }
      }
      bodyAccel = {
        verts, sides, order, triCount: job.total,
        nb: Float32Array.from(nb), nl: Int32Array.from(nl), nr: Int32Array.from(nr),
        ns: Int32Array.from(ns), nc: Int32Array.from(nc),
      };
      bodyAccelJob = null;
      return true;
    }
    return !!bodyAccel;
  }

  /** 以重心座標把 order[start, end) 依第 k 個位置分割（quickselect，平均 O(n)），取代整段排序。 */
  function medianPartition(order, start, end, k, axis) {
    let lo = start, hi = end - 1;
    while (lo < hi) {
      const midIdx = (lo + hi) >> 1;
      // 三點取中當基準
      let a = axis[order[lo]], b = axis[order[midIdx]], c = axis[order[hi]];
      let pivotIdx = midIdx;
      if ((a < b) !== (a < c)) pivotIdx = lo;
      else if ((c < a) !== (c < b)) pivotIdx = hi;
      const pivot = axis[order[pivotIdx]];
      let i = lo, j = hi;
      while (i <= j) {
        while (axis[order[i]] < pivot) i++;
        while (axis[order[j]] > pivot) j--;
        if (i <= j) {
          const t = order[i]; order[i] = order[j]; order[j] = t;
          i++; j--;
        }
      }
      if (k <= j) hi = j;
      else if (k >= i) lo = i;
      else return;
    }
  }

  function bodyAccelJobNeutralSafe() {
    // 建置尚未開始烘三角形時可以保留，否則姿勢變動後要重來
    return !bodyAccelJob || (bodyAccelJob.phase === 'bake' && bodyAccelJob.meshIndex === 0 && bodyAccelJob.tri === 0 && !bodyAccelJob.current);
  }

  function notifyBodyAccelWaiters() {
    const list = bodyAccelWaiters.splice(0, bodyAccelWaiters.length);
    for (const fn of list) {
      try { fn(); } catch (e) { /* 忽略單一等待者錯誤 */ }
    }
  }

  /** 在時間預算內推進加速結構建置；完成（或失敗、不需要）時回傳 true。 */
  function stepBodyAccel(budgetMs) {
    if (bodyAccel || bodyAccelFailed || !bodyMeshes.length) return true;
    // 只有中立姿勢的皮膚才和烘好的三角形一致；非中立姿勢不需要 raycast
    if (!isPoseNeutral()) {
      if (!bodyAccelJobNeutralSafe()) bodyAccelJob = null;
      return false;
    }
    if (!bodyAccelJob) bodyAccelJob = createBodyAccelJob();
    let done = false;
    try {
      done = stepBodyAccelJob(performance.now() + Math.max(1, budgetMs || 8));
    } catch (e) {
      bodyAccelFailed = true;
      bodyAccelJob = null;
      done = true;
    }
    if (done) notifyBodyAccelWaiters();
    return done;
  }

  /** 同步完成加速結構（保留給無法分段的呼叫端）。 */
  function buildBodyAccel() {
    if (bodyAccel || !bodyMeshes.length) return bodyAccel;
    if (bodyAccelFailed) return null;
    let guard = 0;
    while (!stepBodyAccel(1e9) && guard++ < 10000) {
      if (!isPoseNeutral()) break;
    }
    return bodyAccel;
  }

  /** 模型載入完成後，分段在背景先建好加速結構，每段之間讓出主執行緒，第一次選經絡時就不用等。 */
  function scheduleBodyAccel() {
    if (bodyAccelPumping || bodyAccel || bodyAccelFailed || !bodyMeshes.length) return;
    bodyAccelPumping = true;
    const pump = () => {
      if (disposed || bodyAccel || bodyAccelFailed) { bodyAccelPumping = false; return; }
      const done = stepBodyAccel(8);
      if (done) { bodyAccelPumping = false; return; }
      setTimeout(pump, isPoseNeutral() ? 0 : 800);
    };
    setTimeout(pump, 0);
  }

  function isBodyAccelReady() {
    return !!bodyAccel || bodyAccelFailed || !bodyMeshes.length;
  }

  const _bvhStack = new Int32Array(128);

  /** 以 BVH 找出射線最近的命中點；回傳距離，沒命中回傳 -1，命中點寫入 outPoint。 */
  function raycastBodyAccel(origin, dir, near, far, outPoint) {
    const acc = bodyAccel;
    if (!acc || !acc.nl.length) return -1;
    const ox = origin.x, oy = origin.y, oz = origin.z;
    const dx = dir.x, dy = dir.y, dz = dir.z;
    const ix = 1 / dx, iy = 1 / dy, iz = 1 / dz;
    const { verts, sides, order, nb, nl, nr, ns, nc } = acc;
    let best = far;
    let hit = false;
    let sp = 0;
    _bvhStack[sp++] = 0;
    while (sp > 0) {
      const id = _bvhStack[--sp];
      const bo = id * 6;
      let t1 = (nb[bo] - ox) * ix, t2 = (nb[bo + 3] - ox) * ix;
      let tn = Math.min(t1, t2), tf = Math.max(t1, t2);
      t1 = (nb[bo + 1] - oy) * iy; t2 = (nb[bo + 4] - oy) * iy;
      tn = Math.max(tn, Math.min(t1, t2)); tf = Math.min(tf, Math.max(t1, t2));
      t1 = (nb[bo + 2] - oz) * iz; t2 = (nb[bo + 5] - oz) * iz;
      tn = Math.max(tn, Math.min(t1, t2)); tf = Math.min(tf, Math.max(t1, t2));
      if (!(tf >= Math.max(tn, near) && tn <= best)) continue;
      if (nl[id] < 0) {
        const start = ns[id], end = start + nc[id];
        for (let i = start; i < end; i++) {
          const tri = order[i];
          const o = tri * 9;
          const sd = sides[tri];
          // 與 THREE.Ray.intersectTriangle 相同的 Möller–Trumbore 判定
          let ax = verts[o], ay = verts[o + 1], az = verts[o + 2];
          let bx, by, bz, cx2, cy2, cz2;
          if (sd === 1) { bx = verts[o + 6]; by = verts[o + 7]; bz = verts[o + 8]; cx2 = verts[o + 3]; cy2 = verts[o + 4]; cz2 = verts[o + 5]; }
          else { bx = verts[o + 3]; by = verts[o + 4]; bz = verts[o + 5]; cx2 = verts[o + 6]; cy2 = verts[o + 7]; cz2 = verts[o + 8]; }
          const e1x = bx - ax, e1y = by - ay, e1z = bz - az;
          const e2x = cx2 - ax, e2y = cy2 - ay, e2z = cz2 - az;
          const nx = e1y * e2z - e1z * e2y, ny = e1z * e2x - e1x * e2z, nz = e1x * e2y - e1y * e2x;
          let ddn = dx * nx + dy * ny + dz * nz;
          let sign;
          if (ddn > 0) { if (sd !== 2) continue; sign = 1; }
          else if (ddn < 0) { sign = -1; ddn = -ddn; }
          else continue;
          const dfx = ox - ax, dfy = oy - ay, dfz = oz - az;
          const u = sign * (dx * (dfy * e2z - dfz * e2y) + dy * (dfz * e2x - dfx * e2z) + dz * (dfx * e2y - dfy * e2x));
          if (u < 0) continue;
          const v = sign * (dx * (e1y * dfz - e1z * dfy) + dy * (e1z * dfx - e1x * dfz) + dz * (e1x * dfy - e1y * dfx));
          if (v < 0 || u + v > ddn) continue;
          const t = -sign * (dfx * nx + dfy * ny + dfz * nz) / ddn;
          if (t < near || t > best) continue;
          best = t;
          hit = true;
        }
      } else {
        if (sp + 2 <= _bvhStack.length) {
          _bvhStack[sp++] = nl[id];
          _bvhStack[sp++] = nr[id];
        }
      }
    }
    if (!hit) return -1;
    outPoint.set(ox + dx * best, oy + dy * best, oz + dz * best);
    return best;
  }

  // 把相鄰兩點之間的線段稍微向外推離皮膚表面，避免直線切進軀幹或四肢內部
  function sampleSurfaceArc(a, na, b, nb, steps = 6) {
    const out = [];
    const dist = a.distanceTo(b);
    const bulge = clamp(dist * 0.06, 0.002, 0.018);
    for (let i = 0; i <= steps; i++) {
      const t = i / steps;
      const p = new THREE.Vector3().lerpVectors(a, b, t);
      const n = new THREE.Vector3().lerpVectors(na, nb, t).normalize();
      let pushed = p.clone().addScaledVector(n, LINE_SURFACE_OFFSET + bulge * Math.sin(Math.PI * t));
      // 中立姿勢下對較長線段嘗試用裸身 raycast 吸附真實皮膚外緣；動作姿勢直接沿即時皮膚點與法線推開
      if (isPoseNeutral() && i > 0 && i < steps && dist > 0.045 && bodyMeshes.length && bodyRaycaster) {
        const origin = p.clone().addScaledVector(n, 0.14);
        bodyRaycaster.set(origin, n.clone().negate());
        bodyRaycaster.far = 0.24;
        if (!buildBodyAccel()) {
          // 加速結構建立失敗時退回原本的逐三角形 raycast
          const hits = bodyRaycaster.intersectObjects(bodyMeshes, false);
          if (hits.length && hits[0].point.distanceTo(p) < 0.065) {
            pushed = hits[0].point.clone().addScaledVector(n, LINE_SURFACE_OFFSET);
          }
        } else if (raycastBodyAccel(origin, n.clone().negate(), bodyRaycaster.near, bodyRaycaster.far, _bvhHit) >= 0
            && _bvhHit.distanceTo(p) < 0.065) {
          pushed = _bvhHit.clone().addScaledVector(n, LINE_SURFACE_OFFSET);
        }
      }
      out.push(pushed);
    }
    return out;
  }

  /**
   * 路線節點可寫成「LI20@opp」：表示取該節點「另一側」的位置（左右互換）。
   * 用於大腸經「交人中，左之右，右之左」：經過人中（GV26）後接到對側迎香。
   */
  function pathNodeCode(raw) {
    const s = String(raw == null ? '' : raw);
    return s.endsWith(OPP_SUFFIX) ? s.slice(0, -OPP_SUFFIX.length) : s;
  }

  function pathNodeMarker(liveByCode, raw, side) {
    const s = String(raw == null ? '' : raw);
    const opp = s.endsWith(OPP_SUFFIX);
    const arr = liveByCode.get(opp ? s.slice(0, -OPP_SUFFIX.length) : s);
    if (!arr || !arr.length) return null;
    let idx = side;
    if (opp && arr.length > 1) idx = side === 0 ? 1 : 0;
    return arr[Math.min(idx, arr.length - 1)] || null;
  }

  function collectLiveByCode() {
    const liveByCode = new Map();
    for (const mk of markers) {
      let arr = liveByCode.get(mk.code);
      if (!arr) { arr = []; liveByCode.set(mk.code, arr); }
      arr[mk.side] = mk;
    }
    return liveByCode;
  }

  // 導引點尚未貼到皮膚時仍是初始的 (0,0,0)，不可用來畫線。
  function isUsablePathMarker(mk) {
    if (!mk || (mk.guide && !mk.resolved)) return false;
    const p = mk.surface, n = mk.normal;
    if (!p || !n) return false;
    return [p.x, p.y, p.z, n.x, n.y, n.z].every(Number.isFinite)
      && (p.x * p.x + p.y * p.y + p.z * p.z) > 1e-8;
  }

  /** 建立某條經絡（左右兩側、含分支）的貼膚管線幾何，回傳 TubeGeometry 陣列。 */
  function buildMeridianTubeGeometries(key, liveByCode, radius) {
    const out = [];
    const paths = merPathMap.get(key);
    if (!paths || !paths.length) return out;
    for (const path of paths) {
      const maxSides = path.reduce((mx, c) => {
        const arr = liveByCode.get(pathNodeCode(c));
        return arr ? Math.max(mx, arr.length) : mx;
      }, 1);
      for (let side = 0; side < maxSides; side++) {
        let curvePts = [];
        const flush = () => {
          if (curvePts.length >= 2) {
            const curve = new THREE.CatmullRomCurve3(curvePts, false, 'centripetal', 0.35);
            out.push(new THREE.TubeGeometry(curve, Math.max(20, curvePts.length * 2), radius, 6, false));
          }
          curvePts = [];
        };
        let ma = null;
        for (let k = 0; k < path.length; k++) {
          const mb = pathNodeMarker(liveByCode, path[k], side);
          if (!isUsablePathMarker(mb)) {
            // 缺少節點時斷開，不跨過缺點連出直線
            flush();
            ma = null;
            continue;
          }
          if (ma) {
            const a = ma.surface.clone();
            const na = ma.normal.clone().normalize();
            const b = mb.surface.clone();
            const nb = mb.normal.clone().normalize();
            // 不跨左右半身硬連
            if (!(a.distanceTo(b) > 0.35 && a.x * b.x < -0.002)) {
              const seg = sampleSurfaceArc(a, na, b, nb, Math.max(4, Math.min(10, Math.round(a.distanceTo(b) / 0.025))));
              for (let j = curvePts.length ? 1 : 0; j < seg.length; j++) curvePts.push(seg[j]);
            }
          }
          ma = mb;
        }
        flush();
      }
    }
    return out;
  }

  function buildSingleMeridianLines(key) {
    const col = hexColor(merColorMap.get(key));
    const grp = new THREE.Group();
    const liveByCode = collectLiveByCode();
    for (const tubeGeo of buildMeridianTubeGeometries(key, liveByCode, 0.0022)) {
      const tubeMat = new THREE.MeshBasicMaterial({
        color: col,
        transparent: true,
        opacity: 0.92,
        depthWrite: false,
      });
      const tube = new THREE.Mesh(tubeGeo, tubeMat);
      tube.renderOrder = 9;
      grp.add(tube);
    }
    return grp;
  }

  /**
   * 「全部經絡」總覽：畫出十二正經＋任督的路線（各自顏色），
   * 六條奇經（衝、帶、陰維、陽維、陰蹺、陽蹺）以較細、較淡的線一併畫出，避免蓋過正經。
   * 同類型的管線合併成一個 mesh（頂點色），手機上也只有兩個 draw call。
   */
  function buildOverviewLines() {
    const grp = new THREE.Group();
    grp.name = 'meridian-overview-lines';
    const liveByCode = collectLiveByCode();
    const buckets = { regular: [], extra: [] };
    for (const key of merPathMap.keys()) {
      const extra = merExtraSet.has(key);
      const col = new THREE.Color(hexColor(merColorMap.get(key)));
      const geos = buildMeridianTubeGeometries(key, liveByCode, extra ? OVERVIEW_EXTRA_RADIUS : OVERVIEW_RADIUS);
      const cleaned = [];
      for (const g of geos) {
        if (g.index) {
          const ni = g.toNonIndexed();
          g.dispose();
          cleaned.push(ni);
        } else cleaned.push(g);
      }
      for (const g of cleaned) {
        const n = g.attributes.position.count;
        const colors = new Float32Array(n * 3);
        for (let i = 0; i < n; i++) {
          colors[i * 3] = col.r; colors[i * 3 + 1] = col.g; colors[i * 3 + 2] = col.b;
        }
        g.setAttribute('color', new THREE.BufferAttribute(colors, 3));
        g.deleteAttribute('uv');
        g.deleteAttribute('normal');
        buckets[extra ? 'extra' : 'regular'].push(g);
      }
    }
    for (const kind of ['extra', 'regular']) {
      const list = buckets[kind];
      if (!list.length) continue;
      const merged = mergeGeometries(list, false);
      for (const g of list) g.dispose();
      if (!merged) continue;
      const mat = new THREE.MeshBasicMaterial({
        vertexColors: true,
        transparent: true,
        opacity: kind === 'extra' ? 0.42 : 0.9,
        depthWrite: false,
      });
      const mesh = new THREE.Mesh(merged, mat);
      mesh.renderOrder = kind === 'extra' ? 8 : 9;
      mesh.name = 'overview-' + kind;
      mesh.userData = {
        meridianIds: [...merPathMap.keys()].filter((k) => merExtraSet.has(k) === (kind === 'extra') && (merPathMap.get(k) || []).length),
      };
      grp.add(mesh);
    }
    return grp;
  }

  function lineCacheKey(meridianId) {
    if (!meridianId || meridianId === 'EX') return '';
    if (meridianId === 'all') return 'all';
    return meridianId;
  }

  function rebuildMeridianLines(meridianId) {
    if (!lineGroup) return;
    const key = lineCacheKey(meridianId);
    if (key === renderedLineMeridian) return;
    if (renderedLineMeridian && meridianLineCache.has(renderedLineMeridian)) {
      meridianLineCache.get(renderedLineMeridian).visible = false;
    }
    renderedLineMeridian = key;
    if (!key) return;
    const cached = meridianLineCache.get(key);
    if (cached) {
      cached.visible = true;
      return;
    }
    let grp;
    if (key === 'all') {
      // 初次開啟就是「全部經絡」：等背景分段建好裸身加速結構再畫線，避免同步建置卡住首畫面。
      if (isPoseNeutral() && !isBodyAccelReady()) {
        if (!overviewWaitingAccel) {
          overviewWaitingAccel = true;
          bodyAccelWaiters.push(() => {
            overviewWaitingAccel = false;
            if (disposed || renderedLineMeridian !== 'all' || meridianLineCache.has('all') || !lineGroup) return;
            const g = buildOverviewLines();
            lineGroup.add(g);
            meridianLineCache.set('all', g);
            renderOnce();
          });
        }
        return;
      }
      grp = buildOverviewLines();
    } else {
      if (!(merPathMap.get(key) || []).length) return;
      grp = buildSingleMeridianLines(key);
    }
    lineGroup.add(grp);
    meridianLineCache.set(key, grp);
  }

  function refreshHighlights(opts = {}) {
    let selMarker = null;
    const hasRegion = !!(activeRegionCodes && activeRegionCodes.size > 0);
    const filterActive = hasRegion || (activeMeridian && activeMeridian !== 'all');
    const activeMerCodes = (!hasRegion && activeMeridian && activeMeridian !== 'all')
      ? (merCodeSetMap.get(activeMeridian) || null)
      : null;
    for (const mk of markers) {
      const isSelected = mk.code === activeCode;
      const inFilter = hasRegion
        ? activeRegionCodes.has(mk.code)
        : (!filterActive || mk.meridianId === activeMeridian || (activeMerCodes && activeMerCodes.has(mk.code)));
      if (mk.guide) {
        mk.mesh.visible = false;
        continue;
      }
      if (isSelected) {
        mk.mesh.scale.setScalar(1.65);
        mk.mesh.material.color.setHex(0xffff55);
        mk.mesh.material.opacity = 1.0;
        mk.mesh.material.depthTest = true;
        mk.mesh.renderOrder = 19;
        if (!selMarker) selMarker = mk;
      } else if (inFilter) {
        mk.mesh.scale.setScalar(filterActive ? 1.22 : 1.0);
        mk.mesh.material.color.copy(mk.baseColor);
        mk.mesh.material.opacity = 0.96;
        mk.mesh.material.depthTest = true;
        mk.mesh.renderOrder = 10;
      } else {
        mk.mesh.scale.setScalar(0.68);
        mk.mesh.material.color.copy(mk.baseColor);
        mk.mesh.material.opacity = 0.18;
        mk.mesh.material.depthTest = true;
        mk.mesh.renderOrder = 8;
      }
    }
    clothSelectedMarker = selMarker;
    if (selectRing) {
      if (selMarker) {
        selectRing.position.copy(selMarker.pos);
        selectRing.visible = true;
      } else {
        selectRing.visible = false;
      }
    }
    rebuildMeridianLines(hasRegion ? '' : activeMeridian);
    if (!opts.skipRender) renderOnce();
  }

  function setHairVisible(v) {
    hairVisible = !!v;
    for (const hm of hairMeshes) hm.visible = !anatomyActive && hairVisible;
    renderOnce();
  }

  function setMeridian(id) {
    activeRegionCodes = null;
    activeMeridian = id || 'all';
    refreshHighlights();
  }

  function setRegion(regionId, codes, optsFocus = {}) {
    activeMeridian = 'all';
    activeRegionCodes = new Set(Array.isArray(codes) ? codes : []);
    const preset = REGION_PRESETS[regionId] || PRESETS.full;
    const willAnimate = optsFocus.moveCamera !== false;
    refreshHighlights({ skipRender: willAnimate });
    if (willAnimate) {
      startAnim(preset, optsFocus.instant ? 1 : 460);
    }
  }

  function focusCode(code, optsFocus = {}) {
    activeCode = code || null;
    const pt = activeCode ? byCode.get(activeCode) : null;
    if (pt && pt.pts.length) {
      // If user clicked a meridian filter isn't matching, highlight that meridian smoothly
      if (optsFocus.syncMeridian && pt.meridianId) {
        activeRegionCodes = null;
        activeMeridian = pt.meridianId;
      }
      refreshHighlights({ skipRender: optsFocus.moveCamera !== false });
      if (optsFocus.moveCamera !== false) {
        const sIdx = clamp(optsFocus.side || 0, 0, pt.pts.length - 1);
        const liveMk = markers.find((m) => m.code === activeCode && m.side === sIdx) || markers.find((m) => m.code === activeCode);
        const pos = liveMk ? liveMk.surface.clone() : new THREE.Vector3(pt.pts[sIdx][0], pt.pts[sIdx][1], pt.pts[sIdx][2]);
        const nVec = liveMk ? liveMk.normal : new THREE.Vector3(pt.pts[sIdx][3], pt.pts[sIdx][4], pt.pts[sIdx][5]).normalize();
        const nx = nVec.x, ny = nVec.y, nz = nVec.z;
        let nYaw = Math.atan2(-nx, -nz);
        if (ny > 0.85) nYaw = 0.25;
        const nPitch = clamp(Math.asin(clamp(ny, -0.75, 0.75)) * 0.45 + 0.08, -0.35, 0.68);
        const dist = optsFocus.dist || (pos.y > 1.44 ? 0.62 : 0.88);
        startAnim({ yaw: nYaw, pitch: nPitch, dist, target: pos }, optsFocus.instant ? 1 : 480);
      }
    } else {
      refreshHighlights();
    }
  }

  function setPreset(name, instant = false) {
    const p = PRESETS[name] || PRESETS.full;
    startAnim(p, instant ? 1 : 420);
  }

  function pickAt(clientX, clientY) {
    if (!raycaster || !camera || !renderer || !hitMeshes.length) return null;
    const rect = renderer.domElement.getBoundingClientRect();
    const ndc = new THREE.Vector2(
      ((clientX - rect.left) / rect.width) * 2 - 1,
      -((clientY - rect.top) / rect.height) * 2 + 1
    );
    raycaster.setFromCamera(ndc, camera);
    const hits = raycaster.intersectObjects(hitMeshes, false);
    if (!hits.length) return null;
    // Prefer points in current meridian filter when overlapping
    const hasRegion = !!(activeRegionCodes && activeRegionCodes.size > 0);
    const activeMerCodes = (!hasRegion && activeMeridian && activeMeridian !== 'all')
      ? (merCodeSetMap.get(activeMeridian) || null)
      : null;
    const inFilter = hits.find((h) => hasRegion
      ? activeRegionCodes.has(h.object.userData.code)
      : (activeMeridian === 'all' || h.object.userData.meridianId === activeMeridian || (activeMerCodes && activeMerCodes.has(h.object.userData.code))));
    const best = inFilter || hits[0];
    return best.object.userData;
  }

  function viewportHeight() {
    const el = renderer && renderer.domElement;
    return (el && (el.clientHeight || el.getBoundingClientRect().height)) || (container && container.clientHeight) || 1;
  }

  /** 平移觀察目標並限制範圍；相機位置由 target 推算，限制後仍維持相同相對位置，不會突然縮放或傾斜。 */
  function panTargetBy(delta) {
    orbit.target.x += delta.x;
    orbit.target.y += delta.y;
    orbit.target.z += delta.z;
    clampPanTarget(orbit.target);
  }

  function syncDebugState(canvas) {
    canvas.dataset.merTarget = [orbit.target.x, orbit.target.y, orbit.target.z].map((v) => v.toFixed(4)).join(',');
    canvas.dataset.merDist = orbit.dist.toFixed(4);
  }

  function bindCanvasEvents(canvas) {
    canvas.style.touchAction = 'none';
    canvas.dataset.merEnablePan = String(TOUCH_GESTURE.enablePan);
    canvas.dataset.merScreenSpacePanning = String(TOUCH_GESTURE.screenSpacePanning);
    canvas.dataset.merTwoFinger = TOUCH_GESTURE.touches.TWO;

    canvas.addEventListener('pointerdown', (ev) => {
      anim = null;
      pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
      canvas.setPointerCapture(ev.pointerId);
      if (pointers.size === 1) {
        multiTouchGesture = false;
        dragStart = {
          x: ev.clientX,
          y: ev.clientY,
          yaw: orbit.yaw,
          pitch: orbit.pitch,
          moved: false,
          button: ev.button,
          shift: ev.shiftKey,
          target: orbit.target.clone(),
        };
      } else if (pointers.size === 2) {
        const pts = Array.from(pointers.values());
        pinchStartDist = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
        pinchStartCamDist = orbit.dist;
        twoFingerMid = { x: (pts[0].x + pts[1].x) / 2, y: (pts[0].y + pts[1].y) / 2 };
        multiTouchGesture = true;
        dragStart = null;
      } else if (pointers.size > 2) {
        multiTouchGesture = true;
        dragStart = null;
      }
    });

    canvas.addEventListener('pointermove', (ev) => {
      if (!pointers.has(ev.pointerId)) return;
      pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
      if (pointers.size >= 2) {
        if (pointers.size > 2) return;
        const pts = Array.from(pointers.values());
        const d = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
        if (pinchStartDist > 8 && d > 0) {
          orbit.dist = clamp(pinchStartCamDist * (pinchStartDist / d), 0.36, 5.2);
        }
        const mid = { x: (pts[0].x + pts[1].x) / 2, y: (pts[0].y + pts[1].y) / 2 };
        if (twoFingerMid && TOUCH_GESTURE.enablePan && TOUCH_GESTURE.touches.TWO === 'DOLLY_PAN') {
          // 以平移前的距離換算，縮放與平移同時進行時手感一致
          panTargetBy(screenPanDelta(mid.x - twoFingerMid.x, mid.y - twoFingerMid.y,
            orbit.yaw, orbit.pitch, orbit.dist, viewportHeight(), camera ? camera.fov : 28));
        }
        twoFingerMid = mid;
        applyCamera();
        renderOnce();
        syncDebugState(canvas);
        return;
      }
      if (!dragStart) return;
      const dx = ev.clientX - dragStart.x;
      const dy = ev.clientY - dragStart.y;
      if (!dragStart.moved && Math.hypot(dx, dy) > 5) dragStart.moved = true;
      if (!dragStart.moved) return;

      if (dragStart.shift || dragStart.button === 2) {
        // Vertical/horizontal pan
        orbit.target.copy(dragStart.target);
        panTargetBy(screenPanDelta(dx, dy, orbit.yaw, orbit.pitch, orbit.dist, viewportHeight(), camera ? camera.fov : 28));
      } else {
        orbit.yaw = dragStart.yaw - dx * 0.0075;
        orbit.pitch = clamp(dragStart.pitch + dy * 0.0065, -1.18, 1.32);
      }
      applyCamera();
      renderOnce();
    });

    const endPointer = (ev) => {
      if (!pointers.has(ev.pointerId)) return;
      pointers.delete(ev.pointerId);
      if (dragStart && !dragStart.moved && !multiTouchGesture && pointers.size === 0) {
        const now = performance.now();
        const picked = pickAt(ev.clientX, ev.clientY);
        if (picked) {
          if (typeof onSelectPoint === 'function') onSelectPoint(picked.code, picked.side);
          focusCode(picked.code, { side: picked.side, moveCamera: false });
        } else if (now - lastTapMs < 320) {
          setPreset('full');
        }
        lastTapMs = now;
      }
      if (pointers.size < 2) {
        pinchStartDist = 0;
        twoFingerMid = null;
      }
      if (pointers.size === 1 && multiTouchGesture) dragStart = null;
      if (pointers.size === 0) {
        dragStart = null;
        multiTouchGesture = false;
      }
      syncDebugState(canvas);
    };
    canvas.addEventListener('pointerup', endPointer);
    canvas.addEventListener('pointercancel', endPointer);
    canvas.addEventListener('contextmenu', (ev) => ev.preventDefault());

    canvas.addEventListener('wheel', (ev) => {
      ev.preventDefault();
      anim = null;
      const factor = ev.deltaY > 0 ? 1.12 : 0.89;
      orbit.dist = clamp(orbit.dist * factor, 0.36, 5.2);
      applyCamera();
      renderOnce();
    }, { passive: false });
  }

  async function init() {
    if (ready) return;
    if (loadingPromise) return loadingPromise;
    loadingPromise = (async () => {
      if (!detectWebGL()) {
        throw new Error('此裝置或瀏覽器目前不支援 WebGL 3D 顯示，請改用清單查詢穴位。');
      }

      const canvas = document.createElement('canvas');
      canvas.className = 'mer-3d-canvas';
      canvas.setAttribute('aria-label', '互動式 3D 經絡穴位人體模型');
      container.innerHTML = '';
      container.appendChild(canvas);

      renderer = new THREE.WebGLRenderer({ canvas, antialias: true, stencil: true, powerPreference: 'high-performance' });
      renderer.toneMapping = THREE.ACESFilmicToneMapping;
      renderer.toneMappingExposure = 0.84;
      renderer.outputColorSpace = THREE.SRGBColorSpace;
      renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));

      scene = new THREE.Scene();
      scene.background = new THREE.Color(0x28292c);

      // v15 暖色棚拍燈光（方案 A，對齊核准的盤髮渲染）
      scene.environment = createStudioSoftboxEnv(renderer);
      scene.add(new THREE.HemisphereLight(0xfff1e4, 0x3b3532, 0.36));
      const lightTarget = new THREE.Object3D();
      lightTarget.position.set(0, 1.18, 0);
      scene.add(lightTarget);
      for (const [col, inten, pos] of [
        [0xffeedd, 1.42, [1.75, 2.25, -2.55]],
        [0xd9e6ff, 0.38, [-2.5, 1.4, -1.8]],
        [0xffeede, 1.18, [1.55, 2.35, 2.45]],
        [0xe4ecff, 0.64, [-2.1, 2.1, 2.15]],
        [0xffdfd0, 0.22, [0.0, 0.25, -2.6]],
      ]) {
        const l = new THREE.DirectionalLight(col, inten);
        l.position.set(...pos);
        l.target = lightTarget;
        scene.add(l);
      }

      // 柔和地面圓環方便空間感
      const floorGeo = new THREE.RingGeometry(0.18, 0.58, 48);
      const floorMat = new THREE.MeshBasicMaterial({
        color: 0x3b4b63,
        transparent: true,
        opacity: 0.22,
        side: THREE.DoubleSide,
        depthWrite: false,
      });
      const floor = new THREE.Mesh(floorGeo, floorMat);
      floor.rotation.x = -Math.PI / 2;
      floor.position.y = 0.001;
      scene.add(floor);

      camera = new THREE.PerspectiveCamera(28, 1, 0.04, 80);
      raycaster = new THREE.Raycaster();
      bodyRaycaster = new THREE.Raycaster();

      bindCanvasEvents(canvas);
      if (resizeObserver) resizeObserver.observe(container);
      else window.addEventListener('resize', resize);

      const report = (msg, info) => { if (typeof onProgress === 'function') onProgress(msg, info); };
      if (typeof onProgress === 'function') onProgress('載入 3D 穴位座標…', { stage: 'coords', percent: 3 });
      const [coordsResp, bindResp] = await Promise.all([
        fetch(COORDS_URL),
        fetch(SKIN_BIND_URL).catch(() => null),
      ]);
      if (!coordsResp.ok) throw new Error('穴位 3D 座標載入失敗（HTTP ' + coordsResp.status + '）');
      coordsData = await coordsResp.json();
      if (bindResp && bindResp.ok) {
        try { skinBindData = await bindResp.json(); } catch (e) { skinBindData = null; }
      }
      skinBindData = await refreshIncompleteSkinBindings(coordsData, skinBindData);

      if (typeof onProgress === 'function') onProgress('下載模型…', { stage: 'download', percent: 5, loaded: 0, total: MODEL_FILE_BYTES });
      // 只預先下載目前選擇的服裝，與人體模型平行下載。
      for (const entry of OCCUPATION_GLB_CONFIG[activeOutfit] || []) loadGlbPieces(entry.url);
      const loader = new GLTFLoader();
      let parsing = false;
      const originalParse = loader.parse.bind(loader);
      loader.parse = (data, resourcePath, onLoad, onError) => {
        parsing = true;
        report('解析模型與貼圖…', { stage: 'parse', percent: 87, loaded: MODEL_FILE_BYTES, total: MODEL_FILE_BYTES });
        yieldToPaint().then(() => {
          try {
            originalParse(data, resourcePath, onLoad, onError);
          } catch (e) {
            if (typeof onError === 'function') onError(e);
            else throw e;
          }
        });
      };
      const gltf = await new Promise((resolve, reject) => {
        loader.load(
          MODEL_URL,
          resolve,
          (xhr) => {
            if (parsing || !xhr) return;
            report('下載模型…', modelDownloadProgress(xhr));
          },
          reject
        );
      });

      if (disposed) return;
      const buildSteps = 4;
      const buildStep = async (name, completed) => {
        const percent = [92, 93, 94, 95][completed];
        report('建立 3D 模型（' + (completed + 1) + '/' + buildSteps + '）：' + name + '…', {
          stage: completed === 0 ? 'build' : 'build-step', percent, loaded: MODEL_FILE_BYTES, total: MODEL_FILE_BYTES,
          step: completed + 1, steps: buildSteps,
        });
        await yieldToPaint();
        return !disposed;
      };
      deferInitialRender = true;
      if (!await buildStep('設定人體材質與骨架', 0)) return;
      model = gltf.scene;
      scene.add(model);
      scene.add(anatomyGroup);
      applyV16Materials(model);
      captureRestSkeleton(model);

      if (!await buildStep('設定內衣褲與髮型', 1)) return;
      applyCoverupOpacity(coverupOpacity);
      applyCoverupColor(coverupColor);
      applyUnderwearStyle();
      applyUnderwearVisibility();
      setHairVisible(hairVisible);

      if (!await buildStep('綁定穴位與經絡', 2)) return;
      buildMarkers();
      updateAcupointPositions();
      if (!isPoseNeutral()) applySkeletonPose(poseState);

      if (!await buildStep('準備目前選擇的服裝', 3)) return;
      applyCoverupColor(coverupColor);
      while (!disposed && !builtOccupations.has(activeOutfit)) {
        const body = bodyMeshes[0];
        if (!body || !body.isSkinnedMesh || !body.skeleton) break;
        await ensureOccupationMeshes();
      }
      if (disposed) return;

      report('繪製 3D 畫面…', { stage: 'render', percent: 97, loaded: MODEL_FILE_BYTES, total: MODEL_FILE_BYTES });
      await yieldToPaint();
      if (disposed) return;
      deferInitialRender = false;
      applyCamera();
      resize();

      ready = true;
      report('載入完成', { stage: 'done', percent: 100, loaded: MODEL_FILE_BYTES, total: MODEL_FILE_BYTES });
      scheduleBodyAccel();
      if (typeof onReady === 'function') onReady({ pointCount: coordsData.pointCount || markers.length });
    })().catch((err) => {
      deferInitialRender = false;
      loadingPromise = null;
      if (typeof onError === 'function') onError(err);
      throw err;
    });
    return loadingPromise;
  }


  function applyCoverupColor(id) {
    coverupColor = normalizeOccupationColor(activeOutfit, id);
    applyOccupationColors();
    renderOnce();
    return coverupColor;
  }

  /** 內衣褲上下身：顏色 × 材質。柔棉沿用模型原本的布料貼圖與法線，其餘材質改用程序貼圖。透明肩帶不在此列。 */
  function applyUnderwearStyle() {
    const hex = hexOf(UNDERWEAR_COLORS, underwearColor);
    const isDefaultWhite = underwearColor === DEFAULT_UNDERWEAR_COLOR;
    const tex = underwearFabricTextures(underwearFabric);
    for (const um of underwearMeshes) {
      const mat = um.material;
      if (!mat) continue;
      const base = underwearBase.get(um) || { map: null, normalMap: null };
      mat.alphaMap = null;
      mat.alphaTest = 0;
      mat.transparent = false;
      mat.depthWrite = true;
      mat.roughnessMap = null;
      mat.map = base.map;
      mat.normalMap = base.normalMap;
      if (underwearFabric === 'satin') {
        mat.color.set(isDefaultWhite ? 0xf8f4ef : hex);
        if (tex && tex.normal) mat.normalMap = tex.normal;
        mat.normalScale.set(0.12, 0.12);
        mat.roughness = 0.34;
        mat.sheen = 0.70;
        mat.sheenRoughness = 0.32;
        mat.clearcoat = 0.38;
        mat.clearcoatRoughness = 0.20;
        mat.envMapIntensity = 0.85;
      } else if (underwearFabric === 'rib') {
        mat.color.set(isDefaultWhite ? 0xf5f0ed : hex);
        mat.map = null;
        if (tex && tex.normal) mat.normalMap = tex.normal;
        mat.normalScale.set(0.85, 0.85);
        mat.roughness = 0.88;
        mat.sheen = 0.34;
        mat.sheenRoughness = 0.72;
        mat.clearcoat = 0.0;
        mat.envMapIntensity = 0.26;
      } else if (underwearFabric === 'lace') {
        mat.color.set(isDefaultWhite ? 0xf7f4f0 : hex);
        if (tex && tex.color) mat.map = tex.color;
        if (tex && tex.normal) mat.normalMap = tex.normal;
        if (tex && tex.alpha) mat.alphaMap = tex.alpha;
        mat.normalScale.set(0.6, 0.6);
        mat.roughness = 0.72;
        mat.sheen = 0.30;
        mat.sheenRoughness = 0.66;
        mat.clearcoat = 0.0;
        mat.envMapIntensity = 0.34;
        mat.transparent = true;
        mat.depthWrite = false;
        mat.alphaTest = 0.08;
      } else {
        mat.color.set(isDefaultWhite ? 0xf5f0ed : hex);
        mat.normalScale.set(0.32, 0.32);
        mat.roughness = 0.86;
        mat.sheen = 0.26;
        mat.sheenRoughness = 0.80;
        mat.clearcoat = 0.0;
        mat.envMapIntensity = 0.28;
      }
      // 深色布料的光澤帶一點本身顏色，避免看起來泛灰
      if (mat.sheenColor) mat.sheenColor.set(isDefaultWhite ? 0xffffff : hex).lerp(new THREE.Color(0xffffff), 0.55);
      // 內衣褲不寫入深度：被內褲蓋住的薦部穴位（如腰俞）與經過的經絡線仍畫在布料上；
      // 身體本身仍寫入深度，從正面看時背面的點照樣被身體擋住，不會透出來。
      mat.depthWrite = false;
      mat.needsUpdate = true;
    }
    renderOnce();
  }

  /** 只顯示目前選擇的內衣褲造型；運動款與平口抹胸不顯示透明肩帶與金屬扣。 */
  function applyUnderwearVisibility() {
    for (const um of underwearMeshes) {
      if (((um.userData && um.userData.underwearStyle) || 'classic') === underwearStyle && !um.userData.garmentRefitChecked) {
        um.userData.garmentRefitChecked = true;
        const name = (um.name + ' ' + (um.parent ? um.parent.name : '')).toLowerCase();
        const match = UNDERWEAR_STYLE_MESH.exec(name);
        const style = um.userData.underwearStyle || 'classic';
        const kind = match && (match[1] === 'bottom' ? style + '-bottom' : (style === 'sport' ? 'sport-top' : null));
        const body = bodyMeshes[0];
        if (kind && body && um.isSkinnedMesh && body.skeleton && um.skeleton
            && um.skeleton.bones.length === body.skeleton.bones.length
            && um.skeleton.bones.every((bone, i) => bone === body.skeleton.bones[i])
            && um.bindMatrix.equals(body.bindMatrix)) {
          const geometry = buildGarmentGeometry(body, kind);
          if (geometry) {
            um.geometry.dispose();
            um.geometry = geometry;
          }
        }
      }
      um.visible = ((um.userData && um.userData.underwearStyle) || 'classic') === underwearStyle;
      if (anatomyActive) um.visible = false;
    }
    const def = UNDERWEAR_STYLES.find((s) => s.id === underwearStyle) || UNDERWEAR_STYLES[0];
    for (const sm of underwearStrapMeshes) sm.visible = !!def.straps;
    if (anatomyActive) for (const sm of underwearStrapMeshes) sm.visible = false;
  }

  function setUnderwearStyle(id) {
    underwearStyle = normalizeUnderwearStyle(id);
    applyUnderwearVisibility();
    renderOnce();
    return underwearStyle;
  }

  function setUnderwearColor(id) {
    underwearColor = normalizeUnderwearColor(id);
    applyUnderwearStyle();
    return underwearColor;
  }

  function setUnderwearFabric(id) {
    underwearFabric = normalizeUnderwearFabric(id);
    applyUnderwearStyle();
    return underwearFabric;
  }

  function applySkinMode() {
    const mode = anatomyState.skin;
    for (const sm of skinSurfaceMeshes) {
      if (mode === 'hidden') {
        sm.visible = false;
      } else if (mode === 'translucent') {
        sm.visible = true;
        if (sm.material) {
          sm.material.transparent = true;
          sm.material.opacity = TRANSLUCENT_SKIN_OPACITY;
          sm.material.depthWrite = false;
          sm.material.needsUpdate = true;
        }
        sm.renderOrder = 2;
      } else {
        sm.visible = true;
        if (sm.material) {
          sm.material.transparent = false;
          sm.material.opacity = 1.0;
          sm.material.depthWrite = true;
          sm.material.needsUpdate = true;
        }
        sm.renderOrder = 0;
      }
    }
    for (const fm of skinFaceDetailMeshes) {
      fm.visible = mode === 'opaque';
    }
  }

  function ensureAnatomyModel(kind) {
    if (anatomyModels[kind]) return Promise.resolve(anatomyModels[kind]);
    if (anatomyLoading[kind]) return anatomyLoading[kind];
    const url = ANATOMY_URLS[kind];
    if (!url) return Promise.reject(new Error('Unknown anatomy layer: ' + kind));
    const loader = new GLTFLoader();
    anatomyLoading[kind] = new Promise((resolve, reject) => {
      loader.load(
        url,
        (gltf) => {
          if (disposed) { resolve(null); return; }
          const root = gltf.scene;
          root.name = 'Anatomy_' + kind;
          root.traverse((o) => {
            if (!o.isMesh) return;
            o.castShadow = false;
            o.receiveShadow = false;
            o.renderOrder = 0;
            if (o.material) {
              o.material.transparent = false;
              o.material.opacity = 1.0;
              o.material.depthWrite = true;
              o.material.needsUpdate = true;
            }
          });
          anatomyModels[kind] = root;
          anatomyGroup.add(root);
          resolve(root);
        },
        undefined,
        reject
      );
    }).finally(() => {
      anatomyLoading[kind] = null;
    });
    return anatomyLoading[kind];
  }

  async function setAnatomyLayers(patch) {
    const next = nextAnatomyLayerState(anatomyState, patch);
    const wasActive = anatomyActive;
    anatomyState = next;
    anatomyActive = isAnatomyModeActive(anatomyState);

    if (anatomyActive && !wasActive) {
      applySkeletonPose(POSE_PRESETS.neutral);
    }
    syncCoverupVisibility();
    applyUnderwearVisibility();
    for (const hm of hairMeshes) hm.visible = !anatomyActive && hairVisible;
    applySkinMode();

    const loads = [];
    if (anatomyState.muscles && !anatomyModels.muscles) loads.push(ensureAnatomyModel('muscles'));
    if (anatomyState.skeleton && !anatomyModels.skeleton) loads.push(ensureAnatomyModel('skeleton'));
    if (anatomyState.organs && !anatomyModels.organs) loads.push(ensureAnatomyModel('organs'));
    if (loads.length > 0) {
      renderOnce();
      try {
        await Promise.all(loads);
      } catch (err) {
        if (anatomyState.muscles && !anatomyModels.muscles) anatomyState.muscles = false;
        if (anatomyState.skeleton && !anatomyModels.skeleton) anatomyState.skeleton = false;
        if (anatomyState.organs && !anatomyModels.organs) anatomyState.organs = false;
        anatomyActive = isAnatomyModeActive(anatomyState);
        syncCoverupVisibility();
        applyUnderwearVisibility();
        for (const hm of hairMeshes) hm.visible = !anatomyActive && hairVisible;
        applySkinMode();
        renderOnce();
        throw err;
      }
    }
    if (anatomyModels.muscles) anatomyModels.muscles.visible = anatomyState.muscles;
    if (anatomyModels.skeleton) anatomyModels.skeleton.visible = anatomyState.skeleton;
    if (anatomyModels.organs) anatomyModels.organs.visible = anatomyState.organs;
    renderOnce();
    return Object.assign({}, anatomyState, { active: anatomyActive });
  }

  function dispose() {
    disposed = true;
    if (rafId) cancelAnimationFrame(rafId);
    if (resizeObserver) resizeObserver.disconnect();
    else window.removeEventListener('resize', resize);
    disposeLineCache();
    if (renderer) {
      renderer.dispose();
      renderer = null;
    }
  }

  return {
    init,
    isReady: () => ready,
    resize,
    setCoverupOpacity: applyCoverupOpacity,
    setOutfit,
    getOutfit: () => activeOutfit,
    setCoverupColor: applyCoverupColor,
    getCoverupColor: () => coverupColor,
    setUnderwearColor,
    getUnderwearColor: () => underwearColor,
    setUnderwearFabric,
    getUnderwearFabric: () => underwearFabric,
    setUnderwearStyle,
    getUnderwearStyle: () => underwearStyle,
    setPose: applySkeletonPose,
    setPosePanelInset: (px) => {
      posePanelInset = Math.max(0, Number(px) || 0);
      applyPosePanelInset();
      renderOnce();
    },
    setPosePreset: (presetId) => {
      const p = POSE_PRESETS[presetId] || POSE_PRESETS.neutral;
      applySkeletonPose(p);
    },
    getPose: () => Object.assign({}, poseState),
    setHairVisible,
    setAnatomyLayers,
    getAnatomyLayers: () => Object.assign({}, anatomyState, { active: anatomyActive }),
    getCoverupOpacity: () => coverupOpacity,
    setMeridian,
    /** 這次切換是否需要（尚未建好的）裸身表面加速結構：只有中立姿勢、且該經絡線尚未快取時才需要。 */
    meridianBuildNeedsAccel: (id) => {
      const key = lineCacheKey(id);
      if (!key || key === renderedLineMeridian || meridianLineCache.has(key)) return false;
      if (!isPoseNeutral()) return false;
      return !isBodyAccelReady();
    },
    isSurfaceAccelReady: () => isBodyAccelReady(),
    stepSurfaceAccel: (budgetMs) => stepBodyAccel(budgetMs),
    setRegion,
    focusCode,
    setPreset,
    getState: () => ({
      meridian: activeMeridian,
      regionCount: activeRegionCodes ? activeRegionCodes.size : 0,
      code: activeCode,
      coverupOpacity,
      outfit: activeOutfit,
      coverupColor,
      underwearColor,
      underwearFabric,
      underwearStyle,
      underwearMeshCount: underwearMeshes.length,
      visibleUnderwearMeshes: underwearMeshes.filter((m) => m.visible).map((m) => m.name),
      strapsVisible: underwearStrapMeshes.some((m) => m.visible),
      pose: Object.assign({}, poseState),
      anatomy: Object.assign({}, anatomyState, { active: anatomyActive }),
    }),
    dispose,
  };
}
