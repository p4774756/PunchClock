import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule, readPrivateTeamSceneBundle } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const {
  OKI_STAFF,
  OKI_LOOKS,
  OKI_LOOK_DEFAULT,
  OKI_STAFF_DEFAULT_BUBBLE,
  taipeiHour,
  taipeiWeekday,
  isTaipeiWeekend,
  okiStaffIdForTaipeiHour,
  okiStaffById,
  okiLookIdForView,
  parseOkiLookId,
  okiLookById,
  okiLookForView,
  okiDirectFromPublic,
  okiStaffBubbleText,
  okiStaffBubbleCanvasText,
  okiStaffHudAriaLabel,
  OKI_STAFF_NOTE_MAX,
  OKI_STAFF_BUBBLE_MAX
} = await loadPublicModule('private-team-oki-staff.js');
const {
  OKI_STAFF_DESK_POSITION,
  OKI_STAFF_DESK_W,
  OKI_STAFF_DESK_D,
  OKI_STAFF_DESK_TOP_Y,
  OKI_STAFF_SPRITE_LAYOUT,
  okiStaffSpriteLayout
} = await loadPublicModule('private-team-scene-oki-staff.js');
const {
  SECRETARY_SOFA_POSITION,
  SECRETARY_TUB_POSITION,
  LOUNGE_TUB_FOOTPRINT
} = await loadPublicModule('private-team-scene-lounge.js');
const { FLOOR_HALF } = await loadPublicModule('private-team-scene-room.js');

test('輪班：台北 08:00–19:59 白班 F，其餘夜班 G', () => {
  assert.equal(okiStaffIdForTaipeiHour(7), 'g');
  assert.equal(okiStaffIdForTaipeiHour(8), 'f');
  assert.equal(okiStaffIdForTaipeiHour(19), 'f');
  assert.equal(okiStaffIdForTaipeiHour(20), 'g');
  assert.equal(okiStaffIdForTaipeiHour(0), 'g');
  // 2026-11-29 00:30Z = 台北 08:30
  assert.equal(taipeiHour(Date.parse('2026-11-29T00:30:00Z')), 8);
  assert.equal(taipeiHour(Date.parse('2026-11-29T12:00:00Z')), 20);
});

test('okiDirect 解析：沒有欄位或格式錯誤一律隱藏', () => {
  const day = Date.parse('2026-11-29T02:00:00Z');
  assert.deepEqual(okiDirectFromPublic(null, day), { active: false, staff: 'f', note: '', since: null, lastNote: '', lastSince: null, issue: 0, issueUrl: '', pr: 0, prUrl: '', stage: null, items: [], queue: [] });
  assert.deepEqual(okiDirectFromPublic({ success: true }, day).active, false);
  assert.equal(okiDirectFromPublic({ okiDirect: { active: 'true' } }, day).active, false);
  assert.equal(okiDirectFromPublic({ okiDirect: { active: 1 } }, day).active, false);
  const night = Date.parse('2026-11-29T14:00:00Z');
  assert.equal(okiDirectFromPublic({ okiDirect: { active: true } }, night).staff, 'g');
});

