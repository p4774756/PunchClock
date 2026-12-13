import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const M = await loadPublicModule('gallery-panel.js');
const publicDir = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'main', 'resources', 'public');

// ---- 極簡 DOM 替身：只支援圖庫面板用到的操作 ----
class El {
  constructor(tag) {
    this.tagName = tag;
    this.children = [];
    this.attrs = {};
    this.listeners = {};
    this.className = '';
    this._text = '';
    this.hidden = false;
    this.disabled = false;
    this.value = '';
    this.dataset = {};
    const self = this;
    this.classList = {
      toggle(c, on) {
        const set = new Set(self.className.split(/\s+/).filter(Boolean));
        if (on === undefined) { if (set.has(c)) set.delete(c); else set.add(c); }
        else if (on) set.add(c); else set.delete(c);
        self.className = [...set].join(' ');
      },
      contains(c) { return self.className.split(/\s+/).includes(c); }
    };
  }
  set textContent(v) { this._text = String(v); this.children = []; }
  get textContent() { return this._text + this.children.map((c) => c.textContent).join(''); }
  setAttribute(k, v) { this.attrs[k] = String(v); }
  getAttribute(k) { return this.attrs[k]; }
  addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); }
  async dispatch(type, ev = {}) {
    for (const fn of this.listeners[type] || []) await fn({ preventDefault() {}, ...ev });
  }
  appendChild(c) { this.children.push(c); return c; }
  append(...cs) { cs.forEach((c) => this.children.push(c)); }
  all() { return this.children.flatMap((c) => [c, ...c.all()]); }
  querySelector(sel) {
    const m = sel.match(/^\[([\w-]+)\]$/);
    if (m) return this.all().find((c) => m[1] in c.attrs) || null;
    if (sel === 'button[type="submit"]') return this.all().find((c) => c.tagName === 'button' && c.attrs.type === 'submit') || null;
    return null;
  }
}

function buildDom() {
  const root = new El('section');
  root.setAttribute('data-gallery', '');
  const form = new El('form');
  form.setAttribute('data-gallery-form', '');
  form.reset = () => { file.files = []; title.value = ''; };
  const file = new El('input');
  file.setAttribute('data-gallery-file', '');
  file.files = [];
  const title = new El('input');
  title.setAttribute('data-gallery-title', '');
  title.placeholder = '名稱（選填）';
  const btn = new El('button');
  btn.attrs.type = 'submit';
  form.append(file, title, btn);
  const status = new El('p');
  status.setAttribute('data-gallery-status', '');
  const picked = new El('div');
  picked.setAttribute('data-gallery-picked', '');
  picked.hidden = true;
  const list = new El('div');
  list.setAttribute('data-gallery-list', '');
  root.append(form, picked, status, list);
  const doc = {
    querySelector: (sel) => (sel === '[data-gallery]' ? root : root.querySelector(sel)),
    createElement: (tag) => new El(tag)
  };
  return { doc, root, form, file, title, btn, status, picked, list };
}

function fakeFile(name, size = 1000) {
  return new File([new Uint8Array(Math.min(size, 16))], name, { type: 'image/png' });
}

/** 伺服器替身：記錄每次上傳的檔名與名稱；failNames 內的檔名回 415。 */
function fakeServer(opts = {}) {
  const uploads = [];
  const items = [];
  const failNames = new Set(opts.failNames || []);
  const fetch = async (url, init = {}) => {
    if (url === '/api/syshelper/illustrations') {
      return { ok: true, status: 200, json: async () => ({ illustrations: items.slice() }) };
    }
    if (url === '/api/admin/illustrations' && init.method === 'POST') {
      const f = init.body.get('image');
      const title = init.body.get('title');
      uploads.push({ name: f.name, title, disabledDuring: opts.onUpload ? opts.onUpload() : undefined });
      if (opts.delay) await new Promise((r) => setTimeout(r, opts.delay));
      if (failNames.has(f.name)) {
        return { ok: false, status: 415, json: async () => ({ success: false, message: '只接受 JPG、PNG、GIF、BMP 圖片' }) };
      }
      const item = { id: 'id' + items.length, title: title || f.name.replace(/\.[^.]+$/, ''), thumbUrl: '/t', width: 3, height: 4, size: 10 };
      items.push(item);
      return { ok: true, status: 201, json: async () => ({ success: true, message: '已上傳', illustrations: items.slice() }) };
    }
    throw new Error('unexpected ' + url);
  };
  return { fetch, uploads, items };
}

async function setup(serverOpts) {
  const dom = buildDom();
  const server = fakeServer(serverOpts);
  const win = { fetch: server.fetch, URL: { createObjectURL: (f) => 'blob:' + f.name, revokeObjectURL() {} } };
  const ctl = M.createGalleryController({ document: dom.doc, window: win });
  await ctl.refresh();
  return { ...dom, server, ctl };
}

async function choose(dom, files) {
  dom.file.files = files;
  await dom.file.dispatch('change');
}

test('圖庫選檔 input 有 multiple，可一次多選（多選批次上傳）', () => {
  const html = readFileSync(join(publicDir, 'console.html'), 'utf8');
  const m = html.match(/<input[^>]*data-gallery-file[^>]*>/);
  assert.ok(m, '找不到圖庫選檔 input');
  assert.match(m[0], /\smultiple(\s|>|=)/);
});

