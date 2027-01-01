import * as THREE from './vendor/three.module.min.js';

const clamp01 = (v) => Math.max(0, Math.min(1, v));
const smooth = (v) => { const t = clamp01(v); return t * t * (3 - 2 * t); };
const lerp = (a, b, t) => a + (b - a) * t;

export const OCCUPATION_OUTFITS = Object.freeze([
  Object.freeze({ id: 'nurse', label: '護士', opaque: false, defaultColor: 'ceil' }),
  Object.freeze({ id: 'student', label: '學生制服', opaque: true, defaultColor: 'navy' }),
  Object.freeze({ id: 'office', label: '上班族套裝', opaque: false, defaultColor: 'charcoal' }),
  Object.freeze({ id: 'doctor', label: '醫師白袍', opaque: false, defaultColor: 'white' }),
  Object.freeze({ id: 'flight', label: '空服員', opaque: false, defaultColor: 'navy' }),
  Object.freeze({ id: 'yoga', label: '瑜珈老師', opaque: false, defaultColor: 'sage' }),
]);
export const DEFAULT_OCCUPATION = 'nurse';

export const LEGACY_OUTFIT_MAP = Object.freeze({
  dress: 'nurse',
  shirt: 'student',
  cardigan: 'office',
  wrap: 'flight',
});

export function normalizeOccupation(id) {
  if (typeof id !== 'string' || !id) return DEFAULT_OCCUPATION;
  if (OCCUPATION_OUTFITS.some((o) => o.id === id)) return id;
  return LEGACY_OUTFIT_MAP[id] || DEFAULT_OCCUPATION;
}

export function occupationOf(id) {
  const nid = normalizeOccupation(id);
  return OCCUPATION_OUTFITS.find((o) => o.id === nid) || OCCUPATION_OUTFITS[0];
}

export const OCCUPATION_PALETTES = Object.freeze({
  nurse: Object.freeze([
    Object.freeze({ id: 'ceil', label: '天藍', hex: '#7ea7c4' }),
    Object.freeze({ id: 'sage', label: '灰綠', hex: '#7f9a86' }),
    Object.freeze({ id: 'navy', label: '深藍', hex: '#2c3e5a' }),
    Object.freeze({ id: 'wine', label: '酒紅', hex: '#7a3140' }),
    Object.freeze({ id: 'white', label: '純白', hex: '#f4f1ec' }),
  ]),
  student: Object.freeze([
    Object.freeze({ id: 'navy', label: '深藍', hex: '#243656' }),
    Object.freeze({ id: 'black', label: '黑色', hex: '#2a2c31' }),
    Object.freeze({ id: 'gray', label: '灰色', hex: '#6d727a' }),
    Object.freeze({ id: 'green', label: '墨綠', hex: '#2d463c' }),
  ]),
  office: Object.freeze([
    Object.freeze({ id: 'charcoal', label: '炭灰', hex: '#5c6574' }),
    Object.freeze({ id: 'navy', label: '深藍', hex: '#3d5278' }),
    Object.freeze({ id: 'black', label: '黑色', hex: '#3e4450' }),
    Object.freeze({ id: 'beige', label: '米色', hex: '#cbbba6' }),
  ]),
  doctor: Object.freeze([
    Object.freeze({ id: 'white', label: '白色', hex: '#f7f5f2' }),
    Object.freeze({ id: 'ivory', label: '象牙白', hex: '#efe8dc' }),
    Object.freeze({ id: 'blue', label: '淺藍', hex: '#d5e4ef' }),
  ]),
  flight: Object.freeze([
    Object.freeze({ id: 'navy', label: '深藍', hex: '#3a5080' }),
    Object.freeze({ id: 'burgundy', label: '酒紅', hex: '#6e2a38' }),
    Object.freeze({ id: 'charcoal', label: '炭灰', hex: '#5a6270' }),
    Object.freeze({ id: 'teal', label: '藍綠', hex: '#2c5558' }),
  ]),
  yoga: Object.freeze([
    Object.freeze({ id: 'sage', label: '灰綠', hex: '#7d9784' }),
    Object.freeze({ id: 'black', label: '黑色', hex: '#26282e' }),
    Object.freeze({ id: 'blue', label: '霧藍', hex: '#6d86a0' }),
    Object.freeze({ id: 'wine', label: '酒紅', hex: '#743140' }),
  ]),
});

const LEGACY_COLOR_MAP = Object.freeze({
  ivory: 'white',
  oatmeal: 'beige',
  rose: 'wine',
  mistblue: 'blue',
  mocha: 'beige',
  charcoal: 'charcoal',
  sage: 'sage',
  wine: 'wine',
});

