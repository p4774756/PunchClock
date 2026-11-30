import * as THREE from './vendor/three.module.min.js';
import { applySpeechBubbleLayout, makeBubbleDrawer, softShadowTexture, spriteAspectFromTexture } from './private-team-scene-room.js';
import { okiStaffLabelFlags } from './private-team-scene-floor-labels.js';
import { OKI_SUMMON_BUBBLE, okiLookById, okiLookIdForView, okiStaffBubbleCanvasText } from './private-team-oki-staff.js';

export const OKI_STAFF_BUBBLE_GEOM_W = 0.86;
export const OKI_STAFF_BUBBLE_GEOM_H = 0.3;

/**
 * OKI-225：輪班秘書的站立式工作桌在左後方（海報牆與窗之間的空地），
 * 跟浴缸、沙發上的主秘書都隔開，預設視角下不會重疊。
 */
export const OKI_STAFF_DESK_POSITION = { x: -0.9, z: -0.98 };
export const OKI_STAFF_DESK_TOP_Y = 0.86;
export const OKI_STAFF_DESK_W = 0.72;
export const OKI_STAFF_DESK_D = 0.34;

/** 立繪尺寸（世界單位）：G 全身與主秘書同高；F 只到大腿，從桌面下方開始。 */
export const OKI_STAFF_SPRITE_LAYOUT = {
  f: { height: 0.8, bottomY: 0.64, offsetX: 0, offsetZ: -0.26 },
  g: { height: 1.42, bottomY: 0.0, offsetX: -0.5, offsetZ: 0.06 }
};

export function okiStaffSpriteLayout(staffId) {
  /* F 是半身裁切，其餘（G 與 4 套新全身造型）都站在桌旁。 */
  return staffId === 'f' ? OKI_STAFF_SPRITE_LAYOUT.f : OKI_STAFF_SPRITE_LAYOUT.g;
}

