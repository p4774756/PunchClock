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

test('首頁讀 /api/home-photo；主控台關於我分頁有預覽、上傳、清除照片，圖庫卡片可設為首頁照片（#1623）', () => {
  const home = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(home, /<img src="\/api\/home-photo"/);
  assert.doesNotMatch(home, /oki-portrait-blouse/);
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /data-home-photo-preview/);
  assert.match(html, /data-home-photo-form/);
  assert.match(html, /accept="image\/jpeg,image\/png,image\/webp"/);
  assert.match(html, /data-home-photo-reset disabled>清除照片</);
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
  assert.match(panel, /preview\.src = nextUrl/);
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

// ---- 極簡 DOM 替身：只支援首頁照片面板用到的操作 ----
class El {
  constructor() {
    this.attrs = {};
    this.listeners = {};
    this.className = '';
    this.textContent = '';
    this.hidden = false;
    this.disabled = false;
    this.srcSets = 0;
    const self = this;
    this.classList = { toggle(c, on) { self.className = on ? c : ''; } };
  }
  set src(v) { this.attrs.src = String(v); this.srcSets++; }
  get src() { return this.attrs.src; }
  setAttribute(k, v) { this.attrs[k] = String(v); }
  getAttribute(k) { return k in this.attrs ? this.attrs[k] : null; }
  removeAttribute(k) { delete this.attrs[k]; }
  addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); }
  async dispatch(type, ev = {}) {
    for (const fn of this.listeners[type] || []) await fn({ preventDefault() {}, ...ev });
  }
}

function buildPanel(responses) {
  const els = {};
  for (const k of ['preview', 'form', 'file', 'reset', 'status', 'info', 'empty']) els[k] = new El();
  els.preview.hidden = true;
  els.empty.hidden = true;
  els.reset.disabled = true;
  els.form.reset = () => {};
  const map = {
    '[data-home-photo-preview]': els.preview,
    '[data-home-photo-form]': els.form,
    '[data-home-photo-file]': els.file,
    '[data-home-photo-reset]': els.reset,
    '[data-home-photo-status]': els.status,
    '[data-home-photo-info]': els.info,
    '[data-home-photo-empty]': els.empty
  };
  const root = { querySelector: (sel) => map[sel] || null };
  const doc = { querySelector: (sel) => (sel === '[data-home-photo]' ? root : null) };
  const calls = [];
  const win = {
    confirm: () => true,
    fetch: async (url, init) => {
      calls.push(url);
      const data = responses.shift();
      return { ok: true, status: 200, json: async () => data };
    }
  };
  const ctl = M.createHomePhotoController({ document: doc, window: win });
  return { els, ctl, calls, win };
}

const photoA = { success: true, custom: true, width: 864, height: 1152, size: 400000, updatedAt: 1, sha256: 'aaa111' };
const photoB = { success: true, custom: true, width: 1200, height: 800, size: 300000, updatedAt: 2, sha256: 'bbb222' };
const none = { success: true, custom: false };

test('關於我分頁：同一張照片重複 refresh 不會重新指定預覽 src，換照片才更新', async () => {
  const { els, ctl } = buildPanel([photoA, photoA, photoA, photoB]);
  await ctl.refresh();
  assert.equal(els.preview.src, '/api/admin/home-photo/image?v=aaa111');
  assert.equal(els.preview.srcSets, 1);
  assert.equal(els.preview.hidden, false);
  assert.equal(els.empty.hidden, true);
  assert.equal(els.reset.disabled, false);
  await ctl.refresh(); // 切到別的分頁再切回
  await ctl.refresh();
  assert.equal(els.preview.srcSets, 1, '同一版本不重設 src');
  await ctl.refresh(); // 照片換了
  assert.equal(els.preview.src, '/api/admin/home-photo/image?v=bbb222');
  assert.equal(els.preview.srcSets, 2);
  assert.doesNotMatch(els.preview.src, /[?&]t=/);
});

test('關於我分頁：沒有照片時不顯示預覽，顯示「目前未設定首頁照片」，清除照片按鈕停用', async () => {
  const { els, ctl } = buildPanel([none, none]);
  await ctl.refresh();
  assert.equal(els.preview.srcSets, 0);
  assert.equal(els.preview.hidden, true);
  assert.equal(els.empty.hidden, false);
  assert.equal(els.reset.disabled, true);
  assert.match(els.info.textContent, /未設定/);
  await ctl.refresh();
  assert.equal(els.preview.srcSets, 0);
});

test('關於我分頁：從圖庫設為首頁照片後立刻更新預覽，清除照片後收起預覽', async () => {
  const { els, ctl } = buildPanel([none, { ...photoA, message: '已換成新的首頁照片' },
    { ...none, message: '已清除首頁照片' }]);
  await ctl.refresh();
  assert.equal(await ctl.setFromGallery('g1'), true);
  assert.equal(els.preview.src, '/api/admin/home-photo/image?v=aaa111');
  assert.equal(els.preview.hidden, false);
  assert.equal(els.empty.hidden, true);
  await els.reset.dispatch('click');
  assert.equal(els.preview.hidden, true);
  assert.equal(els.preview.getAttribute('src'), null);
  assert.equal(els.empty.hidden, false);
  assert.equal(els.reset.disabled, true);
  assert.equal(els.status.textContent, '已清除首頁照片');
});

test('沒有預設首頁照片：首頁照片載入失敗時收起照片框；主控台用「清除照片」', () => {
  const home = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(home, /onerror="this\.parentNode\.hidden = true"/);
  assert.match(readFileSync(join(publicRoot, 'css/home.css'), 'utf8'), /\.home-photo\[hidden\]\s*\{\s*display:\s*none/);
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /data-home-photo-empty[^>]*>目前未設定首頁照片</);
  const about = html.slice(html.indexOf('id="panel-about"'), html.indexOf('id="panel-gallery"'));
  assert.doesNotMatch(about.slice(0, about.indexOf('data-home-about-input')), /恢復預設/);
  const panel = readFileSync(join(publicRoot, 'js/home-photo-panel.js'), 'utf8');
  assert.doesNotMatch(panel, /Date\.now\(\)/);
});
