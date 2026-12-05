import * as THREE from './vendor/three.module.min.js';
import { FLOOR_SIZE, FLOOR_HALF, WALL_THICK, addLowPolyPlant, lampGlowTexture } from './private-team-scene-room.js';
import { buildOfficePortal, FLOOR2_PORTAL_POSITION, PORTAL_ROLE_2F } from './private-team-scene-portal.js';
import { shouldPrebuildFloor2, waitForPaint } from './private-team-transition.js';
import { studioPaletteFor } from './meridian-theme.js';

/** 第一次上二樓才動態載入的模組（#873：用相對路徑，走已版本化的 /js/v-…/）。 */
export const FLOOR2_LAZY_MODULES = [
  './private-team-2f-girl.js',
  './private-team-2f-acupoints.js',
  './private-team-2f-flow.js',
  './private-team-2f-regions.js',
  './private-team-2f-filter.js',
  './private-team-2f-swim.js',
  './private-team-2f-neijing-ui.js',
  './private-team-2f-neijing.js',
  './private-team-2f-ziwu-clock.js',
  './private-team-2f-skin-bvh.js',
  './vendor/GLTFLoader.js',
  './vendor/BufferGeometryUtils.js'
];

const FLOOR2_ASSET_URLS = [
  '/assets/private-team/2f/meridian-mh-v1.glb'
];
for (let i = 0; i < 6; i++) {
  const n = i < 10 ? '0' + i : String(i);
  FLOOR2_ASSET_URLS.push('/assets/private-team/2f/meridian-mh-v1/t' + n + '.webp');
}

/**
 * #1106：只把二樓模組、GLB、外連貼圖、泳裝遮罩放進 HTTP 快取，不 parse、不掛模型。
 * 可在一樓首屏之後立刻跑，不跟水族箱預建搶主執行緒。
 */
export function prefetchFloor2Network(win) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : null);
  const jobs = [];
  if (w && typeof w.fetch === 'function') {
    const base = import.meta.url;
    for (let i = 0; i < FLOOR2_LAZY_MODULES.length; i++) {
      jobs.push(w.fetch(new URL(FLOOR2_LAZY_MODULES[i], base), { cache: 'force-cache' }).catch(() => null));
    }
    for (let i = 0; i < FLOOR2_ASSET_URLS.length; i++) {
      jobs.push(w.fetch(FLOOR2_ASSET_URLS[i], { cache: 'force-cache' }).catch(() => null));
    }
  }
  return jobs.length ? Promise.all(jobs) : Promise.resolve([]);
}

/**
 * OKI-236：二樓（經絡模特的房間）。概念圖 C：奶油色牆、淺木地板、後牆整片落地窗、一張草蓆、一盆植物。
 * 疊在一樓牆頂上方；一樓前左角有旋轉梯接上來。日夜跟著網站時段，不加任何即時光源（手機效能）。
 */
export const FLOOR2_SLAB_BOTTOM_Y = 2.44;
export const FLOOR2_BASE_Y = 2.56;
export const FLOOR2_WALL_H = 2.1;
/** 樓梯開口：一樓前左角（x、z 範圍，世界座標）。 */
export const FLOOR2_STAIR_HOLE = { x0: -FLOOR_HALF, x1: -0.98, z0: 0.98, z1: FLOOR_HALF };
export const FLOOR2_STAIR_CENTER = { x: -1.39, z: 1.39 };
export const FLOOR2_CAMERA_MOVE_MS = 900;
/** 二樓鏡頭距離倍率（模特和穴位要看得清楚）。 */
export const FLOOR2_ZOOM_MUL = 0.62;
/** 二樓落地窗（後牆，房間座標）：接近地板到天花板，佔後牆大部分寬度。 */
export const FLOOR2_WINDOW = { x0: -1.46, x1: 1.46, y0: 0.06, y1: 2.04 };
/** 細深色窗櫺，與一樓框色相同，日夜都不再改色。 */
export const FLOOR2_WINDOW_FRAME = 0x141c28;
export const FLOOR2_PLANT = { x: 1.42, z: -1.38 };
export const FLOOR2_GIRL_ANCHOR = { x: 0.05, y: 0.006, z: 0.22 };

export function floor2PeriodIsNight(period) {
  return period === 'night';
}

/** 手機直式、或短橫式（高度不夠）用收合 HUD，桌面維持完整面板。 */
export function floor2UsesCompactHud(width, height) {
  const w = Number(width);
  const h = Number(height);
  if (!(w > 0) || !(h > 0)) return false;
  if (w < 640 && h > w) return true;
  if (h <= 500 && w > h && w < 1100) return true;
  return false;
}

/** 收合視窗略為拉遠，避免左上 HUD 擋住臉。 */
export function floor2DefaultZoomMul(width, height) {
  return floor2UsesCompactHud(width, height) ? 0.78 : FLOOR2_ZOOM_MUL;
}

/** 鏡頭目標：一樓 0.92，二樓抬到二樓地板＋模特胸口高度；收合視窗再略為上抬。 */
export function floor2CameraLookY(floor, baseY, width, height) {
  const b = Number.isFinite(baseY) ? baseY : 0.92;
  if (floor !== 2) return b;
  const lift = floor2UsesCompactHud(width, height) ? 0.16 : 0;
  return FLOOR2_BASE_Y + 0.86 + lift;
}

