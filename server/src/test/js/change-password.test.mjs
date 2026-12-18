import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const mod = await loadPublicModule('change-password.js');
const here = dirname(fileURLToPath(import.meta.url));
const pub = join(here, '..', '..', 'main', 'resources', 'public');
const consoleHtml = readFileSync(join(pub, 'console.html'), 'utf8');
const css = readFileSync(join(pub, 'css', 'bbs-console.css'), 'utf8');
const boot = readFileSync(join(pub, 'js', 'console-boot.js'), 'utf8');

// ---------- 迷你 DOM ----------
function classes() {
  const set = new Set();
  return {
    add: (c) => set.add(c),
    remove: (c) => set.delete(c),
    contains: (c) => set.has(c)
  };
}

function el(attrs = {}, extra = {}) {
  const a = { ...attrs };
  const node = {
    attrs: a,
    hidden: 'hidden' in a,
    value: '',
    disabled: false,
    textContent: '',
    focused: false,
    children: {},
    hasAttribute: (n) => Object.prototype.hasOwnProperty.call(a, n),
    getAttribute: (n) => (n in a ? a[n] : null),
    setAttribute: (n, v) => { a[n] = String(v); if (n === 'hidden') node.hidden = true; },
    removeAttribute: (n) => { delete a[n]; if (n === 'hidden') node.hidden = false; },
    focus() { node.focused = true; },
    querySelector(sel) { return node.children[sel] || null; },
    closest(sel) { return node.__match && node.__match.includes(sel) ? node : null; },
    ...extra
  };
  return node;
}

function setup() {
  const current = el({}, { value: '' });
  const next = el();
  const confirm = el();
  const submit = el({ type: 'submit' });
  const error = el({}, { hidden: true });
  const success = el({}, { hidden: true });
  const modal = el({ role: 'dialog' }, { hidden: true });
  modal.children = {
    '[data-change-password-current]': current,
    '[data-change-password-new]': next,
    '[data-change-password-confirm]': confirm,
    '[data-change-password-submit]': submit,
    '[data-change-password-error]': error,
    '[data-change-password-success]': success
  };
  const docListeners = {};
  const winListeners = { capture: [], bubble: [] };
  const timers = [];
  const doc = {
    body: { classList: classes() },
    getElementById: (id) => (id === 'changePasswordModal' ? modal : null),
    addEventListener: (type, fn) => { (docListeners[type] ||= []).push(fn); },
    defaultView: null
  };
  const win = {
    document: doc,
    PUNCHCLOCK_AUTHENTICATED: true,
    PUNCHCLOCK_IS_ADMIN: false,
    PUNCHCLOCK_CSRF: 'csrf-1',
    sessionStorage: null,
    calls: [],
    response: { ok: true, status: 200, body: { success: true, message: '密碼已更新' } },
    fetch: async (url, init) => {
      win.calls.push({ url, init });
      const r = win.response;
      return { ok: r.ok, status: r.status, json: async () => r.body };
    },
    addEventListener: (type, fn, capture) => { winListeners[capture ? 'capture' : 'bubble'].push({ type, fn }); },
    setTimeout: (fn) => { timers.push(fn); return timers.length; },
    clearTimeout: () => {}
  };
  doc.defaultView = win;
  return { doc, win, modal, current, next, confirm, submit, error, success, docListeners, winListeners, timers };
}

function fire(list, ev) {
  for (const fn of list || []) fn(ev);
}

function keyEvent(key) {
  return {
    key,
    defaultPrevented: false,
    stopped: false,
    preventDefault() { this.defaultPrevented = true; },
    stopPropagation() { this.stopped = true; },
    stopImmediatePropagation() { this.stopped = true; }
  };
}

const tick = () => new Promise((r) => setTimeout(r, 0));

// ---------- tests ----------

test('[改密碼] 只給登入中的一般帳號', () => {
  assert.equal(mod.canChangePassword({ PUNCHCLOCK_AUTHENTICATED: true, PUNCHCLOCK_IS_ADMIN: false }), true);
  assert.equal(mod.canChangePassword({ PUNCHCLOCK_AUTHENTICATED: true, PUNCHCLOCK_IS_ADMIN: true }), false);
  assert.equal(mod.canChangePassword({ PUNCHCLOCK_AUTHENTICATED: false, PUNCHCLOCK_IS_ADMIN: false }), false);
  assert.equal(mod.canChangePassword({}), false);
});

