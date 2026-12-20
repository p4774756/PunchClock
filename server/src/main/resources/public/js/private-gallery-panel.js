/**
 * 主控台「私人圖庫」分頁：只有 admin 看得到，也只有 admin 能從後端讀到。
 * 這裡的圖片不會出現在公開的 SysHelper 首頁插圖圖庫。
 */
import { adminFetch, adminWriteHeaders } from './admin-session.js';
import { createUploadProgressUi, postFormWithProgress } from './transfer-captions.js';

const API = '/api/admin/private-gallery';
export const MAX_UPLOAD_BYTES = 15 * 1024 * 1024;
const TITLE_MAX = 60;
export const PRIVATE_NOTE = '僅限站長（admin）登入可見，不會同步到 SysHelper 或公開給其他帳號。';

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

/** 多張時名稱框當前綴自動編號；留空就交給伺服器用原檔名。 */
export function titleForUpload(prefix, index, total) {
  const p = String(prefix == null ? '' : prefix).trim();
  if (total <= 1) return String(prefix == null ? '' : prefix);
  if (!p) return '';
  const suffix = ' ' + (index + 1);
  return p.slice(0, Math.max(0, TITLE_MAX - suffix.length)) + suffix;
}

export function batchResultText(okCount, failures) {
  failures = failures || [];
  if (!failures.length) return { text: '已上傳 ' + okCount + ' 張', error: false };
  const reasons = failures.map((f) => '「' + f.name + '」' + f.reason).join('；');
  if (!okCount) return { text: '上傳失敗：' + failures.length + ' 張都沒有上傳成功（' + reasons + '）', error: true };
  return { text: '已上傳 ' + okCount + ' 張，' + failures.length + ' 張失敗：' + reasons, error: true };
}

/** 燈箱前後切換：循環。 */
export function stepIndex(index, delta, count) {
  if (!count) return -1;
  return ((index + delta) % count + count) % count;
}

