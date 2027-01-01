import * as THREE from './vendor/three.module.min.js';

const clamp01 = (v) => Math.max(0, Math.min(1, v));
const smooth = (v) => { const t = clamp01(v); return t * t * (3 - 2 * t); };
const lerp = (a, b, t) => a + (b - a) * t;

// 以身體靜止座標定義平滑剪裁；數值 >= 0 的區域為布料。
export function garmentCuts(kind) {
  if (kind === 'sport-top') {
    return {
      minY: 1.112, maxY: 1.425,
      fields: [
        (x, y) => y - 1.112,
        (x, y) => 1.425 - y,
        (x, y, z) => {
          const back = smooth((z + 0.035) / 0.065);
          const width = lerp(0.064, 0.057, back);
          const base = lerp(1.273, 1.300, back);
          const q = Math.abs(x) / width;
          // 圓順的 U 形領口；往上自然接成中等寬度肩帶
          const rise = lerp(0.126, 0.098, back);
          return (base + rise * (0.35 * q * q + 0.65 * q * q * q * q) - y) * 0.25;
        },
        (x, y, z) => {
          const ax = Math.abs(x);
          const back = smooth((z + 0.035) / 0.065);
          // 腋下向內收成圓弧，肩帶落在肩膀上，不延伸到上臂
          const shoulder = lerp(0.109, 0.105, back);
          const t = y - 1.222;
          const dy = 0.5 * (t + Math.sqrt(t * t + 0.000064));
          const q = dy / 0.052;
          // 前後胸背向腋下中心逐漸收窄，形成連續圓弧
          const dz = z + 0.012;
          const frontBack = 1 - Math.exp(-(dz * dz) / (dz < 0 ? 0.0064 : 0.0025));
          const outer = shoulder + (0.126 - shoulder) / (1 + q * q) + 0.004 * frontBack;
          return outer - ax;
        },
      ],
    };
  }
  const specs = {
    'classic-bottom':  { waist: 0.943, center: 0.790, side: 0.858 },
    'triangle-bottom': { waist: 0.945, center: 0.790, side: 0.875 },
    'sport-bottom':    { waist: 0.957, center: 0.752, side: 0.762 },
    'bandeau-bottom':  { waist: 1.007, center: 0.773, side: 0.787 },
  };
  const s = specs[kind];
  if (!s) return null;
  return {
    minY: Math.min(s.center, s.side), maxY: s.waist,
    fields: [
      (x, y) => s.waist - y,
      (x, y, z) => {
        const ax = Math.abs(x);
        let lower;
        if (kind === 'sport-bottom' || kind === 'bandeau-bottom') {
          lower = lerp(s.center, s.side, smooth((ax - 0.015) / 0.155));
        } else {
          const back = smooth((z + 0.015) / 0.065);
          // 中央完整包住胯下，兩側沿大腿根部平順上升
          lower = lerp(s.center, s.side - back * 0.008, smooth((ax - 0.035) / 0.125));
        }
        return y - lower;
      },
      (x, y, z, arm) => 0.5 - arm,
      (x) => 0.205 - Math.abs(x),
    ],
  };
}

function bottomUv(x, y, z, back) {
  const angle = Math.atan2(back ? -x : x, back ? z + 0.01 : -(z + 0.01));
  // 前後片交界附近可能跨到另一片；維持該片的連續方向
  let a = angle;
  if (Math.abs(a) > Math.PI * 0.75) a = Math.sign(a || x || 1) * (Math.PI - Math.abs(a));
  const cylindrical = a / Math.PI * 5;
  const planar = (back ? -x : x) * 12.5 * 1.35;
  const lower = 1 - smooth((y - 0.825) / 0.075);
  const central = 1 - smooth((Math.abs(x) - 0.065) / 0.075);
  const blend = lower * central;
  const u = lerp(cylindrical, planar, blend);
  // 胯下底面沿前後方向延續布紋
  const under = (1 - smooth((y - 0.805) / 0.035)) * (1 - smooth((Math.abs(x) - 0.04) / 0.06));
  const depth = back ? z + 0.01 : -(z + 0.01);
  const v = (y + under * Math.min(0.06, Math.max(0, depth)) * 0.65) * 12.5;
  return [u, v];
}

