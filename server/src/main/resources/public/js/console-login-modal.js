/** 裝置管理頁內登入彈窗（#1233）。送出走既有 POST /login JSON 流程，不改後端認證。 */

import { applySignedInSession, postLogin } from './admin-session.js';

export const LOGIN_MODAL_ID = 'consoleLoginModal';

function docOf(win, doc) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : undefined);
  return doc || (w && w.document) || null;
}

export function loginModalElement(doc) {
  const d = doc || (typeof document !== 'undefined' ? document : null);
  if (!d || typeof d.getElementById !== 'function') return null;
  return d.getElementById(LOGIN_MODAL_ID);
}

export function isLoginModalOpen(doc) {
  const modal = loginModalElement(doc);
  if (!modal) return false;
  if (modal.hidden === true) return false;
  if (typeof modal.hasAttribute === 'function' && modal.hasAttribute('hidden')) return false;
  if (typeof modal.getAttribute === 'function' && modal.getAttribute('hidden') != null) return false;
  return true;
}

function errorBox(doc) {
  const d = doc;
  if (!d || typeof d.querySelector !== 'function') return null;
  return d.querySelector('[data-console-login-error]');
}

function passwordInput(doc) {
  return (doc && typeof doc.getElementById === 'function')
    ? doc.getElementById('consoleLoginPassword')
    : null;
}

function toggleButton(doc) {
  return (doc && typeof doc.querySelector === 'function')
    ? doc.querySelector('[data-console-login-toggle]')
    : null;
}

function submitButton(doc) {
  const form = doc && typeof doc.querySelector === 'function'
    ? doc.querySelector('[data-console-login-form]')
    : null;
  if (!form) return null;
  if (typeof form.querySelector === 'function') {
    return form.querySelector('[type="submit"], .btn-submit');
  }
  return null;
}

export function setLoginModalError(doc, message) {
  const box = errorBox(doc);
  if (!box) return;
  const text = typeof message === 'string' ? message.trim() : '';
  box.textContent = text;
  if (text) {
    box.hidden = false;
    if (typeof box.removeAttribute === 'function') box.removeAttribute('hidden');
  } else {
    box.hidden = true;
    if (typeof box.setAttribute === 'function') box.setAttribute('hidden', '');
  }
}

export function toggleLoginPasswordVisibility(doc) {
  const input = passwordInput(doc);
  const btn = toggleButton(doc);
  if (!input || !btn) return false;
  if (input.type === 'password') {
    input.type = 'text';
    btn.textContent = '隱藏';
  } else {
    input.type = 'password';
    btn.textContent = '顯示';
  }
  return true;
}

function setBodyLoginOpen(doc, open) {
  const body = doc && doc.body;
  if (!body || !body.classList) return;
  if (open) body.classList.add('console-login-open');
  else body.classList.remove('console-login-open');
}

function resetLoginForm(doc) {
  const input = passwordInput(doc);
  const btn = toggleButton(doc);
  if (input) {
    input.value = '';
    input.type = 'password';
    input.disabled = false;
  }
  if (btn) {
    btn.textContent = '顯示';
    btn.disabled = false;
  }
  const submit = submitButton(doc);
  if (submit) submit.disabled = false;
  setLoginModalError(doc, '');
}

export function openLoginModal(win, doc) {
  const d = docOf(win, doc);
  const modal = loginModalElement(d);
  if (!modal) return false;
  modal.hidden = false;
  if (typeof modal.removeAttribute === 'function') modal.removeAttribute('hidden');
  setBodyLoginOpen(d, true);
  setLoginModalError(d, '');
  const input = passwordInput(d);
  if (input) {
    input.disabled = false;
    if (typeof input.focus === 'function') input.focus();
  }
  const submit = submitButton(d);
  if (submit) submit.disabled = false;
  return true;
}

export function closeLoginModal(win, doc) {
  const d = docOf(win, doc);
  const modal = loginModalElement(d);
  if (!modal) return false;
  modal.hidden = true;
  if (typeof modal.setAttribute === 'function') modal.setAttribute('hidden', '');
  setBodyLoginOpen(d, false);
  resetLoginForm(d);
  return true;
}

