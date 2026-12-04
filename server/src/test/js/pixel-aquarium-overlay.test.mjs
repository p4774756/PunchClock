import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

const {
  isPlainPrimaryClick,
  overlaySrcForHref,
  overlayKindFromSrc,
  isCloseOverlayMessage,
  mountAquariumOverlay,
  isAquariumOverlayOpen
} = await loadPublicModule('pixel-aquarium-overlay.js');

test('齒輪與下載連結仍保留獨立頁 href，浮層改走 JS', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(html, /<a class="aq-icon aq-gear" href="\/console\.html"/);
  assert.match(html, /<a class="aq-icon aq-download" href="\/download"/);
  const boot = readFileSync(join(publicRoot, 'js/pixel-aquarium.js'), 'utf8');
  assert.match(boot, /pixel-aquarium-overlay\.js/);
  assert.match(boot, /mountAquariumOverlay/);
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  assert.match(css, /\.aq-overlay\s*\{/);
  assert.match(css, /z-index:\s*20/);
  assert.match(css, /@keyframes aq-overlay-in/);
  assert.match(css, /\.aq-overlay\[hidden\]/);
});

test('下載浮層（#1290）：沒有深色外框，只有淡色半透明背景與白卡片；開啟時標出 kind', () => {
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  const block = css.slice(css.indexOf('[data-overlay-kind="download"] .aq-overlay-panel'));
  assert.match(block, /background:\s*transparent/);
  assert.match(block, /border:\s*0/);
  assert.match(css, /\[data-overlay-kind="download"\] \.aq-overlay-backdrop \{\s*background:\s*rgba\(196, 222, 244, 0\.34\)/);
  const dl = readFileSync(join(publicRoot, 'css/download.css'), 'utf8');
  assert.match(dl, /\.download-page\.is-embed \{[^}]*background:\s*transparent/);
});

test('裝置頁與下載頁會接上 embed 關閉，獨立頁的 × 仍連回 /', () => {
  const consoleHtml = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(consoleHtml, /<a class="roadmap-close-x console-close-x" href="\/"/);
  const boot = readFileSync(join(publicRoot, 'js/console-boot.js'), 'utf8');
  assert.match(boot, /import \{ wireEmbedClose \} from '\.\/embed-close\.js'/);
  assert.match(boot, /wireEmbedClose\(\)/);
  const download = readFileSync(join(publicRoot, 'download.html'), 'utf8');
  assert.match(download, /href="\/" aria-label="回辦公室"/);
  assert.match(download, /data-embed-close/);
  assert.match(download, /<script type="module" src="\/js\/embed-close\.js">/);
});

test('isPlainPrimaryClick 略過修飾鍵與非主按鈕', () => {
  assert.equal(isPlainPrimaryClick({ button: 0 }), true);
  assert.equal(isPlainPrimaryClick({ button: 1 }), false);
  assert.equal(isPlainPrimaryClick({ button: 0, metaKey: true }), false);
  assert.equal(isPlainPrimaryClick({ button: 0, ctrlKey: true }), false);
  assert.equal(isPlainPrimaryClick({ button: 0, shiftKey: true }), false);
  assert.equal(isPlainPrimaryClick({ button: 0, altKey: true }), false);
  assert.equal(isPlainPrimaryClick(null), false);
});

test('overlaySrcForHref 只接受齒輪與下載的同源路徑', () => {
  assert.equal(overlaySrcForHref('/console.html'), '/console.html?embed=1');
  assert.equal(overlaySrcForHref('/console'), '/console.html?embed=1');
  assert.equal(overlaySrcForHref('/download'), '/download?embed=1');
  assert.equal(overlaySrcForHref('/download?x=1'), '/download?embed=1');
  assert.equal(overlaySrcForHref('/login'), null);
  assert.equal(overlaySrcForHref('https://evil.test/console.html'), null);
  assert.equal(overlayKindFromSrc('/console.html?embed=1'), 'console');
  assert.equal(overlayKindFromSrc('/download?embed=1'), 'download');
});

function mockNode(tag, attrs = {}) {
  const node = {
    tagName: String(tag).toUpperCase(),
    className: attrs.className || '',
    attrs: { ...attrs },
    children: [],
    parent: null,
    listeners: {},
    focused: false,
    setAttribute(k, v) {
      this.attrs[k] = String(v);
    },
    getAttribute(k) {
      return Object.prototype.hasOwnProperty.call(this.attrs, k) ? this.attrs[k] : null;
    },
    hasAttribute(k) {
      return Object.prototype.hasOwnProperty.call(this.attrs, k);
    },
    removeAttribute(k) {
      delete this.attrs[k];
    },
    appendChild(child) {
      child.parent = this;
      this.children.push(child);
      return child;
    },
    addEventListener(type, fn) {
      (this.listeners[type] || (this.listeners[type] = [])).push(fn);
    },
    removeEventListener(type, fn) {
      this.listeners[type] = (this.listeners[type] || []).filter((f) => f !== fn);
    },
    focus() { this.focused = true; },
    closest(sel) {
      const names = String(sel).split(',').map((s) => s.trim());
      let cur = this;
      while (cur) {
        for (const name of names) {
          const key = name.replace(/^\[/, '').replace(/\]$/, '');
          if (cur.hasAttribute && cur.hasAttribute(key)) return cur;
        }
        cur = cur.parent;
      }
      return null;
    },
    classList: {
      add(c) {
        const parts = node.className.split(/\s+/).filter(Boolean);
        if (!parts.includes(c)) parts.push(c);
        node.className = parts.join(' ');
      },
      remove(c) {
        node.className = node.className.split(/\s+/).filter((x) => x && x !== c).join(' ');
      },
      toggle(c, on) {
        if (on) this.add(c);
        else this.remove(c);
      }
    },
    querySelector(sel) {
      const want = String(sel).replace(/^\[/, '').replace(/\]$/, '');
      const walk = (n) => {
        if (n.hasAttribute && n.hasAttribute(want)) return n;
        for (const c of n.children || []) {
          const hit = walk(c);
          if (hit) return hit;
        }
        return null;
      };
      return walk(this);
    }
  };
  for (const [k, v] of Object.entries(attrs)) {
    if (k !== 'className') node.setAttribute(k, v);
  }
  return node;
}

function overlayDom() {
  const body = mockNode('body', {});
  body.classList = {
    toggle(name, on) {
      if (on) body.attrs['data-class'] = (body.attrs['data-class'] || '') + ' ' + name;
      else if (body.attrs['data-class']) {
        body.attrs['data-class'] = body.attrs['data-class'].split(/\s+/).filter((x) => x !== name).join(' ');
      }
    }
  };
  const gear = mockNode('a', { href: '/console.html', 'data-aquarium-gear': '' });
  const download = mockNode('a', { href: '/download', 'data-aquarium-download': '' });
  const created = [];
  const doc = {
    body,
    documentElement: body,
    createElement(tag) {
      const el = mockNode(tag);
      created.push(el);
      return el;
    },
    querySelector(sel) {
      if (sel === '[data-aquarium-overlay]') {
        return created.find((n) => n.hasAttribute('data-aquarium-overlay')) || null;
      }
      if (sel === '[data-aquarium-gear]') return gear;
      if (sel === '[data-aquarium-download]') return download;
      return null;
    }
  };
  const winListeners = { keydown: [], message: [] };
  const win = {
    location: { origin: 'https://office.test' },
    addEventListener(type, fn) { (winListeners[type] || (winListeners[type] = [])).push(fn); },
    removeEventListener(type, fn) {
      winListeners[type] = (winListeners[type] || []).filter((f) => f !== fn);
    },
    _listeners: winListeners
  };
  return { doc, win, gear, download, body, created };
}

test('一般左鍵點齒輪會開浮層，不會用修飾鍵點擊', () => {
  const { doc, win, gear } = overlayDom();
  const opened = [];
  const overlay = mountAquariumOverlay({
    doc,
    win,
    onOpen(src) { opened.push(src); }
  });
  const root = overlay.getRoot();
  assert.equal(root.getAttribute('role'), 'dialog');
  assert.equal(root.getAttribute('aria-modal'), 'true');
  assert.ok(root.hasAttribute('hidden'));
  assert.equal(isAquariumOverlayOpen(doc), false);

  let prevented = false;
  gear.listeners.click[0]({
    button: 0,
    target: gear,
    preventDefault() { prevented = true; },
    stopPropagation() {}
  });
  assert.equal(prevented, true);
  assert.equal(overlay.isOpen(), true);
  assert.equal(overlay.getSrc(), '/console.html?embed=1');
  assert.equal(opened[0], '/console.html?embed=1');
  assert.equal(isAquariumOverlayOpen(doc), true);
  assert.equal(root.getAttribute('aria-label'), '裝置管理');
  const iframe = root.querySelector('data-aquarium-overlay-iframe');
  assert.equal(iframe.getAttribute('src'), '/console.html?embed=1');

  prevented = false;
  gear.listeners.click[0]({
    button: 0,
    metaKey: true,
    target: gear,
    preventDefault() { prevented = true; }
  });
  assert.equal(prevented, false);
});

test('點下載開浮層、Esc／遮罩／同源 postMessage 會關閉且不跳轉', () => {
  const { doc, win, download } = overlayDom();
  let closed = 0;
  const overlay = mountAquariumOverlay({
    doc,
    win,
    onClose() { closed += 1; }
  });
  download.listeners.click[0]({
    button: 0,
    target: download,
    preventDefault() {},
    stopPropagation() {}
  });
  assert.equal(overlay.isOpen(), true);
  assert.equal(overlay.getSrc(), '/download?embed=1');
  assert.equal(overlay.getRoot().getAttribute('aria-label'), '下載 SysHelper');

  win._listeners.keydown[0]({ key: 'Escape', preventDefault() {} });
  assert.equal(overlay.isOpen(), false);
  assert.equal(closed, 1);
  const iframe = overlay.getRoot().querySelector('data-aquarium-overlay-iframe');
  assert.equal(iframe.getAttribute('src'), 'about:blank');

  overlay.open('/console.html?embed=1');
  assert.equal(overlay.isOpen(), true);
  const backdrop = overlay.getRoot().querySelector('data-aquarium-overlay-backdrop');
  backdrop.listeners.click[0]({ preventDefault() {}, stopPropagation() {} });
  assert.equal(overlay.isOpen(), false);
  assert.equal(closed, 2);

  overlay.open('/download?embed=1');
  const origin = 'https://office.test';
  assert.equal(isCloseOverlayMessage({ origin, data: { type: 'punchclock:close-overlay' } }, origin), true);
  win._listeners.message[0]({ origin: 'https://evil.test', data: { type: 'punchclock:close-overlay' } });
  assert.equal(overlay.isOpen(), true);
  win._listeners.message[0]({ origin, data: { type: 'punchclock:close-overlay' } });
  assert.equal(overlay.isOpen(), false);
  assert.equal(closed, 3);
});
