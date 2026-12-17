import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

function memoryStorage() {
  const data = new Map();
  return {
    getItem(key) {
      return data.has(key) ? data.get(key) : null;
    },
    setItem(key, value) {
      data.set(String(key), String(value));
    },
    removeItem(key) {
      data.delete(String(key));
    }
  };
}

function mockWin(overrides = {}) {
  const store = overrides.sessionStorage || memoryStorage();
  const calls = [];
  const win = {
    PUNCHCLOCK_CSRF: '',
    PUNCHCLOCK_AUTHENTICATED: true,
    PUNCHCLOCK_USERNAME: 'root',
    sessionStorage: store,
    location: {
      href: '/office',
      replace(url) {
        this.href = url;
        this.replaced = url;
      }
    },
    fetch(url, init) {
      calls.push({ url, init });
      const handler = win.fetchImpl || (() => Promise.resolve({ ok: true, status: 200, json: async () => ({}) }));
      return handler(url, init);
    },
    ...overrides,
    sessionStorage: store
  };
  win._calls = calls;
  return win;
}

const {
  CSRF_STORAGE_KEY,
  persistCsrf,
  csrfHeaderValue,
  hydrateCsrf,
  adminWriteHeaders,
  fetchCsrfFromSession,
  clearClientAuth,
  applySignedInSession,
  postLogin,
  postLogout,
  logoutRedirectTarget,
  wireLogoutLinks
} = await loadPublicModule('admin-session.js');

test('persistCsrf 寫入記憶體與 sessionStorage，hydrate 可還原', () => {
  const win = mockWin();
  persistCsrf(win, '  token-abc  ');
  assert.equal(win.PUNCHCLOCK_CSRF, 'token-abc');
  assert.equal(win.sessionStorage.getItem(CSRF_STORAGE_KEY), 'token-abc');
  assert.equal(csrfHeaderValue(win), 'token-abc');
  assert.deepEqual(adminWriteHeaders(win), { 'X-Csrf-Token': 'token-abc' });

  win.PUNCHCLOCK_CSRF = '';
  assert.equal(hydrateCsrf(win), 'token-abc');
  assert.equal(win.PUNCHCLOCK_CSRF, 'token-abc');
});

test('postLogout 缺 token 時先向 session 端點補拿再 POST', { concurrency: false }, async () => {
  const win = mockWin();
  win.fetchImpl = (url, init) => {
    if (url === '/api/auth/session') {
      return Promise.resolve({
        ok: true,
        status: 200,
        json: async () => ({ authenticated: true, username: 'root', csrfToken: 'from-session' })
      });
    }
    if (url === '/logout') {
      assert.equal(init.method, 'POST');
      assert.equal(init.headers['X-Csrf-Token'], 'from-session');
      assert.equal(init.headers.Accept, 'application/json');
      assert.equal(init.credentials, 'same-origin');
      return Promise.resolve({ ok: true, status: 200, json: async () => ({ success: true }) });
    }
    throw new Error('unexpected ' + url);
  };
  await postLogout(win);
  assert.equal(win._calls[0].url, '/api/auth/session');
  assert.equal(win._calls[1].url, '/logout');
  assert.equal(win.location.replaced, '/');
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, false);
  assert.equal(win.PUNCHCLOCK_CSRF, '');
  assert.equal(win.sessionStorage.getItem(CSRF_STORAGE_KEY), null);
});

test('postLogout 即使 403 也清掉前端狀態並回到首頁', { concurrency: false }, async () => {
  const win = mockWin({ PUNCHCLOCK_CSRF: 'stale-token' });
  persistCsrf(win, 'stale-token');
  const body = { classList: { removed: [], added: [], remove(c) { this.removed.push(c); }, add(c) { this.added.push(c); } } };
  win.document = { body };
  win.fetchImpl = (url) => {
    if (url === '/logout') {
      return Promise.resolve({ ok: false, status: 403, json: async () => ({ message: 'CSRF 驗證失敗' }) });
    }
    throw new Error('unexpected ' + url);
  };
  await postLogout(win);
  assert.equal(win._calls.length, 1);
  assert.equal(win._calls[0].url, '/logout');
  assert.equal(win.location.replaced, '/');
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, false);
  assert.equal(win.PUNCHCLOCK_USERNAME, '');
  assert.equal(win.PUNCHCLOCK_CSRF, '');
  assert.deepEqual(body.classList.removed, ['is-authenticated']);
  assert.deepEqual(body.classList.added, ['is-guest']);
});

test('postLogout 在 fetch 失敗時仍回到未登入畫面', { concurrency: false }, async () => {
  const win = mockWin();
  persistCsrf(win, 'token-abc');
  win.fetchImpl = () => Promise.reject(new Error('network'));
  await postLogout(win);
  assert.equal(win.location.replaced, '/');
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, false);
});

test('wireLogoutLinks 點 data-pt-logout 會 preventDefault 並登出', { concurrency: false }, async () => {
  const win = mockWin();
  persistCsrf(win, 'token-abc');
  const listeners = [];
  const button = {
    closest(sel) {
      return sel.includes('data-pt-logout') ? button : null;
    }
  };
  const doc = {
    addEventListener(type, fn, opts) {
      listeners.push({ type, fn, opts });
    }
  };
  win.fetchImpl = (url) => {
    if (url === '/logout') {
      return Promise.resolve({ ok: false, status: 401, json: async () => ({}) });
    }
    throw new Error('unexpected ' + url);
  };
  wireLogoutLinks(win, doc);
  assert.equal(listeners.length, 1);
  assert.equal(listeners[0].type, 'click');
  assert.equal(listeners[0].opts, true);
  let prevented = false;
  listeners[0].fn({
    target: button,
    preventDefault() { prevented = true; }
  });
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(prevented, true);
  assert.equal(win.location.replaced, '/');
});

