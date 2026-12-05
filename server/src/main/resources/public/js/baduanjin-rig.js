// 八段錦示範：#1299 起改用經絡頁同一份 MakeHuman 骨架模特（meridian-mh-v1.glb），
// 語意關節角由 meridian-rig-model.js 轉成真骨骼旋轉；經絡線由穴位資料沿皮膚取樣，並以蒙皮權重黏在身上跟著動。
// MERIDIAN_CHAINS 保留為各經顏色與舊人偶的骨骼段資料（測試與無 WebGL 時參考）。
import { MERIDIAN_NAMES } from './baduanjin-data.js';
import { GLTFLoader } from './vendor/GLTFLoader.js';
import { ACUPOINT_DEFAULT_CODES, acupointsByCodes, acupointMeridianPairs, keepPolylineOnSide } from './private-team-2f-acupoints.js';
import { buildBvhFromTriangles, raycastBvh, trianglesFromSkinMeshes } from './private-team-2f-skin-bvh.js';
import { createRetarget, createSkinAnchors, centerModelOnFeet } from './meridian-rig-model.js';
import { MERIDIAN_GIRL_URL, isMeridianSkinMaterial, hairFadeForFacing } from './private-team-2f-girl.js';
import { studioPaletteFor } from './meridian-theme.js';

const D2R = Math.PI / 180;

