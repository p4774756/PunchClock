/**
 * 主控台「圖庫」分頁（#1368）：SysHelper 首頁插圖。站長上傳、改名、排序、刪除；
 * 桌面端在「設定 → 首頁插圖」勾選後才下載。
 */
import { adminFetch, adminWriteHeaders } from './admin-session.js';
import { createUploadProgressUi, postFormWithProgress } from './transfer-captions.js';

const API = '/api/syshelper/illustrations';
const ADMIN = '/api/admin/illustrations';
/** #1623 在圖庫按「設為首頁照片」成功後的提示。 */
export const PICK_OK_TEXT = '已設為首頁照片，可到「關於我」分頁查看';

export function formatBytes(n) {
  const v = Number(n) || 0;
  if (v >= 1024 * 1024) return (v / (1024 * 1024)).toFixed(1) + ' MB';
  if (v >= 1024) return Math.round(v / 1024) + ' KB';
  return v + ' B';
}

export function moveId(ids, id, delta) {
  const list = ids.slice();
  const i = list.indexOf(id);
  const j = i + delta;
  if (i < 0 || j < 0 || j >= list.length) return list;
  list.splice(i, 1);
  list.splice(j, 0, id);
  return list;
}

/** 多選預覽最多顯示幾張縮圖，其餘以「+N」表示，避免撐爆版面。 */
export const PREVIEW_MAX = 5;
export const MAX_UPLOAD_BYTES = 15 * 1024 * 1024;
const TITLE_MAX = 40;
export const TITLE_PLACEHOLDER_SINGLE = '名稱（選填）';
export const TITLE_PLACEHOLDER_MULTI = '名稱前綴（選填，留空用各檔原名）';

/**
 * 這張要送出的名稱。
 * 單張：照舊把名稱框內容當這張名稱（空白就交給伺服器用原檔名）。
 * 多張：名稱框留空時各張送空白（伺服器沿用各檔原檔名）；有填時當前綴自動編號「前綴 1」「前綴 2」。
 */
export function titleForUpload(prefix, index, total) {
  const p = String(prefix == null ? '' : prefix).trim();
  if (total <= 1) return String(prefix == null ? '' : prefix);
  if (!p) return '';
  const suffix = ' ' + (index + 1);
  return p.slice(0, Math.max(0, TITLE_MAX - suffix.length)) + suffix;
}

/** 多張上傳結束後的結果文字與是否為錯誤。 */
export function batchResultText(okCount, failures) {
  failures = failures || [];
  if (!failures.length) return { text: '已上傳 ' + okCount + ' 張', error: false };
  const reasons = failures.map((f) => '「' + f.name + '」' + f.reason).join('；');
  if (!okCount) return { text: '上傳失敗：' + failures.length + ' 張都沒有上傳成功（' + reasons + '）', error: true };
  return { text: '已上傳 ' + okCount + ' 張，' + failures.length + ' 張失敗：' + reasons, error: true };
}