test('fetchCsrfFromSession 未登入不寫 token', { concurrency: false }, async () => {
  const win = mockWin();
  win.fetchImpl = () => Promise.resolve({
    ok: true,
    status: 200,
    json: async () => ({ authenticated: false })
  });
  const token = await fetchCsrfFromSession(win);
  assert.equal(token, '');
  assert.equal(win.PUNCHCLOCK_CSRF, '');
});

test('內嵌浮層登出停在 /console.html?embed=1，不會把 iframe 導回首頁', { concurrency: false }, async () => {
  const parent = {};
  const win = mockWin({
    parent,
    location: {
      href: '/console.html?embed=1',
      search: '?embed=1',
      replace(url) {
        this.href = url;
        this.replaced = url;
      }
    }
  });
  persistCsrf(win, 'token-abc');
  assert.equal(logoutRedirectTarget(win), '/console.html?embed=1');
  win.fetchImpl = (url) => {
    if (url === '/logout') {
      return Promise.resolve({ ok: true, status: 200, json: async () => ({ success: true }) });
    }
    throw new Error('unexpected ' + url);
  };
  await postLogout(win);
  assert.equal(win.location.replaced, '/console.html?embed=1');
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, false);
});

test('clearClientAuth 清旗標與儲存', () => {
  const win = mockWin();
  persistCsrf(win, 'keep-me');
  const body = { classList: { remove() {}, add() {} } };
  win.document = { body };
  clearClientAuth(win);
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, false);
  assert.equal(csrfHeaderValue(win), '');
  assert.equal(win.sessionStorage.getItem(CSRF_STORAGE_KEY), null);
});

test('applySignedInSession 寫入 token 並切成已登入狀態', () => {
  const win = mockWin();
  const body = { classList: { removed: [], added: [], remove(c) { this.removed.push(c); }, add(c) { this.added.push(c); } } };
  win.document = { body };
  applySignedInSession(win, win.document, { csrfToken: '  new-csrf  ', username: 'root' });
  assert.equal(win.PUNCHCLOCK_CSRF, 'new-csrf');
  assert.equal(win.sessionStorage.getItem(CSRF_STORAGE_KEY), 'new-csrf');
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, true);
  assert.equal(win.PUNCHCLOCK_USERNAME, 'root');
  assert.deepEqual(body.classList.removed, ['is-guest']);
  assert.deepEqual(body.classList.added, ['is-authenticated']);
});

test('postLogin 以既有表單端點送出 JSON Accept 並回傳結果', { concurrency: false }, async () => {
  const win = mockWin();
  win.fetchImpl = (url, init) => {
    assert.equal(url, '/login');
    assert.equal(init.method, 'POST');
    assert.equal(init.credentials, 'same-origin');
    assert.equal(init.headers.Accept, 'application/json');
    assert.equal(init.headers['Content-Type'], 'application/x-www-form-urlencoded');
    assert.equal(init.body, 'password=' + encodeURIComponent('secret-密碼'));
    return Promise.resolve({
      ok: true,
      status: 200,
      json: async () => ({ success: true, csrfToken: 'csrf-from-login' })
    });
  };
  const result = await postLogin(win, 'secret-密碼');
  assert.equal(result.ok, true);
  assert.equal(result.status, 200);
  assert.equal(result.data.success, true);
  assert.equal(result.data.csrfToken, 'csrf-from-login');
});

test('postLogin 錯誤回應不當成成功', { concurrency: false }, async () => {
  const win = mockWin();
  win.fetchImpl = () => Promise.resolve({
    ok: false,
    status: 401,
    json: async () => ({ success: false, message: '[警告] 密碼錯誤' })
  });
  const result = await postLogin(win, 'nope');
  assert.equal(result.ok, false);
  assert.equal(result.status, 401);
  assert.equal(result.data.message, '[警告] 密碼錯誤');
});

test('#1926 postLogin 帶帳號時送 username＋password', { concurrency: false }, async () => {
  let seen = null;
  const win = {
    fetch: async (url, init) => {
      seen = init;
      return { ok: true, status: 200, json: async () => ({ success: true, username: 'amy', admin: false }) };
    }
  };
  const result = await postLogin(win, 'p&w', ' amy ');
  assert.equal(seen.body, 'username=amy&password=' + encodeURIComponent('p&w'));
  assert.equal(result.data.admin, false);
});

test('#1926 applySignedInSession 依 admin 欄位切換 is-admin／is-member', { concurrency: false }, async () => {
  const classes = new Set(['is-guest']);
  const body = { classList: {
    add: (c) => classes.add(c), remove: (c) => classes.delete(c),
    toggle: (c, on) => { if (on) classes.add(c); else classes.delete(c); },
    contains: (c) => classes.has(c)
  } };
  const win = { document: { body, querySelectorAll: () => [] } };
  applySignedInSession(win, win.document, { csrfToken: 't', username: 'amy', admin: false });
  assert.equal(win.PUNCHCLOCK_IS_ADMIN, false);
  assert.ok(classes.has('is-member') && !classes.has('is-admin'));
  applySignedInSession(win, win.document, { csrfToken: 't', username: 'admin', admin: true });
  assert.equal(win.PUNCHCLOCK_IS_ADMIN, true);
  assert.ok(classes.has('is-admin') && !classes.has('is-member'));
  applySignedInSession(win, win.document, { csrfToken: 't' });
  assert.equal(win.PUNCHCLOCK_IS_ADMIN, true, '舊版伺服器沒有 admin 欄位時當成 admin');
});
