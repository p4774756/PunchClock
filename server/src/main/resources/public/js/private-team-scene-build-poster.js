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

/** 一樓後左角海報捲筒：點了輪換左牆電視的待機海報。 */
/**
 * 放在後左角、壁畫與落地窗之間的空地上。
 * 那個牆角已經有掌機展示架（HANDHELD_CORNER_STAND，約 -1.42, -1.64），
 * 所以捲筒往房間裡、靠電視一點，避免重疊。
 * 前左角是旋轉梯，浴缸在前方中央，沙發／落地燈／盆栽／矮櫃在右側與右後。
 */
export const POSTER_TUBE_POSITION = Object.freeze({
  x: -1.18,
  z: -1.22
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

  const bucketH = 0.36;
  const bucket = cyl(0.155, 0.132, bucketH, 14, 0x6a3d1e);
  bucket.position.y = bucketH / 2 + 0.012;
  bucket.name = 'posterTubeBucket';
  bucket.userData.pickRole = 'posterTube';
  group.add(bucket);

  const rim = cyl(0.162, 0.162, 0.024, 14, 0xd2b48c);
  rim.position.y = bucketH + 0.012;
  rim.name = 'posterTubeRim';
  rim.userData.pickRole = 'posterTube';
  group.add(rim);

  const inner = cyl(0.125, 0.125, 0.06, 12, 0x2a1810);
  inner.position.y = bucketH - 0.01;
  inner.name = 'posterTubeInner';
  group.add(inner);

  group.rotation.y = Math.atan2(-POSTER_TUBE_POSITION.x, -POSTER_TUBE_POSITION.z);

  const rolls = [
    { color: 0xf6e6c8, y: 0.58, rotZ: 0.18, rotX: 0.08, x: 0.02, z: 0.01 },
    { color: 0x7ec8c4, y: 0.54, rotZ: -0.26, rotX: 0.10, x: -0.045, z: 0.03 },
    { color: 0xe06a48, y: 0.52, rotZ: 0.06, rotX: -0.22, x: 0.04, z: -0.03 },
    { color: 0xf0d060, y: 0.48, rotZ: -0.12, rotX: 0.16, x: -0.01, z: -0.04 }
  ];
  for (let i = 0; i < rolls.length; i++) {
    const r = rolls[i];
    const stick = new THREE.Group();
    stick.position.set(r.x, r.y, r.z);
    stick.rotation.z = r.rotZ;
    stick.rotation.x = r.rotX;
    stick.name = 'posterTubeRoll';
    stick.userData.pickRole = 'posterTube';
    const roll = cyl(0.036, 0.036, 0.48, 8, r.color);
    roll.userData.pickRole = 'posterTube';
    stick.add(roll);
    const cap = cyl(0.038, 0.038, 0.016, 8, 0xc4a070);
    cap.position.y = 0.248;
    cap.userData.pickRole = 'posterTube';
    cap.name = 'posterTubeRollCap';
    stick.add(cap);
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
  plaque.position.set(0.0, 0.19, 0.165);
  plaque.userData.pickRole = 'posterTube';
  group.add(plaque);

  const pickMat = new THREE.MeshBasicMaterial({
    transparent: true,
    opacity: 0,
    depthWrite: false
  });
  const pick = new THREE.Mesh(new THREE.CylinderGeometry(0.20, 0.18, 0.72, 10), pickMat);
  pick.position.y = 0.36;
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
