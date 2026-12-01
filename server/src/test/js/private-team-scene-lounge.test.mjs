import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule, readPrivateTeamSceneBundle } from './load-public-module.mjs';

const sceneSrc = readPrivateTeamSceneBundle();

/** 浴缸外緣半寬（private-team-scene.js TUB_HW），右緣世界 X ≈ 0.84 */
const TUB_RIGHT_EDGE_X = 0.84;

/** 多邊形（順時針角點）邊上取樣到軸對齊矩形的最短距離；有點落在矩形內回傳 0。 */
function polyRectGap(L, corners, rect) {
  let best = Infinity;
  for (let i = 0; i < corners.length; i++) {
    const a = corners[i];
    const b = corners[(i + 1) % corners.length];
    for (let k = 0; k <= 100; k++) {
      const t = k / 100;
      best = Math.min(best, L.distancePointToRect(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t, rect));
    }
  }
  return best;
}

test('休憩區家具名稱與秘書沙發錨點', async () => {
  const {
    SECRETARY_SOFA_POSITION,
    SECRETARY_SHADOW_SOFA,
    SECRETARY_BUBBLE_SOFA,
    SECRETARY_STAGE_SOFA_SCALE,
    SECRETARY_DEFAULT_SOFA_SCALE,
    SECRETARY_DEFAULT_SOFA_OFFSET,
    secretarySofaShadowLocal,
    SECRETARY_STAGE_SOFA_OFFSET,
    SECRETARY_SOFA_DEPTH_CLEAR,
    sofaForwardWorldOffset,
    secretarySofaPlacementForOutfit,
    SOFA_HALF_WIDTH_X,
    SOFA_ARM_RADIUS,
    SOFA_WORLD_SCALE_X,
    vinylShouldSpin
  } = await loadPublicModule('private-team-scene-lounge.js');
  assert.deepEqual(SECRETARY_SOFA_POSITION, { x: 1.28, y: 0, z: -0.3 });
  assert.deepEqual(SECRETARY_SHADOW_SOFA, { x: -0.03, y: 0.072, z: 0.16 });
  // 氣泡移到秘書左側（朝水缸方向），不再蓋住唱片機與 ♪ 提示（#925）。
  assert.ok(Math.abs(SECRETARY_BUBBLE_SOFA.x - 0.82) < 1e-9);
  assert.ok(Math.abs(SECRETARY_BUBBLE_SOFA.z - 0.2) < 1e-9);
  void SOFA_HALF_WIDTH_X;
  void SOFA_ARM_RADIUS;
  void SOFA_WORLD_SCALE_X;
  void TUB_RIGHT_EDGE_X;
  const defSofa = secretarySofaPlacementForOutfit('default');
  const stagePlaceForShadow = secretarySofaPlacementForOutfit('stage');
  const sofaFwd = sofaForwardWorldOffset(SECRETARY_SOFA_DEPTH_CLEAR);
  assert.equal(defSofa.scale, SECRETARY_DEFAULT_SOFA_SCALE);
  assert.ok(defSofa.scale > 0 && defSofa.scale < 1, '預設服立繪已去背，需縮小坐上座墊');
  assert.equal(defSofa.position.x, SECRETARY_SOFA_POSITION.x + SECRETARY_DEFAULT_SOFA_OFFSET.x + sofaFwd.x);
  assert.equal(defSofa.position.y, SECRETARY_SOFA_POSITION.y + SECRETARY_DEFAULT_SOFA_OFFSET.y);
  assert.equal(defSofa.position.z, SECRETARY_SOFA_POSITION.z + SECRETARY_DEFAULT_SOFA_OFFSET.z + sofaFwd.z);
  const shadowLocal = secretarySofaShadowLocal(stagePlaceForShadow);
  assert.ok(Number.isFinite(shadowLocal.x) && Number.isFinite(shadowLocal.z));
  // 陰影的世界高度要貼著地毯，不能因立繪下移而沉進地板
  assert.ok(stagePlaceForShadow.position.y + shadowLocal.y * stagePlaceForShadow.scale > 0.04);
  assert.equal(defSofa.bubble.x, SECRETARY_BUBBLE_SOFA.x);
  const stageSofa = secretarySofaPlacementForOutfit('stage');
  assert.equal(stageSofa.scale, SECRETARY_STAGE_SOFA_SCALE);
  assert.ok(stageSofa.scale > 0 && stageSofa.scale < 1);
  assert.equal(stageSofa.position.x, SECRETARY_SOFA_POSITION.x + SECRETARY_STAGE_SOFA_OFFSET.x + sofaFwd.x);
  assert.equal(stageSofa.position.y, SECRETARY_SOFA_POSITION.y + SECRETARY_STAGE_SOFA_OFFSET.y);
  assert.equal(stageSofa.position.z, SECRETARY_SOFA_POSITION.z + SECRETARY_STAGE_SOFA_OFFSET.z + sofaFwd.z);
  assert.notDeepEqual(stageSofa.position, SECRETARY_SOFA_POSITION);
  assert.deepEqual(secretarySofaPlacementForOutfit('nope').position, defSofa.position);
  assert.equal(vinylShouldSpin('待命中', false), true);
  assert.equal(vinylShouldSpin('工作中', false), false);
  assert.equal(vinylShouldSpin('休息中', true), false);
  const src = sceneSrc;
  assert.match(src, /name = '焦糖棕皮沙發'/);
  assert.match(src, /name = 'walnutSideboard'/);
  assert.match(src, /name = 'vinylTurntable'/);
  assert.match(src, /platter\.name = 'vinylDisc'/);
  assert.match(src, /tickVinylSpin/);
  assert.match(src, /platter\.rotation\.y/);
  assert.match(src, /makeLeatherGrainTexture/);
  assert.match(src, /makeWalnutWoodTexture/);
  assert.match(src, /vinylRecordSleeve/);
  assert.match(src, /sofaRollArm/);
  assert.match(src, /sofaBackCushion/);
  assert.match(src, /sofaSeatCushion/);
  assert.match(src, /makeRugColorTexture/);
});

