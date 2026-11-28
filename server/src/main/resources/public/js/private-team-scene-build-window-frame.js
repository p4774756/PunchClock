import * as THREE from './vendor/three.module.min.js';
import { box, cyl, COL } from './private-team-scene-room.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildWindowFrame(ctx) {
  const {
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
  } = ctx;


  function frameBar(w, h, x, y) {
    const m = box(w, h, 0.09, COL.frame);
    m.position.set(x, y, backZ + 0.06);
    m.userData.pickRole = 'windowVista';
    root.add(m);
    windowVistaClickables.push(m);
  }
  frameBar(0.11, winH, winLeft - 0.055, glassY);
  frameBar(0.11, winH, winRight + 0.055, glassY);
  frameBar(winW + 0.14, 0.1, 0, winBottom - 0.02);
  frameBar(winW + 0.14, 0.1, 0, winTop + 0.02);
  frameBar(0.09, winH, -paneW / 2 - 0.02, glassY);
  frameBar(0.09, winH, paneW / 2 + 0.02, glassY);
  frameBar(winW + 0.14, 0.05, 0, glassY);

  const sillZ = backZ + 0.13;
  const sillY = WINDOW_SILL_BASE_Y + 0.03;
  const windowSill = box(winW + 0.04, 0.06, 0.16, COL.frame);
  windowSill.position.set(0, sillY, sillZ);
  windowSill.name = 'windowSill';
  root.add(windowSill);

  const sillPlantX = -0.38;
  const sillPlantPot = cyl(0.045, 0.038, 0.055, 8, COL.pot);
  sillPlantPot.position.set(sillPlantX, sillY + 0.05, sillZ + 0.06);
  sillPlantPot.name = 'windowSillPlant';
  root.add(sillPlantPot);
  const sillLeafMat = new THREE.MeshLambertMaterial({ color: COL.plant });
  for (let pi = 0; pi < 4; pi++) {
    const leaf = new THREE.Mesh(new THREE.SphereGeometry(0.032, 5, 4), sillLeafMat);
    const pa = (pi / 4) * Math.PI * 2;
    leaf.position.set(
      sillPlantX + Math.cos(pa) * 0.038,
      sillY + 0.1 + (pi % 2) * 0.025,
      sillZ + 0.06 + Math.sin(pa) * 0.032
    );
    leaf.scale.set(0.9, 0.45, 0.8);
    root.add(leaf);
  }

  const sillMugX = 0.4;
  const windowSillMug = new THREE.Mesh(
    new THREE.CylinderGeometry(0.048, 0.04, 0.1, 10),
    new THREE.MeshLambertMaterial({ color: COL.mug })
  );
  windowSillMug.position.set(sillMugX, sillY + 0.07, sillZ + 0.07);
  windowSillMug.name = 'windowSillMug';
  root.add(windowSillMug);

  const windowSillMugSteamPuffs = [];
  const windowSillMugSteam = new THREE.Group();
  windowSillMugSteam.position.set(sillMugX, sillY + 0.13, sillZ + 0.08);
  windowSillMugSteam.name = 'windowSillMugSteam';
  for (let si = 0; si < 3; si++) {
    const puffMat = new THREE.MeshBasicMaterial({
      color: 0xf0f6ff,
      transparent: true,
      opacity: 0.06,
      depthWrite: false
    });
    const puff = new THREE.Mesh(new THREE.SphereGeometry(0.022 + si * 0.006, 5, 4), puffMat);
    puff.position.set((si - 1) * 0.028, si * 0.032, 0);
    windowSillMugSteam.add(puff);
    windowSillMugSteamPuffs.push(puff);
  }
  root.add(windowSillMugSteam);

  return {
    sillMugX,
    sillY,
    sillZ,
    windowSillMugSteamPuffs
  };
}
