// /meridian 獨立二樓經絡研習室：只建經絡模特場景，不載入一樓與超時空。

import * as THREE from './vendor/three.module.min.js';
import {
  buildFloor2,
  isFloor2Standalone,
  FLOOR2_BASE_Y
} from './private-team-scene-2f.js';
import {
  STUDIO_DRAG_THRESHOLD_PX,
  STUDIO_VIEWS,
  baseOrbit,
  clampStudioPitch,
  easeInOut,
  lerpView,
  platformOpacity,
  studioCameraOffset,
  studioFocusPreset,
  studioPitchFromDrag,
  studioPitchMomentum,
  studioPitchVelocity,
  studioRegionFrame,
  studioViewPreset,
  studioYawFromDrag,
  studioYawMomentum,
  studioYawVelocity,
  wrapAngle
} from './meridian-studio.js';
import {
  MERIDIAN_THEME_EVENT,
  fillMeridianStudioCanvas,
  normalizeMeridianTheme,
  studioPaletteFor
} from './meridian-theme.js';
import {
  PRIVATE_TEAM_CAM_BASE,
  PRIVATE_TEAM_CAM_LOOK,
  clampPrivateTeamZoom,
  privateTeamDefaultFov,
  privateTeamDefaultZoom,
  privateTeamNarrowPortrait,
  privateTeamPanHintShouldShow,
  privateTeamPinchZoomFactor,
  privateTeamSceneAntialiasEnabled,
  privateTeamScenePixelRatio
} from './private-team-scene-controls.js';
import {
  privateTeamSceneLighting,
  privateTeamWindowPeriodFromTaipeiDate
} from './private-team-scene-window.js';
import { prefersReducedMotion, warmWebGLObject } from './private-team-transition.js';

const PAN_HINT_KEY = 'punchclock.meridian.panHintDismissed';
const PERIODS = ['day', 'sunset', 'night'];

export { isFloor2Standalone };

export function meridianPeriodFromClock(now) {
  return privateTeamWindowPeriodFromTaipeiDate(now instanceof Date ? now : new Date(now));
}

export function cycleMeridianPeriodMode(current) {
  const modes = ['auto', 'day', 'sunset', 'night'];
  const idx = modes.indexOf(current);
  return modes[((idx >= 0 ? idx : 0) + 1) % modes.length];
}

export function meridianPeriodLabel(mode, resolved) {
  if (mode === 'auto') {
    const map = { day: '白天', sunset: '黃昏', night: '夜間' };
    return '自動・' + (map[resolved] || '白天');
  }
  if (mode === 'sunset') return '黃昏';
  if (mode === 'night') return '夜間';
  return '白天';
}

const studioBgCache = {};

function readMeridianTheme(doc) {
  const el = doc && doc.documentElement;
  const raw = el && el.getAttribute && el.getAttribute('data-mh-theme');
  return normalizeMeridianTheme(raw || 'classic');
}


/** 攝影棚背景：classic 是柔和漸層（跟現在一樣）；pixel 是較細的點陣水下漸層。依主題＋時段快取。 */
function studioBackground(doc, period, theme) {
  const pal = studioPaletteFor(theme);
  const slot = pal.bg[period] ? period : 'day';
  const id = normalizeMeridianTheme(theme);
  const key = id + ':' + slot;
  if (studioBgCache[key]) return studioBgCache[key];
  const c = doc.createElement('canvas');
  if (pal.dither) {
    c.width = 128;
    c.height = 256;
  } else {
    c.width = 8;
    c.height = 256;
  }
  fillMeridianStudioCanvas(c.getContext('2d'), c.width, c.height, id, slot);
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  if (pal.dither) {
    tex.magFilter = THREE.NearestFilter;
    tex.minFilter = THREE.NearestFilter;
    tex.generateMipmaps = false;
  }
  studioBgCache[key] = tex;
  return tex;
}

export function resolveMeridianPeriod(mode, now) {
  if (mode === 'day' || mode === 'sunset' || mode === 'night') return mode;
  return meridianPeriodFromClock(now);
}

/**
 * 掛上只含二樓經絡研習室的 WebGL 場景。opts.standalone 會傳給 buildFloor2。
 */
