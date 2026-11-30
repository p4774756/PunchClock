import * as THREE from './vendor/three.module.min.js';
import { POCKET_LCD_H, POCKET_LCD_W, drawPocketMaryPreviewLcd } from './private-team-pocket-lcd.js';
import { pocketShellTheme, pocketShellThreeColor } from './private-team-pocket-shell.js';
import { privateTeamSeededRand } from './private-team-scene-window.js';
import { paintSpeechBubble } from './private-team-bubble-fit.js';

/** 立繪在場景中的高度（公尺比例）；寬度依紋理長寬比計算 */
const SECRETARY_SPRITE_HEIGHT = 1.42;

export const FLOOR_SIZE = 3.6;
export const FLOOR_HALF = FLOOR_SIZE / 2;
export const WALL_THICK = 0.14;
const TEX_BASE = '/assets/private-team/textures/';

export const COL = {
  wood: 0xc9a66b,
  woodDk: 0xa07840,
  wall: 0x243248,
  wallDk: 0x1a2438,
  desk: 0x8b6914,
  tub: 0x7a7268,
  tubInner: 0x24343c,
  tubRim: 0x9a9084,
  water: 0x2c7a88,
  waterHi: 0xc4f0f2,
  towel: 0xefe4d4,
  towelDk: 0xddcbb3,
  screen: 0x1a2438,
  screenStand: 0x2a3648,
  progress: 0x2e9a4a,
  plant: 0x3d8b4a,
  pot: 0xc4a882,
  mug: 0xf8fbff,
  skyNight: 0x1a2848,
  building: 0x4a5c7a,
  buildingLit: 0xf8dc6e,
  frame: 0x141c28,
  lampBase: 0x4a3c30,
  lampMetal: 0x6a5a48,
  lampShade: 0xe2cfb0
};

export const PRIVATE_TEAM_LEFT_POSTER_IDX_KEY = 'punchclock.office.leftPosterIdx';

export const LEFT_WALL_POSTER_URLS = [
  '/assets/private-team/posters/poster-1-beach-sunset.webp',
  '/assets/private-team/posters/poster-2-infinity-pool.webp',
  '/assets/private-team/posters/poster-3-resort-terrace.webp',
  '/assets/private-team/posters/poster-4-retro-neon.webp'
];

/** 將 localStorage 字串正規為 0–3；缺鍵或非法值回 0（第 1 張）。 */
export function parseLeftPosterIndex(raw) {
  if (raw == null || raw === '') return 0;
  const n = Number.parseInt(String(raw), 10);
  if (!Number.isFinite(n) || n < 0 || n > 3) return 0;
  return n;
}

export function nextLeftPosterIndex(current) {
  const cur = parseLeftPosterIndex(current);
  return (cur + 1) % LEFT_WALL_POSTER_URLS.length;
}

export function readLeftPosterIndexFromStorage(getItem) {
  let raw = null;
  try {
    if (typeof getItem === 'function') {
      raw = getItem(PRIVATE_TEAM_LEFT_POSTER_IDX_KEY);
    }
  } catch (_e) {
    return 0;
  }
  return parseLeftPosterIndex(raw);
}

export function formatLeftPosterIndexForStorage(index) {
  return String(parseLeftPosterIndex(index));
}

export function box(w, h, d, color, basic) {
  const g = new THREE.BoxGeometry(w, h, d);
  const m = basic
    ? new THREE.MeshBasicMaterial({ color })
    : new THREE.MeshLambertMaterial({ color });
  return new THREE.Mesh(g, m);
}

export function cyl(rt, rb, h, seg, color) {
  const g = new THREE.CylinderGeometry(rt, rb, h, seg);
  const m = new THREE.MeshLambertMaterial({ color });
  return new THREE.Mesh(g, m);
}

export function roundedRectShape(hw, hh, r, ox = 0, oy = 0) {
  const shape = new THREE.Shape();
  const x = -hw + ox;
  const y = -hh + oy;
  const w = hw * 2;
  const h = hh * 2;
  shape.moveTo(x + r, y);
  shape.lineTo(x + w - r, y);
  shape.quadraticCurveTo(x + w, y, x + w, y + r);
  shape.lineTo(x + w, y + h - r);
  shape.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  shape.lineTo(x + r, y + h);
  shape.quadraticCurveTo(x, y + h, x, y + h - r);
  shape.lineTo(x, y + r);
  shape.quadraticCurveTo(x, y, x + r, y);
  return shape;
}

export function extrudedRoundedPlate(hw, hh, depth, radius, mat) {
  const shape = roundedRectShape(hw, hh, radius);
  const geo = new THREE.ExtrudeGeometry(shape, {
    depth: depth,
    bevelEnabled: true,
    bevelThickness: 0.012,
    bevelSize: 0.012,
    bevelSegments: 2,
    curveSegments: 6
  });
  geo.rotateX(-Math.PI / 2);
  return new THREE.Mesh(geo, mat);
}

export function extrudedRoundedRing(hw, hh, inHw, inHh, depth, radius, mat) {
  const shape = roundedRectShape(hw, hh, radius);
  const hole = roundedRectShape(inHw, inHh, Math.max(0.02, radius * 0.55));
  shape.holes.push(hole);
  const geo = new THREE.ExtrudeGeometry(shape, {
    depth: depth,
    bevelEnabled: true,
    bevelThickness: 0.01,
    bevelSize: 0.01,
    bevelSegments: 2,
    curveSegments: 6
  });
  geo.rotateX(-Math.PI / 2);
  return new THREE.Mesh(geo, mat);
}

