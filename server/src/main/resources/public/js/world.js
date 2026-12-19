/**
 * 東方古鎮（/world）：Three.js 月夜水鄉 3D 場景。
 * three 與 BufferGeometryUtils 都用站內 js/vendor 的本地副本，符合 CSP script-src 'self'。
 */
import * as THREE from './vendor/three.module.min.js';
import { mergeGeometries } from './vendor/BufferGeometryUtils.js';

/* ───────── 場景尺寸（單位：公尺） ───────── */
export const LAYOUT = {
  waterHalf: 5.0,      // 河道半寬
  bankOuter: 12.6,     // 青石板街外側（建築立面）
  streetY: 0.55,       // 街面高度
  canalBottom: -1.7,
  bridgeZ: 6.0,        // 石拱橋中心
  bridgeHalfZ: 2.3,    // 橋面半寬
  bridgeTop: 2.75,     // 橋頂高度
  archHalf: 4.6,       // 橋洞半寬
  zMin: -34,
  zMax: 46,
  archwayZ: -15.5,     // 古牌坊（左岸街上）
  eye: 1.68
};

const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const lerp = (a, b, t) => a + (b - a) * t;
const smooth = (a, b, x) => { const t = clamp((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t); };

/** 石拱橋橋面高度（沿 x）。 */
export function bridgeDeckY(x) {
  const L = LAYOUT;
  const t = clamp(Math.abs(x) / (L.bankOuter + 0.6), 0, 1);
  return L.streetY + (L.bridgeTop - L.streetY) * Math.pow(Math.cos(t * Math.PI / 2), 1.25);
}

/** 玩家腳下地面高度：街上或橋上（含橋兩端的引道）。 */
export function groundHeight(x, z) {
  const L = LAYOUT;
  const dz = Math.abs(z - L.bridgeZ);
  if (dz > L.bridgeHalfZ + 2.2 || Math.abs(x) > L.bankOuter + 0.6) return L.streetY;
  const deck = bridgeDeckY(x);
  if (dz <= L.bridgeHalfZ) return deck;
  const k = 1 - smooth(L.bridgeHalfZ, L.bridgeHalfZ + 2.2, dz);
  return L.streetY + (deck - L.streetY) * k;
}

/** 是否可以站立：兩岸青石板街，或石拱橋橋面。 */
export function isWalkable(x, z) {
  const L = LAYOUT;
  if (z < L.zMin || z > L.zMax) return false;
  const ax = Math.abs(x);
  const onStreet = ax >= L.waterHalf + 0.4 && ax <= L.bankOuter - 0.35;
  if (onStreet) return true;
  const onBridge = Math.abs(z - L.bridgeZ) <= L.bridgeHalfZ - 0.35 && ax <= L.bankOuter - 0.35;
  return onBridge;
}

/* ───────── 程序化貼圖 ───────── */
function canvasTexture(w, h, draw, repeat) {
  const c = document.createElement('canvas');
  c.width = w; c.height = h;
  draw(c.getContext('2d'), w, h);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  t.wrapS = t.wrapT = THREE.RepeatWrapping;
  if (repeat) t.repeat.set(repeat[0], repeat[1]);
  t.anisotropy = 4;
  return t;
}

function noise(ctx, w, h, n, alpha, light) {
  for (let i = 0; i < n; i++) {
    const v = Math.floor(Math.random() * 255);
    ctx.fillStyle = light ? 'rgba(' + v + ',' + v + ',' + v + ',' + alpha + ')' : 'rgba(0,0,0,' + (Math.random() * alpha) + ')';
    ctx.fillRect(Math.random() * w, Math.random() * h, 1 + Math.random() * 3, 1 + Math.random() * 3);
  }
}

function flagstoneTexture() {
  return canvasTexture(512, 512, (ctx, w, h) => {
    ctx.fillStyle = '#3b3f48';
    ctx.fillRect(0, 0, w, h);
    const rows = 6, rh = h / rows;
    for (let r = 0; r < rows; r++) {
      let x = (r % 2) * -40;
      while (x < w) {
        const cw = 70 + Math.random() * 60;
        const g = 92 + Math.random() * 34;
        ctx.fillStyle = 'rgb(' + Math.floor(g * 0.92) + ',' + Math.floor(g * 0.97) + ',' + Math.floor(g * 1.06) + ')';
        ctx.fillRect(x + 3, r * rh + 3, cw - 6, rh - 6);
        x += cw;
      }
    }
    noise(ctx, w, h, 2600, 0.18, true);
  }, [3, 16]);
}

function stoneTexture() {
  return canvasTexture(256, 256, (ctx, w, h) => {
    ctx.fillStyle = '#8a8478';
    ctx.fillRect(0, 0, w, h);
    const rows = 5, rh = h / rows;
    for (let r = 0; r < rows; r++) {
      let x = (r % 2) * -30;
      while (x < w) {
        const cw = 50 + Math.random() * 30;
        const g = 130 + Math.random() * 30;
        ctx.fillStyle = 'rgb(' + g + ',' + Math.floor(g * 0.97) + ',' + Math.floor(g * 0.88) + ')';
        ctx.fillRect(x + 2, r * rh + 2, cw - 4, rh - 4);
        x += cw;
      }
    }
    noise(ctx, w, h, 1600, 0.2, true);
  }, [2, 2]);
}

function roofTexture() {
  return canvasTexture(256, 256, (ctx, w, h) => {
    ctx.fillStyle = '#1c1f27';
    ctx.fillRect(0, 0, w, h);
    const cols = 12, cw = w / cols;
    for (let c = 0; c < cols; c++) {
      const g = 34 + Math.random() * 16;
      const grad = ctx.createLinearGradient(c * cw, 0, (c + 1) * cw, 0);
      grad.addColorStop(0, '#0e1015');
      grad.addColorStop(0.35, 'rgb(' + (g + 22) + ',' + (g + 26) + ',' + (g + 34) + ')');
      grad.addColorStop(1, '#12141a');
      ctx.fillStyle = grad;
      ctx.fillRect(c * cw, 0, cw, h);
      for (let y = 0; y < h; y += 32) {
        ctx.fillStyle = 'rgba(0,0,0,0.55)';
        ctx.fillRect(c * cw, y, cw, 3);
      }
    }
    noise(ctx, w, h, 900, 0.15, true);
  }, [3, 2]);
}

function woodTexture() {
  return canvasTexture(256, 256, (ctx, w, h) => {
    ctx.fillStyle = '#4a2c1c';
    ctx.fillRect(0, 0, w, h);
    for (let x = 0; x < w; x += 32) {
      ctx.fillStyle = 'rgba(0,0,0,' + (0.15 + Math.random() * 0.25) + ')';
      ctx.fillRect(x, 0, 2, h);
    }
    for (let i = 0; i < 60; i++) {
      ctx.strokeStyle = 'rgba(20,8,4,' + (0.08 + Math.random() * 0.15) + ')';
      ctx.beginPath();
      const x = Math.random() * w;
      ctx.moveTo(x, 0);
      ctx.bezierCurveTo(x + 6, h * 0.3, x - 6, h * 0.6, x + 3, h);
      ctx.stroke();
    }
  }, [2, 1]);
}

/** 暖光窗格：木格窗透出暖黃光。 */
function latticeTexture() {
  return canvasTexture(128, 128, (ctx, w, h) => {
    const g = ctx.createRadialGradient(w / 2, h / 2, 4, w / 2, h / 2, w * 0.7);
    g.addColorStop(0, '#fff1c4');
    g.addColorStop(0.6, '#ffc46a');
    g.addColorStop(1, '#e88a32');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, w, h);
    ctx.fillStyle = '#3a1d0e';
    ctx.fillRect(0, 0, w, 7); ctx.fillRect(0, h - 7, w, 7);
    ctx.fillRect(0, 0, 7, h); ctx.fillRect(w - 7, 0, 7, h);
    ctx.fillStyle = '#4a2612';
    for (let i = 1; i < 5; i++) {
      ctx.fillRect(i * w / 5 - 2, 0, 4, h);
      ctx.fillRect(0, i * h / 5 - 2, w, 4);
    }
    ctx.fillRect(w / 2 - 3, 0, 6, h);
  });
}

function radialTexture(stops) {
  return canvasTexture(128, 128, (ctx, w, h) => {
    const g = ctx.createRadialGradient(w / 2, h / 2, 0, w / 2, h / 2, w / 2);
    for (const [o, c] of stops) g.addColorStop(o, c);
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, w, h);
  });
}

function plaqueTexture(text, bg, fg) {
  const t = canvasTexture(256, 96, (ctx, w, h) => {
    ctx.fillStyle = bg;
    ctx.fillRect(0, 0, w, h);
    ctx.strokeStyle = '#e8c46a';
    ctx.lineWidth = 6;
    ctx.strokeRect(6, 6, w - 12, h - 12);
    ctx.fillStyle = fg;
    ctx.font = 'bold 58px "Noto Serif CJK TC", "Songti TC", "PMingLiU", serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    const chars = Array.from(text);
    chars.forEach((ch, i) => ctx.fillText(ch, w * (i + 0.5) / chars.length, h / 2 + 3));
  });
  t.wrapS = t.wrapT = THREE.ClampToEdgeWrapping;
  return t;
}

function shopSignTexture(text) {
  const t = canvasTexture(64, 192, (ctx, w, h) => {
    ctx.fillStyle = '#efe3c4';
    ctx.fillRect(0, 0, w, h);
    ctx.strokeStyle = '#6b3a1a';
    ctx.lineWidth = 4;
    ctx.strokeRect(3, 3, w - 6, h - 6);
    ctx.fillStyle = '#1c1c1c';
    ctx.font = 'bold 44px "Noto Serif CJK TC", "Songti TC", "PMingLiU", serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    Array.from(text).forEach((ch, i) => ctx.fillText(ch, w / 2, 36 + i * 58));
  });
  t.wrapS = t.wrapT = THREE.ClampToEdgeWrapping;
  return t;
}

