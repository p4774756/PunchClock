import * as THREE from './vendor/three.module.min.js';

const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
const clamp01 = (v) => clamp(v, 0, 1);
const smooth = (v) => { const t = clamp01(v); return t * t * (3 - 2 * t); };
const lerp = (a, b, t) => a + (b - a) * t;

export const OCCUPATION_OUTFITS = Object.freeze([
  Object.freeze({ id: 'nurse', label: '護士', opaque: false, defaultColor: 'ceil' }),
  Object.freeze({ id: 'student', label: '學生制服', opaque: true, defaultColor: 'navy' }),
  Object.freeze({ id: 'office', label: '上班族套裝', opaque: false, defaultColor: 'charcoal' }),
  Object.freeze({ id: 'doctor', label: '醫師白袍', opaque: false, defaultColor: 'white' }),
  Object.freeze({ id: 'flight', label: '空服員', opaque: false, defaultColor: 'navy' }),
  Object.freeze({ id: 'yoga', label: '瑜珈老師', opaque: false, defaultColor: 'lilac' }),
]);
export const DEFAULT_OCCUPATION = 'nurse';

export const OCCUPATION_GLB_CONFIG = Object.freeze({
  office: Object.freeze([Object.freeze({ url: '/meridian-data/outfits/office-suit.glb' })]),
  flight: Object.freeze([Object.freeze({ url: '/meridian-data/outfits/flight-suit.glb' })]),
  nurse: Object.freeze([
    Object.freeze({ url: '/meridian-data/outfits/shared-pants.glb' }),
    Object.freeze({ url: '/meridian-data/outfits/nurse-scrub.glb' }),
  ]),
  doctor: Object.freeze([
    Object.freeze({ url: '/meridian-data/outfits/shared-pants.glb' }),
    Object.freeze({ url: '/meridian-data/outfits/shared-top.glb', roleOverride: 'secondary' }),
  ]),
  student: Object.freeze([Object.freeze({ url: '/meridian-data/outfits/shared-top.glb' })]),
  yoga: Object.freeze([]),
});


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
    Object.freeze({ id: 'ceil', label: '天藍', hex: '#7aa6c8' }),
    Object.freeze({ id: 'sage', label: '灰綠', hex: '#7b9c86' }),
    Object.freeze({ id: 'navy', label: '深藍', hex: '#344c72' }),
    Object.freeze({ id: 'wine', label: '酒紅', hex: '#883a4a' }),
    Object.freeze({ id: 'white', label: '純白', hex: '#f2efe9' }),
  ]),
  student: Object.freeze([
    Object.freeze({ id: 'navy', label: '深藍', hex: '#283d64' }),
    Object.freeze({ id: 'black', label: '黑色', hex: '#32363e' }),
    Object.freeze({ id: 'gray', label: '灰色', hex: '#6f7784' }),
    Object.freeze({ id: 'green', label: '墨綠', hex: '#315144' }),
  ]),
  office: Object.freeze([
    Object.freeze({ id: 'charcoal', label: '炭灰', hex: '#4a5260' }),
    Object.freeze({ id: 'navy', label: '深藍', hex: '#32486e' }),
    Object.freeze({ id: 'black', label: '黑色', hex: '#343842' }),
    Object.freeze({ id: 'beige', label: '米色', hex: '#cbbba4' }),
  ]),
  doctor: Object.freeze([
    Object.freeze({ id: 'white', label: '白色', hex: '#f5f3ee' }),
    Object.freeze({ id: 'ivory', label: '象牙白', hex: '#ede5d8' }),
    Object.freeze({ id: 'blue', label: '淺藍', hex: '#d4e4f0' }),
  ]),
  flight: Object.freeze([
    Object.freeze({ id: 'navy', label: '深藍', hex: '#2d4470' }),
    Object.freeze({ id: 'burgundy', label: '酒紅', hex: '#7c3244' }),
    Object.freeze({ id: 'charcoal', label: '炭灰', hex: '#4d5563' }),
    Object.freeze({ id: 'teal', label: '藍綠', hex: '#2f6066' }),
  ]),
  yoga: Object.freeze([
    Object.freeze({ id: 'lilac', label: '薰衣草紫', hex: '#9b84b8' }),
    Object.freeze({ id: 'sage', label: '灰綠', hex: '#7c9984' }),
    Object.freeze({ id: 'black', label: '黑色', hex: '#353942' }),
    Object.freeze({ id: 'blue', label: '霧藍', hex: '#6b86a4' }),
    Object.freeze({ id: 'wine', label: '酒紅', hex: '#7e3848' }),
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

// ── 身體表面索引：依高度分層並標記軀幹／手臂／腿部，讓衣片精準貼合並沿用骨架權重 ──

const bodyAnalyzerCache = new WeakMap();
function getBodyAnalyzer(body) {
  const attrs = body.geometry.attributes;
  const hit = bodyAnalyzerCache.get(body);
  if (hit && hit.geometry === body.geometry && hit.position === attrs.position
      && hit.version === attrs.position.version && hit.skeleton === body.skeleton) return hit.an;
  const an = createBodyAnalyzer(body);
  bodyAnalyzerCache.set(body, { geometry: body.geometry, position: attrs.position, version: attrs.position.version, skeleton: body.skeleton, an });
  return an;
}

function createBodyAnalyzer(body) {
  const geom = body.geometry;
  const pos = geom.attributes.position;
  const nor = geom.attributes.normal;
  const si = geom.attributes.skinIndex;
  const sw = geom.attributes.skinWeight;
  const bones = body.skeleton.bones.map((b) => b.name || '');
  const boneIndex = (name) => Math.max(0, bones.indexOf(name));

  const isArmBone = bones.map((n) => /^(upperarm|lowerarm|hand|index|middle|pinky|ring|thumb)/i.test(n));
  const isHandBone = bones.map((n) => /^(hand|index|middle|pinky|ring|thumb)/i.test(n));
  const isLegLBone = bones.map((n) => /^(thigh_l|calf_l|foot_l|ball_l)/i.test(n));
  const isLegRBone = bones.map((n) => /^(thigh_r|calf_r|foot_r|ball_r)/i.test(n));

  const n = pos.count;
  const armW = new Float32Array(n);
  const handW = new Float32Array(n);
  const legLW = new Float32Array(n);
  const legRW = new Float32Array(n);

  const BINS = 50; // 0..2m -> 4cm per bin
  const bins = Array.from({ length: BINS }, () => []);
  for (let i = 0; i < n; i++) {
    let aw = 0, hw = 0, llw = 0, lrw = 0;
    for (let k = 0; k < 4; k++) {
      const j = si.getComponent(i, k);
      const w = sw.getComponent(i, k);
      if (isArmBone[j]) aw += w;
      if (isHandBone[j]) hw += w;
      if (isLegLBone[j]) llw += w;
      if (isLegRBone[j]) lrw += w;
    }
    armW[i] = aw;
    handW[i] = hw;
    legLW[i] = llw;
    legRW[i] = lrw;
    const bin = clamp(Math.floor(pos.getY(i) * 25), 0, BINS - 1);
    bins[bin].push(i);
  }

  function iterBand(y, halfH, fn) {
    const b0 = clamp(Math.floor((y - halfH) * 25), 0, BINS - 1);
    const b1 = clamp(Math.floor((y + halfH) * 25), 0, BINS - 1);
    for (let b = b0; b <= b1; b++) {
      const list = bins[b];
      for (let k = 0; k < list.length; k++) {
        const i = list[k];
        if (Math.abs(pos.getY(i) - y) <= halfH) fn(i);
      }
    }
  }

  // 依身體部位建立三維格網，避免每次替衣服取權重時掃描整段身體頂點。
  const WEIGHT_CELL = 0.03;
  const weightGrids = new Map();
  const wx = new Float64Array(n), wy = new Float64Array(n), wz = new Float64Array(n);
  const visitOrder = new Int32Array(n);
  {
    let order = 0;
    for (let i = 0; i < n; i++) {
      wx[i] = pos.getX(i); wy[i] = pos.getY(i); wz[i] = pos.getZ(i);
    }
    for (const list of bins) for (const i of list) visitOrder[i] = order++;
  }
  const weightGridKey = (x, y, z) => ((x + 1024) * 2048 + (y + 1024)) * 2048 + (z + 1024);
  const weightRegionMatch = (i, region) => {
    if (region === 'torso') return armW[i] < 0.35;
    if (region === 'armL') return armW[i] > 0.35 && wx[i] > 0;
    if (region === 'armR') return armW[i] > 0.35 && wx[i] < 0;
    if (region === 'legL') return legLW[i] > 0.35 && wx[i] > -0.01;
    if (region === 'legR') return legRW[i] > 0.35 && wx[i] < 0.01;
    return true;
  };
  let weightGridValid = true;
  for (let i = 0; i < n; i++) {
    if (!(Math.abs(wx[i]) < 20 && Math.abs(wy[i]) < 20 && Math.abs(wz[i]) < 20)) { weightGridValid = false; break; }
  }
  function getWeightGrid(region) {
    const key = region === 'torso' || region === 'armL' || region === 'armR' || region === 'legL' || region === 'legR' ? region : 'all';
    let grid = weightGrids.get(key);
    if (grid) return grid;
    grid = { cells: new Map(), min: [Infinity, Infinity, Infinity], max: [-Infinity, -Infinity, -Infinity] };
    for (let i = 0; i < n; i++) {
      if (!weightRegionMatch(i, key)) continue;
      const c = [Math.floor(wx[i] / WEIGHT_CELL), Math.floor(wy[i] / WEIGHT_CELL), Math.floor(wz[i] / WEIGHT_CELL)];
      for (let a = 0; a < 3; a++) {
        if (c[a] < grid.min[a]) grid.min[a] = c[a];
        if (c[a] > grid.max[a]) grid.max[a] = c[a];
      }
      const k = weightGridKey(c[0], c[1], c[2]);
      let list = grid.cells.get(k);
      if (!list) { list = []; grid.cells.set(k, list); }
      list.push(i);
    }
    weightGrids.set(key, grid);
    return grid;
  }

  function nearestWeights(x, y, z, region) {
    let bestI = -1, bestD2 = Infinity;
    const spatial = weightGridValid && Math.abs(x) < 20 && Math.abs(y) < 20 && Math.abs(z) < 20;
    for (const halfH of [0.04, 0.10, 0.22]) {
      if (!spatial) {
        iterBand(y, halfH, (i) => {
          if (!weightRegionMatch(i, region)) return;
          const dx = wx[i] - x, dy = wy[i] - y, dz = wz[i] - z;
          const d2 = dx * dx + dy * dy + dz * dz;
          if (d2 < bestD2) { bestD2 = d2; bestI = i; }
        });
      } else {
        const grid = getWeightGrid(region);
        const cells = grid.cells;
        const C = WEIGHT_CELL;
        const cx = Math.floor(x / C), cy = Math.floor(y / C), cz = Math.floor(z / C);
        let maxRadius = 0;
        if (grid.min[0] !== Infinity) {
          maxRadius = Math.max(
            Math.abs(grid.min[0] - cx), Math.abs(grid.max[0] - cx),
            Math.abs(grid.min[1] - cy), Math.abs(grid.max[1] - cy),
            Math.abs(grid.min[2] - cz), Math.abs(grid.max[2] - cz));
        }
        for (let radius = 0; radius <= maxRadius; radius++) {
          if (bestI >= 0 && radius > 0) {
            const bound = Math.min(
              x - (cx - radius + 1) * C, (cx + radius) * C - x,
              y - (cy - radius + 1) * C, (cy + radius) * C - y,
              z - (cz - radius + 1) * C, (cz + radius) * C - z);
            if (bound > 0 && bound * bound > bestD2) break;
          }
          const x0 = Math.max(cx - radius, grid.min[0]), x1 = Math.min(cx + radius, grid.max[0]);
          const y0 = Math.max(cy - radius, grid.min[1]), y1 = Math.min(cy + radius, grid.max[1]);
          const z0 = Math.max(cz - radius, grid.min[2]), z1 = Math.min(cz + radius, grid.max[2]);
          for (let iy = y0; iy <= y1; iy++) {
            const gy = y < iy * C ? iy * C - y : (y > (iy + 1) * C ? y - (iy + 1) * C : 0);
            if (gy > halfH || gy * gy > bestD2) continue;
            for (let ix = x0; ix <= x1; ix++) {
              const gx = x < ix * C ? ix * C - x : (x > (ix + 1) * C ? x - (ix + 1) * C : 0);
              if (gx * gx + gy * gy > bestD2) continue;
              const edge = Math.abs(ix - cx) === radius || Math.abs(iy - cy) === radius;
              for (let side = 0; side < (edge ? 1 : 2); side++) {
                const start = edge ? z0 : cz + (side === 0 ? -radius : radius);
                const end = edge ? z1 : start;
                for (let iz = start; iz <= end; iz++) {
                  if (iz < z0 || iz > z1) continue;
                  const list = cells.get(weightGridKey(ix, iy, iz));
                  if (!list) continue;
                  for (let k = 0; k < list.length; k++) {
                    const i = list[k];
                    const dy = wy[i] - y;
                    if (Math.abs(dy) > halfH) continue;
                    const dx = wx[i] - x, dz = wz[i] - z;
                    const d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 < bestD2 || (d2 === bestD2 && bestI >= 0 && visitOrder[i] < visitOrder[bestI])) {
                      bestD2 = d2; bestI = i;
                    }
                  }
                }
              }
            }
          }
        }
      }
      if (bestI >= 0) break;
    }
    if (bestI < 0) return { idx: [boneIndex('pelvis'), 0, 0, 0], w: [1, 0, 0, 0] };
    const idx = [si.getComponent(bestI, 0), si.getComponent(bestI, 1), si.getComponent(bestI, 2), si.getComponent(bestI, 3)];
    const w = [sw.getComponent(bestI, 0), sw.getComponent(bestI, 1), sw.getComponent(bestI, 2), sw.getComponent(bestI, 3)];
    const sum = w[0] + w[1] + w[2] + w[3] || 1;
    return { idx, w: [w[0] / sum, w[1] / sum, w[2] / sum, w[3] / sum] };
  }

  // 取得軀幹某高度的一圈半徑（排除手臂），中心為 (0, cz)
  function sampleTorsoRing(y, segs, cz = -0.025) {
    const rad = new Float32Array(segs);
    const band = 0.022;
    iterBand(y, band, (i) => {
      if (armW[i] > 0.32) return;
      const x = pos.getX(i);
      const z = pos.getZ(i) - cz;
      const a = Math.atan2(x, -z); // 0 = 正前 (-Z), ±PI = 正後 (+Z)
      const r = Math.hypot(x, z);
      const s = Math.round(((a + Math.PI) / (Math.PI * 2)) * segs) % segs;
      for (let d = -2; d <= 2; d++) {
        const idx = (s + d + segs) % segs;
        if (r > rad[idx]) rad[idx] = r;
      }
    });
    // 填補空洞
    for (let pass = 0; pass < 3; pass++) {
      for (let s = 0; s < segs; s++) {
        if (rad[s] < 0.03) {
          rad[s] = Math.max(rad[(s - 1 + segs) % segs], rad[(s + 1) % segs]) * 0.96;
        }
      }
    }
    return smoothRing(rad, 2);
  }

  // 取得單側手臂在高度 y 的中心與最大半徑
  function sampleLimbSlice(y, side, kind) {
    let sx = 0, sz = 0, cnt = 0;
    const pts = [];
    iterBand(y, 0.022, (i) => {
      const px = pos.getX(i);
      if (side > 0 ? px < 0.005 : px > -0.005) return;
      if (kind === 'arm') {
        if (armW[i] < 0.45 || handW[i] > 0.4) return;
      } else {
        if ((side > 0 ? legLW[i] : legRW[i]) < 0.45) return;
      }
      sx += px; sz += pos.getZ(i); cnt++;
      pts.push(px, pos.getZ(i));
    });
    if (!cnt) return null;
    const cx = sx / cnt, cz = sz / cnt;
    let rx = 0, rz = 0, rmax = 0;
    for (let k = 0; k < pts.length; k += 2) {
      const dx = pts[k] - cx, dz = pts[k + 1] - cz;
      rx = Math.max(rx, Math.abs(dx));
      rz = Math.max(rz, Math.abs(dz));
      rmax = Math.max(rmax, Math.hypot(dx, dz));
    }
    return { cx, cz, rx, rz, rmax };
  }

  return {
    pos, nor, si, sw, bones, boneIndex, armW, handW, legLW, legRW,
    nearestWeights, sampleTorsoRing, sampleLimbSlice,
  };
}

function smoothRing(arr, radius) {
  const n = arr.length;
  const out = new Float32Array(n);
  for (let i = 0; i < n; i++) {
    let sum = 0, cnt = 0;
    for (let k = -radius; k <= radius; k++) {
      sum += arr[(i + k + n) % n];
      cnt++;
    }
    out[i] = sum / cnt;
  }
  return out;
}

// 讓布料橫跨胸溝與背溝，避免貼進凹槽變成彩繪
function bridgeConcavities(rad, segs, frontBridge, backBridge) {
  const out = new Float32Array(rad);
  const idxOfAngle = (ang) => ((Math.round(((ang + Math.PI) / (Math.PI * 2)) * segs) % segs) + segs) % segs;
  // 正前 angle = 0 (index = segs/2)
  if (frontBridge > 0) {
    const mid = segs / 2;
    const span = Math.round(segs * 0.14);
    let leftPeak = 0, rightPeak = 0;
    for (let k = 1; k <= span; k++) {
      leftPeak = Math.max(leftPeak, rad[(mid + k) % segs]);
      rightPeak = Math.max(rightPeak, rad[(mid - k + segs) % segs]);
    }
    const peak = Math.max(leftPeak, rightPeak);
    for (let k = -span; k <= span; k++) {
      const idx = (mid + k + segs) % segs;
      const t = Math.cos((k / span) * (Math.PI / 2));
      const target = lerp(rad[idx], peak * 0.99, t * frontBridge);
      if (target > out[idx]) out[idx] = target;
    }
  }
  // 正後 angle = ±PI (index = 0)
  if (backBridge > 0) {
    const span = Math.round(segs * 0.12);
    let peak = 0;
    for (let k = 1; k <= span; k++) {
      peak = Math.max(peak, rad[k % segs], rad[(segs - k) % segs]);
    }
    for (let k = -span; k <= span; k++) {
      const idx = (k + segs) % segs;
      const t = Math.cos((k / span) * (Math.PI / 2));
      const target = lerp(rad[idx], peak * 0.98, t * backBridge);
      if (target > out[idx]) out[idx] = target;
    }
  }
  return smoothRing(out, 1);
}

function finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices) {
  if (!indices.length) return null;
  const g = new THREE.BufferGeometry();
  g.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  g.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  g.setAttribute('color', new THREE.Float32BufferAttribute(colors, 3));
  g.setAttribute('skinIndex', new THREE.Uint16BufferAttribute(skinIndices, 4));
  g.setAttribute('skinWeight', new THREE.Float32BufferAttribute(skinWeights, 4));
  g.setIndex(indices);
  g.computeVertexNormals();
  g.computeBoundingBox();
  g.computeBoundingSphere();
  return g;
}

