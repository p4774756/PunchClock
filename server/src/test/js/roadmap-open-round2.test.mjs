import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const Roadmap = await loadPublicModule('roadmap-panel.js');

function matches(node, sel) {
  if (!sel.startsWith('[') || !sel.endsWith(']')) return false;
  const inner = sel.slice(1, -1);
  const eq = inner.indexOf('=');
  if (eq < 0) return !!(node.attrs && Object.prototype.hasOwnProperty.call(node.attrs, inner));
  const k = inner.slice(0, eq);
  const v = inner.slice(eq + 1).replace(/^["']|["']$/g, '');
  return !!(node.attrs && String(node.attrs[k]) === v);
}

function queryAll(root, sel) {
  const hits = [];
  const walk = (n) => {
    (n.children || []).forEach((c) => {
      if (matches(c, sel)) hits.push(c);
      walk(c);
    });
  };
  walk(root);
  return hits;
}

function el(tag, attrs) {
  const node = {
    tagName: tag,
    attrs: Object.assign({}, attrs || {}),
    children: [],
    listeners: {},
    hidden: false,
    textContent: '',
    className: '',
    classList: {
      toggle(name, on) {
        const parts = new Set((node.className || '').split(/\s+/).filter(Boolean));
        if (on) parts.add(name);
        else parts.delete(name);
        node.className = Array.from(parts).join(' ');
      },
      contains(name) {
        return (node.className || '').split(/\s+/).includes(name);
      },
      remove(name) {
        node.classList.toggle(name, false);
      }
    },
    get firstChild() { return node.children[0] || null; },
    appendChild(child) { node.children.push(child); return child; },
    removeChild(child) {
      node.children = node.children.filter((c) => c !== child);
      return child;
    },
    setAttribute(k, v) { node.attrs[k] = v; },
    getAttribute(k) { return node.attrs[k]; },
    removeAttribute(k) { delete node.attrs[k]; },
    addEventListener(ev, fn) {
      (node.listeners[ev] || (node.listeners[ev] = [])).push(fn);
    },
    querySelector(sel) { return queryAll(node, sel)[0] || null; },
    querySelectorAll(sel) { return queryAll(node, sel); }
  };
  for (const prop of ['href', 'target', 'rel']) {
    Object.defineProperty(node, prop, {
      get() { return node.attrs[prop]; },
      set(v) { node.attrs[prop] = v; },
      enumerable: true,
      configurable: true
    });
  }
  return node;
}


function fakeDom() {
  const headline = el('strong', { 'data-roadmap-headline': '' });
  const updated = el('span', { 'data-roadmap-updated': '' });
  const list = el('div', { 'data-roadmap-list': '' });
  const note = el('p', { 'data-roadmap-note': '' });
  const source = el('a', { 'data-roadmap-source': '' });
  const search = el('input', { 'data-roadmap-search': '' });
  const clear = el('button', { 'data-roadmap-search-clear': '' });
  const empty = el('p', { 'data-roadmap-search-empty': '' });
  const fOpen = el('button', { 'data-roadmap-filter': 'in_progress' });
  const fQueued = el('button', { 'data-roadmap-filter': 'queued' });
  const fClosed = el('button', { 'data-roadmap-filter': 'closed' });
  const fAll = el('button', { 'data-roadmap-filter': 'all' });
  const root = el('div', { id: 'roadmapBoard' });
  [headline, updated, list, note, source, search, clear, empty, fOpen, fQueued, fClosed, fAll].forEach((n) => root.appendChild(n));
  const doc = {
    body: el('body'),
    getElementById(id) { return id === 'roadmapBoard' ? root : null; },
    querySelectorAll() { return []; },
    addEventListener() {},
    createElement(tag) { return el(tag); }
  };
  return { doc, root, headline, list, note, empty, fOpen, fQueued, fClosed, fAll };
}

test('apply 會畫出摘要與進行中的 issue 卡片', () => {
  const { doc, headline, list, note } = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    doc,
    win: {},
    fetch: () => Promise.reject(new Error('skip'))
  });
  roadmap.apply({
    success: true,
    openCount: 1,
    closedCount: 1,
    fetchedAt: Date.parse('2026-12-01T14:42:18Z'),
    source: 'https://github.com/p4774756/PunchClock/issues',
    issues: [
      {
        number: 1213,
        title: '施工進度改接即時 GitHub Issues',
        state: 'open',
        status: 'in_progress',
        active: true,
        updatedAt: '2026-12-01T14:42:18Z',
        htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1213'
      },
      {
        number: 1207,
        title: '收合指針桌鐘',
        state: 'closed',
        updatedAt: '2026-12-01T06:00:00Z',
        htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1207'
      }
    ]
  });
  assert.equal(headline.textContent, '進行中 1 張 · 待開發 0 張 · 近期已完成 1 張');
  assert.equal(list.children.length, 1);
  assert.equal(list.children[0].attrs.href, 'https://github.com/p4774756/PunchClock/issues/1213');
  assert.equal(list.children[0].attrs.target, '_blank');
  const texts = [];
  const walk = (n) => {
    if (n.textContent) texts.push(n.textContent);
    (n.children || []).forEach(walk);
  };
  walk(list.children[0]);
  assert.ok(texts.includes('#1213'));
  assert.ok(texts.includes('進行中'));
  assert.ok(texts.includes('施工進度改接即時 GitHub Issues'));
  assert.equal(note.textContent, '');
});

test('已完成篩選只留下 closed issues', () => {
  const { doc, list, fClosed } = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    doc,
    win: {},
    fetch: () => Promise.reject(new Error('skip'))
  });
  const data = {
    success: true,
    openCount: 1,
    closedCount: 1,
    issues: [
      { number: 1, title: '開著', state: 'open', updatedAt: '2026-12-01T00:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1' },
      { number: 2, title: '關掉', state: 'closed', updatedAt: '2026-12-01T00:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/2' }
    ]
  };
  roadmap.apply(data);
  assert.equal(list.children.length, 1);
  fClosed.listeners.click[0]();
  assert.equal(list.children.length, 1);
  const texts = [];
  const walk = (n) => { if (n.textContent) texts.push(n.textContent); (n.children || []).forEach(walk); };
  walk(list.children[0]);
  assert.ok(texts.includes('#2'));
  assert.ok(texts.includes('已完成'));
});

test('失敗訊息會顯示在註記列', () => {
  const { doc, note, list, headline } = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    doc,
    win: {},
    fetch: () => Promise.reject(new Error('skip'))
  });
  roadmap.apply({ success: false, issues: [], openCount: 0, closedCount: 0, message: '暫時讀不到施工進度' });
  assert.equal(note.textContent, '暫時讀不到施工進度');
  assert.equal(list.children.length, 0);
  assert.equal(headline.textContent, '進行中 0 張 · 待開發 0 張 · 近期已完成 0 張');
});

test('施工進度是主內容分頁，不再鎖背景捲動', () => {
  const css = readFileSync(join(publicRoot, 'css/roadmap.css'), 'utf8');
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const dash = readFileSync(join(publicRoot, 'js/dashboard.js'), 'utf8');
  assert.match(css, /\.roadmap-inline/);
  assert.match(html, /id="panel-roadmap"/);
  assert.doesNotMatch(html, /id="roadmapBoard"[^>]*role="dialog"/);
  assert.doesNotMatch(html, /<section[^>]*id="roadmapBoard"/);
  assert.match(dash, /PUBLIC_CONSOLE_ZONES/);
  assert.match(dash, /'roadmap'/);
  assert.doesNotMatch(dash, /data-open-roadmap/);
});
