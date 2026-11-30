import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const { buildBvhFromTriangles, raycastBvh, rayTriangleT, trianglesFromSkinMeshes } = await loadPublicModule('private-team-2f-skin-bvh.js');

test('空資料建不出 BVH，射線也打不中', () => {
  assert.equal(buildBvhFromTriangles([]), null);
  assert.equal(raycastBvh(null, 0, 0, 0, 0, 0, 1, 0, 10), null);
});

test('射線打中單一三角形', () => {
  // 在 z=0 平面上的三角形 (0,0,0)-(1,0,0)-(0,1,0)
  const tris = [0, 0, 0, 1, 0, 0, 0, 1, 0];
  const t = rayTriangleT(0.2, 0.2, 1, 0, 0, -1, 0, 0, 0, 1, 0, 0, 0, 1, 0);
  assert.ok(t != null);
  assert.ok(Math.abs(t - 1) < 1e-6);
  const behind = rayTriangleT(0.2, 0.2, 1, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0);
  assert.ok(behind == null || behind < 0, '往反方向不該打中前方');
});

test('BVH 能從許多三角裡找出最近命中點', () => {
  const tris = [];
  // 10x10 格在 z=0，另有一面牆在 z=-2
  for (let x = 0; x < 10; x++) {
    for (let y = 0; y < 10; y++) {
      tris.push(x, y, 0, x + 1, y, 0, x, y + 1, 0);
      tris.push(x + 1, y, 0, x + 1, y + 1, 0, x, y + 1, 0);
    }
  }
  tris.push(-1, -1, -2, 12, -1, -2, -1, 12, -2);
  const bvh = buildBvhFromTriangles(tris);
  assert.ok(bvh);
  assert.equal(bvh.count, 10 * 10 * 2 + 1);
  const hit = raycastBvh(bvh, 3.4, 5.2, 4, 0, 0, -1, 0, 20);
  assert.ok(hit);
  assert.ok(Math.abs(hit.z) < 1e-6);
  assert.ok(Math.abs(hit.x - 3.4) < 1e-6);
  assert.ok(Math.abs(hit.y - 5.2) < 1e-6);
  assert.ok(Math.abs(hit.t - 4) < 1e-6);
  // 從格子後面打，不該打到 z=0，而該打到 z=-2 的牆
  const back = raycastBvh(bvh, 3.4, 5.2, -0.5, 0, 0, -1, 0, 20);
  assert.ok(back);
  assert.ok(Math.abs(back.z - (-2)) < 1e-6);
  const miss = raycastBvh(bvh, 100, 100, 4, 0, 0, -1, 0, 20);
  assert.equal(miss, null);
});

test('平行軸射線（某方向為 0）也能命中', () => {
  const tris = [0, 0, 0, 0, 2, 0, 0, 0, 2]; // 在 x=0 平面
  const bvh = buildBvhFromTriangles(tris);
  const hit = raycastBvh(bvh, 3, 0.4, 0.4, -1, 0, 0, 0, 10);
  assert.ok(hit);
  assert.ok(Math.abs(hit.x) < 1e-6);
  assert.ok(Math.abs(hit.t - 3) < 1e-6);
});

test('trianglesFromSkinMeshes 會把三角轉到 root 座標', () => {
  const elements = (m) => {
    // column-major identity + translation in last column (12,13,14)
    const e = new Float32Array(16);
    e[0] = 1; e[5] = 1; e[10] = 1; e[15] = 1;
    e[12] = m[0]; e[13] = m[1]; e[14] = m[2];
    return e;
  };
  const makeMatrix = (tx, ty, tz) => ({ elements: elements([tx, ty, tz]), clone() { return { ...this, elements: this.elements.slice() }; }, invert() { this.elements[12] = -this.elements[12]; this.elements[13] = -this.elements[13]; this.elements[14] = -this.elements[14]; return this; }, copy(o) { this.elements = o.elements.slice(); return this; }, multiply(o) {
    const a = this.elements, b = o.elements;
    // only translation * translation needed in this test
    const out = new Float32Array(16);
    out[0] = 1; out[5] = 1; out[10] = 1; out[15] = 1;
    out[12] = a[12] + b[12];
    out[13] = a[13] + b[13];
    out[14] = a[14] + b[14];
    this.elements = out;
    return this;
  } });
  const pos = {
    count: 3,
    getX(i) { return [0, 1, 0][i]; },
    getY(i) { return [0, 0, 1][i]; },
    getZ(i) { return [0, 0, 0][i]; }
  };
  const mesh = {
    geometry: { attributes: { position: pos }, index: null },
    matrixWorld: makeMatrix(0, 2, 0),
    updateMatrixWorld() {}
  };
  const root = {
    matrixWorld: makeMatrix(0, 1, 0),
    updateMatrixWorld() {}
  };
  const tris = trianglesFromSkinMeshes([mesh], root);
  assert.equal(tris.length, 9);
  // mesh 在 root 之上再平移 (0,1,0)
  assert.ok(Math.abs(tris[1] - 1) < 1e-6);
  assert.ok(Math.abs(tris[4] - 1) < 1e-6);
  assert.ok(Math.abs(tris[7] - 2) < 1e-6);
});
