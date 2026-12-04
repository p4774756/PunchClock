/**
 * #1301 潛水艇駕駛艙畫面：黃銅圓形舷窗往外看水族箱（射線投射＋看板），周圍是儀表板。
 * 低解析度 canvas（橫 256×144／直 144×256）用最近鄰放大，保持像素風。
 * 無聲、不彈窗：進出只是整個畫面換成駕駛艙；Esc 或左上角按鈕離開。
 */
import {
  FPV_FOV_DEG, castBox, fogAmount, fpvWorld, gatherBillboards, makeView, project, billboardFacing, sonarBlips, hash01
} from './pixel-aquarium-fpv.js';

const BAYER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5];

export function cockpitLayout(portrait) {
  if (portrait) {
    return {
      w: 144, h: 256, portrait: true,
      port: { cx: 72, cy: 76, rin: 52, rout: 59 },
      dial: { cx: 36, cy: 172, r: 22 },
      sonar: { cx: 108, cy: 172, r: 24 },
      joy: { cx: 28, cy: 232 }, lamps: { x: 54, y: 226 }, digits: { x: 60, y: 238 }
    };
  }
  return {
    w: 256, h: 144, portrait: false,
    port: { cx: 128, cy: 68, rin: 54, rout: 61 },
    dial: { cx: 46, cy: 66, r: 26 },
    sonar: { cx: 210, cy: 66, r: 28 },
    joy: { cx: 40, cy: 126 }, lamps: { x: 96, y: 134 }, digits: { x: 166, y: 130 }
  };
}

const DIGITS = {
  0: '111101101101111', 1: '010110010010111', 2: '111001111100111', 3: '111001111001111', 4: '101101111001001',
  5: '111100111001111', 6: '111100111101111', 7: '111001001001001', 8: '111101111101111', 9: '111101111001111'
};
function drawDigits(ctx, text, x, y, color) {
  ctx.fillStyle = color;
  let cx = x;
  for (const ch of String(text)) {
    const g = DIGITS[ch];
    if (g) {
      for (let i = 0; i < 15; i++) if (g[i] === '1') ctx.fillRect(cx + (i % 3), y + Math.floor(i / 3), 1, 1);
    }
    cx += 4;
  }
}

function mix(a, b, t) { return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t]; }
function pack(c) { return (255 << 24) | ((c[2] & 255) << 16) | ((c[1] & 255) << 8) | (c[0] & 255); }