test('okiDirect 解析：伺服器給的輪班優先，備註只在啟用時保留', () => {
  const day = Date.parse('2026-11-29T02:00:00Z');
  const on = okiDirectFromPublic({ okiDirect: { active: true, staff: 'g', note: ' 修 #935 ', since: '2026-11-29T01:00:00Z' } }, day);
  assert.deepEqual(on, { active: true, staff: 'g', note: '修 #935', since: '2026-11-29T01:00:00Z', lastNote: '', lastSince: null, issue: 0, issueUrl: '', pr: 0, prUrl: '', stage: null, items: [], queue: [] });
  const off = okiDirectFromPublic({ okiDirect: { active: false, staff: 'f', note: 'x' } }, day);
  assert.equal(off.note, '');
  const remembered = okiDirectFromPublic({ okiDirect: { active: false, lastNote: '修 #935', lastSince: '2026-11-29T01:00:00Z', issue: 935 } }, day);
  assert.equal(remembered.lastNote, '修 #935');
  assert.equal(remembered.issue, 935);
  assert.equal(remembered.note, '');
  const withItems = okiDirectFromPublic({ okiDirect: { active: true, items: [{ issue: 1076, title: '泳褲', owner: '特助 Oki' }, null] } }, day);
  assert.equal(withItems.items.length, 1);
  assert.equal(withItems.items[0].issue, 1076);
  assert.equal(okiDirectFromPublic({ okiDirect: { active: true, staff: 'zz' } }, day).staff, 'f');
  const longNote = '#960 二樓穴位改下拉選單，可照經絡或講義 12 區看；二樓隱藏跳水';
  assert.ok(longNote.length > 24);
  assert.ok(longNote.length <= OKI_STAFF_NOTE_MAX);
  const long = okiDirectFromPublic({ okiDirect: { active: true, staff: 'g', note: '  ' + longNote + '  ' } }, day);
  assert.equal(long.note, longNote);
  const clipped = '字'.repeat(OKI_STAFF_NOTE_MAX + 5);
  assert.equal(okiDirectFromPublic({ okiDirect: { active: true, note: clipped } }, day).note, '字'.repeat(OKI_STAFF_NOTE_MAX));
});

test('泡泡與 HUD 文字', () => {
  assert.equal(okiStaffBubbleText({ active: false }), '');
  assert.equal(okiStaffBubbleText({ active: false, summoned: true }), '休息中，有事叫我');
  assert.equal(okiStaffBubbleText({ active: true, note: '' }), OKI_STAFF_DEFAULT_BUBBLE);
  assert.equal(okiStaffBubbleText({ active: true, note: 'OKI-225' }), 'OKI-225');
  assert.match(okiStaffHudAriaLabel({ active: true, staff: 'f', note: '' }, Date.parse('2026-11-30T02:00:00Z')), /白班 無袖洋裝/);
  assert.match(okiStaffHudAriaLabel({ active: true, staff: 'g', note: '修燈' }, Date.parse('2026-11-29T14:00:00Z')), /夜班 夜班洋裝：修燈/);
  assert.match(okiStaffHudAriaLabel({ active: false }), /休息中，駝色針織/);
  assert.equal(okiStaffById('x').id, 'f');
  const longNote = '#960 二樓穴位改下拉選單，可照經絡或講義 12 區看';
  assert.equal(okiStaffBubbleText({ active: true, note: longNote }), longNote);
  const canvas = okiStaffBubbleCanvasText({ active: true, note: longNote });
  assert.ok(Array.from(canvas).length <= OKI_STAFF_BUBBLE_MAX);
  const tooLong = '字'.repeat(OKI_STAFF_BUBBLE_MAX + 8);
  const clipped = okiStaffBubbleCanvasText({ active: true, note: tooLong });
  assert.ok(clipped.endsWith('…'));
  assert.equal(Array.from(clipped).length, OKI_STAFF_BUBBLE_MAX);
  assert.equal(okiStaffBubbleCanvasText({ active: true, note: 'OKI-225' }), 'OKI-225');
});

test('F／G 立繪與頭像檔案都存在、尺寸合理', () => {
  for (const id of ['f', 'g']) {
    for (const url of [OKI_STAFF[id].sprite, OKI_STAFF[id].avatar]) {
      const size = statSync(join(publicRoot, url)).size;
      assert.ok(size > 2000 && size < 160000, url + ' size ' + size);
    }
  }
});

