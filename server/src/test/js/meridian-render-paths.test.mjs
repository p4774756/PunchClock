import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import vm from 'node:vm';

const publicRoot = join(process.cwd(), 'server/src/main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');
const coords = JSON.parse(read('meridian-data/acupoints-3d.json'));
const skin = JSON.parse(read('meridian-data/acupoints-3d-skin-v16.json'));
const src = read('js/meridian-3d.js');
const modUrl = (p) => pathToFileURL(join(publicRoot, p)).href;
const THREE = await import(modUrl('js/vendor/three.module.min.js'));
const { mergeGeometries } = await import(modUrl('js/vendor/BufferGeometryUtils.js'));
const renderer = await import(modUrl('js/meridian-3d.js'));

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
    byMat.set(matName, { pos, indices, triSet, usedVertices: new Set(indices), vertCount: pos.length / 3 });
  }
  return byMat;
}


const meshByMat = parseGlbMesh(readFileSync(join(publicRoot, 'meridian-data/model/meridian-white-bikini-v19.glb')));

function extract(name, indent = 2) {
  const pad = ' '.repeat(indent);
  const a = src.indexOf('\n' + pad + 'function ' + name + '(');
  assert.ok(a >= 0, '找不到 renderer 函式 ' + name);
  const inlineEnd = src.indexOf('\n', a + 1);
  const line = src.slice(a + 1, inlineEnd);
  if (line.trimEnd().endsWith('}')) return line;
  const end = src.indexOf('\n' + pad + '}\n', inlineEnd);
  assert.ok(end >= 0, name);
  return src.slice(a + 1, end + pad.length + 2);
}

function makeRenderer(bind) {
  const segments = [];
  const skinPrimByMat = new Map();
  const identity = new THREE.Matrix4();
  for (const [name, mesh] of meshByMat) {
    skinPrimByMat.set(name, {
      matrixWorld: identity,
      getVertexPosition(i, target) {
        assert.ok(Number.isInteger(i) && i >= 0 && i < mesh.vertCount, '無效頂點 ' + i);
        return target.set(mesh.pos[i * 3], mesh.pos[i * 3 + 1], mesh.pos[i * 3 + 2]);
      },
    });
  }
  const ctx = vm.createContext({
    THREE, mergeGeometries, coordsData: coords, skinBindData: bind, scene: new THREE.Group(),
    markers: [], hitMeshes: [], byCode: new Map(), merColorMap: new Map(), merPathMap: new Map(),
    merCodeSetMap: new Map(), merExtraSet: new Set(), markerGroup: null, lineGroup: null,
    selectRing: null, activeCode: null, skinPrimByMat,
    DEFAULT_MERIDIAN_COLOR: '#f5d061', DOT_SURFACE_OFFSET: 0.0036, LINE_SURFACE_OFFSET: 0.0052,
    OPP_SUFFIX: '@opp', OVERVIEW_RADIUS: 0.0017, OVERVIEW_EXTRA_RADIUS: 0.001, HIT_RADIUS: 0.0155,
    _tv0: new THREE.Vector3(), _tv1: new THREE.Vector3(), _tv2: new THREE.Vector3(),
    _tp: new THREE.Vector3(), _te1: new THREE.Vector3(), _te2: new THREE.Vector3(), _tn: new THREE.Vector3(),
    disposeLineCache() {}, refreshHighlights() {}, isPoseNeutral: () => false, bodyMeshes: [], bodyRaycaster: null,
  });
  const common = [extract('hexColor', 0), extract('clamp', 0)].join('\n');
  const arcApi = vm.createContext({ ...ctx });
  vm.runInContext(common + '\n' + extract('sampleSurfaceArc'), arcApi);
  ctx.sampleSurfaceArc = (a, na, b, nb, steps) => {
    segments.push({ a: a.clone(), b: b.clone() });
    return arcApi.sampleSurfaceArc(a, na, b, nb, steps);
  };
  const names = [
    'updateAcupointPositions', 'buildMarkers', 'pathNodeCode', 'pathNodeMarker', 'collectLiveByCode',
    'isUsablePathMarker', 'buildMeridianTubeGeometries', 'buildSingleMeridianLines', 'buildOverviewLines',
  ];
  vm.runInContext(common + '\n' + names.map((n) => extract(n)).join('\n'), ctx);
  ctx.buildMarkers();
  ctx.updateAcupointPositions();
  return { ctx, segments, live: ctx.collectLiveByCode() };
}

function assertNotFloor(p, label) {
  const v = new THREE.Vector3(p.x, p.y, p.z);
  assert.ok([v.x, v.y, v.z].every(Number.isFinite), label + ' 座標無效');
  assert.ok(v.length() >= 0.1, label + ' 接近原點 ' + v.toArray());
  assert.ok(v.y >= -0.04, label + ' 低於地板 ' + v.toArray());
  if (v.y < 0.1) {
    // 足部穴位本來就低於 0.1；只接受靠近左右腳的真實穴位。
    const nearFoot = coords.points.some((pt) => pt.pts.some((q) =>
      q[1] < 0.1 && Math.abs(q[0]) > 0.04 && Math.hypot(v.x - q[0], v.y - q[1], v.z - q[2]) < 0.15));
    assert.ok(nearFoot && Math.abs(v.x) > 0.04, label + ' 落在地板而非足部 ' + v.toArray());
  }
}