function woodTexture() {
  const c = document.createElement('canvas');
  c.width = 128;
  c.height = 64;
  const g = c.getContext('2d');
  g.fillStyle = '#7a5032';
  g.fillRect(0, 0, 128, 64);
  for (let i = 0; i < 26; i++) {
    g.strokeStyle = 'rgba(' + (40 + (i * 17) % 30) + ',22,10,' + (0.18 + (i % 4) * 0.05) + ')';
    g.lineWidth = 1 + (i % 3);
    g.beginPath();
    const y = (i * 7.3) % 64;
    g.moveTo(0, y);
    g.bezierCurveTo(40, y + 3, 80, y - 3, 128, y + 1);
    g.stroke();
  }
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function laptopScreenTexture() {
  const c = document.createElement('canvas');
  c.width = 128;
  c.height = 80;
  const g = c.getContext('2d');
  g.fillStyle = '#0d1a2c';
  g.fillRect(0, 0, 128, 80);
  const colors = ['#7fd1ff', '#c9a850', '#9be59b', '#e6f0ff', '#ff9ec7'];
  for (let i = 0; i < 9; i++) {
    g.fillStyle = colors[i % colors.length];
    g.globalAlpha = 0.85;
    g.fillRect(10 + (i % 3) * 6, 8 + i * 7.5, 30 + ((i * 23) % 70), 3);
  }
  g.globalAlpha = 1;
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function buildDesk() {
  const desk = new THREE.Group();
  desk.name = 'okiStaffDesk';
  const wood = new THREE.MeshLambertMaterial({ map: woodTexture() });
  const dark = new THREE.MeshLambertMaterial({ color: 0x2a2f38 });
  const top = new THREE.Mesh(new THREE.BoxGeometry(OKI_STAFF_DESK_W, 0.04, OKI_STAFF_DESK_D), wood);
  top.position.y = OKI_STAFF_DESK_TOP_Y - 0.02;
  desk.add(top);
  // 前擋板：擋住桌後的腿（F 的立繪裁切處也在這後面）。
  const panel = new THREE.Mesh(
    new THREE.BoxGeometry(OKI_STAFF_DESK_W - 0.06, OKI_STAFF_DESK_TOP_Y - 0.2, 0.02),
    wood
  );
  panel.position.set(0, (OKI_STAFF_DESK_TOP_Y - 0.04) / 2 + 0.1, OKI_STAFF_DESK_D / 2 - 0.03);
  desk.add(panel);
  for (const sx of [-1, 1]) {
    const leg = new THREE.Mesh(new THREE.BoxGeometry(0.04, OKI_STAFF_DESK_TOP_Y - 0.04, OKI_STAFF_DESK_D - 0.06), dark);
    leg.position.set(sx * (OKI_STAFF_DESK_W / 2 - 0.04), (OKI_STAFF_DESK_TOP_Y - 0.04) / 2, 0);
    desk.add(leg);
  }
  // 筆電：螢幕朝向秘書（桌後），背面朝鏡頭，蓋子上有一點亮光。
  const base = new THREE.Mesh(new THREE.BoxGeometry(0.26, 0.012, 0.17), dark);
  base.position.set(-0.1, OKI_STAFF_DESK_TOP_Y + 0.006, 0.02);
  desk.add(base);
  const lid = new THREE.Group();
  lid.position.set(-0.1, OKI_STAFF_DESK_TOP_Y + 0.012, 0.105);
  lid.rotation.x = 0.28;
  const lidBack = new THREE.Mesh(new THREE.BoxGeometry(0.26, 0.17, 0.01), new THREE.MeshLambertMaterial({ color: 0xb9c2cf }));
  lidBack.position.y = 0.085;
  lid.add(lidBack);
  const screen = new THREE.Mesh(
    new THREE.PlaneGeometry(0.235, 0.15),
    new THREE.MeshBasicMaterial({ map: laptopScreenTexture() })
  );
  screen.position.set(0, 0.085, -0.006);
  screen.rotation.y = Math.PI;
  lid.add(screen);
  const logo = new THREE.Mesh(
    new THREE.CircleGeometry(0.016, 16),
    new THREE.MeshBasicMaterial({ color: 0xfff1c4, transparent: true, opacity: 0.85 })
  );
  logo.position.set(0, 0.09, 0.006);
  lid.add(logo);
  desk.add(lid);
  // 螢幕的藍光打在桌面上。
  const glow = new THREE.Mesh(
    new THREE.PlaneGeometry(0.4, 0.26),
    new THREE.MeshBasicMaterial({ color: 0x6fb8ff, transparent: true, opacity: 0.16, depthWrite: false, blending: THREE.AdditiveBlending })
  );
  glow.rotation.x = -Math.PI / 2;
  glow.position.set(-0.1, OKI_STAFF_DESK_TOP_Y + 0.002, -0.05);
  desk.add(glow);
  // 一疊文件與一個馬克杯。
  const papers = new THREE.Mesh(new THREE.BoxGeometry(0.16, 0.02, 0.12), new THREE.MeshLambertMaterial({ color: 0xf1ead8 }));
  papers.position.set(0.2, OKI_STAFF_DESK_TOP_Y + 0.01, 0.02);
  papers.rotation.y = 0.18;
  desk.add(papers);
  const mug = new THREE.Mesh(new THREE.CylinderGeometry(0.026, 0.024, 0.06, 14), new THREE.MeshLambertMaterial({ color: 0xd8cfc0 }));
  mug.position.set(0.24, OKI_STAFF_DESK_TOP_Y + 0.05, -0.1);
  desk.add(mug);
  return { desk, glow };
}


export const OKI_STAFF_REST_HINT = '特助休息中';

function restLabelTexture() {
  const c = document.createElement('canvas');
  c.width = 320;
  c.height = 80;
  const g = c.getContext('2d');
  const w = 300;
  const h = 56;
  const x = 10;
  const y = 8;
  const r = 18;
  g.beginPath();
  g.moveTo(x + r, y);
  g.lineTo(x + w - r, y);
  g.quadraticCurveTo(x + w, y, x + w, y + r);
  g.lineTo(x + w, y + h - r);
  g.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  g.lineTo(x + r, y + h);
  g.quadraticCurveTo(x, y + h, x, y + h - r);
  g.lineTo(x, y + r);
  g.quadraticCurveTo(x, y, x + r, y);
  g.closePath();
  g.fillStyle = 'rgba(18, 32, 58, 0.9)';
  g.fill();
  g.strokeStyle = '#c9a850';
  g.lineWidth = 3;
  g.stroke();
  g.fillStyle = '#f4e6c4';
  g.font = '700 28px sans-serif';
  g.textAlign = 'center';
  g.textBaseline = 'middle';
  g.fillText(OKI_STAFF_REST_HINT, x + w / 2, y + h / 2);
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function scrollPaperTexture() {
  const c = document.createElement('canvas');
  c.width = 128;
  c.height = 192;
  const g = c.getContext('2d');
  g.fillStyle = '#efe0c0';
  g.fillRect(0, 0, 128, 192);
  for (let i = 0; i < 14; i++) {
    g.strokeStyle = 'rgba(140, 100, 50,' + (0.08 + (i % 3) * 0.04) + ')';
    g.beginPath();
    const x = 8 + i * 8;
    g.moveTo(x, 0);
    g.bezierCurveTo(x + 3, 60, x - 3, 120, x + 2, 192);
    g.stroke();
  }
  g.fillStyle = '#8a5a28';
  g.font = '700 22px sans-serif';
  g.textAlign = 'center';
  g.textBaseline = 'middle';
  g.fillText('特', 64, 70);
  g.fillText('助', 64, 108);
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** 休息中留在位置上的畫卷：讓人看出這是特助的位子。 */
function buildScrollStand() {
  const group = new THREE.Group();
  group.name = 'okiStaffScroll';
  group.userData.pickRole = 'okiStaff';
  const wood = new THREE.MeshLambertMaterial({ color: 0x6a4224 });
  const dark = new THREE.MeshLambertMaterial({ color: 0x3a2410 });
  const paper = new THREE.Mesh(
    new THREE.PlaneGeometry(0.28, 0.42),
    new THREE.MeshLambertMaterial({ map: scrollPaperTexture() })
  );
  paper.position.set(0, 0.62, 0);
  paper.userData.pickRole = 'okiStaff';
  group.add(paper);
  const back = new THREE.Mesh(new THREE.BoxGeometry(0.3, 0.42, 0.02), dark);
  back.position.set(0, 0.62, -0.012);
  back.userData.pickRole = 'okiStaff';
  group.add(back);
  for (const y of [0.42, 0.82]) {
    const roller = new THREE.Mesh(new THREE.CylinderGeometry(0.028, 0.028, 0.34, 14), wood);
    roller.rotation.z = Math.PI / 2;
    roller.position.set(0, y, 0);
    roller.userData.pickRole = 'okiStaff';
    group.add(roller);
    for (const sx of [-1, 1]) {
      const cap = new THREE.Mesh(new THREE.SphereGeometry(0.032, 10, 8), dark);
      cap.position.set(sx * 0.18, y, 0);
      cap.userData.pickRole = 'okiStaff';
      group.add(cap);
    }
  }
  const pole = new THREE.Mesh(new THREE.CylinderGeometry(0.018, 0.022, 0.42, 10), wood);
  pole.position.set(0, 0.21, 0);
  pole.userData.pickRole = 'okiStaff';
  group.add(pole);
  const base = new THREE.Mesh(new THREE.CylinderGeometry(0.09, 0.11, 0.04, 12), dark);
  base.position.y = 0.02;
  base.userData.pickRole = 'okiStaff';
  group.add(base);
  const hit = new THREE.Mesh(
    new THREE.BoxGeometry(0.46, 1.05, 0.22),
    new THREE.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false })
  );
  hit.name = 'okiStaffScrollHitbox';
  hit.position.y = 0.52;
  hit.userData.pickRole = 'okiStaff';
  group.add(hit);
  return group;
}

function buildRestLabel() {
  const mesh = new THREE.Mesh(
    new THREE.PlaneGeometry(0.62, 0.16),
    new THREE.MeshBasicMaterial({ map: restLabelTexture(), transparent: true, depthWrite: false })
  );
  mesh.name = 'okiStaffRestLabel';
  mesh.position.set(0, 1.12, 0.06);
  mesh.userData.pickRole = 'okiStaff';
  mesh.renderOrder = 4;
  return mesh;
}

/**
 * 建立輪班秘書與休息畫卷。setState({active, staff, note}) 切換；tick(cameraPos, elapsedSec, reducedMotion) 每格呼叫。
 */
export function buildOkiStaff(root) {
  const group = new THREE.Group();
  group.name = 'okiStaff';
  group.userData.pickRole = 'okiStaff';
  group.userData.hint = OKI_STAFF_REST_HINT;
  group.position.set(OKI_STAFF_DESK_POSITION.x, 0, OKI_STAFF_DESK_POSITION.z);
  group.visible = true;
  root.add(group);

  const { desk, glow } = buildDesk();
  desk.visible = false;
  group.add(desk);

  const scroll = buildScrollStand();
  scroll.visible = true;
  group.add(scroll);
  const restLabel = buildRestLabel();
  restLabel.visible = true;
  group.add(restLabel);

  const shadow = new THREE.Mesh(
    new THREE.PlaneGeometry(1.0, 0.5),
    new THREE.MeshBasicMaterial({ map: softShadowTexture(), transparent: true, depthWrite: false })
  );
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.set(-0.12, 0.004, -0.02);
  shadow.renderOrder = 1;
  shadow.visible = false;
  group.add(shadow);

  const spriteHolder = new THREE.Group();
  spriteHolder.name = 'okiStaffSpriteHolder';
  group.add(spriteHolder);
  let sprite = null;

  const bubbleDrawer = makeBubbleDrawer();
  const bubble = new THREE.Mesh(
    new THREE.PlaneGeometry(OKI_STAFF_BUBBLE_GEOM_W, OKI_STAFF_BUBBLE_GEOM_H),
    // OKI-1071：泡泡貼著左牆電視那側，寬一點的備註左半邊會被牆後的物件吃掉；當成標籤一律畫在最上層。
    // 因此二樓／超時空不能靠深度測試遮住它，改由 okiStaffLabelFlags 依樓層隱藏（#1101）。
    new THREE.MeshBasicMaterial({ map: bubbleDrawer.tex, transparent: true, depthWrite: false, depthTest: false })
  );
  bubble.name = 'okiStaffBubble';
  bubble.userData.pickRole = 'okiStaff';
  bubble.renderOrder = 3;
  bubble.visible = false;
  group.add(bubble);

  const loader = new THREE.TextureLoader();
  const textures = {};
  let state = { active: false, staff: 'f', note: '', summoned: false, lookId: 'lounge' };
  let loadSeq = 0;
  let bubbleText = '';
  let labelFloor = 1;

  function placeFor(staffId) {
    const layout = okiStaffSpriteLayout(staffId);
    spriteHolder.position.set(layout.offsetX, layout.bottomY, layout.offsetZ);
    const topY = layout.bottomY + layout.height;
    bubble.position.set(layout.offsetX, topY + 0.2, layout.offsetZ + 0.02);
    return layout;
  }

  function mountTexture(staffId, tex) {
    const layout = placeFor(staffId);
    const aspect = spriteAspectFromTexture(tex);
    const w = layout.height * aspect;
    if (!sprite) {
      sprite = new THREE.Mesh(
        new THREE.PlaneGeometry(1, 1),
        new THREE.MeshBasicMaterial({ map: tex, transparent: true, alphaTest: 0.02, depthWrite: false, side: THREE.DoubleSide })
      );
      sprite.name = 'okiStaffSprite';
      sprite.renderOrder = 2;
      spriteHolder.add(sprite);
    } else {
      sprite.material.map = tex;
      sprite.material.needsUpdate = true;
    }
    sprite.scale.set(w, layout.height, 1);
    sprite.position.set(0, layout.height / 2, 0);
    sprite.userData.staff = staffId;
  }

  function ensureSprite(lookId) {
    const info = okiLookById(lookId);
    const seq = ++loadSeq;
    if (textures[lookId]) {
      mountTexture(lookId, textures[lookId]);
      return;
    }
    loader.load(
      info.sprite,
      (tex) => {
        tex.colorSpace = THREE.SRGBColorSpace;
        tex.premultiplyAlpha = true;
        textures[lookId] = tex;
        if (seq === loadSeq && state.lookId === lookId) mountTexture(lookId, tex);
      },
      undefined,
      () => {}
    );
  }

  function applyBubble(text) {
    const layout = bubbleDrawer.draw(text);
    applySpeechBubbleLayout(bubble, layout, OKI_STAFF_BUBBLE_GEOM_W, OKI_STAFF_BUBBLE_GEOM_H);
  }

  function setState(next) {
    const active = !!(next && next.active);
    const summoned = !active && !!(next && next.summoned);
    const staff = next && next.staff === 'g' ? 'g' : 'f';
    const note = next && typeof next.note === 'string' ? next.note : '';
    const nowMs = next && Number.isFinite(next.nowMs) ? next.nowMs : Date.now();
    const lookId = okiLookIdForView({ active, staff, summoned }, nowMs);
    const lookChanged = lookId !== state.lookId || !sprite || (sprite && sprite.userData.staff !== lookId);
    state = { active, staff, note, summoned, lookId };
    const idle = !active && !summoned;
    const labels = okiStaffLabelFlags({ active, summoned, floor: labelFloor });
    group.visible = true;
    scroll.visible = idle;
    restLabel.visible = labels.restLabel;
    desk.visible = !idle;
    shadow.visible = !idle;
    spriteHolder.visible = !idle;
    bubble.visible = labels.bubble;
    group.userData.hint = idle ? OKI_STAFF_REST_HINT : '';
    if (idle) return;
    placeFor(lookId);
    if (lookChanged) ensureSprite(lookId);
    const text = active ? okiStaffBubbleCanvasText(state) : OKI_SUMMON_BUBBLE;
    if (text !== bubbleText) {
      bubbleText = text;
      applyBubble(text);
    }
  }

  function setLabelFloor(floor) {
    const next = Number(floor) === 2 || Number(floor) === 3 ? Number(floor) : 1;
    if (next === labelFloor) return;
    labelFloor = next;
    const labels = okiStaffLabelFlags({ active: state.active, summoned: state.summoned, floor: labelFloor });
    restLabel.visible = labels.restLabel;
    bubble.visible = labels.bubble;
  }

  function tick(cameraPos, elapsedSec, reducedMotion, floor) {
    if (floor != null) setLabelFloor(floor);
    if (!group.visible || !cameraPos) return;
    const t = Number.isFinite(elapsedSec) ? elapsedSec : 0;
    if (restLabel.visible) restLabel.lookAt(cameraPos);
    if (!spriteHolder.visible) return;
    // 只繞 Y 軸轉向鏡頭，腳底不會離地。
    const wx = group.position.x + spriteHolder.position.x;
    const wz = group.position.z + spriteHolder.position.z;
    spriteHolder.rotation.y = Math.atan2(cameraPos.x - wx, cameraPos.z - wz);
    bubble.lookAt(cameraPos);
    if (!reducedMotion) {
      const layout = okiStaffSpriteLayout(state.lookId || state.staff);
      bubble.position.y = layout.bottomY + layout.height + 0.2 + Math.sin(t * 1.6) * 0.025;
      glow.material.opacity = 0.14 + Math.sin(t * 2.3) * 0.03;
      if (sprite) sprite.position.y = layout.height / 2 + Math.sin(t * 1.1) * 0.006;
    }
  }

  return {
    group,
    bubble,
    getState() {
      return { ...state };
    },
    setState,
    setLabelFloor,
    tick
  };
}