function mergeList(geoms) {
  const valid = geoms.filter(Boolean);
  if (!valid.length) return null;
  if (valid.length === 1) return valid[0];
  let totalV = 0, totalI = 0;
  for (const g of valid) {
    totalV += g.attributes.position.count;
    totalI += g.index.count;
  }
  const pos = new Float32Array(totalV * 3);
  const nor = new Float32Array(totalV * 3);
  const uv = new Float32Array(totalV * 2);
  const col = new Float32Array(totalV * 3);
  const si = new Uint16Array(totalV * 4);
  const sw = new Float32Array(totalV * 4);
  const idx = new Uint32Array(totalI);
  let vOff = 0, iOff = 0;
  for (const g of valid) {
    const vc = g.attributes.position.count;
    pos.set(g.attributes.position.array, vOff * 3);
    nor.set(g.attributes.normal.array, vOff * 3);
    uv.set(g.attributes.uv.array, vOff * 2);
    col.set(g.attributes.color.array, vOff * 3);
    si.set(g.attributes.skinIndex.array, vOff * 4);
    sw.set(g.attributes.skinWeight.array, vOff * 4);
    const gi = g.index.array;
    for (let k = 0; k < gi.length; k++) idx[iOff + k] = gi[k] + vOff;
    vOff += vc;
    iOff += gi.length;
    g.dispose();
  }
  const out = new THREE.BufferGeometry();
  out.setAttribute('position', new THREE.BufferAttribute(pos, 3));
  out.setAttribute('normal', new THREE.BufferAttribute(nor, 3));
  out.setAttribute('uv', new THREE.BufferAttribute(uv, 2));
  out.setAttribute('color', new THREE.BufferAttribute(col, 3));
  out.setAttribute('skinIndex', new THREE.BufferAttribute(si, 4));
  out.setAttribute('skinWeight', new THREE.BufferAttribute(sw, 4));
  out.setIndex(new THREE.BufferAttribute(idx, 1));
  out.computeBoundingBox();
  out.computeBoundingSphere();
  return out;
}

