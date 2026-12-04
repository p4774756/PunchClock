import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const Roadmap = await loadPublicModule('roadmap-panel.js');
const OLDEST_FIRST = { getItem: () => 'oldest', setItem() {} };

function issue(number, state, title) {
  return {
    number,
    title: title || ((state === 'closed' ? '完成事項 ' : '進行事項 ') + number),
    state,
    updatedAt: '2026-12-01T14:42:18Z',
    htmlUrl: 'https://github.com/p4774756/PunchClock/issues/' + number
  };
}

function makeIssues() {
  const list = [];
  for (let n = 1; n <= 25; n++) list.push(issue(n, 'closed'));
  list.push(issue(101, 'open'));
  list.push(issue(102, 'open'));
  list.push(issue(103, 'open'));
  return list;
}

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
    hidden: Object.prototype.hasOwnProperty.call(attrs || {}, 'hidden'),
    disabled: !!(attrs && (attrs.disabled === '' || attrs.disabled === true || attrs.disabled === 'disabled')),
    textContent: '',
    className: '',
    value: '',
    scrollIntoViewCalls: [],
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
    scrollIntoView(opts) { node.scrollIntoViewCalls.push(opts || {}); },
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
  const pager = el('nav', { 'data-roadmap-pager': '', hidden: '' });
  pager.hidden = true;
  const prev = el('button', { 'data-roadmap-page': 'prev', disabled: '' });
  prev.disabled = true;
  prev.textContent = '上一頁';
  const status = el('span', { 'data-roadmap-page-status': '' });
  const next = el('button', { 'data-roadmap-page': 'next', disabled: '' });
  next.disabled = true;
  next.textContent = '下一頁';
  pager.appendChild(prev);
  pager.appendChild(status);
  pager.appendChild(next);
  const root = el('div', { id: 'roadmapBoard' });
  [headline, updated, list, pager, note, source, search, clear, empty, fOpen, fQueued, fClosed, fAll]
    .forEach((n) => root.appendChild(n));
  const doc = {
    body: el('body'),
    getElementById(id) { return id === 'roadmapBoard' ? root : null; },
    querySelectorAll() { return []; },
    addEventListener() {},
    createElement(tag) { return el(tag); }
  };
  return { doc, root, headline, list, pager, prev, next, status, search, clear, empty, fClosed, fAll, fOpen, fQueued };
}

function cardNumbers(list) {
  const nums = [];
  const walk = (n) => {
    if (n.className === 'roadmap-issue-num' && n.textContent) nums.push(n.textContent);
    (n.children || []).forEach(walk);
  };
  (list.children || []).forEach(walk);
  return nums;
}

function closedPayload() {
  return {
    success: true,
    openCount: 3,
    closedCount: 25,
    fetchedAt: Date.parse('2026-12-01T14:42:18Z'),
    source: 'https://github.com/p4774756/PunchClock/issues',
    issues: makeIssues()
  };
}

test('分頁切片：每頁 10 張，邊界會夾住頁碼', () => {
  assert.equal(Roadmap.ROADMAP_PAGE_SIZE, 10);
  assert.equal(Roadmap.roadmapPageCount(0), 0);
  assert.equal(Roadmap.roadmapPageCount(10), 1);
  assert.equal(Roadmap.roadmapPageCount(11), 2);
  assert.equal(Roadmap.roadmapPageCount(25), 3);
  assert.equal(Roadmap.clampRoadmapPage(0, 3), 1);
  assert.equal(Roadmap.clampRoadmapPage(-2, 3), 1);
  assert.equal(Roadmap.clampRoadmapPage(99, 3), 3);
  assert.equal(Roadmap.clampRoadmapPage(2, 0), 1);

  const empty = Roadmap.sliceRoadmapPage([], 1);
  assert.deepEqual(empty.items, []);
  assert.equal(empty.page, 1);
  assert.equal(empty.totalPages, 0);
  assert.equal(empty.hasPrev, false);
  assert.equal(empty.hasNext, false);

  const items = Array.from({ length: 25 }, (_, i) => i + 1);
  const p1 = Roadmap.sliceRoadmapPage(items, 1);
  assert.deepEqual(p1.items, items.slice(0, 10));
  assert.equal(p1.page, 1);
  assert.equal(p1.totalPages, 3);
  assert.equal(p1.hasPrev, false);
  assert.equal(p1.hasNext, true);

  const p2 = Roadmap.sliceRoadmapPage(items, 2);
  assert.deepEqual(p2.items, items.slice(10, 20));
  assert.equal(p2.hasPrev, true);
  assert.equal(p2.hasNext, true);

  const p3 = Roadmap.sliceRoadmapPage(items, 3);
  assert.deepEqual(p3.items, items.slice(20, 25));
  assert.equal(p3.hasPrev, true);
  assert.equal(p3.hasNext, false);
  assert.equal(Roadmap.roadmapPagerLabel(1, 3), '第 1 / 3 頁');
  assert.equal(Roadmap.roadmapPagerLabel(2, 3), '第 2 / 3 頁');
});

