import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const mod = await loadPublicModule('accounts-panel.js');
const here = dirname(fileURLToPath(import.meta.url));
const consoleHtml = readFileSync(join(here, '..', '..', 'main', 'resources', 'public', 'console.html'), 'utf8');

test('#1926 帳號列：啟用狀態、裝置與操作按鈕', () => {
  const html = mod.accountRowHtml({ username: 'amy', enabled: true, devices: ['amy-pc', 'amy-nb'], createdAt: Date.UTC(2026, 11, 17) });
  assert.ok(html.includes('data-username="amy"'));
  assert.ok(html.includes('啟用中'));
  assert.ok(html.includes('amy-pc、amy-nb'));
  for (const action of ['password', 'token', 'disable', 'delete']) {
    assert.ok(html.includes('data-account-action="' + action + '"'), action);
  }
  const off = mod.accountRowHtml({ username: 'bob', enabled: false, devices: [] });
  assert.ok(off.includes('已停用'));
  assert.ok(off.includes('data-account-action="enable"'));
  assert.ok(off.includes('is-disabled'));
  assert.ok(off.includes('還沒有裝置'));
});

test('#1926 帳號列跳脫（帳號、裝置名稱）', () => {
  const html = mod.accountRowHtml({ username: '"><img src=x>', enabled: true, devices: ['<script>'] });
  assert.ok(!html.includes('<img'));
  assert.ok(!html.includes('<script>'));
  assert.equal(mod.accountsListHtml([]).includes('還沒有一般帳號'), true);
});

test('#1926 主控台：帳號分頁、關於我與圖庫只給 admin，裝置頁有「顯示全部裝置」開關', () => {
  assert.match(consoleHtml, /data-tab="accounts"[^>]*data-admin-only/);
  assert.match(consoleHtml, /data-tab="about"[^>]*data-admin-only/);
  assert.match(consoleHtml, /data-tab="gallery"[^>]*data-admin-only/);
  assert.doesNotMatch(consoleHtml, /data-tab="devices"[^>]*data-admin-only/);
  assert.ok(consoleHtml.includes('顯示全部裝置'));
  assert.ok(consoleHtml.includes('id="consoleLoginUsername"'));
  assert.ok(consoleHtml.includes('id="panel-accounts"'));
  assert.ok(!consoleHtml.includes('打卡'));
});

test('#1926 一般帳號的 CSS 會藏 data-admin-only', () => {
  const css = readFileSync(join(here, '..', '..', 'main', 'resources', 'public', 'css', 'console.css'), 'utf8');
  assert.match(css, /\.is-member \[data-admin-only\]/);
});