/** 大理石地板開洞（洞心 world XZ = holeCx, holeCz）。 */
export function extrudedRoundedPlateWithRectHole(
  hw,
  hh,
  holeCx,
  holeCz,
  holeHw,
  holeHh,
  depth,
  radius,
  mat
) {
  const shape = roundedRectShape(hw, hh, radius);
  const hole = roundedRectShape(
    holeHw,
    holeHh,
    Math.max(0.02, radius * 0.5),
    holeCx,
    // ExtrudeGeometry 之後 rotateX(-π/2)，形狀 y 會變成世界 -z，所以洞心要取負號，否則洞會鏡像到窗前。
    -holeCz
  );
  shape.holes.push(hole);
  const geo = new THREE.ExtrudeGeometry(shape, {
    depth: depth,
    bevelEnabled: true,
    bevelThickness: 0.012,
    bevelSize: 0.012,
    bevelSegments: 2,
    curveSegments: 6
  });
  geo.rotateX(-Math.PI / 2);
  return new THREE.Mesh(geo, mat);
}

export function loadRepeatTex(loader, file, rx, ry) {
  const tex = loader.load(TEX_BASE + file);
  tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.repeat.set(rx, ry);
  return tex;
}

export function makeStoneTileTexture(repeatX, repeatY) {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#94897b';
  ctx.fillRect(0, 0, 128, 128);
  for (let row = 0; row < 4; row++) {
    for (let col = 0; col < 4; col++) {
      const shade = 140 + ((row * 3 + col * 5) % 7) * 5;
      ctx.fillStyle = 'rgb(' + (shade + 8) + ',' + (shade - 2) + ',' + (shade - 14) + ')';
      ctx.fillRect(col * 32 + 2, row * 32 + 2, 28, 28);
    }
  }
  ctx.strokeStyle = '#5c564e';
  ctx.lineWidth = 3;
  for (let i = 0; i <= 4; i++) {
    ctx.beginPath();
    ctx.moveTo(i * 32, 0);
    ctx.lineTo(i * 32, 128);
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(0, i * 32);
    ctx.lineTo(128, i * 32);
    ctx.stroke();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.repeat.set(repeatX, repeatY);
  tex.anisotropy = 4;
  return tex;
}

export function makeWaterRippleTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d');
  ctx.clearRect(0, 0, 128, 128);
  const g = ctx.createRadialGradient(64, 64, 8, 64, 64, 62);
  g.addColorStop(0, 'rgba(255,255,255,0.0)');
  g.addColorStop(0.35, 'rgba(220,250,255,0.28)');
  g.addColorStop(0.55, 'rgba(255,255,255,0.0)');
  g.addColorStop(0.78, 'rgba(200,240,245,0.22)');
  g.addColorStop(1, 'rgba(255,255,255,0.0)');
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, 128, 128);
  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.repeat.set(2.2, 1.6);
  return tex;
}


export function makeBathtubCausticsTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d');
  ctx.clearRect(0, 0, 128, 128);
  const rand = privateTeamSeededRand(617);
  for (let i = 0; i < 18; i++) {
    const cx = 16 + rand() * 96;
    const cy = 16 + rand() * 96;
    const rw = 6 + rand() * 14;
    const rh = 5 + rand() * 12;
    const g = ctx.createRadialGradient(cx, cy, 1, cx, cy, Math.max(rw, rh));
    g.addColorStop(0, 'rgba(210,238,255,0.68)');
    g.addColorStop(0.5, 'rgba(148,198,248,0.3)');
    g.addColorStop(1, 'rgba(0,0,0,0)');
    ctx.fillStyle = g;
    ctx.beginPath();
    ctx.ellipse(cx, cy, rw, rh, rand() * Math.PI, 0, Math.PI * 2);
    ctx.fill();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.repeat.set(1.4, 1.1);
  return tex;
}

export function addRomanceCandle(parent, x, y, z, name) {
  const group = new THREE.Group();
  group.name = name;
  group.position.set(x, y, z);
  const wax = cyl(0.011, 0.013, 0.055, 8, 0xe6ddd4);
  wax.position.y = 0.028;
  group.add(wax);
  const flameMat = new THREE.MeshBasicMaterial({
    color: 0xffcc66,
    transparent: true,
    opacity: 0.9,
    depthWrite: false
  });
  const flame = new THREE.Mesh(new THREE.SphereGeometry(0.013, 6, 5), flameMat);
  flame.position.y = 0.06;
  flame.scale.set(0.65, 1.15, 0.65);
  flame.name = 'candleFlame';
  group.add(flame);
  const glow = new THREE.PointLight(0xffb848, 0.42, 2.55, 2);
  glow.position.y = 0.058;
  group.add(glow);
  parent.add(group);
  return { flameMat, glow, baseIntensity: 0.42 };
}

export function stripUnderwaterTint(mat) {
  if (!mat) return;
  delete mat.onBeforeCompile;
  mat.customProgramCacheKey = () => 'meshbasic-vanilla';
  mat.alphaTest = 0;
  mat.needsUpdate = true;
}

/** 舊的緊密淡出：水面下約 12cm 就幾乎看不見（泡澡立繪腰以下）。 */
export const UNDERWATER_TINT_FADE_DEFAULT = Object.freeze({
  colorEnd: 0.08,
  alphaStart: 0.015,
  alphaEnd: 0.12
});
/** 前台坐姿：裁切線與椅腳附近仍清楚，只在水族箱較深處才淡出。 */
export const UNDERWATER_TINT_FADE_DESK = Object.freeze({
  colorEnd: 0.55,
  alphaStart: 0.7,
  alphaEnd: 1.45
});