test('沙發立繪沿朝向推到座墊與扶手前，避免 3D 深度穿模', async () => {
  const {
    secretarySofaPlacementForOutfit,
    SECRETARY_SOFA_POSITION,
    SECRETARY_SOFA_DEPTH_CLEAR,
    sofaForwardWorldOffset,
    rotateAboutSofaSeat,
    SOFA_YAW,
    SOFA_WORLD_SCALE_Z
  } = await loadPublicModule('private-team-scene-lounge.js');
  assert.ok(SECRETARY_SOFA_DEPTH_CLEAR >= 0.18, '往前推的距離要超過座墊前緣');
  const sofaGrp = rotateAboutSofaSeat(SECRETARY_SOFA_POSITION.x, SECRETARY_SOFA_POSITION.z);
  const c = Math.cos(SOFA_YAW);
  const s = Math.sin(SOFA_YAW);
  // 座墊滾邊本地 z≈0.226、扶手前緣約 0.22（見 addLoungeFurnishings）
  const seatFrontLocalZ = 0.226;
  for (const id of ['default', 'stage']) {
    const p = secretarySofaPlacementForOutfit(id);
    const dx = p.position.x - sofaGrp.x;
    const dz = p.position.z - sofaGrp.z;
    const localZ = (dx * s + dz * c) / SOFA_WORLD_SCALE_Z;
    assert.ok(
      localZ > seatFrontLocalZ + 0.05,
      id + ' 立繪平面應在座墊前緣前面，localZ=' + localZ
    );
  }
  const fwd = sofaForwardWorldOffset(SECRETARY_SOFA_DEPTH_CLEAR);
  assert.ok(Math.abs(fwd.x - Math.sin(SOFA_YAW) * SECRETARY_SOFA_DEPTH_CLEAR) < 1e-12);
  assert.ok(Math.abs(fwd.z - Math.cos(SOFA_YAW) * SECRETARY_SOFA_DEPTH_CLEAR) < 1e-12);
});