test('捲動行為：減少動態與 headless 用即時，其餘平滑', () => {
  assert.equal(Roadmap.roadmapScrollBehavior({ navigator: { webdriver: true } }), 'auto');
  assert.equal(Roadmap.roadmapScrollBehavior({
    navigator: {},
    matchMedia: () => ({ matches: true })
  }), 'auto');
  assert.equal(Roadmap.roadmapScrollBehavior({
    navigator: {},
    matchMedia: () => ({ matches: false })
  }), 'smooth');
  const calls = [];
  Roadmap.scrollRoadmapToTop({ scrollIntoView: (opts) => calls.push(opts) }, { navigator: { webdriver: true } });
  assert.equal(calls[0].behavior, 'auto');
  assert.equal(calls[0].block, 'start');
});

test('施工進度標記含上一頁／下一頁分頁列', () => {
  const js = readFileSync(join(publicRoot, 'js/roadmap-panel.js'), 'utf8');
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/roadmap.css'), 'utf8');
  assert.match(js, /ROADMAP_PAGE_SIZE = 10/);
  assert.match(html, /data-roadmap-pager/);
  assert.match(html, /data-roadmap-page="prev"/);
  assert.match(html, /上一頁/);
  assert.match(html, /下一頁/);
  assert.match(css, /\.roadmap-pager/);
  assert.match(css, /\.roadmap-page-btn/);
});

test('已完成清單每頁只畫 10 張，可上下頁切換並在邊界停用', () => {
  const dom = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    storage: OLDEST_FIRST, // #1322 這幾個分頁測試的資料是編號由小到大
    doc: dom.doc,
    win: { navigator: { webdriver: true } },
    fetch: () => Promise.reject(new Error('skip'))
  });
  roadmap.apply(closedPayload());
  // 預設沒有進行中時改看「待開發」，3 張，分頁列應隱藏
  assert.equal(dom.list.children.length, 3);
  assert.equal(dom.pager.hidden, true);
  assert.equal(dom.headline.textContent, '進行中 0 張 · 待開發 3 張 · 近期已完成 25 張');

  dom.fClosed.listeners.click[0]();
  assert.equal(dom.list.children.length, 10);
  assert.deepEqual(cardNumbers(dom.list), ['#1', '#2', '#3', '#4', '#5', '#6', '#7', '#8', '#9', '#10']);
  assert.equal(dom.pager.hidden, false);
  assert.equal(dom.status.textContent, '第 1 / 3 頁');
  assert.equal(dom.prev.disabled, true);
  assert.equal(dom.next.disabled, false);
  assert.equal(dom.headline.textContent, '進行中 0 張 · 待開發 3 張 · 近期已完成 25 張');

  const beforeNext = dom.list.scrollIntoViewCalls.length;
  dom.next.listeners.click[0]();
  assert.equal(dom.list.children.length, 10);
  assert.deepEqual(cardNumbers(dom.list), ['#11', '#12', '#13', '#14', '#15', '#16', '#17', '#18', '#19', '#20']);
  assert.equal(dom.status.textContent, '第 2 / 3 頁');
  assert.equal(dom.prev.disabled, false);
  assert.equal(dom.next.disabled, false);
  assert.ok(dom.list.scrollIntoViewCalls.length > beforeNext);
  assert.equal(dom.list.scrollIntoViewCalls.at(-1).behavior, 'auto');
  assert.equal(dom.list.children[0].attrs.target, '_blank');
  assert.equal(dom.list.children[0].attrs.href, 'https://github.com/p4774756/PunchClock/issues/11');

  dom.next.listeners.click[0]();
  assert.equal(dom.list.children.length, 5);
  assert.deepEqual(cardNumbers(dom.list), ['#21', '#22', '#23', '#24', '#25']);
  assert.equal(dom.status.textContent, '第 3 / 3 頁');
  assert.equal(dom.prev.disabled, false);
  assert.equal(dom.next.disabled, true);

  const pageBefore = dom.status.textContent;
  const countBefore = dom.list.scrollIntoViewCalls.length;
  dom.next.listeners.click[0]();
  assert.equal(dom.status.textContent, pageBefore);
  assert.equal(dom.list.scrollIntoViewCalls.length, countBefore);

  dom.prev.listeners.click[0]();
  assert.equal(dom.status.textContent, '第 2 / 3 頁');
  assert.deepEqual(cardNumbers(dom.list)[0], '#11');
});

