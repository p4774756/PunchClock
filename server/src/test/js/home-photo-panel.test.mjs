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

test('首頁讀 /api/home-photo；主控台關於我分頁有預覽、上傳、恢復預設，圖庫卡片可設為首頁照片（#1623）', () => {
  const home = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(home, /<img src="\/api\/home-photo"/);
  assert.doesNotMatch(home, /oki-portrait-blouse/);
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /data-home-photo-preview/);
  assert.match(html, /data-home-photo-form/);
  assert.match(html, /accept="image\/jpeg,image\/png,image\/webp"/);
  assert.match(html, /data-home-photo-reset>恢復預設</);
  const aboutIdx = html.indexOf('id="panel-about"');
  const galleryIdx = html.indexOf('id="panel-gallery"');
  const photoIdx = html.indexOf('data-home-photo-preview');
  const aboutTextIdx = html.indexOf('data-home-about-input');
  assert.ok(aboutIdx > 0 && photoIdx > aboutIdx && photoIdx < galleryIdx, '首頁照片在關於我分頁裡');
  assert.ok(aboutTextIdx > aboutIdx && aboutTextIdx < galleryIdx, '關於我文字也在關於我分頁裡');
  assert.ok(html.indexOf('data-gallery-list') > galleryIdx, '圖庫清單留在圖庫分頁');
  assert.ok(html.indexOf('data-home-photo', galleryIdx) < 0, '圖庫分頁不再放首頁照片');
  assert.match(html, /到「圖庫」分頁挑一張/);
  const boot = readFileSync(join(publicRoot, 'js/console-boot.js'), 'utf8');
  assert.match(boot, /createHomePhotoController/);
  assert.match(boot, /onPickHomePhoto/);
  const gallery = readFileSync(join(publicRoot, 'js/gallery-panel.js'), 'utf8');
  assert.match(gallery, /設為首頁照片/);
});

test('管理後台「關於我」預覽讀站長原圖，不用公開抖色版，也不套像素顆粒（公開首頁不變）', () => {
  const panel = readFileSync(join(publicRoot, 'js/home-photo-panel.js'), 'utf8');
  assert.match(panel, /const PREVIEW = '\/api\/admin\/home-photo\/image'/);
  assert.match(panel, /preview\.src = PREVIEW/);
  assert.doesNotMatch(panel, /'\/api\/home-photo'/);
  const home = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(home, /<img src="\/api\/home-photo"/);
  for (const f of ['css/gallery-admin.css', 'css/bbs-console.css']) {
    const css = readFileSync(join(publicRoot, f), 'utf8');
    const blocks = css.match(/[^{}]*home-photo-preview[^{}]*\{[^}]*\}/g) || [];
    assert.ok(blocks.length > 0, f + ' 有預覽樣式');
    for (const b of blocks) assert.doesNotMatch(b, /image-rendering:\s*pixelated/, f);
  }
  const admin = readFileSync(join(publicRoot, 'css/gallery-admin.css'), 'utf8');
  const rule = (admin.match(/\.home-photo-preview \{[^}]*\}/) || [''])[0];
  assert.match(rule, /object-fit:\s*contain/, '依原圖比例完整顯示');
  assert.match(rule, /height:\s*auto/);
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.doesNotMatch(html, /data-home-photo-preview[^>]*height="200"/, '不再固定成直式 150×200');
  // 公開首頁仍保留像素顆粒效果
  assert.match(readFileSync(join(publicRoot, 'css/home.css'), 'utf8'), /image-rendering:\s*pixelated/);
});
