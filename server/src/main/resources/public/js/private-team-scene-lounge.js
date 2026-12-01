import * as THREE from './vendor/three.module.min.js';
import {
  box,
  cyl,
  loadRepeatTex,
  COL,
  roundedRectShape,
  extrudedRoundedPlate,
  lampGlowTexture
} from './private-team-scene-room.js';
import { privateTeamSeededRand } from './private-team-scene-window.js';
import { vinylPlaybackSpin, vinylArmTarget } from './private-team-scene-music.js';
import { isLoungeTigerStatus, isWorkingTigerStatus, parseSecretaryOutfitId } from './private-team-scene-secretary.js';

/** 室內水池（舊浴缸）世界錨點：秘書工作中泡在這裡，隱藏的泡澡枕頭也掛在這裡。 */
export const SECRETARY_POOL_ANCHOR = { x: 0.02, y: -0.44, z: 0.56 };
/**
 * 工作中秘書的世界座標：泡在房間中央的水池裡打字（y 沉在水面下）。
 * #1036 曾搬到後窗前的乾燥地板、#1057 加了窗邊工作桌；使用者覺得房間東西太多，
 * #1064 改回泡在水池裡工作（與 SECRETARY_POOL_ANCHOR 同一點）。
 */
export const SECRETARY_WORK_POSITION = SECRETARY_POOL_ANCHOR;
/** 工作中立繪比例（與舊浴缸坐姿相同，避免比沙發上的她大一圈）。 */
export const SECRETARY_WORK_SCALE = 0.84;
export const SECRETARY_WORK_ROOT_Y = SECRETARY_WORK_POSITION.y + 0.5 * (1 - SECRETARY_WORK_SCALE);
/** 舊名：工作位置曾在浴缸，常數名保留以免大量改動呼叫端。 */
export const SECRETARY_TUB_POSITION = SECRETARY_WORK_POSITION;
export const SECRETARY_TUB_SCALE = SECRETARY_WORK_SCALE;
export const SECRETARY_TUB_ROOT_Y = SECRETARY_WORK_ROOT_Y;
export const SECRETARY_SOFA_POSITION = { x: 1.28, y: 0, z: -0.3 };
/** 工作姿勢腳下陰影（相對 secretaryRoot 的本地座標）。 */
export const SECRETARY_SHADOW_WORK = { x: 0.06, y: 0.072, z: -0.42 };
export const SECRETARY_SHADOW_TUB = SECRETARY_SHADOW_WORK;
/** 沙發姿勢的腳下陰影：相對沙發錨點的「世界」偏移（不隨立繪縮放／偏移移動）。 */
export const SECRETARY_SHADOW_SOFA = { x: -0.03, y: 0.072, z: 0.16 };
export const SECRETARY_SOFA_ROTATION_Y = -0.42;
/**
 * 沙發（連地毯、落地燈）整組繞「座位點」轉的角度：約 24 度，面向房間中央／水缸。
 * 繞座位點轉，秘書立繪的位置完全不用動，坐姿仍然對得上座墊。
 */
export const SOFA_YAW = SECRETARY_SOFA_ROTATION_Y;
export const SOFA_SEAT_PIVOT_OFFSET = { x: 0.05, z: 0.12 };
/** 工作中泡泡後備位置（每幀仍會改掛到頭頂）。 */
export const SECRETARY_BUBBLE_WORK = { x: 0.56, z: 0.72 };
export const SECRETARY_BUBBLE_TUB = SECRETARY_BUBBLE_WORK;
export const SECRETARY_BUBBLE_SOFA = {
  x: SECRETARY_SOFA_POSITION.x - 0.46,
  z: SECRETARY_SOFA_POSITION.z + 0.5
};

/** 供單測推算沙發左緣與浴缸空隙（浴缸右緣約 x = 0.84） */
/** 世界座標下的沙發左右縮放（避免加寬後碰到浴缸或右牆） */
export const SOFA_WORLD_SCALE_X = 1.05;
export const SOFA_HALF_WIDTH_X = 0.36;
export const SOFA_ARM_RADIUS = 0.06;
/** 沙發 Z 方向縮放與前後半深（含前緣滾邊），供淨空檢查。 */
export const SOFA_WORLD_SCALE_Z = 1.12;
export const SOFA_HALF_DEPTH_Z = 0.27;

/**
 * 休憩區家具佔地（世界座標，XZ 平面）。浴缸數字對應 private-team-scene.js 的
 * TUB_CX／TUB_CZ／TUB_HW／TUB_HD 再加外緣滾邊與地板收邊；單測會對照原始碼避免漂移。
 */
export const LOUNGE_TUB_FOOTPRINT = { cx: 0, cz: 0.64, hw: 0.88, hd: 0.56 };
/** 地板外緣（FLOOR_HALF = 1.8）。家具要留在裡面。 */
export const LOUNGE_FLOOR_HALF = 1.8;
/** 地毯：比沙發略大，且左緣要留在浴缸右緣外面。 */
export const LOUNGE_RUG = { cx: 1.26, cz: -0.26, w: 0.74, d: 0.78 };
/** 沙發旁落地燈，相對沙發錨點。 */
export const LOUNGE_FLOOR_LAMP_RADIUS = 0.17;
/** 龜背芋盆栽放在右後角（原本卡在浴缸與沙發之間的窄縫）。 */
export const LOUNGE_MONSTERA_POSITION = { x: 1.62, z: -1.38 };
export const LOUNGE_MONSTERA_RADIUS = 0.16;
/** 後窗胡桃木矮櫃（對應 addLoungeFurnishings 的 sbX／sbZ／sbHalfW）。 */
export const LOUNGE_SIDEBOARD_FOOTPRINT = { cx: 0.86, cz: -1.42, hw: 0.47, hd: 0.26 };

/** 座位點（沙發旋轉的軸心，世界座標 XZ）。 */
export function sofaSeatPivot() {
  return {
    x: SECRETARY_SOFA_POSITION.x + SOFA_SEAT_PIVOT_OFFSET.x,
    z: SECRETARY_SOFA_POSITION.z + SOFA_SEAT_PIVOT_OFFSET.z
  };
}

/** 把「未旋轉佈局」的世界座標點，繞座位點轉 SOFA_YAW（與 three.js 繞 Y 軸同方向）。 */
export function rotateAboutSofaSeat(x, z) {
  const pv = sofaSeatPivot();
  const dx = x - pv.x;
  const dz = z - pv.z;
  const c = Math.cos(SOFA_YAW);
  const s = Math.sin(SOFA_YAW);
  return { x: pv.x + dx * c + dz * s, z: pv.z - dx * s + dz * c };
}

/** 沙發轉向後的外接矩形（保守，供淨空檢查）。 */
export function loungeSofaFootprint() {
  const hw = SOFA_HALF_WIDTH_X * SOFA_WORLD_SCALE_X;
  const hd = SOFA_HALF_DEPTH_Z;
  const c = rotateAboutSofaSeat(SECRETARY_SOFA_POSITION.x, SECRETARY_SOFA_POSITION.z);
  const ac = Math.abs(Math.cos(SOFA_YAW));
  const as = Math.abs(Math.sin(SOFA_YAW));
  return {
    cx: c.x,
    cz: c.z,
    hw: hw * ac + hd * as,
    hd: hw * as + hd * ac
  };
}

