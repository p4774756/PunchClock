/**
 * 二樓黃帝內經介面與 3D 道具（#1046）。
 * 由 buildFloor2.ensureNeijing() 動態 import，不進入首屏依賴。
 */
import * as THREE from './vendor/three.module.min.js';
import { FLOOR_HALF } from './private-team-scene-room.js';
import {
  clockHudHtml,
  quoteListHtml,
  passageCardHtml,
  shouldShowPassageCard,
  ziwuPeriodAt
} from './private-team-2f-neijing.js';

function canvasTex(w, h, draw) {
  const c = document.createElement('canvas');
  c.width = w;
  c.height = h;
  draw(c.getContext('2d'), w, h);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  t.needsUpdate = true;
  return t;
}

function markPick(root, role) {
  root.userData.pickRole = role;
  root.traverse((o) => {
    if (o.isMesh || o.isSprite) o.userData.pickRole = role;
  });
}

function bambooSlipTexture(title) {
  return canvasTex(64, 256, (g, w, h) => {
    g.fillStyle = '#c9a45a';
    g.fillRect(0, 0, w, h);
    g.fillStyle = '#b8893d';
    for (let y = 0; y < h; y += 8) {
      g.globalAlpha = 0.18 + ((y * 13) % 7) / 40;
      g.fillRect(0, y, w, 3);
    }
    g.globalAlpha = 1;
    g.fillStyle = '#5a3a14';
    g.fillRect(2, 0, 2, h);
    g.fillRect(w - 4, 0, 2, h);
    g.fillStyle = '#3a2410';
    g.font = 'bold 28px "Kaiti TC", "KaiTi", "STKaiti", serif';
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    const chars = Array.from(title);
    const step = Math.min(36, (h - 40) / Math.max(chars.length, 1));
    chars.forEach((ch, i) => {
      g.fillText(ch, w / 2, 28 + i * step);
    });
  });
}

function drawClockFace(g, w, h, period) {
  const cx = w / 2;
  const cy = h / 2;
  const r = w * 0.46;
  g.clearRect(0, 0, w, h);
  g.fillStyle = '#1a2744';
  g.beginPath();
  g.arc(cx, cy, r, 0, Math.PI * 2);
  g.fill();
  g.strokeStyle = '#c9a64a';
  g.lineWidth = 6;
  g.stroke();
  const branches = '子丑寅卯辰巳午未申酉戌亥';
  for (let i = 0; i < 12; i++) {
    const ang = (i / 12) * Math.PI * 2 - Math.PI / 2;
    const on = period && period.index === i;
    g.fillStyle = on ? '#f8dc6e' : '#e8d9a8';
    g.font = (on ? 'bold ' : '') + '28px "PingFang TC", "Noto Sans TC", sans-serif';
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    g.fillText(branches[i], cx + Math.cos(ang) * r * 0.78, cy + Math.sin(ang) * r * 0.78);
  }
  g.fillStyle = '#f3e3a6';
  g.font = 'bold 36px "PingFang TC", "Noto Sans TC", sans-serif';
  g.textAlign = 'center';
  g.textBaseline = 'middle';
  if (period) {
    g.fillText(period.branch + '時', cx, cy - 18);
    g.font = 'bold 28px "PingFang TC", "Noto Sans TC", sans-serif';
    g.fillStyle = '#f8dc6e';
    g.fillText(period.short, cx, cy + 22);
  }
}

export function buildBambooShelf(THREELib) {
  const T = THREELib || THREE;
  const group = new T.Group();
  group.name = 'floor2BambooShelf';
  const wood = new T.MeshLambertMaterial({ color: 0x8a5a28 });
  const dark = new T.MeshLambertMaterial({ color: 0x5a3a14 });
  const frame = new T.Mesh(new T.BoxGeometry(0.08, 0.92, 0.62), wood);
  frame.position.set(0, 0.62, 0);
  group.add(frame);
  const back = new T.Mesh(new T.BoxGeometry(0.02, 0.84, 0.56), dark);
  back.position.set(-0.04, 0.62, 0);
  group.add(back);
  const titles = ['上工', '治未病', '四氣', '經脈'];
  titles.forEach((title, i) => {
    const mat = new T.MeshLambertMaterial({ map: bambooSlipTexture(title) });
    const slip = new T.Mesh(new T.BoxGeometry(0.02, 0.7, 0.09), mat);
    slip.position.set(0.03, 0.66, -0.2 + i * 0.13);
    group.add(slip);
  });
  const rail = new T.Mesh(new T.BoxGeometry(0.05, 0.03, 0.58), wood);
  rail.position.set(0.03, 0.28, 0);
  group.add(rail);
  markPick(group, '2f:bamboo-shelf');
  return group;
}

