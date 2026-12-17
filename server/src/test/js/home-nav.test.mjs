import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

test('#1528 首頁：下載、主控台都在首頁開彈窗／面板，初次載入不含主控台程式', () => {
  const html = read('index.html');
  assert.match(html, /data-open-download aria-haspopup="dialog" href="\/download">App 下載<\/a>/);
  assert.match(html, /data-open-console aria-haspopup="dialog" href="\/console.html">裝置主控台<\/a>/);
  assert.match(html, /id="downloadModal" class="site-modal" hidden/);
  assert.match(html, /id="consoleModal" class="site-modal" hidden/);
  assert.match(html, /data-console-mount/);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/home-nav\.js/);
  assert.match(html, /\/css\/site-modal\.css/);
  assert.doesNotMatch(html, /dashboard\.js|console-boot\.js|<iframe/);
  const nav = read('js/home-nav.js');
  assert.match(nav, /import\('\.\/console-mount\.js'\)/, '主控台按下才動態載入');
  assert.doesNotMatch(nav, /^import .*dashboard/m);
});

test('#1528 彈窗共用：淡入淡出、Esc／✕／點背景關閉', () => {
  const js = read('js/site-modal.js');
  assert.match(js, /export function openModal/);
  assert.match(js, /export function closeModal/);
  assert.match(js, /Escape/);
  assert.match(js, /data-site-modal-close/);
  assert.match(js, /target === el/);
  const css = read('css/site-modal.css');
  assert.match(css, /\.site-modal\s*\{[^}]*transition:\s*opacity/);
  assert.match(css, /\.site-modal\.is-open\s*\{[^}]*opacity:\s*1/);
  assert.match(css, /prefers-reduced-motion/);
});

test('#1528 /download 改用首頁字體與背景，不再用 lab-office', () => {
  const html = read('download.html');
  assert.match(html, /<body class="home-page download-page">/);
  assert.match(html, /href="\/css\/home\.css"/);
  assert.doesNotMatch(html, /lab-office/);
  assert.match(html, /class="download-body"/);
  assert.match(html, /aria-label="回首頁"/);
});

test('#1528 主控台 CSS 重設只作用在主控台容器，不影響首頁', () => {
  const css = read('css/dashboard.css');
  assert.doesNotMatch(css, /^\s*\*\s*\{/m);
  assert.doesNotMatch(css, /^\s*body\s*\{/m);
  assert.doesNotMatch(css, /^\s*a\s*\{/m);
  assert.match(css, /:where\(body\.console-page, body\.console-page \*, \.console-root, \.console-root \*\)/);
});

test('#1932 首頁彈窗按 ← 關閉：焦點在輸入框時不觸發；彈窗內顯示 [← / Esc] 關閉視窗', () => {
  const js = read('js/site-modal.js');
  assert.match(js, /ArrowLeft/);
  assert.match(js, /isTypingTarget/);
  assert.match(js, /isContentEditable/);
  const html = read('index.html');
  for (const id of ['downloadModal', 'consoleModal']) {
    const start = html.indexOf('id="' + id + '"');
    const hint = html.indexOf('site-modal-hint', start);
    assert.ok(start >= 0 && hint > start, id + ' 內有關閉提示');
  }
  assert.ok(read('css/bbs.css').includes('.site-modal-hint {'));
});
