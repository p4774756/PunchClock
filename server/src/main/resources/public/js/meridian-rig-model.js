// #1299：MakeHuman 骨架模特的共用工具（經絡頁與八段錦共用同一份 GLB）。
// 不直接 import THREE，呼叫端把 THREE 傳進來，node 測試可以只測純函式。

/** 八段錦語意關節 → MakeHuman game_engine 骨骼名稱。 */
export const RIG_BONE_MAP = Object.freeze({
  pelvis: 'pelvis',
  spine1: 'spine_01',
  spine2: 'spine_02',
  chest: 'spine_03',
  neck: 'neck_01',
  head: 'head',
  armL: 'upperarm_l', forearmL: 'lowerarm_l', handL: 'hand_l',
  armR: 'upperarm_r', forearmR: 'lowerarm_r', handR: 'hand_r',
  thighL: 'thigh_l', shinL: 'calf_l', footL: 'foot_l', ballL: 'ball_l',
  thighR: 'thigh_r', shinR: 'calf_r', footR: 'foot_r', ballR: 'ball_r'
});

/** 原人偶的「骨骼段」名稱（baduanjin MERIDIAN_CHAINS 用）→ RIG_BONE_MAP 鍵。 */
export function chainBoneKey(name, side) {
  if (name === 'pelvis' || name === 'chest' || name === 'neck' || name === 'head') return name;
  const s = side === 'R' ? 'R' : 'L';
  if (name === 'arm' || name === 'forearm' || name === 'hand' || name === 'thigh' || name === 'shin' || name === 'foot') return name + s;
  return null;
}

/** 脊椎彎曲分給三節：下背多、上背少，合起來等於原人偶腰部一個關節。 */
export const SPINE_SHARES = Object.freeze([0.45, 0.3, 0.25]);

/** 在骨架樹裡依名稱找骨骼（GLTFLoader 可能把名稱的 . 換掉，所以比對時忽略非英數）。 */
export function findBones(root, map = RIG_BONE_MAP) {
  const want = new Map();
  for (const [k, v] of Object.entries(map)) want.set(String(v).replace(/[^a-z0-9_]/gi, '').toLowerCase(), k);
  const out = {};
  root.traverse((o) => {
    if (!o.isBone) return;
    const key = want.get(String(o.name).replace(/[^a-z0-9_]/gi, '').toLowerCase());
    if (key && !out[key]) out[key] = o;
  });
  return out;
}

/**
 * 把模型放到 parent 原點：雙腳骨骼中點對齊 x/z，最低點貼地（y=0）。只在載入時做一次，動作播放中不重算以免漂移。
 * @returns {{x:number,z:number,minY:number}} 調整量（parent 座標）
 */
export function centerModelOnFeet(THREE, model, parent) {
  model.updateMatrixWorld(true);
  const inv = new THREE.Matrix4().copy(parent.matrixWorld).invert();
  const bones = findBones(model, { footL: 'foot_l', footR: 'foot_r' });
  const box = new THREE.Box3();
  const tmp = new THREE.Box3();
  model.traverse((o) => {
    if (!o.isMesh || !o.geometry) return;
    if (!o.geometry.boundingBox) o.geometry.computeBoundingBox();
    tmp.copy(o.geometry.boundingBox).applyMatrix4(o.matrixWorld).applyMatrix4(inv);
    box.union(tmp);
  });
  let cx = (box.min.x + box.max.x) / 2;
  let cz = (box.min.z + box.max.z) / 2;
  if (bones.footL && bones.footR) {
    const a = bones.footL.getWorldPosition(new THREE.Vector3()).applyMatrix4(inv);
    const b = bones.footR.getWorldPosition(new THREE.Vector3()).applyMatrix4(inv);
    cx = (a.x + b.x) / 2;
    cz = (a.z + b.z) / 2;
  }
  const minY = Number.isFinite(box.min.y) ? box.min.y : 0;
  model.position.x -= cx;
  model.position.z -= cz;
  model.position.y -= minY;
  model.updateMatrixWorld(true);
  return { x: cx, z: cz, minY };
}

