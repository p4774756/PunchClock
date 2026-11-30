import * as THREE from './vendor/three.module.min.js';
import { officeTvPosterLocalCorners } from './office-tv-quad.js';
import { loadSwimChoice, saveSwimChoice } from './private-team-2f-swim.js';
import { DIVE_GEOM_DEFAULTS, diveIsUnderwater, diveSkipElapsedMs, secretaryDiveStateAt } from './private-team-scene-dive.js';
import { stepSwimCamera } from './private-team-scene-swim.js';
import { createDiveFx } from './private-team-scene-dive-fx.js';
import { POCKET_LCD_H, POCKET_LCD_W, drawPocketMaryPreviewLcd } from './private-team-pocket-lcd.js';
import {
  SECRETARY_SPRITE_URL_TYPING,
  SECRETARY_SPRITE_URL_TYPING_B,
  SECRETARY_SPRITE_URL_WAVE,
  SECRETARY_SPRITE_URL_YEAH,
  SECRETARY_SPRITE_URL_IDLE,
  SECRETARY_SPRITE_URL_READ,
  SECRETARY_SPRITE_URL_PHONE,
  SECRETARY_SPRITE_URL_SLEEP,
  SECRETARY_CLAP_SPRITE_A,
  SECRETARY_CLAP_SPRITE_B,
  SECRETARY_CELEBRATE_STEPS,
  SECRETARY_STANDBY_IDLE_URLS,
  SECRETARY_DANCE_DURATION_MS,
  SECRETARY_IDLE_ROTATE_MS,
  SECRETARY_IDLE_DANCE_AFTER_MS,
  SECRETARY_IDLE_DANCE_COOLDOWN_MS,
  SECRETARY_TYPING_FRAME_MS,
  SECRETARY_WAVE_MS,
  SECRETARY_YEAH_MS,
  SECRETARY_SPRITE_HEIGHT,
  secretaryCelebrateStateAt,
  secretaryCelebrateFrameUrlAt,
  secretaryCelebrateJumpOffsetAt,
  secretaryTypingDisplayUrl,
  shouldTriggerIdleStandbyDance,
  pickNextStandbyIdleUrl,
  shouldIgnoreStandbyIdleSpriteUpdate,
  isSecretaryStandbyIdleUrl,
  isStandbyTigerStatus,
  isWorkingTigerStatus,
  isLoungeTigerStatus,
  SECRETARY_SPRITE_URL_SOFA,
  secretaryTubFallbackUrlForStatus,
  isSecretarySofaSpriteUrl,
  secretarySpritePackForOutfit,
  secretaryCelebrateStepsForOutfit,
  secretaryStandbyIdleUrlsForOutfit,
  secretaryDanceDurationMsForSteps,
  secretaryEquivalentSpriteUrl,
  secretaryOutfitPreloadUrls,
  parseSecretaryOutfitId
} from './private-team-scene-secretary.js';

import {
  clampPrivateTeamZoom,
  privateTeamNarrowPortrait,
  PRIVATE_TEAM_CAMERA_FOV,
  privateTeamDefaultFov,
  privateTeamDefaultYaw,
  privateTeamDefaultZoom,
  privateTeamPinchZoomFactor,
  PRIVATE_TEAM_DRAG_THRESHOLD_PX,
  PRIVATE_TEAM_PAN_HINT_DISMISS_KEY,
  privateTeamDragExceedsThreshold,
  privateTeamYawFromDragDelta,
  privateTeamPanHintShouldShow,
  privateTeamYawDragVelocityRadPerMs,
  privateTeamPitchDragVelocityRadPerMs,
  privateTeamYawMomentumTick,
  privateTeamPitchMomentumTick,
  privateTeamPitchFromDragDelta,
  PRIVATE_TEAM_TRAY_SURFACE_Y,
  PRIVATE_TEAM_WATER_Y,
  PRIVATE_TEAM_ZOOM_MIN,
  PRIVATE_TEAM_ZOOM_MAX,
  PRIVATE_TEAM_YAW_MAX_DEG,
  PRIVATE_TEAM_YAW_MAX_DEG_NARROW_PORTRAIT,
  privateTeamYawMaxRadians,
  clampPrivateTeamYaw,
  clampPrivateTeamYawViewport,
  PRIVATE_TEAM_CAMERA_FOV_NARROW_PORTRAIT,
  PRIVATE_TEAM_DEFAULT_YAW_NARROW_PORTRAIT,
  PRIVATE_TEAM_PITCH_MAX_UP_DEG,
  PRIVATE_TEAM_PITCH_MAX_DOWN_DEG,
  clampPrivateTeamPitch,
  PRIVATE_TEAM_SCENE_TARGET_FPS,
  privateTeamSceneRenderDue,
  privateTeamSceneAnimationPaused,
  privateTeamSceneAntialiasEnabled,
  privateTeamScenePixelRatio
} from './private-team-scene-controls.js';

import {
  privateTeamSceneLighting,
  privateTeamCandleFlickerMultiplier,
  PRIVATE_TEAM_WINDOW_TEXTURE_URLS,
  ensureWindowVistaTexture,
  privateTeamWindowPeriodFromTaipeiDate,
  privateTeamWindowCyclePreviewMode,
  privateTeamWindowPreviewToastLabel,
  makeWindowMoonlightFloorTexture,
  makeWindowMoonlightWallTexture,
  makeWindowTowerBeaconOverlayTexture,
  makeWindowVistaAirplaneOverlayTexture,
  makeSkylineFlickerLightsTexture,
  stepSkylineFlickerLights,
  makeDayVistaCloudLayerTexture,
  makeWindowVistaTrafficOverlayTexture,
  makeWindowRiverShimmerTexture,
  PRIVATE_TEAM_WINDOW_SKY_Z,
  PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX,
  PRIVATE_TEAM_WINDOW_CLOUD_DRIFT_U_PER_SEC,
  PRIVATE_TEAM_WINDOW_TRAFFIC_DRIFT_U_PER_SEC,
  PRIVATE_TEAM_WINDOW_RIVER_OPACITY,
  privateTeamWindowRiverShimmerMul,
  PRIVATE_TEAM_WINDOW_FLICKER_Y_MIN,
  PRIVATE_TEAM_WINDOW_FLICKER_Y_MAX,
  PRIVATE_TEAM_WINDOW_FLICKER_ANCHORS,
  PRIVATE_TEAM_WINDOW_TRAFFIC_LIGHT_COUNT,
  privateTeamWindowSkylineParallaxOffset,
  privateTeamWindowAmbientMotionEnabled,
  privateTeamWindowTowerBeaconOpacity,
  privateTeamWindowAirplaneBeaconOpacity,
  privateTeamSeededRand,
  PRIVATE_TEAM_WINDOW_TOWER_BEACON_ANCHORS,
  PRIVATE_TEAM_WINDOW_AIRPLANE_SKY_Y,
  PRIVATE_TEAM_WINDOW_SKYLINE_TOP_Y,
  privateTeamWindowAirplaneXNorm
} from './private-team-scene-window.js';

