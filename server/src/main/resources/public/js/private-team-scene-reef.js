import * as THREE from './vendor/three.module.min.js';
import { privateTeamSeededRand } from './private-team-scene-window.js';

/**
 * 水族箱石礁（#928）：幾座岩礁，岩石＋各式珊瑚全部合併成單一 BufferGeometry（頂點色），只有 1 個 draw call。
 * x/z 是礁中心，r 是礁的占地半徑，h 是礁頂高出沙面的高度。
 */
export const PRIVATE_TEAM_REEFS = [
  { x: -0.85, z: 0.38, r: 0.52, h: 0.62, seed: 11 },
  { x: 0.78, z: -0.42, r: 0.62, h: 0.88, seed: 23 },
  { x: 0.12, z: 0.72, r: 0.4, h: 0.36, seed: 37 },
  { x: -0.42, z: -0.88, r: 0.46, h: 0.52, seed: 41 },
  { x: 1.1, z: 0.6, r: 0.34, h: 0.3, seed: 53 }
];

const REEF_BASE_Y = -3.068;
/** 魚游過礁頂時至少保留的間距。 */
export const PRIVATE_TEAM_REEF_FISH_MARGIN = 0.28;

const ROCK_COLORS = [0x6d7480, 0x7b6a58, 0x5c7466, 0x8a8478];
const CORAL_COLORS = [0xff6f61, 0xf08cc8, 0xffa84a, 0xb07be8, 0xff8f6a];
const BRAIN_COLORS = [0xe8c06a, 0x58c8a8, 0xd8a0e8];

/** 某個 x/z 的礁頂 y（沒有礁就回傳 null）；礁剖面為平滑的圓丘，供魚游過時抬高避開。 */
export function privateTeamReefTopY(x, z, reefs = PRIVATE_TEAM_REEFS) {
  let top = null;
  for (let i = 0; i < reefs.length; i++) {
    const rf = reefs[i];
    const d = Math.hypot(x - rf.x, z - rf.z) / rf.r;
    if (d >= 1) continue;
    const k = 1 - d * d;
    const y = REEF_BASE_Y + rf.h * Math.sqrt(k) * (0.35 + 0.65 * k);
    if (top == null || y > top) top = y;
  }
  return top;
}

/** OKI-233：魚改成從礁石旁邊繞過去（不再往上抬）。魚身要高出礁面這麼多才算沒碰到。 */
export const PRIVATE_TEAM_REEF_FISH_CLEAR_Y = 0.1;
/** 繞礁時離礁邊再留的水平距離。 */
export const PRIVATE_TEAM_REEF_FISH_SIDE_MARGIN = 0.1;
/** 魚被推開後不超出缸壁。 */
const FISH_WALL_LIMIT = 1.6;

function reefProfile(d) {
  const k = 1 - d * d;
  return Math.sqrt(Math.max(0, k)) * (0.35 + 0.65 * k);
}

/** 該礁在高度 y 的水平截面半徑（礁中心算起，世界單位）。y 高於礁頂回傳 0。 */
export function privateTeamReefRadiusAtY(rf, y) {
  const need = (y - REEF_BASE_Y) / rf.h;
  if (need >= 1) return 0;
  if (need <= 0) return rf.r;
  let lo = 0;
  let hi = 1;
  for (let i = 0; i < 22; i++) {
    const mid = (lo + hi) / 2;
    if (reefProfile(mid) > need) lo = mid;
    else hi = mid;
  }
  return hi * rf.r;
}

/**
 * 魚的位置若會碰到礁，就沿著離礁中心的方向往外推到礁邊（保持原本高度）。
 * 回傳被推開的礁（給轉向用）或 null；會直接改 p.x / p.z。
 */
