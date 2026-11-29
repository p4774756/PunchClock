import * as THREE from './vendor/three.module.min.js';
import { FLOOR_SIZE, FLOOR_HALF, WALL_THICK, addLowPolyPlant, lampGlowTexture } from './private-team-scene-room.js';

/**
 * OKI-236：二樓（經絡模特的房間）。概念圖 C：奶油色牆、淺木地板、一扇窗、一張草蓆、一盆植物。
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
/** 二樓窗戶（後牆，房間座標）。 */
export const FLOOR2_WINDOW = { x0: 0.15, x1: 1.35, y0: 0.72, y1: 1.78 };

export function floor2PeriodIsNight(period) {
  return period === 'night';
}

/** 鏡頭目標：一樓 0.92，二樓抬到二樓地板＋模特胸口高度。 */
export function floor2CameraLookY(floor, baseY) {
  const b = Number.isFinite(baseY) ? baseY : 0.92;
  return floor === 2 ? FLOOR2_BASE_Y + 0.86 : b;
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

/** 窗外：白天藍天白雲；晚上深藍夜空＋星星＋月亮。 */
function skyTexture(night) {
  return canvasTex(256, 256, (g, w, h) => {
    const grd = g.createLinearGradient(0, 0, 0, h);
    if (night) {
      grd.addColorStop(0, '#0b1636');
      grd.addColorStop(1, '#25386a');
    } else {
      grd.addColorStop(0, '#5aa6ec');
      grd.addColorStop(1, '#bfe2fb');
    }
    g.fillStyle = grd;
    g.fillRect(0, 0, w, h);
    if (night) {
      let s = 7;
      const rnd = () => ((s = (s * 9301 + 49297) % 233280) / 233280);
      for (let i = 0; i < 70; i++) {
        const r = rnd() < 0.15 ? 1.6 : 0.9;
        g.fillStyle = `rgba(255,255,240,${0.5 + rnd() * 0.5})`;
        g.beginPath();
        g.arc(rnd() * w, rnd() * h * 0.85, r, 0, Math.PI * 2);
        g.fill();
      }
      g.fillStyle = '#fff6d6';
      g.beginPath();
      g.arc(w * 0.72, h * 0.26, 16, 0, Math.PI * 2);
      g.fill();
      g.fillStyle = '#12204a';
      g.beginPath();
      g.arc(w * 0.72 + 7, h * 0.26 - 5, 14, 0, Math.PI * 2);
      g.fill();
    } else {
      g.fillStyle = 'rgba(255,255,255,0.92)';
      const cloud = (cx, cy, k) => {
        for (const [dx, dy, r] of [[0, 0, 18], [16, -6, 16], [32, 0, 15], [14, 6, 14], [-14, 4, 12]]) {
          g.beginPath();
          g.arc(cx + dx * k, cy + dy * k, r * k, 0, Math.PI * 2);
          g.fill();
        }
      };
      cloud(60, 70, 1.1);
      cloud(170, 120, 1.3);
      cloud(110, 200, 0.9);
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

/** 二樓地板（中間挖樓梯口）＋樓梯口欄杆。 */
function buildSlab(group, mats) {
  const h = FLOOR2_STAIR_HOLE;
  const t = FLOOR2_BASE_Y - FLOOR2_SLAB_BOTTOM_Y;
  const y = -t / 2;
  const piece = (x0, x1, z0, z1, mat) => {
    const m = new THREE.Mesh(new THREE.BoxGeometry(x1 - x0, t, z1 - z0), mat);
    m.position.set((x0 + x1) / 2, y, (z0 + z1) / 2);
    group.add(m);
    return m;
  };
  // 上表面用木地板貼圖，側邊用較深的木色。
  const slabMats = [mats.slabEdge, mats.slabEdge, mats.floor, mats.slabEdge, mats.slabEdge, mats.slabEdge];
  piece(-FLOOR_HALF, FLOOR_HALF, -FLOOR_HALF, h.z0, slabMats);
  piece(h.x1, FLOOR_HALF, h.z0, FLOOR_HALF, slabMats);
  // 欄杆：沿開口兩條內緣。
  const railY = 0.78;
  const addRail = (x0, z0, x1, z1) => {
    const len = Math.hypot(x1 - x0, z1 - z0);
    const top = new THREE.Mesh(new THREE.BoxGeometry(len, 0.04, 0.05), mats.rail);
    top.position.set((x0 + x1) / 2, railY, (z0 + z1) / 2);
    top.rotation.y = -Math.atan2(z1 - z0, x1 - x0);
    group.add(top);
    const n = Math.max(2, Math.round(len / 0.16));
    for (let i = 0; i <= n; i++) {
      const p = new THREE.Mesh(new THREE.BoxGeometry(0.025, railY, 0.025), mats.rail);
      p.position.set(x0 + ((x1 - x0) * i) / n, railY / 2, z0 + ((z1 - z0) * i) / n);
      group.add(p);
    }
  };
  addRail(h.x0 + 0.02, h.z0, h.x1, h.z0);
  addRail(h.x1, h.z0, h.x1, h.z1 - 0.06);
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
  // 踢腳板
  const base1 = new THREE.Mesh(new THREE.BoxGeometry(FLOOR_SIZE, 0.07, 0.02), mats.trim);
  base1.position.set(0, 0.035, backZ + 0.01);
  group.add(base1);
  const base2 = new THREE.Mesh(new THREE.BoxGeometry(0.02, 0.07, FLOOR_SIZE), mats.trim);
  base2.position.set(leftX + 0.01, 0.035, 0);
  group.add(base2);
  // 窗：天空貼圖＋白色窗框與十字窗櫺。
  const ww = w.x1 - w.x0;
  const wh = w.y1 - w.y0;
  const sky = new THREE.Mesh(new THREE.PlaneGeometry(ww, wh), skyMat);
  sky.position.set((w.x0 + w.x1) / 2, (w.y0 + w.y1) / 2, backZ - WALL_THICK * 0.6);
  sky.name = 'floor2WindowSky';
  group.add(sky);
  const fr = 0.05;
  const frame = (sx, sy, cx, cy) => {
    const m = new THREE.Mesh(new THREE.BoxGeometry(sx, sy, 0.06), mats.trim);
    m.position.set(cx, cy, backZ + 0.01);
    group.add(m);
  };
  frame(ww + fr * 2, fr, (w.x0 + w.x1) / 2, w.y0 - fr / 2);
  frame(ww + fr * 2, fr, (w.x0 + w.x1) / 2, w.y1 + fr / 2);
  frame(fr, wh, w.x0 - fr / 2, (w.y0 + w.y1) / 2);
  frame(fr, wh, w.x1 + fr / 2, (w.y0 + w.y1) / 2);
  frame(0.035, wh, (w.x0 + w.x1) / 2, (w.y0 + w.y1) / 2);
  const sill = new THREE.Mesh(new THREE.BoxGeometry(ww + 0.16, 0.035, 0.12), mats.trim);
  sill.position.set((w.x0 + w.x1) / 2, w.y0 - fr, backZ + 0.05);
  group.add(sill);
}

/**
 * 建二樓。ctx：{ root（一樓 root）, sceneState, camLook, applyCameraView, canvas, doc, win, clickables, opts }。
 * 回傳的物件會掛在 sceneState.floor2，tick／時段／點擊都從那裡呼叫。
 */
export function buildFloor2(ctx) {
  const { root, sceneState, camLook, camBase, applyCameraView, clickables } = ctx;
  const group = new THREE.Group();
  group.name = 'floor2';
  group.position.y = FLOOR2_BASE_Y;
  root.add(group);

  const floorTex = woodFloorTexture();
  const mats = {
    wall: new THREE.MeshLambertMaterial({ color: 0xf4ead8 }),
    trim: new THREE.MeshLambertMaterial({ color: 0xffffff }),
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

  buildSlab(group, mats);
  buildWalls2f(group, mats, skyMat);
  const stair = buildSpiralStair(root, mats);
  clickables.push(stair);

  const mat = new THREE.Mesh(new THREE.PlaneGeometry(1.0, 1.25), mats.mat);
  mat.rotation.x = -Math.PI / 2;
  mat.position.set(0.05, 0.004, 0.25);
  group.add(mat);
  addLowPolyPlant(group, 1.42, -1.38);

  // 白天：窗戶灑在地上的光斑（加法混色平面，不是光源）。
  const sunMat = new THREE.MeshBasicMaterial({ map: radialGlowTexture('rgba(255,244,214,0.9)', 'rgba(255,244,214,0)'), color: 0xfff1c8, transparent: true, opacity: 0.32, depthWrite: false, blending: THREE.AdditiveBlending });
  const sun = new THREE.Group();
  sun.name = 'floor2SunPatches';
  for (const [x, z, w, d] of [[0.55, -0.85, 0.9, 1.3], [1.15, -0.8, 0.8, 1.2]]) {
    const p = new THREE.Mesh(new THREE.PlaneGeometry(w, d), sunMat);
    p.rotation.x = -Math.PI / 2;
    p.rotation.z = 0.35;
    p.position.set(x, 0.006, z);
    sun.add(p);
  }
  group.add(sun);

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
  group.add(lamp);

  // 經絡模特站位（模型與穴位由 private-team-2f-girl.js 第一次上樓才載入）。
  const girlAnchor = new THREE.Group();
  girlAnchor.name = 'floor2GirlAnchor';
  girlAnchor.position.set(0.05, 0.006, 0.22);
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
  let floor = 1;
  let move = null;
  const listeners = [];

  /** 鏡頭目標與機位一起平移，視角不變。 */
  function setLookY(y) {
    const dy = y - camLook.y;
    camLook.y = y;
    if (camBase) camBase.y += dy;
  }

  function frameAcupoints(opts) {
    if (move || floor !== 2) return;
    if (!opts) {
      setLookY(floor2CameraLookY(2, baseLookY));
      sceneState.floorZoomMul = FLOOR2_ZOOM_MUL;
      applyCameraView();
      return;
    }
    const framed = floor2RegionFrame(opts.midY, opts.span);
    setLookY(framed.lookY);
    sceneState.floorZoomMul = framed.zoomMul;
    applyCameraView();
  }

  function setFloor(next, now) {
    const f = next === 2 ? 2 : 1;
    if (f === floor && !move) return floor;
    const t0 = Number.isFinite(now) ? now : performance.now();
    const zFrom = Number.isFinite(sceneState.floorZoomMul) ? sceneState.floorZoomMul : 1;
    move = { from: camLook.y, to: floor2CameraLookY(f, baseLookY), zFrom, zTo: f === 2 ? FLOOR2_ZOOM_MUL : 1, start: t0 };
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
    if (f === 2) api.ensureGirl();
    else if (api.girl && api.girl.closeCard) api.girl.closeCard();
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
    if (api.girl && api.girl.tick) api.girl.tick(now, elapsed);
  }

  const api = {
    group,
    girlAnchor,
    stair,
    girl: null,
    girlLoading: null,
    applyPeriod,
    setFloor,
    frameAcupoints,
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
    activate(role) {
      if (role === '2f:stairs') {
        setFloor(floor === 2 ? 1 : 2);
        return;
      }
      if (api.girl) api.girl.activate(role);
    }
  };
  applyPeriod(sceneState.windowVistaPeriod || 'day');
  group.visible = false;
  return api;
}
