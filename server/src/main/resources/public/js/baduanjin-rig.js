// 八段錦示範用的關節式人偶（標準女性比例，約 1.6 公尺）與貼身經絡線。
// 原經絡模特是一整塊靜態網格、沒有骨架，所以另建可擺姿勢的人偶。
import { MERIDIAN_NAMES } from './baduanjin-data.js';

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

export function createRig(THREE, opts = {}) {
  const skinMat = new THREE.MeshStandardMaterial({ color: 0xe9cdb8, roughness: 0.62, metalness: 0 });
  const topMat = new THREE.MeshStandardMaterial({ color: 0x3f5f86, roughness: 0.75 });
  const pantMat = new THREE.MeshStandardMaterial({ color: 0x2c313d, roughness: 0.8 });
  const hairMat = new THREE.MeshStandardMaterial({ color: 0x1d1a1f, roughness: 0.55 });
  const shoeMat = new THREE.MeshStandardMaterial({ color: 0xf2f2f2, roughness: 0.7 });

  const root = new THREE.Group();
  const hips = new THREE.Group(); // 重心
  hips.position.set(0, 0.88, 0);
  root.add(hips);
  const bones = { root: hips };

  function ellipsoid(r, sx, sy, sz, mat, x = 0, y = 0, z = 0) {
    const m = new THREE.Mesh(new THREE.SphereGeometry(r, 24, 16), mat);
    m.scale.set(sx, sy, sz);
    m.position.set(x, y, z);
    return m;
  }
  function limb(len, r0, r1, mat) {
    const g = new THREE.CylinderGeometry(r0, r1, len, 16, 1);
    g.translate(0, -len / 2, 0);
    return new THREE.Mesh(g, mat);
  }
  function joint(r, mat) { return new THREE.Mesh(new THREE.SphereGeometry(r, 14, 10), mat); }

  // 骨盆與大腿（pelvis 是 hips 的子層，保持隨 root 移動、不被脊椎轉動）
  const pelvis = new THREE.Group();
  hips.add(pelvis);
  bones.pelvis = pelvis;
  pelvis.add(ellipsoid(0.1, 1.75, 1.05, 1.15, pantMat, 0, 0.02, 0));
  pelvis.add(ellipsoid(0.1, 1.45, 1.0, 1.0, pantMat, 0, 0.1, 0.0));

  // 脊椎（腰）
  const spine = new THREE.Group();
  spine.position.set(0, 0.14, 0);
  hips.add(spine);
  bones.spine = spine;
  spine.add(ellipsoid(0.1, 1.3, 1.1, 0.95, topMat, 0, 0.05, 0));
  const chest = new THREE.Group();
  chest.position.set(0, 0.12, 0);
  spine.add(chest);
  bones.chest = chest;
  chest.add(ellipsoid(0.11, 1.55, 1.35, 1.05, topMat, 0, 0.1, 0));
  chest.add(ellipsoid(0.075, 1.2, 1.0, 1.0, topMat, 0.065, 0.1, 0.07));
  chest.add(ellipsoid(0.075, 1.2, 1.0, 1.0, topMat, -0.065, 0.1, 0.07));
  const neck = new THREE.Group();
  neck.position.set(0, 0.27, 0);
  chest.add(neck);
  bones.neck = neck;
  const neckMesh = new THREE.Mesh(new THREE.CylinderGeometry(0.038, 0.045, 0.1, 12), skinMat);
  neckMesh.position.y = 0.04;
  neck.add(neckMesh);
  const head = new THREE.Group();
  head.position.set(0, 0.1, 0);
  neck.add(head);
  bones.head = head;
  head.add(ellipsoid(0.098, 0.9, 1.12, 1.0, skinMat, 0, 0.09, 0));
  const hair = ellipsoid(0.103, 0.95, 1.1, 1.05, hairMat, 0, 0.105, -0.012);
  head.add(hair);
  head.add(ellipsoid(0.04, 1, 1, 1, hairMat, 0, 0.19, -0.07)); // 髮髻：背面辨識
  head.add(ellipsoid(0.014, 1, 1.1, 1, skinMat, 0, 0.075, 0.098)); // 鼻：面向辨識

  function makeArm(side) {
    const s = side === 'L' ? 1 : -1;
    const arm = new THREE.Group();
    arm.position.set(0.18 * s, 0.24, 0);
    chest.add(arm);
    arm.add(joint(0.04, skinMat));
    arm.add(limb(0.27, 0.036, 0.03, skinMat));
    const forearm = new THREE.Group();
    forearm.position.set(0, -0.27, 0);
    arm.add(forearm);
    forearm.add(joint(0.03, skinMat));
    forearm.add(limb(0.24, 0.03, 0.022, skinMat));
    const hand = new THREE.Group();
    hand.position.set(0, -0.24, 0);
    forearm.add(hand);
    const palm = ellipsoid(0.03, 0.9, 1.7, 0.45, skinMat, 0, -0.045, 0);
    hand.add(palm);
    bones['arm' + side] = arm;
    bones['forearm' + side] = forearm;
    bones['hand' + side] = hand;
  }
  function makeLeg(side) {
    const s = side === 'L' ? 1 : -1;
    const thigh = new THREE.Group();
    thigh.position.set(0.085 * s, -0.02, 0);
    hips.add(thigh);
    thigh.add(joint(0.062, pantMat));
    thigh.add(limb(0.41, 0.075, 0.052, pantMat));
    const shin = new THREE.Group();
    shin.position.set(0, -0.41, 0);
    thigh.add(shin);
    shin.add(joint(0.05, pantMat));
    shin.add(limb(0.4, 0.05, 0.036, pantMat));
    const foot = new THREE.Group();
    foot.position.set(0, -0.4, 0);
    shin.add(foot);
    foot.add(joint(0.034, skinMat));
    const shoe = ellipsoid(0.05, 1.0, 0.7, 2.0, shoeMat, 0, -0.035, 0.05);
    foot.add(shoe);
    bones['thigh' + side] = thigh;
    bones['shin' + side] = shin;
    bones['foot' + side] = foot;
  }
  makeArm('L'); makeArm('R'); makeLeg('L'); makeLeg('R');

  // 地面標記
  const floor = new THREE.Mesh(new THREE.CircleGeometry(0.75, 48), new THREE.MeshStandardMaterial({ color: 0x2a3550, roughness: 0.95, transparent: true, opacity: 0.55 }));
  floor.rotation.x = -Math.PI / 2;
  root.add(floor);
  const ring = new THREE.Mesh(new THREE.RingGeometry(0.72, 0.75, 64), new THREE.MeshBasicMaterial({ color: 0x9fb4de, transparent: true, opacity: 0.6 }));
  ring.rotation.x = -Math.PI / 2;
  ring.position.y = 0.002;
  root.add(ring);

  // 經絡線
  const meridianGroup = new THREE.Group();
  root.add(meridianGroup);
  const lines = []; // { key, side, line, dots, bonePts, mat, flow }
  function resolveBone(name, side) {
    if (name === 'pelvis' || name === 'chest' || name === 'neck' || name === 'head') return bones[name];
    return bones[name + side];
  }
  for (const key of Object.keys(MERIDIAN_CHAINS)) {
    const c = MERIDIAN_CHAINS[key];
    const sides = c.side ? ['L', 'R'] : ['C'];
    for (const sd of sides) {
      const sign = sd === 'R' ? -1 : 1;
      const pts = c.pts.map(([b, x, y, z]) => ({ bone: resolveBone(b, sd === 'C' ? 'L' : sd), v: new THREE.Vector3(x * (sd === 'C' ? 1 : sign), y, z) }));
      const geo = new THREE.BufferGeometry();
      geo.setAttribute('position', new THREE.BufferAttribute(new Float32Array(pts.length * 3), 3));
      const mat = new THREE.LineBasicMaterial({ color: c.color, transparent: true, opacity: 0.95, depthTest: false });
      const line = new THREE.Line(geo, mat);
      line.renderOrder = 5;
      line.frustumCulled = false;
      meridianGroup.add(line);
      const dotMat = new THREE.MeshBasicMaterial({ color: 0xffffff, transparent: true, opacity: 0.95, depthTest: false });
      const dot = new THREE.Mesh(new THREE.SphereGeometry(0.014, 10, 8), dotMat);
      dot.renderOrder = 6;
      meridianGroup.add(dot);
      const pointMeshes = pts.map(() => {
        const m = new THREE.Mesh(new THREE.SphereGeometry(0.008, 8, 6), new THREE.MeshBasicMaterial({ color: c.color, depthTest: false, transparent: true, opacity: 0.9 }));
        m.renderOrder = 5;
        meridianGroup.add(m);
        return m;
      });
      lines.push({ key, sd, line, dot, pts, pointMeshes, mat, dotMat, color: c.color, phase: Math.random(), len: 0 });
    }
  }

  const tmp = new THREE.Vector3();
  const inv = new THREE.Matrix4();
  function updateMeridians(time, visibleKeys, focusKey) {
    root.updateMatrixWorld(true);
    inv.copy(root.matrixWorld).invert();
    for (const l of lines) {
      const show = !!visibleKeys && visibleKeys.has(l.key);
      l.line.visible = show;
      l.dot.visible = show;
      for (const m of l.pointMeshes) m.visible = show;
      if (!show) continue;
      // 點選某條經絡：它加粗放大，其餘淡化
      const dim = !!focusKey && l.key !== focusKey;
      l.mat.opacity = dim ? 0.22 : 0.95;
      const ps = focusKey && l.key === focusKey ? 1.9 : 1;
      for (const m of l.pointMeshes) m.scale.setScalar(ps);
      l.dot.visible = !dim;
      const arr = l.line.geometry.attributes.position.array;
      const world = [];
      l.pts.forEach((p, i) => {
        tmp.copy(p.v);
        p.bone.localToWorld(tmp);
        tmp.applyMatrix4(inv);
        arr[i * 3] = tmp.x; arr[i * 3 + 1] = tmp.y; arr[i * 3 + 2] = tmp.z;
        l.pointMeshes[i].position.copy(tmp);
        world.push(tmp.clone());
      });
      l.line.geometry.attributes.position.needsUpdate = true;
      // 氣血流注：小亮點沿線流動
      const seg = world.length - 1;
      const f = ((time * 0.25 + l.phase) % 1) * seg;
      const i = Math.min(seg - 1, Math.floor(f));
      l.dot.position.lerpVectors(world[i], world[i + 1], f - i);
    }
  }
  function setMeridianOpacity(o) {
    for (const l of lines) { l.mat.opacity = o; }
  }

  const q = new THREE.Quaternion();
  const e = new THREE.Euler();
  function qx(a) { return new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(1, 0, 0), a * D2R); }
  function qy(a) { return new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), a * D2R); }
  function qz(a) { return new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 0, 1), a * D2R); }

  function setArm(side, a) {
    const s = side === 'L' ? 1 : -1;
    const arm = bones['arm' + side];
    // 先外展（繞 Z），再前舉（繞 X，前舉＝負角），最後轉前臂（繞 Y）
    arm.quaternion.copy(qx(-a.flex)).multiply(qz(s * a.abd)).multiply(qy(s * a.twist * 0.5));
    bones['forearm' + side].quaternion.copy(qx(-a.elbow));
    bones['hand' + side].quaternion.copy(qy(s * a.twist * 0.5));
  }
  function setLeg(side, a) {
    const s = side === 'L' ? 1 : -1;
    bones['thigh' + side].quaternion.copy(qx(-a.flex)).multiply(qz(s * a.abd));
    bones['shin' + side].quaternion.copy(qx(a.knee));
    // 腳掌保持水平：抵消大腿、小腿的前後旋轉，並加上踮腳
    bones['foot' + side].quaternion.copy(qx(-(a.knee - a.flex) + a.heel)).multiply(qz(-s * a.abd));
  }

  function setPose(p) {
    hips.position.y = 0.88 + p.root.dy + footLift(p);
    hips.quaternion.copy(qy(p.root.yaw));
    spine.quaternion.copy(qx(p.spine.pitch)).multiply(qz(-p.spine.roll)).multiply(qy(p.spine.yaw));
    neck.quaternion.copy(qx(p.neck.pitch * 0.4)).multiply(qy(p.neck.yaw * 0.5));
    head.quaternion.copy(qx(p.neck.pitch * 0.6)).multiply(qy(p.neck.yaw * 0.5));
    setArm('L', p.armL); setArm('R', p.armR);
    setLeg('L', p.legL); setLeg('R', p.legR);
  }
  function footLift(p) {
    // 踮腳時腳尖著地，身體需要再抬高一些
    return Math.max(p.legL.heel, p.legR.heel) * 0.0016;
  }

  function dispose() {
    root.traverse((o) => {
      if (o.geometry) o.geometry.dispose();
      if (o.material) o.material.dispose();
    });
  }

  return { root, bones, setPose, updateMeridians, setMeridianOpacity, dispose, names: MERIDIAN_NAMES };
}
