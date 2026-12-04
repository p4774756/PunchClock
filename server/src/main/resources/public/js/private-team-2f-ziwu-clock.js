/**
 * 二樓子午流注古風銅鐘（#1066）。
 * 由 neijing-ui 掛上，不進入首屏依賴。
 */
import {
  ZIWU_PERIODS,
  formatZiwuRange,
  ziwuHandAngle,
  ziwuPeriodAt
} from './private-team-2f-neijing.js';

const FACE = 1024;
const FONT = '"Kaiti TC", "STKaiti", "KaiTi", "Noto Serif TC", "PingFang TC", serif';
const FONT_SANS = '"PingFang TC", "Noto Sans TC", sans-serif';

function canvasTex(THREELib, w, h, draw) {
  const c = document.createElement('canvas');
  c.width = w;
  c.height = h;
  draw(c.getContext('2d'), w, h);
  const t = new THREELib.CanvasTexture(c);
  t.colorSpace = THREELib.SRGBColorSpace;
  t.needsUpdate = true;
  return t;
}

function markPick(root, role) {
  root.userData.pickRole = role;
  root.traverse((o) => {
    if (o.isMesh || o.isSprite) o.userData.pickRole = role;
  });
}

function sectorStart(index) {
  return (index / 12) * Math.PI * 2 - Math.PI / 2 - Math.PI / 12;
}

