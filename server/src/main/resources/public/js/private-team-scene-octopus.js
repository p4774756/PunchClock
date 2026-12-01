import * as THREE from './vendor/three.module.min.js';

/** 一樓地板水族箱裡的下載入口小章魚。 */

export const AQUARIUM_OCTOPUS_PICK_ROLE = 'downloadOctopus';
export const AQUARIUM_OCTOPUS_HINT = '下載小寶貝 App';
export const AQUARIUM_OCTOPUS_NAME = 'aquariumOctopus';

/** 珊瑚粉偏橘，跟魚群的橙、紅以及礁石珊瑚都要能分開。 */
export const AQUARIUM_OCTOPUS_COLOR = 0xff6b88;
export const AQUARIUM_OCTOPUS_BELLY_COLOR = 0xffc1c8;
export const AQUARIUM_OCTOPUS_TENTACLE_COLOR = 0xf25d7a;

/**
 * 可見浴缸開口中心在 (0, 0.64)，內緣約 x∈[-0.79, 0.79]、z∈[0.17, 1.11]
 * （對齊 private-team-scene-build-tub.js 的 TUB_CX／TUB_CZ／TUB_HW／TUB_HD／WALL_T）。
 * 不要用整層水族箱原點：先前放在 z≈0、y≈-1.08 時，預設鏡頭（+x+z 斜俯視）會把身體
 * 透視到右側磚框底下，提示牌世界座標也低於水面／磚框而被裁切。
 *
 * 改放在開口內、略偏 -x／-z 以補償透視，並抬到近水面，讓預設 1F 鏡頭與俯瞰特寫
 * 都能看到完整的章魚。
 */
export const AQUARIUM_OCTOPUS_POSITION = Object.freeze({ x: -0.2, y: -0.28, z: 0.45 });

/** 提示牌本地高度：疊上章魚 y 後，下緣必須高於磚框頂（0.056）與水面。 */
export const AQUARIUM_OCTOPUS_HINT_LOCAL_Y = 0.58;

const HEAD_R = 0.11;
const TENTACLE_COUNT = 8;
const TENTACLE_SEGS = 5;
const PICK_RADIUS = 0.32;
const HINT_SIZE = Object.freeze({ w: 0.66, h: 0.2 });

function bodyMat(color, emissive, intensity) {
  return new THREE.MeshLambertMaterial({
    color,
    emissive: emissive || 0x4a1420,
    emissiveIntensity: intensity == null ? 0.28 : intensity
  });
}

function makeHintTexture() {
  if (typeof document === 'undefined' || typeof document.createElement !== 'function') return null;
  const canvas = document.createElement('canvas');
  canvas.width = 512;
  canvas.height = 160;
  const ctx = canvas.getContext('2d');
  if (!ctx) return null;
  ctx.clearRect(0, 0, canvas.width, canvas.height);
  const r = 36;
  ctx.beginPath();
  if (typeof ctx.roundRect === 'function') {
    ctx.roundRect(16, 16, 480, 100, r);
  } else {
    const x = 16, y = 16, w = 480, h = 100;
    ctx.moveTo(x + r, y);
    ctx.arcTo(x + w, y, x + w, y + h, r);
    ctx.arcTo(x + w, y + h, x, y + h, r);
    ctx.arcTo(x, y + h, x, y, r);
    ctx.arcTo(x, y, x + w, y, r);
    ctx.closePath();
  }
  ctx.fillStyle = 'rgba(22, 42, 86, 0.92)';
  ctx.fill();
  ctx.lineWidth = 8;
  ctx.strokeStyle = '#f3e3a6';
  ctx.stroke();
  // 小三角指向章魚
  ctx.beginPath();
  ctx.moveTo(236, 110);
  ctx.lineTo(256, 144);
  ctx.lineTo(276, 110);
  ctx.closePath();
  ctx.fillStyle = 'rgba(22, 42, 86, 0.92)';
  ctx.fill();
  ctx.strokeStyle = '#f3e3a6';
  ctx.lineWidth = 6;
  ctx.stroke();
  ctx.fillStyle = '#fff8e8';
  ctx.font = 'bold 40px "Noto Sans TC","PingFang TC","Heiti TC",sans-serif';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText(AQUARIUM_OCTOPUS_HINT, 256, 66);
  const tex = new THREE.CanvasTexture(canvas);
  if ('SRGBColorSpace' in THREE) tex.colorSpace = THREE.SRGBColorSpace;
  tex.needsUpdate = true;
  return tex;
}

