import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const THREE = await loadPublicModule('vendor/three.module.min.js');
const {
  PRIVATE_TEAM_REEFS,
  PRIVATE_TEAM_REEF_FISH_MARGIN,
  privateTeamReefTopY,
  privateTeamReefCreviceClumps,
  buildReefs
} = await loadPublicModule('private-team-scene-reef.js');
const { buildFish, updateFish, PRIVATE_TEAM_SEAWEED_CLUMPS } = await loadPublicModule('private-team-scene-aquarium.js');

test('石礁：多座礁、合併成單一 mesh（1 個 draw call）且帶頂點色', () => {
  assert.ok(PRIVATE_TEAM_REEFS.length >= 4);
  const group = new THREE.Group();
  const { mesh } = buildReefs(group);
  assert.equal(group.children.length, 1);
  assert.equal(mesh.name, 'aquariumReef');
  assert.equal(mesh.material.vertexColors, true);
  const pos = mesh.geometry.attributes.position;
  assert.equal(mesh.geometry.attributes.color.count, pos.count);
  assert.equal(mesh.geometry.attributes.normal.count, pos.count);
  assert.ok(pos.count > 2000 && pos.count < 60000, `頂點數 ${pos.count}`);
  for (let i = 0; i < pos.count * 3; i++) assert.ok(Number.isFinite(pos.array[i]));
});

test('石礁：幾何落在水族箱內、礁頂不超過各礁設定的高度（含珊瑚）', () => {
  const group = new THREE.Group();
  const { mesh } = buildReefs(group);
  const pos = mesh.geometry.attributes.position;
  let maxY = -Infinity;
  let minY = Infinity;
  for (let i = 0; i < pos.count; i++) {
    const x = pos.getX(i);
    const z = pos.getZ(i);
    const y = pos.getY(i);
    assert.ok(Math.abs(x) < 1.6 && Math.abs(z - 0.04) < 1.6, '在箱內');
    maxY = Math.max(maxY, y);
    minY = Math.min(minY, y);
  }
  const tallest = Math.max(...PRIVATE_TEAM_REEFS.map((r) => r.h));
  assert.ok(minY > -3.2, '不鑽出箱底');
  assert.ok(maxY < -3.068 + tallest + 0.35, `最高點 ${maxY}`);
  assert.ok(maxY > -3.068 + tallest * 0.8, '最高的礁有高度');
});

test('礁頂高度函數：礁中心最高、礁外為 null、連續', () => {
  const r = PRIVATE_TEAM_REEFS[1];
  const top = privateTeamReefTopY(r.x, r.z);
  assert.ok(Math.abs(top - (-3.068 + r.h)) < 1e-6);
  assert.equal(privateTeamReefTopY(9, 9), null);
  const edge = privateTeamReefTopY(r.x + r.r * 0.999, r.z);
  assert.ok(edge == null || edge < -3.068 + 0.05, '礁邊緣接近沙面');
});

test('魚游過礁上方時一律高於礁頂＋間距，不穿進礁石', () => {
  const group = new THREE.Group();
  const fish = buildFish(group);
  const m = new THREE.Matrix4();
  const p = new THREE.Vector3();
  let lifted = 0;
  for (let t = 0; t < 400; t += 0.5) {
    updateFish(fish, t);
    for (let i = 0; i < fish.body.count; i++) {
      fish.body.getMatrixAt(i, m);
      p.setFromMatrixPosition(m);
      const top = privateTeamReefTopY(p.x, p.z);
      if (top != null) {
        assert.ok(p.y >= top + PRIVATE_TEAM_REEF_FISH_MARGIN - 1e-6, `t=${t} i=${i} y=${p.y} top=${top}`);
        if (p.y < top + PRIVATE_TEAM_REEF_FISH_MARGIN + 0.02) lifted++;
      }
      assert.ok(p.y < -0.4 && p.y > -3.0);
    }
  }
  assert.ok(lifted > 0, '確實有魚被抬高過（路徑真的跨過礁）');
});

test('水草：有幾叢長在礁縫邊緣，而且不在礁頂範圍裡', () => {
  const crev = privateTeamReefCreviceClumps();
  assert.ok(crev.length >= 3);
  for (const [x, z] of crev) {
    assert.ok(PRIVATE_TEAM_SEAWEED_CLUMPS.some((c) => c[0] === x && c[1] === z));
    const top = privateTeamReefTopY(x, z);
    assert.ok(top == null, '縫隙在礁範圍外緣的沙地上');
  }
});