export function normalizeOccupationColor(outfitId, colorId) {
  const outfit = occupationOf(outfitId);
  const palette = OCCUPATION_PALETTES[outfit.id];
  if (typeof colorId === 'string' && palette.some((c) => c.id === colorId)) return colorId;
  const mapped = typeof colorId === 'string' ? LEGACY_COLOR_MAP[colorId] : null;
  if (mapped && palette.some((c) => c.id === mapped)) return mapped;
  return outfit.defaultColor;
}

export function occupationColorHex(outfitId, colorId) {
  const outfit = occupationOf(outfitId);
  const palette = OCCUPATION_PALETTES[outfit.id];
  const id = normalizeOccupationColor(outfit.id, colorId);
  return (palette.find((c) => c.id === id) || palette[0]).hex;
}

function boneFlags(skeleton) {
  const names = skeleton.bones.map((b) => b.name || '');
  return {
    arm: names.map((n) => /^(upperarm|lowerarm|hand|index|middle|pinky|ring|thumb)/i.test(n)),
    hand: names.map((n) => /^(hand|index|middle|pinky|ring|thumb)/i.test(n)),
    names,
  };
}

function weightOf(si, sw, i, flags) {
  let w = 0;
  for (let k = 0; k < 4; k++) {
    const j = si.getComponent(i, k);
    if (flags[j]) w += sw.getComponent(i, k);
  }
  return w;
}

function neckLimit(kind, x, z) {
  const front = smooth((-z - 0.01) / 0.05);
  const ax = Math.abs(x);
  if (kind === 'v') {
    const v = Math.max(0, 1 - ax / 0.055);
    return 1.392 - front * 0.085 * v;
  }
  if (kind === 'scoop') return 1.378 - front * 0.018;
  if (kind === 'collar') return 1.402;
  return 1.388;
}

function sleeveKeep(sleeve, y, arm, hand) {
  if (arm < 0.42) return true;
  if (hand > 0.35) return false;
  if (sleeve === 'none') return false;
  if (sleeve === 'short') return y > 1.155;
  if (sleeve === 'three') return y > 1.02;
  return y > 0.875;
}

/**
 * 從身體表面裁出貼身衣片，沿法線外推，並保留骨架權重。
 * spec: { hem, sleeve, neck, offset, arms, legs, torso }
 */
