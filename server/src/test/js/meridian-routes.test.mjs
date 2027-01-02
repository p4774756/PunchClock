import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const publicRoot = join(process.cwd(), 'server/src/main/resources/public');
const coords = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints-3d.json'), 'utf8'));
const skin = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints-3d-skin-v16.json'), 'utf8'));
const glbBuf = readFileSync(join(publicRoot, 'meridian-data/model/meridian-white-bikini-v19.glb'));

function parseGlbMesh(buf) {
  const jsonLen = buf.readUInt32LE(12);
  const gltf = JSON.parse(buf.subarray(20, 20 + jsonLen).toString('utf8'));
  const binStart = 20 + jsonLen + 8;
  const bin = buf.subarray(binStart);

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
      const a = indices[t], b = indices[t + 1], c = indices[t + 2];
      const s = [a, b, c].sort((x, y) => x - y);
      triSet.add(s[0] + ',' + s[1] + ',' + s[2]);
    }
    byMat.set(matName, { pos, indices, triSet, vertCount: pos.length / 3 });
  }
  return byMat;
}

const meshByMat = parseGlbMesh(glbBuf);
const ptByCode = new Map(coords.points.map((p) => [p.code, p]));
const matNames = skin.mats || [];

// 路線節點「LI20@opp」表示取該點另一側（左右互換）的位置
const nodeCode = (c) => (typeof c === 'string' && c.endsWith('@opp') ? c.slice(0, -4) : c);
const nodeSide = (c, side) => {
  const opp = typeof c === 'string' && c.endsWith('@opp');
  const arr = skin.bindings[nodeCode(c)];
  if (opp && arr && arr.length > 1) return side === 0 ? 1 : 0;
  return side;
};

function evalRestPos(code, side = 0) {
  const arr = skin.bindings[code];
  if (arr && arr.length) {
    const rec = arr[Math.min(side, arr.length - 1)];
    const [matIdx, i0, i1, i2, u, v, w] = rec;
    const prim = meshByMat.get(matNames[matIdx]);
    if (prim) {
      const P = prim.pos;
      return [
        u * P[i0 * 3] + v * P[i1 * 3] + w * P[i2 * 3],
        u * P[i0 * 3 + 1] + v * P[i1 * 3 + 1] + w * P[i2 * 3 + 1],
        u * P[i0 * 3 + 2] + v * P[i1 * 3 + 2] + w * P[i2 * 3 + 2],
      ];
    }
  }
  const pt = ptByCode.get(code);
  if (pt) return pt.pts[Math.min(side, pt.pts.length - 1)].slice(0, 3);
  throw new Error('Missing point: ' + code);
}

test('全部 14 條經絡路線的每個節點（含導引點）皆有合法的真實三角形貼膚綁定', () => {
  const expectedMeridians = ['LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE', 'GB', 'LR', 'GV', 'CV'];
  const merMap = new Map(coords.meridians.map((m) => [m.id, m]));
  for (const id of expectedMeridians) {
    assert.ok(merMap.has(id), '缺少經絡: ' + id);
    const m = merMap.get(id);
    assert.ok(Array.isArray(m.paths) && m.paths.length > 0, id + ' 沒有 paths');
    for (const path of m.paths) {
      for (const raw of path) {
        const code = nodeCode(raw);
        const arr = skin.bindings[code];
        assert.ok(Array.isArray(arr) && arr.length > 0, '缺少 skin binding: ' + code);
        const isGuide = !ptByCode.has(code);
        for (let si = 0; si < arr.length; si++) {
          const [matIdx, i0, i1, i2, u, v, w] = arr[si];
          const prim = meshByMat.get(matNames[matIdx]);
          assert.ok(prim, '未知材質: ' + matIdx + ' (' + code + ')');
          assert.ok(i0 >= 0 && i0 < prim.vertCount && i1 >= 0 && i1 < prim.vertCount && i2 >= 0 && i2 < prim.vertCount,
            '頂點索引超界: ' + code);
          assert.ok(u >= -1e-4 && v >= -1e-4 && w >= -1e-4, '重心座標為負: ' + code);
          assert.ok(Math.abs(u + v + w - 1) < 0.002, '重心座標總和不等於 1: ' + code);
          const isNewGuide = isGuide && !code.startsWith('PCW');
          if (isNewGuide || (i0 !== i1 && i1 !== i2 && i0 !== i2)) {
            const key = [i0, i1, i2].sort((a, b) => a - b).join(',');
            assert.ok(prim.triSet.has(key), '綁定頂點不屬於同一個真實三角形: ' + code + ' side=' + si + ' (' + key + ')');
          }
        }
        // Bilateral guide points must be symmetric left/right
        if (isGuide && arr.length === 2) {
          const pr = evalRestPos(code, 0);
          const pl = evalRestPos(code, 1);
          assert.ok(Math.abs(pr[0] + pl[0]) < 0.006, '導引點左右 X 不對稱: ' + code);
          assert.ok(Math.abs(pr[1] - pl[1]) < 0.006, '導引點左右 Y 不對稱: ' + code);
          assert.ok(Math.abs(pr[2] - pl[2]) < 0.006, '導引點左右 Z 不對稱: ' + code);
        }
      }
    }
  }
});

