import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const sim = await loadPublicModule('pixel-aquarium-sim.js');
const portal = await loadPublicModule('pixel-aquarium-portal.js');
const ripple = await loadPublicModule('page-portal-ripple.js');
const mer = await loadPublicModule('meridian-aquarium-portal.js');

function tank(w = 256, h = 160) {
  return sim.createAquarium({ width: w, height: h, seed: 1372 });
}

test('銅人精靈是 5×11，半埋在沙子裡，位置在貝殼燈左側、不跟可點擺飾重疊', () => {
  const grid = portal.tongrenGrid();
  assert.equal(grid.length, portal.TONGREN_SIZE.h);
  assert.equal(grid[0].length, portal.TONGREN_SIZE.w);
  assert.ok(grid.flat().filter(Boolean).length >= 12, '有足夠的實心像素');
  for (const [w, h] of [[256, 160], [130, 282], [320, 180]]) {
    const s = tank(w, h);
    const slot = portal.portalSlot(s.layout);
    assert.equal(slot.x, Math.round(w * portal.TONGREN_FX));
    assert.ok(slot.y > s.layout.sandTop, '下半截埋進沙子');
    assert.ok(slot.y - slot.h < s.layout.sandTop, '頭露出沙面');
    const decor = sim.decorSlots(s.layout);
    for (const id of sim.ALWAYS_DECOR) {
      const d = decor[id];
      const gap = Math.abs(slot.x - d.x);
      const min = slot.w / 2 + d.w / 2 + portal.TONGREN_HIT_PAD + sim.DECOR_HIT_PAD;
      assert.ok(gap > min, id + ' 與銅人點擊區要分開（gap=' + gap + ', need>' + min + ', W=' + w + ')');
    }
    assert.equal(sim.hitDecor(s, slot.x, slot.y - slot.h + 2), null, '點銅人不會被當成擺飾');
  }
});

test('hitPortal 只在銅人可見範圍命中，點旁邊是沙子或擺飾不會誤中', () => {
  const s = tank();
  const slot = portal.portalSlot(s.layout);
  const visY = slot.y - slot.h + 2;
  assert.equal(portal.hitPortal(s.layout, slot.x, visY), true);
  assert.equal(portal.hitPortal(s.layout, slot.x, slot.y - slot.h), true);
  assert.equal(portal.hitPortal(s.layout, slot.x, 10), false, '水面不是銅人');
  const chest = sim.decorSlots(s.layout).treasure_chest;
  assert.equal(portal.hitPortal(s.layout, chest.x, chest.y - 4), false);
  const lamp = sim.decorSlots(s.layout).shell_lamp;
  assert.equal(portal.hitPortal(s.layout, lamp.x, lamp.y - 4), false);
});

test('playPortalRipple：一般情況會插入轉場層再導向；reduced-motion 則立刻換頁', async () => {
  const created = [];
  const doc = {
    getElementById() { return null; },
    createElement(tag) {
      const el = { tagName: tag, className: '', id: '', textContent: '', innerHTML: '', setAttribute() {}, attrs: {} };
      created.push(el);
      return el;
    },
    body: { appendChild(el) { this.last = el; } },
    head: { appendChild() {} }
  };
  let went = null;
  const win = {
    document: doc,
    matchMedia: () => ({ matches: false }),
    setTimeout(fn) { fn(); return 1; }
  };
  await ripple.playPortalRipple({ win, doc, href: '/meridian', assign: (u) => { went = u; } });
  assert.equal(went, '/meridian');
  assert.ok(created.some((el) => el.className === 'aq-page-portal-ripple'), '有水波轉場層');

  went = null;
  const quiet = {
    document: doc,
    matchMedia: (q) => ({ matches: String(q).includes('reduced-motion') }),
    setTimeout() { throw new Error('reduced-motion 不該排動畫'); }
  };
  await ripple.playPortalRipple({ win: quiet, doc, href: '/', assign: (u) => { went = u; } });
  assert.equal(went, '/');
});

