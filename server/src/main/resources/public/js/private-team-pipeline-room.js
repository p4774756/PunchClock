import * as THREE from './vendor/three.module.min.js';
import { prefersReducedMotion, warmWebGLRenderer, yieldToMain } from './private-team-transition.js';
import {
  buildPipelineReturnPortal,
  pipelineReturnPortalPlacement,
  PIPELINE_RETURN_PANTIES_URL,
  PORTAL_HINT_BACK,
  PORTAL_ROLE_RETURN
} from './private-team-scene-portal.js';
import {
  PIPELINE_CHAINS,
  PIPELINE_GATES,
  PIPELINE_OKI,
  pipelinePadGates,
  pipelinePadStatusText,
  pipelineQueuePreview,
  pipelineSummaryText,
  pipelineWorkLabelParts,
  pipelineWorkLabelText,
  pipelineWorkPreview
} from './private-team-pipeline-status.js';

/**
 * OKI-1050：管線室（3F）。沒有牆，整個漂浮在星空：綠色資料雨＋紫色星雲、中央綠紫全息渾天儀、
 * 奇點與吸積環（合併在這裡發生）、環軌上的 開發／審核／CI／合併 關卡、四聖獸浮台與 Oki 控制台。
 * 自己一張 canvas＋renderer，進房才 import／建置，離開就整個 dispose。
 * 全部是 MeshBasic／ShaderMaterial，不用即時光源與後製（手機效能）。
 */

const ASSET = '/assets/private-team';
export const PIPELINE_FIGURE_URLS = Object.freeze({
  qinglong: ASSET + '/pipeline/pipeline-qinglong.webp',
  baihu: ASSET + '/pipeline/pipeline-baihu.webp',
  zhuque: ASSET + '/pipeline/pipeline-zhuque.webp',
  xuanwu: ASSET + '/pipeline/pipeline-xuanwu.webp',
  oki: ASSET + '/secretary-oki-sheath.webp'
});

/** 浮台擺位（世界座標，y 為台面高度）。順序同 PIPELINE_CHAINS。 */
export const PIPELINE_PAD_LAYOUT = Object.freeze({
  qinglong: { x: -3.7, y: -0.1, z: 1.3, r: 0.74, h: 2.75 },
  baihu: { x: -3.05, y: 1.05, z: -3.0, r: 0.66, h: 2.55 },
  zhuque: { x: 3.05, y: 1.05, z: -3.0, r: 0.66, h: 2.6 },
  xuanwu: { x: 3.7, y: -0.1, z: 1.3, r: 0.74, h: 2.75 },
  oki: { x: -1.25, y: -0.35, z: 2.75, r: 0.52, h: 1.75 }
});

/** 直式手機：後排兩座拉到渾天儀上方、前排兩座放下方，整體往中間收（s＝浮台整組縮放）。 */
export const PIPELINE_PAD_LAYOUT_PORTRAIT = Object.freeze({
  qinglong: { x: -1.62, y: -1.7, z: 1.55, s: 0.74 },
  baihu: { x: -1.5, y: 3.55, z: -1.7, s: 0.68 },
  zhuque: { x: 1.5, y: 3.55, z: -1.7, s: 0.68 },
  xuanwu: { x: 1.62, y: -1.7, z: 1.55, s: 0.74 },
  oki: { x: 0, y: -2.45, z: 3.0, s: 0.84 }
});
/** 直式手機時渾天儀＋環軌整組縮放。 */
export const PIPELINE_HUB_SCALE_PORTRAIT = 0.74;

/** 依直／橫式回傳某座浮台的擺位 {x,y,z,s,r,h}。 */
export function pipelinePadPlacement(padId, portrait) {
  const base = PIPELINE_PAD_LAYOUT[padId];
  if (!base) return null;
  const p = portrait ? PIPELINE_PAD_LAYOUT_PORTRAIT[padId] : null;
  return p ? { ...base, x: p.x, y: p.y, z: p.z, s: p.s } : { ...base, s: 1 };
}

export const PIPELINE_CORE = Object.freeze({ x: 0, y: 1.75, z: 0 });
export const PIPELINE_RING_R = 2.45;
export const PIPELINE_RING_TILT = 0.32;
/** 關卡在環軌上的角度（弧度，依流向遞減）。 */
export const PIPELINE_GATE_ANGLES = Object.freeze([
  (250 * Math.PI) / 180,
  (160 * Math.PI) / 180,
  (70 * Math.PI) / 180,
  (-20 * Math.PI) / 180
]);

export const PIPELINE_MOBILE_PIXEL_RATIO_CAP = 1.5;
export const PIPELINE_DESKTOP_PIXEL_RATIO_CAP = 2;

/** 手機／窄螢幕降規：pixel ratio、資料雨欄數、星點數、每條管線光點數。 */
export function pipelineRoomBudget(win, width) {
  const w = Number.isFinite(Number(width)) ? Number(width) : (win && Number(win.innerWidth)) || 1024;
  let coarse = false;
  try {
    coarse = !!(win && typeof win.matchMedia === 'function' && win.matchMedia('(pointer: coarse)').matches);
  } catch (_e) {
    coarse = false;
  }
  const mobile = coarse || w < 760;
  const dpr = (win && Number(win.devicePixelRatio)) || 1;
  const cap = mobile ? PIPELINE_MOBILE_PIXEL_RATIO_CAP : PIPELINE_DESKTOP_PIXEL_RATIO_CAP;
  return {
    mobile,
    pixelRatio: Math.min(Number.isFinite(dpr) && dpr > 0 ? dpr : 1, cap),
    antialias: !mobile,
    rainColumns: mobile ? 34 : 90,
    stars: mobile ? 420 : 1100,
    packetsPerPath: mobile ? 3 : 5,
    nebulaOctaves: mobile ? 3 : 5
  };
}

/** 環軌上角度 θ 的世界座標（中心 PIPELINE_CORE、繞 x 軸傾斜）。 */
export function pipelineRingPoint(theta, radius, out) {
  const r = Number.isFinite(radius) ? radius : PIPELINE_RING_R;
  const x = Math.cos(theta) * r;
  const z0 = Math.sin(theta) * r;
  const c = Math.cos(PIPELINE_RING_TILT);
  const s = Math.sin(PIPELINE_RING_TILT);
  const y = -z0 * s;
  const z = z0 * c;
  const p = out || { x: 0, y: 0, z: 0 };
  p.x = PIPELINE_CORE.x + x;
  p.y = PIPELINE_CORE.y + y;
  p.z = PIPELINE_CORE.z + z;
  return p;
}

/**
 * 一條管線的路徑點：浮台 → 開發關卡 → 沿環軌經過各關卡到目前關卡；
 * 合併階段再螺旋進奇點。回傳 [{x,y,z}]，供 CatmullRom 曲線用。
 */
export function pipelinePathPoints(padId, gate, portrait) {
  const pad = pipelinePadPlacement(padId, !!portrait);
  if (!pad) return [];
  const hs = portrait ? PIPELINE_HUB_SCALE_PORTRAIT : 1;
  const g = Math.max(0, Math.min(3, Number(gate) || 0));
  const pts = [];
  const ring = (th, r) => {
    const q = pipelineRingPoint(th, r);
    return { x: q.x * hs, y: q.y * hs, z: q.z * hs };
  };
  const start = { x: pad.x, y: pad.y + pad.h * pad.s * 0.62, z: pad.z };
  const entry = ring(PIPELINE_GATE_ANGLES[0]);
  pts.push(start);
  pts.push({ x: (start.x + entry.x) / 2, y: Math.max(start.y, entry.y) + 0.55, z: (start.z + entry.z) / 2 });
  const a0 = PIPELINE_GATE_ANGLES[0];
  const a1 = PIPELINE_GATE_ANGLES[g];
  const steps = Math.max(1, Math.round(Math.abs(a0 - a1) / 0.22));
  for (let i = 0; i <= steps; i++) {
    pts.push(ring(a0 + (a1 - a0) * (i / steps)));
  }
  if (g === 3) {
    const turns = 1.25;
    const n = 14;
    for (let i = 1; i <= n; i++) {
      const k = i / n;
      const th = a1 - k * turns * Math.PI * 2;
      const r = PIPELINE_RING_R * (1 - k) + 0.12 * k;
      pts.push(ring(th, r));
    }
  }
  return pts;
}

