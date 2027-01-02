import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, existsSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

const mod = await loadPublicModule('meridian-3d.js');

test('解剖圖層常數與體表模式正規化', () => {
  assert.deepEqual(mod.SKIN_MODES, ['opaque', 'translucent', 'hidden']);
  assert.equal(mod.DEFAULT_SKIN_MODE, 'opaque');
  assert.equal(mod.TRANSLUCENT_SKIN_OPACITY, 0.28);
  assert.equal(mod.ANATOMY_URLS.muscles, '/meridian-data/model/anatomy-muscles-v2.glb');
  assert.equal(mod.ANATOMY_URLS.skeleton, '/meridian-data/model/anatomy-skeleton-v3.glb');
  assert.equal(mod.ANATOMY_URLS.organs, '/meridian-data/model/anatomy-organs-v1.glb');

  for (const ok of ['opaque', 'translucent', 'hidden']) {
    assert.equal(mod.normalizeSkinMode(ok), ok);
  }
  for (const bad of [null, undefined, '', 'OPAQUE', 'wireframe', 0, {}]) {
    assert.equal(mod.normalizeSkinMode(bad), 'opaque');
  }
});

test('isAnatomyModeActive：預設不啟用，開啟骨骼／臟腑或切換體表透明度即啟用', () => {
  assert.equal(mod.isAnatomyModeActive({ skin: 'opaque', muscles: false, skeleton: false, organs: false }), false);
  assert.equal(mod.isAnatomyModeActive({ skin: 'opaque', muscles: true, skeleton: false, organs: false }), true);
  assert.equal(mod.isAnatomyModeActive({ skin: 'translucent', skeleton: false, organs: false }), true);
  assert.equal(mod.isAnatomyModeActive({ skin: 'hidden', skeleton: false, organs: false }), true);
  assert.equal(mod.isAnatomyModeActive({ skin: 'opaque', skeleton: true, organs: false }), true);
  assert.equal(mod.isAnatomyModeActive({ skin: 'opaque', skeleton: false, organs: true }), true);
  assert.equal(mod.isAnatomyModeActive(null), false);
});

test('nextAnatomyLayerState：體表不透明時開啟骨骼或臟腑自動切為半透明', () => {
  const sm = mod.nextAnatomyLayerState({ skin: 'opaque', muscles: false, skeleton: false, organs: false }, { muscles: true });
  assert.deepEqual(sm, { skin: 'translucent', muscles: true, skeleton: false, organs: false });
  const s1 = mod.nextAnatomyLayerState({ skin: 'opaque', muscles: false, skeleton: false, organs: false }, { skeleton: true });
  assert.deepEqual(s1, { skin: 'translucent', muscles: false, skeleton: true, organs: false });

  // 手動切回不透明或隱藏仍尊重使用者選擇
  const s2 = mod.nextAnatomyLayerState(s1, { skin: 'hidden' });
  assert.deepEqual(s2, { skin: 'hidden', muscles: false, skeleton: true, organs: false });

  // 已在隱藏模式下再開臟腑，不蓋掉隱藏
  const s3 = mod.nextAnatomyLayerState(s2, { organs: true });
  assert.deepEqual(s3, { skin: 'hidden', muscles: false, skeleton: true, organs: true });

  // 若明確同時指定 skin: 'opaque' 則不自動改半透明
  const s4 = mod.nextAnatomyLayerState({ skin: 'opaque', skeleton: false, organs: false }, { organs: true, skin: 'opaque' });
  assert.deepEqual(s4, { skin: 'opaque', muscles: false, skeleton: false, organs: true });

  // 全部關掉且體表回不透明 -> 退出解剖模式
  const s5 = mod.nextAnatomyLayerState(s3, { skeleton: false, organs: false, skin: 'opaque' });
  assert.deepEqual(s5, { skin: 'opaque', muscles: false, skeleton: false, organs: false });
  assert.equal(mod.isAnatomyModeActive(s5), false);
});

test('meridian.html 包含圖層按鈕、體表／骨骼／臟腑控制、固定自然站姿提示與 BodyParts3D CC BY 4.0 署名', () => {
  const html = read('meridian.html');
  assert.ok(html.includes('data-mer-3d-layers-toggle') && html.includes('aria-controls="mer-3d-layers-panel"') && html.includes('>圖層</span></button>'));
  assert.ok(html.includes('id="mer-3d-layers-panel"') && html.includes('data-mer-3d-layers-panel'));
  assert.ok(html.includes('data-mer-3d-skin-mode="opaque"') && html.includes('>不透明</button>'));
  assert.ok(html.includes('data-mer-3d-skin-mode="translucent"') && html.includes('>半透明</button>'));
  assert.ok(html.includes('data-mer-3d-skin-mode="hidden"') && html.includes('>隱藏</button>'));
  assert.ok(html.includes('data-mer-3d-anatomy="muscles"') && html.includes('>肌肉</button>'));
  assert.ok(html.includes('data-mer-3d-anatomy="skeleton"') && html.includes('>骨骼</button>'));
  assert.ok(html.includes('data-mer-3d-anatomy="organs"') && html.includes('>臟腑</button>'));
  assert.ok(html.includes('解剖圖層固定於自然站姿'));
  assert.ok(html.includes('href="https://dbarchive.biosciencedbc.jp/en/bodyparts3d/lic.html"'));
  assert.ok(html.includes('target="_blank" rel="noopener noreferrer">BodyParts3D, © The Database Center for Life Science (CC BY 4.0)</a>'));
  assert.match(read('meridian-sw.js'), /meridian-v109-/);
});