/** 靜態底板：鋼板、鉚釘、黃銅舷窗環、儀表圓框。只在尺寸改變時重畫。 */
export function buildCockpitBackground(doc, L) {
  const c = doc.createElement('canvas');
  c.width = L.w; c.height = L.h;
  const g = c.getContext('2d');
  const img = g.createImageData(L.w, L.h);
  const buf = new Uint32Array(img.data.buffer);
  const circles = [
    { ...L.port, kind: 'port' },
    { cx: L.dial.cx, cy: L.dial.cy, rin: L.dial.r, rout: L.dial.r + 3, kind: 'dial' },
    { cx: L.sonar.cx, cy: L.sonar.cy, rin: L.sonar.r, rout: L.sonar.r + 3, kind: 'dial' }
  ];
  for (let y = 0; y < L.h; y++) {
    for (let x = 0; x < L.w; x++) {
      const n = hash01(x * 73856093 ^ y * 19349663);
      const gv = 0.5 + 0.5 * (y / L.h);
      let col = mix([22, 30, 40], [12, 17, 24], gv);
      col = mix(col, [34, 44, 56], (n - 0.5) * 0.35 + 0.0);
      // 鋼板接縫
      if (y % 64 === 0 || x % 96 === 0) col = mix(col, [8, 11, 16], 0.7);
      for (const ci of circles) {
        const dx = x + 0.5 - ci.cx;
        const dy = y + 0.5 - ci.cy;
        const r = Math.hypot(dx, dy);
        if (r <= ci.rin) {
          if (ci.kind === 'dial') col = mix([8, 22, 24], [14, 36, 38], 0.5 + 0.5 * (dy / ci.rin) * -0.4);
          else col = [0, 0, 0];
        } else if (r <= ci.rout) {
          const t = (r - ci.rin) / (ci.rout - ci.rin);
          const light = 0.5 + 0.5 * Math.cos(Math.atan2(dy, dx) + 2.35);
          const band = 1 - Math.abs(2 * t - 1) * 0.65;
          col = mix([70, 46, 16], [236, 190, 86], clampUnit(light * 0.75 * band + (n - 0.5) * 0.12));
        } else if (r <= ci.rout + 1.2) {
          col = mix(col, [4, 6, 10], 0.8);
        }
      }
      buf[y * L.w + x] = pack(col);
    }
  }
  g.putImageData(img, 0, 0);
  // 舷窗環上的 8 顆螺栓
  for (let i = 0; i < 8; i++) {
    const a = (i / 8) * Math.PI * 2 + Math.PI / 8;
    const r = (L.port.rin + L.port.rout) / 2;
    const bx = Math.round(L.port.cx + Math.cos(a) * r);
    const by = Math.round(L.port.cy + Math.sin(a) * r);
    g.fillStyle = '#4b3512'; g.fillRect(bx - 1, by - 1, 3, 3);
    g.fillStyle = '#f3d98b'; g.fillRect(bx - 1, by - 1, 2, 2);
    g.fillStyle = '#fff6cf'; g.fillRect(bx - 1, by - 1, 1, 1);
  }
  // 角落鉚釘
  g.fillStyle = '#56657a';
  for (const [rx, ry] of [[4, 4], [L.w - 6, 4], [4, L.h - 6], [L.w - 6, L.h - 6]]) g.fillRect(rx, ry, 2, 2);
  // 儀表刻度（靜態）
  for (const d of [L.dial, L.sonar]) {
    g.fillStyle = '#6fe0c8';
    for (let i = 0; i < 12; i++) {
      const a = (i / 12) * Math.PI * 2;
      const r1 = d.r - 2; const r0 = d.r - (i % 3 === 0 ? 5 : 3);
      for (let s = 0; s <= 1; s += 0.5) {
        const rr = r0 + (r1 - r0) * s;
        g.fillRect(Math.round(d.cx + Math.cos(a) * rr), Math.round(d.cy + Math.sin(a) * rr), 1, 1);
      }
    }
  }
  return c;
}
function clampUnit(v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

const SAND = [176, 150, 98];
const SURFACE = [86, 170, 205];
const WALL_X = [58, 118, 132];
const WALL_Z = [46, 98, 128];

function fogColor(depthK) { return mix([34, 104, 156], [8, 34, 66], depthK); }

/** 在 viewCtx（size×size）畫出射線投射的水族箱。回傳每欄的牆距（給看板遮擋）。 */
export function renderWorld(vctx, img, buf, zbuf, state, fpv, view, world, t) {
  const S = view.size;
  const half = S / 2;
  const deepK = clampUnit((fpv.y - world.surface) / Math.max(1, world.sandTop - world.surface));
  const fogC = fogColor(deepK);
  const cosA = Math.cos(fpv.ang);
  const sinA = Math.sin(fpv.ang);
  for (let i = 0; i < S; i++) {
    const off = (i + 0.5 - half) / view.focal;
    const delta = Math.atan(off);
    const ray = fpv.ang - delta;
    const hit = castBox(world, fpv.x, fpv.z, ray);
    const perp = hit.dist * Math.cos(delta);
    zbuf[i] = perp;
    const rdx = Math.cos(ray);
    const rdz = Math.sin(ray);
    const k = view.focal / Math.max(0.5, perp);
    const top = half + (world.surface - fpv.y) * k + fpv.bob;
    const bot = half + (world.sandTop - fpv.y) * k + fpv.bob;
    const wallBase = hit.side === 'xW' || hit.side === 'x0' ? WALL_X : WALL_Z;
    const wallFog = fogAmount(hit.dist, fpv.y, world);
    for (let j = 0; j < S; j++) {
      const dx = i - half; const dy = j - half;
      const cone = Math.max(0, 1 - (dx * dx + dy * dy) / (S * S * 0.2));
      let col; let dist;
      if (j < top) {
        // 水面（從下往上看）
        const d = ((fpv.y - world.surface) * view.focal) / Math.max(0.6, half - j - 0.5 + fpv.bob);
        dist = d / Math.cos(delta);
        const wx = fpv.x + rdx * dist; const wz = fpv.z + rdz * dist;
        const rip = Math.sin(wx * 0.33 + t * 1.1) * Math.sin(wz * 0.29 - t * 0.8);
        col = mix(SURFACE, [200, 240, 255], rip > 0.62 ? 0.7 : Math.max(0, rip) * 0.18);
      } else if (j >= bot) {
        const d = ((world.sandTop - fpv.y) * view.focal) / Math.max(0.6, j + 0.5 - half - fpv.bob);
        dist = d / Math.cos(delta);
        const wx = fpv.x + rdx * dist; const wz = fpv.z + rdz * dist;
        const cell = hash01(Math.floor(wx / 3) * 92821 + Math.floor(wz / 3) * 689287);
        const ripple = Math.sin(wx * 0.5 + Math.sin(wz * 0.2) * 3) * 0.06;
        col = mix(SAND, [226, 202, 140], cell > 0.9 ? 0.5 : cell * 0.12 + ripple);
      } else {
        dist = hit.dist;
        const wy = fpv.y + (j - half - fpv.bob) / k;
        const cu = Math.floor(hit.u / 3);
        const cv = Math.floor(wy / 3);
        const n = hash01(cu * 7349 + cv * 1597 + (hit.side.charCodeAt(0) | 0) * 31);
        const streak = hash01(cu * 131 + (hit.side.charCodeAt(1) | 0));
        const deep = clampUnit((wy - world.surface) / Math.max(1, world.sandTop - world.surface));
        col = mix(wallBase, [20, 44, 58], deep * 0.55);
        col = mix(col, [120, 180, 190], n > 0.95 ? 0.18 : 0);
        col = mix(col, [14, 40, 52], streak > 0.72 ? 0.22 : 0);
      }
      const f = j >= top && j < bot ? wallFog : fogAmount(dist, fpv.y, world);
      const light = 1 + 0.38 * cone * (1 - f);
      const lit = [col[0] * light, col[1] * light, col[2] * light];
      const q = Math.floor(f * 7 + BAYER[(j & 3) * 4 + (i & 3)] / 16) / 7;
      buf[j * S + i] = pack(mix(lit, fogC, clampUnit(q)));
    }
  }
  vctx.putImageData(img, 0, 0);
  return fogC;
}

function drawBillboards(vctx, state, fpv, view, world, sprites, zbuf, t) {
  const S = view.size;
  const list = gatherBillboards(state, world, sprites, t);
  const items = [];
  for (const e of list) {
    const p = project(fpv, view, e.x, e.y, e.z);
    if (!p) continue;
    items.push({ e, p });
  }
  items.sort((a, b) => b.p.dist - a.p.dist);
  for (const { e, p } of items) {
    let wpx = e.w * p.scale;
    const hpx = e.h * p.scale;
    if (hpx > S * 1.6 || hpx < 0.6 || p.sx + wpx < 0 || p.sx - wpx > S) continue;
    const f = fogAmount(p.dist, e.y, world);
    const alpha = 1 - f * 0.85;
    let img = e.img;
    if (e.flip && e.img) {
      const face = billboardFacing(fpv, e.dir);
      wpx *= face.widthK;
      const rightImg = e.dir > 0 ? e.img : e.alt;
      const leftImg = e.dir > 0 ? e.alt : e.img;
      img = face.sign > 0 ? rightImg : leftImg;
    }
    const left = p.sx - wpx / 2;
    const top = Math.round(p.sy - hpx / 2);
    vctx.globalAlpha = Math.max(0.12, alpha);
    if (e.kind === 'dot') {
      const sz = Math.min(3, Math.max(1, Math.round(e.w * p.scale)));
      const col = Math.round(p.sx);
      if (col >= 0 && col < S && zbuf[col] > p.dist) {
        vctx.fillStyle = e.color;
        vctx.fillRect(col, Math.round(p.sy), sz, sz);
      }
    } else if (e.kind === 'frond') {
      const col0 = Math.round(p.sx);
      if (col0 < 0 || col0 >= S || zbuf[col0] <= p.dist) { vctx.globalAlpha = 1; continue; }
      const base = e.y + e.h / 2;
      vctx.fillStyle = e.back ? '#1d5b3c' : '#2f8a4a';
      const wcol = Math.max(1, Math.round(e.w * p.scale));
      for (let k = 0; k < e.h; k += 2) {
        const u = k / e.h;
        const sway = Math.sin(t * 0.8 + e.phase + k * 0.09) * Math.pow(u, 1.3) * e.amp;
        const q = project(fpv, view, e.x + sway, base - k, e.z);
        if (!q) break;
        vctx.fillRect(Math.round(q.sx), Math.round(q.sy), wcol, Math.max(1, Math.ceil(2 * q.scale)));
      }
    } else if (e.kind === 'jelly') {
      const pulse = 0.85 + 0.15 * Math.sin((e.pulse || 0) * 4 + e.phase);
      const bw = Math.max(2, Math.round(e.w * p.scale * pulse));
      const bh = Math.max(2, Math.round(hpx * 0.55));
      const cx = Math.round(p.sx);
      if (cx >= 0 && cx < S && zbuf[Math.max(0, Math.min(S - 1, cx))] > p.dist) {
        vctx.fillStyle = '#e8a6ff';
        vctx.fillRect(cx - (bw >> 1), top, bw, bh);
        vctx.fillStyle = '#fbe0ff';
        vctx.fillRect(cx - (bw >> 1) + 1, top, Math.max(1, bw - 2), 1);
        vctx.fillStyle = '#c47be0';
        for (let tx = -(bw >> 1) + 1; tx < (bw >> 1); tx += 2) vctx.fillRect(cx + tx, top + bh, 1, Math.max(1, Math.round(hpx * 0.45)));
      }
    } else if (img) {
      if (e.glow) {
        const gr = Math.max(3, Math.round(Math.max(wpx, hpx) * 0.9));
        vctx.globalAlpha = Math.max(0.05, alpha * 0.16);
        vctx.fillStyle = e.kind === 'decor' ? '#ffd27a' : '#9fe8ff';
        vctx.fillRect(Math.round(p.sx - gr), Math.round(p.sy - gr * 0.7), gr * 2, Math.round(gr * 1.4));
        vctx.globalAlpha = Math.max(0.12, alpha);
      }
      const c0 = Math.max(0, Math.floor(left));
      const c1 = Math.min(S - 1, Math.ceil(left + wpx) - 1);
      const iw = img.width; const ih = img.height;
      const hh = Math.max(1, Math.round(hpx));
      for (let col = c0; col <= c1; col++) {
        if (zbuf[col] <= p.dist) continue;
        const sx = Math.min(iw - 1, Math.max(0, Math.floor(((col + 0.5 - left) / Math.max(0.5, wpx)) * iw)));
        vctx.drawImage(img, sx, 0, 1, ih, col, top, 1, hh);
      }
    }
    vctx.globalAlpha = 1;
  }
}

function drawInstruments(ctx, L, state, fpv, world, input, t) {
  // 深度計
  const dpt = clampUnit((fpv.y - world.surface) / Math.max(1, world.sandTop - world.surface));
  const a = Math.PI * 0.75 + dpt * Math.PI * 1.5;
  ctx.fillStyle = '#ff6b4a';
  for (let r = 2; r < L.dial.r - 5; r++) ctx.fillRect(Math.round(L.dial.cx + Math.cos(a) * r), Math.round(L.dial.cy + Math.sin(a) * r), 1, 1);
  ctx.fillStyle = '#f3d98b'; ctx.fillRect(L.dial.cx - 1, L.dial.cy - 1, 3, 3);
  const meters = String(Math.round(dpt * 18)).padStart(2, '0');
  drawDigits(ctx, meters, L.dial.cx - 4, L.dial.cy + 9, '#6fe0c8');
  // 聲納
  const s = L.sonar;
  const range = 150;
  ctx.fillStyle = 'rgba(111,224,200,0.22)';
  for (const rr of [s.r * 0.35, s.r * 0.68]) {
    for (let k = 0; k < 40; k++) { const ang = (k / 40) * Math.PI * 2; ctx.fillRect(Math.round(s.cx + Math.cos(ang) * rr), Math.round(s.cy + Math.sin(ang) * rr), 1, 1); }
  }
  const sweep = (t * 2.2) % (Math.PI * 2);
  for (let w = 0; w < 14; w++) {
    const aa = sweep - w * 0.07;
    ctx.fillStyle = `rgba(111,224,200,${(0.5 - w * 0.035).toFixed(2)})`;
    for (let r = 2; r < s.r - 2; r += 1) ctx.fillRect(Math.round(s.cx + Math.cos(aa) * r), Math.round(s.cy + Math.sin(aa) * r), 1, 1);
  }
  for (const b of sonarBlips(state, fpv, world, range, t)) {
    const px = s.cx + (b.rgt / range) * (s.r - 3);
    const py = s.cy - (b.fwd / range) * (s.r - 3);
    const ang = Math.atan2(py - s.cy, px - s.cx);
    const diff = ((sweep - ang) % (Math.PI * 2) + Math.PI * 2) % (Math.PI * 2);
    const glow = diff < 1.4 ? 1 - diff / 1.4 : 0.25;
    ctx.fillStyle = b.kind === 'jelly' ? `rgba(255,170,255,${glow.toFixed(2)})` : `rgba(180,255,220,${glow.toFixed(2)})`;
    ctx.fillRect(Math.round(px), Math.round(py), 2, 2);
  }
  ctx.fillStyle = '#ffd24a'; ctx.fillRect(s.cx, s.cy - 1, 1, 3); ctx.fillRect(s.cx - 1, s.cy, 3, 1);
  // 朝向／速度數字
  const deg = Math.round((((fpv.ang * 180) / Math.PI) % 360 + 360) % 360);
  drawDigits(ctx, String(deg).padStart(3, '0'), L.digits.x, L.digits.y, '#f3d98b');
  drawDigits(ctx, String(Math.round(Math.abs(fpv.speed))).padStart(2, '0'), L.digits.x + 18, L.digits.y, '#6fe0c8');
  // 狀態燈
  const moving = Math.abs(fpv.speed) > 2 || Math.abs(fpv.vy) > 2;
  const near = fpv.x < 14 || fpv.x > world.W - 14 || fpv.z < 14 || fpv.z > world.D - 14;
  const lamps = [
    ['#37e07a', true],
    ['#ffb02e', moving && Math.floor(t * 4) % 2 === 0],
    ['#ff4a3d', near && Math.floor(t * 6) % 2 === 0]
  ];
  lamps.forEach(([col, on], i) => {
    const lx = L.lamps.x + i * 8; const ly = L.lamps.y;
    ctx.fillStyle = '#05080c'; ctx.fillRect(lx - 1, ly - 1, 6, 6);
    ctx.fillStyle = on ? col : '#2a313a'; ctx.fillRect(lx, ly, 4, 4);
    if (on) { ctx.fillStyle = '#ffffff'; ctx.globalAlpha = 0.6; ctx.fillRect(lx, ly, 1, 1); ctx.globalAlpha = 1; }
  });
  // 紅色搖桿：往前推／往後拉、左右依轉向
  const jx = ((input.right ? 1 : 0) - (input.left ? 1 : 0)) * 3;
  const jy = ((input.back ? 1 : 0) - (input.forward ? 1 : 0)) * 3;
  const j = L.joy;
  ctx.fillStyle = '#0a0d12'; ctx.fillRect(j.cx - 8, j.cy + 4, 17, 5);
  ctx.fillStyle = '#7a8594'; ctx.fillRect(j.cx - 1 + Math.round(jx / 2), j.cy - 4 + Math.round(jy / 2), 3, 9);
  ctx.fillStyle = '#d6322a'; ctx.fillRect(j.cx - 3 + jx, j.cy - 8 + jy, 7, 6);
  ctx.fillStyle = '#ff8a7a'; ctx.fillRect(j.cx - 2 + jx, j.cy - 7 + jy, 2, 2);
}

/** 掛上駕駛艙：回傳 { enter, leave, isActive, render, destroy }。 */
export function mountFpvView(opts) {
  const { doc, win, getState, getArt, onLeave } = opts;
  const root = doc.createElement('div');
  root.className = 'aq-fpv';
  root.hidden = true;
  root.setAttribute('data-aquarium-fpv', '');
  root.setAttribute('role', 'dialog');
  root.setAttribute('aria-label', '潛水艇駕駛艙');
  const canvas = doc.createElement('canvas');
  canvas.className = 'aq-fpv-canvas';
  canvas.setAttribute('data-aquarium-fpv-canvas', '');
  const exit = doc.createElement('button');
  exit.type = 'button';
  exit.className = 'aq-fpv-exit';
  exit.setAttribute('data-aquarium-fpv-exit', '');
  exit.textContent = '離開駕駛艙';
  const hint = doc.createElement('div');
  hint.className = 'aq-fpv-hint';
  hint.setAttribute('aria-live', 'polite');
  const pad = doc.createElement('div');
  pad.className = 'aq-fpv-pad';
  const padDefs = [
    ['left', '◀', '左轉'], ['right', '▶', '右轉'], ['forward', '▲', '前進'], ['back', '▼', '後退'], ['rise', '上浮', '上浮'], ['dive', '下潛', '下潛']
  ];
  const padBtns = {};
  for (const [axis, label, aria] of padDefs) {
    const b = doc.createElement('button');
    b.type = 'button';
    b.className = 'aq-fpv-btn aq-fpv-btn-' + axis;
    b.setAttribute('data-fpv-axis', axis);
    b.setAttribute('aria-label', aria);
    b.textContent = label;
    pad.appendChild(b);
    padBtns[axis] = b;
  }
  for (const child of [canvas, exit, hint, pad]) root.appendChild(child);
  const mountHost = doc.body || doc.documentElement;
  if (mountHost && typeof mountHost.appendChild === 'function') mountHost.appendChild(root);

  const ctx = canvas.getContext('2d');
  let L = null; let bg = null; let viewCanvas = null; let vctx = null; let vimg = null; let vbuf = null; let zbuf = null; let view = null;
  let active = false;
  let hintTimer = 0;

  function lockPage(on) {
    const de = doc.documentElement;
    if (de && de.classList) de.classList[on ? 'add' : 'remove']('aq-fpv-lock');
  }

  function setupLayout() {
    const portrait = (win.innerHeight || 1) > (win.innerWidth || 1) * 1.05;
    if (L && L.portrait === portrait) return;
    L = cockpitLayout(portrait);
    canvas.width = L.w; canvas.height = L.h;
    root.classList.toggle('is-portrait', portrait);
    bg = buildCockpitBackground(doc, L);
    const S = L.port.rin * 2;
    viewCanvas = doc.createElement('canvas');
    viewCanvas.width = S; viewCanvas.height = S;
    vctx = viewCanvas.getContext('2d');
    vctx.imageSmoothingEnabled = false;
    vimg = vctx.createImageData(S, S);
    vbuf = new Uint32Array(vimg.data.buffer);
    zbuf = new Float32Array(S);
    view = makeView(S);
  }

  function showHint(text, ms) {
    hint.textContent = text;
    hint.classList.add('is-on');
    win.clearTimeout(hintTimer);
    hintTimer = win.setTimeout(() => hint.classList.remove('is-on'), ms || 5000);
  }

  function enter() {
    if (active) return;
    active = true;
    root.hidden = false;
    lockPage(true);
    setupLayout();
    const coarse = !!(win.matchMedia && win.matchMedia('(pointer: coarse)').matches);
    root.classList.toggle('is-touch', coarse);
    showHint(coarse ? '用下方按鈕駕駛，拖曳畫面可轉向' : '↑↓ 前進後退　←→ 轉向　Q／E 上浮下潛　Esc 離開', 6000);
  }
  function leave() {
    if (!active) return;
    active = false;
    root.hidden = true;
    lockPage(false);
    if (onLeave) onLeave();
  }
  exit.addEventListener('click', leave);
  win.addEventListener('resize', () => { if (active) { L = null; setupLayout(); } });

  function render(fpv, input, t) {
    const state = getState();
    const art = getArt();
    if (!active || !state || !art || !L) return;
    const world = fpvWorld(state.layout);
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(bg, 0, 0);
    renderWorld(vctx, vimg, vbuf, zbuf, state, fpv, view, world, t);
    drawBillboards(vctx, state, fpv, view, world, art.sprites, zbuf, t);
    // 舷窗玻璃：邊緣暗角＋左上高光
    const S = view.size;
    vctx.globalAlpha = 1;
    for (let k = 0; k < 6; k++) {
      vctx.fillStyle = `rgba(2,8,18,${(0.10 + k * 0.07).toFixed(2)})`;
      vctx.fillRect(0, k, S, 1); vctx.fillRect(0, S - 1 - k, S, 1); vctx.fillRect(k, 0, 1, S); vctx.fillRect(S - 1 - k, 0, 1, S);
    }
    ctx.save();
    ctx.beginPath();
    ctx.arc(L.port.cx, L.port.cy, L.port.rin, 0, Math.PI * 2);
    ctx.clip();
    ctx.drawImage(viewCanvas, L.port.cx - S / 2, L.port.cy - S / 2);
    ctx.fillStyle = 'rgba(255,255,255,0.10)';
    for (let k = 0; k < 14; k++) ctx.fillRect(L.port.cx - 38 + k, L.port.cy - 36 + Math.round(k * 0.35), 1, 1);
    ctx.fillRect(L.port.cx - 36, L.port.cy - 32, 7, 1);
    ctx.restore();
    drawInstruments(ctx, L, state, fpv, world, input, t);
  }

  function destroy() {
    leave();
    win.clearTimeout(hintTimer);
    if (typeof root.remove === 'function') root.remove();
  }

  return {
    enter, leave, render, destroy, root, canvas, padBtns, showHint,
    isActive: () => active,
    focalDeg: FPV_FOV_DEG
  };
}
