/**
 * 一樓老鼠、二樓衛生紙、超時空內褲：看起來像普通小物件，點了才傳送。
 * 不發光、不打全息字；點擊與過場由場景輸入、page、管線室接上。
 */
import * as THREE from './vendor/three.module.min.js';

/**
 * 一樓左牆底部、海報下方：盆栽與畫卷之間的空地。
 * 不要放在左後牆角，那邊是輪班秘書桌，預設鏡頭會擋住。
 * 洞口貼在左牆內側底部，不另建踢腳板。
 */
export const OFFICE_PORTAL_POSITION = Object.freeze({ x: -1.50, z: 0.52 });
/** 左牆朝房間的內側（leftX + WALL_THICK）。 */
export const OFFICE_LEFT_WALL_INNER_X = -1.66;
/**
 * 二樓預設鏡頭看向窗邊的模特，右前方地板會出畫，
 * 所以放在榻榻米右側、盆栽前方的空地。
 */
export const FLOOR2_PORTAL_POSITION = Object.freeze({ x: 0.82, z: -0.22 });
export const OFFICE_PORTAL_RADIUS = 0.14;

export const PORTAL_ROLE = 'pipeline-portal';
export const PORTAL_ROLE_2F = '2f:pipeline-portal';
export const PORTAL_ROLE_RETURN = 'pipeline-return';
export const PORTAL_HINT_GO = '前往超時空';
export const PORTAL_HINT_BACK = '返回辦公室';

/** 超時空回程物件：沿用 #1100 回程環位置，方便桌面與直式手機點到。 */
export const PIPELINE_RETURN_PORTAL = Object.freeze({ x: 1.90, y: 0.42, z: 3.40, s: 1.20 });
export const PIPELINE_RETURN_PORTAL_PORTRAIT = Object.freeze({ x: 1.32, y: -1.92, z: 3.48, s: 1.28 });

export function pipelineReturnPortalPlacement(portrait) {
  return portrait ? PIPELINE_RETURN_PORTAL_PORTRAIT : PIPELINE_RETURN_PORTAL;
}

export function isOfficePortalRole(role) {
  return role === PORTAL_ROLE || role === PORTAL_ROLE_2F;
}

export function isPortalRole(role) {
  return isOfficePortalRole(role) || role === PORTAL_ROLE_RETURN;
}

/**
 * 與既有物件的最小間距（圓心距離要大於 radius + 對方半徑）。
 * 水池／樓梯井用邊界盒，其餘用圓。
 */
export function officePortalClearance(x, z, radius) {
  const r = Number.isFinite(radius) ? radius : OFFICE_PORTAL_RADIUS;
  const pool = { x0: -0.9, x1: 0.9, z0: 0.08, z1: 1.22 };
  const stair = { x0: -1.8, x1: -0.98, z0: 0.98, z1: 1.8 };
  const rectGap = (box) => {
    const cx = Math.max(box.x0, Math.min(x, box.x1));
    const cz = Math.max(box.z0, Math.min(z, box.z1));
    return Math.hypot(x - cx, z - cz) - r;
  };
  const circles = {
    posterTube: Math.hypot(x - -1.18, z - 0.2) - (r + 0.22),
    girl: Math.hypot(x - 0.05, z - 0.22) - (r + 0.7),
    journal: Math.hypot(x - 0.92, z - -1.53) - (r + 0.5),
    sofa: Math.hypot(x - 1.28, z - -0.3) - (r + 0.65),
    plant2f: Math.hypot(x - 1.42, z - -1.38) - (r + 0.28),
    lamp: Math.hypot(x - 1.58, z - -0.92) - (r + 0.22),
    plant1f: Math.hypot(x - -1.15, z - 0.82) - (r + 0.28),
    okiDesk: Math.hypot(x - -0.9, z - -0.98) - (r + 0.55),
    okiStaff: Math.hypot(x - -1.40, z - -0.92) - (r + 0.45),
    // 左後牆角在預設鏡頭會被輪班秘書桌擋住，不能只看地板間距。
    behindOkiDesk: (x < -1.15 && z < -1.15) ? -1 : 1
  };
  return {
    pool: rectGap(pool),
    stair: rectGap(stair),
    wallX: 1.8 - 0.08 - (x + r),
    wallZ: 1.8 - 0.08 - (z + r),
    wallXLeft: (x - r) - OFFICE_LEFT_WALL_INNER_X,
    wallZBack: (z - r) - (-1.8),
    ...circles
  };
}

export function officePortalIsClear(x, z, radius) {
  const g = officePortalClearance(x, z, radius);
  return Object.keys(g).every((k) => g[k] > 0);
}

