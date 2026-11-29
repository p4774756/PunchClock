import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const { wireOfficeTvInWall } = await loadPublicModule('office-tv-inwall.js');
const { OFFICE_TV_CLIPS, officeTvWatchUrl } = await loadPublicModule('office-tv-clips.js');

function el(tag, attrs) {
  const node = {
    tag: String(tag).toLowerCase(),
    attrs: new Map(),
    children: [],
    parent: null,
    hidden: false,
    className: '',
    listeners: {},
    style: {},
    offsetHeight: 0,
    classList: {
      list: new Set(),
      add(c) { this.list.add(c); },
      remove(c) { this.list.delete(c); },
      contains(c) { return this.list.has(c); }
    },
    setAttribute(k, v) {
      this.attrs.set(k, String(v));
      if (k === 'class') node.className = String(v);
    },
    getAttribute(k) { return this.attrs.has(k) ? this.attrs.get(k) : null; },
    hasAttribute(k) { return this.attrs.has(k); },
    addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); },
    appendChild(child) {
      child.parent = this;
      this.children.push(child);
      return child;
    },
    removeChild(child) {
      this.children = this.children.filter((c) => c !== child);
      child.parent = null;
      return child;
    },
    matches(sel) {
      if (sel.startsWith('[') && sel.endsWith(']')) {
        const inner = sel.slice(1, -1);
        const eq = inner.indexOf('=');
        if (eq < 0) return this.attrs.has(inner);
        const k = inner.slice(0, eq);
        const v = inner.slice(eq + 1).replace(/^"|"$/g, '');
        return this.getAttribute(k) === v;
      }
      if (sel.startsWith('#')) return this.attrs.get('id') === sel.slice(1);
      if (sel.startsWith('.')) {
        return this.className.split(/\s+/).includes(sel.slice(1)) || this.classList.contains(sel.slice(1));
      }
      return this.tag === sel.toLowerCase();
    },
    querySelector(sel) {
      return this.querySelectorAll(sel)[0] || null;
    },
    querySelectorAll(sel) {
      const out = [];
      const walk = (n) => {
        for (const c of n.children || []) {
          if (c.matches && c.matches(sel)) out.push(c);
          walk(c);
        }
      };
      walk(this);
      return out;
    }
  };
  if (attrs) {
    for (const [k, v] of Object.entries(attrs)) {
      if (k === 'id') node.setAttribute('id', v);
      else if (k === 'className') node.setAttribute('class', v);
      else node.setAttribute(k, v);
    }
  }
  Object.defineProperty(node, 'textContent', {
    get() {
      if (node.children.length) return node.children.map((c) => c.textContent).join('');
      return node._text || '';
    },
    set(v) {
      node._text = String(v);
      if (v === '') node.children = [];
      else node.children = [];
    }
  });
  return node;
}

function makeDoc() {
  const root = el('div', { id: 'officeTvInWall', className: 'pt-tv-inwall' });
  root.hidden = true;
  root.setAttribute('aria-hidden', 'true');
  const screen = el('div');
  screen.setAttribute('data-tv-inwall-screen', '');
  const frame = el('div');
  frame.setAttribute('data-tv-inwall-frame', '');
  screen.appendChild(frame);
  const bar = el('div');
  bar.setAttribute('data-tv-inwall-bar', '');
  bar.offsetHeight = 52;
  const addBar = (tag, attr) => {
    const n = el(tag);
    n.setAttribute(attr, '');
    bar.appendChild(n);
    return n;
  };
  const prevBtn = addBar('button', 'data-tv-inwall-prev');
  const countEl = addBar('span', 'data-tv-inwall-count');
  const nextBtn = addBar('button', 'data-tv-inwall-next');
  const expandBtn = addBar('button', 'data-tv-inwall-expand');
  const watchLink = addBar('a', 'data-tv-inwall-watch');
  const icon = el('svg');
  icon._text = 'icon';
  watchLink.appendChild(icon);
  const closeBtn = addBar('button', 'data-tv-inwall-close');
  root.appendChild(screen);
  root.appendChild(bar);

  const listeners = {};
  const doc = {
    getElementById(id) { return id === 'officeTvInWall' ? root : null; },
    createElement(tag) { return el(tag); },
    addEventListener(type, fn) { (listeners[type] ||= []).push(fn); },
    removeEventListener(type, fn) {
      listeners[type] = (listeners[type] || []).filter((f) => f !== fn);
    }
  };
  return {
    doc, root, frame, bar, prevBtn, nextBtn, countEl, expandBtn, watchLink, closeBtn, listeners
  };
}