function expectedSurface(raw, side, label) {
  assert.equal(typeof raw, 'string', label);
  assert.match(raw, /^[^@\s]+(?:@opp)?$/, label + ' 節點語法錯誤');
  const opp = raw.endsWith('@opp');
  const code = opp ? raw.slice(0, -4) : raw;
  const arr = skin.bindings[code];
  assert.ok(arr && arr.length, label + ' 缺少皮膚綁定');
  const pt = coords.points.find((p) => p.code === code);
  if (pt) assert.equal(arr.length, pt.pts.length, label + ' 左右側數量不一致');
  let idx = side;
  if (arr.length === 1) idx = 0;
  else if (opp) idx = side === 0 ? 1 : 0;
  const rec = arr[idx];
  assert.ok(rec, label + ' 此側沒有綁定');
  const [mi, i0, i1, i2, u, v, w, off] = rec;
  const mesh = meshByMat.get(skin.mats[mi]);
  assert.ok(mesh, label);
  const indices = [i0, i1, i2];
  assert.ok(indices.every((i) => Number.isInteger(i) && i >= 0 && i < mesh.vertCount), label + ' 頂點不存在');
  // 部分既有穴位直接綁在單一模型頂點上。
  const atVertex = i0 === i1 && i1 === i2 && mesh.usedVertices.has(i0);
  assert.ok(atVertex || mesh.triSet.has([...indices].sort((x, y) => x - y).join(',')), label + ' 不是模型三角形');
  assert.ok(Math.abs(u + v + w - 1) < 0.002 && Math.min(u, v, w) >= -1e-4, label + ' 重心座標錯誤');
  assert.ok(Math.abs(off) <= 0.01, label + ' 偏離表面');
  const vertex = (i) => new THREE.Vector3().fromArray(mesh.pos, i * 3);
  const surface = new THREE.Vector3()
    .addScaledVector(vertex(i0), u).addScaledVector(vertex(i1), v).addScaledVector(vertex(i2), w);
  return { surface, arr, idx, code, opp };
}

function checkGeometry(group, label, allowEmpty = false) {
  if (!allowEmpty) assert.ok(group.children.length > 0, label + ' 沒有產生線條');
  for (const child of group.children) {
    const pos = child.geometry.attributes.position;
    assert.ok(pos.count > 0, label);
    for (let i = 0; i < pos.count; i++) {
      const x = pos.getX(i), y = pos.getY(i), z = pos.getZ(i);
      if (!Number.isFinite(x + y + z) || Math.hypot(x, y, z) < 0.08 || y < -0.05
          || (y < 0.06 && Math.abs(x) < 0.025)) {
        assert.fail(label + ' 管線頂點接近原點或地板中心：' + [x, y, z]);
      }
    }
    child.geometry.dispose();
  }
}

function checkSegments(segments, label) {
  assert.ok(segments.length > 0, label + ' 沒有線段');
  for (const s of segments) {
    assertNotFloor(s.a, label);
    assertNotFloor(s.b, label);
    assert.ok(s.a.distanceTo(s.b) < 0.25, label + ' 線段過長 ' + s.a.distanceTo(s.b));
  }
}

test('3D renderer：全部十二正經、任督、奇經與左右兩側節點都落在模型表面', () => {
  const { ctx, segments, live } = makeRenderer(skin);
  const ids = [...ctx.merPathMap.keys()].filter((id) => ctx.merPathMap.get(id).length);
  assert.deepEqual(
    [...ids].sort(),
    ['LU','LI','ST','SP','HT','SI','BL','KI','PC','TE','GB','LR','CV','GV','CHONG','DAI','YINWEI','YANGWEI','YINQIAO','YANGQIAO'].sort(),
  );
  assert.equal(renderer.skinBindingsCoverPaths(coords, skin), true);
  for (const id of ids) {
    let expectedSegments = 0;
    for (const path of ctx.merPathMap.get(id)) {
      const maxSides = Math.max(...path.map((raw) => (skin.bindings[raw.replace(/@opp$/, '')] || []).length));
      for (let side = 0; side < 2; side++) {
        for (const raw of path) {
          const label = id + ' ' + raw + ' side ' + side;
          const expected = expectedSurface(raw, side, label);
          const mk = ctx.pathNodeMarker(live, raw, side);
          assert.ok(mk, label + ' 無法解析');
          assert.equal(mk.resolved, true, label + ' 尚未更新皮膚位置');
          assert.equal(mk.code, expected.code, label);
          assert.equal(mk.side, expected.idx, label);
          assert.ok(mk.surface.distanceTo(expected.surface) <= 0.01, label + ' 不在皮膚表面');
          assertNotFloor(mk.surface, label);
          if (expected.arr.length === 1) {
            assert.ok(Math.abs(expected.surface.x) < 0.01, label + ' 單側資料卻不在中線');
          } else if (Math.abs(expected.surface.x) > 0.01) {
            assert.equal(Math.sign(expected.surface.x), expected.idx === 0 ? 1 : -1, label + ' 左右側錯誤');
          }
        }
      }
      expectedSegments += (path.length - 1) * maxSides;
    }
    segments.length = 0;
    const group = ctx.buildSingleMeridianLines(id);
    assert.equal(segments.length, expectedSegments, id + ' 有遺漏或重複線段');
    checkSegments(segments, id);
    checkGeometry(group, id);
    segments.length = 0;
  }
  segments.length = 0;
  const overview = ctx.buildOverviewLines();
  const total = ids.reduce((n, id) => n + ctx.merPathMap.get(id).reduce((sum, path) =>
    sum + (path.length - 1) * Math.max(...path.map((raw) => skin.bindings[raw.replace(/@opp$/, '')].length)), 0), 0);
  assert.equal(segments.length, total, '全部經絡應畫出所有線段');
  checkSegments(segments, '全部經絡');
  checkGeometry(overview, '全部經絡');
});