/** 沙發轉向後的四個角（世界座標 XZ，順時針），供精確淨空檢查。 */
export function loungeSofaCorners() {
  const hw = SOFA_HALF_WIDTH_X * SOFA_WORLD_SCALE_X;
  const hd = SOFA_HALF_DEPTH_Z;
  const out = [];
  for (const [sx, sz] of [[-1, -1], [1, -1], [1, 1], [-1, 1]]) {
    out.push(
      rotateAboutSofaSeat(SECRETARY_SOFA_POSITION.x + sx * hw, SECRETARY_SOFA_POSITION.z + sz * hd)
    );
  }
  return out;
}

/** 地毯轉向後的四個角（世界座標 XZ），供淨空檢查。 */
export function loungeRugCorners() {
  const out = [];
  const base = { cx: LOUNGE_RUG.cx, cz: LOUNGE_RUG.cz };
  const c0 = rotateAboutSofaSeat(base.cx, base.cz);
  const c = Math.cos(SOFA_YAW);
  const s = Math.sin(SOFA_YAW);
  for (const [sx, sz] of [[-1, -1], [1, -1], [1, 1], [-1, 1]]) {
    const dx = (sx * LOUNGE_RUG.w) / 2;
    const dz = (sz * LOUNGE_RUG.d) / 2;
    out.push({ x: c0.x + dx * c + dz * s, z: c0.z - dx * s + dz * c });
  }
  return out;
}

/**
 * 秘書在浴缸與沙發之間移動時走的路線（世界座標）：從浴缸右緣外側起步，
 * 沿著前方的空地走到沙發座墊前。目前場景是直接換位置，不播放走路動畫；
 * 路線留作淨空基準，之後有走路動畫就照這幾點走。
 */
export const SECRETARY_LOUNGE_ROUTE = [
  { name: 'tubSide', x: 1.12, z: 0.74 },
  { name: 'passage', x: 1.14, z: 0.42 },
  { name: 'sofaFront', x: 1.42, z: 0.26 }
];
/** 路線上的身體半徑（約 1 個人的肩寬一半）。 */
export const SECRETARY_ROUTE_BODY_RADIUS = 0.12;

/** 點到軸對齊矩形的最短距離（在矩形內為 0）。 */
export function distancePointToRect(px, pz, rect) {
  const dx = Math.max(Math.abs(px - rect.cx) - rect.hw, 0);
  const dz = Math.max(Math.abs(pz - rect.cz) - rect.hd, 0);
  return Math.hypot(dx, dz);
}

/** 兩個軸對齊矩形之間的空隙（重疊回傳 0）。 */
export function rectGap(a, b) {
  const dx = Math.max(Math.abs(a.cx - b.cx) - (a.hw + b.hw), 0);
  const dz = Math.max(Math.abs(a.cz - b.cz) - (a.hd + b.hd), 0);
  return Math.hypot(dx, dz);
}

/**
 * 落地燈世界位置：放在沙發右後方（靠右後角、盆栽前）。
 * 沙發轉向後，原本左後方的位置會正好擋在窗邊矮櫃（唱片機）前面，所以改到右後方。
 */
/** OKI-233：落地燈晚上往下灑的光（錐形光束＋地板光池＋沙發扶手光斑）基準透明度。 */
export const SOFA_LAMP_SPILL = { cone: 0.34, floor: 0.7, arm: 0.6 };

function sofaLampConeTexture() {
  const c = document.createElement('canvas');
  c.width = 4;
  c.height = 64;
  const g = c.getContext('2d');
  const grad = g.createLinearGradient(0, 0, 0, 64);
  grad.addColorStop(0, 'rgba(255,214,150,1)');
  grad.addColorStop(0.35, 'rgba(255,180,100,0.55)');
  grad.addColorStop(1, 'rgba(0,0,0,0)');
  g.fillStyle = '#000';
  g.fillRect(0, 0, 4, 64);
  g.fillStyle = grad;
  g.fillRect(0, 0, 4, 64);
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function addSofaLampSpill(sofaLamp, sofaGrp, armXs, armRad) {
  const shadeBottomY = 0.85;
  const coneH = shadeBottomY - 0.02;
  const cone = new THREE.Mesh(
    new THREE.CylinderGeometry(0.17, 0.52, coneH, 28, 1, true),
    new THREE.MeshBasicMaterial({
      map: sofaLampConeTexture(),
      color: 0xffc27a,
      transparent: true,
      opacity: SOFA_LAMP_SPILL.cone,
      depthWrite: false,
      side: THREE.DoubleSide,
      blending: THREE.AdditiveBlending
    })
  );
  cone.position.set(0, 0.02 + coneH / 2, 0);
  cone.renderOrder = 3;
  cone.name = 'sofaFloorLampCone';
  cone.userData.lampBaseOpacity = SOFA_LAMP_SPILL.cone;
  sofaLamp.add(cone);

  const floorPool = new THREE.Mesh(
    new THREE.CircleGeometry(0.48, 32),
    new THREE.MeshBasicMaterial({
      map: lampGlowTexture(),
      color: 0xffb46a,
      transparent: true,
      opacity: SOFA_LAMP_SPILL.floor,
      depthWrite: false,
      blending: THREE.AdditiveBlending
    })
  );
  floorPool.rotation.x = -Math.PI / 2;
  // 往房間內偏一點，光池不超出右牆外的地板邊。
  floorPool.position.set(-0.22, 0.014, 0.08);
  floorPool.renderOrder = 2;
  floorPool.name = 'sofaFloorLampFloorPool';
  floorPool.userData.lampBaseOpacity = SOFA_LAMP_SPILL.floor;
  sofaLamp.add(floorPool);

  // 靠燈那一側的沙發扶手頂上一小圈暖光。
  sofaGrp.updateMatrixWorld(true);
  let best = null;
  for (let i = 0; i < armXs.length; i++) {
    const w = sofaGrp.localToWorld(new THREE.Vector3(armXs[i], 0.35 + armRad * 1.25, 0.01));
    const d = Math.hypot(w.x - sofaLamp.position.x, w.z - sofaLamp.position.z);
    if (!best || d < best.d) best = { w, d };
  }
  if (best) {
    const armPool = new THREE.Mesh(
      new THREE.CircleGeometry(0.2, 24),
      new THREE.MeshBasicMaterial({
        map: lampGlowTexture(),
        color: 0xffb46a,
        transparent: true,
        opacity: SOFA_LAMP_SPILL.arm,
        depthWrite: false,
        blending: THREE.AdditiveBlending
      })
    );
    armPool.rotation.x = -Math.PI / 2;
    armPool.position.set(best.w.x - sofaLamp.position.x, best.w.y + 0.004, best.w.z - sofaLamp.position.z);
    armPool.renderOrder = 3;
    armPool.name = 'sofaFloorLampArmPool';
    armPool.userData.lampBaseOpacity = SOFA_LAMP_SPILL.arm;
    sofaLamp.add(armPool);
  }
}

/** 白天落地燈的光幾乎看不見；晚上最亮（galleryMul 0.16→1）。 */
export function sofaLampSpillOpacity(base, galleryMul) {
  const m = Number.isFinite(galleryMul) ? Math.max(0, Math.min(1, galleryMul)) : 1;
  return base * (0.25 + 0.75 * m);
}

export function loungeFloorLampPosition() {
  return { x: SECRETARY_SOFA_POSITION.x + 0.3, z: SECRETARY_SOFA_POSITION.z - 0.62 };
}

/** 路線要避開的實體家具（地毯是貼地的，不算障礙）。 */
export function loungeObstacleFootprints() {
  const lampPos = loungeFloorLampPosition();
  const lamp = {
    cx: lampPos.x,
    cz: lampPos.z,
    hw: LOUNGE_FLOOR_LAMP_RADIUS,
    hd: LOUNGE_FLOOR_LAMP_RADIUS
  };
  const plant = {
    cx: LOUNGE_MONSTERA_POSITION.x,
    cz: LOUNGE_MONSTERA_POSITION.z,
    hw: LOUNGE_MONSTERA_RADIUS,
    hd: LOUNGE_MONSTERA_RADIUS
  };
  return {
    tub: LOUNGE_TUB_FOOTPRINT,
    sofa: loungeSofaFootprint(),
    lamp,
    plant,
    sideboard: LOUNGE_SIDEBOARD_FOOTPRINT
  };
}

/**
 * 舞台服沙發立繪是去背坐姿（沒有畫上沙發），需縮小並相對
 * SECRETARY_SOFA_POSITION（與 3D 皮沙發同一錨點）偏移，讓坐線對上座墊。
 * 只用相對偏移，之後沙發錨點若移動，舞台服會跟著走。
 */
export const SECRETARY_STAGE_SOFA_SCALE = 0.96;
export const SECRETARY_STAGE_SOFA_OFFSET = { x: 0.02, y: -0.25, z: 0.22 };
export const SECRETARY_STAGE_SOFA_BUBBLE_OFFSET = { x: -0.46, z: 0.5 };
export const SECRETARY_STAGE_SOFA_BUBBLE_Y = 1.02;

/**
 * 預設服沙發立繪也已去背（只留人物、不含畫上去的沙發），與舞台服一樣縮小後
 * 相對沙發錨點偏移，讓臀部坐在 3D 座墊上。
 */
export const SECRETARY_DEFAULT_SOFA_SCALE = 0.8;
export const SECRETARY_DEFAULT_SOFA_OFFSET = { x: 0.05, y: -0.18, z: 0.18 };

/**
 * 沿沙發朝向（局部 +Z，面向水池／鏡頭）再往前推的距離。
 * 去背立繪是一片平面，若落在座墊前緣（本地 z≈0.226）或扶手前緣後面，
 * 3D 沙發就會切過大腿、手臂或下顎。
 */
export const SECRETARY_SOFA_DEPTH_CLEAR = 0.22;

/** 沙發朝向的世界 XZ 位移（與 sofaGrp.rotation.y = SOFA_YAW 同一套）。 */
export function sofaForwardWorldOffset(distance) {
  const d = Number(distance);
  const dist = Number.isFinite(d) ? d : 0;
  return { x: Math.sin(SOFA_YAW) * dist, z: Math.cos(SOFA_YAW) * dist };
}

function finiteNumber(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) ? n : fallback;
}

