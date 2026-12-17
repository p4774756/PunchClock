// 網頁畫面驗收截圖工具 scripts/web-verify-shots.mjs 的單元測試（不啟動 Chrome）。
import assert from 'node:assert/strict';
import test from 'node:test';
import { spawnSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  DEFAULTS, findChrome, pageSlug, pageUrl, parseArgs, parseViewports, shotName,
} from '../../../../scripts/web-verify-shots.mjs';

const script = join(dirname(fileURLToPath(import.meta.url)), '../../../../scripts/web-verify-shots.mjs');

test('沒給參數時使用預設值：正式站、首頁與經絡頁、桌機與手機', () => {
  const o = parseArgs([]);
  assert.equal(o.url, DEFAULTS.url);
  assert.deepEqual(o.pageList, ['/', '/meridian']);
  assert.equal(o.out, '/tmp/web-verify-shots');
  assert.deepEqual(o.viewportList.map((v) => [v.name, v.width, v.height]), [
    ['desktop', 1280, 800], ['mobile', 390, 844],
  ]);
  assert.equal(o.viewportList[0].mobile, false);
  assert.equal(o.viewportList[1].mobile, true);
  assert.equal(o.wait, 800);
  assert.equal(o.fullPage, false);
  assert.equal(o.hover, null);
});

test('參數可用空白或等號帶值，並支援 hover／focus／click／full-page', () => {
  const o = parseArgs(['--url=http://localhost:8080', '--pages', '/console.html, /meridian',
    '--out', '/tmp/x', '--hover', '.row', '--focus=.btn', '--click', '[data-open]', '--wait', '0',
    '--full-page', '--timeout', '5000']);
  assert.equal(o.url, 'http://localhost:8080');
  assert.deepEqual(o.pageList, ['/console.html', '/meridian']);
  assert.equal(o.out, '/tmp/x');
  assert.equal(o.hover, '.row');
  assert.equal(o.focus, '.btn');
  assert.equal(o.click, '[data-open]');
  assert.equal(o.wait, 0);
  assert.equal(o.timeout, 5000);
  assert.equal(o.fullPage, true);
});

test('錯誤參數會丟出錯誤', () => {
  assert.throws(() => parseArgs(['--bogus']), /不認得的選項/);
  assert.throws(() => parseArgs(['--url']), /需要一個值/);
  assert.throws(() => parseArgs(['--wait', 'abc']), /--wait/);
  assert.throws(() => parseArgs(['--wait', '-1']), /--wait/);
  assert.throws(() => parseArgs(['--url', 'not a url']), /--url/);
  assert.throws(() => parseArgs(['--pages', ' , ']), /--pages/);
});

test('視窗尺寸解析：名稱可省略，格式錯誤或名稱重複會失敗', () => {
  assert.deepEqual(parseViewports('tablet:768x1024, 500x500'), [
    { name: 'tablet', width: 768, height: 1024, mobile: false },
    { name: '500x500', width: 500, height: 500, mobile: true },
  ]);
  assert.throws(() => parseViewports('desktop-1280'), /格式錯誤/);
  assert.throws(() => parseViewports('a:0x10'), /大於 0/);
  assert.throws(() => parseViewports('a:10x10,a:20x20'), /重複/);
  assert.throws(() => parseViewports(''), /至少要有一個/);
});

test('頁面轉檔名片段與輸出檔名', () => {
  assert.equal(pageSlug('/'), 'home');
  assert.equal(pageSlug(''), 'home');
  assert.equal(pageSlug('/meridian'), 'meridian');
  assert.equal(pageSlug('/console.html'), 'console.html');
  assert.equal(pageSlug('/a/b?x=1'), 'a-b-x-1');
  assert.equal(pageSlug('https://example.com/meridian?q=2'), 'meridian-q-2');
  assert.equal(shotName('/', 'desktop'), 'home-desktop.png');
  assert.equal(shotName('/meridian', 'mobile', 'hover'), 'meridian-mobile-hover.png');
});

test('組頁面網址：相對路徑接在基底網址後，完整網址原樣使用', () => {
  assert.equal(pageUrl('https://example.com', '/meridian'), 'https://example.com/meridian');
  assert.equal(pageUrl('https://example.com/', 'meridian'), 'https://example.com/meridian');
  assert.equal(pageUrl('https://example.com', 'https://other.test/x'), 'https://other.test/x');
});

test('指定不存在的 Chrome 路徑會報錯', () => {
  assert.throws(() => findChrome('/definitely/not/here/chrome'), /找不到指定的 Chrome/);
});

test('--help 以結束碼 0 印出說明；未知選項結束碼 2', () => {
  const help = spawnSync(process.execPath, [script, '--help'], { encoding: 'utf8' });
  assert.equal(help.status, 0);
  assert.match(help.stdout, /--viewports/);
  assert.match(help.stdout, /--hover/);
  assert.match(help.stdout, /--full-page/);
  const bad = spawnSync(process.execPath, [script, '--nope'], { encoding: 'utf8' });
  assert.equal(bad.status, 2);
});

test('說明文字不出現公司內部敏感字眼', () => {
  const help = spawnSync(process.execPath, [script, '-h'], { encoding: 'utf8' });
  assert.doesNotMatch(help.stdout, /打卡/);
});
