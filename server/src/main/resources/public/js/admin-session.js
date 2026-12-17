/** 站長 CSRF 與登出 POST。 */

import { embeddedLogoutTarget, isEmbeddedWindow } from './embed-close.js';

export const CSRF_STORAGE_KEY = 'punchclock.csrf';
export const AUTH_CHANGED_EVENT = 'punchclock:auth-changed';

export function notifyAuthChanged(win) {
  const w = win || globalThis;
  if (!w || typeof w.dispatchEvent !== 'function') return;
  try {
    const Ev = w.Event || globalThis.Event;
    w.dispatchEvent(typeof Ev === 'function' ? new Ev(AUTH_CHANGED_EVENT) : AUTH_CHANGED_EVENT);
  } catch (_e) { /* jsdom / 測試替身可能沒有 Event */ }
}

function storage(win) {
  try {
    return win && win.sessionStorage ? win.sessionStorage : null;
  } catch (_e) {
    return null;
  }
}

export function persistCsrf(win, token) {
  const w = win || globalThis;
  const value = typeof token === 'string' ? token.trim() : '';
  if (!value) return '';
  w.PUNCHCLOCK_CSRF = value;
  const store = storage(w);
  if (store && typeof store.setItem === 'function') {
    try {
      store.setItem(CSRF_STORAGE_KEY, value);
    } catch (_e) { /* 私密模式等 */ }
  }
  return value;
}

export function clearCsrf(win) {
  const w = win || globalThis;
  w.PUNCHCLOCK_CSRF = '';
  const store = storage(w);
  if (store && typeof store.removeItem === 'function') {
    try {
      store.removeItem(CSRF_STORAGE_KEY);
    } catch (_e) { /* ignore */ }
  }
}

export function csrfHeaderValue(win) {
  const w = win || globalThis;
  const mem = w.PUNCHCLOCK_CSRF;
  if (typeof mem === 'string' && mem.trim()) {
    return mem.trim();
  }
  const store = storage(w);
  if (store && typeof store.getItem === 'function') {
    try {
      const saved = store.getItem(CSRF_STORAGE_KEY);
      if (typeof saved === 'string' && saved.trim()) {
        w.PUNCHCLOCK_CSRF = saved.trim();
        return saved.trim();
      }
    } catch (_e) { /* ignore */ }
  }
  return '';
}

export function hydrateCsrf(win) {
  const w = win || globalThis;
  const mem = typeof w.PUNCHCLOCK_CSRF === 'string' ? w.PUNCHCLOCK_CSRF.trim() : '';
  if (mem) {
    return persistCsrf(w, mem);
  }
  return csrfHeaderValue(w);
}

export function adminWriteHeaders(win) {
  const value = csrfHeaderValue(win);
  return value ? { 'X-Csrf-Token': value } : {};
}

export function adminFetch(win, input, init) {
  const w = win || globalThis;
  const fetchFn = w.fetch ? w.fetch.bind(w) : null;
  if (!fetchFn) {
    return Promise.reject(new Error('fetch unavailable'));
  }
  const base = init ? { ...init } : {};
  const headers = { ...(base.headers || {}), ...adminWriteHeaders(w) };
  return fetchFn(input, { ...base, headers, credentials: 'same-origin' });
}

export function fetchCsrfFromSession(win) {
  const w = win || globalThis;
  const fetchFn = w.fetch ? w.fetch.bind(w) : null;
  if (!fetchFn) {
    return Promise.resolve('');
  }
  return fetchFn('/api/auth/session', {
    method: 'GET',
    credentials: 'same-origin',
    headers: { Accept: 'application/json' }
  })
    .then((res) => (res.ok ? res.json() : null))
    .catch(() => null)
    .then((data) => {
      const token = data && typeof data.csrfToken === 'string' ? data.csrfToken.trim() : '';
      if (token) {
        persistCsrf(w, token);
        if (data.authenticated) {
          w.PUNCHCLOCK_AUTHENTICATED = true;
          if (typeof data.username === 'string' && data.username && !w.PUNCHCLOCK_USERNAME) {
            w.PUNCHCLOCK_USERNAME = data.username;
          }
          notifyAuthChanged(w);
        }
        return token;
      }
      return '';
    });
}

/** #1926 依登入帳號切換 is-admin／is-member（一般帳號隱藏 data-admin-only）。 */
export function applyRoleClasses(el, isAdmin, authed) {
  if (!el || !el.classList) return;
  const set = (name, on) => {
    if (on && typeof el.classList.add === 'function') el.classList.add(name);
    const has = typeof el.classList.contains === 'function' ? el.classList.contains(name) : false;
    if (!on && has && typeof el.classList.remove === 'function') el.classList.remove(name);
  };
  set('is-admin', !!authed && !!isAdmin);
  set('is-member', !!authed && !isAdmin);
}