function addEye(parent, x, mats) {
  // 眼睛放在頭的上前方：辦公室預設是往下看進水池，要看得見大眼睛。
  const white = new THREE.Mesh(new THREE.SphereGeometry(0.042, 14, 12), mats.eyeWhite);
  white.position.set(x, 0.086, 0.055);
  white.scale.set(1, 0.9, 1);
  white.name = 'aquariumOctopusEye';
  parent.add(white);
  const pupil = new THREE.Mesh(new THREE.SphereGeometry(0.022, 12, 10), mats.pupil);
  pupil.position.set(x, 0.104, 0.072);
  pupil.name = 'aquariumOctopusPupil';
  parent.add(pupil);
  const shine = new THREE.Mesh(new THREE.SphereGeometry(0.009, 8, 8), mats.shine);
  shine.position.set(x - 0.012, 0.116, 0.082);
  shine.name = 'aquariumOctopusEyeShine';
  parent.add(shine);
}

function buildTentacle(index, mats) {
  const g = new THREE.Group();
  g.name = 'aquariumOctopusTentacle' + index;
  const ang = (index / TENTACLE_COUNT) * Math.PI * 2 + 0.2;
  const outward = 0.07;
  g.position.set(Math.cos(ang) * outward, -0.06, Math.sin(ang) * outward);
  g.userData.baseAngle = ang;
  g.userData.phase = index * 0.85;
  g.userData.segs = [];
  let parent = g;
  let radius = 0.032;
  for (let i = 0; i < TENTACLE_SEGS; i++) {
    const seg = new THREE.Mesh(new THREE.SphereGeometry(1, 10, 8), mats.tentacle);
    const len = 0.055 - i * 0.004;
    radius = 0.032 - i * 0.0045;
    seg.scale.set(radius, len, radius);
    seg.position.set(0, i === 0 ? 0 : -(0.05 - (i - 1) * 0.004), 0);
    seg.name = 'aquariumOctopusTentacleSeg';
    seg.userData.segIndex = i;
    parent.add(seg);
    g.userData.segs.push(seg);
    const joint = new THREE.Group();
    joint.position.set(0, -len * 0.85, 0);
    joint.name = 'aquariumOctopusTentacleJoint';
    seg.add(joint);
    parent = joint;
  }
  return g;
}

function collectHighlightMats(root) {
  const mats = [];
  const seen = new Set();
  root.traverse((o) => {
    if (!o.isMesh || !o.material || !o.material.emissive) return;
    if (o.name === 'aquariumOctopusPick') return;
    if (seen.has(o.material)) return;
    seen.add(o.material);
    mats.push(o.material);
  });
  return mats;
}

/**
 * 在水族箱 group 裡組一隻可點的小章魚。
 * @returns {{ group: THREE.Group, visual: THREE.Group, hint: THREE.Sprite, tentacles: THREE.Group[], bubbles: THREE.Mesh[], highlightMats: object[], pick: THREE.Mesh }}
 */