function staleSkin() {
  const stale = structuredClone(skin);
  for (const code of Object.keys(stale.bindings)) {
    if (/N\d+$/.test(code)) delete stale.bindings[code];
  }
  return stale;
}

test('舊快取缺少導引點時會重新取得皮膚綁定，且不會畫出連向地板的線', async () => {
  const stale = staleSkin();
  assert.ok(Object.keys(stale.bindings).length < Object.keys(skin.bindings).length);
  assert.equal(renderer.skinBindingsCoverPaths(coords, stale), false);

  const calls = [];
  const recovered = await renderer.refreshIncompleteSkinBindings(coords, stale, async (url, opts) => {
    calls.push({ url, opts });
    return { ok: true, json: async () => skin };
  });
  assert.equal(recovered, skin);
  assert.equal(calls.length, 1);
  assert.match(calls[0].url, /^\/meridian-data\/acupoints-3d-skin-v16\.json\?refresh=/);
  assert.equal(await renderer.refreshIncompleteSkinBindings(coords, skin, () => assert.fail('不應重複下載')), skin);
  assert.equal(await renderer.refreshIncompleteSkinBindings(coords, stale, async () => { throw new Error('offline'); }), stale);
  assert.match(src, /skinBindData = await refreshIncompleteSkinBindings\(coordsData, skinBindData\)/);

  const { ctx, segments } = makeRenderer(stale);
  for (const id of ctx.merPathMap.keys()) {
    if (!ctx.merPathMap.get(id).length) continue;
    const group = ctx.buildSingleMeridianLines(id);
    checkGeometry(group, '舊快取 ' + id, true);
  }
  checkGeometry(ctx.buildOverviewLines(), '舊快取 全部經絡');
  checkSegments(segments, '舊快取');

  const fresh = makeRenderer(recovered);
  checkGeometry(fresh.ctx.buildSingleMeridianLines('BL'), '恢復後 BL');
  checkSegments(fresh.segments, '恢復後 BL');
});

test('Service Worker：皮膚綁定與穴位座標一樣先連網，離線時使用快取', async () => {
  const listeners = {};
  const stored = new Map();
  const skinPath = '/meridian-data/acupoints-3d-skin-v16.json';
  stored.set(skinPath, new Response('old'));
  let online = true;
  const cache = {
    match: async (key) => stored.get(typeof key === 'string' ? key : new URL(key.url).pathname),
    put: async (key, value) => { stored.set(key, value); },
  };
  const self = {
    location: { origin: 'https://example.test' },
    addEventListener: (type, fn) => { listeners[type] = fn; },
  };
  vm.runInNewContext(read('meridian-sw.js').replaceAll('{{SERVER_ASSET_QUERY}}', 'test').replaceAll('{{SERVER_JS_BASE}}', '/js'), {
    self, URL, Response,
    caches: { open: async () => cache, match: async (key) => cache.match(key) },
    fetch: async () => { if (!online) throw new Error('offline'); return new Response('new'); },
  });
  const request = async () => {
    let result;
    listeners.fetch({ request: { url: 'https://example.test' + skinPath, method: 'GET', mode: 'cors' }, respondWith: (p) => { result = p; } });
    return (await result).text();
  };
  assert.equal(await request(), 'new');
  await new Promise((r) => setTimeout(r, 0));
  online = false;
  assert.equal(await request(), 'new');

  const css = read('css/meridian-pwa.css');
  const rule = css.match(/\.mer-3d-stage:has\(([\s\S]*?)\)\s*\.mer-3d-vessel-intro\s*\{([^}]*)\}/);
  assert.ok(rule, '缺少側邊面板與經絡簡介的互斥樣式');
  for (const name of ['view', 'layers', 'pose', 'outfit']) assert.ok(rule[1].includes('[data-mer-3d-' + name + '-panel]:not([hidden])'), name);
  assert.match(rule[2], /display:\s*none\s*!important/);
});
