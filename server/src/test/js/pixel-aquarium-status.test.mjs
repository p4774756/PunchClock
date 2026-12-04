import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

const {
  STATUS_URL,
  STATUS_POLL_MS,
  WORKING_LABEL,
  IDLE_LABEL,
  OKI_POSE,
  OKI_IDLE_POSE_KEYS,
  OKI_ALL_POSE_KEYS,
  OKI_IDLE_CYCLE_MIN_MS,
  OKI_IDLE_CYCLE_MAX_MS,
  OKI_DONE_BURST_MS,
  OKI_MANUAL_HOLD_MS,
  OKI_PORTRAIT,
  OKI_PORTRAIT_KEYS,
  OKI_PORTRAIT_CYCLE_MS,
  cacheQueryFromSrc,
  isPortraitKey,
  randomPortraitKey,
  nextPortraitKey,
  poseSrc,
  poseKeyFromSrc,
  nextPoseKey,
  latestCompletionMs,
  isCompletedRecently,
  resolveOkiPoseKey,
  prefersReducedMotion,
  nextIdleCycleDelay,
  preloadOkiPoses,
  applyOkiPose,
  stripConventionalCommitPrefix,
  parseIssueRef,
  formatItemLine,
  workItemsFromPublic,
  formatStatusBadge,
  eventHitsStatusBadge,
  eventHitsAquariumChrome,
  shouldDropFoodFromEvent,
  renderStatusBadge,
  statusDetailRows,
  hasStatusDetails,
  formatDuration,
  completedRowsFromPublic,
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

  assert.equal(note.attrs.title, '#1204 App 清理 <script>alert(1)</script>', '小卡截斷時要有完整 title');

  renderStatusBadge(root, view, { expanded: true });
  assert.equal(list.hidden, false);
  const joined = list.children.map((li) => {
    return li.children.map((c) => c.textContent).join(' ').replace(/\s+/g, ' ').trim();
  }).join(' | ');
  // 展開卡只放新資訊：長標題才在第一列完整換行一次，另一張同時進行的單另列
  assert.equal(joined.split('#1204').length - 1, 1);
  assert.match(list.children[0].className, /aq-status-row-title/);
  assert.equal(list.children[0].children[0].textContent, '#1204 App 清理 <script>alert(1)</script>');
  assert.match(joined, /青龍 #1207 收合指針桌鐘/);
  assert.match(joined, /今天完成 0 張/);
  assert.equal(list.children.some((li) => li.children.some((c) => c.tagName === 'SCRIPT')), false);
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

test('姿勢路徑與輪換順序', () => {
  assert.equal(OKI_POSE.default, '/img/oki-avatar.webp');
  assert.equal(OKI_POSE.idle, '/img/oki-pose-idle.webp');
  assert.equal(OKI_POSE.coffee, '/img/oki-pose-coffee.webp');
  assert.equal(OKI_POSE.working, '/img/oki-pose-working.webp');
  assert.equal(OKI_POSE.done, '/img/oki-pose-done.webp');
  assert.deepEqual([...OKI_IDLE_POSE_KEYS], ['default', 'idle', 'coffee']);
  assert.deepEqual([...OKI_ALL_POSE_KEYS], ['default', 'idle', 'coffee', 'working', 'done']);
  assert.equal(cacheQueryFromSrc('/img/oki-avatar.webp?v=abc'), '?v=abc');
  assert.equal(poseSrc('working', '?v=abc'), '/img/oki-pose-working.webp?v=abc');
  assert.equal(poseKeyFromSrc('/img/oki-pose-coffee.webp?v=1'), 'coffee');
  assert.equal(poseKeyFromSrc('/unknown.png'), 'default');
  assert.equal(nextPoseKey('default', OKI_IDLE_POSE_KEYS), 'idle');
  assert.equal(nextPoseKey('coffee', OKI_IDLE_POSE_KEYS), 'default');
  assert.equal(nextPoseKey('done', OKI_ALL_POSE_KEYS), 'default');
  assert.equal(OKI_IDLE_CYCLE_MIN_MS, 45000);
  assert.equal(OKI_IDLE_CYCLE_MAX_MS, 90000);
  assert.equal(OKI_DONE_BURST_MS, 10 * 60 * 1000);
  assert.equal(OKI_MANUAL_HOLD_MS, 20000);
  assert.equal(nextIdleCycleDelay(() => 0), 45000);
  assert.equal(nextIdleCycleDelay(() => 1), 90000);
});

test('三張寫實肖像路徑、隨機起始與輪播順序', () => {
  assert.equal(OKI_PORTRAIT.blouse, '/img/oki-portrait-blouse.webp');
  assert.equal(OKI_PORTRAIT.shirt, '/img/oki-portrait-shirt.webp');
  assert.equal(OKI_PORTRAIT.blazer, '/img/oki-portrait-blazer.webp');
  assert.deepEqual([...OKI_PORTRAIT_KEYS], ['blouse', 'shirt', 'blazer']);
  assert.equal(OKI_PORTRAIT_CYCLE_MS, 45000);
  assert.equal(isPortraitKey('shirt'), true);
  assert.equal(isPortraitKey('working'), false);
  assert.equal(poseSrc('shirt', '?v=abc'), '/img/oki-portrait-shirt.webp?v=abc');
  assert.equal(poseKeyFromSrc('/img/oki-portrait-blazer.webp?v=1'), 'blazer');
  assert.equal(nextPortraitKey('blouse'), 'shirt');
  assert.equal(nextPortraitKey('shirt'), 'blazer');
  assert.equal(nextPortraitKey('blazer'), 'blouse');
  assert.equal(nextPortraitKey('done'), 'shirt');
  assert.equal(randomPortraitKey(() => 0), 'blouse');
  assert.equal(randomPortraitKey(() => 0.5), 'shirt');
  assert.equal(randomPortraitKey(() => 1), 'blazer');
});

test('姿勢選擇：上工中、剛完成、待命輪播肖像與手動優先', () => {
  const now = Date.parse('2026-12-02T12:00:00+08:00');
  assert.equal(resolveOkiPoseKey({ active: true, now, portraitKey: 'shirt' }), 'shirt');
  assert.equal(resolveOkiPoseKey({ active: true, now }), 'blouse');
  assert.equal(resolveOkiPoseKey({
    active: false,
    completedRecently: true,
    portraitKey: 'shirt',
    now
  }), 'done');
  assert.equal(resolveOkiPoseKey({
    active: false,
    doneUntil: now + 1000,
    portraitKey: 'blazer',
    now
  }), 'done');
  assert.equal(resolveOkiPoseKey({
    active: false,
    doneUntil: now - 1,
    portraitKey: 'blazer',
    now
  }), 'blazer');
  assert.equal(resolveOkiPoseKey({ active: false, now }), 'blouse');
  assert.equal(resolveOkiPoseKey({
    active: true,
    portraitKey: 'blouse',
    manualKey: 'blazer',
    manualUntil: now + 1000,
    now
  }), 'blazer');
  assert.equal(resolveOkiPoseKey({
    active: true,
    portraitKey: 'shirt',
    manualKey: 'coffee',
    manualUntil: now + 1000,
    now
  }), 'coffee');
  assert.equal(resolveOkiPoseKey({
    active: true,
    portraitKey: 'shirt',
    manualKey: 'coffee',
    manualUntil: now,
    now
  }), 'shirt');
});

test('10 分鐘內的 completedToday.at 會標成剛收尾', () => {
  const now = Date.parse('2026-12-02T12:00:00+08:00');
  const recent = publicBody({
    tiger: {
      status: '待命中',
      completedToday: [{ issue: 1246, at: '2026-12-02T11:55:00+08:00' }]
    }
  });
  const stale = publicBody({
    tiger: {
      status: '待命中',
      completedToday: [{ issue: 1246, at: '2026-12-02T11:49:00+08:00' }]
    }
  });
  assert.equal(isCompletedRecently(recent, now), true);
  assert.equal(latestCompletionMs(recent), Date.parse('2026-12-02T11:55:00+08:00'));
  const recentView = formatStatusBadge(recent, now);
  assert.equal(recentView.active, false);
  assert.equal(recentView.recentlyDone, true);
  assert.equal(isCompletedRecently(stale, now), false);
  assert.equal(formatStatusBadge(stale, now).recentlyDone, false);
  assert.equal(formatStatusBadge(publicBody({
    tiger: { completedToday: [{ issue: 1202 }] }
  }), now).recentlyDone, false);
});

test('待命時按鈕不可 disabled，頭像可換圖', () => {
  const { root, toggle } = badgeDom();
  const avatar = root.ownerDocument.createElement('img');
  avatar.attrs['data-aquarium-avatar'] = '';
  avatar.src = '/img/oki-avatar.webp?v=test';
  avatar.setAttribute('src', '/img/oki-avatar.webp?v=test');
  root.appendChild(avatar);
  renderStatusBadge(root, formatStatusBadge(publicBody()), { expanded: false });
  assert.equal(toggle.disabled, false);
  applyOkiPose(root, 'idle', '?v=test');
  assert.equal(avatar.getAttribute('src'), '/img/oki-pose-idle.webp?v=test');
});

test('prefers-reduced-motion 與預載姿勢圖', () => {
  assert.equal(prefersReducedMotion({ matchMedia: (q) => ({ matches: /prefers-reduced-motion/.test(q) }) }), true);
  assert.equal(prefersReducedMotion({ matchMedia: () => ({ matches: false }) }), false);
  assert.equal(prefersReducedMotion({}), false);
  const loaded = [];
  function FakeImage() {
    this.src = '';
    loaded.push(this);
  }
  preloadOkiPoses('?v=q', FakeImage);
  assert.deepEqual(loaded.map((im) => im.src), [
    '/img/oki-portrait-blouse.webp?v=q',
    '/img/oki-portrait-shirt.webp?v=q',
    '/img/oki-portrait-blazer.webp?v=q',
    '/img/oki-pose-idle.webp?v=q',
    '/img/oki-pose-coffee.webp?v=q',
    '/img/oki-pose-working.webp?v=q',
    '/img/oki-pose-done.webp?v=q'
  ]);
});

function poseBadgeDom() {
  const ctx = badgeDom();
  const { doc, root, toggle } = ctx;
  const avatar = doc.createElement('img');
  avatar.attrs['data-aquarium-avatar'] = '';
  avatar.src = '/img/oki-avatar.webp?v=test';
  avatar.setAttribute('src', '/img/oki-avatar.webp?v=test');
  const avatarLg = doc.createElement('img');
  avatarLg.attrs['data-aquarium-avatar-lg'] = '';
  avatarLg.src = '/img/oki-avatar.webp?v=test';
  avatarLg.setAttribute('src', '/img/oki-avatar.webp?v=test');
  root.appendChild(avatar);
  root.appendChild(avatarLg);
  const listeners = new Map();
  root.addEventListener = (type, fn) => { listeners.set('root:' + type, fn); };
  root.removeEventListener = () => {};
  toggle.addEventListener = (type, fn) => { listeners.set('toggle:' + type, fn); };
  toggle.removeEventListener = () => {};
  avatar.addEventListener = (type, fn) => { listeners.set('avatar:' + type, fn); };
  avatar.removeEventListener = () => {};
  avatarLg.addEventListener = (type, fn) => { listeners.set('avatarLg:' + type, fn); };
  avatarLg.removeEventListener = () => {};
  doc.querySelector = (sel) => sel === '[data-aquarium-status]' ? root : null;
  return { ...ctx, avatar, avatarLg, listeners };
}

test('掛上後：上工中隨機顯示寫實肖像，小卡與展開頭像同步，收尾後恢復輪播', async () => {
  const { doc, root, avatar, avatarLg, listeners } = poseBadgeDom();
  const timeouts = [];
  let now = Date.parse('2026-12-02T12:00:00+08:00');
  let body = publicBody({
    okiDirect: {
      active: true,
      issue: 1248,
      note: '#1248 姿勢切換',
      items: [{ issue: 1248, note: '#1248 姿勢切換', owner: '特助 Oki' }]
    }
  });
  const fakeWin = {
    addEventListener() {},
    removeEventListener() {},
    setInterval() { return 1; },
    clearInterval() {},
    setTimeout(fn, ms) {
      const id = timeouts.length + 1;
      timeouts.push({ id, fn, ms });
      return id;
    },
    clearTimeout(id) {
      const i = timeouts.findIndex((t) => t.id === id);
      if (i >= 0) timeouts.splice(i, 1);
    },
    matchMedia() { return { matches: false }; },
    fetch: async () => ({ ok: true, json: async () => body })
  };
  const mounted = mountAquariumStatus({
    doc,
    win: fakeWin,
    fetchFn: fakeWin.fetch,
    intervalMs: 20000,
    nowFn: () => now,
    randomFn: () => 0,
    ImageCtor: function FakeImage() { this.src = ''; }
  });
  await mounted.refresh();
  assert.equal(mounted.getPoseKey(), 'blouse');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-blouse.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-blouse.webp?v=test');
  const firstCycle = timeouts.find((t) => t.ms === OKI_PORTRAIT_CYCLE_MS);
  assert.equal(!!firstCycle, true, '上工中應排程 45 秒肖像輪播');

  // 狀態輪詢不應重設 45 秒輪播截止時間
  const beforePoll = timeouts.filter((t) => t.ms === OKI_PORTRAIT_CYCLE_MS).length;
  now += 20000;
  await mounted.refresh();
  const remaining = timeouts.find((t) => t.ms === 25000);
  assert.equal(!!remaining, true, '輪詢後應剩下 25 秒就輪到下一張');
  assert.equal(mounted.getPoseKey(), 'blouse');

  now += 25000;
  remaining.fn();
  assert.equal(mounted.getPoseKey(), 'shirt');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-shirt.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-shirt.webp?v=test');

  body = publicBody();
  await mounted.refresh();
  assert.equal(mounted.getView().active, false);
  assert.equal(mounted.getPoseKey(), 'done');
  assert.equal(avatar.getAttribute('src'), '/img/oki-pose-done.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-pose-done.webp?v=test');

  now += OKI_DONE_BURST_MS;
  const pending = timeouts.slice();
  for (const t of pending) t.fn();
  assert.equal(mounted.getPoseKey(), 'shirt');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-shirt.webp?v=test');

  const cycle = timeouts.find((t) => t.ms === OKI_PORTRAIT_CYCLE_MS);
  assert.equal(!!cycle, true, '待命應排程 45 秒肖像輪播');
  now += OKI_PORTRAIT_CYCLE_MS;
  cycle.fn();
  assert.equal(mounted.getPoseKey(), 'blazer');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-blazer.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-blazer.webp?v=test');
  mounted.stop();
  assert.equal(timeouts.length, 0, 'stop 後應清掉肖像輪播計時器');
});

test('點頭像立刻切下一張寫實肖像，小卡與展開頭像同步，並重設輪播計時', async () => {
  const { doc, root, toggle, avatar, avatarLg, listeners } = poseBadgeDom();
  const timeouts = [];
  const now = { t: Date.parse('2026-12-02T12:00:00+08:00') };
  const body = publicBody({
    okiDirect: {
      active: true,
      issue: 1378,
      note: '#1378 肖像輪播',
      items: [{ issue: 1378, note: '#1378 肖像輪播', owner: '特助 Oki' }]
    }
  });
  const fakeWin = {
    addEventListener() {},
    removeEventListener() {},
    setInterval() { return 1; },
    clearInterval() {},
    setTimeout(fn, ms) {
      const id = timeouts.length + 1;
      timeouts.push({ id, fn, ms });
      return id;
    },
    clearTimeout(id) {
      const i = timeouts.findIndex((t) => t.id === id);
      if (i >= 0) timeouts.splice(i, 1);
    },
    matchMedia() { return { matches: false }; },
    fetch: async () => ({ ok: true, json: async () => body })
  };
  const mounted = mountAquariumStatus({
    doc,
    win: fakeWin,
    fetchFn: fakeWin.fetch,
    intervalMs: 20000,
    nowFn: () => now.t,
    randomFn: () => 0,
    ImageCtor: function FakeImage() { this.src = ''; }
  });
  await mounted.refresh();
  assert.equal(mounted.getPoseKey(), 'blouse');
  assert.equal(toggle.disabled, false);
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-blouse.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-blouse.webp?v=test');

  const ev = {
    stopped: false,
    prevented: false,
    stopPropagation() { this.stopped = true; },
    stopImmediatePropagation() { this.stopped = true; },
    preventDefault() { this.prevented = true; }
  };
  listeners.get('avatar:click')(ev);
  assert.equal(ev.stopped, true);
  assert.equal(ev.prevented, true);
  assert.equal(mounted.getPoseKey(), 'shirt');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-shirt.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-shirt.webp?v=test');

  listeners.get('avatarLg:click')(ev);
  assert.equal(mounted.getPoseKey(), 'blazer');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-blazer.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-blazer.webp?v=test');

  listeners.get('avatar:click')(ev);
  assert.equal(mounted.getPoseKey(), 'blouse');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-blouse.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-blouse.webp?v=test');

  // 點擊後 20 秒手動保留期間，到期後繼續從當前肖像排 45 秒輪播
  const hold = timeouts.find((t) => t.ms === OKI_MANUAL_HOLD_MS);
  assert.equal(!!hold, true, '應排程手動保留到期');
  now.t += OKI_MANUAL_HOLD_MS;
  hold.fn();
  assert.equal(mounted.getPoseKey(), 'blouse');
  const cycle = timeouts.find((t) => t.ms === OKI_PORTRAIT_CYCLE_MS - OKI_MANUAL_HOLD_MS);
  assert.equal(!!cycle, true, '手動保留結束後應接上剩餘的輪播時間');
  now.t += (OKI_PORTRAIT_CYCLE_MS - OKI_MANUAL_HOLD_MS);
  cycle.fn();
  assert.equal(mounted.getPoseKey(), 'shirt');
  assert.equal(avatar.getAttribute('src'), '/img/oki-portrait-shirt.webp?v=test');
  assert.equal(avatarLg.getAttribute('src'), '/img/oki-portrait-shirt.webp?v=test');
  mounted.stop();
});

test('reduced motion 時仍顯示隨機肖像但不自動輪播', async () => {
  const { doc, root } = poseBadgeDom();
  const timeouts = [];
  const body = publicBody();
  const fakeWin = {
    addEventListener() {},
    removeEventListener() {},
    setInterval() { return 1; },
    clearInterval() {},
    setTimeout(fn, ms) {
      const id = timeouts.length + 1;
      timeouts.push({ id, fn, ms });
      return id;
    },
    clearTimeout(id) {
      const i = timeouts.findIndex((t) => t.id === id);
      if (i >= 0) timeouts.splice(i, 1);
    },
    matchMedia: (q) => ({ matches: /prefers-reduced-motion/.test(q) }),
    fetch: async () => ({ ok: true, json: async () => body })
  };
  const mounted = mountAquariumStatus({
    doc,
    win: fakeWin,
    fetchFn: fakeWin.fetch,
    nowFn: () => Date.parse('2026-12-02T12:00:00+08:00'),
    randomFn: () => 0,
    ImageCtor: function FakeImage() { this.src = ''; }
  });
  await mounted.refresh();
  assert.equal(mounted.getPoseKey(), 'blouse');
  assert.equal(timeouts.some((t) => t.ms >= OKI_PORTRAIT_CYCLE_MS || t.ms >= OKI_IDLE_CYCLE_MIN_MS), false);
  mounted.stop();
});

test('#1326 展開卡：已做多久、今天完成幾張、最近完成 3 張與最後心跳（皆為新資訊）', () => {
  const now = Date.parse('2026-12-05T03:00:00+08:00');
  const body = publicBody({
    okiDirect: {
      active: true,
      issue: 1326,
      note: '#1326 水族箱 Oki 小卡',
      since: '2026-12-05T02:35:00+08:00',
      lastBeat: '2026-12-05T02:58:00+08:00',
      items: [{ issue: 1326, note: '#1326 水族箱 Oki 小卡', owner: '特助 Oki', since: '2026-12-05T02:35:00+08:00' }]
    },
    tiger: {
      completedToday: [
        { issue: 1309, title: '請我喝咖啡按鈕', at: '2026-12-05T02:12:00+08:00' },
        { issue: 1323, title: '網站版本與最後連線時間', at: '2026-12-05T02:50:00+08:00' },
        { issue: 1306, title: '寶箱與貝殼燈互動', at: '2026-12-05T01:40:00+08:00' },
        { issue: 1305, title: '寄居蟹', at: '2026-12-05T01:00:00+08:00' }
      ]
    }
  });
  const view = formatStatusBadge(body, now);
  assert.equal(view.doneToday, 4);
  assert.deepEqual(view.recentDone.map((r) => r.issue), [1323, 1309, 1306]);
  const rows = statusDetailRows(view);
  const text = rows.map((r) => (r.label + ' ' + r.text).trim());
  assert.equal(text[0], '這張已做 25 分鐘');
  assert.match(rows[0].title, /開始於 2026\/12\/05 02:35 台北/);
  assert.ok(text.includes('今天完成 4 張'));
  assert.ok(text.includes('10 分鐘前 #1323 網站版本與最後連線時間'));
  assert.equal(rows.filter((r) => r.kind === 'done').length, 3);
  const beat = rows.find((r) => r.label === '最後心跳');
  assert.equal(beat.text, '2 分鐘前');
  assert.equal(beat.title, '2026/12/05 02:58 台北');
  assert.equal(text.some((t) => t.includes('#1326')), false, '主單不重複出現在展開卡');
});

test('#1326 收合／展開狀態：待命但今天有完成也能點開；什麼都沒有就不展開', () => {
  const { root, list, toggle } = badgeDom();
  const empty = formatStatusBadge(publicBody(), Date.now());
  assert.equal(hasStatusDetails(empty), false);
  renderStatusBadge(root, empty, { expanded: true });
  assert.equal(list.hidden, true);
  assert.equal(toggle.attrs['aria-expanded'], 'false');
  assert.equal(root.classList.contains('is-open'), false);

  const idle = formatStatusBadge(publicBody({
    okiDirect: { active: false, lastBeat: new Date(Date.now() - 3 * 3600 * 1000).toISOString() },
    tiger: { completedToday: [{ issue: 1323, title: '版本標籤', at: new Date(Date.now() - 3 * 3600 * 1000).toISOString() }] }
  }), Date.now());
  assert.equal(idle.active, false);
  assert.equal(hasStatusDetails(idle), true);
  renderStatusBadge(root, idle, { expanded: true });
  assert.equal(list.hidden, false);
  assert.equal(root.classList.contains('is-open'), true);
  const joined = list.children.map((li) => li.children.map((c) => c.textContent).join(' ')).join(' | ');
  assert.match(joined, /今天完成 1 張/);
  assert.match(joined, /最後心跳 3 小時前/);
  assert.doesNotMatch(joined, /這張已做/);
  renderStatusBadge(root, idle, { expanded: false });
  assert.equal(list.hidden, true);
  assert.equal(list.children.length, 0);
});

test('#1326 長標題：小卡加 title 提示，展開列保留完整文字', () => {
  const { root, note } = badgeDom();
  const longTitle = '#1301 像素水族箱 2.5D 景深升級：遠中近三層分層、微視差與水體層次光束，潛水艇第一人稱與多人同看';
  const view = formatStatusBadge(publicBody({
    okiDirect: { active: true, issue: 1301, note: longTitle, items: [{ issue: 1301, note: longTitle, owner: '特助 Oki' }] }
  }), Date.now());
  renderStatusBadge(root, view, { expanded: false });
  assert.equal(note.textContent, longTitle);
  assert.equal(note.attrs.title, longTitle);
  const detail = statusDetailRows(view);
  assert.equal(detail[0].kind, 'title');
  assert.equal(detail[0].text, longTitle, '展開卡第一列完整顯示長標題');
  const short = formatStatusBadge(publicBody({
    okiDirect: { active: true, issue: 1326, note: '#1326 小卡', items: [{ issue: 1326, note: '#1326 小卡', owner: '特助 Oki' }] }
  }), Date.now());
  assert.equal(statusDetailRows(short).some((r) => r.kind === 'title'), false, '短標題不重複');
  const rows = completedRowsFromPublic({ completedToday: [{ issue: 1301, title: longTitle, at: Date.now() }] });
  assert.equal(rows[0].title.endsWith('多人同看'), true);
});

test('#1326 時長格式', () => {
  assert.equal(formatDuration(30 * 1000), '不到 1 分鐘');
  assert.equal(formatDuration(12 * 60000), '12 分鐘');
  assert.equal(formatDuration(65 * 60000), '1 小時 5 分');
  assert.equal(formatDuration(120 * 60000), '2 小時');
});

test('#1326 展開卡：特助上一張標「上一張」，不當成同時進行', async () => {
  const status = await loadPublicModule('pixel-aquarium-status.js');
  const rows = status.statusDetailRows({
    active: true,
    now: 1_800_000_000_000,
    note: '#1299 復活獨立經絡頁',
    primarySince: 1_800_000_000_000 - 60000,
    items: [
      { issue: 1299, note: '#1299 復活獨立經絡頁', ownerHint: 'Oki' },
      { issue: 1301, note: '#1301 水族箱 2.5D 景深與微視差', ownerHint: 'Oki' },
      { issue: 900, note: '#900 別條線', ownerHint: '青龍' }
    ],
    doneToday: 0,
    recentDone: [],
    lastBeatAt: 1_800_000_000_000 - 60000
  });
  const items = rows.filter((r) => r.kind === 'item');
  assert.equal(items[0].label, '上一張');
  assert.match(items[0].text, /#1301/);
  assert.equal(items[1].label, '青龍');
});

test('#1326 展開卡 CSS：卡片不再用固定比例高度加 overflow:hidden 裁切', () => {
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  const card = /\n\.aq-status \{([^}]*)\}/.exec(css);
  assert.ok(card, '找不到 .aq-status');
  assert.doesNotMatch(card[1], /overflow:\s*hidden/);
  assert.doesNotMatch(card[1], /42vh/);
  assert.match(card[1], /max-height:/);
  const list = /\n\.aq-status-list \{([^}]*)\}/.exec(css);
  assert.ok(list);
  assert.match(list[1], /overflow-y:\s*auto/);
  assert.match(list[1], /min-height:\s*0/);
  assert.match(css, /\.aq-status-panel\[hidden\]\s*\{\s*display:\s*none/);
});

test('#1326 待做清單：排除進行中與 Oki 手上的單，依施工順序取前 3 張', async () => {
  const status = await loadPublicModule('pixel-aquarium-status.js');
  const doc = {
    success: true,
    issues: [
      { number: 1301, title: '#1301 景深', state: 'open', status: 'queued' },
      { number: 1299, title: '經絡頁', state: 'open', status: 'in_progress', active: true },
      { number: 1297, title: '內網伺服器', state: 'open', status: 'queued', order: 2 },
      { number: 1290, title: '舊的', state: 'open', status: 'queued' },
      { number: 1295, title: '先做這個', state: 'open', status: 'queued', order: 1 },
      { number: 1280, title: '已關', state: 'closed', status: 'closed' },
      { number: 1288, title: '手上這張', state: 'open', status: 'queued', order: 3 },
      { number: 1291, title: '另一個', state: 'open', status: 'queued', order: 3 }
    ]
  };
  const todo = status.todoFromRoadmap(doc, [1288]);
  assert.equal(todo.total, 5);
  assert.deepEqual(todo.next.map((t) => t.issue), [1295, 1297, 1291]);
  assert.equal(todo.next[2].order, 3);
  assert.equal(status.todoFromRoadmap(null, []), null);

  const rows = status.statusDetailRows({
    active: true, now: 1_800_000_000_000, items: [], doneToday: 2, recentDone: [], lastBeatAt: 0, todo
  });
  const labels = rows.map((r) => r.label + ':' + r.text);
  const iDone = labels.findIndex((l) => l.startsWith('今天完成'));
  assert.equal(labels[iDone + 1], '待做:5 張');
  assert.equal(rows.filter((r) => r.kind === 'todo').length, 3);
  assert.match(rows.find((r) => r.kind === 'todo').text, /^#1295 先做這個$/);
  assert.equal(rows.filter((r) => r.kind === 'todo')[0].label, '順序 1');
  // 沒資料時不顯示待做列
  assert.equal(status.statusDetailRows({ active: true, doneToday: 0, now: 1 }).some((r) => r.label === '待做'), false);
});
