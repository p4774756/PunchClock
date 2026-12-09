/**
 * 主控台「圖庫」分頁的「關於我文字」區塊：讀目前文字、儲存、恢復預設。
 * 寫入要登入＋CSRF（adminFetch）。畫面上一律用 value／textContent，不塞 HTML。
 */
import { adminFetch } from './admin-session.js';

const PUBLIC = '/api/home-about';
const ADMIN = '/api/admin/home-about';
export const MAX_LENGTH = 500;

export function charCount(text) {
  return Array.from(String(text || '')).length;
}

export function createHomeAboutController(opts) {
  const doc = (opts && opts.document) || document;
  const win = (opts && opts.window) || window;
  const root = doc.querySelector('[data-home-about-admin]');
  if (!root) return { refresh() {} };
  const input = root.querySelector('[data-home-about-input]');
  const saveBtn = root.querySelector('[data-home-about-save]');
  const resetBtn = root.querySelector('[data-home-about-reset]');
  const statusEl = root.querySelector('[data-home-about-status]');
  const infoEl = root.querySelector('[data-home-about-info]');
  let busy = false;
  let dirty = false;

  function status(text, isError) {
    if (!statusEl) return;
    statusEl.textContent = text || '';
    statusEl.classList.toggle('is-error', !!isError);
  }

  function showInfo(data) {
    if (!infoEl) return;
    infoEl.textContent = data && data.custom ? '目前：自訂文字' : '目前：預設文字';
    if (resetBtn) resetBtn.disabled = !(data && data.custom);
  }

  async function readJson(res) {
    try { return await res.json(); } catch (_e) { return null; }
  }

  function apply(data, force) {
    if (!data || typeof data.text !== 'string') return;
    if (input && (force || !dirty)) input.value = data.text;
    showInfo(data);
  }

  async function refresh() {
    try {
      const res = await win.fetch(PUBLIC, { credentials: 'same-origin', cache: 'no-store' });
      if (res.ok) apply(await readJson(res), false);
    } catch (_e) { /* 讀不到就維持原本內容 */ }
  }

  async function send(method, body, okText) {
    if (busy) return false;
    busy = true;
    status(method === 'PUT' ? '儲存中…' : '恢復中…');
    try {
      const init = { method };
      if (body !== undefined) {
        init.headers = { 'Content-Type': 'application/json' };
        init.body = JSON.stringify(body);
      }
      const res = await adminFetch(win, ADMIN, init);
      const data = await readJson(res);
      if (!res.ok || !data || data.success === false) {
        status((data && data.message) || ('操作失敗（' + res.status + '）'), true);
        return false;
      }
      dirty = false;
      apply(data, true);
      status(data.message || okText);
      return true;
    } catch (_e) {
      status('操作失敗，請再試一次', true);
      return false;
    } finally {
      busy = false;
    }
  }

  if (input) {
    input.addEventListener('input', () => { dirty = true; });
  }

  if (saveBtn) {
    saveBtn.addEventListener('click', async () => {
      const text = input ? input.value : '';
      if (!text.trim()) {
        status('請輸入關於我文字', true);
        return;
      }
      if (charCount(text) > MAX_LENGTH) {
        status('關於我文字太長，上限 ' + MAX_LENGTH + ' 字', true);
        return;
      }
      await send('PUT', { text }, '已儲存關於我文字');
    });
  }

  if (resetBtn) {
    resetBtn.addEventListener('click', async () => {
      if (typeof win.confirm === 'function' && !win.confirm('恢復成預設的關於我文字？')) return;
      await send('DELETE', undefined, '已恢復預設文字');
    });
  }

  return { refresh };
}