export function isConsoleLoginTrigger(el) {
  if (!el || typeof el.closest !== 'function') return null;
  return el.closest('.console-auth a[data-guest-only], .console-auth a[href^="/login"], a[data-guest-only][href^="/login"]');
}

function isDismissTarget(el) {
  if (!el || typeof el.closest !== 'function') return null;
  return el.closest('[data-console-login-dismiss]');
}

export function loginErrorMessage(payload, fallback) {
  const msg = payload && typeof payload.message === 'string' ? payload.message.trim() : '';
  return msg || fallback || '登入失敗，請再試一次。';
}

export async function submitConsoleLogin(win, doc, password, username) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : undefined);
  const d = docOf(w, doc);
  const submit = submitButton(d);
  const input = passwordInput(d);
  if (submit) submit.disabled = true;
  if (input) input.disabled = true;
  setLoginModalError(d, '');
  try {
    const result = await postLogin(w, password, username);
    const data = result && result.data;
    if (result && result.ok && data && data.success) {
      applySignedInSession(w, d, data);
      closeLoginModal(w, d);
      if (w && w.PunchclockConsoleChrome && typeof w.PunchclockConsoleChrome.refreshAuth === 'function') {
        w.PunchclockConsoleChrome.refreshAuth();
      }
      return { ok: true, data };
    }
    const locked = !!(data && data.locked);
    const message = loginErrorMessage(data, '登入失敗，請再試一次。');
    setLoginModalError(d, message);
    if (input) {
      input.disabled = locked;
      if (!locked && typeof input.focus === 'function') input.focus();
    }
    if (submit) submit.disabled = locked;
    return { ok: false, locked, message, status: result && result.status, data };
  } catch (_e) {
    const message = '登入失敗，請再試一次。';
    setLoginModalError(d, message);
    if (input) input.disabled = false;
    if (submit) submit.disabled = false;
    return { ok: false, message };
  }
}

export function wireConsoleLoginModal(win, doc) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : undefined);
  const d = docOf(w, doc);
  if (!w || !d || typeof d.addEventListener !== 'function') return null;

  function onClick(ev) {
    const target = ev && ev.target;
    const trigger = isConsoleLoginTrigger(target)
      || (target && target.parentElement && isConsoleLoginTrigger(target.parentElement));
    if (trigger) {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      openLoginModal(w, d);
      return;
    }
    if (!isLoginModalOpen(d)) return;
    const dismiss = isDismissTarget(target)
      || (target && target.parentElement && isDismissTarget(target.parentElement));
    if (dismiss) {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      closeLoginModal(w, d);
      return;
    }
    const toggle = target && typeof target.closest === 'function'
      ? target.closest('[data-console-login-toggle]')
      : null;
    if (toggle) {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      toggleLoginPasswordVisibility(d);
    }
  }

  function onKey(ev) {
    if (!ev) return;
    if (ev.key !== 'Escape' && ev.key !== 'Esc') return;
    if (!isLoginModalOpen(d)) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    if (typeof ev.stopPropagation === 'function') ev.stopPropagation();
    if (typeof ev.stopImmediatePropagation === 'function') ev.stopImmediatePropagation();
    closeLoginModal(w, d);
  }

  function onSubmit(ev) {
    const form = ev && ev.target;
    if (!form || typeof form.getAttribute !== 'function') return;
    if (form.getAttribute('data-console-login-form') == null
        && !(form.hasAttribute && form.hasAttribute('data-console-login-form'))) {
      return;
    }
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    const input = passwordInput(d);
    const password = input ? input.value : '';
    submitConsoleLogin(w, d, password);
  }

  d.addEventListener('click', onClick);
  d.addEventListener('submit', onSubmit);
  if (typeof w.addEventListener === 'function') {
    w.addEventListener('keydown', onKey, true);
  } else if (typeof d.addEventListener === 'function') {
    d.addEventListener('keydown', onKey, true);
  }

  return {
    onClick,
    onKey,
    onSubmit,
    destroy() {
      if (typeof d.removeEventListener === 'function') {
        d.removeEventListener('click', onClick);
        d.removeEventListener('submit', onSubmit);
      }
      if (typeof w.removeEventListener === 'function') {
        w.removeEventListener('keydown', onKey, true);
      }
    }
  };
}
