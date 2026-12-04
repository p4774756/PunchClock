/**
 * 二樓黃帝內經介面與 3D 道具（#1046）。
 * 由 buildFloor2.ensureNeijing() 動態 import，不進入首屏依賴。
 */
import * as THREE from './vendor/three.module.min.js';
import { FLOOR_HALF } from './private-team-scene-room.js';
import {
  quoteListHtml,
  passageCardHtml,
  shouldShowPassageCard,
  ziwuPeriodAt,
  dailyQuoteIndex,
  nextQuoteIndex
} from './private-team-2f-neijing.js';
import { buildZiwuClock, paintZiwuClock } from './private-team-2f-ziwu-clock.js';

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
  return canvasTex(96, 280, (g, w, h) => {
    g.fillStyle = '#e8c57a';
    g.fillRect(0, 0, w, h);
    g.fillStyle = '#c9a45a';
    for (let y = 0; y < h; y += 7) {
      g.globalAlpha = 0.22 + ((y * 13) % 7) / 35;
      g.fillRect(0, y, w, 3);
    }
    g.globalAlpha = 1;
    g.fillStyle = '#8a5a28';
    g.fillRect(0, 0, 3, h);
    g.fillRect(w - 3, 0, 3, h);
    g.fillStyle = '#3a2410';
    g.font = 'bold 36px "Kaiti TC", "KaiTi", "STKaiti", "Noto Serif TC", serif';
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    const chars = Array.from(title);
    const step = Math.min(40, (h - 36) / Math.max(chars.length, 1));
    chars.forEach((ch, i) => {
      g.fillText(ch, w / 2, 28 + i * step);
    });
  });
}

function shelfGlowTexture() {
  return canvasTex(128, 128, (g, w, h) => {
    const cx = w / 2;
    const cy = h / 2;
    const grd = g.createRadialGradient(cx, cy, 6, cx, cy, w / 2);
    grd.addColorStop(0, 'rgba(255, 224, 130, 0.9)');
    grd.addColorStop(0.45, 'rgba(232, 180, 80, 0.32)');
    grd.addColorStop(1, 'rgba(232, 180, 80, 0)');
    g.fillStyle = grd;
    g.fillRect(0, 0, w, h);
  });
}

export function setBambooShelfHover(shelf, on) {
  if (!shelf) return;
  shelf.userData.hovered = !!on;
  const glow = shelf.userData.glow;
  if (on && glow && glow.material) glow.material.opacity = 0.92;
  const mats = shelf.userData.highlightMats || [];
  for (const mat of mats) {
    if (!mat || !mat.emissive) continue;
    mat.emissive.setHex(on ? 0x5a3a12 : 0x000000);
    mat.emissiveIntensity = on ? 0.4 : 0;
  }
}




