import * as THREE from './vendor/three.module.min.js';
import { DIVE_GEOM_DEFAULTS, diveIsUnderwater, diveSkipElapsedMs, secretaryDiveStateAt } from './private-team-scene-dive.js';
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
  privateTeamSceneAnimationPaused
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
  SECRETARY_TUB_POSITION,
  SECRETARY_TUB_SCALE,
  SECRETARY_TUB_ROOT_Y,
  SECRETARY_SOFA_POSITION,
  SECRETARY_SHADOW_TUB,
  SECRETARY_SOFA_ROTATION_Y,
  secretarySofaShadowLocal,
  SECRETARY_BUBBLE_TUB,
  SECRETARY_BUBBLE_SOFA,
  secretaryAtLoungePose,
  secretarySofaPlacementForOutfit
} from './private-team-scene-lounge.js';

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
import { buildLeftPoster } from './private-team-scene-build-poster.js';
import { buildMoonlight } from './private-team-scene-build-moonlight.js';
import { buildLoungeProps } from './private-team-scene-build-lounge-props.js';
import { buildWindowFrame } from './private-team-scene-build-window-frame.js';
import { buildWindowVista } from './private-team-scene-build-window-vista.js';
import { buildWalls } from './private-team-scene-build-walls.js';
import { buildTub } from './private-team-scene-build-tub.js';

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
  const win = (opts && opts.win) || globalThis;
  const doc = (opts && opts.doc) || globalThis.document;

  const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: false });
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.2;
  renderer.outputColorSpace = THREE.SRGBColorSpace;

  function scenePixelRatio() {
    const coarse =
      typeof win.matchMedia === 'function' && win.matchMedia('(pointer: coarse)').matches;
    const narrow = (win.innerWidth || 1024) < 640;
    const cap = coarse || narrow ? 1.5 : 2;
    return Math.min(win.devicePixelRatio || 1, cap);
  }
  renderer.setPixelRatio(scenePixelRatio());

  const scene = new THREE.Scene();
  const sceneNow = () => ((opts && opts.now) ? opts.now() : new Date());
  let windowPreviewMode = 'auto';

  const camLook = new THREE.Vector3(0, 0.92, -0.08);
  const camBase = new THREE.Vector3(3.25, 3.5, 4.15);
  const camYawAxis = new THREE.Vector3(0, 1, 0);
  let zoomFactor = 1;
  let userAdjustedZoom = false;
  let userAdjustedOrbit = false;
  let defaultZoomApplied = false;
  let yawRadians = 0;
  let pitchRadians = 0;
  let yawMomentumVel = 0;
  let pitchMomentumVel = 0;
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
    zoomFactor = clampPrivateTeamZoom(zoomFactor);
    camOrbitDir.copy(camBase).sub(camLook);
    camOrbitDir.applyAxisAngle(camYawAxis, yawRadians);
    camPitchAxis.crossVectors(camYawAxis, camOrbitDir);
    if (camPitchAxis.lengthSq() < 1e-12) {
      camPitchAxis.set(1, 0, 0);
    } else {
      camPitchAxis.normalize();
    }
    camOrbitDir.applyAxisAngle(camPitchAxis, pitchRadians);
    camera.position.copy(camLook).add(camOrbitDir.multiplyScalar(zoomFactor));
    camera.lookAt(camLook);
    camera.updateMatrixWorld(true);
  }
  function applyZoom(factor, fromUser) {
    zoomFactor = clampPrivateTeamZoom(factor);
    if (fromUser) userAdjustedZoom = true;
    applyCameraView();
  }
  applyCameraView();

  let windowVistaPeriod = privateTeamWindowPeriodFromTaipeiDate(sceneNow());
  const lighting = privateTeamSceneLighting(windowVistaPeriod);
  scene.background = new THREE.Color(lighting.background);
  const amb = new THREE.AmbientLight(lighting.ambColor, lighting.amb);
  const hemi = new THREE.HemisphereLight(0xe4eeff, 0x6a7078, lighting.hemi);
  const dirBoost = lighting.dirBoost != null ? lighting.dirBoost : 0.05;
  const dir = new THREE.DirectionalLight(lighting.dirColor, lighting.dir + dirBoost);
  dir.position.set(1.4, 6.2, -7.5);
  scene.add(amb, hemi, dir);

  let galleryLighting = null;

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
        yawRadians,
        pitchRadians,
        t.parallaxScale,
        reducedMotion
      );
      t.mesh.position.set(t.bx + off.x, t.by + off.y, t.bz);
    }
  }

  let vistaFlickerAccumMs = 0;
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
    windowVistaPeriod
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

  galleryLighting = addPrivateTeamGalleryLighting(root, {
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
    posterMat
  } = buildLeftPoster({
    leftX,
    moonWallMat,
    root,
    texLoader,
    wallH,
    wallY,
    win
  });

  let leftPosterIndex = leftPosterIndexInit;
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

  let lampPointBase = lighting.point;
  let lampSpotBase = lighting.spot;
  let lampHaloBase = lighting.haloOpacity;
  let candlePeriodMul = lighting.candleMul;
  let lastAutoPeriodCheckMs = 0;
  let vistaToastEl = null;
  let vistaToastTimer = 0;

  function resolveVistaPeriod() {
    if (windowPreviewMode === 'auto') {
      return privateTeamWindowPeriodFromTaipeiDate(sceneNow());
    }
    return windowPreviewMode;
  }

  function showWindowVistaToast(mode) {
    const stage = canvas.parentElement;
    if (!stage) return;
    if (vistaToastTimer) {
      win.clearTimeout(vistaToastTimer);
      vistaToastTimer = 0;
    }
    if (!vistaToastEl) {
      vistaToastEl = doc.createElement('div');
      vistaToastEl.className = 'pt-window-vista-toast';
      vistaToastEl.setAttribute('role', 'status');
      vistaToastEl.setAttribute('aria-live', 'polite');
      stage.appendChild(vistaToastEl);
    }
    vistaToastEl.textContent = privateTeamWindowPreviewToastLabel(mode);
    vistaToastEl.hidden = false;
    vistaToastTimer = win.setTimeout(() => {
      if (vistaToastEl) vistaToastEl.hidden = true;
      vistaToastTimer = 0;
    }, 1800);
  }

  function applyWindowScenePeriod(period) {
    const lt = privateTeamSceneLighting(period);
    windowVistaPeriod = period;
    amb.color.setHex(lt.ambColor);
    amb.intensity = lt.amb;
    hemi.intensity = lt.hemi;
    dir.color.setHex(lt.dirColor);
    dir.intensity = lt.dir + (lt.dirBoost != null ? lt.dirBoost : 0.05);
    if (scene.background && scene.background.isColor) {
      scene.background.setHex(lt.background);
    }
    const periodTex = ensureWindowVistaTexture(texLoader, vistaTex, period);
    if (periodTex) {
      windowVistaMat.map = periodTex;
      windowVistaMat.needsUpdate = true;
    }
    // 窗格月光地面光斑在手機上像零散亮斑（#911）：減弱。
    moonFloorMat.opacity = lt.floorWash * 0.4;
    moonWallMat.opacity = lt.wallWash;
    windowMoonlightWallRight.material.opacity = lt.wallWash * 0.78;
    windowMoonlightWallLeftFlank.material.opacity = lt.wallWash * 0.78;
    if (root.getObjectByName('windowMoonlightLeftWall')) {
      leftWallMat.opacity = lt.wallWash * 0.66;
    }
    tubBackWarmWash.material.opacity = lt.tubWarm;
    lampPointBase = lt.point;
    lampSpotBase = lt.spot;
    lampHaloBase = lt.haloOpacity;
    lampShadeMat.emissiveIntensity = lt.shadeEmissive;
    lampBulbMat.opacity = lt.bulbOpacity;
    lampPoint.intensity = lt.point;
    lampSpot.intensity = lt.spot;
    lampHaloMat.opacity = lt.haloOpacity;
    candlePeriodMul = lt.candleMul;
    windowVistaBeacon.visible = period === 'night' || period === 'sunset';
    windowVistaFlicker.visible = period === 'night' || period === 'sunset';
    windowVistaAirBeacon.visible = period === 'night' || period === 'sunset';
    windowVistaClouds.visible = period === 'day';
    windowVistaClouds.material.opacity = 0.4;
    const riverOp = PRIVATE_TEAM_WINDOW_RIVER_OPACITY[period] || PRIVATE_TEAM_WINDOW_RIVER_OPACITY.night;
    windowVistaRiver.userData.riverBaseOpacity = riverOp;
    windowVistaRiver.material.opacity = riverOp;
    windowStreetTraffic.material.opacity = period === 'day' ? 0.32 : 0.4;
    if (galleryLighting && galleryLighting.applyPeriod) {
      galleryLighting.applyPeriod(lt);
    }
  }

  applyWindowScenePeriod(windowVistaPeriod);

  let reducedMotion = false;
  let lastFrameMs = 0;

  addLowPolyPlant(root, -1.15, 0.82);

  const bathPillowTubAnchor = new THREE.Group();
  bathPillowTubAnchor.position.set(SECRETARY_TUB_POSITION.x, SECRETARY_TUB_POSITION.y, SECRETARY_TUB_POSITION.z);
  root.add(bathPillowTubAnchor);
  addBathPillow(bathPillowTubAnchor);
  // 手機上像認不出來的白色團塊（#913），隱藏；程式碼保留。
  bathPillowTubAnchor.visible = false;

  const secretaryRoot = new THREE.Group();
  secretaryRoot.position.set(SECRETARY_TUB_POSITION.x, SECRETARY_TUB_ROOT_Y, SECRETARY_TUB_POSITION.z);
  secretaryRoot.scale.set(SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE);
  root.add(secretaryRoot);

  const shadowMat = new THREE.MeshBasicMaterial({
    map: softShadowTexture(),
    transparent: true,
    depthWrite: false
  });
  const shadow = new THREE.Mesh(new THREE.PlaneGeometry(1.16, 0.6), shadowMat);
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.set(SECRETARY_SHADOW_TUB.x, SECRETARY_SHADOW_TUB.y, SECRETARY_SHADOW_TUB.z);
  shadow.renderOrder = 1;
  secretaryRoot.add(shadow);
  addSecretaryBathLegs(secretaryRoot);
  const bathLegsGroup = secretaryRoot.getObjectByName('secretaryBathLegs');
  let floorAquariumState = null;

  let secretarySofaSpriteOk = false;
  let secretaryInLoungePose = false;
  let syncSecretaryPlacement = () => {};

  let secretarySprite = null;
  const spriteBaseY = SECRETARY_SPRITE_HEIGHT / 2 + 0.02;
  let spriteAnimMode = 'idle';
  let statusBaseUrl = SECRETARY_SPRITE_URL_IDLE;
  let typingShowB = false;
  let lastTypingFlipMs = 0;
  let overlayActive = null;
  let overlayPending = null;
  let dancePlayback = null;
  let divePlayback = null;
  let diveFx = null;
  let tigerStatus = '待命中';
  let standbySinceMs = performance.now();
  let lastIdleRotateMs = null;
  let lastIdleDanceMs = null;
  let danceDisplayFrame = -1;
  let currentSpriteUrl = '';
  let desiredSpriteUrl = '';
  let spriteLoadSeq = 0;
  const loader = new THREE.TextureLoader();

  let secretaryOutfitId = 'default';
  let secretaryPack = secretarySpritePackForOutfit('default');
  let secretaryCelebrateSteps = secretaryCelebrateStepsForOutfit('default');
  let secretaryStandbyIdleUrls = secretaryStandbyIdleUrlsForOutfit('default');
  let secretaryDanceDurationMs = secretaryDanceDurationMsForSteps(secretaryCelebrateSteps);

  function preloadSecretaryOutfitUrls(outfitId) {
    const urls = secretaryOutfitPreloadUrls(outfitId);
    for (let i = 0; i < urls.length; i++) {
      const url = urls[i];
      if (url) loader.load(url, () => {}, undefined, () => {});
    }
  }
  preloadSecretaryOutfitUrls('stage');

  let secretaryCelebrateFramesPrimed = false;
  let secretaryStandbyIdleFramesPrimed = false;

  function preloadSecretaryCelebrateFrames() {
    const seen = new Set();
    for (let i = 0; i < secretaryCelebrateSteps.length; i++) {
      const step = secretaryCelebrateSteps[i];
      if (step.kind !== 'frame') continue;
      const url = step.url;
      if (!url || seen.has(url)) continue;
      seen.add(url);
      loader.load(url, () => {}, undefined, () => {});
    }
  }

  function preloadSecretaryStandbyIdleFrames() {
    for (let i = 0; i < secretaryStandbyIdleUrls.length; i++) {
      const url = secretaryStandbyIdleUrls[i];
      if (url) loader.load(url, () => {}, undefined, () => {});
    }
  }

  function primeSecretaryCelebrateFramesIfNeeded() {
    if (secretaryCelebrateFramesPrimed) return;
    secretaryCelebrateFramesPrimed = true;
    preloadSecretaryCelebrateFrames();
  }

  function primeSecretaryStandbyIdleFramesIfNeeded() {
    if (secretaryStandbyIdleFramesPrimed) return;
    secretaryStandbyIdleFramesPrimed = true;
    preloadSecretaryStandbyIdleFrames();
  }

  function refreshPoseAnimMode() {
    spriteAnimMode = spriteAnimModeForUrl(statusBaseUrl);
  }

  function resolveRestSpriteUrl() {
    return secretaryTypingDisplayUrl(statusBaseUrl, typingShowB, reducedMotion, secretaryPack);
  }

  function applySecretarySpriteUrl(url) {
    const next = url == null ? '' : String(url).trim();
    if (!next || next === desiredSpriteUrl) return;
    desiredSpriteUrl = next;
    const seq = ++spriteLoadSeq;
    loader.load(
      next,
      (tex) => {
        if (seq !== spriteLoadSeq || desiredSpriteUrl !== next) {
          disposeUnusedSpriteTexture(tex);
          return;
        }
        if (isSecretarySofaSpriteUrl(next)) {
          secretarySofaSpriteOk = true;
        }
        if (secretarySprite) retextureSecretarySprite(tex, next);
        else mountSecretarySprite(tex, next);
        syncSecretaryPlacement();
      },
      undefined,
      () => {
        if (seq !== spriteLoadSeq) return;
        desiredSpriteUrl = currentSpriteUrl;
        if (isSecretarySofaSpriteUrl(next)) {
          secretarySofaSpriteOk = false;
          const fallback = secretaryTubFallbackUrlForStatus(tigerStatus, secretaryPack);
          if (fallback && fallback !== next) {
            applySecretarySpriteUrl(fallback);
            return;
          }
        }
        if (secretaryOutfitId === 'stage') {
          const fallback = secretaryEquivalentSpriteUrl(next, 'default');
          if (fallback && fallback !== next) {
            applySecretarySpriteUrl(fallback);
            return;
          }
        }
        syncSecretaryPlacement();
      }
    );
  }

  function refreshSecretaryDisplay() {
    if (dancePlayback || divePlayback) return;
    if (overlayActive) {
      applySecretarySpriteUrl(overlayActive.url);
      return;
    }
    applySecretarySpriteUrl(resolveRestSpriteUrl());
  }

  function stopSecretaryDance() {
    dancePlayback = null;
    danceDisplayFrame = -1;
    refreshSecretaryDisplay();
    syncSecretaryPlacement();
  }

  function playSecretaryDance(now) {
    if (reducedMotion) return;
    primeSecretaryCelebrateFramesIfNeeded();
    const t = Number.isFinite(now) ? now : performance.now();
    overlayActive = null;
    overlayPending = null;
    dancePlayback = { startMs: t };
    syncSecretaryPlacement();
    danceDisplayFrame = -1;
    const url = secretaryCelebrateFrameUrlAt(0, secretaryCelebrateSteps);
    if (url) applySecretarySpriteUrl(url);
  }

  function ensureFloorAquarium() {
    if (floorAquariumState) return;
    floorAquariumState = buildFloorAquarium(root, WATER_Y);
    applyTubFloorAquariumPeek(tubFloor);
    for (let li = 0; li < tubLinings.length; li++) tubLinings[li].visible = false;
  }

  function notifyDiveChange(active) {
    if (onDiveChange) onDiveChange(!!active);
  }

  function diveSpriteUrl(kind) {
    if (kind === 'yeah') return secretaryPack.yeah;
    if (kind === 'wave') return secretaryPack.wave;
    return secretaryPack.idle;
  }

  /** 跳水：第一次呼叫開始；播放中再呼叫＝直接上岸。 */
  function playSecretaryDive(now) {
    const t = Number.isFinite(now) ? now : performance.now();
    if (divePlayback) {
      const elapsed = t - divePlayback.startMs;
      const next = diveSkipElapsedMs(elapsed, divePlayback.geom.fromLounge, divePlayback.geom.reduced);
      divePlayback.startMs = t - next;
      return 'skip';
    }
    if (!secretarySprite) return 'none';
    if (dancePlayback) stopSecretaryDance();
    overlayActive = null;
    overlayPending = null;
    if (!reducedMotion) ensureFloorAquarium();
    const spriteH = SECRETARY_SPRITE_HEIGHT * SECRETARY_TUB_SCALE;
    const geom = Object.assign({}, DIVE_GEOM_DEFAULTS, {
      startX: secretaryRoot.position.x,
      startZ: secretaryRoot.position.z,
      fromLounge: secretaryInLoungePose,
      reduced: reducedMotion,
      waterY: WATER_Y,
      spriteH
    });
    divePlayback = { startMs: t, geom, phase: '', sprite: '', lastBubbleMs: 0 };
    stripUnderwaterTint(secretarySprite.material);
    syncSecretaryPlacement();
    if (!reducedMotion && !diveFx) diveFx = createDiveFx(root);
    notifyDiveChange(true);
    return 'start';
  }

  function endSecretaryDive() {
    if (!divePlayback) return;
    divePlayback = null;
    if (diveFx) diveFx.clear();
    bubble.visible = true;
    shadow.visible = true;
    if (secretarySprite && secretarySprite.material) {
      secretarySprite.material.color.setRGB(1, 1, 1);
      secretarySprite.material.opacity = 1;
    }
    refreshSecretaryDisplay();
    syncSecretaryPlacement();
    if (!secretaryInLoungePose && secretarySprite && secretarySprite.material) {
      applyUnderwaterTint(secretarySprite.material, waterYUniform);
    }
    notifyDiveChange(false);
  }

  function tickSecretaryDive(now, dtMs) {
    const dp = divePlayback;
    if (!dp) return;
    const st = secretaryDiveStateAt(now - dp.startMs, dp.geom);
    if (st.done) {
      endSecretaryDive();
      return;
    }
    const s = SECRETARY_TUB_SCALE;
    secretaryRoot.position.set(st.x, st.feetY - 0.02 * s, st.z);
    secretaryRoot.scale.set(s, s, s);
    secretaryRoot.rotation.y = 0;
    bubble.visible = false;
    shadow.visible = false;
    if (bathLegsGroup) bathLegsGroup.visible = false;
    if (st.sprite !== dp.sprite) {
      dp.sprite = st.sprite;
      applySecretarySpriteUrl(diveSpriteUrl(st.sprite));
    }
    if (secretarySprite && secretarySprite.material) {
      secretarySprite.rotateZ(st.rotZ);
      const m = secretarySprite.material;
      m.color.setRGB(1 - 0.5 * st.submerge, 1 - 0.18 * st.submerge, 1 - 0.1 * st.submerge);
      m.opacity = 1 - 0.18 * st.submerge;
      m.transparent = true;
    }
    if (diveFx) {
      if (st.phase !== dp.phase) {
        if (st.phase === 'sink') diveFx.splash(st.x, WATER_Y, st.z, 18);
        if (st.phase === 'hop') diveFx.splash(st.x, WATER_Y, st.z, 10);
      }
      if (diveIsUnderwater(st, dp.geom) && now - dp.lastBubbleMs > 170) {
        dp.lastBubbleMs = now;
        diveFx.bubble(st.x, st.feetY + dp.geom.spriteH * 0.8, st.z);
      }
      diveFx.tick(dtMs / 1000, WATER_Y);
    }
    dp.phase = st.phase;
  }

  function noteTigerStatus(status, now) {
    const next = status == null ? '' : String(status).trim() || '待命中';
    const t = Number.isFinite(now) ? now : performance.now();
    const wasStandby = isStandbyTigerStatus(tigerStatus);
    tigerStatus = next;
    if (isStandbyTigerStatus(tigerStatus)) {
      if (!wasStandby || standbySinceMs == null) {
        standbySinceMs = t;
        lastIdleRotateMs = t;
      }
    } else {
      standbySinceMs = null;
      lastIdleRotateMs = null;
    }
    syncSecretaryPlacement();
  }

  function endSecretaryOverlay(now) {
    overlayActive = null;
    if (overlayPending) {
      const pending = overlayPending;
      overlayPending = null;
      overlayActive = { url: pending.url, until: now + pending.ms };
      applySecretarySpriteUrl(pending.url);
      return;
    }
    refreshSecretaryDisplay();
  }

  function enqueueSecretaryOverlay(url, ms, now) {
    if (overlayActive && overlayActive.url === url) {
      overlayActive.until = Math.max(overlayActive.until, now + ms);
      return;
    }
    if (overlayActive) {
      overlayPending = { url, ms };
      return;
    }
    overlayActive = { url, until: now + ms };
    applySecretarySpriteUrl(url);
  }

  function playSecretaryWave() {
    if (dancePlayback) return;
    enqueueSecretaryOverlay(secretaryPack.wave, SECRETARY_WAVE_MS, performance.now());
  }

  function playSecretaryYeah() {
    if (dancePlayback) return;
    if (overlayActive && overlayActive.url === secretaryPack.yeah) {
      return;
    }
    enqueueSecretaryOverlay(secretaryPack.yeah, SECRETARY_YEAH_MS, performance.now());
  }

  function spriteAnimModeForUrl(url) {
    if (url === secretaryPack.typing || url === secretaryPack.typingB) return 'working';
    if (url === secretaryPack.sleep) return 'sleep';
    return 'idle';
  }

  function mountSecretarySprite(tex, url) {
    tex.colorSpace = THREE.SRGBColorSpace;
    tex.premultiplyAlpha = true;
    const aspect = spriteAspectFromTexture(tex);
    const spriteW = SECRETARY_SPRITE_HEIGHT * aspect;
    const mat = new THREE.MeshBasicMaterial({
      map: tex,
      transparent: true,
      alphaTest: 0.02,
      depthWrite: false,
      side: THREE.DoubleSide
    });
    if (secretaryInLoungePose || divePlayback) {
      stripUnderwaterTint(mat);
    } else {
      applyUnderwaterTint(mat, waterYUniform);
    }
    secretarySprite = new THREE.Mesh(new THREE.PlaneGeometry(spriteW, SECRETARY_SPRITE_HEIGHT), mat);
    secretarySprite.position.set(0, spriteBaseY, 0);
    secretarySprite.renderOrder = 2;
    secretarySprite.name = 'secretarySprite';
    secretaryRoot.add(secretarySprite);
    secretarySprite.userData.pickRole = 'secretary';
    if (clickables.indexOf(secretarySprite) === -1) {
      clickables.push(secretarySprite);
    }
    currentSpriteUrl = url;
  }

  function retextureSecretarySprite(tex, url) {
    tex.colorSpace = THREE.SRGBColorSpace;
    tex.premultiplyAlpha = true;
    const aspect = spriteAspectFromTexture(tex);
    const spriteW = SECRETARY_SPRITE_HEIGHT * aspect;
    const prev = secretarySprite.geometry;
    secretarySprite.geometry = new THREE.PlaneGeometry(spriteW, SECRETARY_SPRITE_HEIGHT);
    if (prev) prev.dispose();
    const oldMap = secretarySprite.material.map;
    secretarySprite.material.map = tex;
    secretarySprite.material.needsUpdate = true;
    if (secretaryInLoungePose || divePlayback) {
      stripUnderwaterTint(secretarySprite.material);
    } else {
      applyUnderwaterTint(secretarySprite.material, waterYUniform);
    }
    if (oldMap && oldMap !== tex) oldMap.dispose();
    if (dancePlayback) {
      secretarySprite.position.x = 0;
      secretarySprite.position.z = 0;
    } else {
      secretarySprite.position.set(0, spriteBaseY, 0);
      secretarySprite.rotation.set(0, 0, 0);
    }
    currentSpriteUrl = url;
  }

  function disposeUnusedSpriteTexture(tex) {
    if (tex && typeof tex.dispose === 'function') tex.dispose();
  }

  function setSecretarySprite(url) {
    const next = url == null ? '' : String(url).trim();
    if (!next) return;
    if (shouldIgnoreStandbyIdleSpriteUpdate(statusBaseUrl, next, secretaryPack)) return;
    if (next === statusBaseUrl) return;
    statusBaseUrl = next;
    typingShowB = false;
    lastTypingFlipMs = performance.now();
    refreshPoseAnimMode();
    refreshSecretaryDisplay();
    syncSecretaryPlacement();
  }

  function setSecretaryOutfit(outfitId) {
    const nextId = parseSecretaryOutfitId(outfitId);
    const nextPack = secretarySpritePackForOutfit(nextId);
    if (nextPack.typing === secretaryPack.typing && nextPack.sofa === secretaryPack.sofa) return;
    secretaryOutfitId = nextId;
    secretaryPack = nextPack;
    secretaryCelebrateSteps = secretaryCelebrateStepsForOutfit(nextId);
    secretaryStandbyIdleUrls = secretaryStandbyIdleUrlsForOutfit(nextId);
    secretaryDanceDurationMs = secretaryDanceDurationMsForSteps(secretaryCelebrateSteps);
    secretaryCelebrateFramesPrimed = false;
    secretaryStandbyIdleFramesPrimed = false;
    preloadSecretaryOutfitUrls(nextId);
    statusBaseUrl = secretaryEquivalentSpriteUrl(statusBaseUrl, nextId);
    if (overlayActive) {
      overlayActive = {
        url: secretaryEquivalentSpriteUrl(overlayActive.url, nextId),
        until: overlayActive.until
      };
    }
    if (overlayPending) {
      overlayPending = {
        url: secretaryEquivalentSpriteUrl(overlayPending.url, nextId),
        ms: overlayPending.ms
      };
    }
    if (dancePlayback) {
      const elapsed = performance.now() - dancePlayback.startMs;
      const url = secretaryCelebrateFrameUrlAt(elapsed, secretaryCelebrateSteps);
      if (url) applySecretarySpriteUrl(url);
    }
    typingShowB = false;
    refreshPoseAnimMode();
    refreshSecretaryDisplay();
    syncSecretaryPlacement();
  }

  refreshPoseAnimMode();
  applySecretarySpriteUrl(resolveRestSpriteUrl());

  const secretaryBubbleX = 0.56;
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
  bubble.position.set(secretaryBubbleX, bubbleRestY, 0.72);
  bubble.renderOrder = 3;
  bubble.name = 'secretaryBubble';
  bubble.userData.pickRole = 'secretary';
  root.add(bubble);

  syncSecretaryPlacement = function syncSecretaryPlacementImpl() {
    const wantLounge = !dancePlayback && !divePlayback && secretaryAtLoungePose(tigerStatus, true);
    const poseChanged = secretaryInLoungePose !== wantLounge;
    secretaryInLoungePose = wantLounge;
    if (wantLounge) {
      const sofaPlace = secretarySofaPlacementForOutfit(secretaryOutfitId);
      const px = Number(sofaPlace.position.x);
      const py = Number(sofaPlace.position.y);
      const pz = Number(sofaPlace.position.z);
      const scale = Number(sofaPlace.scale);
      const finite = [px, py, pz, scale].every(Number.isFinite) && scale > 0;
      const pos = finite ? { x: px, y: py, z: pz } : SECRETARY_SOFA_POSITION;
      const sc = finite ? scale : 1;
      secretaryRoot.position.set(pos.x, pos.y, pos.z);
      secretaryRoot.scale.set(sc, sc, sc);
      secretaryRoot.rotation.y = SECRETARY_SOFA_ROTATION_Y;
      const shadowLocal = secretarySofaShadowLocal({ position: pos, scale: sc });
      shadow.position.set(shadowLocal.x, shadowLocal.y, shadowLocal.z);
      const bubbleY = sofaPlace.bubble.y == null ? bubble.position.y : sofaPlace.bubble.y;
      const bx = Number(sofaPlace.bubble.x);
      const bz = Number(sofaPlace.bubble.z);
      const by = Number(bubbleY);
      if ([bx, bz, by].every(Number.isFinite)) {
        bubble.position.set(bx, by, bz);
      } else {
        bubble.position.set(SECRETARY_BUBBLE_SOFA.x, bubble.position.y, SECRETARY_BUBBLE_SOFA.z);
      }
      if (poseChanged && secretarySprite && secretarySprite.material) {
        stripUnderwaterTint(secretarySprite.material);
      }
      if (bathLegsGroup) bathLegsGroup.visible = false;
    } else {
      secretaryRoot.position.set(
        SECRETARY_TUB_POSITION.x,
        SECRETARY_TUB_ROOT_Y,
        SECRETARY_TUB_POSITION.z
      );
      secretaryRoot.scale.set(SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE);
      secretaryRoot.rotation.y = 0;
      shadow.position.set(SECRETARY_SHADOW_TUB.x, SECRETARY_SHADOW_TUB.y, SECRETARY_SHADOW_TUB.z);
      bubble.position.set(secretaryBubbleX, bubble.position.y, SECRETARY_BUBBLE_TUB.z);
      if (poseChanged && secretarySprite && secretarySprite.material && !divePlayback) {
        applyUnderwaterTint(secretarySprite.material, waterYUniform);
      }
      if (bathLegsGroup) bathLegsGroup.visible = PRIVATE_TEAM_BATH_LEGS_VISIBLE;
    }
  };
  syncSecretaryPlacement();

  const clickables = [windowSillHandheld.group, bubble, leftPosterGroup, journalBoard.group, vinylTurntable];
  for (let wi = 0; wi < windowVistaClickables.length; wi++) {
    clickables.push(windowVistaClickables[wi]);
  }
  for (let mi = 0; mi < monitors.length; mi++) {
    clickables.push(monitors[mi].group);
  }
  const raycaster = new THREE.Raycaster();
  raycaster.params.Line.threshold = 0.08;
  raycaster.params.Points.threshold = 0.08;
  const pointer = new THREE.Vector2();
  const onActivate = typeof (opts && opts.onActivate) === 'function' ? opts.onActivate : null;
  const onDiveChange = typeof (opts && opts.onDiveChange) === 'function' ? opts.onDiveChange : null;
  let sceneInputEnabled = true;
  let monitorHovered = false;
  let monitorHighlightUntil = 0;
  let handheldHovered = false;
  let handheldHighlightUntil = 0;
  let leftPosterHovered = false;
  let leftPosterHighlightUntil = 0;

  function applyLeftPosterHighlight(hovered, tapMs) {
    leftPosterHovered = !!hovered;
    if (tapMs) leftPosterHighlightUntil = tapMs;
    if (!posterMat || !posterMat.emissive) return;
    const on = leftPosterHovered || performance.now() < leftPosterHighlightUntil;
    posterMat.emissive.setHex(on ? 0x6a5040 : 0x120c08);
    posterMat.emissiveIntensity = on ? 0.22 : 0.07;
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
    monitorHovered = !!hovered;
    if (tapMs) monitorHighlightUntil = tapMs;
  }

  function monitorHighlightActive(now) {
    return monitorHovered || now < monitorHighlightUntil;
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

  /** 多重重疊時優先回傳掌機，避免窗台區被對話泡泡等較近 pick 搶走。 */
  function pickRoleFromHits(hits) {
    let fallback = null;
    for (let i = 0; i < hits.length; i++) {
      const role = pickRoleFromObject(hits[i].object);
      if (!role) continue;
      if (role === 'handheld') return 'handheld';
      if (!fallback) fallback = role;
    }
    return fallback;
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

  function pickTarget(clientX, clientY) {
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return null;
    pointer.x = ((clientX - rect.left) / rect.width) * 2 - 1;
    pointer.y = -((clientY - rect.top) / rect.height) * 2 + 1;
    camera.updateMatrixWorld(true);
    raycaster.setFromCamera(pointer, camera);
    const hits = raycaster.intersectObjects(clickables, true);
    if (!hits.length) return null;
    return pickRoleFromHits(hits);
  }

  const projectWorld = new THREE.Vector3();
  function projectPickRoleToClient(role) {
    let obj = null;
    if (role === 'handheld') obj = windowSillHandheld && windowSillHandheld.group;
    else if (role === 'secretary') obj = bubble;
    else if (role === 'vinyl') obj = vinylTurntable;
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
    if (target === 'windowVista') {
      windowPreviewMode = privateTeamWindowCyclePreviewMode(windowPreviewMode);
      showWindowVistaToast(windowPreviewMode);
      applyWindowScenePeriod(resolveVistaPeriod());
      return;
    }
    if (target === 'leftPoster') {
      leftPosterIndex = nextLeftPosterIndex(leftPosterIndex);
      const posterTex = ensurePosterTexture(leftPosterIndex);
      if (posterTex) posterMat.map = posterTex;
      try {
        if (win.localStorage) {
          win.localStorage.setItem(
            PRIVATE_TEAM_LEFT_POSTER_IDX_KEY,
            formatLeftPosterIndexForStorage(leftPosterIndex)
          );
        }
      } catch (_e) { /* noop */ }
      applyLeftPosterHighlight(true, performance.now() + 260);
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
    if (onActivate) onActivate(target);
  }

  function handlePointerDown(ev) {
    if (!sceneInputEnabled) return;
    activePointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (activePointers.size >= 2) {
      pinchActive = true;
      pinchStartDist = pointerDistance();
      pinchStartZoom = zoomFactor;
      resetOrbitGesture();
      ev.preventDefault();
      return;
    }
    if (pinchActive) return;
    orbitPointerId = ev.pointerId;
    orbitStartX = ev.clientX;
    orbitStartY = ev.clientY;
    orbitStartYaw = yawRadians;
    orbitStartPitch = pitchRadians;
    orbitDragged = false;
    orbitPendingRole = pickTarget(ev.clientX, ev.clientY);
    orbitLastMoveMs = performance.now();
    orbitLastClientX = ev.clientX;
    orbitLastClientY = ev.clientY;
    yawMomentumVel = 0;
    pitchMomentumVel = 0;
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
      sceneInputEnabled &&
      orbitPointerId === ev.pointerId &&
      activePointers.size === 1
    ) {
      const dx = ev.clientX - orbitStartX;
      const dy = ev.clientY - orbitStartY;
      if (!orbitDragged && privateTeamDragExceedsThreshold(dx, dy)) {
        orbitDragged = true;
        userAdjustedOrbit = true;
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
        yawRadians = privateTeamYawFromDragDelta(
          dx,
          rect.width,
          orbitStartYaw,
          canvasH
        );
        pitchRadians = privateTeamPitchFromDragDelta(dy, canvasH, orbitStartPitch);
        applyCameraView();
        ev.preventDefault();
        canvas.style.cursor = 'grabbing';
        return;
      }
    }
    if (!pinchActive && sceneInputEnabled && !orbitDragged) {
      updatePointerHover(ev.clientX, ev.clientY);
    }
  }

  function updatePointerHover(clientX, clientY) {
    if (!sceneInputEnabled || pinchActive || orbitDragged) {
      if (!sceneInputEnabled) {
        canvas.style.cursor = '';
        applyMonitorHighlight(false);
        applyHandheldHighlight(false);
        applyLeftPosterHighlight(false);
        setMonitorPanelHighlight(false);
      }
      return;
    }
    const hover = pickTarget(clientX, clientY);
    canvas.style.cursor = hover ? 'pointer' : '';
    const mon = hover === 'monitor';
    const hand = hover === 'handheld';
    const poster = hover === 'leftPoster';
    applyMonitorHighlight(mon);
    applyHandheldHighlight(hand);
    applyLeftPosterHighlight(poster);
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
        if (!reducedMotion) {
          const vp = sceneViewportSize();
          const rect = canvas.getBoundingClientRect();
          const dt = Math.max(performance.now() - orbitLastMoveMs, 16);
          const canvasH = vp.h || rect.height;
          const recentDx = ev.clientX - orbitLastClientX;
          const recentDy = ev.clientY - orbitLastClientY;
          yawMomentumVel = privateTeamYawDragVelocityRadPerMs(
            recentDx,
            dt,
            rect.width,
            canvasH
          );
          pitchMomentumVel = privateTeamPitchDragVelocityRadPerMs(recentDy, dt, canvasH);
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
    if (!sceneInputEnabled) return;
    ev.preventDefault();
    const delta = ev.deltaY;
    const step = delta > 0 ? 0.045 : -0.045;
    applyZoom(zoomFactor * (1 + step), true);
  }

  canvas.addEventListener('pointerdown', handlePointerDown);
  canvas.addEventListener('pointermove', handlePointerMove);
  canvas.addEventListener('pointermove', handleHoverMove);
  canvas.addEventListener('pointerleave', handlePointerLeave);
  canvas.addEventListener('pointerup', handlePointerUp);
  canvas.addEventListener('pointercancel', handlePointerUp);
  canvas.addEventListener('wheel', onWheel, { passive: false });

  let running = true;
  let animationPaused = false;
  let pageHidden = !!(doc && doc.hidden);
  let lastRenderMs = 0;
  function onVisibilityChange() {
    if (!doc) return;
    pageHidden = !!(doc.hidden || doc.visibilityState !== 'visible');
    if (pageHidden) officeMusic.stop();
  }
  if (doc && typeof doc.addEventListener === 'function') {
    doc.addEventListener('visibilitychange', onVisibilityChange);
  }
  if (typeof win.matchMedia === 'function') {
    const mq = win.matchMedia('(prefers-reduced-motion: reduce)');
    reducedMotion = !!mq.matches;
    if (typeof mq.addEventListener === 'function') {
      mq.addEventListener('change', () => {
        reducedMotion = !!mq.matches;
        typingShowB = false;
        if (reducedMotion && dancePlayback) stopSecretaryDance();
        if (
          reducedMotion &&
          isStandbyTigerStatus(tigerStatus) &&
          isSecretaryStandbyIdleUrl(statusBaseUrl, secretaryPack) &&
          statusBaseUrl !== secretaryPack.idle
        ) {
          statusBaseUrl = secretaryPack.idle;
          lastIdleRotateMs = null;
        }
        refreshSecretaryDisplay();
      });
    } else if (typeof mq.addListener === 'function') {
      mq.addListener(() => {
        reducedMotion = !!mq.matches;
        typingShowB = false;
        if (reducedMotion && dancePlayback) stopSecretaryDance();
        if (
          reducedMotion &&
          isStandbyTigerStatus(tigerStatus) &&
          isSecretaryStandbyIdleUrl(statusBaseUrl, secretaryPack) &&
          statusBaseUrl !== secretaryPack.idle
        ) {
          statusBaseUrl = secretaryPack.idle;
          lastIdleRotateMs = null;
        }
        refreshSecretaryDisplay();
      });
    }
  }
  let raf = 0;
  let t0 = performance.now();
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
      if (!userAdjustedOrbit) {
        yawRadians = privateTeamDefaultYaw(w, h);
        pitchRadians = 0;
      }
      applyZoom(privateTeamDefaultZoom(w, h));
      defaultZoomApplied = true;
    }
    syncPanHint();
  }

  function tick(now) {
    if (!running) return;
    raf = win.requestAnimationFrame(tick);
    if (privateTeamSceneAnimationPaused(animationPaused, pageHidden)) return;
    if (!privateTeamSceneRenderDue(lastRenderMs, now, PRIVATE_TEAM_SCENE_TARGET_FPS)) return;
    const frameDt = lastFrameMs ? now - lastFrameMs : 0;
    lastFrameMs = now;
    if (dancePlayback) {
      const elapsed = now - dancePlayback.startMs;
      if (elapsed >= secretaryDanceDurationMs) {
        stopSecretaryDance();
      } else {
        const st = secretaryCelebrateStateAt(elapsed, secretaryCelebrateSteps);
        if (st.kind !== 'done') {
          const frameKey = st.kind === 'jump' ? 'jump' : st.url;
          if (frameKey !== danceDisplayFrame) {
            danceDisplayFrame = frameKey;
            if (st.url) applySecretarySpriteUrl(st.url);
          }
          dancePlayback.jumpOffset =
            st.kind === 'jump' ? secretaryCelebrateJumpOffsetAt(elapsed, secretaryCelebrateSteps) : null;
        }
      }
    } else if (
      !secretaryInLoungePose &&
      shouldTriggerIdleStandbyDance({
        status: tigerStatus,
        standbySinceMs,
        now,
        lastIdleDanceMs,
        dancing: !!divePlayback,
        reducedMotion
      })
    ) {
      lastIdleDanceMs = now;
      playSecretaryDance(now);
    }
    if (overlayActive && now >= overlayActive.until) {
      endSecretaryOverlay(now);
    } else if (
      !overlayActive &&
      !dancePlayback &&
      !reducedMotion &&
      statusBaseUrl === secretaryPack.typing &&
      now - lastTypingFlipMs >= SECRETARY_TYPING_FRAME_MS
    ) {
      lastTypingFlipMs = now;
      typingShowB = !typingShowB;
      refreshSecretaryDisplay();
    } else if (
      !overlayActive &&
      !dancePlayback &&
      !reducedMotion &&
      !secretaryInLoungePose &&
      isStandbyTigerStatus(tigerStatus) &&
      isSecretaryStandbyIdleUrl(statusBaseUrl, secretaryPack) &&
      lastIdleRotateMs != null &&
      now - lastIdleRotateMs >= SECRETARY_IDLE_ROTATE_MS
    ) {
      primeSecretaryStandbyIdleFramesIfNeeded();
      lastIdleRotateMs = now;
      statusBaseUrl = pickNextStandbyIdleUrl(statusBaseUrl, Math.floor(Math.random() * 1e6), secretaryPack);
      refreshPoseAnimMode();
      refreshSecretaryDisplay();
    }
    const elapsed = (now - t0) / 1000;
    if (
      !floorAquariumState &&
      shouldLazyBuildFloorAquarium(camera.position.y, pitchRadians)
    ) {
      ensureFloorAquarium();
    }
    if (floorAquariumState) {
      tickFloorAquarium(floorAquariumState, elapsed, reducedMotion);
    }
    waterMat.opacity = privateTeamBathWaterSurfaceOpacity(pitchRadians);
    const breath = Math.sin(elapsed * 1.65) * 0.014;
    const typeNudge = Math.sin(elapsed * 7.2) * 0.008;
    const lean = Math.sin(elapsed * 7.2 + 0.4) * 0.018;
    if (secretarySprite) {
      let extraY = 0;
      let leanZ = 0;
      if (!reducedMotion) {
        if (dancePlayback && dancePlayback.jumpOffset != null) {
          extraY = dancePlayback.jumpOffset;
        } else {
          extraY = breath;
          if (spriteAnimMode === 'working') {
            extraY += typeNudge;
            leanZ = lean;
          } else if (spriteAnimMode === 'sleep') {
            extraY = breath * 0.45;
          }
        }
      }
      secretarySprite.position.y = spriteBaseY + extraY;
      secretarySprite.rotation.z = leanZ;
      secretarySprite.lookAt(camera.position);
      if (bathLegsGroup && !secretaryInLoungePose) {
        syncSecretaryBathLegs(secretaryRoot, secretarySprite, SECRETARY_SPRITE_HEIGHT);
      }
    }

    if (divePlayback) tickSecretaryDive(now, frameDt);

    const bubbleFloatBase = (() => {
      if (!secretaryInLoungePose) return bubbleFloatMin;
      const y = secretarySofaPlacementForOutfit(secretaryOutfitId).bubble.y;
      return y == null ? bubbleFloatMin : y;
    })();
    if (reducedMotion) {
      bubble.position.y = bubbleFloatBase + bubbleFloatSpan / 2;
      bubbleMat.opacity = 0.92;
    } else {
      const bubblePhase = (Math.sin(elapsed * 2.2) + 1) / 2;
      bubble.position.y = bubbleFloatBase + bubblePhase * bubbleFloatSpan;
      bubbleMat.opacity = 0.82 + bubblePhase * 0.18;
    }

    const pulse = (Math.sin(elapsed * 3) + 1) / 2;
    for (let mi = 0; mi < monitors.length; mi++) {
      const mon = monitors[mi];
      mon.painter.tickRedraw(now, reducedMotion);
      const base = mon.animBase;
      if (reducedMotion) {
        mon.group.position.set(base.x, base.y, base.z);
        mon.group.rotation.z = 0;
      } else {
        const seed = mon.floatSeed;
        const floatY = Math.sin(elapsed * 0.92 + seed) * 0.016;
        const swayX = Math.sin(elapsed * 0.68 + seed * 1.17) * 0.01;
        mon.group.position.set(base.x + swayX, base.y + floatY, base.z);
        mon.group.lookAt(monitorLook.x, monitorLook.y, monitorLook.z);
        mon.group.rotateZ(Math.sin(elapsed * 0.48 + seed) * 0.032);
      }
      const hi = monitorHighlightActive(now);
      mon.screenGlow.intensity = (hi ? 0.72 : 0.22) + (reducedMotion ? 0 : pulse * (hi ? 0.28 : 0.12));
      if (!monitorHovered && now >= monitorHighlightUntil) {
        setMonitorPanelHighlight(false);
      } else if (hi) {
        setMonitorPanelHighlight(true);
      }
    }

    if (reducedMotion) {
      for (let si = 0; si < steamPuffs.length; si++) {
        steamPuffs[si].material.opacity = 0;
      }
      rippleMat.opacity = 0.16;
      causticsMat.opacity = 0.28;
      tubFloorCaustics.material.opacity = 0.2;
      for (let mi = 0; mi < windowSillMugSteamPuffs.length; mi++) {
        windowSillMugSteamPuffs[mi].material.opacity = 0.045 + mi * 0.018;
        windowSillMugSteamPuffs[mi].position.y = mi * 0.032 + 0.018;
      }
    } else {
      for (let si = 0; si < steamPuffs.length; si++) {
        const steamPhase = (Math.sin(elapsed * 1.4 + si * 0.7) + 1) / 2;
        steamPuffs[si].material.opacity = 0.04 + steamPhase * 0.06;
        steamPuffs[si].position.y = si * 0.045 + steamPhase * 0.025;
      }
      for (let mi = 0; mi < windowSillMugSteamPuffs.length; mi++) {
        const mugPhase = (Math.sin(elapsed * 0.85 + mi * 1.1) + 1) / 2;
        windowSillMugSteamPuffs[mi].material.opacity = 0.03 + mugPhase * 0.07;
        windowSillMugSteamPuffs[mi].position.y = mi * 0.028 + mugPhase * 0.055;
      }
      waterRippleTex.offset.x = (elapsed * 0.03) % 1;
      waterRippleTex.offset.y = (elapsed * 0.045) % 1;
      rippleMat.opacity = 0.2 + ((Math.sin(elapsed * 1.1) + 1) / 2) * 0.12;
      const causticsRate = coarsePointer || narrowWin ? 0.012 : 0.028;
      causticsTex.offset.x = (elapsed * causticsRate) % 1;
      causticsTex.offset.y = (elapsed * causticsRate * 0.82) % 1;
      causticsMat.opacity = 0.38 + ((Math.sin(elapsed * 0.95) + 1) / 2) * 0.14;
      tubFloorCaustics.material.opacity = 0.28 + ((Math.sin(elapsed * 1.25) + 1) / 2) * 0.16;
    }

    const candleLowMotion = coarsePointer || narrowWin;
    for (let ci = 0; ci < romanceCandles.length; ci++) {
      const c = romanceCandles[ci];
      const flick = privateTeamCandleFlickerMultiplier(elapsed + ci * 0.37, reducedMotion, candleLowMotion);
      c.glow.intensity = c.baseIntensity * candlePeriodMul * flick;
      c.flameMat.opacity = reducedMotion ? 0.75 : 0.82 + (flick - 0.76) * 0.35;
    }

    if (lampPointBase > 0) {
      // 脈動只改檯燈光暈，不改點光／聚光強度，避免左牆壁畫整片跟著亮暗。
      lampHaloMat.opacity =
        lampHaloBase * (reducedMotion ? 1 : 0.88 + ((Math.sin(elapsed * 3.6 + 0.8) + 1) / 2) * 0.12);
    }

    if (windowPreviewMode === 'auto' && now - lastAutoPeriodCheckMs >= 60000) {
      lastAutoPeriodCheckMs = now;
      const autoPeriod = privateTeamWindowPeriodFromTaipeiDate(sceneNow());
      if (autoPeriod !== windowVistaPeriod) {
        applyWindowScenePeriod(autoPeriod);
      }
    }

    if (privateTeamWindowAmbientMotionEnabled(reducedMotion)) {
      streetTrafficTex.offset.x = (elapsed * PRIVATE_TEAM_WINDOW_TRAFFIC_DRIFT_U_PER_SEC) % 1;
      riverShimmerTex.offset.x = 0;
      const riverBase = windowVistaRiver.userData.riverBaseOpacity;
      if (Number.isFinite(riverBase)) {
        windowVistaRiver.material.opacity = riverBase * privateTeamWindowRiverShimmerMul(elapsed, reducedMotion);
      }
      towerBeacon.paint(elapsed);
      towerBeacon.tex.needsUpdate = true;
      const beaconOp = privateTeamWindowTowerBeaconOpacity(elapsed, reducedMotion);
      windowVistaBeacon.material.opacity =
        windowVistaPeriod === 'day' ? 0 : beaconOp * (windowVistaPeriod === 'sunset' ? 0.62 : 0.82);
      if (windowVistaPeriod === 'night' || windowVistaPeriod === 'sunset') {
        vistaFlickerAccumMs += frameDt;
        if (vistaFlickerAccumMs >= 200) {
          vistaFlickerAccumMs = 0;
          stepSkylineFlickerLights(skylineFlicker);
          skylineFlicker.tex.needsUpdate = true;
        }
        vistaAirplane.paint(elapsed);
        vistaAirplane.tex.needsUpdate = true;
        const airOp = privateTeamWindowAirplaneBeaconOpacity(elapsed, reducedMotion);
        windowVistaAirBeacon.material.opacity = airOp * (windowVistaPeriod === 'sunset' ? 0.55 : 0.78);
      }
      if (windowVistaPeriod === 'day') {
        dayCloudTex.offset.x = (elapsed * PRIVATE_TEAM_WINDOW_CLOUD_DRIFT_U_PER_SEC) % 1;
        dayCloudTex.needsUpdate = true;
      }
    } else {
      streetTrafficTex.offset.x = 0;
      riverShimmerTex.offset.x = 0;
      const riverBaseStatic = windowVistaRiver.userData.riverBaseOpacity;
      if (Number.isFinite(riverBaseStatic)) {
        windowVistaRiver.material.opacity = riverBaseStatic;
      }
      towerBeacon.paint(null);
      towerBeacon.tex.needsUpdate = true;
      windowVistaBeacon.material.opacity = windowVistaPeriod === 'night' ? 0.72 : 0;
      vistaFlickerAccumMs = 0;
      if (windowVistaPeriod === 'night' || windowVistaPeriod === 'sunset') {
        vistaAirplane.paint(null);
        vistaAirplane.tex.needsUpdate = true;
        windowVistaAirBeacon.material.opacity = 0.62;
      }
      if (windowVistaPeriod === 'day') {
        dayCloudTex.offset.x = 0;
      }
    }

    if (
      !reducedMotion &&
      (Math.abs(yawMomentumVel) > 1e-6 || Math.abs(pitchMomentumVel) > 1e-6)
    ) {
      const vp = sceneViewportSize();
      const yawMotion = privateTeamYawMomentumTick(
        yawRadians,
        yawMomentumVel,
        frameDt,
        vp.w,
        vp.h
      );
      yawRadians = yawMotion.yaw;
      yawMomentumVel = yawMotion.vel;
      const pitchMotion = privateTeamPitchMomentumTick(
        pitchRadians,
        pitchMomentumVel,
        frameDt,
        vp.h
      );
      pitchRadians = pitchMotion.pitch;
      pitchMomentumVel = pitchMotion.vel;
      applyCameraView();
    }

    syncWindowVistaParallax();

    tickVinylSpin(
      vinylDisc,
      vinylNotes,
      officeMusic.isPlaying(),
      reducedMotion,
      elapsed,
      frameDt * 0.001,
      vinylArm,
      vinylHint
    );

    bubble.lookAt(camera.position);
    lampHalo.lookAt(camera.position);

    renderer.render(scene, camera);
    lastRenderMs = now;
  }

  resize();
  win.addEventListener('resize', resize);
  if (typeof ResizeObserver !== 'undefined' && canvas.parentElement) {
    const ro = new ResizeObserver(resize);
    ro.observe(canvas.parentElement);
  }
  raf = win.requestAnimationFrame(tick);

  return {
    resize,
    setZoom(factor) {
      applyZoom(factor);
      return zoomFactor;
    },
    getZoom() {
      return zoomFactor;
    },
    projectPickRoleToClient,
    setBubbleText(text) {
      bubbleDrawer.draw(text);
    },
    setReducedMotion(next) {
      reducedMotion = !!next;
      typingShowB = false;
      if (reducedMotion && dancePlayback) stopSecretaryDance();
      else refreshSecretaryDisplay();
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
      return !!divePlayback;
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
    setSceneInputEnabled(next) {
      sceneInputEnabled = !!next;
    },
    setSceneAnimationPaused(next) {
      animationPaused = !!next;
    },
    destroy() {
      running = false;
      officeMusic.dispose();
      win.cancelAnimationFrame(raf);
      if (doc && typeof doc.removeEventListener === 'function') {
        doc.removeEventListener('visibilitychange', onVisibilityChange);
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