export function privateTeamReefAvoid(p, reefs = PRIVATE_TEAM_REEFS) {
  let hit = null;
  for (let pass = 0; pass < 2; pass++) {
    for (let i = 0; i < reefs.length; i++) {
      const rf = reefs[i];
      const rad = privateTeamReefRadiusAtY(rf, p.y - PRIVATE_TEAM_REEF_FISH_CLEAR_Y);
      if (rad <= 0) continue;
      const want = rad + PRIVATE_TEAM_REEF_FISH_SIDE_MARGIN;
      let dx = p.x - rf.x;
      let dz = p.z - rf.z;
      const d = Math.hypot(dx, dz);
      if (d >= want) continue;
      if (d < 1e-6) {
        dx = 1;
        dz = 0;
      } else {
        dx /= d;
        dz /= d;
      }
      p.x = rf.x + dx * want;
      p.z = rf.z + dz * want;
      hit = rf;
    }
    p.x = Math.max(-FISH_WALL_LIMIT, Math.min(FISH_WALL_LIMIT, p.x));
    p.z = Math.max(-FISH_WALL_LIMIT, Math.min(FISH_WALL_LIMIT, p.z));
  }
  return hit;
}

/** 水草長在礁縫：每座礁挑一個角度，落在礁邊緣的沙地上。 */
export function privateTeamReefCreviceClumps(reefs = PRIVATE_TEAM_REEFS) {
  const angles = [3.5, 1.7, 5.2, 0.35, 2.6];
  const out = [];
  for (let i = 0; i < reefs.length; i++) {
    if (i === 2 || i === 4) continue;
    const rf = reefs[i];
    out.push([rf.x + Math.cos(angles[i]) * rf.r * 1.12, rf.z + Math.sin(angles[i]) * rf.r * 1.12]);
  }
  return out;
}

function hash3(x, y, z) {
  const s = Math.sin(x * 127.1 + y * 311.7 + z * 74.7) * 43758.5453;
  return s - Math.floor(s);
}

function pushGeo(parts, geo, matrix, color, shade) {
  const g = geo.index ? geo.toNonIndexed() : geo.clone();
  g.applyMatrix4(matrix);
  g.computeVertexNormals();
  const pos = g.attributes.position;
  const col = new Float32Array(pos.count * 3);
  const c = new THREE.Color(color);
  for (let i = 0; i < pos.count; i++) {
    const k = shade ? shade(pos.getY(i)) : 1;
    col[i * 3] = c.r * k;
    col[i * 3 + 1] = c.g * k;
    col[i * 3 + 2] = c.b * k;
  }
  g.setAttribute('color', new THREE.BufferAttribute(col, 3));
  parts.push(g);
}

function mergeParts(parts) {
  let n = 0;
  for (const p of parts) n += p.attributes.position.count;
  const pos = new Float32Array(n * 3);
  const nor = new Float32Array(n * 3);
  const col = new Float32Array(n * 3);
  let o = 0;
  for (const p of parts) {
    pos.set(p.attributes.position.array, o * 3);
    nor.set(p.attributes.normal.array, o * 3);
    col.set(p.attributes.color.array, o * 3);
    o += p.attributes.position.count;
    p.dispose();
  }
  const g = new THREE.BufferGeometry();
  g.setAttribute('position', new THREE.BufferAttribute(pos, 3));
  g.setAttribute('normal', new THREE.BufferAttribute(nor, 3));
  g.setAttribute('color', new THREE.BufferAttribute(col, 3));
  g.computeBoundingBox();
  g.computeBoundingSphere();
  return g;
}

function rockGeometry(seed) {
  const geo = new THREE.IcosahedronGeometry(1, 1);
  const pos = geo.attributes.position;
  for (let i = 0; i < pos.count; i++) {
    const x = pos.getX(i);
    const y = pos.getY(i);
    const z = pos.getZ(i);
    const k = 0.82 + hash3(x + seed, y, z - seed) * 0.4;
    pos.setXYZ(i, x * k, y * k, z * k);
  }
  return geo;
}

const _m = new THREE.Matrix4();
const _q = new THREE.Quaternion();
const _e = new THREE.Euler();
const _p = new THREE.Vector3();
const _s = new THREE.Vector3();