function underwaterTintFadeValues(fade) {
  const d = UNDERWATER_TINT_FADE_DEFAULT;
  const colorEnd = fade && Number.isFinite(Number(fade.colorEnd)) ? Number(fade.colorEnd) : d.colorEnd;
  const alphaStart = fade && Number.isFinite(Number(fade.alphaStart)) ? Number(fade.alphaStart) : d.alphaStart;
  const alphaEnd = fade && Number.isFinite(Number(fade.alphaEnd)) ? Number(fade.alphaEnd) : d.alphaEnd;
  return { colorEnd, alphaStart, alphaEnd };
}

export function underwaterTintCacheKey(fade) {
  const f = underwaterTintFadeValues(fade);
  return 'secretary-underwater-tint-v3:' + f.colorEnd + ':' + f.alphaStart + ':' + f.alphaEnd;
}

export function applyUnderwaterTint(mat, waterYUniform, fade) {
  if (!mat) return;
  const f = underwaterTintFadeValues(fade);
  const key = underwaterTintCacheKey(f);
  const colorEnd = f.colorEnd.toFixed(4);
  const alphaStart = f.alphaStart.toFixed(4);
  const alphaEnd = f.alphaEnd.toFixed(4);
  mat.alphaTest = 0.02;
  mat.onBeforeCompile = (shader) => {
    shader.uniforms.uWaterY = waterYUniform;
    shader.vertexShader = 'varying vec3 vWorldPos;\n' + shader.vertexShader.replace(
      '#include <project_vertex>',
      'vec4 worldPos = modelMatrix * vec4(transformed, 1.0);\n  vWorldPos = worldPos.xyz;\n  #include <project_vertex>'
    );
    shader.fragmentShader = 'uniform float uWaterY;\nvarying vec3 vWorldPos;\n' + shader.fragmentShader.replace(
      '#include <dithering_fragment>',
      [
        '#include <dithering_fragment>',
        'float sub = uWaterY - vWorldPos.y;',
        'if (sub > 0.0) {',
        '  float fade = smoothstep(0.0, ' + colorEnd + ', sub);',
        '  gl_FragColor.rgb = mix(gl_FragColor.rgb, gl_FragColor.rgb * vec3(0.22, 0.48, 0.58), fade);',
        '  gl_FragColor.a *= 1.0 - 0.97 * smoothstep(' + alphaStart + ', ' + alphaEnd + ', sub);',
        '  if (gl_FragColor.a < 0.03) discard;',
        '}'
      ].join('\n')
    );
  };
  mat.customProgramCacheKey = () => key;
  mat.needsUpdate = true;
}

export function addBathPillow(parent) {
  if (parent.getObjectByName('bathPillow')) return;
  const group = new THREE.Group();
  group.name = 'bathPillow';
  group.position.set(0.02, 0.44, -0.52);
  function towelMat(color) {
    return new THREE.MeshLambertMaterial({ color });
  }
  const cushion = new THREE.Mesh(new THREE.SphereGeometry(0.22, 14, 12), towelMat(COL.towel));
  cushion.name = 'bathPillowCushion';
  cushion.scale.set(1.12, 0.38, 0.86);
  cushion.position.set(0, 0.06, 0.02);
  cushion.rotation.x = 0.32;
  const cushionDrape = new THREE.Mesh(new THREE.BoxGeometry(0.36, 0.08, 0.2), towelMat(COL.towel));
  cushionDrape.name = 'bathPillowCushionDrape';
  cushionDrape.position.set(0.02, -0.02, 0.12);
  cushionDrape.rotation.x = -0.55;
  const roll = new THREE.Mesh(
    new THREE.CylinderGeometry(0.048, 0.062, 0.24, 14),
    towelMat(COL.towelDk)
  );
  roll.name = 'bathPillowRoll';
  roll.rotation.z = Math.PI / 2;
  roll.position.set(0.08, 0.16, 0.06);
  const foldA = new THREE.Mesh(new THREE.BoxGeometry(0.13, 0.06, 0.11), towelMat(COL.towelDk));
  foldA.name = 'bathPillowFold';
  foldA.position.set(-0.16, 0.05, 0.1);
  foldA.rotation.set(0.42, -0.22, -0.28);
  const foldB = new THREE.Mesh(new THREE.BoxGeometry(0.1, 0.05, 0.14), towelMat(COL.towel));
  foldB.name = 'bathPillowFoldB';
  foldB.position.set(0.18, 0.03, 0.08);
  foldB.rotation.set(0.18, 0.35, 0.22);
  group.add(cushion, cushionDrape, roll, foldA, foldB);
  parent.add(group);
}

export const HOLOGRAM_HUD_REDRAW_MS = 1000;

export function shouldRedrawHologramHud(lastRedrawMs, nowMs) {
  const last = Number(lastRedrawMs);
  const now = Number(nowMs);
  if (!Number.isFinite(now)) return false;
  if (!Number.isFinite(last) || last <= 0) return true;
  return now - last >= HOLOGRAM_HUD_REDRAW_MS;
}

function hologramWorkStatusLabel(status) {
  const s = status == null ? '' : String(status).trim();
  if (s.startsWith('工作中') || s.endsWith('結界展開中')) return '工作中';
  if (s === '休息中') return '休息中';
  return '待命中';
}

function formatHudPercent(n) {
  const v = Number(n);
  if (!Number.isFinite(v)) return '--';
  return Math.round(Math.min(100, Math.max(0, v))) + '%';
}