function skirtBoneWeights(an, x, y) {
  const pelvis = an.boneIndex('pelvis');
  const thighL = an.boneIndex('thigh_l');
  const thighR = an.boneIndex('thigh_r');
  const lower = smooth((0.88 - y) / 0.28);
  const pelvisW = 1 - lower * 0.78;
  const legW = 1 - pelvisW;
  const leftBias = smooth((x + 0.05) / 0.10);
  const wL = legW * leftBias;
  const wR = legW * (1 - leftBias);
  const sum = pelvisW + wL + wR || 1;
  return { idx: [pelvis, thighL, thighR, 0], w: [pelvisW / sum, wL / sum, wR / sum, 0] };
}

// ── 1. 垂墜上衣／外套／白袍主體 ──

function buildDrapedTorso(an, spec) {
  const segs = 64;
  const rows = spec.rows || 22;
  const topY = spec.top == null ? 1.385 : spec.top;
  const hemY = spec.hem == null ? 0.88 : spec.hem;
  const ease = spec.ease == null ? 0.018 : spec.ease;
  const drape = spec.drape == null ? 0.75 : spec.drape; // 1 = 從胸線垂直垂墜, 0 = 貼腰
  const flare = spec.flare == null ? 0.016 : spec.flare;
  const openGap = spec.openGap || 0; // 正面開襟半角（弧度），醫師白袍用
  const vNeck = spec.vNeck || 0; // V 領深度
  const cz = -0.025;

  // 先取每層身體半徑，再計算垂墜包絡（胸線不往內縮）
  const ys = [];
  const rings = [];
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    const y = lerp(topY, hemY, t);
    ys.push(y);
    const raw = an.sampleTorsoRing(y, segs, cz);
    const bridged = bridgeConcavities(raw, segs, spec.frontBridge == null ? 0.9 : spec.frontBridge, spec.backBridge == null ? 0.85 : spec.backBridge);
    rings.push(bridged);
  }

  // 記錄胸線（y 約 1.20）的最大半徑，讓下方衣身自然垂下而非凹進腰部
  let bustRow = 0;
  for (let r = 0; r <= rows; r++) {
    if (Math.abs(ys[r] - 1.20) < Math.abs(ys[bustRow] - 1.20)) bustRow = r;
  }
  const finalRings = rings.map((ring) => new Float32Array(ring));
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    const y = ys[r];
    for (let s = 0; s < segs; s++) {
      const ang = (s / segs) * Math.PI * 2 - Math.PI;
      const isFront = Math.cos(ang) < 0 ? 0 : Math.cos(ang); // 0..1 at front (angle=0 -> cos=1)
      let rad = rings[r][s] + ease + flare * smooth((1.05 - y) / 0.45);
      if (y < 1.20 && drape > 0) {
        const bustRad = rings[bustRow][s] + ease * 1.05;
        const waistDip = Math.max(0, bustRad - rad);
        // 胸下與後腰處依 drape 係數保留垂墜空間
        rad += waistDip * drape * (0.65 + 0.35 * isFront);
      }
      // 肩線稍微立體（西裝／白袍）
      if (spec.shoulderPad && y > 1.28) {
        const side = Math.abs(Math.sin(ang));
        rad += spec.shoulderPad * side * smooth((y - 1.28) / 0.08);
      }
      finalRings[r][s] = rad;
    }
    // 垂直稍微柔化
    if (r > 0 && r < rows) {
      for (let s = 0; s < segs; s++) {
        finalRings[r][s] = finalRings[r][s] * 0.72 + finalRings[r - 1][s] * 0.28;
      }
    }
  }

  // 建立網格：若 openGap > 0，從 +openGap 繞背後到 2π - openGap
  const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
  const startS = openGap > 0 ? Math.ceil((openGap / (Math.PI * 2)) * segs) : 0;
  const countS = openGap > 0 ? (segs - startS * 2) : segs;
  const stride = countS + 1;

  const totalRows = rows;
  const slopeTop = topY > 1.30;
  for (let r = 0; r <= totalRows; r++) {
    const rr = r;
    const t = rr / rows;
    for (let j = 0; j <= countS; j++) {
      let s;
      let ang;
      if (openGap > 0) {
        const frac = j / countS;
        ang = lerp(openGap, Math.PI * 2 - openGap, frac);
        let aNorm = ang > Math.PI ? ang - Math.PI * 2 : ang;
        s = ((Math.round(((aNorm + Math.PI) / (Math.PI * 2)) * segs) % segs) + segs) % segs;
        ang = aNorm;
      } else {
        s = j % segs;
        ang = (s / segs) * Math.PI * 2 - Math.PI;
      }
      let y = ys[rr];
      let rad = finalRings[rr][s];
      // 自然肩線斜坡與領口收合，避免肩膀上方出現平直方框
      if (slopeTop && r <= 4) {
        const topW = 1 - r / 4;
        const sideSlope = Math.pow(Math.abs(Math.sin(ang)), 1.5);
        const backDrop = Math.max(0, -Math.cos(ang)) * 0.016;
        y -= (0.048 * sideSlope + backDrop) * topW;
        rad -= (0.012 + 0.008 * Math.max(0, -Math.cos(ang))) * topW * topW;
      }
      // V 領（只作用在頂端附近正前方）
      if (vNeck > 0 && r <= 5) {
        const frontW = clamp01(1 - Math.abs(ang) / 0.50);
        const topW = 1 - r / 5;
        y -= vNeck * frontW * topW;
      }
      const x = Math.sin(ang) * rad;
      const z = cz - Math.cos(ang) * rad;
      positions.push(x, y, z);
      uvs.push((j / countS) * 5, y * 5);

      // 頂點明暗：領口、下擺邊緣、側面縫線與開襟內緣略暗，做出立體折線感
      let ao = 1.0;
      if (rr === rows) ao *= 0.84;
      if (rr === 0) ao *= 0.84;
      // 側縫微暗
      const sideSeam = Math.exp(-Math.pow((Math.abs(Math.abs(ang) - Math.PI / 2)) / 0.06, 2));
      ao *= 1 - 0.09 * sideSeam;
      // 前中門襟線（非開襟）
      if (spec.placket && Math.abs(ang) < 0.08) ao *= 0.90;
      // 開襟邊緣略暗勾勒輪廓
      if (openGap > 0 && (j === 0 || j === countS)) ao *= 0.78;
      // 輕微垂直垂墜褶皺
      ao *= 0.96 + 0.04 * Math.cos(ang * 8) * smooth((1.12 - y) / 0.4);
      colors.push(ao, ao, ao);

      const bw = y < 0.85 ? skirtBoneWeights(an, x, y) : an.nearestWeights(x, y, z, 'torso');
      skinIndices.push(...bw.idx);
      skinWeights.push(...bw.w);
    }
  }

  for (let r = 0; r < totalRows; r++) {
    for (let j = 0; j < countS; j++) {
      const a = r * stride + j;
      const b = a + 1;
      const c = a + stride;
      const d = c + 1;
      if (openGap > 0) {
        // ang 遞增方向為順時針（從 +X 經 +Z 到 -X），翻轉繞序讓外法線朝外
        indices.push(a, b, c, b, d, c);
      } else {
        indices.push(a, c, b, b, c, d);
      }
    }
  }
  return finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices);
}

