import * as THREE from './vendor/three.module.min.js';
import { GLTFLoader } from './vendor/GLTFLoader.js';
import { ACUPOINT_DEFAULT_CODES, ACUPOINT_MERIDIANS, acupointsByCodes, acupointMeridianPairs, acupointMeridian, sampleMeridianPolyline } from './private-team-2f-acupoints.js';
import {
  isTwelveMeridian,
  meridianFlowCodes,
  meridianFlowMeta,
  accumulateFlowPath,
  sampleFlowPath,
  flowAcupointAt,
  flowDistanceAtTime,
  flowLoopDurationSec,
  FLOW_END_PAUSE_SEC,
  flowCaptionHtml,
  flowInfoText
} from './private-team-2f-flow.js';
import {
  ACUPOINT_REGIONS,
  acuFilterCompactLabel,
  acuFilterHtml,
  acupointCardModelWithRegion,
  regionCodes,
  regionDefaultFacingBack,
  regionInfoText,
  regionOrder
} from './private-team-2f-regions.js';
import { acuFilterGeomAction } from './private-team-2f-filter.js';
import { pointMatchesQuery, stepIndex } from './meridian-search.js';

export { acuFilterHtml, meridianBarHtml } from './private-team-2f-regions.js';
import {
  SWIM_STYLES,
  composeSwimInto,
  loadSwimChoice,
  saveSwimChoice,
  swimMaskUrl
} from './private-team-2f-swim.js';
import { runInChunks, yieldToMain } from './private-team-transition.js';
import { buildBvhFromTriangles, raycastBvh, trianglesFromSkinMeshes } from './private-team-2f-skin-bvh.js';
import { centerModelOnFeet } from './meridian-rig-model.js';

/**
 * OKI-236／#968 → #1299：經絡模特改用 MakeHuman（MPFB 2.0.18，CC0 系統素材）寫實亞洲女性，
 * 自帶 game_engine 骨架與蒙皮（同一份模型也給八段錦驅動），運動上衣＋內搭褲＋長髮；穴位光點與說明卡。
 * 第一次上二樓才載入這個模組與模型，一樓不受影響。
 */

export const MERIDIAN_GIRL_URL = '/assets/private-team/2f/meridian-mh-v1.glb';
export const MERIDIAN_GIRL_TEXTURE_COUNT = 6;

/** GLB 外連的 webp（相對 MERIDIAN_GIRL_URL 所在目錄）。 */
export function meridianGirlTextureUrls() {
  const out = [];
  for (let i = 0; i < MERIDIAN_GIRL_TEXTURE_COUNT; i++) {
    const n = i < 10 ? '0' + i : String(i);
    out.push('/assets/private-team/2f/meridian-mh-v1/t' + n + '.webp');
  }
  return out;
}

/** 閒置預載：把 GLB、外連貼圖與泳裝遮罩放進 HTTP 快取，不解析、不掛模型（避免閒置時卡主執行緒）。 */
export function prefetchMeridianAssets(win) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : null);
  const jobs = [];
  if (w && typeof w.fetch === 'function') {
    jobs.push(w.fetch(MERIDIAN_GIRL_URL, { cache: 'force-cache' }).catch(() => null));
    for (const u of meridianGirlTextureUrls()) {
      jobs.push(w.fetch(u, { cache: 'force-cache' }).catch(() => null));
    }
  }
  return Promise.all(jobs);
}
/** #1299：MakeHuman 皮膚材質（身體、耳、唇、指甲共用同一張皮膚貼圖）。 */
export function isMeridianSkinMaterial(name) {
  return /Body_00_SKIN|Human\.(body|ears|lips|fingernails|toenails)$/.test(String(name || ''));
}
/** #1299：鏡頭與模特正面夾角 → 長髮不透明度（包頭版不再呼叫；函式保留以免舊測試／外部引用壞掉）。 */
export function hairFadeForFacing(dot) {
  if (!(dot <= -0.2)) return 1;
  if (dot <= -0.6) return 0.22;
  return 1 - ((-0.2 - dot) / 0.4) * 0.78;
}
export const ACUPOINT_DOT_OFFSET = 0.004;
export const GIRL_TURN_MS = 700;

/** 說明卡 HTML（純文字跳脫）。 */
export function acupointCardHtml(model, index, total) {
  const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  if (!model) return '';
  return (
    '<div class="pt-2f-card-head">' +
    '<div class="pt-2f-card-title"><span class="pt-2f-card-name">' + esc(model.title) + '</span>' +
    (model.zhuyin ? '<span class="pt-2f-card-zhuyin">' + esc(model.zhuyin) + '</span>' : '') + '</div>' +
    '<button type="button" class="pt-2f-card-close" data-pt-2f-close aria-label="關閉穴位說明">×</button></div>' +
    '<p class="pt-2f-card-sub">' + esc(model.sub) + (model.group ? '<span class="pt-2f-card-group">' + esc(model.group) + '</span>' : '') + '</p>' +
    (model.loc ? '<p class="pt-2f-card-row"><b>位置</b>' + esc(model.loc) + '</p>' : '') +
    (model.fx ? '<p class="pt-2f-card-row"><b>功效</b>' + esc(model.fx) + '</p>' : '') +
    (model.region ? '<p class="pt-2f-card-row"><b>區域</b>' + esc(model.region) + '</p>' : '') +
    '<div class="pt-2f-card-nav"><button type="button" data-pt-2f-prev>上一穴</button>' +
    '<span class="pt-2f-card-count">' + (index + 1) + '／' + total + '</span>' +
    '<button type="button" data-pt-2f-next>下一穴</button></div>'
  );
}

/** 選某條經絡時，說明卡上一穴／下一穴照走向順序。 */
export function meridianOrder(points, meridianId) {
  const m = acupointMeridian(meridianId);
  if (!m) return points.map((_, i) => i);
  const idx = new Map(points.map((p, i) => [p.code, i]));
  const out = [];
  const seen = new Set();
  for (const path of m.paths) {
    for (const c of path) {
      const i = idx.get(c);
      if (i !== undefined && !seen.has(i)) {
        seen.add(i);
        out.push(i);
      }
    }
  }
  return out;
}

function toonGradient() {
  const t = new THREE.DataTexture(new Uint8Array([150, 150, 150, 255, 212, 212, 212, 255, 255, 255, 255, 255]), 3, 1);
  t.minFilter = THREE.NearestFilter;
  t.magFilter = THREE.NearestFilter;
  t.needsUpdate = true;
  return t;
}

function dotTexture() {
  const c = document.createElement('canvas');
  c.width = c.height = 64;
  const g = c.getContext('2d');
  const grd = g.createRadialGradient(32, 32, 0, 32, 32, 32);
  grd.addColorStop(0, 'rgba(255,250,220,1)');
  grd.addColorStop(0.28, 'rgba(255,214,96,1)');
  grd.addColorStop(0.5, 'rgba(255,190,60,0.55)');
  grd.addColorStop(1, 'rgba(255,170,40,0)');
  g.fillStyle = grd;
  g.fillRect(0, 0, 64, 64);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  return t;
}