export function drawZiwuClockFace(g, w, h, period) {
  const p = period || ziwuPeriodAt();
  const cx = w / 2;
  const cy = h / 2;
  const r = w * 0.492;
  g.clearRect(0, 0, w, h);
  g.save();
  g.translate(cx, cy);

  // 內層漆面
  const face = g.createRadialGradient(0, 0, r * 0.08, 0, 0, r * 0.82);
  face.addColorStop(0, '#2a1c0c');
  face.addColorStop(0.45, '#1a140e');
  face.addColorStop(1, '#100c08');
  g.fillStyle = face;
  g.beginPath();
  g.arc(0, 0, r * 0.86, 0, Math.PI * 2);
  g.fill();

  // 當令時辰格發光
  if (p && Number.isFinite(p.index)) {
    const a0 = sectorStart(p.index);
    const a1 = a0 + Math.PI / 6;
    g.beginPath();
    g.arc(0, 0, r * 0.84, a0, a1);
    g.arc(0, 0, r * 0.30, a1, a0, true);
    g.closePath();
    const glow = g.createRadialGradient(0, 0, r * 0.28, 0, 0, r * 0.84);
    glow.addColorStop(0, 'rgba(255, 214, 90, 0.08)');
    glow.addColorStop(0.55, 'rgba(255, 214, 90, 0.34)');
    glow.addColorStop(1, 'rgba(255, 232, 140, 0.5)');
    g.fillStyle = glow;
    g.fill();
    g.strokeStyle = 'rgba(255, 224, 120, 0.7)';
    g.lineWidth = Math.max(2, w * 0.004);
    g.stroke();
  }

  // 銅框：外環＋內環＋釘飾
  const frameOuter = g.createRadialGradient(-r * 0.18, -r * 0.22, r * 0.05, 0, 0, r);
  frameOuter.addColorStop(0, '#f3d58a');
  frameOuter.addColorStop(0.22, '#d7a44a');
  frameOuter.addColorStop(0.55, '#8a5a22');
  frameOuter.addColorStop(0.82, '#3a2410');
  frameOuter.addColorStop(1, '#1a1008');
  g.fillStyle = frameOuter;
  g.beginPath();
  g.arc(0, 0, r, 0, Math.PI * 2);
  g.arc(0, 0, r * 0.86, 0, Math.PI * 2, true);
  g.fill();

  g.strokeStyle = '#f0d78a';
  g.lineWidth = Math.max(2, w * 0.007);
  g.beginPath();
  g.arc(0, 0, r * 0.975, 0, Math.PI * 2);
  g.stroke();
  g.strokeStyle = '#5a3410';
  g.lineWidth = Math.max(2, w * 0.005);
  g.beginPath();
  g.arc(0, 0, r * 0.87, 0, Math.PI * 2);
  g.stroke();
  g.strokeStyle = '#c9a64a';
  g.lineWidth = Math.max(1.5, w * 0.0035);
  g.beginPath();
  g.arc(0, 0, r * 0.90, 0, Math.PI * 2);
  g.stroke();

  // 框上刻痕與四正釘
  for (let i = 0; i < 72; i++) {
    const ang = (i / 72) * Math.PI * 2 - Math.PI / 2;
    const major = i % 6 === 0;
    const r0 = r * (major ? 0.905 : 0.935);
    const r1 = r * 0.968;
    g.strokeStyle = major ? '#f3e3a6' : 'rgba(60, 32, 10, 0.85)';
    g.lineWidth = major ? Math.max(2, w * 0.005) : Math.max(1, w * 0.0025);
    g.beginPath();
    g.moveTo(Math.cos(ang) * r0, Math.sin(ang) * r0);
    g.lineTo(Math.cos(ang) * r1, Math.sin(ang) * r1);
    g.stroke();
  }
  for (let i = 0; i < 4; i++) {
    const ang = (i / 4) * Math.PI * 2 - Math.PI / 2;
    const rr = r * 0.93;
    const x = Math.cos(ang) * rr;
    const y = Math.sin(ang) * rr;
    const pr = r * 0.028;
    const stud = g.createRadialGradient(x - pr * 0.3, y - pr * 0.3, pr * 0.15, x, y, pr);
    stud.addColorStop(0, '#fff3c0');
    stud.addColorStop(0.4, '#d4a44a');
    stud.addColorStop(1, '#4a2a10');
    g.fillStyle = stud;
    g.beginPath();
    g.arc(x, y, pr, 0, Math.PI * 2);
    g.fill();
  }

  // 隔線：外圈時辰／內圈經絡
  for (let i = 0; i < 12; i++) {
    const ang = sectorStart(i);
    g.strokeStyle = 'rgba(201, 166, 74, 0.35)';
    g.lineWidth = Math.max(1, w * 0.002);
    g.beginPath();
    g.moveTo(Math.cos(ang) * r * 0.32, Math.sin(ang) * r * 0.32);
    g.lineTo(Math.cos(ang) * r * 0.84, Math.sin(ang) * r * 0.84);
    g.stroke();
  }

  g.textAlign = 'center';
  g.textBaseline = 'middle';
  for (let i = 0; i < 12; i++) {
    const mid = sectorStart(i) + Math.PI / 12;
    const on = p && p.index === i;
    const period = ZIWU_PERIODS[i];
    const xB = Math.cos(mid) * r * 0.745;
    const yB = Math.sin(mid) * r * 0.745;
    g.fillStyle = on ? '#fff3c0' : '#e8d9a8';
    g.font = (on ? 'bold ' : '') + Math.round(w * 0.052) + 'px ' + FONT;
    g.shadowColor = on ? 'rgba(255, 210, 80, 0.8)' : 'transparent';
    g.shadowBlur = on ? 12 : 0;
    g.fillText(period.branch, xB, yB);
    g.shadowBlur = 0;
    const xM = Math.cos(mid) * r * 0.52;
    const yM = Math.sin(mid) * r * 0.52;
    g.fillStyle = on ? '#ffe08a' : '#c9b88a';
    g.font = (on ? 'bold ' : '') + Math.round(w * 0.028) + 'px ' + FONT_SANS;
    g.fillText(period.short, xM, yM);
  }

  // 指針（在中央圓蓋底下）
  const ang = ziwuHandAngle(p);
  g.save();
  g.rotate(ang);
  const handLen = r * 0.80;
  const handW = r * 0.028;
  g.shadowColor = 'rgba(0,0,0,0.45)';
  g.shadowBlur = 8;
  g.shadowOffsetY = 2;
  g.fillStyle = '#3a2410';
  g.beginPath();
  g.moveTo(-handW * 0.7, 0);
  g.lineTo(0, -handW * 0.55);
  g.lineTo(handLen, 0);
  g.lineTo(0, handW * 0.55);
  g.closePath();
  g.fill();
  const blade = g.createLinearGradient(0, -handW, handLen, handW);
  blade.addColorStop(0, '#fff3c0');
  blade.addColorStop(0.25, '#e8c56a');
  blade.addColorStop(0.7, '#a06a22');
  blade.addColorStop(1, '#5a3410');
  g.fillStyle = blade;
  g.beginPath();
  g.moveTo(-handW * 0.45, 0);
  g.lineTo(0, -handW * 0.32);
  g.lineTo(handLen * 0.98, 0);
  g.lineTo(0, handW * 0.32);
  g.closePath();
  g.fill();
  // 尾端小配重
  g.fillStyle = '#8a5a22';
  g.beginPath();
  g.moveTo(0, -handW * 0.7);
  g.lineTo(-r * 0.10, 0);
  g.lineTo(0, handW * 0.7);
  g.closePath();
  g.fill();
  g.restore();

  // 中央圓蓋：時辰＋當令經＋注音
  const capR = r * 0.29;
  const cap = g.createRadialGradient(-capR * 0.25, -capR * 0.3, capR * 0.1, 0, 0, capR);
  cap.addColorStop(0, '#4a3018');
  cap.addColorStop(0.55, '#24160c');
  cap.addColorStop(1, '#140c08');
  g.fillStyle = cap;
  g.beginPath();
  g.arc(0, 0, capR, 0, Math.PI * 2);
  g.fill();
  g.strokeStyle = '#e8c56a';
  g.lineWidth = Math.max(2, w * 0.006);
  g.stroke();
  g.strokeStyle = '#7a4a18';
  g.lineWidth = Math.max(1, w * 0.003);
  g.beginPath();
  g.arc(0, 0, capR * 0.92, 0, Math.PI * 2);
  g.stroke();

  if (p) {
    const charSize = Math.round(w * 0.058);
    const zySize = Math.round(w * 0.022);
    // 注音在地支上方；軸心留在「時／當令」之間
    g.fillStyle = '#f8dc6e';
    g.font = zySize + 'px ' + FONT_SANS;
    g.fillText(p.branchZy, -charSize * 0.42, -capR * 0.58);
    g.fillStyle = '#fff6d0';
    g.font = 'bold ' + charSize + 'px ' + FONT;
    g.fillText(p.branch, -charSize * 0.42, -capR * 0.28);
    g.font = 'bold ' + Math.round(w * 0.040) + 'px ' + FONT;
    g.fillStyle = '#e8d9a8';
    g.fillText('時', charSize * 0.48, -capR * 0.26);
    g.fillStyle = '#ffe08a';
    g.font = 'bold ' + Math.round(w * 0.036) + 'px ' + FONT_SANS;
    g.fillText(p.short + '當令', 0, capR * 0.32);
    g.fillStyle = '#c9b88a';
    g.font = Math.round(w * 0.022) + 'px ' + FONT_SANS;
    g.fillText(formatZiwuRange(p), 0, capR * 0.52);
  }
  g.fillStyle = 'rgba(201, 166, 74, 0.9)';
  g.font = Math.round(w * 0.018) + 'px ' + FONT;
  g.fillText('納子法・後世整理', 0, capR * 0.78);

  // 軸心寶石
  const jewel = g.createRadialGradient(-r * 0.01, -r * 0.012, 0, 0, 0, r * 0.028);
  jewel.addColorStop(0, '#fff8d8');
  jewel.addColorStop(0.4, '#e8c56a');
  jewel.addColorStop(1, '#5a3410');
  g.fillStyle = jewel;
  g.beginPath();
  g.arc(0, 0, r * 0.028, 0, Math.PI * 2);
  g.fill();

  g.restore();
}