/** 浮台 HUD 標籤的最大字數（手機短一點）。 */
export function pipelineLabelMax(mobile) {
  return mobile ? 14 : 22;
}

function canvasTexture(w, h, draw) {
  const c = document.createElement('canvas');
  c.width = w;
  c.height = h;
  draw(c.getContext('2d'), w, h);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  return t;
}

function seeded(seed) {
  let s = seed >>> 0;
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 4294967296;
  };
}

const GLYPHS = 'アイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワン0123456789ABCDEF<>{}=+*#';

/** 資料雨字串圖：16 欄、每欄一串字（白字，顏色交給 shader）。 */
function glyphAtlasTexture() {
  const rnd = seeded(1050);
  const t = canvasTexture(256, 1024, (g, w, h) => {
    g.fillStyle = '#000';
    g.fillRect(0, 0, w, h);
    g.fillStyle = '#fff';
    g.font = 'bold 15px monospace';
    g.textAlign = 'center';
    g.textBaseline = 'top';
    const cols = 16;
    const cw = w / cols;
    for (let c = 0; c < cols; c++) {
      for (let y = 0; y < h; y += 17) {
        if (rnd() < 0.12) continue;
        g.globalAlpha = 0.55 + rnd() * 0.45;
        g.fillText(GLYPHS[Math.floor(rnd() * GLYPHS.length)], c * cw + cw / 2, y);
      }
    }
  });
  t.colorSpace = THREE.NoColorSpace;
  t.wrapT = THREE.RepeatWrapping;
  t.minFilter = THREE.LinearFilter;
  t.generateMipmaps = false;
  return t;
}

/** 渾天儀資料環上的一長條字串（可水平重複）。 */
function bandTexture(color) {
  const rnd = seeded(color.length * 97 + 3);
  const t = canvasTexture(1024, 64, (g, w, h) => {
    g.clearRect(0, 0, w, h);
    g.fillStyle = color;
    g.font = 'bold 22px monospace';
    g.textBaseline = 'middle';
    let x = 4;
    while (x < w - 10) {
      const word = Array.from({ length: 2 + Math.floor(rnd() * 6) }, () => GLYPHS[Math.floor(rnd() * GLYPHS.length)]).join('');
      g.globalAlpha = 0.5 + rnd() * 0.5;
      g.fillText(word, x, h / 2);
      x += g.measureText(word).width + 10 + rnd() * 18;
    }
    g.globalAlpha = 0.9;
    g.fillRect(0, 2, w, 2);
    g.fillRect(0, h - 4, w, 2);
  });
  t.wrapS = THREE.RepeatWrapping;
  return t;
}

function glowTexture() {
  return canvasTexture(128, 128, (g, w, h) => {
    const grd = g.createRadialGradient(w / 2, h / 2, 0, w / 2, h / 2, w / 2);
    grd.addColorStop(0, 'rgba(255,255,255,1)');
    grd.addColorStop(0.25, 'rgba(255,255,255,0.55)');
    grd.addColorStop(0.6, 'rgba(255,255,255,0.12)');
    grd.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = grd;
    g.fillRect(0, 0, w, h);
  });
}

/** 關卡 HUD 牌：霓虹框＋字。 */
function gateTexture(label) {
  return canvasTexture(256, 112, (g, w, h) => {
    g.clearRect(0, 0, w, h);
    const r = 18;
    const x = 10;
    const y = 14;
    const ww = w - 20;
    const hh = h - 28;
    g.beginPath();
    g.moveTo(x + r, y);
    g.lineTo(x + ww - r, y);
    g.quadraticCurveTo(x + ww, y, x + ww, y + r);
    g.lineTo(x + ww, y + hh - r);
    g.quadraticCurveTo(x + ww, y + hh, x + ww - r, y + hh);
    g.lineTo(x + r, y + hh);
    g.quadraticCurveTo(x, y + hh, x, y + hh - r);
    g.lineTo(x, y + r);
    g.quadraticCurveTo(x, y, x + r, y);
    g.fillStyle = 'rgba(6,24,18,0.78)';
    g.fill();
    g.shadowColor = '#3dff9a';
    g.shadowBlur = 14;
    g.lineWidth = 4;
    g.strokeStyle = '#3dff9a';
    g.stroke();
    g.shadowBlur = 10;
    g.fillStyle = '#c9ffe3';
    g.font = 'bold 50px "Noto Sans TC","PingFang TC","Microsoft JhengHei",sans-serif';
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    g.fillText(label, w / 2, h / 2 + 2);
  });
}

/** 星雲只在進房時烘一次到等距長方貼圖（之後每幀只是一次貼圖取樣）。uv 對應 SphereGeometry 的 uv。 */
const NEBULA_BAKE_VERT = /* glsl */`
varying vec2 vUv;
void main() {
  vUv = uv;
  gl_Position = vec4(position.xy, 0.0, 1.0);
}`;

function nebulaFrag(octaves) {
  return /* glsl */`
precision highp float;
varying vec2 vUv;
float hash(vec3 p) { p = fract(p * 0.3183099 + 0.1); p *= 17.0; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }
float noise(vec3 x) {
  vec3 i = floor(x); vec3 f = fract(x); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(mix(hash(i), hash(i + vec3(1,0,0)), f.x), mix(hash(i + vec3(0,1,0)), hash(i + vec3(1,1,0)), f.x), f.y),
             mix(mix(hash(i + vec3(0,0,1)), hash(i + vec3(1,0,1)), f.x), mix(hash(i + vec3(0,1,1)), hash(i + vec3(1,1,1)), f.x), f.y), f.z);
}
float fbm(vec3 p) { float v = 0.0; float a = 0.5; for (int i = 0; i < ${octaves}; i++) { v += a * noise(p); p *= 2.03; a *= 0.5; } return v; }
void main() {
  float phi = vUv.x * 6.2831853;
  float th = (1.0 - vUv.y) * 3.1415927;
  vec3 d = vec3(-cos(phi) * sin(th), cos(th), sin(phi) * sin(th));
  float n = fbm(d * 2.4 + vec3(3.1, 0.0, 1.7));
  float m = fbm(d * 4.8 - vec3(1.0, 2.0, 0.5));
  float band = exp(-pow((d.y + 0.18 + 0.25 * (n - 0.5)) * 2.6, 2.0));
  vec3 base = mix(vec3(0.008, 0.005, 0.022), vec3(0.018, 0.008, 0.045), clamp(d.y * 0.5 + 0.5, 0.0, 1.0));
  float cloud = smoothstep(0.5, 0.9, n);
  vec3 purple = vec3(0.2, 0.05, 0.36) * cloud * cloud * (0.35 + band);
  vec3 magenta = vec3(0.3, 0.04, 0.26) * smoothstep(0.62, 0.92, m) * band * 0.55;
  vec3 green = vec3(0.01, 0.14, 0.07) * smoothstep(0.64, 0.95, m) * (1.0 - band) * 0.5;
  gl_FragColor = vec4(base + purple + magenta + green, 1.0);
}`;
}

const RAIN_VERT = /* glsl */`
attribute vec3 aRain;
varying vec2 vUv;
varying vec3 vRain;
void main() {
  vUv = uv;
  vRain = aRain;
  gl_Position = projectionMatrix * modelViewMatrix * instanceMatrix * vec4(position, 1.0);
}`;

