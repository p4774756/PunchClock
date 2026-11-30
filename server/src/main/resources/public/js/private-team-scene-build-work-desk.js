import * as THREE from './vendor/three.module.min.js';
import { SECRETARY_WORK_POSITION, SECRETARY_WORK_ROOT_Y, SECRETARY_WORK_SCALE } from './private-team-scene-lounge.js';

/**
 * OKI-1056：秘書「工作中」用的實體辦公桌＋螢幕。
 *
 * #1036 把工作位置從舊浴缸搬到後窗前的乾燥地板時，只搬了人和椅子；
 * 舊浴缸時代的「桌子」其實是浮在水面的鍵盤托盤（#913 起隱藏），螢幕是房間左前方的全息面板，
 * 所以搬家後她變成對著空氣打字。這裡在她面前（立繪朝左，也就是 -x）補一張桌子和一台螢幕。
 *
 * 立繪（624×768）裡的鍵盤底緣約在第 584 列、左右在第 51–200 欄；
 * 桌面高度與右緣都由這些像素換算成世界座標，讓畫裡的鍵盤剛好擱在桌面上。
 */
const SPRITE_H = 1.42;
const SPRITE_PX = { w: 624, h: 768 };
const SPRITE_BASE_LOCAL = 0.02;
const KEYBOARD_BOTTOM_PX = 584;
const KEYBOARD_RIGHT_PX = 200;

/** 立繪像素 → 世界座標（工作姿勢，secretaryRoot 不旋轉）。 */
export function secretaryWorkSpriteToWorld(px, py) {
  const s = SECRETARY_WORK_SCALE;
  const wLocal = SPRITE_H * (SPRITE_PX.w / SPRITE_PX.h);
  const xLocal = -wLocal / 2 + (px / SPRITE_PX.w) * wLocal;
  const yLocal = SPRITE_BASE_LOCAL + ((SPRITE_PX.h - py) / SPRITE_PX.h) * SPRITE_H;
  return {
    x: SECRETARY_WORK_POSITION.x + xLocal * s,
    y: SECRETARY_WORK_ROOT_Y + yLocal * s
  };
}

const kb = secretaryWorkSpriteToWorld(KEYBOARD_RIGHT_PX, KEYBOARD_BOTTOM_PX);
/** 桌面右緣落在她手腕下方一點，左邊往牆那側延伸。 */
const DESK_X1 = Math.round((kb.x + 0.02) * 1000) / 1000;
const DESK_W = 0.6;
export const SECRETARY_WORK_DESK = Object.freeze({
  cx: Math.round((DESK_X1 - DESK_W / 2) * 1000) / 1000,
  cz: SECRETARY_WORK_POSITION.z - 0.02,
  w: DESK_W,
  d: 0.38,
  /** 比畫裡鍵盤底緣再低 1 公分，鍵盤不會被桌面吃掉。 */
  topY: Math.round((kb.y - 0.01) * 1000) / 1000,
  thick: 0.03
});

/** 螢幕放桌子左後方，正面朝她（+x）並稍微轉向鏡頭。 */
export const SECRETARY_WORK_MONITOR = Object.freeze({
  x: SECRETARY_WORK_DESK.cx - SECRETARY_WORK_DESK.w / 2 + 0.16,
  z: SECRETARY_WORK_DESK.cz - 0.06,
  yaw: 1.0,
  w: 0.4,
  h: 0.25,
  standH: 0.15
});

/** 淨空檢查用的桌子外接矩形。 */
export function secretaryWorkDeskFootprint() {
  return {
    cx: SECRETARY_WORK_DESK.cx,
    cz: SECRETARY_WORK_DESK.cz,
    hw: SECRETARY_WORK_DESK.w / 2,
    hd: SECRETARY_WORK_DESK.d / 2
  };
}

