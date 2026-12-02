import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

function memoryEl(init = {}) {
  const attrs = { ...(init.attrs || {}) };
  let hidden = !!init.hidden;
  if (init.hidden) attrs.hidden = '';
  let text = init.textContent || '';
  const listeners = {};
  const el = {
    id: init.id || '',
    name: init.name || '',
    type: init.type || 'div',
    value: init.value || '',
    disabled: !!init.disabled,
    children: init.children || [],
    parentElement: init.parentElement || null,
    className: init.className || '',
    focused: false,
    get hidden() { return hidden; },
    set hidden(v) {
      hidden = !!v;
      if (hidden) attrs.hidden = '';
      else delete attrs.hidden;
    },
    get textContent() { return text; },
    set textContent(v) { text = String(v == null ? '' : v); },
    getAttribute(name) {
      if (!Object.prototype.hasOwnProperty.call(attrs, name)) return null;
      return attrs[name];
    },
    setAttribute(name, value) {
      attrs[name] = String(value);
      if (name === 'hidden') hidden = true;
    },
    removeAttribute(name) {
      delete attrs[name];
      if (name === 'hidden') hidden = false;
    },
    hasAttribute(name) {
      return Object.prototype.hasOwnProperty.call(attrs, name);
    },
    focus() { el.focused = true; },
    closest(sel) {
      const selectors = String(sel).split(',').map((s) => s.trim());
      for (const item of selectors) {
        if (item.includes('data-guest-only') && (attrs['data-guest-only'] != null || (el.className || '').includes('console-auth') === false && attrs['data-guest-only'] != null)) {
          if (item.includes('href^="/login"') && String(attrs.href || '').startsWith('/login')) return el;
          if (item.startsWith('.console-auth a[data-guest-only]') && (el.className || '').includes('ignore')) return el;
          if (item.includes('data-guest-only')) return el;
        }
        if (item.includes('data-console-login-dismiss') && attrs['data-console-login-dismiss'] != null) return el;
        if (item.includes('data-console-login-toggle') && attrs['data-console-login-toggle'] != null) return el;
      }
      return el.parentElement && typeof el.parentElement.closest === 'function'
        ? el.parentElement.closest(sel)
        : null;
    },
    addEventListener(type, fn) { (listeners[type] ||= []).push(fn); },
    querySelector(sel) {
      const all = collect(el);
      return all.find((node) => matches(node, sel)) || null;
    }
  };
  return el;
}

function collect(node) {
  const out = [node];
  for (const child of node.children || []) out.push(...collect(child));
  return out;
}

function matches(node, sel) {
  const raw = String(sel);
  if (raw.startsWith('#')) return node.id === raw.slice(1);
  if (raw === '[data-console-login-error]') return node.hasAttribute('data-console-login-error');
  if (raw === '[data-console-login-toggle]') return node.hasAttribute('data-console-login-toggle');
  if (raw === '[data-console-login-form]') return node.hasAttribute('data-console-login-form');
  if (raw === '[data-console-login-dismiss]') return node.hasAttribute('data-console-login-dismiss');
  if (raw === '[type="submit"], .btn-submit' || raw === '[type="submit"]' || raw === '.btn-submit') {
    return node.type === 'submit' || (node.className || '').includes('btn-submit');
  }
  return false;
}

