import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const { wireOfficeTvPlayer } = await loadPublicModule('office-tv-player.js');
const { OFFICE_TV_CLIPS, officeTvEmbedUrl } = await loadPublicModule('office-tv-clips.js');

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
      } else node.setAttribute(k, v);
    }
  }
  return node;
}

function desktopQuad() {
  return {
    tl: { x: 100, y: 80 },
    tr: { x: 500, y: 90 },
    br: { x: 510, y: 320 },
    bl: { x: 90, y: 300 },
    width: 410,
    height: 225,
    visible: true
  };
}

function tinyQuad() {
  return {
    tl: { x: 10, y: 80 },
    tr: { x: 120, y: 85 },
    br: { x: 118, y: 150 },
    bl: { x: 12, y: 148 },
    width: 108,
    height: 66,
    visible: true
  };
}

function makeDoc() {
  const board = el('section', { id: 'officeTvBoard', hidden: true, className: 'roadmap-board pt-tv-board' });
  board.setAttribute('aria-hidden', 'true');
  const panel = el('div', { className: 'roadmap-panel maple-window pt-tv-panel' });
  const add = (tag, attr) => {
    const n = el(tag);
    n.setAttribute(attr, '');
    panel.appendChild(n);
    return n;
  };
  add('h2', 'data-tv-title');
  add('p', 'data-tv-channel');
  add('p', 'data-tv-count');
  add('button', 'data-tv-close');
  add('button', 'data-tv-prev');
  add('button', 'data-tv-next');
  const modalFullscreenBtn = add('button', 'data-tv-fullscreen');
  const frameHost = add('div', 'data-tv-frame');
  board.appendChild(panel);

  const inwall = el('div', { id: 'officeTvInWall', hidden: true, className: 'pt-tv-inwall' });
  inwall.setAttribute('aria-hidden', 'true');
  const screen = el('div');
  screen.setAttribute('data-tv-inwall-screen', '');
  const inFrame = el('div');
  inFrame.setAttribute('data-tv-inwall-frame', '');
  screen.appendChild(inFrame);
  const bar = el('div');
  bar.setAttribute('data-tv-inwall-bar', '');
  const addBar = (tag, attr) => {
    const n = el(tag);
    n.setAttribute(attr, '');
    bar.appendChild(n);
    return n;
  };
  addBar('span', 'data-tv-inwall-count');
  const closeBtn = addBar('button', 'data-tv-inwall-close');
  const nextBtn = addBar('button', 'data-tv-inwall-next');
  const fullscreenBtn = addBar('button', 'data-tv-inwall-fullscreen');
  const expandBtn = addBar('button', 'data-tv-inwall-expand');
  inwall.appendChild(screen);
  inwall.appendChild(bar);

  const nodes = { officeTvBoard: board, officeTvInWall: inwall };
  const listeners = {};
  const doc = {
    body: { classList: { add() {}, remove() {} }, style: {}, dataset: {} },
    documentElement: { clientWidth: 1280 },
    getElementById(id) { return nodes[id] || null; },
    createElement(tag) { return el(tag); },
    addEventListener(type, fn) { (listeners[type] ||= []).push(fn); },
    removeEventListener(type, fn) {
      listeners[type] = (listeners[type] || []).filter((f) => f !== fn);
    },
    _listeners: listeners
  };
  return { doc, board, frameHost, inwall, inFrame, closeBtn, nextBtn, expandBtn, fullscreenBtn, modalFullscreenBtn, listeners };
}

function makeWin(innerWidth, innerHeight) {
  const raf = [];
  return {
    innerWidth,
    innerHeight: innerHeight || 800,
    requestAnimationFrame(fn) {
      raf.push(fn);
      return raf.length;
    },
    cancelAnimationFrame() {},
    addEventListener() {},
    removeEventListener() {},
    visualViewport: null,
    _raf: raf
  };
}

test('桌面點電視會把 iframe 貼在牆上，而且帶 autoplay', () => {
  const { doc, frameHost, inFrame, closeBtn } = makeDoc();
  let playing = false;
  const player = wireOfficeTvPlayer({
    doc,
    win: makeWin(1280),
    clips: OFFICE_TV_CLIPS,
    getScene: () => ({ projectLeftPosterQuad: desktopQuad, setLeftPosterPlaying(v) { playing = !!v; } }),
    onInWallOpenChange(open) { playing = !!open; }
  });
  const result = player.openFromPoster();
  assert.equal(result.mode, 'inwall');
  assert.equal(player.isInWall(), true);
  assert.equal(player.isModalOpen(), false);
  assert.equal(frameHost.children.length, 0);
  assert.equal(inFrame.children.length, 1);
  const src = inFrame.children[0].getAttribute('src');
  assert.equal(src, officeTvEmbedUrl(OFFICE_TV_CLIPS[0].id, { autoplay: true }));
  assert.match(src, /autoplay=1/);
  assert.equal(playing, true);
  closeBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(player.isOpen(), false);
  assert.equal(inFrame.children.length, 0);
  player.destroy();
});

test('手機上天視太窄時改開浮窗', () => {
  const { doc, frameHost, inFrame } = makeDoc();
  const player = wireOfficeTvPlayer({
    doc,
    win: makeWin(412),
    clips: OFFICE_TV_CLIPS,
    getScene: () => ({ projectLeftPosterQuad: tinyQuad })
  });
  const result = player.openFromPoster();
  assert.equal(result.mode, 'modal');
  assert.equal(player.isModalOpen(), true);
  assert.equal(player.isInWall(), false);
  assert.equal(inFrame.children.length, 0);
  assert.equal(frameHost.children.length, 1);
  assert.match(frameHost.children[0].getAttribute('src'), /autoplay=1/);
  player.destroy();
});

