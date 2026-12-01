import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js');
const {
  JINGMAI_PASSAGES,
  NEIJING_QUOTES,
  REN_DU_NOTE,
  ZIWU_PERIODS,
  ZIWU_TZ,
  dailyQuoteAt,
  dailyQuoteIndex,
  formatZiwuRange,
  hasPinyin,
  neijingCorpusHasPinyin,
  passageCardHtml,
  nextQuoteIndex,
  passageFor,
  quoteListHtml,
  quoteTitleDuplicatesText,
  shouldShowPassageCard,
  taipeiDayNumber,
  taipeiHourMinute,
  taipeiYmd,
  ziwuHandAngle,
  ziwuIndexForHour,
  ziwuPeriodAt
} = await loadPublicModule('private-team-2f-neijing.js');

function taipeiDate(isoLocal) {
  // isoLocal: '2026-11-30T12:00:00' interpreted as Asia/Taipei.
  const asUtc = new Date(isoLocal + '+08:00');
  return asUtc;
}

test('金句都有可靠篇名與全文注音，語料不含拼音', () => {
  assert.equal(NEIJING_QUOTES.length, 140);
  const texts = new Set();
  const ids = new Set();
  for (const q of NEIJING_QUOTES) {
    assert.ok(q.id && !ids.has(q.id), q.id);
    ids.add(q.id);
    assert.ok(!texts.has(q.text), '重複原文 ' + q.id);
    texts.add(q.text);
    assert.ok(q.title && q.text && q.plain && q.source.startsWith('《'), q.id);
    assert.match(q.source, /^《(素問|靈樞)・/, q.id);
    assert.ok(q.parts.length > 0, q.id);
    const chars = q.text.replace(/[，。；？、]/g, '');
    const rubyChars = q.parts.filter((p) => typeof p !== 'string').map((p) => p.ch).join('');
    assert.equal(rubyChars, chars, q.id + ' ruby 應覆蓋全部漢字');
    for (const p of q.parts) {
      if (typeof p === 'string') continue;
      assert.match(p.zy, /^[\u3105-\u3129\u02ca\u02c7\u02cb\u02d9]+$/, q.id + ' ' + p.ch);
    }
  }
  assert.equal(
    NEIJING_QUOTES.find((q) => q.id === 'shang-gong').source,
    '《靈樞・逆順》'
  );
  assert.equal(
    NEIJING_QUOTES.find((q) => q.id === 'zheng-qi').source,
    '《素問・刺法論》（遺篇）'
  );
  assert.match(NEIJING_QUOTES.find((q) => q.id === 'shi-yin').text, /食飲有節/);
  assert.match(NEIJING_QUOTES.find((q) => q.id === 'tian-dan').text, /恬淡虛無/);
  assert.match(NEIJING_QUOTES.find((q) => q.id === 'yin-ping').text, /陰平陽祕/);
  assert.equal(neijingCorpusHasPinyin(), false);
});

