import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const {
  authorHandle,
  authorEmail,
  authorMailto,
  AUTHOR_COPY,
  mountAuthorCard
} = await loadPublicModule('pixel-aquarium-author.js');

const EMAIL = ['p47', '747', '56'].join('') + String.fromCharCode(64) + ['gma', 'il.', 'com'].join('');

function walkFiles(root, out = []) {
  for (const name of readdirSync(root)) {
    const path = join(root, name);
    const st = statSync(path);
    if (st.isDirectory()) walkFiles(path, out);
    else if (/\.(html|js|css|svg|txt|xml|json|md)$/i.test(name)) out.push(path);
  }
  return out;
}

function mockNode(tag, attrs = {}) {
  const node = {
    tagName: String(tag).toUpperCase(),
    className: attrs.className || '',
    hidden: !!attrs.hidden,
    id: attrs.id || '',
    textContent: attrs.text || attrs.textContent || '',
    innerHTML: attrs.html || '',
    children: [],
    style: {},
    attrs: { ...attrs },
    listeners: {},
    parent: null,
    parentNode: null,
    focused: false,
    setAttribute(k, v) {
      this.attrs[k] = String(v);
      if (k === 'hidden') this.hidden = true;
      if (k === 'class') this.className = String(v);
      if (k === 'id') this.id = String(v);
    },
    getAttribute(k) {
      if (k === 'class') return this.className || null;
      if (k === 'id') return this.id || null;
      if (k === 'hidden') return this.hidden ? '' : (Object.prototype.hasOwnProperty.call(this.attrs, 'hidden') ? this.attrs.hidden : null);
      return Object.prototype.hasOwnProperty.call(this.attrs, k) ? this.attrs[k] : null;
    },
    hasAttribute(k) {
      if (k === 'hidden') return !!this.hidden || Object.prototype.hasOwnProperty.call(this.attrs, 'hidden');
      return Object.prototype.hasOwnProperty.call(this.attrs, k) || (k === 'class' && !!this.className) || (k === 'id' && !!this.id);
    },
    removeAttribute(k) {
      delete this.attrs[k];
      if (k === 'hidden') this.hidden = false;
    },
    appendChild(child) {
      child.parent = this;
      child.parentNode = this;
      this.children.push(child);
      if (child.textContent && !this._textLocked) {
        /* keep own textContent; children hold theirs */
      }
      return child;
    },
    removeChild(child) {
      this.children = this.children.filter((c) => c !== child);
      if (child.parent === this) child.parent = null;
      if (child.parentNode === this) child.parentNode = null;
      return child;
    },
    remove() {
      if (this.parent && typeof this.parent.removeChild === 'function') this.parent.removeChild(this);
    },
    addEventListener(type, fn, opts) {
      (this.listeners[type] ||= []).push({ fn, opts });
    },
    removeEventListener(type, fn) {
      this.listeners[type] = (this.listeners[type] || []).filter((x) => x.fn !== fn);
    },
    dispatch(type, ev = {}) {
      const event = { type, target: ev.target || this, currentTarget: this, preventDefault() {}, stopPropagation() {}, ...ev };
      for (const x of this.listeners[type] || []) x.fn(event);
    },
    click() {
      this.dispatch('click', { target: this });
    },
    focus() {
      this.focused = true;
      if (this._doc) this._doc.activeElement = this;
    },
    querySelector(sel) {
      return queryAll(this, sel)[0] || null;
    },
    querySelectorAll(sel) {
      return queryAll(this, sel);
    }
  };
  if (attrs.hidden) {
    node.hidden = true;
    node.attrs.hidden = '';
  }
  return node;
}

