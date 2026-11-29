import { privateTeamSceneLighting, ensureWindowVistaTexture, privateTeamWindowPeriodFromTaipeiDate, privateTeamWindowPreviewToastLabel, PRIVATE_TEAM_WINDOW_RIVER_OPACITY } from './private-team-scene-window.js';
import { sofaLampSpillOpacity } from './private-team-scene-lounge.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildWindowPeriod(ctx) {
  const {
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
  } = ctx;


  function resolveVistaPeriod() {
    if (sceneState.windowPreviewMode === 'auto') {
      return privateTeamWindowPeriodFromTaipeiDate(sceneNow());
    }
    return sceneState.windowPreviewMode;
  }

  function showWindowVistaToast(mode) {
    const stage = canvas.parentElement;
    if (!stage) return;
    if (sceneState.vistaToastTimer) {
      win.clearTimeout(sceneState.vistaToastTimer);
      sceneState.vistaToastTimer = 0;
    }
    if (!sceneState.vistaToastEl) {
      sceneState.vistaToastEl = doc.createElement('div');
      sceneState.vistaToastEl.className = 'pt-window-vista-toast';
      sceneState.vistaToastEl.setAttribute('role', 'status');
      sceneState.vistaToastEl.setAttribute('aria-live', 'polite');
      stage.appendChild(sceneState.vistaToastEl);
    }
    sceneState.vistaToastEl.textContent = privateTeamWindowPreviewToastLabel(mode);
    sceneState.vistaToastEl.hidden = false;
    sceneState.vistaToastTimer = win.setTimeout(() => {
      if (sceneState.vistaToastEl) sceneState.vistaToastEl.hidden = true;
      sceneState.vistaToastTimer = 0;
    }, 1800);
  }

  function applyWindowScenePeriod(period) {
    const lt = privateTeamSceneLighting(period);
    sceneState.windowVistaPeriod = period;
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
    sceneState.lampPointBase = lt.point;
    sceneState.lampSpotBase = lt.spot;
    sceneState.lampHaloBase = lt.haloOpacity;
    lampShadeMat.emissiveIntensity = lt.shadeEmissive;
    lampBulbMat.opacity = lt.bulbOpacity;
    lampPoint.intensity = lt.point;
    lampSpot.intensity = lt.spot;
    lampHaloMat.opacity = lt.haloOpacity;
    sceneState.candlePeriodMul = lt.candleMul;
    windowVistaBeacon.visible = period === 'night' || period === 'sunset';
    windowVistaFlicker.visible = period === 'night' || period === 'sunset';
    windowVistaAirBeacon.visible = period === 'night' || period === 'sunset';
    windowVistaClouds.visible = period === 'day';
    windowVistaClouds.material.opacity = 0.4;
    const riverOp = PRIVATE_TEAM_WINDOW_RIVER_OPACITY[period] || PRIVATE_TEAM_WINDOW_RIVER_OPACITY.night;
    windowVistaRiver.userData.riverBaseOpacity = riverOp;
    windowVistaRiver.material.opacity = riverOp;
    windowStreetTraffic.material.opacity = period === 'day' ? 0.32 : 0.4;
    if (sceneState.galleryLighting && sceneState.galleryLighting.applyPeriod) {
      sceneState.galleryLighting.applyPeriod(lt);
    }
    // OKI-236：二樓牆面、窗外天空、夜燈跟著時段。
    if (sceneState.floor2) sceneState.floor2.applyPeriod(period);
    // OKI-233：落地燈往下灑的光跟時段走，晚上最明顯。
    const sofaLamp = root.getObjectByName('sofaFloorLamp');
    if (sofaLamp) {
      for (const name of ['sofaFloorLampCone', 'sofaFloorLampFloorPool', 'sofaFloorLampArmPool', 'sofaFloorLampPool']) {
        const o = sofaLamp.getObjectByName(name);
        if (o && o.material && o.userData.lampBaseOpacity != null) {
          o.material.opacity = sofaLampSpillOpacity(o.userData.lampBaseOpacity, lt.galleryMul);
        }
      }
    }
  }

  return {
    applyWindowScenePeriod,
    resolveVistaPeriod,
    showWindowVistaToast
  };
}