/** 二樓傳送物件：避開樓梯井、經絡模特、榻榻米、盆栽與左牆書架。 */
export function floor2PortalClearance(x, z, radius) {
  const r = Number.isFinite(radius) ? radius : OFFICE_PORTAL_RADIUS;
  const stair = { x0: -1.8, x1: -0.98, z0: 0.98, z1: 1.8 };
  const mat = { x0: -0.45, x1: 0.55, z0: -0.375, z1: 0.875 };
  const rectGap = (box) => {
    const cx = Math.max(box.x0, Math.min(x, box.x1));
    const cz = Math.max(box.z0, Math.min(z, box.z1));
    return Math.hypot(x - cx, z - cz) - r;
  };
  return {
    stair: rectGap(stair),
    mat: rectGap(mat),
    girl: Math.hypot(x - 0.05, z - 0.22) - (r + 0.7),
    plant2f: Math.hypot(x - 1.42, z - -1.38) - (r + 0.28),
    shelf: Math.hypot(x - -1.72, z - 0.42) - (r + 0.22),
    wallX: 1.8 - 0.08 - (x + r),
    wallZBack: (z - r) - (-1.8 + 0.08)
  };
}

export function floor2PortalIsClear(x, z, radius) {
  const g = floor2PortalClearance(x, z, radius);
  return Object.keys(g).every((k) => g[k] > 0);
}

function tag(obj, role) {
  obj.userData.pickRole = role;
  obj.traverse((o) => {
    o.userData.pickRole = role;
  });
  return obj;
}

function lambert(color) {
  return new THREE.MeshLambertMaterial({ color });
}

/** 超時空沒有即時燈，回程物件必須用 Basic，否則會全黑。 */
function basic(color, map) {
  const opts = { color, side: THREE.DoubleSide };
  if (map) opts.map = map;
  return new THREE.MeshBasicMaterial(opts);
}

function attachTick(group, tickFn) {
  let hovered = false;
  function tick(now, reduced) {
    if (typeof tickFn === 'function') tickFn(now, reduced, hovered);
  }
  return {
    group,
    tick,
    setHovered(on) {
      hovered = !!on;
    },
    setPlacement(p) {
      if (!p) return;
      group.position.set(p.x, p.y == null ? group.position.y : p.y, p.z);
      if (Number.isFinite(p.s)) group.scale.setScalar(p.s);
    }
  };
}

function addInvisibleHit(group, name, radius, height, y) {
  const hit = new THREE.Mesh(
    new THREE.CylinderGeometry(radius, radius, height, 16),
    new THREE.MeshBasicMaterial({ visible: false })
  );
  hit.position.y = y;
  hit.name = name;
  group.add(hit);
  return hit;
}

/** 低多邊灰鼠：圓耳、粉鼻、細尾巴，坐在踢腳板洞口旁。 */
function buildMouseProp() {
  const g = new THREE.Group();
  g.name = 'officePortalMouse';

  const fur = lambert(0xa19d97);
  const furDk = lambert(0x6e6a66);
  const pink = lambert(0xe8a8a0);
  const noseMat = lambert(0xe88a90);
  const eyeMat = lambert(0x2a2420);

  const body = new THREE.Mesh(new THREE.SphereGeometry(0.03, 10, 8), fur);
  body.scale.set(1.12, 0.88, 1.4);
  body.position.set(0, 0.028, 0.008);
  body.name = 'officePortalMouseBody';
  g.add(body);

  const head = new THREE.Mesh(new THREE.SphereGeometry(0.02, 10, 8), fur);
  head.position.set(0, 0.04, 0.036);
  head.name = 'officePortalMouseHead';
  g.add(head);

  const muzzle = new THREE.Mesh(new THREE.SphereGeometry(0.01, 8, 6), fur);
  muzzle.scale.set(1, 0.8, 1.15);
  muzzle.position.set(0, 0.034, 0.05);
  g.add(muzzle);

  const nose = new THREE.Mesh(new THREE.SphereGeometry(0.0045, 8, 6), noseMat);
  nose.position.set(0, 0.035, 0.058);
  nose.name = 'officePortalMouseNose';
  g.add(nose);

  for (const [sx, name] of [[-1, 'officePortalMouseEyeL'], [1, 'officePortalMouseEyeR']]) {
    const eye = new THREE.Mesh(new THREE.SphereGeometry(0.0032, 8, 6), eyeMat);
    eye.position.set(sx * 0.008, 0.044, 0.052);
    eye.name = name;
    g.add(eye);
  }

  function makeEar(side, name) {
    const ear = new THREE.Group();
    ear.name = name;
    const outer = new THREE.Mesh(new THREE.SphereGeometry(0.013, 10, 8), fur);
    outer.scale.set(1, 1, 0.28);
    ear.add(outer);
    const inner = new THREE.Mesh(new THREE.SphereGeometry(0.008, 10, 8), pink);
    inner.scale.set(1, 1, 0.28);
    inner.position.z = 0.003;
    ear.add(inner);
    ear.position.set(side * 0.014, 0.056, 0.032);
    ear.rotation.set(-0.15, side * 0.25, side * 0.2);
    g.add(ear);
    return ear;
  }
  const earL = makeEar(-1, 'officePortalMouseEarL');
  const earR = makeEar(1, 'officePortalMouseEarR');

  const tailPts = [
    new THREE.Vector3(0, 0.02, -0.028),
    new THREE.Vector3(0.012, 0.028, -0.055),
    new THREE.Vector3(-0.006, 0.04, -0.085),
    new THREE.Vector3(0.016, 0.036, -0.12)
  ];
  const tail = new THREE.Mesh(
    new THREE.TubeGeometry(new THREE.CatmullRomCurve3(tailPts), 14, 0.0038, 5, false),
    furDk
  );
  tail.name = 'officePortalMouseTail';
  g.add(tail);

  for (const [sx, sz] of [[-0.012, 0.02], [0.012, 0.02], [-0.012, -0.01], [0.012, -0.01]]) {
    const paw = new THREE.Mesh(new THREE.SphereGeometry(0.006, 8, 6), fur);
    paw.scale.set(1, 0.45, 1.1);
    paw.position.set(sx, 0.004, sz);
    g.add(paw);
  }

  return { group: g, earL, earR };
}

