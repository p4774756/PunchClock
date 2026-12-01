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
 * 正面平放的三角褲輪廓：寬腰頭橫在上面（不是圓環／提把）、
 * 兩側弧形褲管口、下面較窄，正面中央一小顆蝶結。
 */
/** 草莓印花畫布邊長：管線室鏡頭大約 7～8 單位遠，圖要夠大才不會糊。 */
export const STRAWBERRY_PANTIES_TEX_SIZE = 1024;
const PANTIES_PROP_SCALE = 1.7;
const PANTIES_HOVER_SCALE = 1.92;

function shapeBounds(geom) {
  geom.computeBoundingBox();
  const bb = geom.boundingBox;
  return { minX: bb.min.x, minY: bb.min.y, maxX: bb.max.x, maxY: bb.max.y };
}

/** 依三角褲幾何的包圍盒重寫 UV，讓印花對齊腰頭與褲管口。 */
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

function briefPathToCanvas(ctx, size, b) {
  const sx = (x) => ((x - b.minX) / (b.maxX - b.minX)) * size;
  const sy = (y) => (1 - (y - b.minY) / (b.maxY - b.minY)) * size;
  const topY = 0.07;
  const topHalf = 0.088;
  const crotchY = -0.035;
  const crotchHalf = 0.016;
  ctx.beginPath();
  ctx.moveTo(sx(-topHalf), sy(topY));
  ctx.lineTo(sx(topHalf), sy(topY));
  ctx.bezierCurveTo(
    sx(topHalf + 0.01), sy(topY - 0.045),
    sx(crotchHalf + 0.035), sy(crotchY + 0.035),
    sx(crotchHalf), sy(crotchY)
  );
  ctx.quadraticCurveTo(sx(0), sy(crotchY - 0.012), sx(-crotchHalf), sy(crotchY));
  ctx.bezierCurveTo(
    sx(-(crotchHalf + 0.035)), sy(crotchY + 0.035),
    sx(-topHalf - 0.01), sy(topY - 0.045),
    sx(-topHalf), sy(topY)
  );
  ctx.closePath();
}

