import * as THREE from './vendor/three.module.min.js';
import { makeWindowMoonlightFloorTexture, makeWindowMoonlightWallTexture } from './private-team-scene-window.js';
import { FLOOR_HALF } from './private-team-scene-room.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildMoonlight(ctx) {
  const {
    backZ,
    root,
    winBottom,
    winRight,
    winW
  } = ctx;


  const moonTex = makeWindowMoonlightFloorTexture();
  moonTex.repeat.set(1.1, 1);
  const moonFloorMat = new THREE.MeshBasicMaterial({
    map: moonTex,
    transparent: true,
    opacity: 0.36,
    depthWrite: false,
    blending: THREE.AdditiveBlending
  });
  const windowMoonlight = new THREE.Mesh(new THREE.PlaneGeometry(2.28, 0.9), moonFloorMat);
  windowMoonlight.rotation.x = -Math.PI / 2;
  windowMoonlight.rotation.z = 0.34;
  windowMoonlight.position.set(0.28, 0.056, -0.98);
  windowMoonlight.name = 'windowMoonlight';
  root.add(windowMoonlight);
  const moonWallTex = makeWindowMoonlightWallTexture();
  const moonWallMat = new THREE.MeshBasicMaterial({
    map: moonWallTex,
    transparent: true,
    opacity: 0.52,
    depthWrite: false,
    blending: THREE.AdditiveBlending
  });
  // 貼在窗下牆帶，不要蓋到窗洞（舊版中心在 winBottom+0.22，大半落在窗玻璃上所以幾乎看不見）。
  const windowMoonlightWall = new THREE.Mesh(new THREE.PlaneGeometry(winW + 0.2, winBottom + 0.04), moonWallMat);
  windowMoonlightWall.position.set(0, winBottom / 2 + 0.01, backZ + 0.012);
  windowMoonlightWall.name = 'windowMoonlightWall';
  // 落地窗下方已無窗下牆帶，這片貼牆月光會懸在玻璃上：隱藏。
  windowMoonlightWall.visible = false;
  root.add(windowMoonlightWall);
  const flankW = FLOOR_HALF - winRight;
  const flankXOff = (winRight + FLOOR_HALF) / 2;
  const flankH = 1.55;
  const flankY = 0.92;
  const flankZ = backZ + 0.012;
  const flankMat = moonWallMat.clone();
  flankMat.opacity = 0.16;
  const windowMoonlightWallRight = new THREE.Mesh(new THREE.PlaneGeometry(flankW, flankH), flankMat);
  windowMoonlightWallRight.position.set(flankXOff, flankY, flankZ);
  windowMoonlightWallRight.name = 'windowMoonlightWallRight';
  root.add(windowMoonlightWallRight);
  const windowMoonlightWallLeftFlank = new THREE.Mesh(new THREE.PlaneGeometry(flankW, flankH), flankMat.clone());
  windowMoonlightWallLeftFlank.position.set(-flankXOff, flankY, flankZ);
  windowMoonlightWallLeftFlank.name = 'windowMoonlightWallLeftFlank';
  root.add(windowMoonlightWallLeftFlank);

  return {
    moonFloorMat,
    moonWallMat,
    windowMoonlightWallLeftFlank,
    windowMoonlightWallRight
  };
}