function matches(node, sel) {
  if (sel.startsWith('.')) return (' ' + (node.className || '') + ' ').includes(' ' + sel.slice(1) + ' ');
  if (sel.startsWith('#')) return node.id === sel.slice(1);
  if (sel.startsWith('[') && sel.endsWith(']')) {
    const body = sel.slice(1, -1);
    const eq = body.indexOf('=');
    if (eq === -1) {
      const v = node.getAttribute(body);
      return v != null || Object.prototype.hasOwnProperty.call(node.attrs, body);
    }
    const key = body.slice(0, eq);
    const val = body.slice(eq + 1).replace(/^["']|["']$/g, '');
    return node.getAttribute(key) === val;
  }
  return node.tagName === sel.toUpperCase();
}

function queryAll(root, sel) {
  const out = [];
  const walk = (n) => {
    if (matches(n, sel)) out.push(n);
    for (const c of n.children || []) walk(c);
  };
  for (const c of root.children || []) walk(c);
  return out;
}

function mockDoc() {
  const body = mockNode('body');
  const doc = {
    body,
    activeElement: null,
    createElement(tag) {
      const n = mockNode(tag);
      n._doc = doc;
      return n;
    },
    querySelector(sel) {
      if (sel === 'body') return body;
      return body.querySelector(sel);
    }
  };
  body._doc = doc;
  body.appendChild = function (child) {
    child.parent = body;
    child.parentNode = body;
    body.children.push(child);
    return child;
  };
  return { doc, body, win: { listeners: {}, addEventListener(type, fn, opts) { (this.listeners[type] ||= []).push({ fn, opts }); }, removeEventListener(type, fn) { this.listeners[type] = (this.listeners[type] || []).filter((x) => x.fn !== fn); }, dispatch(type, ev) { for (const x of this.listeners[type] || []) x.fn(ev); } } };
}

function textTree(node) {
  const bits = [node.textContent || ''];
  for (const c of node.children || []) bits.push(textTree(c));
  return bits.join(' ');
}

test('信箱由分段函式組成，public 原始碼沒有完整字串', () => {
  assert.equal(authorHandle(), 'p4774756');
  assert.equal(authorEmail(), EMAIL);
  assert.equal(authorMailto(), 'mailto:' + EMAIL);
  assert.equal(AUTHOR_COPY.title, '關於這缸魚的主人');
  assert.equal(AUTHOR_COPY.paragraphs.length, 4);
  assert.match(AUTHOR_COPY.paragraphs[0], /東海資工/);
  assert.match(AUTHOR_COPY.paragraphs[3], /PunchClock 是我生活的快照/);
  const files = walkFiles(publicRoot);
  assert.ok(files.length > 10);
  for (const path of files) {
    const src = readFileSync(path, 'utf8');
    assert.equal(src.includes(EMAIL), false, path + ' 不該出現完整信箱');
    assert.doesNotMatch(src, /謝沛蒼/);
    assert.doesNotMatch(src, /新光人壽|威僑|弘真|連星|名威/);
  }
});

test('首頁靜態 HTML 不含小卡與信箱；boot 與樣式有接上', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.doesNotMatch(html, /aq-author/);
  assert.doesNotMatch(html, /關於這缸魚的主人/);
  assert.equal(html.includes(EMAIL), false);
  const boot = readFileSync(join(publicRoot, 'js/pixel-aquarium.js'), 'utf8');
  assert.match(boot, /pixel-aquarium-author\.js/);
  assert.match(boot, /mountAuthorCard/);
  assert.match(boot, /treasure_chest/);
  assert.match(boot, /author\.open/);
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  assert.match(css, /\.aq-author\s*\{/);
  assert.match(css, /\.aq-author-card\s*\{/);
  assert.match(css, /z-index:\s*25/);
  assert.match(css, /overflow-y:\s*auto/);
  assert.match(css, /@media \(max-width:\s*430px\)/);
  assert.doesNotMatch(css, /overflow:\s*(auto|scroll)/);
});

test('掛上後預設關閉，open／關閉鈕／背景／Escape 可開關，不自動彈出', () => {
  const { doc, body, win } = mockDoc();
  const ui = mountAuthorCard({ doc, win });
  assert.ok(ui);
  assert.equal(ui.isOpen(), false);
  const root = ui.getRoot();
  assert.equal(root.hidden, true);
  assert.equal(body.children.includes(root), true);
  const blob = textTree(root);
  assert.match(blob, /關於這缸魚的主人/);
  assert.match(blob, /p4774756/);
  assert.match(blob, /東海資工/);
  assert.ok(blob.includes(EMAIL), '開啟前信箱已由 JS 組進按鈕文字，但不在靜態 HTML');

  ui.open();
  assert.equal(ui.isOpen(), true);
  assert.equal(root.hidden, false);
  assert.equal(root.getAttribute('aria-hidden'), 'false');
  const close = root.querySelector('[data-aquarium-author-close]');
  assert.ok(close);
  assert.equal(close.focused, true);

  close.click();
  assert.equal(ui.isOpen(), false);
  assert.equal(root.hidden, true);

  ui.open();
  root.querySelector('[data-aquarium-author-backdrop]').click();
  assert.equal(ui.isOpen(), false);

  ui.open();
  win.dispatch('keydown', { key: 'Escape', preventDefault() {}, stopPropagation() {} });
  assert.equal(ui.isOpen(), false);

  ui.destroy();
  assert.equal(body.children.includes(root), false);
});

test('點信箱才組成 mailto，並交給 openMail', () => {
  const { doc, win } = mockDoc();
  const sent = [];
  const ui = mountAuthorCard({ doc, win, openMail: (href) => sent.push(href) });
  const mail = ui.getRoot().querySelector('[data-aquarium-author-mail]');
  assert.ok(mail);
  assert.equal(mail.getAttribute('href'), null);
  mail.click();
  assert.deepEqual(sent, ['mailto:' + EMAIL]);
  ui.destroy();
});