/* ───────── 幾何小工具：把幾何轉成非索引並套上變換，方便合併 ───────── */
function xform(geo, pos, rot, scale) {
  const g = geo.index ? geo.toNonIndexed() : geo.clone();
  const m = new THREE.Matrix4();
  const q = new THREE.Quaternion();
  if (rot) {
    if (rot.isQuaternion) q.copy(rot); else q.setFromEuler(rot);
  }
  m.compose(new THREE.Vector3(pos ? pos[0] : 0, pos ? pos[1] : 0, pos ? pos[2] : 0), q,
    new THREE.Vector3(scale ? scale[0] : 1, scale ? scale[1] : 1, scale ? scale[2] : 1));
  g.applyMatrix4(m);
  if (!g.getAttribute('uv')) {
    g.setAttribute('uv', new THREE.BufferAttribute(new Float32Array(g.getAttribute('position').count * 2), 2));
  }
  return g;
}

function box(w, h, d, pos, rot) { return xform(new THREE.BoxGeometry(w, h, d), pos, rot); }
function cyl(rt, rb, h, seg, pos, rot) { return xform(new THREE.CylinderGeometry(rt, rb, h, seg), pos, rot); }

function merged(list) {
  const clean = list.filter(Boolean).map((g) => {
    for (const name of Object.keys(g.attributes)) {
      if (!['position', 'normal', 'uv'].includes(name)) g.deleteAttribute(name);
    }
    return g;
  });
  return mergeGeometries(clean, false);
}

/**
 * 中式屋頂：屋脊沿 Z，兩坡沿 X 向下，簷口四角向上翹起（飛簷翹角）。
 * halfX 含出簷，halfZ 含出簷。
 */
export function roofGeometry(halfX, halfZ, rise, lift, thick) {
  const NU = 14, NV = 12;
  const pos = [], uv = [], idx = [];
  const surf = (u, v) => {
    const x = u * halfX;
    const z = v * halfZ;
    const au = Math.abs(u), av = Math.abs(v);
    const slope = rise * Math.pow(1 - au, 1.35);
    const corner = lift * Math.pow(au, 3.0) * (0.25 + 0.75 * Math.pow(av, 2.4));
    const endLift = lift * 0.35 * Math.pow(av, 6.0) * (1 - au);
    return [x, slope + corner + endLift, z];
  };
  for (let layer = 0; layer < 2; layer++) {
    for (let j = 0; j <= NV; j++) {
      for (let i = 0; i <= NU; i++) {
        const u = -1 + 2 * i / NU, v = -1 + 2 * j / NV;
        const p = surf(u, v);
        pos.push(p[0], p[1] - layer * thick, p[2]);
        uv.push((u + 1) * halfX / 3, (v + 1) * halfZ / 3);
      }
    }
  }
  const stride = NU + 1;
  const per = stride * (NV + 1);
  for (let layer = 0; layer < 2; layer++) {
    for (let j = 0; j < NV; j++) {
      for (let i = 0; i < NU; i++) {
        const a = layer * per + j * stride + i, b = a + 1, c = a + stride, d = c + 1;
        if (layer === 0) idx.push(a, c, b, b, c, d); else idx.push(a, b, c, b, d, c);
      }
    }
  }
  // 簷口側邊封邊
  const edge = (i0, j0, i1, j1) => {
    const a = j0 * stride + i0, b = j1 * stride + i1;
    idx.push(a, a + per, b, b, a + per, b + per);
  };
  for (let i = 0; i < NU; i++) { edge(i, 0, i + 1, 0); edge(i + 1, NV, i, NV); }
  for (let j = 0; j < NV; j++) { edge(0, j + 1, 0, j); edge(NU, j, NU, j + 1); }
  const g = new THREE.BufferGeometry();
  g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
  g.setAttribute('uv', new THREE.Float32BufferAttribute(uv, 2));
  g.setIndex(idx);
  g.computeVertexNormals();
  return g;
}