export function makeHologramPanelPainter() {
  const canvas = document.createElement('canvas');
  canvas.width = 256;
  canvas.height = 184;
  const ctx = canvas.getContext('2d');
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;

  let hudData = {
    cpuPercent: null,
    ramPercent: null,
    status: '待命中',
    issueLine: ''
  };
  let lastDataSnap = '';
  let lastRedrawMs = 0;
  let lastScanSlot = -1;
  let hudDirty = true;

  function drawHud(scanSlot, reducedMotion) {
    const w = canvas.width;
    const h = canvas.height;
    ctx.clearRect(0, 0, w, h);
    const bg = ctx.createLinearGradient(0, 0, 0, h);
    bg.addColorStop(0, 'rgba(8, 24, 48, 0.82)');
    bg.addColorStop(1, 'rgba(6, 18, 36, 0.66)');
    ctx.fillStyle = bg;
    ctx.fillRect(8, 8, w - 16, h - 16);

    const edgeGrad = ctx.createLinearGradient(8, 8, w - 8, h - 8);
    edgeGrad.addColorStop(0, 'rgba(120, 220, 255, 0.95)');
    edgeGrad.addColorStop(0.5, 'rgba(60, 180, 255, 0.55)');
    edgeGrad.addColorStop(1, 'rgba(120, 220, 255, 0.9)');
    ctx.strokeStyle = edgeGrad;
    ctx.lineWidth = 2.4;
    ctx.strokeRect(10, 10, w - 20, h - 20);

    if (!reducedMotion) {
      const scanY = 14 + ((scanSlot % 20) * (h - 28)) / 20;
      ctx.fillStyle = 'rgba(140, 228, 255, 0.14)';
      ctx.fillRect(12, scanY, w - 24, 2);
      for (let i = 0; i < 6; i++) {
        const ly = 18 + i * 26;
        ctx.fillStyle = 'rgba(70, 160, 220, 0.06)';
        ctx.fillRect(14, ly, w - 28, 1);
      }
    }

    ctx.font = '700 22px sans-serif';
    ctx.fillStyle = '#d6f6ff';
    ctx.textAlign = 'left';
    ctx.textBaseline = 'top';
    ctx.fillText('CPU ' + formatHudPercent(hudData.cpuPercent), 22, 22);
    ctx.fillText('RAM ' + formatHudPercent(hudData.ramPercent), 22, 54);

    ctx.font = '700 22px sans-serif';
    ctx.fillStyle = '#ffffff';
    const work = hologramWorkStatusLabel(hudData.status);
    ctx.fillText('狀態 ' + work, 22, 94);

    const issue =
      hudData.issueLine == null || String(hudData.issueLine).trim() === ''
        ? '—'
        : String(hudData.issueLine).trim();
    ctx.font = '700 20px sans-serif';
    ctx.fillStyle = '#9fe0ff';
    ctx.fillText('目前 ' + issue, 22, 130, w - 44);
    tex.needsUpdate = true;
  }

  function setHudData(data) {
    if (!data || typeof data !== 'object') return;
    const next = {
      cpuPercent: data.cpuPercent,
      ramPercent: data.ramPercent,
      status: data.status == null ? hudData.status : String(data.status).trim() || '待命中',
      issueLine: data.issueLine == null ? '' : String(data.issueLine)
    };
    const snap = JSON.stringify(next);
    if (snap !== lastDataSnap) {
      lastDataSnap = snap;
      hudData = next;
      hudDirty = true;
    }
  }

  function tickRedraw(nowMs, reducedMotion) {
    const now = Number(nowMs);
    if (!Number.isFinite(now)) return;
    const scanSlot = reducedMotion ? 0 : Math.floor(now / HOLOGRAM_HUD_REDRAW_MS);
    if (!hudDirty && !shouldRedrawHologramHud(lastRedrawMs, now) && scanSlot === lastScanSlot) return;
    hudDirty = false;
    lastRedrawMs = now;
    lastScanSlot = scanSlot;
    drawHud(scanSlot, reducedMotion);
  }

  drawHud(0, true);
  return { tex, setHudData, tickRedraw };
}

export const SECRETARY_BUBBLE_GEOM_W = 0.78;
export const SECRETARY_BUBBLE_GEOM_H = 0.3;

/** 依畫出來的泡泡尺寸縮放平面，文字永遠落在泡泡裡。 */
export function applySpeechBubbleLayout(mesh, layout, baseW, baseH) {
  if (!mesh || !layout) return;
  const w = Number(baseW) > 0 ? Number(baseW) : SECRETARY_BUBBLE_GEOM_W;
  const h = Number(baseH) > 0 ? Number(baseH) : SECRETARY_BUBBLE_GEOM_H;
  const worldW = Number(layout.worldW) > 0 ? layout.worldW : w;
  const worldH = Number(layout.worldH) > 0 ? layout.worldH : h;
  mesh.scale.set(worldW / w, worldH / h, 1);
}

