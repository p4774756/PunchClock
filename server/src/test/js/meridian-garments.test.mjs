import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const { buildGarmentGeometry, garmentCuts } = await loadPublicModule('meridian-garments.js');

function readBody() {
  const buf = readFileSync(join(publicRoot, 'meridian-data/model/meridian-white-bikini-v19.glb'));
  const len = buf.readUInt32LE(12);
  const g = JSON.parse(buf.subarray(20, 20 + len).toString('utf8'));
  const bin = 28 + len;
  const types = {
    5120: [1, 'readInt8'], 5121: [1, 'readUInt8'], 5122: [2, 'readInt16LE'],
    5123: [2, 'readUInt16LE'], 5125: [4, 'readUInt32LE'], 5126: [4, 'readFloatLE'],
  };
  function accessor(i) {
    const a = g.accessors[i], v = g.bufferViews[a.bufferView];
    const size = { SCALAR: 1, VEC2: 2, VEC3: 3, VEC4: 4 }[a.type];
    const [bytes, reader] = types[a.componentType];
    const stride = v.byteStride || bytes * size;
    const off = bin + (v.byteOffset || 0) + (a.byteOffset || 0);
    const array = new Float64Array(a.count * size);
    for (let n = 0; n < a.count; n++) for (let c = 0; c < size; c++) {
      let value = buf[reader](off + n * stride + c * bytes);
      if (a.normalized && a.componentType === 5121) value /= 255;
      array[n * size + c] = value;
    }
    return {
      array, count: a.count,
      getX(n) { return array[n * size]; },
      getY(n) { return array[n * size + 1]; },
      getZ(n) { return array[n * size + 2]; },
      getComponent(n, c) { return array[n * size + c]; },
    };
  }
  const p = g.meshes.find((m) => m.name === 'base').primitives[0];
  return {
    geometry: {
      index: accessor(p.indices),
      attributes: {
        position: accessor(p.attributes.POSITION),
        normal: accessor(p.attributes.NORMAL),
        skinIndex: accessor(p.attributes.JOINTS_0),
        skinWeight: accessor(p.attributes.WEIGHTS_0),
      },
    },
    skeleton: { bones: g.skins[0].joints.map((i) => ({ name: g.nodes[i].name })) },
  };
}

const body = readBody();
const kinds = ['sport-top', 'classic-bottom', 'triangle-bottom', 'sport-bottom', 'bandeau-bottom'];
const built = new Map();
for (const kind of kinds) {
  const start = performance.now();
  built.set(kind, buildGarmentGeometry(body, kind));
  if (process.env.GARMENT_DEBUG) console.log(kind, Math.round(performance.now() - start), 'ms', built.get(kind)?.attributes.position.count, built.get(kind)?.index.count / 3);
}

function boundaries(geometry) {
  const p = geometry.attributes.position;
  const ids = new Map(), weld = [];
  for (let i = 0; i < p.count; i++) {
    const key = [p.getX(i), p.getY(i), p.getZ(i)].map((v) => Math.round(v * 100000)).join(',');
    if (!ids.has(key)) ids.set(key, ids.size);
    weld.push(ids.get(key));
  }
  const edges = new Map();
  const idx = geometry.index.array;
  for (let i = 0; i < idx.length; i += 3) for (let k = 0; k < 3; k++) {
    const a = weld[idx[i + k]], b = weld[idx[i + (k + 1) % 3]];
    const key = a < b ? a + ':' + b : b + ':' + a;
    edges.set(key, (edges.get(key) || 0) + 1);
  }
  const adj = new Map();
  for (const [key, n] of edges) if (n === 1) {
    const [a, b] = key.split(':');
    if (!adj.has(a)) adj.set(a, []);
    if (!adj.has(b)) adj.set(b, []);
    adj.get(a).push(b); adj.get(b).push(a);
  }
  let loops = 0;
  const seen = new Set();
  for (const start of adj.keys()) {
    if (seen.has(start)) continue;
    loops++;
    const stack = [start];
    while (stack.length) {
      const n = stack.pop();
      if (seen.has(n)) continue;
      seen.add(n);
      stack.push(...adj.get(n));
    }
  }
  return { loops, irregular: [...adj.values()].filter((a) => a.length !== 2).length };
}

test('運動上衣與四款下身由身體表面產生，骨架權重有效', () => {
  for (const kind of kinds) {
    const g = built.get(kind);
    assert.ok(g, kind);
    for (const [name, a] of Object.entries(g.attributes)) {
      assert.ok(Array.from(a.array).every(Number.isFinite), kind + ' ' + name);
    }
    const w = g.attributes.skinWeight;
    for (let i = 0; i < w.count; i++) {
      const sum = w.getX(i) + w.getY(i) + w.getZ(i) + w.getW(i);
      assert.ok(Math.abs(sum - 1) < 0.01, kind + ' 權重 ' + sum);
    }
    const p = g.attributes.position;
    let minX = Infinity, maxX = -Infinity;
    for (let i = 0; i < p.count; i++) {
      minX = Math.min(minX, p.getX(i));
      maxX = Math.max(maxX, p.getX(i));
    }
    assert.ok(Math.abs(minX + maxX) < 0.008, kind + ' 左右對稱 ' + minX + ' ' + maxX);
  }
});

test('服裝只有預定的開口：領口、袖口、腰口、下擺與褲口，沒有破洞', () => {
  for (const kind of kinds) {
    const b = boundaries(built.get(kind));
    assert.equal(b.irregular, 0, kind + ' 邊緣異常');
    assert.equal(b.loops, kind === 'sport-top' ? 4 : 3, kind + ' 開口數');
  }
});

test('四款下身完整覆蓋胯下與臀下，運動上衣保留完整胸口與肩帶', () => {
  const inside = (kind, x, y, z) => garmentCuts(kind).fields.every((f) => f(x, y, z, 0) >= 0);
  const pos = body.geometry.attributes.position;
  for (const kind of kinds.filter((k) => k.endsWith('-bottom'))) {
    let checked = 0;
    for (let i = 0; i < pos.count; i++) {
      const x = pos.getX(i), y = pos.getY(i), z = pos.getZ(i);
      if (Math.abs(x) < 0.025 && y > 0.798 && y < 0.925) {
        assert.ok(inside(kind, x, y, z), kind + ' 中央缺口 ' + [x, y, z].join(','));
        checked++;
      }
    }
    assert.ok(checked > 100, kind);
  }
  for (const side of [-1, 1]) {
    assert.ok(inside('sport-top', side * 0.070, 1.19, -0.16));
    assert.ok(inside('sport-top', side * 0.088, 1.39, 0.005));
    assert.ok(!inside('sport-top', side * 0.16, 1.32, -0.02));
  }
  assert.ok(!inside('sport-top', 0, 1.32, -0.09));
});

test('新服裝程式可離線使用', () => {
  const sw = readFileSync(join(publicRoot, 'meridian-sw.js'), 'utf8');
  assert.ok(sw.includes("JS_BASE + '/meridian-garments.js',"));
  assert.ok(sw.includes("url.pathname === JS_BASE + '/meridian-garments.js'"));
});