export function buildZiwuClock(THREELib, period) {
  const T = THREELib || THREE;
  const group = new T.Group();
  group.name = 'floor2ZiwuClock';
  const tex = canvasTex(256, 256, (g, w, h) => drawClockFace(g, w, h, period || ziwuPeriodAt()));
  const mat = new T.MeshBasicMaterial({ map: tex });
  const disc = new T.Mesh(new T.CircleGeometry(0.16, 32), mat);
  disc.name = 'floor2ZiwuClockFace';
  group.add(disc);
  const rim = new T.Mesh(
    new T.RingGeometry(0.16, 0.175, 32),
    new T.MeshBasicMaterial({ color: 0xc9a64a, side: T.DoubleSide })
  );
  rim.position.z = 0.001;
  group.add(rim);
  group.userData.clockTex = tex;
  markPick(group, '2f:ziwu-clock');
  return group;
}

export function paintZiwuClock(group, period) {
  const tex = group && group.userData && group.userData.clockTex;
  if (!tex || !tex.image) return;
  const ctx = tex.image.getContext('2d');
  drawClockFace(ctx, tex.image.width, tex.image.height, period);
  tex.needsUpdate = true;
}

/**
 * 掛上二樓的竹簡、時鐘與面板。
 * ctx：{ group, clickables, canvas, doc, win, isActive, getGirl, period }
 */
