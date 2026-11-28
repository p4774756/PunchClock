import * as THREE from './vendor/three.module.min.js';
import { FLOOR_SIZE, FLOOR_HALF, WALL_THICK } from './private-team-scene-room.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildWalls(ctx) {
  const {
    TUB_CX,
    backZTub,
    root,
    wallTex
  } = ctx;


  const wallMat = new THREE.MeshLambertMaterial({ map: wallTex, color: 0xd8e4f4 });
  const backZ = -FLOOR_HALF;
  const leftX = -FLOOR_HALF;
  const wallY = 1.22;
  const wallH = 2.44;

  function wallSlab(w, h, x, y, z, depthZ) {
    const dz = depthZ == null ? WALL_THICK : depthZ;
    const m = new THREE.Mesh(new THREE.BoxGeometry(w, h, dz), wallMat);
    m.position.set(x, y, z);
    root.add(m);
  }

  const winW = 2.55;
  // 落地窗：玻璃從地板（飾邊上緣）一路到接近天花板；窗台長凳維持原高度 WINDOW_SILL_BASE_Y。
  const WINDOW_SILL_BASE_Y = 0.38;
  const winBottom = 0.07;
  const winH = 2.3;
  const winTop = winBottom + winH;
  const winLeft = -winW / 2;
  const winRight = winW / 2;

  wallSlab(FLOOR_HALF - winRight, wallH, (winRight + FLOOR_HALF) / 2, wallY, backZ - WALL_THICK / 2);
  wallSlab(FLOOR_HALF + winLeft, wallH, (winLeft - FLOOR_HALF) / 2, wallY, backZ - WALL_THICK / 2);
  wallSlab(winW, wallH - winTop, 0, winTop + (wallH - winTop) / 2 - 0.02, backZ - WALL_THICK / 2);
  wallSlab(winW, winBottom, 0, winBottom / 2, backZ - WALL_THICK / 2);
  wallSlab(WALL_THICK, wallH, leftX + WALL_THICK / 2, wallY, 0, FLOOR_SIZE);

  const tubBackWarmWash = new THREE.Mesh(
    new THREE.PlaneGeometry(1.55, 0.42),
    new THREE.MeshBasicMaterial({
      color: 0xffc890,
      transparent: true,
      opacity: 0.22,
      depthWrite: false,
      blending: THREE.AdditiveBlending
    })
  );
  // 貼在浴缸後牆，不要放在天花板高度（常用機位會看成窗上橫條）。
  tubBackWarmWash.position.set(TUB_CX, 0.38, backZTub - WALL_THICK / 2 - 0.01);
  tubBackWarmWash.name = 'tubBackWarmWash';
  // 浴缸後面沒有牆，這片暖光牆洗會變成浮在半空的半透明灰片（秘書身後）：隱藏。
  tubBackWarmWash.visible = false;
  root.add(tubBackWarmWash);

  return {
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
  };
}