test('meridian-sw.js 將解剖 GLB 模型納入 MODEL_CACHE 按需快取', () => {
  const sw = read('meridian-sw.js');
  const start = sw.indexOf('function isModelAsset(pathname)');
  const end = sw.indexOf('}', start);
  const fn = new Function(sw.slice(start, end + 1) + '; return isModelAsset;')();
  assert.equal(fn('/meridian-data/model/meridian-white-bikini-v19.glb'), true);
  assert.equal(fn('/meridian-data/model/anatomy-muscles-v2.glb'), true);
  assert.equal(fn('/meridian-data/model/anatomy-skeleton-v3.glb'), true);
  assert.equal(fn('/meridian-data/model/anatomy-organs-v1.glb'), true);
  assert.equal(fn('/meridian-data/acupoints-3d.json'), false);
});

test('骨骼與臟腑 GLB 模型檔存在、格式有效且體積合理', () => {
  for (const rel of ['meridian-data/model/anatomy-muscles-v2.glb', 'meridian-data/model/anatomy-skeleton-v3.glb', 'meridian-data/model/anatomy-organs-v1.glb']) {
    const full = join(publicRoot, rel);
    assert.equal(existsSync(full), true, rel + ' 應存在');
    const st = statSync(full);
    assert.ok(st.size > 100_000 && st.size < 4_000_000, rel + ' 大小應在 100KB~4MB 之間，實際 ' + st.size);
    const buf = readFileSync(full);
    assert.equal(buf.subarray(0, 4).toString('ascii'), 'glTF', rel + ' 應為有效 GLB 檔頭');
  }
});

test('手臂肌肉與骨骼在左右手肘均居中於皮膚輪廓內，肘部穴位維持肱二頭肌兩側順序', () => {
  const coords = JSON.parse(read('meridian-data/acupoints-3d.json'));
  const point = (code) => coords.points.find((p) => p.code === code);
  const crossSection = (url, y, sign) => {
    const buf = readFileSync(join(publicRoot, url.slice(1)));
    const jsonLength = buf.readUInt32LE(12);
    const gltf = JSON.parse(buf.subarray(20, 20 + jsonLength).toString('utf8'));
    const binStart = 20 + jsonLength + 8;
    const primitive = gltf.meshes[0].primitives[0];
    const accessor = (index) => {
      const a = gltf.accessors[index];
      const v = gltf.bufferViews[a.bufferView];
      const size = a.componentType === 5123 ? 2 : 4;
      const n = a.type === 'VEC3' ? 3 : 1;
      const base = binStart + (v.byteOffset || 0) + (a.byteOffset || 0);
      return { count: a.count, get(i, k = 0) {
        const off = base + i * (v.byteStride || size * n) + k * size;
        if (a.componentType === 5126) return buf.readFloatLE(off);
        if (a.componentType === 5123) return buf.readUInt16LE(off);
        if (a.componentType === 5125) return buf.readUInt32LE(off);
        throw new Error('Unsupported accessor');
      } };
    };
    const pos = accessor(primitive.attributes.POSITION);
    const idx = accessor(primitive.indices);
    let min = Infinity, max = -Infinity;
    for (let i = 0; i < idx.count; i += 3) {
      const tri = [idx.get(i), idx.get(i + 1), idx.get(i + 2)];
      if (tri.some((v) => pos.get(v, 0) * sign < 0.14)) continue;
      for (let e = 0; e < 3; e++) {
        const a = tri[e], b = tri[(e + 1) % 3];
        const ay = pos.get(a, 1), by = pos.get(b, 1);
        if ((ay - y) * (by - y) >= 0) continue;
        const t = (y - ay) / (by - ay);
        const x = sign * (pos.get(a, 0) + t * (pos.get(b, 0) - pos.get(a, 0)));
        min = Math.min(min, x); max = Math.max(max, x);
      }
    }
    return { min, max };
  };

  for (let side = 0; side < 2; side++) {
    const ht3 = point('HT3').pts[side], pc3 = point('PC3').pts[side], lu5 = point('LU5').pts[side];
    const sign = Math.sign(pc3[0]);
    assert.ok(Math.abs(ht3[0]) < Math.abs(pc3[0]) && Math.abs(pc3[0]) < Math.abs(lu5[0]));
    for (const y of [1.072, 1.0, 0.95]) {
      const muscle = crossSection(mod.ANATOMY_URLS.muscles, y, sign);
      const bone = crossSection(mod.ANATOMY_URLS.skeleton, y, sign);
      assert.ok(Number.isFinite(muscle.min) && Number.isFinite(bone.min));
      assert.ok(muscle.max - muscle.min > (y === 0.95 ? 0.037 : 0.044), '手臂肌肉寬度不足');
      assert.ok(bone.min >= muscle.min - 0.002 && bone.max <= muscle.max + 0.002, '手臂骨骼應位於肌肉輪廓內');
      if (y === 1.072) {
        for (const p of [ht3, pc3, lu5]) {
          assert.ok(Math.abs(p[0]) > muscle.min && Math.abs(p[0]) < muscle.max, p.join(',') + ' 應位於手肘肌肉輪廓內');
        }
      }
    }
  }
  for (const code of ['LU5', 'PC3', 'HT3', 'LU6']) {
    const [a, b] = point(code).pts;
    assert.ok(Math.abs(a[0] + b[0]) < 1e-6 && Math.abs(a[1] - b[1]) < 1e-6 && Math.abs(a[2] - b[2]) < 1e-6, code);
  }
  assert.deepEqual(point('LU6').pts.map((p) => p.slice(0, 3)), [[0.2254, 1.0082, -0.048], [-0.2254, 1.0082, -0.048]]);
});