export function mountNeijingFloor2(ctx) {
  const doc = ctx.doc || (typeof document !== 'undefined' ? document : null);
  const canvas = ctx.canvas;
  const group = ctx.group;
  const clickables = ctx.clickables || [];
  const stage =
    (canvas && canvas.closest && (canvas.closest('[data-private-team-stage]') || canvas.parentElement)) ||
    (doc && doc.querySelector && doc.querySelector('[data-private-team-stage]')) ||
    null;

  const shelf = buildBambooShelf(THREE);
  // 左牆內側、避開後牆紙燈（z≈-1.3）與前左樓梯開口。
  shelf.position.set(-FLOOR_HALF + 0.10, 0, 0.42);
  shelf.rotation.y = Math.PI / 2;
  group.add(shelf);
  clickables.push(shelf);

  let period = ziwuPeriodAt();
  const clock = buildZiwuClock(THREE, period);
  clock.position.set(-FLOOR_HALF + 0.09, 1.42, -0.42);
  clock.rotation.y = Math.PI / 2;
  group.add(clock);
  clickables.push(clock);

  let hud = null;
  let shelfPanel = null;
  let passageCard = null;
  let girlRef = ctx.getGirl ? ctx.getGirl() : null;
  let rawSetFilter = null;
  let closedPassage = false;
  let lastMinute = -1;

  function bindStage() {
    if (!doc || !stage) return;
    if (!hud) {
      hud = doc.createElement('div');
      hud.className = 'pt-2f-neijing-hud';
      hud.hidden = true;
      const hudTl = stage.querySelector('.pt-hud-tl');
      if (hudTl) hudTl.appendChild(hud);
      else stage.appendChild(hud);
      hud.addEventListener('click', (ev) => {
        const chip = ev.target.closest('[data-pt-2f-ziwu]');
        if (chip) {
          ev.preventDefault();
          selectCurrentMeridian();
          return;
        }
        const open = ev.target.closest('[data-pt-2f-shelf-open]');
        if (open) {
          ev.preventDefault();
          openShelf();
        }
      });
    }
    if (!shelfPanel) {
      shelfPanel = doc.createElement('div');
      shelfPanel.className = 'pt-2f-neijing-shelf';
      shelfPanel.hidden = true;
      shelfPanel.setAttribute('role', 'dialog');
      shelfPanel.setAttribute('aria-label', '黃帝內經竹簡');
      shelfPanel.innerHTML = quoteListHtml();
      stage.appendChild(shelfPanel);
      shelfPanel.addEventListener('click', (ev) => {
        if (ev.target.closest('[data-pt-2f-shelf-close]')) {
          ev.preventDefault();
          closeShelf();
        }
      });
    }
    if (!passageCard) {
      passageCard = doc.createElement('aside');
      passageCard.className = 'pt-2f-neijing-card';
      passageCard.hidden = true;
      stage.appendChild(passageCard);
      passageCard.addEventListener('click', (ev) => {
        if (ev.target.closest('[data-pt-2f-neijing-close]')) {
          ev.preventDefault();
          closedPassage = true;
          passageCard.hidden = true;
        }
      });
    }
    if (canvas) canvas.__privateTeamNeijing = api;
  }

  function paintHud() {
    if (!hud) return;
    hud.innerHTML = clockHudHtml(period);
  }

  function syncPassage() {
    if (!passageCard) return;
    const filter = girlRef && girlRef.getFilter ? girlRef.getFilter() : { mode: 'meridian', meridian: null };
    if (!shouldShowPassageCard(filter) || closedPassage) {
      passageCard.hidden = true;
      passageCard.innerHTML = '';
      return;
    }
    passageCard.innerHTML = passageCardHtml(filter);
    passageCard.hidden = false;
  }

  function attachGirl(girl) {
    girlRef = girl || null;
    if (!girlRef || !girlRef.setFilter) return;
    if (girlRef.setFilter._neijingWrapped) {
      rawSetFilter = girlRef.setFilter;
      return;
    }
    rawSetFilter = girlRef.setFilter.bind(girlRef);
    const wrapped = (mode, id) => {
      const ret = rawSetFilter(mode, id);
      closedPassage = false;
      syncPassage();
      return ret;
    };
    wrapped._neijingWrapped = true;
    girlRef.setFilter = wrapped;
    if (typeof girlRef.setMeridian === 'function') {
      girlRef.setMeridian = (id) => girlRef.setFilter('meridian', id);
    }
    syncPassage();
  }

  function openShelf() {
    bindStage();
    if (!shelfPanel) return;
    shelfPanel.hidden = false;
  }

  function closeShelf() {
    if (shelfPanel) shelfPanel.hidden = true;
  }

  function selectCurrentMeridian() {
    period = ziwuPeriodAt();
    paintHud();
    paintZiwuClock(clock, period);
    const girl = girlRef || (ctx.getGirl && ctx.getGirl());
    if (girl && girl.setFilter) girl.setFilter('meridian', period.meridianId);
    closedPassage = false;
    syncPassage();
  }

  function setActive(on) {
    bindStage();
    const active = !!on && (!ctx.isActive || ctx.isActive());
    if (hud) hud.hidden = !active;
    if (!active) {
      closeShelf();
      if (passageCard) passageCard.hidden = true;
    } else {
      period = ziwuPeriodAt();
      paintHud();
      paintZiwuClock(clock, period);
      syncPassage();
    }
    if (shelf) shelf.visible = true;
    if (clock) clock.visible = true;
  }

  function tick(now) {
    const p = ziwuPeriodAt();
    if (p.minute === lastMinute && p.hour === period.hour && p.branch === period.branch) return;
    lastMinute = p.minute;
    period = p;
    paintHud();
    paintZiwuClock(clock, period);
  }

  const api = {
    shelf,
    clock,
    openShelf,
    closeShelf,
    selectCurrentMeridian,
    attachGirl,
    setActive,
    tick,
    syncPassage,
    getPeriod: () => period,
    projectProp(role) {
      const obj = role === '2f:ziwu-clock' ? clock : shelf;
      if (!obj || !ctx.camera || !canvas) return null;
      const cam = ctx.camera;
      const world = new THREE.Vector3();
      obj.getWorldPosition(world);
      world.project(cam);
      const rect = canvas.getBoundingClientRect();
      return {
        x: rect.left + ((world.x + 1) / 2) * rect.width,
        y: rect.top + ((1 - world.y) / 2) * rect.height
      };
    }
  };

  bindStage();
  if (girlRef) attachGirl(girlRef);
  setActive(ctx.isActive ? ctx.isActive() : true);
  if (canvas) canvas.__privateTeamNeijing = api;
  return api;
}

