import * as THREE from './vendor/three.module.min.js';
import { box, cyl, addRomanceCandle, lampGlowTexture, addMonitor, addJournalBoard, COL } from './private-team-scene-room.js';

/** OKI-233：留言板側轉角度（弧度）與離後牆距離。 */
export const JOURNAL_BOARD_YAW = 0.42;
export const JOURNAL_BOARD_WALL_OFFSET = 0.27;

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildDeskAndLamp(ctx) {
  const {
    RIM_TOP_Y,
    TRAY_TOP_Y,
    TUB_CX,
    TUB_CZ,
    backZ,
    lighting,
    root,
    sillY,
    sillZ
  } = ctx;

  const romanceCandles = [];
  romanceCandles.push(
    addRomanceCandle(root, -0.14, sillY + 0.1, sillZ + 0.1, 'windowSillCandle')
  );
  romanceCandles.push(
    addRomanceCandle(root, TUB_CX - 0.58, RIM_TOP_Y + 0.02, TUB_CZ + 0.34, 'bathtubEdgeCandle')
  );

  const monitorLook = new THREE.Vector3(0.02, 1.02, 0.72);
  const monitors = [addMonitor(root, monitorLook, -0.96, 0.94, 0.98, 0.02)];
  // OKI-233：留言板像左邊的電腦看板一樣側轉約 32 度，朝房間中央；左緣靠牆、右緣往前。
  const journalBoardZ = backZ + JOURNAL_BOARD_WALL_OFFSET;
  const journalBoard = addJournalBoard(
    root,
    0.92,
    1.34,
    journalBoardZ,
    new THREE.Vector3(0.92 - Math.sin(JOURNAL_BOARD_YAW) * 3, 1.34, journalBoardZ + Math.cos(JOURNAL_BOARD_YAW) * 3)
  );

  const lampGroup = new THREE.Group();
  lampGroup.position.set(0.78, TRAY_TOP_Y + 0.016, 0.36);
  lampGroup.rotation.y = 1.35;
  const lampBase = cyl(0.07, 0.095, 0.045, 12, COL.lampBase);
  lampBase.position.y = 0.022;
  lampGroup.add(lampBase);
  const lampStem = cyl(0.016, 0.016, 0.1, 8, COL.lampMetal);
  lampStem.position.y = 0.09;
  lampGroup.add(lampStem);
  const lampArm = box(0.22, 0.028, 0.028, COL.lampMetal);
  lampArm.position.set(0.07, 0.16, 0);
  lampArm.rotation.z = -0.22;
  lampGroup.add(lampArm);
  const lampShadeMat = new THREE.MeshLambertMaterial({
    color: COL.lampShade,
    emissive: 0xffb060,
    emissiveIntensity: lighting.shadeEmissive
  });
  const lampShade = new THREE.Mesh(
    new THREE.CylinderGeometry(0.05, 0.085, 0.075, 12),
    lampShadeMat
  );
  lampShade.position.set(0.16, 0.19, 0);
  lampGroup.add(lampShade);
  const lampBulbMat = new THREE.MeshBasicMaterial({
    color: 0xfff2d8,
    transparent: true,
    opacity: lighting.bulbOpacity,
    depthWrite: false
  });
  const lampBulb = new THREE.Mesh(new THREE.SphereGeometry(0.028, 10, 10), lampBulbMat);
  lampBulb.position.set(0.16, 0.142, 0);
  lampGroup.add(lampBulb);
  const lampHaloMat = new THREE.MeshBasicMaterial({
    map: lampGlowTexture(),
    transparent: true,
    opacity: lighting.haloOpacity,
    depthWrite: false,
    blending: THREE.AdditiveBlending
  });
  const lampHalo = new THREE.Mesh(new THREE.PlaneGeometry(0.36, 0.36), lampHaloMat);
  lampHalo.position.set(0.16, 0.18, 0.02);
  lampGroup.add(lampHalo);
  root.add(lampGroup);

  const lampLightLocal = new THREE.Vector3(0.16, 0.17, 0);
  const lampPoint = new THREE.PointLight(0xffc888, lighting.point, lighting.pointDistance, 1.65);
  lampPoint.position.copy(lampLightLocal);
  lampGroup.add(lampPoint);
  const lampSpot = new THREE.SpotLight(
    0xffc888,
    lighting.spot,
    lighting.spotDistance,
    Math.PI / 2.55,
    lighting.spotPenumbra,
    lighting.spotDecay
  );
  lampSpot.position.copy(lampLightLocal);
  const lampTarget = new THREE.Object3D();
  lampGroup.add(lampTarget);
  lampGroup.updateMatrixWorld(true);
  lampTarget.position.copy(lampGroup.worldToLocal(new THREE.Vector3(0.2, 0.52, 0.35)));
  lampSpot.target = lampTarget;
  lampGroup.add(lampSpot);

  return {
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
  };
}
