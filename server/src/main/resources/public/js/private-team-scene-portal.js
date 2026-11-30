/**
 * 一樓／二樓前往超時空的古銅全息傳送墊，以及超時空的回程全息環。
 * 只做 3D 物件與擺位，點擊與過場由場景輸入、page、管線室接上。
 */
import * as THREE from './vendor/three.module.min.js';

/** 一樓右前方空地（避開樓梯井、水池、畫卷、留言板、秘書沙發）。 */
export const OFFICE_PORTAL_POSITION = Object.freeze({ x: 1.32, z: 1.38 });
/**
 * 二樓預設鏡頭看向窗邊的模特，右前方地板會出畫，
 * 所以改放在榻榻米右側、盆栽前方的空地。
 */
export const FLOOR2_PORTAL_POSITION = Object.freeze({ x: 0.98, z: -0.48 });
export const OFFICE_PORTAL_RADIUS = 0.2;

export const PORTAL_ROLE = 'pipeline-portal';
export const PORTAL_ROLE_2F = '2f:pipeline-portal';
export const PORTAL_ROLE_RETURN = 'pipeline-return';
export const PORTAL_HINT_GO = '前往超時空';
export const PORTAL_HINT_BACK = '返回辦公室';

/** 超時空回程門：預設鏡頭從 +Z 看向中央渾天儀，放在右前方空地。直式要放在畫面下方、避開玄武與 Oki。 */
export const PIPELINE_RETURN_PORTAL = Object.freeze({ x: 2.05, y: -0.28, z: 3.72, s: 1.18 });
export const PIPELINE_RETURN_PORTAL_PORTRAIT = Object.freeze({ x: 1.28, y: -2.38, z: 3.55, s: 1.28 });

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
    posterTube: Math.hypot(x - -1.18, z - 0.2) - (r + 0.28),
    girl: Math.hypot(x - 0.05, z - 0.22) - (r + 0.7),
    journal: Math.hypot(x - 0.92, z - -1.53) - (r + 0.5),
    sofa: Math.hypot(x - 1.28, z - -0.3) - (r + 0.65),
    plant2f: Math.hypot(x - 1.42, z - -1.38) - (r + 0.28),
    shelf: Math.hypot(x - -1.72, z - 0.42) - (r + 0.22)
  };
  return {
    pool: rectGap(pool),
    stair: rectGap(stair),
    wallX: 1.8 - 0.08 - (x + r),
    wallZ: 1.8 - 0.08 - (z + r),
    ...circles
  };
}

export function officePortalIsClear(x, z, radius) {
  const g = officePortalClearance(x, z, radius);
  return Object.keys(g).every((k) => g[k] > 0);
}

/** 二樓傳送墊：避開樓梯井、經絡模特、榻榻米、盆栽與左牆書架。 */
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

function glowTexture() {
  const c = document.createElement('canvas');
  c.width = 128;
  c.height = 128;
  const g = c.getContext('2d');
  const grd = g.createRadialGradient(64, 64, 6, 64, 64, 62);
  grd.addColorStop(0, 'rgba(180, 230, 255, 0.95)');
  grd.addColorStop(0.35, 'rgba(140, 120, 255, 0.45)');
  grd.addColorStop(1, 'rgba(80, 40, 180, 0)');
  g.fillStyle = grd;
  g.fillRect(0, 0, 128, 128);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  t.needsUpdate = true;
  return t;
}