function screenTexture(doc) {
  const d = doc || (typeof document !== 'undefined' ? document : null);
  if (!d || typeof d.createElement !== 'function') return null;
  const c = d.createElement('canvas');
  c.width = 256;
  c.height = 160;
  const g = c.getContext && c.getContext('2d');
  if (!g) return null;
  const grad = g.createLinearGradient(0, 0, 0, c.height);
  grad.addColorStop(0, '#13233f');
  grad.addColorStop(1, '#0b1528');
  g.fillStyle = grad;
  g.fillRect(0, 0, c.width, c.height);
  g.fillStyle = '#1d3358';
  g.fillRect(0, 0, c.width, 16);
  ['#ff6b6b', '#ffd166', '#06d6a0'].forEach((col, i) => {
    g.fillStyle = col;
    g.beginPath();
    g.arc(10 + i * 12, 8, 3.2, 0, Math.PI * 2);
    g.fill();
  });
  const palette = ['#7fd1ff', '#c3a6ff', '#9be89b', '#ffd38a', '#e6edf7'];
  let y = 28;
  for (let i = 0; i < 11; i++) {
    const indent = [0, 1, 2, 2, 1, 2, 3, 2, 1, 0, 1][i] * 14;
    let x = 12 + indent;
    const parts = 1 + ((i * 7) % 3);
    for (let p = 0; p < parts; p++) {
      const w = 18 + ((i * 13 + p * 29) % 46);
      g.fillStyle = palette[(i + p * 2) % palette.length];
      g.fillRect(x, y, w, 5);
      x += w + 6;
    }
    y += 11;
  }
  g.fillStyle = '#e6edf7';
  g.fillRect(12 + 14, y - 11 + 7, 2, 7);
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/**
 * 掛上工作桌（一直都在，沙發待命時桌子留著，椅子另外停在旁邊）。
 * @param {{ root: THREE.Object3D, deskTex?: THREE.Texture, doc?: Document }} ctx
 */
export function buildSecretaryWorkDesk(ctx) {
  const { root, deskTex, doc } = ctx;
  const D = SECRETARY_WORK_DESK;
  const group = new THREE.Group();
  group.name = 'secretaryWorkDesk';
  group.position.set(D.cx, 0, D.cz);

  const topMat = new THREE.MeshLambertMaterial({ map: deskTex || null, color: 0xc49a5c });
  const top = new THREE.Mesh(new THREE.BoxGeometry(D.w, D.thick, D.d), topMat);
  top.position.y = D.topY - D.thick / 2;
  top.name = 'secretaryWorkDeskTop';
  group.add(top);

  const metalMat = new THREE.MeshLambertMaterial({ color: 0x2a2f38 });
  const legH = D.topY - D.thick;
  const legGeo = new THREE.BoxGeometry(0.03, legH, 0.03);
  const lx = D.w / 2 - 0.04;
  const lz = D.d / 2 - 0.04;
  [[-lx, -lz], [lx, -lz], [-lx, lz], [lx, lz]].forEach(([x, z], i) => {
    const leg = new THREE.Mesh(legGeo, metalMat);
    leg.position.set(x, legH / 2, z);
    leg.name = 'secretaryWorkDeskLeg' + i;
    group.add(leg);
  });
  // 後側橫桿，從俯視角看得出是桌子而不是一片板子。
  const bar = new THREE.Mesh(new THREE.BoxGeometry(D.w - 0.08, 0.025, 0.02), metalMat);
  bar.position.set(0, legH * 0.35, -lz);
  group.add(bar);

  const M = SECRETARY_WORK_MONITOR;
  const mon = new THREE.Group();
  mon.name = 'secretaryWorkMonitor';
  mon.position.set(M.x - D.cx, D.topY, M.z - D.cz);
  mon.rotation.y = M.yaw;
  const foot = new THREE.Mesh(new THREE.BoxGeometry(0.14, 0.012, 0.09), metalMat);
  foot.position.y = 0.006;
  mon.add(foot);
  const neck = new THREE.Mesh(new THREE.BoxGeometry(0.03, M.standH, 0.02), metalMat);
  neck.position.set(0, M.standH / 2, -0.025);
  mon.add(neck);
  const bezelMat = new THREE.MeshLambertMaterial({ color: 0x161a22 });
  const bezel = new THREE.Mesh(new THREE.BoxGeometry(M.w + 0.024, M.h + 0.024, 0.022), bezelMat);
  bezel.position.set(0, M.standH + M.h / 2, -0.02);
  mon.add(bezel);
  const screenTex = screenTexture(doc);
  const screenMat = new THREE.MeshBasicMaterial({ map: screenTex, color: screenTex ? 0xffffff : 0x1a3a66, toneMapped: false });
  const screen = new THREE.Mesh(new THREE.PlaneGeometry(M.w, M.h), screenMat);
  screen.position.set(0, M.standH + M.h / 2, -0.0085);
  screen.name = 'secretaryWorkMonitorScreen';
  mon.add(screen);
  group.add(mon);

  // 桌上一個馬克杯，讓桌面不會空蕩蕩。
  const mug = new THREE.Mesh(
    new THREE.CylinderGeometry(0.026, 0.024, 0.06, 12),
    new THREE.MeshLambertMaterial({ color: 0xf3ede2 })
  );
  mug.position.set(D.w / 2 - 0.22, D.topY + 0.03, -D.d / 2 + 0.08);
  mug.name = 'secretaryWorkMug';
  group.add(mug);

  root.add(group);
  return { group, screenMat };
}
