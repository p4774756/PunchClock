import assert from 'node:assert/strict';
import test from 'node:test';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const {
  OFFICE_PORTAL_POSITION,
  OFFICE_PORTAL_RADIUS,
  OFFICE_LEFT_WALL_INNER_X,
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
  buildPipelineReturnPortal,
  PIPELINE_RETURN_PANTIES_URL,
  PIPELINE_RETURN_PANTIES_ASPECT,
  PIPELINE_RETURN_PANTIES_SIZE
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

/** 與 private-team-scene.js 預設鏡頭一致，用來確認一樓老鼠在預設畫面內。 */
function officeDefaultNdc(x, y, z, width, height) {
  const camLook = { x: 0, y: 0.92, z: -0.08 };
  const camBase = { x: 3.25, y: 3.5, z: 4.15 };
  const narrow = width < 640 && height > width;
  const fov = narrow ? 50 : 42;
  const yaw = narrow ? -0.25 : 0;
  const zoom = narrow ? 1.52 : 1;
  let ox = camBase.x - camLook.x;
  let oy = camBase.y - camLook.y;
  let oz = camBase.z - camLook.z;
  const c = Math.cos(yaw);
  const sn = Math.sin(yaw);
  let x1 = ox * c + oz * sn;
  let z1 = -ox * sn + oz * c;
  const pl = Math.hypot(x1, z1) || 1;
  const pax = z1 / pl;
  const paz = -x1 / pl;
  // 預設 pitch 為 0，不必再轉。
  const cx = camLook.x + x1 * zoom;
  const cy = camLook.y + oy * zoom;
  const cz = camLook.z + z1 * zoom;
  const fx = camLook.x - cx;
  const fy = camLook.y - cy;
  const fz = camLook.z - cz;
  const fl = Math.hypot(fx, fy, fz) || 1;
  const fwd = { x: fx / fl, y: fy / fl, z: fz / fl };
  // right = forward × worldUp，再 up = right × forward
  let rightX = fwd.y * 0 - fwd.z * 1;
  let rightY = fwd.z * 0 - fwd.x * 0;
  let rightZ = fwd.x * 1 - fwd.y * 0;
  const rl = Math.hypot(rightX, rightY, rightZ) || 1;
  rightX /= rl; rightY /= rl; rightZ /= rl;
  const upX = rightY * fwd.z - rightZ * fwd.y;
  const upY = rightZ * fwd.x - rightX * fwd.z;
  const upZ = rightX * fwd.y - rightY * fwd.x;
  const vx = x - cx;
  const vy = y - cy;
  const vz = z - cz;
  const camZ = vx * fwd.x + vy * fwd.y + vz * fwd.z;
  const camX = vx * rightX + vy * rightY + vz * rightZ;
  const camY = vx * upX + vy * upY + vz * upZ;
  const aspect = width / height;
  const tan = Math.tan((fov * Math.PI) / 180 / 2);
  return { x: camX / (camZ * tan * aspect), y: camY / (camZ * tan), z: camZ };
}

test('一樓老鼠擺在左牆可見處，不擋樓梯、水池、畫卷、輪班秘書桌', () => {
  const { x, z } = OFFICE_PORTAL_POSITION;
  assert.ok(x < -1.3 && x > -1.62 && z > 0.15 && z < 0.7, '要在左牆、盆栽與畫卷之間的可見空地');
  assert.ok(z > -0.7, '不要藏在輪班秘書桌後面');
  assert.equal(officePortalIsClear(x, z, OFFICE_PORTAL_RADIUS), true);
  const g = officePortalClearance(x, z, OFFICE_PORTAL_RADIUS);
  for (const key of Object.keys(g)) {
    assert.ok(g[key] > 0, key + ' 間距應為正，實際 ' + g[key]);
  }
  assert.equal(officePortalIsClear(-1.2, 1.2, 0.2), false, '樓梯井應判定為碰撞');
  assert.equal(officePortalIsClear(0, 0.64, 0.2), false, '水池應判定為碰撞');
  assert.equal(officePortalIsClear(-1.50, -1.62, 0.14), false, '左後牆角（秘書桌後）應判定為碰撞');
  assert.ok(OFFICE_LEFT_WALL_INNER_X < -1.6 && OFFICE_LEFT_WALL_INNER_X > -1.7);
});

test('一樓老鼠在桌面 1280 與手機 412 預設畫面內，不會貼邊被裁掉', () => {
  const { x, z } = OFFICE_PORTAL_POSITION;
  const desk = officeDefaultNdc(x, 0.04, z, 1280, 800);
  const mob = officeDefaultNdc(x, 0.04, z, 412, 892);
  for (const [name, ndc] of [['desk', desk], ['mob', mob]]) {
    assert.ok(Math.abs(ndc.x) <= 0.85, name + ' ndcX=' + ndc.x);
    assert.ok(ndc.y > -0.75 && ndc.y < 0.85, name + ' ndcY=' + ndc.y);
    assert.ok(ndc.z > 0, name + ' 應在鏡頭前方');
  }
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
  assert.doesNotMatch(portalJs, /TorusGeometry/, '內褲腰頭不要用圓環');
  assert.doesNotMatch(portalJs, /officePortalBaseboard/, '不要懸空踢腳板');
  assert.match(portalJs, /PIPELINE_RETURN_PANTIES_URL/);
  assert.match(portalJs, /PlaneGeometry/);
});

test('一樓是老鼠、二樓是衛生紙、超時空是內褲，都不發光', () => {
  const one = buildOfficePortal({ pickRole: PORTAL_ROLE });
  const two = buildOfficePortal({ pickRole: PORTAL_ROLE_2F, position: FLOOR2_PORTAL_POSITION });
  const ret = buildPipelineReturnPortal({ placement: PIPELINE_RETURN_PORTAL });
  assert.equal(one.group.name, 'officePortal');
  assert.ok(one.group.getObjectByName('officePortalMouse'));
  assert.equal(one.group.getObjectByName('officePortalBaseboard'), undefined, '不要懸空踢腳板');
  assert.ok(one.group.getObjectByName('officePortalHole'), '洞口要貼在真實牆面');
  const hole = one.group.getObjectByName('officePortalHole');
  assert.ok(Math.abs(hole.rotation.y - Math.PI / 2) < 0.05, '洞口朝向房間，貼在左牆');
  one.group.updateMatrixWorld(true);
  const holeX = hole.getWorldPosition(hole.position.clone()).x;
  assert.ok(Math.abs(holeX - OFFICE_LEFT_WALL_INNER_X) < 0.02, '洞口應貼在左牆內側，實際 x=' + holeX);
  assert.ok(one.group.getObjectByName('officePortalMouseEarL'));
  assert.ok(one.group.getObjectByName('officePortalHit'));
  assert.equal(one.group.getObjectByName('officePortalTissue'), undefined);
  assert.ok(two.group.getObjectByName('officePortalTissue'));
  assert.equal(two.group.getObjectByName('officePortalMouse'), undefined);
  assert.ok(ret.group.getObjectByName('pipelineReturnPanties'));
  assert.ok(ret.group.getObjectByName('pipelineReturnSprite'));
  assert.ok(ret.group.getObjectByName('pipelineReturnHit'));
  assert.equal(ret.group.getObjectByName('pipelineReturnBow'), undefined, '蝴蝶結應畫在插畫裡，不要另做 3D 結');
  assert.equal(ret.group.getObjectByName('pipelineReturnFront'), undefined, '不要程式畫的三角褲幾何');
  const sprite = ret.group.getObjectByName('pipelineReturnSprite');
  assert.equal(sprite.geometry.type, 'PlaneGeometry', '回程門應是去背插畫立牌');
  ret.group.traverse((o) => {
    if (o.geometry) {
      assert.notEqual(o.geometry.type, 'TorusGeometry', (o.name || 'mesh') + ' 不該用圓環');
    }
  });
  ret.group.getObjectByName('pipelineReturnPanties').traverse((o) => {
    if (o.name === 'pipelineReturnAura') return;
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
  const additiveHits = [...portal.matchAll(/AdditiveBlending/g)];
  assert.equal(additiveHits.length, 1, '只允許插畫背後一層柔光用加法混色');
  assert.match(portal, /pipelineReturnAura[\s\S]{0,500}AdditiveBlending|AdditiveBlending[\s\S]{0,200}pipelineReturnAura/);
  assert.doesNotMatch(portal, /glowTexture/);
  assert.doesNotMatch(portal, /emissive/);
  assert.doesNotMatch(pipe, /pt-pipe-tag[\s\S]{0,80}返回辦公室/);
  assert.ok(!/from\s+['"]\/js\//.test(portal));
  assert.ok(!/onBeforeCompile\s*=\s*null/.test(portal));
});

test('回程門使用去背的《草莓100%》插畫立牌，熱區與漂浮仍在', () => {
  assert.equal(PIPELINE_RETURN_PANTIES_URL, '/assets/private-team/pipeline/strawberry-panties-portal.webp');
  assert.equal(PIPELINE_RETURN_PANTIES_SIZE.w, 512);
  assert.equal(PIPELINE_RETURN_PANTIES_SIZE.h, 380);
  assert.ok(Math.abs(PIPELINE_RETURN_PANTIES_ASPECT - 512 / 380) < 1e-9);
  const rel = PIPELINE_RETURN_PANTIES_URL.replace(/^\/assets\//, 'assets/');
  assert.ok(existsSync(join(publicRoot, rel)), '去背 webp 應放在 public' + rel);

  const ret = buildPipelineReturnPortal({ placement: PIPELINE_RETURN_PORTAL });
  const panties = ret.group.getObjectByName('pipelineReturnPanties');
  const sprite = ret.group.getObjectByName('pipelineReturnSprite');
  const hit = ret.group.getObjectByName('pipelineReturnHit');
  assert.ok(panties && sprite && hit);
  assert.equal(sprite.geometry.type, 'PlaneGeometry');
  assert.equal(sprite.material.type, 'MeshBasicMaterial');
  assert.equal(sprite.material.transparent, true);
  assert.equal(sprite.material.depthWrite, false);
  assert.equal(sprite.material.side, 2, '雙面，偏航時不會變成紙片消失');
  assert.ok(typeof ret.setHovered === 'function');
  const base = panties.scale.x;
  ret.setHovered(true);
  ret.tick(0, true);
  assert.ok(panties.scale.x > base, 'hover 應略放大作為高亮');
  ret.setHovered(false);
  ret.tick(0, true);
  assert.equal(panties.scale.x, base);
  ret.tick(800, false);
  const drift = ret.group.getObjectByName('pipelineReturnDrift');
  assert.ok(Math.abs(drift.position.y) > 0, '非 reduced 時要輕輕漂浮');
  // 偏航幅度應大約 ±18°，不要整圈轉。
  ret.tick(0, true);
  const y0 = drift.rotation.y;
  let maxAbs = 0;
  for (let i = 0; i < 40; i++) {
    ret.tick(i * 200, false);
    maxAbs = Math.max(maxAbs, Math.abs(drift.rotation.y - y0));
  }
  assert.ok(maxAbs > 0.12 && maxAbs < 0.4, '偏航應輕微搖擺，實際 ' + maxAbs);
});

test('草莓內褲模組遵守 #851／#873，並以 /assets 立牌貼圖而非程式幾何拼貼', () => {
  const portal = read('js/private-team-scene-portal.js');
  const pipe = read('js/private-team-pipeline-room.js');
  assert.match(portal, /PIPELINE_RETURN_PANTIES_URL/);
  assert.match(portal, /strawberry-panties-portal\.webp/);
  assert.match(portal, /草莓100%/);
  assert.match(pipe, /PIPELINE_RETURN_PANTIES_URL/);
  assert.match(pipe, /texture: pantiesTex/);
  assert.doesNotMatch(portal, /paintStrawberryPantiesPrint/);
  assert.doesNotMatch(portal, /pipelineReturnLaceScallops/);
  assert.doesNotMatch(portal, /from\s+['"]\/js\//);
  assert.doesNotMatch(portal, /import\(\s*['"]\/js\//);
  assert.doesNotMatch(portal, /onBeforeCompile\s*=\s*null/);
  assert.doesNotMatch(portal, /emissive/);
});