function mockModalDom() {
  const modal = memoryEl({ id: 'consoleLoginModal', hidden: true });
  const backdrop = memoryEl({ attrs: { 'data-console-login-dismiss': '' }, parentElement: modal });
  const closeBtn = memoryEl({
    type: 'button',
    attrs: { 'data-console-login-dismiss': '', 'aria-label': '關閉登入' },
    textContent: '×',
    parentElement: modal
  });
  const error = memoryEl({ hidden: true, attrs: { 'data-console-login-error': '' }, parentElement: modal });
  const password = memoryEl({
    id: 'consoleLoginPassword',
    name: 'password',
    type: 'password',
    parentElement: modal
  });
  const toggle = memoryEl({
    type: 'button',
    textContent: '顯示',
    attrs: { 'data-console-login-toggle': '' },
    parentElement: modal
  });
  const submit = memoryEl({
    type: 'submit',
    className: 'btn btn-primary btn-submit',
    textContent: '登入',
    parentElement: modal
  });
  const form = memoryEl({
    attrs: { 'data-console-login-form': '', action: '/login', method: 'POST' },
    children: [password, toggle, submit],
    parentElement: modal
  });
  submit.parentElement = form;
  password.parentElement = form;
  toggle.parentElement = form;
  modal.children = [backdrop, closeBtn, error, form];
  const body = {
    classList: {
      added: [],
      removed: [],
      add(c) { this.added.push(c); this.removed = this.removed.filter((x) => x !== c); },
      remove(c) { this.removed.push(c); this.added = this.added.filter((x) => x !== c); },
      contains(c) { return this.added.includes(c); }
    }
  };
  const byId = {
    consoleLoginModal: modal,
    consoleLoginPassword: password
  };
  const doc = {
    body,
    getElementById(id) { return byId[id] || null; },
    querySelector(sel) {
      return collect(modal).find((node) => matches(node, sel)) || null;
    },
    listeners: {},
    addEventListener(type, fn, opts) {
      (this.listeners[type] ||= []).push({ fn, opts });
    },
    removeEventListener(type, fn) {
      this.listeners[type] = (this.listeners[type] || []).filter((row) => row.fn !== fn);
    }
  };
  const loginLink = memoryEl({
    attrs: { href: '/login?next=%2Fconsole%23devices', 'data-guest-only': '' },
    className: 'console-auth-link',
    textContent: '登入'
  });
  return { modal, backdrop, closeBtn, error, password, toggle, submit, form, body, doc, loginLink };
}

const {
  isLoginModalOpen,
  openLoginModal,
  closeLoginModal,
  setLoginModalError,
  toggleLoginPasswordVisibility,
  isConsoleLoginTrigger,
  loginErrorMessage,
  submitConsoleLogin,
  wireConsoleLoginModal
} = await loadPublicModule('console-login-modal.js');

test('open/close 登入彈窗並可被 Esc、×、遮罩關閉', () => {
  const { modal, backdrop, closeBtn, password, error, body, doc, loginLink } = mockModalDom();
  const win = { document: doc, addEventListener() {}, removeEventListener() {} };
  assert.equal(isLoginModalOpen(doc), false);
  assert.equal(openLoginModal(win, doc), true);
  assert.equal(isLoginModalOpen(doc), true);
  assert.equal(modal.hidden, false);
  assert.equal(password.focused, true);
  assert.equal(body.classList.contains('console-login-open'), true);

  setLoginModalError(doc, '密碼錯誤');
  assert.equal(error.hidden, false);
  assert.equal(error.textContent, '密碼錯誤');

  closeLoginModal(win, doc);
  assert.equal(isLoginModalOpen(doc), false);
  assert.equal(modal.hidden, true);
  assert.equal(error.hidden, true);
  assert.equal(error.textContent, '');
  assert.equal(body.classList.contains('console-login-open'), false);

  const wired = wireConsoleLoginModal(win, doc);
  let prevented = false;
  wired.onClick({
    target: loginLink,
    preventDefault() { prevented = true; }
  });
  assert.equal(prevented, true);
  assert.equal(isLoginModalOpen(doc), true);

  wired.onClick({
    target: closeBtn,
    preventDefault() {}
  });
  assert.equal(isLoginModalOpen(doc), false);

  openLoginModal(win, doc);
  wired.onClick({
    target: backdrop,
    preventDefault() {}
  });
  assert.equal(isLoginModalOpen(doc), false);

  openLoginModal(win, doc);
  let stopped = false;
  wired.onKey({
    key: 'Escape',
    preventDefault() {},
    stopPropagation() { stopped = true; },
    stopImmediatePropagation() { stopped = true; }
  });
  assert.equal(stopped, true);
  assert.equal(isLoginModalOpen(doc), false);
});

