import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { loadPublicModule } from './load-public-module.mjs';

const outfits = await loadPublicModule('meridian-outfits.js');
const publicUrl = new URL('../../main/resources/public', import.meta.url);

function parseGlb(buf) {
  assert.equal(buf.toString('ascii', 0, 4), 'glTF');
  const jsonLength = buf.readUInt32LE(12);
  const json = JSON.parse(buf.toString('utf8', 20, 20 + jsonLength));
  const binStart = 20 + jsonLength + 8;
  return { json, binStart };
}

test('六套職業服裝直接使用已烘焙、正規化的四骨骼權重，並繪製深色內面', () => {
  const urls = new Set();
  for (const outfit of outfits.OCCUPATION_OUTFITS) {
    const cfg = outfits.OCCUPATION_GLB_CONFIG[outfit.id];
    assert.ok(cfg && cfg.length, outfit.id + ' 應載入烘焙服裝');
    for (const entry of cfg) urls.add(entry.url);
  }
  for (const url of urls) {
    const buf = readFileSync(new URL('.' + url, publicUrl.href + '/'));
    const { json, binStart } = parseGlb(buf);
    assert.ok(json.meshes.length, url);
    for (const mesh of json.meshes) {
      assert.equal(mesh.extras.hasBack, true, url + ' ' + mesh.name);
      for (const prim of mesh.primitives) {
        const at = prim.attributes;
        assert.equal(at.WEIGHTS_1, undefined);
        const read = (index, i, k) => {
          const a = json.accessors[index];
          const v = json.bufferViews[a.bufferView];
          const size = { 5121: 1, 5123: 2, 5126: 4 }[a.componentType];
          const n = { VEC3: 3, VEC4: 4 }[a.type];
          const off = binStart + (v.byteOffset || 0) + (a.byteOffset || 0) + i * (v.byteStride || size * n) + k * size;
          if (a.componentType === 5126) return buf.readFloatLE(off);
          if (a.componentType === 5123) return buf.readUInt16LE(off);
          return buf.readUInt8(off);
        };
        const count = json.accessors[at.POSITION].count;
        assert.equal(json.accessors[at.WEIGHTS_0].count, count);
        let bad = 0;
        for (let i = 0; i < count; i++) {
          let sum = 0;
          for (let k = 0; k < 4; k++) {
            const w = read(at.WEIGHTS_0, i, k);
            const j = read(at.JOINTS_0, i, k);
            if (!Number.isFinite(w) || w < 0 || j >= 53) bad++;
            sum += w;
          }
          if (Math.abs(sum - 1) > 1e-4) bad++;
          for (let k = 0; k < 3; k++) if (!Number.isFinite(read(at.POSITION, i, k))) bad++;
        }
        assert.equal(bad, 0, url + ' ' + mesh.name + ' 權重或頂點無效');
      }
    }
  }
  const js = readFileSync(new URL('./js/meridian-3d.js', publicUrl.href + '/'), 'utf8');
  assert.doesNotMatch(js, /repairOccupationSkinWeights/);
  assert.match(js, /function installOccupationShader/);
  assert.match(js, /fitOccupationAccessories\(glbPieces, overlays\)/);
});