export async function mountMeridianGirl(ctx) {
  const { anchor, camera, canvas, doc, win, sceneState } = ctx;
  const codes = (ctx.opts && Array.isArray(ctx.opts.acupointCodes)) ? ctx.opts.acupointCodes : ACUPOINT_DEFAULT_CODES;
  const points = acupointsByCodes(codes);
  const loadMarks = {};
  const mark = (name) => {
    const now = (win && win.performance && typeof win.performance.now === 'function')
      ? win.performance.now()
      : (typeof performance !== 'undefined' ? performance.now() : Date.now());
    loadMarks[name] = now;
    if (win && win.performance && typeof win.performance.mark === 'function') {
      try { win.performance.mark('2f:' + name); } catch (_e) { /* */ }
    }
  };
  mark('mountStart');
  const gltf = await new GLTFLoader().loadAsync(MERIDIAN_GIRL_URL);
  mark('gltfLoaded');

  const body = new THREE.Group();
  body.name = 'meridianGirlBody';
  anchor.add(body);
  const model = gltf.scene;
  // 模型檔面向 -Z（沿用舊 VRM0 烘焙的座標慣例，穴位資料同一座標）；轉 180° 讓她面向前方。
  model.rotation.y = Math.PI;
  body.add(model);
  // #1299：雙腳中點對齊 anchor 原點（圓台中心）、腳底貼地；轉身與各視角都繞模特中心。只在載入時做一次。
  if (typeof body.updateMatrixWorld === 'function') body.updateMatrixWorld(true);
  const feetCenter = centerModelOnFeet(THREE, model, body);

  const grad = toonGradient();
  const toonMats = [];
  const skinMeshes = [];
  const skinMats = [];
  const GIRL_LAYER = 2;
  const coarse = !!(win.matchMedia && win.matchMedia('(pointer: coarse)').matches);
  let swimChoice = loadSwimChoice(win.localStorage);
  let swimCanvas = null;
  let swimTex = null;
  let skinAlbedo = null;
  const maskImgs = {};
  let rimLight = null;
  const hairMats = [];

  model.traverse((o) => {
    if (!o.isMesh) return;
    o.layers.enable(GIRL_LAYER);
    const src = o.material;
    const isBodySkin = isMeridianSkinMaterial(src.name);
    let m;
    if (isBodySkin) {
      // #1299：MakeHuman 模特穿運動服（衣服是獨立網格），不再把泳裝畫進皮膚貼圖。
      // 跟 r5 的 toon 一樣用「貼圖當 emissiveMap」把夜間底色拉亮；
      // 不要用深褐色 emissive，否則 Physical 在沒有 IBL 時會偏灰褐。
      const matOpts = {
        map: src.map,
        color: 0xffffff,
        roughness: coarse ? 0.5 : 0.4,
        metalness: 0,
        emissive: new THREE.Color(0xffffff),
        emissiveMap: src.map,
        emissiveIntensity: coarse ? 0.06 : 0.07
      };
      if (!coarse && THREE.MeshPhysicalMaterial) {
        m = new THREE.MeshPhysicalMaterial(Object.assign({}, matOpts, {
          clearcoat: 0.08,
          clearcoatRoughness: 0.5
        }));
        if ('sheen' in m) {
          m.sheen = 0.35;
          if (m.sheenColor) m.sheenColor.set(0xffe0cc);
          if ('sheenRoughness' in m) m.sheenRoughness = 0.45;
        }
      } else {
        m = new THREE.MeshStandardMaterial(matOpts);
      }
      m.name = src.name;
      skinMats.push(m);
    } else {
      const isHair = /long01|bun01/.test(src.name);
      const isPin = /hairpin/.test(src.name);
      m = new THREE.MeshStandardMaterial({
        map: src.map,
        color: src.color,
        roughness: isHair ? 0.55 : 0.8,
        metalness: 0,
        transparent: false,
        alphaTest: src.alphaTest || (src.map && /long01|bun01|eyebrow|eyelash/.test(src.name) ? 0.4 : 0),
        side: src.side,
        emissive: 0xffffff,
        emissiveMap: src.map,
        emissiveIntensity: 0.06
      });
      m.name = src.name;
      // 寫實風：MakeHuman 頭髮貼圖偏棕，乘一點深色接近台灣常見的自然黑褐髮。
      // 包頭不再遮住背部經絡，所以不放進 hairMats，背面不再淡化頭髮。
      if (isHair) {
        m.color = new THREE.Color(0x6a5a52);
        m.emissiveIntensity = 0.02;
        m.userData.hair = true;
      }
      if (isPin) {
        m.color = src.color ? src.color.clone() : new THREE.Color(0xffffff);
        m.emissiveMap = null;
        m.emissive = new THREE.Color(0x000000);
        m.emissiveIntensity = 0;
        m.roughness = /jade/.test(src.name) ? 0.28 : (/ring/.test(src.name) ? 0.35 : 0.55);
        m.metalness = /ring/.test(src.name) ? 0.6 : 0.05;
      }
      toonMats.push(m);
    }
    o.material = m;
    if (isBodySkin || /sportsuit|CLOTH/.test(src.name)) skinMeshes.push(o);
    if (o.isSkinnedMesh) o.frustumCulled = false;
    o.userData.pickRole = '2f:girl';
    src.dispose();
  });
  mark('materialsReady');
  if (typeof model.updateMatrixWorld === 'function') model.updateMatrixWorld(true);
  const skinBvh = buildBvhFromTriangles(trianglesFromSkinMeshes(skinMeshes, model));
  mark('skinBvhReady');

  let fillLight = null;
  if (!coarse) {
    rimLight = new THREE.DirectionalLight(0xffe2c8, 0.5);
    rimLight.name = 'meridianGirlRim';
    // 模型原本朝 -Z，背後是 +Z；燈放在背後當輪廓光，只用 layer 2 以免照亮房間。
    rimLight.position.set(0.15, 1.4, 0.7);
    rimLight.layers.set(GIRL_LAYER);
    model.add(rimLight);
    // 補一點環境光給 Physical 的 clearcoat 當反射，避免沒有 IBL 時只有泥色陰影。
    fillLight = new THREE.HemisphereLight(0xfff0e4, 0x2a2438, 0.28);
    fillLight.name = 'meridianGirlFill';
    fillLight.layers.set(GIRL_LAYER);
    model.add(fillLight);
  }

  function dirtyScene() {
    if (sceneState) {
      sceneState.renderDirty = true;
      if (typeof sceneState.startLoop === 'function') sceneState.startLoop();
    }
  }

  function paintSwim() {
    if (!swimCanvas || !skinAlbedo) return;
    const g = swimCanvas.getContext('2d');
    composeSwimInto(g, skinAlbedo, maskImgs[swimChoice.style] || null, swimChoice.color);
    if (swimTex) swimTex.needsUpdate = true;
    dirtyScene();
  }

  function loadMask(id) {
    if (maskImgs[id]) return Promise.resolve(maskImgs[id]);
    return new Promise((resolve) => {
      const img = new (win.Image || Image)();
      img.onload = () => { maskImgs[id] = img; resolve(img); };
      img.onerror = () => resolve(null);
      img.src = swimMaskUrl(id);
    });
  }

  async function ensureMasks() {
    await Promise.all(SWIM_STYLES.map((s) => loadMask(s.id)));
  }

  function setMeridianSwim(next) {
    swimChoice = saveSwimChoice(win.localStorage, next);
    paintSwim();
    return swimChoice;
  }

  function getMeridianSwim() {
    return { style: swimChoice.style, color: swimChoice.color };
  }

  // #1299：長髮會蓋住背部（督脈、膀胱經），鏡頭轉到背面時把頭髮淡化。
  const tmpHairA = new THREE.Vector3();
  const tmpHairB = new THREE.Vector3();
  const tmpHairQ = new THREE.Quaternion();
  let hairFade = 1;
  function updateHairFade(camPos) {
    if (!hairMats.length || !camPos) return false;
    // 模型原檔面向 -Z（再被 rotation.y=π 轉向前方）。
    tmpHairA.set(0, 0, -1).applyQuaternion(model.getWorldQuaternion(tmpHairQ)).setY(0).normalize();
    model.getWorldPosition(tmpHairB);
    tmpHairB.subVectors(camPos, tmpHairB).setY(0);
    const len = tmpHairB.length() || 1;
    const facingDot = tmpHairA.dot(tmpHairB.multiplyScalar(1 / len));
    const target = hairFadeForFacing(facingDot);
    if (Math.abs(target - hairFade) < 0.01) return false;
    hairFade = target;
    for (const m of hairMats) {
      const fade = hairFade < 0.99;
      if (m.transparent !== fade) { m.transparent = fade; m.depthWrite = !fade; m.needsUpdate = true; }
      m.opacity = hairFade;
    }
    return true;
  }

  // ---- 穴位光點與經絡細線（模型座標，掛在 model 底下一起轉）。
  const inst = [];
  const pos = [];
  points.forEach((p, pi) => {
    p.pts.forEach((v, side) => {
      inst.push({ pi, side, p: new THREE.Vector3(v[0], v[1], v[2]), n: new THREE.Vector3(v[3], v[4], v[5]).normalize() });
      pos.push(v[0] + v[3] * ACUPOINT_DOT_OFFSET, v[1] + v[4] * ACUPOINT_DOT_OFFSET, v[2] + v[5] * ACUPOINT_DOT_OFFSET);
    });
  });
  const dotGeo = new THREE.BufferGeometry();
  dotGeo.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
  const dotMat = new THREE.PointsMaterial({ map: dotTexture(), size: 0.042, sizeAttenuation: true, transparent: true, depthWrite: false, alphaTest: 0.02 });
  const dots = new THREE.Points(dotGeo, dotMat);
  dots.name = 'meridianGirlAcupoints';
  dots.renderOrder = 4;
  model.add(dots);

  // 沿皮膚表面投影長距連線（任脈天突→膻中、督脈過頭頂），避免直線穿進網格被擋住。
  // #997：天突法線帶明顯上向，若沿法線往下打，射線會錯過凹陷的上胸骨、打到抹胸上緣，
  // 正面就只剩喉下光點與抹胸上的線，中間一段皮膚是空的。改先沿水平方向（忽略法線 y）投射，
  // 並把圓管再往外抬一點；仍做深度測試，避免背面看穿。
  const skinRaycaster = new THREE.Raycaster();
  const _projOrigin = new THREE.Vector3();
  const _projInward = new THREE.Vector3();
  const _projN = new THREE.Vector3();
  const _projFlat = new THREE.Vector3();
  const _projFront = new THREE.Vector3();
  const TUBE_SKIN_OFFSET = 0.014;
  const MERIDIAN_SAMPLE_SPACING = 0.008;
  function offsetAlong(pos, dir, o) {
    return [pos[0] + dir.x * o, pos[1] + dir.y * o, pos[2] + dir.z * o];
  }
  // #1299：MakeHuman 模特兩腿、手臂與軀幹靠得近，從 24 cm 外打回來會先打到另一條腿／軀幹，
  // 線就橫跨過去。改成由近到遠試，且命中點必須離原取樣點 7 cm 內。
  const SKIN_RAY_STARTS = [0.05, 0.1, 0.24];
  const SKIN_RAY_MAX_JUMP = 0.07;
  function raycastToSkin(pos, dirN, o) {
    for (const start of SKIN_RAY_STARTS) {
      const hit = raycastToSkinFrom(pos, dirN, o, start);
      if (hit && Math.hypot(hit[0] - pos[0], hit[1] - pos[1], hit[2] - pos[2]) <= SKIN_RAY_MAX_JUMP) return hit;
    }
    return null;
  }
  function raycastToSkinFrom(pos, dirN, o, start) {
    _projOrigin.set(pos[0], pos[1], pos[2]).addScaledVector(dirN, start);
    _projInward.set(pos[0], pos[1], pos[2]).addScaledVector(dirN, -0.14);
    const lx = _projInward.x - _projOrigin.x;
    const ly = _projInward.y - _projOrigin.y;
    const lz = _projInward.z - _projOrigin.z;
    const L = Math.hypot(lx, ly, lz);
    if (L < 1e-8) return null;
    const dx = lx / L, dy = ly / L, dz = lz / L;
    if (skinBvh) {
      const hit = raycastBvh(skinBvh, _projOrigin.x, _projOrigin.y, _projOrigin.z, dx, dy, dz, 0, L + 0.05);
      if (!hit) return null;
      return [hit.x + dirN.x * o, hit.y + dirN.y * o, hit.z + dirN.z * o];
    }
    // 沒有 BVH 時退回 Three.Raycaster（測試或舊資料）。
    model.localToWorld(_projOrigin);
    _projInward.set(pos[0], pos[1], pos[2]).addScaledVector(dirN, -0.14);
    model.localToWorld(_projInward);
    const dir = _projInward.sub(_projOrigin);
    const Lw = dir.length();
    if (Lw < 1e-8) return null;
    dir.multiplyScalar(1 / Lw);
    skinRaycaster.set(_projOrigin, dir);
    skinRaycaster.near = 0;
    skinRaycaster.far = Lw + 0.05;
    const hits = skinRaycaster.intersectObjects(skinMeshes, false);
    if (!hits.length) return null;
    const hit = hits[0].point;
    model.worldToLocal(hit);
    hit.addScaledVector(dirN, o);
    return [hit.x, hit.y, hit.z];
  }
  function projectToSkin(pos, nrm) {
    const o = TUBE_SKIN_OFFSET;
    _projN.set(nrm[0], nrm[1], nrm[2]).normalize();
    _projFlat.set(_projN.x, 0, _projN.z);
    const dirs = [];
    if (_projFlat.lengthSq() > 0.06) dirs.push(_projFlat.normalize());
    _projFront.set(0, 0, _projN.z < 0 ? -1 : 1);
    dirs.push(_projFront);
    dirs.push(_projN);
    if (!skinMeshes.length) {
      const d = dirs[0] || _projN;
      return offsetAlong(pos, d, o);
    }
    let best = null;
    let bestDy = 1e9;
    for (const d of dirs) {
      const hit = raycastToSkin(pos, d, o);
      if (!hit) continue;
      const dy = Math.abs(hit[1] - pos[1]);
      if (dy < bestDy) {
        bestDy = dy;
        best = hit;
      }
      if (dy < 0.018) return hit;
    }
    if (best && bestDy < 0.045) return best;
    const d = dirs[0] || _projN;
    return offsetAlong(pos, d, o);
  }
  function pairPolyline(pa, sa, pb, sb) {
    const A = points[pa].pts[sa];
    const B = points[pb].pts[sb];
    return sampleMeridianPolyline(
      [A[0], A[1], A[2]], [A[3], A[4], A[5]],
      [B[0], B[1], B[2]], [B[3], B[4], B[5]],
      projectToSkin,
      MERIDIAN_SAMPLE_SPACING
    );
  }
  const polylineCache = new Map();
  const lineGeoCache = new Map();
  const tubeGeoCache = new Map();
  const emptyTubeGeo = new THREE.BufferGeometry();
  function polylinesFor(meridianId) {
    const key = meridianId || '';
    let list = polylineCache.get(key);
    if (list) return list;
    if (!meridianId) {
      list = [];
      for (const mer of ACUPOINT_MERIDIANS) list.push(...polylinesFor(mer.id));
      polylineCache.set('', list);
      return list;
    }
    list = [];
    for (const [pa, sa, pb, sb] of acupointMeridianPairs(points, meridianId)) {
      list.push(pairPolyline(pa, sa, pb, sb));
    }
    polylineCache.set(key, list);
    return list;
  }
  function linePositions(meridianId) {
    const out = [];
    for (const poly of polylinesFor(meridianId)) {
      for (let i = 1; i < poly.length; i++) {
        out.push(poly[i - 1][0], poly[i - 1][1], poly[i - 1][2], poly[i][0], poly[i][1], poly[i][2]);
      }
    }
    return out;
  }
  function getLineGeometry(meridianId) {
    const key = meridianId || '';
    let geo = lineGeoCache.get(key);
    if (geo) return geo;
    geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.Float32BufferAttribute(linePositions(meridianId), 3));
    geo.computeBoundingSphere();
    lineGeoCache.set(key, geo);
    return geo;
  }
  const lineMat = new THREE.LineBasicMaterial({ color: 0xffcf6a, transparent: true, opacity: 0.45, depthWrite: false });
  const lines = new THREE.LineSegments(new THREE.BufferGeometry(), lineMat);
  lines.name = 'meridianGirlMeridianLines';
  model.add(lines);

  let linesReadyResolve;
  const linesReady = new Promise((resolve) => { linesReadyResolve = resolve; });
  const lineGeoOwned = new Set();
  function replaceLineGeometry(next, owned) {
    const prev = lines.geometry;
    if (prev === next) return;
    lines.geometry = next;
    if (prev && lineGeoOwned.has(prev) && typeof prev.dispose === 'function') {
      lineGeoOwned.delete(prev);
      prev.dispose();
    }
    if (owned) lineGeoOwned.add(next);
    dirtyScene();
  }
  function applyAllLines() {
    replaceLineGeometry(getLineGeometry(null), false);
  }
  // 每建完一條經絡就併入線段，過場關掉後線條會陸續出現。
  function applyVisibleLines(ids) {
    const out = [];
    for (let i = 0; i < ids.length; i++) {
      const pos = linePositions(ids[i]);
      for (let j = 0; j < pos.length; j++) out.push(pos[j]);
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.Float32BufferAttribute(out, 3));
    geo.computeBoundingSphere();
    replaceLineGeometry(geo, true);
  }
  function floor2CoverStillOpen() {
    const trans = sceneState && sceneState.transition;
    return !!(trans && trans.key === 'floor2' && typeof trans.isOpen === 'function' && trans.isOpen()
      && typeof trans.setProgress === 'function');
  }
  async function buildAllLinesChunked() {
    const ids = ACUPOINT_MERIDIANS.map((m) => m.id);
    const total = ids.length || 1;
    const completed = [];
    await runInChunks(ids, (id) => {
      polylinesFor(id);
      completed.push(id);
      applyVisibleLines(completed);
      if (floor2CoverStillOpen()) {
        sceneState.transition.setProgress(0.2 + 0.65 * (completed.length / total));
      }
    }, () => yieldToMain(win), 1);
    applyAllLines();
    mark('linesReady');
    if (floor2CoverStillOpen()) sceneState.transition.setProgress(0.9);
    if (linesReadyResolve) linesReadyResolve();
  }
  buildAllLinesChunked();

  // 選了經絡時，走向用細圓管畫（WebGL 線寬固定 1px，太淡看不到）。
  const tubeMat = new THREE.MeshBasicMaterial({
    color: 0xffcf6a,
    transparent: true,
    opacity: 0.95,
    depthTest: true,
    depthWrite: false,
    polygonOffset: true,
    polygonOffsetFactor: -2,
    polygonOffsetUnits: -2
  });
  const tubes = new THREE.Mesh(emptyTubeGeo, tubeMat);
  tubes.name = 'meridianGirlMeridianTubes';
  tubes.renderOrder = 3;
  tubes.visible = false;
  model.add(tubes);
  const TUBE_R = 0.0034;
  function tubeGeometry(meridianId) {
    const seg = 6;
    const posArr = [];
    const idxArr = [];
    const a = new THREE.Vector3();
    const b = new THREE.Vector3();
    const dir = new THREE.Vector3();
    const u = new THREE.Vector3();
    const v = new THREE.Vector3();
    const up = new THREE.Vector3(0, 1, 0);
    for (const poly of polylinesFor(meridianId)) {
      for (let i = 1; i < poly.length; i++) {
      const A = poly[i - 1];
      const B = poly[i];
      a.set(A[0], A[1], A[2]);
      b.set(B[0], B[1], B[2]);
      dir.subVectors(b, a);
      if (dir.lengthSq() < 1e-10) continue;
      dir.normalize();
      u.crossVectors(dir, Math.abs(dir.y) > 0.9 ? new THREE.Vector3(1, 0, 0) : up).normalize();
      v.crossVectors(dir, u).normalize();
      const base = posArr.length / 3;
      for (const end of [a, b]) {
        for (let k = 0; k < seg; k++) {
          const t = (k / seg) * Math.PI * 2;
          posArr.push(
            end.x + (u.x * Math.cos(t) + v.x * Math.sin(t)) * TUBE_R,
            end.y + (u.y * Math.cos(t) + v.y * Math.sin(t)) * TUBE_R,
            end.z + (u.z * Math.cos(t) + v.z * Math.sin(t)) * TUBE_R
          );
        }
      }
      for (let k = 0; k < seg; k++) {
        const k2 = (k + 1) % seg;
        idxArr.push(base + k, base + seg + k, base + k2, base + k2, base + seg + k, base + seg + k2);
      }
      }
    }
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(posArr, 3));
    g.setIndex(idxArr);
    g.computeBoundingSphere();
    return g;
  }
  function getTubeGeometry(meridianId) {
    if (!meridianId) return emptyTubeGeo;
    let geo = tubeGeoCache.get(meridianId);
    if (geo) return geo;
    geo = tubeGeometry(meridianId);
    tubeGeoCache.set(meridianId, geo);
    return geo;
  }

  const ring = new THREE.Sprite(new THREE.SpriteMaterial({ map: dotMat.map, color: 0xff8a3c, transparent: true, depthWrite: false, depthTest: false }));
  ring.scale.set(0.06, 0.06, 1);
  ring.visible = false;
  ring.renderOrder = 5;
  model.add(ring);

  const FLOW_TRAIL_N = 10;
  const flowGroup = new THREE.Group();
  flowGroup.name = 'meridianGirlFlow';
  flowGroup.visible = false;
  model.add(flowGroup);
  const flowHeadMat = new THREE.SpriteMaterial({
    map: dotMat.map,
    color: 0xfff4c8,
    transparent: true,
    depthWrite: false,
    depthTest: false,
    blending: THREE.AdditiveBlending
  });
  const flowHeads = [0, 1].map(() => {
    const s = new THREE.Sprite(flowHeadMat);
    s.scale.set(0.058, 0.058, 1);
    s.renderOrder = 6;
    s.visible = false;
    flowGroup.add(s);
    return s;
  });
  const flowTrails = [0, 1].map(() => {
    const arr = [];
    for (let i = 0; i < FLOW_TRAIL_N; i++) {
      const s = new THREE.Sprite(new THREE.SpriteMaterial({
        map: dotMat.map,
        color: 0xffe08a,
        transparent: true,
        depthWrite: false,
        depthTest: false,
        blending: THREE.AdditiveBlending,
        opacity: 0.5
      }));
      s.scale.set(0.03, 0.03, 1);
      s.renderOrder = 5;
      s.visible = false;
      flowGroup.add(s);
      arr.push(s);
    }
    return arr;
  });

  // ---- 說明卡
  const stage = canvas.parentElement;
  const card = doc.createElement('div');
  card.className = 'pt-2f-card';
  card.hidden = true;
  card.setAttribute('role', 'dialog');
  card.setAttribute('aria-label', '穴位說明');
  if (stage) stage.appendChild(card);
  const flowCaption = doc.createElement('div');
  flowCaption.className = 'pt-2f-flow-caption';
  flowCaption.hidden = true;
  flowCaption.setAttribute('aria-live', 'polite');
  if (stage) stage.appendChild(flowCaption);
  const flowEsc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const stop = (ev) => ev.stopPropagation();
  card.addEventListener('pointerdown', stop);
  card.addEventListener('click', (ev) => {
    ev.stopPropagation();
    const t = ev.target;
    if (!t || !t.closest) return;
    if (t.closest('[data-pt-2f-close]')) closeCard();
    else if (t.closest('[data-pt-2f-prev]')) step(-1);
    else if (t.closest('[data-pt-2f-next]')) step(1);
  });

  // ---- 經絡／區域下拉選單
  const bar = doc.createElement('div');
  bar.className = 'pt-2f-mer';
  bar.innerHTML = acuFilterHtml('meridian', '');
  // 掛在左上 HUD 欄裡，排在登入與「Oki 親自上工中」小卡下面，避免蓋住狀態列。
  const hudTl = stage && stage.querySelector ? stage.querySelector('.pt-hud-tl') : null;
  if (hudTl) hudTl.appendChild(bar);
  else if (stage) stage.appendChild(bar);
  bar.addEventListener('pointerdown', stop);
  bar.addEventListener('click', (ev) => {
    ev.stopPropagation();
    const t = ev.target && ev.target.closest ? ev.target : null;
    if (!t || !t.closest) return;
    const modeBtn = t.closest('[data-pt-2f-mode]');
    if (modeBtn) {
      const next = modeBtn.getAttribute('data-pt-2f-mode') === 'region' ? 'region' : 'meridian';
      setFilter(next, next === 'region' ? (region || ACUPOINT_REGIONS[0].id) : meridian);
      return;
    }
    if (t.closest('[data-pt-2f-drop]')) {
      const menu = bar.querySelector('[data-pt-2f-menu]');
      openMenu(!!(menu && menu.hasAttribute('hidden')));
      return;
    }
    if (t.closest('[data-pt-2f-mer-compact]')) {
      setPanelExpanded(!panelExpanded);
      return;
    }
    const opt = t.closest('[data-pt-2f-opt]');
    if (opt) {
      setFilter(mode, opt.getAttribute('data-pt-2f-opt') || null);
      setPanelExpanded(false);
    }
  });
  const onDocPointer = (ev) => {
    if (!bar.contains(ev.target)) {
      openMenu(false);
      setPanelExpanded(false);
    }
  };
  const onDocKey = (ev) => {
    if (ev.key === 'Escape') {
      const menu = bar.querySelector('[data-pt-2f-menu]');
      const menuOpen = !!(menu && !menu.hasAttribute('hidden'));
      if (menuOpen || panelExpanded) {
        openMenu(false);
        setPanelExpanded(false);
      }
    }
  };
  function shouldPreviewHover(ev) {
    if (ev && ev.pointerType === 'touch') return false;
    const coarse = !!(win.matchMedia && win.matchMedia('(pointer: coarse)').matches);
    if (coarse && (!ev || ev.pointerType !== 'mouse')) return false;
    return true;
  }
  bar.addEventListener('pointerover', (ev) => {
    if (!shouldPreviewHover(ev)) return;
    const opt = ev.target && ev.target.closest ? ev.target.closest('[data-pt-2f-opt]') : null;
    if (!opt) return;
    if (mode !== 'meridian') return;
    const id = opt.getAttribute('data-pt-2f-opt');
    if (id) previewMeridian(id);
  });
  bar.addEventListener('pointerout', (ev) => {
    if (!shouldPreviewHover(ev)) return;
    const opt = ev.target && ev.target.closest ? ev.target.closest('[data-pt-2f-opt]') : null;
    if (!opt) return;
    const rel = ev.relatedTarget;
    if (rel && rel.closest && rel.closest('[data-pt-2f-opt]')) return;
    previewMeridian(null);
  });
  if (doc.addEventListener) {
    doc.addEventListener('pointerdown', onDocPointer);
    doc.addEventListener('keydown', onDocKey);
  }

  let mode = 'meridian'; // 'meridian' | 'region'
  let meridian = null; // null = 全部
  let region = null;
  let order = points.map((_, i) => i);
  let searchQuery = '';
  let searchOrder = null;
  let previewId = null;
  let selected = -1; // inst index
  let active = true;
  let turn = { from: 0, to: 0, start: 0 };
  let facing = 0; // 0 正面、1 背面
  const tmpW = new THREE.Vector3();
  const tmpN = new THREE.Vector3();
  const tmpC = new THREE.Vector3();
  const nm = new THREE.Matrix3();
  const raycaster = new THREE.Raycaster();
  raycaster.params.Line = Object.assign({}, raycaster.params.Line || {}, { threshold: 0.06 });

  // 流光：預設關閉（只看靜態經絡線）；開啟後只在「選中的那一條」流動，速度慢、可暫停。
  const FLOW_SPEEDS = [
    { id: 'slow', label: '慢', mul: 0.32 },
    { id: 'mid', label: '中', mul: 0.55 },
    { id: 'fast', label: '快', mul: 1 }
  ];
  const flowOpts = { enabled: false, paused: false, speed: 'slow' };
  const standalone = !!(ctx.opts && ctx.opts.standalone);
  let flowState = { on: false, meta: null, paths: [], duration: 8, start: 0, t: 0, lastNow: 0, u: 0, code: null, forcedU: null };

  function stopFlow() {
    flowState.on = false;
    flowState.meta = null;
    flowState.paths = [];
    flowState.code = null;
    flowState.forcedU = null;
    flowGroup.visible = false;
    flowCaption.hidden = true;
    flowCaption.innerHTML = '';
    for (const s of flowHeads) s.visible = false;
    for (const trail of flowTrails) {
      for (const s of trail) s.visible = false;
    }
  }

  function buildFlowPaths(meridianId) {
    const codes = meridianFlowCodes(meridianId);
    if (codes.length < 2) return [];
    const idx = new Map(points.map((pt, i) => [pt.code, i]));
    let maxSide = 1;
    for (const c of codes) {
      const i = idx.get(c);
      if (i !== undefined) maxSide = Math.max(maxSide, points[i].pts.length);
    }
    const sides = [];
    for (let s = 0; s < maxSide; s++) {
      const pts = [];
      for (let k = 1; k < codes.length; k++) {
        const ia = idx.get(codes[k - 1]);
        const ib = idx.get(codes[k]);
        if (ia === undefined || ib === undefined) continue;
        const sa = Math.min(s, points[ia].pts.length - 1);
        const sb = Math.min(s, points[ib].pts.length - 1);
        const poly = pairPolyline(ia, sa, ib, sb);
        const start = pts.length ? 1 : 0;
        for (let j = start; j < poly.length; j++) {
          const q = poly[j];
          let code = null;
          if (!pts.length && j === start) code = codes[k - 1];
          if (j === poly.length - 1) code = codes[k];
          pts.push({ x: q[0], y: q[1], z: q[2], code });
        }
      }
      if (pts[0] && !pts[0].code) pts[0].code = codes[0];
      if (pts.length >= 2) sides.push(accumulateFlowPath(pts));
    }
    return sides;
  }

  function startFlow(meridianId) {
    if (!flowOpts.enabled || !active || !isTwelveMeridian(meridianId)) {
      stopFlow();
      return;
    }
    const meta = meridianFlowMeta(meridianId);
    const paths = buildFlowPaths(meridianId);
    if (!meta || !paths.length || paths[0].total <= 1e-6) {
      stopFlow();
      return;
    }
    const color = new THREE.Color(meta.color || '#ffe08a');
    flowHeadMat.color.copy(color).lerp(new THREE.Color(0xffffff), 0.55);
    for (const trail of flowTrails) {
      for (const s of trail) s.material.color.copy(color).lerp(new THREE.Color(0xffffff), 0.2);
    }
    flowState.on = true;
    flowState.meta = meta;
    flowState.paths = paths;
    flowState.duration = flowLoopDurationSec(paths[0].total);
    flowState.start = performance.now();
    flowState.t = 0;
    flowState.lastNow = 0;
    flowState.u = 0;
    flowState.code = meta.codes[0];
    flowState.forcedU = null;
    flowGroup.visible = true;
    paintFlow(performance.now(), true);
  }

  function distanceOfCode(path, code) {
    for (let i = 0; i < path.points.length; i++) {
      if (path.points[i].code === code) return path.dist[i];
    }
    return 0;
  }

  function flowDistanceNow(now) {
    const path = flowState.paths[0];
    if (!path) return 0;
    if (flowState.forcedU != null) return flowState.forcedU * path.total;
    const tSec = Math.max(0, flowState.t);
    if (sceneState && sceneState.reducedMotion && flowState.meta) {
      const n = flowState.meta.codes.length;
      if (!n) return 0;
      const i = Math.floor(tSec / 0.9) % n;
      return distanceOfCode(path, flowState.meta.codes[i]);
    }
    return flowDistanceAtTime(path.total, tSec, flowState.duration, FLOW_END_PAUSE_SEC);
  }

  function paintFlow(now, force) {
    if (!flowState.on || !active) return;
    const path0 = flowState.paths[0];
    if (!path0) return;
    const dist = flowDistanceNow(now);
    flowState.u = path0.total > 0 ? dist / path0.total : 0;
    const code = flowAcupointAt(path0, dist);
    const point = code ? points.find((pt) => pt.code === code) : null;
    if (code !== flowState.code || force) {
      flowState.code = code;
      flowCaption.innerHTML = flowCaptionHtml(flowState.meta, point, flowEsc);
      const info = bar.querySelector('[data-pt-2f-mer-info]');
      if (info) info.textContent = flowInfoText(flowState.meta, point);
    }
    model.updateMatrixWorld(true);
    let capX = 0;
    let capY = 0;
    let capBest = -1e9;
    const reduced = !!(sceneState && sceneState.reducedMotion);
    for (let si = 0; si < flowState.paths.length; si++) {
      const path = flowState.paths[si];
      const head = flowHeads[si];
      if (!head) continue;
      const d = path0.total > 1e-8 ? dist * (path.total / path0.total) : 0;
      const samp = sampleFlowPath(path, d);
      if (!samp) {
        head.visible = false;
        continue;
      }
      head.position.set(samp.x, samp.y, samp.z);
      head.visible = true;
      const trail = flowTrails[si];
      if (trail && !reduced) {
        const trailLen = Math.min(0.09, path.total * 0.14);
        for (let i = 0; i < trail.length; i++) {
          const td = d - trailLen * ((i + 1) / trail.length);
          const sp = td >= 0 ? sampleFlowPath(path, td) : null;
          if (!sp) {
            trail[i].visible = false;
            continue;
          }
          trail[i].position.set(sp.x, sp.y, sp.z);
          trail[i].material.opacity = 0.58 * (1 - i / trail.length);
          const sc = 0.034 * (1 - (i / trail.length) * 0.55);
          trail[i].scale.set(sc, sc, 1);
          trail[i].visible = true;
        }
      } else if (trail) {
        for (const s of trail) s.visible = false;
      }
      if (camera && canvas) {
        tmpW.set(samp.x, samp.y, samp.z).applyMatrix4(model.matrixWorld);
        tmpW.project(camera);
        if (Math.abs(tmpW.x) <= 1.15 && Math.abs(tmpW.y) <= 1.15 && tmpW.z >= -1 && tmpW.z <= 1) {
          const score = -tmpW.z;
          if (score > capBest) {
            capBest = score;
            const rect = canvas.getBoundingClientRect();
            capX = rect.left + ((tmpW.x + 1) / 2) * rect.width;
            capY = rect.top + ((1 - tmpW.y) / 2) * rect.height;
          }
        }
      }
    }
    if (capBest > -1e8 && stage) {
      const sr = stage.getBoundingClientRect();
      flowCaption.style.left = (capX - sr.left) + 'px';
      flowCaption.style.top = (capY - sr.top) + 'px';
      flowCaption.hidden = false;
    } else {
      flowCaption.hidden = true;
    }
    dirtyScene();
  }

  function getFlow() {
    if (!flowState.on || !flowState.meta) return null;
    return {
      meridianId: flowState.meta.id,
      u: flowState.u,
      code: flowState.code,
      duration: flowState.duration,
      name: flowState.meta.short,
      first: flowState.meta.codes[0],
      last: flowState.meta.codes[flowState.meta.codes.length - 1]
    };
  }

  function setFlowProgress(u) {
    if (!flowState.on) return null;
    if (u == null || Number.isNaN(Number(u))) flowState.forcedU = null;
    else flowState.forcedU = Math.max(0, Math.min(1, Number(u)));
    paintFlow(performance.now(), true);
    return getFlow();
  }

  function instFacesCamera(ii, bodyYawOverride) {
    const it = inst[ii];
    if (bodyYawOverride != null) {
      const saved = body.rotation.y;
      body.rotation.y = bodyYawOverride;
      body.updateMatrixWorld(true);
      const r = instFacesCamera(ii);
      body.rotation.y = saved;
      body.updateMatrixWorld(true);
      return r;
    }
    model.updateMatrixWorld(true);
    tmpW.copy(it.p).applyMatrix4(model.matrixWorld);
    nm.getNormalMatrix(model.matrixWorld);
    tmpN.copy(it.n).applyMatrix3(nm).normalize();
    tmpC.copy(camera.position).sub(tmpW).normalize();
    return tmpN.dot(tmpC) > 0.12;
  }

  function startTurn(toFacing) {
    if (standalone) {
      // 攝影棚模式：模特不轉身，改由鏡頭繞著她轉（可 360°）。
      if (typeof ctx.setView === 'function') ctx.setView(toFacing ? 'back' : 'front');
      return;
    }
    if (toFacing === facing) return;
    facing = toFacing;
    const to = facing ? Math.PI : 0;
    if (sceneState.reducedMotion) {
      body.rotation.y = to;
      turn = { from: to, to, start: 0 };
      dirtyScene();
      return;
    }
    turn = { from: body.rotation.y, to, start: performance.now() };
    dirtyScene();
  }

  function instVisible(ii) {
    const p = points[inst[ii].pi];
    if (searchOrder && searchOrder.indexOf(inst[ii].pi) < 0) return false;
    if (mode === 'region') return regionSet.has(p.code);
    return !meridian || p.meridianId === meridian;
  }

  function visibleOrder() {
    return searchOrder || order;
  }

  function rebuildSearchOrder() {
    if (!searchQuery) {
      searchOrder = null;
      return;
    }
    searchOrder = order.filter((pi) => pointMatchesQuery(points[pi], searchQuery));
  }

  function setSearchQuery(q) {
    searchQuery = String(q == null ? '' : q).trim();
    rebuildSearchOrder();
    rebuildDots();
    const mer = meridian ? acupointMeridian(meridian) : null;
    dotMat.size = (isNight ? 0.045 : 0.042) * ((filterBoost() || searchOrder) ? 1.35 : 1);
    if (searchOrder) dotMat.color.set(0xffe08a);
    else if (mer) dotMat.color.set(mer.color).lerp(new THREE.Color(0xffffff), 0.2);
    else dotMat.color.set(0xffffff);
    dirtyScene();
    return listPointsPublic();
  }

  function listPointsPublic() {
    return visibleOrder().map((pi) => ({
      code: points[pi].code,
      name: points[pi].name,
      meridianId: points[pi].meridianId,
      zhuyin: points[pi].zhuyin
    }));
  }

  let panelExpanded = false;

  function openMenu(on) {
    const btn = bar.querySelector('[data-pt-2f-drop]');
    const menu = bar.querySelector('[data-pt-2f-menu]');
    if (!btn || !menu) return;
    if (on) menu.removeAttribute('hidden');
    else menu.setAttribute('hidden', '');
    btn.setAttribute('aria-expanded', on ? 'true' : 'false');
  }

  function setPanelExpanded(on) {
    panelExpanded = !!on;
    bar.classList.toggle('is-expanded', panelExpanded);
    const compact = bar.querySelector('[data-pt-2f-mer-compact]');
    if (compact) compact.setAttribute('aria-expanded', panelExpanded ? 'true' : 'false');
    if (!panelExpanded) openMenu(false);
  }

  let regionSet = new Set();

  function filterBoost() {
    return !!(meridian || mode === 'region');
  }

  function frameCurrent() {
    if (typeof ctx.frameAcupoints !== 'function') return;
    if (mode !== 'region' || !order.length) {
      // 獨立頁切經絡時由 setView 負責全身取景；這裡再呼叫會蓋掉背面等視角。
      if (standalone) return;
      ctx.frameAcupoints(null);
      return;
    }
    let minY = Infinity;
    let maxY = -Infinity;
    let sum = 0;
    let n = 0;
    for (const pi of order) {
      for (const v of points[pi].pts) {
        minY = Math.min(minY, v[1]);
        maxY = Math.max(maxY, v[1]);
        sum += v[1];
        n++;
      }
    }
    if (!n) {
      ctx.frameAcupoints(null);
      return;
    }
    ctx.frameAcupoints({ midY: sum / n, span: maxY - minY, facingBack: regionDefaultFacingBack(region) });
  }

  function paintFilter() {
    const selected = mode === 'region' ? (region || ACUPOINT_REGIONS[0].id) : (meridian || '');
    const isMer = mode !== 'region';
    const menuFits = !!(
      bar.querySelector('[data-pt-2f-menu]') &&
      (isMer ? bar.querySelector('[data-pt-2f-opt=""]') : bar.querySelector('[data-pt-2f-opt="head-neck"]') && !bar.querySelector('[data-pt-2f-opt=""]'))
    );
    if (!menuFits) bar.innerHTML = acuFilterHtml(mode, selected);
    else {
      for (const btn of bar.querySelectorAll('[data-pt-2f-mode]')) {
        const merBtn = btn.getAttribute('data-pt-2f-mode') === 'meridian';
        btn.setAttribute('aria-pressed', merBtn === isMer ? 'true' : 'false');
      }
      const drop = bar.querySelector('[data-pt-2f-drop]');
      const dropLabel = bar.querySelector('[data-pt-2f-drop-label]');
      const opt = bar.querySelector('[data-pt-2f-opt="' + selected + '"]');
      if (dropLabel && opt) dropLabel.textContent = opt.textContent;
      if (drop) {
        drop.setAttribute('aria-label', isMer ? '選經絡' : '選區域');
        drop.setAttribute('aria-expanded', 'false');
      }
      for (const el of bar.querySelectorAll('[data-pt-2f-opt]')) {
        el.setAttribute('aria-selected', el.getAttribute('data-pt-2f-opt') === selected ? 'true' : 'false');
      }
      openMenu(false);
    }
    const compact = bar.querySelector('[data-pt-2f-mer-compact]');
    const compactLabel = bar.querySelector('[data-pt-2f-mer-compact-label]');
    const compactText = acuFilterCompactLabel(mode, selected);
    if (compactLabel) compactLabel.textContent = compactText;
    if (compact) {
      compact.setAttribute('aria-label', compactText + '，點一下展開篩選');
      compact.setAttribute('aria-expanded', panelExpanded ? 'true' : 'false');
    }
    bar.classList.toggle('is-expanded', panelExpanded);
    const info = bar.querySelector('[data-pt-2f-mer-info]');
    if (!info) return;
    if (mode === 'region') info.textContent = regionInfoText(region);
    else if (flowState.on && flowState.meta) {
      const point = flowState.code ? points.find((pt) => pt.code === flowState.code) : null;
      info.textContent = flowInfoText(flowState.meta, point);
    } else {
      const mer = meridian ? acupointMeridian(meridian) : null;
      info.textContent = mer ? mer.name + '・' + mer.direction + '・' + order.length + ' 穴' : '';
    }
  }

  function rebuildDots() {
    const arr = [];
    for (let i = 0; i < inst.length; i++) {
      if (!instVisible(i)) continue;
      const it = inst[i];
      arr.push(it.p.x + it.n.x * ACUPOINT_DOT_OFFSET, it.p.y + it.n.y * ACUPOINT_DOT_OFFSET, it.p.z + it.n.z * ACUPOINT_DOT_OFFSET);
    }
    dotGeo.setAttribute('position', new THREE.Float32BufferAttribute(arr, 3));
    dotGeo.computeBoundingSphere();
  }

  const filterListeners = [];
  function notifyFilterChange() {
    const snapshot = { mode, meridian, region };
    for (const cb of filterListeners) {
      try { cb(snapshot); } catch (err) {
        if (typeof console !== 'undefined') console.warn('[2F] onFilterChange', err);
      }
    }
  }
  function onFilterChange(cb) {
    if (typeof cb !== 'function') return function () {};
    filterListeners.push(cb);
    return function () {
      const i = filterListeners.indexOf(cb);
      if (i >= 0) filterListeners.splice(i, 1);
    };
  }

  function setFilter(nextMode, nextId) {
    const next = nextMode === 'region' ? 'region' : 'meridian';
    let m = null;
    let nextRegion = null;
    let nextMeridian = null;
    if (next === 'region') {
      const r = ACUPOINT_REGIONS.find((x) => x.id === nextId) || ACUPOINT_REGIONS[0];
      nextRegion = r.id;
    } else {
      m = nextId ? acupointMeridian(nextId) : null;
      nextMeridian = m ? m.id : null;
    }
    const action = acuFilterGeomAction(
      { mode, meridian, region },
      { mode: next, meridian: nextMeridian, region: nextRegion }
    );
    openMenu(false);
    if (action === 'noop') return;
    previewId = null;
    mode = next;
    if (mode === 'region') {
      const r = ACUPOINT_REGIONS.find((x) => x.id === nextRegion) || ACUPOINT_REGIONS[0];
      region = r.id;
      regionSet = new Set(regionCodes(r));
      meridian = null;
      order = regionOrder(points, r.id);
    } else {
      region = null;
      regionSet = new Set();
      meridian = nextMeridian;
      order = m ? meridianOrder(points, m.id) : points.map((_, i) => i);
    }
    closeCard();
    rebuildDots();
    if (action === 'lines-and-dots') {
      const nextLine = getLineGeometry(meridian);
      if (lines.geometry !== nextLine) lines.geometry = nextLine;
      lineMat.color.set(m ? m.color : 0xffcf6a);
      const nextTube = m ? getTubeGeometry(m.id) : emptyTubeGeo;
      if (tubes.geometry !== nextTube) tubes.geometry = nextTube;
      tubeMat.color.set(m ? m.color : 0xffcf6a);
    }
    const showPath = mode === 'meridian' && !!m && active;
    tubes.visible = showPath;
    lines.visible = mode === 'meridian' && !m && active;
    dotMat.color.set(0xffffff);
    if (m) dotMat.color.set(m.color).lerp(new THREE.Color(0xffffff), 0.2);
    applyLineLook();
    dotMat.size = (isNight ? 0.045 : 0.042) * (filterBoost() ? 1.35 : 1);
    paintFilter();
    rebuildSearchOrder();
    if (mode === 'region') {
      // 獨立頁的區域推近（含正／背面）由 frameCurrent → frameAcupoints 一次補間完成。
      if (!standalone) startTurn(regionDefaultFacingBack(region) ? 1 : 0);
    } else if (m && order.length) {
      // 穴位大多在背面（膀胱經、督脈）就轉身。
      let nz = 0;
      for (const pi of order) nz += points[pi].pts[0][5];
      startTurn(nz / order.length > 0.25 ? 1 : 0);
    } else {
      startTurn(0);
    }
    frameCurrent();
    dirtyScene();
    notifyFilterChange();
    if (mode === 'meridian' && isTwelveMeridian(meridian) && active) startFlow(meridian);
    else stopFlow();
  }

  function setMeridian(id) {
    setFilter('meridian', id);
  }

  function select(ii) {
    if (ii < 0 || ii >= inst.length) return;
    selected = ii;
    const it = inst[ii];
    ring.position.copy(it.p).addScaledVector(it.n, ACUPOINT_DOT_OFFSET * 1.5);
    ring.visible = true;
    if (standalone) {
      focusInst(ii);
    } else {
      const target = facing ? 0 : Math.PI;
      if (!instFacesCamera(ii) && instFacesCamera(ii, target)) startTurn(facing ? 0 : 1);
    }
    const seq = visibleOrder();
    const at = seq.indexOf(it.pi);
    card.innerHTML = acupointCardHtml(acupointCardModelWithRegion(points[it.pi]), at < 0 ? it.pi : at, at < 0 ? points.length : seq.length);
    card.hidden = false;
  }

  /** 鏡頭轉到某穴位（腳底穴位會轉到下方）。 */
  function focusInst(ii) {
    if (typeof ctx.focusPoint !== 'function') return;
    const it = inst[ii];
    model.updateMatrixWorld(true);
    const pos = it.p.clone().applyMatrix4(model.matrixWorld);
    nm.getNormalMatrix(model.matrixWorld);
    const nrm = it.n.clone().applyMatrix3(nm).normalize();
    ctx.focusPoint(pos, nrm);
  }

  function bestInstForPoint(pi) {
    let first = -1;
    for (let i = 0; i < inst.length; i++) {
      if (inst[i].pi !== pi || !instVisible(i)) continue;
      if (first < 0) first = i;
      if (instFacesCamera(i)) return i;
    }
    return first;
  }

  function step(dir) {
    const seq = visibleOrder();
    if (!seq.length) return;
    const cur = selected >= 0 ? seq.indexOf(inst[selected].pi) : -1;
    const k = stepIndex(cur, dir, seq.length);
    if (k < 0) return;
    select(bestInstForPoint(seq[k]));
  }

  function closeCard() {
    selected = -1;
    ring.visible = false;
    card.hidden = true;
  }

  const ndc = new THREE.Vector3();
  const ptr = new THREE.Vector2();
  function pick(clientX, clientY) {
    if (!active) return null;
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return null;
    camera.updateMatrixWorld(true);
    model.updateMatrixWorld(true);
    const coarse = !!(win.matchMedia && win.matchMedia('(pointer: coarse)').matches);
    const radius = coarse ? 30 : 13;
    ptr.set(((clientX - rect.left) / rect.width) * 2 - 1, -((clientY - rect.top) / rect.height) * 2 + 1);
    raycaster.setFromCamera(ptr, camera);
    const bodyHits = raycaster.intersectObjects(skinMeshes.length ? skinMeshes : [model], true);
    const bodyDist = bodyHits.length ? bodyHits[0].distance : Infinity;
    let best = -1;
    let bestD = radius;
    for (let i = 0; i < inst.length; i++) {
      if (!instVisible(i) || !instFacesCamera(i)) continue;
      ndc.copy(tmpW).project(camera);
      const sx = rect.left + ((ndc.x + 1) / 2) * rect.width;
      const sy = rect.top + ((1 - ndc.y) / 2) * rect.height;
      const d = Math.hypot(sx - clientX, sy - clientY);
      if (d < bestD) {
        bestD = d;
        best = i;
      }
    }
    if (best >= 0) return '2f:acu:' + best;
    if (bodyDist < Infinity) return '2f:girl';
    const anyHit = raycaster.intersectObject(model, true);
    return anyHit.length ? '2f:girl' : null;
  }

  const pickLineCache = new Map();
  function getPickLine(meridianId) {
    let mesh = pickLineCache.get(meridianId);
    if (mesh) return mesh;
    const mat = new THREE.LineBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0,
      depthWrite: false,
      depthTest: false
    });
    mesh = new THREE.LineSegments(getLineGeometry(meridianId), mat);
    mesh.visible = true;
    mesh.frustumCulled = false;
    mesh.raycast = THREE.LineSegments.prototype.raycast;
    model.add(mesh);
    pickLineCache.set(meridianId, mesh);
    return mesh;
  }

  function applyFilterGeom() {
    const m = meridian ? acupointMeridian(meridian) : null;
    const nextLine = getLineGeometry(meridian);
    if (lines.geometry !== nextLine) lines.geometry = nextLine;
    lineMat.color.set(m ? m.color : 0xffcf6a);
    const nextTube = m ? getTubeGeometry(m.id) : emptyTubeGeo;
    if (tubes.geometry !== nextTube) tubes.geometry = nextTube;
    tubeMat.color.set(m ? m.color : 0xffcf6a);
    tubes.visible = active && mode === 'meridian' && !!m;
    lines.visible = active && mode === 'meridian' && !m;
    applyLineLook();
  }

  function previewMeridian(id) {
    const m = id ? acupointMeridian(id) : null;
    const next = m ? m.id : null;
    if (previewId === next) return;
    previewId = next;
    if (previewId) {
      const nextLine = getLineGeometry(previewId);
      if (lines.geometry !== nextLine) lines.geometry = nextLine;
      lines.visible = !!active;
      lineMat.color.set(m.color);
      lineMat.opacity = 0.98;
      const nextTube = getTubeGeometry(previewId);
      if (tubes.geometry !== nextTube) tubes.geometry = nextTube;
      tubes.visible = !!active;
      tubeMat.color.set(m.color);
    } else {
      applyFilterGeom();
    }
    dirtyScene();
  }

  function pickMeridian(clientX, clientY) {
    if (!active) return null;
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return null;
    camera.updateMatrixWorld(true);
    model.updateMatrixWorld(true);
    ptr.set(((clientX - rect.left) / rect.width) * 2 - 1, -((clientY - rect.top) / rect.height) * 2 + 1);
    raycaster.setFromCamera(ptr, camera);
    let best = null;
    let bestD = Infinity;
    for (const mer of ACUPOINT_MERIDIANS) {
      const mesh = getPickLine(mer.id);
      const hits = raycaster.intersectObject(mesh, false);
      if (hits.length && hits[0].distance < bestD) {
        bestD = hits[0].distance;
        best = mer.id;
      }
    }
    return best;
  }

  function previewFromPointer(clientX, clientY) {
    const role = pick(clientX, clientY);
    if (role && /^2f:acu:/.test(role)) {
      previewMeridian(null);
      return null;
    }
    const id = pickMeridian(clientX, clientY);
    previewMeridian(id);
    return id;
  }

  function activate(role) {
    if (role === '2f:girl') {
      if (!standalone) startTurn(facing ? 0 : 1);
      return;
    }
    const m = /^2f:acu:(\d+)$/.exec(role || '');
    if (m) select(Number(m[1]));
  }

  function applyPeriod(period) {
    const night = period === 'night';
    const glow = night ? 0.42 : period === 'sunset' ? 0.18 : 0.08;
    for (const m of toonMats) m.emissiveIntensity = m.userData.hair ? glow * 0.25 : glow;
    // 夜間 toon 約 0.42；Physical 沒有 IBL，身體要再拉高才趕得上 r5 近乎平塗的白皙底。
    for (const m of skinMats) m.emissiveIntensity = night ? (coarse ? 0.5 : 0.55) : (coarse ? 0.1 : 0.12);
    if (rimLight) rimLight.intensity = night ? 0.58 : 0.62;
    if (fillLight) fillLight.intensity = night ? 0.48 : 0.28;
    dotMat.size = (night ? 0.045 : 0.042) * (filterBoost() ? 1.35 : 1);
    isNight = night;
    applyLineLook();
    dirtyScene();
  }

  let isNight = false;
  function applyLineLook() {
    lineMat.opacity = meridian ? 0.95 : isNight ? 0.5 : 0.4;
  }

  function setActive(on) {
    active = !!on;
    dots.visible = active;
    lines.visible = active && mode === 'meridian' && !meridian;
    tubes.visible = active && mode === 'meridian' && !!meridian;
    bar.hidden = !active;
    if (!active) {
      openMenu(false);
      setPanelExpanded(false);
      closeCard();
      stopFlow();
      if (typeof ctx.frameAcupoints === 'function') ctx.frameAcupoints(null);
    } else {
      frameCurrent();
      if (mode === 'meridian' && isTwelveMeridian(meridian)) startFlow(meridian);
    }
  }

  function tick(now, elapsed) {
    if (camera && camera.position && updateHairFade(camera.position)) dirtyScene();
    if (turn.start) {
      const k = Math.min(1, (now - turn.start) / GIRL_TURN_MS);
      const e = k < 0.5 ? 2 * k * k : 1 - Math.pow(-2 * k + 2, 2) / 2;
      body.rotation.y = turn.from + (turn.to - turn.from) * e;
      if (k >= 1) turn.start = 0;
    }
    if (ring.visible) {
      const s = sceneState.reducedMotion ? 0.06 : 0.055 + Math.sin(elapsed * 5) * 0.012;
      ring.scale.set(s, s, 1);
    }
    if (flowState.on) {
      const n = now || performance.now();
      const dt = flowState.lastNow ? Math.min(0.1, Math.max(0, (n - flowState.lastNow) / 1000)) : 0;
      flowState.lastNow = n;
      if (!flowOpts.paused) {
        const sp = FLOW_SPEEDS.find((x) => x.id === flowOpts.speed) || FLOW_SPEEDS[0];
        flowState.t += dt * sp.mul;
      }
      paintFlow(n, false);
    }
  }

  function applyFlowOptions() {
    if (flowOpts.enabled && mode === 'meridian' && isTwelveMeridian(meridian) && active) {
      if (!flowState.on) startFlow(meridian);
    } else {
      stopFlow();
    }
    dirtyScene();
  }
  function setFlowEnabled(on) { flowOpts.enabled = !!on; applyFlowOptions(); return { ...flowOpts }; }
  function setFlowPaused(p) { flowOpts.paused = !!p; return { ...flowOpts }; }
  function setFlowSpeed(id) {
    if (FLOW_SPEEDS.some((x) => x.id === id)) flowOpts.speed = id;
    return { ...flowOpts };
  }
  function getFlowOptions() { return { ...flowOpts, speeds: FLOW_SPEEDS.map((x) => ({ id: x.id, label: x.label })) }; }

  /** 測試／截圖用：某穴（面向鏡頭那一側）在畫面上的位置。 */
  function screenPosOf(code) {
    const pi = points.findIndex((p) => p.code === code);
    if (pi < 0) return null;
    const ii = bestInstForPoint(pi);
    if (ii < 0 || !instFacesCamera(ii)) return null;
    const rect = canvas.getBoundingClientRect();
    ndc.copy(tmpW).project(camera);
    return { x: rect.left + ((ndc.x + 1) / 2) * rect.width, y: rect.top + ((1 - ndc.y) / 2) * rect.height, inst: ii };
  }


  return {
    body,
    points,
    screenPosOf,
    instances: inst,
    pick,
    activate,
    applyPeriod,
    setActive,
    tick,
    closeCard,
    select,
    step,
    listPoints() { return listPointsPublic(); },
    setSearchQuery,
    getSearchQuery: () => searchQuery,
    previewMeridian,
    previewFromPointer,
    pickMeridian,
    selectCode(code) {
      const pi = points.findIndex((p) => p.code === code);
      if (pi < 0) return false;
      const ii = bestInstForPoint(pi);
      if (ii < 0) return false;
      select(ii);
      return true;
    },
    getSelectedCode() { return selected >= 0 ? points[inst[selected].pi].code : null; },
    setFlowEnabled,
    setFlowPaused,
    setFlowSpeed,
    getFlowOptions,
    setMeridian,
    setFilter,
    onFilterChange,
    getMeridian: () => meridian,
    getFilter: () => ({ mode, meridian, region }),
    openMenu,
    turnTo: startTurn,
    setMeridianSwim,
    getMeridianSwim,
    getFlow,
    setFlowProgress,
    whenLinesReady() { return linesReady; },
    getLoadMarks() { return { ...loadMarks }; },
    getFeetCenter() { return { ...feetCenter }; },
    model
  };
}
