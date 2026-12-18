import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  CLOSE_OVERLAY_TYPE,
  isEmbeddedWindow,
  closeOverlayMessage,
  isCloseOverlayMessage,
  postCloseOverlay,
  embeddedLogoutTarget,
  withEmbedNext,
  rewriteLoginHref,
  rewriteLoginLinksForEmbed,
  wireEmbedClose,
  isDownloadBackdropClick
} = await loadPublicModule('embed-close.js');

test('isEmbeddedWindow 認得 ?embed=1 與 parent !== self', () => {
  assert.equal(isEmbeddedWindow({ location: { search: '' } }), false);
  assert.equal(isEmbeddedWindow({ location: { search: '?foo=1' } }), false);
  assert.equal(isEmbeddedWindow({ location: { search: '?embed=1' } }), true);
  assert.equal(isEmbeddedWindow({ location: { search: '?tab=1&embed=1' } }), true);
  assert.equal(isEmbeddedWindow({ location: { search: '?embed=1&open=tasks' } }), true);
  assert.equal(isEmbeddedWindow({ location: { search: '?embed=10' } }), false);
  const parent = {};
  const child = { parent, location: { search: '' } };
  assert.equal(isEmbeddedWindow(child), true);
  const top = { location: { search: '' } };
  top.parent = top;
  assert.equal(isEmbeddedWindow(top), false);
});

test('isCloseOverlayMessage 只接受同源且 type 正確的訊息', () => {
  const origin = 'https://example.test';
  assert.equal(isCloseOverlayMessage({ origin, data: closeOverlayMessage() }, origin), true);
  assert.equal(isCloseOverlayMessage({ origin: 'https://evil.test', data: closeOverlayMessage() }, origin), false);
  assert.equal(isCloseOverlayMessage({ origin, data: { type: 'other' } }, origin), false);
  assert.equal(isCloseOverlayMessage({ origin, data: CLOSE_OVERLAY_TYPE }, origin), false);
  assert.equal(isCloseOverlayMessage({ origin, data: null }, origin), false);
  assert.equal(isCloseOverlayMessage(null, origin), false);
  assert.equal(closeOverlayMessage().type, 'punchclock:close-overlay');
});

test('postCloseOverlay 對父層送出同源 close 訊息', () => {
  const posted = [];
  const parent = {
    postMessage(data, target) { posted.push({ data, target }); }
  };
  const win = {
    parent,
    location: { origin: 'https://office.test', search: '?embed=1' }
  };
  assert.equal(postCloseOverlay(win), true);
  assert.equal(posted.length, 1);
  assert.equal(posted[0].data.type, 'punchclock:close-overlay');
  assert.equal(posted[0].target, 'https://office.test');

  const top = { location: { origin: 'https://office.test' } };
  top.parent = top;
  assert.equal(postCloseOverlay(top), false);
});

test('withEmbedNext 與 rewriteLoginHref 保留 hash 並帶上 embed=1', () => {
  assert.equal(withEmbedNext('/console#devices'), '/console.html?embed=1#devices');
  assert.equal(withEmbedNext('/console.html#devices'), '/console.html?embed=1#devices');
  assert.equal(withEmbedNext('/console?open=tasks'), '/console.html?embed=1&open=tasks');
  assert.equal(withEmbedNext('/console.html?embed=1#devices'), '/console.html?embed=1#devices');
  assert.equal(withEmbedNext('/'), '/console.html?embed=1');
  assert.equal(withEmbedNext(''), '/console.html?embed=1');
  assert.equal(
    rewriteLoginHref('/login?next=%2Fconsole%23devices'),
    '/login?next=' + encodeURIComponent('/console.html?embed=1#devices')
  );
  assert.equal(
    rewriteLoginHref('/login?next=%2Fconsole'),
    '/login?next=' + encodeURIComponent('/console.html?embed=1')
  );
  assert.equal(
    rewriteLoginHref('/login'),
    '/login?next=' + encodeURIComponent('/console.html?embed=1')
  );
  assert.equal(embeddedLogoutTarget(), '/console.html?embed=1');
});

test('rewriteLoginLinksForEmbed 改寫登入連結與 hidden next', () => {
  const hrefs = [];
  const link = {
    getAttribute() { return '/login?next=%2Fconsole'; },
    setAttribute(name, value) { hrefs.push({ name, value }); }
  };
  const values = [];
  const input = {
    getAttribute(name) { return name === 'value' ? '/console#devices' : 'next'; },
    value: '/console#devices',
    setAttribute(name, value) { values.push({ name, value }); }
  };
  const doc = {
    querySelectorAll(sel) {
      if (String(sel).includes('a[href')) return [link];
      if (String(sel).includes('input')) return [input];
      return [];
    }
  };
  const win = { parent: {}, location: { search: '?embed=1' } };
  rewriteLoginLinksForEmbed(doc, win);
  assert.equal(hrefs[0].value, '/login?next=' + encodeURIComponent('/console.html?embed=1'));
  assert.equal(values[0].value, '/console.html?embed=1#devices');
});

