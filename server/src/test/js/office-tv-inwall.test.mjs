import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const { wireOfficeTvInWall } = await loadPublicModule('office-tv-inwall.js');
const { OFFICE_TV_CLIPS } = await loadPublicModule('office-tv-clips.js');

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
      if (k === 'hidden') node.hidden = true;
    },
    getAttribute(k) { return this.attrs.has(k) ? this.attrs.get(k) : null; },
    hasAttribute(k) { return this.attrs.has(k); },
    removeAttribute(k) {
      this.attrs.delete(k);
      if (k === 'hidden') node.hidden = false;
    },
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
  bar.offsetWidth = 320;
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
  const playBtn = addBar('button', 'data-tv-inwall-play');
  playBtn.setAttribute('aria-label', '播放');
  playBtn.setAttribute('title', '播放');
  const playIco = el('svg');
  playIco.setAttribute('data-tv-inwall-ico-play', '');
  const pauseIco = el('svg');
  pauseIco.setAttribute('data-tv-inwall-ico-pause', '');
  pauseIco.hidden = true;
  pauseIco.setAttribute('hidden', '');
  const playLbl = el('span');
  playLbl.setAttribute('data-tv-inwall-play-lbl', '');
  playLbl.textContent = '播放';
  playBtn.appendChild(playIco);
  playBtn.appendChild(pauseIco);
  playBtn.appendChild(playLbl);
  const fullscreenBtn = addBar('button', 'data-tv-inwall-fullscreen');
  fullscreenBtn.setAttribute('aria-label', '全螢幕');
  fullscreenBtn.setAttribute('title', '全螢幕');
  fullscreenBtn.setAttribute('aria-pressed', 'false');
  const closeBtn = addBar('button', 'data-tv-inwall-close');
  root.appendChild(screen);
  root.appendChild(bar);

  const listeners = {};
  const doc = {
    getElementById(id) { return id === 'officeTvInWall' ? root : null; },
    createElement(tag) {
      const n = el(tag);
      if (String(tag).toLowerCase() === 'iframe') {
        n.contentWindow = {
          posts: [],
          postMessage(msg, origin) { this.posts.push({ msg, origin }); }
        };
      }
      return n;
    },
    addEventListener(type, fn) { (listeners[type] ||= []).push(fn); },
    removeEventListener(type, fn) {
      listeners[type] = (listeners[type] || []).filter((f) => f !== fn);
    }
  };
  return {
    doc, root, frame, bar, prevBtn, nextBtn, countEl, playBtn, playIco, pauseIco, playLbl, fullscreenBtn, closeBtn, listeners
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
  assert.match(bar, /data-tv-inwall-play[^>]*aria-label="播放"/);
  assert.match(bar, /data-tv-inwall-fullscreen[^>]*aria-label="全螢幕"/);
  assert.match(bar, /data-tv-inwall-ico-play/);
  assert.match(bar, /data-tv-inwall-ico-pause/);
  const playSvg = bar.slice(bar.indexOf('data-tv-inwall-play'), bar.indexOf('data-tv-inwall-fullscreen'));
  const fullSvg = bar.slice(bar.indexOf('data-tv-inwall-fullscreen'), bar.indexOf('data-tv-inwall-close'));
  const playPath = (playSvg.match(/data-tv-inwall-ico-play[\s\S]*?path fill="currentColor" d="([^"]+)"/) || [])[1];
  const pausePath = (playSvg.match(/data-tv-inwall-ico-pause[\s\S]*?path fill="currentColor" d="([^"]+)"/) || [])[1];
  const fullPath = (fullSvg.match(/path fill="currentColor" d="([^"]+)"/) || [])[1];
  assert.ok(playPath && pausePath && fullPath);
  assert.notEqual(playPath, pausePath);
  assert.match(fullSvg, /title="全螢幕（空中投影）"/);
  assert.match(bar, /data-tv-inwall-close[^>]*aria-label="關閉"/);
  assert.doesNotMatch(bar, /data-tv-inwall-expand/);
  assert.doesNotMatch(bar, /data-tv-inwall-watch/);
  assert.doesNotMatch(bar, /btn btn-ghost/);
  assert.doesNotMatch(bar, />在 YouTube 觀看</);
  assert.doesNotMatch(html, /data-tv-watch/);
  assert.match(css, /\.pt-tv-inwall-bar\s*\{[^}]*rgba\(16, 37, 72/);
  assert.match(css, /\.pt-tv-inwall-bar\s*\{[^}]*#c9a64a/);
  assert.doesNotMatch(css, /\.pt-tv-inwall-bar\s*\{[^}]*rgba\(248, 251, 255, 0\.94\)/);
  assert.doesNotMatch(css, /\.pt-tv-inwall-bar \.btn/);
  assert.doesNotMatch(css, /a\.pt-tv-inwall-watch/);
  assert.doesNotMatch(css, /\.pt-tv-watch\s*\{/);
  assert.match(css, /button\.pt-tv-inwall-btn,\s*a\.pt-tv-inwall-btn\s*\{[^}]*min-height:\s*40px/);
  assert.match(css, /\.pt-tv-inwall-ico-svg\[hidden\]\s*\{[^}]*display:\s*none/);
});

test('paintMeta 會更新計數，播放按鈕預設為播放', () => {
  const { doc, countEl, playBtn, playIco, pauseIco, playLbl, frame } = makeDoc();
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS
  });
  wall.open();
  assert.equal(countEl.textContent, '1 / ' + OFFICE_TV_CLIPS.length);
  assert.equal(playBtn.getAttribute('aria-label'), '播放');
  assert.equal(playLbl.textContent, '播放');
  assert.equal(playIco.hidden, false);
  assert.equal(pauseIco.hidden, true);
  assert.match(frame.children[0].getAttribute('src'), /enablejsapi=1/);
  wall.destroy();
});