test('經絡頁小氣泡：間隔在 12–25 秒、第一顆 5 秒內，八段錦開著時不算出現，點了會回魚缸', () => {
  assert.equal(mer.PORTAL_MIN_MS, 12000);
  assert.equal(mer.PORTAL_MAX_MS, 25000);
  assert.equal(mer.PORTAL_FIRST_MIN_MS, 1200);
  assert.equal(mer.PORTAL_FIRST_MAX_MS, 5000);
  for (const u of [0, 0.5, 1]) {
    const d = mer.nextPortalDelay(() => u);
    assert.ok(d >= mer.PORTAL_MIN_MS && d <= mer.PORTAL_MAX_MS, 'delay=' + d);
    const f = mer.nextPortalDelay(() => u, true);
    assert.ok(f >= mer.PORTAL_FIRST_MIN_MS && f <= mer.PORTAL_FIRST_MAX_MS, 'first=' + f);
  }
  assert.ok(mer.nextPortalDelay(() => 0, true) <= 5000);
  assert.equal(mer.isBaduanjinOpen({}), false);
  assert.equal(mer.isBaduanjinOpen({ __baduanjin: { state: { open: true } } }), true);
  assert.equal(mer.isBaduanjinOpen({ __baduanjin: { state: { open: false } } }), false);

  const kids = [];
  function el(tag) {
    const node = {
      tagName: String(tag).toUpperCase(),
      className: '',
      hidden: false,
      style: {},
      innerHTML: '',
      attrs: {},
      listeners: {},
      setAttribute(k, v) { this.attrs[k] = v == null ? '' : String(v); },
      getAttribute(k) { return Object.prototype.hasOwnProperty.call(this.attrs, k) ? this.attrs[k] : null; },
      addEventListener(type, fn) { this.listeners[type] = fn; },
      removeEventListener(type) { delete this.listeners[type]; },
      classList: {
        _s: new Set(),
        add(...a) { a.forEach((x) => this._s.add(x)); node.className = [...this._s].join(' '); },
        remove(...a) { a.forEach((x) => this._s.delete(x)); node.className = [...this._s].join(' '); },
        toggle(x, on) { if (on) this.add(x); else this.remove(x); },
        contains(x) { return this._s.has(x); }
      },
      appendChild(c) { kids.push(c); return c; },
      parentNode: null
    };
    node.classList.add = node.classList.add.bind(node.classList);
    node.classList.remove = node.classList.remove.bind(node.classList);
    node.classList.toggle = node.classList.toggle.bind(node.classList);
    node.parentNode = { removeChild() { node.detached = true; } };
    return node;
  }
  const body = el('body');
  const doc = {
    getElementById() { return null; },
    createElement: el,
    body,
    head: { appendChild() {} }
  };
  let went = null;
  let overlay = false;
  const timers = [];
  const win = {
    document: doc,
    location: { search: '', assign() {} },
    matchMedia: () => ({ matches: true }),
    setTimeout(fn, ms) { timers.push({ fn, ms }); return timers.length; },
    clearTimeout() {},
    setInterval() { return 1; },
    clearInterval() {}
  };
  const api = mer.mountMeridianAquaPortal({
    doc, win, auto: false, showNow: true, driftMs: 0,
    isOverlayOpen: () => overlay,
    assign: (u) => { went = u; }
  });
  assert.ok(api);
  assert.equal(api.isVisible(), true);
  assert.match(api.button.innerHTML || '', /mh-aqua-portal-dot/);
  assert.equal(api.button.listeners.click != null, true);
  api.button.listeners.click({ preventDefault() {}, stopPropagation() {} });
  assert.equal(went, '/');

  overlay = true;
  api.showNow();
  assert.equal(api.isVisible(), false, '八段錦開著時不出現');
  api.destroy();
});