import {
  box,
  cyl,
  loadRepeatTex,
  makeStoneTileTexture,
  makeWaterRippleTexture,
  makeBathtubCausticsTexture,
  addRomanceCandle,
  addBathPillow,
  makeBubbleDrawer,
  applySpeechBubbleLayout,
  SECRETARY_BUBBLE_GEOM_W,
  SECRETARY_BUBBLE_GEOM_H,
  lampGlowTexture,
  softShadowTexture,
  spriteAspectFromTexture,
  addMonitor,
  makeHandheldPreviewLcdTexture,
  addWindowSillHandheld,
  addJournalBoard,
  addLowPolyPlant,
  applyUnderwaterTint,
  stripUnderwaterTint,
  extrudedRoundedPlate,
  extrudedRoundedPlateWithRectHole,
  extrudedRoundedRing,
  FLOOR_SIZE,
  FLOOR_HALF,
  WALL_THICK,
  COL,
  LEFT_WALL_POSTER_URLS,
  nextLeftPosterIndex,
  readLeftPosterIndexFromStorage,
  formatLeftPosterIndexForStorage,
  PRIVATE_TEAM_LEFT_POSTER_IDX_KEY,
  parseLeftPosterIndex
} from './private-team-scene-room.js';

import {
  makeMarbleFloorTexture,
  addLoungeFurnishings,
  tickVinylSpin,
  SECRETARY_POOL_ANCHOR,
  SECRETARY_TUB_POSITION,
  SECRETARY_TUB_SCALE,
  SECRETARY_TUB_ROOT_Y,
  SECRETARY_SOFA_POSITION,
  SECRETARY_SHADOW_TUB,
  SECRETARY_SOFA_ROTATION_Y,
  secretarySofaShadowLocal,
  SECRETARY_BUBBLE_WORK,
  SECRETARY_BUBBLE_TUB,
  SECRETARY_BUBBLE_SOFA,
  secretaryAtLoungePose,
  secretarySofaPlacementForOutfit
} from './private-team-scene-lounge.js';
import { effectiveOfficeFloor } from './private-team-scene-floor-labels.js';

import { addPrivateTeamGalleryLighting } from './private-team-scene-gallery-lighting.js';
import { createOfficeMusic, OFFICE_MUSIC_URL } from './private-team-scene-music.js';

import {
  PRIVATE_TEAM_TUB_RIM_TOP_Y,
  PRIVATE_TEAM_TUB_PIT_FLOOR_Y,
  PRIVATE_TEAM_TUB_SHELL_BOTTOM_Y,
  PRIVATE_TEAM_BATH_WATER_SURFACE_OPACITY,
  shouldLazyBuildFloorAquarium,
  buildFloorAquarium,
  tickFloorAquarium,
  addSecretaryBathLegs,
  syncSecretaryBathLegs,
  PRIVATE_TEAM_BATH_LEGS_VISIBLE,
  applyTubFloorAquariumPeek,
  privateTeamBathWaterSurfaceOpacity
} from './private-team-scene-aquarium.js';
import { buildDeskAndLamp } from './private-team-scene-build-desk.js';
import { buildLeftPoster, buildPosterTube } from './private-team-scene-build-poster.js';
import { buildMoonlight } from './private-team-scene-build-moonlight.js';
import { buildLoungeProps } from './private-team-scene-build-lounge-props.js';
import { buildWindowFrame } from './private-team-scene-build-window-frame.js';
import { buildWindowVista } from './private-team-scene-build-window-vista.js';
import { buildWalls } from './private-team-scene-build-walls.js';
import { buildTub } from './private-team-scene-build-tub.js';
import { buildSecretary } from './private-team-scene-build-secretary.js';
import { buildPointerInput } from './private-team-scene-build-input.js';
import { buildTick } from './private-team-scene-build-tick.js';
import { buildWindowPeriod } from './private-team-scene-build-window-period.js';
import { buildOkiStaff } from './private-team-scene-oki-staff.js';
import { buildFloor2, prefetchFloor2Network } from './private-team-scene-2f.js';
import { buildOfficePortal, PORTAL_ROLE } from './private-team-scene-portal.js';
import { shouldPrebuildFloor2, warmWebGLRenderer, warmWebGLObject } from './private-team-transition.js';