test('上一則／下一則／關閉行為不變', () => {
  const { doc, prevBtn, nextBtn, closeBtn, countEl, frame } = makeDoc();
  let openState = null;
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS,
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
  closeBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(wall.isOpen(), false);
  assert.equal(openState, false);
  assert.equal(frame.children.length, 0);
  wall.destroy();
});

test('播放／暫停會對 iframe 送指令，也會跟著播放狀態改圖示', () => {
  const { doc, playBtn, playIco, pauseIco, playLbl, frame, listeners } = makeDoc();
  const win = {
    innerWidth: 1280,
    innerHeight: 800,
    addEventListener(type, fn) { (listeners[type] ||= []).push(fn); },
    removeEventListener(type, fn) {
      listeners[type] = (listeners[type] || []).filter((f) => f !== fn);
    }
  };
  const wall = wireOfficeTvInWall({ doc, win, clips: OFFICE_TV_CLIPS });
  wall.open({ autoplay: true });
  const iframe = frame.children[0];
  assert.ok(iframe);
  assert.match(iframe.getAttribute('src'), /autoplay=1/);
  assert.equal(playBtn.getAttribute('aria-label'), '暫停');
  assert.equal(playLbl.textContent, '暫停');
  assert.equal(playIco.hidden, true);
  assert.equal(pauseIco.hidden, false);
  playBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(playBtn.getAttribute('aria-label'), '播放');
  const posts = iframe.contentWindow.posts;
  assert.ok(posts.some((p) => String(p.msg).includes('pauseVideo')));
  // 模擬使用者在影片裡按播放
  for (const fn of listeners.message || []) {
    fn({
      origin: 'https://www.youtube-nocookie.com',
      source: iframe.contentWindow,
      data: JSON.stringify({ event: 'onStateChange', info: 1 })
    });
  }
  assert.equal(playBtn.getAttribute('aria-label'), '暫停');
  assert.equal(playLbl.textContent, '暫停');
  assert.equal(pauseIco.hidden, false);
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

test('對齊迴圈有幀率上限，不必每一顯示幀都重算', async () => {
  const { wireOfficeTvInWall: wire, OFFICE_TV_INWALL_ALIGN_FPS } = await loadPublicModule('office-tv-inwall.js');
  assert.equal(OFFICE_TV_INWALL_ALIGN_FPS, 15);
  const { doc, frame } = makeDoc();
  const times = [];
  const win = {
    innerWidth: 1280,
    innerHeight: 800,
    addEventListener() {},
    removeEventListener() {},
    requestAnimationFrame(fn) {
      times.push(fn);
      return times.length;
    },
    cancelAnimationFrame() { times.length = 0; }
  };
  let quadCalls = 0;
  const wall = wire({
    doc,
    win,
    clips: OFFICE_TV_CLIPS,
    getQuad() {
      quadCalls += 1;
      return { visible: true, tl: { x: 0, y: 0 }, tr: { x: 16, y: 0 }, br: { x: 16, y: 9 }, bl: { x: 0, y: 9 } };
    }
  });
  wall.open();
  const afterOpen = quadCalls;
  assert.ok(afterOpen >= 1);
  assert.ok(times.length >= 1);
  const fn = times[times.length - 1];
  times.length = 0;
  fn(16);
  const afterFirst = quadCalls;
  times[times.length - 1](20);
  assert.equal(quadCalls, afterFirst, '間隔太短時不該再對齊');
  times[times.length - 1](16 + 1000 / 15 + 1);
  assert.ok(quadCalls > afterFirst, '到了 15fps 間隔就該再對齊');
  wall.destroy();
  assert.equal(frame.children.length, 0);
});

test('分頁隱藏時卸載墙上 iframe，回到前景再掛回去', () => {
  const { doc, frame, listeners } = makeDoc();
  doc.hidden = false;
  doc.visibilityState = 'visible';
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS
  });
  wall.open();
  assert.equal(frame.children.length, 1);
  doc.hidden = true;
  doc.visibilityState = 'hidden';
  for (const fn of listeners.visibilitychange || []) fn();
  assert.equal(frame.children.length, 0, '隱藏時要卸掉 iframe');
  doc.hidden = false;
  doc.visibilityState = 'visible';
  for (const fn of listeners.visibilitychange || []) fn();
  assert.equal(frame.children.length, 1, '回到前景要再掛上');
  wall.destroy();
});