/** 最保守的回退：錨點本身、不縮放。 */
function anchorOnlySofaPlacement() {
  const base = SECRETARY_SOFA_POSITION;
  return {
    position: {
      x: finiteNumber(base.x, 1.38),
      y: finiteNumber(base.y, 0),
      z: finiteNumber(base.z, -0.3)
    },
    scale: 1,
    bubble: {
      x: finiteNumber(SECRETARY_BUBBLE_SOFA.x, 1.5),
      z: finiteNumber(SECRETARY_BUBBLE_SOFA.z, 0.2),
      y: null
    }
  };
}

/** 依偏移與縮放算出擺位；任何數值非有限就回傳 null。 */
function sofaPlacementFromOffset(offset, rawScale) {
  const anchor = anchorOnlySofaPlacement().position;
  const scale = finiteNumber(rawScale, 0);
  if (!(scale > 0)) return null;
  const fwd = sofaForwardWorldOffset(SECRETARY_SOFA_DEPTH_CLEAR);
  const pos = {
    x: finiteNumber(anchor.x + Number(offset.x) + fwd.x, NaN),
    y: finiteNumber(anchor.y + Number(offset.y), NaN),
    z: finiteNumber(anchor.z + Number(offset.z) + fwd.z, NaN)
  };
  if (![pos.x, pos.y, pos.z].every(Number.isFinite)) return null;
  const bubble = {
    x: finiteNumber(anchor.x + Number(SECRETARY_STAGE_SOFA_BUBBLE_OFFSET.x), NaN),
    z: finiteNumber(anchor.z + Number(SECRETARY_STAGE_SOFA_BUBBLE_OFFSET.z), NaN),
    y: finiteNumber(SECRETARY_STAGE_SOFA_BUBBLE_Y, NaN)
  };
  if (![bubble.x, bubble.z, bubble.y].every(Number.isFinite)) return null;
  return { position: pos, scale, bubble };
}

/** 沙發擺位；無效服裝或非有限數字一律回退，避免立繪被移出畫面。 */
export function secretarySofaPlacementForOutfit(outfitId) {
  const isStage = parseSecretaryOutfitId(outfitId) === 'stage';
  const placed = isStage
    ? sofaPlacementFromOffset(SECRETARY_STAGE_SOFA_OFFSET, SECRETARY_STAGE_SOFA_SCALE)
    : sofaPlacementFromOffset(SECRETARY_DEFAULT_SOFA_OFFSET, SECRETARY_DEFAULT_SOFA_SCALE);
  return placed || anchorOnlySofaPlacement();
}

/** 把世界座標的陰影位置換成 secretaryRoot 的局部座標（含縮放與 Y 旋轉）。 */
export function secretarySofaShadowLocal(placement) {
  const base = anchorOnlySofaPlacement().position;
  const px = finiteNumber(placement && placement.position && placement.position.x, base.x);
  const py = finiteNumber(placement && placement.position && placement.position.y, base.y);
  const pz = finiteNumber(placement && placement.position && placement.position.z, base.z);
  const k = finiteNumber(placement && placement.scale, 1) > 0 ? Number(placement.scale) : 1;
  const dx = base.x + SECRETARY_SHADOW_SOFA.x - px;
  const dz = base.z + SECRETARY_SHADOW_SOFA.z - pz;
  const dy = base.y + SECRETARY_SHADOW_SOFA.y - py;
  const c = Math.cos(SECRETARY_SOFA_ROTATION_Y);
  const sn = Math.sin(SECRETARY_SOFA_ROTATION_Y);
  return {
    x: (dx * c - dz * sn) / k,
    y: dy / k,
    z: (dx * sn + dz * c) / k
  };
}

export function secretaryAtLoungePose(status, sofaSpriteOk) {
  void sofaSpriteOk;
  return isLoungeTigerStatus(status);
}

/** 唱針臂樞軸（唱機本地座標，x/z）。 */
export const VINYL_ARM_PIVOT = { x: 0.15, z: -0.09 };

export function vinylShouldSpin(status, reducedMotion) {
  if (reducedMotion) return false;
  return isLoungeTigerStatus(status) && !isWorkingTigerStatus(status);
}

export { isLoungeTigerStatus, isWorkingTigerStatus };