/** 揉成一團的普通白紙，不發光。 */
function buildTissueProp() {
  const g = new THREE.Group();
  g.name = 'officePortalTissue';
  const paper = lambert(0xf4f1ea);
  const crease = lambert(0xe4e0d6);
  const lumps = [
    { x: 0, y: 0.016, z: 0, sx: 0.05, sy: 0.026, sz: 0.046, rx: 0.35, ry: 0.5, rz: 0.2, mat: paper },
    { x: 0.016, y: 0.02, z: 0.008, sx: 0.038, sy: 0.022, sz: 0.034, rx: -0.7, ry: 0.9, rz: 0.3, mat: crease },
    { x: -0.014, y: 0.018, z: 0.01, sx: 0.034, sy: 0.02, sz: 0.036, rx: 0.4, ry: -0.6, rz: 0.5, mat: paper },
    { x: 0.004, y: 0.028, z: -0.01, sx: 0.03, sy: 0.018, sz: 0.028, rx: 0.8, ry: 0.2, rz: -0.4, mat: paper },
    { x: -0.008, y: 0.012, z: -0.014, sx: 0.036, sy: 0.016, sz: 0.03, rx: -0.3, ry: 0.7, rz: 0.15, mat: crease },
    { x: 0.01, y: 0.014, z: 0.018, sx: 0.028, sy: 0.014, sz: 0.024, rx: 0.2, ry: -0.4, rz: 0.6, mat: paper }
  ];
  for (let i = 0; i < lumps.length; i++) {
    const L = lumps[i];
    const m = new THREE.Mesh(new THREE.BoxGeometry(1, 1, 1), L.mat);
    m.scale.set(L.sx, L.sy, L.sz);
    m.position.set(L.x, L.y, L.z);
    m.rotation.set(L.rx, L.ry, L.rz);
    m.name = 'officePortalTissueLump' + i;
    g.add(m);
  }
  return g;
}

/**
 * 《草莓100%》風棉質小褲：柔順高腰曲線、細蕾絲滾邊、滿版小草莓印花、腰間小緞帶結。
 */
/** 草莓印花畫布邊長：管線室鏡頭大約 7～8 單位遠，圖要夠大才不會糊。 */
export const STRAWBERRY_PANTIES_TEX_SIZE = 1024;
const PANTIES_PROP_SCALE = 1.62;
const PANTIES_HOVER_SCALE = 1.82;

/** 棉質小褲輪廓（本地單位）：腰略窄、髖最寬、褲管口內凹、下擺圓潤。 */
const BRIEF = Object.freeze({
  waistY: 0.072,
  waistDip: 0.01,
  waistHalf: 0.078,
  hipY: 0.016,
  hipHalf: 0.098,
  crotchY: -0.05,
  crotchHalf: 0.024,
  crotchRound: 0.016
});

function briefDefaultBounds() {
  return {
    minX: -(BRIEF.hipHalf + 0.008),
    maxX: BRIEF.hipHalf + 0.008,
    minY: BRIEF.crotchY - BRIEF.crotchRound,
    maxY: BRIEF.waistY
  };
}

function traceBriefContour(move, quad, cubic) {
  const s = BRIEF;
  move(-s.waistHalf, s.waistY);
  quad(0, s.waistY - s.waistDip, s.waistHalf, s.waistY);
  cubic(s.waistHalf + 0.01, s.waistY - 0.02, s.hipHalf + 0.004, s.hipY + 0.028, s.hipHalf, s.hipY);
  cubic(s.hipHalf - 0.014, s.hipY - 0.032, s.crotchHalf + 0.03, s.crotchY + 0.026, s.crotchHalf, s.crotchY);
  quad(0, s.crotchY - s.crotchRound, -s.crotchHalf, s.crotchY);
  cubic(-(s.crotchHalf + 0.03), s.crotchY + 0.026, -(s.hipHalf - 0.014), s.hipY - 0.032, -s.hipHalf, s.hipY);
  cubic(-(s.hipHalf + 0.004), s.hipY + 0.028, -(s.waistHalf + 0.01), s.waistY - 0.02, -s.waistHalf, s.waistY);
}