test('場景在沙發姿勢依服裝套用相對偏移，且不寫死沙發錨點', () => {
  const src = sceneSrc;
  assert.match(src, /secretarySofaPlacementForOutfit\(sceneState\.secretaryOutfitId\)/);
  assert.match(src, /secretaryRoot\.scale\.set\(sc, sc, sc\)/);
  assert.match(src, /\[px, py, pz, scale\]\.every\(Number\.isFinite\)/);
  assert.match(src, /secretaryRoot\.scale\.set\(SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE\)/);
  assert.doesNotMatch(src, /SECRETARY_STAGE_SOFA_POSITION/);
});

test('訪客／無效服裝的沙發擺位永遠是有限數字', async () => {
  const {
    secretarySofaPlacementForOutfit,
    SECRETARY_SOFA_POSITION,
    SECRETARY_DEFAULT_SOFA_SCALE,
    SECRETARY_DEFAULT_SOFA_OFFSET,
    SECRETARY_SOFA_DEPTH_CLEAR,
    sofaForwardWorldOffset
  } = await loadPublicModule(
    'private-team-scene-lounge.js'
  );
  const samples = [undefined, null, '', 'default', 'stage', 'STAGE', 'foo', 0, {}, '  stage  '];
  for (const id of samples) {
    const place = secretarySofaPlacementForOutfit(id);
    assert.equal(typeof place.scale, 'number');
    assert.ok(Number.isFinite(place.scale) && place.scale > 0, String(id) + ' scale');
    for (const axis of ['x', 'y', 'z']) {
      assert.ok(Number.isFinite(place.position[axis]), String(id) + ' pos.' + axis);
    }
    assert.ok(Number.isFinite(place.bubble.x), String(id) + ' bubble.x');
    assert.ok(Number.isFinite(place.bubble.z), String(id) + ' bubble.z');
    if (place.bubble.y != null) {
      assert.ok(Number.isFinite(place.bubble.y), String(id) + ' bubble.y');
    }
  }
  const def = secretarySofaPlacementForOutfit('default');
  const visitor = secretarySofaPlacementForOutfit(undefined);
  assert.deepEqual(visitor, def);
  assert.equal(visitor.scale, SECRETARY_DEFAULT_SOFA_SCALE);
  const visitorFwd = sofaForwardWorldOffset(SECRETARY_SOFA_DEPTH_CLEAR);
  assert.equal(visitor.position.x, SECRETARY_SOFA_POSITION.x + SECRETARY_DEFAULT_SOFA_OFFSET.x + visitorFwd.x);
  assert.deepEqual(secretarySofaPlacementForOutfit(''), def);
  assert.deepEqual(secretarySofaPlacementForOutfit('foo'), def);
});

test('浴缸佔地常數與場景原始碼的 TUB_* 一致', async () => {
  const { LOUNGE_TUB_FOOTPRINT } = await loadPublicModule('private-team-scene-lounge.js');
  const num = (name) => {
    const m = sceneSrc.match(new RegExp('const ' + name + ' = (-?[0-9.]+);'));
    assert.ok(m, name);
    return Number(m[1]);
  };
  assert.equal(LOUNGE_TUB_FOOTPRINT.cx, num('TUB_CX'));
  assert.equal(LOUNGE_TUB_FOOTPRINT.cz, num('TUB_CZ'));
  // 外緣滾邊（+0.03）與地板收邊（+0.04／+0.038）
  assert.ok(Math.abs(LOUNGE_TUB_FOOTPRINT.hw - (num('TUB_HW') + 0.04)) < 1e-9);
  assert.ok(Math.abs(LOUNGE_TUB_FOOTPRINT.hd - (num('TUB_HD') + 0.04)) < 1e-9);
  assert.match(sceneSrc, /export const FLOOR_SIZE = 3\.6;/);
});