export function buildBambooShelf(THREELib) {
  const T = THREELib || THREE;
  const group = new T.Group();
  group.name = 'floor2BambooShelf';
  // 薄邊在 X，正面朝房間＋X。不要再轉 90 度，否則從房內只看得到側邊深色板。
  const highlightMats = [];
  const wood = new T.MeshLambertMaterial({ color: 0xc4a05a });
  highlightMats.push(wood);
  const frame = new T.Mesh(new T.BoxGeometry(0.04, 0.98, 0.72), wood);
  frame.position.set(-0.01, 0.66, 0);
  group.add(frame);
  const backMat = new T.MeshLambertMaterial({ color: 0x8a6230 });
  highlightMats.push(backMat);
  const back = new T.Mesh(new T.BoxGeometry(0.015, 0.86, 0.64), backMat);
  back.position.set(-0.02, 0.68, 0);
  group.add(back);
  const titles = ['上工', '治未病', '四氣', '經脈', '陰陽'];
  const slipW = 0.10;
  const startZ = -((titles.length - 1) * 0.115) / 2;
  titles.forEach((title, i) => {
    const mat = new T.MeshLambertMaterial({ map: bambooSlipTexture(title) });
    highlightMats.push(mat);
    const slip = new T.Mesh(new T.BoxGeometry(0.018, 0.74, slipW), mat);
    slip.position.set(0.03, 0.70, startZ + i * 0.115);
    slip.rotation.y = (i - 2) * 0.03;
    group.add(slip);
  });
  const rail = new T.Mesh(new T.BoxGeometry(0.05, 0.03, 0.68), wood);
  rail.position.set(0.03, 0.30, 0);
  group.add(rail);
  const topRail = new T.Mesh(new T.BoxGeometry(0.05, 0.03, 0.68), wood);
  topRail.position.set(0.03, 1.08, 0);
  group.add(topRail);
  const glow = new T.Sprite(new T.SpriteMaterial({
    map: shelfGlowTexture(),
    transparent: true,
    depthWrite: false,
    opacity: 0.5
  }));
  glow.name = 'floor2BambooShelfGlow';
  glow.position.set(0.08, 0.72, 0);
  glow.scale.set(0.95, 1.2, 1);
  group.add(glow);
  // 熱區包住整座架子（含頂欄），不依賴已拿掉的漂浮標籤。
  const hit = new T.Mesh(
    new T.BoxGeometry(0.24, 1.2, 0.78),
    new T.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false })
  );
  hit.name = 'floor2BambooShelfHit';
  hit.position.set(0.08, 0.76, 0);
  group.add(hit);
  group.userData.glow = glow;
  group.userData.hit = hit;
  group.userData.highlightMats = highlightMats;
  markPick(group, '2f:bamboo-shelf');
  return group;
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
  // 左牆內側、避開後牆紙燈（z≈-1.3）與前左樓梯開口。正面朝房間，不再旋轉。
  shelf.position.set(-FLOOR_HALF + 0.08, 0, 0.42);
  group.add(shelf);
  clickables.push(shelf);

  let period = ziwuPeriodAt();
  const clock = buildZiwuClock(THREE, period);
  // 左牆靠後、紙燈與落地窗之間的空牆，並略為抬高，避免預設鏡頭被模特頭髮擋住（#1074）。
  // 紙燈在 (-1.35, 0, -1.3)，燈罩頂約 0.6 公尺，鐘面在其上方不會相撞。
  clock.position.set(-FLOOR_HALF + 0.09, 1.58, -1.08);
  clock.rotation.y = Math.PI / 2;
  group.add(clock);
  clickables.push(clock);
  if (ctx.hideProps) {
    // #1299：第一版先不帶回竹簡與子午流注銅鐘，只保留經絡與穴位。
    shelf.visible = false;
    clock.visible = false;
    for (const o of [shelf, clock]) {
      const i = clickables.indexOf(o);
      if (i >= 0) clickables.splice(i, 1);
    }
  }

  let shelfPanel = null;
  let shelfQuoteIndex = dailyQuoteIndex();
  let passageCard = null;
  let girlRef = ctx.getGirl ? ctx.getGirl() : null;
  let rawSetFilter = null;
  let unsubFilter = null;
  let closedPassage = false;
  let lastMinute = -1;
  let lastFilterKey = '';

  function bindStage() {
    if (!doc || !stage) return;
    // 時辰方塊已拿掉，只留牆上的子午流注銅鐘。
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
          return;
        }
        if (ev.target.closest('[data-pt-2f-quote-next]')) {
          ev.preventDefault();
          shelfQuoteIndex = nextQuoteIndex(shelfQuoteIndex);
          shelfPanel.innerHTML = quoteListHtml(undefined, shelfQuoteIndex);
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
    bindOverlayDismiss();
  }

  function bindOverlayDismiss() {
    if (!doc || doc.__ptNeijingOverlayDismiss) return;
    doc.__ptNeijingOverlayDismiss = true;
    doc.addEventListener('keydown', (ev) => {
      if (ev.key !== 'Escape') return;
      const shelfOpen = shelfPanel && !shelfPanel.hidden;
      const cardOpen = passageCard && !passageCard.hidden;
      if (!shelfOpen && !cardOpen) return;
      ev.preventDefault();
      if (shelfOpen) closeShelf();
      else {
        closedPassage = true;
        passageCard.hidden = true;
      }
    });
    doc.addEventListener('pointerdown', (ev) => {
      if (!shelfPanel || shelfPanel.hidden) return;
      const t = ev.target;
      if (t && t.closest && t.closest('.pt-2f-neijing-shelf')) return;
      closeShelf();
    }, true);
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

  function filterKeyOf(filter) {
    if (!filter) return '';
    return String(filter.mode || '') + ':' + String(filter.meridian || '') + ':' + String(filter.region || '');
  }

  function attachGirl(girl) {
    if (unsubFilter) {
      unsubFilter();
      unsubFilter = null;
    }
    girlRef = girl || null;
    if (!girlRef) return;
    // 下拉選單走 girl.js 的區域閉包 setFilter，只包 girl.setFilter 不會被叫到。
    if (typeof girlRef.onFilterChange === 'function') {
      unsubFilter = girlRef.onFilterChange(function () {
        closedPassage = false;
        lastFilterKey = filterKeyOf(girlRef.getFilter ? girlRef.getFilter() : null);
        syncPassage();
      });
    }
    if (girlRef.setFilter && !girlRef.setFilter._neijingWrapped) {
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
    }
    lastFilterKey = filterKeyOf(girlRef.getFilter ? girlRef.getFilter() : null);
    syncPassage();
  }

  function openShelf() {
    bindStage();
    if (!shelfPanel) return;
    shelfQuoteIndex = dailyQuoteIndex();
    shelfPanel.innerHTML = quoteListHtml(undefined, shelfQuoteIndex);
    shelfPanel.hidden = false;
  }

  function closeShelf() {
    if (shelfPanel) shelfPanel.hidden = true;
  }

  function selectCurrentMeridian() {
    period = ziwuPeriodAt();
    paintZiwuClock(clock, period);
    const girl = girlRef || (ctx.getGirl && ctx.getGirl());
    if (girl && girl.setFilter) girl.setFilter('meridian', period.meridianId);
    closedPassage = false;
    syncPassage();
  }

  function setActive(on) {
    bindStage();
    const active = !!on && (!ctx.isActive || ctx.isActive());
    if (!active) {
      closeShelf();
      if (passageCard) passageCard.hidden = true;
    } else {
      period = ziwuPeriodAt();
      paintZiwuClock(clock, period);
      syncPassage();
    }
    if (shelf) shelf.visible = !ctx.hideProps;
    if (clock) clock.visible = !ctx.hideProps;
  }

  function setShelfHover(on) {
    setBambooShelfHover(shelf, on);
  }

  function tick(now) {
    const p = ziwuPeriodAt();
    if (!(p.minute === lastMinute && p.hour === period.hour && p.branch === period.branch)) {
      lastMinute = p.minute;
      period = p;
      paintZiwuClock(clock, period);
    }
    const filter = girlRef && girlRef.getFilter ? girlRef.getFilter() : null;
    const key = filterKeyOf(filter);
    if (key !== lastFilterKey) {
      lastFilterKey = key;
      closedPassage = false;
      syncPassage();
    }
    const glow = shelf && shelf.userData && shelf.userData.glow;
    if (glow && glow.material && !shelf.userData.hovered) {
      const reduced = !!(ctx.sceneState && ctx.sceneState.reducedMotion);
      glow.material.opacity = reduced ? 0.5 : 0.42 + Math.sin((now || 0) * 0.0022) * 0.12;
    }
  }

  const api = {
    shelf,
    clock,
    openShelf,
    closeShelf,
    selectCurrentMeridian,
    attachGirl,
    setActive,
    setShelfHover,
    tick,
    syncPassage,
    getPeriod: () => period,
    projectProp(role) {
      const obj = role === '2f:ziwu-clock' ? clock : shelf;
      if (!obj || !ctx.camera || !canvas) return null;
      const cam = ctx.camera;
      const world = new THREE.Vector3();
      const aim = role === '2f:bamboo-shelf' && obj.userData && (obj.userData.hit || obj.userData.glow);
      if (aim && aim.getWorldPosition) aim.getWorldPosition(world);
      else obj.getWorldPosition(world);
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

