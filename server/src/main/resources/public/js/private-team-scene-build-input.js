import * as THREE from './vendor/three.module.min.js';
import { privateTeamPinchZoomFactor, privateTeamDragExceedsThreshold, privateTeamYawFromDragDelta, privateTeamYawDragVelocityRadPerMs, privateTeamPitchDragVelocityRadPerMs, privateTeamPitchFromDragDelta } from './private-team-scene-controls.js';
import { privateTeamWindowCyclePreviewMode } from './private-team-scene-window.js';
import { nextLeftPosterIndex, formatLeftPosterIndexForStorage, PRIVATE_TEAM_LEFT_POSTER_IDX_KEY } from './private-team-scene-room.js';
import { preferOfficePickRole, pickRoleForFloor } from './private-team-scene-pick-role.js';
import { isOfficePortalRole, PORTAL_HINT_GO } from './private-team-scene-portal.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildPointerInput(ctx) {
  const {
    applyCameraView,
    applyWindowScenePeriod,
    applyZoom,
    bubble,
    camera,
    canvas,
    clickables,
    dismissPanHint,
    ensurePosterTexture,
    journalBoard,
    monitors,
    officeMusic,
    okiStaff,
    opts,
    playSecretaryWave,
    posterMat,
    posterTubeGroup,
    resolveVistaPeriod,
    sceneState,
    sceneViewportSize,
    showWindowVistaToast,
    vinylTurntable,
    win,
    windowSillHandheld
  } = ctx;

  const raycaster = new THREE.Raycaster();
  raycaster.params.Line.threshold = 0.08;
  raycaster.params.Points.threshold = 0.08;
  const pointer = new THREE.Vector2();
  const onActivate = typeof (opts && opts.onActivate) === 'function' ? opts.onActivate : null;
  sceneState.sceneInputEnabled = true;
  sceneState.monitorHovered = false;
  sceneState.monitorHighlightUntil = 0;
  let handheldHovered = false;
  let handheldHighlightUntil = 0;
  let leftPosterHovered = false;
  let leftPosterHighlightUntil = 0;
  let posterTubeHovered = false;
  let posterTubeHighlightUntil = 0;

  function applyLeftPosterHighlight(hovered, tapMs) {
    leftPosterHovered = !!hovered;
    if (tapMs) leftPosterHighlightUntil = tapMs;
    if (!posterMat || !posterMat.emissive) return;
    const on = leftPosterHovered || performance.now() < leftPosterHighlightUntil;
    posterMat.emissive.setHex(on ? 0x6a5040 : 0x120c08);
    posterMat.emissiveIntensity = on ? 0.22 : 0.07;
  }

  function applyPosterTubeHover(hovered, tapMs) {
    posterTubeHovered = !!hovered;
    if (tapMs) posterTubeHighlightUntil = tapMs;
    const on = posterTubeHovered || performance.now() < posterTubeHighlightUntil;
    const apply = posterTubeGroup && posterTubeGroup.userData && posterTubeGroup.userData.applyHighlight;
    if (typeof apply === 'function') apply(on);
  }


  function aquariumOctopus() {
    return sceneState.floorAquariumState && sceneState.floorAquariumState.octopus;
  }

  function applyOctopusHover(hovered, tapMs) {
    const oct = aquariumOctopus();
    if (!oct) return;
    if (tapMs) oct.highlightUntil = tapMs;
    const on = !!hovered || (oct.highlightUntil && performance.now() < oct.highlightUntil);
    const apply = oct.group && oct.group.userData && oct.group.userData.applyHighlight;
    if (typeof apply === 'function') apply(on);
    else oct.hovered = !!on;
  }

  function applyHandheldHighlight(hovered, tapMs) {
    handheldHovered = !!hovered;
    if (tapMs) handheldHighlightUntil = tapMs;
    const body = windowSillHandheld.body;
    const mat = body && body.material;
    if (!mat || !mat.emissive) return;
    const on = handheldHovered || performance.now() < handheldHighlightUntil;
    mat.emissive.setHex(on ? 0x4a8a48 : 0x000000);
    mat.emissiveIntensity = on ? 0.35 : 0;
  }

  function applyMonitorHighlight(hovered, tapMs) {
    sceneState.monitorHovered = !!hovered;
    if (tapMs) sceneState.monitorHighlightUntil = tapMs;
  }

  function applyBambooShelfHover(on) {
    const nj = (sceneState.floor2 && sceneState.floor2.neijing) || (canvas && canvas.__privateTeamNeijing);
    if (nj && typeof nj.setShelfHover === 'function') nj.setShelfHover(!!on);
  }

  function monitorHighlightActive(now) {
    return sceneState.monitorHovered || now < sceneState.monitorHighlightUntil;
  }

  function setMonitorPanelHighlight(on) {
    for (let mi = 0; mi < monitors.length; mi++) {
      const panel = monitors[mi].panel;
      const edge = monitors[mi].edge;
      if (panel && panel.material) {
        panel.material.opacity = on ? 0.98 : 0.9;
      }
      if (edge && edge.material) {
        edge.material.opacity = on ? 0.66 : 0.38;
      }
    }
  }

  function setMonitorHud(data) {
    if (!data || typeof data !== 'object') return;
    for (let mi = 0; mi < monitors.length; mi++) {
      monitors[mi].painter.setHudData(data);
    }
    sceneState.renderDirty = true;
    if (typeof sceneState.startLoop === 'function') sceneState.startLoop();
  }

  function pickRoleFromObject(obj) {
    let cur = obj;
    while (cur) {
      const role = cur.userData && cur.userData.pickRole;
      if (role) return role;
      cur = cur.parent;
    }
    return null;
  }

  /** 多重重疊時的優先順序見 preferOfficePickRole。 */
  function pickRoleFromHits(hits) {
    const roles = [];
    for (let i = 0; i < hits.length; i++) {
      roles.push(pickRoleFromObject(hits[i].object));
    }
    return preferOfficePickRole(roles);
  }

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
    const pts = [...activePointers.values()];
    if (pts.length < 2) return 0;
    const dx = pts[0].x - pts[1].x;
    const dy = pts[0].y - pts[1].y;
    return Math.hypot(dx, dy);
  }

  function currentPickFloor() {
    if (sceneState.pipelineOpen) return 3;
    if (sceneState.floor2 && typeof sceneState.floor2.getFloor === 'function') return sceneState.floor2.getFloor();
    return Number(sceneState.currentFloor) || 1;
  }

  function pickTarget(clientX, clientY) {
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return null;
    const floor = currentPickFloor();
    if (floor === 3) return null;
    pointer.x = ((clientX - rect.left) / rect.width) * 2 - 1;
    pointer.y = -((clientY - rect.top) / rect.height) * 2 + 1;
    camera.updateMatrixWorld(true);
    raycaster.setFromCamera(pointer, camera);
    const hits = raycaster.intersectObjects(clickables, true);
    const roles = [];
    for (let i = 0; i < hits.length; i++) roles.push(pickRoleFromObject(hits[i].object));
    const role2 = floor === 2 && sceneState.floor2 ? sceneState.floor2.pick(clientX, clientY) : null;
    return pickRoleForFloor(floor, role2, roles);
  }

  const projectWorld = new THREE.Vector3();
  function projectPickRoleToClient(role) {
    let obj = null;
    if (role === 'handheld') obj = windowSillHandheld && windowSillHandheld.group;
    else if (role === 'secretary') obj = bubble;
    else if (role === 'vinyl') obj = vinylTurntable;
    else if (role === 'posterTube') obj = posterTubeGroup;
    else if (role === 'pipeline-portal') obj = sceneState.officePortal && sceneState.officePortal.group;
    else if (role === '2f:pipeline-portal') obj = sceneState.floor2 && sceneState.floor2.portal && sceneState.floor2.portal.group;
    else if (role === 'downloadOctopus') obj = aquariumOctopus() && aquariumOctopus().group;
    if (!obj) return null;
    camera.updateMatrixWorld(true);
    obj.updateWorldMatrix(true, false);
    obj.getWorldPosition(projectWorld);
    projectWorld.project(camera);
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return null;
    const visible =
      Math.abs(projectWorld.x) <= 1 &&
      Math.abs(projectWorld.y) <= 1 &&
      projectWorld.z >= -1 &&
      projectWorld.z <= 1;
    return {
      x: rect.left + ((projectWorld.x + 1) / 2) * rect.width,
      y: rect.top + ((1 - projectWorld.y) / 2) * rect.height,
      ndcX: projectWorld.x,
      ndcY: projectWorld.y,
      visible
    };
  }

  function resetOrbitGesture() {
    orbitPointerId = null;
    orbitPendingRole = null;
    orbitDragged = false;
  }

  function activatePickRole(target) {
    if (!target) return;
    if (isOfficePortalRole(target)) {
      if (onActivate) onActivate('pipeline-portal');
      return;
    }
    // OKI-236：二樓（樓梯、穴位、經絡模特）交給 floor2 處理。
    if (typeof target === 'string' && target.startsWith('2f:')) {
      if (sceneState.floor2) sceneState.floor2.activate(target);
      return;
    }
    if (target === 'windowVista') {
      sceneState.windowPreviewMode = privateTeamWindowCyclePreviewMode(sceneState.windowPreviewMode);
      showWindowVistaToast(sceneState.windowPreviewMode);
      applyWindowScenePeriod(resolveVistaPeriod());
      return;
    }
    if (target === 'leftPoster') {
      applyLeftPosterHighlight(true, performance.now() + 260);
      if (onActivate) onActivate(target);
      return;
    }
    if (target === 'posterTube') {
      applyPosterTubeHover(true, performance.now() + 280);
      cycleLeftPoster();
      return;
    }
    if (target === 'vinyl') {
      // 唱片機只切換音樂，不要打開狀態卡。
      officeMusic.toggle();
      return;
    }
    if (target === 'secretary') playSecretaryWave();
    if (target === 'monitor') applyMonitorHighlight(true, performance.now() + 240);
    if (target === 'handheld') applyHandheldHighlight(true, performance.now() + 280);
    if (target === 'downloadOctopus') applyOctopusHover(true, performance.now() + 280);
    if (target === 'journal' && journalBoard) journalBoard.tapUntil = performance.now() + 700;
    if (onActivate) onActivate(target);
  }

  function handlePointerDown(ev) {
    if (!sceneState.sceneInputEnabled) return;
    activePointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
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
    if (orbitPendingRole) {
      ev.preventDefault();
    }
  }

  function handlePointerMove(ev) {
    if (!activePointers.has(ev.pointerId)) return;
    activePointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (pinchActive && activePointers.size >= 2 && pinchStartDist > 0) {
      const dist = pointerDistance();
      applyZoom(privateTeamPinchZoomFactor(pinchStartZoom, pinchStartDist, dist), true);
      ev.preventDefault();
      return;
    }
    if (
      !pinchActive &&
      sceneState.sceneInputEnabled &&
      orbitPointerId === ev.pointerId &&
      activePointers.size === 1
    ) {
      const dx = ev.clientX - orbitStartX;
      const dy = ev.clientY - orbitStartY;
      if (!orbitDragged && privateTeamDragExceedsThreshold(dx, dy)) {
        orbitDragged = true;
        sceneState.userAdjustedOrbit = true;
        try {
          canvas.setPointerCapture(ev.pointerId);
        } catch (_e) { /* noop */ }
      }
      if (orbitDragged) {
        const rect = canvas.getBoundingClientRect();
        const vp = sceneViewportSize();
        const now = performance.now();
        orbitLastClientX = ev.clientX;
        orbitLastClientY = ev.clientY;
        orbitLastMoveMs = now;
        const canvasH = vp.h || rect.height;
        sceneState.yawRadians = privateTeamYawFromDragDelta(
          dx,
          rect.width,
          orbitStartYaw,
          canvasH
        );
        sceneState.pitchRadians = privateTeamPitchFromDragDelta(dy, canvasH, orbitStartPitch);
        applyCameraView();
        ev.preventDefault();
        canvas.style.cursor = 'grabbing';
        return;
      }
    }
    if (!pinchActive && sceneState.sceneInputEnabled && !orbitDragged) {
      updatePointerHover(ev.clientX, ev.clientY);
    }
  }

  function updatePointerHover(clientX, clientY) {
    if (!sceneState.sceneInputEnabled || pinchActive || orbitDragged) {
      if (!sceneState.sceneInputEnabled) {
        canvas.style.cursor = '';
        applyMonitorHighlight(false);
        applyHandheldHighlight(false);
        applyLeftPosterHighlight(false);
        applyPosterTubeHover(false);
        applyOctopusHover(false);
        applyBambooShelfHover(false);
        if (canvas && 'title' in canvas) canvas.title = '';
        if (journalBoard) journalBoard.hovered = false;
        setMonitorPanelHighlight(false);
      }
      return;
    }
    const hover = pickTarget(clientX, clientY);
    canvas.style.cursor = hover ? 'pointer' : '';
    const mon = hover === 'monitor';
    const hand = hover === 'handheld';
    const poster = hover === 'leftPoster';
    const tube = hover === 'posterTube';
    if (journalBoard) journalBoard.hovered = hover === 'journal';
    applyMonitorHighlight(mon);
    applyHandheldHighlight(hand);
    applyLeftPosterHighlight(poster);
    applyPosterTubeHover(tube);
    applyOctopusHover(hover === 'downloadOctopus');
    applyBambooShelfHover(hover === '2f:bamboo-shelf');
    if (canvas && 'title' in canvas) {
      const tubeHint = (posterTubeGroup && posterTubeGroup.userData && posterTubeGroup.userData.hint) || '換海報';
      const okiHint = okiStaff && okiStaff.group && okiStaff.group.userData && okiStaff.group.userData.hint;
      const oct = aquariumOctopus();
      const octHint = (oct && oct.group && oct.group.userData && oct.group.userData.hint) || '下載小寶貝 App';
      if (tube) canvas.title = tubeHint;
      else if (hover === 'downloadOctopus') canvas.title = octHint;
      else if (hover === 'okiStaff' && okiHint) canvas.title = okiHint;
      else if (hover === 'journal') canvas.title = '留言板';
      else if (hover === '2f:bamboo-shelf') canvas.title = '竹簡';
      else if (hover === '2f:ziwu-clock') canvas.title = '子午流注（後世整理，非內經原文），點選當令經絡';
      else if (hover === '2f:stairs') canvas.title = currentPickFloor() === 2 ? '下樓' : '上樓';
      else if (isOfficePortalRole(hover)) canvas.title = PORTAL_HINT_GO;
      else canvas.title = '';
    }
    if (hand && !mon) {
      canvas.style.cursor = 'pointer';
    }
    setMonitorPanelHighlight(mon || monitorHighlightActive(performance.now()));
  }

  function handleHoverMove(ev) {
    if (orbitDragged || pinchActive) return;
    updatePointerHover(ev.clientX, ev.clientY);
  }

  function handlePointerLeave() {
    if (orbitDragged || pinchActive) return;
    canvas.style.cursor = '';
    applyMonitorHighlight(false);
    applyLeftPosterHighlight(false);
    applyPosterTubeHover(false);
    applyOctopusHover(false);
    applyBambooShelfHover(false);
    if (canvas && 'title' in canvas) canvas.title = '';
    if (journalBoard) journalBoard.hovered = false;
    setMonitorPanelHighlight(monitorHighlightActive(performance.now()));
  }

  function clearPointer(ev) {
    activePointers.delete(ev.pointerId);
    if (activePointers.size < 2) {
      pinchActive = false;
      pinchStartDist = 0;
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
          const recentDx = ev.clientX - orbitLastClientX;
          const recentDy = ev.clientY - orbitLastClientY;
          sceneState.yawMomentumVel = privateTeamYawDragVelocityRadPerMs(
            recentDx,
            dt,
            rect.width,
            canvasH
          );
          sceneState.pitchMomentumVel = privateTeamPitchDragVelocityRadPerMs(recentDy, dt, canvasH);
        }
      }
      resetOrbitGesture();
      canvas.style.cursor = '';
      try {
        if (canvas.hasPointerCapture(ev.pointerId)) {
          canvas.releasePointerCapture(ev.pointerId);
        }
      } catch (_e) { /* noop */ }
    }
    clearPointer(ev);
  }

  function onWheel(ev) {
    if (!sceneState.sceneInputEnabled) return;
    ev.preventDefault();
    const delta = ev.deltaY;
    const step = delta > 0 ? 0.045 : -0.045;
    applyZoom(sceneState.zoomFactor * (1 + step), true);
  }

  function cycleLeftPoster() {
    sceneState.leftPosterIndex = nextLeftPosterIndex(sceneState.leftPosterIndex);
    const posterTex = ensurePosterTexture(sceneState.leftPosterIndex);
    if (posterTex) posterMat.map = posterTex;
    try {
      if (win.localStorage) {
        win.localStorage.setItem(
          PRIVATE_TEAM_LEFT_POSTER_IDX_KEY,
          formatLeftPosterIndexForStorage(sceneState.leftPosterIndex)
        );
      }
    } catch (_e) { /* noop */ }
    applyLeftPosterHighlight(true, performance.now() + 260);
    return sceneState.leftPosterIndex;
  }

  return {
    cycleLeftPoster,
    handleHoverMove,
    handlePointerDown,
    handlePointerLeave,
    handlePointerMove,
    handlePointerUp,
    monitorHighlightActive,
    onWheel,
    projectPickRoleToClient,
    setMonitorHud,
    setMonitorPanelHighlight
  };
}
