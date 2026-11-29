import * as THREE from './vendor/three.module.min.js';
import { box, lampGlowTexture, FLOOR_SIZE, WALL_THICK, LEFT_WALL_POSTER_URLS, readLeftPosterIndexFromStorage } from './private-team-scene-room.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildLeftPoster(ctx) {
  const {
    leftX,
    moonWallMat,
    root,
    texLoader,
    wallH,
    wallY,
    win
  } = ctx;

  const LEFT_POSTER_MARGIN = 0.07;
  let LEFT_POSTER_W = FLOOR_SIZE * (1 - 2 * LEFT_POSTER_MARGIN);
  let LEFT_POSTER_H = (LEFT_POSTER_W * 9) / 16;
  const leftPosterWallMaxH = wallH * (1 - 2 * LEFT_POSTER_MARGIN);
  if (LEFT_POSTER_H > leftPosterWallMaxH) {
    LEFT_POSTER_H = leftPosterWallMaxH;
    LEFT_POSTER_W = (LEFT_POSTER_H * 16) / 9;
  }
  // 左牆畫縮小（原本幾乎佔滿整面牆）；吊燈、燈罩、光錐都由 W／H 推算，會跟著縮。
  const LEFT_POSTER_SCALE = 0.7;
  LEFT_POSTER_W *= LEFT_POSTER_SCALE;
  LEFT_POSTER_H *= LEFT_POSTER_SCALE;

  /* 左牆月光洗牆不要蓋住壁畫：半透明加法材質若與畫布重疊，透明排序一翻
     整幅畫就會整片亮暗閃。畫比洗牆還高時改成兩側窄條，中間完全讓給壁畫。 */
  const leftWallMat = moonWallMat.clone();
  leftWallMat.opacity = 0.34;
  const LEFT_MOON_WASH_W = FLOOR_SIZE - 0.14;
  const LEFT_MOON_WASH_H = 1.68;
  const LEFT_MOON_WASH_Y = 1.02;
  const LEFT_MOON_WASH_GAP = LEFT_POSTER_W + 0.04;
  const leftMoonWashSideW = Math.max(0, (LEFT_MOON_WASH_W - LEFT_MOON_WASH_GAP) / 2);
  if (leftMoonWashSideW > 0.01) {
    const leftMoonWashX = leftX + WALL_THICK + 0.006;
    const sideOff = (LEFT_MOON_WASH_GAP + leftMoonWashSideW) / 2;
    function addLeftMoonWashSide(name, localX) {
      const mesh = new THREE.Mesh(
        new THREE.PlaneGeometry(leftMoonWashSideW, LEFT_MOON_WASH_H),
        leftWallMat
      );
      mesh.rotation.y = Math.PI / 2;
      mesh.position.set(leftMoonWashX, LEFT_MOON_WASH_Y, -localX);
      mesh.renderOrder = 1;
      mesh.name = name;
      root.add(mesh);
      return mesh;
    }
    addLeftMoonWashSide('windowMoonlightLeftWall', -sideOff);
    addLeftMoonWashSide('windowMoonlightLeftWallRight', sideOff);
  }

  const leftPosterFrameW = 0.028;
  const leftPosterGroup = new THREE.Group();
  leftPosterGroup.name = 'leftWallPoster';
  leftPosterGroup.position.set(leftX + WALL_THICK + 0.02, wallY, 0);
  leftPosterGroup.rotation.y = Math.PI / 2;
  leftPosterGroup.userData.pickRole = 'leftPoster';

  const posterTextures = new Array(LEFT_WALL_POSTER_URLS.length).fill(null);
  function ensurePosterTexture(index) {
    const idx = Number(index);
    if (!Number.isFinite(idx) || idx < 0 || idx >= LEFT_WALL_POSTER_URLS.length) return null;
    if (posterTextures[idx]) return posterTextures[idx];
    const ptx = texLoader.load(LEFT_WALL_POSTER_URLS[idx]);
    ptx.colorSpace = THREE.SRGBColorSpace;
    posterTextures[idx] = ptx;
    return ptx;
  }
  const leftPosterIndexInit = readLeftPosterIndexFromStorage((key) => {
    try {
      return win.localStorage && win.localStorage.getItem(key);
    } catch (_e) {
      return null;
    }
  });
  ensurePosterTexture(leftPosterIndexInit);
  const posterMat = new THREE.MeshLambertMaterial({
    map: posterTextures[leftPosterIndexInit] || ensurePosterTexture(0),
    color: 0xfff4ec,
    emissive: 0x120c08,
    emissiveIntensity: 0.07,
    polygonOffset: true,
    polygonOffsetFactor: -2,
    polygonOffsetUnits: -2
  });
  const posterPlane = new THREE.Mesh(new THREE.PlaneGeometry(LEFT_POSTER_W, LEFT_POSTER_H), posterMat);
  posterPlane.name = 'leftWallPosterPlane';
  posterPlane.position.set(0, 0, 0.036);
  posterPlane.renderOrder = 3;
  posterPlane.userData.pickRole = 'leftPoster';
  leftPosterGroup.add(posterPlane);

  const playBadge = new THREE.Group();
  playBadge.name = 'leftPosterPlayBadge';
  playBadge.userData.pickRole = 'leftPoster';
  playBadge.position.set(0, 0, 0.05);
  const playDisc = new THREE.Mesh(
    new THREE.CircleGeometry(0.12, 24),
    new THREE.MeshBasicMaterial({
      color: 0x141414,
      transparent: true,
      opacity: 0.72,
      depthWrite: false
    })
  );
  playDisc.renderOrder = 6;
  playDisc.userData.pickRole = 'leftPoster';
  playBadge.add(playDisc);
  const playTriGeo = new THREE.BufferGeometry();
  playTriGeo.setAttribute(
    'position',
    new THREE.BufferAttribute(new Float32Array([
      -0.028, -0.034, 0,
      0.036, 0, 0,
      -0.028, 0.034, 0
    ]), 3)
  );
  const playTri = new THREE.Mesh(
    playTriGeo,
    new THREE.MeshBasicMaterial({ color: 0xf4f0ea, depthWrite: false, side: THREE.DoubleSide })
  );
  playTri.position.set(0.006, 0, 0.001);
  playTri.renderOrder = 7;
  playTri.userData.pickRole = 'leftPoster';
  playBadge.add(playTri);
  leftPosterGroup.add(playBadge);

  const frameDk = 0x241c14;
  function addPosterFrameBar(w, h, d, x, y, z) {
    const bar = box(w, h, d, frameDk);
    bar.position.set(x, y, z);
    leftPosterGroup.add(bar);
  }
  addPosterFrameBar(
    LEFT_POSTER_W + 0.04,
    leftPosterFrameW,
    0.032,
    0,
    LEFT_POSTER_H / 2 + leftPosterFrameW / 2,
    0.01
  );
  addPosterFrameBar(
    LEFT_POSTER_W + 0.04,
    leftPosterFrameW,
    0.032,
    0,
    -(LEFT_POSTER_H / 2 + leftPosterFrameW / 2),
    0.01
  );
  addPosterFrameBar(
    leftPosterFrameW,
    LEFT_POSTER_H,
    0.032,
    -(LEFT_POSTER_W / 2 + leftPosterFrameW / 2),
    0,
    0.01
  );
  addPosterFrameBar(
    leftPosterFrameW,
    LEFT_POSTER_H,
    0.032,
    LEFT_POSTER_W / 2 + leftPosterFrameW / 2,
    0,
    0.01
  );

  const brassPic = 0xc9a84c;
  const brassPicDk = 0x8b6914;
  const posterFrameTopY = LEFT_POSTER_H / 2 + leftPosterFrameW / 2;

  function addPicLampHead(xOff) {
    const mount = box(0.038, 0.024, 0.034, brassPic);
    mount.material.emissive = new THREE.Color(0xffc878);
    mount.material.emissiveIntensity = 0.38;
    mount.position.set(xOff, posterFrameTopY + 0.01, 0.032);
    leftPosterGroup.add(mount);
    const arm = box(0.022, 0.052, 0.03, brassPicDk);
    arm.position.set(xOff, posterFrameTopY - 0.028, 0.036);
    leftPosterGroup.add(arm);
    const shadeW = LEFT_POSTER_W * 0.22;
    const shade = box(shadeW, 0.042, 0.062, brassPic);
    shade.material.emissive = new THREE.Color(0xffc888);
    shade.material.emissiveIntensity = 0.88;
    shade.position.set(xOff, posterFrameTopY - 0.078, 0.052);
    shade.rotation.x = 0.42;
    leftPosterGroup.add(shade);
    const bulbY = posterFrameTopY - 0.092;
    const bulbZ = 0.06;
    const bulb = new THREE.Mesh(
      new THREE.SphereGeometry(0.015, 8, 8),
      new THREE.MeshBasicMaterial({ color: 0xffe8c0, transparent: true, opacity: 0.92 })
    );
    bulb.position.set(xOff, bulbY, bulbZ);
    leftPosterGroup.add(bulb);

    // 畫燈的光源離牆 0.5 再往下打（貼牆的光源只會擦亮燈下一小塊）：整幅畫被柔和洗亮；
    // 外觀（燈罩／光錐）仍在畫框上緣。Math.PI / 8.2 是舊版窄光束，現改寬光束 Math.PI / 3.4。
    const picLampSpot = new THREE.SpotLight(0xffc888, 1.35, 4.6, Math.PI / 3.4, 0.92, 1.25);
    picLampSpot.castShadow = false;
    picLampSpot.name = 'posterPicLampSpot';
    picLampSpot.position.set(xOff, posterFrameTopY + 0.16, 0.52);
    const picLampSpotTarget = new THREE.Object3D();
    picLampSpotTarget.position.set(xOff * 0.35, -LEFT_POSTER_H * 0.04, 0.036);
    leftPosterGroup.add(picLampSpotTarget);
    picLampSpot.target = picLampSpotTarget;
    leftPosterGroup.add(picLampSpot);

    const coneH = LEFT_POSTER_H * 0.52;
    const coneR = shadeW * 1.25;
    const picLampCone = new THREE.Mesh(
      new THREE.ConeGeometry(coneR, coneH, 14, 1, true),
      new THREE.MeshBasicMaterial({
        map: lampGlowTexture(),
        color: 0xffc888,
        transparent: true,
        opacity: 0.2,
        depthWrite: false,
        side: THREE.DoubleSide,
        blending: THREE.AdditiveBlending
      })
    );
    picLampCone.userData.posterPicLampCone = true;
    picLampCone.renderOrder = 5;
    picLampCone.position.set(xOff, bulbY - coneH * 0.46, bulbZ - 0.012);
    picLampCone.rotation.x = 1.08;
    leftPosterGroup.add(picLampCone);
  }
  addPicLampHead(-LEFT_POSTER_W * 0.3);
  addPicLampHead(LEFT_POSTER_W * 0.3);

  root.add(leftPosterGroup);

  return {
    ensurePosterTexture,
    leftPosterGroup,
    leftPosterIndexInit,
    leftWallMat,
    playBadge,
    posterMat,
    posterPlane
  };
}
