/** 水族箱內游泳：純邏輯（可 node:test），不依賴 Three。 */

import { FLOOR_SIZE } from './private-team-scene-room.js';
import { PRIVATE_TEAM_TUB_SHELL_BOTTOM_Y } from './private-team-scene-aquarium.js';
import { PRIVATE_TEAM_REEFS, privateTeamReefRadiusAtY } from './private-team-scene-reef.js';
import { parseSecretaryOutfitId } from './private-team-secretary-outfit.js';

export const SWIM_SPEED = 1.05;
export const SWIM_VERTICAL_SPEED = 0.85;
export const SWIM_BODY_RADIUS = 0.3;
export const SWIM_STROKE_MS = 280;
export const SWIM_SPRITE_HEIGHT = 0.82;
export const DESK_CHAIR_SPRITE_URL = '/assets/private-team/secretary-desk-chair.webp';
/** 留守椅子立繪高度（含椅腳），對齊浴缸座位附近的地板。 */
export const DESK_CHAIR_SPRITE_HEIGHT = 1.12;

export function secretarySwimSpriteUrl(outfitId, frame) {
  const id = parseSecretaryOutfitId(outfitId);
  const which = frame === 'b' || frame === 'swimB' ? 'b' : 'a';
  const prefix = id === 'stage' ? 'secretary-stage-swim-' : 'secretary-swim-';
  return '/assets/private-team/' + prefix + which + '.webp';
}

export function secretarySwimSpriteUrlsForOutfit(outfitId) {
  return [secretarySwimSpriteUrl(outfitId, 'a'), secretarySwimSpriteUrl(outfitId, 'b')];
}

export function shouldParkDeskChair(fromLounge) {
  return !fromLounge;
}

export function defaultSwimBounds(waterY) {
  const inner = FLOOR_SIZE - 0.22;
  const wall = 0.018;
  const margin = 0.22;
  const half = inner / 2 - wall - margin;
  const wy = Number(waterY);
  const top = (Number.isFinite(wy) ? wy : 0.028) - 0.18;
  return {
    minX: -half,
    maxX: half,
    minZ: 0.04 - half,
    maxZ: 0.04 + half,
    minY: PRIVATE_TEAM_TUB_SHELL_BOTTOM_Y + 0.02 + 0.26,
    maxY: top
  };
}

export function clampSwimPosition(pos, bounds, radius) {
  const r = Number.isFinite(radius) ? Math.max(0, radius) : SWIM_BODY_RADIUS;
  const b = bounds || defaultSwimBounds();
  const x = Math.min(b.maxX - r, Math.max(b.minX + r, Number(pos && pos.x) || 0));
  const y = Math.min(b.maxY, Math.max(b.minY, Number(pos && pos.y) || 0));
  const z = Math.min(b.maxZ - r, Math.max(b.minZ + r, Number(pos && pos.z) || 0));
  return { x, y, z };
}

/** 輕推開石礁（保持高度），再夾回缸壁。會回傳新物件，不改傳入的 pos。 */
export function avoidSwimReefs(pos, radius, reefs) {
  const r = Number.isFinite(radius) ? Math.max(0, radius) : SWIM_BODY_RADIUS;
  const list = reefs || PRIVATE_TEAM_REEFS;
  const p = { x: Number(pos && pos.x) || 0, y: Number(pos && pos.y) || 0, z: Number(pos && pos.z) || 0 };
  for (let pass = 0; pass < 2; pass++) {
    for (let i = 0; i < list.length; i++) {
      const rf = list[i];
      const rad = privateTeamReefRadiusAtY(rf, p.y - 0.08);
      if (rad <= 0) continue;
      const want = rad + r * 0.65;
      let dx = p.x - rf.x;
      let dz = p.z - rf.z;
      const d = Math.hypot(dx, dz);
      if (d >= want) continue;
      if (d < 1e-6) {
        dx = 1;
        dz = 0;
      } else {
        dx /= d;
        dz /= d;
      }
      p.x = rf.x + dx * want;
      p.z = rf.z + dz * want;
    }
  }
  return p;
}

export function swimWorldDelta(input, dtSec, camForward, camRight, speed, vSpeed) {
  const dt = Number(dtSec);
  const t = Number.isFinite(dt) && dt > 0 ? Math.min(0.08, dt) : 0;
  const ix = Number(input && input.x) || 0;
  const iy = Number(input && input.y) || 0;
  const iz = Number(input && input.z) || 0;
  const fw = camForward || { x: 0, z: -1 };
  const rt = camRight || { x: 1, z: 0 };
  let vx = (Number(rt.x) || 0) * ix + (Number(fw.x) || 0) * iz;
  let vz = (Number(rt.z) || 0) * ix + (Number(fw.z) || 0) * iz;
  const h = Math.hypot(vx, vz);
  if (h > 1) {
    vx /= h;
    vz /= h;
  }
  const sp = Number.isFinite(speed) ? speed : SWIM_SPEED;
  const vp = Number.isFinite(vSpeed) ? vSpeed : SWIM_VERTICAL_SPEED;
  return { x: vx * sp * t, y: iy * vp * t, z: vz * sp * t };
}