test('貼身造型：平日無袖洋裝、週末與休息用駝色針織、夜間既有夜班洋裝', () => {
  const weekdayDay = Date.parse('2026-11-30T02:00:00Z');
  const weekendDay = Date.parse('2026-11-28T02:00:00Z');
  const night = Date.parse('2026-11-29T14:00:00Z');
  assert.equal(taipeiWeekday(weekdayDay), 1);
  assert.equal(isTaipeiWeekend(weekdayDay), false);
  assert.equal(isTaipeiWeekend(weekendDay), true);
  assert.equal(OKI_LOOK_DEFAULT, 'sheath');
  assert.equal(okiLookIdForView({ active: true, staff: 'f' }, weekdayDay), 'sheath');
  assert.equal(okiLookIdForView({ active: true, staff: 'f' }, weekendDay), 'sweater');
  assert.equal(okiLookIdForView({ active: true, staff: 'g' }, night), 'knit');
  assert.equal(okiLookIdForView({ active: true, staff: 'g' }, weekendDay), 'knit');
  assert.equal(okiLookIdForView({ active: false, staff: 'f' }, weekdayDay), 'sweater');
  assert.equal(okiLookIdForView({ active: false, summoned: true, staff: 'g' }, night), 'sweater');
  assert.equal(okiLookIdForView({ active: true, summoned: true, staff: 'f' }, weekdayDay), 'sweater');
  assert.equal(okiLookForView({ active: true, staff: 'f' }, weekdayDay).name, '無袖洋裝');
  assert.equal(okiLookById('knit').shiftLabel, '夜班');
  assert.equal(parseOkiLookId('suit'), 'sheath');
  assert.equal(parseOkiLookId('casual'), 'sheath');
  assert.equal(parseOkiLookId('lounge'), 'sheath');
  assert.equal(parseOkiLookId('nope'), 'sheath');
  assert.equal(okiLookById('suit').id, 'sheath');
  assert.equal(okiLookById('').id, 'sheath');
  assert.deepEqual(Object.keys(OKI_LOOKS).sort(), ['knit', 'sheath', 'sweater']);
  for (const id of ['sheath', 'sweater', 'knit']) {
    assert.equal(okiStaffSpriteLayout(id), OKI_STAFF_SPRITE_LAYOUT.g);
    for (const url of [OKI_LOOKS[id].sprite, OKI_LOOKS[id].avatar]) {
      const size = statSync(join(publicRoot, url)).size;
      assert.ok(size > 2000 && size < 160000, url + ' size ' + size);
    }
  }
});

function rectsOverlap(a, b) {
  return Math.abs(a.x - b.x) < a.hw + b.hw && Math.abs(a.z - b.z) < a.hd + b.hd;
}

test('工作桌與輪班秘書在房間內，且不跟浴缸、沙發、主秘書重疊', () => {
  const desk = { x: OKI_STAFF_DESK_POSITION.x, z: OKI_STAFF_DESK_POSITION.z, hw: OKI_STAFF_DESK_W / 2, hd: OKI_STAFF_DESK_D / 2 };
  assert.ok(Math.abs(desk.x) + desk.hw < FLOOR_HALF - 0.1);
  assert.ok(Math.abs(desk.z) + desk.hd < FLOOR_HALF - 0.1);
  const tub = { x: LOUNGE_TUB_FOOTPRINT.cx, z: LOUNGE_TUB_FOOTPRINT.cz, hw: LOUNGE_TUB_FOOTPRINT.hw, hd: LOUNGE_TUB_FOOTPRINT.hd };
  const sofa = { x: SECRETARY_SOFA_POSITION.x, z: SECRETARY_SOFA_POSITION.z, hw: 0.6, hd: 0.5 };
  assert.ok(!rectsOverlap(desk, tub));
  assert.ok(!rectsOverlap(desk, sofa));
  for (const id of ['f', 'g', 'sheath', 'sweater', 'knit']) {
    const l = okiStaffSpriteLayout(id);
    const p = { x: desk.x + l.offsetX, z: desk.z + l.offsetZ, hw: 0.25, hd: 0.12 };
    assert.ok(!rectsOverlap(p, tub), id + ' vs tub');
    assert.ok(!rectsOverlap(p, sofa), id + ' vs sofa');
    assert.ok(Math.hypot(p.x - SECRETARY_TUB_POSITION.x, p.z - SECRETARY_TUB_POSITION.z) > 1.2);
  }
});

test('F 立繪裁切處藏在桌面下方；G 全身站在桌旁', () => {
  const f = OKI_STAFF_SPRITE_LAYOUT.f;
  assert.ok(f.bottomY < OKI_STAFF_DESK_TOP_Y - 0.1);
  assert.ok(f.bottomY + f.height > OKI_STAFF_DESK_TOP_Y + 0.4);
  assert.ok(f.offsetZ < 0, 'F 在桌後');
  const g = OKI_STAFF_SPRITE_LAYOUT.g;
  assert.equal(g.bottomY, 0);
  assert.ok(Math.abs(g.offsetX) > OKI_STAFF_DESK_W / 2 - 0.05, 'G 在桌旁');
});

