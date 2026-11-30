import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const {
  OFFICE_PORTAL_POSITION,
  OFFICE_PORTAL_RADIUS,
  FLOOR2_PORTAL_POSITION,
  floor2PortalClearance,
  floor2PortalIsClear,
  PORTAL_HINT_BACK,
  PORTAL_HINT_GO,
  PORTAL_ROLE,
  PORTAL_ROLE_2F,
  PORTAL_ROLE_RETURN,
  isOfficePortalRole,
  isPortalRole,
  officePortalClearance,
  officePortalIsClear,
  pipelineReturnPortalPlacement,
  PIPELINE_RETURN_PORTAL,
  PIPELINE_RETURN_PORTAL_PORTRAIT,
  buildOfficePortal,
  buildPipelineReturnPortal
} = await loadPublicModule('private-team-scene-portal.js');

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

function read(rel) {
  return readFileSync(join(publicRoot, rel), 'utf8');
}

function assertNoGlow(root) {
  root.traverse((o) => {
    const mats = o.material ? (Array.isArray(o.material) ? o.material : [o.material]) : [];
    for (const mat of mats) {
      if (!mat) continue;
      if (mat.visible === false) continue;
      assert.notEqual(mat.blending, 2, o.name + ' 不該用加法混色發光');
      assert.ok(!(mat.emissiveIntensity > 0 && mat.emissive && mat.emissive.getHex && mat.emissive.getHex() !== 0), o.name + ' 不該有發光');
    }
  });
}

test('一樓老鼠擺在右前方空地，不擋樓梯、水池、畫卷、模特、留言板、秘書沙發', () => {
  const { x, z } = OFFICE_PORTAL_POSITION;
  assert.ok(x > 1.1 && z > 1.1, '要在房間右前方');
  assert.equal(officePortalIsClear(x, z, OFFICE_PORTAL_RADIUS), true);
  const g = officePortalClearance(x, z, OFFICE_PORTAL_RADIUS);
  for (const key of Object.keys(g)) {
    assert.ok(g[key] > 0, key + ' 間距應為正，實際 ' + g[key]);
  }
  assert.equal(officePortalIsClear(-1.2, 1.2, 0.2), false, '樓梯井應判定為碰撞');
  assert.equal(officePortalIsClear(0, 0.64, 0.2), false, '水池應判定為碰撞');
});

test('二樓衛生紙放在榻榻米右側、盆栽前方，預設鏡頭看得到且不擋模特', () => {
  const { x, z } = FLOOR2_PORTAL_POSITION;
  assert.ok(x > 0.70 && x < 1.2 && z < 0 && z > -0.8, '要在榻榻米右側、偏鏡頭內的空地');
  assert.equal(floor2PortalIsClear(x, z, OFFICE_PORTAL_RADIUS), true);
  const g = floor2PortalClearance(x, z, OFFICE_PORTAL_RADIUS);
  for (const key of Object.keys(g)) {
    assert.ok(g[key] > 0, key + ' 間距應為正，實際 ' + g[key]);
  }
  assert.equal(floor2PortalIsClear(0.05, 0.22, 0.2), false, '模特腳下應判定為碰撞');
});

test('角色與提示文案', () => {
  assert.equal(PORTAL_ROLE, 'pipeline-portal');
  assert.equal(PORTAL_ROLE_2F, '2f:pipeline-portal');
  assert.equal(PORTAL_ROLE_RETURN, 'pipeline-return');
  assert.equal(PORTAL_HINT_GO, '前往超時空');
  assert.equal(PORTAL_HINT_BACK, '返回辦公室');
  assert.equal(isOfficePortalRole(PORTAL_ROLE), true);
  assert.equal(isOfficePortalRole(PORTAL_ROLE_2F), true);
  assert.equal(isOfficePortalRole('2f:stairs'), false);
  assert.equal(isPortalRole(PORTAL_ROLE_RETURN), true);
});

