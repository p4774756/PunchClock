import * as THREE from './vendor/three.module.min.js';
import { GLTFLoader } from './vendor/GLTFLoader.js';

const MODEL_URL = '/meridian-data/model/meridian-white-bikini-v15.glb';
const COORDS_URL = '/meridian-data/acupoints-3d.json';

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
const HIT_RADIUS = 0.0155;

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
  for (let i = 0; i < d.length; i += 4) {
    let r = d[i] / 255, g = d[i + 1] / 255, b = d[i + 2] / 255;
    // 輕微暖蜜桃／象牙白棚拍色調，不洗掉高光
    r = Math.min(1, r * 1.015);
    g = Math.min(1, g * 0.992);
    b = Math.min(1, b * 0.968);
    d[i] = Math.round(r * 255); d[i + 1] = Math.round(g * 255); d[i + 2] = Math.round(b * 255);
  }
  ctx.putImageData(id, 0, 0);
  const tex = new THREE.CanvasTexture(c);
  tex.flipY = false; tex.colorSpace = THREE.SRGBColorSpace; tex.needsUpdate = true;
  return tex;
}

export function createMeridian3DViewer(opts) {
  const {
    container,
    onSelectPoint,
    onReady,
    onError,
    onProgress,
    onOpacityChange,
  } = opts;

  let disposed = false;
  let ready = false;
  let loadingPromise = null;
  let rafId = 0;

  let renderer = null;
  let scene = null;
  let camera = null;
  let model = null;
  let bodyMeshes = [];
  let coverupMeshes = [];
  let hairMeshes = [];
  let raycaster = null;
  let bodyRaycaster = null;

  let coordsData = null;
  let byCode = new Map();
  let merColorMap = new Map();
  let merPathMap = new Map();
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
  let hairVisible = true;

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
    renderOnce();
  }

  function renderOnce() {
    if (!renderer || !scene || !camera || disposed) return;
    if (selectRing && selectRing.visible) {
      selectRing.lookAt(camera.position);
    }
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

  function applyCoverupOpacity(op) {
    coverupOpacity = clamp(Number(op), 0, 1);
    for (const cm of coverupMeshes) {
      cm.visible = coverupOpacity > 0.005;
      cm.material.transparent = coverupOpacity < 0.995;
      cm.material.opacity = coverupOpacity;
      cm.material.depthWrite = coverupOpacity >= 0.98;
      cm.material.needsUpdate = true;
    }
    if (typeof onOpacityChange === 'function') onOpacityChange(coverupOpacity);
    renderOnce();
  }

  function applyV15Materials(root) {
    coverupMeshes = [];
    hairMeshes = [];
    bodyMeshes = [];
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
      if (o.isSkinnedMesh) o.frustumCulled = false;
      const m = o.material;
      if (!m) return;
      const nl = (m.name || '').toLowerCase();

      if (/coverup/.test(nl)) {
        o.material = new THREE.MeshStandardMaterial({
          name: m.name,
          map: m.map,
          color: 0xffffff,
          roughness: 0.88,
          metalness: 0.0,
          transparent: true,
          opacity: coverupOpacity,
          depthWrite: coverupOpacity >= 0.98,
          side: /skirt/.test(nl) ? THREE.DoubleSide : THREE.FrontSide,
        });
        o.renderOrder = /skirt/.test(nl) ? 3 : 2;
        coverupMeshes.push(o);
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
      } else if (/bikini_gold/.test(nl)) {
        o.material = new THREE.MeshStandardMaterial({
          name: m.name,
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
      }
    });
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

    for (const m of coordsData.meridians || []) {
      merColorMap.set(m.id, m.color || DEFAULT_MERIDIAN_COLOR);
      merPathMap.set(m.id, m.paths || []);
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

    // Selected point glow ring
    const ringGeo = new THREE.RingGeometry(0.0085, 0.0135, 28);
    const ringMat = new THREE.MeshBasicMaterial({
      color: 0xffff55,
      side: THREE.DoubleSide,
      transparent: true,
      opacity: 0.96,
      depthTest: false,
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
      // 對較長線段嘗試用裸身 raycast 吸附真實皮膚外緣
      if (i > 0 && i < steps && dist > 0.045 && bodyMeshes.length && bodyRaycaster) {
        const origin = p.clone().addScaledVector(n, 0.14);
        bodyRaycaster.set(origin, n.clone().negate());
        bodyRaycaster.far = 0.24;
        const hits = bodyRaycaster.intersectObjects(bodyMeshes, false);
        if (hits.length) {
          const hit = hits[0];
          if (hit.point.distanceTo(p) < 0.065) {
            pushed = hit.point.clone().addScaledVector(n, LINE_SURFACE_OFFSET);
          }
        }
      }
      out.push(pushed);
    }
    return out;
  }

  function rebuildMeridianLines(meridianId) {
    if (!lineGroup) return;
    const key = (!meridianId || meridianId === 'all' || meridianId === 'EX') ? '' : meridianId;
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
    const paths = merPathMap.get(key);
    if (!paths || !paths.length) return;
    const col = hexColor(merColorMap.get(key));
    const grp = new THREE.Group();

    for (const path of paths) {
      // Determine bilateral vs midline segment sides
      const maxSides = path.reduce((mx, c) => {
        const p = byCode.get(c);
        return p ? Math.max(mx, p.pts.length) : mx;
      }, 1);
      for (let side = 0; side < maxSides; side++) {
        const curvePts = [];
        for (let k = 1; k < path.length; k++) {
          const pa = byCode.get(path[k - 1]);
          const pb = byCode.get(path[k]);
          if (!pa || !pb) continue;
          const aArr = pa.pts[Math.min(side, pa.pts.length - 1)];
          const bArr = pb.pts[Math.min(side, pb.pts.length - 1)];
          const a = new THREE.Vector3(aArr[0], aArr[1], aArr[2]);
          const na = new THREE.Vector3(aArr[3], aArr[4], aArr[5]).normalize();
          const b = new THREE.Vector3(bArr[0], bArr[1], bArr[2]);
          const nb = new THREE.Vector3(bArr[3], bArr[4], bArr[5]).normalize();
          // 不跨左右半身硬連
          if (a.distanceTo(b) > 0.35 && a.x * b.x < -0.002) continue;
          const seg = sampleSurfaceArc(a, na, b, nb, Math.max(4, Math.min(10, Math.round(a.distanceTo(b) / 0.025))));
          for (let j = curvePts.length ? 1 : 0; j < seg.length; j++) curvePts.push(seg[j]);
        }
        if (curvePts.length < 2) continue;
        const curve = new THREE.CatmullRomCurve3(curvePts, false, 'centripetal', 0.35);
        const tubeGeo = new THREE.TubeGeometry(curve, Math.max(20, curvePts.length * 2), 0.0022, 6, false);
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
    }
    lineGroup.add(grp);
    meridianLineCache.set(key, grp);
  }

  function refreshHighlights(opts = {}) {
    let selMarker = null;
    const hasRegion = !!(activeRegionCodes && activeRegionCodes.size > 0);
    const filterActive = hasRegion || (activeMeridian && activeMeridian !== 'all');
    for (const mk of markers) {
      const isSelected = mk.code === activeCode;
      const inFilter = hasRegion
        ? activeRegionCodes.has(mk.code)
        : (!filterActive || mk.meridianId === activeMeridian);
      if (isSelected) {
        mk.mesh.scale.setScalar(1.65);
        mk.mesh.material.color.setHex(0xffff55);
        mk.mesh.material.opacity = 1.0;
        mk.mesh.material.depthTest = false;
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
    for (const hm of hairMeshes) hm.visible = hairVisible;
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
        const s = clamp(optsFocus.side || 0, 0, pt.pts.length - 1);
        const [x, y, z, nx, ny, nz] = pt.pts[s];
        const pos = new THREE.Vector3(x, y, z);
        // Compute camera yaw directly outside the point normal so front/back/side auto-orient!
        let nYaw = Math.atan2(-nx, -nz);
        // Special gently angled view for crown GV20
        if (ny > 0.85) nYaw = 0.25;
        const nPitch = clamp(Math.asin(clamp(ny, -0.75, 0.75)) * 0.45 + 0.08, -0.35, 0.68);
        const dist = optsFocus.dist || (y > 1.44 ? 0.62 : 0.88);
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
    const inFilter = hits.find((h) => hasRegion
      ? activeRegionCodes.has(h.object.userData.code)
      : (activeMeridian === 'all' || h.object.userData.meridianId === activeMeridian));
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

      renderer = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: 'high-performance' });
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

      if (typeof onProgress === 'function') onProgress('載入 3D 穴位座標…');
      const coordsResp = await fetch(COORDS_URL);
      if (!coordsResp.ok) throw new Error('穴位 3D 座標載入失敗（HTTP ' + coordsResp.status + '）');
      coordsData = await coordsResp.json();

      if (typeof onProgress === 'function') onProgress('載入 3D 人體模型…');
      const loader = new GLTFLoader();
      const gltf = await new Promise((resolve, reject) => {
        loader.load(
          MODEL_URL,
          resolve,
          (xhr) => {
            if (typeof onProgress === 'function' && xhr && xhr.total > 0) {
              const pct = Math.min(99, Math.round((xhr.loaded / xhr.total) * 100));
              onProgress('載入 3D 人體模型… ' + pct + '%');
            }
          },
          reject
        );
      });

      if (disposed) return;
      model = gltf.scene;
      scene.add(model);
      applyV15Materials(model);
      applyCoverupOpacity(coverupOpacity);
      setHairVisible(hairVisible);
      buildMarkers();
      resize();
      applyCamera();
      renderOnce();

      ready = true;
      if (typeof onReady === 'function') onReady({ pointCount: coordsData.pointCount || markers.length });
    })().catch((err) => {
      loadingPromise = null;
      if (typeof onError === 'function') onError(err);
      throw err;
    });
    return loadingPromise;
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
    setHairVisible,
    getCoverupOpacity: () => coverupOpacity,
    setMeridian,
    setRegion,
    focusCode,
    setPreset,
    getState: () => ({ meridian: activeMeridian, regionCount: activeRegionCodes ? activeRegionCodes.size : 0, code: activeCode, coverupOpacity }),
    dispose,
  };
}