/**
 * 把語意姿勢（baduanjin-data 的 pose：度）套到真骨架。
 * 原理：每節骨骼的「對齊旋轉」A_b = A_parent · D_b · K_b；本地旋轉 = Wb_parent⁻¹ · D_b · K_b · Wb_b，
 * Wb 是綁定姿勢在 rig 根座標的世界旋轉，D_b 與原人偶相同（人偶各關節的靜止框架都與世界軸對齊），
 * K_b 把綁定姿勢的手臂／腿方向修正成人偶的「自然下垂」方向。根座標：面向 +Z、左側 +X。
 */
export function createRetarget(THREE, rigRoot) {
  const bones = findBones(rigRoot);
  const D2R = Math.PI / 180;
  const X = new THREE.Vector3(1, 0, 0), Y = new THREE.Vector3(0, 1, 0), Z = new THREE.Vector3(0, 0, 1);
  const qx = (a) => new THREE.Quaternion().setFromAxisAngle(X, a * D2R);
  const qy = (a) => new THREE.Quaternion().setFromAxisAngle(Y, a * D2R);
  const qz = (a) => new THREE.Quaternion().setFromAxisAngle(Z, a * D2R);
  rigRoot.updateMatrixWorld(true);
  const rootInvQ = rigRoot.getWorldQuaternion(new THREE.Quaternion()).invert();
  const rootInvM = new THREE.Matrix4().copy(rigRoot.matrixWorld).invert();
  const info = {};
  const worldQ = (o) => rootInvQ.clone().multiply(o.getWorldQuaternion(new THREE.Quaternion()));
  const posIn = (o) => o.getWorldPosition(new THREE.Vector3()).applyMatrix4(rootInvM);
  for (const [k, b] of Object.entries(bones)) {
    info[k] = { bone: b, restLocal: b.quaternion.clone(), restPos: b.position.clone(), Wb: worldQ(b), WbParent: b.parent ? worldQ(b.parent) : new THREE.Quaternion(), K: new THREE.Quaternion() };
  }
  const down = new THREE.Vector3(0, -1, 0);
  // 綁定姿勢手臂外張約 17°、腿幾乎垂直；K 讓 D=0 時等於人偶的直直下垂。
  function limbK(k, childKey) {
    const a = info[k], c = info[childKey];
    if (!a || !c) return;
    const dir = posIn(c.bone).sub(posIn(a.bone)).normalize();
    a.K.setFromUnitVectors(dir, down);
  }
  for (const s of ['L', 'R']) {
    limbK('arm' + s, 'forearm' + s);
    limbK('forearm' + s, 'hand' + s);
    limbK('thigh' + s, 'shin' + s);
    limbK('shin' + s, 'foot' + s);
  }
  const ballRestY = Math.min(...['ballL', 'ballR'].filter((k) => info[k]).map((k) => posIn(info[k].bone).y));
  const pelvisRest = info.pelvis ? info.pelvis.restPos.clone() : null;
  const legLen = (info.thighL && info.footL) ? posIn(info.thighL.bone).distanceTo(posIn(info.footL.bone)) : 0.81;
  const legScale = legLen / 0.81; // 人偶腿長 0.41+0.40

  function setLocal(k, D) {
    const a = info[k];
    if (!a) return;
    // local = Wb_parent⁻¹ · D · K · Wb
    a.bone.quaternion.copy(a.WbParent).invert().multiply(D).multiply(a.K).multiply(a.Wb);
  }
  function setArm(side, a) {
    const s = side === 'L' ? 1 : -1;
    setLocal('arm' + side, qx(-a.flex).multiply(qz(s * a.abd)).multiply(qy(s * a.twist * 0.5)));
    setLocal('forearm' + side, qx(-a.elbow));
    // wrist：手腕背屈（正值＝手背往後折、掌心翻向上），在扭轉後的手部框架裡繞側向軸。
    setLocal('hand' + side, qy(s * a.twist * 0.5).multiply(qz(s * (a.wrist || 0))));
  }
  function setLeg(side, a) {
    const s = side === 'L' ? 1 : -1;
    setLocal('thigh' + side, qx(-a.flex).multiply(qz(s * a.abd)));
    setLocal('shin' + side, qx(a.knee));
    setLocal('foot' + side, qx(-(a.knee - a.flex) + a.heel).multiply(qz(-s * a.abd)));
  }
  const ident = new THREE.Quaternion();
  function setPose(p) {
    if (info.pelvis && pelvisRest) {
      setLocal('pelvis', qy(p.root.yaw || 0));
    }
    const spineD = qx(p.spine.pitch).multiply(qz(-p.spine.roll)).multiply(qy(p.spine.yaw));
    ['spine1', 'spine2', 'chest'].forEach((k, i) => setLocal(k, ident.clone().slerp(spineD, SPINE_SHARES[i])));
    setLocal('neck', qx(p.neck.pitch * 0.4).multiply(qy(p.neck.yaw * 0.5)));
    setLocal('head', qx(p.neck.pitch * 0.6).multiply(qy(p.neck.yaw * 0.5)));
    setArm('L', p.armL); setArm('R', p.armR);
    setLeg('L', p.legL); setLeg('R', p.legR);
    // 先照人偶比例升降重心，再量腳掌（ball）高度貼回地面：蹲馬步、踮腳都不會浮空或穿地。
    if (info.pelvis && pelvisRest) {
      const b = info.pelvis.bone;
      b.position.copy(pelvisRest);
      rigRoot.updateMatrixWorld(true);
      if (Number.isFinite(ballRestY)) {
        const yNow = Math.min(...['ballL', 'ballR'].filter((k) => info[k]).map((k) => posIn(info[k].bone).y));
        const lift = ballRestY - yNow;
        // pelvis 的父層（Root）可能有旋轉縮放：把根座標的位移換回父層座標
        const parentInv = new THREE.Matrix4().copy(b.parent.matrixWorld).invert();
        const w0 = b.getWorldPosition(new THREE.Vector3());
        const w1 = w0.clone().add(new THREE.Vector3(0, lift, 0).applyQuaternion(rigRoot.getWorldQuaternion(new THREE.Quaternion())));
        b.position.copy(w1.applyMatrix4(parentInv));
      }
    }
    rigRoot.updateMatrixWorld(true);
  }
  function reset() {
    for (const a of Object.values(info)) { a.bone.quaternion.copy(a.restLocal); a.bone.position.copy(a.restPos); }
    rigRoot.updateMatrixWorld(true);
  }
  return { bones, info, setPose, reset, legScale };
}

