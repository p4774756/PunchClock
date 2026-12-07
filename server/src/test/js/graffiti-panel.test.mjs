import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const M = await loadPublicModule('graffiti-panel.js');
const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
const css = readFileSync(join(publicRoot, 'css/graffiti.css'), 'utf8');
const js = readFileSync(join(publicRoot, 'js/graffiti-panel.js'), 'utf8');
const board = html.slice(html.indexOf('id="graffitiBoard"'), html.indexOf('home.js'));

test('署名：沒寫就是「路過的旅人」，最多 12 字', () => {
  assert.equal(M.ANONYMOUS_SIGNATURE, '路過的旅人');
  assert.equal(M.normalizeSignature(''), '路過的旅人');
  assert.equal(M.normalizeSignature('   '), '路過的旅人');
  assert.equal(M.normalizeSignature(' Aaron '), 'Aaron');
  assert.equal(M.normalizeSignature('一二三四五六七八九十甲乙'), '一二三四五六七八九十甲乙');
  assert.equal(M.normalizeSignature('一二三四五六七八九十甲乙丙'), null);
});

test('拍立得外觀只看 id：同一個 id 永遠一樣，旋轉在 ±3 度內', () => {
  const a = M.cardLook('g-abc');
  assert.deepEqual(M.cardLook('g-abc'), a);
  const kinds = new Set();
  const tilts = new Set();
  for (let i = 0; i < 200; i++) {
    const look = M.cardLook('id-' + i);
    assert.ok(look.tilt >= -3 && look.tilt <= 3, 'tilt ' + look.tilt);
    assert.ok(look.kind === 'pin' || look.kind === 'tape');
    assert.ok(M.CARD_PIN_COLORS.includes(look.pinColor));
    assert.ok(look.tape >= 0 && look.tape < M.CARD_TAPE_COUNT);
    assert.ok(look.lift >= 0 && look.lift <= 2);
    kinds.add(look.kind);
    tilts.add(look.tilt);
  }
  assert.equal(kinds.size, 2, '圖釘和紙膠帶都會出現');
  assert.ok(tilts.size > 10, '角度要分散');
  assert.doesNotThrow(() => M.cardLook(undefined));
});

test('日期顯示每則留言真正的時間，不是固定字串', () => {
  const ms = new Date(2026, 11, 7, 9, 5).getTime();
  assert.equal(M.formatGraffitiDate(ms), '2026-12-07 09:05');
  assert.equal(M.formatGraffitiDate(NaN), '');
  assert.match(js, /when\.textContent = formatGraffitiDate\(item\.createdAt\)/);
});

test('空白畫布判斷只看 alpha，輸出仍是透明底 PNG', () => {
  assert.equal(M.isBlankCanvas({ data: new Uint8ClampedArray([255, 255, 255, 0, 9, 9, 9, 0]) }), true);
  assert.equal(M.isBlankCanvas({ data: new Uint8ClampedArray([0, 0, 0, 0, 9, 9, 9, 3]) }), false);
  assert.match(js, /toBlob\(resolve, 'image\/png'\)/);
  assert.doesNotMatch(js, /fillRect|fillStyle/, '不在畫布上填底色');
});

test('簽到本版面：標題、畫紙四角膠帶、工具膠囊依序是顏色、粗細圓點、圖示', () => {
  assert.match(board, /<h2>簽到本<\/h2>/);
  assert.equal((board.match(/graffiti-tape graffiti-tape-/g) || []).length, 4);
  assert.equal((board.match(/data-graffiti-color="/g) || []).length, 8);
  assert.equal((board.match(/data-graffiti-brush="/g) || []).length, 3);
  const iColor = board.lastIndexOf('data-graffiti-color=');
  const iBrush = board.indexOf('data-graffiti-brush=');
  const iBrushLast = board.lastIndexOf('data-graffiti-brush=');
  const iEraser = board.indexOf('data-graffiti-eraser');
  const iUndo = board.indexOf('data-graffiti-undo');
  const iClear = board.indexOf('data-graffiti-clear');
  assert.ok(iColor < iBrush && iBrushLast < iEraser && iEraser < iUndo && iUndo < iClear);
  for (const attr of ['data-graffiti-eraser', 'data-graffiti-undo', 'data-graffiti-clear']) {
    const tag = board.slice(board.lastIndexOf('<button', board.indexOf(attr)), board.indexOf('</button>', board.indexOf(attr)));
    assert.match(tag, /aria-label="[^"]+"/, attr + ' 有 aria-label');
    assert.match(tag, /title="[^"]+"/, attr + ' 有 title');
  }
  assert.match(board, /data-graffiti-brush="4" aria-label="細筆"/);
  assert.match(board, /data-graffiti-brush="14" aria-label="中筆"/);
  assert.match(board, /data-graffiti-brush="28" aria-label="粗筆"/);
  assert.match(board, /maxlength="12"/);
  assert.match(board, /data-graffiti-submit>貼上簽到本</);
  assert.match(board, /data-graffiti-zoom/);
  assert.match(board, /data-graffiti-list/);
});

test('樣式：軟木板、白色畫紙，沒有橘色條紋；留言牆有圖釘、紙膠帶、hover 擺正', () => {
  assert.doesNotMatch(css, /#c98462|#e7b199|#c4844a/, '拿掉舊的橘色畫布');
  assert.doesNotMatch(css, /linear-gradient\(90deg, rgba\(255, 255, 255, 0\.18\)/, '拿掉直條紋');
  assert.match(css, /\.graffiti-panel \{[^}]*background-image:/s, '軟木板用漸層與雜訊');
  assert.match(css, /\.graffiti-paper \{/);
  assert.match(css, /\.graffiti-pin \{/);
  assert.match(css, /\.graffiti-card-tape \{/);
  assert.match(css, /\.graffiti-card:hover[^{]*\{[^}]*rotate\(0deg\) scale\(/s);
  assert.match(css, /transform: rotate\(var\(--tilt/);
  assert.match(css, /@keyframes graffiti-land/);
  assert.match(css, /prefers-reduced-motion/);
});

test('手機：畫紙在上、留言牆兩欄在下，畫布不讓頁面捲動', () => {
  const mobile = css.slice(css.indexOf('@media (max-width: 760px)'), css.indexOf('@media (prefers-reduced-motion'));
  assert.match(mobile, /\.graffiti-studio \{[^}]*grid-template-columns: 1fr;/s);
  assert.match(css, /\.graffiti-list \{[^}]*grid-template-columns: repeat\(2,/s);
  assert.doesNotMatch(mobile, /\.graffiti-list \{[^}]*grid-template-columns: 1fr/s, '手機留言牆維持兩欄');
  assert.match(css, /\.graffiti-canvas \{[^}]*touch-action: none;/s);
  assert.match(js, /addEventListener\('touchmove', onTouchMove, pointerOpts\)/);
  assert.match(js, /pointerOpts = \{ passive: false \}/);
});

test('留言卡：點照片看大圖，管理員才有刪除，Esc 先關大圖', () => {
  assert.match(js, /graffiti-card-photo/);
  assert.match(js, /openZoom\(item\)/);
  assert.match(js, /if \(isAdmin\(\)\) \{[\s\S]*graffiti-delete[\s\S]*removeItem\(item\.id, card\)/);
  assert.match(js, /if \(closeZoom\(\)\) return;\s*setOpen\(false\)/);
  assert.match(js, /is-landing/);
});