export function buildShellGeometry(body, spec) {
  const src = body && body.geometry;
  if (!src || !src.index || !body.skeleton) return null;
  const attrs = src.attributes;
  if (!attrs.position || !attrs.normal || !attrs.skinIndex || !attrs.skinWeight) return null;
  const pos = attrs.position, nor = attrs.normal, si = attrs.skinIndex, sw = attrs.skinWeight;
  const index = src.index.array;
  const flags = boneFlags(body.skeleton);
  const count = pos.count;
  const fields = new Float32Array(count * 3);
  const relevant = new Uint8Array(count);
  const offset = spec.offset == null ? 0.008 : spec.offset;

  for (let i = 0; i < count; i++) {
    const y = pos.getY(i);
    if (y < spec.hem - 0.06 || y > 1.46) continue;
    relevant[i] = 1;
    const arm = weightOf(si, sw, i, flags.arm);
    const hand = weightOf(si, sw, i, flags.hand);
    const x = pos.getX(i), z = pos.getZ(i);
    fields[i * 3] = y - spec.hem;
    const top = spec.top == null ? neckLimit(spec.neck || 'crew', x, z) : spec.top;
    fields[i * 3 + 1] = top - y;
    let region = 1;
    if (arm >= 0.42) region = sleeveKeep(spec.sleeve || 'short', y, arm, hand) ? 1 : -1;
    else if (spec.legs === false && y < 0.86 && Math.abs(x) > 0.02) {
      // torso pieces stop above the legs unless this is a lower garment
    }
    if (spec.arms === false && arm >= 0.42) region = -1;
    if (spec.onlyArms && arm < 0.42) region = -1;
    fields[i * 3 + 2] = region;
  }

  const positions = [], normals = [], uvs = [], skinIndices = [], skinWeights = [], outIndex = [];
  const vertexMap = new Map();

  function vertex(ids, b) {
    let x = 0, y = 0, z = 0, nx = 0, ny = 0, nz = 0;
    for (let k = 0; k < 3; k++) {
      const i = ids[k], t = b[k];
      x += pos.getX(i) * t; y += pos.getY(i) * t; z += pos.getZ(i) * t;
      nx += nor.getX(i) * t; ny += nor.getY(i) * t; nz += nor.getZ(i) * t;
    }
    const nl = Math.hypot(nx, ny, nz) || 1;
    nx /= nl; ny /= nl; nz /= nl;
    const key = Math.round(x * 100000) + ',' + Math.round(y * 100000) + ',' + Math.round(z * 100000) + ',' + offset;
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
    positions.push(x + nx * offset, y + ny * offset, z + nz * offset);
    normals.push(nx, ny, nz);
    uvs.push(Math.atan2(x, -(z + 0.01)) / Math.PI * 4, y * 8);
    vertexMap.set(key, id);
    return id;
  }

  for (let t = 0; t < index.length; t += 3) {
    const ids = [index[t], index[t + 1], index[t + 2]];
    if (!relevant[ids[0]] || !relevant[ids[1]] || !relevant[ids[2]]) continue;
    let outside = false;
    let inside = true;
    for (let f = 0; f < 3; f++) {
      const a = fields[ids[0] * 3 + f], b = fields[ids[1] * 3 + f], c = fields[ids[2] * 3 + f];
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
        return { b, f: [fields[ids[k] * 3], fields[ids[k] * 3 + 1], fields[ids[k] * 3 + 2]] };
      });
      for (let f = 0; f < 3 && poly.length; f++) {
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
  if (!outIndex.length) return null;
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setAttribute('skinIndex', new THREE.Uint16BufferAttribute(skinIndices, 4));
  geometry.setAttribute('skinWeight', new THREE.Float32BufferAttribute(skinWeights, 4));
  geometry.setIndex(outIndex);
  geometry.computeBoundingBox();
  geometry.computeBoundingSphere();
  return geometry;
}

function sampleBodyRadius(body, y, angle, band) {
  const pos = body.geometry.attributes.position;
  const si = body.geometry.attributes.skinIndex;
  const sw = body.geometry.attributes.skinWeight;
  const flags = boneFlags(body.skeleton);
  let best = 0;
  const cz = -0.02;
  for (let i = 0; i < pos.count; i++) {
    if (Math.abs(pos.getY(i) - y) > band) continue;
    if (weightOf(si, sw, i, flags.arm) > 0.45) continue;
    const x = pos.getX(i);
    const z = pos.getZ(i);
    const a = Math.atan2(x, -(z - cz));
    let d = Math.abs(a - angle);
    if (d > Math.PI) d = Math.PI * 2 - d;
    if (d > 0.16) continue;
    const r = Math.hypot(x, z - cz);
    if (r > best) best = r;
  }
  return best;
}

export function buildSkirtGeometry(body, spec) {
  if (!body || !body.skeleton) return null;
  const waist = spec.waist == null ? 0.985 : spec.waist;
  const hem = spec.hem == null ? 0.50 : spec.hem;
  const segs = 72;
  const rows = 16;
  const pleats = spec.pleats || 0;
  const ease = spec.ease == null ? 0.018 : spec.ease;
  const flare = spec.flare == null ? 0.035 : spec.flare;
  const names = body.skeleton.bones.map((b) => b.name || '');
  const pelvis = Math.max(0, names.findIndex((n) => n === 'pelvis'));
  const thighL = Math.max(0, names.findIndex((n) => n === 'thigh_l'));
  const thighR = Math.max(0, names.findIndex((n) => n === 'thigh_r'));

  const radii = [];
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    const y = lerp(waist, hem, t);
    const row = [];
    for (let s = 0; s < segs; s++) {
      const angle = (s / segs) * Math.PI * 2 - Math.PI;
      let rad = sampleBodyRadius(body, y, angle, 0.03);
      if (rad < 0.04) rad = sampleBodyRadius(body, Math.min(waist, y + 0.06), angle, 0.05);
      if (rad < 0.04) rad = 0.12;
      row.push(rad);
    }
    // smooth around the ring
    const sm = row.map((_, s) => {
      let sum = 0;
      for (let k = -2; k <= 2; k++) sum += row[(s + k + segs) % segs];
      return sum / 5;
    });
    radii.push(sm);
  }

  const positions = [], normals = [], uvs = [], skinIndices = [], skinWeights = [], indices = [];
  const cz = -0.02;
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    const y = lerp(waist, hem, t);
    for (let s = 0; s <= segs; s++) {
      const ss = s % segs;
      const angle = (ss / segs) * Math.PI * 2 - Math.PI;
      let rad = radii[r][ss] + ease + flare * t;
      if (pleats) rad *= 1 + 0.045 * Math.cos(pleats * angle);
      const x = Math.sin(angle) * rad;
      const z = cz - Math.cos(angle) * rad;
      positions.push(x, y, z);
      const nx = Math.sin(angle), nz = -Math.cos(angle);
      normals.push(nx, 0.08, nz);
      uvs.push(s / segs * 6, y * 6);
      const side = smooth((x + 0.02) / 0.04);
      const lower = smooth((0.86 - y) / 0.28);
      const pelvisW = 1 - lower * 0.72;
      const thighW = 1 - pelvisW;
      const primary = x >= 0 ? thighL : thighR;
      const secondary = x >= 0 ? thighR : thighL;
      const sideBias = 0.7 + 0.3 * Math.abs(side - 0.5) * 2;
      let w0 = pelvisW;
      let w1 = thighW * sideBias;
      let w2 = thighW * 0.15;
      const sum = w0 + w1 + w2 || 1;
      skinIndices.push(pelvis, primary, secondary, 0);
      skinWeights.push(w0 / sum, w1 / sum, w2 / sum, 0);
    }
  }
  const stride = segs + 1;
  for (let r = 0; r < rows; r++) {
    for (let s = 0; s < segs; s++) {
      const a = r * stride + s;
      const b = a + 1;
      const c = a + stride;
      const d = c + 1;
      indices.push(a, c, b, b, c, d);
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setAttribute('skinIndex', new THREE.Uint16BufferAttribute(skinIndices, 4));
  geometry.setAttribute('skinWeight', new THREE.Float32BufferAttribute(skinWeights, 4));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  geometry.computeBoundingBox();
  geometry.computeBoundingSphere();
  return geometry;
}

function collarGeometry(body, y0, y1, offset) {
  return buildShellGeometry(body, {
    hem: y0,
    sleeve: 'none',
    neck: 'collar',
    offset,
    arms: false,
  });
}

/** 回傳某職業服裝的衣片：{ role, geometry }，role 為 main / secondary / accent / white。 */
export function buildOccupationPieces(body, outfitId) {
  const id = normalizeOccupation(outfitId);
  const pieces = [];
  const add = (role, geometry) => { if (geometry) pieces.push({ role, geometry }); };

  if (id === 'nurse') {
    add('main', buildShellGeometry(body, { hem: 0.90, sleeve: 'short', neck: 'v', offset: 0.010 }));
    add('main', buildShellGeometry(body, { hem: 0.11, top: 1.00, sleeve: 'none', offset: 0.009, arms: false }));
    // pants shell includes torso below waist; trim by using hem and clipping top later if needed
  } else if (id === 'student') {
    add('white', buildShellGeometry(body, { hem: 0.93, sleeve: 'short', neck: 'collar', offset: 0.009 }));
    add('main', buildSkirtGeometry(body, { waist: 0.99, hem: 0.50, pleats: 16, ease: 0.02, flare: 0.045 }));
    add('accent', collarGeometry(body, 1.355, 1.408, 0.013));
  } else if (id === 'office') {
    add('white', buildShellGeometry(body, { hem: 0.96, sleeve: 'long', neck: 'collar', offset: 0.008 }));
    add('main', buildShellGeometry(body, { hem: 0.90, sleeve: 'long', neck: 'scoop', offset: 0.014 }));
    add('main', buildShellGeometry(body, { hem: 0.12, top: 1.00, sleeve: 'none', offset: 0.010, arms: false }));
  } else if (id === 'doctor') {
    add('secondary', buildShellGeometry(body, { hem: 0.94, sleeve: 'long', neck: 'collar', offset: 0.008 }));
    add('secondary', buildShellGeometry(body, { hem: 0.12, top: 1.00, sleeve: 'none', offset: 0.008, arms: false }));
    add('white', buildShellGeometry(body, { hem: 1.02, sleeve: 'long', neck: 'scoop', offset: 0.016 }));
    add('white', buildSkirtGeometry(body, { waist: 1.04, hem: 0.52, pleats: 0, ease: 0.028, flare: 0.02 }));
  } else if (id === 'flight') {
    add('main', buildShellGeometry(body, { hem: 0.92, sleeve: 'long', neck: 'collar', offset: 0.012 }));
    add('main', buildSkirtGeometry(body, { waist: 0.99, hem: 0.50, pleats: 0, ease: 0.02, flare: 0.03 }));
    add('accent', collarGeometry(body, 1.34, 1.405, 0.016));
  } else if (id === 'yoga') {
    add('main', buildShellGeometry(body, { hem: 0.94, sleeve: 'long', neck: 'scoop', offset: 0.008 }));
    add('secondary', buildShellGeometry(body, { hem: 0.10, top: 1.00, sleeve: 'none', offset: 0.007, arms: false }));
  }
  return pieces;
}