export function buildAquariumOctopus(parent) {
  const group = new THREE.Group();
  group.name = AQUARIUM_OCTOPUS_NAME;
  group.userData.pickRole = AQUARIUM_OCTOPUS_PICK_ROLE;
  group.userData.hint = AQUARIUM_OCTOPUS_HINT;
  group.position.set(
    AQUARIUM_OCTOPUS_POSITION.x,
    AQUARIUM_OCTOPUS_POSITION.y,
    AQUARIUM_OCTOPUS_POSITION.z
  );
  group.scale.setScalar(1.28);

  const mats = {
    body: bodyMat(AQUARIUM_OCTOPUS_COLOR, 0x5a1824, 0.32),
    belly: bodyMat(AQUARIUM_OCTOPUS_BELLY_COLOR, 0x4a1820, 0.18),
    tentacle: bodyMat(AQUARIUM_OCTOPUS_TENTACLE_COLOR, 0x4a1420, 0.26),
    eyeWhite: new THREE.MeshLambertMaterial({ color: 0xfff8f0, emissive: 0x222222, emissiveIntensity: 0.08 }),
    pupil: new THREE.MeshBasicMaterial({ color: 0x1a1020 }),
    shine: new THREE.MeshBasicMaterial({ color: 0xffffff }),
    glow: new THREE.MeshBasicMaterial({
      color: 0xffc4a8,
      transparent: true,
      opacity: 0.2,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      toneMapped: false
    }),
    bubble: new THREE.MeshLambertMaterial({
      color: 0xd8f4ff,
      emissive: 0x88c8e0,
      emissiveIntensity: 0.35,
      transparent: true,
      opacity: 0.45,
      depthWrite: false
    })
  };

  const visual = new THREE.Group();
  visual.name = 'aquariumOctopusVisual';
  visual.rotation.x = -0.55;
  visual.userData.baseRotX = -0.55;
  group.add(visual);

  const glow = new THREE.Mesh(new THREE.SphereGeometry(HEAD_R * 1.55, 16, 12), mats.glow);
  glow.name = 'aquariumOctopusGlow';
  glow.scale.set(1.15, 0.95, 1.1);
  glow.position.y = 0.01;
  visual.add(glow);

  const head = new THREE.Mesh(new THREE.SphereGeometry(HEAD_R, 18, 14), mats.body);
  head.name = 'aquariumOctopusHead';
  head.scale.set(1.18, 0.92, 1.08);
  visual.add(head);

  const belly = new THREE.Mesh(new THREE.SphereGeometry(0.07, 14, 12), mats.belly);
  belly.name = 'aquariumOctopusBelly';
  belly.position.set(0, -0.042, 0.03);
  belly.scale.set(1.15, 0.7, 1.05);
  visual.add(belly);

  addEye(visual, -0.042, mats);
  addEye(visual, 0.042, mats);

  const tentacles = [];
  for (let i = 0; i < TENTACLE_COUNT; i++) {
    const t = buildTentacle(i, mats);
    visual.add(t);
    tentacles.push(t);
  }

  const bubbles = [];
  const bubbleGeo = new THREE.SphereGeometry(1, 8, 8);
  for (let i = 0; i < 5; i++) {
    const b = new THREE.Mesh(bubbleGeo, mats.bubble);
    const r = 0.01 + (i % 3) * 0.005;
    b.scale.setScalar(r);
    b.userData.phase = i * 1.3;
    b.userData.speed = 0.09 + (i % 3) * 0.03;
    b.userData.radius = 0.05 + (i % 4) * 0.02;
    b.position.set((i - 2) * 0.03, 0.08 + i * 0.04, 0.04);
    b.name = 'aquariumOctopusBubble';
    visual.add(b);
    bubbles.push(b);
  }

  const hintTex = makeHintTexture();
  const hintMat = new THREE.SpriteMaterial({
    map: hintTex || null,
    color: hintTex ? 0xffffff : 0xfff0c8,
    transparent: true,
    opacity: 0.92,
    depthTest: false,
    depthWrite: false,
    toneMapped: false
  });
  const hint = new THREE.Sprite(hintMat);
  hint.name = 'aquariumOctopusHint';
  hint.renderOrder = 20;
  hint.position.set(0, AQUARIUM_OCTOPUS_HINT_LOCAL_Y, 0);
  hint.scale.set(HINT_SIZE.w, HINT_SIZE.h, 1);
  hint.userData.pickRole = AQUARIUM_OCTOPUS_PICK_ROLE;
  group.add(hint);

  const pickMat = new THREE.MeshBasicMaterial({
    transparent: true,
    opacity: 0,
    depthWrite: false
  });
  const pick = new THREE.Mesh(new THREE.SphereGeometry(PICK_RADIUS, 12, 10), pickMat);
  pick.name = 'aquariumOctopusPick';
  pick.userData.pickRole = AQUARIUM_OCTOPUS_PICK_ROLE;
  group.add(pick);

  const highlightMats = collectHighlightMats(group);
  const state = {
    group,
    visual,
    hint,
    tentacles,
    bubbles,
    highlightMats,
    glow,
    pick,
    mats,
    hovered: false,
    highlightUntil: 0,
    baseY: AQUARIUM_OCTOPUS_POSITION.y
  };
  group.userData.applyHighlight = (on) => applyAquariumOctopusHighlight(state, on);
  group.userData.octopusState = state;

  if (parent && typeof parent.add === 'function') parent.add(group);
  return state;
}