const RAIN_FRAG = /* glsl */`
precision mediump float;
uniform sampler2D uMap;
uniform float uTime;
varying vec2 vUv;
varying vec3 vRain;
void main() {
  float col = floor(vRain.x * 16.0);
  vec2 uv = vec2((col + vUv.x) / 16.0, vUv.y * 0.55 + vRain.z);
  float glyph = texture2D(uMap, uv).r;
  float head = fract(vUv.y + uTime * vRain.y + vRain.z);
  float trail = pow(head, 3.0);
  float edge = smoothstep(0.0, 0.12, vUv.y) * smoothstep(1.0, 0.82, vUv.y);
  vec3 c = mix(vec3(0.1, 0.85, 0.38), vec3(0.75, 1.0, 0.85), smoothstep(0.92, 1.0, head));
  float a = glyph * trail * edge * 0.85;
  if (a < 0.01) discard;
  gl_FragColor = vec4(c * a, a);
}`;

const DISK_VERT = /* glsl */`
varying vec2 vUv;
void main() { vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }`;

const DISK_FRAG = /* glsl */`
precision mediump float;
uniform float uTime;
uniform float uHeat;
varying vec2 vUv;
void main() {
  vec2 p = vUv * 2.0 - 1.0;
  float r = length(p);
  if (r < 0.3 || r > 1.0) discard;
  float a = atan(p.y, p.x);
  float k = (r - 0.3) / 0.7;
  float swirl = sin(a * 6.0 - uTime * 1.6 + k * 12.0) * 0.5 + 0.5;
  float streak = sin(a * 17.0 + uTime * 2.4 - k * 20.0) * 0.5 + 0.5;
  float inner = smoothstep(0.32, 0.42, r) * (1.0 - smoothstep(0.42, 1.0, r));
  vec3 hot = vec3(1.0, 0.92, 1.0);
  vec3 mid = vec3(0.68, 0.28, 1.0);
  vec3 outer = vec3(0.15, 0.95, 0.55);
  vec3 c = mix(hot, mid, smoothstep(0.0, 0.35, k));
  c = mix(c, outer, smoothstep(0.45, 1.0, k));
  float alpha = (0.35 + 0.65 * swirl) * (0.6 + 0.4 * streak) * pow(1.0 - k, 1.4) * (0.55 + 0.45 * uHeat) + inner * 0.9;
  gl_FragColor = vec4(c * alpha, alpha);
}`;

const HOLO_VERT = DISK_VERT;
const HOLO_FRAG = /* glsl */`
precision mediump float;
uniform sampler2D uMap;
uniform vec3 uTint;
uniform float uTime;
uniform float uActive;
uniform float uHolo;
varying vec2 vUv;
void main() {
  vec4 t = texture2D(uMap, vUv);
  t.a = smoothstep(0.12, 0.45, t.a);
  if (t.a < 0.02) discard;
  float scan = 0.5 + 0.5 * sin(vUv.y * 150.0 - uTime * 4.0);
  float flick = 0.94 + 0.06 * sin(uTime * 23.0 + vUv.y * 9.0);
  float grey = dot(t.rgb, vec3(0.299, 0.587, 0.114));
  float lit = mix(0.42, 1.0, uActive);
  vec3 c = mix(vec3(grey) * 0.75 + uTint * 0.12, t.rgb, mix(0.35, 1.0, uActive)) * lit;
  c += uTint * uHolo * (0.05 + 0.07 * scan) * (0.4 + 0.6 * uActive);
  float a = t.a * mix(1.0, 0.9 + 0.1 * scan, uHolo) * mix(1.0, flick, uHolo * uActive) * mix(0.72, 1.0, uActive);
  gl_FragColor = vec4(c, a);
}`;

const BEAM_FRAG = /* glsl */`
precision mediump float;
uniform vec3 uTint;
uniform float uTime;
uniform float uOn;
varying vec2 vUv;
void main() {
  float fade = pow(1.0 - vUv.y, 1.8);
  float lines = 0.88 + 0.12 * sin(vUv.y * 40.0 - uTime * 3.0);
  float side = 0.55 + 0.45 * sin(vUv.x * 6.2831 * 6.0 + uTime * 0.8);
  float a = fade * lines * side * 0.5 * uOn;
  gl_FragColor = vec4(uTint * a, a);
}`;

const PADTOP_FRAG = /* glsl */`
precision mediump float;
uniform vec3 uTint;
uniform float uTime;
uniform float uOn;
varying vec2 vUv;
void main() {
  vec2 p = vUv * 2.0 - 1.0;
  float r = length(p);
  if (r > 1.0) discard;
  float a = atan(p.y, p.x);
  float rings = smoothstep(0.03, 0.0, abs(fract(r * 4.0) - 0.5) - 0.46);
  float spokes = smoothstep(0.035, 0.0, abs(fract(a / 6.2831 * 12.0) - 0.5) - 0.465) * step(0.25, r);
  float sweep = pow(0.5 + 0.5 * cos(a - uTime * 1.3), 12.0) * step(0.2, r);
  float rim = smoothstep(0.86, 0.97, r);
  vec3 base = vec3(0.025, 0.03, 0.06);
  float glow = (rings * 0.22 + spokes * 0.1 + rim * 0.85) * (0.3 + 0.7 * uOn) + sweep * 0.32 * uOn;
  gl_FragColor = vec4(base + uTint * glow, 1.0);
}`;

function holoMaterial(map, tint, holo) {
  return new THREE.ShaderMaterial({
    uniforms: {
      uMap: { value: map },
      uTint: { value: new THREE.Color(tint) },
      uTime: { value: 0 },
      uActive: { value: 0 },
      uHolo: { value: holo ? 1 : 0 }
    },
    vertexShader: HOLO_VERT,
    fragmentShader: HOLO_FRAG,
    transparent: true,
    depthWrite: false
  });
}

function loadTexture(url) {
  return new Promise((resolve) => {
    const loader = new THREE.TextureLoader();
    loader.load(
      url,
      (tex) => {
        tex.colorSpace = THREE.SRGBColorSpace;
        tex.generateMipmaps = true;
        tex.minFilter = THREE.LinearMipmapLinearFilter;
        resolve(tex);
      },
      undefined,
      () => resolve(null)
    );
  });
}

/** 沒載到立繪時的替代：發光人形剪影（不會留白）。 */
function silhouetteTexture() {
  return canvasTexture(128, 320, (g, w, h) => {
    g.clearRect(0, 0, w, h);
    g.fillStyle = 'rgba(200,255,230,0.85)';
    g.beginPath();
    g.ellipse(w / 2, 40, 22, 27, 0, 0, Math.PI * 2);
    g.fill();
    g.beginPath();
    g.moveTo(w / 2 - 34, 78);
    g.lineTo(w / 2 + 34, 78);
    g.lineTo(w / 2 + 44, 300);
    g.lineTo(w / 2 - 44, 300);
    g.closePath();
    g.fill();
  });
}

function disposeObject(root) {
  const seenTex = new Set();
  root.traverse((obj) => {
    if (obj.geometry && typeof obj.geometry.dispose === 'function') obj.geometry.dispose();
    const raw = obj.material;
    const mats = Array.isArray(raw) ? raw : raw ? [raw] : [];
    for (const m of mats) {
      for (const key of Object.keys(m)) {
        const v = m[key];
        if (v && v.isTexture) seenTex.add(v);
      }
      if (m.uniforms) {
        for (const u of Object.values(m.uniforms)) {
          if (u && u.value && u.value.isTexture) seenTex.add(u.value);
        }
      }
      m.dispose();
    }
  });
  seenTex.forEach((t) => t.dispose());
}

function el(doc, tag, cls, text) {
  const n = doc.createElement(tag);
  if (cls) n.className = cls;
  if (text != null) n.textContent = text;
  return n;
}

function fillPipelineWorkLabel(doc, node, work, max) {
  node.textContent = '';
  if (!work) return;
  const parts = pipelineWorkLabelParts(work, max);
  if (parts.title) node.appendChild(el(doc, 'span', 'pt-pipe-tag-issue-text', parts.title));
  node.appendChild(el(doc, 'span', 'pt-pipe-tag-stage', parts.stage));
}

/**
 * 掛上管線室。
 * @param {{ host: HTMLElement, before?: Node, win?: Window, doc?: Document, reducedMotion?: boolean,
 *           onExit?: () => void, now?: () => number }} opts
 */
