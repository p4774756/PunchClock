import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('裝置頁頂欄為任務、施工進度、回水族箱', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /data-tab="devices"/);
  assert.match(html, /data-tab="roadmap"/);
  assert.doesNotMatch(html, /data-open-roadmap/);
  assert.doesNotMatch(html, /id="roadmapBoard"[^>]*role="dialog"/);
  assert.doesNotMatch(html, /<section[^>]*id="roadmapBoard"/);
  assert.match(html, /id="panel-roadmap"/);
  assert.match(html, /href="\/">水族箱<\/a>/);
  assert.doesNotMatch(html, /辦公室<\/a>/);
  assert.doesNotMatch(html, /data-tab="system"/);
  assert.doesNotMatch(html, /id="panel-system"/);
  assert.doesNotMatch(html, /href="\/dev-status"/);
  assert.doesNotMatch(html, /開發機狀態/);
  const css = readFileSync(join(publicRoot, 'css/console.css'), 'utf8');
  assert.match(css, /\.console-auth a\[href="\/logout"\]\s*\{[^}]*display:\s*none\s*!important/);
});

test('裝置頁結構：未登入閘門、裝置清單與儀表板腳本', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /id="panel-guest-gate"/);
  assert.match(html, /id="panel-devices"/);
  assert.match(html, /id="clientContainer"/);
  assert.match(html, /\/js\/dash-tab\.js/);
  assert.match(html, /\/js\/dashboard\.js/);
  assert.match(html, /\/js\/console-boot\.js/);
  assert.match(html, /\{\{AUTH_BODY_CLASS\}\}/);
  assert.match(html, /\{\{AUTH_JS_BOOL\}\}/);
});

test('儀表板認得 /console.html 路徑', () => {
  const js = readFileSync(join(publicRoot, 'js/dashboard.js'), 'utf8');
  assert.match(js, /path === '\/console\.html'/);
});
