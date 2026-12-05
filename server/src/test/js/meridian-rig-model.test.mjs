import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, existsSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import * as THREE from '../../main/resources/public/js/vendor/three.module.min.js';
import { RIG_BONE_MAP, createRetarget, centerModelOnFeet, findBones } from '../../main/resources/public/js/meridian-rig-model.js';
import { JOINT_DEFAULTS, MOVEMENTS, MERIDIAN_NAMES, poseAtU } from '../../main/resources/public/js/baduanjin-data.js';
import { ACUPOINT_DATA } from '../../main/resources/public/js/private-team-2f-acupoints.js';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const GLB = join(publicRoot, 'assets/private-team/2f/meridian-mh-v1.glb');

function readGlbJson(path) {
  const b = readFileSync(path);
  const len = b.readUInt32LE(12);
  return JSON.parse(b.subarray(20, 20 + len).toString('utf8'));
}

/** 只用 GLB 的節點 TRS 建骨架（不載入網格與貼圖），模擬 GLTFLoader 的 scene。 */
function buildSkeleton(j) {
  const objs = j.nodes.map((n) => {
    const isJoint = j.skins[0].joints.includes(j.nodes.indexOf(n));
    const o = isJoint ? new THREE.Bone() : new THREE.Object3D();
    o.name = n.name || '';
    if (n.translation) o.position.fromArray(n.translation);
    if (n.rotation) o.quaternion.fromArray(n.rotation);
    if (n.scale) o.scale.fromArray(n.scale);
    return o;
  });
  j.nodes.forEach((n, i) => (n.children || []).forEach((c) => objs[i].add(objs[c])));
  const scene = new THREE.Group();
  for (const r of j.scenes[0].nodes) scene.add(objs[r]);
  return scene;
}

function rigFixture() {
  const j = readGlbJson(GLB);
  const model = buildSkeleton(j);
  const rigRoot = new THREE.Group();
  model.rotation.y = Math.PI;
  rigRoot.add(model);
  rigRoot.updateMatrixWorld(true);
  return { j, model, rigRoot };
}

const pos = (rigRoot, o) => rigRoot.worldToLocal(o.getWorldPosition(new THREE.Vector3()));

test('#1299 MakeHuman 模特：GLB 有蒙皮骨架、外連貼圖存在、檔案夠小', () => {
  const j = readGlbJson(GLB);
  assert.equal(j.skins.length, 1);
  assert.ok(j.skins[0].joints.length >= 50);
  const names = new Set(j.nodes.map((n) => n.name));
  for (const b of Object.values(RIG_BONE_MAP)) assert.ok(names.has(b), '缺骨骼 ' + b);
  assert.match(j.asset.generator, /MakeHuman/);
  let total = statSync(GLB).size;
  for (const im of j.images) {
    assert.ok(!im.bufferView, '貼圖要外連（CSP 不允許 blob:）');
    const p = join(dirname(GLB), im.uri);
    assert.ok(existsSync(p), im.uri);
    total += statSync(p).size;
  }
  assert.ok(total < 3 * 1024 * 1024, '模型＋貼圖要小於 3 MB，實際 ' + total);
});

test('#1299 穴位座標：都在身體範圍內、左右對稱', () => {
  for (const p of ACUPOINT_DATA) {
    for (const v of p.pts) {
      assert.ok(v[1] > -0.01 && v[1] < 1.72, p.code + ' y=' + v[1]);
      assert.ok(Math.abs(v[0]) < 0.4 && Math.abs(v[2]) < 0.25, p.code);
      assert.ok(Math.abs(Math.hypot(v[3], v[4], v[5]) - 1) < 0.02, p.code + ' 法線');
    }
    if (p.pts.length === 2) {
      const [a, b] = p.pts;
      assert.ok(Math.abs(a[0] + b[0]) < 0.03 && Math.abs(a[1] - b[1]) < 0.03, p.code + ' 左右不對稱');
    }
  }
});

