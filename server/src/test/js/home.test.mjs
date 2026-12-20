import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const EMAIL = ['p47', '747', '56'].join('') + String.fromCharCode(64) + ['gma', 'il.', 'com'].join('');

test('首頁是個人介紹，有作者文案、照片與兩個入口（App 下載、裝置主控台），沒有水族箱', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/home.css'), 'utf8');
  assert.match(html, /<title>Oki Reef<\/title>/);
  assert.match(html, /aria-label="個人介紹"/);
  assert.match(html, /關於我/);
  assert.match(html, /data-home-about><!--HOME_ABOUT_START-->東海資工系畢業，軟韌體工程師，擅長推拿拔罐。<!--HOME_ABOUT_END--><\/p>/);
  assert.match(html, /— p4774756/);
  assert.match(html, /\/api\/home-photo/);
  assert.match(html, /href="\/download">App 下載<\/a>/);
  assert.match(html, /href="\/console.html">裝置主控台<\/a>/);
  assert.match(html, /\/css\/home\.css\?v=\{\{SERVER_ASSET_QUERY\}\}/);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/home-nav\.js/);
  assert.match(html, /\{\{DONATE_HOME_LINK\}\}/);
  assert.doesNotMatch(html, /施工進度/);
  assert.doesNotMatch(html, /寫程式快十年/);
  assert.doesNotMatch(html, /簽到本|graffiti/i, '簽到本已徹底移除（#1675）');
  assert.ok(html.indexOf('>App 下載<') < html.indexOf('>裝置主控台<'), '入口順序：App 下載、裝置主控台');
  assert.doesNotMatch(html, /aquarium-canvas|<canvas[^>]*aquarium/);
  assert.doesNotMatch(html, /pixel-aquarium/);
  assert.doesNotMatch(html, /data-aquarium/);
  assert.equal(html.includes(EMAIL), false);
  assert.match(css, /\.home-card\s*\{/);
  assert.match(css, /@media \(max-width: 720px\)/);
});

test('下載頁與裝置頁關閉鍵回到首頁', () => {
  const download = readFileSync(join(publicRoot, 'download.html'), 'utf8');
  const consoleHtml = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(download, /href="\/" aria-label="回首頁"/);
  assert.match(
    consoleHtml,
    /<a class="maple-close-x console-close-x" href="\/" aria-label="關閉並回到首頁" title="回到首頁">×<\/a>/
  );
});

test('首頁已移除 (M) 寫信給站長與 mailto 聯絡模組', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.doesNotMatch(html, /寫信給站長|data-home-mail|data-bbs-key="m"|\(M\)|mailto:/);
  assert.doesNotMatch(html, /\/home\.js/);
  assert.equal(html.includes(EMAIL), false);
});