test('只有一頁或 0 筆時隱藏分頁列', () => {
  const dom = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    doc: dom.doc,
    win: {},
    fetch: () => Promise.reject(new Error('skip'))
  });
  roadmap.apply({
    success: true,
    openCount: 2,
    closedCount: 0,
    issues: [issue(8, 'open'), issue(9, 'open')]
  });
  assert.equal(dom.list.children.length, 2);
  assert.equal(dom.pager.hidden, true);

  roadmap.apply({
    success: true,
    openCount: 0,
    closedCount: 0,
    issues: []
  });
  assert.equal(dom.list.children.length, 0);
  assert.equal(dom.pager.hidden, true);
});

test('切換篩選或輸入搜尋時頁碼重設回第 1 頁', () => {
  const dom = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    storage: OLDEST_FIRST, // #1322 這幾個分頁測試的資料是編號由小到大
    doc: dom.doc,
    win: { navigator: { webdriver: true } },
    fetch: () => Promise.reject(new Error('skip'))
  });
  roadmap.apply(closedPayload());
  dom.fClosed.listeners.click[0]();
  dom.next.listeners.click[0]();
  assert.equal(dom.status.textContent, '第 2 / 3 頁');

  dom.fAll.listeners.click[0]();
  assert.equal(dom.status.textContent, '第 1 / 3 頁');
  assert.deepEqual(cardNumbers(dom.list).slice(0, 4), ['#101', '#102', '#103', '#1']);
  assert.equal(dom.headline.textContent, '進行中 0 張 · 待開發 3 張 · 近期已完成 25 張');
  assert.equal(dom.list.children.length, 10);

  dom.next.listeners.click[0]();
  assert.equal(dom.status.textContent, '第 2 / 3 頁');
  dom.search.value = '進行事項 102';
  dom.search.listeners.input[0]();
  assert.equal(dom.list.children.length, 1);
  assert.deepEqual(cardNumbers(dom.list), ['#102']);
  assert.equal(dom.pager.hidden, true);

  dom.clear.listeners.click[0]();
  assert.equal(dom.status.textContent, '第 1 / 3 頁');
  assert.equal(dom.pager.hidden, false);
  assert.deepEqual(cardNumbers(dom.list)[0], '#101');

  dom.next.listeners.click[0]();
  dom.fOpen.listeners.click[0]();
  assert.equal(dom.list.children.length, 0);
  assert.equal(dom.pager.hidden, true);
  assert.equal(dom.empty.hidden, false);
  assert.equal(dom.empty.textContent, '目前沒有正在開發中的項目');
});

test('手機每頁 5 張、桌機每頁 10 張，縮放視窗會夾住頁碼', () => {
  assert.equal(Roadmap.ROADMAP_MOBILE_PAGE_SIZE, 5);
  assert.equal(Roadmap.roadmapPageSize({ innerWidth: 1280 }), 10);
  assert.equal(Roadmap.roadmapPageSize({ innerWidth: 640 }), 5);
  assert.equal(Roadmap.roadmapPageSize({ innerWidth: 390 }), 5);
  assert.equal(Roadmap.roadmapPageSize({
    matchMedia: (q) => ({ matches: String(q).includes('640') })
  }), 5);
  assert.equal(Roadmap.roadmapPageCount(11, 5), 3);
  const items = Array.from({ length: 11 }, (_, i) => i + 1);
  const mobile = Roadmap.sliceRoadmapPage(items, 2, 5);
  assert.deepEqual(mobile.items, [6, 7, 8, 9, 10]);
  assert.equal(mobile.totalPages, 3);

  const width = { value: 1280 };
  const listeners = {};
  const win = {
    navigator: { webdriver: true },
    get innerWidth() { return width.value; },
    matchMedia(q) {
      const max = /max-width:\s*(\d+)px/.exec(String(q));
      return { matches: !!(max && width.value <= Number(max[1])) };
    },
    addEventListener(ev, fn) { (listeners[ev] || (listeners[ev] = [])).push(fn); }
  };
  const dom = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    storage: OLDEST_FIRST, // #1322 這幾個分頁測試的資料是編號由小到大
    doc: dom.doc,
    win,
    fetch: () => Promise.reject(new Error('skip'))
  });
  const closed = [];
  for (let n = 1; n <= 25; n++) closed.push(issue(n, 'closed'));
  roadmap.apply({
    success: true,
    inProgressCount: 0,
    queuedCount: 0,
    openCount: 0,
    closedCount: 25,
    issues: closed
  });
  // 沒有進行中／待開發時預設看已完成
  assert.equal(dom.list.children.length, 10);
  assert.equal(dom.status.textContent, '第 1 / 3 頁');
  dom.next.listeners.click[0]();
  dom.next.listeners.click[0]();
  assert.equal(dom.status.textContent, '第 3 / 3 頁');
  assert.equal(dom.list.children.length, 5);

  width.value = 390;
  listeners.resize.forEach((fn) => fn());
  // 原第 3 頁在新的總頁數 5 之內，夾住後仍是第 3 頁（第 11–15 張）
  assert.equal(dom.list.children.length, 5);
  assert.equal(dom.status.textContent, '第 3 / 5 頁');
  assert.deepEqual(cardNumbers(dom.list), ['#11', '#12', '#13', '#14', '#15']);
  assert.equal(dom.prev.disabled, false);
  assert.equal(dom.next.disabled, false);
});