export function applySignedInSession(win, doc, data) {
  const w = win || globalThis;
  const d = doc || w.document;
  const token = data && typeof data.csrfToken === 'string' ? data.csrfToken.trim() : '';
  if (token) {
    persistCsrf(w, token);
  }
  w.PUNCHCLOCK_AUTHENTICATED = true;
  if (data && typeof data.username === 'string' && data.username) {
    w.PUNCHCLOCK_USERNAME = data.username;
  }
  // 舊版伺服器回應沒有 admin 欄位：當成 admin（當時只有一組管理密碼）
  w.PUNCHCLOCK_IS_ADMIN = !(data && data.admin === false);
  if (d && d.body && d.body.classList) {
    d.body.classList.remove('is-guest');
    d.body.classList.add('is-authenticated');
    if (data && typeof data.admin === 'boolean') applyRoleClasses(d.body, data.admin, true);
  }
  if (d && typeof d.querySelectorAll === 'function') {
    d.querySelectorAll('[data-console-user]').forEach((el) => { el.textContent = w.PUNCHCLOCK_USERNAME || ''; });
  }
  notifyAuthChanged(w);
}

export function postLogin(win, password, username) {
  const w = win || globalThis;
  const fetchFn = w.fetch ? w.fetch.bind(w) : null;
  if (!fetchFn) {
    return Promise.reject(new Error('fetch unavailable'));
  }
  const value = password == null ? '' : String(password);
  const user = username == null ? '' : String(username).trim();
  // #1926 帳號＋密碼；沒填帳號時伺服器當成 admin（相容舊的只有密碼表單）
  const body = (user ? 'username=' + encodeURIComponent(user) + '&' : '') + 'password=' + encodeURIComponent(value);
  return fetchFn('/login', {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/x-www-form-urlencoded'
    },
    body
  }).then((res) => {
    return Promise.resolve(res && typeof res.json === 'function' ? res.json() : null)
      .catch(() => null)
      .then((data) => ({
        ok: !!(res && res.ok),
        status: res ? res.status : 0,
        data: data && typeof data === 'object' ? data : null
      }));
  });
}

export function clearClientAuth(win, doc) {
  const w = win || globalThis;
  const d = doc || w.document;
  w.PUNCHCLOCK_AUTHENTICATED = false;
  w.PUNCHCLOCK_USERNAME = '';
  w.PUNCHCLOCK_IS_ADMIN = false;
  clearCsrf(w);
  if (d && d.body && d.body.classList) {
    d.body.classList.remove('is-authenticated');
    d.body.classList.add('is-guest');
    applyRoleClasses(d.body, false, false);
  }
  notifyAuthChanged(w);
}

export function logoutRedirectTarget(win) {
  const w = win || globalThis;
  return isEmbeddedWindow(w) ? embeddedLogoutTarget() : '/';
}

export function goLoggedOut(win) {
  const w = win || globalThis;
  if (!w.location) return;
  const target = logoutRedirectTarget(w);
  if (typeof w.location.replace === 'function') {
    w.location.replace(target);
    return;
  }
  if (typeof w.location.assign === 'function') {
    w.location.assign(target);
    return;
  }
  w.location.href = target;
}

function ensureCsrf(win) {
  const existing = csrfHeaderValue(win);
  if (existing) {
    return Promise.resolve(existing);
  }
  return fetchCsrfFromSession(win);
}

export function postLogout(win) {
  const w = win || globalThis;
  const finish = () => {
    clearClientAuth(w);
    goLoggedOut(w);
  };
  return ensureCsrf(w)
    .then((token) => {
      const headers = { Accept: 'application/json' };
      if (token) {
        headers['X-Csrf-Token'] = token;
      }
      return adminFetch(w, '/logout', { method: 'POST', headers }).catch(() => null);
    })
    .catch(() => null)
    .then(() => {
      finish();
    });
}

function eventElement(target) {
  if (target && typeof target.closest === 'function') {
    return target;
  }
  if (target && target.parentElement && typeof target.parentElement.closest === 'function') {
    return target.parentElement;
  }
  return null;
}

export function wireLogoutLinks(win, doc) {
  const w = win || globalThis;
  const d = doc || w.document;
  hydrateCsrf(w);
  if (!d || typeof d.addEventListener !== 'function') return;
  d.addEventListener('click', (ev) => {
    const el = eventElement(ev && ev.target);
    if (!el) return;
    const link = el.closest('a[href="/logout"], [data-pt-logout]');
    if (!link) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    postLogout(w);
  }, true);
}