/* ───────── 主程式 ───────── */
function boot() {
  const canvas = document.getElementById('worldCanvas');
  const loading = document.querySelector('[data-world-loading]');
  const fallback = document.querySelector('[data-world-fallback]');
  const hud = document.querySelector('[data-world-hud]');

  let renderer;
  try {
    renderer = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: 'high-performance' });
  } catch (e) {
    renderer = null;
  }
  if (!renderer || !renderer.getContext()) {
    if (loading) loading.classList.add('is-done');
    if (fallback) fallback.hidden = false;
    if (hud) hud.hidden = true;
    return;
  }
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.75));
  renderer.setSize(window.innerWidth, window.innerHeight);
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.2;

  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(62, window.innerWidth / window.innerHeight, 0.1, 1400);
  const L = LAYOUT;

  const clock = new THREE.Clock();
  const timeUniforms = [];   // 需要 uTime 的材質
  const duskUniforms = [];   // 需要 uDusk 的材質

  /* ── 天空圓頂 ── */
  const skyMat = new THREE.ShaderMaterial({
    side: THREE.BackSide,
    depthWrite: false,
    fog: false,
    uniforms: {
      uDusk: { value: 0 },
      uTime: { value: 0 },
      uNightTop: { value: new THREE.Color('#03061a') },
      uNightHorizon: { value: new THREE.Color('#1d2f63') },
      uDuskTop: { value: new THREE.Color('#1c2456') },
      uDuskHorizon: { value: new THREE.Color('#f08a4a') },
      uSunDir: { value: new THREE.Vector3(-0.25, 0.06, 0.96).normalize() }
    },
    vertexShader: 'varying vec3 vDir; void main(){ vDir = position; vec4 p = projectionMatrix * modelViewMatrix * vec4(position,1.0); gl_Position = p.xyww; }',
    fragmentShader: [
      'uniform float uDusk; uniform vec3 uNightTop; uniform vec3 uNightHorizon; uniform vec3 uDuskTop; uniform vec3 uDuskHorizon; uniform vec3 uSunDir;',
      'varying vec3 vDir;',
      'void main(){',
      '  vec3 d = normalize(vDir);',
      '  float h = clamp(d.y, 0.0, 1.0);',
      '  vec3 night = mix(uNightHorizon, uNightTop, pow(h, 0.55));',
      '  vec3 dusk = mix(uDuskHorizon, uDuskTop, pow(h, 0.5));',
      '  dusk = mix(dusk, vec3(0.95,0.45,0.42), (1.0 - smoothstep(0.0, 0.25, h)) * 0.35);',
      '  vec3 col = mix(night, dusk, uDusk);',
      '  float s = max(dot(d, uSunDir), 0.0);',
      '  col += uDusk * (vec3(1.0,0.55,0.25) * pow(s, 6.0) * 0.55 + vec3(1.0,0.8,0.5) * pow(s, 60.0) * 0.8);',
      '  float below = smoothstep(0.0, -0.12, d.y);',
      '  col = mix(col, mix(uNightHorizon, uDuskHorizon, uDusk) * 0.6, below);',
      '  gl_FragColor = vec4(col, 1.0);',
      '}'
    ].join('\n')
  });
  const sky = new THREE.Mesh(new THREE.SphereGeometry(900, 32, 16), skyMat);
  sky.renderOrder = -10;
  scene.add(sky);
  duskUniforms.push(skyMat.uniforms.uDusk);

  /* ── 星星 ── */
  const starCount = 900;
  const starPos = new Float32Array(starCount * 3);
  const starPhase = new Float32Array(starCount);
  const starSize = new Float32Array(starCount);
  for (let i = 0; i < starCount; i++) {
    const a = Math.random() * Math.PI * 2;
    const y = 0.04 + Math.random() * 0.96;
    const r = Math.sqrt(1 - y * y);
    starPos[i * 3] = Math.cos(a) * r * 820;
    starPos[i * 3 + 1] = y * 820;
    starPos[i * 3 + 2] = Math.sin(a) * r * 820;
    starPhase[i] = Math.random() * Math.PI * 2;
    starSize[i] = 1.2 + Math.random() * 2.4;
  }
  const starGeo = new THREE.BufferGeometry();
  starGeo.setAttribute('position', new THREE.BufferAttribute(starPos, 3));
  starGeo.setAttribute('aPhase', new THREE.BufferAttribute(starPhase, 1));
  starGeo.setAttribute('aSize', new THREE.BufferAttribute(starSize, 1));
  const starMat = new THREE.ShaderMaterial({
    transparent: true, depthWrite: false, fog: false,
    uniforms: { uTime: { value: 0 }, uDusk: { value: 0 }, uPix: { value: renderer.getPixelRatio() } },
    vertexShader: 'attribute float aPhase; attribute float aSize; uniform float uTime; uniform float uPix; varying float vA; void main(){ vA = 0.45 + 0.55 * sin(uTime * (1.2 + aPhase * 0.3) + aPhase * 7.0); gl_PointSize = aSize * uPix * (0.8 + 0.3 * vA); gl_Position = projectionMatrix * modelViewMatrix * vec4(position,1.0); }',
    fragmentShader: 'uniform float uDusk; varying float vA; void main(){ vec2 p = gl_PointCoord - 0.5; float d = length(p); if (d > 0.5) discard; float a = smoothstep(0.5, 0.05, d) * vA * (1.0 - uDusk * 0.92); gl_FragColor = vec4(vec3(0.85,0.9,1.0), a); }'
  });
  const stars = new THREE.Points(starGeo, starMat);
  stars.renderOrder = -9;
  scene.add(stars);
  timeUniforms.push(starMat.uniforms.uTime);
  duskUniforms.push(starMat.uniforms.uDusk);

  /* ── 月亮與光暈 ── */
  const moonDir = new THREE.Vector3(0.2, 0.35, 0.92).normalize();
  const moonTex = canvasTexture(256, 256, (ctx, w, h) => {
    const g = ctx.createRadialGradient(w * 0.45, h * 0.42, 10, w / 2, h / 2, w / 2);
    g.addColorStop(0, '#fffdf2');
    g.addColorStop(0.8, '#f3ecd2');
    g.addColorStop(1, '#d9d2b8');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, w, h);
    for (let i = 0; i < 26; i++) {
      const r = 6 + Math.random() * 22;
      ctx.fillStyle = 'rgba(170,165,145,' + (0.08 + Math.random() * 0.14) + ')';
      ctx.beginPath();
      ctx.arc(Math.random() * w, Math.random() * h, r, 0, Math.PI * 2);
      ctx.fill();
    }
  });
  const moon = new THREE.Mesh(new THREE.CircleGeometry(44, 48), new THREE.MeshBasicMaterial({ map: moonTex, fog: false, transparent: true }));
  moon.position.copy(moonDir).multiplyScalar(780);
  moon.lookAt(0, 0, 0);
  moon.renderOrder = -8;
  scene.add(moon);
  const glowTex = radialTexture([[0, 'rgba(255,255,240,0.95)'], [0.18, 'rgba(220,230,255,0.45)'], [0.45, 'rgba(160,190,255,0.14)'], [1, 'rgba(120,150,255,0)']]);
  const moonGlow = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowTex, transparent: true, depthWrite: false, fog: false, blending: THREE.AdditiveBlending }));
  moonGlow.position.copy(moon.position);
  moonGlow.scale.set(280, 280, 1);
  moonGlow.renderOrder = -8;
  scene.add(moonGlow);

  // 黃昏夕陽
  const sunDir = skyMat.uniforms.uSunDir.value;
  const sunGlowTex = radialTexture([[0, 'rgba(255,240,200,1)'], [0.12, 'rgba(255,190,110,0.9)'], [0.35, 'rgba(255,110,60,0.35)'], [1, 'rgba(255,80,40,0)']]);
  const sunGlow = new THREE.Sprite(new THREE.SpriteMaterial({ map: sunGlowTex, transparent: true, depthWrite: false, fog: false, blending: THREE.AdditiveBlending, opacity: 0 }));
  sunGlow.position.copy(sunDir).multiplyScalar(780);
  sunGlow.scale.set(330, 330, 1);
  sunGlow.renderOrder = -8;
  sunGlow.visible = false;
  scene.add(sunGlow);

  /* ── 遠山（水墨剪影，三層） ── */
  const mountainMats = [];
  function mountainLayer(radius, baseY, height, color, seed, zShift) {
    const seg = 220;
    const pos = [], idx = [];
    for (let i = 0; i <= seg; i++) {
      const a = i / seg * Math.PI * 2;
      const n = Math.sin(a * 3 + seed) * 0.5 + Math.sin(a * 7 + seed * 2.1) * 0.3 + Math.sin(a * 13 + seed * 0.7) * 0.18 + Math.sin(a * 29 + seed) * 0.08;
      const top = baseY + height * (0.55 + 0.45 * n) * (0.75 + 0.25 * Math.sin(a * 2 + seed * 3));
      const x = Math.cos(a) * radius, z = Math.sin(a) * radius + zShift;
      pos.push(x, -30, z, x, top, z);
    }
    for (let i = 0; i < seg; i++) {
      const a = i * 2, b = a + 1, c = a + 2, d = a + 3;
      idx.push(a, c, b, b, c, d);
    }
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
    g.setIndex(idx);
    const m = new THREE.MeshBasicMaterial({ color, fog: false, side: THREE.DoubleSide });
    mountainMats.push({ m, night: new THREE.Color(color) });
    const mesh = new THREE.Mesh(g, m);
    mesh.renderOrder = -7 + mountainMats.length * 0.1;
    scene.add(mesh);
  }
  mountainLayer(700, 10, 150, '#1a2752', 1.3, 0);
  mountainLayer(560, 0, 105, '#121c40', 4.1, 0);
  mountainLayer(420, -6, 62, '#0b122c', 7.7, 0);

  /* ── 霧 ── */
  scene.fog = new THREE.FogExp2('#16234a', 0.0105);

  /* ── 燈光 ── */
  const hemi = new THREE.HemisphereLight('#8fa6e6', '#2a2230', 1.15);
  scene.add(hemi);
  const moonLight = new THREE.DirectionalLight('#c9d8ff', 1.55);
  moonLight.position.copy(moonDir).multiplyScalar(80);
  scene.add(moonLight);
  const ambient = new THREE.AmbientLight('#4a5688', 0.7);
  scene.add(ambient);

  /* ── 材質 ── */
  const texFlag = flagstoneTexture();
  const texStone = stoneTexture();
  const texRoof = roofTexture();
  const texWood = woodTexture();
  const texLattice = latticeTexture();
  const matFlag = new THREE.MeshStandardMaterial({ map: texFlag, roughness: 0.92 });
  const matStone = new THREE.MeshStandardMaterial({ map: texStone, roughness: 0.88 });
  const matRoof = new THREE.MeshStandardMaterial({ map: texRoof, roughness: 0.7, metalness: 0.05, side: THREE.DoubleSide });
  const matWood = new THREE.MeshStandardMaterial({ map: texWood, roughness: 0.8, color: '#b08a70' });
  const matWall = new THREE.MeshStandardMaterial({ map: texWood, roughness: 0.85, color: '#8c6a55' });
  const matPlaster = new THREE.MeshStandardMaterial({ color: '#b9b0a0', roughness: 0.95 });
  const matColumn = new THREE.MeshStandardMaterial({ color: '#8e2218', roughness: 0.55 });
  const matDarkWood = new THREE.MeshStandardMaterial({ color: '#3a2116', roughness: 0.8 });
  const matLattice = new THREE.MeshStandardMaterial({ map: texLattice, emissive: '#ffffff', emissiveMap: texLattice, emissiveIntensity: 1.35, roughness: 0.6 });
  const matRidge = new THREE.MeshStandardMaterial({ color: '#262a33', roughness: 0.7 });

  const statics = { flag: [], stone: [], roof: [], wood: [], wall: [], plaster: [], column: [], dark: [], lattice: [], ridge: [] };

  /* ── 河道、堤岸、青石板街 ── */
  const len = L.zMax - L.zMin + 30;
  const midZ = (L.zMax + L.zMin) / 2;
  // 河床
  statics.stone.push(box(L.waterHalf * 2, 0.3, len, [0, L.canalBottom - 0.15, midZ]));
  for (const s of [-1, 1]) {
    // 堤岸石牆
    statics.stone.push(box(0.5, L.streetY - L.canalBottom + 0.1, len, [s * (L.waterHalf + 0.25), (L.streetY + L.canalBottom) / 2, midZ]));
    // 堤頂壓邊石
    statics.stone.push(box(0.75, 0.22, len, [s * (L.waterHalf + 0.3), L.streetY + 0.08, midZ]));
    // 青石板街
    const sw = L.bankOuter - L.waterHalf - 0.5;
    statics.flag.push(box(sw, 0.2, len, [s * (L.waterHalf + 0.5 + sw / 2), L.streetY - 0.1, midZ]));
    // 建築地基
    statics.stone.push(box(14, L.streetY + 0.25, len, [s * (L.bankOuter + 7), (L.streetY + 0.25) / 2 - 0.3, midZ]));
  }

  /* ── 水面 ── */
  const waterMat = new THREE.ShaderMaterial({
    transparent: false,
    uniforms: {
      uTime: { value: 0 },
      uDusk: { value: 0 },
      uMoonDir: { value: moonDir.clone() },
      uSunDir: { value: sunDir.clone() },
      uFogColor: { value: new THREE.Color('#16234a') },
      uFogDensity: { value: 0.0105 }
    },
    vertexShader: 'varying vec3 vW; void main(){ vec4 w = modelMatrix * vec4(position,1.0); vW = w.xyz; gl_Position = projectionMatrix * viewMatrix * w; }',
    fragmentShader: [
      'uniform float uTime; uniform float uDusk; uniform vec3 uMoonDir; uniform vec3 uSunDir; uniform vec3 uFogColor; uniform float uFogDensity;',
      'varying vec3 vW;',
      'float wave(vec2 p, vec2 d, float f, float sp){ return sin(dot(p, d) * f + uTime * sp); }',
      'void main(){',
      '  vec2 p = vW.xz;',
      '  float e = 0.08;',
      '  float h0 = wave(p, vec2(0.8,0.6), 1.7, 1.1) * 0.5 + wave(p, vec2(-0.5,0.9), 3.1, 1.7) * 0.3 + wave(p, vec2(0.2,-1.0), 5.3, 2.3) * 0.2 + wave(p, vec2(1.0,0.1), 9.0, 3.1) * 0.08;',
      '  float hx = wave(p + vec2(e,0.0), vec2(0.8,0.6), 1.7, 1.1) * 0.5 + wave(p + vec2(e,0.0), vec2(-0.5,0.9), 3.1, 1.7) * 0.3 + wave(p + vec2(e,0.0), vec2(0.2,-1.0), 5.3, 2.3) * 0.2 + wave(p + vec2(e,0.0), vec2(1.0,0.1), 9.0, 3.1) * 0.08;',
      '  float hz = wave(p + vec2(0.0,e), vec2(0.8,0.6), 1.7, 1.1) * 0.5 + wave(p + vec2(0.0,e), vec2(-0.5,0.9), 3.1, 1.7) * 0.3 + wave(p + vec2(0.0,e), vec2(0.2,-1.0), 5.3, 2.3) * 0.2 + wave(p + vec2(0.0,e), vec2(1.0,0.1), 9.0, 3.1) * 0.08;',
      '  vec3 n = normalize(vec3(-(hx - h0) / e * 0.22, 1.0, -(hz - h0) / e * 0.22));',
      '  vec3 v = normalize(cameraPosition - vW);',
      '  float fres = pow(1.0 - max(dot(n, v), 0.0), 3.0);',
      '  vec3 deep = mix(vec3(0.015,0.035,0.09), vec3(0.07,0.04,0.07), uDusk);',
      '  vec3 skyN = mix(vec3(0.11,0.18,0.38), vec3(0.75,0.38,0.26), uDusk);',
      '  vec3 col = mix(deep, skyN, 0.25 + fres * 0.6);',
      '  vec3 rm = reflect(-v, n);',
      '  float moonS = pow(max(dot(rm, uMoonDir), 0.0), 180.0);',
      '  float moonW = pow(max(dot(rm, uMoonDir), 0.0), 18.0);',
      '  col += (1.0 - uDusk * 0.85) * (vec3(0.95,0.97,1.0) * moonS * 2.2 + vec3(0.5,0.6,0.9) * moonW * 0.18);',
      '  float sunS = pow(max(dot(rm, uSunDir), 0.0), 60.0);',
      '  col += uDusk * vec3(1.0,0.6,0.3) * sunS * 1.4;',
      // 兩岸燈籠的暖色倒影：靠近岸邊、沿河道拉長的閃爍光帶
      '  float bank = smoothstep(1.2, 5.0, abs(p.x));',
      '  float stripes = 0.5 + 0.5 * sin(p.y * 0.0 + p.x * 2.0 + h0 * 4.0);',
      '  float lampZ = pow(0.5 + 0.5 * sin(p.y * 0.55 + h0 * 2.5), 6.0) + pow(0.5 + 0.5 * sin(p.y * 0.31 + 1.7 + h0 * 2.0), 8.0);',
      '  col += vec3(1.0, 0.48, 0.16) * bank * lampZ * (0.35 + stripes * 0.3) * (0.8 + uDusk * 0.1);',
      '  float dist = length(cameraPosition - vW);',
      '  float fogF = 1.0 - exp(-uFogDensity * uFogDensity * dist * dist);',
      '  col = mix(col, uFogColor, fogF);',
      '  gl_FragColor = vec4(col, 1.0);',
      '}'
    ].join('\n')
  });
  const water = new THREE.Mesh(new THREE.PlaneGeometry(L.waterHalf * 2 + 0.1, len, 1, 1), waterMat);
  water.rotation.x = -Math.PI / 2;
  water.position.set(0, -0.35, midZ);
  scene.add(water);
  timeUniforms.push(waterMat.uniforms.uTime);
  duskUniforms.push(waterMat.uniforms.uDusk);

  /* ── 石拱橋 ── */
  {
    const bz = L.bridgeZ;
    const halfLen = L.bankOuter + 0.6;
    const shape = new THREE.Shape();
    const N = 40;
    shape.moveTo(-halfLen, L.streetY - 0.05);
    for (let i = 0; i <= N; i++) {
      const x = -halfLen + 2 * halfLen * i / N;
      shape.lineTo(x, bridgeDeckY(x));
    }
    for (let i = N; i >= 0; i--) {
      const x = -halfLen + 2 * halfLen * i / N;
      shape.lineTo(x, bridgeDeckY(x) - 0.55);
    }
    shape.closePath();
    // 橋洞（拱）
    const hole = new THREE.Path();
    const R = L.archHalf;
    hole.moveTo(-R, L.canalBottom - 0.2);
    hole.absarc(0, -0.55, R, Math.PI, 0, true);
    hole.lineTo(R, L.canalBottom - 0.2);
    hole.closePath();
    shape.holes.push(hole);
    // 兩側小拱（造型）
    for (const s of [-1, 1]) {
      const small = new THREE.Path();
      const cx = s * 9.2, r = 1.5;
      small.moveTo(cx - r, L.canalBottom - 0.2);
      small.absarc(cx, -0.3, r, Math.PI, 0, true);
      small.lineTo(cx + r, L.canalBottom - 0.2);
      small.closePath();
      shape.holes.push(small);
    }
    const geo = new THREE.ExtrudeGeometry(shape, { depth: L.bridgeHalfZ * 2, bevelEnabled: false, curveSegments: 28 });
    geo.translate(0, 0, bz - L.bridgeHalfZ);
    const uvs = geo.getAttribute('uv');
    for (let i = 0; i < uvs.count; i++) uvs.setXY(i, uvs.getX(i) * 0.35, uvs.getY(i) * 0.35);
    statics.stone.push(geo.index ? geo.toNonIndexed() : geo);

    // 欄杆：望柱 + 欄板，跟著橋面弧度
    const posts = 9;
    for (const s of [-1, 1]) {
      const zz = bz + s * (L.bridgeHalfZ - 0.18);
      for (let i = 0; i <= posts; i++) {
        const x = -halfLen + 0.3 + (2 * halfLen - 0.6) * i / posts;
        const y = bridgeDeckY(x);
        statics.stone.push(box(0.26, 1.15, 0.26, [x, y + 0.57, zz]));
        statics.stone.push(box(0.34, 0.16, 0.34, [x, y + 1.2, zz]));
        if (i < posts) {
          const x2 = -halfLen + 0.3 + (2 * halfLen - 0.6) * (i + 1) / posts;
          const xm = (x + x2) / 2;
          const ym = bridgeDeckY(xm);
          const ang = Math.atan2(bridgeDeckY(x2) - bridgeDeckY(x), x2 - x);
          const seg = x2 - x - 0.26;
          statics.stone.push(box(seg, 0.62, 0.14, [xm, ym + 0.5, zz], new THREE.Euler(0, 0, ang)));
          statics.stone.push(box(seg + 0.05, 0.12, 0.22, [xm, ym + 0.86, zz], new THREE.Euler(0, 0, ang)));
        }
      }
    }
  }

  /* ── 建築 ── */
  const lanternSpots = [];   // {x,y,z,color,scale,sway}
  const glowSpots = [];
  const shopSigns = ['茶樓', '酒坊', '客棧', '綢緞', '藥鋪', '書坊', '糕餅', '碼頭'];

  function addRoof(cx, baseY, cz, halfX, halfZ, rise, lift, rotY) {
    const g = roofGeometry(halfX, halfZ, rise, lift, 0.16);
    if (rotY) g.rotateY(rotY);
    g.translate(cx, baseY, cz);
    statics.roof.push(g.index ? g.toNonIndexed() : g);
    // 屋脊
    const ridge = box(0.34, 0.3, halfZ * 2 + 0.2, [0, baseY + rise + 0.08, 0]);
    if (rotY) ridge.rotateY(rotY);
    ridge.translate(cx, 0, cz);
    statics.ridge.push(ridge);
    // 翹角上的小飾角
    for (const sx of [-1, 1]) for (const sz of [-1, 1]) {
      const tip = new THREE.Vector3(sx * halfX, rise * 0 + lift * 1.0 + 0.12, sz * halfZ);
      if (rotY) tip.applyAxisAngle(new THREE.Vector3(0, 1, 0), rotY);
      statics.ridge.push(cyl(0.02, 0.09, 0.42, 5, [cx + tip.x, baseY + tip.y + 0.12, cz + tip.z], new THREE.Euler(sz * -0.35, 0, sx * 0.35)));
    }
  }

  /**
   * 臨河樓房。side = -1 左岸 / +1 右岸；front 面向河道。
   */
  function building(side, z0, width, opt) {
    const o = opt || {};
    const depth = o.depth || 7;
    const floors = o.floors || 2;
    const frontX = side * L.bankOuter;
    const cx = frontX + side * depth / 2;
    const cz = z0 + width / 2;
    const base = L.streetY;
    const h1 = 3.3, h2 = 3.0;
    const total = floors === 2 ? h1 + h2 : h1 + 0.4;
    // 主體
    (o.plaster ? statics.plaster : statics.wall).push(box(depth, total, width, [cx, base + total / 2, cz]));
    // 一樓：面向河道的柱子、門板
    const colX = frontX - side * 0.25;
    const ncol = Math.max(2, Math.round(width / 2.2));
    for (let i = 0; i <= ncol; i++) {
      const z = z0 + 0.25 + (width - 0.5) * i / ncol;
      statics.column.push(cyl(0.15, 0.17, h1, 8, [colX, base + h1 / 2, z]));
    }
    // 門板／店面
    statics.dark.push(box(0.12, 2.5, width - 0.8, [frontX - side * 0.02, base + 1.25, cz]));
    // 一樓暖光窗
    const wins = Math.max(1, Math.floor(width / 2.6));
    for (let i = 0; i < wins; i++) {
      const z = z0 + width * (i + 0.5) / wins;
      if (Math.abs(z - cz) < 0.9 && o.door !== false) continue;
      statics.lattice.push(box(0.06, 1.5, 1.3, [frontX - side * 0.1, base + 1.65, z]));
    }
    // 門口暖光
    if (o.door !== false) statics.lattice.push(box(0.06, 2.3, 1.2, [frontX - side * 0.1, base + 1.15, cz]));
    // 樓層分隔
    if (floors === 2) {
      statics.dark.push(box(depth + 0.9, 0.22, width + 0.5, [cx - side * 0.35, base + h1 + 0.05, cz]));
      // 二樓窗格
      const w2 = Math.max(1, Math.floor(width / 2.0));
      for (let i = 0; i < w2; i++) {
        const z = z0 + width * (i + 0.5) / w2;
        statics.lattice.push(box(0.06, 1.6, 1.25, [frontX - side * 0.06, base + h1 + 1.55, z]));
      }
      // 二樓欄杆（美人靠）
      if (o.balcony) {
        statics.column.push(box(0.08, 0.08, width - 0.3, [frontX - side * 0.75, base + h1 + 0.95, cz]));
        for (let i = 0; i <= ncol; i++) {
          const z = z0 + 0.25 + (width - 0.5) * i / ncol;
          statics.column.push(box(0.07, 0.85, 0.07, [frontX - side * 0.75, base + h1 + 0.55, z]));
        }
      }
    }
    // 屋頂
    addRoof(cx - side * 0.3, base + total, cz, depth / 2 + 1.25, width / 2 + 0.9, o.rise || 2.1, o.lift || 0.85, 0);
    // 簷下燈籠
    const nl = Math.max(1, Math.round(width / 3.2));
    for (let i = 0; i < nl; i++) {
      const z = z0 + width * (i + 0.5) / nl;
      const red = (i + Math.round(z0)) % 2 === 0;
      lanternSpots.push({ x: frontX - side * 1.05, y: base + h1 - 0.55, z, color: red ? 'red' : 'amber', scale: 1, sway: Math.random() * 6.28 });
    }
    // 招牌
    if (o.sign) {
      const t = shopSignTexture(o.sign);
      const sign = new THREE.Mesh(new THREE.PlaneGeometry(0.62, 1.9), new THREE.MeshStandardMaterial({ map: t, roughness: 0.8, emissive: '#55442a', emissiveIntensity: 0.35 }));
      sign.position.set(frontX - side * 1.35, base + h1 + 0.6, z0 + width - 0.9);
      sign.rotation.y = side < 0 ? Math.PI / 2 : -Math.PI / 2;
      scene.add(sign);
      statics.dark.push(box(0.08, 0.08, 0.9, [frontX - side * 0.9, base + h1 + 1.6, z0 + width - 0.9]));
    }
  }

  // 左岸
  const leftRows = [[-34, 8, { floors: 2, sign: shopSigns[0] }], [-25.6, 7, { floors: 2, balcony: true }], [-18.2, 6.5, { floors: 1, plaster: true }],
    [-11.2, 8, { floors: 2, sign: shopSigns[2] }], [-2.8, 6.5, { floors: 2, balcony: true }], [4, 0, null], [9.4, 7.5, { floors: 2, sign: shopSigns[4] }],
    [17.3, 8, { floors: 2, balcony: true }], [25.7, 7, { floors: 1 }], [33.1, 8, { floors: 2, sign: shopSigns[6] }], [41.5, 6, { floors: 2 }]];
  // 右岸
  const rightRows = [[-34, 7, { floors: 2, balcony: true }], [-26.6, 8, { floors: 2, sign: shopSigns[1] }], [-18.2, 7, { floors: 1 }],
    [-10.8, 7.5, { floors: 2, sign: shopSigns[3] }], [-2.9, 8, { floors: 2, balcony: true }], [5.5, 8, { floors: 2 }], [13.9, 7, { floors: 1, plaster: true, sign: shopSigns[5] }],
    [21.3, 8.5, { floors: 2, balcony: true }], [30.2, 7, { floors: 2, sign: shopSigns[7] }], [37.6, 9, { floors: 2 }]];
  for (const [z, w, o] of leftRows) if (o) building(-1, z, w, o);
  for (const [z, w, o] of rightRows) if (o) building(1, z, w, o);

  // 遠處河道盡頭的樓閣（鎮口）
  for (const s of [-1, 1]) {
    building(s, 47.5, 10, { floors: 2, depth: 8 });
    building(s, -46, 10, { floors: 2, depth: 8 });
  }

  /* ── 古牌坊（左岸街上，跨街而立） ── */
  const archway = { x: -(L.waterHalf + 0.5 + L.bankOuter) / 2, z: L.archwayZ };
  {
    const ax = archway.x, az = archway.z;
    const halfSpan = 3.3;
    for (const s of [-1, 1]) {
      const px = ax + s * halfSpan;
      statics.stone.push(box(0.9, 0.5, 0.9, [px, L.streetY + 0.25, az]));
      statics.column.push(cyl(0.26, 0.3, 5.6, 10, [px, L.streetY + 0.5 + 2.8, az]));
      // 抱鼓石
      statics.stone.push(cyl(0.42, 0.46, 0.3, 12, [px + s * 0.55, L.streetY + 0.45, az], new THREE.Euler(Math.PI / 2, 0, 0)));
      // 外側小柱
      const ox = ax + s * (halfSpan + 1.4);
      statics.stone.push(box(0.7, 0.4, 0.7, [ox, L.streetY + 0.2, az]));
      statics.column.push(cyl(0.22, 0.25, 4.2, 10, [ox, L.streetY + 0.4 + 2.1, az]));
      addRoof(ox, L.streetY + 4.6, az, 1.25, 1.35, 0.8, 0.45, Math.PI / 2);
    }
    // 額枋
    statics.column.push(box(halfSpan * 2 + 0.6, 0.42, 0.5, [ax, L.streetY + 5.25, az]));
    statics.column.push(box(halfSpan * 2 + 0.6, 0.34, 0.46, [ax, L.streetY + 4.15, az]));
    // 兩側次間額枋
    for (const s of [-1, 1]) statics.column.push(box(1.6, 0.34, 0.4, [ax + s * (halfSpan + 0.7), L.streetY + 4.3, az]));
    // 匾額
    const plaque = new THREE.Mesh(new THREE.PlaneGeometry(2.6, 0.95), new THREE.MeshStandardMaterial({
      map: plaqueTexture('東方古鎮', '#1a1208', '#ffd978'), emissive: '#ffffff', emissiveMap: plaqueTexture('東方古鎮', '#1a1208', '#ffd978'),
      emissiveIntensity: 0.9, roughness: 0.6
    }));
    plaque.position.set(ax, L.streetY + 4.72, az - 0.27);
    plaque.rotation.y = Math.PI;
    scene.add(plaque);
    const plaque2 = plaque.clone();
    plaque2.position.z = az + 0.27;
    plaque2.rotation.y = 0;
    scene.add(plaque2);
    // 主樓頂
    addRoof(ax, L.streetY + 5.5, az, 1.7, halfSpan + 1.2, 1.25, 0.7, Math.PI / 2);
    lanternSpots.push({ x: ax - 1.6, y: L.streetY + 3.75, z: az, color: 'red', scale: 1.1, sway: 1 });
    lanternSpots.push({ x: ax + 1.6, y: L.streetY + 3.75, z: az, color: 'red', scale: 1.1, sway: 3 });
  }

  /* ── 傳送印記（牌坊旁） ── */
  const portalGroup = new THREE.Group();
  const portalPos = new THREE.Vector3(archway.x + 0.1, L.streetY, archway.z - 5.2);
  portalGroup.position.copy(portalPos);
  scene.add(portalGroup);
  const ringMat = new THREE.MeshBasicMaterial({ color: '#7ff6ff', transparent: true, opacity: 0.95, blending: THREE.AdditiveBlending, depthWrite: false });
  const ring = new THREE.Mesh(new THREE.TorusGeometry(1.35, 0.07, 10, 64), ringMat);
  ring.position.y = 1.75;
  portalGroup.add(ring);
  const ring2 = new THREE.Mesh(new THREE.TorusGeometry(1.1, 0.035, 8, 48), new THREE.MeshBasicMaterial({ color: '#ffd978', transparent: true, opacity: 0.9, blending: THREE.AdditiveBlending, depthWrite: false }));
  ring2.position.y = 1.75;
  portalGroup.add(ring2);
  const discMat = new THREE.ShaderMaterial({
    transparent: true, depthWrite: false, side: THREE.DoubleSide, blending: THREE.AdditiveBlending,
    uniforms: { uTime: { value: 0 } },
    vertexShader: 'varying vec2 vUv; void main(){ vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position,1.0); }',
    fragmentShader: 'uniform float uTime; varying vec2 vUv; void main(){ vec2 p = vUv - 0.5; float r = length(p) * 2.0; float a = atan(p.y, p.x); float swirl = 0.5 + 0.5 * sin(a * 5.0 + r * 9.0 - uTime * 2.2); float edge = smoothstep(1.0, 0.75, r); vec3 col = mix(vec3(0.25,0.55,1.0), vec3(0.55,1.0,1.0), swirl); col = mix(col, vec3(1.0,0.88,0.55), smoothstep(0.5, 0.0, r) * 0.8); gl_FragColor = vec4(col, edge * (0.35 + 0.4 * swirl)); }'
  });
  const disc = new THREE.Mesh(new THREE.CircleGeometry(1.3, 48), discMat);
  disc.position.y = 1.75;
  portalGroup.add(disc);
  timeUniforms.push(discMat.uniforms.uTime);
  const portalGlowTex = radialTexture([[0, 'rgba(170,250,255,0.9)'], [0.35, 'rgba(90,200,255,0.35)'], [1, 'rgba(60,120,255,0)']]);
  const portalGlow = new THREE.Sprite(new THREE.SpriteMaterial({ map: portalGlowTex, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending }));
  portalGlow.position.y = 1.75;
  portalGlow.scale.set(5.2, 5.2, 1);
  portalGroup.add(portalGlow);
  // 石座
  statics.stone.push(cyl(1.5, 1.7, 0.22, 20, [portalPos.x, L.streetY + 0.11, portalPos.z]));
  const portalHit = new THREE.Mesh(new THREE.CylinderGeometry(1.8, 1.8, 3.6, 12), new THREE.MeshBasicMaterial({ visible: false }));
  portalHit.position.y = 1.8;
  portalGroup.add(portalHit);

  /* ── 岸邊石燈與橋頭燈籠柱 ── */
  const postLanterns = [];
  function lanternPost(x, z, baseY) {
    statics.dark.push(cyl(0.08, 0.1, 2.6, 6, [x, baseY + 1.3, z]));
    statics.dark.push(box(0.7, 0.08, 0.08, [x + (x > 0 ? -0.3 : 0.3), baseY + 2.55, z]));
    const lx = x + (x > 0 ? -0.6 : 0.6);
    lanternSpots.push({ x: lx, y: baseY + 2.15, z, color: 'red', scale: 1.05, sway: Math.random() * 6 });
  }
  for (const sx of [-1, 1]) {
    for (const sz of [-1, 1]) {
      const x = sx * (L.bankOuter - 0.55);
      const z = L.bridgeZ + sz * (L.bridgeHalfZ + 0.1);
      lanternPost(x, z, L.streetY);
    }
    // 橋頂兩側
    for (const sz of [-1, 1]) {
      // 橋上不加柱，改掛在欄杆望柱頂
    }
  }
  // 沿岸燈柱
  for (const z of [-28, -21, -8, -1, 15, 22, 30, 38]) {
    for (const s of [-1, 1]) lanternPost(s * (L.waterHalf + 0.35), z, L.streetY + 0.15);
  }

  /* ── 燈籠（InstancedMesh + 光暈 sprite） ── */
  const lanternGlowTex = radialTexture([[0, 'rgba(255,230,170,0.95)'], [0.25, 'rgba(255,150,70,0.5)'], [0.6, 'rgba(255,80,40,0.15)'], [1, 'rgba(255,60,30,0)']]);
  const lanternBodyGeo = new THREE.SphereGeometry(0.3, 12, 10);
  lanternBodyGeo.scale(1, 1.22, 1);
  const lanternMat = new THREE.MeshStandardMaterial({ color: '#ff5a3c', emissive: '#ff6a30', emissiveIntensity: 1.6, roughness: 0.6 });
  const capGeo = merged([
    cyl(0.13, 0.16, 0.07, 10, [0, 0.38, 0]),
    cyl(0.16, 0.13, 0.07, 10, [0, -0.38, 0]),
    cyl(0.012, 0.012, 0.22, 4, [0, 0.5, 0]),
    cyl(0.03, 0.005, 0.2, 5, [0, -0.52, 0])
  ]);
  const capMat = new THREE.MeshStandardMaterial({ color: '#3a2410', roughness: 0.6 });
  const nLan = lanternSpots.length;
  const lanternMesh = new THREE.InstancedMesh(lanternBodyGeo, lanternMat, nLan);
  const capMesh = new THREE.InstancedMesh(capGeo, capMat, nLan);
  const dummy = new THREE.Object3D();
  const colRed = new THREE.Color('#ff4a32'), colAmber = new THREE.Color('#ffb050');
  lanternSpots.forEach((s, i) => {
    dummy.position.set(s.x, s.y, s.z);
    dummy.scale.setScalar(s.scale);
    dummy.rotation.set(0, 0, 0);
    dummy.updateMatrix();
    lanternMesh.setMatrixAt(i, dummy.matrix);
    capMesh.setMatrixAt(i, dummy.matrix);
    lanternMesh.setColorAt(i, s.color === 'red' ? colRed : colAmber);
  });
  scene.add(lanternMesh, capMesh);
  const glowPos = new Float32Array(nLan * 3);
  const glowCol = new Float32Array(nLan * 3);
  lanternSpots.forEach((s, i) => {
    glowPos[i * 3] = s.x; glowPos[i * 3 + 1] = s.y; glowPos[i * 3 + 2] = s.z;
    const c = s.color === 'red' ? new THREE.Color('#ff7040') : new THREE.Color('#ffc070');
    glowCol[i * 3] = c.r; glowCol[i * 3 + 1] = c.g; glowCol[i * 3 + 2] = c.b;
  });
  const glowGeo = new THREE.BufferGeometry();
  glowGeo.setAttribute('position', new THREE.BufferAttribute(glowPos, 3));
  glowGeo.setAttribute('aColor', new THREE.BufferAttribute(glowCol, 3));
  const glowMat = new THREE.ShaderMaterial({
    transparent: true, depthWrite: false, blending: THREE.AdditiveBlending,
    uniforms: { uMap: { value: lanternGlowTex }, uScale: { value: 1 }, uPix: { value: renderer.getPixelRatio() }, uBoost: { value: 1 } },
    vertexShader: 'attribute vec3 aColor; uniform float uPix; varying vec3 vC; varying float vFog; void main(){ vC = aColor; vec4 mv = modelViewMatrix * vec4(position,1.0); vFog = -mv.z; gl_PointSize = 150.0 * uPix / max(1.0, -mv.z); gl_Position = projectionMatrix * mv; }',
    fragmentShader: 'uniform sampler2D uMap; uniform float uBoost; varying vec3 vC; void main(){ vec4 t = texture2D(uMap, gl_PointCoord); gl_FragColor = vec4(vC * uBoost, 1.0) * t; }'
  });
  const lanternGlow = new THREE.Points(glowGeo, glowMat);
  scene.add(lanternGlow);

  // 暖色點光源：少量，挑橋頭、牌坊、起點附近
  const warmLights = [];
  const lightSpots = [
    [-(L.bankOuter - 0.9), L.streetY + 2.2, L.bridgeZ - L.bridgeHalfZ - 0.1],
    [(L.bankOuter - 0.9), L.streetY + 2.2, L.bridgeZ + L.bridgeHalfZ + 0.1],
    [archway.x, L.streetY + 3.6, archway.z],
    [-8.5, 3.2, -4],
    [8.5, 3.2, 18],
    [-8.5, 3.2, -26]
  ];
  for (const [x, y, z] of lightSpots) {
    const p = new THREE.PointLight('#ff9a4a', 26, 17, 1.8);
    p.position.set(x, y, z);
    scene.add(p);
    warmLights.push(p);
  }

  /* ── 垂柳 ── */
  const leafTex = canvasTexture(32, 128, (ctx, w, h) => {
    ctx.clearRect(0, 0, w, h);
    for (let y = 0; y < h; y += 7) {
      ctx.fillStyle = 'rgba(' + (90 + Math.random() * 40) + ',' + (150 + Math.random() * 50) + ',' + (70 + Math.random() * 30) + ',0.95)';
      const x = w / 2 + (Math.random() - 0.5) * 8;
      ctx.beginPath();
      ctx.ellipse(x, y + 3, 4.5, 7, (Math.random() - 0.5) * 0.8, 0, Math.PI * 2);
      ctx.fill();
    }
  });
  leafTex.wrapS = leafTex.wrapT = THREE.ClampToEdgeWrapping;
  const strandGeos = [];
  const trunkGeos = [];
  function willow(x, z, lean) {
    const base = L.streetY;
    const H = 5.2 + Math.random() * 1.2;
    trunkGeos.push(cyl(0.16, 0.3, H, 7, [x, base + H / 2, z], new THREE.Euler(0, 0, lean * 0.12)));
    const topX = x - lean * 0.6;
    for (let b = 0; b < 5; b++) {
      const a = Math.random() * Math.PI * 2;
      const bl = 1.6 + Math.random() * 1.2;
      const dir = new THREE.Vector3(Math.cos(a) * 0.8 - lean * 0.5, 0.55, Math.sin(a) * 0.8).normalize();
      const q = new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 1, 0), dir);
      trunkGeos.push(cyl(0.05, 0.1, bl, 5, [topX + dir.x * bl / 2, base + H - 0.6 + dir.y * bl / 2, z + dir.z * bl / 2], q));
      const ex = topX + dir.x * bl, ey = base + H - 0.6 + dir.y * bl, ez = z + dir.z * bl;
      const ns = 7;
      for (let k = 0; k < ns; k++) {
        const aa = Math.random() * Math.PI * 2, rr = Math.random() * 0.9;
        const len = 2.2 + Math.random() * 2.4;
        const g = new THREE.PlaneGeometry(0.34, len);
        g.translate(0, -len / 2, 0);
        const px = ex + Math.cos(aa) * rr, pz = ez + Math.sin(aa) * rr;
        strandGeos.push(xform(g, [px, ey, pz], new THREE.Euler(0, Math.random() * Math.PI, 0)));
        strandGeos.push(xform(g, [px, ey, pz], new THREE.Euler(0, Math.random() * Math.PI + Math.PI / 2, 0)));
      }
    }
  }
  for (const [s, z] of [[-1, -29], [-1, -20], [-1, 15], [-1, 27], [-1, 36], [1, -30], [1, -12], [1, 1], [1, 21], [1, 33], [1, 42]]) {
    willow(s * (L.waterHalf + 1.1), z, s);
  }
  const trunkMesh = new THREE.Mesh(merged(trunkGeos), new THREE.MeshStandardMaterial({ color: '#4a3526', roughness: 0.95 }));
  scene.add(trunkMesh);
  const strandMesh = new THREE.Mesh(merged(strandGeos), new THREE.MeshStandardMaterial({ map: leafTex, alphaTest: 0.4, side: THREE.DoubleSide, roughness: 0.9, color: '#b8d890' }));
  scene.add(strandMesh);

  /* ── 螢火蟲 ── */
  const fireCount = 160;
  const fPos = new Float32Array(fireCount * 3), fPh = new Float32Array(fireCount);
  for (let i = 0; i < fireCount; i++) {
    fPos[i * 3] = (Math.random() - 0.5) * 26;
    fPos[i * 3 + 1] = 0.4 + Math.random() * 3.2;
    fPos[i * 3 + 2] = L.zMin + Math.random() * (L.zMax - L.zMin);
    fPh[i] = Math.random() * 6.28;
  }
  const fireGeo = new THREE.BufferGeometry();
  fireGeo.setAttribute('position', new THREE.BufferAttribute(fPos, 3));
  fireGeo.setAttribute('aPhase', new THREE.BufferAttribute(fPh, 1));
  const fireTex = radialTexture([[0, 'rgba(255,255,210,1)'], [0.3, 'rgba(210,255,120,0.7)'], [1, 'rgba(160,255,80,0)']]);
  const fireMat = new THREE.ShaderMaterial({
    transparent: true, depthWrite: false, blending: THREE.AdditiveBlending,
    uniforms: { uTime: { value: 0 }, uDusk: { value: 0 }, uMap: { value: fireTex }, uPix: { value: renderer.getPixelRatio() } },
    vertexShader: 'attribute float aPhase; uniform float uTime; uniform float uPix; varying float vA; void main(){ vec3 p = position; p.x += sin(uTime * 0.6 + aPhase) * 0.8; p.y += sin(uTime * 0.9 + aPhase * 2.0) * 0.35; p.z += cos(uTime * 0.5 + aPhase * 1.3) * 0.8; vA = smoothstep(-0.2, 0.8, sin(uTime * 1.7 + aPhase * 3.0)); vec4 mv = modelViewMatrix * vec4(p,1.0); gl_PointSize = 26.0 * uPix / max(1.0, -mv.z) * (0.6 + 0.4 * vA); gl_Position = projectionMatrix * mv; }',
    fragmentShader: 'uniform sampler2D uMap; uniform float uDusk; varying float vA; void main(){ vec4 t = texture2D(uMap, gl_PointCoord); gl_FragColor = t * vec4(1.0, 1.0, 0.8, vA * (1.0 - uDusk * 0.8)); }'
  });
  scene.add(new THREE.Points(fireGeo, fireMat));
  timeUniforms.push(fireMat.uniforms.uTime);
  duskUniforms.push(fireMat.uniforms.uDusk);

  /* ── 天燈 ── */
  const skyCount = 26;
  const skyLanterns = [];
  const skyGeo = new THREE.CylinderGeometry(0.42, 0.3, 0.95, 10, 1, true);
  const skyMatL = new THREE.MeshStandardMaterial({ color: '#ffb25a', emissive: '#ff8a30', emissiveIntensity: 1.8, side: THREE.DoubleSide, roughness: 0.7 });
  const skyMesh = new THREE.InstancedMesh(skyGeo, skyMatL, skyCount);
  const skyGlowPos = new Float32Array(skyCount * 3);
  for (let i = 0; i < skyCount; i++) {
    skyLanterns.push({ x: (Math.random() - 0.5) * 40, y: 6 + Math.random() * 60, z: (Math.random() - 0.5) * 90 + 5, sp: 0.35 + Math.random() * 0.35, ph: Math.random() * 6.28 });
  }
  scene.add(skyMesh);
  const skyGlowGeo = new THREE.BufferGeometry();
  skyGlowGeo.setAttribute('position', new THREE.BufferAttribute(skyGlowPos, 3));
  const skyGlowMat = new THREE.PointsMaterial({ map: lanternGlowTex, size: 3.2, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending, color: '#ffb060', sizeAttenuation: true });
  scene.add(new THREE.Points(skyGlowGeo, skyGlowMat));

  /* ── 合併靜態幾何 ── */
  const matMap = { flag: matFlag, stone: matStone, roof: matRoof, wood: matWood, wall: matWall, plaster: matPlaster, column: matColumn, dark: matDarkWood, lattice: matLattice, ridge: matRidge };
  for (const key of Object.keys(statics)) {
    if (!statics[key].length) continue;
    const m = new THREE.Mesh(merged(statics[key]), matMap[key]);
    scene.add(m);
  }

  /* ───────── 玩家與操作 ───────── */
  // 起始站在左岸青石板街，面向石拱橋與明月，左邊是暖光窗格與燈籠
  const player = { x: -8.8, z: -11, yaw: Math.PI, pitch: 0.1, groundY: L.streetY, portraitYaw: -2.72 };
  const keys = new Set();
  const stick = { x: 0, y: 0, id: null };
  let tour = false;
  let tourT = 0;
  let dusk = 0, duskTarget = 0;

  const canvasEl = canvas;
  let lookId = null, lastX = 0, lastY = 0, moved = 0, downT = 0;
  canvasEl.addEventListener('pointerdown', (e) => {
    if (lookId !== null) return;
    lookId = e.pointerId; lastX = e.clientX; lastY = e.clientY; moved = 0; downT = performance.now();
    try { canvasEl.setPointerCapture(e.pointerId); } catch (_) {}
  });
  canvasEl.addEventListener('pointermove', (e) => {
    if (e.pointerId !== lookId) return;
    const dx = e.clientX - lastX, dy = e.clientY - lastY;
    lastX = e.clientX; lastY = e.clientY;
    moved += Math.abs(dx) + Math.abs(dy);
    player.yaw -= dx * 0.0042;
    player.pitch = clamp(player.pitch - dy * 0.0036, -1.1, 1.15);
  });
  const endLook = (e) => {
    if (e.pointerId !== lookId) return;
    lookId = null;
    if (moved < 8 && performance.now() - downT < 400) tryTapPortal(e.clientX, e.clientY);
  };
  canvasEl.addEventListener('pointerup', endLook);
  canvasEl.addEventListener('pointercancel', endLook);

  window.addEventListener('keydown', (e) => {
    const k = e.key.toLowerCase();
    if (['w', 'a', 's', 'd', 'arrowup', 'arrowdown', 'arrowleft', 'arrowright'].includes(k)) {
      keys.add(k);
      if (tour) setTour(false);
      e.preventDefault();
    }
  });
  window.addEventListener('keyup', (e) => keys.delete(e.key.toLowerCase()));

  // 虛擬搖桿
  const stickEl = document.querySelector('[data-world-stick]');
  const knobEl = document.querySelector('[data-world-knob]');
  if (stickEl) {
    const setKnob = (dx, dy) => { if (knobEl) knobEl.style.transform = 'translate(' + dx + 'px,' + dy + 'px)'; };
    const update = (e) => {
      const r = stickEl.getBoundingClientRect();
      let dx = e.clientX - (r.left + r.width / 2), dy = e.clientY - (r.top + r.height / 2);
      const max = r.width * 0.36;
      const d = Math.hypot(dx, dy);
      if (d > max) { dx = dx / d * max; dy = dy / d * max; }
      stick.x = dx / max; stick.y = dy / max;
      setKnob(dx, dy);
    };
    stickEl.addEventListener('pointerdown', (e) => {
      stick.id = e.pointerId;
      try { stickEl.setPointerCapture(e.pointerId); } catch (_) {}
      update(e);
      if (tour) setTour(false);
      e.preventDefault();
    });
    stickEl.addEventListener('pointermove', (e) => { if (e.pointerId === stick.id) update(e); });
    const end = (e) => { if (e.pointerId === stick.id) { stick.id = null; stick.x = 0; stick.y = 0; setKnob(0, 0); } };
    stickEl.addEventListener('pointerup', end);
    stickEl.addEventListener('pointercancel', end);
  }

  /* ── HUD 按鈕 ── */
  const timeBtn = document.querySelector('[data-world-time]');
  const tourBtn = document.querySelector('[data-world-tour]');
  const hint = document.querySelector('[data-world-hint]');
  if (timeBtn) timeBtn.addEventListener('click', () => {
    duskTarget = duskTarget > 0.5 ? 0 : 1;
    timeBtn.setAttribute('aria-pressed', duskTarget > 0.5 ? 'true' : 'false');
    timeBtn.textContent = duskTarget > 0.5 ? '☀ 黃昏' : '☾ 月夜';
  });
  function setTour(on) {
    tour = on;
    if (tourBtn) {
      tourBtn.setAttribute('aria-pressed', on ? 'true' : 'false');
      tourBtn.textContent = on ? '❚❚ 停止漫遊' : '▶ 自動漫遊';
    }
    if (on) tourT = nearestTourT();
  }
  if (tourBtn) tourBtn.addEventListener('click', () => setTour(!tour));
  setTimeout(() => { if (hint) hint.classList.add('is-faded'); }, 9000);

  /* ── 自動漫遊路線 ── */
  const tourPts = [
    [-8.6, -12], [-8.6, -2], [-8.6, 6], [-4, 6], [0, 6], [4, 6], [8.6, 6], [8.6, 16], [8.6, 26],
    [8.6, 14], [8.6, 6], [4, 6], [-4, 6], [-8.6, 6], [-8.6, -4], [-8.6, -15.5], [-8.6, -24], [-8.6, -16]
  ].map(([x, z]) => new THREE.Vector3(x, 0, z));
  const tourCurve = new THREE.CatmullRomCurve3(tourPts, true, 'centripetal', 0.3);
  const tourLen = tourCurve.getLength();
  function nearestTourT() {
    let best = 0, bd = Infinity;
    for (let i = 0; i <= 200; i++) {
      const p = tourCurve.getPointAt(i / 200);
      const d = (p.x - player.x) ** 2 + (p.z - player.z) ** 2;
      if (d < bd) { bd = d; best = i / 200; }
    }
    return best;
  }

  /* ── 返回現實 ── */
  const portalOverlay = document.querySelector('[data-world-portal]');
  let leaving = false;
  function leaveToReality(href) {
    if (leaving) return;
    leaving = true;
    if (portalOverlay) portalOverlay.classList.add('is-active');
    setTimeout(() => { window.location.href = href || '/'; }, 680);
  }
  document.querySelectorAll('[data-world-back]').forEach((a) => {
    a.addEventListener('click', (e) => {
      if (e.button > 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
      e.preventDefault();
      leaveToReality(a.getAttribute('href') || '/');
    });
  });
  window.addEventListener('pageshow', () => {
    leaving = false;
    if (portalOverlay) portalOverlay.classList.remove('is-active');
  });

  const raycaster = new THREE.Raycaster();
  function tryTapPortal(cx, cy) {
    const ndc = new THREE.Vector2((cx / window.innerWidth) * 2 - 1, -(cy / window.innerHeight) * 2 + 1);
    raycaster.setFromCamera(ndc, camera);
    if (raycaster.intersectObject(portalHit, false).length) leaveToReality('/');
  }

  /* ── 尺寸 ── */
  function resize() {
    const w = window.innerWidth, h = window.innerHeight;
    camera.aspect = w / h;
    // 直向手機視野加寬一點，比較看得到兩岸
    camera.fov = camera.aspect < 0.8 ? 74 : 62;
    camera.updateProjectionMatrix();
    renderer.setSize(w, h);
  }
  window.addEventListener('resize', resize);
  window.addEventListener('orientationchange', () => setTimeout(resize, 200));
  resize();
  // 直向手機水平視野較窄，起始稍微轉向河道，讓石拱橋與明月也入鏡
  if (camera.aspect < 0.8) { player.x = -9.6; player.z = -13; player.yaw = -3.05; player.pitch = 0.12; }

  /* ── 迴圈 ── */
  const DAY = {
    night: { fog: new THREE.Color('#16234a'), hemi: new THREE.Color('#8fa6e6'), hemiI: 1.15, dir: new THREE.Color('#c9d8ff'), dirI: 1.55, amb: 0.7, exposure: 1.2, warm: 26 },
    dusk: { fog: new THREE.Color('#6e4668'), hemi: new THREE.Color('#ffc39a'), hemiI: 1.25, dir: new THREE.Color('#ffb27a'), dirI: 1.9, amb: 0.85, exposure: 1.15, warm: 20 }
  };
  const tmpC = new THREE.Color();
  let elapsed = 0;
  let firstFrame = true;
  let portalCooldown = 1.5;

  function step(dt) {
    elapsed += dt;
    const t = elapsed;
    dusk += (duskTarget - dusk) * Math.min(1, dt * 1.8);
    for (const u of timeUniforms) u.value = t;
    for (const u of duskUniforms) u.value = dusk;

    // 移動
    let fwd = 0, strafe = 0;
    if (keys.has('w') || keys.has('arrowup')) fwd += 1;
    if (keys.has('s') || keys.has('arrowdown')) fwd -= 1;
    if (keys.has('d') || keys.has('arrowright')) strafe += 1;
    if (keys.has('a') || keys.has('arrowleft')) strafe -= 1;
    fwd += -stick.y; strafe += stick.x;
    const mag = Math.hypot(fwd, strafe);
    if (mag > 1) { fwd /= mag; strafe /= mag; }
    const speed = 3.4;
    if (!tour && mag > 0.02) {
      const sy = Math.sin(player.yaw), cy = Math.cos(player.yaw);
      // 前方 = (-sin yaw, -cos yaw)，右方 = (cos yaw, -sin yaw)
      const dx = (-sy * fwd + cy * strafe) * speed * dt;
      const dz = (-cy * fwd - sy * strafe) * speed * dt;
      if (isWalkable(player.x + dx, player.z + dz)) { player.x += dx; player.z += dz; }
      else if (isWalkable(player.x + dx, player.z)) player.x += dx;
      else if (isWalkable(player.x, player.z + dz)) player.z += dz;
    }
    if (tour) {
      tourT = (tourT + dt * 2.0 / tourLen) % 1;
      const p = tourCurve.getPointAt(tourT);
      const ahead = tourCurve.getPointAt((tourT + 0.02) % 1);
      player.x = p.x; player.z = p.z;
      const wantYaw = Math.atan2(-(ahead.x - p.x), -(ahead.z - p.z));
      let diff = wantYaw - player.yaw;
      diff = Math.atan2(Math.sin(diff), Math.cos(diff));
      player.yaw += diff * Math.min(1, dt * 1.6);
      // 漫遊時偶爾抬頭看天燈
      player.pitch += (0.08 + 0.12 * Math.sin(t * 0.25) - player.pitch) * Math.min(1, dt * 0.8);
    }

    const targetGround = groundHeight(player.x, player.z);
    player.groundY += (targetGround - player.groundY) * Math.min(1, dt * 10);
    const bob = (!tour && mag > 0.02) || tour ? Math.sin(t * 8.5) * 0.025 : 0;
    camera.position.set(player.x, player.groundY + L.eye + bob, player.z);
    camera.rotation.set(0, 0, 0, 'YXZ');
    camera.rotation.y = player.yaw;
    camera.rotation.x = player.pitch;

    // 走近傳送印記
    portalCooldown -= dt;
    const pd = Math.hypot(player.x - portalPos.x, player.z - portalPos.z);
    if (pd < 1.35 && portalCooldown < 0 && !leaving) leaveToReality('/');

    // 日夜過渡
    scene.fog.color.copy(tmpC.copy(DAY.night.fog).lerp(DAY.dusk.fog, dusk));
    waterMat.uniforms.uFogColor.value.copy(scene.fog.color);
    hemi.color.copy(tmpC.copy(DAY.night.hemi).lerp(DAY.dusk.hemi, dusk));
    hemi.intensity = lerp(DAY.night.hemiI, DAY.dusk.hemiI, dusk);
    moonLight.color.copy(tmpC.copy(DAY.night.dir).lerp(DAY.dusk.dir, dusk));
    moonLight.intensity = lerp(DAY.night.dirI, DAY.dusk.dirI, dusk);
    ambient.intensity = lerp(DAY.night.amb, DAY.dusk.amb, dusk);
    renderer.toneMappingExposure = lerp(DAY.night.exposure, DAY.dusk.exposure, dusk);
    for (const p of warmLights) p.intensity = lerp(DAY.night.warm, DAY.dusk.warm, dusk);
    for (const mm of mountainMats) {
      mm.m.color.copy(mm.night).lerp(tmpC.set('#5a3a5e'), dusk * 0.55);
    }
    moon.material.opacity = 1 - dusk * 0.9;
    moonGlow.material.opacity = 1 - dusk * 0.92;
    sunGlow.visible = dusk > 0.01;
    sunGlow.material.opacity = dusk;
    lanternMat.emissiveIntensity = 1.6 + dusk * 0.1;
    glowMat.uniforms.uBoost.value = 1 + dusk * 0.1;

    // 燈籠輕晃
    lanternSpots.forEach((s, i) => {
      dummy.position.set(s.x, s.y, s.z);
      dummy.scale.setScalar(s.scale);
      dummy.rotation.set(Math.sin(t * 1.3 + s.sway) * 0.06, 0, Math.cos(t * 1.1 + s.sway) * 0.06);
      dummy.updateMatrix();
      lanternMesh.setMatrixAt(i, dummy.matrix);
      capMesh.setMatrixAt(i, dummy.matrix);
    });
    lanternMesh.instanceMatrix.needsUpdate = true;
    capMesh.instanceMatrix.needsUpdate = true;

    // 天燈上升
    skyLanterns.forEach((s, i) => {
      s.y += s.sp * dt;
      if (s.y > 80) { s.y = 5; s.x = (Math.random() - 0.5) * 40; s.z = (Math.random() - 0.5) * 90 + 5; }
      const x = s.x + Math.sin(t * 0.3 + s.ph) * 1.2, z = s.z + Math.cos(t * 0.25 + s.ph) * 1.2;
      dummy.position.set(x, s.y, z);
      dummy.rotation.set(0, t * 0.1 + s.ph, 0);
      dummy.scale.setScalar(1);
      dummy.updateMatrix();
      skyMesh.setMatrixAt(i, dummy.matrix);
      skyGlowPos[i * 3] = x; skyGlowPos[i * 3 + 1] = s.y; skyGlowPos[i * 3 + 2] = z;
    });
    skyMesh.instanceMatrix.needsUpdate = true;
    skyGlowGeo.attributes.position.needsUpdate = true;

    // 傳送印記脈動
    const pulse = 1 + Math.sin(t * 2.2) * 0.06;
    ring.scale.setScalar(pulse);
    ring2.rotation.z = t * 0.6;
    ring.rotation.z = -t * 0.4;
    portalGlow.material.opacity = 0.7 + Math.sin(t * 2.2) * 0.25;
    // 面向玩家（只繞 Y）
    portalGroup.rotation.y = Math.atan2(camera.position.x - portalPos.x, camera.position.z - portalPos.z);

    sky.position.copy(camera.position);
    stars.position.copy(camera.position);
  }

  function frame() {
    const dt = Math.min(clock.getDelta(), 0.05);
    step(dt);
    renderer.render(scene, camera);
    if (firstFrame) {
      firstFrame = false;
      if (loading) loading.classList.add('is-done');
      const arrive = document.querySelector('[data-world-arrive]');
      if (arrive) setTimeout(() => arrive.classList.add('is-done'), 1000);
    }
    requestAnimationFrame(frame);
  }
  // 測試／除錯用
  window.__world = { player, setDusk: (v) => { duskTarget = v; dusk = v; }, setTour, teleport: (x, z, yaw, pitch) => { player.x = x; player.z = z; if (yaw !== undefined) player.yaw = yaw; if (pitch !== undefined) player.pitch = pitch; }, renderer, scene, camera, portalPos };
  frame();
}

if (typeof document !== 'undefined' && document.getElementById('worldCanvas')) {
  try {
    boot();
  } catch (err) {
    console.error(err);
    const fb = document.querySelector('[data-world-fallback]');
    const ld = document.querySelector('[data-world-loading]');
    if (ld) ld.classList.add('is-done');
    if (fb) fb.hidden = false;
  }
}