test('休憩區家具彼此不重疊、浴缸與沙發之間留有通道，家具都在地板內', async () => {
  const L = await loadPublicModule('private-team-scene-lounge.js');
  const f = L.loungeObstacleFootprints();
  const names = Object.keys(f);
  for (let i = 0; i < names.length; i++) {
    for (let j = i + 1; j < names.length; j++) {
      // 沙發轉了角度，外接矩形太保守；沙發相關配對改用多邊形（下方）。
      if (names[i] === 'sofa' || names[j] === 'sofa') continue;
      const gap = L.rectGap(f[names[i]], f[names[j]]);
      assert.ok(gap > 0, names[i] + ' 與 ' + names[j] + ' 重疊');
    }
  }
  const sofaPoly = L.loungeSofaCorners();
  for (const c of sofaPoly) {
    assert.ok(Math.abs(c.x) <= L.LOUNGE_FLOOR_HALF && Math.abs(c.z) <= L.LOUNGE_FLOOR_HALF, '沙發轉向後超出地板');
  }
  for (const name of Object.keys(f)) {
    if (name === 'sofa') continue;
    const r = f[name];
    assert.ok(Math.abs(r.cx) + r.hw <= L.LOUNGE_FLOOR_HALF, name + ' X 超出地板');
    assert.ok(Math.abs(r.cz) + r.hd <= L.LOUNGE_FLOOR_HALF, name + ' Z 超出地板');
    assert.ok(polyRectGap(L, sofaPoly, r) > 0, '沙發與 ' + name + ' 重疊');
  }
  // 浴缸右緣與沙發左緣的通道至少一個肩寬的一半多一點
  assert.ok(polyRectGap(L, sofaPoly, f.tub) >= 0.1, '浴缸與沙發太近：' + polyRectGap(L, sofaPoly, f.tub));
  // 盆栽離浴缸與沙發都至少一個身體半徑，不再卡在兩者之間
  assert.ok(L.rectGap(f.plant, f.tub) >= L.SECRETARY_ROUTE_BODY_RADIUS);
  assert.ok(polyRectGap(L, sofaPoly, f.plant) >= L.SECRETARY_ROUTE_BODY_RADIUS);
  assert.ok(polyRectGap(L, sofaPoly, f.lamp) >= 0.05);
  // 地毯貼地：轉向後四個角都在地板內，邊緣不能壓到浴缸。
  const rugPoly = L.loungeRugCorners();
  for (const c of rugPoly) {
    assert.ok(Math.abs(c.x) <= L.LOUNGE_FLOOR_HALF && Math.abs(c.z) <= L.LOUNGE_FLOOR_HALF, '地毯超出地板');
  }
  assert.ok(polyRectGap(L, rugPoly, f.tub) > 0, '地毯壓到浴缸');
});

test('秘書浴缸到沙發的路線點與整段線段都離家具有淨空', async () => {
  const L = await loadPublicModule('private-team-scene-lounge.js');
  const f = L.loungeObstacleFootprints();
  const need = L.SECRETARY_ROUTE_BODY_RADIUS + 0.06;
  const route = L.SECRETARY_LOUNGE_ROUTE;
  assert.ok(route.length >= 3);
  const check = (x, z, label) => {
    assert.ok(Math.abs(x) <= L.LOUNGE_FLOOR_HALF - L.SECRETARY_ROUTE_BODY_RADIUS, label + ' 超出地板 X');
    assert.ok(Math.abs(z) <= L.LOUNGE_FLOOR_HALF - L.SECRETARY_ROUTE_BODY_RADIUS, label + ' 超出地板 Z');
    const sofaD = polyRectGap(L, [{ x, z }], { cx: 0, cz: 0, hw: 0, hd: 0 });
    void sofaD;
    for (const [name, rect] of Object.entries(f)) {
      if (name === 'sofa') continue;
      const d = L.distancePointToRect(x, z, rect);
      assert.ok(d >= need, label + ' 離 ' + name + ' 只有 ' + d.toFixed(3) + '，需要 ' + need.toFixed(3));
    }
    const pd = polyRectGap(L, L.loungeSofaCorners(), { cx: x, cz: z, hw: 0, hd: 0 });
    assert.ok(pd >= need, label + ' 離沙發只有 ' + pd.toFixed(3));
  };
  for (let i = 0; i < route.length; i++) {
    check(route[i].x, route[i].z, route[i].name);
    if (i === 0) continue;
    const a = route[i - 1];
    const b = route[i];
    for (let k = 1; k < 20; k++) {
      const t = k / 20;
      check(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t, a.name + '→' + b.name + ' @' + t);
    }
  }
  // 起點在浴缸右側、終點在沙發前方
  assert.ok(route[0].x > f.tub.cx + f.tub.hw);
  const last = route[route.length - 1];
  assert.ok(last.z > f.sofa.cz, '終點在沙發前方');
  assert.ok(last.x > f.sofa.cx - f.sofa.hw && last.x < f.sofa.cx + f.sofa.hw);
});