/**
 * 讓任意點「黏」在蒙皮上：取最近頂點的骨骼權重，用同一組權重做線性混合蒙皮（CPU）。
 * points：根座標（rigRoot 本地）綁定姿勢位置陣列 [x,y,z,...]；normals（可省略）同長度的表面法線。
 * 有法線時只挑法線同向的頂點：手臂垂在身側時，胸側／腋下的點才不會黏到上臂內側、舉手時被帶走。
 */
export function createSkinAnchors(THREE, rigRoot, skinnedMeshes, points, normals) {
  rigRoot.updateMatrixWorld(true);
  const rootInv = new THREE.Matrix4().copy(rigRoot.matrixWorld).invert();
  // 收集候選頂點（綁定姿勢，根座標）
  const cand = [];
  for (const mesh of skinnedMeshes) {
    const g = mesh.geometry;
    const pos = g.attributes.position, si = g.attributes.skinIndex, sw = g.attributes.skinWeight, nrm = g.attributes.normal;
    if (!pos || !si || !sw) continue;
    const m = new THREE.Matrix4().copy(rootInv).multiply(mesh.matrixWorld);
    const nm = new THREE.Matrix3().getNormalMatrix(m);
    const v = new THREE.Vector3();
    const vn = new THREE.Vector3();
    for (let i = 0; i < pos.count; i++) {
      v.fromBufferAttribute(pos, i).applyMatrix4(m);
      if (nrm) vn.fromBufferAttribute(nrm, i).applyMatrix3(nm).normalize(); else vn.set(0, 0, 0);
      cand.push({ x: v.x, y: v.y, z: v.z, nx: vn.x, ny: vn.y, nz: vn.z, mesh, i });
    }
  }
  // 空間格加速最近點
  const cell = 0.04;
  const grid = new Map();
  const key = (x, y, z) => Math.floor(x / cell) + ',' + Math.floor(y / cell) + ',' + Math.floor(z / cell);
  for (const c of cand) { const k = key(c.x, c.y, c.z); let a = grid.get(k); if (!a) grid.set(k, a = []); a.push(c); }
  function nearest(x, y, z, nx, ny, nz, minDot) {
    const cx = Math.floor(x / cell), cy = Math.floor(y / cell), cz = Math.floor(z / cell);
    let best = null, bd = Infinity;
    for (let r = 1; r <= 4 && !best; r++) {
      for (let dx = -r; dx <= r; dx++) for (let dy = -r; dy <= r; dy++) for (let dz = -r; dz <= r; dz++) {
        const a = grid.get((cx + dx) + ',' + (cy + dy) + ',' + (cz + dz));
        if (!a) continue;
        for (const c of a) {
          if (minDot > -1 && c.nx * nx + c.ny * ny + c.nz * nz < minDot) continue;
          const d = (c.x - x) ** 2 + (c.y - y) ** 2 + (c.z - z) ** 2;
          if (d < bd) { bd = d; best = c; }
        }
      }
    }
    return best;
  }
  const n = points.length / 3;
  const anchors = new Array(n);
  const tmpV = new THREE.Vector3();
  for (let i = 0; i < n; i++) {
    const x = points[i * 3], y = points[i * 3 + 1], z = points[i * 3 + 2];
    let c = null;
    if (normals) {
      const nx = normals[i * 3], ny = normals[i * 3 + 1], nz = normals[i * 3 + 2];
      const L = Math.hypot(nx, ny, nz) || 1;
      c = nearest(x, y, z, nx / L, ny / L, nz / L, 0.35) || nearest(x, y, z, nx / L, ny / L, nz / L, -0.2);
    }
    if (!c) c = nearest(x, y, z, 0, 0, 0, -2);
    if (!c) { anchors[i] = null; continue; }
    const g = c.mesh.geometry;
    const idx = [g.attributes.skinIndex.getX(c.i), g.attributes.skinIndex.getY(c.i), g.attributes.skinIndex.getZ(c.i), g.attributes.skinIndex.getW(c.i)];
    const w = [g.attributes.skinWeight.getX(c.i), g.attributes.skinWeight.getY(c.i), g.attributes.skinWeight.getZ(c.i), g.attributes.skinWeight.getW(c.i)];
    // 點的位置換到該網格的幾何座標（綁定空間）
    const local = tmpV.set(x, y, z).applyMatrix4(rigRoot.matrixWorld).applyMatrix4(new THREE.Matrix4().copy(c.mesh.matrixWorld).invert()).clone();
    anchors[i] = { mesh: c.mesh, idx, w, local };
  }
  const mA = new THREE.Matrix4();
  const acc = new THREE.Vector3();
  const sv = new THREE.Vector3();
  const tv = new THREE.Vector3();
  /** 依目前骨架姿勢算出所有點的根座標位置，寫進 out（Float32Array 或陣列）。 */
  function update(out) {
    rigRoot.updateMatrixWorld(true);
    const inv = rootInv.copy(rigRoot.matrixWorld).invert();
    for (let i = 0; i < n; i++) {
      const a = anchors[i];
      if (!a) { out[i * 3] = points[i * 3]; out[i * 3 + 1] = points[i * 3 + 1]; out[i * 3 + 2] = points[i * 3 + 2]; continue; }
      const sk = a.mesh.skeleton;
      sv.copy(a.local).applyMatrix4(a.mesh.bindMatrix);
      acc.set(0, 0, 0);
      for (let k = 0; k < 4; k++) {
        const w = a.w[k];
        if (!w) continue;
        mA.multiplyMatrices(sk.bones[a.idx[k]].matrixWorld, sk.boneInverses[a.idx[k]]);
        acc.addScaledVector(tv.copy(sv).applyMatrix4(mA), w);
      }
      acc.applyMatrix4(a.mesh.bindMatrixInverse).applyMatrix4(a.mesh.matrixWorld).applyMatrix4(inv);
      out[i * 3] = acc.x; out[i * 3 + 1] = acc.y; out[i * 3 + 2] = acc.z;
    }
    return out;
  }
  return { update, count: n, anchors };
}