function drawStrawberry(ctx, x, y, size, angle) {
  ctx.save();
  ctx.translate(x, y);
  ctx.rotate(angle || 0);

  ctx.fillStyle = 'rgba(90, 16, 28, 0.22)';
  ctx.beginPath();
  ctx.ellipse(size * 0.06, size * 0.1, size * 0.4, size * 0.48, 0.1, 0, Math.PI * 2);
  ctx.fill();

  ctx.beginPath();
  ctx.moveTo(0, size * 0.54);
  ctx.bezierCurveTo(size * 0.52, size * 0.2, size * 0.46, -size * 0.26, 0, -size * 0.2);
  ctx.bezierCurveTo(-size * 0.46, -size * 0.26, -size * 0.52, size * 0.2, 0, size * 0.54);
  ctx.closePath();
  const body = ctx.createLinearGradient(0, -size * 0.28, 0, size * 0.54);
  body.addColorStop(0, '#ff5a58');
  body.addColorStop(0.4, '#f01e32');
  body.addColorStop(1, '#b80d1c');
  ctx.fillStyle = body;
  ctx.fill();
  ctx.strokeStyle = '#8c0b16';
  ctx.lineWidth = Math.max(2.5, size * 0.042);
  ctx.stroke();

  ctx.fillStyle = 'rgba(255, 230, 230, 0.4)';
  ctx.beginPath();
  ctx.ellipse(-size * 0.14, -size * 0.02, size * 0.13, size * 0.2, -0.4, 0, Math.PI * 2);
  ctx.fill();

  const seeds = [
    [0, 0.04], [0.17, -0.02], [-0.17, 0],
    [0.1, 0.18], [-0.1, 0.16], [0.22, 0.14],
    [-0.22, 0.12], [0.13, -0.14], [-0.14, -0.14],
    [0, 0.3], [0.2, 0.26], [-0.2, 0.24],
    [0.08, 0.4], [-0.08, 0.38]
  ];
  for (let i = 0; i < seeds.length; i++) {
    const sx = seeds[i][0] * size;
    const sy = seeds[i][1] * size;
    ctx.fillStyle = '#fff6c4';
    ctx.beginPath();
    ctx.ellipse(sx, sy, size * 0.038, size * 0.052, seeds[i][0] * 0.9, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = '#f0c84a';
    ctx.beginPath();
    ctx.ellipse(sx, sy + size * 0.01, size * 0.016, size * 0.02, 0, 0, Math.PI * 2);
    ctx.fill();
  }

  const leaves = 5;
  for (let i = 0; i < leaves; i++) {
    const a = -Math.PI / 2 + (i - (leaves - 1) / 2) * 0.62;
    ctx.fillStyle = i % 2 === 0 ? '#2fa343' : '#248a36';
    ctx.strokeStyle = '#176428';
    ctx.lineWidth = Math.max(1.2, size * 0.02);
    ctx.save();
    ctx.rotate(a + Math.PI / 2);
    ctx.beginPath();
    ctx.moveTo(0, -size * 0.08);
    ctx.quadraticCurveTo(size * 0.13, -size * 0.22, 0, -size * 0.42);
    ctx.quadraticCurveTo(-size * 0.13, -size * 0.22, 0, -size * 0.08);
    ctx.closePath();
    ctx.fill();
    ctx.stroke();
    ctx.restore();
  }
  ctx.fillStyle = '#3cbc4c';
  ctx.beginPath();
  ctx.arc(0, -size * 0.16, size * 0.09, 0, Math.PI * 2);
  ctx.fill();

  ctx.strokeStyle = '#2a7d34';
  ctx.lineWidth = Math.max(2.2, size * 0.06);
  ctx.lineCap = 'round';
  ctx.beginPath();
  ctx.moveTo(0, -size * 0.2);
  ctx.quadraticCurveTo(size * 0.07, -size * 0.38, size * 0.02, -size * 0.48);
  ctx.stroke();

  ctx.restore();
}

function paintCottonBase(ctx, size) {
  const base = ctx.createLinearGradient(0, 0, 0, size);
  base.addColorStop(0, '#fffdfb');
  base.addColorStop(0.45, '#fff6f2');
  base.addColorStop(1, '#ffe8e4');
  ctx.fillStyle = base;
  ctx.fillRect(0, 0, size, size);
  // 淡淡的棉布紋，讓白底在深紫背景前仍有實體感。
  ctx.globalAlpha = 0.08;
  for (let i = 0; i < 90; i++) {
    const x = (i * 97) % size;
    const y = (i * 53) % size;
    ctx.fillStyle = i % 2 ? '#f3c9d0' : '#ffffff';
    ctx.fillRect(x, y, 3, 3);
  }
  ctx.globalAlpha = 1;
}

function paintScallopedLace(ctx, size, y0, height, inward) {
  const scallop = height * 0.95;
  const count = 14;
  const step = size / count;
  ctx.save();
  const band = ctx.createLinearGradient(0, y0, 0, y0 + height);
  band.addColorStop(0, '#fff7fa');
  band.addColorStop(0.5, '#ffd3e0');
  band.addColorStop(1, '#f5adc2');
  ctx.fillStyle = band;
  ctx.fillRect(0, y0, size, height * 0.55);
  for (let i = 0; i < count; i++) {
    const cx = (i + 0.5) * step;
    const cy = inward ? y0 + height * 0.45 : y0 + height * 0.15;
    ctx.beginPath();
    ctx.arc(cx, cy, scallop * 0.48, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = '#f4c0d0';
    ctx.lineWidth = 2;
    ctx.stroke();
    ctx.fillStyle = '#fff8fb';
    ctx.beginPath();
    ctx.arc(cx, cy, scallop * 0.16, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = band;
  }
  ctx.strokeStyle = '#f0b0c2';
  ctx.lineWidth = 3;
  ctx.beginPath();
  ctx.moveTo(0, inward ? y0 : y0 + height * 0.2);
  ctx.lineTo(size, inward ? y0 : y0 + height * 0.2);
  ctx.stroke();
  ctx.restore();
}

/**
 * 在既有 2D 畫布上畫草莓內褲印花（白／乳霜底、大紅草莓、綠葉蒂、籽、粉蕾絲）。
 * bounds 若省略，則依三角褲預設輪廓對齊。
 */
export function paintStrawberryPantiesPrint(ctx, size, bounds) {
  const s = Number.isFinite(size) && size > 0 ? size : STRAWBERRY_PANTIES_TEX_SIZE;
  const b = bounds || { minX: -0.1, minY: -0.05, maxX: 0.1, maxY: 0.07 };
  paintCottonBase(ctx, s);
  ctx.save();
  briefPathToCanvas(ctx, s, b);
  ctx.clip();
  paintCottonBase(ctx, s);
  paintScallopedLace(ctx, s, 0, s * 0.13, true);

  // 大顆草莓：顆數少、尺寸大，管線室距離才看得清楚。
  const berries = [
    { x: 0.5, y: 0.42, s: 0.28, a: -0.12 },
    { x: 0.27, y: 0.3, s: 0.2, a: 0.22 },
    { x: 0.74, y: 0.32, s: 0.21, a: -0.28 },
    { x: 0.36, y: 0.62, s: 0.18, a: 0.08 },
    { x: 0.64, y: 0.64, s: 0.17, a: -0.16 },
    { x: 0.5, y: 0.8, s: 0.15, a: 0.05 }
  ];
  for (let i = 0; i < berries.length; i++) {
    const it = berries[i];
    drawStrawberry(ctx, it.x * s, it.y * s, it.s * s, it.a);
  }
  // 褲管口沿輪廓補一圈淺粉蕾絲滾邊。
  briefPathToCanvas(ctx, s, b);
  ctx.strokeStyle = '#f3b4c6';
  ctx.lineWidth = Math.max(10, s * 0.028);
  ctx.stroke();
  briefPathToCanvas(ctx, s, b);
  ctx.strokeStyle = '#fff6f9';
  ctx.lineWidth = Math.max(4, s * 0.012);
  ctx.stroke();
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

/**
 * 正面平放的三角褲輪廓：白底草莓印花、蕾絲腰頭與褲管滾邊、
 * 正面中央一小顆粉紅蝶結。
 */
function buildPantiesProp() {
  const g = new THREE.Group();
  g.name = 'pipelineReturnPanties';

  const topY = 0.07;
  const topHalf = 0.088;
  const crotchY = -0.035;
  const crotchHalf = 0.016;
  const brief = new THREE.Shape();
  brief.moveTo(-topHalf, topY);
  brief.lineTo(topHalf, topY);
  brief.bezierCurveTo(topHalf + 0.01, topY - 0.045, crotchHalf + 0.035, crotchY + 0.035, crotchHalf, crotchY);
  brief.quadraticCurveTo(0, crotchY - 0.012, -crotchHalf, crotchY);
  brief.bezierCurveTo(-(crotchHalf + 0.035), crotchY + 0.035, -topHalf - 0.01, topY - 0.045, -topHalf, topY);
  const briefGeom = new THREE.ShapeGeometry(brief);
  const bounds = shapeBounds(briefGeom);
  applyShapeUVs(briefGeom, bounds);

  const clothMap = makeStrawberryClothTexture(bounds);
  const cloth = basic(0xfff7f4, clothMap);
  const clothDk = basic(0xf0d0d6, clothMap);
  // 腰頭用素色蕾絲粉，避免 BoxGeometry UV 把方形蕾絲貼圖拉成木紋。
  const laceMat = basic(0xffd0e0);
  const laceDk = basic(0xf4b0c4);
  const bowMat = basic(0xf25c78);
  const bowKnot = basic(0xe03d5c);

  const front = new THREE.Mesh(briefGeom, cloth);
  front.position.z = 0.006;
  front.name = 'pipelineReturnFront';
  g.add(front);

  const back = new THREE.Mesh(briefGeom, clothDk);
  back.position.z = -0.006;
  back.name = 'pipelineReturnBack';
  g.add(back);

  const band = new THREE.Mesh(new THREE.BoxGeometry(0.20, 0.028, 0.014), laceMat);
  band.position.set(0, topY + 0.01, 0);
  band.name = 'pipelineReturnWaist';
  g.add(band);
  const bandTrim = new THREE.Mesh(new THREE.BoxGeometry(0.202, 0.006, 0.015), laceDk);
  bandTrim.position.set(0, topY + 0.022, 0);
  bandTrim.name = 'pipelineReturnWaistTrim';
  g.add(bandTrim);

  const scallops = new THREE.Group();
  scallops.name = 'pipelineReturnLaceScallops';
  for (let i = 0; i < 11; i++) {
    const bead = new THREE.Mesh(new THREE.SphereGeometry(0.009, 8, 6), laceMat);
    bead.scale.set(1.15, 0.72, 0.55);
    bead.position.set(-0.09 + i * 0.018, topY - 0.004, 0.01);
    bead.name = 'pipelineReturnLaceScallop' + i;
    scallops.add(bead);
  }
  g.add(scallops);

  const bow = new THREE.Group();
  bow.name = 'pipelineReturnBow';
  bow.position.set(0, topY + 0.01, 0.016);
  const knot = new THREE.Mesh(new THREE.SphereGeometry(0.008, 8, 6), bowKnot);
  knot.scale.set(1, 0.8, 0.7);
  bow.add(knot);
  for (const side of [-1, 1]) {
    const loop = new THREE.Mesh(new THREE.SphereGeometry(0.014, 8, 6), bowMat);
    loop.scale.set(1.15, 0.7, 0.35);
    loop.position.set(side * 0.016, 0, 0);
    loop.rotation.z = side * -0.35;
    bow.add(loop);
  }
  const tailL = new THREE.Mesh(new THREE.PlaneGeometry(0.016, 0.02), bowMat);
  tailL.position.set(-0.008, -0.014, 0.001);
  tailL.rotation.z = 0.5;
  bow.add(tailL);
  const tailR = new THREE.Mesh(new THREE.PlaneGeometry(0.016, 0.02), bowMat);
  tailR.position.set(0.008, -0.014, 0.001);
  tailR.rotation.z = -0.5;
  bow.add(tailR);
  g.add(bow);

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
