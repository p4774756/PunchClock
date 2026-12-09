import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const EMAIL = ['p47', '747', '56'].join('') + String.fromCharCode(64) + ['gma', 'il.', 'com'].join('');

test('首頁是個人介紹，有作者文案、照片與三個入口（App 下載、裝置主控台、簽到本），沒有水族箱', () => {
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
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/home\.js/);
  assert.match(html, /\{\{DONATE_HOME_LINK\}\}/);
  assert.doesNotMatch(html, /施工進度/);
  assert.doesNotMatch(html, /寫程式快十年/);
  assert.match(html, /data-open-graffiti[^>]*>簽到本<\/button>/, '簽到本按鈕在首頁');
  assert.match(html, /id="graffitiBoard"/);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/home-graffiti\.js/);
  assert.ok(html.indexOf('>App 下載<') < html.indexOf('>裝置主控台<') && html.indexOf('>裝置主控台<') < html.indexOf('>簽到本</button>'),
    '入口順序：App 下載、裝置主控台、簽到本');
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

test('home.js 分段組出信箱，原始碼不含完整字串', async () => {
  const src = readFileSync(join(publicRoot, 'js/home.js'), 'utf8');
  assert.equal(src.includes(EMAIL), false);
  const { authorEmail, authorMailto, authorHandle, mountHomeContact } = await loadPublicModule('home.js');
  assert.equal(authorHandle(), 'p4774756');
  assert.equal(authorEmail(), EMAIL);
  assert.equal(authorMailto(), 'mailto:' + EMAIL);

  const text = { textContent: '' };
  const listeners = {};
  const btn = {
    addEventListener(type, fn) { listeners[type] = fn; },
    removeEventListener(type, fn) { if (listeners[type] === fn) delete listeners[type]; }
  };
  const doc = {
    querySelector(sel) {
      if (sel === '[data-home-mail]') return btn;
      if (sel === '[data-home-mail-text]') return text;
      return null;
    }
  };
  const opened = [];
  const api = mountHomeContact({ doc, win: {}, openMail: (href) => opened.push(href) });
  assert.equal(text.textContent, EMAIL);
  listeners.click();
  assert.deepEqual(opened, ['mailto:' + EMAIL]);
  api.destroy();
  assert.equal(listeners.click, undefined);
});