// ── 2. 立體袖管（短袖／七分袖／長袖，離開手臂並帶袖口反折） ──

function buildSleeves(an, spec) {
  const cuffY = spec.cuff == null ? 1.15 : spec.cuff;
  const topY = spec.top == null ? 1.335 : Math.min(spec.top, 1.342);
  const ease = spec.ease == null ? 0.014 : Math.min(spec.ease, 0.018);
  const cuffFlare = spec.cuffFlare == null ? 0.007 : spec.cuffFlare;
  const minR = Math.min(spec.minR || 0.042, 0.048);
  const segs = 28;
  const rows = 10;

  const halves = [];
  for (const side of [1, -1]) {
    const slices = [];
    for (let r = 0; r <= rows; r++) {
      const y = lerp(topY, cuffY, r / rows);
      const sl = an.sampleLimbSlice(y, side, 'arm');
      slices.push({ y, sl });
    }
    for (let r = 0; r <= rows; r++) {
      if (!slices[r].sl) {
        const ref = slices.find((s) => s.sl);
        if (!ref) return null;
        slices[r].sl = Object.assign({}, ref.sl);
      }
    }
    // 限制上臂取樣半徑不超過 0.046，避免肩部三角肌點位撐出誇張墊肩
    const cx = slices.map((s) => s.sl.cx);
    const cz = slices.map((s) => s.sl.cz);
    const rads = slices.map((s, r) => {
      const t = r / rows;
      const bodyR = Math.min(s.sl.rmax, lerp(0.046, 0.036, t));
      let base = Math.max(bodyR + ease, minR);
      if (r === 0) base *= 0.80;
      else if (r === 1) base *= 0.93;
      return base + cuffFlare * t * t;
    });

    const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
    const stride = segs + 1;
    for (let r = 0; r <= rows; r++) {
      const t = r / rows;
      const y = slices[r].y;
      const rad = rads[r];
      const shoulderIn = r === 0 ? -0.024 * side : (r === 1 ? -0.011 * side : 0);
      for (let s = 0; s <= segs; s++) {
        const ang = (s / segs) * Math.PI * 2;
        const x = cx[r] + shoulderIn + Math.cos(ang) * rad;
        const z = cz[r] + Math.sin(ang) * rad;
        positions.push(x, y, z);
        uvs.push((s / segs) * 2.5, t * 3);
        let ao = 1.0;
        if (r === rows) ao *= 0.82;
        else if (r === 0) ao *= 0.84;
        colors.push(ao, ao, ao);
        const bw = an.nearestWeights(x, y, z, side > 0 ? 'armL' : 'armR');
        skinIndices.push(...bw.idx);
        skinWeights.push(...bw.w);
      }
    }
    for (let r = 0; r < rows; r++) {
      for (let s = 0; s < segs; s++) {
        const a = r * stride + s, b = a + 1, c = a + stride, d = c + 1;
        indices.push(a, b, c, b, d, c);
      }
    }
    halves.push(finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices));
  }
  return mergeList(halves);
}

// ── 3. 直筒寬鬆長褲（腰臀垂墜 + 雙腿直筒，不貼腿不卡胯） ──

function buildStraightTrousers(an, spec) {
  const waistY = spec.waist == null ? 0.99 : spec.waist;
  const crotchY = 0.79;
  const hemY = spec.hem == null ? 0.11 : spec.hem;
  const hipEase = spec.hipEase == null ? 0.020 : spec.hipEase;
  const legEase = spec.legEase == null ? 0.020 : spec.legEase;
  const ankleMinR = spec.ankleMinR == null ? 0.062 : spec.ankleMinR;
  const thighMinR = spec.thighMinR == null ? 0.088 : spec.thighMinR;

  // (A) 上半腰臀段（y: waistY -> crotchY）
  const hipGeom = buildDrapedTorso(an, {
    top: waistY,
    hem: crotchY,
    rows: 8,
    ease: hipEase,
    drape: 0.35,
    flare: 0.008,
    frontBridge: 0.92,
    backBridge: 0.95,
  });

  // (B) 左右直筒褲管（y: 0.84 -> hemY）
  const legs = [];
  const segs = 32;
  const rows = 14;
  for (const side of [1, -1]) {
    const slices = [];
    for (let r = 0; r <= rows; r++) {
      const y = lerp(0.81, hemY, r / rows);
      const sl = an.sampleLimbSlice(y, side, 'leg');
      slices.push({ y, sl });
    }
    for (let r = 0; r <= rows; r++) {
      if (!slices[r].sl) {
        const ref = slices.find((s) => s.sl);
        slices[r].sl = Object.assign({}, ref.sl);
      }
    }
    const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
    const stride = segs + 1;
    const totalRows = rows;
    for (let r = 0; r <= totalRows; r++) {
      const rr = r;
      const t = rr / rows;
      const y = slices[rr].y;
      const minR = lerp(thighMinR, ankleMinR, t);
      let rx = Math.max(slices[rr].sl.rx + legEase, minR);
      let rz = Math.max(slices[rr].sl.rz + legEase, minR * 1.04);
      let cx = slices[rr].sl.cx;
      const cz = slices[rr].sl.cz;
      // 最上兩層收進臀部區塊內，避免胯側凸出直角台階
      if (rr === 0) { cx = side * Math.min(Math.abs(cx), 0.095); rx = Math.min(rx, 0.078); }
      else if (rr === 1) { cx = side * Math.min(Math.abs(cx), 0.102); rx = Math.min(rx, 0.084); }
      for (let s = 0; s <= segs; s++) {
        const ang = (s / segs) * Math.PI * 2;
        const x = cx + Math.cos(ang) * rx;
        const z = cz + Math.sin(ang) * rz;
        positions.push(x, y, z);
        uvs.push((s / segs) * 3, t * 7);
        let ao = 1.0;
        if (rr === rows) ao *= 0.84;
        const crease = Math.exp(-Math.pow(Math.sin(ang), 2) / 0.04);
        ao *= 1 - 0.06 * crease;
        colors.push(ao, ao, ao);
        const bw = an.nearestWeights(x, y, z, side > 0 ? 'legL' : 'legR');
        skinIndices.push(...bw.idx);
        skinWeights.push(...bw.w);
      }
    }
    for (let r = 0; r < totalRows; r++) {
      for (let s = 0; s < segs; s++) {
        const a = r * stride + s, b = a + 1, c = a + stride, d = c + 1;
        indices.push(a, b, c, b, d, c);
      }
    }
    legs.push(finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices));
  }
  return mergeList([hipGeom, ...legs]);
}