/** 依區域穴位高度調整鏡頭目標與距離（模型座標 y，單位公尺）。 */
export function floor2RegionFrame(midY, span) {
  const mid = Number.isFinite(midY) ? midY : 0.86;
  const s = Number.isFinite(span) ? span : 1;
  let zoomMul = FLOOR2_ZOOM_MUL;
  if (s < 0.35) zoomMul = 0.4;
  else if (s < 0.7) zoomMul = 0.5;
  const lookY = FLOOR2_BASE_Y + Math.max(0.2, Math.min(1.65, mid));
  return { lookY, zoomMul };
}

export function floor2EaseInOut(t) {
  const x = Math.max(0, Math.min(1, t));
  return x < 0.5 ? 2 * x * x : 1 - Math.pow(-2 * x + 2, 2) / 2;
}

/** 二樓配色（白天照概念圖 C；晚上牆面調暗、窗外夜空、小燈暖光）。 */
export function floor2Palette(period) {
  if (floor2PeriodIsNight(period)) {
    return { wall: 0x8c8296, wallEmissive: 0x241f2e, floor: 0x8a6a4c, floorEmissive: 0x2a1e14, mat: 0x9a8662, matEmissive: 0x221a10, trim: 0xb9b0c4, lamp: true, sun: false };
  }
  if (period === 'sunset') {
    return { wall: 0xf3dcc2, wallEmissive: 0x4a3626, floor: 0xd9a878, floorEmissive: 0x3a2616, mat: 0xd6bb88, matEmissive: 0x34281a, trim: 0xffffff, lamp: true, sun: true };
  }
  return { wall: 0xf4ead8, wallEmissive: 0x5a5244, floor: 0xdcae7c, floorEmissive: 0x45321e, mat: 0xd8c08e, matEmissive: 0x40321c, trim: 0xffffff, lamp: false, sun: true };
}

function canvasTex(w, h, draw) {
  const c = document.createElement('canvas');
  c.width = w;
  c.height = h;
  draw(c.getContext('2d'), w, h);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  return t;
}

function woodFloorTexture() {
  const t = canvasTex(512, 512, (g, w, h) => {
    g.fillStyle = '#e2b886';
    g.fillRect(0, 0, w, h);
    const rows = 8;
    for (let r = 0; r < rows; r++) {
      const y = (r * h) / rows;
      const shift = (r % 2) * 160;
      for (let x = -shift; x < w; x += 320) {
        const tone = 200 + ((r * 37 + x) % 30);
        g.fillStyle = `rgb(${tone + 22},${tone - 18},${tone - 70})`;
        g.fillRect(x + 2, y + 2, 316, h / rows - 4);
      }
      g.fillStyle = 'rgba(120,80,40,0.35)';
      g.fillRect(0, y, w, 2);
    }
    g.globalAlpha = 0.08;
    for (let i = 0; i < 260; i++) {
      g.fillStyle = i % 2 ? '#7a4a20' : '#fff2d8';
      g.fillRect(Math.random() * w, Math.random() * h, 40 + Math.random() * 90, 1);
    }
  });
  t.wrapS = t.wrapT = THREE.RepeatWrapping;
  t.repeat.set(2.2, 2.2);
  return t;
}

function strawMatTexture() {
  return canvasTex(256, 320, (g, w, h) => {
    g.fillStyle = '#d9c089';
    g.fillRect(0, 0, w, h);
    for (let y = 0; y < h; y += 4) {
      g.fillStyle = y % 8 ? 'rgba(150,120,60,0.22)' : 'rgba(255,240,200,0.25)';
      g.fillRect(0, y, w, 2);
    }
    g.strokeStyle = '#7d6a3e';
    g.lineWidth = 10;
    g.strokeRect(5, 5, w - 10, h - 10);
  });
}

/**
 * 窗外靜態貼圖（建置時畫一次，之後只在切日夜時換 map，tick 絕不重畫或重傳）。
 * 白天藍天白雲；晚上深藍夜空＋星星＋彎月，底部淡淡的城市光暈。
 */
