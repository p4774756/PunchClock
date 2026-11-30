import * as THREE from './vendor/three.module.min.js';
import { box, cyl, lampGlowTexture, FLOOR_SIZE, FLOOR_HALF, WALL_THICK, LEFT_WALL_POSTER_URLS, readLeftPosterIndexFromStorage } from './private-team-scene-room.js';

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

/**
 * 一樓「換海報」捲軸：點了輪換左牆電視的待機海報。
 * OKI-1071：原本直立放在後左角，特助站在桌旁時常常擋住它；
 * 改成橫躺在地上，放在旋轉梯與水池之間、電視牆下方的空地（房間左前方）。
 * 樓梯井在 x < -0.98、z > 0.98；水池在 |x| < 0.9、0.08 < z < 1.22；
 * 盆栽在 (-1.15, 0.82)、全息面板在 (-0.96, 0.94)，所以放在它們後面一點。
 */
export const POSTER_TUBE_POSITION = Object.freeze({
  x: -1.18,
  z: 0.2
});
export const POSTER_TUBE_RADIUS = 0.16;
export const POSTER_TUBE_HINT = '換海報';

function makePosterTubePlaqueTexture() {
  const canvas = document.createElement('canvas');
  canvas.width = 256;
  canvas.height = 80;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#c9a24a';
  ctx.fillRect(0, 0, 256, 80);
  ctx.strokeStyle = '#1d3557';
  ctx.lineWidth = 8;
  ctx.strokeRect(3, 3, 250, 74);
  ctx.strokeStyle = 'rgba(255,240,190,0.75)';
  ctx.lineWidth = 2;
  ctx.strokeRect(12, 12, 232, 56);
  ctx.fillStyle = '#1d3557';
  ctx.font = 'bold 44px sans-serif';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText(POSTER_TUBE_HINT, 128, 42);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.needsUpdate = true;
  return tex;
}

export function applyPosterTubeHighlight(group, on) {
  const mats = group && group.userData && group.userData.highlightMats;
  if (!mats) return;
  for (let i = 0; i < mats.length; i++) {
    const m = mats[i];
    if (!m || !m.emissive) continue;
    m.emissive.setHex(on ? 0x3a2a10 : 0x000000);
    m.emissiveIntensity = on ? 0.4 : 0;
  }
}

export function buildPosterTube(ctx) {
  const root = ctx && ctx.root;
  const group = new THREE.Group();
  group.name = 'posterTube';
  group.userData.pickRole = 'posterTube';
  group.position.set(POSTER_TUBE_POSITION.x, 0, POSTER_TUBE_POSITION.z);
  // 捲軸長軸沿著 z（與電視牆平行），整組微微轉向房間中央，從預設鏡頭看得到側面與名牌。
  group.rotation.y = 0.35;

  // 低矮木托架：一塊底板加兩個 U 形托座，捲軸橫躺在上面。
  const base = box(0.3, 0.03, 0.62, 0x6a3d1e);
  base.position.y = 0.015;
  base.name = 'posterTubeBucket';
  base.userData.pickRole = 'posterTube';
  group.add(base);
  for (const zz of [-0.22, 0.22]) {
    const saddle = box(0.28, 0.07, 0.05, 0x8a5a32);
    saddle.position.set(0, 0.065, zz);
    saddle.name = 'posterTubeSaddle';
    saddle.userData.pickRole = 'posterTube';
    group.add(saddle);
  }

  const rolls = [
    { color: 0xf6e6c8, x: -0.08, y: 0.135, z: 0.0 },
    { color: 0x7ec8c4, x: 0.0, y: 0.135, z: 0.02 },
    { color: 0xe06a48, x: 0.08, y: 0.135, z: -0.01 },
    { color: 0xf0d060, x: -0.04, y: 0.2, z: 0.03 }
  ];
  for (let i = 0; i < rolls.length; i++) {
    const r = rolls[i];
    const stick = new THREE.Group();
    stick.position.set(r.x, r.y, r.z);
    stick.rotation.x = Math.PI / 2;
    stick.name = 'posterTubeRoll';
    stick.userData.pickRole = 'posterTube';
    const roll = cyl(0.036, 0.036, 0.56, 10, r.color);
    roll.userData.pickRole = 'posterTube';
    stick.add(roll);
    for (const end of [-1, 1]) {
      const cap = cyl(0.039, 0.039, 0.016, 10, 0xc4a070);
      cap.position.y = end * 0.288;
      cap.userData.pickRole = 'posterTube';
      cap.name = 'posterTubeRollCap';
      stick.add(cap);
    }
    group.add(stick);
  }

  const plaque = new THREE.Mesh(
    new THREE.PlaneGeometry(0.22, 0.07),
    new THREE.MeshLambertMaterial({
      map: makePosterTubePlaqueTexture(),
      color: 0xffffff,
      emissive: 0x2a1c06,
      emissiveIntensity: 0.35
    })
  );
  plaque.name = 'posterTubePlaque';
  // 名牌立在托架朝房間的那一側，稍微往後仰，從上方鏡頭看得清楚。
  plaque.position.set(0.17, 0.075, 0);
  plaque.rotation.y = Math.PI / 2;
  plaque.rotation.x = -0.5;
  plaque.rotation.order = 'YXZ';
  plaque.userData.pickRole = 'posterTube';
  group.add(plaque);

  const pickMat = new THREE.MeshBasicMaterial({
    transparent: true,
    opacity: 0,
    depthWrite: false
  });
  // 橫躺後很矮，點擊範圍放大成一個比托架大一圈的盒子，手機上也好點。
  const pick = new THREE.Mesh(new THREE.BoxGeometry(0.44, 0.3, 0.78), pickMat);
  pick.position.y = 0.15;
  pick.name = 'posterTubePick';
  pick.userData.pickRole = 'posterTube';
  group.add(pick);

  const highlightMats = [];
  group.traverse((o) => {
    if (o.isMesh && o.material && o.material.emissive && o.name !== 'posterTubePick') {
      highlightMats.push(o.material);
    }
  });
  group.userData.highlightMats = highlightMats;
  group.userData.hint = POSTER_TUBE_HINT;
  group.userData.applyHighlight = (on) => applyPosterTubeHighlight(group, on);

  if (root) root.add(group);
  return { group, highlightMats };
}
