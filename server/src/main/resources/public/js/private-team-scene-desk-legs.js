import * as THREE from './vendor/three.module.min.js';

/** 一樓前台（浴缸鍵盤托盤）坐姿：補上立繪裁掉的小腿、腳與椅腳。 */

const _deskLegsWorld = new THREE.Vector3();

export const SECRETARY_DESK_LEGS_URL = '/assets/private-team/secretary-desk-legs.webp';

/** 坐姿立繪像素尺寸（typing／idle 等浴缸打字圖都是這個）。 */
export const SECRETARY_DESK_SPRITE_PX = Object.freeze({ w: 624, h: 768 });

/**
 * 腿＋椅腳貼圖在「立繪像素座標」裡的位置：
 * origin 是貼圖左上角對應到 624×768 立繪的像素（可為負，表示比立繪更左或略疊在裁切線上）。
 */
export const SECRETARY_DESK_LEGS_PX = Object.freeze({
  w: 654,
  h: 432,
  originX: -30,
  originY: 687
});

export const SECRETARY_DESK_SPRITE_CONTENT_BOTTOM = 711 / 768;

/**
 * #1082：鍵盤托盤已隱藏，池中坐姿若再補上小腿與椅腳，會穿出池緣、從池壁外看得到。
 * 沙發、潛水、以及在水池裡工作時都不顯示；只有明確的桌邊坐姿（atDesk）才顯示。
 */
export function secretaryDeskLegsShouldShow(opts) {
  const o = opts || {};
  if (o.divePlayback) return false;
  if (o.inLoungePose) return false;
  if (o.inPoolPose) return false;
  return !!o.atDesk;
}

/**
 * 把腿部平面放到秘書根節點本地座標，與立繪同一比例，上緣對準立繪裁切線。
 * @param spriteHeight 立繪平面高度（世界單位，未乘根節點縮放）
 * @param spriteBaseY 立繪中心本地 y（含呼吸微移）
 * @param spriteWidth 立繪平面寬度；省略時依 624/768 比例推算
 */
export function secretaryDeskLegsLayout(spriteHeight, spriteBaseY, spriteWidth) {
  const h = Number(spriteHeight);
  const baseY = Number(spriteBaseY);
  if (!Number.isFinite(h) || h <= 0 || !Number.isFinite(baseY)) {
    return { width: 0, height: 0, x: 0, y: 0 };
  }
  const unit = h / SECRETARY_DESK_SPRITE_PX.h;
  const spriteW = Number.isFinite(Number(spriteWidth)) && Number(spriteWidth) > 0
    ? Number(spriteWidth)
    : h * (SECRETARY_DESK_SPRITE_PX.w / SECRETARY_DESK_SPRITE_PX.h);
  const width = SECRETARY_DESK_LEGS_PX.w * unit;
  const height = SECRETARY_DESK_LEGS_PX.h * unit;
  const cx = SECRETARY_DESK_LEGS_PX.originX + SECRETARY_DESK_LEGS_PX.w / 2;
  const cy = SECRETARY_DESK_LEGS_PX.originY + SECRETARY_DESK_LEGS_PX.h / 2;
  return {
    width,
    height,
    x: -spriteW / 2 + cx * unit,
    y: baseY + h / 2 - cy * unit
  };
}

/**
 * 每幀把腿部平面對到立繪裁切線。腿垂直往下垂（只繞 Y 轉向鏡頭），
 * 不要跟立繪一起 lookAt 俯仰，否則小腿會折進地板後面，從預設鏡頭看不到。
 * @param cameraPos 可選 {x,y,z}，有的話只繞 Y 面向鏡頭
 */
export function syncSecretaryDeskLegs(legsMesh, sprite, spriteHeight, spriteBaseY, cameraPos) {
  if (!legsMesh) return;
  if (!sprite || !legsMesh.visible) return;
  const sw = sprite.geometry && sprite.geometry.parameters ? sprite.geometry.parameters.width : undefined;
  const layout = secretaryDeskLegsLayout(spriteHeight, spriteBaseY, sw);
  if (!(layout.height > 0)) return;
  const flip = sprite.scale && sprite.scale.x < 0 ? -1 : 1;
  legsMesh.position.set(layout.x * flip, layout.y, 0);
  legsMesh.scale.set(flip, 1, 1);
  const cam = cameraPos || null;
  const cx = cam ? Number(cam.x) : NaN;
  const cz = cam ? Number(cam.z) : NaN;
  if (Number.isFinite(cx) && Number.isFinite(cz) && typeof legsMesh.lookAt === 'function') {
    if (legsMesh.parent && typeof legsMesh.parent.updateMatrixWorld === 'function') {
      legsMesh.parent.updateMatrixWorld(true);
    }
    let wy = layout.y;
    if (typeof legsMesh.getWorldPosition === 'function') {
      legsMesh.getWorldPosition(_deskLegsWorld);
      if (Number.isFinite(_deskLegsWorld.y)) wy = _deskLegsWorld.y;
    }
    legsMesh.lookAt(cx, wy, cz);
  } else if (legsMesh.quaternion && typeof legsMesh.quaternion.identity === 'function') {
    legsMesh.quaternion.identity();
  } else if (legsMesh.rotation) {
    legsMesh.rotation.set(0, 0, 0);
  }
  if (legsMesh.material) {
    const camY = cam ? Number(cam.y) : NaN;
    // 浴缸坑底（y≈-0.36）只比立繪裁切線低約 9cm，小腿與椅腳會穿進坑底網格。
    // 一樓俯視關掉 depthTest，腿才畫得出來；從地下室往上看則打開，避免腿穿過坑底懸在水族箱裡。
    legsMesh.material.depthTest = Number.isFinite(camY) ? camY < 0 : true;
  }
}