// 經絡線：每點 [骨骼, x, y, z]（骨骼局部座標，左側為準，右側 x 取負）。人偶面向 +Z，左側＝+X。
export const MERIDIAN_CHAINS = {
  tripleBurner: { color: 0xffb84d, side: true, pts: [['hand', 0.012, -0.085, -0.02], ['hand', 0.014, 0, -0.022], ['forearm', 0.02, -0.12, -0.03], ['forearm', 0.025, 0, -0.03], ['arm', 0.032, -0.14, -0.03], ['arm', 0.04, 0, -0.015], ['chest', 0.1, 0.17, -0.02], ['head', 0.088, 0, -0.01]] },
  largeIntestine: { color: 0xffe066, side: true, pts: [['hand', 0.005, -0.09, 0.02], ['hand', 0.012, 0, 0.022], ['forearm', 0.022, -0.12, 0.03], ['forearm', 0.03, 0, 0.03], ['arm', 0.036, -0.14, 0.032], ['arm', 0.04, 0, 0.03], ['chest', 0.07, 0.19, 0.04], ['head', 0.03, -0.03, 0.09]] },
  lung: { color: 0xe8f1ff, side: true, pts: [['hand', -0.005, -0.07, 0.026], ['forearm', 0.01, -0.12, 0.036], ['forearm', 0.01, 0, 0.034], ['arm', 0.014, -0.14, 0.038], ['arm', 0.02, 0, 0.042], ['chest', 0.1, 0.1, 0.1]] },
  pericardium: { color: 0xff8fb3, side: true, pts: [['hand', 0, -0.08, 0.026], ['forearm', 0, -0.12, 0.036], ['forearm', 0, 0, 0.034], ['arm', 0, -0.14, 0.038], ['arm', 0.005, 0, 0.042], ['chest', 0.09, 0.08, 0.11]] },
  heart: { color: 0xff6b6b, side: true, pts: [['hand', -0.012, -0.05, 0.01], ['forearm', -0.016, -0.12, 0.0], ['forearm', -0.02, 0, -0.005], ['arm', -0.022, -0.14, 0.0], ['arm', -0.015, 0, 0.0], ['chest', 0.12, 0.06, 0.04]] },
  smallIntestine: { color: 0xff9a5c, side: true, pts: [['hand', -0.012, -0.08, -0.015], ['forearm', -0.018, -0.12, -0.03], ['forearm', -0.02, 0, -0.034], ['arm', -0.02, -0.14, -0.034], ['arm', -0.01, 0, -0.03], ['chest', 0.1, 0.12, -0.1], ['head', 0.06, 0, 0.05]] },
  stomach: { color: 0xf4d35e, side: true, pts: [['head', 0.03, -0.045, 0.09], ['neck', 0.03, 0, 0.05], ['chest', 0.09, 0.14, 0.1], ['chest', 0.09, -0.08, 0.11], ['pelvis', 0.09, 0.05, 0.12], ['thigh', 0.08, -0.2, 0.075], ['shin', 0.06, 0, 0.065], ['shin', 0.05, -0.2, 0.055], ['foot', 0.04, 0, 0.11]] },
  spleen: { color: 0xd9a441, side: true, pts: [['foot', 0.025, 0, 0.06], ['shin', 0.035, -0.2, 0.0], ['shin', 0.04, 0, 0.0], ['thigh', 0.055, -0.2, 0.055], ['pelvis', 0.06, 0.06, 0.12], ['chest', 0.14, 0.0, 0.07]] },
  bladder: { color: 0x59b6ff, side: true, pts: [['head', 0.03, 0.05, -0.085], ['neck', 0.03, 0, -0.06], ['chest', 0.05, 0.12, -0.105], ['chest', 0.05, -0.1, -0.1], ['pelvis', 0.055, 0.0, -0.115], ['thigh', 0.06, -0.2, -0.075], ['shin', 0.045, 0, -0.065], ['shin', 0.04, -0.2, -0.06], ['foot', 0.06, 0, 0.0]] },
  kidney: { color: 0x7a8cff, side: true, pts: [['foot', 0.02, 0, 0.04], ['shin', 0.03, -0.2, -0.02], ['thigh', 0.04, -0.2, -0.02], ['pelvis', 0.035, 0.08, 0.1], ['chest', 0.05, 0.0, 0.105]] },
  gallbladder: { color: 0x6ee7a8, side: true, pts: [['head', 0.092, 0.03, 0.0], ['neck', 0.075, 0, 0.0], ['chest', 0.17, 0.05, 0.0], ['pelvis', 0.165, 0.0, 0.0], ['thigh', 0.095, -0.2, 0.0], ['shin', 0.065, -0.2, 0.0], ['foot', 0.055, 0, 0.04]] },
  liver: { color: 0x58d68d, side: true, pts: [['foot', 0.03, 0, 0.09], ['shin', 0.035, -0.2, 0.02], ['thigh', 0.05, -0.2, 0.03], ['pelvis', 0.05, 0.07, 0.115], ['chest', 0.15, -0.02, 0.05]] },
  du: { color: 0xffd166, side: false, pts: [['pelvis', 0, -0.03, -0.1], ['pelvis', 0, 0.1, -0.105], ['chest', 0, -0.05, -0.105], ['chest', 0, 0.12, -0.105], ['neck', 0, 0.02, -0.065], ['head', 0, 0.02, -0.095], ['head', 0, 0.1, 0.0]] },
  ren: { color: 0xff9ecf, side: false, pts: [['pelvis', 0, -0.03, 0.09], ['pelvis', 0, 0.1, 0.12], ['chest', 0, -0.05, 0.125], ['chest', 0, 0.12, 0.115], ['neck', 0, 0.0, 0.065], ['head', 0, -0.07, 0.075]] }
};

export function chainKeys() { return Object.keys(MERIDIAN_CHAINS); }


/** 八段錦經絡鍵 → 穴位資料的經絡代號。 */
export const CHAIN_TO_ACU = Object.freeze({
  lung: 'LU', largeIntestine: 'LI', stomach: 'ST', spleen: 'SP', heart: 'HT', smallIntestine: 'SI',
  bladder: 'BL', kidney: 'KI', pericardium: 'PC', tripleBurner: 'TE', gallbladder: 'GB', liver: 'LR', du: 'GV', ren: 'CV'
});

const LINE_LIFT = 0.006;
const LINE_SPACING = 0.02;