function mat(px, py, pz, rx, ry, rz, sx, sy, sz) {
  _e.set(rx, ry, rz);
  _q.setFromEuler(_e);
  return _m.compose(_p.set(px, py, pz), _q, _s.set(sx, sy, sz)).clone();
}

function addCoral(parts, rand, cx, cy, cz, nx, ny, nz, scale) {
  const kind = rand();
  const up = new THREE.Vector3(nx, ny, nz).normalize();
  const tilt = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 1, 0), up);
  const place = (lx, ly, lz, sx, sy, sz, extraQ) => {
    const q = tilt.clone();
    if (extraQ) q.multiply(extraQ);
    return new THREE.Matrix4().compose(
      new THREE.Vector3(cx, cy, cz).add(new THREE.Vector3(lx, ly, lz).applyQuaternion(tilt).multiplyScalar(scale)),
      q,
      new THREE.Vector3(sx * scale, sy * scale, sz * scale)
    );
  };
  if (kind < 0.45) {
    const color = CORAL_COLORS[Math.floor(rand() * CORAL_COLORS.length)];
    const branches = 3 + Math.floor(rand() * 3);
    for (let b = 0; b < branches; b++) {
      const a = (b / branches) * Math.PI * 2 + rand();
      const lean = 0.25 + rand() * 0.5;
      const h = 0.12 + rand() * 0.12;
      const geo = new THREE.CylinderGeometry(0.012, 0.026, h, 6);
      geo.translate(0, h / 2, 0);
      const q = new THREE.Quaternion().setFromEuler(new THREE.Euler(lean * Math.cos(a), 0, lean * Math.sin(a)));
      pushGeo(parts, geo, place(0, 0, 0, 1, 1, 1, q), color, (y) => 0.8 + Math.min(0.3, (y - cy) * 1.6));
      const tip = new THREE.SphereGeometry(0.02, 6, 5);
      const tipPos = new THREE.Vector3(Math.sin(lean) * Math.cos(a) * h, Math.cos(lean) * h, Math.sin(lean) * Math.sin(a) * h);
      pushGeo(parts, tip, place(tipPos.x, tipPos.y, tipPos.z, 1, 1, 1), color, () => 1.15);
    }
  } else if (kind < 0.7) {
    const color = BRAIN_COLORS[Math.floor(rand() * BRAIN_COLORS.length)];
    const geo = new THREE.SphereGeometry(0.075, 9, 6, 0, Math.PI * 2, 0, Math.PI / 2);
    pushGeo(parts, geo, place(0, 0, 0, 1, 0.8, 1), color, (y) => 0.85 + Math.min(0.3, (y - cy) * 2));
  } else if (kind < 0.88) {
    const color = rand() < 0.5 ? 0xd84a7a : 0xe6609a;
    const geo = new THREE.CircleGeometry(0.12, 9);
    geo.translate(0, 0.12, 0);
    const q = new THREE.Quaternion().setFromEuler(new THREE.Euler(0, rand() * Math.PI, 0));
    pushGeo(parts, geo, place(0, 0, 0, 1, 1, 0.2, q), color, (y) => 0.9 + Math.min(0.25, (y - cy) * 1.2));
  } else {
    const color = rand() < 0.5 ? 0xa36ad8 : 0xf0d060;
    for (let t = 0; t < 3; t++) {
      const h = 0.1 + rand() * 0.09;
      const geo = new THREE.CylinderGeometry(0.022, 0.028, h, 7, 1, true);
      geo.translate(0, h / 2, 0);
      pushGeo(parts, geo, place((t - 1) * 0.04, 0, (t % 2) * 0.03, 1, 1, 1), color, () => 1);
    }
  }
}