test('竹簡面板 HTML 有 ruby、來源與跳脫', () => {
  const when = taipeiDate('2026-11-30T12:00:00');
  const today = dailyQuoteAt(when);
  const dailyIdx = dailyQuoteIndex(when);
  const html = quoteListHtml(when);
  assert.match(html, /黃帝內經・竹簡/);
  assert.doesNotMatch(html, /[āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]/);
  assert.equal(hasPinyin(html), false);
  assert.match(html, /data-pt-2f-shelf-close/);
  assert.match(html, /今日一句/);
  assert.match(html, /data-pt-2f-daily-quote/);
  assert.match(html, /data-pt-2f-quote-next/);
  assert.match(html, />換一句</);
  assert.doesNotMatch(html, /竹簡全文/);
  assert.doesNotMatch(html, /pt-2f-neijing-quote-list/);
  assert.doesNotMatch(html, /pt-2f-neijing-list-heading/);
  assert.doesNotMatch(html, /內經一句/);
  assert.equal((html.match(/<article\b/g) || []).length, 1);
  assert.equal((html.match(/data-pt-2f-daily-quote/g) || []).length, 1);
  assert.match(html, new RegExp('data-pt-2f-daily-quote[^>]*data-quote-id="' + today.id + '"|data-quote-id="' + today.id + '"[^>]*data-pt-2f-daily-quote'));
  assert.equal((html.match(new RegExp('data-quote-id="' + today.id + '"', 'g')) || []).length, 1);
  assert.match(html, new RegExp((dailyIdx + 1) + ' / ' + NEIJING_QUOTES.length));
  assert.match(html, new RegExp(today.source.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')));
});

test('今日一句只顯示注音行，不重複純文字標題', () => {
  const when = taipeiDate('2026-11-30T12:00:00');
  const today = dailyQuoteAt(when);
  assert.ok(today && today.id && today.text && today.source);
  const html = quoteListHtml(when);
  const dailyMatch = html.match(/<div class="pt-2f-neijing-daily">([\s\S]*?)<\/div>/);
  assert.ok(dailyMatch, '應有今日一句卡片');
  const daily = dailyMatch[1];
  assert.match(daily, /今日一句/);
  const textRe = today.text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const srcRe = today.source.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  assert.match(daily, new RegExp('aria-label="' + textRe + '"'));
  assert.match(daily, new RegExp(srcRe));
  const firstRuby = today.parts.find((p) => typeof p !== 'string');
  assert.ok(firstRuby);
  assert.match(daily, new RegExp('<ruby>' + firstRuby.ch + '<rt>' + firstRuby.zy.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '<\\/rt><\\/ruby>'));
  assert.match(daily, /白話/);
  assert.doesNotMatch(daily, /pt-2f-neijing-quote-title/);
  assert.doesNotMatch(daily, /<h3/);
});

test('標題若是引文子字串則視為重複，濃縮標題則否', () => {
  assert.equal(quoteTitleDuplicatesText('上工治未病', '上工治未病，不治已病。'), true);
  assert.equal(quoteTitleDuplicatesText('聖人不治已病治未病', '聖人不治已病治未病，不治已亂治未亂。'), true);
  assert.equal(quoteTitleDuplicatesText('正氣存內，邪不可干', '正氣存內，邪不可干。'), true);
  assert.equal(quoteTitleDuplicatesText('恬淡虛無，真氣從之', '虛邪賊風，避之有時；恬淡虛無，真氣從之；精神內守，病安從來？'), true);
  assert.equal(quoteTitleDuplicatesText('天覆地載，莫貴於人', '天覆地載，萬物悉備，莫貴於人。'), false);
  assert.equal(quoteTitleDuplicatesText('', '上工治未病，不治已病。'), false);
});

test('非當日一句仍依規則隱藏重複標題、保留濃縮標題', () => {
  const when = taipeiDate('2026-11-30T12:00:00');
  const shangIdx = NEIJING_QUOTES.findIndex((q) => q.id === 'shang-gong');
  const moIdx = NEIJING_QUOTES.findIndex((q) => q.id === 'mo-gui-yu-ren');
  assert.ok(shangIdx >= 0 && moIdx >= 0);
  const shang = quoteListHtml(when, shangIdx);
  assert.doesNotMatch(shang, /竹簡全文/);
  assert.match(shang, /內經一句/);
  assert.doesNotMatch(shang, /今日一句/);
  assert.doesNotMatch(shang, /data-pt-2f-daily-quote/);
  assert.equal((shang.match(/<article\b/g) || []).length, 1);
  assert.match(shang, /data-quote-id="shang-gong"/);
  assert.doesNotMatch(shang, /pt-2f-neijing-quote-title/);
  assert.match(shang, /<ruby>上<rt>ㄕㄤˋ<\/rt><\/ruby>/);
  assert.match(shang, /《靈樞・逆順》/);
  assert.match(shang, /白話/);
  assert.match(shang, new RegExp((shangIdx + 1) + ' / ' + NEIJING_QUOTES.length));

  const mo = quoteListHtml(when, moIdx);
  assert.match(mo, /內經一句/);
  assert.doesNotMatch(mo, /今日一句/);
  assert.match(mo, /<h3 class="pt-2f-neijing-quote-title">天覆地載，莫貴於人<\/h3>/);
  assert.match(mo, /<ruby>天<rt>ㄊㄧㄢ<\/rt><\/ruby>/);
  assert.match(mo, /《素問・寶命全形論》/);
  assert.match(mo, /白話/);
  assert.equal((mo.match(/<h3 class="pt-2f-neijing-quote-title">/g) || []).length, 1);
});

test('換一句依序輪播，不會重複當前句，繞一圈回到今日一句', () => {
  const when = taipeiDate('2026-11-30T12:00:00');
  const start = dailyQuoteIndex(when);
  const n = NEIJING_QUOTES.length;
  let idx = start;
  const seen = new Set([idx]);
  for (let i = 0; i < n - 1; i++) {
    const next = nextQuoteIndex(idx, when);
    assert.notEqual(next, idx);
    assert.equal(next, (idx + 1) % n);
    const html = quoteListHtml(when, next);
    assert.equal((html.match(/<article\b/g) || []).length, 1);
    assert.match(html, new RegExp('data-quote-id="' + NEIJING_QUOTES[next].id + '"'));
    if (next === start) {
      assert.match(html, /今日一句/);
      assert.doesNotMatch(html, /內經一句/);
    } else {
      assert.match(html, /內經一句/);
      assert.doesNotMatch(html, /今日一句/);
      assert.doesNotMatch(html, /data-pt-2f-daily-quote/);
    }
    idx = next;
    seen.add(idx);
  }
  assert.equal(seen.size, n);
  assert.equal(nextQuoteIndex(idx, when), start);
  assert.equal(nextQuoteIndex(undefined, when), (start + 1) % n);
  assert.equal(nextQuoteIndex(-1, when), 0);
});

test('今日一句依臺北日期穩定選句，一個月內不重複', () => {
  const a = dailyQuoteIndex(taipeiDate('2026-11-30T00:00:00'));
  const b = dailyQuoteIndex(taipeiDate('2026-11-30T23:59:00'));
  const c = dailyQuoteIndex(taipeiDate('2026-12-01T00:00:00'));
  assert.equal(a, b);
  assert.notEqual(a, c);
  assert.equal(dailyQuoteIndex(new Date('2026-11-30T15:00:00Z')), a);
  assert.equal(dailyQuoteIndex(new Date('2026-11-30T16:00:00Z')), c);
  assert.deepEqual(taipeiYmd(new Date('2026-11-30T16:00:00Z')), { year: 2026, month: 12, day: 1 });
  const q = dailyQuoteAt(taipeiDate('2026-11-30T12:00:00'));
  assert.equal(q, NEIJING_QUOTES[a]);
  assert.equal(dailyQuoteAt(taipeiDate('2026-11-30T08:00:00')).id, q.id);
  const seen = new Set();
  for (let d = 1; d <= 31; d++) {
    const iso = '2026-01-' + String(d).padStart(2, '0') + 'T12:00:00';
    seen.add(dailyQuoteIndex(taipeiDate(iso)));
  }
  assert.equal(seen.size, 31);
  assert.equal(typeof taipeiDayNumber(taipeiDate('2026-11-30T12:00:00')), 'number');
});

test('十二經都有《靈樞・經脈》循行，到是動則病之前', () => {
  const ids = ['LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE', 'GB', 'LR'];
  assert.deepEqual(Object.keys(JINGMAI_PASSAGES).sort(), ids.slice().sort());
  for (const id of ids) {
    const row = passageFor(id);
    assert.equal(row.source, '《靈樞・經脈》');
    assert.ok(row.text.length > 20, id);
    assert.doesNotMatch(row.text, /是動則病/);
    assert.doesNotMatch(row.text, /一作/);
    assert.ok(row.plain.length > 10, id);
  }
  assert.match(passageFor('LU').text, /起於中焦，下絡大腸/);
  assert.match(passageFor('TE').text, /循手表腕/);
  assert.doesNotMatch(passageFor('TE').text, /手錶腕/);
});

test('全部與區域模式不顯示對照卡；任督不杜撰循行', () => {
  assert.equal(shouldShowPassageCard({ mode: 'meridian', meridian: null }), false);
  assert.equal(shouldShowPassageCard({ mode: 'meridian', meridian: '' }), false);
  assert.equal(shouldShowPassageCard({ mode: 'region', meridian: 'LU', region: 'waist' }), false);
  assert.equal(shouldShowPassageCard({ mode: 'meridian', meridian: 'LU' }), true);
  assert.equal(passageCardHtml({ mode: 'meridian', meridian: null }), '');
  const lu = passageCardHtml({ mode: 'meridian', meridian: 'LU' });
  assert.match(lu, /起於中焦/);
  assert.match(lu, /<ruby>臑<rt>ㄋㄠˋ<\/rt><\/ruby>/);
  assert.match(lu, /白話/);
  const gv = passageFor('GV');
  const cv = passageFor('CV');
  assert.equal(gv.text, '');
  assert.equal(cv.text, '');
  assert.equal(gv, REN_DU_NOTE.GV);
  assert.match(gv.plain, /骨空論/);
  const gvHtml = passageCardHtml({ mode: 'meridian', meridian: 'GV' });
  assert.doesNotMatch(gvHtml, /起於/);
  assert.match(gvHtml, /骨空論/);
});

test('子午流注納子法：臺北時間、含子時跨日', () => {
  assert.equal(ZIWU_TZ, 'Asia/Taipei');
  assert.equal(ZIWU_PERIODS.length, 12);
  assert.deepEqual(
    ZIWU_PERIODS.map((p) => p.meridianId),
    ['GB', 'LR', 'LU', 'LI', 'ST', 'SP', 'HT', 'SI', 'BL', 'KI', 'PC', 'TE']
  );
  assert.equal(ziwuIndexForHour(23), 0);
  assert.equal(ziwuIndexForHour(0), 0);
  assert.equal(ziwuIndexForHour(1), 1);
  assert.equal(ziwuIndexForHour(11), 6);
  assert.equal(ziwuIndexForHour(12), 6);
  assert.equal(ziwuIndexForHour(22), 11);

  const noon = ziwuPeriodAt(taipeiDate('2026-11-30T12:00:00'));
  assert.equal(noon.branch, '午');
  assert.equal(noon.meridianId, 'HT');
  assert.equal(noon.hour, 12);
  assert.equal(formatZiwuRange(noon), '11:00–13:00');

  const ziLate = ziwuPeriodAt(taipeiDate('2026-11-30T23:30:00'));
  assert.equal(ziLate.branch, '子');
  assert.equal(ziLate.meridianId, 'GB');
  assert.equal(formatZiwuRange(ziLate), '23:00–01:00');

  const ziEarly = ziwuPeriodAt(taipeiDate('2026-12-01T00:30:00'));
  assert.equal(ziEarly.branch, '子');
  assert.equal(ziEarly.meridianId, 'GB');

  const yin = ziwuPeriodAt(taipeiDate('2026-11-30T03:00:00'));
  assert.equal(yin.branch, '寅');
  assert.equal(yin.meridianId, 'LU');

  const hm = taipeiHourMinute(new Date('2026-11-30T04:00:00Z'));
  assert.equal(hm.hour, 12);
  assert.equal(hm.minute, 0);
});

test('子午流注指針：23:00 在子格前緣，00:00 正指子，正午指午', () => {
  const near = (a, b) => assert.ok(Math.abs(a - b) < 1e-9, a + ' != ' + b);
  near(ziwuHandAngle(taipeiDate('2026-11-30T00:00:00')), -Math.PI / 2);
  near(ziwuHandAngle(taipeiDate('2026-11-30T12:00:00')), Math.PI / 2);
  near(ziwuHandAngle(taipeiDate('2026-11-30T23:00:00')), -Math.PI / 2 - Math.PI / 12);
  near(ziwuHandAngle(taipeiDate('2026-11-30T15:00:00')), 3 * Math.PI / 4);
  const noon = ziwuPeriodAt(taipeiDate('2026-11-30T12:00:00'));
  near(ziwuHandAngle(noon), Math.PI / 2);
});

test('時辰鐘掛在左牆靠窗空牆，避開架子、紙燈與落地窗', () => {
  const ui = readFileSync(join(root, 'private-team-2f-neijing-ui.js'), 'utf8');
  // 仍在左牆、面向房內；比舊位置更靠後牆、略高，不會疊到竹簡架或落地窗。
  assert.match(ui, /clock\.position\.set\(-FLOOR_HALF \+ 0\.09, 1\.58, -1\.08\)/);
  assert.doesNotMatch(ui, /clock\.position\.set\(-FLOOR_HALF \+ 0\.09, 1\.42, -0\.42\)/);
  assert.match(ui, /clock\.rotation\.y = Math\.PI \/ 2/);
  assert.match(ui, /2f:ziwu-clock/);
});

test('時辰方塊已拿掉，改由牆上銅鐘顯示並可點選當令經', () => {
  const data = readFileSync(join(root, 'private-team-2f-neijing.js'), 'utf8');
  const ui = readFileSync(join(root, 'private-team-2f-neijing-ui.js'), 'utf8');
  const clock = readFileSync(join(root, 'private-team-2f-ziwu-clock.js'), 'utf8');
  const input = readFileSync(join(root, 'private-team-scene-build-input.js'), 'utf8');
  assert.doesNotMatch(data, /clockHudHtml/);
  assert.doesNotMatch(data, /pt-2f-ziwu-chip/);
  assert.doesNotMatch(ui, /clockHudHtml/);
  assert.doesNotMatch(ui, /pt-2f-ziwu-chip/);
  assert.doesNotMatch(ui, /pt-2f-neijing-hud/);
  assert.match(ui, /private-team-2f-ziwu-clock\.js/);
  assert.match(clock, /drawZiwuClockFace/);
  assert.match(clock, /branchZy/);
  assert.match(clock, /納子法・後世整理/);
  assert.match(clock, /2f:ziwu-clock/);
  assert.match(input, /子午流注（後世整理，非內經原文），點選當令經絡/);
});

test('首屏模組不靜態引入內經資料，二樓用動態 import', () => {
  const page = readFileSync(join(root, 'private-team-page.js'), 'utf8');
  const scene = readFileSync(join(root, 'private-team-scene.js'), 'utf8');
  const floor2 = readFileSync(join(root, 'private-team-scene-2f.js'), 'utf8');
  assert.doesNotMatch(page, /private-team-2f-neijing/);
  assert.doesNotMatch(scene, /private-team-2f-neijing/);
  assert.match(floor2, /import\('\.\/private-team-2f-neijing-ui\.js'\)/);
  assert.doesNotMatch(floor2, /^import .+private-team-2f-neijing/m);
  assert.match(floor2, /2f:bamboo-shelf/);
  assert.match(floor2, /2f:ziwu-clock/);
});

test('girl.setFilter 本體會通知 onFilterChange，不是只包外層參考', () => {
  const src = readFileSync(join(root, 'private-team-2f-girl.js'), 'utf8');
  assert.match(src, /function setFilter\([\s\S]*notifyFilterChange\(\)/);
  assert.match(src, /function onFilterChange\(/);
  assert.match(src, /onFilterChange,/);
});

test('內經 UI 改訂閱 onFilterChange，書架正面朝房間', () => {
  const src = readFileSync(join(root, 'private-team-2f-neijing-ui.js'), 'utf8');
  assert.match(src, /onFilterChange/);
  assert.match(src, /不要再轉 90 度/);
  assert.doesNotMatch(src, /shelf\.rotation\.y\s*=\s*Math\.PI\s*\/\s*2/);
  assert.match(src, /竹簡/);
});

test('書架沒有漂浮標籤，仍有微光與游標高亮，HUD 不再放竹簡按鈕', () => {
  const ui = readFileSync(join(root, 'private-team-2f-neijing-ui.js'), 'utf8');
  const data = readFileSync(join(root, 'private-team-2f-neijing.js'), 'utf8');
  const input = readFileSync(join(root, 'private-team-scene-build-input.js'), 'utf8');
  assert.match(ui, /setBambooShelfHover/);
  assert.match(ui, /setShelfHover/);
  assert.doesNotMatch(ui, /floor2BambooShelfSign/);
  assert.doesNotMatch(ui, /shelfLabelTexture/);
  assert.match(ui, /floor2BambooShelfHit/);
  assert.doesNotMatch(ui, /fillText\('竹簡'/);
  assert.match(ui, /shelfGlowTexture/);
  assert.doesNotMatch(data, /pt-2f-ziwu-chip/);
  assert.doesNotMatch(data, /data-pt-2f-shelf-open/);
  assert.match(input, /applyBambooShelfHover/);
  assert.match(input, /hover === '2f:bamboo-shelf'/);
  assert.match(input, /canvas\.title = '竹簡'/);
});