test('全部 14 條經絡路線相鄰兩點（含導引點）距離皆不超過 9.5 公分，避免兩點直接拉直線', () => {
  const MAX_SEG_M = 0.095;
  for (const m of coords.meridians) {
    for (let pi = 0; pi < (m.paths || []).length; pi++) {
      const path = m.paths[pi];
      for (let i = 1; i < path.length; i++) {
        const a = path[i - 1], b = path[i];
        const pa = evalRestPos(nodeCode(a), nodeSide(a, 0));
        const pb = evalRestPos(nodeCode(b), nodeSide(b, 0));
        const d = Math.hypot(pa[0] - pb[0], pa[1] - pb[1], pa[2] - pb[2]);
        assert.ok(d <= MAX_SEG_M,
          `${m.id} path[${pi}] ${a}->${b} 距離 ${(d * 100).toFixed(1)}cm 超過 ${MAX_SEG_M * 100}cm`);
      }
    }
  }
});

test('meridian-3d.js 自動從經絡 paths 註冊導引點並升級快取至 meridian-v88', () => {
  const js = readFileSync(join(publicRoot, 'js/meridian-3d.js'), 'utf8');
  assert.match(js, /guideSeen/);
  assert.ok(!js.includes("'PCW1', 'PCW2', 'HTW1'"), '不應再寫死 5 個導引點陣列');
  const sw = readFileSync(join(publicRoot, 'meridian-sw.js'), 'utf8');
  assert.match(sw, /meridian-v111-/);
});

test('LU6 孔最左右兩側皆位於 LU5–LU9 連線附近，且在 LU5 與 LU7 之間', () => {
  const distToLine = (p, a, b) => {
    const ab = b.map((v, i) => v - a[i]);
    const ap = p.map((v, i) => v - a[i]);
    const t = ap.reduce((sum, v, i) => sum + v * ab[i], 0) / ab.reduce((sum, v) => sum + v * v, 0);
    return Math.hypot(...p.map((v, i) => v - (a[i] + t * ab[i])));
  };
  const stored = (code, side) => ptByCode.get(code).pts[side].slice(0, 3);
  const lu = coords.meridians.find((m) => m.id === 'LU');
  const path = lu.paths.find((p) => p.includes('LU6'));
  assert.ok(path, '肺經缺少 LU6');
  const segment = path.slice(path.indexOf('LU5'), path.indexOf('LU7') + 1);

  for (const side of [0, 1]) {
    for (const get of [
      (code) => stored(code, side),
      (code) => evalRestPos(code, side),
    ]) {
      const a = get('LU5'), p = get('LU6'), w = get('LU7'), b = get('LU9');
      const d = distToLine(p, a, b);
      assert.ok(d < 0.003, 'LU6 side=' + side + ' 距離 LU5–LU9 連線 ' + d.toFixed(4) + 'm');
      assert.ok(p[1] < a[1] && p[1] > w[1], 'LU6 應在 LU5 與 LU7 之間');
      assert.ok(Math.abs(p[0]) > Math.abs(a[0]) && Math.abs(p[0]) < Math.abs(w[0]),
        'LU6 應位於 LU5 與 LU7 的橈向位置之間');
    }
    for (let i = 0; i < segment.length; i++) {
      const p = evalRestPos(segment[i], side);
      assert.equal(skin.bindings[segment[i]][side][0], 0, segment[i] + ' 應綁定 Human.body');
      if (segment[i] !== 'LU7') {
        const d = distToLine(p, evalRestPos('LU5', side), evalRestPos('LU9', side));
        assert.ok(d < 0.003, segment[i] + ' side=' + side + ' 偏離前臂肺經路線 ' + d.toFixed(4) + 'm');
      }
      if (i > 0) {
        const prev = evalRestPos(segment[i - 1], side);
        assert.ok(p[1] < prev[1], segment[i] + ' 應依序往手腕前進');
        assert.ok(Math.abs(p[0]) >= Math.abs(prev[0]) - 0.0005, segment[i] + ' 不應向尺側內凹');
      }
    }
  }
  const r = evalRestPos('LU6', 0), l = evalRestPos('LU6', 1);
  assert.ok(Math.abs(r[0] + l[0]) < 0.001 && Math.abs(r[1] - l[1]) < 0.001 && Math.abs(r[2] - l[2]) < 0.001,
    'LU6 左右應對稱');
});

