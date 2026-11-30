import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const jsRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js');
const W = await loadPublicModule('private-team-scene-build-work-desk.js');
const L = await loadPublicModule('private-team-scene-lounge.js');
const oki = await loadPublicModule('private-team-scene-oki-staff.js');
const { FLOOR2_STAIR_HOLE } = await loadPublicModule('private-team-scene-2f.js');

test('秘書工作桌在她面前（立繪朝左），桌面剛好在畫裡鍵盤下面', () => {
  const D = W.SECRETARY_WORK_DESK;
  const right = D.cx + D.w / 2;
  const kbRight = W.secretaryWorkSpriteToWorld(200, 584);
  const kbLeft = W.secretaryWorkSpriteToWorld(51, 584);
  assert.ok(right > kbRight.x && right < kbRight.x + 0.05, '桌子右緣要在手腕下方 ' + right);
  assert.ok(D.cx - D.w / 2 < kbLeft.x - 0.2, '桌子要往她面前延伸');
  assert.ok(D.topY < kbRight.y && D.topY > kbRight.y - 0.03, '桌面要貼著鍵盤底緣 ' + D.topY + ' vs ' + kbRight.y);
  assert.ok(Math.abs(D.cz - L.SECRETARY_WORK_POSITION.z) < 0.05, '桌子跟她同一排');
  assert.ok(W.SECRETARY_WORK_MONITOR.x < L.SECRETARY_WORK_POSITION.x - 0.3, '螢幕在她前方');
  assert.ok(Math.sin(W.SECRETARY_WORK_MONITOR.yaw) > 0.7, '螢幕正面朝向她（+x）');
});

test('工作桌不與水池、沙發、矮櫃、落地燈、盆栽、樓梯、Oki 桌重疊', () => {
  const desk = W.secretaryWorkDeskFootprint();
  const f = L.loungeObstacleFootprints();
  assert.ok(L.rectGap(desk, f.tub) > 0.3, '離水池太近 ' + L.rectGap(desk, f.tub));
  assert.ok(L.rectGap(desk, f.sofa) > 0, '與沙發重疊');
  assert.ok(L.rectGap(desk, f.sideboard) > 0, '與矮櫃重疊');
  assert.ok(L.rectGap(desk, f.lamp) > 0, '與落地燈重疊');
  assert.ok(L.rectGap(desk, f.plant) > 0, '與盆栽重疊');
  const stair = {
    cx: (FLOOR2_STAIR_HOLE.x0 + FLOOR2_STAIR_HOLE.x1) / 2,
    cz: (FLOOR2_STAIR_HOLE.z0 + FLOOR2_STAIR_HOLE.z1) / 2,
    hw: (FLOOR2_STAIR_HOLE.x1 - FLOOR2_STAIR_HOLE.x0) / 2,
    hd: (FLOOR2_STAIR_HOLE.z1 - FLOOR2_STAIR_HOLE.z0) / 2
  };
  assert.ok(L.rectGap(desk, stair) > 0, '與樓梯重疊');
  const okiDesk = { cx: oki.OKI_STAFF_DESK_POSITION.x, cz: oki.OKI_STAFF_DESK_POSITION.z, hw: oki.OKI_STAFF_DESK_W / 2, hd: oki.OKI_STAFF_DESK_D / 2 };
  assert.ok(L.rectGap(desk, okiDesk) > 0, '與 Oki 桌重疊');
});

test('一樓場景真的掛上工作桌；去沙發時桌前留空椅子', () => {
  const scene = readFileSync(join(jsRoot, 'private-team-scene.js'), 'utf8');
  assert.match(scene, /import \{ buildSecretaryWorkDesk \} from '\.\/private-team-scene-build-work-desk\.js'/);
  assert.match(scene, /buildSecretaryWorkDesk\(\{ root, deskTex, doc \}\)/);
  const sec = readFileSync(join(jsRoot, 'private-team-scene-build-secretary.js'), 'utf8');
  assert.match(sec, /setDeskChairVisible\(wantLounge\)/);
  const src = readFileSync(join(jsRoot, 'private-team-scene-build-work-desk.js'), 'utf8');
  assert.doesNotMatch(src, /onBeforeCompile\s*=\s*null/);
  assert.match(src, /secretaryWorkMonitorScreen/);
});