// ── 4. 百褶裙／及膝窄裙（立體褶皺 + 褶溝陰影 + 腰頭） ──

function buildSkirt(an, spec) {
  const waistY = spec.waist == null ? 0.99 : spec.waist;
  const hemY = spec.hem == null ? 0.50 : spec.hem;
  const pleats = spec.pleats || 0;
  const pleatDepth = spec.pleatDepth || 0.017;
  const ease = spec.ease == null ? 0.020 : spec.ease;
  const flare = spec.flare == null ? 0.048 : spec.flare;
  const segs = pleats ? 120 : 64;
  const rows = 18;
  const cz = -0.025;

  const baseRings = [];
  const ys = [];
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    const y = lerp(waistY, hemY, t);
    ys.push(y);
    const raw = an.sampleTorsoRing(y, segs, cz);
    baseRings.push(bridgeConcavities(raw, segs, 0.95, 0.95));
  }
  // 臀線最大半徑，裙身從臀部往下直落或微張，不往內縮進雙腿縫
  let hipRow = 0;
  for (let r = 0; r <= rows; r++) {
    if (Math.abs(ys[r] - 0.87) < Math.abs(ys[hipRow] - 0.87)) hipRow = r;
  }

  const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
  const stride = segs + 1;
  const totalRows = rows;
  for (let r = 0; r <= totalRows; r++) {
    const isLip = false;
    const rr = r;
    const t = rr / rows;
    const y = ys[rr];
    for (let s = 0; s <= segs; s++) {
      const ss = s % segs;
      const ang = (ss / segs) * Math.PI * 2 - Math.PI;
      let rad = baseRings[rr][ss] + ease;
      if (rr > hipRow) {
        const hipRad = baseRings[hipRow][ss] + ease;
        const tBelow = (rr - hipRow) / (rows - hipRow);
        rad = Math.max(rad, hipRad) + flare * tBelow;
      } else {
        rad += flare * 0.12 * (rr / Math.max(1, hipRow));
      }
      // 百褶刀褶波形 + 褶溝 AO 陰影
      let pleatAO = 1.0;
      if (pleats > 0) {
        const phase = ((ss / segs) * pleats) % 1; // 0..1
        // 刀褶鋸齒波：緩升急降，立體折線分明
        const wave = phase < 0.72 ? (phase / 0.72) : (1 - (phase - 0.72) / 0.28);
        const amp = pleatDepth * smooth(t / 0.85);
        rad += (wave - 0.35) * amp;
        pleatAO = lerp(0.64, 1.05, wave);
        pleatAO = lerp(1.0, pleatAO, smooth(t / 0.25));
      }
      if (isLip) rad -= 0.009;
      const x = Math.sin(ang) * rad;
      const z = cz - Math.cos(ang) * rad;
      positions.push(x, y, z);
      uvs.push((s / segs) * 8, t * 5);
      let ao = pleatAO;
      if (isLip) ao *= 0.65;
      else if (rr === rows) ao *= 0.88;
      if (rr <= 1) ao *= 0.84; // 腰頭下方折線陰影
      ao = clamp(ao, 0.55, 1.06);
      colors.push(ao, ao, ao);
      const bw = skirtBoneWeights(an, x, y);
      skinIndices.push(...bw.idx);
      skinWeights.push(...bw.w);
    }
  }
  for (let r = 0; r < totalRows; r++) {
    for (let s = 0; s < segs; s++) {
      const a = r * stride + s, b = a + 1, c = a + stride, d = c + 1;
      indices.push(a, c, b, b, c, d);
    }
  }
  return finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices);
}

// ── 5. 貼身運動衣片（瑜珈老師：保留分件下擺、高腰頭、側縫陰影） ──

function buildFittedShell(body, an, spec) {
  const src = body.geometry;
  const pos = src.attributes.position, nor = src.attributes.normal;
  const si = src.attributes.skinIndex, sw = src.attributes.skinWeight;
  const index = src.index.array;
  const count = pos.count;
  const fields = new Float32Array(count * 3);
  const relevant = new Uint8Array(count);
  const offset = spec.offset == null ? 0.008 : spec.offset;
  const topY = spec.top == null ? 1.38 : spec.top;
  const hemY = spec.hem == null ? 0.94 : spec.hem;

  for (let i = 0; i < count; i++) {
    const y = pos.getY(i);
    if (y < hemY - 0.05 || y > topY + 0.06) continue;
    relevant[i] = 1;
    const x = pos.getX(i), z = pos.getZ(i);
    const front = smooth((-z - 0.01) / 0.05);
    const back = smooth((z - 0.005) / 0.05);
    let neckY = spec.scoop ? (topY - front * (spec.tankCut ? 0.072 : 0.032) * clamp01(1 - Math.abs(x) / (spec.tankCut ? 0.078 : 0.08))) : topY;
    if (spec.tankCut) {
      // 背後微挖美背運動領口
      neckY -= back * 0.052 * clamp01(1 - Math.abs(x) / 0.072);
    }
    fields[i * 3] = y - hemY;
    fields[i * 3 + 1] = neckY - y;
    let reg = 1;
    if (spec.tankCut) {
      // 無袖運動背心：肩膀外側袖口自然內收，手臂完全露出
      const strapOuterX = y > 1.28 ? lerp(0.118, 0.106, clamp01((y - 1.28) / 0.10)) : 0.158;
      const underArm = Math.abs(x) > strapOuterX && y > 1.19;
      if (an.armW[i] >= 0.32 || underArm) reg = -1;
    } else if (an.armW[i] >= 0.42) {
      if (spec.arms === false || an.handW[i] > 0.35) reg = -1;
      else reg = y > (spec.cuff || 0.885) ? 1 : -1;
    }
    fields[i * 3 + 2] = reg;
  }

  const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], outIndex = [];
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
    const total = top.reduce((s, e) => s + e[1], 0) || 1;
    for (let c = 0; c < 4; c++) {
      skinIndices.push(top[c] ? top[c][0] : 0);
      skinWeights.push(top[c] ? top[c][1] / total : 0);
    }

    // 邊緣加厚（下擺／腰頭／袖口）+ 側縫陰影
    let extra = offset;
    let ao = 1.0;
    const dHem = Math.abs(y - hemY);
    const dTop = Math.abs(y - topY);
    if (dHem < 0.025) { extra += 0.004 * (1 - dHem / 0.025); ao *= 0.84; }
    if (dTop < 0.022) { extra += 0.003 * (1 - dTop / 0.022); ao *= 0.88; }
    // 外側縫線陰影
    const sideSeam = Math.exp(-Math.pow(z + 0.025, 2) / 0.00018);
    ao *= 1 - 0.10 * sideSeam;

    const id = positions.length / 3;
    positions.push(x + nx * extra, y + ny * extra, z + nz * extra);
    uvs.push(Math.atan2(x, -(z + 0.01)) / Math.PI * 5, y * 10);
    colors.push(ao, ao, ao);
    vertexMap.set(key, id);
    return id;
  }

  for (let t = 0; t < index.length; t += 3) {
    const ids = [index[t], index[t + 1], index[t + 2]];
    if (!relevant[ids[0]] || !relevant[ids[1]] || !relevant[ids[2]]) continue;
    let outside = false, inside = true;
    for (let f = 0; f < 3; f++) {
      const a = fields[ids[0] * 3 + f], b = fields[ids[1] * 3 + f], c = fields[ids[2] * 3 + f];
      if (a < 0 && b < 0 && c < 0) { outside = true; break; }
      if (a < 0 || b < 0 || c < 0) inside = false;
    }
    if (outside) continue;
    let ring;
    if (inside) {
      ring = ids.map((_, k) => { const b = [0, 0, 0]; b[k] = 1; return vertex(ids, b); });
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
  return finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, outIndex);
}