export function makeBubbleDrawer() {
  const canvas = document.createElement('canvas');
  canvas.width = 512;
  canvas.height = 256;
  const ctx = canvas.getContext('2d');
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.minFilter = THREE.LinearFilter;
  tex.magFilter = THREE.LinearFilter;
  function resizeCanvas(w, h) {
    const nextW = Math.max(32, Math.ceil(w));
    const nextH = Math.max(32, Math.ceil(h));
    if (canvas.width === nextW && canvas.height === nextH) return;
    canvas.width = nextW;
    canvas.height = nextH;
  }
  // OKI-1071：WebGL 貼圖記憶體在第一次上傳時就固定尺寸（texStorage2D）。
  // 過場暖機（#1041）會先 initTexture 一次，那時畫布還是「…」的小尺寸；
  // 之後畫布變大也上傳不進去，特助泡泡就一直是被拉長的「…」，看起來像「- - -」。
  // 所以最終尺寸跟上次上傳的不同時，先 dispose，讓 Three 下次用新尺寸重新配置。
  let uploadedW = 0;
  let uploadedH = 0;
  function draw(text) {
    // 先在固定畫布量字，再裁成內容尺寸重畫，UV 不用偏移。
    if (canvas.width !== 512 || canvas.height !== 256) {
      canvas.width = 512;
      canvas.height = 256;
    }
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    let layout = paintSpeechBubble(ctx, text);
    resizeCanvas(layout.pixelW, layout.pixelH);
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    layout = paintSpeechBubble(ctx, text);
    if (canvas.width !== uploadedW || canvas.height !== uploadedH) {
      if (uploadedW || uploadedH) tex.dispose();
      uploadedW = canvas.width;
      uploadedH = canvas.height;
    }
    // 畫布尺寸變了之後，Three 要重新綁 image，否則會一直停在第一次畫的「待命中」。
    tex.image = canvas;
    tex.needsUpdate = true;
    if (tex.source) tex.source.needsUpdate = true;
    return layout;
  }
  draw('…');
  return { tex, draw };
}

export function lampGlowTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d');
  const g = ctx.createRadialGradient(64, 64, 0, 64, 64, 62);
  g.addColorStop(0, 'rgba(255, 228, 180, 0.9)');
  g.addColorStop(0.4, 'rgba(255, 196, 120, 0.35)');
  g.addColorStop(1, 'rgba(255, 170, 90, 0)');
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, 128, 128);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

export function softShadowTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 64;
  const ctx = canvas.getContext('2d');
  ctx.clearRect(0, 0, 128, 64);
  const g = ctx.createRadialGradient(64, 32, 2, 64, 32, 60);
  g.addColorStop(0, 'rgba(10, 18, 36, 0.55)');
  g.addColorStop(0.55, 'rgba(10, 18, 36, 0.22)');
  g.addColorStop(1, 'rgba(10, 18, 36, 0)');
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, 128, 64);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

export function spriteAspectFromTexture(tex) {
  const img = tex && tex.image;
  if (img && img.width > 0 && img.height > 0) {
    return img.width / img.height;
  }
  return 526 / 768;
}

/** 全息面板放大倍率（預設視角下文字才讀得到）。 */
const HOLO_PANEL_SCALE = 1.4;

export function addMonitor(root, lookTarget, x, z, scale, traySurfaceY) {
  const group = new THREE.Group();
  group.name = 'hologramMonitor';
  group.userData.pickRole = 'monitor';
  const s = scale == null ? 1 : scale;
  const trayY = traySurfaceY == null ? PRIVATE_TEAM_TRAY_SURFACE_Y : traySurfaceY;
  const baseY = 0.94;
  group.position.set(x, baseY, z);
  group.scale.set(s, s, s);

  const painter = makeHologramPanelPainter();
  const panelMat = new THREE.MeshBasicMaterial({
    map: painter.tex,
    transparent: true,
    opacity: 0.9,
    depthWrite: false,
    toneMapped: false
  });
  const panel = new THREE.Mesh(new THREE.PlaneGeometry(0.62 * HOLO_PANEL_SCALE, 0.43 * HOLO_PANEL_SCALE), panelMat);
  panel.name = 'hologramPanel';
  panel.renderOrder = 5;

  const edgeMat = new THREE.MeshBasicMaterial({
    color: 0x5ec8ff,
    transparent: true,
    opacity: 0.38,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide
  });
  const edge = new THREE.Mesh(new THREE.PlaneGeometry(0.66 * HOLO_PANEL_SCALE, 0.47 * HOLO_PANEL_SCALE), edgeMat);
  edge.name = 'hologramEdgeGlow';
  edge.position.z = -0.004;
  edge.renderOrder = 4;

  const mountLocalY = trayY - baseY;
  const emitter = new THREE.Mesh(
    new THREE.CylinderGeometry(0.036, 0.048, 0.014, 10),
    new THREE.MeshLambertMaterial({
      color: 0x183858,
      emissive: 0x1a88cc,
      emissiveIntensity: 0.55
    })
  );
  emitter.name = 'hologramEmitter';
  emitter.position.set(0, mountLocalY + 0.008, 0.04);

  const beamH = Math.max(0.12, -mountLocalY - 0.06);
  const beamMat = new THREE.MeshBasicMaterial({
    color: 0x6ecfff,
    transparent: true,
    opacity: 0.11,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide
  });
  const beam = new THREE.Mesh(new THREE.PlaneGeometry(0.018, beamH), beamMat);
  beam.name = 'hologramBeam';
  beam.position.set(0, mountLocalY + beamH * 0.42 + 0.02, 0.03);
  beam.renderOrder = 3;

  const pickMat = new THREE.MeshBasicMaterial({
    transparent: true,
    opacity: 0,
    depthWrite: false
  });
  const pick = new THREE.Mesh(new THREE.PlaneGeometry(0.68 * HOLO_PANEL_SCALE, 0.48 * HOLO_PANEL_SCALE), pickMat);
  pick.position.z = 0.015;
  pick.renderOrder = 6;
  pick.userData.pickRole = 'monitor';

  group.add(emitter, beam, edge, panel, pick);
  group.lookAt(lookTarget.x, lookTarget.y, lookTarget.z);
  root.add(group);

  const screenGlow = new THREE.PointLight(0x8ab8e8, 0.28, 2.4, 2);
  screenGlow.position.set(0, 0.05, 0.12);
  group.add(screenGlow);

  return {
    painter,
    screenGlow,
    group,
    panel,
    edge,
    animBase: { x, y: baseY, z },
    floatSeed: privateTeamSeededRand(Math.round(x * 1000) * 31 + Math.round(z * 1000))() * Math.PI * 2
  };
}

export function makeHandheldPreviewLcdTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = POCKET_LCD_W;
  canvas.height = POCKET_LCD_H;
  const ctx = canvas.getContext('2d');
  drawPocketMaryPreviewLcd(ctx);
  const tex = new THREE.CanvasTexture(canvas);
  tex.magFilter = THREE.NearestFilter;
  tex.minFilter = THREE.NearestFilter;
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.needsUpdate = true;
  return tex;
}

/** 窗台掌機（馬克杯右側立放）。 */
export function addWindowSillHandheld(root, sillY, sillZ, mugX) {
  const group = new THREE.Group();
  group.userData.pickRole = 'handheld';
  const gx = mugX + 0.11;
  group.position.set(gx, sillY + 0.078, sillZ + 0.098);
  group.rotation.y = -0.3;
  group.scale.set(1.9, 1.9, 1.9);

  const theme = pocketShellTheme();
  const bodyColor = pocketShellThreeColor(theme.id);
  const bodyMat = new THREE.MeshLambertMaterial({
    color: bodyColor,
    emissive: bodyColor,
    emissiveIntensity: 0.1
  });
  const body = new THREE.Mesh(new THREE.BoxGeometry(0.056, 0.098, 0.03), bodyMat);
  body.name = 'windowSillHandheldBody';
  body.userData.pickRole = 'handheld';
  group.add(body);

  const bezelMat = new THREE.MeshLambertMaterial({ color: 0x2a2a30, emissive: 0x101014, emissiveIntensity: 0.2 }); // 深色框，對應 theme.bezel
  const bezel = new THREE.Mesh(new THREE.BoxGeometry(0.052, 0.05, 0.006), bezelMat);
  bezel.position.set(0, 0.02, 0.013);
  bezel.name = 'windowSillHandheldBezel';
  group.add(bezel);

  const lcdTex = makeHandheldPreviewLcdTexture();
  const screenMat = new THREE.MeshBasicMaterial({
    map: lcdTex,
    toneMapped: false
  });
  const screen = new THREE.Mesh(new THREE.PlaneGeometry(0.046, 0.041), screenMat);
  screen.position.set(0, 0.021, 0.0164);
  screen.name = 'windowSillHandheldScreen';
  screen.userData.pickRole = 'handheld';
  group.add(screen);

  const btnMat = new THREE.MeshLambertMaterial({ color: 0x2a2a2e });
  const dpadV = new THREE.Mesh(new THREE.BoxGeometry(0.007, 0.02, 0.004), btnMat);
  dpadV.position.set(-0.014, -0.02, 0.016);
  dpadV.name = 'windowSillHandheldDpad';
  group.add(dpadV);
  const dpadH = new THREE.Mesh(new THREE.BoxGeometry(0.02, 0.007, 0.004), btnMat);
  dpadH.position.set(-0.014, -0.02, 0.016);
  group.add(dpadH);
  const btnB = new THREE.Mesh(new THREE.CylinderGeometry(0.0045, 0.0045, 0.004, 12), btnMat);
  btnB.rotation.x = Math.PI / 2;
  btnB.position.set(0.01, -0.024, 0.016);
  group.add(btnB);
  const btnA = new THREE.Mesh(new THREE.CylinderGeometry(0.0045, 0.0045, 0.004, 12), btnMat);
  btnA.rotation.x = Math.PI / 2;
  btnA.position.set(0.018, -0.016, 0.016);
  group.add(btnA);

  const lens = box(0.008, 0.008, 0.004, 0x302018, true);
  lens.position.set(-0.015, -0.03, 0.016);
  lens.name = 'windowSillHandheldLens';
  group.add(lens);

  const pickMat = new THREE.MeshBasicMaterial({
    transparent: true,
    opacity: 0,
    depthWrite: false,
    depthTest: false
  });
  const pick = new THREE.Mesh(new THREE.BoxGeometry(0.2, 0.26, 0.16), pickMat);
  pick.position.set(0, 0.01, 0.04);
  pick.name = 'windowSillHandheldPick';
  pick.userData.pickRole = 'handheld';
  pick.renderOrder = 10;
  group.add(pick);

  const glow = new THREE.PointLight(0xf0e0a0, 0.5, 1.05, 2);
  glow.position.set(0, 0.024, 0.038);
  glow.name = 'windowSillHandheldGlow';
  group.add(glow);

  group.name = 'windowSillHandheld';
  root.add(group);
  return { group, body, screen, glow, pick };
}

/** OKI-233：掌機改放在壁畫與落地窗之間的牆角，立在小展示架上；OKI-234 沿後牆往右挪，夜班 G 站著時不擋到。 */
export const HANDHELD_CORNER_STAND = { x: -1.42, z: -1.64, topY: 0.98, yaw: 0.62, scale: 2.3 };