export function createPrivateGalleryController(opts) {
  opts = opts || {};
  const doc = opts.document || document;
  const win = opts.window || window;
  const root = doc.querySelector('[data-private-gallery]');
  if (!root) return { refresh() {} };
  const listEl = root.querySelector('[data-private-gallery-list]');
  const statusEl = root.querySelector('[data-private-gallery-status]');
  // 上傳進度列與「傳比較久」的小語（元素不存在時小幫手會安靜略過）。
  const progressUi = createUploadProgressUi({
    doc, win,
    bar: root.querySelector('[data-private-gallery-progress]'),
    fill: root.querySelector('[data-private-gallery-progress-fill]'),
    text: root.querySelector('[data-private-gallery-progress-text]'),
    caption: root.querySelector('[data-private-gallery-caption]')
  });
  const form = root.querySelector('[data-private-gallery-form]');
  const fileInput = root.querySelector('[data-private-gallery-file]');
  const titleInput = root.querySelector('[data-private-gallery-title]');
  const pickedEl = root.querySelector('[data-private-gallery-picked]');
  const submitBtn = form ? form.querySelector('button[type="submit"]') : null;
  let items = [];
  let busy = false;
  let uploading = false;
  let lightbox = null;
  let lightboxIndex = -1;
  let lastFocus = null;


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

  function selectedFiles() {
    return fileInput && fileInput.files ? Array.from(fileInput.files) : [];
  }

  function renderPicked() {
    if (!pickedEl) return;
    const files = selectedFiles();
    pickedEl.textContent = '';
    if (!files.length) {
      pickedEl.hidden = true;
      return;
    }
    pickedEl.hidden = false;
    const label = doc.createElement('span');
    label.className = 'gallery-picked-count';
    label.textContent = files.length > 1 ? '已選 ' + files.length + ' 張' : (files[0].name || '');
    pickedEl.appendChild(label);
  }

  function setUploading(on) {
    uploading = on;
    if (submitBtn) submitBtn.disabled = on;
    if (fileInput) fileInput.disabled = on;
    if (titleInput) titleInput.disabled = on;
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

  function render() {
    listEl.textContent = '';
    if (!items.length) {
      const empty = doc.createElement('p');
      empty.className = 'gallery-empty';
      empty.textContent = '私人圖庫是空的。上傳圖片後只有 admin 登入時看得到。';
      listEl.appendChild(empty);
      return;
    }
    items.forEach((item, index) => {
      const card = doc.createElement('article');
      card.className = 'gallery-card private-gallery-card';
      card.dataset.id = item.id;
      const open = doc.createElement('button');
      open.type = 'button';
      open.className = 'private-gallery-open';
      open.title = '看大圖';
      open.setAttribute('aria-label', '看大圖：' + (item.title || ''));
      const img = doc.createElement('img');
      img.className = 'gallery-thumb private-gallery-thumb';
      img.src = item.thumbUrl;
      img.alt = item.title || '';
      img.loading = 'lazy';
      open.appendChild(img);
      open.addEventListener('click', () => openLightbox(index, open));
      const meta = doc.createElement('div');
      meta.className = 'gallery-meta';
      const name = doc.createElement('input');
      name.className = 'gallery-name';
      name.value = item.title || '';
      name.maxLength = TITLE_MAX;
      name.setAttribute('aria-label', '圖片名稱');
      name.addEventListener('keydown', (e) => { if (e.key === 'Enter') name.blur(); });
      name.addEventListener('change', () => rename(item.id, name.value));
      const info = doc.createElement('small');
      info.className = 'gallery-info';
      info.textContent = item.width + '×' + item.height + ' · ' + formatBytes(item.size);
      const actions = doc.createElement('div');
      actions.className = 'gallery-actions';
      actions.append(
        button('↑', '往前移', index === 0, () => reorder(moveId(ids(), item.id, -1))),
        button('↓', '往後移', index === items.length - 1, () => reorder(moveId(ids(), item.id, 1))),
        button('刪除', '刪除這張圖片', false, () => remove(item), 'gallery-delete')
      );
      meta.append(name, info, actions);
      card.append(open, meta);
      listEl.appendChild(card);
    });
  }

  async function handle(res) {
    let data = null;
    try { data = await res.json(); } catch (_e) { data = null; }
    if (!res.ok || !data || data.success === false) {
      status((data && data.message) || ('操作失敗（' + res.status + '）'), true);
      return false;
    }
    if (Array.isArray(data.items)) {
      items = data.items;
      render();
    }
    status(data.message || '已更新');
    return true;
  }

  async function refresh() {
    try {
      const res = await win.fetch(API, { credentials: 'same-origin', cache: 'no-store', headers: { Accept: 'application/json' } });
      let data = null;
      try { data = await res.json(); } catch (_e) { data = null; }
      if (!res.ok || !data) {
        items = [];
        render();
        status((data && data.message) || ('讀不到私人圖庫（' + res.status + '）'), true);
        return;
      }
      items = Array.isArray(data.items) ? data.items : [];
      render();
      status(items.length ? '共 ' + items.length + ' 張' : '');
    } catch (_e) {
      status('讀不到私人圖庫，稍後再試', true);
    }
  }

  async function rename(id, title) {
    if (busy) return;
    busy = true;
    try {
      await handle(await adminFetch(win, API + '/' + encodeURIComponent(id), {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ title })
      }));
    } catch (_e) {
      status('改名失敗，請再試一次', true);
    } finally { busy = false; }
  }

  async function reorder(next) {
    if (busy) return;
    busy = true;
    try {
      await handle(await adminFetch(win, API + '/order', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ ids: next })
      }));
    } catch (_e) {
      status('排序失敗，請再試一次', true);
    } finally { busy = false; }
  }

  async function remove(item) {
    if (busy) return;
    if (typeof win.confirm === 'function' && !win.confirm('刪除「' + (item.title || '') + '」？刪除後無法復原。')) return;
    busy = true;
    try {
      await handle(await adminFetch(win, API + '/' + encodeURIComponent(item.id), { method: 'DELETE' }));
    } catch (_e) {
      status('刪除失敗，請再試一次', true);
    } finally { busy = false; }
  }

  // ------------------------------------------------------------ 燈箱

  function ensureLightbox() {
    if (lightbox) return lightbox;
    const box = doc.createElement('div');
    box.className = 'private-lightbox';
    box.hidden = true;
    box.setAttribute('role', 'dialog');
    box.setAttribute('aria-modal', 'true');
    box.setAttribute('aria-label', '私人圖庫大圖');
    box.setAttribute('data-private-lightbox', '');
    const prev = button('‹', '上一張', false, () => showLightbox(stepIndex(lightboxIndex, -1, items.length)), 'private-lightbox-prev');
    const next = button('›', '下一張', false, () => showLightbox(stepIndex(lightboxIndex, 1, items.length)), 'private-lightbox-next');
    const close = button('×', '關閉', false, () => closeLightbox(), 'private-lightbox-close');
    const img = doc.createElement('img');
    img.className = 'private-lightbox-img';
    img.alt = '';
    const caption = doc.createElement('p');
    caption.className = 'private-lightbox-caption';
    box.append(prev, img, next, close, caption);
    box.addEventListener('click', (e) => {
      const t = e.target;
      if (t === box) closeLightbox();
    });
    (doc.body || root).appendChild(box);
    lightbox = box;
    return box;
  }

  function showLightbox(index) {
    if (index < 0 || index >= items.length) return;
    const box = ensureLightbox();
    lightboxIndex = index;
    const item = items[index];
    const img = box.querySelector('.private-lightbox-img');
    img.src = item.url;
    img.alt = item.title || '';
    box.querySelector('.private-lightbox-caption').textContent =
      (item.title || '') + '（' + (index + 1) + '/' + items.length + '）';
    const many = items.length > 1;
    box.querySelector('.private-lightbox-prev').hidden = !many;
    box.querySelector('.private-lightbox-next').hidden = !many;
  }

  function openLightbox(index, opener) {
    lastFocus = opener || null;
    const box = ensureLightbox();
    box.hidden = false;
    showLightbox(index);
    const close = box.querySelector('.private-lightbox-close');
    if (close && typeof close.focus === 'function') close.focus();
  }

  function closeLightbox() {
    if (!lightbox || lightbox.hidden) return;
    lightbox.hidden = true;
    const img = lightbox.querySelector('.private-lightbox-img');
    if (img) img.removeAttribute('src');
    lightboxIndex = -1;
    if (lastFocus && typeof lastFocus.focus === 'function') lastFocus.focus();
    lastFocus = null;
  }

  function onKeydown(e) {
    if (!lightbox || lightbox.hidden) return;
    if (e.key === 'Escape' || e.key === 'Esc') {
      e.preventDefault();
      if (typeof e.stopPropagation === 'function') e.stopPropagation();
      closeLightbox();
    } else if (e.key === 'ArrowLeft') {
      e.preventDefault();
      showLightbox(stepIndex(lightboxIndex, -1, items.length));
    } else if (e.key === 'ArrowRight') {
      e.preventDefault();
      showLightbox(stepIndex(lightboxIndex, 1, items.length));
    }
  }

  if (doc.addEventListener) doc.addEventListener('keydown', onKeydown, true);

  if (fileInput) fileInput.addEventListener('change', renderPicked);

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
      busy = true;
      setUploading(true);
      const batchBytes = files.reduce((sum, f) => sum + (f.size || 0), 0);
      let sentBytes = 0;
      progressUi.start(batchBytes);
      let okCount = 0;
      const failures = [];
      try {
        for (let i = 0; i < files.length; i++) {
          const file = files[i];
          status(files.length > 1 ? '上傳中 (' + (i + 1) + '/' + files.length + ')…' : '上傳中…');
          if (file.size > MAX_UPLOAD_BYTES) {
            failures.push({ name: file.name, reason: '圖片太大，上限 15 MB' });
            continue;
          }
          const body = new FormData();
          body.append('image', file);
          body.append('title', titleForUpload(prefix, i, files.length));
          try {
            const res = await uploadPost(API, body, sentBytes, batchBytes);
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
        if (files.length > 1 || failures.length) {
          const result = batchResultText(okCount, failures);
          status(result.text, result.error);
        } else if (okCount) {
          status('已上傳');
        }
      } finally {
        busy = false;
        setUploading(false);
        progressUi.stop();
      }
    });
  }

  return { refresh, closeLightbox };
}