function skyTexture(night) {
  return canvasTex(512, 512, (g, w, h) => {
    const grd = g.createLinearGradient(0, 0, 0, h);
    if (night) {
      grd.addColorStop(0, '#070e24');
      grd.addColorStop(0.42, '#0b1636');
      grd.addColorStop(0.7, '#1a2a55');
      grd.addColorStop(0.86, '#3a2a48');
      grd.addColorStop(1, '#5a3a38');
    } else {
      grd.addColorStop(0, '#4a9ae8');
      grd.addColorStop(0.55, '#87c6f4');
      grd.addColorStop(0.82, '#c5e4fb');
      grd.addColorStop(1, '#d8e8f0');
    }
    g.fillStyle = grd;
    g.fillRect(0, 0, w, h);
    if (night) {
      let s = 7;
      const rnd = () => ((s = (s * 9301 + 49297) % 233280) / 233280);
      for (let i = 0; i < 140; i++) {
        const r = rnd() < 0.12 ? 1.8 : 0.9;
        g.fillStyle = `rgba(255,255,240,${0.45 + rnd() * 0.55})`;
        g.beginPath();
        g.arc(rnd() * w, rnd() * h * 0.78, r, 0, Math.PI * 2);
        g.fill();
      }
      // 彎月（靜態，不每幀重畫）
      g.fillStyle = '#fff6d6';
      g.beginPath();
      g.arc(w * 0.72, h * 0.22, 22, 0, Math.PI * 2);
      g.fill();
      g.fillStyle = '#0d1a3c';
      g.beginPath();
      g.arc(w * 0.72 + 9, h * 0.22 - 6, 19, 0, Math.PI * 2);
      g.fill();
      // 底部淡城市光暈＋遠方輪廓（靜態）
      const glow = g.createLinearGradient(0, h * 0.78, 0, h);
      glow.addColorStop(0, 'rgba(90,55,50,0)');
      glow.addColorStop(0.45, 'rgba(255,170,90,0.16)');
      glow.addColorStop(1, 'rgba(255,150,80,0.32)');
      g.fillStyle = glow;
      g.fillRect(0, h * 0.78, w, h * 0.22);
      g.fillStyle = 'rgba(6,8,16,0.78)';
      const sil = [0.04, 0.1, 0.16, 0.2, 0.18, 0.28, 0.14, 0.22, 0.12, 0.3, 0.2, 0.15, 0.26, 0.11, 0.17, 0.08];
      const baseY = h * 0.93;
      const span = w / sil.length;
      g.beginPath();
      g.moveTo(0, h);
      sil.forEach((hh, i) => {
        const x = i * span;
        g.lineTo(x, baseY - hh * h * 0.16);
        g.lineTo(x + span * 0.85, baseY - hh * h * 0.16);
      });
      g.lineTo(w, h);
      g.closePath();
      g.fill();
      for (let i = 0; i < 28; i++) {
        g.fillStyle = `rgba(255,210,140,${0.18 + rnd() * 0.4})`;
        g.fillRect(rnd() * w, baseY - rnd() * h * 0.1, 1.6, 1.6);
      }
    } else {
      g.fillStyle = 'rgba(255,255,255,0.92)';
      const cloud = (cx, cy, k) => {
        for (const [dx, dy, r] of [[0, 0, 28], [24, -8, 24], [48, 0, 22], [20, 8, 20], [-20, 6, 18]]) {
          g.beginPath();
          g.arc(cx + dx * k, cy + dy * k, r * k, 0, Math.PI * 2);
          g.fill();
        }
      };
      cloud(90, 110, 1.05);
      cloud(300, 180, 1.25);
      cloud(180, 300, 0.85);
    }
  });
}

function radialGlowTexture(inner, outer) {
  return canvasTex(128, 128, (g, w, h) => {
    const grd = g.createRadialGradient(w / 2, h / 2, 0, w / 2, h / 2, w / 2);
    grd.addColorStop(0, inner);
    grd.addColorStop(1, outer);
    g.fillStyle = grd;
    g.fillRect(0, 0, w, h);
  });
}

/** 一樓前左角到二樓地板的旋轉梯（世界座標，加到一樓 root）。 */
function buildSpiralStair(root, mats) {
  const g = new THREE.Group();
  g.name = 'floor2SpiralStair';
  const { x, z } = FLOOR2_STAIR_CENTER;
  g.position.set(x, 0, z);
  const steps = 15;
  const rise = FLOOR2_BASE_Y / (steps + 1);
  const pole = new THREE.Mesh(new THREE.CylinderGeometry(0.035, 0.035, FLOOR2_BASE_Y + 0.9, 10), mats.metal);
  pole.position.y = (FLOOR2_BASE_Y + 0.9) / 2;
  g.add(pole);
  const stepGeo = new THREE.BoxGeometry(0.33, 0.045, 0.15);
  stepGeo.translate(0.2, 0, 0);
  // 從前方（靠鏡頭）起步，繞一圈多一點到二樓開口的內側。
  const a0 = Math.PI * 0.5;
  const sweep = Math.PI * 1.75;
  const railPts = [];
  for (let i = 0; i < steps; i++) {
    const a = a0 - (sweep * i) / (steps - 1);
    const s = new THREE.Mesh(stepGeo, mats.step);
    s.position.y = rise * (i + 1);
    s.rotation.y = a;
    g.add(s);
    railPts.push(new THREE.Vector3(Math.cos(a) * 0.36, rise * (i + 1) + 0.62, -Math.sin(a) * 0.36));
  }
  const rail = new THREE.Mesh(
    new THREE.TubeGeometry(new THREE.CatmullRomCurve3(railPts), 60, 0.012, 6, false),
    mats.metal
  );
  g.add(rail);
  for (let i = 0; i < steps; i += 2) {
    const p = railPts[i];
    const post = new THREE.Mesh(new THREE.CylinderGeometry(0.007, 0.007, 0.62, 5), mats.metal);
    post.position.set(p.x, p.y - 0.31, p.z);
    g.add(post);
  }
  g.traverse((o) => {
    if (o.isMesh) o.userData.pickRole = '2f:stairs';
  });
  root.add(g);
  return g;
}

