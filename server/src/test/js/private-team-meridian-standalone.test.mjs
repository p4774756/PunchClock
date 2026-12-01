import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
function read(rel) {
  return readFileSync(join(publicRoot, rel), 'utf8');
}

const meridianScene = await loadPublicModule('private-team-meridian-scene.js');
const twoF = await loadPublicModule('private-team-scene-2f.js');

test('#1200 standalone 選項：只有 opts.standalone 才視為獨立分享頁', () => {
  assert.equal(twoF.isFloor2Standalone(), false);
  assert.equal(twoF.isFloor2Standalone({}), false);
  assert.equal(twoF.isFloor2Standalone({ standalone: false }), false);
  assert.equal(twoF.isFloor2Standalone({ standalone: true }), true);
  assert.equal(meridianScene.isFloor2Standalone({ standalone: true }), true);
});

test('#1200 光影模式循環與自動時段解析', () => {
  assert.equal(meridianScene.cycleMeridianPeriodMode('auto'), 'day');
  assert.equal(meridianScene.cycleMeridianPeriodMode('day'), 'sunset');
  assert.equal(meridianScene.cycleMeridianPeriodMode('sunset'), 'night');
  assert.equal(meridianScene.cycleMeridianPeriodMode('night'), 'auto');
  assert.equal(meridianScene.resolveMeridianPeriod('sunset', new Date()), 'sunset');
  assert.equal(meridianScene.resolveMeridianPeriod('night', new Date()), 'night');
  const day = meridianScene.meridianPeriodFromClock(new Date('2026-06-01T02:00:00Z')); // 台北 10:00
  const night = meridianScene.meridianPeriodFromClock(new Date('2026-06-01T16:00:00Z')); // 台北 00:00
  assert.equal(day, 'day');
  assert.equal(night, 'night');
  assert.equal(meridianScene.resolveMeridianPeriod('auto', new Date('2026-06-01T02:00:00Z')), 'day');
  assert.match(meridianScene.meridianPeriodLabel('auto', 'day'), /自動/);
  assert.equal(meridianScene.meridianPeriodLabel('sunset', 'sunset'), '黃昏');
});

test('#1200 buildFloor2 獨立模式不建旋轉梯、傳送門，並鎖在二樓', () => {
  const src = read('js/private-team-scene-2f.js');
  assert.match(src, /export function isFloor2Standalone/);
  assert.match(src, /const standalone = isFloor2Standalone\(ctx && ctx\.opts\)/);
  assert.match(src, /buildSlab\(group, mats, standalone\)/);
  assert.match(src, /if \(standalone\) \{\s*const solid = new THREE\.Mesh/);
  assert.match(src, /solid\.name = 'floor2SlabSolid'/);
  assert.match(src, /if \(!standalone\) \{/);
  assert.match(src, /stair = buildSpiralStair\(root, mats\)/);
  assert.match(src, /floor2Portal = buildOfficePortal\(\{ root: group, pickRole: PORTAL_ROLE_2F, position: FLOOR2_PORTAL_POSITION \}\)/);
  assert.match(src, /clickables\.push\(floor2Portal\.group\)/);
  assert.match(src, /function setFloor\(next, now\) \{\s*if \(standalone\) return 2;/);
  assert.match(src, /if \(role === '2f:stairs'\) \{\s*if \(standalone\) return;/);
  assert.match(src, /let floor = standalone \? 2 : 1;/);
  assert.match(src, /if \(standalone\) \{\s*floor = 2;\s*sceneState\.currentFloor = 2;\s*group\.visible = true;/);
  // 預設辦公室路徑仍會建立樓梯與傳送門（包在 !standalone 裡）。
  const standaloneBlock = src.slice(src.indexOf('if (!standalone) {'), src.indexOf('const mat = new THREE.Mesh'));
  assert.match(standaloneBlock, /buildSpiralStair/);
  assert.match(standaloneBlock, /buildOfficePortal/);
  assert.doesNotMatch(src, /if \(standalone\) \{\s*[\s\S]{0,80}buildSpiralStair/);
  assert.doesNotMatch(src, /if \(standalone\) \{\s*[\s\S]{0,80}buildOfficePortal/);
});

test('#1200 獨立場景與分享頁不載入一樓、不提供樓層或超時空入口', () => {
  const sceneJs = read('js/private-team-meridian-scene.js');
  const pageJs = read('js/meridian-page.js');
  const html = read('meridian.html');
  const index = read('index.html');

  assert.match(sceneJs, /from '\.\/private-team-scene-2f\.js'/);
  assert.match(sceneJs, /standalone: true/);
  assert.doesNotMatch(sceneJs, /private-team-scene\.js/);
  assert.doesNotMatch(sceneJs, /private-team-page\.js/);
  assert.doesNotMatch(sceneJs, /private-team-pipeline/);
  assert.doesNotMatch(sceneJs, /buildOfficePortal/);
  assert.doesNotMatch(sceneJs, /buildSpiralStair/);
  assert.doesNotMatch(sceneJs, /office-page\.js/);
  assert.match(sceneJs, /role !== '2f:stairs'/);
  assert.match(sceneJs, /role !== '2f:pipeline-portal'/);

  assert.match(pageJs, /from '\.\/private-team-meridian-scene\.js'/);
  assert.match(pageJs, /standalone: true/);
  assert.doesNotMatch(pageJs, /private-team-page\.js/);
  assert.doesNotMatch(pageJs, /office-page\.js/);
  assert.doesNotMatch(pageJs, /private-team-pipeline/);
  assert.doesNotMatch(pageJs, /\/api\/tasks/);
  assert.doesNotMatch(pageJs, /\/api\/dev-status/);
  assert.doesNotMatch(pageJs, /data-pt-floor/);
  assert.doesNotMatch(pageJs, /goFloor|setFloor\(1\)|pipeline-portal/);
  assert.doesNotMatch(pageJs, /openTasks|openDownload|okiStaff/);

  assert.match(html, /<title>經絡穴位 3D 研習模型<\/title>/);
  assert.match(html, /property="og:title" content="經絡穴位 3D 研習模型"/);
  assert.match(html, /property="og:description"/);
  assert.match(html, /meridian-page\.js/);
  assert.match(html, /id="meridianPage"/);
  assert.doesNotMatch(html, /office-page\.js/);
  assert.doesNotMatch(html, /loginBoard|tasksBoard|downloadBoard/);
  assert.doesNotMatch(html, /data-pt-floor|超時空|一樓|旋轉梯|傳送門/);
  assert.doesNotMatch(html, /secretary-avatar/);
  assert.doesNotMatch(html, /\/api\/tasks|\/api\/dev-status/);
  assert.doesNotMatch(html, /href="\/"/);

  // 主頁行為保持不變。
  assert.match(index, /<title>私人女秘書<\/title>/);
  assert.match(index, /office-page\.js/);
  assert.doesNotMatch(index, /meridian-page\.js/);
});
