import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

test('#1712 首頁是 BBS 版面：藍底標題列、功能選單、站長名片、灰底狀態列，原有掛勾都在', () => {
  const html = read('index.html');
  assert.match(html, /<body class="home-page bbs-page">/);
  assert.match(html, /class="bbs-topbar"/);
  assert.match(html, /class="bbs-statusbar"/);
  assert.match(html, /data-bbs-menu/);
  for (const key of ['d', 'c', 'j', 'm']) {
    assert.match(html, new RegExp('data-bbs-key="' + key + '"'), '快速鍵 ' + key);
  }
  assert.match(html, /data-bbs-clock/);
  assert.match(html, /class="home-card"/);
  assert.match(html, /data-home-mail/);
  assert.match(html, /data-home-mail-text/);
  assert.match(html, /<!--HOME_ABOUT_START-->/);
  assert.match(html, /<!--HOME_ABOUT_END-->/);
  assert.match(html, /id="downloadModal" class="site-modal" hidden/);
  assert.match(html, /id="consoleModal" class="site-modal" hidden/);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/bbs-nav\.js/);
  assert.match(html, /\/css\/bbs\.css\?v=\{\{SERVER_ASSET_QUERY\}\}/);
  assert.doesNotMatch(html, /簽到本|打卡/);
  // #1932 左側不再重複 (A) 關於站長，快速鍵提示改成 [D/C/J/W/M]，首頁不顯示 Esc 提示
  assert.doesNotMatch(html, /data-bbs-key="a"|data-bbs-about|關於站長<\/a>/);
  assert.match(html, /<li class="bbs-item is-active" data-bbs-key="d">/);
  assert.match(html, /<b>\[D\/C\/J\/W\/M\]<\/b> 快速鍵/);
  assert.doesNotMatch(html, /A\/D\/C\/J\/M/);
  assert.doesNotMatch(html, /<b>\[Esc\]<\/b> 關閉視窗|bbs-status-end/);
  assert.equal((html.match(/<b>\[← \/ Esc\]<\/b> 關閉視窗/g) || []).length, 2, '兩個彈窗各有關閉提示');
  assert.doesNotMatch(read('css/home.css') + read('css/bbs.css') + read('css/bbs-console.css'), /打卡/);
});