// ── 6. 立體配件：領子、翻領、領帶、領巾、口袋、腰帶、鈕扣 ──

function buildBand(an, yTop, yBot, ease, segs = 56, shade = 0.92) {
  const cz = -0.025;
  const rTop = bridgeConcavities(an.sampleTorsoRing(yTop, segs, cz), segs, 0.95, 0.95);
  const rBot = bridgeConcavities(an.sampleTorsoRing(yBot, segs, cz), segs, 0.95, 0.95);
  const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
  const stride = segs + 1;
  const rows = 3;
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    const y = lerp(yTop, yBot, t);
    const bulge = Math.sin(t * Math.PI) * 0.005;
    for (let s = 0; s <= segs; s++) {
      const ss = s % segs;
      const ang = (ss / segs) * Math.PI * 2 - Math.PI;
      const rad = lerp(rTop[ss], rBot[ss], t) + ease + bulge;
      const x = Math.sin(ang) * rad;
      const z = cz - Math.cos(ang) * rad;
      positions.push(x, y, z);
      uvs.push((s / segs) * 4, t);
      const ao = (r === 0 || r === rows) ? shade * 0.84 : shade;
      colors.push(ao, ao, ao);
      const bw = an.nearestWeights(x, y, z, 'torso');
      skinIndices.push(...bw.idx);
      skinWeights.push(...bw.w);
    }
  }
  for (let r = 0; r < rows; r++) {
    for (let s = 0; s < segs; s++) {
      const a = r * stride + s, b = a + 1, c = a + stride, d = c + 1;
      indices.push(a, c, b, b, c, d);
    }
  }
  return finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices);
}

// 襯衫翻領（環繞頸部並在前方垂出兩個尖領片）
function buildShirtCollar(an, ease = 0.018) {
  const segs = 48;
  const cz = -0.025;
  const rNeck = an.sampleTorsoRing(1.40, segs, cz);
  const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
  const stride = segs + 1;
  const rows = 3;
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    for (let s = 0; s <= segs; s++) {
      const ss = s % segs;
      const ang = (ss / segs) * Math.PI * 2 - Math.PI;
      const frontPoint = Math.exp(-Math.pow((Math.abs(ang) - 0.34) / 0.24, 2));
      const drop = 0.022 + frontPoint * 0.032;
      const y = lerp(1.404, 1.404 - drop, t);
      const rad = Math.min(rNeck[ss], 0.072) + ease * 0.65 + t * (0.014 + frontPoint * 0.010);
      const x = Math.sin(ang) * rad;
      const z = cz - Math.cos(ang) * rad;
      positions.push(x, y, z);
      uvs.push((s / segs) * 4, t);
      const ao = r === rows ? 0.80 : (r === 0 ? 0.90 : 1.0);
      colors.push(ao, ao, ao);
      const bw = an.nearestWeights(x, 1.39, z, 'torso');
      skinIndices.push(...bw.idx);
      skinWeights.push(...bw.w);
    }
  }
  for (let r = 0; r < rows; r++) {
    for (let s = 0; s < segs; s++) {
      const a = r * stride + s, b = a + 1, c = a + stride, d = c + 1;
      indices.push(a, c, b, b, c, d);
    }
  }
  return finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices);
}

// 貼在身體前方的立體片（領帶、口袋、翻領、領巾尾、鈕扣）
function buildFrontPatch(an, pts, thickness = 0.005, boneName = 'spine_03') {
  // pts: array of rows, each row is array of [x, y, zOff, shade]
  const rows = pts.length - 1;
  const cols = pts[0].length - 1;
  const stride = cols + 1;
  const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
  const cz = -0.025;
  const spineIdx = an.boneIndex(boneName);

  function torsoZFront(x, y) {
    const segs = 64;
    const ring = bridgeConcavities(an.sampleTorsoRing(y, segs, cz), segs, 0.95, 0.9);
    const estR = ring[segs / 2];
    const ang = Math.asin(clamp(x / Math.max(0.05, estR), -0.95, 0.95));
    const s = ((Math.round(((ang + Math.PI) / (Math.PI * 2)) * segs) % segs) + segs) % segs;
    return cz - Math.cos(ang) * ring[s];
  }

  for (let r = 0; r <= rows; r++) {
    for (let c = 0; c <= cols; c++) {
      const [x, y, zOff, shade] = pts[r][c];
      const z = torsoZFront(x, y) - zOff - thickness;
      positions.push(x, y, z);
      uvs.push(c / Math.max(1, cols), r / Math.max(1, rows));
      const ao = shade == null ? 0.96 : shade;
      colors.push(ao, ao, ao);
      const bw = y < 0.85 ? skirtBoneWeights(an, x, y) : { idx: [spineIdx, an.boneIndex('spine_02'), 0, 0], w: [0.75, 0.25, 0, 0] };
      skinIndices.push(...bw.idx);
      skinWeights.push(...bw.w);
    }
  }
  for (let r = 0; r < rows; r++) {
    for (let c = 0; c < cols; c++) {
      const a = r * stride + c, b = a + 1, cc = a + stride, d = cc + 1;
      indices.push(a, cc, b, b, cc, d);
    }
  }
  return finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices);
}

function buildSchoolBow(an) {
  // 經典學生制服蝴蝶結領結（左右展開，清晰置於白襯衫領口前）
  const parts = [];
  const zb = 0.010;
  // 中央結
  parts.push(buildFrontPatch(an, [
    [[-0.014, 1.368, 0.018 + zb, 0.84], [0, 1.368, 0.025 + zb, 1.04], [0.014, 1.368, 0.018 + zb, 0.84]],
    [[-0.013, 1.342, 0.018 + zb, 0.82], [0, 1.342, 0.025 + zb, 1.02], [0.013, 1.342, 0.018 + zb, 0.82]],
  ], 0.006, 'spine_03'));
  // 左右蝴蝶結翼 + 垂帶
  for (const side of [1, -1]) {
    const xIn = side * 0.010, xMid = side * 0.036, xOut = side * 0.056;
    const wing = side > 0
      ? [
          [[xIn, 1.366, 0.028, 0.82], [xMid, 1.374, 0.033, 1.02], [xOut, 1.370, 0.028, 0.84]],
          [[xIn, 1.346, 0.028, 0.80], [xMid, 1.338, 0.033, 0.96], [xOut, 1.342, 0.028, 0.80]],
        ]
      : [
          [[xOut, 1.370, 0.028, 0.84], [xMid, 1.374, 0.033, 1.02], [xIn, 1.366, 0.028, 0.82]],
          [[xOut, 1.342, 0.028, 0.80], [xMid, 1.338, 0.033, 0.96], [xIn, 1.346, 0.028, 0.80]],
        ];
    parts.push(buildFrontPatch(an, wing, 0.005, 'spine_03'));
    const tIn = side * 0.006, tMid = side * 0.020, tOut = side * 0.032;
    const tail = side > 0
      ? [
          [[tIn, 1.346, 0.028, 0.86], [tMid, 1.344, 0.032, 1.00], [tOut, 1.342, 0.028, 0.86]],
          [[tIn * 1.6, 1.282, 0.030, 0.80], [tMid * 1.3, 1.276, 0.033, 0.92], [tOut * 1.2, 1.280, 0.028, 0.78]],
        ]
      : [
          [[tOut, 1.342, 0.028, 0.86], [tMid, 1.344, 0.032, 1.00], [tIn, 1.346, 0.028, 0.86]],
          [[tOut * 1.2, 1.280, 0.028, 0.78], [tMid * 1.3, 1.276, 0.033, 0.92], [tIn * 1.6, 1.282, 0.030, 0.80]],
        ];
    parts.push(buildFrontPatch(an, tail, 0.004, 'spine_03'));
  }
  return mergeList(parts);
}