test('經絡頁常駐小魚：一直可見、aria-label 為回魚缸，點了會回魚缸；自動排程第一顆在 5 秒內', () => {
  const kids = [];
  function el(tag) {
    const node = {
      tagName: String(tag).toUpperCase(),
      className: '',
      hidden: false,
      style: {},
      innerHTML: '',
      attrs: {},
      listeners: {},
      setAttribute(k, v) { this.attrs[k] = v == null ? '' : String(v); },
      getAttribute(k) { return Object.prototype.hasOwnProperty.call(this.attrs, k) ? this.attrs[k] : null; },
      addEventListener(type, fn) { this.listeners[type] = fn; },
      removeEventListener(type) { delete this.listeners[type]; },
      classList: {
        _s: new Set(),
        add(...a) { a.forEach((x) => this._s.add(x)); node.className = [...this._s].join(' '); },
        remove(...a) { a.forEach((x) => this._s.delete(x)); node.className = [...this._s].join(' '); },
        toggle(x, on) { if (on) this.add(x); else this.remove(x); },
        contains(x) { return this._s.has(x); }
      },
      appendChild(c) { kids.push(c); return c; },
      parentNode: null
    };
    node.classList.add = node.classList.add.bind(node.classList);
    node.classList.remove = node.classList.remove.bind(node.classList);
    node.classList.toggle = node.classList.toggle.bind(node.classList);
    node.parentNode = { removeChild() { node.detached = true; } };
    return node;
  }
  const body = el('body');
  const doc = {
    getElementById() { return null; },
    createElement: el,
    body,
    head: { appendChild() {} }
  };
  let went = null;
  const timers = [];
  const win = {
    document: doc,
    location: { search: '', assign() {} },
    matchMedia: () => ({ matches: true }),
    setTimeout(fn, ms) { timers.push({ fn, ms }); return timers.length; },
    clearTimeout() {},
    setInterval() { return 1; },
    clearInterval() {}
  };
  const api = mer.mountMeridianAquaPortal({
    doc, win, auto: true, rng: () => 0, driftMs: 0,
    assign: (u) => { went = u; }
  });
  assert.ok(api.homeButton);
  assert.equal(api.homeButton.className, 'mh-aqua-home');
  assert.equal(api.homeButton.hidden, false);
  assert.equal(api.homeButton.getAttribute('aria-label'), '回魚缸');
  assert.equal(api.homeButton.getAttribute('title'), '回魚缸');
  assert.match(api.homeButton.innerHTML || '', /mh-aqua-home-fish--smooth/);
  assert.match(api.homeButton.innerHTML || '', /mh-aqua-home-fish--pixel/);
  assert.equal(api.homeButton.listeners.click != null, true);
  api.homeButton.listeners.click({ preventDefault() {}, stopPropagation() {} });
  assert.equal(went, '/');
  assert.ok(timers.length >= 1, '有自動排程');
  assert.equal(timers[0].ms, mer.PORTAL_FIRST_MIN_MS, '第一顆用較短間隔，rng=0 即最小值');
  timers[0].fn();
  assert.equal(api.isVisible(), true);
  api.destroy();

  const css = readFileSync(join(publicRoot, 'css/meridian.css'), 'utf8');
  assert.match(css, /\.mh-aqua-home\s*\{/);
  assert.match(css, /mh-aqua-home-fish--pixel/);
});

test('主程式會在點銅人時先攔截，且經絡頁有獨立模組腳本', () => {
  const boot = readFileSync(join(publicRoot, 'js/pixel-aquarium.js'), 'utf8');
  assert.match(boot, /pixel-aquarium-portal\.js/);
  const down = boot.slice(boot.indexOf('function onPointerDown'));
  const portalAt = down.indexOf('hitPortal(');
  const subAt = down.indexOf('hitSub(');
  assert.ok(portalAt >= 0 && subAt > portalAt, '點銅人的判定必須在潛水艇之前，才不會搶駕駛權');
  const html = readFileSync(join(publicRoot, 'meridian.html'), 'utf8');
  assert.match(html, /meridian-aquarium-portal\.js/);
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  assert.match(css, /\.aq-tongren\s*\{/);
});