function buildBriefShape() {
  const shape = new THREE.Shape();
  traceBriefContour(
    (x, y) => shape.moveTo(x, y),
    (cx, cy, x, y) => shape.quadraticCurveTo(cx, cy, x, y),
    (c1x, c1y, c2x, c2y, x, y) => shape.bezierCurveTo(c1x, c1y, c2x, c2y, x, y)
  );
  return shape;
}

function shapeBounds(geom) {
  geom.computeBoundingBox();
  const bb = geom.boundingBox;
  return { minX: bb.min.x, minY: bb.min.y, maxX: bb.max.x, maxY: bb.max.y };
}

/** 依小褲幾何的包圍盒重寫 UV，讓印花對齊腰頭與褲管口。 */
function applyShapeUVs(geom, b) {
  const pos = geom.getAttribute('position');
  const uv = geom.getAttribute('uv');
  if (!pos || !uv) return;
  const dx = b.maxX - b.minX || 1;
  const dy = b.maxY - b.minY || 1;
  for (let i = 0; i < pos.count; i++) {
    uv.setXY(i, (pos.getX(i) - b.minX) / dx, (pos.getY(i) - b.minY) / dy);
  }
  uv.needsUpdate = true;
}

/** 中央微微鼓起，看起來像柔軟棉布而不是硬紙板。 */
function applySoftClothBulge(geom, amount) {
  geom.computeBoundingBox();
  const bb = geom.boundingBox;
  const midX = (bb.min.x + bb.max.x) / 2;
  const midY = (bb.min.y + bb.max.y) / 2;
  const hx = (bb.max.x - bb.min.x) / 2 || 1;
  const hy = (bb.max.y - bb.min.y) / 2 || 1;
  const pos = geom.getAttribute('position');
  for (let i = 0; i < pos.count; i++) {
    const nx = (pos.getX(i) - midX) / hx;
    const ny = (pos.getY(i) - midY) / hy;
    const w = Math.max(0, 1 - (nx * nx + ny * ny * 0.65));
    pos.setZ(i, pos.getZ(i) + amount * w * w);
  }
  pos.needsUpdate = true;
  if (typeof geom.computeVertexNormals === 'function') geom.computeVertexNormals();
}

function mapBriefToCanvas(b, size) {
  return {
    sx: (x) => ((x - b.minX) / (b.maxX - b.minX)) * size,
    sy: (y) => (1 - (y - b.minY) / (b.maxY - b.minY)) * size
  };
}

function briefPathToCanvas(ctx, size, b) {
  const { sx, sy } = mapBriefToCanvas(b, size);
  ctx.beginPath();
  traceBriefContour(
    (x, y) => ctx.moveTo(sx(x), sy(y)),
    (cx, cy, x, y) => ctx.quadraticCurveTo(sx(cx), sy(cy), sx(x), sy(y)),
    (c1x, c1y, c2x, c2y, x, y) => ctx.bezierCurveTo(sx(c1x), sy(c1y), sx(c2x), sy(c2y), sx(x), sy(y))
  );
  ctx.closePath();
}