test('isConsoleLoginTrigger 只認頂欄登入連結', () => {
  const link = memoryEl({
    attrs: { href: '/login?next=%2Fconsole%23devices', 'data-guest-only': '' }
  });
  assert.equal(isConsoleLoginTrigger(link), link);
  const other = memoryEl({ attrs: { href: '/console' } });
  assert.equal(isConsoleLoginTrigger(other), null);
});

test('顯示/隱藏密碼切換', () => {
  const { password, toggle, doc } = mockModalDom();
  assert.equal(password.type, 'password');
  toggleLoginPasswordVisibility(doc);
  assert.equal(password.type, 'text');
  assert.equal(toggle.textContent, '隱藏');
  toggleLoginPasswordVisibility(doc);
  assert.equal(password.type, 'password');
  assert.equal(toggle.textContent, '顯示');
});

test('loginErrorMessage 使用伺服器回傳文字', () => {
  assert.equal(loginErrorMessage({ message: '[警告] 密碼錯誤' }), '[警告] 密碼錯誤');
  assert.equal(loginErrorMessage({}, '後備'), '後備');
});

test('submitConsoleLogin 成功會套用 session、關彈窗並 refreshAuth', { concurrency: false }, async () => {
  const { password, error, doc, body } = mockModalDom();
  password.value = 'secret';
  let refreshed = 0;
  const calls = [];
  const win = {
    document: doc,
    sessionStorage: {
      data: new Map(),
      getItem(k) { return this.data.has(k) ? this.data.get(k) : null; },
      setItem(k, v) { this.data.set(String(k), String(v)); },
      removeItem(k) { this.data.delete(k); }
    },
    PUNCHCLOCK_CSRF: '',
    PUNCHCLOCK_AUTHENTICATED: false,
    PunchclockConsoleChrome: { refreshAuth() { refreshed += 1; } },
    fetch(url, init) {
      calls.push({ url, init });
      return Promise.resolve({
        ok: true,
        status: 200,
        json: async () => ({ success: true, csrfToken: 'csrf-ok' })
      });
    }
  };
  const result = await submitConsoleLogin(win, doc, 'secret');
  assert.equal(result.ok, true);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, '/login');
  assert.equal(calls[0].init.headers.Accept, 'application/json');
  assert.equal(calls[0].init.body, 'password=secret');
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, true);
  assert.equal(win.PUNCHCLOCK_CSRF, 'csrf-ok');
  assert.equal(refreshed, 1);
  assert.equal(isLoginModalOpen(doc), false);
  assert.equal(error.hidden, true);
  assert.deepEqual(body.classList.added.filter((c) => c === 'is-authenticated'), ['is-authenticated']);
});

test('submitConsoleLogin 失敗時把錯誤顯示在彈窗內且不離開頁面', { concurrency: false }, async () => {
  const { password, error, submit, doc } = mockModalDom();
  password.value = 'wrong';
  let refreshed = 0;
  const win = {
    document: doc,
    location: { href: '/console.html#devices' },
    PUNCHCLOCK_AUTHENTICATED: false,
    PunchclockConsoleChrome: { refreshAuth() { refreshed += 1; } },
    fetch() {
      return Promise.resolve({
        ok: false,
        status: 401,
        json: async () => ({ success: false, message: '[警告] 密碼錯誤' })
      });
    }
  };
  openLoginModal(win, doc);
  const result = await submitConsoleLogin(win, doc, 'wrong');
  assert.equal(result.ok, false);
  assert.equal(error.hidden, false);
  assert.equal(error.textContent, '[警告] 密碼錯誤');
  assert.equal(isLoginModalOpen(doc), true);
  assert.equal(refreshed, 0);
  assert.equal(win.PUNCHCLOCK_AUTHENTICATED, false);
  assert.equal(win.location.href, '/console.html#devices');
  assert.equal(submit.disabled, false);
  assert.equal(password.disabled, false);
});
