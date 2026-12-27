import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');
const ESC = '\u001b';

test('#1791 /bbs 頁：自成一頁、同站腳本、手機快捷鍵列與中文輸入列都在，不連外部站', () => {
  const html = read('bbs.html');
  assert.match(html, /<canvas[^>]*data-bbs-canvas/);
  assert.match(html, /data-bbs-keybar/);
  assert.match(html, /data-bbs-ime-input/);
  assert.match(html, /data-ime-send="text">送出</);
  assert.match(html, /data-ime-send="enter">送出\+Enter</);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/bbs-web\.js/);
  assert.match(html, /\/css\/bbs-web\.css\?v=\{\{SERVER_ASSET_QUERY\}\}/);
  assert.match(html, /name="viewport"/);
  assert.doesNotMatch(html, /https?:\/\/(?!www\.w3\.org)/, '頁面不引用任何外部網址');
  const all = html + read('css/bbs-web.css') + read('js/bbs-web.js') + read('js/bbs-term.js');
  assert.doesNotMatch(all, /打卡/);
  assert.doesNotMatch(read('js/bbs-web.js'), /ptt\.cc|wss?:\/\/[a-z]/i, '只連同站，沒有外部 WebSocket 位址');
});

test('#1791 字寬跟伺服器同一份規則：中文與框線符號 2 格、英數 1 格', async () => {
  const { cellWidth } = await loadPublicModule('bbs-term.js');
  assert.equal(cellWidth('A'.codePointAt(0)), 1);
  assert.equal(cellWidth('中'.codePointAt(0)), 2);
  assert.equal(cellWidth('，'.codePointAt(0)), 2);
  assert.equal(cellWidth('─'.codePointAt(0)), 2);
  assert.equal(cellWidth('▶'.codePointAt(0)), 2);
  assert.equal(cellWidth(0x1b), 0);
});

test('#1791 終端機：定位、換色、全形對齊、清除', async () => {
  const { Terminal, FLAGS } = await loadPublicModule('bbs-term.js');
  const t = new Terminal(80, 24);
  t.write(ESC + '[2J' + ESC + '[H' + ESC + '[1;33m茶水間' + ESC + '[m Bbs');
  assert.equal(t.lines()[0], '茶水間 Bbs');
  const c0 = t.cells[0][0];
  assert.equal(c0.w, 2);
  assert.equal(t.cells[0][1].w, 0, '全形字的第二格是延續格');
  assert.equal(t.cells[0][6].ch, ' ');
  assert.equal(t.cells[0][7].ch, 'B', '3 個全形字佔 6 格，空白 1 格，B 在第 8 格');
  assert.deepEqual(t.colors(c0), { fg: 11, bg: 0 }, '粗體黃 → 亮黃');
  assert.equal(t.cells[0][7].flags, 0);

  t.write(ESC + '[5;10H' + ESC + '[7mHI' + ESC + '[m');
  assert.equal(t.cells[4][9].ch, 'H');
  assert.deepEqual(t.colors(t.cells[4][9]), { fg: 0, bg: 7 }, '反白交換前景背景');
  assert.ok(t.cells[4][9].flags & FLAGS.INVERSE);
  assert.equal(t.x, 11);
  assert.equal(t.y, 4);

  t.write(ESC + '[5;10H' + ESC + '[K');
  assert.equal(t.lines()[4], '');
  t.write(ESC + '[?25l');
  assert.equal(t.cursorVisible, false);
  t.write(ESC + '[?25h');
  assert.equal(t.cursorVisible, true);
});

test('#1791 終端機：背景色、整列貼滿 80 欄不多換行、蓋掉半個全形字會清乾淨', async () => {
  const { Terminal } = await loadPublicModule('bbs-term.js');
  const t = new Terminal(80, 24);
  t.write(ESC + '[1;1H' + ESC + '[44;37m' + 'x'.repeat(80) + ESC + '[m');
  assert.equal(t.y, 0, '寫滿一列後游標先不換行');
  assert.equal(t.cells[0][79].bg, 4);
  t.write(ESC + '[2;1H中');
  t.write(ESC + '[2;2Hz');
  assert.equal(t.lines()[1], ' z', '蓋到全形字右半邊：整個字清掉');
  t.write(ESC + '[2;80H中');
  assert.equal(t.lines()[2].trim(), '中', '最後一欄放不下全形字，換到下一列');
  // 跨 frame 被切斷的色碼也要接得起來
  const u = new Terminal(80, 24);
  u.write(ESC + '[1');
  u.write(';31mR' + ESC + '[m');
  assert.deepEqual(u.colors(u.cells[0][0]), { fg: 9, bg: 0 });
  // CRLF 與捲動
  const s = new Terminal(80, 3);
  s.write('a\r\nb\r\nc\r\nd');
  assert.deepEqual(s.lines(), ['b', 'c', 'd']);
});