function paintSoftCotton(ctx, size) {
  ctx.fillStyle = '#fffdfe';
  ctx.fillRect(0, 0, size, size);
  const sheen = ctx.createLinearGradient(size * 0.28, 0, size * 0.78, size);
  sheen.addColorStop(0, 'rgba(255,255,255,0)');
  sheen.addColorStop(0.42, 'rgba(255,255,255,0.55)');
  sheen.addColorStop(1, 'rgba(255,255,255,0)');
  ctx.fillStyle = sheen;
  ctx.fillRect(0, 0, size, size);
  const left = ctx.createLinearGradient(0, 0, size * 0.46, size * 0.35);
  left.addColorStop(0, 'rgba(232, 214, 226, 0.38)');
  left.addColorStop(0.55, 'rgba(232, 214, 226, 0)');
  ctx.fillStyle = left;
  ctx.fillRect(0, 0, size, size);
  const right = ctx.createLinearGradient(size, size * 0.12, size * 0.52, size * 0.86);
  right.addColorStop(0, 'rgba(226, 216, 232, 0.34)');
  right.addColorStop(0.62, 'rgba(226, 216, 232, 0)');
  ctx.fillStyle = right;
  ctx.fillRect(0, 0, size, size);
  const hem = ctx.createLinearGradient(size * 0.5, size * 0.55, size * 0.5, size);
  hem.addColorStop(0, 'rgba(240, 224, 234, 0)');
  hem.addColorStop(1, 'rgba(236, 220, 230, 0.28)');
  ctx.fillStyle = hem;
  ctx.fillRect(0, 0, size, size);
  ctx.save();
  ctx.lineCap = 'round';
  ctx.strokeStyle = 'rgba(232, 216, 228, 0.22)';
  ctx.lineWidth = size * 0.055;
  ctx.beginPath();
  ctx.moveTo(size * 0.24, size * 0.22);
  ctx.quadraticCurveTo(size * 0.3, size * 0.5, size * 0.27, size * 0.84);
  ctx.stroke();
  ctx.beginPath();
  ctx.moveTo(size * 0.76, size * 0.24);
  ctx.quadraticCurveTo(size * 0.69, size * 0.52, size * 0.73, size * 0.85);
  ctx.stroke();
  ctx.strokeStyle = 'rgba(255,255,255,0.45)';
  ctx.lineWidth = size * 0.018;
  ctx.beginPath();
  ctx.moveTo(size * 0.27, size * 0.22);
  ctx.quadraticCurveTo(size * 0.33, size * 0.5, size * 0.3, size * 0.84);
  ctx.stroke();
  ctx.restore();
  ctx.globalAlpha = 0.045;
  for (let i = 0; i < 80; i++) {
    ctx.fillStyle = i % 2 ? '#f0e4ec' : '#ffffff';
    ctx.fillRect((i * 97) % size, (i * 53) % size, 2, 2);
  }
  ctx.globalAlpha = 1;
}

function drawSoftStrawberry(ctx, x, y, size, angle) {
  ctx.save();
  ctx.translate(x, y);
  ctx.rotate(angle || 0);

  ctx.beginPath();
  ctx.moveTo(0, size * 0.48);
  ctx.bezierCurveTo(size * 0.44, size * 0.16, size * 0.38, -size * 0.2, 0, -size * 0.16);
  ctx.bezierCurveTo(-size * 0.38, -size * 0.2, -size * 0.44, size * 0.16, 0, size * 0.48);
  ctx.closePath();
  const body = ctx.createLinearGradient(0, -size * 0.18, 0, size * 0.48);
  body.addColorStop(0, '#f26b80');
  body.addColorStop(0.55, '#e84d66');
  body.addColorStop(1, '#de4560');
  ctx.fillStyle = body;
  ctx.fill();
  ctx.strokeStyle = 'rgba(232, 120, 140, 0.28)';
  ctx.lineWidth = Math.max(0.6, size * 0.018);
  ctx.stroke();

  ctx.fillStyle = 'rgba(255, 255, 255, 0.38)';
  ctx.beginPath();
  ctx.ellipse(-size * 0.11, 0, size * 0.09, size * 0.13, -0.4, 0, Math.PI * 2);
  ctx.fill();

  ctx.fillStyle = '#ffe9a8';
  const seeds = [
    [0, 0.04], [0.15, 0.12], [-0.14, 0.1],
    [0.1, 0.26], [-0.08, 0.24], [0.18, -0.04], [-0.16, -0.02]
  ];
  for (let i = 0; i < seeds.length; i++) {
    ctx.beginPath();
    ctx.ellipse(seeds[i][0] * size, seeds[i][1] * size, size * 0.026, size * 0.034, seeds[i][0], 0, Math.PI * 2);
    ctx.fill();
  }

  const leafColor = ['#8fce7a', '#a8db8c', '#7fc56e'];
  for (let i = 0; i < 3; i++) {
    const a = -Math.PI / 2 + (i - 1) * 0.7;
    ctx.fillStyle = leafColor[i];
    ctx.save();
    ctx.rotate(a + Math.PI / 2);
    ctx.beginPath();
    ctx.moveTo(0, -size * 0.06);
    ctx.quadraticCurveTo(size * 0.09, -size * 0.16, 0, -size * 0.3);
    ctx.quadraticCurveTo(-size * 0.09, -size * 0.16, 0, -size * 0.06);
    ctx.closePath();
    ctx.fill();
    ctx.restore();
  }
  ctx.strokeStyle = '#8fce7a';
  ctx.lineWidth = Math.max(1, size * 0.04);
  ctx.lineCap = 'round';
  ctx.beginPath();
  ctx.moveTo(0, -size * 0.14);
  ctx.lineTo(size * 0.01, -size * 0.32);
  ctx.stroke();
  ctx.restore();
}

