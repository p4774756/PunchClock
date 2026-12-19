import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const M = await loadPublicModule('private-gallery-panel.js');
const publicDir = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'main', 'resources', 'public');
const read = (p) => readFileSync(join(publicDir, p), 'utf8');

test('主控台有 admin 專用「私人圖庫」分頁，緊接在「圖庫」後面', () => {
  const html = read('console.html');
  const gallery = html.indexOf('data-tab="gallery" data-auth-only data-admin-only>圖庫</button>');
  const priv = html.indexOf('data-tab="private-gallery" data-auth-only data-admin-only>私人圖庫</button>');
  const accounts = html.indexOf('data-tab="accounts"');
  assert.ok(gallery >= 0 && priv > gallery && accounts > priv);
  assert.ok(html.includes('id="panel-private-gallery" data-label="私人圖庫"'));
  assert.ok(html.includes('僅限站長（admin）登入可見，不會同步到 SysHelper 或公開給其他帳號。'));
  const panel = html.slice(html.indexOf('id="panel-private-gallery"'), html.indexOf('id="panel-accounts"'));
  assert.doesNotMatch(panel, /首頁插圖/);
  assert.match(panel, /<input[^>]*multiple[^>]*data-private-gallery-file/);
  assert.ok(read('index.html').includes('<b>[1-5]</b> 分頁'));
});

test('分頁路由與啟動程式認得 #private-gallery', async () => {
  await loadPublicModule('dash-tab.js');
  const api = globalThis.PunchclockDashTab;
  assert.equal(api.resolveInitialDashTab('', '#private-gallery'), 'private-gallery');
  assert.equal(api.isAuthOnlyDashTab('private-gallery'), true);
  assert.equal(api.buildConsoleLoginNextPath('#private-gallery'), '/console#private-gallery');
  const boot = read('js/console-boot.js');
  assert.ok(boot.includes("createPrivateGalleryController"));
  assert.ok(boot.includes("tab === 'private-gallery'"));
  assert.match(read('js/dashboard.js'), /ADMIN_ONLY_ZONES = \{[^}]*'private-gallery': true/);
});

test('排序、前綴名稱、燈箱循環', () => {
  assert.deepEqual(M.moveId(['a', 'b', 'c'], 'b', -1), ['b', 'a', 'c']);
  assert.deepEqual(M.moveId(['a', 'b', 'c'], 'a', -1), ['a', 'b', 'c']);
  assert.equal(M.titleForUpload('旅遊', 1, 3), '旅遊 2');
  assert.equal(M.titleForUpload('', 1, 3), '');
  assert.equal(M.stepIndex(0, -1, 3), 2);
  assert.equal(M.stepIndex(2, 1, 3), 0);
  assert.equal(M.stepIndex(0, 1, 0), -1);
});

class El {
  constructor(tag) {
    this.tagName = tag; this.children = []; this.attrs = {}; this.listeners = {};
    this.className = ''; this._text = ''; this.hidden = false; this.disabled = false; this.value = ''; this.dataset = {};
    const self = this;
    this.classList = { toggle(c, on) { const s = new Set(self.className.split(/\s+/).filter(Boolean)); if (on) s.add(c); else s.delete(c); self.className = [...s].join(' '); }, contains(c) { return self.className.split(/\s+/).includes(c); } };
  }
  set textContent(v) { this._text = String(v); this.children = []; }
  get textContent() { return this._text + this.children.map((c) => c.textContent).join(''); }
  setAttribute(k, v) { this.attrs[k] = String(v); }
  getAttribute(k) { return this.attrs[k]; }
  removeAttribute(k) { delete this.attrs[k]; if (k === 'src') this.src = undefined; }
  addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); }
  async dispatch(type, ev = {}) { for (const fn of this.listeners[type] || []) await fn({ preventDefault() {}, target: this, ...ev }); }
  appendChild(c) { this.children.push(c); return c; }
  append(...cs) { cs.forEach((c) => this.children.push(c)); }
  all() { return this.children.flatMap((c) => [c, ...c.all()]); }
  matches(sel) {
    let m = sel.match(/^\[([\w-]+)\]$/);
    if (m) return m[1] in this.attrs;
    m = sel.match(/^\.([\w-]+)$/);
    if (m) return this.className.split(/\s+/).includes(m[1]);
    return false;
  }
  querySelector(sel) { return this.all().find((c) => c.matches(sel)) || null; }
  focus() {}
}

