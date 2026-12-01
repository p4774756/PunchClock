import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  STATUS_URL,
  STATUS_POLL_MS,
  WORKING_LABEL,
  IDLE_LABEL,
  stripConventionalCommitPrefix,
  parseIssueRef,
  formatItemLine,
  workItemsFromPublic,
  formatStatusBadge,
  eventHitsStatusBadge,
  eventHitsAquariumChrome,
  shouldDropFoodFromEvent,
  renderStatusBadge,
  mountAquariumStatus
} = await loadPublicModule('pixel-aquarium-status.js');

function publicBody(overrides = {}) {
  return {
    success: true,
    characters: {
      tiger: {
        status: '待命中',
        active: [],
        completedToday: [],
        ...(overrides.tiger || {})
      }
    },
    okiDirect: {
      active: false,
      items: [],
      queue: [],
      ...(overrides.okiDirect || {})
    }
  };
}

function badgeDom() {
  const doc = {
    createElement(name) {
      const el = {
        tagName: String(name).toUpperCase(),
        className: '',
        children: [],
        childNodes: [],
        textContent: '',
        hidden: false,
        disabled: false,
        attrs: {},
        ownerDocument: null,
        parent: null,
        setAttribute(k, v) { this.attrs[k] = String(v); if (k === 'hidden') this.hidden = true; },
        getAttribute(k) { return this.attrs[k]; },
        removeAttribute(k) { delete this.attrs[k]; if (k === 'hidden') this.hidden = false; },
        appendChild(node) {
          node.parent = this;
          this.children.push(node);
          this.childNodes.push(node);
          return node;
        },
        replaceChildren(...nodes) {
          this.children = [];
          this.childNodes = [];
          for (const n of nodes) this.appendChild(n);
        },
        querySelector(sel) {
          return walk(this, sel);
        }
      };
      if (name === 'li' || name === 'span') {
        // textContent setter used by renderer
      }
      return el;
    }
  };

  function walk(node, sel) {
    const match = (el) => {
      if (!el || !el.attrs) return false;
      if (sel.startsWith('[') && sel.endsWith(']')) {
        const key = sel.slice(1, -1);
        return Object.prototype.hasOwnProperty.call(el.attrs, key);
      }
      return false;
    };
    const queue = [node];
    while (queue.length) {
      const cur = queue.shift();
      if (match(cur)) return cur;
      for (const c of cur.children || []) queue.push(c);
    }
    return null;
  }

  const root = doc.createElement('aside');
  root.ownerDocument = doc;
  root.attrs['data-aquarium-status'] = '';
  root.classList = {
    state: new Set(['aq-status', 'is-idle']),
    toggle(name, on) {
      if (on) this.state.add(name);
      else this.state.delete(name);
    },
    contains(name) { return this.state.has(name); }
  };
  // classList.toggle used by render
  const toggle = doc.createElement('button');
  toggle.attrs['data-aquarium-status-toggle'] = '';
  const title = doc.createElement('span');
  title.attrs['data-aquarium-status-title'] = '';
  const note = doc.createElement('span');
  note.attrs['data-aquarium-status-note'] = '';
  const list = doc.createElement('ul');
  list.attrs['data-aquarium-status-list'] = '';
  root.appendChild(toggle);
  root.appendChild(title);
  root.appendChild(note);
  root.appendChild(list);
  // querySelector needs to search children - already does via walk from root
  root.querySelector = (sel) => walk(root, sel);
  root.classList.toggle = root.classList.toggle.bind(root.classList);
  return { doc, root, toggle, title, note, list };
}

test('公開端點與輪詢間隔', () => {
  assert.equal(STATUS_URL, '/api/office/public');
  assert.equal(STATUS_POLL_MS, 20000);
  assert.equal(WORKING_LABEL, 'Oki 上工中');
  assert.equal(IDLE_LABEL, 'Oki 待命中');
});

test('標題會拿掉 feat()/fix() 前綴並保留 #N', () => {
  assert.equal(parseIssueRef('#1204 App 清理'), 1204);
  assert.equal(stripConventionalCommitPrefix('#1204 feat(web): App 清理與介面微調'), '#1204 App 清理與介面微調');
  assert.equal(formatItemLine({
    issue: 1204,
    title: 'feat(web): App 清理與介面微調'
  }), '#1204 App 清理與介面微調');
});