function paintTextileStrawberries(ctx, size) {
  const rnd = (function seeded() {
    let s = 1188 >>> 0;
    return function () {
      s = (s * 1664525 + 1013904223) >>> 0;
      return s / 4294967296;
    };
  })();
  const rows = 7;
  for (let row = 0; row < rows; row++) {
    const cols = row >= 5 ? 3 : 5;
    const y = size * (0.2 + row * 0.105);
    const span = row >= 5 ? 0.42 : 0.68;
    const x0 = 0.5 - span / 2;
    for (let col = 0; col < cols; col++) {
      const t = cols === 1 ? 0.5 : col / (cols - 1);
      const x = size * (x0 + t * span + (row % 2 ? 0.018 : -0.012) + (rnd() - 0.5) * 0.03);
      const berry = size * (0.072 + rnd() * 0.028);
      const ang = (rnd() - 0.5) * 0.7;
      drawSoftStrawberry(ctx, x, y + (rnd() - 0.5) * size * 0.02, berry, ang);
    }
  }
}

function sampleBriefOutline(steps) {
  const pts = [];
  const n = Math.max(8, steps || 80);
  // 用折線近似輪廓，方便沿邊畫細蕾絲。
  const tmp = [];
  function move(x, y) { tmp.push({ x, y, start: true }); }
  function quad(cx, cy, x, y) {
    const p0 = tmp[tmp.length - 1];
    for (let i = 1; i <= 8; i++) {
      const t = i / 8;
      const u = 1 - t;
      tmp.push({
        x: u * u * p0.x + 2 * u * t * cx + t * t * x,
        y: u * u * p0.y + 2 * u * t * cy + t * t * y
      });
    }
  }
  function cubic(c1x, c1y, c2x, c2y, x, y) {
    const p0 = tmp[tmp.length - 1];
    for (let i = 1; i <= 10; i++) {
      const t = i / 10;
      const u = 1 - t;
      tmp.push({
        x: u * u * u * p0.x + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * x,
        y: u * u * u * p0.y + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * y
      });
    }
  }
  traceBriefContour(move, quad, cubic);
  if (tmp.length < 2) return tmp;
  let len = 0;
  const dist = [0];
  for (let i = 1; i < tmp.length; i++) {
    len += Math.hypot(tmp[i].x - tmp[i - 1].x, tmp[i].y - tmp[i - 1].y);
    dist.push(len);
  }
  for (let i = 0; i < n; i++) {
    const target = (i / n) * len;
    let j = 1;
    while (j < dist.length && dist[j] < target) j++;
    const a = tmp[j - 1];
    const b = tmp[j] || tmp[0];
    const span = dist[j] - dist[j - 1] || 1;
    const t = (target - dist[j - 1]) / span;
    const x = a.x + (b.x - a.x) * t;
    const y = a.y + (b.y - a.y) * t;
    const dx = b.x - a.x;
    const dy = b.y - a.y;
    const l = Math.hypot(dx, dy) || 1;
    // 輪廓順時針：內側法線朝右（轉向內）。
    pts.push({ x, y, nx: dy / l, ny: -dx / l });
  }
  return pts;
}