/** 單座礁：中央大岩＋周圍小岩，岩頂與岩緣長珊瑚。 */
function buildOneReef(parts, rf) {
  const rand = privateTeamSeededRand(rf.seed);
  const rocks = [];
  const ry = rf.h / 1.9;
  rocks.push({ x: rf.x, y: REEF_BASE_Y + ry * 0.9, z: rf.z, rx: rf.r * 0.62, ry, rz: rf.r * 0.56 });
  const sat = 3 + Math.floor(rand() * 2);
  for (let i = 0; i < sat; i++) {
    const a = (i / sat) * Math.PI * 2 + rand() * 0.8;
    const dist = rf.r * (0.5 + rand() * 0.2);
    const rr = rf.r * (0.26 + rand() * 0.12);
    const hh = rf.h * (0.3 + rand() * 0.22);
    rocks.push({
      x: rf.x + Math.cos(a) * dist,
      y: REEF_BASE_Y + hh * 0.7 * 0.85,
      z: rf.z + Math.sin(a) * dist,
      rx: rr,
      ry: hh * 0.7,
      rz: rr * 0.9
    });
  }
  for (let i = 0; i < rocks.length; i++) {
    const rk = rocks[i];
    const geo = rockGeometry(rf.seed + i * 7);
    const color = ROCK_COLORS[(rf.seed + i) % ROCK_COLORS.length];
    const m = mat(rk.x, rk.y, rk.z, 0, rand() * 6.28, 0, rk.rx, rk.ry, rk.rz);
    pushGeo(parts, geo, m, color, (y) => 0.62 + Math.min(0.5, Math.max(0, (y - REEF_BASE_Y) / (rf.h + 0.1)) * 0.6));
    geo.dispose();
    const corals = i === 0 ? 6 : 3;
    for (let c = 0; c < corals; c++) {
      const az = rand() * Math.PI * 2;
      const el = i === 0 ? 0.55 + rand() * 0.45 : 0.3 + rand() * 0.5;
      const dx = Math.cos(az) * Math.cos(el * 1.2);
      const dy = Math.sin(el * 1.25);
      const dz = Math.sin(az) * Math.cos(el * 1.2);
      addCoral(
        parts,
        rand,
        rk.x + dx * rk.rx * 0.92,
        rk.y + dy * rk.ry * 0.92,
        rk.z + dz * rk.rz * 0.92,
        dx * 0.6,
        Math.max(0.5, dy),
        dz * 0.6,
        1.05 + rand() * 0.5
      );
    }
  }
  return rocks;
}

/** 沙地上的小石子（合併進同一個 mesh，不增加 draw call）；避開礁石占地。 */
function scatterPebbles(parts, reefs) {
  const rand = privateTeamSeededRand(9281);
  const PEBBLE_COLORS = [0x8d8a80, 0x6f7480, 0x9a8468, 0xb6b0a0];
  const geo = new THREE.IcosahedronGeometry(1, 0);
  let placed = 0;
  for (let tries = 0; tries < 400 && placed < 70; tries++) {
    const x = (rand() - 0.5) * 2.9;
    const z = 0.04 + (rand() - 0.5) * 2.9;
    if (reefs.some((rf) => Math.hypot(x - rf.x, z - rf.z) < rf.r * 1.05)) continue;
    const r = 0.02 + rand() * 0.04;
    pushGeo(parts, geo, mat(x, REEF_BASE_Y + r * 0.2, z, rand() * 3, rand() * 3, rand() * 3, r * 1.3, r * 0.8, r), PEBBLE_COLORS[Math.floor(rand() * PEBBLE_COLORS.length)], (y) => 0.8 + (y - REEF_BASE_Y) * 3);
    placed++;
  }
  geo.dispose();
}

export function buildReefs(group, reefs = PRIVATE_TEAM_REEFS) {
  const parts = [];
  const rockInfo = [];
  for (let i = 0; i < reefs.length; i++) rockInfo.push(buildOneReef(parts, reefs[i]));
  scatterPebbles(parts, reefs);
  const geo = mergeParts(parts);
  const material = new THREE.MeshLambertMaterial({
    vertexColors: true,
    emissive: 0x16303a,
    emissiveIntensity: 0.85,
    side: THREE.DoubleSide
  });
  const mesh = new THREE.Mesh(geo, material);
  mesh.name = 'aquariumReef';
  mesh.frustumCulled = false;
  group.add(mesh);
  return { mesh, rockInfo };
}
