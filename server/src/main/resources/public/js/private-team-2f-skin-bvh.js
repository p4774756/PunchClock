/**
 * 皮膚網格的簡易 AABB BVH，給二樓經絡線沿體表投影用。
 * 三角與射線都在根物件（經絡模特 model）的區域座標裡，避免每次投影都對整張皮做 Three.Raycaster。
 */

const LEAF_SIZE = 12;

function triAabb(tris, i, out) {
  const b = i * 9;
  const ax = tris[b], ay = tris[b + 1], az = tris[b + 2];
  const bx = tris[b + 3], by = tris[b + 4], bz = tris[b + 5];
  const cx = tris[b + 6], cy = tris[b + 7], cz = tris[b + 8];
  out.minx = Math.min(ax, bx, cx);
  out.miny = Math.min(ay, by, cy);
  out.minz = Math.min(az, bz, cz);
  out.maxx = Math.max(ax, bx, cx);
  out.maxy = Math.max(ay, by, cy);
  out.maxz = Math.max(az, bz, cz);
  return out;
}

function expandAabb(dst, src) {
  if (src.minx < dst.minx) dst.minx = src.minx;
  if (src.miny < dst.miny) dst.miny = src.miny;
  if (src.minz < dst.minz) dst.minz = src.minz;
  if (src.maxx > dst.maxx) dst.maxx = src.maxx;
  if (src.maxy > dst.maxy) dst.maxy = src.maxy;
  if (src.maxz > dst.maxz) dst.maxz = src.maxz;
}

function emptyAabb() {
  return { minx: Infinity, miny: Infinity, minz: Infinity, maxx: -Infinity, maxy: -Infinity, maxz: -Infinity };
}

function slab(o, inv, mn, mx, t0, t1) {
  if (!Number.isFinite(inv)) {
    if (o < mn || o > mx) return null;
    return [t0, t1];
  }
  let tnear = (mn - o) * inv;
  let tfar = (mx - o) * inv;
  if (tnear > tfar) {
    const s = tnear;
    tnear = tfar;
    tfar = s;
  }
  if (tnear > t0) t0 = tnear;
  if (tfar < t1) t1 = tfar;
  if (t0 > t1) return null;
  return [t0, t1];
}

function rayHitsAabb(ox, oy, oz, invx, invy, invz, aabb, tmin, tmax) {
  let hit = slab(ox, invx, aabb.minx, aabb.maxx, tmin, tmax);
  if (!hit) return false;
  hit = slab(oy, invy, aabb.miny, aabb.maxy, hit[0], hit[1]);
  if (!hit) return false;
  hit = slab(oz, invz, aabb.minz, aabb.maxz, hit[0], hit[1]);
  return !!hit;
}

/** Möller–Trumbore；命中時回傳 t（origin + t * dir）。 */
export function rayTriangleT(ox, oy, oz, dx, dy, dz, ax, ay, az, bx, by, bz, cx, cy, cz) {
  const e1x = bx - ax, e1y = by - ay, e1z = bz - az;
  const e2x = cx - ax, e2y = cy - ay, e2z = cz - az;
  const px = dy * e2z - dz * e2y;
  const py = dz * e2x - dx * e2z;
  const pz = dx * e2y - dy * e2x;
  const det = e1x * px + e1y * py + e1z * pz;
  if (det > -1e-10 && det < 1e-10) return null;
  const inv = 1 / det;
  const tx = ox - ax, ty = oy - ay, tz = oz - az;
  const u = (tx * px + ty * py + tz * pz) * inv;
  if (u < 0 || u > 1) return null;
  const qx = ty * e1z - tz * e1y;
  const qy = tz * e1x - tx * e1z;
  const qz = tx * e1y - ty * e1x;
  const v = (dx * qx + dy * qy + dz * qz) * inv;
  if (v < 0 || u + v > 1) return null;
  const t = (e2x * qx + e2y * qy + e2z * qz) * inv;
  return t;
}

function centroidAxis(tris, i, axis) {
  const b = i * 9 + axis;
  return (tris[b] + tris[b + 3] + tris[b + 6]) / 3;
}

function buildNode(tris, indexes) {
  const aabb = emptyAabb();
  const tmp = emptyAabb();
  for (let i = 0; i < indexes.length; i++) {
    expandAabb(aabb, triAabb(tris, indexes[i], tmp));
  }
  if (indexes.length <= LEAF_SIZE) {
    return { aabb, indexes };
  }
  const dx = aabb.maxx - aabb.minx;
  const dy = aabb.maxy - aabb.miny;
  const dz = aabb.maxz - aabb.minz;
  const axis = dx >= dy && dx >= dz ? 0 : (dy >= dz ? 1 : 2);
  const mid = axis === 0 ? (aabb.minx + aabb.maxx) / 2 : (axis === 1 ? (aabb.miny + aabb.maxy) / 2 : (aabb.minz + aabb.maxz) / 2);
  const left = [];
  const right = [];
  for (let i = 0; i < indexes.length; i++) {
    const id = indexes[i];
    if (centroidAxis(tris, id, axis) < mid) left.push(id);
    else right.push(id);
  }
  if (!left.length || !right.length) {
    const half = indexes.slice();
    const cut = Math.max(1, Math.floor(half.length / 2));
    return {
      aabb,
      left: buildNode(tris, half.slice(0, cut)),
      right: buildNode(tris, half.slice(cut))
    };
  }
  return { aabb, left: buildNode(tris, left), right: buildNode(tris, right) };
}