test('超時空回程物件避開四聖獸與 Oki 浮台（橫式與直式），位置沿用 #1100', async () => {
  const room = await loadPublicModule('private-team-pipeline-room.js');
  const landOki = room.pipelinePadPlacement('oki', false);
  const landXuan = room.pipelinePadPlacement('xuanwu', false);
  const portOki = room.pipelinePadPlacement('oki', true);
  const portXuan = room.pipelinePadPlacement('xuanwu', true);
  const land = pipelineReturnPortalPlacement(false);
  const port = pipelineReturnPortalPlacement(true);
  assert.deepEqual(land, PIPELINE_RETURN_PORTAL);
  assert.deepEqual(port, PIPELINE_RETURN_PORTAL_PORTRAIT);
  const portalR = 0.48;
  const gap = (a, b, padR, pr) => Math.hypot(a.x - b.x, a.z - b.z) - padR - pr;
  assert.ok(gap(land, landOki, landOki.r, portalR * (land.s || 1)) > 0.4, '橫式離 Oki 浮台要有距離');
  assert.ok(gap(land, landXuan, landXuan.r, portalR * (land.s || 1)) > 0.4, '橫式離玄武浮台要有距離');
  assert.ok(gap(port, portOki, (portOki.r || 0.52) * (portOki.s || 1), portalR * (port.s || 1)) > 0.25, '直式離 Oki 浮台要有距離');
  assert.ok(gap(port, portXuan, (portXuan.r || 0.66) * (portXuan.s || 1), portalR * (port.s || 1)) > 0.25, '直式離玄武浮台要有距離');
  assert.ok(port.z > portXuan.z + 1.2 && port.y <= portXuan.y, '直式回程物件要在玄武浮台前方偏下，避免疊在人身上');
  assert.ok(port.s >= 1.2, '直式回程熱區要放大，方便點擊');
  const portalJs = read('js/private-team-scene-portal.js');
  assert.match(portalJs, /PORTAL_HINT_BACK/);
  assert.match(portalJs, /addInvisibleHit\(group, 'pipelineReturnHit', 0\.48/);
});

test('一樓是老鼠、二樓是衛生紙、超時空是內褲，都不發光', () => {
  const one = buildOfficePortal({ pickRole: PORTAL_ROLE });
  const two = buildOfficePortal({ pickRole: PORTAL_ROLE_2F, position: FLOOR2_PORTAL_POSITION });
  const ret = buildPipelineReturnPortal({ placement: PIPELINE_RETURN_PORTAL });
  assert.equal(one.group.name, 'officePortal');
  assert.ok(one.group.getObjectByName('officePortalMouse'));
  assert.ok(one.group.getObjectByName('officePortalBaseboard'));
  assert.ok(one.group.getObjectByName('officePortalMouseEarL'));
  assert.ok(one.group.getObjectByName('officePortalHit'));
  assert.equal(one.group.getObjectByName('officePortalTissue'), undefined);
  assert.ok(two.group.getObjectByName('officePortalTissue'));
  assert.equal(two.group.getObjectByName('officePortalMouse'), undefined);
  assert.ok(ret.group.getObjectByName('pipelineReturnPanties'));
  assert.ok(ret.group.getObjectByName('pipelineReturnBow'));
  assert.ok(ret.group.getObjectByName('pipelineReturnHit'));
  ret.group.getObjectByName('pipelineReturnPanties').traverse((o) => {
    const mats = o.material ? (Array.isArray(o.material) ? o.material : [o.material]) : [];
    for (const mat of mats) {
      if (!mat || mat.visible === false) continue;
      assert.equal(mat.type, 'MeshBasicMaterial', (o.name || 'mesh') + ' 在超時空要用無光材質');
    }
  });
  assert.ok(one.group.getObjectByName('officePortalMouse').scale.x >= 1.5, '一樓老鼠要略放大');
  assertNoGlow(one.group);
  assertNoGlow(two.group);
  assertNoGlow(ret.group);
  one.tick(1200, false);
  ret.tick(800, false);
  ret.tick(0, true);
  const ear = one.group.getObjectByName('officePortalMouseEarL');
  assert.ok(ear);
});

test('一樓／二樓接上點擊，超時空回程門呼叫 onExit', () => {
  const sceneJs = read('js/private-team-scene.js');
  const twoF = read('js/private-team-scene-2f.js');
  const input = read('js/private-team-scene-build-input.js');
  const page = read('js/private-team-page.js');
  const pipe = read('js/private-team-pipeline-room.js');
  const trans = read('js/private-team-transition.js');

  assert.match(sceneJs, /from '\.\/private-team-scene-portal\.js'/);
  assert.match(sceneJs, /buildOfficePortal\(\{ root, pickRole: PORTAL_ROLE \}\)/);
  assert.match(sceneJs, /clickables\.push\(officePortal\.group\)/);

  assert.match(twoF, /buildOfficePortal\(\{ root: group, pickRole: PORTAL_ROLE_2F, position: FLOOR2_PORTAL_POSITION \}\)/);
  assert.match(twoF, /clickables\.push\(floor2Portal\.group\)/);

  assert.match(input, /isOfficePortalRole\(target\)/);
  assert.match(input, /onActivate\('pipeline-portal'\)/);
  assert.match(input, /isOfficePortalRole\(hover\)[\s\S]{0,40}PORTAL_HINT_GO/);

  assert.match(page, /if \(target === 'pipeline-portal'\)/);
  assert.match(page, /goFloor\(3\)/);
  assert.match(page, /transition\.cover\('pipeline', build, \{ always: true \}\)/);
  assert.match(page, /onExit: \(\) => closePipelineRoom\(\{ transition: true \}\)/);
  assert.match(page, /transition\.cover\('pipelineExit'/);

  assert.match(pipe, /buildPipelineReturnPortal/);
  assert.match(pipe, /opts\.onExit\(\)/);
  assert.match(pipe, /PORTAL_HINT_BACK/);
  assert.match(trans, /pipeline: '前往超時空…'/);
  assert.match(trans, /pipelineExit: '返回辦公室…'/);
});

test('沒有新增 HUD 按鈕、常駐漂浮標籤、發光或垃圾桶', () => {
  const page = read('js/private-team-page.js');
  const portal = read('js/private-team-scene-portal.js');
  const pipe = read('js/private-team-pipeline-room.js');
  assert.doesNotMatch(page, /data-pt-portal-btn/);
  assert.doesNotMatch(portal, /傳送門/);
  assert.doesNotMatch(portal, /垃圾桶/);
  assert.doesNotMatch(portal, /AdditiveBlending/);
  assert.doesNotMatch(portal, /glowTexture/);
  assert.doesNotMatch(portal, /emissive/);
  assert.doesNotMatch(pipe, /pt-pipe-tag[\s\S]{0,80}返回辦公室/);
  assert.ok(!/from\s+['"]\/js\//.test(portal));
  assert.ok(!/onBeforeCompile\s*=\s*null/.test(portal));
});