function buildLapels(an, spec) {
  const zOff = spec.zOff || 0.028;
  const topY = spec.topY || 1.38;
  const botY = spec.botY || 1.11;
  const width = spec.width || 0.036;
  const gapTop = spec.gapTop || 0.048;
  const gapBot = spec.gapBot || 0.014;
  const parts = [];
  for (const side of [1, -1]) {
    const rows = [];
    for (let r = 0; r <= 4; r++) {
      const t = r / 4;
      const y = lerp(topY, botY, t);
      const innerX = side * lerp(gapTop, gapBot, t);
      const outerX = innerX + side * width * (0.75 + 0.35 * Math.sin(t * Math.PI));
      const row = side > 0
        ? [[innerX, y, zOff + 0.002, 0.76], [lerp(innerX, outerX, 0.5), y, zOff + 0.007, 1.02], [outerX, y, zOff + 0.002, 0.82]]
        : [[outerX, y, zOff + 0.002, 0.82], [lerp(innerX, outerX, 0.5), y, zOff + 0.007, 1.02], [innerX, y, zOff + 0.002, 0.76]];
      rows.push(row);
    }
    parts.push(buildFrontPatch(an, rows, 0.005, 'spine_03'));
  }
  return mergeList(parts);
}

function buildPocket(an, x0, x1, yTop, yBot, zOff = 0.026) {
  const rows = [
    [[x0, yTop, zOff, 0.72], [(x0 + x1) / 2, yTop, zOff + 0.003, 0.78], [x1, yTop, zOff, 0.72]],
    [[x0, lerp(yTop, yBot, 0.5), zOff + 0.002, 0.90], [(x0 + x1) / 2, lerp(yTop, yBot, 0.5), zOff + 0.005, 1.0], [x1, lerp(yTop, yBot, 0.5), zOff + 0.002, 0.90]],
    [[x0, yBot, zOff, 0.76], [(x0 + x1) / 2, yBot, zOff + 0.002, 0.82], [x1, yBot, zOff, 0.76]],
  ];
  return buildFrontPatch(an, rows, 0.004, yTop > 1.05 ? 'spine_03' : 'pelvis');
}

function buildButtons(an, ys, zOff = 0.028) {
  const parts = [];
  for (const y of ys) {
    const r = 0.0075;
    const rows = [
      [[-r, y + r, zOff, 0.75], [0, y + r, zOff + 0.004, 1.0], [r, y + r, zOff, 0.75]],
      [[-r, y, zOff + 0.002, 0.85], [0, y, zOff + 0.006, 1.05], [r, y, zOff + 0.002, 0.85]],
      [[-r, y - r, zOff, 0.70], [0, y - r, zOff + 0.003, 0.85], [r, y - r, zOff, 0.70]],
    ];
    parts.push(buildFrontPatch(an, rows, 0.004, 'spine_02'));
  }
  return mergeList(parts);
}

function buildFlightScarf(an) {
  // 優雅貼頸航空絲巾：繞頸一圈（半徑約 5.8cm，不再橫跨雙肩）+ 右鎖骨立體絲巾結與垂帶
  const parts = [];
  const segs = 36, rows = 4;
  const positions = [], uvs = [], colors = [], skinIndices = [], skinWeights = [], indices = [];
  const neckBone = an.boneIndex('neck_01'), chestBone = an.boneIndex('spine_03');
  for (let r = 0; r <= rows; r++) {
    const t = r / rows;
    const y = lerp(1.404, 1.366, t);
    const rx = lerp(0.056, 0.064, t);
    const rz = lerp(0.058, 0.068, t);
    const cz = lerp(0.002, -0.006, t);
    const shade = 0.84 + 0.16 * Math.sin(t * Math.PI);
    for (let s = 0; s <= segs; s++) {
      const a = (s / segs) * Math.PI * 2;
      const x = Math.sin(a) * rx;
      const z = cz - Math.cos(a) * rz;
      positions.push(x, y, z);
      uvs.push(s / segs * 4, t);
      colors.push(shade, shade, shade);
      skinIndices.push(neckBone, chestBone, 0, 0);
      skinWeights.push(0.55 * (1 - t) + 0.25, 0.45 * t + 0.20, 0, 0);
    }
  }
  const stride = segs + 1;
  for (let r = 0; r < rows; r++) {
    for (let s = 0; s < segs; s++) {
      const a = r * stride + s, b = a + 1, c = a + stride, d = c + 1;
      indices.push(a, c, b, b, c, d);
    }
  }
  parts.push(finalizeGeometry(positions, uvs, colors, skinIndices, skinWeights, indices));
  // 前側斜結與小巧絲巾垂尾（貼於領口前，不干擾肩膀）
  const knot = buildFrontPatch(an, [
    [[0.006, 1.376, 0.014, 0.88], [0.020, 1.376, 0.020, 1.06], [0.034, 1.374, 0.014, 0.88]],
    [[0.008, 1.354, 0.014, 0.84], [0.022, 1.352, 0.020, 1.02], [0.036, 1.352, 0.014, 0.84]],
  ], 0.005, 'spine_03');
  const tail = buildFrontPatch(an, [
    [[0.012, 1.356, 0.014, 0.90], [0.025, 1.354, 0.019, 1.04], [0.036, 1.350, 0.014, 0.88]],
    [[0.016, 1.310, 0.014, 0.90], [0.030, 1.304, 0.019, 1.02], [0.043, 1.298, 0.013, 0.86]],
    [[0.020, 1.270, 0.013, 0.82], [0.033, 1.264, 0.017, 0.94], [0.044, 1.260, 0.012, 0.78]],
  ], 0.004, 'spine_03');
  parts.push(knot, tail);
  return mergeList(parts);
}

function buildNurseBadge(an) {
  // 左胸護理師識別證名牌（清楚區隔護士與瑜珈服）
  return buildFrontPatch(an, [
    [[0.042, 1.252, 0.024, 0.96], [0.062, 1.252, 0.027, 1.04], [0.082, 1.252, 0.024, 0.96]],
    [[0.042, 1.216, 0.024, 0.92], [0.062, 1.216, 0.027, 1.00], [0.082, 1.216, 0.024, 0.92]],
  ], 0.003, 'spine_03');
}

function buildStethoscope(an) {
  // 醫師聽診器軟管（自然垂掛於頸部兩側至胸口）
  const parts = [];
  for (const side of [1, -1]) {
    const xTop = side * 0.056, xMid = side * 0.064, xBot = side * 0.058;
    const w = 0.007;
    const rows = [
      [[xTop - w, 1.388, 0.018, 0.82], [xTop, 1.388, 0.024, 1.0], [xTop + w, 1.388, 0.018, 0.82]],
      [[xMid - w, 1.300, 0.022, 0.82], [xMid, 1.300, 0.028, 1.0], [xMid + w, 1.300, 0.022, 0.82]],
      [[xBot - w, 1.190, 0.024, 0.82], [xBot, 1.190, 0.030, 1.0], [xBot + w, 1.190, 0.024, 0.82]],
    ];
    parts.push(buildFrontPatch(an, rows, 0.004, 'spine_03'));
  }
  // 聽診頭圓盤（右側胸前）
  parts.push(buildFrontPatch(an, [
    [[0.046, 1.192, 0.026, 0.85], [0.058, 1.196, 0.032, 1.05], [0.070, 1.192, 0.026, 0.85]],
    [[0.046, 1.170, 0.026, 0.80], [0.058, 1.166, 0.032, 0.98], [0.070, 1.170, 0.026, 0.80]],
  ], 0.005, 'spine_03'));
  return mergeList(parts);
}

// ── 主建構函式：回傳某職業服裝的各分層衣片 ──
// piece: { role, layer, fabric, geometry, hasBack }
// role: 'main' | 'secondary' | 'white' | 'accent' | 'trim'
// layer: 0=內搭褲/內搭衣, 1=外罩上衣/裙/白袍, 2=立體細節（領、翻領、口袋、領帶、領巾）

