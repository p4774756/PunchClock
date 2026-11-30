import { SECRETARY_IDLE_ROTATE_MS, SECRETARY_TYPING_FRAME_MS, SECRETARY_SPRITE_HEIGHT, secretaryCelebrateStateAt, secretaryCelebrateJumpOffsetAt, shouldTriggerIdleStandbyDance, pickNextStandbyIdleUrl, isSecretaryStandbyIdleUrl, isStandbyTigerStatus, secretaryBubbleAnchorFromHead } from './private-team-scene-secretary.js';
import { effectiveOfficeFloor, floorBoundLabelVisible } from './private-team-scene-floor-labels.js';
import { privateTeamYawMomentumTick, privateTeamPitchMomentumTick, PRIVATE_TEAM_WINDOW_OVERLAY_FPS, privateTeamSceneIdlePhase, privateTeamSceneShouldRender, privateTeamWindowOverlayDue } from './private-team-scene-controls.js';
import { privateTeamCandleFlickerMultiplier, privateTeamWindowPeriodFromTaipeiDate, stepSkylineFlickerLights, PRIVATE_TEAM_WINDOW_CLOUD_DRIFT_U_PER_SEC, PRIVATE_TEAM_WINDOW_TRAFFIC_DRIFT_U_PER_SEC, privateTeamWindowRiverShimmerMul, privateTeamWindowAmbientMotionEnabled, privateTeamWindowTowerBeaconOpacity, privateTeamWindowAirplaneBeaconOpacity } from './private-team-scene-window.js';
import { tickVinylSpin, secretarySofaPlacementForOutfit } from './private-team-scene-lounge.js';
import { tickJournalBoard } from './private-team-scene-room.js';
import { shouldLazyBuildFloorAquarium, tickFloorAquarium, syncSecretaryBathLegs, privateTeamBathWaterSurfaceOpacity } from './private-team-scene-aquarium.js';
import { syncSecretaryDeskLegs } from './private-team-scene-desk-legs.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildTick(ctx) {
  const {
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
  } = ctx;
  const bubbleHeadWorld = bubble.position.clone();


  function tick(now) {
    if (!sceneState.running) return;
    if (sceneState.pageHidden) {
      if (sceneState.raf && typeof win.cancelAnimationFrame === 'function') {
        win.cancelAnimationFrame(sceneState.raf);
      }
      sceneState.raf = 0;
      return;
    }
    sceneState.raf = win.requestAnimationFrame(tick);
    if (sceneState.animationPaused && !sceneState.renderOnChange) return;
    const idleMs = now - (Number(sceneState.lastInputMs) || sceneState.t0 || now);
    const phase = sceneState.renderOnChange ? 'hold' : privateTeamSceneIdlePhase(idleMs);
    const mustShow = !!(
      sceneState.dancePlayback ||
      sceneState.divePlayback ||
      (sceneState.floor2 && typeof sceneState.floor2.isMoving === 'function' && sceneState.floor2.isMoving()) ||
      (officeMusic && typeof officeMusic.isPlaying === 'function' && officeMusic.isPlaying()) ||
      Math.abs(sceneState.yawMomentumVel) > 1e-6 ||
      Math.abs(sceneState.pitchMomentumVel) > 1e-6
    );
    const dirty = !!sceneState.renderDirty;
    if (
      !privateTeamSceneShouldRender({
        phase,
        mustShow,
        dirty,
        lastRenderMs: sceneState.lastRenderMs,
        now
      })
    ) {
      return;
    }
    sceneState.renderDirty = false;
    const frameDt = sceneState.lastFrameMs ? now - sceneState.lastFrameMs : 0;
    sceneState.lastFrameMs = now;
    if (sceneState.dancePlayback) {
      const elapsed = now - sceneState.dancePlayback.startMs;
      if (elapsed >= sceneState.secretaryDanceDurationMs) {
        stopSecretaryDance();
      } else {
        const st = secretaryCelebrateStateAt(elapsed, sceneState.secretaryCelebrateSteps);
        if (st.kind !== 'done') {
          const frameKey = st.kind === 'jump' ? 'jump' : st.url;
          if (frameKey !== sceneState.danceDisplayFrame) {
            sceneState.danceDisplayFrame = frameKey;
            if (st.url) applySecretarySpriteUrl(st.url);
          }
          sceneState.dancePlayback.jumpOffset =
            st.kind === 'jump' ? secretaryCelebrateJumpOffsetAt(elapsed, sceneState.secretaryCelebrateSteps) : null;
        }
      }
    } else if (
      !sceneState.secretaryInLoungePose &&
      shouldTriggerIdleStandbyDance({
        status: sceneState.tigerStatus,
        standbySinceMs: sceneState.standbySinceMs,
        now,
        lastIdleDanceMs: sceneState.lastIdleDanceMs,
        dancing: !!sceneState.divePlayback,
        reducedMotion: sceneState.reducedMotion
      })
    ) {
      sceneState.lastIdleDanceMs = now;
      playSecretaryDance(now);
    }
    if (sceneState.overlayActive && now >= sceneState.overlayActive.until) {
      endSecretaryOverlay(now);
    } else if (
      !sceneState.overlayActive &&
      !sceneState.dancePlayback &&
      !sceneState.reducedMotion &&
      sceneState.statusBaseUrl === sceneState.secretaryPack.typing &&
      now - sceneState.lastTypingFlipMs >= SECRETARY_TYPING_FRAME_MS
    ) {
      sceneState.lastTypingFlipMs = now;
      sceneState.typingShowB = !sceneState.typingShowB;
      refreshSecretaryDisplay();
    } else if (
      !sceneState.overlayActive &&
      !sceneState.dancePlayback &&
      !sceneState.reducedMotion &&
      !sceneState.secretaryInLoungePose &&
      isStandbyTigerStatus(sceneState.tigerStatus) &&
      isSecretaryStandbyIdleUrl(sceneState.statusBaseUrl, sceneState.secretaryPack) &&
      sceneState.lastIdleRotateMs != null &&
      now - sceneState.lastIdleRotateMs >= SECRETARY_IDLE_ROTATE_MS
    ) {
      primeSecretaryStandbyIdleFramesIfNeeded();
      sceneState.lastIdleRotateMs = now;
      sceneState.statusBaseUrl = pickNextStandbyIdleUrl(sceneState.statusBaseUrl, Math.floor(Math.random() * 1e6), sceneState.secretaryPack);
      refreshPoseAnimMode();
      refreshSecretaryDisplay();
    }
    const elapsed = (now - sceneState.t0) / 1000;
    if (
      !sceneState.floorAquariumState &&
      shouldLazyBuildFloorAquarium(camera.position.y, sceneState.pitchRadians)
    ) {
      ensureFloorAquarium();
    }
    if (sceneState.floorAquariumState) {
      tickFloorAquarium(sceneState.floorAquariumState, elapsed, sceneState.reducedMotion);
    }
    waterMat.opacity = privateTeamBathWaterSurfaceOpacity(sceneState.pitchRadians);
    const breath = Math.sin(elapsed * 1.65) * 0.014;
    const typeNudge = Math.sin(elapsed * 7.2) * 0.008;
    const lean = Math.sin(elapsed * 7.2 + 0.4) * 0.018;
    if (sceneState.secretarySprite) {
      let extraY = 0;
      let leanZ = 0;
      if (!sceneState.reducedMotion) {
        if (sceneState.dancePlayback && sceneState.dancePlayback.jumpOffset != null) {
          extraY = sceneState.dancePlayback.jumpOffset;
        } else {
          extraY = breath;
          if (sceneState.spriteAnimMode === 'working') {
            extraY += typeNudge;
            leanZ = lean;
          } else if (sceneState.spriteAnimMode === 'sleep') {
            extraY = breath * 0.45;
          }
        }
      }
      sceneState.secretarySprite.position.y = spriteBaseY + extraY;
      sceneState.secretarySprite.rotation.z = leanZ;
      sceneState.secretarySprite.lookAt(camera.position);
      if (bathLegsGroup && !sceneState.secretaryInLoungePose) {
        syncSecretaryBathLegs(secretaryRoot, sceneState.secretarySprite, SECRETARY_SPRITE_HEIGHT);
      }
      if (deskLegsMesh && deskLegsMesh.visible) {
        syncSecretaryDeskLegs(
          deskLegsMesh,
          sceneState.secretarySprite,
          SECRETARY_SPRITE_HEIGHT,
          sceneState.secretarySprite.position.y,
          camera.position
        );
      }
    }

    if (sceneState.divePlayback) tickSecretaryDive(now, frameDt);
    if (typeof sceneState.tickSwimCamera === 'function') sceneState.tickSwimCamera(frameDt);

    // OKI-233：泡泡跟著秘書貼圖走，固定在頭頂上方（沙發、浴缸、跳舞都一樣）。
    let bubbleFloatBase = null;
    const bubbleSprite = sceneState.secretarySprite;
    if (bubbleSprite && bubbleSprite.parent && bubble.visible) {
      secretaryRoot.updateMatrixWorld();
      const sx = bubbleSprite.position.x;
      const sz = bubbleSprite.position.z;
      bubbleHeadWorld.set(sx, spriteBaseY + SECRETARY_SPRITE_HEIGHT / 2, sz);
      secretaryRoot.localToWorld(bubbleHeadWorld);
      const anchor = secretaryBubbleAnchorFromHead(bubbleHeadWorld, camera.position, secretaryRoot.scale.y);
      bubble.position.x = anchor.x;
      bubble.position.z = anchor.z;
      bubbleFloatBase = anchor.y;
    }
    if (bubbleFloatBase == null) {
      if (!sceneState.secretaryInLoungePose) {
        bubbleFloatBase = bubbleFloatMin;
      } else {
        const y = secretarySofaPlacementForOutfit(sceneState.secretaryOutfitId).bubble.y;
        bubbleFloatBase = y == null ? bubbleFloatMin : y;
      }
    }
    if (sceneState.reducedMotion) {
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
      mon.painter.tickRedraw(now, sceneState.reducedMotion);
      const base = mon.animBase;
      if (sceneState.reducedMotion) {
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
      mon.screenGlow.intensity = (hi ? 0.72 : 0.22) + (sceneState.reducedMotion ? 0 : pulse * (hi ? 0.28 : 0.12));
      if (!sceneState.monitorHovered && now >= sceneState.monitorHighlightUntil) {
        setMonitorPanelHighlight(false);
      } else if (hi) {
        setMonitorPanelHighlight(true);
      }
    }

    if (sceneState.reducedMotion) {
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
      const flick = privateTeamCandleFlickerMultiplier(elapsed + ci * 0.37, sceneState.reducedMotion, candleLowMotion);
      c.glow.intensity = c.baseIntensity * sceneState.candlePeriodMul * flick;
      c.flameMat.opacity = sceneState.reducedMotion ? 0.75 : 0.82 + (flick - 0.76) * 0.35;
    }

    if (sceneState.lampPointBase > 0) {
      // 脈動只改檯燈光暈，不改點光／聚光強度，避免左牆壁畫整片跟著亮暗。
      lampHaloMat.opacity =
        sceneState.lampHaloBase * (sceneState.reducedMotion ? 1 : 0.88 + ((Math.sin(elapsed * 3.6 + 0.8) + 1) / 2) * 0.12);
    }

    if (sceneState.windowPreviewMode === 'auto' && now - sceneState.lastAutoPeriodCheckMs >= 60000) {
      sceneState.lastAutoPeriodCheckMs = now;
      const autoPeriod = privateTeamWindowPeriodFromTaipeiDate(sceneNow());
      if (autoPeriod !== sceneState.windowVistaPeriod) {
        applyWindowScenePeriod(autoPeriod);
      }
    }

    if (privateTeamWindowAmbientMotionEnabled(sceneState.reducedMotion)) {
      sceneState.vistaStaticPosted = false;
      streetTrafficTex.offset.x = (elapsed * PRIVATE_TEAM_WINDOW_TRAFFIC_DRIFT_U_PER_SEC) % 1;
      riverShimmerTex.offset.x = 0;
      const riverBase = windowVistaRiver.userData.riverBaseOpacity;
      if (Number.isFinite(riverBase)) {
        windowVistaRiver.material.opacity = riverBase * privateTeamWindowRiverShimmerMul(elapsed, sceneState.reducedMotion);
      }
      if (privateTeamWindowOverlayDue(sceneState.lastVistaOverlayMs, now, PRIVATE_TEAM_WINDOW_OVERLAY_FPS)) {
        sceneState.lastVistaOverlayMs = now;
        towerBeacon.paint(elapsed);
        towerBeacon.tex.needsUpdate = true;
        if (sceneState.windowVistaPeriod === 'night' || sceneState.windowVistaPeriod === 'sunset') {
          vistaAirplane.paint(elapsed);
          vistaAirplane.tex.needsUpdate = true;
        }
      }
      const beaconOp = privateTeamWindowTowerBeaconOpacity(elapsed, sceneState.reducedMotion);
      windowVistaBeacon.material.opacity =
        sceneState.windowVistaPeriod === 'day' ? 0 : beaconOp * (sceneState.windowVistaPeriod === 'sunset' ? 0.62 : 0.82);
      if (sceneState.windowVistaPeriod === 'night' || sceneState.windowVistaPeriod === 'sunset') {
        sceneState.vistaFlickerAccumMs += frameDt;
        if (sceneState.vistaFlickerAccumMs >= 200) {
          sceneState.vistaFlickerAccumMs = 0;
          stepSkylineFlickerLights(skylineFlicker);
          skylineFlicker.tex.needsUpdate = true;
        }
        const airOp = privateTeamWindowAirplaneBeaconOpacity(elapsed, sceneState.reducedMotion);
        windowVistaAirBeacon.material.opacity = airOp * (sceneState.windowVistaPeriod === 'sunset' ? 0.55 : 0.78);
      }
      if (sceneState.windowVistaPeriod === 'day') {
        // 只改 UV offset，不必把同一張雲重新上傳到 GPU。
        dayCloudTex.offset.x = (elapsed * PRIVATE_TEAM_WINDOW_CLOUD_DRIFT_U_PER_SEC) % 1;
      }
    } else if (!sceneState.vistaStaticPosted) {
      sceneState.vistaStaticPosted = true;
      streetTrafficTex.offset.x = 0;
      riverShimmerTex.offset.x = 0;
      const riverBaseStatic = windowVistaRiver.userData.riverBaseOpacity;
      if (Number.isFinite(riverBaseStatic)) {
        windowVistaRiver.material.opacity = riverBaseStatic;
      }
      towerBeacon.paint(null);
      towerBeacon.tex.needsUpdate = true;
      windowVistaBeacon.material.opacity = sceneState.windowVistaPeriod === 'night' ? 0.72 : 0;
      sceneState.vistaFlickerAccumMs = 0;
      if (sceneState.windowVistaPeriod === 'night' || sceneState.windowVistaPeriod === 'sunset') {
        vistaAirplane.paint(null);
        vistaAirplane.tex.needsUpdate = true;
        windowVistaAirBeacon.material.opacity = 0.62;
      }
      if (sceneState.windowVistaPeriod === 'day') {
        dayCloudTex.offset.x = 0;
      }
    }

    if (
      !sceneState.reducedMotion &&
      (Math.abs(sceneState.yawMomentumVel) > 1e-6 || Math.abs(sceneState.pitchMomentumVel) > 1e-6)
    ) {
      const vp = sceneViewportSize();
      const yawMotion = privateTeamYawMomentumTick(
        sceneState.yawRadians,
        sceneState.yawMomentumVel,
        frameDt,
        vp.w,
        vp.h
      );
      sceneState.yawRadians = yawMotion.yaw;
      sceneState.yawMomentumVel = yawMotion.vel;
      const pitchMotion = privateTeamPitchMomentumTick(
        sceneState.pitchRadians,
        sceneState.pitchMomentumVel,
        frameDt,
        vp.h
      );
      sceneState.pitchRadians = pitchMotion.pitch;
      sceneState.pitchMomentumVel = pitchMotion.vel;
      applyCameraView();
    }

    syncWindowVistaParallax();

    tickVinylSpin(
      vinylDisc,
      vinylNotes,
      officeMusic.isPlaying(),
      sceneState.reducedMotion,
      elapsed,
      frameDt * 0.001,
      vinylArm,
      vinylHint
    );

    tickJournalBoard(journalBoard, elapsed, sceneState.reducedMotion, now);
    const labelFloor = effectiveOfficeFloor(sceneState);
    if (okiStaff) okiStaff.tick(camera.position, elapsed, sceneState.reducedMotion, labelFloor);
    if (bubble) {
      const wanted = bubble.userData.wanted !== false;
      bubble.visible = wanted && floorBoundLabelVisible(1, labelFloor);
    }

    if (sceneState.officePortal && typeof sceneState.officePortal.tick === 'function') {
      sceneState.officePortal.tick(now, sceneState.reducedMotion);
    }
    if (sceneState.floor2) sceneState.floor2.tick(now, elapsed);

    bubble.lookAt(camera.position);
    lampHalo.lookAt(camera.position);

    renderer.render(scene, camera);
    sceneState.lastRenderMs = now;
  }

  return {
    tick
  };
}