export function buildZiwuClock(THREELib, period) {
  const T = THREELib;
  const group = new T.Group();
  group.name = 'floor2ZiwuClock';
  const tex = canvasTex(T, FACE, FACE, (g, w, h) => drawZiwuClockFace(g, w, h, period || ziwuPeriodAt()));
  const mat = new T.MeshBasicMaterial({ map: tex, side: T.DoubleSide, transparent: true });
  const disc = new T.Mesh(new T.CircleGeometry(0.30, 64), mat);
  disc.name = 'floor2ZiwuClockFace';
  group.add(disc);
  const bronze = new T.MeshLambertMaterial({ color: 0x8a5a22, emissive: 0x2a1808, emissiveIntensity: 0.25 });
  const rim = new T.Mesh(new T.RingGeometry(0.30, 0.345, 64), bronze);
  rim.position.z = 0.006;
  group.add(rim);
  const rimInner = new T.Mesh(
    new T.RingGeometry(0.292, 0.308, 64),
    new T.MeshBasicMaterial({ color: 0xf0d78a, side: T.DoubleSide })
  );
  rimInner.position.z = 0.008;
  group.add(rimInner);
  const hit = new T.Mesh(
    new T.CircleGeometry(0.36, 32),
    new T.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false, side: T.DoubleSide })
  );
  hit.position.z = 0.01;
  group.add(hit);
  group.userData.clockTex = tex;
  group.userData.hint = '子午流注（後世整理，非內經原文），點選當令經絡';
  markPick(group, '2f:ziwu-clock');
  return group;
}

export function paintZiwuClock(group, period) {
  const tex = group && group.userData && group.userData.clockTex;
  if (!tex || !tex.image) return;
  const ctx = tex.image.getContext('2d');
  drawZiwuClockFace(ctx, tex.image.width, tex.image.height, period);
  tex.needsUpdate = true;
}
