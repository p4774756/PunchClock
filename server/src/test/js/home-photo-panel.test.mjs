import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const M = await loadPublicModule('home-photo-panel.js');

test('首頁照片：WebP 要在瀏覽器轉檔，其他格式直接上傳', () => {
  assert.equal(M.needsBrowserConvert({ type: 'image/webp', name: 'a.webp' }), true);
  assert.equal(M.needsBrowserConvert({ type: '', name: 'A.WEBP' }), true);
  assert.equal(M.needsBrowserConvert({ type: 'image/jpeg', name: 'a.jpg' }), false);
  assert.equal(M.needsBrowserConvert({ type: 'image/png', name: 'a.png' }), false);
  assert.equal(M.needsBrowserConvert(null), false);
});

test('首頁照片：大小格式與上限', () => {
  assert.equal(M.formatSize(512), '512 B');
  assert.equal(M.formatSize(260252), '254 KB');
  assert.equal(M.formatSize(3 * 1024 * 1024), '3.0 MB');
  assert.equal(M.MAX_UPLOAD_BYTES, 15 * 1024 * 1024);
});

test('首頁讀 /api/home-photo；主控台圖庫分頁有預覽、上傳、恢復預設，圖庫卡片可設為首頁照片', () => {
  const home = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(home, /<img src="\/api\/home-photo"/);
  assert.doesNotMatch(home, /oki-portrait-blouse/);
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /data-home-photo-preview/);
  assert.match(html, /data-home-photo-form/);
  assert.match(html, /accept="image\/jpeg,image\/png,image\/webp"/);
  assert.match(html, /data-home-photo-reset>恢復預設</);
  const galleryIdx = html.indexOf('id="panel-gallery"');
  assert.ok(galleryIdx > 0 && html.indexOf('data-home-photo-preview') > galleryIdx, '首頁照片在圖庫分頁裡');
  const boot = readFileSync(join(publicRoot, 'js/console-boot.js'), 'utf8');
  assert.match(boot, /createHomePhotoController/);
  assert.match(boot, /onPickHomePhoto/);
  const gallery = readFileSync(join(publicRoot, 'js/gallery-panel.js'), 'utf8');
  assert.match(gallery, /設為首頁照片/);
});
