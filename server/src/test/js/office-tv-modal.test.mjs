import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const { wireOfficeTvModal } = await loadPublicModule('office-tv-modal.js');
const { OFFICE_TV_CLIPS, officeTvEmbedUrl } = await loadPublicModule('office-tv-clips.js');

function el(tag, attrs) {
  const node = {
    tag: String(tag).toLowerCase(),
    attrs: new Map(),
    children: [],
    parent: null,
    hidden: false,
    className: '',
    textContent: '',
    listeners: {},
    classList: {
      list: new Set(),
      add(c) { this.list.add(c); },
      remove(c) { this.list.delete(c); },
      contains(c) { return this.list.has(c); }
    },
    style: {},
    setAttribute(k, v) { this.attrs.set(k, String(v)); if (k === 'class') node.className = String(v); },
    getAttribute(k) { return this.attrs.has(k) ? this.attrs.get(k) : null; },
    hasAttribute(k) { return this.attrs.has(k); },
    removeAttribute(k) { this.attrs.delete(k); },
    addEventListener(type, fn) {
      (this.listeners[type] ||= []).push(fn);
    },
    focus() { this.focused = true; },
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
      if (sel.startsWith('.')) return this.className.split(/\s+/).includes(sel.slice(1)) || this.classList.contains(sel.slice(1));
      return this.tag === sel.toLowerCase();
    },
    querySelector(sel) {
      const all = this.querySelectorAll(sel);
      return all[0] || null;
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
  Object.defineProperty(node, 'textContent', {
    get() {
      if (node.children.length) return node.children.map((c) => c.textContent).join('');
      return node._text || '';
    },
    set(v) {
      node._text = String(v);
      if (v === '') node.children = [];
    }
  });
  node._text = '';
  if (attrs) {
    for (const [k, v] of Object.entries(attrs)) {
      if (k === 'hidden') node.hidden = !!v;
      else if (k === 'className') {
        node.className = v;
        node.setAttribute('class', v);
      }
      else node.setAttribute(k, v);
    }
  }
  return node;
}

function miniDoc() {
  const board = el('section', { id: 'officeTvBoard', hidden: true, className: 'roadmap-board pt-tv-board' });
  board.setAttribute('aria-hidden', 'true');
  const panel = el('div', { className: 'roadmap-panel maple-window pt-tv-panel' });
  const title = el('h2', { 'data-tv-title': '' });
  title.setAttribute('data-tv-title', '');
  const channel = el('p', {});
  channel.setAttribute('data-tv-channel', '');
  const count = el('p', {});
  count.setAttribute('data-tv-count', '');
  const closeBtn = el('button', {});
  closeBtn.setAttribute('data-tv-close', '');
  const prevBtn = el('button', {});
  prevBtn.setAttribute('data-tv-prev', '');
  const nextBtn = el('button', {});
  nextBtn.setAttribute('data-tv-next', '');
  const frameHost = el('div', {});
  frameHost.setAttribute('data-tv-frame', '');
  for (const c of [title, channel, count, closeBtn, prevBtn, nextBtn, frameHost]) panel.appendChild(c);
  board.appendChild(panel);

  const listeners = {};
  const doc = {
    body: { classList: { add() {}, remove() {} }, style: {}, dataset: {} },
    activeElement: null,
    getElementById(id) { return id === 'officeTvBoard' ? board : null; },
    createElement(tag) { return el(tag); },
    addEventListener(type, fn) { (listeners[type] ||= []).push(fn); },
    removeEventListener(type, fn) {
      listeners[type] = (listeners[type] || []).filter((f) => f !== fn);
    },
    _listeners: listeners
  };
  return { doc, board, frameHost, title, channel, closeBtn, prevBtn, nextBtn, listeners };
}

test('打開浮窗才掛 iframe，關閉就卸掉', () => {
  const { doc, frameHost, closeBtn } = miniDoc();
  const modal = wireOfficeTvModal({ doc, win: {}, clips: OFFICE_TV_CLIPS });
  assert.equal(modal.isOpen(), false);
  assert.equal(frameHost.children.length, 0);
  modal.open();
  assert.equal(modal.isOpen(), true);
  assert.equal(frameHost.children.length, 1);
  const iframe = frameHost.children[0];
  assert.equal(iframe.getAttribute('src'), officeTvEmbedUrl(OFFICE_TV_CLIPS[0].id));
  assert.doesNotMatch(iframe.getAttribute('src'), /autoplay=1/);
  assert.equal(iframe.getAttribute('referrerpolicy'), 'strict-origin-when-cross-origin');
  closeBtn.listeners.click[0]({ preventDefault() {} });
  assert.equal(modal.isOpen(), false);
  assert.equal(frameHost.children.length, 0);
  modal.destroy();
});

test('上一則／下一則會換片並更新 iframe', () => {
  const { doc, frameHost, nextBtn, prevBtn, title } = miniDoc();
  const modal = wireOfficeTvModal({ doc, win: {}, clips: OFFICE_TV_CLIPS });
  modal.open();
  nextBtn.listeners.click[0]({ preventDefault() {} });
  assert.equal(modal.getIndex(), 1);
  assert.equal(frameHost.children[0].getAttribute('src'), officeTvEmbedUrl(OFFICE_TV_CLIPS[1].id));
  assert.equal(title.textContent, OFFICE_TV_CLIPS[1].title);
  prevBtn.listeners.click[0]({ preventDefault() {} });
  assert.equal(modal.getIndex(), 0);
  modal.destroy();
});

test('浮窗與牆上控制列都沒有換壁紙按鈕，也沒有 onCyclePoster 接線', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  const modalJs = readFileSync(join(publicRoot, 'js/office-tv-modal.js'), 'utf8');
  const inwallJs = readFileSync(join(publicRoot, 'js/office-tv-inwall.js'), 'utf8');
  const playerJs = readFileSync(join(publicRoot, 'js/office-tv-player.js'), 'utf8');
  const pageJs = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  assert.doesNotMatch(html, /換壁紙/);
  assert.doesNotMatch(html, /data-tv-cycle-poster/);
  assert.doesNotMatch(html, /data-tv-inwall-poster/);
  assert.doesNotMatch(html, /data-tv-watch/);
  assert.doesNotMatch(html, /data-tv-inwall-watch/);
  assert.doesNotMatch(html, /data-tv-inwall-expand/);
  assert.doesNotMatch(modalJs, /onCyclePoster/);
  assert.doesNotMatch(inwallJs, /onCyclePoster/);
  assert.doesNotMatch(playerJs, /onCyclePoster/);
  assert.doesNotMatch(pageJs, /onCyclePoster/);
});

test('場景點海報改開電視，而且沒有把舊新聞電視加回來', () => {
  const pageJs = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const inputJs = readFileSync(join(publicRoot, 'js/private-team-scene-build-input.js'), 'utf8');
  const posterJs = readFileSync(join(publicRoot, 'js/private-team-scene-build-poster.js'), 'utf8');
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(pageJs, /target === 'leftPoster'/);
  assert.match(pageJs, /tvPlayer\.openFromPoster/);
  assert.match(html, /id="officeTvInWall"/);
  assert.match(inputJs, /if \(target === 'leftPoster'\)[\s\S]*onActivate\(target\)/);
  assert.match(inputJs, /function cycleLeftPoster\(/);
  assert.match(posterJs, /leftPosterPlayBadge/);
  assert.match(html, /id="officeTvBoard"/);
  assert.doesNotMatch(pageJs, /onOpenNews/);
  assert.doesNotMatch(html, /newsTvScreen/);
});