export function createGalleryController(opts) {
  opts = opts || {};
  const doc = (opts && opts.document) || document;
  const win = (opts && opts.window) || window;
  const root = doc.querySelector('[data-gallery]');
  if (!root) return { refresh() {} };
  const listEl = root.querySelector('[data-gallery-list]');
  const statusEl = root.querySelector('[data-gallery-status]');
  // 上傳進度列與「傳比較久」的小語（元素不存在時小幫手會安靜略過）。
  const progressUi = createUploadProgressUi({
    doc, win,
    bar: root.querySelector('[data-gallery-progress]'),
    fill: root.querySelector('[data-gallery-progress-fill]'),
    text: root.querySelector('[data-gallery-progress-text]'),
    caption: root.querySelector('[data-gallery-caption]')
  });
  const form = root.querySelector('[data-gallery-form]');
  const fileInput = root.querySelector('[data-gallery-file]');
  const titleInput = root.querySelector('[data-gallery-title]');
  const pickedEl = root.querySelector('[data-gallery-picked]');
  const submitBtn = form ? form.querySelector('button[type="submit"]') : null;
  let items = [];
  let busy = false;
  let uploading = false;
  let previewUrls = [];

  function selectedFiles() {
    return fileInput && fileInput.files ? Array.from(fileInput.files) : [];
  }

  function urlApi() {
    if (win && win.URL) return win.URL;
    return typeof URL !== 'undefined' ? URL : null;
  }

  function clearPreviewUrls() {
    const U = urlApi();
    if (U && typeof U.revokeObjectURL === 'function') previewUrls.forEach((u) => { try { U.revokeObjectURL(u); } catch (_e) { /* ignore */ } });
    previewUrls = [];
  }

  function previewUrl(file) {
    const U = urlApi();
    if (!U || typeof U.createObjectURL !== 'function') return '';
    try {
      const u = U.createObjectURL(file);
      previewUrls.push(u);
      return u;
    } catch (_e) {
      return '';
    }
  }

  /** 選檔預覽：單張顯示小縮圖＋檔名；多張顯示前幾張縮圖＋「+N」與「已選 N 張」。 */
  function renderPicked() {
    const files = selectedFiles();
    clearPreviewUrls();
    if (titleInput) titleInput.placeholder = files.length > 1 ? TITLE_PLACEHOLDER_MULTI : TITLE_PLACEHOLDER_SINGLE;
    if (!pickedEl) return;
    pickedEl.textContent = '';
    pickedEl.classList.toggle('is-multi', files.length > 1);
    if (!files.length) {
      pickedEl.hidden = true;
      return;
    }
    pickedEl.hidden = false;
    const shown = files.length > 1 ? files.slice(0, PREVIEW_MAX) : files;
    shown.forEach((file) => {
      const img = doc.createElement('img');
      img.className = 'gallery-picked-thumb';
      const u = previewUrl(file);
      if (u) img.src = u;
      img.alt = file.name || '';
      pickedEl.appendChild(img);
    });
    if (files.length > 1) {
      if (files.length > PREVIEW_MAX) {
        const more = doc.createElement('span');
        more.className = 'gallery-picked-more';
        more.textContent = '+' + (files.length - PREVIEW_MAX);
        pickedEl.appendChild(more);
      }
      const count = doc.createElement('span');
      count.className = 'gallery-picked-count';
      count.textContent = '已選 ' + files.length + ' 張';
      pickedEl.appendChild(count);
    } else {
      const name = doc.createElement('span');
      name.className = 'gallery-picked-name';
      name.textContent = files[0].name || '';
      pickedEl.appendChild(name);
    }
  }

  function setUploading(on) {
    uploading = on;
    if (submitBtn) submitBtn.disabled = on;
    if (fileInput) fileInput.disabled = on;
    if (titleInput) titleInput.disabled = on;
  }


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

  function render() {
    listEl.textContent = '';
    if (!items.length) {
      const empty = doc.createElement('p');
      empty.className = 'gallery-empty';
      empty.textContent = '圖庫是空的。上傳一張直式圖片，同事就能在 SysHelper 設定裡挑來當首頁插圖。';
      listEl.appendChild(empty);
      return;
    }
    items.forEach((item, index) => {
      const card = doc.createElement('article');
      card.className = 'gallery-card';
      card.dataset.id = item.id;
      const img = doc.createElement('img');
      img.className = 'gallery-thumb';
      img.src = item.thumbUrl;
      img.alt = item.title;
      img.loading = 'lazy';
      const meta = doc.createElement('div');
      meta.className = 'gallery-meta';
      const name = doc.createElement('input');
      name.className = 'gallery-name';
      name.value = item.title;
      name.maxLength = 40;
      name.setAttribute('aria-label', '插圖名稱');
      name.addEventListener('keydown', (e) => { if (e.key === 'Enter') name.blur(); });
      name.addEventListener('change', () => rename(item.id, name.value));
      const info = doc.createElement('small');
      info.className = 'gallery-info';
      info.textContent = `${item.width}×${item.height} · ${formatBytes(item.size)}`;
      const actions = doc.createElement('div');
      actions.className = 'gallery-actions';
      const pick = typeof opts.onPickHomePhoto === 'function'
        ? button('設為首頁照片', '把這張設為網站首頁照片', false, () => pickHomePhoto(item), 'gallery-pick')
        : null;
      actions.append(
        button('↑', '往前移', index === 0, () => reorder(moveId(ids(), item.id, -1))),
        button('↓', '往後移', index === items.length - 1, () => reorder(moveId(ids(), item.id, 1))),
        button('刪除', '刪除這張插圖', false, () => remove(item), 'gallery-delete')
      );
      meta.append(name, info);
      if (pick) meta.append(pick);
      meta.append(actions);
      card.append(img, meta);
      listEl.appendChild(card);
    });
  }

  /** #1623 首頁照片在「關於我」分頁：設定結果直接在圖庫狀態列提示。 */
  async function pickHomePhoto(item) {
    status('設定首頁照片中…');
    let ok = false;
    try {
      ok = await opts.onPickHomePhoto(item);
    } catch (_e) {
      ok = false;
    }
    status(ok ? PICK_OK_TEXT : '設定首頁照片失敗，請再試一次', !ok);
  }

  function button(text, label, disabled, onClick, extra) {
    const b = doc.createElement('button');
    b.type = 'button';
    b.className = 'btn btn-ghost gallery-btn' + (extra ? ' ' + extra : '');
    b.textContent = text;
    b.title = label;
    b.setAttribute('aria-label', label);
    b.disabled = !!disabled;
    b.addEventListener('click', onClick);
    return b;
  }

  function ids() {
    return items.map((i) => i.id);
  }

  async function handle(res) {
    let data = null;
    try { data = await res.json(); } catch (_e) { data = null; }
    if (!res.ok || !data || data.success === false) {
      status((data && data.message) || ('操作失敗（' + res.status + '）'), true);
      return false;
    }
    if (Array.isArray(data.illustrations)) {
      items = data.illustrations;
      render();
    }
    status(data.message || '已更新');
    return true;
  }

  async function refresh() {
    try {
      const res = await win.fetch(API, { credentials: 'same-origin', cache: 'no-store' });
      const data = await res.json();
      items = Array.isArray(data.illustrations) ? data.illustrations : [];
      render();
      status(items.length ? `共 ${items.length} 張` : '');
    } catch (_e) {
      status('讀不到圖庫，稍後再試', true);
    }
  }

  async function rename(id, title) {
    if (busy) return;
    busy = true;
    try {
      await handle(await adminFetch(win, `${ADMIN}/${encodeURIComponent(id)}/title`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ title })
      }));
    } finally { busy = false; }
  }

  async function reorder(next) {
    if (busy) return;
    busy = true;
    try {
      await handle(await adminFetch(win, `${ADMIN}/order`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ ids: next })
      }));
    } finally { busy = false; }
  }

  async function remove(item) {
    if (busy) return;
    if (typeof win.confirm === 'function' && !win.confirm(`刪除「${item.title}」？已下載的同事會保留他們手上的這張。`)) return;
    busy = true;
    try {
      await handle(await adminFetch(win, `${ADMIN}/${encodeURIComponent(item.id)}`, { method: 'DELETE' }));
    } finally { busy = false; }
  }

  if (fileInput) {
    fileInput.addEventListener('change', renderPicked);
  }

  if (form) {
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (uploading) return;
      const files = selectedFiles();
      if (!files.length) {
        status('請先選一張圖片', true);
        return;
      }
      const prefix = titleInput ? titleInput.value : '';
      if (files.length === 1) {
        const file = files[0];
        if (file.size > MAX_UPLOAD_BYTES) {
          status('圖片太大，上限 15 MB', true);
          return;
        }
        const body = new FormData();
        body.append('image', file);
        body.append('title', prefix);
        status('上傳中…');
        busy = true;
        setUploading(true);
        progressUi.start(file.size);
        try {
          const ok = await handle(await uploadPost(ADMIN, body, 0, file.size));
          if (ok) {
            form.reset();
            renderPicked();
          }
        } catch (_e) {
          status('上傳失敗，請再試一次', true);
        } finally { busy = false; setUploading(false); progressUi.stop(); }
        return;
      }

      // 多張：由上往下依序逐張上傳，顯示進度；部分失敗也繼續，最後一起回報。
      busy = true;
      setUploading(true);
      let okCount = 0;
      const batchBytes = files.reduce((sum, f) => sum + (f.size || 0), 0);
      let sentBytes = 0;
      progressUi.start(batchBytes);
      const failures = [];
      try {
        for (let i = 0; i < files.length; i++) {
          const file = files[i];
          status('上傳中 (' + (i + 1) + '/' + files.length + ')…');
          if (file.size > MAX_UPLOAD_BYTES) {
            failures.push({ name: file.name, reason: '圖片太大，上限 15 MB' });
            continue;
          }
          const body = new FormData();
          body.append('image', file);
          body.append('title', titleForUpload(prefix, i, files.length));
          try {
            const res = await uploadPost(ADMIN, body, sentBytes, batchBytes);
            let data = null;
            try { data = await res.json(); } catch (_e) { data = null; }
            if (!res.ok || !data || data.success === false) {
              failures.push({ name: file.name, reason: (data && data.message) || ('操作失敗（' + res.status + '）') });
            } else {
              okCount++;
            }
          } catch (_e) {
            failures.push({ name: file.name, reason: '上傳失敗，請再試一次' });
          }
          sentBytes += file.size || 0;
          progressUi.update(sentBytes, batchBytes);
        }
        form.reset();
        renderPicked();
        await refresh();
        const result = batchResultText(okCount, failures);
        status(result.text, result.error);
      } finally {
        busy = false;
        setUploading(false);
        progressUi.stop();
      }
    });
  }

  return { refresh };
}