test('#1791 鍵盤：方向鍵、Enter、退格、Esc、PgUp/PgDn、Ctrl+P/X/E/C 都轉成 BBS 看得懂的字串', async () => {
  const { encodeKey } = await loadPublicModule('bbs-term.js');
  const k = (key, extra) => encodeKey({ key, ...(extra || {}) });
  assert.equal(k('ArrowUp'), ESC + '[A');
  assert.equal(k('ArrowDown'), ESC + '[B');
  assert.equal(k('ArrowRight'), ESC + '[C');
  assert.equal(k('ArrowLeft'), ESC + '[D');
  assert.equal(k('PageUp'), ESC + '[5~');
  assert.equal(k('PageDown'), ESC + '[6~');
  assert.equal(k('Home'), ESC + '[1~');
  assert.equal(k('End'), ESC + '[4~');
  assert.equal(k('Delete'), ESC + '[3~');
  assert.equal(k('Enter'), '\r');
  assert.equal(k('Backspace'), '\u007f');
  assert.equal(k('Escape'), ESC);
  assert.equal(k('Tab'), '\t');
  assert.equal(k('p', { ctrlKey: true }), '\u0010');
  assert.equal(k('x', { ctrlKey: true }), '\u0018');
  assert.equal(k('e', { ctrlKey: true }), '\u0005');
  assert.equal(k('c', { ctrlKey: true }), '\u0003');
  assert.equal(k('X', { shiftKey: true }), 'X');
  assert.equal(k('q'), 'q');
  assert.equal(k('Shift'), null);
  assert.equal(k('t', { metaKey: true }), null, '瀏覽器快速鍵不攔截');
  assert.equal(k('a', { isComposing: true }), null, '輸入法組字中不送，等 compositionend');
  assert.equal(encodeKey({ key: 'Process', keyCode: 229 }), null);
});

test('#1791 手機輸入列：換行變 Enter、長文字分段不拆代理對；快捷鍵列含規格要求的全部按鈕', async () => {
  const { splitForSend, SHORTCUTS } = await loadPublicModule('bbs-term.js');
  assert.deepEqual(splitForSend('你好\n世界\r\n!'), ['你好\r世界\r!']);
  const parts = splitForSend('😀'.repeat(5), 4);
  assert.deepEqual(parts, ['😀😀', '😀😀', '😀']);
  assert.deepEqual(splitForSend(''), []);
  const labels = SHORTCUTS.map((s) => s.label);
  for (const want of ['↑', '↓', '←', '→', 'Enter', 'PgUp', 'PgDn', '^P 發文', 'X 推文', '^X 存檔', '^E 符號', 'q 返回', '重連']) {
    assert.ok(labels.includes(want), '缺少按鈕 ' + want);
  }
  const by = Object.fromEntries(SHORTCUTS.map((s) => [s.label, s]));
  assert.equal(by['^P 發文'].send, '\u0010');
  assert.equal(by['^X 存檔'].send, '\u0018');
  assert.equal(by['^E 符號'].send, '\u0005');
  assert.equal(by['X 推文'].send, 'X');
  assert.equal(by['q 返回'].send, 'q');
  assert.equal(by['重連'].action, 'reconnect');
});

test('#1791 連線位址跟著頁面協定：http → ws、https → wss，永遠是同站 /ws/bbs', async () => {
  const { bbsSocketUrl, fitCell } = await loadPublicModule('bbs-web.js');
  assert.equal(bbsSocketUrl({ protocol: 'http:', host: 'localhost:3000' }), 'ws://localhost:3000/ws/bbs');
  assert.equal(bbsSocketUrl({ protocol: 'https:', host: 'x.example.com' }), 'wss://x.example.com/ws/bbs');
  const phone = fitCell(390, 500, true);
  assert.ok(phone.cw * 80 <= 390, '手機寬度放得進 80 欄');
  const wide = fitCell(1600, 700, false);
  assert.ok(wide.ch * 24 <= 700 && wide.cw * 80 <= 1600);
});

test('#1811 首頁不再有 BBS 入口；首頁的「經絡穴位」（/meridian，快速鍵 J）入口也已移除，/bbs 頁本身仍保留', () => {
  const html = read('index.html');
  assert.doesNotMatch(html, /href="\/bbs"/);
  assert.doesNotMatch(html, /茶水間 BBS/);
  assert.doesNotMatch(html, /data-bbs-key="b"/);
  assert.doesNotMatch(html, /href="\/meridian"/);
  assert.doesNotMatch(html, /經絡穴位/);
  assert.doesNotMatch(html, /data-bbs-key="j"/);
  assert.match(read('bbs.html'), /data-bbs-keybar/);
});