test('控制列靠近左緣時會依自身半寬留在視窗內', () => {
  const { doc, bar } = makeDoc();
  bar.offsetWidth = 342;
  bar.offsetHeight = 52;
  const quad = {
    visible: true,
    tl: { x: 20, y: 100 },
    tr: { x: 220, y: 100 },
    br: { x: 220, y: 300 },
    bl: { x: 20, y: 300 }
  };
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 412, innerHeight: 860, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS,
    getQuad: () => quad
  });
  wall.open();
  wall.sync();
  // midX = 120，半寬 171，左緣至少留 8px → left = 179
  assert.equal(bar.style.left, (8 + 342 / 2) + 'px');
  const left = Number(String(bar.style.left).replace('px', ''));
  assert.ok(left - 342 / 2 >= 8);
  assert.ok(left + 342 / 2 <= 412 - 8);
  wall.destroy();
});

test('控制列比視窗還寬時改置中', () => {
  const { doc, bar } = makeDoc();
  bar.offsetWidth = 500;
  bar.offsetHeight = 96;
  const quad = {
    visible: true,
    tl: { x: 10, y: 40 },
    tr: { x: 210, y: 40 },
    br: { x: 210, y: 200 },
    bl: { x: 10, y: 200 }
  };
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 412, innerHeight: 860, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS,
    getQuad: () => quad
  });
  wall.open();
  wall.sync();
  assert.equal(bar.style.left, (412 / 2) + 'px');
  wall.destroy();
});