export function applyAquariumOctopusHighlight(octopus, on) {
  if (!octopus) return;
  octopus.hovered = !!on;
  const visual = octopus.visual;
  if (visual) {
    const s = on ? 1.12 : 1;
    visual.scale.set(s, s, s);
  }
  const mats = octopus.highlightMats || [];
  for (let i = 0; i < mats.length; i++) {
    const m = mats[i];
    if (!m || !m.emissive) continue;
    m.emissiveIntensity = on ? 0.62 : (m === (octopus.mats && octopus.mats.belly) ? 0.18 : 0.3);
  }
  if (octopus.glow && octopus.glow.material) {
    octopus.glow.material.opacity = on ? 0.38 : 0.2;
  }
  if (octopus.hint && octopus.hint.material) {
    octopus.hint.material.opacity = on ? 1 : 0.92;
  }
  if (octopus.hint) {
    const hs = on ? 1.08 : 1;
    octopus.hint.scale.set(HINT_SIZE.w * hs, HINT_SIZE.h * hs, 1);
  }
}

export function updateAquariumOctopus(octopus, t, opts) {
  if (!octopus || !octopus.visual) return;
  const reduced = !!(opts && opts.reducedMotion);
  const now = typeof performance !== 'undefined' && performance.now ? performance.now() : 0;
  const hoverOn = !!(octopus.hovered || (octopus.highlightUntil && now < octopus.highlightUntil));
  if (octopus.group && octopus.group.userData && typeof octopus.group.userData.applyHighlight === 'function') {
    // hover 狀態由 applyAquariumOctopusHighlight 負責；這裡只做游動。
  }
  const time = reduced ? 0 : t;
  const bob = Math.sin(time * 0.85) * 0.04;
  const swayX = Math.sin(time * 0.32) * 0.03;
  const swayZ = Math.cos(time * 0.27) * 0.025;
  octopus.visual.position.set(swayX, bob, swayZ);
  const baseX = octopus.visual.userData.baseRotX != null ? octopus.visual.userData.baseRotX : -0.55;
  octopus.visual.rotation.y = Math.sin(time * 0.4) * 0.28;
  octopus.visual.rotation.z = Math.sin(time * 0.55) * 0.06;
  octopus.visual.rotation.x = baseX + Math.sin(time * 0.5) * 0.05;

  const tentacles = octopus.tentacles || [];
  for (let i = 0; i < tentacles.length; i++) {
    const ten = tentacles[i];
    const ang = ten.userData.baseAngle;
    const phase = ten.userData.phase;
    const wave = Math.sin(time * 1.55 + phase) * (reduced ? 0 : 0.55);
    const curl = 0.35 + Math.sin(time * 0.9 + phase * 0.5) * (reduced ? 0 : 0.18);
    ten.rotation.set(
      Math.cos(ang) * 0.55 + wave * 0.25,
      0,
      Math.sin(ang) * 0.55 + wave * 0.35
    );
    const segs = ten.userData.segs || [];
    for (let s = 0; s < segs.length; s++) {
      const joint = segs[s].children && segs[s].children[0];
      if (!joint) continue;
      const w = Math.sin(time * 1.8 + phase + s * 0.7) * (reduced ? 0 : 0.45);
      joint.rotation.x = curl * 0.35 + w * 0.2;
      joint.rotation.z = w * 0.55;
    }
  }

  const bubbles = octopus.bubbles || [];
  for (let i = 0; i < bubbles.length; i++) {
    const b = bubbles[i];
    const speed = b.userData.speed || 0.1;
    const phase = b.userData.phase || 0;
    const radius = b.userData.radius || 0.06;
    let y;
    if (reduced) {
      y = 0.1 + (i * 0.05);
    } else {
      const cycle = 0.85;
      const u = ((time * speed + phase) % cycle) / cycle;
      y = 0.06 + u * 0.28;
      if (b.material && b.material.opacity != null) {
        b.material = b.material; // shared mat: don't mutate per bubble opacity
      }
    }
    b.position.set(Math.cos(phase + time * 0.6) * radius * 0.6, y, 0.05 + Math.sin(phase + time * 0.5) * radius * 0.4);
    if (b.material && 'opacity' in b.material && !reduced) {
      // shared material; leave opacity alone
    }
    const fade = reduced ? 1 : Math.max(0.15, 1 - (y - 0.06) / 0.28);
    b.scale.setScalar((0.01 + (i % 3) * 0.005) * (0.7 + fade * 0.3));
  }

  if (octopus.hint) {
    const pulse = reduced ? 0 : Math.sin(time * 1.2) * 0.015;
    octopus.hint.position.y = AQUARIUM_OCTOPUS_HINT_LOCAL_Y + pulse + Math.max(0, bob);
  }
  void hoverOn;
}

export function aquariumOctopusPickRadius() {
  return PICK_RADIUS;
}
