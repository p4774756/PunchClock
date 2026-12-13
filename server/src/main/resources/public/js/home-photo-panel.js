/**
 * 主控台「圖庫」分頁的「網站首頁照片」區塊（#1493）：預覽目前的首頁照片、上傳新圖、
 * 從圖庫挑一張、恢復預設。寫入都要登入＋CSRF（adminFetch）。
 */
import { adminFetch } from './admin-session.js';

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
  const infoEl = root.querySelector('[data-home-photo-info]');
  let busy = false;

  function status(text, isError) {
    if (!statusEl) return;
    statusEl.textContent = text || '';
    statusEl.classList.toggle('is-error', !!isError);
  }

  function showPreview() {
    if (preview) preview.src = PREVIEW + '?t=' + Date.now();
  }

  function showInfo(data) {
    if (!infoEl) return;
    if (data && data.custom) {
      infoEl.textContent = `目前：自訂照片 · ${data.width}×${data.height} · ${formatSize(data.size)}`;
    } else {
      infoEl.textContent = '目前：預設照片';
    }
    if (resetBtn) resetBtn.disabled = !(data && data.custom);
  }

  async function readJson(res) {
    let data = null;
    try { data = await res.json(); } catch (_e) { data = null; }
    return data;
  }

  async function refresh() {
    showPreview();
    try {
      const res = await win.fetch(ADMIN, { credentials: 'same-origin', cache: 'no-store' });
      if (res.ok) showInfo(await readJson(res));
    } catch (_e) { /* 預覽照樣顯示 */ }
  }

  async function handle(res, okText) {
    const data = await readJson(res);
    if (!res.ok || !data || data.success === false) {
      status((data && data.message) || ('操作失敗（' + res.status + '）'), true);
      return false;
    }
    showInfo(data);
    showPreview();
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
        const ok = await handle(await adminFetch(win, ADMIN, { method: 'POST', body }));
        if (ok) form.reset();
      } catch (_e) {
        status('上傳失敗，請再試一次', true);
      } finally { busy = false; }
    });
  }

  if (resetBtn) {
    resetBtn.addEventListener('click', async () => {
      if (busy) return;
      if (typeof win.confirm === 'function' && !win.confirm('恢復成預設的首頁照片？目前自訂的這張會被移除。')) return;
      busy = true;
      try {
        await handle(await adminFetch(win, ADMIN, { method: 'DELETE' }));
      } catch (_e) {
        status('恢復預設失敗，請再試一次', true);
      } finally { busy = false; }
    });
  }

  return { refresh, setFromGallery };
}