/** 沿身體表面裁出服裝，保留身體的骨架權重，讓各姿勢下仍貼合。 */
export function buildGarmentGeometry(body, kind) {
  const cuts = garmentCuts(kind);
  const src = body && body.geometry;
  if (!cuts || !src || !src.index) return null;
  const attrs = src.attributes;
  if (!attrs.position || !attrs.normal || !attrs.skinIndex || !attrs.skinWeight || !body.skeleton) return null;

  const pos = attrs.position, nor = attrs.normal, si = attrs.skinIndex, sw = attrs.skinWeight;
  const index = src.index.array;
  const count = pos.count;
  const armBones = body.skeleton.bones.map((b) => /^(upperarm|lowerarm|hand|index|middle|pinky|ring|thumb)/i.test(b.name || ''));
  const nFields = cuts.fields.length;
  const fields = new Float32Array(count * nFields);
  const relevant = new Uint8Array(count);

  for (let i = 0; i < count; i++) {
    const y = pos.getY(i);
    if (y < cuts.minY - 0.08 || y > cuts.maxY + 0.08) continue;
    relevant[i] = 1;
    let arm = 0;
    for (let k = 0; k < 4; k++) {
      const j = si.getComponent(i, k);
      if (armBones[j]) arm += sw.getComponent(i, k);
    }
    const x = pos.getX(i), z = pos.getZ(i);
    for (let f = 0; f < nFields; f++) fields[i * nFields + f] = cuts.fields[f](x, y, z, arm);
  }

  const positions = [], normals = [], uvs = [], skinIndices = [], skinWeights = [], outIndex = [];
  const vertexMap = new Map();
  const isBottom = kind.endsWith('-bottom');

  function vertex(ids, b) {
    let x = 0, y = 0, z = 0, nx = 0, ny = 0, nz = 0;
    for (let k = 0; k < 3; k++) {
      const i = ids[k], t = b[k];
      x += pos.getX(i) * t; y += pos.getY(i) * t; z += pos.getZ(i) * t;
      nx += nor.getX(i) * t; ny += nor.getY(i) * t; nz += nor.getZ(i) * t;
    }
    const nl = Math.hypot(nx, ny, nz) || 1;
    nx /= nl; ny /= nl; nz /= nl;
    const angle = Math.atan2(x, -(z + 0.01));
    const u = angle / Math.PI * 5;
    const v = y * 12.5;

    let px = x + nx * 0.0038, py = y + ny * 0.0038, pz = z + nz * 0.0038;
    const key = Math.round(x * 100000) + ',' + Math.round(y * 100000) + ',' + Math.round(z * 100000);
    const existing = vertexMap.get(key);
    if (existing !== undefined) return existing;

    const weights = new Map();
    for (let k = 0; k < 3; k++) {
      if (b[k] <= 0) continue;
      const i = ids[k];
      for (let c = 0; c < 4; c++) {
        const w = sw.getComponent(i, c) * b[k];
        if (w > 0) {
          const j = si.getComponent(i, c);
          weights.set(j, (weights.get(j) || 0) + w);
        }
      }
    }
    const top = [...weights.entries()].sort((a, c) => c[1] - a[1]).slice(0, 4);
    const total = top.reduce((sum, e) => sum + e[1], 0) || 1;
    for (let c = 0; c < 4; c++) {
      skinIndices.push(top[c] ? top[c][0] : 0);
      skinWeights.push(top[c] ? top[c][1] / total : 0);
    }
    const id = positions.length / 3;
    positions.push(px, py, pz);
    normals.push(nx, ny, nz);
    uvs.push(u, v);
    vertexMap.set(key, id);
    return id;
  }

  for (let t = 0; t < index.length; t += 3) {
    const ids = [index[t], index[t + 1], index[t + 2]];
    if (!relevant[ids[0]] || !relevant[ids[1]] || !relevant[ids[2]]) continue;
    let outside = false;
    let inside = true;
    for (let f = 0; f < nFields; f++) {
      const a = fields[ids[0] * nFields + f], b = fields[ids[1] * nFields + f], c = fields[ids[2] * nFields + f];
      if (a < 0 && b < 0 && c < 0) { outside = true; break; }
      if (a < 0 || b < 0 || c < 0) inside = false;
    }
    if (outside) continue;

    let ring;
    if (inside) {
      ring = ids.map((id, k) => {
        const b = [0, 0, 0]; b[k] = 1;
        return vertex(ids, b);
      });
    } else {
      let poly = [0, 1, 2].map((k) => {
        const b = [0, 0, 0]; b[k] = 1;
        return { b, f: Array.from(fields.subarray(ids[k] * nFields, (ids[k] + 1) * nFields)) };
      });
      for (let f = 0; f < nFields && poly.length; f++) {
        if (poly.every((p) => p.f[f] >= 0)) continue;
        const next = [];
        for (let k = 0; k < poly.length; k++) {
          const a = poly[k], b = poly[(k + 1) % poly.length];
          const da = a.f[f], db = b.f[f];
          if (da >= 0) next.push(a);
          if ((da >= 0) !== (db >= 0)) {
            const r = da / (da - db);
            next.push({
              b: a.b.map((v, c) => v + (b.b[c] - v) * r),
              f: a.f.map((v, c) => v + (b.f[c] - v) * r),
            });
          }
        }
        poly = next;
      }
      if (poly.length < 3) continue;
      ring = poly.map((p) => vertex(ids, p.b));
    }
    for (let k = 1; k + 1 < ring.length; k++) {
      const a = ring[0], b = ring[k], c = ring[k + 1];
      if (a !== b && b !== c && a !== c) outIndex.push(a, b, c);
    }
  }

  // 只保留最大的連續布料，移除裁切後可能殘留的碎面。
  const n = positions.length / 3;
  const parent = Int32Array.from({ length: n }, (_, i) => i);
  const find = (i) => { while (parent[i] !== i) { parent[i] = parent[parent[i]]; i = parent[i]; } return i; };
  for (let t = 0; t < outIndex.length; t += 3) {
    const a = find(outIndex[t]);
    parent[find(outIndex[t + 1])] = a;
    parent[find(outIndex[t + 2])] = a;
  }
  const sizes = new Map();
  for (let t = 0; t < outIndex.length; t += 3) {
    const r = find(outIndex[t]);
    sizes.set(r, (sizes.get(r) || 0) + 1);
  }
  let main = -1, max = 0;
  for (const [r, size] of sizes) if (size > max) { main = r; max = size; }

  const indices = [];
  // 背後的 UV 接縫：複製跨接縫的頂點，避免布料紋理橫跨整片拉扯。
  const shifted = new Map();
  const backVertices = new Map();
  const frontVertices = new Set();
  for (let t = 0; t < outIndex.length; t += 3) {
    if (find(outIndex[t]) !== main) continue;
    const tri = [outIndex[t], outIndex[t + 1], outIndex[t + 2]];
    if (isBottom) {
      // 下身以前後兩片展開；胯下改用平面座標，避免圓柱座標在中央形成放射狀變形。
      const cz = tri.reduce((sum, i) => sum + positions[i * 3 + 2], 0) / 3;
      const backPanel = cz >= -0.01;
      for (let i of tri) {
        if (backPanel) {
          if (!backVertices.has(i)) {
            const ni = positions.length / 3;
            positions.push(...positions.slice(i * 3, i * 3 + 3));
            normals.push(...normals.slice(i * 3, i * 3 + 3));
            uvs.push(...bottomUv(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2], true));
            skinIndices.push(...skinIndices.slice(i * 4, i * 4 + 4));
            skinWeights.push(...skinWeights.slice(i * 4, i * 4 + 4));
            backVertices.set(i, ni);
          }
          i = backVertices.get(i);
        } else if (!frontVertices.has(i)) {
          const uv = bottomUv(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2], false);
          uvs[i * 2] = uv[0];
          uvs[i * 2 + 1] = uv[1];
          frontVertices.add(i);
        }
        indices.push(i);
      }
      continue;
    }
    const us = tri.map((i) => uvs[i * 2]);
    const seam = Math.max(...us) - Math.min(...us) > 5;
    for (let k = 0; k < 3; k++) {
      let i = tri[k];
      if (seam && uvs[i * 2] < 0) {
        if (!shifted.has(i)) {
          const ni = positions.length / 3;
          positions.push(...positions.slice(i * 3, i * 3 + 3));
          normals.push(...normals.slice(i * 3, i * 3 + 3));
          uvs.push(uvs[i * 2] + 10, uvs[i * 2 + 1]);
          skinIndices.push(...skinIndices.slice(i * 4, i * 4 + 4));
          skinWeights.push(...skinWeights.slice(i * 4, i * 4 + 4));
          shifted.set(i, ni);
        }
        i = shifted.get(i);
      }
      indices.push(i);
    }
  }
  if (!indices.length) return null;
  // 上衣修飾袖口與領口邊緣；下身柔化中央凹陷處的陰影，不改變布料覆蓋。
  {
    const ids = new Map();
    const weld = new Int32Array(positions.length / 3);
    const groups = [];
    for (let i = 0; i < weld.length; i++) {
      const key = Math.round(positions[i * 3] * 100000) + ',' + Math.round(positions[i * 3 + 1] * 100000) + ',' + Math.round(positions[i * 3 + 2] * 100000);
      let id = ids.get(key);
      if (id === undefined) { id = groups.length; ids.set(key, id); groups.push([]); }
      weld[i] = id;
      groups[id].push(i);
    }
    const neighbors = groups.map(() => new Set());
    const edges = new Map();
    for (let t = 0; t < indices.length; t += 3) {
      for (let k = 0; k < 3; k++) {
        const a = weld[indices[t + k]], b = weld[indices[t + (k + 1) % 3]];
        neighbors[a].add(b); neighbors[b].add(a);
        const key = a < b ? a + ':' + b : b + ':' + a;
        edges.set(key, (edges.get(key) || 0) + 1);
      }
    }
    const border = groups.map(() => []);
    for (const [key, n] of edges) if (n === 1) {
      const [a, b] = key.split(':').map(Number);
      border[a].push(b); border[b].push(a);
    }

    if (isBottom) {
      let normal = new Float32Array(groups.length * 3);
      const influence = new Float32Array(groups.length);
      for (let i = 0; i < groups.length; i++) {
        const v = groups[i][0];
        normal.set(normals.slice(v * 3, v * 3 + 3), i * 3);
        const x = positions[v * 3], y = positions[v * 3 + 1], z = positions[v * 3 + 2];
        const central = 1 - smooth((Math.abs(x) - 0.025) / 0.050);
        const rear = Math.max(smooth((z + 0.005) / 0.045), (1 - smooth((y - 0.815) / 0.025)) * 0.7);
        influence[i] = central * rear * (1 - smooth((y - 0.91) / 0.04));
      }
      const adjacent = neighbors.map((set) => [...set]);
      for (let iter = 0; iter < 35; iter++) {
        const next = normal.slice();
        for (let i = 0; i < groups.length; i++) {
          if (!influence[i] || !adjacent[i].length) continue;
          for (let c = 0; c < 3; c++) {
            let sum = 0;
            for (const j of adjacent[i]) sum += normal[j * 3 + c];
            next[i * 3 + c] += (sum / adjacent[i].length - normal[i * 3 + c]) * 0.55 * influence[i];
          }
          const nl = Math.hypot(next[i * 3], next[i * 3 + 1], next[i * 3 + 2]) || 1;
          for (let c = 0; c < 3; c++) next[i * 3 + c] /= nl;
        }
        normal = next;
      }
      for (let i = 0; i < groups.length; i++) if (influence[i]) {
        for (const v of groups[i]) for (let c = 0; c < 3; c++) normals[v * 3 + c] = normal[i * 3 + c];
      }
    } else {
      let current = new Float32Array(groups.length * 3);
      for (let i = 0; i < groups.length; i++) current.set(positions.slice(groups[i][0] * 3, groups[i][0] * 3 + 3), i * 3);
      const original = current.slice();
      for (let iter = 0; iter < 40; iter++) {
        const next = current.slice();
        const factor = iter % 2 === 0 ? 0.5 : -0.53;
        for (let i = 0; i < groups.length; i++) {
          if (border[i].length !== 2) continue;
          const [a, b] = border[i];
          if (original[i * 3 + 1] < 1.125) continue; // 保留水平下擺
          for (let c = 0; c < 3; c++) {
            next[i * 3 + c] += ((current[a * 3 + c] + current[b * 3 + c]) / 2 - current[i * 3 + c]) * factor;
          }
        }
        current = next;
      }
      for (let i = 0; i < groups.length; i++) {
        if (border[i].length !== 2) continue;
        let delta = [0, 1, 2].map((c) => current[i * 3 + c] - original[i * 3 + c]);
        const len = Math.hypot(...delta);
        if (len > 0.008) delta = delta.map((v) => v * 0.008 / len);
        for (const v of groups[i]) for (let c = 0; c < 3; c++) positions[v * 3 + c] = original[i * 3 + c] + delta[c];
      }
    }
  }

  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setAttribute('skinIndex', new THREE.Uint16BufferAttribute(skinIndices, 4));
  geometry.setAttribute('skinWeight', new THREE.Float32BufferAttribute(skinWeights, 4));
  geometry.setIndex(indices);
  geometry.computeBoundingBox();
  geometry.computeBoundingSphere();
  return geometry;
}
