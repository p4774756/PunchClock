/**
 * 主控台「圖庫」分頁（#1368）：SysHelper 首頁插圖。站長上傳、改名、排序、刪除；
 * 桌面端在「設定 → 首頁插圖」勾選後才下載。
 */
import { adminFetch } from './admin-session.js';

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

export function createGalleryController(opts) {
  opts = opts || {};
  const doc = (opts && opts.document) || document;
  const win = (opts && opts.window) || window;
  const root = doc.querySelector('[data-gallery]');
  if (!root) return { refresh() {} };
  const listEl = root.querySelector('[data-gallery-list]');
  const statusEl = root.querySelector('[data-gallery-status]');
  const form = root.querySelector('[data-gallery-form]');
  const fileInput = root.querySelector('[data-gallery-file]');
  const titleInput = root.querySelector('[data-gallery-title]');
  let items = [];
  let busy = false;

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

  if (form) {
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      const file = fileInput && fileInput.files && fileInput.files[0];
      if (!file) {
        status('請先選一張圖片', true);
        return;
      }
      if (file.size > 15 * 1024 * 1024) {
        status('圖片太大，上限 15 MB', true);
        return;
      }
      const body = new FormData();
      body.append('image', file);
      body.append('title', titleInput ? titleInput.value : '');
      status('上傳中…');
      busy = true;
      try {
        const ok = await handle(await adminFetch(win, ADMIN, { method: 'POST', body }));
        if (ok) {
          form.reset();
        }
      } catch (_e) {
        status('上傳失敗，請再試一次', true);
      } finally { busy = false; }
    });
  }

  return { refresh };
}