export function applySwimMovement(pos, input, dtSec, bounds, opts) {
  const o = opts || {};
  const delta = swimWorldDelta(input, dtSec, o.camForward, o.camRight, o.speed, o.vSpeed);
  const next = {
    x: (Number(pos && pos.x) || 0) + delta.x,
    y: (Number(pos && pos.y) || 0) + delta.y,
    z: (Number(pos && pos.z) || 0) + delta.z
  };
  const r = Number.isFinite(o.radius) ? o.radius : SWIM_BODY_RADIUS;
  const b = bounds || defaultSwimBounds(o.waterY);
  const afterReef = avoidSwimReefs(next, r, o.reefs);
  return clampSwimPosition(afterReef, b, r);
}

export function swimFlipFromVelocity(vx, vz, camRight, prevFlip) {
  const along = (Number(vx) || 0) * (Number(camRight && camRight.x) || 0) + (Number(vz) || 0) * (Number(camRight && camRight.z) || 0);
  if (Math.abs(along) < 0.015) return !!prevFlip;
  return along < 0;
}

export function swimBobY(elapsedMs, reduced) {
  if (reduced) return 0;
  const t = (Number(elapsedMs) || 0) / 1000;
  return 0.045 * Math.sin(t * Math.PI * 2 * 0.55);
}

export function swimStrokeFrame(elapsedMs, moving) {
  const period = moving ? SWIM_STROKE_MS : SWIM_STROKE_MS * 2.2;
  if (!(period > 0)) return 'a';
  return Math.floor((Math.max(0, Number(elapsedMs) || 0) / period) % 2) === 0 ? 'a' : 'b';
}

export function swimInputFromKeySet(keys) {
  const has = (code) => !!(keys && (keys.has ? keys.has(code) : keys[code]));
  let x = 0;
  let y = 0;
  let z = 0;
  if (has('KeyD') || has('ArrowRight')) x += 1;
  if (has('KeyA') || has('ArrowLeft')) x -= 1;
  if (has('KeyW') || has('ArrowUp')) z += 1;
  if (has('KeyS') || has('ArrowDown')) z -= 1;
  if (has('Space') || has('KeyE')) y += 1;
  if (has('ShiftLeft') || has('ShiftRight') || has('KeyQ')) y -= 1;
  return { x, y, z };
}

export function isEditableKeyboardTarget(target) {
  if (!target) return false;
  const tag = String(target.tagName || target.nodeName || '').toLowerCase();
  if (tag === 'input' || tag === 'textarea' || tag === 'select') return true;
  if (target.isContentEditable) return true;
  const ce = target.getAttribute && target.getAttribute('contenteditable');
  return ce === '' || ce === 'true';
}

export function lerpSwimCameraLook(look, target, t) {
  const u = Number(t);
  const k = Number.isFinite(u) ? Math.min(1, Math.max(0, u)) : 0;
  return {
    x: (Number(look && look.x) || 0) + ((Number(target && target.x) || 0) - (Number(look && look.x) || 0)) * k,
    y: (Number(look && look.y) || 0) + ((Number(target && target.y) || 0) - (Number(look && look.y) || 0)) * k,
    z: (Number(look && look.z) || 0) + ((Number(target && target.z) || 0) - (Number(look && look.z) || 0)) * k
  };
}

/** 水平輕跟係數；只作用在 look 的 x／z，不跟著人的深度走。 */
export const SWIM_CAM_FOLLOW = 0.12;
/** 桌機略降視點，讓整缸進畫面。 */
export const SWIM_CAM_LOOK_DROP = 1.35;
/** 窄螢幕直向對準水缸中段，房間留在畫面上緣。 */
export const SWIM_CAM_LOOK_DROP_NARROW = 2.2;
/** 桌機很淺的下俯，不要再用 -0.58／-0.78 的俯視。 */
export const SWIM_CAM_PITCH = -0.12;
export const SWIM_CAM_PITCH_NARROW = -0.18;
/** 相對該視窗預設距離再略為拉遠，讓整缸高於方向盤、仍夠大。 */
export const SWIM_CAM_ZOOM_EXTRA = 0.1;
export const SWIM_CAM_ZOOM_EXTRA_NARROW = 0.08;
/** 單元測試用：游泳取景的俯仰絕對值不得超過這個值。 */
export const SWIM_CAM_MAX_PITCH_ABS = 0.28;