/** 二樓地板。獨立分享頁不挖樓梯口、不建欄杆，避免往下看到空的一樓。 */
function buildSlab(group, mats, standalone) {
  const h = FLOOR2_STAIR_HOLE;
  const t = FLOOR2_BASE_Y - FLOOR2_SLAB_BOTTOM_Y;
  const y = -t / 2;
  // 上表面用木地板貼圖，側邊用較深的木色。
  const slabMats = [mats.slabEdge, mats.slabEdge, mats.floor, mats.slabEdge, mats.slabEdge, mats.slabEdge];
  if (standalone) {
    const solid = new THREE.Mesh(new THREE.BoxGeometry(FLOOR_SIZE, t, FLOOR_SIZE), slabMats);
    solid.position.set(0, y, 0);
    solid.name = 'floor2SlabSolid';
    group.add(solid);
    return null;
  }
  const piece = (x0, x1, z0, z1, mat) => {
    const m = new THREE.Mesh(new THREE.BoxGeometry(x1 - x0, t, z1 - z0), mat);
    m.position.set((x0 + x1) / 2, y, (z0 + z1) / 2);
    group.add(m);
    return m;
  };
  piece(-FLOOR_HALF, FLOOR_HALF, -FLOOR_HALF, h.z0, slabMats);
  piece(h.x1, FLOOR_HALF, h.z0, FLOOR_HALF, slabMats);
  // 欄杆：沿開口兩條內緣。點欄杆也要能下樓（與旋轉梯同一個 pickRole）。
  const rails = new THREE.Group();
  rails.name = 'floor2StairRails';
  const railY = 0.78;
  const addRail = (x0, z0, x1, z1) => {
    const len = Math.hypot(x1 - x0, z1 - z0);
    const top = new THREE.Mesh(new THREE.BoxGeometry(len, 0.04, 0.05), mats.rail);
    top.position.set((x0 + x1) / 2, railY, (z0 + z1) / 2);
    top.rotation.y = -Math.atan2(z1 - z0, x1 - x0);
    rails.add(top);
    const n = Math.max(2, Math.round(len / 0.16));
    for (let i = 0; i <= n; i++) {
      const p = new THREE.Mesh(new THREE.BoxGeometry(0.025, railY, 0.025), mats.rail);
      p.position.set(x0 + ((x1 - x0) * i) / n, railY / 2, z0 + ((z1 - z0) * i) / n);
      rails.add(p);
    }
  };
  addRail(h.x0 + 0.02, h.z0, h.x1, h.z0);
  addRail(h.x1, h.z0, h.x1, h.z1 - 0.06);
  rails.traverse((o) => {
    if (o.isMesh) o.userData.pickRole = '2f:stairs';
  });
  group.add(rails);
  return rails;
}

function buildWalls2f(group, mats, skyMat) {
  const backZ = -FLOOR_HALF;
  const leftX = -FLOOR_HALF;
  const H = FLOOR2_WALL_H;
  const w = FLOOR2_WINDOW;
  const slab = (sx, sy, cx, cy) => {
    const m = new THREE.Mesh(new THREE.BoxGeometry(sx, sy, WALL_THICK), mats.wall);
    m.position.set(cx, cy, backZ - WALL_THICK / 2);
    group.add(m);
  };
  slab(w.x0 + FLOOR_HALF, H, (w.x0 - FLOOR_HALF) / 2, H / 2);
  slab(FLOOR_HALF - w.x1, H, (w.x1 + FLOOR_HALF) / 2, H / 2);
  slab(w.x1 - w.x0, w.y0, (w.x0 + w.x1) / 2, w.y0 / 2);
  slab(w.x1 - w.x0, H - w.y1, (w.x0 + w.x1) / 2, (w.y1 + H) / 2);
  const left = new THREE.Mesh(new THREE.BoxGeometry(WALL_THICK, H, FLOOR_SIZE + WALL_THICK), mats.wall);
  left.position.set(leftX - WALL_THICK / 2, H / 2, -WALL_THICK / 2);
  group.add(left);
  // 踢腳板：只留在實牆段，不要橫過落地窗玻璃。
  const addBaseX = (x0, x1) => {
    const len = x1 - x0;
    if (len < 0.04) return;
    const b = new THREE.Mesh(new THREE.BoxGeometry(len, 0.07, 0.02), mats.trim);
    b.position.set((x0 + x1) / 2, 0.035, backZ + 0.01);
    group.add(b);
  };
  addBaseX(-FLOOR_HALF, w.x0);
  addBaseX(w.x1, FLOOR_HALF);
  const base2 = new THREE.Mesh(new THREE.BoxGeometry(0.02, 0.07, FLOOR_SIZE), mats.trim);
  base2.position.set(leftX + 0.01, 0.035, 0);
  group.add(base2);
  // 窗：靜態天空貼圖＋細深色窗櫺（三開兩橫，靠近一樓落地窗）。
  const ww = w.x1 - w.x0;
  const wh = w.y1 - w.y0;
  const cx = (w.x0 + w.x1) / 2;
  const cy = (w.y0 + w.y1) / 2;
  const sky = new THREE.Mesh(new THREE.PlaneGeometry(ww, wh), skyMat);
  sky.position.set(cx, cy, backZ - WALL_THICK * 0.6);
  sky.name = 'floor2WindowSky';
  group.add(sky);
  const glass = new THREE.Mesh(
    new THREE.PlaneGeometry(ww, wh),
    new THREE.MeshLambertMaterial({
      color: 0x6e88c8,
      emissive: 0x243878,
      emissiveIntensity: 0.22,
      transparent: true,
      opacity: 0.08,
      depthWrite: false
    })
  );
  glass.position.set(cx, cy, backZ + 0.012);
  glass.name = 'floor2WindowGlass';
  group.add(glass);
  const outer = 0.042;
  const bar = 0.032;
  const frameZ = backZ + 0.02;
  const frame = (sx, sy, fx, fy, thick = 0.05) => {
    const m = new THREE.Mesh(new THREE.BoxGeometry(sx, sy, thick), mats.frame);
    m.position.set(fx, fy, frameZ);
    m.name = 'floor2WindowMullion';
    group.add(m);
  };
  frame(ww + outer * 2, outer, cx, w.y0 - outer / 2);
  frame(ww + outer * 2, outer, cx, w.y1 + outer / 2);
  frame(outer, wh + outer * 2, w.x0 - outer / 2, cy);
  frame(outer, wh + outer * 2, w.x1 + outer / 2, cy);
  const paneW = ww / 3;
  frame(bar, wh, w.x0 + paneW, cy);
  frame(bar, wh, w.x0 + paneW * 2, cy);
  frame(ww, bar, cx, cy);
  const threshold = new THREE.Mesh(new THREE.BoxGeometry(ww + outer * 2, 0.03, 0.08), mats.frame);
  threshold.position.set(cx, 0.015, backZ + 0.04);
  threshold.name = 'floor2WindowThreshold';
  group.add(threshold);
}