export function addCornerHandheldStand(root, spec = HANDHELD_CORNER_STAND) {
  const stand = new THREE.Group();
  stand.name = 'handheldCornerStand';
  stand.position.set(spec.x, 0, spec.z);
  const metal = new THREE.MeshLambertMaterial({ color: 0x2a2d36, emissive: 0x101218, emissiveIntensity: 0.4 });
  const wood = new THREE.MeshLambertMaterial({ color: 0x8a5a34, emissive: 0x2a1608, emissiveIntensity: 0.3 });
  const base = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.13, 0.03, 16), metal);
  base.position.y = 0.015;
  stand.add(base);
  const pole = new THREE.Mesh(new THREE.CylinderGeometry(0.018, 0.022, spec.topY - 0.05, 10), metal);
  pole.position.y = 0.03 + (spec.topY - 0.05) / 2;
  stand.add(pole);
  const plate = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.1, 0.03, 16), wood);
  plate.position.y = spec.topY - 0.015;
  plate.name = 'handheldCornerStandPlate';
  stand.add(plate);
  const lip = new THREE.Mesh(new THREE.TorusGeometry(0.105, 0.006, 6, 20), metal);
  lip.rotation.x = Math.PI / 2;
  lip.position.y = spec.topY;
  stand.add(lip);
  root.add(stand);
  return stand;
}

/** 把掌機移到牆角展示架上（保留點擊）。 */
export function placeHandheldOnCornerStand(handheld, spec = HANDHELD_CORNER_STAND) {
  if (!handheld || !handheld.group) return;
  const g = handheld.group;
  g.position.set(spec.x, spec.topY + 0.049 * spec.scale, spec.z);
  g.rotation.set(-0.12, spec.yaw, 0, 'YXZ');
  g.scale.setScalar(spec.scale);
}

/** 軟木板上的便利貼配色與擺放（供貼圖與單測共用）。 */
export const JOURNAL_NOTE_SPECS = [
  { x: 0.1, y: 0.1, w: 0.34, h: 0.34, rot: -0.07, color: '#ffe066', ink: '#6a5a1a', text: '早安' },
  { x: 0.52, y: 0.08, w: 0.36, h: 0.3, rot: 0.06, color: '#ff9fb8', ink: '#7a2a44', text: '加油!' },
  { x: 0.18, y: 0.55, w: 0.3, h: 0.34, rot: 0.05, color: '#8fd9f0', ink: '#1d4f66', text: '+1' },
  { x: 0.56, y: 0.48, w: 0.34, h: 0.4, rot: -0.05, color: '#b6e88a', ink: '#2f5a1a', text: '午餐?' }
];

function makeJournalCorkTexture() {
  const W = 512;
  const H = 384;
  const canvas = document.createElement('canvas');
  canvas.width = W;
  canvas.height = H;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#b9824f';
  ctx.fillRect(0, 0, W, H);
  const rand = privateTeamSeededRand(926);
  for (let i = 0; i < 1400; i++) {
    const shade = rand();
    ctx.fillStyle = shade < 0.5 ? 'rgba(120,76,38,0.32)' : 'rgba(228,176,118,0.30)';
    const r = 1 + rand() * 2.6;
    ctx.beginPath();
    ctx.arc(rand() * W, rand() * H, r, 0, Math.PI * 2);
    ctx.fill();
  }
  for (const n of JOURNAL_NOTE_SPECS) {
    const nx = n.x * W;
    const ny = n.y * H;
    const nw = n.w * W * 0.78;
    const nh = n.h * H * 0.78;
    ctx.save();
    ctx.translate(nx + nw / 2, ny + nh / 2);
    ctx.rotate(n.rot);
    ctx.fillStyle = 'rgba(0,0,0,0.28)';
    ctx.fillRect(-nw / 2 + 5, -nh / 2 + 6, nw, nh);
    ctx.fillStyle = n.color;
    ctx.fillRect(-nw / 2, -nh / 2, nw, nh);
    ctx.fillStyle = 'rgba(255,255,255,0.28)';
    ctx.fillRect(-nw / 2, -nh / 2, nw, nh * 0.16);
    ctx.fillStyle = n.ink;
    ctx.font = 'bold 34px sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(n.text, 0, -nh * 0.08);
    ctx.strokeStyle = n.ink;
    ctx.globalAlpha = 0.45;
    ctx.lineWidth = 3;
    ctx.lineCap = 'round';
    ctx.beginPath();
    ctx.moveTo(-nw * 0.34, nh * 0.22);
    ctx.lineTo(nw * 0.32, nh * 0.22);
    ctx.moveTo(-nw * 0.34, nh * 0.34);
    ctx.lineTo(nw * 0.12, nh * 0.34);
    ctx.stroke();
    ctx.restore();
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.needsUpdate = true;
  return tex;
}

function makeJournalPlaqueTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 256;
  canvas.height = 80;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#c9a24a';
  ctx.fillRect(0, 0, 256, 80);
  ctx.strokeStyle = '#6e5320';
  ctx.lineWidth = 6;
  ctx.strokeRect(3, 3, 250, 74);
  ctx.strokeStyle = 'rgba(255,240,190,0.7)';
  ctx.lineWidth = 2;
  ctx.strokeRect(10, 10, 236, 60);
  ctx.fillStyle = '#3a2808';
  ctx.font = 'bold 44px sans-serif';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText('留言板', 128, 42);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.needsUpdate = true;
  return tex;
}

function makeJournalGlowTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d');
  const g = ctx.createRadialGradient(64, 64, 8, 64, 64, 62);
  g.addColorStop(0, 'rgba(255,214,140,0.95)');
  g.addColorStop(0.55, 'rgba(255,190,110,0.45)');
  g.addColorStop(1, 'rgba(255,170,90,0)');
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, 128, 128);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.needsUpdate = true;
  return tex;
}

/**
 * 牆上留言板（#926）：胡桃木框軟木板，四張便利貼加圖釘，上緣黃銅「留言板」銘牌；
 * 板後有暖色光暈，輕輕呼吸、滑過或點一下會變亮，提示可以點。
 * 靠後牆右側，不擋窗景與左畫。
 */