test('牆上播放器的放大會改開浮窗並卸掉牆上 iframe', () => {
  const { doc, frameHost, inFrame, expandBtn } = makeDoc();
  const player = wireOfficeTvPlayer({
    doc,
    win: makeWin(1280),
    clips: OFFICE_TV_CLIPS,
    getScene: () => ({ projectLeftPosterQuad: desktopQuad })
  });
  player.openFromPoster();
  expandBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(player.isInWall(), false);
  assert.equal(player.isModalOpen(), true);
  assert.equal(inFrame.children.length, 0);
  assert.equal(frameHost.children.length, 1);
  player.destroy();
});

test('播放器全螢幕是牆上的空中投影，不是改開浮窗', () => {
  const { doc, inFrame, frameHost, fullscreenBtn } = makeDoc();
  const player = wireOfficeTvPlayer({
    doc,
    win: makeWin(1280),
    clips: OFFICE_TV_CLIPS,
    getScene: () => ({
      projectLeftPosterQuad(opts) {
        const y2 = opts && opts.scale ? 80 : 200;
        return {
          visible: true,
          width: opts && opts.scale ? 900 : 400,
          tl: { x: 100, y: y2 },
          tr: { x: 500, y: y2 },
          br: { x: 500, y: y2 + 225 },
          bl: { x: 100, y: y2 + 225 }
        };
      }
    })
  });
  player.openFromPoster();
  assert.equal(player.isInWall(), true);
  assert.equal(player.isFloating(), false);
  const iframe = inFrame.children[0];
  assert.ok(iframe);
  fullscreenBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(player.isInWall(), true);
  assert.equal(player.isFloating(), true);
  assert.equal(player.isModalOpen(), false);
  assert.equal(inFrame.children[0], iframe);
  assert.equal(frameHost.children.length, 0);
  player.setFloating(false);
  assert.equal(player.isFloating(), false);
  assert.equal(player.isInWall(), true);
  assert.equal(inFrame.children[0], iframe);
  player.destroy();
});

test('手機浮窗的全螢幕會改成牆上的空中投影，離開後若太窄再回到浮窗', () => {
  const { doc, inFrame, frameHost, modalFullscreenBtn } = makeDoc();
  const player = wireOfficeTvPlayer({
    doc,
    win: makeWin(412),
    clips: OFFICE_TV_CLIPS,
    getScene: () => ({
      projectLeftPosterQuad(opts) {
        const wide = !!(opts && opts.scale);
        const w = wide ? 280 : 120;
        return {
          visible: true,
          width: w,
          tl: { x: 10, y: 80 },
          tr: { x: 10 + w, y: 80 },
          br: { x: 10 + w, y: 200 },
          bl: { x: 10, y: 200 }
        };
      }
    })
  });
  player.openFromPoster();
  assert.equal(player.isModalOpen(), true);
  assert.equal(player.isInWall(), false);
  modalFullscreenBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(player.isModalOpen(), false);
  assert.equal(player.isInWall(), true);
  assert.equal(player.isFloating(), true);
  assert.equal(inFrame.children.length, 1);
  assert.equal(frameHost.children.length, 0);
  player.setFloating(false);
  assert.equal(player.isFloating(), false);
  assert.equal(player.isInWall(), false);
  assert.equal(player.isModalOpen(), true);
  player.destroy();
});

test('窄螢幕進入全螢幕會把鏡頭轉到正對電視牆，離開時恢復', () => {
  const { doc, fullscreenBtn } = makeDoc();
  let yaw = -0.25;
  let zoom = 1.52;
  const player = wireOfficeTvPlayer({
    doc,
    win: makeWin(412, 860),
    clips: OFFICE_TV_CLIPS,
    getScene: () => ({
      getOrbit() { return { yaw, pitch: 0, zoom }; },
      setOrbit(next) {
        if (next && Number.isFinite(Number(next.yaw))) yaw = Number(next.yaw);
        if (next && Number.isFinite(Number(next.zoom))) zoom = Number(next.zoom);
        return { yaw, pitch: 0, zoom };
      },
      projectLeftPosterQuad(opts) {
        const floating = !!(opts && opts.scale);
        if (!floating) {
          return {
            visible: true,
            width: 220,
            tl: { x: 40, y: 80 },
            tr: { x: 260, y: 80 },
            br: { x: 260, y: 400 },
            bl: { x: 40, y: 400 }
          };
        }
        const frontal = yaw > 0.6;
        const left = frontal ? 14 : -90;
        const w = frontal ? 384 : 170;
        return {
          visible: true,
          width: w,
          tl: { x: left, y: 80 },
          tr: { x: left + w, y: 80 },
          br: { x: left + w, y: 400 },
          bl: { x: left, y: 400 }
        };
      }
    })
  });
  player.openFromPoster();
  assert.equal(player.isInWall(), true);
  fullscreenBtn.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(player.isFloating(), true);
  assert.ok(yaw > 0.8, 'should face the TV wall nearly head-on');
  const yawWhileOpen = yaw;
  const zoomWhileOpen = zoom;
  player.setFloating(false);
  assert.equal(player.isFloating(), false);
  assert.equal(yaw, -0.25);
  assert.equal(zoom, 1.52);
  assert.ok(yawWhileOpen > 0.8);
  assert.ok(zoomWhileOpen > 0);
  player.destroy();
});