function build() {
  const root = new El('section');
  root.setAttribute('data-private-gallery', '');
  const form = new El('form'); form.setAttribute('data-private-gallery-form', '');
  const file = new El('input'); file.setAttribute('data-private-gallery-file', ''); file.files = [];
  form.reset = () => { file.files = []; };
  const title = new El('input'); title.setAttribute('data-private-gallery-title', '');
  const btn = new El('button'); btn.attrs.type = 'submit';
  form.append(file, title, btn);
  form.querySelector = (sel) => (sel === 'button[type="submit"]' ? btn : null);
  const picked = new El('div'); picked.setAttribute('data-private-gallery-picked', '');
  const status = new El('p'); status.setAttribute('data-private-gallery-status', '');
  const list = new El('div'); list.setAttribute('data-private-gallery-list', '');
  root.append(form, picked, status, list);
  const body = new El('body');
  const docListeners = {};
  const doc = {
    body,
    querySelector: (sel) => (sel === '[data-private-gallery]' ? root : root.querySelector(sel)),
    createElement: (tag) => new El(tag),
    addEventListener: (type, fn) => { (docListeners[type] ||= []).push(fn); }
  };
  const key = async (k) => { for (const fn of docListeners.keydown || []) await fn({ key: k, preventDefault() {}, stopPropagation() {} }); };
  return { root, form, file, title, status, list, body, doc, key };
}

const API = '/api/admin/private-gallery';

test('清單、燈箱 Esc／點外面關閉與前後切換、刪除確認', async () => {
  const dom = build();
  const items = [
    { id: 'a', title: '甲', url: API + '/a/image', thumbUrl: API + '/a/thumb', width: 10, height: 20, size: 2048 },
    { id: 'b', title: '乙', url: API + '/b/image', thumbUrl: API + '/b/thumb', width: 30, height: 40, size: 4096 }
  ];
  const calls = [];
  const win = {
    fetch: async (url, init = {}) => { calls.push([init.method || 'GET', url]); return { ok: true, status: 200, json: async () => ({ success: true, items: items.slice() }) }; },
    confirm: () => false
  };
  const ctl = M.createPrivateGalleryController({ document: dom.doc, window: win });
  await ctl.refresh();
  assert.deepEqual(calls[0], ['GET', API]);
  const cards = dom.list.all().filter((c) => c.className === 'gallery-card private-gallery-card');
  assert.equal(cards.length, 2);
  assert.ok(dom.list.textContent.includes('10×20 · 2 KB'));
  const opens = dom.list.all().filter((c) => c.className === 'private-gallery-open');
  await opens[0].dispatch('click');
  const box = dom.body.querySelector('[data-private-lightbox]');
  assert.ok(box && box.hidden === false);
  assert.equal(box.querySelector('.private-lightbox-img').src, API + '/a/image');
  await dom.key('ArrowRight');
  assert.equal(box.querySelector('.private-lightbox-img').src, API + '/b/image');
  await dom.key('ArrowRight');
  assert.equal(box.querySelector('.private-lightbox-img').src, API + '/a/image');
  await dom.key('Escape');
  assert.equal(box.hidden, true);
  await opens[1].dispatch('click');
  assert.equal(box.hidden, false);
  await box.dispatch('click', { target: box });
  assert.equal(box.hidden, true);
  const del = dom.list.all().find((c) => c.className.includes('gallery-delete'));
  await del.dispatch('click');
  assert.equal(calls.filter((c) => c[0] === 'DELETE').length, 0, '取消確認就不刪');
});