function paintDelicateLace(ctx, size, b) {
  const { sx, sy } = mapBriefToCanvas(b, size);
  const n = 19;
  for (let i = 0; i < n; i++) {
    const t = n === 1 ? 0 : i / (n - 1);
    const x = -BRIEF.waistHalf + t * BRIEF.waistHalf * 2;
    const y = BRIEF.waistY - 4 * t * (1 - t) * BRIEF.waistDip;
    const cx = sx(x);
    const cy = sy(y);
    const r = size * 0.018;
    ctx.fillStyle = i % 2 ? '#fff8fb' : '#ffe4ee';
    ctx.beginPath();
    ctx.arc(cx, cy + r * 0.55, r, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = 'rgba(255,255,255,0.92)';
    ctx.beginPath();
    ctx.arc(cx, cy + r * 0.55, r * 0.3, 0, Math.PI * 2);
    ctx.fill();
  }
  ctx.strokeStyle = '#f4c2d2';
  ctx.lineWidth = Math.max(1.6, size * 0.007);
  ctx.lineCap = 'round';
  ctx.beginPath();
  for (let i = 0; i <= 24; i++) {
    const t = i / 24;
    const x = -BRIEF.waistHalf + t * BRIEF.waistHalf * 2;
    const y = BRIEF.waistY - 4 * t * (1 - t) * BRIEF.waistDip;
    if (i === 0) ctx.moveTo(sx(x), sy(y));
    else ctx.lineTo(sx(x), sy(y));
  }
  ctx.stroke();
  const outline = sampleBriefOutline(72);
  const r = size * 0.011;
  for (let i = 0; i < outline.length; i++) {
    const p = outline[i];
    // 略過腰線（已另畫），只沿褲管口與下擺補細荷葉邊。
    if (p.y > BRIEF.waistY - BRIEF.waistDip * 0.4) continue;
    const cx = sx(p.x + p.nx * 0.003);
    const cy = sy(p.y + p.ny * 0.003);
    ctx.fillStyle = i % 2 ? '#fff8fb' : '#ffe6ee';
    ctx.beginPath();
    ctx.arc(cx, cy, r, 0, Math.PI * 2);
    ctx.fill();
  }
  briefPathToCanvas(ctx, size, b);
  ctx.strokeStyle = '#f6c9d6';
  ctx.lineWidth = Math.max(2, size * 0.008);
  ctx.stroke();
  briefPathToCanvas(ctx, size, b);
  ctx.strokeStyle = '#fff8fb';
  ctx.lineWidth = Math.max(1, size * 0.004);
  ctx.stroke();
}

/**
 * 在既有 2D 畫布上畫《草莓100%》風印花（純白棉布、細緻小草莓、淺粉蕾絲）。
 * bounds 若省略，則依小褲預設輪廓對齊。
 */
export function paintStrawberryPantiesPrint(ctx, size, bounds) {
  const s = Number.isFinite(size) && size > 0 ? size : STRAWBERRY_PANTIES_TEX_SIZE;
  const b = bounds || briefDefaultBounds();
  paintSoftCotton(ctx, s);
  ctx.save();
  briefPathToCanvas(ctx, s, b);
  ctx.clip();
  paintSoftCotton(ctx, s);
  paintTextileStrawberries(ctx, s);
  paintDelicateLace(ctx, s, b);
  ctx.restore();
}

function makeCanvasTexture(size, paint) {
  if (typeof document === 'undefined' || typeof document.createElement !== 'function') return null;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext && canvas.getContext('2d');
  if (!ctx) return null;
  paint(ctx, size);
  const tex = new THREE.CanvasTexture(canvas);
  if ('SRGBColorSpace' in THREE) tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 8;
  tex.minFilter = THREE.LinearMipmapLinearFilter;
  tex.magFilter = THREE.LinearFilter;
  tex.generateMipmaps = true;
  tex.needsUpdate = true;
  return tex;
}

function makeStrawberryClothTexture(bounds) {
  return makeCanvasTexture(STRAWBERRY_PANTIES_TEX_SIZE, (ctx, size) => {
    paintStrawberryPantiesPrint(ctx, size, bounds);
  });
}

function buildDaintyBow() {
  const bow = new THREE.Group();
  bow.name = 'pipelineReturnBow';
  bow.position.set(0, BRIEF.waistY - BRIEF.waistDip - 0.002, 0.02);
  const satin = basic(0xf07a90);
  const satinLt = basic(0xf49aaa);
  const satinDk = basic(0xe85f78);
  const knot = new THREE.Mesh(new THREE.SphereGeometry(0.0032, 8, 6), satinDk);
  knot.scale.set(1.05, 0.75, 0.7);
  knot.name = 'pipelineReturnBowKnot';
  bow.add(knot);
  for (const side of [-1, 1]) {
    const loop = new THREE.Mesh(new THREE.SphereGeometry(0.0052, 8, 6), satin);
    loop.scale.set(1.25, 0.62, 0.28);
    loop.position.set(side * 0.0062, 0.0008, 0);
    loop.rotation.z = side * -0.4;
    bow.add(loop);
    const tail = new THREE.Mesh(new THREE.PlaneGeometry(0.0052, 0.015), satinLt);
    tail.position.set(side * 0.0036, -0.009, 0.001);
    tail.rotation.z = side * 0.38;
    bow.add(tail);
  }
  return bow;
}

/**
 * 正面柔順的棉質小褲：《草莓100%》風細緻印花、薄蕾絲滾邊、腰間一小顆緞帶結。
 */
function buildPantiesProp() {
  const g = new THREE.Group();
  g.name = 'pipelineReturnPanties';

  const briefGeom = new THREE.ShapeGeometry(buildBriefShape(), 40);
  const bounds = shapeBounds(briefGeom);
  applyShapeUVs(briefGeom, bounds);
  const frontGeom = briefGeom;
  const backGeom = briefGeom.clone();
  applySoftClothBulge(frontGeom, 0.016);
  applySoftClothBulge(backGeom, -0.013);

  const clothMap = makeStrawberryClothTexture(bounds);
  const cloth = basic(0xfffdfc, clothMap);
  const clothDk = basic(0xf3e6ec, clothMap);

  const front = new THREE.Mesh(frontGeom, cloth);
  front.position.z = 0.005;
  front.name = 'pipelineReturnFront';
  g.add(front);

  const back = new THREE.Mesh(backGeom, clothDk);
  back.position.z = -0.005;
  back.name = 'pipelineReturnBack';
  g.add(back);

  g.add(buildDaintyBow());

  g.userData.pantiesScale = PANTIES_PROP_SCALE;
  g.userData.pantiesHoverScale = PANTIES_HOVER_SCALE;
  return g;
}

/**
 * 辦公室／二樓小物件。
 * opts：{ root|parent, pickRole, hint, position }
 */
export function buildOfficePortal(opts) {
  const parent = (opts && (opts.parent || opts.root)) || null;
  const role = (opts && opts.pickRole) || PORTAL_ROLE;
  const hint = (opts && opts.hint) || PORTAL_HINT_GO;
  const pos = (opts && opts.position) || OFFICE_PORTAL_POSITION;
  const is2f = role === PORTAL_ROLE_2F;
  const group = new THREE.Group();
  group.name = is2f ? 'floor2Portal' : 'officePortal';
  group.userData.pickRole = role;
  group.userData.hint = hint;
  group.position.set(pos.x, 0, pos.z);

  let tickFn = null;
  if (is2f) {
    group.add(buildTissueProp());
    addInvisibleHit(group, 'officePortalHit', 0.22, 0.36, 0.18);
  } else {
    const mouse = buildMouseProp();
    group.add(mouse.group);
    // 略放大並面向預設鏡頭；坐在洞口前方地板上，不貼進牆裡。
    mouse.group.scale.setScalar(1.55);
    mouse.group.position.set(0.05, 0, 0.04);
    mouse.group.rotation.y = 0.95;
    // 洞口貼在左牆內側底部，不另做懸空踢腳板。
    const hole = new THREE.Mesh(new THREE.CircleGeometry(0.028, 16), lambert(0x1a1410));
    hole.name = 'officePortalHole';
    hole.rotation.y = Math.PI / 2;
    hole.position.set(OFFICE_LEFT_WALL_INNER_X - pos.x + 0.002, 0.034, 0);
    group.add(hole);
    addInvisibleHit(group, 'officePortalHit', 0.24, 0.4, 0.2);
    const earL0z = mouse.earL.rotation.z;
    const earR0z = mouse.earR.rotation.z;
    tickFn = (now, reduced) => {
      if (reduced) {
        mouse.earL.rotation.z = earL0z;
        mouse.earR.rotation.z = earR0z;
        return;
      }
      const t = (Number(now) || 0) / 1000;
      const twitch = Math.sin(t * 13.5) > 0.93 || Math.sin(t * 2.7 + 1.2) > 0.88;
      const kick = twitch ? 0.28 : 0;
      mouse.earL.rotation.z = earL0z - kick;
      mouse.earR.rotation.z = earR0z + kick * 0.6;
    };
  }

  tag(group, role);
  if (parent) parent.add(group);
  return attachTick(group, tickFn);
}

/**
 * 超時空回程：草莓印花內褲，擺在 #1100 回程環位置，用較大隱形熱區方便點擊。
 * opts：{ parent, placement, hint }
 */
export function buildPipelineReturnPortal(opts) {
  const parent = (opts && (opts.parent || opts.root)) || null;
  const place = (opts && opts.placement) || PIPELINE_RETURN_PORTAL;
  const hint = (opts && opts.hint) || PORTAL_HINT_BACK;
  const group = new THREE.Group();
  group.name = 'pipelineReturnPortal';
  group.userData.pickRole = PORTAL_ROLE_RETURN;
  group.userData.hint = hint;
  group.position.set(place.x, place.y, place.z);
  if (Number.isFinite(place.s) && place.s !== 1) group.scale.setScalar(place.s);

  const drift = new THREE.Group();
  drift.name = 'pipelineReturnDrift';
  const panties = buildPantiesProp();
  panties.scale.setScalar(PANTIES_PROP_SCALE);
  drift.add(panties);
  group.add(drift);

  addInvisibleHit(group, 'pipelineReturnHit', 0.48, 0.9, 0.36);

  tag(group, PORTAL_ROLE_RETURN);
  if (parent) parent.add(group);
  return attachTick(group, (now, reduced, hovered) => {
    // 略朝鏡頭傾斜並保持正面輪廓，不要繞 Y 軸轉圈（否則會看成提包）。
    const faceX = 0.32;
    const faceY = -0.28;
    const hoverOn = !!hovered;
    panties.scale.setScalar(hoverOn ? PANTIES_HOVER_SCALE : PANTIES_PROP_SCALE);
    if (reduced) {
      drift.position.set(0, 0, 0);
      drift.rotation.set(faceX, faceY, 0);
      return;
    }
    const t = (Number(now) || 0) / 1000;
    drift.position.y = Math.sin(t * 0.7) * 0.05;
    drift.position.x = Math.sin(t * 0.37) * 0.03;
    drift.rotation.y = faceY + Math.sin(t * 0.45) * 0.16;
    drift.rotation.z = Math.sin(t * 0.55) * 0.08;
    drift.rotation.x = faceX + Math.sin(t * 0.4) * 0.08 + (hoverOn ? -0.06 : 0);
  });
}

export function pickPortalHit(raycaster, group) {
  if (!raycaster || !group) return false;
  const hits = raycaster.intersectObject(group, true);
  return !!(hits && hits.length);
}