test('牆上控制列改成 HUD 圖示按鈕，不再用白底瀏覽器按鈕或藍底線連結', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/private-team.css'), 'utf8');
  const bar = html.slice(
    html.indexOf('data-tv-inwall-bar'),
    html.indexOf('id="officeTvBoard"')
  );
  assert.match(bar, /data-tv-inwall-prev[^>]*aria-label="上一則"/);
  assert.match(bar, /data-tv-inwall-next[^>]*aria-label="下一則"/);
  assert.match(bar, /data-tv-inwall-expand[^>]*aria-label="放大"/);
  assert.match(bar, /data-tv-inwall-close[^>]*aria-label="關閉"/);
  assert.match(bar, /data-tv-inwall-watch[^>]*aria-label="在 YouTube 觀看"/);
  assert.doesNotMatch(bar, /btn btn-ghost/);
  assert.doesNotMatch(bar, />在 YouTube 觀看</);
  assert.match(css, /\.pt-tv-inwall-bar\s*\{[^}]*rgba\(16, 37, 72/);
  assert.match(css, /\.pt-tv-inwall-bar\s*\{[^}]*#c9a64a/);
  assert.doesNotMatch(css, /\.pt-tv-inwall-bar\s*\{[^}]*rgba\(248, 251, 255, 0\.94\)/);
  assert.doesNotMatch(css, /\.pt-tv-inwall-bar \.btn/);
  assert.doesNotMatch(css, /a\.pt-tv-inwall-watch\s*\{[^}]*#2a5aa8/);
  assert.match(css, /button\.pt-tv-inwall-btn,\s*a\.pt-tv-inwall-btn\s*\{[^}]*min-height:\s*40px/);
});

test('paintMeta 會更新計數與 YouTube 連結，但不會清掉圖示', () => {
  const { doc, watchLink, countEl } = makeDoc();
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS
  });
  wall.open();
  assert.equal(countEl.textContent, '1 / ' + OFFICE_TV_CLIPS.length);
  assert.equal(watchLink.getAttribute('href'), officeTvWatchUrl(OFFICE_TV_CLIPS[0].id));
  assert.equal(watchLink.getAttribute('aria-label'), '在 YouTube 觀看');
  assert.equal(watchLink.getAttribute('title'), '在 YouTube 觀看');
  assert.equal(watchLink.children.length, 1);
  wall.destroy();
});

test('上一則／下一則／放大／關閉行為不變', () => {
  const { doc, prevBtn, nextBtn, expandBtn, closeBtn, countEl, frame } = makeDoc();
  let expandIdx = null;
  let openState = null;
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS,
    onExpand(i) { expandIdx = i; },
    onOpenChange(open) { openState = open; }
  });
  wall.open();
  assert.equal(openState, true);
  assert.equal(frame.children.length, 1);
  nextBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(wall.getIndex(), 1);
  assert.equal(countEl.textContent, '2 / ' + OFFICE_TV_CLIPS.length);
  prevBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(wall.getIndex(), 0);
  expandBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(expandIdx, 0);
  closeBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(wall.isOpen(), false);
  assert.equal(openState, false);
  assert.equal(frame.children.length, 0);
  wall.destroy();
});

test('控制列貼底時會依自身高度留出空隙，避免超出視窗', () => {
  const { doc, bar } = makeDoc();
  const quad = {
    visible: true,
    tl: { x: 200, y: 400 },
    tr: { x: 600, y: 400 },
    br: { x: 600, y: 790 },
    bl: { x: 200, y: 790 }
  };
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS,
    getQuad: () => quad
  });
  wall.open();
  wall.sync();
  assert.equal(bar.style.left, '400px');
  assert.equal(bar.style.top, (800 - 52 - 8) + 'px');
  wall.destroy();
});