export function mountMeridianScene(canvas, opts) {
  const win = (opts && opts.win) || globalThis;
  const doc = (opts && opts.doc) || globalThis.document;
  const nowFn = (opts && opts.now) ? opts.now : () => new Date();
  const sceneOpts = Object.assign({}, opts, { standalone: true });
  const sceneState = {
    currentFloor: 2,
    zoomFactor: 1,
    yawRadians: 0,
    pitchRadians: 0,
    yawMomentumVel: 0,
    pitchMomentumVel: 0,
    floorZoomMul: 1,
    windowVistaPeriod: 'day',
    reducedMotion: prefersReducedMotion(win),
    userAdjustedOrbit: false,
    sceneInputEnabled: true
  };

  const renderer = new THREE.WebGLRenderer({
    canvas,
    antialias: privateTeamSceneAntialiasEnabled(win),
    alpha: false
  });
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.2;
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.setPixelRatio(privateTeamScenePixelRatio(win));

  const scene = new THREE.Scene();
  // #1299：繞圓台中心（模特雙腳中點）旋轉，不再沿用舊房間偏移的 x/z。
  const camLook = new THREE.Vector3(0, PRIVATE_TEAM_CAM_LOOK.y, 0);
  const camBase = new THREE.Vector3(PRIVATE_TEAM_CAM_BASE.x, PRIVATE_TEAM_CAM_BASE.y, PRIVATE_TEAM_CAM_BASE.z);
  const orbitBase = baseOrbit(camBase, camLook);
  const camYawAxis = new THREE.Vector3(0, 1, 0);
  const camOrbitDir = new THREE.Vector3();
  const camPitchAxis = new THREE.Vector3();
  let userAdjustedZoom = false;
  let defaultViewApplied = false;
  let panHintEl = null;
  let panHintHideTimer = 0;
  let running = true;
  let animationPaused = false;
  let raf = 0;
  let lastTick = 0;
  let lastAutoPeriodMs = 0;
  let periodMode = 'auto';
  let lastActiveMs = 0;
  let viewTween = null;
  function markActive() { lastActiveMs = (win.performance && win.performance.now) ? win.performance.now() : 0; }

  function sceneViewportSize() {
    const parent = canvas.parentElement;
    const w = parent ? parent.clientWidth : win.innerWidth || 0;
    const h = parent ? parent.clientHeight : win.innerHeight || 0;
    return { w, h };
  }

  function panHintDismissed() {
    try {
      return win.localStorage.getItem(PAN_HINT_KEY) === '1';
    } catch (_e) {
      return false;
    }
  }

  function dismissPanHint(persist) {
    if (panHintHideTimer) {
      win.clearTimeout(panHintHideTimer);
      panHintHideTimer = 0;
    }
    if (panHintEl) {
      panHintEl.hidden = true;
      panHintEl.setAttribute('aria-hidden', 'true');
    }
    if (persist) {
      try {
        win.localStorage.setItem(PAN_HINT_KEY, '1');
      } catch (_e) { /* noop */ }
    }
  }

  function syncPanHint() {
    const stage = canvas.parentElement;
    if (!stage) return;
    const vp = sceneViewportSize();
    const show = privateTeamPanHintShouldShow(privateTeamNarrowPortrait(vp.w, vp.h), panHintDismissed());
    if (!show) {
      if (panHintEl) panHintEl.hidden = true;
      return;
    }
    if (!panHintEl) {
      panHintEl = doc.createElement('div');
      panHintEl.className = 'pt-pan-hint';
      panHintEl.textContent = '左右滑動';
      panHintEl.setAttribute('aria-hidden', 'true');
      stage.appendChild(panHintEl);
      panHintHideTimer = win.setTimeout(() => dismissPanHint(true), 9000);
    }
    panHintEl.hidden = false;
  }

  const camera = new THREE.PerspectiveCamera(privateTeamDefaultFov(1, 1), 1, 0.1, 80);

  function applyCameraView() {
    sceneState.zoomFactor = clampPrivateTeamZoom(sceneState.zoomFactor);
    sceneState.pitchRadians = clampStudioPitch(sceneState.pitchRadians, orbitBase.elev);
    const floorZoomMul = Number.isFinite(sceneState.floorZoomMul) ? sceneState.floorZoomMul : 1;
    const dist = orbitBase.dist * sceneState.zoomFactor * floorZoomMul * 0.82;
    const off = studioCameraOffset(orbitBase, sceneState.yawRadians, sceneState.pitchRadians, dist);
    camera.position.set(camLook.x + off.x, camLook.y + off.y, camLook.z + off.z);
    camera.lookAt(camLook);
    camera.updateMatrixWorld(true);
    const f2 = sceneState.floor2;
    if (f2 && typeof f2.setStudioOpacity === 'function') f2.setStudioOpacity(platformOpacity(off.elev));
    markActive();
  }

  function applyZoom(factor, fromUser) {
    sceneState.zoomFactor = clampPrivateTeamZoom(factor);
    if (fromUser) userAdjustedZoom = true;
    applyCameraView();
  }

  function applyDefaultView() {
    const vp = sceneViewportSize();
    camera.fov = privateTeamDefaultFov(vp.w, vp.h);
    camera.updateProjectionMatrix();
    if (!sceneState.userAdjustedOrbit) {
      const front = studioViewPreset('front', orbitBase);
      sceneState.yawRadians = front.yaw;
      sceneState.pitchRadians = front.pitch;
    }
    if (!userAdjustedZoom) {
      sceneState.zoomFactor = privateTeamDefaultZoom(vp.w, vp.h);
    }
    defaultViewApplied = true;
    applyCameraView();
  }

  let studioTheme = readMeridianTheme(doc);
  const lighting0 = privateTeamSceneLighting('day');
  scene.background = studioBackground(doc, 'day', studioTheme);
  const amb = new THREE.AmbientLight(lighting0.ambColor, lighting0.amb);
  const hemi = new THREE.HemisphereLight(0xe4eeff, 0x6a7078, lighting0.hemi);
  const dir = new THREE.DirectionalLight(lighting0.dirColor, lighting0.dir + (lighting0.dirBoost || 0));
  dir.position.set(1.4, 6.2, -7.5);
  scene.add(amb, hemi, dir);

  const root = new THREE.Group();
  scene.add(root);
  const clickables = [];

  function applyPeriod(period) {
    const p = PERIODS.includes(period) ? period : 'day';
    sceneState.windowVistaPeriod = p;
    const lighting = privateTeamSceneLighting(p);
    scene.background = studioBackground(doc, p, studioTheme);
    amb.color.setHex(lighting.ambColor);
    amb.intensity = lighting.amb;
    hemi.intensity = lighting.hemi;
    dir.color.setHex(lighting.dirColor);
    dir.intensity = lighting.dir + (lighting.dirBoost != null ? lighting.dirBoost : 0.05);
    if (floor2 && typeof floor2.applyPeriod === 'function') floor2.applyPeriod(p);
  }

  function applyStudioTheme(theme) {
    studioTheme = normalizeMeridianTheme(theme);
    const p = sceneState.windowVistaPeriod || 'day';
    scene.background = studioBackground(doc, p, studioTheme);
    if (floor2 && typeof floor2.setStudioTheme === 'function') floor2.setStudioTheme(studioTheme);
  }

  function onMeridianThemeChange(ev) {
    const next = ev && ev.detail && ev.detail.theme;
    applyStudioTheme(next || readMeridianTheme(doc));
  }
  if (doc && typeof doc.addEventListener === 'function') {
    doc.addEventListener(MERIDIAN_THEME_EVENT, onMeridianThemeChange);
  }

  const floor2 = buildFloor2({
    root,
    sceneState,
    camLook,
    camBase,
    applyCameraView,
    camera,
    canvas,
    clickables,
    doc,
    win,
    setView,
    focusPoint,
    frameAcupoints,
    opts: sceneOpts
  });
  sceneState.floor2 = floor2;
  applyPeriod(resolveMeridianPeriod(periodMode, nowFn()));
  applyStudioTheme(studioTheme);
  applyDefaultView();

  const raycaster = new THREE.Raycaster();
  raycaster.params.Line.threshold = 0.08;
  raycaster.params.Points.threshold = 0.08;
  const pointer = new THREE.Vector2();
  const activePointers = new Map();
  let pinchActive = false;
  let pinchStartDist = 0;
  let pinchStartZoom = 1;
  let orbitPointerId = null;
  let orbitStartX = 0;
  let orbitStartY = 0;
  let orbitStartYaw = 0;
  let orbitStartPitch = 0;
  let orbitDragged = false;
  let orbitPendingRole = null;
  let orbitLastMoveMs = 0;
  let orbitLastClientX = 0;
  let orbitLastClientY = 0;

  function pointerDistance() {
    const pts = Array.from(activePointers.values());
    if (pts.length < 2) return 0;
    return Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
  }

  function resetOrbitGesture() {
    orbitPointerId = null;
    orbitDragged = false;
    orbitPendingRole = null;
  }

  function pickTarget(clientX, clientY) {
    if (floor2 && typeof floor2.pick === 'function') {
      const role2 = floor2.pick(clientX, clientY);
      if (role2) return role2;
    }
    if (!clickables.length) return null;
    const rect = canvas.getBoundingClientRect();
    if (!(rect.width > 0) || !(rect.height > 0)) return null;
    pointer.x = ((clientX - rect.left) / rect.width) * 2 - 1;
    pointer.y = -((clientY - rect.top) / rect.height) * 2 + 1;
    raycaster.setFromCamera(pointer, camera);
    const hits = raycaster.intersectObjects(clickables, true);
    for (let i = 0; i < hits.length; i++) {
      let obj = hits[i].object;
      while (obj) {
        const role = obj.userData && obj.userData.pickRole;
        if (role && role !== '2f:stairs' && role !== '2f:pipeline-portal') return role;
        obj = obj.parent;
      }
    }
    return null;
  }

  function activatePickRole(role) {
    if (!role || role === '2f:stairs' || role === '2f:pipeline-portal' || role === 'pipeline-portal') return;
    if (floor2 && typeof floor2.activate === 'function') floor2.activate(role);
  }

  function handlePointerDown(ev) {
    if (!sceneState.sceneInputEnabled) return;
    activePointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    viewTween = null;
    markActive();
    if (activePointers.size >= 2) {
      pinchActive = true;
      pinchStartDist = pointerDistance();
      pinchStartZoom = sceneState.zoomFactor;
      resetOrbitGesture();
      ev.preventDefault();
      return;
    }
    if (pinchActive) return;
    orbitPointerId = ev.pointerId;
    orbitStartX = ev.clientX;
    orbitStartY = ev.clientY;
    orbitStartYaw = sceneState.yawRadians;
    orbitStartPitch = sceneState.pitchRadians;
    orbitDragged = false;
    orbitPendingRole = pickTarget(ev.clientX, ev.clientY);
    orbitLastMoveMs = performance.now();
    orbitLastClientX = ev.clientX;
    orbitLastClientY = ev.clientY;
    sceneState.yawMomentumVel = 0;
    sceneState.pitchMomentumVel = 0;
    if (orbitPendingRole) ev.preventDefault();
  }

  function handlePointerMove(ev) {
    if (!activePointers.has(ev.pointerId)) return;
    activePointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (pinchActive && activePointers.size >= 2 && pinchStartDist > 0) {
      applyZoom(privateTeamPinchZoomFactor(pinchStartZoom, pinchStartDist, pointerDistance()), true);
      ev.preventDefault();
      return;
    }
    if (!pinchActive && orbitPointerId === ev.pointerId && activePointers.size === 1) {
      const dx = ev.clientX - orbitStartX;
      const dy = ev.clientY - orbitStartY;
      if (!orbitDragged && Math.hypot(dx, dy) > STUDIO_DRAG_THRESHOLD_PX) {
        orbitDragged = true;
        sceneState.userAdjustedOrbit = true;
        try { canvas.setPointerCapture(ev.pointerId); } catch (_e) { /* noop */ }
      markActive();
      }
      if (orbitDragged) {
        const rect = canvas.getBoundingClientRect();
        const vp = sceneViewportSize();
        orbitLastClientX = ev.clientX;
        orbitLastClientY = ev.clientY;
        orbitLastMoveMs = performance.now();
        const canvasH = vp.h || rect.height;
        viewTween = null;
        sceneState.yawRadians = studioYawFromDrag(orbitStartYaw, dx, rect.width);
        sceneState.pitchRadians = studioPitchFromDrag(orbitStartPitch, dy, canvasH, orbitBase.elev);
        applyCameraView();
        ev.preventDefault();
        canvas.style.cursor = 'grabbing';
        return;
      }
    }
    if (!pinchActive && !orbitDragged) updatePointerHover(ev.clientX, ev.clientY, ev);
  }

  function shouldPreviewHover(ev) {
    if (ev && ev.pointerType === 'touch') return false;
    const coarse = !!(win.matchMedia && win.matchMedia('(pointer: coarse)').matches);
    if (coarse && (!ev || ev.pointerType !== 'mouse')) return false;
    return true;
  }

  function clearMeridianPreview() {
    const g = floor2 && floor2.girl;
    if (g && typeof g.previewMeridian === 'function') g.previewMeridian(null);
  }

  function updatePointerHover(clientX, clientY, ev) {
    if (!sceneState.sceneInputEnabled || pinchActive || orbitDragged) {
      if (!sceneState.sceneInputEnabled) {
        canvas.style.cursor = '';
        if (canvas && 'title' in canvas) canvas.title = '';
        clearMeridianPreview();
      }
      return;
    }
    const g = floor2 && floor2.girl;
    if (g && typeof g.previewFromPointer === 'function') {
      if (shouldPreviewHover(ev)) g.previewFromPointer(clientX, clientY);
      else g.previewMeridian(null);
    }
    const hover = pickTarget(clientX, clientY);
    canvas.style.cursor = hover ? 'pointer' : '';
    if (canvas && 'title' in canvas) {
      if (hover === '2f:bamboo-shelf') canvas.title = '竹簡';
      else if (hover === '2f:ziwu-clock') canvas.title = '子午流注（後世整理，非內經原文），點選當令經絡';
      else canvas.title = '';
    }
  }

  function handleHoverMove(ev) {
    if (orbitDragged || pinchActive) return;
    updatePointerHover(ev.clientX, ev.clientY, ev);
  }

  function handlePointerLeave() {
    if (orbitDragged || pinchActive) return;
    canvas.style.cursor = '';
    if (canvas && 'title' in canvas) canvas.title = '';
    clearMeridianPreview();
  }

  function clearPointer(ev) {
    activePointers.delete(ev.pointerId);
    if (activePointers.size < 2) {
      pinchActive = false;
      pinchStartDist = 0;
      // 雙指放開一指後，剩下那指不接手旋轉（否則模型會跳一下）；要再按一次才開始轉。
      if (activePointers.size === 1) resetOrbitGesture();
    }
  }

  function handlePointerUp(ev) {
    if (ev.pointerId === orbitPointerId) {
      if (!orbitDragged && orbitPendingRole) {
        activatePickRole(orbitPendingRole);
      } else if (orbitDragged) {
        dismissPanHint(true);
        if (!sceneState.reducedMotion) {
          const vp = sceneViewportSize();
          const rect = canvas.getBoundingClientRect();
          const dt = Math.max(performance.now() - orbitLastMoveMs, 16);
          const canvasH = vp.h || rect.height;
          const idleMs = performance.now() - orbitLastMoveMs;
          if (idleMs < 90) {
            sceneState.yawMomentumVel = studioYawVelocity(ev.clientX - orbitLastClientX, dt, rect.width);
            sceneState.pitchMomentumVel = studioPitchVelocity(ev.clientY - orbitLastClientY, dt, canvasH);
          }
        }
      }
      resetOrbitGesture();
      canvas.style.cursor = '';
      try {
        if (canvas.hasPointerCapture(ev.pointerId)) canvas.releasePointerCapture(ev.pointerId);
      } catch (_e) { /* noop */ }
    }
    clearPointer(ev);
  }

  function onWheel(ev) {
    if (!sceneState.sceneInputEnabled) return;
    ev.preventDefault();
    const step = ev.deltaY > 0 ? 0.045 : -0.045;
    applyZoom(sceneState.zoomFactor * (1 + step), true);
  }

  canvas.addEventListener('pointerdown', handlePointerDown);
  canvas.addEventListener('pointermove', handlePointerMove);
  canvas.addEventListener('pointermove', handleHoverMove);
  canvas.addEventListener('pointerleave', handlePointerLeave);
  canvas.addEventListener('pointerup', handlePointerUp);
  canvas.addEventListener('pointercancel', handlePointerUp);
  canvas.addEventListener('wheel', onWheel, { passive: false });

  function resize() {
    const vp = sceneViewportSize();
    const w = Math.max(1, vp.w);
    const h = Math.max(1, vp.h);
    renderer.setPixelRatio(privateTeamScenePixelRatio(win, w));
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    if (!defaultViewApplied || (!userAdjustedZoom && !sceneState.userAdjustedOrbit)) {
      applyDefaultView();
    } else {
      camera.fov = privateTeamDefaultFov(w, h);
      camera.updateProjectionMatrix();
      applyCameraView();
    }
    syncPanHint();
  }
  resize();
  if (typeof win.addEventListener === 'function') win.addEventListener('resize', resize);

  function tickMomentum(dtMs) {
    let moved = false;
    if (viewTween) {
      const t = Math.min(1, (performance.now() - viewTween.start) / viewTween.ms);
      const v = lerpView(viewTween.from, viewTween.to, easeInOut(t));
      sceneState.yawRadians = v.yaw;
      sceneState.pitchRadians = v.pitch;
      setLookRel(v.look);
      sceneState.floorZoomMul = v.zoomMul;
      if (t >= 1) {
        sceneState.yawRadians = wrapAngle(sceneState.yawRadians);
        viewTween = null;
      }
      moved = true;
    }
    if (!sceneState.reducedMotion) {
      if (sceneState.yawMomentumVel) {
        const next = studioYawMomentum(sceneState.yawRadians, sceneState.yawMomentumVel, dtMs);
        sceneState.yawRadians = next.yaw;
        sceneState.yawMomentumVel = next.vel;
        moved = true;
      }
      if (sceneState.pitchMomentumVel) {
        const next = studioPitchMomentum(sceneState.pitchRadians, sceneState.pitchMomentumVel, dtMs, orbitBase.elev);
        sceneState.pitchRadians = next.pitch;
        sceneState.pitchMomentumVel = next.vel;
        moved = true;
      }
    }
    if (moved) applyCameraView();
  }

  function setLookRel(rel) {
    const y = FLOOR2_BASE_Y + rel;
    const dy = y - camLook.y;
    camLook.y = y;
    camBase.y += dy;
  }

  function currentView() {
    return { yaw: sceneState.yawRadians, pitch: sceneState.pitchRadians, look: camLook.y - FLOOR2_BASE_Y, zoomMul: Number.isFinite(sceneState.floorZoomMul) ? sceneState.floorZoomMul : 1 };
  }

  /** 平滑轉到某個視角；減少動態偏好時直接切換。 */
  function animateTo(preset) {
    sceneState.userAdjustedOrbit = true;
    sceneState.yawMomentumVel = 0;
    sceneState.pitchMomentumVel = 0;
    const from = currentView();
    from.yaw = wrapAngle(from.yaw);
    const to = { yaw: preset.yaw, pitch: clampStudioPitch(preset.pitch, orbitBase.elev), look: preset.lookRel, zoomMul: preset.zoomMul };
    if (sceneState.reducedMotion) {
      sceneState.yawRadians = to.yaw;
      sceneState.pitchRadians = to.pitch;
      setLookRel(to.look);
      sceneState.floorZoomMul = to.zoomMul;
      viewTween = null;
      applyCameraView();
      return;
    }
    viewTween = { from, to, start: performance.now(), ms: 650 };
    markActive();
  }

  function setView(id) {
    if (!STUDIO_VIEWS.some((v) => v.id === id)) return false;
    animateTo(studioViewPreset(id, orbitBase));
    return true;
  }

  /** 穴位聚焦：normal / pos 為世界座標（pos.y 為絕對高度）。 */
  function focusPoint(pos, normal) {
    animateTo(studioFocusPreset(normal, pos.y - FLOOR2_BASE_Y, orbitBase));
  }

  /** 選區域時推近該部位；清除時回到全身預設。與 setView 共用同一段補間，避免互相覆蓋。 */
  function frameAcupoints(opts) {
    const front = studioViewPreset('front', orbitBase);
    const back = studioViewPreset('back', orbitBase);
    if (!opts) {
      animateTo({ yaw: front.yaw, pitch: front.pitch, lookRel: front.lookRel, zoomMul: front.zoomMul });
      return;
    }
    const framed = studioRegionFrame(opts.midY, opts.span);
    const facing = opts.facingBack ? back : front;
    animateTo({
      yaw: facing.yaw,
      pitch: facing.pitch,
      lookRel: framed.lookRel,
      zoomMul: framed.zoomMul
    });
  }

  function loop(now) {
    if (!running) return;
    raf = win.requestAnimationFrame(loop);
    if (animationPaused) return;
    const dt = lastTick ? Math.min(64, now - lastTick) : 16;
    // 閒置超過 2.5 秒且沒有流光動畫時降到約 8fps，省手機電力
    const flowing = !!(floor2 && floor2.girl && floor2.girl.getFlow && floor2.girl.getFlow());
    const idle = now - lastActiveMs > 2500 && !flowing && !viewTween;
    if (idle && lastTick && now - lastTick < 120) return;
    lastTick = now;
    tickMomentum(dt);
    if (floor2 && typeof floor2.tick === 'function') floor2.tick(now, dt);
    if (periodMode === 'auto' && now - lastAutoPeriodMs > 30000) {
      lastAutoPeriodMs = now;
      const next = resolveMeridianPeriod('auto', nowFn());
      if (next !== sceneState.windowVistaPeriod) applyPeriod(next);
    }
    renderer.render(scene, camera);
  }
  raf = win.requestAnimationFrame(loop);

  async function ensureReady() {
    const girl = floor2 && typeof floor2.ensureGirl === 'function' ? await floor2.ensureGirl() : null;
    if (floor2 && typeof floor2.ensureNeijing === 'function') await floor2.ensureNeijing();
    if (girl && girl.whenLinesReady) {
      try { await girl.whenLinesReady(); } catch (_e) { /* noop */ }
    }
    try {
      if (floor2 && floor2.group) await warmWebGLObject(renderer, floor2.group, scene, camera);
    } catch (_e) { /* noop */ }
    return girl;
  }

  function setPeriodMode(mode) {
    periodMode = mode === 'day' || mode === 'sunset' || mode === 'night' ? mode : 'auto';
    applyPeriod(resolveMeridianPeriod(periodMode, nowFn()));
    return { mode: periodMode, period: sceneState.windowVistaPeriod };
  }

  function destroy() {
    running = false;
    if (raf && typeof win.cancelAnimationFrame === 'function') win.cancelAnimationFrame(raf);
    if (typeof win.removeEventListener === 'function') win.removeEventListener('resize', resize);
    canvas.removeEventListener('pointerdown', handlePointerDown);
    canvas.removeEventListener('pointermove', handlePointerMove);
    canvas.removeEventListener('pointermove', handleHoverMove);
    canvas.removeEventListener('pointerleave', handlePointerLeave);
    canvas.removeEventListener('pointerup', handlePointerUp);
    canvas.removeEventListener('pointercancel', handlePointerUp);
    canvas.removeEventListener('wheel', onWheel);
    if (doc && typeof doc.removeEventListener === 'function') {
      doc.removeEventListener(MERIDIAN_THEME_EVENT, onMeridianThemeChange);
    }
    dismissPanHint(false);
    renderer.dispose();
  }

  return {
    destroy,
    ensureReady,
    setPeriodMode,
    getPeriodMode: () => periodMode,
    getPeriod: () => sceneState.windowVistaPeriod,
    getFloor: () => (floor2 && floor2.getFloor ? floor2.getFloor() : 2),
    setFloor: (next) => (floor2 && floor2.setFloor ? floor2.setFloor(next) : 2),
    getFloor2: () => floor2,
    hasStair: () => !!(root.getObjectByName('floor2SpiralStair') || (floor2 && floor2.stair)),
    hasPortal: () => !!(root.getObjectByName('floor2Portal') || (floor2 && floor2.portal)),
    hasGirl: () => !!(floor2 && floor2.girl),
    setAnimationPaused: (paused) => { animationPaused = !!paused; },
    setView,
    focusPoint,
    frameAcupoints,
    getViews: () => STUDIO_VIEWS.slice(),
    getOrbit: () => ({ yaw: sceneState.yawRadians, pitch: sceneState.pitchRadians, elev: orbitBase.elev - sceneState.pitchRadians }),
    markActive,
    applyPeriod,
    setStudioTheme: applyStudioTheme,
    getStudioTheme: () => studioTheme
  };
}