/**
 * 獨立 /meridian 用的攝影棚：沒有房間，只有一個發光圓形平台、柔和影子與三點打光。
 * 回傳 setElevation(elev)：鏡頭仰角低於地平線時平台淡出，從腳底往上看不被擋住。
 */
function buildStudio(group) {
  const studio = new THREE.Group();
  studio.name = 'meridianStudio';
  const classic = studioPaletteFor('classic');
  const platMat = new THREE.MeshStandardMaterial({ color: classic.plat, roughness: 0.55, metalness: 0.15, emissive: classic.platEmissive, emissiveIntensity: 0.7, transparent: true });
  const platform = new THREE.Mesh(new THREE.CylinderGeometry(0.86, 0.9, 0.05, 72), platMat);
  platform.position.y = -0.025;
  studio.add(platform);
  const rimMat = new THREE.MeshBasicMaterial({ color: classic.rim, transparent: true, opacity: 0.9 });
  const rim = new THREE.Mesh(new THREE.TorusGeometry(0.875, 0.011, 8, 96), rimMat);
  rim.rotation.x = Math.PI / 2;
  rim.position.y = 0.002;
  studio.add(rim);
  const glowMat = new THREE.MeshBasicMaterial({ map: radialGlowTexture(classic.glowInner, classic.glowOuter), transparent: true, depthWrite: false, blending: THREE.AdditiveBlending });
  const glow = new THREE.Mesh(new THREE.PlaneGeometry(3.4, 3.4), glowMat);
  glow.rotation.x = -Math.PI / 2;
  glow.position.y = -0.004;
  studio.add(glow);
  const shadowMat = new THREE.MeshBasicMaterial({ map: radialGlowTexture('rgba(0,0,0,0.6)', 'rgba(0,0,0,0)'), transparent: true, depthWrite: false });
  const shadow = new THREE.Mesh(new THREE.PlaneGeometry(0.95, 0.95), shadowMat);
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.set(0, 0.003, 0);
  studio.add(shadow);
  // 三點打光：主光（暖、右前上）、補光（冷、左前低）、輪廓光（藍白、後上）。
  const target = new THREE.Object3D();
  target.position.set(0, 0.9, 0);
  studio.add(target);
  const lightDefs = [[0xfff1dc, 1.15, [1.8, 2.8, 2.6]], [0xa8c4ff, 0.5, [-2.4, 1.0, 2.0]], [0xcfe0ff, 0.85, [-0.8, 2.6, -2.8]]];
  for (const [color, intensity, pos] of lightDefs) {
    const l = new THREE.DirectionalLight(color, intensity);
    l.position.set(pos[0], pos[1], pos[2]);
    l.target = target;
    studio.add(l);
  }
  group.add(studio);
  const fadeMats = [platMat, rimMat, glowMat, shadowMat];
  const baseOpacity = [1, 0.9, 1, 1];
  return {
    group: studio,
    setOpacity(k) {
      fadeMats.forEach((m, i) => { m.opacity = baseOpacity[i] * k; });
      studio.visible = k > 0.01;
    },
    setTheme(theme) {
      const pal = studioPaletteFor(theme);
      platMat.color.setHex(pal.plat);
      platMat.emissive.setHex(pal.platEmissive);
      rimMat.color.setHex(pal.rim);
      const prev = glowMat.map;
      glowMat.map = radialGlowTexture(pal.glowInner, pal.glowOuter);
      glowMat.needsUpdate = true;
      if (prev && prev !== glowMat.map && typeof prev.dispose === 'function') prev.dispose();
    }
  };
}

