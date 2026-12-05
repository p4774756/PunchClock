import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  bestSearchMatch,
  filterPoints,
  isTextInput,
  meridianKeyAction,
  normalizeCode,
  normalizeZhuyin,
  pointMatchesQuery,
  stepIndex
} from '../../main/resources/public/js/meridian-search.js';
import { ACUPOINT_DATA } from '../../main/resources/public/js/private-team-2f-acupoints.js';
import { studioRegionFrame } from '../../main/resources/public/js/meridian-studio.js';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const read = (rel) => readFileSync(join(publicRoot, rel), 'utf8');

function pt(code) {
  return ACUPOINT_DATA.find((p) => p.code === code);
}

test('穴名、注音、代碼（不分大小寫）都能搜到三陰交', () => {
  const sp6 = pt('SP6');
  assert.ok(sp6, '資料裡要有 SP6 三陰交');
  assert.equal(sp6.name, '三陰交');
  assert.ok(pointMatchesQuery(sp6, '三陰交'));
  assert.ok(pointMatchesQuery(sp6, '三陰'));
  assert.ok(pointMatchesQuery(sp6, 'ㄙㄢ'));
  assert.ok(pointMatchesQuery(sp6, 'ㄙㄢ ㄧㄣ'));
  assert.ok(pointMatchesQuery(sp6, 'sp6'));
  assert.ok(pointMatchesQuery(sp6, 'SP6'));
  assert.ok(pointMatchesQuery(sp6, 'Sp 6'));
  assert.equal(pointMatchesQuery(sp6, '合谷'), false);
  assert.equal(pointMatchesQuery(sp6, 'LI4'), false);
});

test('注音比對會忽略聲調與空白', () => {
  assert.equal(normalizeZhuyin('ㄙㄢ ㄧㄣ ㄐㄧㄠ'), 'ㄙㄢㄧㄣㄐㄧㄠ');
  assert.equal(normalizeZhuyin('ㄧˋ'), 'ㄧ');
  const ki1 = pt('KI1');
  assert.ok(ki1);
  // 湧泉 ㄩㄥˇ ㄑㄩㄢˊ：搜尋不帶聲調也要中
  assert.ok(pointMatchesQuery(ki1, 'ㄩㄥㄑㄩㄢ') || pointMatchesQuery(ki1, normalizeZhuyin(ki1.zhuyin).slice(0, 2)));
});

test('filterPoints 會依查詢即時過濾，空字串回全部', () => {
  const hits = filterPoints(ACUPOINT_DATA, 'ㄙㄢ');
  assert.ok(hits.some((p) => p.code === 'SP6'));
  assert.ok(hits.length >= 1);
  assert.ok(hits.length < ACUPOINT_DATA.length);
  assert.equal(filterPoints(ACUPOINT_DATA, '').length, ACUPOINT_DATA.length);
  assert.equal(filterPoints(ACUPOINT_DATA, '   ').length, ACUPOINT_DATA.length);
});

test('代碼前綴：SP 會找到脾經穴位，bestSearchMatch 完整代碼優先', () => {
  const sp = filterPoints(ACUPOINT_DATA, 'sp');
  assert.ok(sp.length >= 3);
  assert.ok(sp.every((p) => normalizeCode(p.code).startsWith('SP') || pointMatchesQuery(p, 'sp')));
  const best = bestSearchMatch(ACUPOINT_DATA, 'SP6');
  assert.equal(best && best.code, 'SP6');
  const byName = bestSearchMatch(ACUPOINT_DATA, '三陰交');
  assert.equal(byName && byName.code, 'SP6');
  assert.equal(bestSearchMatch(ACUPOINT_DATA, 'zzz-no-match'), null);
});

test('鍵盤走穴順序與 prev/next 相同：向右進一格、向左迴圈', () => {
  assert.equal(stepIndex(-1, 1, 10), 0);
  assert.equal(stepIndex(-1, -1, 10), 9);
  assert.equal(stepIndex(0, 1, 10), 1);
  assert.equal(stepIndex(0, -1, 10), 9);
  assert.equal(stepIndex(9, 1, 10), 0);
  assert.equal(stepIndex(4, 1, 0), -1);
});

test('焦點在輸入框或八段錦開著時，方向鍵與 Esc 不搶走穴位操作', () => {
  assert.equal(meridianKeyAction({ key: 'ArrowRight' }, {}), 'next');
  assert.equal(meridianKeyAction({ key: 'ArrowLeft' }, {}), 'prev');
  assert.equal(meridianKeyAction({ key: 'Escape' }, {}), 'clear');
  assert.equal(meridianKeyAction({ key: 'ArrowRight' }, { overlayOpen: true }), null);
  assert.equal(meridianKeyAction({ key: 'ArrowLeft' }, { overlayOpen: true }), null);
  assert.equal(meridianKeyAction({ key: 'Escape' }, { overlayOpen: true }), null);
  assert.equal(meridianKeyAction({ key: 'ArrowRight' }, { inputFocused: true }), null);
  assert.equal(meridianKeyAction({ key: 'Escape' }, { inputFocused: true }), null);
  assert.equal(meridianKeyAction({ key: 'a' }, {}), null);
  assert.equal(isTextInput({ tagName: 'INPUT' }), true);
  assert.equal(isTextInput({ tagName: 'TEXTAREA' }), true);
  assert.equal(isTextInput({ tagName: 'BUTTON' }), false);
  assert.equal(isTextInput({ tagName: 'DIV', isContentEditable: true }), true);
});

test('區域取景：範圍越小鏡頭越近，高度落在該區中段', () => {
  const foot = studioRegionFrame(0.08, 0.2);
  const head = studioRegionFrame(1.5, 0.25);
  const body = studioRegionFrame(0.86, 1.4);
  assert.ok(foot.zoomMul < body.zoomMul);
  assert.ok(head.zoomMul < body.zoomMul);
  assert.ok(foot.lookRel < 0.3);
  assert.ok(head.lookRel > 1.2);
  assert.equal(body.zoomMul, 0.62);
});

test('頁面有搜尋框，方向鍵在八段錦開著時仍留給示範', () => {
  const controls = read('js/meridian-controls.js');
  const girl = read('js/private-team-2f-girl.js');
  const scene = read('js/private-team-meridian-scene.js');
  const page = read('js/meridian-page.js');
  const bdj = read('js/baduanjin-page.js');
  const html = read('meridian.html');

  assert.match(controls, /data-mc-search/);
  assert.match(controls, /meridianKeyAction/);
  assert.match(controls, /__baduanjin/);
  assert.match(controls, /setSearchQuery/);
  assert.match(controls, /previewMeridian/);
  assert.match(girl, /setSearchQuery/);
  assert.match(girl, /previewMeridian/);
  assert.match(girl, /pickMeridian/);
  assert.match(scene, /frameAcupoints/);
  assert.match(scene, /previewFromPointer/);
  assert.match(html, /注音搜尋/);

  // 八段錦覆蓋層仍自己處理方向鍵與 Esc
  assert.match(bdj, /if \(!state\.open\) return;/);
  assert.match(bdj, /ev\.key === 'ArrowRight'/);
  assert.match(bdj, /ev\.key === 'ArrowLeft'/);
});
