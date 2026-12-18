/**
 * 一般帳號在裝置管理右上角 [改密碼]：驗證目前密碼後設定新密碼（POST /api/account/password）。
 * 只有登入中的一般帳號看得到按鈕（admin 與未登入由 CSS 依 is-member 隱藏）。
 * 視窗開著時 Esc 只關這個視窗：用 capture 先攔下，並 preventDefault，首頁彈窗與內嵌視窗的 Esc 關閉看到 defaultPrevented 就不再處理。
 */
import { adminFetch, fetchCsrfFromSession, csrfHeaderValue } from './admin-session.js';

export const CHANGE_PASSWORD_MODAL_ID = 'changePasswordModal';
export const CHANGE_PASSWORD_API = '/api/account/password';
export const PASSWORD_MIN = 8;
export const PASSWORD_MAX = 128;
export const OPEN_CLASS = 'change-password-open';
const SUCCESS_CLOSE_MS = 1200;

function docOf(win, doc) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : undefined);
  return doc || (w && w.document) || null;
}

function q(root, sel) {
  return root && typeof root.querySelector === 'function' ? root.querySelector(sel) : null;
}

export function changePasswordModal(doc) {
  const d = doc || (typeof document !== 'undefined' ? document : null);
  return d && typeof d.getElementById === 'function' ? d.getElementById(CHANGE_PASSWORD_MODAL_ID) : null;
}

function isShown(el) {
  if (!el) return false;
  if (el.hidden === true) return false;
  if (typeof el.hasAttribute === 'function' && el.hasAttribute('hidden')) return false;
  return true;
}

export function isChangePasswordOpen(doc) {
  return isShown(changePasswordModal(doc));
}

/** 是否為登入中的一般帳號（可以自助改密碼）。 */
export function canChangePassword(win, doc) {
  const w = win || globalThis;
  const d = docOf(w, doc);
  if (w.PUNCHCLOCK_AUTHENTICATED !== true) return false;
  if (w.PUNCHCLOCK_IS_ADMIN !== false) return false;
  if (d && d.body && d.body.classList && d.body.classList.contains('is-guest')) return false;
  return true;
}

/** 前端先檢查：目前密碼必填、新密碼長度、兩次新密碼一致、不可和目前密碼相同。沒問題回空字串。 */
export function validateChangePassword(current, next, confirm) {
  const cur = current == null ? '' : String(current);
  const nw = next == null ? '' : String(next);
  const cf = confirm == null ? '' : String(confirm);
  if (!cur) return '請輸入目前密碼';
  if (!nw) return '請輸入新密碼';
  if (nw.length < PASSWORD_MIN) return '新密碼至少 ' + PASSWORD_MIN + ' 個字';
  if (nw.length > PASSWORD_MAX) return '新密碼太長，上限 ' + PASSWORD_MAX + ' 個字';
  if (nw !== cf) return '兩次輸入的新密碼不一致';
  if (nw === cur) return '新密碼不能和目前密碼相同';
  return '';
}

function setMessage(el, text) {
  if (!el) return;
  const msg = typeof text === 'string' ? text.trim() : '';
  el.textContent = msg;
  el.hidden = !msg;
  if (typeof el.setAttribute === 'function') {
    if (msg) el.removeAttribute('hidden');
    else el.setAttribute('hidden', '');
  }
}

function inputs(modal) {
  return {
    current: q(modal, '[data-change-password-current]'),
    next: q(modal, '[data-change-password-new]'),
    confirm: q(modal, '[data-change-password-confirm]')
  };
}

function setBusy(modal, busy) {
  if (!modal) return;
  const f = inputs(modal);
  for (const el of [f.current, f.next, f.confirm, q(modal, '[data-change-password-submit]')]) {
    if (el) el.disabled = !!busy;
  }
}

function clearForm(modal) {
  const f = inputs(modal);
  for (const el of [f.current, f.next, f.confirm]) {
    if (el) el.value = '';
  }
  setBusy(modal, false);
  setMessage(q(modal, '[data-change-password-error]'), '');
  setMessage(q(modal, '[data-change-password-success]'), '');
}

function setOpenClass(doc, open) {
  const body = doc && doc.body;
  if (!body || !body.classList) return;
  if (open) body.classList.add(OPEN_CLASS);
  else body.classList.remove(OPEN_CLASS);
}

export function openChangePassword(win, doc, opener) {
  const d = docOf(win, doc);
  const modal = changePasswordModal(d);
  if (!modal) return false;
  modal.__changePasswordOpener = opener || null;
  clearForm(modal);
  modal.hidden = false;
  if (typeof modal.removeAttribute === 'function') modal.removeAttribute('hidden');
  setOpenClass(d, true);
  const cur = inputs(modal).current;
  if (cur && typeof cur.focus === 'function') {
    try { cur.focus(); } catch (_e) { /* ignore */ }
  }
  return true;
}