test('舊配置（盆栽卡在浴缸與沙發之間）確實不合格，測試有抓到', async () => {
  const L = await loadPublicModule('private-team-scene-lounge.js');
  const f = L.loungeObstacleFootprints();
  const oldPlant = { cx: 0.84, cz: 0.0, hw: L.LOUNGE_MONSTERA_RADIUS, hd: L.LOUNGE_MONSTERA_RADIUS };
  assert.equal(L.rectGap(oldPlant, f.tub), 0, '舊盆栽位置與浴缸重疊');
});


test('泡澡與沙發上的秘書比例相近（差距不超過 25%）', async () => {
  const lounge = await loadPublicModule('private-team-scene-lounge.js');
  const r1 = lounge.SECRETARY_DEFAULT_SOFA_SCALE / lounge.SECRETARY_TUB_SCALE;
  const r2 = lounge.SECRETARY_STAGE_SOFA_SCALE / lounge.SECRETARY_TUB_SCALE;
  assert.ok(r1 > 0.75 && r1 < 1.25, 'default sofa/tub ratio ' + r1);
  assert.ok(r2 > 0.75 && r2 < 1.25 + 0.0001 + 0.0, 'stage sofa/tub ratio ' + r2);
  assert.ok(lounge.SECRETARY_TUB_ROOT_Y > lounge.SECRETARY_TUB_POSITION.y);
});

test('工作中秘書泡在水池裡打字（#1064 改回），沒有窗邊工作桌', async () => {
  const L = await loadPublicModule('private-team-scene-lounge.js');
  assert.equal(L.SECRETARY_TUB_POSITION, L.SECRETARY_WORK_POSITION);
  assert.equal(L.SECRETARY_WORK_POSITION, L.SECRETARY_POOL_ANCHOR);
  assert.ok(L.SECRETARY_WORK_POSITION.y < 0, '要沉在水面下，像泡在池子裡');
  const f = L.loungeObstacleFootprints();
  const at = { cx: L.SECRETARY_WORK_POSITION.x, cz: L.SECRETARY_WORK_POSITION.z, hw: 0.05, hd: 0.05 };
  assert.equal(L.rectGap(at, f.tub), 0, '工作位置要在水池裡');
  assert.equal(L.SECRETARY_WORK_FOOTPRINT, undefined);
  assert.deepEqual(L.SECRETARY_BUBBLE_WORK, { x: 0.56, z: 0.72 });
  assert.match(sceneSrc, /bathPillowTubAnchor\.position\.set\(SECRETARY_POOL_ANCHOR/);
  assert.doesNotMatch(sceneSrc, /buildSecretaryWorkDesk|private-team-scene-build-work-desk/);
  assert.match(sceneSrc, /grp\.position\.set\(0\.7, DIVE_GEOM_DEFAULTS\.floorY, 0\.18\)/);
  assert.doesNotMatch(sceneSrc, /setDeskChairVisible\(wantLounge\)/);
});