export function makeMarbleFloorTexture(repeatX, repeatY) {
  const canvas = document.createElement('canvas');
  canvas.width = 256;
  canvas.height = 256;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#3a3f48';
  ctx.fillRect(0, 0, 256, 256);
  const rand = privateTeamSeededRand(7541);
  for (let i = 0; i < 18; i++) {
    const gold = i % 4 === 0;
    ctx.strokeStyle = gold ? 'rgba(198, 178, 128, 0.32)' : 'rgba(205, 218, 235, 0.24)';
    ctx.lineWidth = 0.8 + rand() * 2.4;
    ctx.beginPath();
    let x = rand() * 256;
    let y = rand() * 256;
    ctx.moveTo(x, y);
    for (let j = 0; j < 7; j++) {
      x += (rand() - 0.5) * 72;
      y += (rand() - 0.5) * 72;
      ctx.lineTo(x, y);
    }
    ctx.stroke();
  }
  ctx.strokeStyle = 'rgba(32, 34, 38, 0.9)';
  ctx.lineWidth = 2.5;
  const tile = 128;
  for (let i = 1; i < 256 / tile; i++) {
    ctx.beginPath();
    ctx.moveTo(i * tile, 0);
    ctx.lineTo(i * tile, 256);
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(0, i * tile);
    ctx.lineTo(256, i * tile);
    ctx.stroke();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.repeat.set(repeatX, repeatY);
  tex.anisotropy = 4;
  return tex;
}

function makeLeatherGrainTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#d9c4b0';
  ctx.fillRect(0, 0, 128, 128);
  const rand = privateTeamSeededRand(8841);
  for (let i = 0; i < 42; i++) {
    ctx.strokeStyle = 'rgba(90, 58, 34, ' + (0.12 + rand() * 0.18) + ')';
    ctx.lineWidth = 0.4 + rand() * 0.8;
    ctx.beginPath();
    let x = rand() * 128;
    let y = rand() * 128;
    ctx.moveTo(x, y);
    for (let j = 0; j < 4; j++) {
      x += (rand() - 0.5) * 28;
      y += (rand() - 0.5) * 10;
      ctx.lineTo(x, y);
    }
    ctx.stroke();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.repeat.set(2.4, 2.4);
  tex.anisotropy = 4;
  return tex;
}

function makeWalnutWoodTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#3d2a1e';
  ctx.fillRect(0, 0, 128, 128);
  const rand = privateTeamSeededRand(4417);
  for (let row = 0; row < 14; row++) {
    const y = row * 9 + rand() * 3;
    const shade = 48 + (row % 3) * 6 + rand() * 8;
    ctx.strokeStyle = 'rgb(' + (shade + 18) + ',' + shade + ',' + (shade - 8) + ')';
    ctx.lineWidth = 1.2 + rand() * 2.2;
    ctx.beginPath();
    ctx.moveTo(0, y);
    for (let x = 0; x < 128; x += 8) {
      ctx.lineTo(x, y + Math.sin(x * 0.09 + row) * 2.5 + (rand() - 0.5) * 2);
    }
    ctx.stroke();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.repeat.set(1.6, 1.2);
  tex.anisotropy = 4;
  return tex;
}

function makeVinylGrooveTexture() {
  const size = 256;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#121212';
  ctx.fillRect(0, 0, size, size);
  const c = size / 2;
  // 曲目分隔帶（較亮、較窄的環）＋細溝紋。
  for (let r = c - 4; r > 44; r -= 1.6) {
    const band = Math.floor((c - r) / 18) % 2 === 0;
    ctx.strokeStyle = band ? '#232323' : '#0b0b0b';
    ctx.lineWidth = 0.7;
    ctx.beginPath();
    ctx.arc(c, c, r, 0, Math.PI * 2);
    ctx.stroke();
  }
  for (const r of [c - 40, c - 78, c - 104]) {
    ctx.strokeStyle = '#3a3a3a';
    ctx.lineWidth = 1.4;
    ctx.beginPath();
    ctx.arc(c, c, r, 0, Math.PI * 2);
    ctx.stroke();
  }
  // 扇形反光，轉起來才看得出來在轉。
  for (const a0 of [0.35, 0.35 + Math.PI]) {
    const g = ctx.createConicGradient ? ctx.createConicGradient(a0, c, c) : null;
    if (g) {
      g.addColorStop(0, 'rgba(255,255,255,0.0)');
      g.addColorStop(0.03, 'rgba(255,255,255,0.20)');
      g.addColorStop(0.07, 'rgba(255,255,255,0.0)');
      ctx.fillStyle = g;
      ctx.beginPath();
      ctx.arc(c, c, c - 4, 0, Math.PI * 2);
      ctx.arc(c, c, 44, 0, Math.PI * 2, true);
      ctx.fill('evenodd');
    }
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 4;
  return tex;
}

function makeSleeveArtTexture(index) {
  const size = 128;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d');
  const palettes = [
    ['#2f4a7a', '#f2c14e', '#e9e2cf'],
    ['#8b3a3a', '#f0d9a8', '#2b2b2b'],
    ['#3d6b55', '#f2e6b1', '#d96a3a']
  ];
  const [bg, a, b] = palettes[index % palettes.length];
  ctx.fillStyle = bg;
  ctx.fillRect(0, 0, size, size);
  if (index % 3 === 0) {
    ctx.fillStyle = a;
    ctx.beginPath();
    ctx.arc(64, 58, 30, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = b;
    ctx.fillRect(14, 96, 100, 8);
  } else if (index % 3 === 1) {
    for (let i = 0; i < 5; i++) {
      ctx.fillStyle = i % 2 ? a : b;
      ctx.fillRect(14 + i * 20, 20, 12, 88);
    }
  } else {
    ctx.fillStyle = a;
    ctx.fillRect(24, 24, 80, 80);
    ctx.fillStyle = b;
    ctx.beginPath();
    ctx.moveTo(24, 104);
    ctx.lineTo(64, 40);
    ctx.lineTo(104, 104);
    ctx.fill();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function makeNoteHintTexture() {
  const size = 96;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d');
  const g = ctx.createRadialGradient(48, 48, 6, 48, 48, 46);
  g.addColorStop(0, 'rgba(255, 190, 110, 0.55)');
  g.addColorStop(1, 'rgba(255, 190, 110, 0)');
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, size, size);
  ctx.fillStyle = '#fff1d6';
  ctx.beginPath();
  ctx.ellipse(38, 66, 11, 8, -0.4, 0, Math.PI * 2);
  ctx.fill();
  ctx.fillRect(46, 22, 5, 44);
  ctx.beginPath();
  ctx.moveTo(51, 22);
  ctx.quadraticCurveTo(70, 28, 66, 50);
  ctx.quadraticCurveTo(62, 38, 51, 36);
  ctx.fill();
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function makeRugColorTexture() {
  const size = 256;
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#7c2b24';
  ctx.fillRect(0, 0, size, size);
  const rand = privateTeamSeededRand(6203);
  // 經緯織紋
  for (let y = 0; y < size; y += 3) {
    ctx.fillStyle = y % 6 === 0 ? 'rgba(40, 8, 6, 0.22)' : 'rgba(210, 120, 70, 0.08)';
    ctx.fillRect(0, y, size, 1);
  }
  for (let x = 0; x < size; x += 3) {
    ctx.fillStyle = x % 6 === 0 ? 'rgba(40, 8, 6, 0.16)' : 'rgba(210, 120, 70, 0.06)';
    ctx.fillRect(x, 0, 1, size);
  }
  // 外框條紋：鏽橘＋奶油
  ctx.strokeStyle = '#c4682f';
  ctx.lineWidth = 12;
  ctx.strokeRect(16, 16, size - 32, size - 32);
  ctx.strokeStyle = '#e2c79a';
  ctx.lineWidth = 3;
  ctx.strokeRect(30, 30, size - 60, size - 60);
  // 中央菱形花紋
  const c = size / 2;
  ctx.fillStyle = '#b5532b';
  ctx.beginPath();
  ctx.moveTo(c, c - 70);
  ctx.lineTo(c + 70, c);
  ctx.lineTo(c, c + 70);
  ctx.lineTo(c - 70, c);
  ctx.closePath();
  ctx.fill();
  ctx.strokeStyle = '#e2c79a';
  ctx.lineWidth = 3;
  ctx.stroke();
  ctx.fillStyle = '#4a1612';
  ctx.beginPath();
  ctx.moveTo(c, c - 34);
  ctx.lineTo(c + 34, c);
  ctx.lineTo(c, c + 34);
  ctx.lineTo(c - 34, c);
  ctx.closePath();
  ctx.fill();
  for (let i = 0; i < 90; i++) {
    ctx.fillStyle = 'rgba(30, 6, 4, ' + (0.05 + rand() * 0.08) + ')';
    ctx.fillRect(rand() * size, rand() * size, 2 + rand() * 4, 1);
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 4;
  return tex;
}

function leatherMaterial(baseColor, grainTex) {
  return new THREE.MeshStandardMaterial({
    color: baseColor,
    map: grainTex,
    metalness: 0.04,
    roughness: 0.38,
    emissive: 0x2a1408,
    emissiveIntensity: 0.55
  });
}

function sofaRollArm(radius, length, mat) {
  const geo = new THREE.CylinderGeometry(radius, radius * 1.04, length, 20);
  const arm = new THREE.Mesh(geo, mat);
  arm.rotation.x = Math.PI / 2;
  return arm;
}

function walnutMaterial(grainTex, color = 0xffffff) {
  return new THREE.MeshStandardMaterial({
    color,
    map: grainTex,
    metalness: 0.04,
    roughness: 0.62
  });
}

function extrudedPanel(hw, hh, depth, radius, mat) {
  const shape = roundedRectShape(hw, hh, radius);
  const geo = new THREE.ExtrudeGeometry(shape, {
    depth: depth,
    bevelEnabled: true,
    bevelThickness: 0.008,
    bevelSize: 0.008,
    bevelSegments: 2,
    curveSegments: 8
  });
  geo.center();
  return new THREE.Mesh(geo, mat);
}

function addMonstera(root, x, z) {
  const pot = cyl(0.1, 0.082, 0.12, 10, 0x5a4a38);
  pot.position.set(x, 0.06, z);
  pot.name = 'monsteraPot';
  root.add(pot);
  const leafMat = new THREE.MeshLambertMaterial({ color: 0x2d6b3c });
  const holes = [0, 1.2, 2.4, 3.6, 4.8];
  for (let i = 0; i < holes.length; i++) {
    const leaf = new THREE.Mesh(new THREE.SphereGeometry(0.09, 6, 5), leafMat);
    const a = holes[i];
    leaf.position.set(x + Math.cos(a) * 0.05, 0.2 + (i % 2) * 0.12, z + Math.sin(a) * 0.05);
    leaf.scale.set(1.2, 0.65, 1.05);
    leaf.name = 'monsteraLeaf';
    root.add(leaf);
  }
}

/**
 * 右側休憩區、後窗胡桃木矮櫃與黑膠；回傳唱盤轉動件與音符（供 tick 更新）。
 */
export function addLoungeFurnishings(root, texLoader, layout) {
  const backZ = layout.backZ;
  const winBottom = layout.winBottom;

  const rugTex = loadRepeatTex(texLoader, 'rug-weave.webp', 1.1, 1.35);
  const rugMat = new THREE.MeshLambertMaterial({
    map: makeRugColorTexture(),
    bumpMap: rugTex,
    bumpScale: 1.2,
    color: 0xc9b3a0
  });
  const rug = new THREE.Mesh(new THREE.PlaneGeometry(LOUNGE_RUG.w, LOUNGE_RUG.d), rugMat);
  rug.rotation.x = -Math.PI / 2;
  const rugPos = rotateAboutSofaSeat(LOUNGE_RUG.cx, LOUNGE_RUG.cz);
  rug.position.set(rugPos.x, 0.062, rugPos.z);
  // 平放的平面：繞局部 Z 轉等於繞世界 Y 轉，跟沙發同角度。
  rug.rotation.z = SOFA_YAW;
  rug.name = '編織地毯';
  rug.renderOrder = 1;
  root.add(rug);

  const leatherTex = makeLeatherGrainTexture();
  const leatherLight = leatherMaterial(0xb87a48, leatherTex);
  const leatherDark = leatherMaterial(0x93603a, leatherTex);
  const pipingMat = new THREE.MeshStandardMaterial({
    color: 0x3a2212,
    metalness: 0.02,
    roughness: 0.6
  });
  const woodLegMat = new THREE.MeshStandardMaterial({ color: 0x2c1b10, metalness: 0.1, roughness: 0.5 });

  const sofaSx = SECRETARY_SOFA_POSITION.x;
  const sofaSz = SECRETARY_SOFA_POSITION.z;
  const sofaGrp = new THREE.Group();
  sofaGrp.name = '焦糖棕皮沙發';
  const sofaPos = rotateAboutSofaSeat(sofaSx, sofaSz);
  sofaGrp.position.set(sofaPos.x, 0, sofaPos.z);
  sofaGrp.rotation.y = SOFA_YAW;
  // X 僅微放大以免碰到浴缸或右牆；Y/Z 加高加深，讓預設相機看出更大的沙發。
  sofaGrp.scale.set(SOFA_WORLD_SCALE_X, 1.12, SOFA_WORLD_SCALE_Z);

  // 座框（含底部暗縫，讓三塊坐墊之間看得出分隔）
  const sofaBase = extrudedRoundedPlate(0.3, 0.2, 0.14, 0.04, leatherDark);
  sofaBase.position.set(0, 0.09, 0.02);
  sofaGrp.add(sofaBase);
  const legXs = [-0.3, 0.3];
  const legZs = [-0.17, 0.19];
  for (let lx = 0; lx < legXs.length; lx++) {
    for (let lz = 0; lz < legZs.length; lz++) {
      const leg = cyl(0.022, 0.016, 0.09, 8, 0x2c1b10);
      leg.material = woodLegMat;
      leg.position.set(legXs[lx], 0.045, legZs[lz]);
      sofaGrp.add(leg);
    }
  }

  // 椅背框（比座面高、比扶手高）
  const backFrame = extrudedPanel(0.3, 0.2, 0.1, 0.04, leatherDark);
  backFrame.position.set(0, 0.4, -0.17);
  backFrame.name = 'sofaBackFrame';
  sofaGrp.add(backFrame);

  const cushionXs = [-0.188, 0, 0.188];
  for (let ci = 0; ci < cushionXs.length; ci++) {
    const cx = cushionXs[ci];
    // 座墊
    const cushion = extrudedRoundedPlate(0.088, 0.17, 0.075, 0.034, leatherLight);
    cushion.position.set(cx, 0.235, 0.05);
    cushion.name = 'sofaSeatCushion';
    sofaGrp.add(cushion);
    const seatPipeF = box(0.19, 0.008, 0.008, 0x3a2212);
    seatPipeF.material = pipingMat;
    seatPipeF.position.set(cx, 0.248, 0.226);
    sofaGrp.add(seatPipeF);
    // 靠墊（直立，微向後傾）
    const backCushion = extrudedPanel(0.088, 0.145, 0.07, 0.04, leatherLight);
    backCushion.position.set(cx, 0.465, -0.145);
    backCushion.rotation.x = -0.14;
    backCushion.name = 'sofaBackCushion';
    sofaGrp.add(backCushion);
    const backPipe = box(0.19, 0.012, 0.012, 0x3a2212);
    backPipe.material = pipingMat;
    backPipe.position.set(cx, 0.608, -0.155);
    backPipe.rotation.x = -0.14;
    sofaGrp.add(backPipe);
    // 釦飾（兩顆）
    for (let bi = 0; bi < 2; bi++) {
      const btn = new THREE.Mesh(new THREE.SphereGeometry(0.011, 8, 6), pipingMat);
      btn.position.set(cx + (bi === 0 ? -0.035 : 0.035), 0.5 - bi * 0.0, -0.045);
      sofaGrp.add(btn);
    }
  }

  // 兩側圓弧扶手
  const armRad = SOFA_ARM_RADIUS;
  const armLen = 0.42;
  const armXs = [-(SOFA_HALF_WIDTH_X - armRad), SOFA_HALF_WIDTH_X - armRad];
  for (let ai = 0; ai < armXs.length; ai++) {
    const armBody = box(armRad * 1.7, 0.22, armLen, 0x93603a);
    armBody.material = leatherDark;
    armBody.position.set(armXs[ai] + (ai === 0 ? -0.006 : 0.006), 0.22, 0.01);
    armBody.name = 'sofaArmBody';
    sofaGrp.add(armBody);
    const roll = sofaRollArm(armRad, armLen, leatherLight);
    roll.position.set(armXs[ai], 0.35 + armRad * 0.2, 0.01);
    sofaGrp.add(roll);
    const cap = new THREE.Mesh(new THREE.CircleGeometry(armRad * 0.9, 18), leatherDark);
    cap.position.set(armXs[ai], 0.35 + armRad * 0.2, 0.01 + armLen / 2 + 0.002);
    sofaGrp.add(cap);
  }
  root.add(sofaGrp);

  const sofaLamp = new THREE.Group();
  sofaLamp.name = 'sofaFloorLamp';
  const sofaLampPos = loungeFloorLampPosition();
  sofaLamp.position.set(sofaLampPos.x, 0, sofaLampPos.z);
  const sfBase = cyl(0.055, 0.062, 0.025, 10, COL.lampBase);
  sfBase.position.set(0, 0.012, 0);
  sofaLamp.add(sfBase);
  // 落地燈：細長燈桿＋上窄下寬的錐形燈罩，站在沙發旁，不再像「穿了根棍子的白碗」疊在側櫃前。
  const sfPole = cyl(0.014, 0.014, 0.9, 8, COL.lampMetal);
  sfPole.position.set(0, 0.46, 0);
  sofaLamp.add(sfPole);
  const sfShade = cyl(0.1, 0.18, 0.22, 16, COL.lampShade);
  sfShade.material.emissive = new THREE.Color(0xffb85c);
  sfShade.material.emissiveIntensity = 1.25;
  sfShade.position.set(0, 0.96, 0);
  sofaLamp.add(sfShade);
  const sfCap = cyl(0.03, 0.03, 0.03, 8, COL.lampMetal);
  sfCap.position.set(0, 1.09, 0);
  sofaLamp.add(sfCap);
  const sfBulb = new THREE.PointLight(0xffc27a, 2.1, 3.4, 1.8);
  sfBulb.position.set(-0.1, 0.92, 0.2);
  sfBulb.name = 'sofaFloorLampBulb';
  sofaLamp.add(sfBulb);
  // 看得出「亮著」：燈罩外圈柔光暈＋沙發／地板上一圈暖色光池（加法混色，便宜）。
  const sfHalo = new THREE.Sprite(
    new THREE.SpriteMaterial({
      map: lampGlowTexture(),
      color: 0xffb25a,
      transparent: true,
      opacity: 0.6,
      depthWrite: false,
      blending: THREE.AdditiveBlending
    })
  );
  sfHalo.scale.set(0.8, 0.8, 1);
  sfHalo.position.set(0, 0.96, 0);
  sfHalo.name = 'sofaFloorLampHalo';
  sofaLamp.add(sfHalo);
  const sfPool = new THREE.Mesh(
    new THREE.CircleGeometry(0.55, 28),
    new THREE.MeshBasicMaterial({
      map: lampGlowTexture(),
      color: 0xffa850,
      transparent: true,
      opacity: 0.3,
      depthWrite: false,
      blending: THREE.AdditiveBlending
    })
  );
  sfPool.rotation.x = -Math.PI / 2;
  sfPool.position.set(-0.2, 0.06, 0.5);
  sfPool.renderOrder = 2;
  sfPool.name = 'sofaFloorLampPool';
  sofaLamp.add(sfPool);
  sfPool.userData.lampBaseOpacity = 0.3;
  addSofaLampSpill(sofaLamp, sofaGrp, armXs, armRad);
  root.add(sofaLamp);

  addMonstera(root, LOUNGE_MONSTERA_POSITION.x, LOUNGE_MONSTERA_POSITION.z);

  const walnutTex = makeWalnutWoodTexture();
  const walnutBodyMat = walnutMaterial(walnutTex, 0xdddddd);
  const walnutTopMat = walnutMaterial(walnutTex, 0xeeeeee);

  const sbScale = 1.5;
  const sbTopY = 0.285;
  const sbBodyH = 0.14;
  const sbX = 0.86;
  const sbZ = backZ + 0.38;
  const sbHalfW = 0.31 * sbScale;

  const sb = new THREE.Group();
  sb.name = 'walnutSideboard';
  sb.position.set(sbX, 0, sbZ);
  const body = extrudedPanel(sbHalfW, sbBodyH, 0.3 * sbScale, 0.04, walnutBodyMat);
  body.rotation.x = -Math.PI / 2;
  body.position.set(0, sbBodyH, 0);
  sb.add(body);
  const top = extrudedRoundedPlate(0.32 * sbScale, 0.17 * sbScale, 0.022, 0.028, walnutTopMat);
  top.position.set(0, sbTopY, 0);
  sb.add(top);
  const doorLineMat = new THREE.MeshStandardMaterial({ color: 0x1e140e, metalness: 0.02, roughness: 0.8 });
  for (const dz of [-0.15, 0.15]) {
    const doorLine = box(0.002, 0.26, 0.38, 0x1e140e);
    doorLine.material = doorLineMat;
    doorLine.position.set(0, sbBodyH, dz);
    sb.add(doorLine);
  }
  const pullMat = new THREE.MeshStandardMaterial({ color: 0xc8b898, metalness: 0.35, roughness: 0.45 });
  for (const dx of [-0.34, 0.34]) {
    const pull = new THREE.Mesh(new THREE.CylinderGeometry(0.007, 0.007, 0.05, 10), pullMat);
    pull.rotation.z = Math.PI / 2;
    pull.position.set(dx, sbBodyH, 0.2);
    sb.add(pull);
  }
  const legMat = new THREE.MeshStandardMaterial({ color: 0x2a1e14, metalness: 0.05, roughness: 0.7 });
  for (const lx of [-0.4, 0.4]) {
    const leg = new THREE.Mesh(new THREE.CylinderGeometry(0.02, 0.022, 0.08, 12), legMat);
    leg.position.set(lx, 0.04, 0.18);
    sb.add(leg);
    const leg2 = leg.clone();
    leg2.position.set(lx, 0.04, -0.18);
    sb.add(leg2);
  }
  root.add(sb);

  // 唱片封套：貼牆斜靠在矮櫃右後方，封面有簡單圖案，露出一點黑膠邊。
  for (let ri = 0; ri < 3; ri++) {
    const sleeve = new THREE.Group();
    sleeve.name = 'vinylRecordSleeve';
    const cover = new THREE.Mesh(
      new THREE.BoxGeometry(0.2, 0.2, 0.008),
      new THREE.MeshStandardMaterial({ map: makeSleeveArtTexture(ri), roughness: 0.72, metalness: 0.02 })
    );
    sleeve.add(cover);
    const edge = new THREE.Mesh(
      new THREE.BoxGeometry(0.19, 0.19, 0.004),
      new THREE.MeshStandardMaterial({ color: 0x111111, roughness: 0.5 })
    );
    edge.position.set(0.006, 0.004, -0.006);
    sleeve.add(edge);
    sleeve.rotation.set(-0.16, -0.5 + ri * 0.14, 0);
    sleeve.position.set(sbX + 0.3 + ri * 0.075, sbTopY + 0.105, sbZ - 0.1 + ri * 0.012);
    root.add(sleeve);
  }

  const turntable = new THREE.Group();
  turntable.name = 'vinylTurntable';
  const ttY = sbTopY + 0.012;
  turntable.position.set(sbX - 0.04, ttY, sbZ + 0.03);
  // 手機上整張矮櫃只有幾十像素寬，唱機放大一點才看得到、點得到。
  turntable.scale.setScalar(1.4);
  const woodMat = walnutMaterial(walnutTex, 0xffd2a0);
  const chromeMat = new THREE.MeshStandardMaterial({ color: 0xd8dce2, metalness: 0.85, roughness: 0.22 });
  const blackMat = new THREE.MeshStandardMaterial({ color: 0x1a1a1c, metalness: 0.3, roughness: 0.4 });
  // 暖色木座（比深色矮櫃亮，輪廓才跳得出來）。
  const plinth = extrudedRoundedPlate(0.245, 0.2, 0.05, 0.03, woodMat);
  plinth.position.set(0.04, 0.0, 0.02);
  turntable.add(plinth);
  const plinthTop = new THREE.Mesh(
    new THREE.BoxGeometry(0.46, 0.004, 0.36),
    new THREE.MeshStandardMaterial({ color: 0x2c2926, metalness: 0.5, roughness: 0.36 })
  );
  plinthTop.position.set(0.04, 0.066, 0.02);
  turntable.add(plinthTop);
  for (const fx of [-0.17, 0.25]) {
    for (const fz of [-0.15, 0.19]) {
      const foot = new THREE.Mesh(new THREE.CylinderGeometry(0.014, 0.016, 0.014, 10), chromeMat);
      foot.position.set(fx, -0.004, fz);
      turntable.add(foot);
    }
  }
  // 銀色轉盤底盤＋黑膠唱片（有溝紋、曲目環）＋紅色中心標籤。
  const platterR = 0.17;
  const platterBase = new THREE.Mesh(new THREE.CylinderGeometry(platterR + 0.008, platterR + 0.008, 0.012, 56), chromeMat);
  platterBase.position.set(0, 0.074, 0);
  turntable.add(platterBase);
  const vinylGrooveTex = makeVinylGrooveTexture();
  const platter = new THREE.Mesh(
    new THREE.CylinderGeometry(platterR - 0.006, platterR - 0.006, 0.01, 64),
    new THREE.MeshStandardMaterial({
      color: 0xffffff,
      map: vinylGrooveTex,
      metalness: 0.2,
      roughness: 0.3
    })
  );
  platter.position.set(0, 0.085, 0);
  platter.name = 'vinylDisc';
  turntable.add(platter);
  const spindle = new THREE.Mesh(new THREE.CylinderGeometry(0.006, 0.007, 0.03, 12), chromeMat);
  spindle.position.set(0, 0.016, 0);
  platter.add(spindle);
  const label = new THREE.Mesh(
    new THREE.CylinderGeometry(0.052, 0.052, 0.012, 32),
    new THREE.MeshStandardMaterial({ color: 0xc43c3c, roughness: 0.5, metalness: 0.02 })
  );
  label.position.set(0, 0.002, 0);
  platter.add(label);
  const labelRing = new THREE.Mesh(
    new THREE.CylinderGeometry(0.034, 0.034, 0.014, 28),
    new THREE.MeshStandardMaterial({ color: 0xf0d9a8, roughness: 0.5 })
  );
  labelRing.position.set(0, 0.002, 0);
  platter.add(labelRing);
  const labelCore = new THREE.Mesh(
    new THREE.CylinderGeometry(0.02, 0.02, 0.016, 24),
    new THREE.MeshStandardMaterial({ color: 0xc43c3c, roughness: 0.5 })
  );
  labelCore.position.set(0, 0.002, 0);
  platter.add(labelCore);
  // 唱臂：底座＋銀色臂管＋唱頭殼＋唱針＋配重，整組繞樞軸 Y 軸轉到唱片上。
  const armBase = new THREE.Mesh(new THREE.CylinderGeometry(0.026, 0.03, 0.03, 20), chromeMat);
  armBase.position.set(VINYL_ARM_PIVOT.x, 0.081, VINYL_ARM_PIVOT.z);
  turntable.add(armBase);
  const armCap = new THREE.Mesh(new THREE.CylinderGeometry(0.016, 0.016, 0.012, 16), blackMat);
  armCap.position.set(VINYL_ARM_PIVOT.x, 0.1, VINYL_ARM_PIVOT.z);
  turntable.add(armCap);
  const vinylArm = new THREE.Group();
  vinylArm.name = 'vinylArm';
  vinylArm.position.set(VINYL_ARM_PIVOT.x, 0.11, VINYL_ARM_PIVOT.z);
  turntable.add(vinylArm);
  // 臂向量（相對樞軸）＝ 唱頭在 (0.05, 0.14)。
  const tonearmYaw = Math.atan2(0.05, 0.14);
  const tonearmLen = Math.hypot(0.05, 0.14);
  const tonearmAxis = new THREE.Group();
  tonearmAxis.rotation.y = tonearmYaw;
  vinylArm.add(tonearmAxis);
  const armTube = new THREE.Mesh(new THREE.CylinderGeometry(0.006, 0.006, tonearmLen + 0.05, 12), chromeMat);
  armTube.rotation.x = Math.PI / 2;
  armTube.position.set(0, 0, tonearmLen / 2 - 0.025);
  tonearmAxis.add(armTube);
  const counterweight = new THREE.Mesh(new THREE.CylinderGeometry(0.02, 0.02, 0.04, 18), blackMat);
  counterweight.rotation.x = Math.PI / 2;
  counterweight.position.set(0, 0, -0.07);
  tonearmAxis.add(counterweight);
  const cwRing = new THREE.Mesh(new THREE.CylinderGeometry(0.0215, 0.0215, 0.006, 18), chromeMat);
  cwRing.rotation.x = Math.PI / 2;
  cwRing.position.set(0, 0, -0.056);
  tonearmAxis.add(cwRing);
  const headshell = new THREE.Mesh(new THREE.BoxGeometry(0.03, 0.014, 0.05), blackMat);
  headshell.position.set(0, -0.006, tonearmLen + 0.012);
  tonearmAxis.add(headshell);
  const cartridge = new THREE.Mesh(
    new THREE.BoxGeometry(0.02, 0.016, 0.024),
    new THREE.MeshStandardMaterial({ color: 0xc8a050, metalness: 0.4, roughness: 0.5 })
  );
  cartridge.position.set(0, -0.018, tonearmLen + 0.022);
  tonearmAxis.add(cartridge);
  const stylus = new THREE.Mesh(new THREE.BoxGeometry(0.004, 0.012, 0.004), chromeMat);
  stylus.position.set(0, -0.03, tonearmLen + 0.03);
  tonearmAxis.add(stylus);
  // 控制區：兩顆旋鈕、33/45 轉速撥桿、電源指示燈（播放時亮紅燈）。
  const knobMat = new THREE.MeshStandardMaterial({ color: 0xd8dce2, metalness: 0.7, roughness: 0.3 });
  for (const kx of [-0.14, -0.09]) {
    const knob = new THREE.Mesh(new THREE.CylinderGeometry(0.013, 0.014, 0.014, 16), knobMat);
    knob.position.set(kx, 0.074, 0.19);
    turntable.add(knob);
    const tick = new THREE.Mesh(new THREE.BoxGeometry(0.003, 0.002, 0.012), blackMat);
    tick.position.set(kx, 0.082, 0.186);
    turntable.add(tick);
  }
  const slider = new THREE.Mesh(new THREE.BoxGeometry(0.05, 0.006, 0.014), blackMat);
  slider.position.set(0.0, 0.07, 0.19);
  turntable.add(slider);
  const sliderKnob = new THREE.Mesh(new THREE.BoxGeometry(0.014, 0.01, 0.016), chromeMat);
  sliderKnob.position.set(-0.012, 0.075, 0.19);
  turntable.add(sliderKnob);
  const ledMat = new THREE.MeshBasicMaterial({ color: 0x4a1414 });
  const led = new THREE.Mesh(new THREE.SphereGeometry(0.008, 12, 10), ledMat);
  led.position.set(0.23, 0.073, 0.19);
  led.name = 'vinylPowerLed';
  turntable.add(led);
  turntable.userData.led = led;
  // 半透明煙燻防塵蓋，鉸鏈在後緣，掀開立起。
  const lid = new THREE.Group();
  lid.name = 'vinylDustCover';
  lid.position.set(0.04, 0.066, -0.16);
  lid.rotation.x = -1.62;
  const lidMat = new THREE.MeshStandardMaterial({
    color: 0x3a4250,
    metalness: 0.15,
    roughness: 0.12,
    transparent: true,
    opacity: 0.34,
    depthWrite: false,
    side: THREE.DoubleSide
  });
  const lidTop = new THREE.Mesh(new THREE.BoxGeometry(0.47, 0.004, 0.32), lidMat);
  lidTop.position.set(0, 0, 0.16);
  lid.add(lidTop);
  const lidFront = new THREE.Mesh(new THREE.BoxGeometry(0.47, 0.07, 0.004), lidMat);
  lidFront.position.set(0, -0.035, 0.32);
  lid.add(lidFront);
  for (const sx of [-0.235, 0.235]) {
    const lidSide = new THREE.Mesh(new THREE.BoxGeometry(0.004, 0.07, 0.32), lidMat);
    lidSide.position.set(sx, -0.035, 0.16);
    lid.add(lidSide);
  }
  for (const hx of [-0.17, 0.17]) {
    const hinge = new THREE.Mesh(new THREE.CylinderGeometry(0.008, 0.008, 0.04, 10), chromeMat);
    hinge.rotation.z = Math.PI / 2;
    hinge.position.set(hx, 0, 0);
    lid.add(hinge);
  }
  turntable.add(lid);
  // 點唱片機（含周圍一圈）切換背景音樂：加一個看不見的大 hit box，手機好點。
  turntable.userData.pickRole = 'vinyl';
  const vinylPick = new THREE.Mesh(
    new THREE.BoxGeometry(0.62, 0.3, 0.5),
    new THREE.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false })
  );
  vinylPick.position.set(0.04, 0.12, 0.02);
  vinylPick.userData.pickRole = 'vinyl';
  vinylPick.name = 'vinylPick';
  turntable.add(vinylPick);
  // 閒置時：唱盤外圈有一圈會呼吸的暖光，上方再飄一個 ♪ 小圖示，提示「這個可以點」。
  const vinylHint = new THREE.Mesh(
    new THREE.RingGeometry(0.19, 0.225, 48),
    new THREE.MeshBasicMaterial({
      color: 0xffc27a,
      transparent: true,
      opacity: 0.3,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      side: THREE.DoubleSide
    })
  );
  vinylHint.rotation.x = -Math.PI / 2;
  vinylHint.position.set(0, 0.092, 0);
  vinylHint.name = 'vinylTapHint';
  turntable.add(vinylHint);
  const noteHint = new THREE.Sprite(
    new THREE.SpriteMaterial({
      map: makeNoteHintTexture(),
      transparent: true,
      depthWrite: false,
      opacity: 0.9
    })
  );
  noteHint.scale.set(0.2, 0.2, 1);
  noteHint.position.set(0.04, 0.34, 0.0);
  noteHint.name = 'vinylNoteHint';
  turntable.add(noteHint);
  vinylHint.userData.noteSprite = noteHint;
  root.add(turntable);

  // 窗邊櫃上的小檯燈已移除（燈太多，#911）。

  const noteMat = new THREE.MeshBasicMaterial({
    color: 0xe8d8b0,
    transparent: true,
    opacity: 0.42,
    depthWrite: false
  });
  const notes = [];
  for (let ni = 0; ni < 3; ni++) {
    const note = new THREE.Mesh(new THREE.PlaneGeometry(0.035, 0.05), noteMat.clone());
    note.position.set(sbX + ni * 0.07, ttY + 0.14 + ni * 0.05, sbZ + 0.22);
    note.name = 'vinylNote';
    note.visible = false;
    root.add(note);
    notes.push(note);
  }

  return {
    vinylDisc: platter,
    vinylArm,
    vinylHint,
    vinylTurntable: turntable,
    vinylNotes: notes,
    sideboardMaxX: sbX + 0.32 * sbScale,
    handheldClearX: 0.51
  };
}

/**
 * 唱盤／音符／唱針臂：只在音樂播放時動（點唱片機開始）。
 * 減少動態時唱盤不轉、音符不飄，但唱針臂仍會放上／抬起，讓使用者看得出狀態。
 */
export function tickVinylSpin(platter, notes, playing, reducedMotion, elapsed, dt, arm, hint) {
  const spin = vinylPlaybackSpin(playing, reducedMotion);
  if (platter) {
    platter.rotation.y += spin ? dt * 1.15 : 0;
  }
  if (arm) {
    const target = vinylArmTarget(playing);
    const k = reducedMotion ? 1 : Math.min(1, dt * 5);
    arm.rotation.y += (target - arm.rotation.y) * k;
  }
  if (hint) {
    hint.visible = !playing;
    const pulse = reducedMotion ? 0.5 : (Math.sin(elapsed * 2.4) + 1) / 2;
    if (!playing) {
      hint.material.opacity = reducedMotion ? 0.5 : 0.28 + pulse * 0.45;
    }
    const sprite = hint.userData && hint.userData.noteSprite;
    if (sprite) {
      sprite.visible = !playing;
      if (!playing) {
        sprite.material.opacity = 0.65 + pulse * 0.35;
        sprite.position.y = 0.34 + (reducedMotion ? 0 : Math.sin(elapsed * 2.4) * 0.012);
      }
    }
  }
  const tt = platter && platter.parent;
  const led = tt && tt.userData && tt.userData.led;
  if (led) {
    led.material.color.setHex(playing ? 0xff3a2a : 0x4a1414);
  }
  const showNotes = spin;
  if (notes) {
    for (let i = 0; i < notes.length; i++) {
      const n = notes[i];
      n.visible = showNotes;
      if (showNotes) {
        n.position.y = 0.4 + i * 0.05 + Math.sin(elapsed * 1.6 + i) * 0.025;
        n.material.opacity = 0.28 + ((Math.sin(elapsed * 2.2 + i) + 1) / 2) * 0.18;
      }
    }
  }
}