test('場景：休息中留下畫卷與「特助休息中」，上工才現身，tick 有呼叫', () => {
  const src = readPrivateTeamSceneBundle();
  assert.match(src, /OKI_STAFF_REST_HINT = '特助休息中'/);
  assert.match(src, /buildScrollStand/);
  assert.match(src, /const idle = !active && !summoned;/);
  assert.match(src, /scroll\.visible = idle/);
  assert.match(src, /const okiStaff = buildOkiStaff\(root\)/);
  assert.match(src, /setOkiSummoned\(on\)/);
  assert.match(src, /summoned: active \? false/);
  assert.match(src, /okiStaff\.tick\(camera\.position, elapsed, sceneState\.reducedMotion, labelFloor\)/);
});

test('一樓對話泡泡與休息標籤在二樓或超時空要隱藏，避免穿出樓板（#1101）', () => {
  const scene = readFileSync(join(publicRoot, 'js/private-team-scene-oki-staff.js'), 'utf8');
  assert.match(scene, /okiStaffLabelFlags/);
  assert.match(scene, /setLabelFloor/);
  // 一樓仍關掉 depthTest，避免回歸 OKI-1071 被牆和電視擋住。
  assert.match(scene, /depthTest: false/);
  const tick = readFileSync(join(publicRoot, 'js/private-team-scene-build-tick.js'), 'utf8');
  assert.match(tick, /effectiveOfficeFloor/);
  assert.match(tick, /floorBoundLabelVisible\(1, labelFloor\)/);
  const page = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  assert.match(page, /scene\.setPipelineOpen\(true\)/);
  assert.match(page, /scene\.setPipelineOpen\(false\)/);
  const main = readFileSync(join(publicRoot, 'js/private-team-scene.js'), 'utf8');
  assert.match(main, /setPipelineOpen\(on\)/);
  const helper = readFileSync(join(publicRoot, 'js/private-team-scene-floor-labels.js'), 'utf8');
  assert.match(helper, /floorBoundLabelVisible/);
  // 泡泡繪製仍走 #1073 的套用流程，尺寸變了會重建貼圖。
  const room = readFileSync(join(publicRoot, 'js/private-team-scene-room.js'), 'utf8');
  assert.match(room, /applySpeechBubbleLayout/);
});

test('HUD：Oki 小卡常駐，休息時變灰，點得開自己的工作狀態', () => {
  const js = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  assert.match(js, /<button type="button" class="pt-hud-oki-staff is-idle" data-pt-oki-staff/);
  assert.doesNotMatch(js, /data-pt-oki-staff hidden/);
  assert.match(js, /officeWorkViewFromPublic\(body, Date\.now\(\)\)/);
  assert.match(js, /applyOkiDirect\(work\.okiDirect\)/);
  assert.match(js, /scene\.setOkiDirect\(okiDirectView\)/);
  assert.match(js, /openOkiStatusCard/);
  assert.match(js, /summonOkiFigure/);
  assert.match(js, /target === 'okiStaff'/);
  const status = readFileSync(join(publicRoot, 'js/private-team-oki-status.js'), 'utf8');
  assert.match(status, /叫 Oki 出來/);
  assert.match(status, /讓她休息/);
  assert.match(js, /setOkiDirect: noop/);
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  assert.match(css, /\.pt-hud-oki-staff[\s\S]*pointer-events:\s*auto/);
  assert.match(css, /\.pt-hud-oki-staff\.is-idle/);
  assert.match(css, /\.pt-oki-staff-text[\s\S]*max-width:\s*min\(18rem, calc\(100vw - 7\.25rem\)\)/);
  assert.match(css, /\.pt-oki-staff-sub[\s\S]*-webkit-line-clamp:\s*2/);
  const scene = readFileSync(join(publicRoot, 'js/private-team-scene-oki-staff.js'), 'utf8');
  assert.match(scene, /okiStaffBubbleCanvasText/);
  assert.match(scene, /pickRole = 'okiStaff'/);
  assert.doesNotMatch(scene, /okiStaffBubbleText\(/);
});
