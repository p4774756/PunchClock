import * as THREE from './vendor/three.module.min.js';
import { PRIVATE_TEAM_TRAY_SURFACE_Y, PRIVATE_TEAM_WATER_Y } from './private-team-scene-controls.js';
import { box, makeStoneTileTexture, makeWaterRippleTexture, makeBathtubCausticsTexture, extrudedRoundedPlate, extrudedRoundedPlateWithRectHole, extrudedRoundedRing, FLOOR_HALF, COL } from './private-team-scene-room.js';
import { makeMarbleFloorTexture } from './private-team-scene-lounge.js';
import { PRIVATE_TEAM_TUB_RIM_TOP_Y, PRIVATE_TEAM_TUB_PIT_FLOOR_Y, PRIVATE_TEAM_TUB_SHELL_BOTTOM_Y, PRIVATE_TEAM_BATH_WATER_SURFACE_OPACITY } from './private-team-scene-aquarium.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildTub(ctx) {
  const {
    deskTex,
    root
  } = ctx;


  const TUB_CX = 0;
  const TUB_CZ = 0.64;
  const TUB_HW = 0.84;
  const TUB_HD = 0.52;

  const marbleTex = makeMarbleFloorTexture(2.2, 2.2);
  const floorMat = new THREE.MeshStandardMaterial({
    map: marbleTex,
    color: 0xd6dae2,
    roughness: 0.46,
    metalness: 0.06,
    side: THREE.DoubleSide
  });
  const floor = extrudedRoundedPlateWithRectHole(
    FLOOR_HALF,
    FLOOR_HALF,
    TUB_CX,
    TUB_CZ,
    TUB_HW + 0.06,
    TUB_HD + 0.05,
    0.035,
    0.08,
    floorMat
  );
  floor.position.y = 0;
  floor.name = 'marbleFloor';
  root.add(floor);

  const TRAY_THICK = 0.036;
  const TRAY_TOP_Y = PRIVATE_TEAM_TRAY_SURFACE_Y;
  const trayZ = 0.12;
  const WATER_Y = PRIVATE_TEAM_WATER_Y;
  const RIM_TOP_Y = PRIVATE_TEAM_TUB_RIM_TOP_Y;
  const WALL_T = 0.05;
  const IN_HW = TUB_HW - WALL_T;
  const IN_HD = TUB_HD - WALL_T;
  const TUB_BASE_Y = PRIVATE_TEAM_TUB_SHELL_BOTTOM_Y;
  const outerH = RIM_TOP_Y - TUB_BASE_Y;
  const outerMidY = TUB_BASE_Y + outerH / 2;
  const tileTex = makeStoneTileTexture(8, 3);
  const tileSideTex = makeStoneTileTexture(8, 4);
  const glassSideMat = new THREE.MeshLambertMaterial({
    map: tileSideTex,
    color: 0xc0d8e4,
    transparent: true,
    // OKI-233：浴缸外殼往下延伸進水族箱那段也更透明，不擋魚。
    opacity: 0.16,
    depthWrite: false
  });
  const innerMat = new THREE.MeshLambertMaterial({ color: COL.tubInner });
  const rimMat = new THREE.MeshLambertMaterial({ map: tileTex, color: COL.tubRim });
  const waterYUniform = { value: WATER_Y };

  const tubFloor = box(IN_HW * 2 - 0.02, 0.03, IN_HD * 2 - 0.02, COL.tubInner);
  tubFloor.position.set(TUB_CX, PRIVATE_TEAM_TUB_PIT_FLOOR_Y, TUB_CZ);
  tubFloor.name = 'bathtubFloor';
  root.add(tubFloor);

  const frontZ = TUB_CZ + TUB_HD - WALL_T / 2;
  const backZTub = TUB_CZ - TUB_HD + WALL_T / 2;
  const tubFront = box(TUB_HW * 2, outerH, WALL_T, COL.tub);
  tubFront.material = glassSideMat.clone();
  tubFront.position.set(TUB_CX, outerMidY, frontZ);
  tubFront.name = 'bathtubFront';
  root.add(tubFront);
  const tubBack = box(TUB_HW * 2, outerH, WALL_T, COL.tub);
  tubBack.material = glassSideMat.clone();
  tubBack.position.set(TUB_CX, outerMidY, backZTub);
  tubBack.name = 'bathtubBack';
  root.add(tubBack);
  const tubLeft = box(WALL_T, outerH, TUB_HD * 2 - WALL_T * 2, COL.tub);
  tubLeft.material = glassSideMat.clone();
  tubLeft.position.set(TUB_CX - TUB_HW + WALL_T / 2, outerMidY, TUB_CZ);
  tubLeft.name = 'bathtubLeft';
  root.add(tubLeft);
  const tubRight = box(WALL_T, outerH, TUB_HD * 2 - WALL_T * 2, COL.tub);
  tubRight.material = glassSideMat.clone();
  tubRight.position.set(TUB_CX + TUB_HW - WALL_T / 2, outerMidY, TUB_CZ);
  tubRight.name = 'bathtubRight';
  root.add(tubRight);

  const rim = extrudedRoundedRing(TUB_HW + 0.03, TUB_HD + 0.03, IN_HW, IN_HD, 0.04, 0.06, rimMat);
  rim.position.set(TUB_CX, RIM_TOP_Y - 0.028, TUB_CZ);
  rim.name = 'bathtubRim';
  root.add(rim);
  const liningH = RIM_TOP_Y - PRIVATE_TEAM_TUB_PIT_FLOOR_Y;
  const liningY = PRIVATE_TEAM_TUB_PIT_FLOOR_Y + liningH / 2;
  const tubLinings = [];
  const liningT = 0.02;
  function addLining(name, w, h, d, x, y, z) {
    const mesh = box(w, h, d, COL.tubInner);
    mesh.position.set(x, y, z);
    mesh.name = name;
    root.add(mesh);
    tubLinings.push(mesh);
    return mesh;
  }
  addLining('bathtubInnerFront', IN_HW * 2, liningH, liningT, TUB_CX, liningY, TUB_CZ + IN_HD - liningT / 2);
  addLining('bathtubInnerBack', IN_HW * 2, liningH, liningT, TUB_CX, liningY, TUB_CZ - IN_HD + liningT / 2);
  addLining('bathtubInnerLeft', liningT, liningH, IN_HD * 2 - liningT * 2, TUB_CX - IN_HW + liningT / 2, liningY, TUB_CZ);
  addLining('bathtubInnerRight', liningT, liningH, IN_HD * 2 - liningT * 2, TUB_CX + IN_HW - liningT / 2, liningY, TUB_CZ);

  const waterMat = new THREE.MeshLambertMaterial({
    color: COL.water,
    transparent: true,
    opacity: PRIVATE_TEAM_BATH_WATER_SURFACE_OPACITY,
    depthWrite: false
  });
  const water = extrudedRoundedPlate(IN_HW - 0.02, IN_HD - 0.02, 0.012, 0.05, waterMat);
  water.position.set(TUB_CX, WATER_Y, TUB_CZ);
  water.name = 'bathtubWater';
  water.renderOrder = 1;
  root.add(water);
  const waterRippleTex = makeWaterRippleTexture();
  const rippleMat = new THREE.MeshBasicMaterial({
    map: waterRippleTex,
    color: COL.waterHi,
    transparent: true,
    opacity: 0.28,
    depthWrite: false
  });
  const waterRipple = extrudedRoundedPlate(IN_HW - 0.04, IN_HD - 0.04, 0.004, 0.05, rippleMat);
  waterRipple.position.set(TUB_CX, WATER_Y + 0.008, TUB_CZ);
  waterRipple.name = 'bathtubWaterHighlight';
  waterRipple.renderOrder = 1;
  root.add(waterRipple);

  const causticsTex = makeBathtubCausticsTexture();
  const causticsMat = new THREE.MeshBasicMaterial({
    map: causticsTex,
    color: 0xb0dcff,
    transparent: true,
    opacity: 0.44,
    depthWrite: false,
    blending: THREE.AdditiveBlending
  });
  const bathtubCaustics = new THREE.Mesh(new THREE.PlaneGeometry(1.42, 0.9), causticsMat);
  bathtubCaustics.rotation.x = -Math.PI / 2;
  bathtubCaustics.position.set(TUB_CX, 0.021, TUB_CZ + 0.52);
  bathtubCaustics.name = 'bathtubCaustics';
  root.add(bathtubCaustics);
  const tubFloorCaustics = new THREE.Mesh(new THREE.PlaneGeometry(0.55, 0.38), causticsMat.clone());
  tubFloorCaustics.rotation.x = -Math.PI / 2;
  tubFloorCaustics.position.set(TUB_CX, WATER_Y + 0.006, TUB_CZ);
  tubFloorCaustics.name = 'bathtubWaterCaustics';
  tubFloorCaustics.renderOrder = 2;
  root.add(tubFloorCaustics);

  const trayMat = new THREE.MeshLambertMaterial({ map: deskTex, color: COL.desk });
  const tray = extrudedRoundedPlate(0.54, 0.26, TRAY_THICK, 0.04, trayMat);
  tray.position.set(0, TRAY_TOP_Y - TRAY_THICK, trayZ);
  tray.name = 'keyboardTray';
  // 平貼在浴缸後緣、像一片浮在水面上的木板，腿又會穿過它（#913）：隱藏，鍵盤已畫在秘書立繪裡。
  tray.visible = false;
  root.add(tray);
  const steamPuffs = [];
  const steamGroup = new THREE.Group();
  steamGroup.position.set(-0.08, WATER_Y + 0.04, TUB_CZ + 0.22);
  steamGroup.name = 'tubSteam';
  for (let si = 0; si < 4; si++) {
    const puffMat = new THREE.MeshBasicMaterial({
      color: 0xf8fbff,
      transparent: true,
      opacity: 0.07,
      depthWrite: false
    });
    const puff = new THREE.Mesh(new THREE.SphereGeometry(0.035 + si * 0.008, 6, 5), puffMat);
    puff.position.set((si - 1.5) * 0.055, si * 0.045, 0);
    steamGroup.add(puff);
    steamPuffs.push(puff);
  }
  root.add(steamGroup);

  return {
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
  };
}