export {
  SECRETARY_SPRITE_URL_TYPING,
  SECRETARY_SPRITE_URL_TYPING_B,
  SECRETARY_SPRITE_URL_WAVE,
  SECRETARY_SPRITE_URL_YEAH,
  SECRETARY_SPRITE_URL_IDLE,
  SECRETARY_SPRITE_URL_READ,
  SECRETARY_SPRITE_URL_PHONE,
  SECRETARY_SPRITE_URL_SLEEP,
  SECRETARY_STANDBY_IDLE_URLS,
  SECRETARY_IDLE_ROTATE_MS,
  SECRETARY_CLAP_SPRITE_A,
  SECRETARY_CLAP_SPRITE_B,
  SECRETARY_CELEBRATE_STEPS,
  SECRETARY_DANCE_DURATION_MS,
  SECRETARY_IDLE_DANCE_AFTER_MS,
  SECRETARY_IDLE_DANCE_COOLDOWN_MS,
  secretaryCelebrateStateAt,
  secretaryCelebrateFrameUrlAt,
  secretaryCelebrateJumpOffsetAt,
  isStandbyTigerStatus,
  isWorkingTigerStatus,
  isLoungeTigerStatus,
  SECRETARY_SPRITE_URL_SOFA,
  secretaryTubFallbackUrlForStatus,
  isSecretarySofaSpriteUrl,
  shouldTriggerIdleStandbyDance,
  secretaryTypingDisplayUrl,
  isSecretaryStandbyIdleUrl,
  shouldIgnoreStandbyIdleSpriteUpdate,
  pickNextStandbyIdleUrl,
  SECRETARY_TYPING_FRAME_MS,
  SECRETARY_WAVE_MS,
  SECRETARY_YEAH_MS,
  SECRETARY_SPRITE_HEIGHT,
  PRIVATE_TEAM_ZOOM_MIN,
  PRIVATE_TEAM_ZOOM_MAX,
  PRIVATE_TEAM_TRAY_SURFACE_Y,
  PRIVATE_TEAM_WATER_Y,
  clampPrivateTeamZoom,
  privateTeamNarrowPortrait,
  PRIVATE_TEAM_CAMERA_FOV,
  PRIVATE_TEAM_CAMERA_FOV_NARROW_PORTRAIT,
  PRIVATE_TEAM_DEFAULT_YAW_NARROW_PORTRAIT,
  privateTeamDefaultFov,
  privateTeamDefaultYaw,
  privateTeamDefaultZoom,
  privateTeamPinchZoomFactor,
  PRIVATE_TEAM_YAW_MAX_DEG,
  PRIVATE_TEAM_YAW_MAX_DEG_NARROW_PORTRAIT,
  PRIVATE_TEAM_DRAG_THRESHOLD_PX,
  PRIVATE_TEAM_PAN_HINT_DISMISS_KEY,
  privateTeamYawMaxRadians,
  clampPrivateTeamYaw,
  clampPrivateTeamYawViewport,
  privateTeamDragExceedsThreshold,
  privateTeamYawFromDragDelta,
  privateTeamPanHintShouldShow,
  privateTeamYawDragVelocityRadPerMs,
  privateTeamYawMomentumTick,
  PRIVATE_TEAM_PITCH_MAX_UP_DEG,
  PRIVATE_TEAM_PITCH_MAX_DOWN_DEG,
  clampPrivateTeamPitch,
  privateTeamPitchFromDragDelta,
  privateTeamPitchDragVelocityRadPerMs,
  privateTeamPitchMomentumTick,
  PRIVATE_TEAM_SCENE_TARGET_FPS,
  privateTeamSceneRenderDue,
  privateTeamSceneAnimationPaused,
  privateTeamSceneLighting,
  privateTeamCandleFlickerMultiplier,
  PRIVATE_TEAM_WINDOW_TEXTURE_URLS,
  privateTeamWindowPeriodFromTaipeiDate,
  privateTeamWindowCyclePreviewMode,
  privateTeamWindowPreviewToastLabel,
  PRIVATE_TEAM_WINDOW_SKY_Z,
  privateTeamWindowAmbientMotionEnabled,
  PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX,
  privateTeamWindowSkylineParallaxOffset,
  privateTeamWindowTowerBeaconOpacity,
  privateTeamWindowAirplaneBeaconOpacity,
  stepSkylineFlickerLights,
  privateTeamSeededRand,
  PRIVATE_TEAM_WINDOW_TOWER_BEACON_ANCHORS,
  PRIVATE_TEAM_WINDOW_AIRPLANE_SKY_Y,
  PRIVATE_TEAM_WINDOW_SKYLINE_TOP_Y,
  PRIVATE_TEAM_WINDOW_CLOUD_DRIFT_U_PER_SEC,
  PRIVATE_TEAM_WINDOW_TRAFFIC_DRIFT_U_PER_SEC,
  PRIVATE_TEAM_WINDOW_RIVER_OPACITY,
  privateTeamWindowRiverShimmerMul,
  PRIVATE_TEAM_WINDOW_FLICKER_Y_MIN,
  PRIVATE_TEAM_WINDOW_FLICKER_Y_MAX,
  PRIVATE_TEAM_WINDOW_FLICKER_ANCHORS,
  PRIVATE_TEAM_WINDOW_TRAFFIC_LIGHT_COUNT,
  privateTeamWindowAirplaneXNorm,
  PRIVATE_TEAM_LEFT_POSTER_IDX_KEY,
  LEFT_WALL_POSTER_URLS,
  parseLeftPosterIndex,
  nextLeftPosterIndex,
  readLeftPosterIndexFromStorage,
  formatLeftPosterIndexForStorage
};