export function buildOccupationPieces(body, outfitId, opts = {}) {
  if (!body || !body.geometry || !body.skeleton) return [];
  const id = normalizeOccupation(outfitId);
  const withGlb = !!opts.withGlb;
  const an = getBodyAnalyzer(body);
  const pieces = [];
  const shoulderYoke = (offset = 0.012, scoop = false) => buildFittedShell(body, an, {
    top: 1.394, hem: 1.29, offset, arms: true, cuff: 1.275, scoop,
  });
  const add = (role, geometry, o = {}) => {
    if (!geometry) return;
    pieces.push({
      role,
      layer: o.layer == null ? 1 : o.layer,
      fabric: o.fabric || 'cotton',
      hasBack: o.hasBack !== false,
      geometry,
    });
  };

  if (id === 'nurse') {
    if (!withGlb) {
      add('secondary', buildStraightTrousers(an, {
        waist: 0.99, hem: 0.11, hipEase: 0.018, legEase: 0.020, thighMinR: 0.088, ankleMinR: 0.064,
      }), { layer: 0, fabric: 'linen' });
      add('main', buildDrapedTorso(an, {
        top: 1.385, hem: 0.84, ease: 0.020, drape: 0.85, flare: 0.018, vNeck: 0.095,
      }), { layer: 1, fabric: 'linen' });
      add('main', mergeList([shoulderYoke(0.013, true), buildSleeves(an, {
        top: 1.355, cuff: 1.155, ease: 0.020, cuffFlare: 0.012, minR: 0.056,
      })]), { layer: 1, fabric: 'linen' });
    }
    // 胸前識別證 + 雙側下擺口袋
    add('accent', buildNurseBadge(an), { layer: 2, fabric: 'satin', hasBack: false });
    add('trim', mergeList([
      buildPocket(an, 0.045, 0.112, 0.96, 0.87, 0.024),
      buildPocket(an, -0.112, -0.045, 0.96, 0.87, 0.024),
    ]), { layer: 2, fabric: 'linen', hasBack: false });
  } else if (id === 'student') {
    if (!withGlb) {
      add('white', buildDrapedTorso(an, {
        top: 1.392, hem: 0.97, ease: 0.015, drape: 0.65, flare: 0.008, placket: true,
      }), { layer: 0, fabric: 'linen' });
      add('white', mergeList([shoulderYoke(0.012, false), buildSleeves(an, {
        top: 1.355, cuff: 1.16, ease: 0.018, cuffFlare: 0.010, minR: 0.054,
      })]), { layer: 0, fabric: 'linen' });
    }
    // 及膝 24 道刀褶百褶裙 + 立體腰頭
    add('main', buildSkirt(an, {
      waist: 0.99, hem: 0.50, pleats: 24, pleatDepth: 0.020, ease: 0.020, flare: 0.058,
    }), { layer: 1, fabric: 'suit' });
    add('main', buildBand(an, 1.008, 0.968, 0.022, 64, 0.86), { layer: 2, fabric: 'suit', hasBack: false });
    // 立體白襯衫翻領 + 酒紅學院蝴蝶結
    add('white', buildShirtCollar(an, 0.015), { layer: 2, fabric: 'linen' });
    add('accent', buildSchoolBow(an), { layer: 2, fabric: 'satin', hasBack: false });
  } else if (id === 'office') {
    if (!withGlb) {
      add('white', buildDrapedTorso(an, {
        top: 1.392, hem: 0.95, ease: 0.011, drape: 0.45, flare: 0.004,
      }), { layer: 0, fabric: 'linen' });
      add('secondary', buildStraightTrousers(an, {
        waist: 0.99, hem: 0.11, hipEase: 0.017, legEase: 0.018, thighMinR: 0.086, ankleMinR: 0.060,
      }), { layer: 0, fabric: 'suit' });
      add('main', buildDrapedTorso(an, {
        top: 1.39, hem: 0.79, ease: 0.022, drape: 0.58, flare: 0.022, vNeck: 0.15,
      }), { layer: 1, fabric: 'suit' });
      add('main', mergeList([shoulderYoke(0.014, true), buildSleeves(an, {
        top: 1.358, cuff: 0.885, ease: 0.018, cuffFlare: 0.006, minR: 0.044,
      })]), { layer: 1, fabric: 'suit' });
      add('white', buildShirtCollar(an, 0.012), { layer: 2, fabric: 'linen' });
      add('main', buildLapels(an, { zOff: 0.026, topY: 1.38, botY: 1.13, width: 0.036, gapTop: 0.052, gapBot: 0.015 }), { layer: 2, fabric: 'suit', hasBack: false });
      add('trim', mergeList([
        buildButtons(an, [1.08, 1.00], 0.028),
        buildPocket(an, 0.045, 0.112, 0.92, 0.85, 0.030),
        buildPocket(an, -0.112, -0.045, 0.92, 0.85, 0.030),
      ]), { layer: 2, fabric: 'suit', hasBack: false });
    }
  } else if (id === 'doctor') {
    if (!withGlb) {
      add('secondary', buildDrapedTorso(an, {
        top: 1.39, hem: 0.94, ease: 0.013, drape: 0.55, flare: 0.006,
      }), { layer: 0, fabric: 'linen' });
      add('secondary', buildStraightTrousers(an, {
        waist: 0.99, hem: 0.11, hipEase: 0.017, legEase: 0.018, thighMinR: 0.085, ankleMinR: 0.060,
      }), { layer: 0, fabric: 'suit' });
    }
    // 修身開襟及膝醫師白袍（合肩立體長袖，不再像寬筒帳篷）
    add('white', buildDrapedTorso(an, {
      top: 1.390, hem: 0.56, rows: 26, ease: 0.024, drape: 0.82, flare: 0.028, openGap: 0.34,
    }), { layer: 1, fabric: 'linen' });
    add('white', mergeList([buildFittedShell(body, an, { top: 1.394, hem: 1.24, offset: 0.019, arms: true, cuff: 1.22, scoop: true }), buildSleeves(an, {
      top: 1.356, cuff: 0.885, ease: 0.019, cuffFlare: 0.005, minR: 0.044,
    })]), { layer: 1, fabric: 'linen' });
    // 白袍翻領 + 胸袋 + 左右大貼袋 + 聽診器
    add('white', mergeList([
      buildLapels(an, { zOff: 0.030, topY: 1.38, botY: 1.12, width: 0.038, gapTop: 0.056, gapBot: 0.044 }),
      buildPocket(an, 0.065, 0.122, 1.24, 1.17, 0.032),
      buildPocket(an, 0.072, 0.144, 0.92, 0.80, 0.036),
      buildPocket(an, -0.144, -0.072, 0.92, 0.80, 0.036),
    ]), { layer: 2, fabric: 'linen', hasBack: false });
    add('trim', buildStethoscope(an), { layer: 2, fabric: 'satin', hasBack: false });
  } else if (id === 'flight') {
    if (!withGlb) {
      add('main', buildSkirt(an, {
        waist: 0.99, hem: 0.50, pleats: 0, ease: 0.020, flare: 0.018,
      }), { layer: 0, fabric: 'suit' });
      add('main', buildDrapedTorso(an, {
        top: 1.39, hem: 0.84, ease: 0.020, drape: 0.48, flare: 0.020, vNeck: 0.08,
      }), { layer: 1, fabric: 'suit' });
      add('main', mergeList([shoulderYoke(0.014, true), buildSleeves(an, {
        top: 1.356, cuff: 0.94, ease: 0.016, cuffFlare: 0.005, minR: 0.043,
      })]), { layer: 1, fabric: 'suit' });
      add('trim', mergeList([
        buildButtons(an, [1.14, 1.05, 0.96], 0.026),
        buildBand(an, 1.005, 0.975, 0.024, 56, 0.82),
      ]), { layer: 2, fabric: 'satin', hasBack: false });
    }
    // 貼頸航空絲巾（與 MakeHuman CC0 套裝完美搭配）
    add('accent', buildFlightScarf(an), { layer: 2, fabric: 'satin' });
  } else if (id === 'yoga') {
    // 瑜珈老師：與護士截然不同的運動剪裁——無袖短版運動背心（露臂、微露腰際）+ 深炭色高腰塑型瑜珈褲
    add('secondary', buildFittedShell(body, an, {
      top: 1.045, hem: 0.095, offset: 0.0065, arms: false,
    }), { layer: 0, fabric: 'knit', hasBack: false });
    // 高腰寬版塑型腰頭
    add('secondary', buildBand(an, 1.052, 0.992, 0.010, 56, 0.82), { layer: 1, fabric: 'knit', hasBack: false });
    // 無袖短版運動上衣（大方領口、美背肩帶、下擺止於腰線上方，與長袖/短袖寬鬆刷手服完全不同）
    add('main', buildFittedShell(body, an, {
      top: 1.385, hem: 1.095, offset: 0.008, arms: false, scoop: true, tankCut: true,
    }), { layer: 1, fabric: 'knit', hasBack: false });
    // 運動下擺鬆緊收口帶
    add('trim', buildBand(an, 1.112, 1.088, 0.012, 56, 0.88), { layer: 2, fabric: 'knit', hasBack: false });
  }

  return pieces;
}