export async function mountPipelineRoom(opts) {
  const win = (opts && opts.win) || window;
  const doc = (opts && opts.doc) || document;
  const host = opts.host;
  const budget = pipelineRoomBudget(win, host && host.clientWidth);
  let reduced = opts && typeof opts.reducedMotion === 'boolean' ? opts.reducedMotion : prefersReducedMotion(win);
  const nowMs = () => (opts && typeof opts.now === 'function' ? opts.now() : win.performance.now());

  const root = el(doc, 'div', 'pt-pipe-room');
  root.setAttribute('data-pt-pipe-room', '');
  root.setAttribute('role', 'region');
  root.setAttribute('aria-label', '管線室：四聖獸與特助的開發管線');
  const canvas = el(doc, 'canvas', 'pt-pipe-canvas');
  canvas.setAttribute('aria-hidden', 'true');
  root.appendChild(canvas);
  const labelLayer = el(doc, 'div', 'pt-pipe-labels');
  labelLayer.setAttribute('aria-hidden', 'true');
  root.appendChild(labelLayer);
  const head = el(doc, 'div', 'pt-pipe-head');
  const headTitle = el(doc, 'p', 'pt-pipe-title', '超時空・管線室');
  const headSub = el(doc, 'p', 'pt-pipe-sub', '全員待命中');
  headSub.setAttribute('data-pt-pipe-summary', '');
  headSub.setAttribute('role', 'status');
  headSub.setAttribute('aria-live', 'polite');
  head.appendChild(headTitle);
  head.appendChild(headSub);
  root.appendChild(head);
  const srList = el(doc, 'ul', 'pt-hud-sr-only');
  srList.setAttribute('data-pt-pipe-sr', '');
  root.appendChild(srList);
  root.classList.add('is-building');
  if (opts.before && opts.before.parentNode === host) host.insertBefore(root, opts.before);
  else host.appendChild(root);

  const renderer = new THREE.WebGLRenderer({ canvas, antialias: budget.antialias, alpha: false, powerPreference: 'high-performance' });
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.setPixelRatio(budget.pixelRatio);
  renderer.setClearColor(0x04020a, 1);

  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(42, 1, 0.1, 120);
  const camTarget = new THREE.Vector3(0, 1.35, 0);
  const orbit = { yaw: 0, pitch: 0.22, dist: 10.2, userYaw: 0, userPitch: 0, zoom: 1 };
  const disposables = [];
  const glow = glowTexture();
  disposables.push(glow);

  // ---- 背景：星雲（烘一次）＋星點 ----
  const nebulaRT = new THREE.WebGLRenderTarget(budget.mobile ? 1024 : 2048, budget.mobile ? 512 : 1024, { depthBuffer: false });
  nebulaRT.texture.colorSpace = THREE.SRGBColorSpace;
  {
    const bakeScene = new THREE.Scene();
    const bakeCam = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1);
    const bakeMat = new THREE.ShaderMaterial({ vertexShader: NEBULA_BAKE_VERT, fragmentShader: nebulaFrag(budget.nebulaOctaves), depthTest: false, depthWrite: false });
    const quad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), bakeMat);
    bakeScene.add(quad);
    renderer.setRenderTarget(nebulaRT);
    renderer.render(bakeScene, bakeCam);
    renderer.setRenderTarget(null);
    quad.geometry.dispose();
    bakeMat.dispose();
  }
  disposables.push(nebulaRT);
  const nebula = new THREE.Mesh(
    new THREE.SphereGeometry(60, 48, 24),
    new THREE.MeshBasicMaterial({ map: nebulaRT.texture, side: THREE.BackSide, depthWrite: false })
  );
  nebula.renderOrder = -10;
  scene.add(nebula);

  const rnd = seeded(77);
  const starPos = new Float32Array(budget.stars * 3);
  const starCol = new Float32Array(budget.stars * 3);
  for (let i = 0; i < budget.stars; i++) {
    const u = rnd() * 2 - 1;
    const th = rnd() * Math.PI * 2;
    const rr = 26 + rnd() * 20;
    const s = Math.sqrt(1 - u * u);
    starPos[i * 3] = s * Math.cos(th) * rr;
    starPos[i * 3 + 1] = u * rr;
    starPos[i * 3 + 2] = s * Math.sin(th) * rr;
    const tint = rnd();
    const b = 0.55 + rnd() * 0.45;
    starCol[i * 3] = b * (tint < 0.2 ? 0.7 : 1);
    starCol[i * 3 + 1] = b * (tint > 0.8 ? 1 : 0.9);
    starCol[i * 3 + 2] = b;
  }
  const starGeo = new THREE.BufferGeometry();
  starGeo.setAttribute('position', new THREE.BufferAttribute(starPos, 3));
  starGeo.setAttribute('color', new THREE.BufferAttribute(starCol, 3));
  const stars = new THREE.Points(starGeo, new THREE.PointsMaterial({ size: 0.16, map: glow, vertexColors: true, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending }));
  scene.add(stars);
  await yieldToMain(win);

  // ---- 綠色資料雨（一個 InstancedMesh） ----
  const atlas = glyphAtlasTexture();
  const rainMat = new THREE.ShaderMaterial({
    uniforms: { uMap: { value: atlas }, uTime: { value: 0 } },
    vertexShader: RAIN_VERT,
    fragmentShader: RAIN_FRAG,
    transparent: true,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide
  });
  const rainGeo = new THREE.PlaneGeometry(0.32, 9, 1, 1);
  const rainAttr = new Float32Array(budget.rainColumns * 3);
  const rain = new THREE.InstancedMesh(rainGeo, rainMat, budget.rainColumns);
  const m4 = new THREE.Matrix4();
  const q = new THREE.Quaternion();
  const v3 = new THREE.Vector3();
  const sc = new THREE.Vector3(1, 1, 1);
  for (let i = 0; i < budget.rainColumns; i++) {
    // 主要放在鏡頭看得到的後半圈與兩側。
    const ang = Math.PI * (1.05 + rnd() * 0.9) + (rnd() < 0.25 ? Math.PI * 0.9 * (rnd() - 0.5) : 0);
    const rr = 8 + rnd() * 9;
    v3.set(Math.cos(ang) * rr, -0.5 + rnd() * 4.5, Math.sin(ang) * rr);
    q.setFromAxisAngle(new THREE.Vector3(0, 1, 0), -ang - Math.PI / 2);
    sc.set(1, 0.7 + rnd() * 0.7, 1);
    m4.compose(v3, q, sc);
    rain.setMatrixAt(i, m4);
    rainAttr[i * 3] = rnd();
    rainAttr[i * 3 + 1] = 0.08 + rnd() * 0.22;
    rainAttr[i * 3 + 2] = rnd();
  }
  rainGeo.setAttribute('aRain', new THREE.InstancedBufferAttribute(rainAttr, 3));
  rain.frustumCulled = false;
  scene.add(rain);
  await yieldToMain(win);

  // ---- 中央：渾天儀、奇點、吸積環（全部掛在 hub 下，直式手機整組縮小） ----
  const hub = new THREE.Group();
  scene.add(hub);
  const core = new THREE.Group();
  core.position.set(PIPELINE_CORE.x, PIPELINE_CORE.y, PIPELINE_CORE.z);
  hub.add(core);
  const ringDefs = [
    { r: 1.95, tube: 0.016, color: 0x3dff9a, rot: [Math.PI / 2, 0, 0], spin: [0, 0, 0.05] },
    { r: 1.8, tube: 0.014, color: 0xa65bff, rot: [0, 0, 0], spin: [0, 0.07, 0] },
    { r: 1.65, tube: 0.012, color: 0x3dff9a, rot: [1.1, 0.5, 0], spin: [0.04, 0, 0.03] },
    { r: 1.5, tube: 0.012, color: 0xc77dff, rot: [0.4, 1.2, 0.3], spin: [0, -0.05, 0.02] },
    { r: 2.15, tube: 0.008, color: 0x6dffc0, rot: [1.45, 0, 0.35], spin: [0, 0, -0.03] }
  ];
  const armillary = [];
  for (const d of ringDefs) {
    const m = new THREE.Mesh(
      new THREE.TorusGeometry(d.r, d.tube, 6, 160),
      new THREE.MeshBasicMaterial({ color: d.color, transparent: true, opacity: 0.85, blending: THREE.AdditiveBlending, depthWrite: false })
    );
    m.rotation.set(d.rot[0], d.rot[1], d.rot[2]);
    m.userData.spin = d.spin;
    core.add(m);
    armillary.push(m);
  }
  const bandGreen = bandTexture('#3dff9a');
  const bandPurple = bandTexture('#c38bff');
  bandGreen.repeat.set(3, 1);
  bandPurple.repeat.set(3, 1);
  const bands = [];
  for (const [tex, r, rot] of [[bandGreen, 1.72, [0.18, 0, 0.12]], [bandPurple, 1.38, [-0.5, 0, -0.35]], [bandGreen, 1.12, [1.2, 0.3, 0]]]) {
    const m = new THREE.Mesh(
      new THREE.CylinderGeometry(r, r, 0.16, 96, 1, true),
      new THREE.MeshBasicMaterial({ map: tex, transparent: true, blending: THREE.AdditiveBlending, depthWrite: false, side: THREE.DoubleSide })
    );
    m.rotation.set(rot[0], rot[1], rot[2]);
    core.add(m);
    bands.push(m);
  }
  const diskMat = new THREE.ShaderMaterial({
    uniforms: { uTime: { value: 0 }, uHeat: { value: 0 } },
    vertexShader: DISK_VERT,
    fragmentShader: DISK_FRAG,
    transparent: true,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
    side: THREE.DoubleSide
  });
  const disk = new THREE.Mesh(new THREE.PlaneGeometry(2.3, 2.3), diskMat);
  disk.rotation.x = -1.2;
  core.add(disk);
  const hole = new THREE.Mesh(new THREE.SphereGeometry(0.24, 24, 16), new THREE.MeshBasicMaterial({ color: 0x000000 }));
  hole.renderOrder = 2;
  core.add(hole);
  const photon = new THREE.Mesh(
    new THREE.TorusGeometry(0.27, 0.018, 8, 64),
    new THREE.MeshBasicMaterial({ color: 0xf2dcff, transparent: true, blending: THREE.AdditiveBlending, depthWrite: false })
  );
  core.add(photon);
  const coreGlowMat = new THREE.SpriteMaterial({ map: glow, color: 0xa25cff, transparent: true, opacity: 0.85, depthWrite: false, blending: THREE.AdditiveBlending });
  const coreGlow = new THREE.Sprite(coreGlowMat);
  coreGlow.scale.set(2.6, 2.6, 1);
  core.add(coreGlow);
  await yieldToMain(win);

  // ---- 工單環軌與四道關卡 ----
  const ringPts = [];
  for (let i = 0; i <= 160; i++) {
    const p = pipelineRingPoint((i / 160) * Math.PI * 2);
    ringPts.push(new THREE.Vector3(p.x, p.y, p.z));
  }
  const track = new THREE.Mesh(
    new THREE.TubeGeometry(new THREE.CatmullRomCurve3(ringPts, true), 160, 0.022, 6, true),
    new THREE.MeshBasicMaterial({ color: 0x2fe58c, transparent: true, opacity: 0.55, blending: THREE.AdditiveBlending, depthWrite: false })
  );
  hub.add(track);
  const gates = PIPELINE_GATES.map((label, i) => {
    const p = pipelineRingPoint(PIPELINE_GATE_ANGLES[i]);
    const tex = gateTexture(label);
    const mat = new THREE.SpriteMaterial({ map: tex, transparent: true, depthWrite: false, opacity: 0.85 });
    const s = new THREE.Sprite(mat);
    s.scale.set(1.0, 0.44, 1);
    s.position.set(p.x, p.y + 0.42, p.z);
    s.renderOrder = 5;
    hub.add(s);
    const node = new THREE.Sprite(new THREE.SpriteMaterial({ map: glow, color: 0x6dffb8, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending, opacity: 0.8 }));
    node.scale.set(0.36, 0.36, 1);
    node.position.set(p.x, p.y, p.z);
    hub.add(node);
    return { label, sprite: s, node, busy: 0 };
  });
  await yieldToMain(win);

  // ---- 浮台與角色 ----
  const figureTex = {};
  const loadedPanties = loadTexture(PIPELINE_RETURN_PANTIES_URL);
  await Promise.all(Object.keys(PIPELINE_FIGURE_URLS).map(async (id) => {
    figureTex[id] = (await loadTexture(PIPELINE_FIGURE_URLS[id])) || silhouetteTexture();
  }));
  const pantiesTex = (await loadedPanties) || null;
  const padDefs = PIPELINE_CHAINS.concat([PIPELINE_OKI]);
  const pads = {};
  const labelMax = pipelineLabelMax(budget.mobile);
  for (const def of padDefs) {
    const lay = pipelinePadPlacement(def.id, false);
    const isOki = def.id === 'oki';
    const g = new THREE.Group();
    g.position.set(lay.x, lay.y, lay.z);
    scene.add(g);
    const tint = new THREE.Color(def.color);
    const segs = isOki ? 6 : 48;
    const topMat = new THREE.ShaderMaterial({
      uniforms: { uTint: { value: tint.clone() }, uTime: { value: 0 }, uOn: { value: 0 } },
      vertexShader: DISK_VERT,
      fragmentShader: PADTOP_FRAG
    });
    const top = new THREE.Mesh(new THREE.CircleGeometry(lay.r, segs), topMat);
    top.rotation.x = -Math.PI / 2;
    top.position.y = 0.001;
    g.add(top);
    const sideMat = new THREE.MeshBasicMaterial({ color: 0x0b0f1c });
    const side = new THREE.Mesh(new THREE.CylinderGeometry(lay.r, lay.r * 0.96, 0.14, segs, 1, true), sideMat);
    side.position.y = -0.07;
    g.add(side);
    const under = new THREE.Mesh(new THREE.ConeGeometry(lay.r * 0.92, isOki ? 0.5 : 0.9, segs, 1, true), new THREE.MeshBasicMaterial({ color: 0x080a14, side: THREE.DoubleSide }));
    under.rotation.x = Math.PI;
    under.position.y = isOki ? -0.39 : -0.59;
    g.add(under);
    const edgeMat = new THREE.MeshBasicMaterial({ color: def.color, transparent: true, opacity: 0.4, blending: THREE.AdditiveBlending, depthWrite: false });
    const edge = new THREE.Mesh(new THREE.TorusGeometry(lay.r, 0.028, 6, segs === 6 ? 6 : 96), edgeMat);
    edge.rotation.x = Math.PI / 2;
    if (isOki) edge.rotation.z = Math.PI / 6;
    g.add(edge);
    const lowEdge = new THREE.Mesh(new THREE.TorusGeometry(lay.r * 0.96, 0.014, 4, segs === 6 ? 6 : 64), edgeMat);
    lowEdge.rotation.x = Math.PI / 2;
    if (isOki) lowEdge.rotation.z = Math.PI / 6;
    lowEdge.position.y = -0.14;
    g.add(lowEdge);
    let beam = null;
    if (!isOki) {
      beam = new THREE.Mesh(
        new THREE.CylinderGeometry(lay.r * 0.62, lay.r * 0.86, lay.h * 1.08, 40, 1, true),
        new THREE.ShaderMaterial({
          uniforms: { uTint: { value: tint.clone() }, uTime: { value: 0 }, uOn: { value: 0 } },
          vertexShader: DISK_VERT,
          fragmentShader: BEAM_FRAG,
          transparent: true,
          depthWrite: false,
          blending: THREE.AdditiveBlending,
          side: THREE.DoubleSide
        })
      );
      beam.position.y = (lay.h * 1.08) / 2;
      g.add(beam);
    } else {
      // Oki 的小控制台：一塊斜放的全息螢幕。
      const scr = new THREE.Mesh(
        new THREE.PlaneGeometry(0.62, 0.36),
        new THREE.MeshBasicMaterial({ map: bandGreen, color: 0x7dffc4, transparent: true, opacity: 0.5, blending: THREE.AdditiveBlending, depthWrite: false, side: THREE.DoubleSide })
      );
      scr.position.set(0.62, 0.9, 0.12);
      scr.rotation.set(-0.35, -0.6, 0);
      g.add(scr);
    }
    const tex = figureTex[def.id];
    const img = tex.image || {};
    const aspect = img.width && img.height ? img.width / img.height : 0.55;
    const fig = new THREE.Mesh(new THREE.PlaneGeometry(lay.h * aspect, lay.h), holoMaterial(tex, def.color, !isOki));
    fig.position.y = lay.h / 2 + (isOki ? 0.0 : -0.1);
    fig.renderOrder = 4;
    g.add(fig);
    const halo = new THREE.Sprite(new THREE.SpriteMaterial({ map: glow, color: def.color, transparent: true, opacity: 0.0, depthWrite: false, blending: THREE.AdditiveBlending }));
    halo.scale.set(lay.r * 3, lay.r * 1.1, 1);
    halo.position.y = 0.05;
    g.add(halo);

    const label = el(doc, 'div', 'pt-pipe-tag' + (isOki ? ' is-oki' : ''));
    label.style.setProperty('--pt-pipe-color', def.css);
    label.setAttribute('data-pt-pipe-tag', def.id);
    const nameEl = el(doc, 'span', 'pt-pipe-tag-name', def.name);
    const stEl = el(doc, 'span', 'pt-pipe-tag-state', isOki ? '休息中' : '待命');
    const issueEl = el(doc, 'span', 'pt-pipe-tag-issue', '');
    const worksEl = el(doc, 'ul', 'pt-pipe-tag-works');
    const queueHead = el(doc, 'div', 'pt-pipe-tag-qh', '排隊中');
    const queueEl = el(doc, 'ul', 'pt-pipe-tag-queue');
    worksEl.hidden = true;
    queueHead.hidden = true;
    queueEl.hidden = true;
    label.appendChild(nameEl);
    label.appendChild(stEl);
    label.appendChild(issueEl);
    label.appendChild(worksEl);
    label.appendChild(queueHead);
    label.appendChild(queueEl);
    labelLayer.appendChild(label);
    pads[def.id] = {
      def, lay, isOki, group: g, topMat, edgeMat, beam, fig, halo, label, stEl, issueEl, worksEl, queueHead, queueEl,
      on: 0, target: 0, bobPhase: rnd() * Math.PI * 2, anchor: new THREE.Vector3()
    };
  }
  await yieldToMain(win);

  // ---- 光點（所有管線共用一個 Points） ----
  const maxPaths = padDefs.length;
  const maxPackets = maxPaths * budget.packetsPerPath;
  const pktPos = new Float32Array(maxPackets * 3);
  const pktCol = new Float32Array(maxPackets * 3);
  const pktGeo = new THREE.BufferGeometry();
  pktGeo.setAttribute('position', new THREE.BufferAttribute(pktPos, 3));
  pktGeo.setAttribute('color', new THREE.BufferAttribute(pktCol, 3));
  pktGeo.setDrawRange(0, 0);
  const packets = new THREE.Points(pktGeo, new THREE.PointsMaterial({ size: budget.mobile ? 0.34 : 0.3, map: glow, vertexColors: true, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending }));
  packets.frustumCulled = false;
  packets.renderOrder = 6;
  scene.add(packets);
  const pathGroup = new THREE.Group();
  scene.add(pathGroup);
  let paths = [];

  let portrait = false;
  let returnPortal = null;
  function applyLayout(nextPortrait) {
    portrait = !!nextPortrait;
    hub.scale.setScalar(portrait ? PIPELINE_HUB_SCALE_PORTRAIT : 1);
    for (const def of padDefs) {
      const pad = pads[def.id];
      pad.place = pipelinePadPlacement(def.id, portrait);
      pad.group.position.set(pad.place.x, pad.place.y, pad.place.z);
      pad.group.scale.setScalar(pad.place.s);
    }
    if (returnPortal && typeof returnPortal.setPlacement === 'function') {
      returnPortal.setPlacement(pipelineReturnPortalPlacement(portrait));
    }
  }
  for (const def of padDefs) pads[def.id].place = pipelinePadPlacement(def.id, false);
  returnPortal = buildPipelineReturnPortal({
    parent: scene,
    placement: pipelineReturnPortalPlacement(false),
    texture: pantiesTex
  });

  let view = null;
  let running = false;
  let raf = 0;
  let dirty = true;
  let destroyed = false;
  let t0 = nowMs();
  let frozenT = 12.0;
  let lastFrame = t0;
  const tmp = new THREE.Vector3();
  const tmpColor = new THREE.Color();

  function rebuildPaths() {
    for (const child of pathGroup.children.slice()) {
      pathGroup.remove(child);
      child.geometry.dispose();
      child.material.dispose();
    }
    paths = [];
    if (!view) return;
    const list = view.pads.concat([view.oki]);
    for (const p of list) {
      if (!p || !p.active) continue;
      const pts = pipelinePathPoints(p.id, p.gate, portrait).map((o) => new THREE.Vector3(o.x, o.y, o.z));
      if (pts.length < 2) continue;
      const curve = new THREE.CatmullRomCurve3(pts, false, 'centripetal');
      const line = new THREE.Line(
        new THREE.BufferGeometry().setFromPoints(curve.getSpacedPoints(90)),
        new THREE.LineBasicMaterial({ color: p.color, transparent: true, opacity: 0.45, blending: THREE.AdditiveBlending, depthWrite: false })
      );
      pathGroup.add(line);
      paths.push({ curve, color: new THREE.Color(p.color), speed: p.gate === 3 ? 0.12 : 0.085, merging: p.gate === 3 });
    }
  }

  function paintLabels() {
    const list = view ? view.pads.concat([view.oki]) : [];
    const items = [];
    for (const def of padDefs) {
      const pad = pads[def.id];
      const pv = list.find((p) => p && p.id === def.id);
      const active = !!(pv && pv.active);
      pad.target = active ? 1 : 0;
      const queuePreview = pipelineQueuePreview(pv && pv.queue, 3);
      const state = active ? pipelinePadStatusText(pv) : (queuePreview.shown.length ? '排隊中' : (pad.isOki ? '休息中' : '待命'));
      pad.stEl.textContent = state;
      const primary = active && pv && Array.isArray(pv.work) && pv.work[0] ? pv.work[0] : null;
      pad.issueEl.textContent = '';
      if (primary) fillPipelineWorkLabel(doc, pad.issueEl, primary, labelMax);
      else if (active && pv && pv.tag) pad.issueEl.appendChild(el(doc, 'span', 'pt-pipe-tag-issue-text', Array.from(pv.tag).slice(0, labelMax).join('') + (Array.from(pv.tag).length > labelMax ? '…' : '')));
      pad.issueEl.hidden = pad.issueEl.childNodes.length === 0;
      const extraWork = primary && pv.work.length > 1 ? pv.work.slice(1) : [];
      const workPreview = pipelineWorkPreview(extraWork, 2);
      pad.worksEl.textContent = '';
      for (const w of workPreview.shown) {
        const li = el(doc, 'li', null);
        fillPipelineWorkLabel(doc, li, w, labelMax);
        pad.worksEl.appendChild(li);
      }
      if (workPreview.extra) pad.worksEl.appendChild(el(doc, 'li', 'pt-pipe-tag-more', '+' + workPreview.extra));
      pad.worksEl.hidden = workPreview.shown.length === 0;
      pad.queueEl.textContent = '';
      for (const q of queuePreview.shown) {
        const text = Array.from(q.tag || '').slice(0, labelMax).join('') + (Array.from(q.tag || '').length > labelMax ? '…' : '');
        pad.queueEl.appendChild(el(doc, 'li', null, text));
      }
      if (queuePreview.extra) pad.queueEl.appendChild(el(doc, 'li', 'pt-pipe-tag-more', '+' + queuePreview.extra));
      pad.queueHead.hidden = queuePreview.shown.length === 0;
      pad.queueEl.hidden = queuePreview.shown.length === 0;
      pad.label.classList.toggle('is-active', active || queuePreview.shown.length > 0);
      pad.label.classList.toggle('is-fail', !!(pv && pv.work && pv.work[0] && pv.work[0].failed));
      pad.label.classList.toggle('has-queue', queuePreview.shown.length > 0);
      pad.labelW = 0;
      const queueHint = queuePreview.shown.length ? '，排隊 ' + (queuePreview.shown.length + queuePreview.extra) + ' 張' : '';
      const workLines = active && pv && Array.isArray(pv.work)
        ? pv.work.map((w) => pipelineWorkLabelText(w, labelMax)).filter(Boolean)
        : [];
      items.push(def.name + '：' + state + (workLines.length ? '，' + workLines.join('，') : '') + queueHint);
    }
    headSub.textContent = pipelineSummaryText(view);
    srList.textContent = '';
    for (const line of items) srList.appendChild(el(doc, 'li', null, line));
    for (const gate of gates) gate.busy = 0;
    for (const p of list) {
      for (const g of pipelinePadGates(p)) {
        if (gates[g]) gates[g].busy += 1;
      }
    }
  }

  function setStatus(next) {
    view = next || null;
    rebuildPaths();
    paintLabels();
    if (reduced) {
      for (const def of padDefs) pads[def.id].on = pads[def.id].target;
    }
    dirty = true;
    start();
  }

  function resize() {
    const w = Math.max(1, root.clientWidth || host.clientWidth || 1);
    const h = Math.max(1, root.clientHeight || host.clientHeight || 1);
    renderer.setPixelRatio(budget.pixelRatio);
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    // 直式手機：拉遠、加大 fov，讓四座浮台都進畫面。
    const nextPortrait = w / h < 0.85;
    camera.fov = nextPortrait ? 60 : 42;
    orbit.dist = nextPortrait ? 9.4 + Math.max(0, 0.5 - w / h) * 8 : 10.2;
    orbit.pitch = nextPortrait ? 0.16 : 0.22;
    camTarget.y = nextPortrait ? 0.95 : 1.45;
    camera.updateProjectionMatrix();
    if (nextPortrait !== portrait) {
      applyLayout(nextPortrait);
      rebuildPaths();
    }
    dirty = true;
  }

  function applyCamera(t) {
    const sway = reduced ? 0 : Math.sin(t * 0.07) * 0.12;
    const yaw = orbit.userYaw + sway;
    const pitch = Math.max(-0.05, Math.min(0.62, orbit.pitch + orbit.userPitch));
    const d = orbit.dist * orbit.zoom;
    camera.position.set(
      camTarget.x + Math.sin(yaw) * Math.cos(pitch) * d,
      camTarget.y + Math.sin(pitch) * d,
      camTarget.z + Math.cos(yaw) * Math.cos(pitch) * d
    );
    camera.lookAt(camTarget);
  }

  function placeLabels(w, h) {
    for (const def of padDefs) {
      const pad = pads[def.id];
      pad.anchor.set(0, pad.lay.h + 0.12, 0);
      pad.group.localToWorld(pad.anchor);
      tmp.copy(pad.anchor).project(camera);
      const visible = tmp.z < 1 && tmp.x > -1.2 && tmp.x < 1.2 && tmp.y > -1.2 && tmp.y < 1.2;
      // 標籤寬度只在文字變了之後量一次，左右夾在畫面內。
      if (!pad.labelW) {
        pad.labelW = pad.label.offsetWidth || 0;
        pad.labelH = pad.label.offsetHeight || 0;
      }
      const half = pad.labelW / 2 + 6;
      let x = Math.max(half, Math.min(w - half, (tmp.x * 0.5 + 0.5) * w));
      const y = Math.max((pad.labelH || 0) + 6, (-tmp.y * 0.5 + 0.5) * h);
      // 直式手機：右上角是樓層／下載按鈕，靠上的標籤往左讓開。
      if (portrait && y - (pad.labelH || 0) < 132) x = Math.min(x, w - 84 - half);
      pad.label.style.transform = 'translate(-50%, -100%) translate(' + x.toFixed(1) + 'px,' + y.toFixed(1) + 'px)';
      pad.label.style.visibility = visible ? 'visible' : 'hidden';
    }
  }

  function frame(tsMs) {
    raf = 0;
    if (destroyed || !running) return;
    const now = Number.isFinite(tsMs) ? tsMs : nowMs();
    const fadeDt = Math.max(0, (now - lastFrame) / 1000);
    const dt = Math.min(0.1, fadeDt);
    lastFrame = now;
    const t = reduced ? frozenT : (now - t0) / 1000;
    let animating = !reduced;
    // 平台亮暗漸變。
    for (const def of padDefs) {
      const pad = pads[def.id];
      const k = reduced ? 1 : 1 - Math.exp(-fadeDt * 3);
      const prev = pad.on;
      pad.on += (pad.target - pad.on) * k;
      if (Math.abs(pad.target - pad.on) < 0.002) pad.on = pad.target;
      if (pad.on !== prev) animating = true;
      const on = pad.on;
      pad.topMat.uniforms.uOn.value = on;
      pad.topMat.uniforms.uTime.value = t;
      pad.edgeMat.opacity = 0.22 + 0.7 * on;
      pad.halo.material.opacity = 0.08 + 0.5 * on;
      if (pad.beam) {
        pad.beam.material.uniforms.uOn.value = 0.12 + 0.88 * on;
        pad.beam.material.uniforms.uTime.value = t;
      }
      pad.fig.material.uniforms.uActive.value = on;
      pad.fig.material.uniforms.uTime.value = t;
      const bob = reduced ? 0 : Math.sin(t * 0.8 + pad.bobPhase) * 0.05;
      pad.group.position.y = pad.place.y + bob;
      // 立牌只繞 y 軸面向鏡頭。
      pad.fig.rotation.y = Math.atan2(camera.position.x - pad.group.position.x, camera.position.z - pad.group.position.z);
    }
    for (const m of armillary) {
      const s = m.userData.spin;
      if (!reduced) {
        m.rotation.x += s[0] * dt;
        m.rotation.y += s[1] * dt;
        m.rotation.z += s[2] * dt;
      }
    }
    if (!reduced) {
      bands[0].rotation.y += dt * 0.12;
      bands[1].rotation.y -= dt * 0.09;
      bands[2].rotation.y += dt * 0.07;
      bandGreen.offset.x = (bandGreen.offset.x + dt * 0.02) % 1;
      bandPurple.offset.x = (bandPurple.offset.x - dt * 0.015) % 1;
      stars.rotation.y += dt * 0.004;
    }
    const heat = view ? Math.min(1, (view.activeCount || 0) / 3) : 0;
    diskMat.uniforms.uTime.value = t;
    diskMat.uniforms.uHeat.value = heat;
    coreGlowMat.opacity = 0.55 + 0.3 * heat + (reduced ? 0 : 0.08 * Math.sin(t * 1.7));
    rainMat.uniforms.uTime.value = t;
    for (const gate of gates) {
      const pulse = gate.busy ? 0.82 + (reduced ? 0.18 : 0.18 * Math.sin(t * 3.2)) : 0.5;
      gate.sprite.material.opacity = pulse;
      gate.node.material.opacity = gate.busy ? 1 : 0.4;
      const s = gate.busy ? 0.5 : 0.32;
      gate.node.scale.set(s, s, 1);
    }
    // 光點沿路徑跑（合併中的會在奇點附近收束）。
    let n = 0;
    const per = budget.packetsPerPath;
    for (const path of paths) {
      for (let i = 0; i < per; i++) {
        const u = (t * path.speed + i / per) % 1;
        path.curve.getPointAt(u, tmp);
        pktPos[n * 3] = tmp.x;
        pktPos[n * 3 + 1] = tmp.y;
        pktPos[n * 3 + 2] = tmp.z;
        const fade = Math.min(1, u * 8) * Math.min(1, (1 - u) * 6);
        tmpColor.copy(path.color).multiplyScalar(0.35 + 0.65 * fade);
        pktCol[n * 3] = tmpColor.r;
        pktCol[n * 3 + 1] = tmpColor.g;
        pktCol[n * 3 + 2] = tmpColor.b;
        n++;
      }
    }
    pktGeo.setDrawRange(0, n);
    pktGeo.attributes.position.needsUpdate = true;
    pktGeo.attributes.color.needsUpdate = true;
    if (returnPortal && typeof returnPortal.tick === 'function') returnPortal.tick(nowMs(), reduced);
    applyCamera(t);
    renderer.render(scene, camera);
    const w = root.clientWidth || 1;
    const h = root.clientHeight || 1;
    placeLabels(w, h);
    dirty = false;
    if (animating || dirty) raf = win.requestAnimationFrame(frame);
  }

  function start() {
    if (destroyed || !running || raf) return;
    if (doc.hidden) return;
    raf = win.requestAnimationFrame(frame);
  }

  function stop() {
    if (raf) win.cancelAnimationFrame(raf);
    raf = 0;
  }

  // ---- 互動：拖曳轉視角、滾輪／雙指縮放；點回程門離開 ----
  let drag = null;
  const pointers = new Map();
  let pinch0 = 0;
  let pinchZoom = 1;
  let portalDown = null;
  const portalRay = new THREE.Raycaster();
  const portalNdc = new THREE.Vector2();
  function portalHitAt(clientX, clientY) {
    if (!returnPortal || !returnPortal.group) return false;
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return false;
    portalNdc.x = ((clientX - rect.left) / rect.width) * 2 - 1;
    portalNdc.y = -((clientY - rect.top) / rect.height) * 2 + 1;
    camera.updateMatrixWorld(true);
    portalRay.setFromCamera(portalNdc, camera);
    const hits = portalRay.intersectObject(returnPortal.group, true);
    return !!(hits && hits.length);
  }
  function paintPortalHover(clientX, clientY) {
    if (pointers.size > 0) return;
    const hit = portalHitAt(clientX, clientY);
    canvas.style.cursor = hit ? 'pointer' : '';
    canvas.title = hit ? PORTAL_HINT_BACK : '';
    if (returnPortal && typeof returnPortal.setHovered === 'function') returnPortal.setHovered(hit);
  }
  function onDown(ev) {
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (pointers.size === 2) {
      const [a, b] = Array.from(pointers.values());
      pinch0 = Math.hypot(a.x - b.x, a.y - b.y);
      pinchZoom = orbit.zoom;
      drag = null;
      portalDown = null;
    } else {
      const onPortal = portalHitAt(ev.clientX, ev.clientY);
      portalDown = onPortal ? { x: ev.clientX, y: ev.clientY, role: PORTAL_ROLE_RETURN } : null;
      drag = onPortal ? null : { x: ev.clientX, y: ev.clientY, yaw: orbit.userYaw, pitch: orbit.userPitch };
    }
    if (canvas.setPointerCapture) {
      try { canvas.setPointerCapture(ev.pointerId); } catch (_e) { /* 略過 */ }
    }
  }
  function onMove(ev) {
    if (!pointers.has(ev.pointerId)) {
      paintPortalHover(ev.clientX, ev.clientY);
      return;
    }
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (pointers.size === 2 && pinch0 > 0) {
      const [a, b] = Array.from(pointers.values());
      const d = Math.hypot(a.x - b.x, a.y - b.y);
      // 手指張開＝拉近（距離倍率變小）。
      orbit.zoom = Math.max(0.7, Math.min(1.35, pinchZoom * (pinch0 / Math.max(1, d))));
    } else if (drag) {
      const w = root.clientWidth || 800;
      orbit.userYaw = Math.max(-0.75, Math.min(0.75, drag.yaw - ((ev.clientX - drag.x) / w) * 1.6));
      orbit.userPitch = Math.max(-0.25, Math.min(0.35, drag.pitch + ((ev.clientY - drag.y) / w) * 1.2));
    }
    dirty = true;
    start();
  }
  function onUp(ev) {
    const startClick = portalDown;
    pointers.delete(ev.pointerId);
    if (pointers.size < 2) pinch0 = 0;
    if (pointers.size === 0) {
      drag = null;
      portalDown = null;
      if (startClick && Math.hypot(ev.clientX - startClick.x, ev.clientY - startClick.y) < 12 && portalHitAt(ev.clientX, ev.clientY)) {
        if (opts && typeof opts.onExit === 'function') opts.onExit();
      } else {
        paintPortalHover(ev.clientX, ev.clientY);
      }
    }
  }
  function onWheel(ev) {
    if (ev.cancelable) ev.preventDefault();
    orbit.zoom = Math.max(0.7, Math.min(1.35, orbit.zoom * (ev.deltaY > 0 ? 1.06 : 1 / 1.06)));
    dirty = true;
    start();
  }
  function onVisibility() {
    if (doc.hidden) stop();
    else {
      lastFrame = nowMs();
      dirty = true;
      start();
    }
  }
  canvas.addEventListener('pointerdown', onDown);
  canvas.addEventListener('pointermove', onMove);
  canvas.addEventListener('pointerup', onUp);
  canvas.addEventListener('pointercancel', onUp);
  canvas.addEventListener('wheel', onWheel, { passive: false });
  doc.addEventListener('visibilitychange', onVisibility);
  win.addEventListener('resize', resize);
  let ro = null;
  if (typeof win.ResizeObserver === 'function') {
    ro = new win.ResizeObserver(() => {
      resize();
      start();
    });
    ro.observe(root);
  }

  resize();
  setStatus(null);

  const room = {
    root,
    canvas,
    renderer,
    scene,
    camera,
    budget,
    setStatus,
    resize,
    /** 過場關掉前：編譯 shader、上傳貼圖、先畫幾幀，然後淡入。 */
    async warmUp() {
      for (const t of Object.values(figureTex).concat([atlas, glow, bandGreen, bandPurple, pantiesTex]).filter(Boolean)) {
        try { renderer.initTexture(t); } catch (_e) { /* 略過 */ }
      }
      applyCamera(reduced ? frozenT : 0);
      await warmWebGLRenderer(renderer, scene, camera, win, { frames: 2 });
      root.classList.remove('is-building');
    },
    setActive(next) {
      running = !!next;
      root.hidden = !running;
      if (running) {
        lastFrame = nowMs();
        dirty = true;
        resize();
        start();
      } else stop();
    },
    setReducedMotion(next) {
      reduced = !!next;
      dirty = true;
      start();
    },
    isAnimating() {
      return !!raf;
    },
    getReturnPortal() {
      return returnPortal;
    },
    getInfo() {
      return {
        paths: paths.length,
        packets: pktGeo.drawRange.count,
        rainColumns: budget.rainColumns,
        stars: budget.stars,
        pixelRatio: renderer.getPixelRatio(),
        calls: renderer.info.render.calls,
        triangles: renderer.info.render.triangles,
        geometries: renderer.info.memory.geometries,
        textures: renderer.info.memory.textures
      };
    },
    destroy() {
      if (destroyed) return;
      destroyed = true;
      running = false;
      stop();
      canvas.removeEventListener('pointerdown', onDown);
      canvas.removeEventListener('pointermove', onMove);
      canvas.removeEventListener('pointerup', onUp);
      canvas.removeEventListener('pointercancel', onUp);
      canvas.removeEventListener('wheel', onWheel);
      doc.removeEventListener('visibilitychange', onVisibility);
      win.removeEventListener('resize', resize);
      if (ro) ro.disconnect();
      disposeObject(scene);
      for (const t of disposables) t.dispose();
      renderer.dispose();
      try { renderer.forceContextLoss(); } catch (_e) { /* 略過 */ }
      canvas.style.cursor = '';
      canvas.title = '';
      if (root.parentNode) root.parentNode.removeChild(root);
    }
  };
  running = true;
  return room;
}
