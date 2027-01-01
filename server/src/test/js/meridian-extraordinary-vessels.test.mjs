import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const publicRoot = join(process.cwd(), 'server/src/main/resources/public');
const acData = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints.json'), 'utf8'));
const coords = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints-3d.json'), 'utf8'));
const skin = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints-3d-skin-v16.json'), 'utf8'));
const glbBuf = readFileSync(join(publicRoot, 'meridian-data/model/meridian-white-bikini-v19.glb'));
const html = readFileSync(join(publicRoot, 'meridian.html'), 'utf8');
const pwaJs = readFileSync(join(publicRoot, 'js/meridian-pwa.js'), 'utf8');
const m3dJs = readFileSync(join(publicRoot, 'js/meridian-3d.js'), 'utf8');
const swJs = readFileSync(join(publicRoot, 'meridian-sw.js'), 'utf8');

const EXTRA_IDS = ['CHONG', 'DAI', 'YINWEI', 'YANGWEI', 'YINQIAO', 'YANGQIAO'];
const ptByCode = new Map(acData.points.map((p) => [p.code, p]));
const pt3dByCode = new Map(coords.points.map((p) => [p.code, p]));

function parseGlbMesh(buf) {
  const jsonLen = buf.readUInt32LE(12);
  const gltf = JSON.parse(buf.subarray(20, 20 + jsonLen).toString('utf8'));
  const bin = buf.subarray(20 + jsonLen + 8);
  function readAccessor(idx) {
    const acc = gltf.accessors[idx];
    const bv = gltf.bufferViews[acc.bufferView];
    const off = (bv.byteOffset || 0) + (acc.byteOffset || 0);
    const numComp = { SCALAR: 1, VEC2: 2, VEC3: 3, VEC4: 4, MAT4: 16 }[acc.type];
    const total = acc.count * numComp;
    if (acc.componentType === 5126) {
      const out = new Float32Array(total);
      for (let i = 0; i < total; i++) out[i] = bin.readFloatLE(off + i * 4);
      return out;
    }
    if (acc.componentType === 5125) {
      const out = new Uint32Array(total);
      for (let i = 0; i < total; i++) out[i] = bin.readUInt32LE(off + i * 4);
      return out;
    }
    if (acc.componentType === 5123) {
      const out = new Uint16Array(total);
      for (let i = 0; i < total; i++) out[i] = bin.readUInt16LE(off + i * 2);
      return out;
    }
    throw new Error('Unsupported componentType: ' + acc.componentType);
  }
  const humanNode = gltf.nodes.find((n) => n.name === 'Human');
  const mesh = gltf.meshes[humanNode.mesh];
  const byMat = new Map();
  for (const prim of mesh.primitives) {
    const matName = gltf.materials[prim.material].name;
    const pos = readAccessor(prim.attributes.POSITION);
    const indices = readAccessor(prim.indices);
    const triSet = new Set();
    for (let t = 0; t < indices.length; t += 3) {
      const s = [indices[t], indices[t + 1], indices[t + 2]].sort((x, y) => x - y);
      triSet.add(s[0] + ',' + s[1] + ',' + s[2]);
    }
    byMat.set(matName, { pos, indices, triSet, vertCount: pos.length / 3 });
  }
  return byMat;
}

const meshByMat = parseGlbMesh(glbBuf);
const matNames = skin.mats || [];

function evalRestPos(code, side = 0) {
  const arr = skin.bindings[code];
  const rec = arr[Math.min(side, arr.length - 1)];
  const [matIdx, i0, i1, i2, u, v, w] = rec;
  const prim = meshByMat.get(matNames[matIdx]);
  const P = prim.pos;
  return [
    u * P[i0 * 3] + v * P[i1 * 3] + w * P[i2 * 3],
    u * P[i0 * 3 + 1] + v * P[i1 * 3 + 1] + w * P[i2 * 3 + 1],
    u * P[i0 * 3 + 2] + v * P[i1 * 3 + 2] + w * P[i2 * 3 + 2],
  ];
}