test('名稱規則：單張照舊；多張留空送空白、有填前綴自動編號', () => {
  assert.equal(M.titleForUpload('海邊', 0, 1), '海邊');
  assert.equal(M.titleForUpload('', 0, 1), '');
  assert.equal(M.titleForUpload('', 1, 3), '');
  assert.equal(M.titleForUpload('  ', 1, 3), '');
  assert.equal(M.titleForUpload('夜景', 0, 3), '夜景 1');
  assert.equal(M.titleForUpload('夜景', 2, 3), '夜景 3');
  const long = M.titleForUpload('一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十', 9, 10);
  assert.ok(long.length <= 40);
  assert.match(long, / 10$/);
});

test('選檔預覽：單張縮圖＋檔名；多張前 5 張＋「+N」與「已選 N 張」', async () => {
  const d = await setup();
  assert.equal(d.picked.hidden, true);
  await choose(d, [fakeFile('a.png')]);
  assert.equal(d.picked.hidden, false);
  assert.equal(d.picked.all().filter((c) => c.tagName === 'img').length, 1);
  assert.match(d.picked.textContent, /a\.png/);
  assert.equal(d.title.placeholder, '名稱（選填）');

  await choose(d, ['a', 'b', 'c', 'd', 'e', 'f', 'g'].map((n) => fakeFile(n + '.png')));
  assert.equal(d.picked.all().filter((c) => c.tagName === 'img').length, M.PREVIEW_MAX);
  assert.match(d.picked.textContent, /\+2/);
  assert.match(d.picked.textContent, /已選 7 張/);
  assert.match(d.title.placeholder, /留空用各檔原名/);

  await choose(d, []);
  assert.equal(d.picked.hidden, true);
  assert.equal(d.title.placeholder, '名稱（選填）');
});

test('單張上傳維持原本行為：送名稱框內容、成功後清空', async () => {
  const d = await setup();
  await choose(d, [fakeFile('one.png')]);
  d.title.value = '我的插圖';
  await d.form.dispatch('submit');
  assert.deepEqual(d.server.uploads, [{ name: 'one.png', title: '我的插圖', disabledDuring: undefined }]);
  assert.equal(d.status.textContent, '已上傳');
  assert.equal(d.file.files.length, 0);
  assert.equal(d.title.value, '');
  assert.equal(d.picked.hidden, true);
});

test('沒選檔按上傳：提示先選圖片', async () => {
  const d = await setup();
  await d.form.dispatch('submit');
  assert.equal(d.server.uploads.length, 0);
  assert.match(d.status.textContent, /請先選一張圖片/);
});

test('多張上傳、名稱留空：各張送空白名稱（伺服器沿用原檔名），完成後清空並重新載入', async () => {
  const d = await setup();
  await choose(d, [fakeFile('x.png'), fakeFile('y.png'), fakeFile('z.png')]);
  await d.form.dispatch('submit');
  assert.deepEqual(d.server.uploads.map((u) => [u.name, u.title]), [['x.png', ''], ['y.png', ''], ['z.png', '']]);
  assert.equal(d.status.textContent, '已上傳 3 張');
  assert.equal(d.status.classList.contains('is-error'), false);
  assert.equal(d.list.all().filter((c) => c.className === 'gallery-card').length, 3);
  assert.equal(d.file.files.length, 0);
  assert.equal(d.picked.hidden, true);
  assert.equal(d.btn.disabled, false);
});

test('多張上傳、有填名稱前綴：自動編號', async () => {
  const d = await setup();
  await choose(d, [fakeFile('x.png'), fakeFile('y.png')]);
  d.title.value = '海邊';
  await d.form.dispatch('submit');
  assert.deepEqual(d.server.uploads.map((u) => u.title), ['海邊 1', '海邊 2']);
  assert.equal(d.status.textContent, '已上傳 2 張');
  assert.equal(d.title.value, '');
});

test('多張部分失敗：繼續上傳其餘，列出成功／失敗數與原因；上傳中顯示進度並停用按鈕', async () => {
  const seen = [];
  const d = await setup({ failNames: ['bad.png'], delay: 5, onUpload: () => null });
  await choose(d, [fakeFile('ok1.png'), fakeFile('bad.png'), Object.defineProperty(fakeFile('huge.png'), 'size', { value: 16 * 1024 * 1024 }), fakeFile('ok2.png')]);
  const statuses = [];
  const orig = Object.getOwnPropertyDescriptor(El.prototype, 'textContent');
  void orig;
  const p = d.form.dispatch('submit');
  // 上傳進行中：按鈕停用，再按一次不會重複送出
  await new Promise((r) => setTimeout(r, 1));
  assert.equal(d.btn.disabled, true);
  statuses.push(d.status.textContent);
  await d.form.dispatch('submit');
  await p;
  assert.match(statuses[0], /上傳中 \(1\/4\)…/);
  assert.deepEqual(d.server.uploads.map((u) => u.name), ['ok1.png', 'bad.png', 'ok2.png']);
  assert.equal(d.status.classList.contains('is-error'), true);
  assert.match(d.status.textContent, /已上傳 2 張，2 張失敗/);
  assert.match(d.status.textContent, /「bad\.png」只接受 JPG、PNG、GIF、BMP 圖片/);
  assert.match(d.status.textContent, /「huge\.png」圖片太大，上限 15 MB/);
  assert.equal(d.btn.disabled, false);
  assert.equal(d.list.all().filter((c) => c.className === 'gallery-card').length, 2);
  void seen;
});

test('多張全部失敗：顯示上傳失敗', async () => {
  const d = await setup({ failNames: ['a.png', 'b.png'] });
  await choose(d, [fakeFile('a.png'), fakeFile('b.png')]);
  await d.form.dispatch('submit');
  assert.equal(d.status.classList.contains('is-error'), true);
  assert.match(d.status.textContent, /上傳失敗：2 張都沒有上傳成功/);
});