test('進行中與待開發徽章、排序、篩選與摘要', () => {
  const dom = fakeDom();
  const roadmap = Roadmap.createRoadmapController({
    doc: dom.doc,
    win: { navigator: { webdriver: true }, innerWidth: 1280 },
    fetch: () => Promise.reject(new Error('skip'))
  });
  roadmap.apply({
    success: true,
    inProgressCount: 2,
    queuedCount: 2,
    openCount: 4,
    closedCount: 1,
    issues: [
      { number: 1199, title: '待開發舊單', state: 'open', status: 'queued', active: false, updatedAt: '2026-12-01T10:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1199' },
      { number: 1220, title: '進行中舊單', state: 'open', status: 'in_progress', active: true, updatedAt: '2026-12-01T12:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1220' },
      { number: 1225, title: '進行中新單', state: 'open', status: 'in_progress', active: true, updatedAt: '2026-12-02T01:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1225' },
      { number: 1206, title: '待開發新單', state: 'open', status: 'queued', active: false, updatedAt: '2026-12-01T18:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1206' },
      { number: 1200, title: '已完成', state: 'closed', status: 'closed', active: false, updatedAt: '2026-12-01T08:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1200' }
    ]
  });
  assert.equal(dom.headline.textContent, '進行中 2 張 · 待開發 2 張 · 近期已完成 1 張');
  // 有進行中時預設看進行中，新到舊
  assert.deepEqual(cardNumbers(dom.list), ['#1225', '#1220']);
  const badges = [];
  const walk = (n) => {
    if (n.className && String(n.className).includes('roadmap-badge')) badges.push({ className: n.className, text: n.textContent });
    (n.children || []).forEach(walk);
  };
  (dom.list.children || []).forEach(walk);
  assert.equal(badges[0].text, '進行中');
  assert.ok(badges[0].className.includes('is-in_progress'));
  assert.equal(dom.pager.hidden, true);

  dom.fQueued.listeners.click[0]();
  assert.deepEqual(cardNumbers(dom.list), ['#1206', '#1199']);
  const queuedBadges = [];
  const walkQ = (n) => {
    if (n.className && String(n.className).includes('roadmap-badge')) queuedBadges.push(n);
    (n.children || []).forEach(walkQ);
  };
  (dom.list.children || []).forEach(walkQ);
  assert.equal(queuedBadges[0].textContent, '待開發');
  assert.ok(queuedBadges[0].className.includes('is-queued'));

  dom.fAll.listeners.click[0]();
  assert.deepEqual(cardNumbers(dom.list), ['#1225', '#1220', '#1206', '#1199', '#1200']);

  dom.fOpen.listeners.click[0]();
  // 再清成 0 筆進行中，友善空狀態
  roadmap.apply({
    success: true,
    inProgressCount: 0,
    queuedCount: 2,
    openCount: 2,
    closedCount: 0,
    issues: [
      { number: 1199, title: '待開發舊單', state: 'open', status: 'queued', updatedAt: '2026-12-01T10:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1199' },
      { number: 1206, title: '待開發新單', state: 'open', status: 'queued', updatedAt: '2026-12-01T18:00:00Z', htmlUrl: 'https://github.com/p4774756/PunchClock/issues/1206' }
    ]
  });
  assert.equal(dom.list.children.length, 0);
  assert.equal(dom.empty.hidden, false);
  assert.equal(dom.empty.textContent, '目前沒有正在開發中的項目');
  assert.equal(dom.headline.textContent, '進行中 0 張 · 待開發 2 張 · 近期已完成 0 張');
});