export function swimCameraFraming(pos, homeLook, opts) {
  const narrow = !!(opts && opts.narrowPortrait);
  const drop = narrow ? SWIM_CAM_LOOK_DROP_NARROW : SWIM_CAM_LOOK_DROP;
  const hx = Number(homeLook && homeLook.x) || 0;
  const hy = Number(homeLook && homeLook.y) || 0;
  const hz = Number(homeLook && homeLook.z) || 0;
  const defaultYaw = Number(opts && opts.defaultYaw);
  const defaultZoom = Number(opts && opts.defaultZoom);
  const baseZoom = Number.isFinite(defaultZoom) ? defaultZoom : narrow ? 1.52 : 1;
  const extra = narrow ? SWIM_CAM_ZOOM_EXTRA_NARROW : SWIM_CAM_ZOOM_EXTRA;
  return {
    look: {
      x: hx + (Number(pos && pos.x) || 0) * SWIM_CAM_FOLLOW,
      y: hy - drop,
      z: hz + (Number(pos && pos.z) || 0) * SWIM_CAM_FOLLOW
    },
    pitch: narrow ? SWIM_CAM_PITCH_NARROW : SWIM_CAM_PITCH,
    yaw: Number.isFinite(defaultYaw) ? defaultYaw : 0,
    zoom: baseZoom + extra
  };
}

/** 舊名：只回 look。不再把 y 對準游泳深度，避免變成俯視。 */
export function swimLookTarget(pos, homeLook, opts) {
  return swimCameraFraming(pos, homeLook, opts).look;
}

const SWIM_CAM_BLEND_PER_SEC = 2.4;
const SWIM_CAM_SETTLE = 0.01;

export function stepSwimCamera(state, pos, homeLook, opts) {
  const k = Math.min(1, ((Number(opts && opts.dtMs) || 16) / 1000) * SWIM_CAM_BLEND_PER_SEC);
  const home = {
    x: Number(homeLook && homeLook.x) || 0,
    y: Number(homeLook && homeLook.y) || 0,
    z: Number(homeLook && homeLook.z) || 0
  };
  const narrow = !!(opts && opts.narrowPortrait);
  const homeYaw = Number.isFinite(opts && opts.defaultYaw) ? Number(opts.defaultYaw) : 0;
  const homeZoom = Number.isFinite(opts && opts.defaultZoom) ? Number(opts.defaultZoom) : narrow ? 1.52 : 1;
  const next = {
    look: {
      x: Number(state && state.look && state.look.x) || 0,
      y: Number(state && state.look && state.look.y) || 0,
      z: Number(state && state.look && state.look.z) || 0
    },
    pitch: Number(state && state.pitch) || 0,
    yaw: Number(state && state.yaw) || 0,
    zoom: Number.isFinite(state && state.zoom) ? Number(state.zoom) : homeZoom,
    userAdjustedOrbit: !!(state && state.userAdjustedOrbit),
    userAdjustedZoom: !!(state && state.userAdjustedZoom),
    active: !!(state && state.active)
  };
  const swimming =
    !!pos && Number.isFinite(pos.x) && Number.isFinite(pos.y) && Number.isFinite(pos.z);
  if (swimming) {
    if (!next.active) {
      next.userAdjustedOrbit = false;
      next.userAdjustedZoom = false;
    }
    next.active = true;
    const framing = swimCameraFraming(pos, home, {
      narrowPortrait: narrow,
      defaultYaw: homeYaw,
      defaultZoom: homeZoom
    });
    if (!next.userAdjustedOrbit) {
      next.look = lerpSwimCameraLook(next.look, framing.look, k);
      next.pitch = next.pitch + (framing.pitch - next.pitch) * k;
      next.yaw = next.yaw + (framing.yaw - next.yaw) * k;
    }
    if (!next.userAdjustedZoom) {
      next.zoom = next.zoom + (framing.zoom - next.zoom) * k;
    }
    return next;
  }
  if (!next.active) return next;
  next.look = lerpSwimCameraLook(next.look, home, k);
  next.pitch = next.pitch + (0 - next.pitch) * k;
  next.yaw = next.yaw + (homeYaw - next.yaw) * k;
  next.zoom = next.zoom + (homeZoom - next.zoom) * k;
  if (
    Math.abs(next.look.x - home.x) < SWIM_CAM_SETTLE &&
    Math.abs(next.look.y - home.y) < SWIM_CAM_SETTLE &&
    Math.abs(next.look.z - home.z) < SWIM_CAM_SETTLE &&
    Math.abs(next.pitch) < SWIM_CAM_SETTLE
  ) {
    next.look = { x: home.x, y: home.y, z: home.z };
    next.pitch = 0;
    next.yaw = homeYaw;
    next.zoom = homeZoom;
    next.userAdjustedOrbit = false;
    next.userAdjustedZoom = false;
    next.active = false;
  }
  return next;
}

export function isSwimKeyCode(code) {
  return (
    code === 'KeyW' ||
    code === 'KeyA' ||
    code === 'KeyS' ||
    code === 'KeyD' ||
    code === 'ArrowUp' ||
    code === 'ArrowDown' ||
    code === 'ArrowLeft' ||
    code === 'ArrowRight' ||
    code === 'Space' ||
    code === 'KeyE' ||
    code === 'KeyQ' ||
    code === 'ShiftLeft' ||
    code === 'ShiftRight'
  );
}