test('#1299 置中：雙腳中點對齊原點、腳底貼地', () => {
  const { model, rigRoot } = rigFixture();
  model.position.set(0.3, 0.2, -0.4);
  centerModelOnFeet(THREE, model, rigRoot);
  const b = findBones(model, { footL: 'foot_l', footR: 'foot_r' });
  const a = pos(rigRoot, b.footL), c = pos(rigRoot, b.footR);
  assert.ok(Math.abs((a.x + c.x) / 2) < 1e-6 && Math.abs((a.z + c.z) / 2) < 1e-6);
});

test('#1299 八段錦套到真骨架：預設姿勢手臂自然下垂，托天時雙手過頭、掌心朝天、指尖相對', () => {
  const { model, rigRoot } = rigFixture();
  const rt = createRetarget(THREE, rigRoot);
  const all = findBones(model, { head: 'head', hl: 'hand_l', hr: 'hand_r', ul: 'upperarm_l', il: 'index_01_l', pl: 'pinky_01_l', ml: 'middle_01_l', bl: 'ball_l' });
  rt.setPose(JSON.parse(JSON.stringify(JOINT_DEFAULTS)));
  const ballRest = pos(rigRoot, all.bl).y;
  let h = pos(rigRoot, all.hl), u = pos(rigRoot, all.ul);
  assert.ok(h.y < u.y - 0.4, '預設手要垂在肩膀下方');
  assert.ok(h.x > 0, '左手在 +X（面向 +Z）');
  const top = poseAtU(MOVEMENTS[0], 0.55);
  rt.setPose(top);
  const head = pos(rigRoot, all.head);
  h = pos(rigRoot, all.hl);
  const hr = pos(rigRoot, all.hr);
  assert.ok(h.y > head.y + 0.2 && hr.y > head.y + 0.2, '雙手要舉過頭');
  assert.ok(Math.abs(h.x) < 0.3 && Math.abs(hr.x) < 0.3, '雙臂往上伸直，不是往側面');
  const fing = pos(rigRoot, all.ml).sub(h).normalize();
  const across = pos(rigRoot, all.il).sub(pos(rigRoot, all.pl)).normalize();
  const palm = fing.clone().cross(across).normalize();
  assert.ok(palm.y > 0.7, '掌心朝天，實際 ' + palm.toArray());
  assert.ok(fing.x < -0.6, '左手指尖朝內（指向右手），實際 ' + fing.toArray());
  // 踮腳時腳掌（ball）仍貼地，不浮空
  assert.ok(Math.abs(pos(rigRoot, all.bl).y - ballRest) < 0.01);
});

test('#1299 馬步蹲低時身體下沉、腳掌仍貼地', () => {
  const { model, rigRoot } = rigFixture();
  const rt = createRetarget(THREE, rigRoot);
  const b = findBones(model, { p: 'pelvis', bl: 'ball_l', br: 'ball_r' });
  rt.setPose(JSON.parse(JSON.stringify(JOINT_DEFAULTS)));
  const p0 = pos(rigRoot, b.p).y, b0 = pos(rigRoot, b.bl).y;
  rt.setPose(poseAtU(MOVEMENTS[1], 0));
  assert.ok(pos(rigRoot, b.p).y < p0 - 0.08, '馬步重心要下沉');
  assert.ok(Math.abs(Math.min(pos(rigRoot, b.bl).y, pos(rigRoot, b.br).y) - b0) < 0.01);
});

test('#1299 八段錦經絡鍵都對得到穴位資料的經絡', async () => {
  const src = readFileSync(join(publicRoot, 'js/baduanjin-rig.js'), 'utf8');
  for (const k of Object.keys(MERIDIAN_NAMES)) assert.match(src, new RegExp('\\b' + k + ": '[A-Z]{2}'"), k);
  const ids = new Set(ACUPOINT_DATA.map((p) => p.meridianId));
  for (const id of ['LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE', 'GB', 'LR', 'GV', 'CV']) assert.ok(ids.has(id), id);
});