export async function createRig(THREE, opts = {}) {
  const url = opts.url || MERIDIAN_GIRL_URL;
  const gltf = await new GLTFLoader().loadAsync(url);
  const root = new THREE.Group();
  root.name = 'baduanjinRoot';
  // rigRoot：面向 +Z、左側 +X（與原人偶相同的語意座標）。
  const rigRoot = new THREE.Group();
  root.add(rigRoot);
  const model = gltf.scene; // 原檔面向 -Z
  model.rotation.y = Math.PI;
  rigRoot.add(model);

  const skinMeshes = [];
  const hairMats = [];
  model.traverse((o) => {
    if (!o.isMesh) return;
    const src = o.material;
    const isSkin = isMeridianSkinMaterial(src.name);
    const isHair = /long01|bun01/.test(src.name);
    const isPin = /hairpin/.test(src.name);
    const m = new THREE.MeshStandardMaterial({
      map: src.map,
      color: isHair ? 0x6a5a52 : (src.color ? src.color.clone() : 0xffffff),
      roughness: isSkin ? 0.6 : (isHair ? 0.55 : (isPin ? 0.35 : 0.8)),
      metalness: isPin && /ring/.test(src.name) ? 0.6 : 0,
      alphaTest: src.map && /long01|bun01|eyebrow|eyelash/.test(src.name) ? 0.4 : 0,
      side: src.side,
      emissive: isPin ? 0x000000 : 0xffffff,
      emissiveMap: isPin ? null : src.map,
      emissiveIntensity: isHair ? 0.02 : (isPin ? 0 : 0.06)
    });
    m.name = src.name;
    // 包頭不再遮背，不放進 hairMats，updateHairFade 會變成 no-op。
    o.material = m;
    src.dispose();
    o.frustumCulled = false;
    if (o.isSkinnedMesh && (isSkin || /sportsuit|CLOTH/.test(src.name))) skinMeshes.push(o);
  });
  // 只在載入時置中一次：雙腳中點對齊圓台中心，腳底貼地；播放動作時不重算以免漂移。
  root.updateMatrixWorld(true);
  centerModelOnFeet(THREE, model, rigRoot);

  const retarget = createRetarget(THREE, rigRoot);
  const bones = retarget.bones;

  // 地面標記
  const floor = new THREE.Mesh(new THREE.CircleGeometry(0.75, 48), new THREE.MeshStandardMaterial({ color: 0x2a3550, roughness: 0.95, transparent: true, opacity: 0.55 }));
  floor.rotation.x = -Math.PI / 2;
  root.add(floor);
  const ring = new THREE.Mesh(new THREE.RingGeometry(0.72, 0.75, 64), new THREE.MeshBasicMaterial({ color: 0x9fb4de, transparent: true, opacity: 0.6 }));
  ring.rotation.x = -Math.PI / 2;
  ring.position.y = 0.002;
  root.add(ring);

  // ---- 經絡線：穴位（model 座標）→ 沿皮膚取樣 → 蒙皮錨點
  model.updateMatrixWorld(true);
  const bvh = buildBvhFromTriangles(trianglesFromSkinMeshes(skinMeshes, model));
  const points = acupointsByCodes(ACUPOINT_DEFAULT_CODES);
  function snap(p, n) {
    const L = Math.hypot(n[0], n[1], n[2]) || 1;
    const nx = n[0] / L, ny = n[1] / L, nz = n[2] / L;
    let b = p;
    for (const st of [0.05, 0.1, 0.2]) {
      const hit = raycastBvh(bvh, p[0] + nx * st, p[1] + ny * st, p[2] + nz * st, -nx, -ny, -nz, 0, st + 0.12);
      if (hit && Math.hypot(hit.x - p[0], hit.y - p[1], hit.z - p[2]) <= 0.07) { b = [hit.x, hit.y, hit.z]; break; }
    }
    return [b[0] + nx * LINE_LIFT, b[1] + ny * LINE_LIFT, b[2] + nz * LINE_LIFT];
  }
  function polyline(A, B) {
    const d = Math.hypot(B[0] - A[0], B[1] - A[1], B[2] - A[2]);
    const k = Math.max(1, Math.ceil(d / LINE_SPACING));
    const out = [];
    for (let i = 0; i <= k; i++) {
      const t = i / k;
      const p = [A[0] + (B[0] - A[0]) * t, A[1] + (B[1] - A[1]) * t, A[2] + (B[2] - A[2]) * t];
      const n = [A[3] + (B[3] - A[3]) * t, A[4] + (B[4] - A[4]) * t, A[5] + (B[5] - A[5]) * t];
      const q = i === 0 || i === k ? [p[0] + n[0] * LINE_LIFT, p[1] + n[1] * LINE_LIFT, p[2] + n[2] * LINE_LIFT] : snap(p, n);
      q.n = n;
      out.push(q);
    }
    // 左右兩側各自一條，取樣點不准跑到另一側（不橋接左右）
    const kept = keepPolylineOnSide(out.map((q) => [q[0], q[1], q[2]]), A, B);
    kept.forEach((q, i) => { if (q !== out[i]) { q.n = out[i].n; out[i] = q; } });
    return out;
  }
  const meridianGroup = new THREE.Group();
  model.add(meridianGroup);
  const lines = [];
  for (const key of Object.keys(MERIDIAN_CHAINS)) {
    const acu = CHAIN_TO_ACU[key];
    const color = MERIDIAN_CHAINS[key].color;
    const segs = [];
    const flowPath = [];
    let flowDone = false;
    for (const [pa, sa, pb, sb] of acupointMeridianPairs(points, acu)) {
      const A = points[pa].pts[Math.min(sa, points[pa].pts.length - 1)];
      const B = points[pb].pts[Math.min(sb, points[pb].pts.length - 1)];
      const poly = polyline(A, B);
      for (let i = 1; i < poly.length; i++) segs.push(poly[i - 1], poly[i]);
      // 流光只走第一條連續路徑（左側）；遇到分支（例如膀胱經第二側線）就停，免得亮點穿越身體跳回背部
      if (sa === 0 && !flowDone) {
        const last = flowPath[flowPath.length - 1];
        if (last && Math.hypot(last[0] - poly[0][0], last[1] - poly[0][1], last[2] - poly[0][2]) > 0.03) flowDone = true;
        else for (const p of poly) flowPath.push(p);
      }
    }
    const acuPts = [];
    for (const p of points) {
      if (p.meridianId !== acu) continue;
      for (const v of p.pts) { const q = [v[0] + v[3] * LINE_LIFT, v[1] + v[4] * LINE_LIFT, v[2] + v[5] * LINE_LIFT]; q.n = [v[3], v[4], v[5]]; acuPts.push(q); }
    }
    if (!segs.length) continue;
    const all = segs.concat(acuPts, flowPath);
    const flat = new Float32Array(all.length * 3);
    const nrm = new Float32Array(all.length * 3);
    all.forEach((p, i) => {
      flat[i * 3] = p[0]; flat[i * 3 + 1] = p[1]; flat[i * 3 + 2] = p[2];
      if (p.n) { nrm[i * 3] = p.n[0]; nrm[i * 3 + 1] = p.n[1]; nrm[i * 3 + 2] = p.n[2]; }
    });
    const anchors = createSkinAnchors(THREE, model, skinMeshes, flat, nrm);
    const live = new Float32Array(flat.length);
    const lineGeo = new THREE.BufferGeometry();
    lineGeo.setAttribute('position', new THREE.BufferAttribute(new Float32Array(segs.length * 3), 3));
    const mat = new THREE.LineBasicMaterial({ color, transparent: true, opacity: 0.95, depthTest: true });
    const line = new THREE.LineSegments(lineGeo, mat);
    line.renderOrder = 5;
    line.frustumCulled = false;
    const ptGeo = new THREE.BufferGeometry();
    ptGeo.setAttribute('position', new THREE.BufferAttribute(new Float32Array(acuPts.length * 3), 3));
    const ptMat = new THREE.PointsMaterial({ color, size: 0.016, sizeAttenuation: true, transparent: true, opacity: 0.95 });
    const pts = new THREE.Points(ptGeo, ptMat);
    pts.renderOrder = 6;
    pts.frustumCulled = false;
    const dotMat = new THREE.MeshBasicMaterial({ color: 0xffffff, transparent: true, opacity: 0.95, depthTest: false });
    const dot = new THREE.Mesh(new THREE.SphereGeometry(0.011, 10, 8), dotMat);
    dot.renderOrder = 7;
    meridianGroup.add(line, pts, dot);
    lines.push({ key, line, pts, dot, mat, ptMat, dotMat, anchors, live, nSeg: segs.length, nAcu: acuPts.length, nFlow: flowPath.length, phase: Math.random(), poseStamp: -1 });
  }

  let poseStamp = 0;
  function setPose(p) {
    retarget.setPose(p);
    poseStamp++;
  }

  function updateMeridians(time, visibleKeys, focusKey) {
    for (const l of lines) {
      const show = !!visibleKeys && visibleKeys.has(l.key);
      l.line.visible = show; l.pts.visible = show; l.dot.visible = show;
      if (!show) continue;
      const dim = !!focusKey && l.key !== focusKey;
      l.mat.opacity = dim ? 0.22 : 0.95;
      l.ptMat.opacity = dim ? 0.3 : 0.95;
      l.ptMat.size = focusKey && l.key === focusKey ? 0.028 : 0.016;
      l.dot.visible = !dim && l.nFlow > 1;
      if (l.poseStamp !== poseStamp) {
        // 只有姿勢變了才重算蒙皮錨點（暫停時不耗 CPU）
        l.anchors.update(l.live);
        l.line.geometry.attributes.position.array.set(l.live.subarray(0, l.nSeg * 3));
        l.line.geometry.attributes.position.needsUpdate = true;
        l.pts.geometry.attributes.position.array.set(l.live.subarray(l.nSeg * 3, (l.nSeg + l.nAcu) * 3));
        l.pts.geometry.attributes.position.needsUpdate = true;
        l.poseStamp = poseStamp;
      }
      if (l.nFlow > 1) {
        const base = (l.nSeg + l.nAcu) * 3;
        const seg = l.nFlow - 1;
        const f = ((time * 0.12 + l.phase) % 1) * seg;
        const i = Math.min(seg - 1, Math.floor(f));
        const t = f - i;
        const a = base + i * 3, b = base + (i + 1) * 3;
        l.dot.position.set(
          l.live[a] + (l.live[b] - l.live[a]) * t,
          l.live[a + 1] + (l.live[b + 1] - l.live[a + 1]) * t,
          l.live[a + 2] + (l.live[b + 2] - l.live[a + 2]) * t
        );
      }
    }
  }
  function setMeridianOpacity(o) {
    for (const l of lines) { l.mat.opacity = o; }
  }
  const tmpA = new THREE.Vector3();
  const tmpB = new THREE.Vector3();
  /** 鏡頭轉到背後時淡化長髮，背部經絡才看得到。 */
  function updateHairFade(camera) {
    if (!camera || !hairMats.length) return;
    tmpA.set(0, 0, 1).applyQuaternion(rigRoot.getWorldQuaternion(new THREE.Quaternion())).setY(0).normalize();
    tmpB.copy(camera.position).sub(rigRoot.getWorldPosition(new THREE.Vector3())).setY(0).normalize();
    const o = hairFadeForFacing(tmpA.dot(tmpB));
    for (const m of hairMats) {
      const fade = o < 0.99;
      if (m.transparent !== fade) { m.transparent = fade; m.depthWrite = !fade; m.needsUpdate = true; }
      m.opacity = o;
    }
  }

  function dispose() {
    root.traverse((o) => {
      if (o.geometry) o.geometry.dispose();
      if (o.material) {
        if (o.material.map) o.material.map.dispose();
        o.material.dispose();
      }
    });
  }

  const classicFloor = 0x2a3550;
  const classicRing = 0x9fb4de;
  function setStudioTheme(theme) {
    const id = theme || 'classic';
    if (id === 'classic') {
      floor.material.color.setHex(classicFloor);
      ring.material.color.setHex(classicRing);
      return;
    }
    const pal = studioPaletteFor(id);
    floor.material.color.setHex(pal.plat);
    ring.material.color.setHex(pal.rim);
  }

  return { root, bones, model, setPose, updateMeridians, updateHairFade, setMeridianOpacity, setStudioTheme, dispose, names: MERIDIAN_NAMES, lineCount: lines.length };
}