export function closeChangePassword(win, doc) {
  const d = docOf(win, doc);
  const modal = changePasswordModal(d);
  if (!modal) return false;
  if (modal.__changePasswordTimer && d.defaultView && typeof d.defaultView.clearTimeout === 'function') {
    d.defaultView.clearTimeout(modal.__changePasswordTimer);
  }
  modal.__changePasswordTimer = null;
  modal.hidden = true;
  if (typeof modal.setAttribute === 'function') modal.setAttribute('hidden', '');
  setOpenClass(d, false);
  clearForm(modal);
  const opener = modal.__changePasswordOpener;
  modal.__changePasswordOpener = null;
  if (opener && typeof opener.focus === 'function') {
    try { opener.focus(); } catch (_e) { /* ignore */ }
  }
  return true;
}

async function readJson(res) {
  try {
    return await res.json();
  } catch (_e) {
    return null;
  }
}

/** 送出改密碼；回傳 { ok, status, message }。 */
export async function submitChangePassword(win, doc) {
  const w = win || globalThis;
  const d = docOf(w, doc);
  const modal = changePasswordModal(d);
  if (!modal || modal.__changePasswordBusy) return { ok: false, message: '' };
  const f = inputs(modal);
  const current = f.current ? f.current.value : '';
  const next = f.next ? f.next.value : '';
  const confirm = f.confirm ? f.confirm.value : '';
  const error = q(modal, '[data-change-password-error]');
  const success = q(modal, '[data-change-password-success]');
  setMessage(success, '');
  const problem = validateChangePassword(current, next, confirm);
  if (problem) {
    setMessage(error, problem);
    return { ok: false, message: problem, clientError: true };
  }
  setMessage(error, '');
  modal.__changePasswordBusy = true;
  setBusy(modal, true);
  try {
    if (!csrfHeaderValue(w)) {
      await fetchCsrfFromSession(w);
    }
    const res = await adminFetch(w, CHANGE_PASSWORD_API, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({ currentPassword: current, newPassword: next })
    });
    const data = await readJson(res);
    if (res.ok && data && data.success) {
      const msg = (data.message && String(data.message).trim()) || '密碼已更新';
      setMessage(success, msg);
      for (const el of [f.current, f.next, f.confirm]) {
        if (el) el.value = '';
      }
      const vw = (d && d.defaultView) || w;
      if (vw && typeof vw.setTimeout === 'function') {
        modal.__changePasswordTimer = vw.setTimeout(() => closeChangePassword(w, d), SUCCESS_CLOSE_MS);
      }
      return { ok: true, status: res.status, message: msg };
    }
    let msg = data && typeof data.message === 'string' ? data.message.trim() : '';
    if (res.status === 401) msg = '登入已失效，請重新登入後再改密碼';
    if (!msg) msg = '修改失敗，請稍後再試';
    setMessage(error, msg);
    setBusy(modal, false);
    if (f.current && typeof f.current.focus === 'function') {
      try { f.current.focus(); } catch (_e) { /* ignore */ }
    }
    return { ok: false, status: res.status, message: msg };
  } catch (_e) {
    const msg = '連線失敗，請稍後再試';
    setMessage(error, msg);
    setBusy(modal, false);
    return { ok: false, message: msg };
  } finally {
    modal.__changePasswordBusy = false;
  }
}

function closest(target, sel) {
  if (target && typeof target.closest === 'function') return target.closest(sel);
  if (target && target.parentElement && typeof target.parentElement.closest === 'function') {
    return target.parentElement.closest(sel);
  }
  return null;
}

export function wireChangePassword(opts) {
  const o = opts || {};
  const w = o.win || (typeof window !== 'undefined' ? window : globalThis);
  const d = o.doc || (w && w.document);
  if (!w || !d || typeof d.addEventListener !== 'function') return null;
  if (!changePasswordModal(d)) return null;
  if (d.__changePasswordWired) return d.__changePasswordWired;
  d.__changePasswordWired = true;

  function onClick(ev) {
    const trigger = closest(ev && ev.target, '[data-change-password]');
    if (trigger) {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      if (!canChangePassword(w, d)) return;
      openChangePassword(w, d, trigger);
      return;
    }
    if (!isChangePasswordOpen(d)) return;
    if (closest(ev && ev.target, '[data-change-password-cancel]')) {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      closeChangePassword(w, d);
    }
  }

  function onSubmit(ev) {
    const form = ev && ev.target;
    if (!form || typeof form.hasAttribute !== 'function' || !form.hasAttribute('data-change-password-form')) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    submitChangePassword(w, d);
  }

  function onKey(ev) {
    if (!ev) return;
    const esc = ev.key === 'Escape' || ev.key === 'Esc';
    const left = ev.key === 'ArrowLeft' || ev.key === 'Left';
    if (!esc && !left) return;
    if (!isChangePasswordOpen(d)) return;
    // ← 在輸入框裡是移動游標；不在輸入框時也別讓它關掉底下的裝置管理
    if (left && !esc) {
      if (typeof ev.stopImmediatePropagation === 'function') ev.stopImmediatePropagation();
      return;
    }
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    if (typeof ev.stopPropagation === 'function') ev.stopPropagation();
    if (typeof ev.stopImmediatePropagation === 'function') ev.stopImmediatePropagation();
    closeChangePassword(w, d);
  }

  d.addEventListener('click', onClick);
  d.addEventListener('submit', onSubmit);
  if (typeof w.addEventListener === 'function') w.addEventListener('keydown', onKey, true);
  return { onClick, onSubmit, onKey };
}