test('主控台 HTML／CSS：按鈕在右上角帳號旁、只有一般帳號顯示，彈窗三個密碼欄位', () => {
  const head = consoleHtml.slice(consoleHtml.indexOf('<div class="console-auth">'), consoleHtml.indexOf('console-close-x'));
  assert.match(head, /data-change-password[^>]*>改密碼<\/button>[\s\S]*href="\/logout"/);
  assert.match(head, /data-member-only/);
  assert.match(css, /\.console-auth \[data-member-only\] \{\s*display: none !important;/);
  assert.match(css, /\.is-member \.console-auth \[data-member-only\]/);
  assert.match(consoleHtml, /id="changePasswordModal"[^>]*aria-modal="true"[^>]*hidden/);
  assert.match(consoleHtml, /data-change-password-current[^>]*autocomplete="current-password"|autocomplete="current-password"[^>]*data-change-password-current/);
  assert.equal((consoleHtml.match(/autocomplete="new-password"[^>]*data-change-password-(new|confirm)/g) || []).length, 2);
  assert.ok(consoleHtml.includes('儲存新密碼'));
  assert.ok(consoleHtml.includes('data-change-password-cancel>取消<'));
  assert.ok(!consoleHtml.includes('打卡'));
  assert.ok(boot.includes('wireChangePassword'));
});

test('前端檢查：長度、兩次一致、不可與目前密碼相同', () => {
  assert.equal(mod.validateChangePassword('', 'abcdefgh', 'abcdefgh'), '請輸入目前密碼');
  assert.match(mod.validateChangePassword('old-pass', 'short', 'short'), /至少 8 個字/);
  assert.equal(mod.validateChangePassword('old-pass', 'new-password', 'new-passwore'), '兩次輸入的新密碼不一致');
  assert.equal(mod.validateChangePassword('same-pass', 'same-pass', 'same-pass'), '新密碼不能和目前密碼相同');
  assert.equal(mod.validateChangePassword('old-pass', 'new-password', 'new-password'), '');
});

test('開啟／關閉／取消：清空欄位、Esc 只關改密碼視窗', () => {
  const s = setup();
  mod.wireChangePassword({ win: s.win, doc: s.doc });
  const trigger = el({ 'data-change-password': '' });
  trigger.__match = ['[data-change-password]'];
  fire(s.docListeners.click, { target: trigger, preventDefault() {} });
  assert.equal(s.modal.hidden, false);
  assert.equal(s.current.focused, true);
  assert.ok(s.doc.body.classList.contains(mod.OPEN_CLASS));

  const esc = keyEvent('Escape');
  assert.equal(s.winListeners.capture.length, 1, 'Esc 用 capture 先攔');
  s.winListeners.capture[0].fn(esc);
  assert.equal(s.modal.hidden, true);
  assert.equal(esc.defaultPrevented, true);
  assert.equal(esc.stopped, true);

  // 關著時 Esc 不攔，交給底下的裝置管理
  const esc2 = keyEvent('Escape');
  s.winListeners.capture[0].fn(esc2);
  assert.equal(esc2.stopped, false);

  mod.openChangePassword(s.win, s.doc, trigger);
  const cancel = el({});
  cancel.__match = ['[data-change-password-cancel]'];
  fire(s.docListeners.click, { target: cancel, preventDefault() {} });
  assert.equal(s.modal.hidden, true);
  assert.equal(trigger.focused, true);
});

test('admin 點了也不開（按鈕本來就藏著）', () => {
  const s = setup();
  s.win.PUNCHCLOCK_IS_ADMIN = true;
  mod.wireChangePassword({ win: s.win, doc: s.doc });
  const trigger = el({});
  trigger.__match = ['[data-change-password]'];
  fire(s.docListeners.click, { target: trigger, preventDefault() {} });
  assert.equal(s.modal.hidden, true);
});

test('兩次新密碼不一致：不送 API，顯示錯誤', async () => {
  const s = setup();
  mod.openChangePassword(s.win, s.doc);
  s.current.value = 'old-password';
  s.next.value = 'new-password';
  s.confirm.value = 'new-passwore';
  const r = await mod.submitChangePassword(s.win, s.doc);
  assert.equal(r.ok, false);
  assert.equal(s.win.calls.length, 0);
  assert.equal(s.error.hidden, false);
  assert.equal(s.error.textContent, '兩次輸入的新密碼不一致');
});

test('送出成功：帶 CSRF 的 JSON POST，顯示密碼已更新後關閉', async () => {
  const s = setup();
  mod.openChangePassword(s.win, s.doc);
  s.current.value = 'old-password';
  s.next.value = 'new-password';
  s.confirm.value = 'new-password';
  const r = await mod.submitChangePassword(s.win, s.doc);
  assert.equal(r.ok, true);
  assert.equal(s.win.calls.length, 1);
  const call = s.win.calls[0];
  assert.equal(call.url, '/api/account/password');
  assert.equal(call.init.method, 'POST');
  assert.equal(call.init.headers['X-Csrf-Token'], 'csrf-1');
  assert.deepEqual(JSON.parse(call.init.body), { currentPassword: 'old-password', newPassword: 'new-password' });
  assert.equal(s.success.hidden, false);
  assert.equal(s.success.textContent, '密碼已更新');
  assert.equal(s.modal.hidden, false);
  assert.equal(s.timers.length, 1);
  s.timers[0]();
  assert.equal(s.modal.hidden, true);
});

test('伺服器回錯誤（目前密碼不正確）：顯示訊息、恢復可送出', async () => {
  const s = setup();
  s.win.response = { ok: false, status: 400, body: { success: false, message: '目前密碼不正確' } };
  mod.openChangePassword(s.win, s.doc);
  s.current.value = 'wrong-password';
  s.next.value = 'new-password';
  s.confirm.value = 'new-password';
  const r = await mod.submitChangePassword(s.win, s.doc);
  await tick();
  assert.equal(r.ok, false);
  assert.equal(s.error.textContent, '目前密碼不正確');
  assert.equal(s.error.hidden, false);
  assert.equal(s.submit.disabled, false);
  assert.equal(s.modal.hidden, false);
});