function wallQuad() {
  return {
    visible: true,
    tl: { x: 200, y: 200 },
    tr: { x: 600, y: 200 },
    br: { x: 600, y: 425 },
    bl: { x: 200, y: 425 }
  };
}

function floatQuad() {
  return {
    visible: true,
    tl: { x: 80, y: 40 },
    tr: { x: 1200, y: 50 },
    br: { x: 1180, y: 680 },
    bl: { x: 70, y: 670 }
  };
}

test('全螢幕改成與牆平行的空中投影，不重載 iframe，也不呼叫 requestFullscreen', () => {
  const { doc, root, frame, fullscreenBtn, bar } = makeDoc();
  const quadCalls = [];
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS,
    getQuad(opts) {
      quadCalls.push(opts);
      return opts && opts.scale ? floatQuad() : wallQuad();
    }
  });
  const origFullscreen = doc.requestFullscreen;
  let fullscreenCalls = 0;
  doc.requestFullscreen = () => { fullscreenCalls += 1; };
  wall.open();
  const iframe = frame.children[0];
  assert.ok(iframe);
  const src = iframe.getAttribute('src');
  assert.ok(src);
  assert.equal(wall.isFloating(), false);
  assert.equal(root.classList.contains('pt-tv-inwall-floating'), false);

  fullscreenBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(wall.isFloating(), true);
  assert.equal(root.classList.contains('pt-tv-inwall-floating'), true);
  assert.equal(fullscreenBtn.getAttribute('aria-label'), '離開全螢幕');
  assert.equal(fullscreenBtn.getAttribute('aria-pressed'), 'true');
  assert.equal(frame.children[0], iframe);
  assert.equal(iframe.getAttribute('src'), src);
  const floatingCall = quadCalls.find((c) => c && c.scale);
  assert.ok(floatingCall);
  assert.ok(floatingCall.scale > 1);
  assert.ok(floatingCall.forward > 0);
  // 控制列釘在視窗底部
  assert.equal(bar.style.top, (800 - 52 - 8) + 'px');
  assert.equal(bar.style.left, '640px');
  assert.equal(fullscreenCalls, 0);

  fullscreenBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(wall.isFloating(), false);
  assert.equal(root.classList.contains('pt-tv-inwall-floating'), false);
  assert.equal(fullscreenBtn.getAttribute('aria-label'), '全螢幕');
  assert.equal(frame.children[0], iframe);
  assert.equal(iframe.getAttribute('src'), src);
  doc.requestFullscreen = origFullscreen;
  wall.destroy();
});

test('Esc 先離開空中投影，再按一次才關電視', () => {
  const { doc, listeners, frame } = makeDoc();
  const wall = wireOfficeTvInWall({
    doc,
    win: { innerWidth: 1280, innerHeight: 800, addEventListener() {}, removeEventListener() {} },
    clips: OFFICE_TV_CLIPS,
    getQuad(opts) { return opts && opts.scale ? floatQuad() : wallQuad(); }
  });
  wall.open();
  wall.setFloating(true);
  assert.equal(wall.isFloating(), true);
  const iframe = frame.children[0];
  const ev1 = {
    key: 'Escape',
    preventDefault() { this.prevented = true; },
    stopImmediatePropagation() { this.stopped = true; }
  };
  listeners.keydown[0](ev1);
  assert.equal(wall.isOpen(), true);
  assert.equal(wall.isFloating(), false);
  assert.equal(ev1.prevented, true);
  assert.equal(ev1.stopped, true);
  assert.equal(frame.children[0], iframe);
  const ev2 = {
    key: 'Escape',
    preventDefault() {},
    stopImmediatePropagation() {}
  };
  listeners.keydown[0](ev2);
  assert.equal(wall.isOpen(), false);
  assert.equal(frame.children.length, 0);
  wall.destroy();
});
