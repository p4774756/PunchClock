/**
 * 主控台「圖庫」分頁的「網站首頁照片」區塊（#1493）：預覽目前的首頁照片、上傳新圖、
 * 從圖庫挑一張、清除照片。寫入都要登入＋CSRF（adminFetch）。
 * 沒有設定照片時不放預設圖：預覽收起，顯示「目前未設定首頁照片」。
 * 預覽網址帶照片的 sha256 當版本：同一張照片切回分頁不會重新指定 src（不會重抓）。
 */
import { adminFetch, adminWriteHeaders } from './admin-session.js';
import { createUploadProgressUi, postFormWithProgress } from './transfer-captions.js';

// 管理後台預覽用原圖（登入的站長才讀得到），不用公開首頁的 16 色抖色版。
const PREVIEW = '/api/admin/home-photo/image';
const ADMIN = '/api/admin/home-photo';
export const MAX_UPLOAD_BYTES = 15 * 1024 * 1024;
const MAX_EDGE = 2000;

/** 瀏覽器看得懂 WebP，伺服器看不懂：WebP 先在瀏覽器轉成 JPG 再上傳。 */
export function needsBrowserConvert(file) {
  const type = String((file && file.type) || '').toLowerCase();
  const name = String((file && file.name) || '').toLowerCase();
  return type === 'image/webp' || (!type && name.endsWith('.webp'));
}

export function formatSize(n) {
  const v = Number(n) || 0;
  if (v >= 1024 * 1024) return (v / (1024 * 1024)).toFixed(1) + ' MB';
  if (v >= 1024) return Math.round(v / 1024) + ' KB';
  return v + ' B';
}

async function convertToJpeg(win, doc, file) {
  const bitmap = await win.createImageBitmap(file);
  const scale = Math.min(1, MAX_EDGE / Math.max(bitmap.width, bitmap.height));
  const canvas = doc.createElement('canvas');
  canvas.width = Math.max(1, Math.round(bitmap.width * scale));
  canvas.height = Math.max(1, Math.round(bitmap.height * scale));
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#fff';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  if (bitmap.close) bitmap.close();
  const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.92));
  if (!blob) throw new Error('轉檔失敗');
  return blob;
}

export function createHomePhotoController(opts) {
  const doc = (opts && opts.document) || document;
  const win = (opts && opts.window) || window;
  const root = doc.querySelector('[data-home-photo]');
  if (!root) return { refresh() {}, setFromGallery() {} };
  const preview = root.querySelector('[data-home-photo-preview]');
  const form = root.querySelector('[data-home-photo-form]');
  const fileInput = root.querySelector('[data-home-photo-file]');
  const resetBtn = root.querySelector('[data-home-photo-reset]');
  const statusEl = root.querySelector('[data-home-photo-status]');
  // 上傳進度列與「傳比較久」的小語（元素不存在時小幫手會安靜略過）。
  const progressUi = createUploadProgressUi({
    doc, win,
    bar: root.querySelector('[data-home-photo-progress]'),
    fill: root.querySelector('[data-home-photo-progress-fill]'),
    text: root.querySelector('[data-home-photo-progress-text]'),
    caption: root.querySelector('[data-home-photo-caption]')
  });
  const infoEl = root.querySelector('[data-home-photo-info]');
  const emptyEl = root.querySelector('[data-home-photo-empty]');
  let busy = false;
  // 目前預覽的網址（含版本）；null 表示目前沒有顯示照片
  let currentPreviewUrl = null;


  /** 上傳用 POST：有 XMLHttpRequest 時回報進度；否則照舊用 fetch。base 為整批先前已送出的位元組。 */
  function uploadPost(url, body, base, batchTotal) {
    return postFormWithProgress(win, url, body, adminWriteHeaders(win),
      (loaded) => progressUi.update(base + loaded, batchTotal),
      (u, b) => adminFetch(win, u, { method: 'POST', body: b }));
  }

  function status(text, isError) {
    if (!statusEl) return;
    statusEl.textContent = text || '';
    statusEl.classList.toggle('is-error', !!isError);
  }

  /** 依 /api/admin/home-photo 的資料更新預覽：有照片才顯示，版本相同就不重設 src。 */
  function applyState(data) {
    const has = !!(data && data.custom);
    if (infoEl) {
      infoEl.textContent = has
        ? `目前：自訂照片 · ${data.width}×${data.height} · ${formatSize(data.size)}`
        : '目前：未設定照片';
    }
    if (resetBtn) resetBtn.disabled = !has;
    if (emptyEl) emptyEl.hidden = has;
    if (!preview) return;
    if (!has) {
      if (currentPreviewUrl !== null || preview.getAttribute('src')) preview.removeAttribute('src');
      currentPreviewUrl = null;
      preview.hidden = true;
      return;
    }
    const version = data.sha256 || String(data.updatedAt || '') || String(data.size || '');
    const nextUrl = PREVIEW + '?v=' + encodeURIComponent(version);
    if (nextUrl !== currentPreviewUrl) {
      preview.src = nextUrl;
      currentPreviewUrl = nextUrl;
    }
    preview.hidden = false;
  }

  async function readJson(res) {
    let data = null;
    try { data = await res.json(); } catch (_e) { data = null; }
    return data;
  }

  async function refresh() {
    try {
      const res = await win.fetch(ADMIN, { credentials: 'same-origin', cache: 'no-store' });
      if (res.ok) applyState(await readJson(res));
    } catch (_e) { /* 讀不到就維持目前畫面 */ }
  }

  async function handle(res, okText) {
    const data = await readJson(res);
    if (!res.ok || !data || data.success === false) {
      status((data && data.message) || ('操作失敗（' + res.status + '）'), true);
      return false;
    }
    applyState(data);
    status(data.message || okText || '已更新');
    return true;
  }

  async function setFromGallery(id) {
    if (busy || !id) return false;
    busy = true;
    status('設定中…');
    try {
      return await handle(await adminFetch(win, ADMIN + '/from-gallery', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ id })
      }));
    } catch (_e) {
      status('設定失敗，請再試一次', true);
      return false;
    } finally { busy = false; }
  }

  if (form) {
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (busy) return;
      const file = fileInput && fileInput.files && fileInput.files[0];
      if (!file) {
        status('請先選一張圖片', true);
        return;
      }
      if (file.size > MAX_UPLOAD_BYTES) {
        status('圖片太大，上限 15 MB', true);
        return;
      }
      busy = true;
      status('上傳中…');
      try {
        let blob = file;
        let name = file.name || 'photo.jpg';
        if (needsBrowserConvert(file)) {
          blob = await convertToJpeg(win, doc, file);
          name = name.replace(/\.webp$/i, '') + '.jpg';
        }
        const body = new win.FormData();
        body.append('image', blob, name);
        const blobSize = blob.size || file.size || 0;
        progressUi.start(blobSize);
        const ok = await handle(await uploadPost(ADMIN, body, 0, blobSize));
        if (ok) form.reset();
      } catch (_e) {
        status('上傳失敗，請再試一次', true);
      } finally { busy = false; progressUi.stop(); }
    });
  }

  if (resetBtn) {
    resetBtn.addEventListener('click', async () => {
      if (busy) return;
      if (typeof win.confirm === 'function' && !win.confirm('清除首頁照片？清除後首頁與 SysHelper「關於」都不會顯示照片。')) return;
      busy = true;
      try {
        await handle(await adminFetch(win, ADMIN, { method: 'DELETE' }));
      } catch (_e) {
        status('清除照片失敗，請再試一次', true);
      } finally { busy = false; }
    });
  }

  return { refresh, setFromGallery };
}