test('待命中：沒有進行中任務時小卡極低調', () => {
  const view = formatStatusBadge(publicBody());
  assert.equal(view.active, false);
  assert.equal(view.title, 'Oki 待命中');
  assert.equal(view.note, '');
  assert.equal(view.items.length, 0);
  assert.equal(view.ariaLabel, 'Oki 待命中');
  assert.equal(formatStatusBadge(null).title, 'Oki 待命中');
});

test('上工中多張：合併 Oki 與四聖獸，顯示張數與最新單標題', () => {
  const body = publicBody({
    tiger: {
      status: '二聖獸結界展開中',
      active: [{
        issue: 1207,
        title: 'feat(web): 收合指針桌鐘',
        phrase: '收合指針桌鐘',
        chain: '青龍',
        since: '2026-12-01T13:00:00+08:00'
      }]
    },
    okiDirect: {
      active: true,
      note: '#1204 App 清理與介面微調',
      issue: 1204,
      issueUrl: 'https://github.com/p4774756/PunchClock/issues/1204',
      since: '2026-12-01T14:00:00+08:00',
      items: [{
        issue: 1204,
        note: '#1204 App 清理與介面微調',
        title: '#1204 App 清理與介面微調',
        issueUrl: 'https://github.com/p4774756/PunchClock/issues/1204',
        owner: '特助 Oki',
        since: '2026-12-01T14:00:00+08:00'
      }]
    }
  });
  const items = workItemsFromPublic(body);
  assert.equal(items.length, 2);
  assert.equal(items[0].issue, 1204);
  const view = formatStatusBadge(body);
  assert.equal(view.active, true);
  assert.equal(view.title, 'Oki 上工中 · 2 張');
  assert.equal(view.note, '#1204 App 清理與介面微調');
  assert.match(view.ariaLabel, /上工中 · 2 張/);
  assert.equal(view.items[1].ownerHint, '青龍');
  assert.equal(view.items[0].ownerHint, 'Oki');
});

test('只有一張時不顯示張數', () => {
  const view = formatStatusBadge(publicBody({
    okiDirect: {
      active: true,
      issue: 1209,
      note: '#1209 水族箱加入 Oki 上工中狀態卡',
      items: [{ issue: 1209, note: '#1209 水族箱加入 Oki 上工中狀態卡', owner: '特助 Oki' }]
    }
  }));
  assert.equal(view.title, 'Oki 上工中');
  assert.equal(view.note, '#1209 水族箱加入 Oki 上工中狀態卡');
  assert.equal(view.count, 1);
});

test('已完成的單不會再出現在進行中清單', () => {
  const view = formatStatusBadge(publicBody({
    tiger: {
      status: '待命中',
      active: [{ issue: 1202, title: '像素水族箱' }],
      completedToday: [{ issue: 1202 }]
    }
  }));
  assert.equal(view.active, false);
  assert.equal(view.items.length, 0);
});