test('#1712 BBS 樣式：等寬字、ANSI 配色、游標反白，主控台樣式隨面板一起載入', () => {
  const home = read('css/home.css');
  assert.match(home, /\.home-card\s*\{/);
  assert.match(home, /\.bbs-item\.is-active/);
  assert.match(home, /@media \(max-width: 720px\)/);
  assert.match(home, /Noto Sans Mono CJK TC/);
  const modal = read('css/bbs.css');
  assert.match(modal, /\.site-close::after\s*\{[^}]*關閉/);
  assert.match(read('css/bbs-console.css'), /\.console-root/);
  assert.match(read('js/console-mount.js'), /'\/css\/bbs-console\.css'/);
  assert.match(read('console.html'), /\/css\/bbs-console\.css/);
  assert.match(read('download.html'), /\/css\/bbs\.css/);
});

test('wrapIndex／findKeyIndex／formatClock', async () => {
  const { wrapIndex, findKeyIndex, formatClock } = await loadPublicModule('bbs-nav.js');
  assert.equal(wrapIndex(0, 1, 4), 1);
  assert.equal(wrapIndex(3, 1, 4), 0);
  assert.equal(wrapIndex(0, -1, 4), 3);
  assert.equal(wrapIndex(-1, 1, 4), 0);
  assert.equal(wrapIndex(-1, -1, 4), 3);
  assert.equal(wrapIndex(0, 1, 0), -1);
  const keys = ['d', 'c', 'j', 'm'];
  assert.equal(findKeyIndex(keys, 'D'), 0);
  assert.equal(findKeyIndex(keys, 'A'), -1);
  assert.equal(findKeyIndex(keys, 'm'), 3);
  assert.equal(findKeyIndex(keys, 'x'), -1);
  assert.equal(findKeyIndex(keys, 'Enter'), -1);
  assert.equal(formatClock(new Date(2026, 11, 11, 17, 5)), '[12/11 星期五 17:05]');
});

function fakeEl(attrs) {
  const cls = new Set(attrs.classes || []);
  const listeners = {};
  const el = {
    tagName: attrs.tag || 'LI',
    attrs: Object.assign({}, attrs.attrs),
    children: [],
    clicked: 0,
    focused: 0,
    classList: {
      add: (c) => cls.add(c),
      remove: (c) => cls.delete(c),
      contains: (c) => cls.has(c),
      toggle: (c, on) => { if (on) cls.add(c); else cls.delete(c); }
    },
    getAttribute(n) { return n in this.attrs ? this.attrs[n] : null; },
    setAttribute(n, v) { this.attrs[n] = String(v); },
    removeAttribute(n) { delete this.attrs[n]; },
    hasAttribute(n) { return n in this.attrs; },
    addEventListener(t, fn) { (listeners[t] = listeners[t] || []).push(fn); },
    fire(t, ev) { (listeners[t] || []).forEach((fn) => fn(ev || {})); },
    click() { this.clicked += 1; },
    focus() { this.focused += 1; },
    querySelector(sel) { return this.children.find((c) => sel === '.bbs-link' && c.classList.contains('bbs-link')) || null; }
  };
  return el;
}

function fakeMenu(extra) {
  const items = ['d', 'c', 'j', 'm'].map((k, i) => {
    const li = fakeEl({ classes: ['bbs-item'].concat(i === 0 ? ['is-active'] : []), attrs: { 'data-bbs-key': k } });
    const ctl = fakeEl({ tag: k === 'm' ? 'BUTTON' : 'A', classes: ['bbs-link'], attrs: {} });
    li.children.push(ctl);
    li.ctl = ctl;
    return li;
  });
  const menu = { querySelectorAll: () => items };
  const keydown = [];
  const card = fakeEl({ tag: 'ARTICLE' });
  card.scrollIntoView = () => {};
  const doc = Object.assign({
    querySelector(sel) {
      if (sel === '[data-bbs-menu]') return menu;
      return null;
    },
    getElementById(id) { return id === 'bbs-card' ? card : null; },
    addEventListener(t, fn) { if (t === 'keydown') keydown.push(fn); },
    removeEventListener(t, fn) { const i = keydown.indexOf(fn); if (i >= 0) keydown.splice(i, 1); }
  }, extra);
  const press = (key, target, mods) => {
    const ev = Object.assign({ key, target: target || { tagName: 'BODY' }, prevented: false, preventDefault() { this.prevented = true; } }, mods);
    keydown.forEach((fn) => fn(ev));
    return ev;
  };
  return { items, doc, press, card };
}

test('#1712 ↑／↓ 移動游標、Enter／→ 進入、字母快速鍵', async () => {
  const { mountBbsMenu } = await loadPublicModule('bbs-nav.js');
  const m = fakeMenu();
  const api = mountBbsMenu({ doc: m.doc, win: null, isModalOpen: () => false });
  assert.equal(api.getActive(), 0);
  assert.ok(m.items[0].classList.contains('is-active'));

  assert.equal(m.press('ArrowDown').prevented, true);
  assert.equal(api.getActive(), 1);
  assert.ok(m.items[1].classList.contains('is-active'));
  assert.ok(!m.items[0].classList.contains('is-active'));
  assert.equal(m.items[1].ctl.focused, 1, '游標列同步焦點');

  m.press('ArrowDown');
  m.press('ArrowDown');
  m.press('ArrowDown');
  assert.equal(api.getActive(), 0, '循環回第一列');
  m.press('ArrowUp');
  assert.equal(api.getActive(), 3, '往上循環到最後一列');

  // #1932 選單是 D／C／J／M，索引 0=D、1=C、2=J、3=M
  m.press('ArrowUp');
  assert.equal(api.getActive(), 2);
  m.press('Enter');
  assert.equal(m.items[2].ctl.clicked, 1, 'Enter 進入目前列');
  m.press('ArrowRight');
  assert.equal(m.items[2].ctl.clicked, 2, '→ 進入目前列');

  m.press('c');
  assert.equal(m.items[1].ctl.clicked, 1);
  assert.equal(api.getActive(), 1);
  m.press('M');
  assert.equal(m.items[3].ctl.clicked, 1);
  m.press('d');
  assert.equal(m.items[0].ctl.clicked, 1, 'D 進入第一項');
  assert.equal(api.getActive(), 0);
  m.press('j');
  assert.equal(m.items[2].ctl.clicked, 3);
  const gone = m.press('a');
  assert.equal(gone.prevented, false, 'A 不再是快速鍵');
  const unknown = m.press('z');
  assert.equal(unknown.prevented, false);
  api.destroy();
});

test('#1712 彈窗開著、輸入框裡、修飾鍵或焦點在連結上按 Enter 時不攔截', async () => {
  const { mountBbsMenu } = await loadPublicModule('bbs-nav.js');
  let modal = false;
  const m = fakeMenu();
  const api = mountBbsMenu({ doc: m.doc, win: null, isModalOpen: () => modal });

  modal = true;
  assert.equal(m.press('ArrowDown').prevented, false);
  assert.equal(m.press('d').prevented, false);
  assert.equal(api.getActive(), 0);
  modal = false;

  const input = { tagName: 'INPUT' };
  assert.equal(m.press('d', input).prevented, false);
  assert.equal(m.press('ArrowDown', { tagName: 'TEXTAREA' }).prevented, false);
  assert.equal(m.press('d', null, { ctrlKey: true }).prevented, false);
  assert.equal(m.press('d', null, { metaKey: true }).prevented, false);
  assert.equal(m.items[1].ctl.clicked, 0);

  // 焦點在連結上按 Enter：交給瀏覽器原本的點擊，不重複送出
  const link = { tagName: 'A' };
  assert.equal(m.press('Enter', link).prevented, false);
  assert.equal(m.items[0].ctl.clicked, 0);
  api.destroy();
});

test('#1712 滑鼠移到某列會反白該列；沒有選單的頁面不掛載', async () => {
  const { mountBbsMenu } = await loadPublicModule('bbs-nav.js');
  const m = fakeMenu();
  const api = mountBbsMenu({ doc: m.doc, win: null, isModalOpen: () => false });
  m.items[2].fire('mouseenter');
  assert.equal(api.getActive(), 2);
  assert.ok(m.items[2].classList.contains('is-active'));
  assert.equal(mountBbsMenu({ doc: { querySelector: () => null }, win: null }), null);
  api.destroy();
});