test('大腸經在人中（GV26）左右交叉：左側路線經 GV26 接到右側迎香，右側路線接到左側迎香', () => {
  const li = coords.meridians.find((m) => m.id === 'LI');
  assert.equal(li.paths.length, 1);
  const path = li.paths[0];
  const gi = path.indexOf('GV26');
  assert.ok(gi > 0, '大腸經路線應經過人中 GV26');
  assert.equal(path[path.length - 1], 'LI20@opp', '大腸經終點應為對側迎香 LI20@opp');
  assert.ok(gi < path.length - 1, 'GV26 應在終點之前');
  // 口角旁（禾髎附近 LIG8）之後才交人中
  assert.ok(path.indexOf('LIG8') < gi, '應先到口角旁再交人中');
  const g = evalRestPos('GV26', 0);
  assert.ok(Math.abs(g[0]) < 0.002, 'GV26 應在正中線');
  for (const side of [0, 1]) {
    const start = evalRestPos(path[0], side);
    const before = evalRestPos(nodeCode(path[gi - 1]), nodeSide(path[gi - 1], side));
    const endRaw = path[path.length - 1];
    const end = evalRestPos(nodeCode(endRaw), nodeSide(endRaw, side));
    const sameLI20 = evalRestPos('LI20', side);
    const oppLI20 = evalRestPos('LI20', side === 0 ? 1 : 0);
    assert.ok(Math.sign(before[0]) === Math.sign(start[0]), '交人中之前應留在起始側 side=' + side);
    assert.ok(Math.hypot(...end.map((v, i) => v - oppLI20[i])) < 1e-6, '終點應為對側 LI20 side=' + side);
    assert.ok(Math.sign(end[0]) !== Math.sign(start[0]), '終點應在起始側的對側 side=' + side);
    assert.ok(Math.hypot(...end.map((v, i) => v - sameLI20[i])) > 0.02, '終點不應是同側 LI20');
  }
  // LI20 穴位標記本身不動：仍是左右各一、對稱
  const l0 = evalRestPos('LI20', 0), l1 = evalRestPos('LI20', 1);
  assert.ok(l0[0] > 0 && l1[0] < 0 && Math.abs(l0[0] + l1[0]) < 0.002);
  const js = readFileSync(join(publicRoot, 'js/meridian-3d.js'), 'utf8');
  assert.match(js, /@opp/, 'renderer 應支援 @opp 左右互換節點');
});

test('「全部經絡」總覽會畫出十二正經、任督與六條奇經的路線', () => {
  const js = readFileSync(join(publicRoot, 'js/meridian-3d.js'), 'utf8');
  assert.match(js, /function buildOverviewLines\(\)/);
  assert.match(js, /if \(meridianId === 'all'\) return 'all';/);
  assert.ok(!/const key = \(!meridianId \|\| meridianId === 'all'/.test(js), '總覽不應再略過畫線');
  assert.match(js, /mergeGeometries\(/);
  const ids = coords.meridians.filter((m) => (m.paths || []).length).map((m) => m.id);
  for (const id of ['LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE', 'GB', 'LR', 'GV', 'CV',
    'CHONG', 'DAI', 'YINWEI', 'YANGWEI', 'YINQIAO', 'YANGQIAO']) {
    assert.ok(ids.includes(id), '總覽應包含 ' + id);
  }
  // 六條奇經在總覽中較細、較淡
  assert.match(js, /OVERVIEW_EXTRA_RADIUS/);
  assert.match(js, /kind === 'extra' \? 0\.42 : 0\.9/);
});