test('wireEmbedClose 在內嵌時攔截 × 與 Esc 並 postMessage', () => {
  const posted = [];
  const parent = { postMessage(data, target) { posted.push({ data, target }); } };
  const listeners = { click: [], keydown: [] };
  const closeLink = {
    closest(sel) {
      return String(sel).includes('maple-close-x') ? closeLink : null;
    }
  };
  const doc = {
    readyState: 'complete',
    documentElement: { classList: { add() {} } },
    body: { classList: { add() {} } },
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener(type, fn) {
      if (listeners[type]) listeners[type] = listeners[type].filter((f) => f !== fn);
    },
    querySelectorAll() { return []; }
  };
  const win = {
    parent,
    location: { origin: 'https://office.test', search: '?embed=1' },
    document: doc,
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener(type, fn) {
      if (listeners[type]) listeners[type] = listeners[type].filter((f) => f !== fn);
    }
  };
  const wired = wireEmbedClose({ win, doc });
  assert.ok(wired && !wired.already);
  let prevented = false;
  listeners.click[0]({
    target: closeLink,
    preventDefault() { prevented = true; }
  });
  assert.equal(prevented, true);
  assert.equal(posted.length, 1);
  assert.equal(posted[0].data.type, 'punchclock:close-overlay');

  listeners.keydown[0]({
    key: 'Escape',
    preventDefault() {}
  });
  assert.equal(posted.length, 2);
  wired.destroy();
});

test('未內嵌時 × 不會 preventDefault 或 postMessage', () => {
  const posted = [];
  const listeners = { click: [], keydown: [] };
  const closeLink = { closest(sel) { return String(sel).includes('maple-close-x') ? closeLink : null; } };
  const doc = {
    readyState: 'complete',
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {},
    querySelectorAll() { return []; }
  };
  const win = {
    location: { origin: 'https://office.test', search: '' },
    document: doc,
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {}
  };
  win.parent = win;
  wireEmbedClose({ win, doc });
  let prevented = false;
  listeners.click[0]({
    target: closeLink,
    preventDefault() { prevented = true; }
  });
  assert.equal(prevented, false);
  assert.equal(posted.length, 0);
});

test('登入彈窗開著時 Esc 不關閉浮層', () => {
  const posted = [];
  const parent = { postMessage(data, target) { posted.push({ data, target }); } };
  const listeners = { click: [], keydown: [] };
  const modal = { hidden: false, hasAttribute(name) { return name === 'hidden' ? false : false; } };
  const doc = {
    readyState: 'complete',
    documentElement: { classList: { add() {} } },
    body: { classList: { add() {} } },
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {},
    querySelectorAll() { return []; },
    getElementById(id) { return id === 'consoleLoginModal' ? modal : null; }
  };
  const win = {
    parent,
    location: { origin: 'https://office.test', search: '?embed=1' },
    document: doc,
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {}
  };
  wireEmbedClose({ win, doc });
  listeners.keydown[0]({
    key: 'Escape',
    preventDefault() {}
  });
  assert.equal(posted.length, 0);
  modal.hidden = true;
  listeners.keydown[0]({
    key: 'Escape',
    preventDefault() {}
  });
  assert.equal(posted.length, 1);
});

test('isDownloadBackdropClick：下載頁內嵌時，卡片以外的點擊算點背景（#1290）', () => {
  const page = { body: { classList: { contains: (c) => c === 'download-page' } } };
  const other = { body: { classList: { contains: () => false } } };
  const inCard = { closest: (sel) => (sel === '.download-root' ? {} : null) };
  const outside = { closest: () => null };
  assert.equal(isDownloadBackdropClick(page, outside), true);
  assert.equal(isDownloadBackdropClick(page, inCard), false);
  assert.equal(isDownloadBackdropClick(other, outside), false);
  assert.equal(isDownloadBackdropClick({}, outside), false);
});

test('#1964 內嵌時 ← 也關閉浮層，但在輸入框打字時不關', () => {
  const posted = [];
  const parent = { postMessage(data, target) { posted.push({ data, target }); } };
  const listeners = { click: [], keydown: [] };
  const doc = {
    readyState: 'complete',
    documentElement: { classList: { add() {} } },
    body: { classList: { add() {}, contains() { return false; } } },
    activeElement: null,
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {},
    querySelectorAll() { return []; }
  };
  const win = {
    parent,
    location: { origin: 'https://office.test', search: '?embed=1' },
    document: doc,
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {}
  };
  wireEmbedClose({ win, doc });
  const key = listeners.keydown[0];
  key({ key: 'ArrowLeft', target: { tagName: 'INPUT' }, preventDefault() {} });
  assert.equal(posted.length, 0, '輸入框中按 ← 不關閉');
  doc.activeElement = { tagName: 'TEXTAREA' };
  key({ key: 'ArrowLeft', target: { tagName: 'BODY' }, preventDefault() {} });
  assert.equal(posted.length, 0, '焦點在文字區時 ← 不關閉');
  doc.activeElement = null;
  key({ key: 'ArrowLeft', target: { tagName: 'DIV', isContentEditable: true }, preventDefault() {} });
  assert.equal(posted.length, 0);
  key({ key: 'ArrowLeft', target: { tagName: 'BODY' }, preventDefault() {} });
  assert.equal(posted.length, 1, '← 關閉內嵌浮層');
  key({ key: 'Escape', target: { tagName: 'BODY' }, preventDefault() {} });
  assert.equal(posted.length, 2);
});

test('#1964 未內嵌時 ← 不送出關閉訊息', () => {
  const listeners = { click: [], keydown: [] };
  const doc = {
    readyState: 'complete',
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {},
    querySelectorAll() { return []; }
  };
  const win = {
    location: { origin: 'https://office.test', search: '' },
    document: doc,
    addEventListener(type, fn) { if (listeners[type]) listeners[type].push(fn); },
    removeEventListener() {}
  };
  win.parent = win;
  const wired = wireEmbedClose({ win, doc });
  let prevented = false;
  listeners.keydown[0]({ key: 'ArrowLeft', target: { tagName: 'BODY' }, preventDefault() { prevented = true; } });
  assert.equal(prevented, false);
  if (wired && wired.destroy) wired.destroy();
});