test('奇經八脈：六條新增脈絡資料完整，且只參照既有的 364 個穴位代碼', () => {
  assert.equal(acData.points.length, 364);
  assert.ok(Array.isArray(acData.extraordinaryVessels), '缺少 extraordinaryVessels');
  assert.deepEqual(acData.extraordinaryVessels.map((v) => v.id), EXTRA_IDS);
  for (const v of acData.extraordinaryVessels) {
    assert.ok(v.name && v.course && v.summary && v.confluent && v.allCrossing, v.id + ' 簡介欄位不完整');
    assert.ok(Array.isArray(v.codes) && v.codes.length >= 1, v.id + ' 至少應有 1 個既有交會穴');
    for (const c of v.codes) {
      assert.ok(ptByCode.has(c), v.id + ' 參照了不存在的穴位: ' + c);
      assert.ok(pt3dByCode.has(c), v.id + ' 參照了 3D 資料不存在的穴位: ' + c);
    }
  }
});

test('奇經八脈 3D 路線：每條脈都有專屬顏色、合法 Human.body 真實三角形導引點、左右對稱且段長不超過 9.5cm', () => {
  const merMap = new Map(coords.meridians.map((m) => [m.id, m]));
  const colors = new Set();
  for (const id of EXTRA_IDS) {
    const m = merMap.get(id);
    assert.ok(m, 'acupoints-3d.json 缺少 ' + id);
    assert.match(m.color, /^#[0-9a-f]{6}$/i, id + ' 顏色格式不合法');
    assert.ok(!colors.has(m.color), id + ' 顏色與其他奇經重複');
    colors.add(m.color);
    assert.ok(Array.isArray(m.paths) && m.paths.length > 0, id + ' 沒有 paths');
    for (const path of m.paths) {
      for (const code of path) {
        const arr = skin.bindings[code];
        assert.ok(Array.isArray(arr) && arr.length > 0, id + ' 缺少 skin binding: ' + code);
        const isGuide = !pt3dByCode.has(code);
        for (let si = 0; si < arr.length; si++) {
          const [matIdx, i0, i1, i2, u, v, w] = arr[si];
          const prim = meshByMat.get(matNames[matIdx]);
          assert.ok(prim, '未知材質: ' + code);
          if (isGuide) {
            assert.equal(matIdx, 0, id + ' 導引點必須綁定 Human.body: ' + code);
            const key = [i0, i1, i2].sort((a, b) => a - b).join(',');
            assert.ok(prim.triSet.has(key), '導引點不是真實三角形: ' + code);
          }
          assert.ok(u >= -1e-4 && v >= -1e-4 && w >= -1e-4, '重心座標為負: ' + code);
          assert.ok(Math.abs(u + v + w - 1) < 0.002, '重心座標總和不為 1: ' + code);
        }
        if (isGuide && arr.length === 2) {
          const pr = evalRestPos(code, 0);
          const pl = evalRestPos(code, 1);
          assert.ok(Math.abs(pr[0] + pl[0]) < 0.006, '左右 X 不對稱: ' + code);
          assert.ok(Math.abs(pr[1] - pl[1]) < 0.006, '左右 Y 不對稱: ' + code);
          assert.ok(Math.abs(pr[2] - pl[2]) < 0.006, '左右 Z 不對稱: ' + code);
        }
      }
      for (let i = 1; i < path.length; i++) {
        const pa = evalRestPos(path[i - 1], 0);
        const pb = evalRestPos(path[i], 0);
        const d = Math.hypot(pa[0] - pb[0], pa[1] - pb[1], pa[2] - pb[2]);
        assert.ok(d <= 0.095, id + ' 段長過長: ' + path[i - 1] + '->' + path[i] + ' (' + (d * 100).toFixed(1) + 'cm)');
      }
    }
  }
});

test('UI 與路由：3D 下拉選單分組含奇經八脈、經絡規則含奇經八脈與八脈交會穴、SW 升級至 v90', () => {
  assert.match(pwaJs, /extraGroup.label = '奇經八脈'/);
  assert.match(pwaJs, /交會穴/);
  assert.match(m3dJs, /merCodeSetMap/);
  assert.match(html, /data-mer-3d-vessel-intro/);
  assert.match(html, /data-r-extraordinary/);
  for (const id of ['CV', 'GV', ...EXTRA_IDS]) {
    assert.ok(html.includes('#/3d/m/' + id), '經絡規則缺少 #/3d/m/' + id + ' 連結');
  }
  assert.match(swJs, /meridian-v102-/);
});