test('渲染上工中小卡，危險字元走 textContent 不會變成標籤', () => {
  const { root, title, note, list, toggle } = badgeDom();
  const view = formatStatusBadge(publicBody({
    okiDirect: {
      active: true,
      issue: 1204,
      note: '#1204 App 清理 <script>alert(1)</script>',
      items: [{
        issue: 1204,
        note: '#1204 App 清理 <script>alert(1)</script>',
        owner: '特助 Oki',
        since: '2026-12-01T14:00:00+08:00'
      }]
    },
    tiger: {
      status: '青龍結界展開中',
      active: [{ issue: 1207, title: '收合指針桌鐘', chain: '青龍', since: '2026-12-01T13:00:00+08:00' }]
    }
  }));
  renderStatusBadge(root, view, { expanded: false });
  assert.equal(root.classList.contains('is-on'), true);
  assert.equal(title.textContent, 'Oki 上工中 · 2 張');
  assert.equal(note.textContent, '#1204 App 清理 <script>alert(1)</script>');
  assert.equal(note.hidden, false);
  assert.equal(list.hidden, true);
  assert.equal(toggle.attrs['aria-expanded'], 'false');

  renderStatusBadge(root, view, { expanded: true });
  assert.equal(list.hidden, false);
  assert.equal(list.children.length, 2);
  const joined = list.children.map((li) => {
    return li.children.map((c) => c.textContent).join(' ').replace(/\s+/g, ' ').trim();
  }).join(' | ');
  assert.match(joined, /#1204 App 清理 <script>alert\(1\)<\/script>/);
  assert.equal(list.children.some((li) => li.children.some((c) => c.tagName === 'SCRIPT')), false);
  assert.match(joined, /青龍/);
  assert.equal(toggle.attrs['aria-expanded'], 'true');
  assert.equal(toggle.disabled, false);
});

test('點擊狀態卡本身要攔下來，不可灑飼料', () => {
  const badge = { closest(sel) { return sel === '[data-aquarium-status]' ? this : null; } };
  const canvas = { closest() { return null; } };
  const evBadge = { target: badge, stopPropagation() { evBadge.stopped = true; } };
  const evCanvas = { target: canvas, stopPropagation() { evCanvas.stopped = true; } };
  assert.equal(eventHitsStatusBadge(evBadge), true);
  assert.equal(shouldDropFoodFromEvent(evBadge), false);
  assert.equal(shouldDropFoodFromEvent(evCanvas), true);
  assert.equal(shouldDropFoodFromEvent({ target: null }), true);
});

test('點擊下載、齒輪或喇叭圖示也不可灑飼料', () => {
  const hit = (attr) => ({
    target: { closest(sel) { return sel === attr ? this : null; } }
  });
  assert.equal(eventHitsAquariumChrome(hit('[data-aquarium-download]')), true);
  assert.equal(shouldDropFoodFromEvent(hit('[data-aquarium-download]')), false);
  assert.equal(eventHitsAquariumChrome(hit('[data-aquarium-gear]')), true);
  assert.equal(shouldDropFoodFromEvent(hit('[data-aquarium-gear]')), false);
  assert.equal(eventHitsAquariumChrome(hit('[data-aquarium-speaker]')), true);
  assert.equal(shouldDropFoodFromEvent(hit('[data-aquarium-speaker]')), false);
  assert.equal(eventHitsAquariumChrome(hit('[data-aquarium-corner]')), true);
  assert.equal(shouldDropFoodFromEvent(hit('[data-aquarium-corner]')), false);
  assert.equal(eventHitsAquariumChrome(hit('[data-aquarium-book]')), false);
  assert.equal(eventHitsAquariumChrome(hit('[data-aquarium-drawer]')), false);
  assert.equal(eventHitsAquariumChrome(hit('[data-aquarium-overlay]')), true);
  assert.equal(shouldDropFoodFromEvent(hit('[data-aquarium-overlay]')), false);
});

test('掛上小卡後會立刻抓一次狀態，點擊切換清單且會 stopPropagation', async () => {
  const { doc, root, toggle } = badgeDom();
  const listeners = new Map();
  root.addEventListener = (type, fn) => { listeners.set('root:' + type, fn); };
  root.removeEventListener = () => {};
  toggle.addEventListener = (type, fn) => { listeners.set('toggle:' + type, fn); };
  toggle.removeEventListener = () => {};
  const body = publicBody({
    okiDirect: {
      active: true,
      issue: 1204,
      note: '#1204 App 清理與介面微調',
      items: [{ issue: 1204, note: '#1204 App 清理與介面微調', owner: '特助 Oki', since: '2026-12-01T14:00:00+08:00' }]
    },
    tiger: {
      status: '青龍結界展開中',
      active: [{ issue: 1207, title: '收合指針桌鐘', chain: '青龍', since: '2026-12-01T13:00:00+08:00' }]
    }
  });
  let fetches = 0;
  const fakeWin = {
    addEventListener() {},
    removeEventListener() {},
    setInterval() { return 1; },
    clearInterval() {},
    fetch: async () => {
      fetches += 1;
      return { ok: true, json: async () => body };
    }
  };
  doc.querySelector = (sel) => sel === '[data-aquarium-status]' ? root : null;
  const mounted = mountAquariumStatus({
    doc,
    win: fakeWin,
    fetchFn: fakeWin.fetch,
    intervalMs: 20000
  });
  await mounted.refresh();
  assert.equal(fetches >= 1, true, '要立刻抓一次狀態');
  assert.equal(mounted.getView().title, 'Oki 上工中 · 2 張');
  assert.equal(mounted.isExpanded(), false);

  const ev = {
    stopped: false,
    prevented: false,
    stopPropagation() { this.stopped = true; },
    preventDefault() { this.prevented = true; }
  };
  listeners.get('toggle:click')(ev);
  assert.equal(ev.stopped, true);
  assert.equal(ev.prevented, true);
  assert.equal(mounted.isExpanded(), true);
  assert.equal(root.querySelector('[data-aquarium-status-list]').hidden, false);
  listeners.get('toggle:click')(ev);
  assert.equal(mounted.isExpanded(), false);
  mounted.stop();
});