export function mountPrivateTeamScene(canvas, opts) {
  // 跨模組共享、會被重新指定的狀態（原本是 closure 內的 let）。
  const sceneState = {};
  const win = (opts && opts.win) || globalThis;
  const doc = (opts && opts.doc) || globalThis.document;
  sceneState.transition = (opts && opts.transition) || null;

  const renderer = new THREE.WebGLRenderer({
    canvas,
    antialias: privateTeamSceneAntialiasEnabled(win),
    alpha: false
  });
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.2;
  renderer.outputColorSpace = THREE.SRGBColorSpace;

  function scenePixelRatio() {
    return privateTeamScenePixelRatio(win);
  }
  renderer.setPixelRatio(scenePixelRatio());

  const scene = new THREE.Scene();
  const sceneNow = () => ((opts && opts.now) ? opts.now() : new Date());
  sceneState.windowPreviewMode = 'auto';

  const camLook = new THREE.Vector3(0, 0.92, -0.08);
  const camLookHome = camLook.clone();
  const camBase = new THREE.Vector3(3.25, 3.5, 4.15);
  const camBaseHome = camBase.clone();
  const camYawAxis = new THREE.Vector3(0, 1, 0);
  sceneState.zoomFactor = 1;
  let userAdjustedZoom = false;
  sceneState.userAdjustedOrbit = false;
  let defaultZoomApplied = false;
  sceneState.yawRadians = 0;
  sceneState.pitchRadians = 0;
  sceneState.yawMomentumVel = 0;
  sceneState.pitchMomentumVel = 0;
  const camOrbitDir = new THREE.Vector3();
  const camPitchAxis = new THREE.Vector3();
  let panHintEl = null;
  let panHintHideTimer = 0;

  function sceneViewportSize() {
    const parent = canvas.parentElement;
    const w = parent ? parent.clientWidth : win.innerWidth || 0;
    const h = parent ? parent.clientHeight : win.innerHeight || 0;
    return { w, h };
  }

  function panHintDismissed() {
    try {
      return win.localStorage.getItem(PRIVATE_TEAM_PAN_HINT_DISMISS_KEY) === '1';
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
        win.localStorage.setItem(PRIVATE_TEAM_PAN_HINT_DISMISS_KEY, '1');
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

  const camera = new THREE.PerspectiveCamera(PRIVATE_TEAM_CAMERA_FOV, 1, 0.1, 80);
  function applyCameraView() {
    sceneState.zoomFactor = clampPrivateTeamZoom(sceneState.zoomFactor);
    camOrbitDir.copy(camBase).sub(camLook);
    camOrbitDir.applyAxisAngle(camYawAxis, sceneState.yawRadians);
    camPitchAxis.crossVectors(camYawAxis, camOrbitDir);
    if (camPitchAxis.lengthSq() < 1e-12) {
      camPitchAxis.set(1, 0, 0);
    } else {
      camPitchAxis.normalize();
    }
    camOrbitDir.applyAxisAngle(camPitchAxis, sceneState.pitchRadians);
    // OKI-236：二樓鏡頭拉近（floorZoomMul 由 floor2 平滑調整）。
    const floorZoomMul = Number.isFinite(sceneState.floorZoomMul) ? sceneState.floorZoomMul : 1;
    camera.position.copy(camLook).add(camOrbitDir.multiplyScalar(sceneState.zoomFactor * floorZoomMul));
    camera.lookAt(camLook);
    camera.updateMatrixWorld(true);
    const e = camera.matrixWorld.elements;
    let fx = -e[8];
    let fz = -e[10];
    const fh = Math.hypot(fx, fz) || 1;
    sceneState.swimCamForward = { x: fx / fh, z: fz / fh };
    sceneState.swimCamRight = { x: e[0], z: e[2] };
    const rh = Math.hypot(sceneState.swimCamRight.x, sceneState.swimCamRight.z) || 1;
    sceneState.swimCamRight.x /= rh;
    sceneState.swimCamRight.z /= rh;
  }
  function applyZoom(factor, fromUser) {
    sceneState.zoomFactor = clampPrivateTeamZoom(factor);
    if (fromUser) userAdjustedZoom = true;
    applyCameraView();
  }
  applyCameraView();

  function tickSwimCamera(dtMs) {
    const floor = sceneState.floor2 && typeof sceneState.floor2.getFloor === 'function' ? sceneState.floor2.getFloor() : 1;
    const pos = floor === 1 ? sceneState.swimCameraPos : null;
    const vp = sceneViewportSize();
    const next = stepSwimCamera(
      {
        look: { x: camLook.x, y: camLook.y, z: camLook.z },
        base: { x: camBase.x, y: camBase.y, z: camBase.z },
        pitch: sceneState.pitchRadians,
        yaw: sceneState.yawRadians,
        zoom: sceneState.zoomFactor,
        userAdjustedOrbit: sceneState.userAdjustedOrbit,
        userAdjustedZoom,
        active: sceneState.swimCamActive
      },
      pos,
      camLookHome,
      {
        dtMs,
        narrowPortrait: privateTeamNarrowPortrait(vp.w, vp.h),
        defaultYaw: privateTeamDefaultYaw(vp.w, vp.h),
        defaultZoom: privateTeamDefaultZoom(vp.w, vp.h),
        camBaseHome: { x: camBaseHome.x, y: camBaseHome.y, z: camBaseHome.z }
      }
    );
    if (!next.active && !sceneState.swimCamActive) return;
    camLook.set(next.look.x, next.look.y, next.look.z);
    if (next.base) camBase.set(next.base.x, next.base.y, next.base.z);
    sceneState.pitchRadians = clampPrivateTeamPitch(next.pitch);
    sceneState.yawRadians = clampPrivateTeamYawViewport(next.yaw, vp.w, vp.h);
    sceneState.zoomFactor = clampPrivateTeamZoom(next.zoom);
    sceneState.userAdjustedOrbit = next.userAdjustedOrbit;
    userAdjustedZoom = next.userAdjustedZoom;
    sceneState.swimCamActive = next.active;
    applyCameraView();
  }
  sceneState.tickSwimCamera = tickSwimCamera;

  sceneState.windowVistaPeriod = privateTeamWindowPeriodFromTaipeiDate(sceneNow());
  const lighting = privateTeamSceneLighting(sceneState.windowVistaPeriod);
  scene.background = new THREE.Color(lighting.background);
  const amb = new THREE.AmbientLight(lighting.ambColor, lighting.amb);
  const hemi = new THREE.HemisphereLight(0xe4eeff, 0x6a7078, lighting.hemi);
  const dirBoost = lighting.dirBoost != null ? lighting.dirBoost : 0.05;
  const dir = new THREE.DirectionalLight(lighting.dirColor, lighting.dir + dirBoost);
  dir.position.set(1.4, 6.2, -7.5);
  scene.add(amb, hemi, dir);

  sceneState.galleryLighting = null;

  const texLoader = new THREE.TextureLoader();
  const wallTex = loadRepeatTex(texLoader, 'wall.webp', 2.2, 1.4);
  const deskTex = loadRepeatTex(texLoader, 'desk-wood.webp', 2.2, 1.2);

  const root = new THREE.Group();
  scene.add(root);
  const {
    RIM_TOP_Y,
    TRAY_TOP_Y,
    TUB_CX,
    TUB_CZ,
    WATER_Y,
    backZTub,
    causticsMat,
    causticsTex,
    rippleMat,
    steamPuffs,
    tubFloor,
    tubFloorCaustics,
    tubLinings,
    waterMat,
    waterRippleTex,
    waterYUniform
  } = buildTub({
    deskTex,
    root
  });
  const {
    WINDOW_SILL_BASE_Y,
    backZ,
    leftX,
    tubBackWarmWash,
    wallH,
    wallY,
    winBottom,
    winH,
    winLeft,
    winRight,
    winTop,
    winW
  } = buildWalls({
    TUB_CX,
    backZTub,
    root,
    wallTex
  });
  // 不再放天花板水平亮帶：從常用機位會看成窗戶上方的破圖橫條。暖色洗牆改由 tubBackWarmWash 承擔。

  const coarsePointer =
    typeof win.matchMedia === 'function' && win.matchMedia('(pointer: coarse)').matches;
  const narrowWin = (win.innerWidth || 1024) < 640;

  const vistaCenterY = winBottom + winH / 2;
  const vistaParallaxTargets = [];
  function trackVistaParallax(mesh, bx, by, bz, parallaxScale) {
    vistaParallaxTargets.push({ mesh, bx, by, bz, parallaxScale });
  }
  function syncWindowVistaParallax() {
    for (let ti = 0; ti < vistaParallaxTargets.length; ti++) {
      const t = vistaParallaxTargets[ti];
      const off = privateTeamWindowSkylineParallaxOffset(
        sceneState.yawRadians,
        sceneState.pitchRadians,
        t.parallaxScale,
        sceneState.reducedMotion
      );
      t.mesh.position.set(t.bx + off.x, t.by + off.y, t.bz);
    }
  }

  sceneState.vistaFlickerAccumMs = 0;
  const {
    dayCloudTex,
    glassY,
    paneW,
    riverShimmerTex,
    skylineFlicker,
    streetTrafficTex,
    towerBeacon,
    vistaAirplane,
    vistaTex,
    windowStreetTraffic,
    windowVistaAirBeacon,
    windowVistaBeacon,
    windowVistaClickables,
    windowVistaClouds,
    windowVistaFlicker,
    windowVistaMat,
    windowVistaRiver
  } = buildWindowVista({
    backZ,
    root,
    texLoader,
    trackVistaParallax,
    vistaCenterY,
    winBottom,
    winH,
    winW,
    windowVistaPeriod: sceneState.windowVistaPeriod
  });
  const {
    sillMugX,
    sillY,
    sillZ,
    windowSillMugSteamPuffs
  } = buildWindowFrame({
    WINDOW_SILL_BASE_Y,
    backZ,
    glassY,
    paneW,
    root,
    winBottom,
    winH,
    winLeft,
    winRight,
    winTop,
    winW,
    windowVistaClickables
  });
  const {
    officeMusic,
    vinylArm,
    vinylDisc,
    vinylHint,
    vinylNotes,
    vinylTurntable,
    windowSillHandheld
  } = buildLoungeProps({
    backZ,
    root,
    sillMugX,
    sillY,
    sillZ,
    texLoader,
    win,
    winBottom
  });

  sceneState.galleryLighting = addPrivateTeamGalleryLighting(root, {
    wallH,
    wallY,
    leftX,
    backZ,
    tubCx: TUB_CX,
    tubCz: TUB_CZ,
    rimTopY: RIM_TOP_Y
  });
  const {
    moonFloorMat,
    moonWallMat,
    windowMoonlightWallLeftFlank,
    windowMoonlightWallRight
  } = buildMoonlight({
    backZ,
    root,
    winBottom,
    winRight,
    winW
  });
  const {
    ensurePosterTexture,
    leftPosterGroup,
    leftPosterIndexInit,
    leftWallMat,
    playBadge,
    posterMat,
    posterPlane
  } = buildLeftPoster({
    leftX,
    moonWallMat,
    root,
    texLoader,
    wallH,
    wallY,
    win
  });

  sceneState.leftPosterIndex = leftPosterIndexInit;
  const { group: posterTubeGroup } = buildPosterTube({ root });
  const officePortal = buildOfficePortal({ root, pickRole: PORTAL_ROLE });
  sceneState.officePortal = officePortal;
  const {
    journalBoard,
    lampBulbMat,
    lampHalo,
    lampHaloMat,
    lampPoint,
    lampShadeMat,
    lampSpot,
    monitorLook,
    monitors,
    romanceCandles
  } = buildDeskAndLamp({
    RIM_TOP_Y,
    TRAY_TOP_Y,
    TUB_CX,
    TUB_CZ,
    backZ,
    lighting,
    root,
    sillY,
    sillZ
  });

  sceneState.lampPointBase = lighting.point;
  sceneState.lampSpotBase = lighting.spot;
  sceneState.lampHaloBase = lighting.haloOpacity;
  sceneState.candlePeriodMul = lighting.candleMul;
  sceneState.lastAutoPeriodCheckMs = 0;
  sceneState.vistaToastEl = null;
  sceneState.vistaToastTimer = 0;
  const {
    applyWindowScenePeriod,
    resolveVistaPeriod,
    showWindowVistaToast
  } = buildWindowPeriod({
    amb,
    canvas,
    dir,
    doc,
    hemi,
    lampBulbMat,
    lampHaloMat,
    lampPoint,
    lampShadeMat,
    lampSpot,
    leftWallMat,
    moonFloorMat,
    moonWallMat,
    root,
    scene,
    sceneNow,
    sceneState,
    texLoader,
    tubBackWarmWash,
    vistaTex,
    win,
    windowMoonlightWallLeftFlank,
    windowMoonlightWallRight,
    windowStreetTraffic,
    windowVistaAirBeacon,
    windowVistaBeacon,
    windowVistaClouds,
    windowVistaFlicker,
    windowVistaMat,
    windowVistaRiver
  });

  applyWindowScenePeriod(sceneState.windowVistaPeriod);

  sceneState.reducedMotion = false;
  sceneState.lastFrameMs = 0;

  addLowPolyPlant(root, -1.15, 0.82);

  const bathPillowTubAnchor = new THREE.Group();
  bathPillowTubAnchor.position.set(SECRETARY_POOL_ANCHOR.x, SECRETARY_POOL_ANCHOR.y, SECRETARY_POOL_ANCHOR.z);
  root.add(bathPillowTubAnchor);
  addBathPillow(bathPillowTubAnchor);
  // 手機上像認不出來的白色團塊（#913），隱藏；程式碼保留。
  bathPillowTubAnchor.visible = false;

  const secretaryBubbleX = SECRETARY_BUBBLE_WORK.x;
  const bubbleDrawer = makeBubbleDrawer();
  const bubbleMat = new THREE.MeshBasicMaterial({
    map: bubbleDrawer.tex,
    transparent: true,
    depthWrite: false
  });
  const bubble = new THREE.Mesh(new THREE.PlaneGeometry(0.78, 0.3), bubbleMat);
  const bubbleFloatMin = SECRETARY_TUB_ROOT_Y + (SECRETARY_SPRITE_HEIGHT + 0.02) * SECRETARY_TUB_SCALE + 0.2;
  const bubbleFloatSpan = 0.07;
  const bubbleRestY = bubbleFloatMin + bubbleFloatSpan / 2;
  bubble.position.set(secretaryBubbleX, bubbleRestY, SECRETARY_BUBBLE_WORK.z);
  bubble.renderOrder = 3;
  bubble.name = 'secretaryBubble';
  bubble.userData.pickRole = 'secretary';
  bubble.userData.wanted = true;
  root.add(bubble);

  const okiStaff = buildOkiStaff(root);

  const clickables = [];
  const onDiveChange = typeof (opts && opts.onDiveChange) === 'function' ? opts.onDiveChange : null;
  const {
    applySecretarySpriteUrl,
    bathLegsGroup,
    deskLegsMesh,
    endSecretaryOverlay,
    ensureFloorAquarium,
    warmFloorAquarium,
    noteTigerStatus,
    playSecretaryDance,
    playSecretaryDive,
    playSecretaryWave,
    playSecretaryYeah,
    setSecretarySwimInput,
    isSecretarySwimming,
    primeSecretaryStandbyIdleFramesIfNeeded,
    refreshPoseAnimMode,
    refreshSecretaryDisplay,
    secretaryRoot,
    setSecretaryOutfit,
    setSecretarySprite,
    spriteBaseY,
    stopSecretaryDance,
    tickSecretaryDive
  } = buildSecretary({
    WATER_Y,
    bubble,
    clickables,
    onDiveChange,
    root,
    sceneState,
    secretaryBubbleX,
    tubFloor,
    tubLinings,
    waterYUniform
  });

  clickables.push(windowSillHandheld.group, bubble, leftPosterGroup, journalBoard.group, vinylTurntable);
  clickables.push(okiStaff.group);
  clickables.push(posterTubeGroup);
  clickables.push(officePortal.group);
  for (let wi = 0; wi < windowVistaClickables.length; wi++) {
    clickables.push(windowVistaClickables[wi]);
  }
  for (let mi = 0; mi < monitors.length; mi++) {
    clickables.push(monitors[mi].group);
  }
  const {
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
  } = buildPointerInput({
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
  });

  // OKI-236：二樓（疊在一樓牆頂上方，一樓前左角旋轉梯）。經絡模特第一次上樓才載入。
  sceneState.currentFloor = 1;
  sceneState.floor2 = buildFloor2({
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
    opts
  });
  const onFloorChange = typeof (opts && opts.onFloorChange) === 'function' ? opts.onFloorChange : null;
  if (onFloorChange) sceneState.floor2.onFloorChange(onFloorChange);

  canvas.addEventListener('pointerdown', handlePointerDown);
  canvas.addEventListener('pointermove', handlePointerMove);
  canvas.addEventListener('pointermove', handleHoverMove);
  canvas.addEventListener('pointerleave', handlePointerLeave);
  canvas.addEventListener('pointerup', handlePointerUp);
  canvas.addEventListener('pointercancel', handlePointerUp);
  canvas.addEventListener('wheel', onWheel, { passive: false });

  sceneState.running = true;
  sceneState.animationPaused = false;
  sceneState.renderOnChange = false;
  sceneState.renderDirty = true;
  sceneState.pageHidden = !!(doc && doc.hidden);
  sceneState.lastRenderMs = 0;
  sceneState.lastInputMs = performance.now();
  sceneState.lastVistaOverlayMs = 0;
  sceneState.vistaStaticPosted = false;
  function markSceneDirty() {
    sceneState.renderDirty = true;
    if (typeof sceneState.startLoop === 'function') sceneState.startLoop();
  }
  function noteSceneInput(now) {
    const t = Number(now);
    sceneState.lastInputMs = Number.isFinite(t) ? t : performance.now();
    markSceneDirty();
  }
  function onSceneUserInput() {
    noteSceneInput(performance.now());
  }
  function onVisibilityChange() {
    if (!doc) return;
    sceneState.pageHidden = !!(doc.hidden || doc.visibilityState !== 'visible');
    if (sceneState.pageHidden) {
      officeMusic.stop();
      if (typeof sceneState.stopLoop === 'function') sceneState.stopLoop();
    } else if (typeof sceneState.startLoop === 'function') {
      markSceneDirty();
      sceneState.startLoop();
    }
  }
  if (doc && typeof doc.addEventListener === 'function') {
    doc.addEventListener('visibilitychange', onVisibilityChange);
    doc.addEventListener('pointerdown', onSceneUserInput);
    doc.addEventListener('pointermove', onSceneUserInput);
    doc.addEventListener('touchstart', onSceneUserInput, { passive: true });
    doc.addEventListener('keydown', onSceneUserInput);
    doc.addEventListener('wheel', onSceneUserInput, { passive: true });
  }
  if (typeof win.matchMedia === 'function') {
    const mq = win.matchMedia('(prefers-reduced-motion: reduce)');
    sceneState.reducedMotion = !!mq.matches;
    if (typeof mq.addEventListener === 'function') {
      mq.addEventListener('change', () => {
        sceneState.reducedMotion = !!mq.matches;
        sceneState.typingShowB = false;
        if (sceneState.reducedMotion && sceneState.dancePlayback) stopSecretaryDance();
        if (
          sceneState.reducedMotion &&
          isStandbyTigerStatus(sceneState.tigerStatus) &&
          isSecretaryStandbyIdleUrl(sceneState.statusBaseUrl, sceneState.secretaryPack) &&
          sceneState.statusBaseUrl !== sceneState.secretaryPack.idle
        ) {
          sceneState.statusBaseUrl = sceneState.secretaryPack.idle;
          sceneState.lastIdleRotateMs = null;
        }
        refreshSecretaryDisplay();
      });
    } else if (typeof mq.addListener === 'function') {
      mq.addListener(() => {
        sceneState.reducedMotion = !!mq.matches;
        sceneState.typingShowB = false;
        if (sceneState.reducedMotion && sceneState.dancePlayback) stopSecretaryDance();
        if (
          sceneState.reducedMotion &&
          isStandbyTigerStatus(sceneState.tigerStatus) &&
          isSecretaryStandbyIdleUrl(sceneState.statusBaseUrl, sceneState.secretaryPack) &&
          sceneState.statusBaseUrl !== sceneState.secretaryPack.idle
        ) {
          sceneState.statusBaseUrl = sceneState.secretaryPack.idle;
          sceneState.lastIdleRotateMs = null;
        }
        refreshSecretaryDisplay();
      });
    }
  }
  sceneState.raf = 0;
  sceneState.t0 = performance.now();
  function resize() {
    const parent = canvas.parentElement;
    const w = parent ? parent.clientWidth : 1;
    const h = parent ? parent.clientHeight : 1;
    renderer.setPixelRatio(scenePixelRatio());
    renderer.setSize(w, h, false);
    camera.aspect = w / Math.max(h, 1);
    camera.fov = privateTeamDefaultFov(w, h);
    camera.updateProjectionMatrix();
    if (!defaultZoomApplied && !userAdjustedZoom) {
      if (!sceneState.userAdjustedOrbit) {
        sceneState.yawRadians = privateTeamDefaultYaw(w, h);
        sceneState.pitchRadians = 0;
      }
      applyZoom(privateTeamDefaultZoom(w, h));
      defaultZoomApplied = true;
    }
    syncPanHint();
  }
  const {
    tick
  } = buildTick({
    applyCameraView,
    applySecretarySpriteUrl,
    applyWindowScenePeriod,
    bathLegsGroup,
    deskLegsMesh,
    bubble,
    bubbleFloatMin,
    bubbleFloatSpan,
    bubbleMat,
    camera,
    causticsMat,
    causticsTex,
    coarsePointer,
    dayCloudTex,
    endSecretaryOverlay,
    ensureFloorAquarium,
    lampHalo,
    lampHaloMat,
    monitorHighlightActive,
    monitorLook,
    monitors,
    narrowWin,
    officeMusic,
    playSecretaryDance,
    primeSecretaryStandbyIdleFramesIfNeeded,
    refreshPoseAnimMode,
    refreshSecretaryDisplay,
    renderer,
    rippleMat,
    riverShimmerTex,
    romanceCandles,
    scene,
    sceneNow,
    sceneState,
    sceneViewportSize,
    secretaryRoot,
    setMonitorPanelHighlight,
    skylineFlicker,
    spriteBaseY,
    steamPuffs,
    stopSecretaryDance,
    streetTrafficTex,
    syncWindowVistaParallax,
    tickSecretaryDive,
    towerBeacon,
    tubFloorCaustics,
    vinylArm,
    vinylDisc,
    vinylHint,
    journalBoard,
    okiStaff,
    vinylNotes,
    vistaAirplane,
    waterMat,
    waterRippleTex,
    win,
    windowSillMugSteamPuffs,
    windowVistaAirBeacon,
    windowVistaBeacon,
    windowVistaRiver
  });

  resize();
  win.addEventListener('resize', resize);
  if (typeof ResizeObserver !== 'undefined' && canvas.parentElement) {
    const ro = new ResizeObserver(resize);
    ro.observe(canvas.parentElement);
  }
  sceneState.stopLoop = function stopLoop() {
    if (sceneState.raf && typeof win.cancelAnimationFrame === 'function') {
      win.cancelAnimationFrame(sceneState.raf);
    }
    sceneState.raf = 0;
  };
  sceneState.startLoop = function startLoop() {
    if (!sceneState.running || sceneState.pageHidden) return;
    if (sceneState.animationPaused && !sceneState.renderOnChange) return;
    if (sceneState.raf) return;
    sceneState.raf = win.requestAnimationFrame(tick);
  };
  sceneState.warmUp = function warmUp() {
    return warmWebGLRenderer(renderer, scene, camera, win, { frames: 3 });
  };
  /** OKI-1085：只預編譯一個（可能藏起來的）物件的材質與貼圖，不重畫整個場景。 */
  sceneState.warmObject = function warmObject(obj) {
    return warmWebGLObject(renderer, obj, scene, camera);
  };
  sceneState.markSceneDirty = markSceneDirty;
  sceneState.startLoop();

  return {
    resize,
    setZoom(factor) {
      applyZoom(factor);
      markSceneDirty();
      return sceneState.zoomFactor;
    },
    getZoom() {
      return sceneState.zoomFactor;
    },
    getOrbit() {
      return {
        yaw: sceneState.yawRadians,
        pitch: sceneState.pitchRadians,
        zoom: sceneState.zoomFactor
      };
    },
    setOrbit(next) {
      if (next && typeof next === 'object') {
        const vp = sceneViewportSize();
        if (Number.isFinite(Number(next.yaw))) {
          sceneState.yawRadians = clampPrivateTeamYawViewport(Number(next.yaw), vp.w, vp.h);
        }
        if (Number.isFinite(Number(next.pitch))) {
          sceneState.pitchRadians = clampPrivateTeamPitch(Number(next.pitch));
        }
        if (Number.isFinite(Number(next.zoom))) {
          sceneState.zoomFactor = clampPrivateTeamZoom(Number(next.zoom));
        }
        applyCameraView();
        markSceneDirty();
      }
      return {
        yaw: sceneState.yawRadians,
        pitch: sceneState.pitchRadians,
        zoom: sceneState.zoomFactor
      };
    },
    projectPickRoleToClient,
    setBubbleText(text) {
      const layout = bubbleDrawer.draw(text);
      applySpeechBubbleLayout(bubble, layout, SECRETARY_BUBBLE_GEOM_W, SECRETARY_BUBBLE_GEOM_H);
      markSceneDirty();
    },
    /** OKI-225：Oki 親自開發時的輪班秘書（{active, staff:'f'|'g', note}）。 */
    setOkiDirect(view) {
      const prev = okiStaff.getState();
      const active = !!(view && view.active);
      okiStaff.setState({
        ...(view || {}),
        summoned: active ? false : !!(prev && prev.summoned)
      });
      markSceneDirty();
    },
    getOkiDirectState() {
      return okiStaff.getState();
    },
    setOkiSummoned(on) {
      const prev = okiStaff.getState();
      if (prev && prev.active) {
        okiStaff.setState({ ...prev, summoned: false });
        markSceneDirty();
        return;
      }
      okiStaff.setState({ ...(prev || {}), summoned: !!on });
      markSceneDirty();
    },
    setReducedMotion(next) {
      sceneState.reducedMotion = !!next;
      sceneState.typingShowB = false;
      if (sceneState.reducedMotion && sceneState.dancePlayback) stopSecretaryDance();
      else refreshSecretaryDisplay();
      markSceneDirty();
    },
    setSecretarySprite,
    setSecretaryOutfit,
    playSecretaryWave,
    playSecretaryYeah,
    playSecretaryDance,
    playSecretaryDive(now) {
      return playSecretaryDive(now);
    },
    isSecretaryDiving() {
      return !!sceneState.divePlayback;
    },
    isSecretarySwimming() {
      const dp = sceneState.divePlayback;
      return !!(dp && (dp.mode === 'swim' || dp.phase === 'swim'));
    },
    getSecretaryDiveDebug() {
      const dp = sceneState.divePlayback;
      if (!dp) return null;
      return { mode: dp.mode, phase: dp.phase, swimY: dp.geom && dp.geom.swimY, swimX: dp.geom && dp.geom.swimX, swimZ: dp.geom && dp.geom.swimZ };
    },
    setSecretarySwimInput(next) {
      if (typeof setSecretarySwimInput === 'function') setSecretarySwimInput(next);
    },
    nudgeSecretarySwim(dtMs) {
      if (!sceneState.divePlayback) return;
      const dt = Number(dtMs);
      const ms = Number.isFinite(dt) && dt > 0 ? Math.min(200, dt) : 16;
      tickSecretaryDive(performance.now(), ms);
      if (typeof sceneState.tickSwimCamera === 'function') sceneState.tickSwimCamera(ms);
    },
    noteTigerStatus,
    setMonitorHud,
    toggleMusic() {
      return officeMusic.toggle();
    },
    isMusicPlaying() {
      return officeMusic.isPlaying();
    },
    stopMusic() {
      officeMusic.stop();
    },
    /** OKI-236：1＝一樓辦公室，2＝二樓經絡模特。 */
    setFloor(next) {
      const floor = sceneState.floor2 ? sceneState.floor2.setFloor(next) : 1;
      const labelFloor = effectiveOfficeFloor(sceneState);
      if (okiStaff && typeof okiStaff.setLabelFloor === 'function') okiStaff.setLabelFloor(labelFloor);
      if (typeof sceneState.setSecretaryBubbleWanted === 'function') {
        sceneState.setSecretaryBubbleWanted(bubble.userData.wanted !== false);
      }
      markSceneDirty();
      return floor;
    },
    setPipelineOpen(on) {
      sceneState.pipelineOpen = !!on;
      const floor = effectiveOfficeFloor(sceneState);
      if (okiStaff && typeof okiStaff.setLabelFloor === 'function') okiStaff.setLabelFloor(floor);
      if (typeof sceneState.setSecretaryBubbleWanted === 'function') {
        sceneState.setSecretaryBubbleWanted(bubble.userData.wanted !== false);
      }
      markSceneDirty();
    },
    getFloor() {
      return sceneState.floor2 ? sceneState.floor2.getFloor() : 1;
    },
    /** 測試用：二樓物件（含載入後的 girl）。 */
    getFloor2() {
      return sceneState.floor2 || null;
    },
    setMeridianSwim(next) {
      const choice = saveSwimChoice(win.localStorage, next);
      const girl = sceneState.floor2 && sceneState.floor2.girl;
      if (girl && typeof girl.setMeridianSwim === 'function') girl.setMeridianSwim(choice);
      markSceneDirty();
      return choice;
    },
    getMeridianSwim() {
      const girl = sceneState.floor2 && sceneState.floor2.girl;
      if (girl && typeof girl.getMeridianSwim === 'function') return girl.getMeridianSwim();
      return loadSwimChoice(win.localStorage);
    },
    ensureMeridianGirl() {
      return sceneState.floor2 && typeof sceneState.floor2.ensureGirl === 'function'
        ? sceneState.floor2.ensureGirl()
        : Promise.resolve(null);
    },
    setSceneInputEnabled(next) {
      sceneState.sceneInputEnabled = !!next;
    },
    cycleLeftPoster() {
      return cycleLeftPoster();
    },
    /** 把左牆 16:9 畫面四角投到螢幕座標，給電視 iframe 對齊用。 */
    projectLeftPosterQuad(opts) {
      if (!posterPlane || !camera || !canvas) return null;
      const geom = posterPlane.geometry;
      const w = geom && geom.parameters ? Number(geom.parameters.width) : 0;
      const h = geom && geom.parameters ? Number(geom.parameters.height) : 0;
      if (!(w > 0) || !(h > 0)) return null;
      camera.updateMatrixWorld(true);
      posterPlane.updateWorldMatrix(true, false);
      const rect = canvas.getBoundingClientRect();
      if (!rect.width || !rect.height) return null;
      const corners = officeTvPosterLocalCorners(w, h, opts);
      const locals = [corners.tl, corners.tr, corners.br, corners.bl];
      const points = [];
      let clipOut = 0;
      let visibleCount = 0;
      const v = new THREE.Vector3();
      for (let i = 0; i < 4; i++) {
        v.set(locals[i].x, locals[i].y, locals[i].z);
        v.applyMatrix4(posterPlane.matrixWorld);
        v.project(camera);
        if (v.z < -1 || v.z > 1) clipOut += 1;
        if (Math.abs(v.x) <= 1.2 && Math.abs(v.y) <= 1.2 && v.z >= -1 && v.z <= 1) {
          visibleCount += 1;
        }
        points.push({
          x: rect.left + ((v.x + 1) / 2) * rect.width,
          y: rect.top + ((1 - v.y) / 2) * rect.height,
          ndcX: v.x,
          ndcY: v.y,
          ndcZ: v.z
        });
      }
      const tl = points[0];
      const tr = points[1];
      const br = points[2];
      const bl = points[3];
      const width = (
        Math.hypot(tr.x - tl.x, tr.y - tl.y) + Math.hypot(br.x - bl.x, br.y - bl.y)
      ) / 2;
      const height = (
        Math.hypot(bl.x - tl.x, bl.y - tl.y) + Math.hypot(br.x - tr.x, br.y - tr.y)
      ) / 2;
      return {
        tl,
        tr,
        br,
        bl,
        width,
        height,
        // 超大空中投影可能有一角剛出視錐，仍要顯示。
        visible: clipOut < 2 && visibleCount >= 2
      };
    },
    setLeftPosterPlaying(next) {
      if (playBadge) playBadge.visible = !next;
    },
    setWindowPreviewMode(mode) {
      if (mode === 'day' || mode === 'sunset' || mode === 'night' || mode === 'auto') {
        sceneState.windowPreviewMode = mode;
        const period = mode === 'auto' ? resolveVistaPeriod() : mode;
        applyWindowScenePeriod(period);
        markSceneDirty();
      }
      return sceneState.windowPreviewMode;
    },
    setSceneAnimationPaused(next) {
      sceneState.animationPaused = !!next;
      if (sceneState.animationPaused && !sceneState.renderOnChange) {
        if (typeof sceneState.stopLoop === 'function') sceneState.stopLoop();
      } else if (typeof sceneState.startLoop === 'function') {
        markSceneDirty();
        sceneState.startLoop();
      }
    },
    setSceneRenderOnChange(next) {
      sceneState.renderOnChange = !!next;
      markSceneDirty();
      if (typeof sceneState.startLoop === 'function') sceneState.startLoop();
    },
    warmUp() {
      return sceneState.warmUp ? sceneState.warmUp() : Promise.resolve();
    },
    hasFloorAquarium() {
      return !!sceneState.floorAquariumState;
    },
    /** OKI-1085：閒置時先建好並預編譯水族箱（藏起來），第一次往下看只要切換顯示。 */
    prefetchFloorAquarium() {
      return typeof warmFloorAquarium === 'function' ? warmFloorAquarium() : Promise.resolve(null);
    },
    /** #1106：只預抓二樓模組與貼圖進 HTTP 快取，不掛模型。 */
    prefetchFloor2Network() {
      if (sceneState.floor2 && typeof sceneState.floor2.prefetchNetwork === 'function') {
        return sceneState.floor2.prefetchNetwork();
      }
      return prefetchFloor2Network(win);
    },
    /**
     * #1106：閒置時預掛經絡模特與內經道具，並預編譯二樓（含隱藏 group）的 shader。
     * 記憶體小於 4GB 的裝置只做網路預載。
     */
    prefetchFloor2() {
      const run = async () => {
        if (!sceneState.floor2) return null;
        // 已經在上二樓或到了二樓：setFloor 的過場會自己等模特並 warmUp，這裡不要再 compile 一次。
        if (typeof sceneState.floor2.getFloor === 'function' && sceneState.floor2.getFloor() === 2) {
          return sceneState.floor2.girl || null;
        }
        if (typeof sceneState.floor2.prefetchFloor2 === 'function') {
          await sceneState.floor2.prefetchFloor2();
        } else if (typeof sceneState.floor2.ensureGirl === 'function' && shouldPrebuildFloor2(win)) {
          const girl = await sceneState.floor2.ensureGirl();
          if (girl && typeof girl.whenLinesReady === 'function') await girl.whenLinesReady();
          if (typeof sceneState.floor2.ensureNeijing === 'function') await sceneState.floor2.ensureNeijing();
        } else {
          return prefetchFloor2Network(win);
        }
        if (typeof sceneState.floor2.getFloor === 'function' && sceneState.floor2.getFloor() === 2) {
          return sceneState.floor2.girl || null;
        }
        if (shouldPrebuildFloor2(win) && sceneState.floor2.group && typeof sceneState.warmObject === 'function') {
          await sceneState.warmObject(sceneState.floor2.group);
        }
        return sceneState.floor2.girl || null;
      };
      return run();
    },
    destroy() {
      sceneState.running = false;
      officeMusic.dispose();
      if (typeof sceneState.stopLoop === 'function') sceneState.stopLoop();
      else if (typeof win.cancelAnimationFrame === 'function') win.cancelAnimationFrame(sceneState.raf);
      if (doc && typeof doc.removeEventListener === 'function') {
        doc.removeEventListener('visibilitychange', onVisibilityChange);
        doc.removeEventListener('pointerdown', onSceneUserInput);
        doc.removeEventListener('pointermove', onSceneUserInput);
        doc.removeEventListener('touchstart', onSceneUserInput);
        doc.removeEventListener('keydown', onSceneUserInput);
        doc.removeEventListener('wheel', onSceneUserInput);
      }
      win.removeEventListener('resize', resize);
      canvas.removeEventListener('pointerdown', handlePointerDown);
      canvas.removeEventListener('pointermove', handlePointerMove);
      canvas.removeEventListener('pointermove', handleHoverMove);
      canvas.removeEventListener('pointerleave', handlePointerLeave);
      canvas.removeEventListener('pointerup', handlePointerUp);
      canvas.removeEventListener('pointercancel', handlePointerUp);
      canvas.removeEventListener('wheel', onWheel);
      renderer.dispose();
    }
  };
}