/**
 * @param {Float32Array|number[]} tris 每 9 個數字一張三角（a、b、c 的 xyz）
 * @returns {{tris: Float32Array, root: object, count: number}|null}
 */
export function buildBvhFromTriangles(tris) {
  const arr = tris instanceof Float32Array ? tris : Float32Array.from(tris);
  const count = Math.floor(arr.length / 9);
  if (count <= 0) return null;
  const indexes = new Array(count);
  for (let i = 0; i < count; i++) indexes[i] = i;
  return { tris: arr, root: buildNode(arr, indexes), count };
}

/**
 * 把 skin mesh 的三角轉到 root 的區域座標。
 * meshes／root 需是 Three 物件（有 geometry、matrixWorld）。
 */
export function trianglesFromSkinMeshes(meshes, root) {
  if (!meshes || !meshes.length || !root) return new Float32Array(0);
  if (typeof root.updateMatrixWorld === 'function') root.updateMatrixWorld(true);
  const rootInv = root.matrixWorld.clone().invert();
  const mtx = rootInv.clone();
  const out = [];
  const va = { x: 0, y: 0, z: 0 };
  function apply(pos, i, m) {
    const x = pos.getX(i), y = pos.getY(i), z = pos.getZ(i);
    const e = m.elements;
    va.x = e[0] * x + e[4] * y + e[8] * z + e[12];
    va.y = e[1] * x + e[5] * y + e[9] * z + e[13];
    va.z = e[2] * x + e[6] * y + e[10] * z + e[14];
    return va;
  }
  for (let m = 0; m < meshes.length; m++) {
    const mesh = meshes[m];
    const geo = mesh && mesh.geometry;
    const pos = geo && geo.attributes && geo.attributes.position;
    if (!pos) continue;
    if (typeof mesh.updateMatrixWorld === 'function') mesh.updateMatrixWorld(true);
    mtx.copy(rootInv).multiply(mesh.matrixWorld);
    const idx = geo.index;
    const pushTri = (ia, ib, ic) => {
      const a = apply(pos, ia, mtx);
      out.push(a.x, a.y, a.z);
      const b = apply(pos, ib, mtx);
      out.push(b.x, b.y, b.z);
      const c = apply(pos, ic, mtx);
      out.push(c.x, c.y, c.z);
    };
    if (idx) {
      for (let i = 0; i + 2 < idx.count; i += 3) {
        pushTri(idx.getX(i), idx.getX(i + 1), idx.getX(i + 2));
      }
    } else {
      for (let i = 0; i + 2 < pos.count; i += 3) {
        pushTri(i, i + 1, i + 2);
      }
    }
  }
  return Float32Array.from(out);
}

/**
 * @returns {{x:number,y:number,z:number,t:number}|null} 命中點在 root 座標
 */
export function raycastBvh(bvh, ox, oy, oz, dx, dy, dz, near, far) {
  if (!bvh || !bvh.root) return null;
  const invx = dx !== 0 ? 1 / dx : Infinity;
  const invy = dy !== 0 ? 1 / dy : Infinity;
  const invz = dz !== 0 ? 1 / dz : Infinity;
  const tmin0 = near == null ? 0 : near;
  let bestT = far == null ? Infinity : far;
  let best = null;
  const stack = [bvh.root];
  const tris = bvh.tris;
  while (stack.length) {
    const node = stack.pop();
    if (!rayHitsAabb(ox, oy, oz, invx, invy, invz, node.aabb, tmin0, bestT)) continue;
    if (node.indexes) {
      for (let i = 0; i < node.indexes.length; i++) {
        const b = node.indexes[i] * 9;
        const t = rayTriangleT(
          ox, oy, oz, dx, dy, dz,
          tris[b], tris[b + 1], tris[b + 2],
          tris[b + 3], tris[b + 4], tris[b + 5],
          tris[b + 6], tris[b + 7], tris[b + 8]
        );
        if (t == null || t < tmin0 || t > bestT) continue;
        bestT = t;
        best = t;
      }
    } else {
      if (node.left) stack.push(node.left);
      if (node.right) stack.push(node.right);
    }
  }
  if (best == null) return null;
  return { x: ox + dx * best, y: oy + dy * best, z: oz + dz * best, t: best };
}