export function addJournalBoard(root, x, y, z, lookTarget) {
  const group = new THREE.Group();
  group.name = 'journalBoard';
  group.userData.pickRole = 'journal';
  group.position.set(x, y, z);
  // 放大到預設鏡頭下看得清便利貼與銘牌。
  group.scale.setScalar(1.45);

  const BW = 0.56;
  const BH = 0.42;
  const FR = 0.032;
  const wood = new THREE.MeshLambertMaterial({ color: 0x6a4224 });
  const frameParts = [
    [BW + FR * 2, FR, 0, BH / 2 + FR / 2],
    [BW + FR * 2, FR, 0, -BH / 2 - FR / 2],
    [FR, BH, -BW / 2 - FR / 2, 0],
    [FR, BH, BW / 2 + FR / 2, 0]
  ];
  for (const [w, h, px, py] of frameParts) {
    const bar = new THREE.Mesh(new THREE.BoxGeometry(w, h, 0.045), wood);
    bar.position.set(px, py, 0.012);
    bar.name = 'journalBoardFrame';
    bar.userData.pickRole = 'journal';
    group.add(bar);
  }

  const corkTex = makeJournalCorkTexture();
  const plane = new THREE.Mesh(
    new THREE.PlaneGeometry(BW, BH),
    new THREE.MeshLambertMaterial({ map: corkTex, color: 0xffffff, emissive: 0x3a2410, emissiveIntensity: 0.35 })
  );
  plane.name = 'journalBoardCork';
  plane.userData.pickRole = 'journal';
  plane.position.z = 0.005;
  group.add(plane);

  const pinColors = [0xe53935, 0x1e88e5, 0xfdd835, 0x43a047];
  for (let i = 0; i < JOURNAL_NOTE_SPECS.length; i++) {
    const n = JOURNAL_NOTE_SPECS[i];
    const pin = new THREE.Mesh(
      new THREE.SphereGeometry(0.0125, 10, 8),
      new THREE.MeshLambertMaterial({ color: pinColors[i % pinColors.length], emissive: 0x220000, emissiveIntensity: 0.3 })
    );
    pin.name = 'journalBoardPin';
    pin.position.set(
      -BW / 2 + (n.x + n.w * 0.39) * BW,
      BH / 2 - (n.y + 0.035) * BH,
      0.02
    );
    pin.userData.pickRole = 'journal';
    group.add(pin);
  }

  const plaque = new THREE.Mesh(
    new THREE.PlaneGeometry(0.2, 0.0625),
    new THREE.MeshLambertMaterial({ map: makeJournalPlaqueTexture(), color: 0xffffff, emissive: 0x2a1c06, emissiveIntensity: 0.4 })
  );
  plaque.name = 'journalBoardPlaque';
  plaque.position.set(0, BH / 2 + FR + 0.045, 0.036);
  plaque.userData.pickRole = 'journal';
  group.add(plaque);

  const glowMat = new THREE.MeshBasicMaterial({
    map: makeJournalGlowTexture(),
    transparent: true,
    opacity: 0.22,
    depthWrite: false,
    blending: THREE.AdditiveBlending
  });
  const glow = new THREE.Mesh(new THREE.PlaneGeometry(BW * 1.9, BH * 2.1), glowMat);
  glow.name = 'journalBoardGlow';
  glow.position.z = -0.02;
  glow.renderOrder = 1;
  group.add(glow);

  const pickMat = new THREE.MeshBasicMaterial({
    transparent: true,
    opacity: 0,
    depthWrite: false
  });
  const pick = new THREE.Mesh(new THREE.BoxGeometry(BW + 0.32, BH + 0.4, 0.32), pickMat);
  pick.name = 'journalBoardHitbox';
  pick.position.set(0, 0.04, 0.08);
  pick.userData.pickRole = 'journal';
  group.add(pick);

  if (lookTarget) group.lookAt(lookTarget.x, lookTarget.y, lookTarget.z);
  root.add(group);
  return { group, plane, glow, hovered: false, tapUntil: 0 };
}

/** 留言板光暈：平常輕輕呼吸，滑過或剛點過時較亮；減少動態時固定亮度。 */
export function tickJournalBoard(board, elapsed, reducedMotion, nowMs) {
  if (!board || !board.glow || !board.glow.material) return;
  const hot = !!board.hovered || (board.tapUntil && nowMs < board.tapUntil);
  const pulse = reducedMotion ? 0.5 : 0.5 + 0.5 * Math.sin(elapsed * 1.9);
  const base = 0.2 + pulse * 0.14;
  board.glow.material.opacity = hot ? 0.72 : base;
  const s = hot ? 1.08 : 1;
  board.glow.scale.set(s, s, 1);
  const cork = board.plane && board.plane.material;
  if (cork) cork.emissiveIntensity = hot ? 0.75 : 0.35;
}

export function addLowPolyPlant(root, x, z) {
  const pot = cyl(0.09, 0.075, 0.11, 10, COL.pot);
  pot.position.set(x, 0.055, z);
  root.add(pot);
  const leafMat = new THREE.MeshLambertMaterial({ color: COL.plant });
  for (let i = 0; i < 6; i++) {
    const leaf = new THREE.Mesh(new THREE.SphereGeometry(0.055, 6, 5), leafMat);
    const a = (i / 6) * Math.PI * 2;
    leaf.position.set(x + Math.cos(a) * 0.06, 0.15 + (i % 3) * 0.04, z + Math.sin(a) * 0.06);
    leaf.scale.set(1.05, 0.5, 0.9);
    root.add(leaf);
  }
}