/**
 * 建二樓。ctx：{ root（一樓 root）, sceneState, camLook, applyCameraView, canvas, doc, win, clickables, opts }。
 * opts.standalone 為真時只建經絡研習室：不挖樓梯口、不建旋轉梯與超時空傳送門，並直接停在二樓。
 * 回傳的物件會掛在 sceneState.floor2，tick／時段／點擊都從那裡呼叫。
 */
export function isFloor2Standalone(opts) {
  return !!(opts && opts.standalone);
}

export function buildFloor2(ctx) {
  const { root, sceneState, camLook, camBase, applyCameraView, clickables } = ctx;
  const standalone = isFloor2Standalone(ctx && ctx.opts);
  const group = new THREE.Group();
  group.name = 'floor2';
  group.position.y = FLOOR2_BASE_Y;
  root.add(group);

  const floorTex = woodFloorTexture();
  const mats = {
    wall: new THREE.MeshLambertMaterial({ color: 0xf4ead8 }),
    trim: new THREE.MeshLambertMaterial({ color: 0xffffff }),
    frame: new THREE.MeshLambertMaterial({ color: FLOOR2_WINDOW_FRAME }),
    floor: new THREE.MeshLambertMaterial({ map: floorTex, color: 0xffffff }),
    slabEdge: new THREE.MeshLambertMaterial({ color: 0x8a6440 }),
    rail: new THREE.MeshLambertMaterial({ color: 0x9b6f45 }),
    step: new THREE.MeshLambertMaterial({ color: 0xa87a4c }),
    metal: new THREE.MeshLambertMaterial({ color: 0x3a3f4a }),
    mat: new THREE.MeshLambertMaterial({ map: strawMatTexture() })
  };
  const skyDay = skyTexture(false);
  const skyNight = skyTexture(true);
  const skyMat = new THREE.MeshBasicMaterial({ map: skyDay });

  const stairRails = standalone ? null : buildSlab(group, mats, standalone);
  if (!standalone) buildWalls2f(group, mats, skyMat);
  const studio = standalone ? buildStudio(group) : null;
  let stair = null;
  let floor2Portal = null;
  if (!standalone) {
    stair = buildSpiralStair(root, mats);
    clickables.push(stair);
    if (stairRails) clickables.push(stairRails);
    floor2Portal = buildOfficePortal({ root: group, pickRole: PORTAL_ROLE_2F, position: FLOOR2_PORTAL_POSITION });
    clickables.push(floor2Portal.group);
  }

  const mat = new THREE.Mesh(new THREE.PlaneGeometry(1.0, 1.25), mats.mat);
  mat.rotation.x = -Math.PI / 2;
  mat.position.set(0.05, 0.004, 0.25);
  if (!standalone) {
    group.add(mat);
    addLowPolyPlant(group, FLOOR2_PLANT.x, FLOOR2_PLANT.z);
  }

  // 白天：窗戶灑在地上的光斑（加法混色平面，不是光源）。
  const sunMat = new THREE.MeshBasicMaterial({ map: radialGlowTexture('rgba(255,244,214,0.9)', 'rgba(255,244,214,0)'), color: 0xfff1c8, transparent: true, opacity: 0.32, depthWrite: false, blending: THREE.AdditiveBlending });
  const sun = new THREE.Group();
  sun.name = 'floor2SunPatches';
  for (const [x, z, w, d] of [[-0.95, -0.85, 1.25, 1.4], [0.1, -0.7, 1.35, 1.5], [1.05, -0.82, 1.15, 1.3]]) {
    const p = new THREE.Mesh(new THREE.PlaneGeometry(w, d), sunMat);
    p.rotation.x = -Math.PI / 2;
    p.rotation.z = 0.35;
    p.position.set(x, 0.006, z);
    sun.add(p);
  }
  if (!standalone) group.add(sun);

  // 晚上：角落一盞紙燈（發光材質＋光暈貼圖＋地上暖光圈）。
  const lamp = new THREE.Group();
  lamp.name = 'floor2NightLamp';
  lamp.position.set(-1.35, 0, -1.3);
  const shadeMat = new THREE.MeshBasicMaterial({ color: 0xffe2a8 });
  const shade = new THREE.Mesh(new THREE.CylinderGeometry(0.13, 0.15, 0.36, 14), shadeMat);
  shade.position.y = 0.42;
  lamp.add(shade);
  const stand = new THREE.Mesh(new THREE.CylinderGeometry(0.015, 0.02, 0.26, 6), mats.metal);
  stand.position.y = 0.13;
  lamp.add(stand);
  const halo = new THREE.Sprite(new THREE.SpriteMaterial({ map: lampGlowTexture(), color: 0xffc778, transparent: true, opacity: 0.85, depthWrite: false, blending: THREE.AdditiveBlending }));
  halo.scale.set(1.1, 1.1, 1);
  halo.position.y = 0.45;
  lamp.add(halo);
  const pool = new THREE.Mesh(
    new THREE.PlaneGeometry(2.6, 2.6),
    new THREE.MeshBasicMaterial({ map: radialGlowTexture('rgba(255,190,110,0.55)', 'rgba(255,190,110,0)'), transparent: true, depthWrite: false, blending: THREE.AdditiveBlending })
  );
  pool.rotation.x = -Math.PI / 2;
  pool.position.set(0.5, 0.008, 0.5);
  lamp.add(pool);
  if (!standalone) group.add(lamp);

  // 經絡模特站位（模型與穴位由 private-team-2f-girl.js 第一次上樓才載入）。
  const girlAnchor = new THREE.Group();
  girlAnchor.name = 'floor2GirlAnchor';
  girlAnchor.position.set(FLOOR2_GIRL_ANCHOR.x, FLOOR2_GIRL_ANCHOR.y, FLOOR2_GIRL_ANCHOR.z);
  // #1299：獨立研習室的圓台在原點；模特站在圓台正中央（模型本身再以雙腳中點對齊 anchor 原點）。
  if (standalone) girlAnchor.position.set(0, 0, 0);
  // 面向預設鏡頭（右前方）一點。
  girlAnchor.rotation.y = 0.42;
  group.add(girlAnchor);

  let period = 'day';
  function applyPeriod(p) {
    period = p;
    const pal = floor2Palette(p);
    mats.wall.color.setHex(pal.wall);
    mats.wall.emissive.setHex(pal.wallEmissive);
    mats.floor.emissive.setHex(pal.floorEmissive);
    mats.floor.color.setHex(floor2PeriodIsNight(p) ? 0x9c8a78 : 0xffffff);
    mats.mat.color.setHex(pal.mat);
    mats.mat.emissive.setHex(pal.matEmissive);
    mats.trim.color.setHex(pal.trim);
    mats.trim.emissive.setHex(floor2PeriodIsNight(p) ? 0x1c1a24 : 0x3a3a3a);
    skyMat.map = floor2PeriodIsNight(p) ? skyNight : skyDay;
    skyMat.color.setHex(p === 'sunset' ? 0xffc9a0 : 0xffffff);
    skyMat.needsUpdate = true;
    sun.visible = pal.sun;
    sunMat.opacity = p === 'sunset' ? 0.16 : 0.26;
    lamp.visible = pal.lamp;
    if (api.girl && api.girl.applyPeriod) api.girl.applyPeriod(p);
  }

  const baseLookY = camLook.y;
  let floor = standalone ? 2 : 1;
  let move = null;
  const listeners = [];

  /** 鏡頭目標與機位一起平移，視角不變。 */
  function setLookY(y) {
    const dy = y - camLook.y;
    camLook.y = y;
    if (camBase) camBase.y += dy;
  }

  function viewSize() {
    const c = ctx.canvas;
    if (c && c.clientWidth > 0 && c.clientHeight > 0) return { w: c.clientWidth, h: c.clientHeight };
    const win = ctx.win;
    return { w: (win && win.innerWidth) || 0, h: (win && win.innerHeight) || 0 };
  }

  function floor2ViewLookY(f) {
    const { w, h } = viewSize();
    return floor2CameraLookY(f, baseLookY, w, h);
  }

  function floor2ViewZoomMul() {
    const { w, h } = viewSize();
    return floor2DefaultZoomMul(w, h);
  }

  function frameAcupoints(opts) {
    if (typeof ctx.frameAcupoints === 'function') {
      ctx.frameAcupoints(opts);
      return;
    }
    if (move || floor !== 2) return;
    if (!opts) {
      setLookY(floor2ViewLookY(2));
      sceneState.floorZoomMul = floor2ViewZoomMul();
      applyCameraView();
      return;
    }
    const framed = floor2RegionFrame(opts.midY, opts.span);
    setLookY(framed.lookY);
    sceneState.floorZoomMul = framed.zoomMul;
    applyCameraView();
  }

  function setFloor(next, now) {
    if (standalone) return 2;
    const f = next === 2 ? 2 : 1;
    if (f === floor && !move) return floor;
    const t0 = Number.isFinite(now) ? now : performance.now();
    const zFrom = Number.isFinite(sceneState.floorZoomMul) ? sceneState.floorZoomMul : 1;
    move = { from: camLook.y, to: floor2ViewLookY(f), zFrom, zTo: f === 2 ? floor2ViewZoomMul() : 1, start: t0 };
    // 在一樓時二樓整個藏起來（不然二樓地板會擋住一樓的剖面視角）；上樓時先顯示。
    if (f === 2) group.visible = true;
    if (sceneState.reducedMotion) {
      setLookY(move.to);
      sceneState.floorZoomMul = move.zTo;
      group.visible = f === 2;
      move = null;
      applyCameraView();
    }
    floor = f;
    sceneState.currentFloor = f;
    if (f === 2) {
      const pending = api.ensureGirl();
      api.ensureNeijing();
      const trans = sceneState.transition;
      if (pending && trans && !api.girl && typeof trans.wasShown === 'function' && !trans.wasShown('floor2') && typeof trans.cover === 'function') {
        trans.cover('floor2', async () => {
          if (typeof trans.setProgress === 'function') trans.setProgress(0.15);
          const girl = await pending;
          if (ctx && ctx.win) await waitForPaint(ctx.win, 1);
          if (typeof trans.setProgress === 'function') trans.setProgress(1);
          // #1132：模特掛上後即可關過場；經絡線與 shader 在背景補完，不擋操作。
          if (typeof sceneState.warmObject === 'function') {
            Promise.resolve(sceneState.warmObject(group)).catch(() => {});
          } else if (typeof sceneState.warmUp === 'function') {
            Promise.resolve(sceneState.warmUp()).catch(() => {});
          }
        }).catch(() => {});
      }
    } else {
      if (api.girl && api.girl.closeCard) api.girl.closeCard();
      if (api.neijing && api.neijing.setActive) api.neijing.setActive(false);
    }
    if (api.girl) api.girl.setActive(f === 2);
    for (const cb of listeners) cb(f);
    return f;
  }

  function tick(now, elapsed) {
    if (move) {
      const k = floor2EaseInOut((now - move.start) / FLOOR2_CAMERA_MOVE_MS);
      setLookY(move.from + (move.to - move.from) * k);
      sceneState.floorZoomMul = move.zFrom + (move.zTo - move.zFrom) * k;
      applyCameraView();
      if (k >= 1) {
        group.visible = floor === 2;
        move = null;
      }
    }
    if (floor2Portal && typeof floor2Portal.tick === 'function') floor2Portal.tick(now, sceneState.reducedMotion);
    if (api.girl && api.girl.tick) api.girl.tick(now, elapsed);
    if (api.neijing && api.neijing.tick) api.neijing.tick(now, elapsed);
  }

  const api = {
    group,
    girlAnchor,
    stair,
    portal: floor2Portal,
    girl: null,
    girlLoading: null,
    neijing: null,
    neijingLoading: null,
    applyPeriod,
    setFloor,
    frameAcupoints,
    setStudioOpacity(k) { if (studio) studio.setOpacity(k); },
    setStudioTheme(theme) { if (studio && typeof studio.setTheme === 'function') studio.setTheme(theme); },
    getFloor: () => floor,
    onFloorChange(cb) {
      if (typeof cb === 'function') listeners.push(cb);
    },
    tick,
    isMoving() {
      return !!move;
    },
    ensureGirl() {
      if (api.girl || api.girlLoading) return api.girlLoading;
      api.girlLoading = import('./private-team-2f-girl.js')
        .then((m) => m.mountMeridianGirl({ ...ctx, anchor: girlAnchor, period, isActive: () => floor === 2, frameAcupoints }))
        .then((girl) => {
          api.girl = girl;
          girl.applyPeriod(period);
          girl.setActive(floor === 2);
          if (api.neijing && api.neijing.attachGirl) api.neijing.attachGirl(girl);
          api.ensureNeijing();
          return girl;
        })
        .catch((e) => {
          api.girlLoading = null;
          if (typeof console !== 'undefined') console.warn('[2F] 經絡模特載入失敗', e);
        });
      return api.girlLoading;
    },
    /** 一樓的點擊挑選之前先問二樓：在二樓時穴位／模特優先。 */
    pick(clientX, clientY) {
      if (floor !== 2 || !api.girl) return null;
      return api.girl.pick(clientX, clientY);
    },
    ensureNeijing() {
      if (api.neijing || api.neijingLoading) return api.neijingLoading;
      api.neijingLoading = import('./private-team-2f-neijing-ui.js')
        .then((m) => m.mountNeijingFloor2({
          ...ctx,
          group,
          clickables,
          isActive: () => floor === 2,
          getGirl: () => api.girl,
          hideProps: standalone,
          period
        }))
        .then((nj) => {
          api.neijing = nj;
          if (api.girl) nj.attachGirl(api.girl);
          nj.setActive(floor === 2);
          return nj;
        })
        .catch((e) => {
          api.neijingLoading = null;
          if (typeof console !== 'undefined') console.warn('[2F] 黃帝內經道具載入失敗', e);
        });
      return api.neijingLoading;
    },
    prefetchNetwork() {
      return prefetchFloor2Network(ctx.win);
    },
    /** #1106：閒置時預掛經絡模特與內經道具（二樓 group 在一樓本來就隱藏），並等經絡線建完。 */
    prefetchFloor2() {
      if (!shouldPrebuildFloor2(ctx.win)) return api.prefetchNetwork();
      return Promise.resolve(api.ensureGirl())
        .then((girl) => (girl && typeof girl.whenLinesReady === 'function' ? girl.whenLinesReady().then(() => girl) : girl))
        .then((girl) => Promise.resolve(api.ensureNeijing()).then(() => girl));
    },
    activate(role) {
      if (role === '2f:pipeline-portal') {
        // 由 page 的 onActivate('pipeline-portal') 進超時空；這裡不切樓層。
        // 獨立分享頁沒有傳送門，也不允許進超時空。
        return;
      }
      if (role === '2f:stairs') {
        if (standalone) return;
        setFloor(floor === 2 ? 1 : 2);
        return;
      }
      if (role === '2f:bamboo-shelf') {
        Promise.resolve(api.ensureNeijing()).then((nj) => nj && nj.openShelf());
        return;
      }
      if (role === '2f:ziwu-clock') {
        Promise.resolve(api.ensureNeijing()).then((nj) => nj && nj.selectCurrentMeridian());
        return;
      }
      if (api.girl) api.girl.activate(role);
    }
  };
  applyPeriod(sceneState.windowVistaPeriod || 'day');
  if (standalone) {
    floor = 2;
    sceneState.currentFloor = 2;
    group.visible = true;
    setLookY(floor2ViewLookY(2));
    sceneState.floorZoomMul = floor2ViewZoomMul();
    applyCameraView();
  } else {
    group.visible = false;
  }
  return api;
}