function attachTick(group, parts) {
  let hovered = false;
  group.userData.setHovered = (on) => {
    hovered = !!on;
  };
  function tick(now, reduced) {
    const t = (Number(now) || 0) / 1000;
    const pulse = reduced ? 0.7 : 0.62 + Math.sin(t * 2.2) * 0.2;
    const boost = hovered ? 1.25 : 1;
    if (parts.hoopMat) parts.hoopMat.opacity = Math.max(0.25, Math.min(1, pulse * boost));
    if (parts.glowMat) parts.glowMat.opacity = Math.max(0.2, Math.min(0.9, (reduced ? 0.4 : 0.38 + Math.sin(t * 1.6) * 0.16) * boost));
    if (parts.inner && !reduced) parts.inner.rotation.z = t * 0.85;
    if (parts.inner2 && !reduced) parts.inner2.rotation.z = -t * 0.6;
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

/**
 * 辦公室／二樓：古銅圓墊＋小型站立全息光環。
 * opts：{ root|parent, pickRole, hint, position }
 */
export function buildOfficePortal(opts) {
  const parent = (opts && (opts.parent || opts.root)) || null;
  const role = (opts && opts.pickRole) || PORTAL_ROLE;
  const hint = (opts && opts.hint) || PORTAL_HINT_GO;
  const pos = (opts && opts.position) || OFFICE_PORTAL_POSITION;
  const group = new THREE.Group();
  group.name = role === PORTAL_ROLE_2F ? 'floor2Portal' : 'officePortal';
  group.userData.pickRole = role;
  group.userData.hint = hint;
  group.position.set(pos.x, 0, pos.z);

  const plate = new THREE.Mesh(
    new THREE.CylinderGeometry(0.17, 0.185, 0.028, 28),
    new THREE.MeshLambertMaterial({ color: 0x7a4e24 })
  );
  plate.position.y = 0.014;
  plate.name = 'officePortalPlate';
  group.add(plate);

  const inlay = new THREE.Mesh(
    new THREE.TorusGeometry(0.125, 0.011, 8, 32),
    new THREE.MeshLambertMaterial({ color: 0xc9a24a, emissive: 0x5a3a10, emissiveIntensity: 0.4 })
  );
  inlay.rotation.x = Math.PI / 2;
  inlay.position.y = 0.03;
  inlay.name = 'officePortalInlay';
  group.add(inlay);

  const well = new THREE.Mesh(
    new THREE.CircleGeometry(0.11, 24),
    new THREE.MeshBasicMaterial({ color: 0x0a0714 })
  );
  well.rotation.x = -Math.PI / 2;
  well.position.y = 0.029;
  well.name = 'officePortalWell';
  group.add(well);

  const hoopMat = new THREE.MeshBasicMaterial({
    color: 0x7cf0ff,
    transparent: true,
    opacity: 0.8,
    blending: THREE.AdditiveBlending,
    depthWrite: false
  });
  const hoop = new THREE.Mesh(new THREE.TorusGeometry(0.135, 0.009, 8, 40), hoopMat);
  hoop.position.y = 0.165;
  hoop.name = 'officePortalHoop';
  group.add(hoop);

  const innerMat = hoopMat.clone();
  innerMat.color = new THREE.Color(0xb388ff);
  innerMat.opacity = 0.7;
  const inner = new THREE.Mesh(new THREE.TorusGeometry(0.1, 0.006, 8, 32), innerMat);
  inner.position.y = 0.165;
  inner.name = 'officePortalInner';
  group.add(inner);

  const glowMat = new THREE.MeshBasicMaterial({
    map: glowTexture(),
    color: 0x9a88ff,
    transparent: true,
    opacity: 0.5,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide
  });
  const glow = new THREE.Mesh(new THREE.PlaneGeometry(0.58, 0.58), glowMat);
  glow.rotation.x = -Math.PI / 2;
  glow.position.y = 0.018;
  glow.renderOrder = 2;
  glow.name = 'officePortalGlow';
  group.add(glow);

  const hit = new THREE.Mesh(
    new THREE.CylinderGeometry(0.21, 0.21, 0.4, 16),
    new THREE.MeshBasicMaterial({ visible: false })
  );
  hit.position.y = 0.2;
  hit.name = 'officePortalHit';
  group.add(hit);

  tag(group, role);
  if (parent) parent.add(group);
  return attachTick(group, { hoopMat, glowMat, inner });
}

/**
 * 超時空回程門：綠紫全息環，語彙與辦公室那座成對，尺寸稍大以便在星空裡看見。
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

  const disc = new THREE.Mesh(
    new THREE.CylinderGeometry(0.3, 0.34, 0.04, 32),
    new THREE.MeshBasicMaterial({ color: 0x100818 })
  );
  disc.position.y = 0.02;
  disc.name = 'pipelineReturnDisc';
  group.add(disc);

  const hoopMat = new THREE.MeshBasicMaterial({
    color: 0x66ffe8,
    transparent: true,
    opacity: 0.85,
    blending: THREE.AdditiveBlending,
    depthWrite: false
  });
  const hoop = new THREE.Mesh(new THREE.TorusGeometry(0.3, 0.018, 10, 48), hoopMat);
  hoop.position.y = 0.34;
  hoop.name = 'pipelineReturnHoop';
  group.add(hoop);

  const innerMat = hoopMat.clone();
  innerMat.color = new THREE.Color(0xc5a0ff);
  const inner = new THREE.Mesh(new THREE.TorusGeometry(0.22, 0.012, 8, 40), innerMat);
  inner.position.y = 0.34;
  inner.rotation.y = 0.4;
  inner.name = 'pipelineReturnInner';
  group.add(inner);

  const inner2 = new THREE.Mesh(new THREE.TorusGeometry(0.16, 0.008, 8, 32), hoopMat.clone());
  inner2.position.y = 0.34;
  inner2.rotation.x = 0.5;
  inner2.name = 'pipelineReturnInner2';
  group.add(inner2);

  const glowMat = new THREE.MeshBasicMaterial({
    map: glowTexture(),
    color: 0x88f0ff,
    transparent: true,
    opacity: 0.55,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide
  });
  const glow = new THREE.Mesh(new THREE.PlaneGeometry(1.05, 1.05), glowMat);
  glow.rotation.x = -Math.PI / 2;
  glow.position.y = 0.03;
  glow.renderOrder = 2;
  glow.name = 'pipelineReturnGlow';
  group.add(glow);

  const hit = new THREE.Mesh(
    new THREE.CylinderGeometry(0.48, 0.48, 0.9, 16),
    new THREE.MeshBasicMaterial({ visible: false })
  );
  hit.position.y = 0.36;
  hit.name = 'pipelineReturnHit';
  group.add(hit);

  tag(group, PORTAL_ROLE_RETURN);
  if (parent) parent.add(group);
  return attachTick(group, { hoopMat, glowMat, inner, inner2 });
}

export function pickPortalHit(raycaster, group) {
  if (!raycaster || !group) return false;
  const hits = raycaster.intersectObject(group, true);
  return !!(hits && hits.length);
}
