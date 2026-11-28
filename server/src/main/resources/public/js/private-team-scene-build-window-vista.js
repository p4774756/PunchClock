import * as THREE from './vendor/three.module.min.js';
import { ensureWindowVistaTexture, makeWindowTowerBeaconOverlayTexture, makeWindowVistaAirplaneOverlayTexture, makeSkylineFlickerLightsTexture, makeDayVistaCloudLayerTexture, makeWindowVistaTrafficOverlayTexture, makeWindowRiverShimmerTexture, PRIVATE_TEAM_WINDOW_SKY_Z, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX, PRIVATE_TEAM_WINDOW_RIVER_OPACITY } from './private-team-scene-window.js';
import { WALL_THICK } from './private-team-scene-room.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildWindowVista(ctx) {
  const {
    backZ,
    root,
    texLoader,
    trackVistaParallax,
    vistaCenterY,
    winBottom,
    winH,
    winW,
    windowVistaPeriod
  } = ctx;

  const vistaTex = {};
  ensureWindowVistaTexture(texLoader, vistaTex, windowVistaPeriod);

  const windowVistaMat = new THREE.MeshBasicMaterial({ map: vistaTex[windowVistaPeriod] });
  const windowSky = new THREE.Mesh(new THREE.PlaneGeometry(winW + 0.02, winH + 0.02), windowVistaMat);
  const windowSkyY = vistaCenterY;
  const windowSkyZ = backZ - WALL_THICK - PRIVATE_TEAM_WINDOW_SKY_Z;
  windowSky.position.set(0, windowSkyY, windowSkyZ);
  windowSky.name = 'windowVista';
  root.add(windowSky);
  trackVistaParallax(windowSky, 0, windowSkyY, windowSkyZ, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX.sky);

  const towerBeacon = makeWindowTowerBeaconOverlayTexture();
  const windowVistaBeacon = new THREE.Mesh(
    new THREE.PlaneGeometry(winW + 0.02, winH + 0.02),
    new THREE.MeshBasicMaterial({
      map: towerBeacon.tex,
      transparent: true,
      depthWrite: false,
      opacity: 0.82,
      blending: THREE.AdditiveBlending
    })
  );
  const beaconZ = windowSkyZ + 0.008;
  windowVistaBeacon.position.set(0, windowSkyY, beaconZ);
  windowVistaBeacon.name = 'windowVistaBeacon';
  root.add(windowVistaBeacon);
  trackVistaParallax(windowVistaBeacon, 0, windowSkyY, beaconZ, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX.flicker);

  const skylineFlicker = makeSkylineFlickerLightsTexture();
  const windowVistaFlicker = new THREE.Mesh(
    new THREE.PlaneGeometry(winW + 0.02, winH + 0.02),
    new THREE.MeshBasicMaterial({
      map: skylineFlicker.tex,
      transparent: true,
      depthWrite: false,
      opacity: 0.76,
      blending: THREE.AdditiveBlending
    })
  );
  windowVistaFlicker.position.set(0, windowSkyY, beaconZ + 0.002);
  windowVistaFlicker.name = 'windowVistaFlicker';
  root.add(windowVistaFlicker);
  trackVistaParallax(windowVistaFlicker, 0, windowSkyY, beaconZ + 0.002, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX.mid);

  const vistaAirplane = makeWindowVistaAirplaneOverlayTexture();
  const windowVistaAirBeacon = new THREE.Mesh(
    new THREE.PlaneGeometry(winW + 0.02, winH + 0.02),
    new THREE.MeshBasicMaterial({
      map: vistaAirplane.tex,
      transparent: true,
      depthWrite: false,
      opacity: 0.78,
      blending: THREE.AdditiveBlending
    })
  );
  windowVistaAirBeacon.position.set(0, windowSkyY, beaconZ + 0.004);
  windowVistaAirBeacon.name = 'windowVistaAirBeacon';
  root.add(windowVistaAirBeacon);
  trackVistaParallax(windowVistaAirBeacon, 0, windowSkyY, beaconZ + 0.004, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX.far);

  const dayCloudTex = makeDayVistaCloudLayerTexture();
  const cloudZ = beaconZ + 0.01;
  const cloudPlaneH = winH * 0.48;
  const cloudY = winBottom + winH - cloudPlaneH * 0.52;
  const windowVistaClouds = new THREE.Mesh(
    new THREE.PlaneGeometry(winW + 0.08, cloudPlaneH),
    new THREE.MeshBasicMaterial({
      map: dayCloudTex,
      transparent: true,
      depthWrite: false,
      opacity: 0.42,
      blending: THREE.NormalBlending
    })
  );
  windowVistaClouds.position.set(0, cloudY, cloudZ);
  windowVistaClouds.name = 'windowVistaClouds';
  root.add(windowVistaClouds);
  trackVistaParallax(windowVistaClouds, 0, cloudY, cloudZ, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX.clouds);


  const streetTrafficTex = makeWindowVistaTrafficOverlayTexture();
  const windowStreetTraffic = new THREE.Mesh(
    new THREE.PlaneGeometry(winW + 0.02, winH * 0.22),
    new THREE.MeshBasicMaterial({
      map: streetTrafficTex,
      transparent: true,
      depthWrite: false,
      opacity: 0.42,
      blending: THREE.AdditiveBlending
    })
  );
  const trafficY = winBottom + winH * 0.24;
  const trafficZ = beaconZ + 0.006;
  windowStreetTraffic.position.set(0, trafficY, trafficZ);
  windowStreetTraffic.name = 'windowStreetTraffic';
  root.add(windowStreetTraffic);
  trackVistaParallax(windowStreetTraffic, 0, trafficY, trafficZ, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX.near);

  const riverShimmerTex = makeWindowRiverShimmerTexture();
  const windowVistaRiver = new THREE.Mesh(
    new THREE.PlaneGeometry(winW + 0.02, winH * 0.14),
    new THREE.MeshBasicMaterial({
      map: riverShimmerTex,
      transparent: true,
      depthWrite: false,
      opacity: PRIVATE_TEAM_WINDOW_RIVER_OPACITY.night,
      blending: THREE.AdditiveBlending
    })
  );
  windowVistaRiver.userData.riverBaseOpacity = PRIVATE_TEAM_WINDOW_RIVER_OPACITY.night;
  const riverY = winBottom + winH * 0.06;
  const riverZ = trafficZ + 0.004;
  windowVistaRiver.position.set(0, riverY, riverZ);
  windowVistaRiver.name = 'windowVistaRiver';
  root.add(windowVistaRiver);
  trackVistaParallax(windowVistaRiver, 0, riverY, riverZ, PRIVATE_TEAM_WINDOW_SKYLINE_PARALLAX.mid);

  const glassY = winBottom + winH / 2;
  const glassMat = new THREE.MeshLambertMaterial({
    color: 0x6e88c8,
    emissive: 0x243878,
    emissiveIntensity: 0.42,
    transparent: true,
    opacity: 0.11,
    depthWrite: false
  });
  const paneW = (winW - 0.12) / 3;
  const glassZ = backZ + 0.02;
  const windowVistaClickables = [];
  [-paneW - 0.04, 0, paneW + 0.04].forEach((px) => {
    const glass = new THREE.Mesh(new THREE.BoxGeometry(paneW, winH - 0.08, 0.02), glassMat);
    glass.position.set(px, glassY, glassZ);
    glass.name = 'windowGlass';
    glass.userData.pickRole = 'windowVista';
    root.add(glass);
    windowVistaClickables.push(glass);
  });

  return {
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
  };
}
