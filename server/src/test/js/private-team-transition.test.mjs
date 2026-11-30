import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const mod = await loadPublicModule('private-team-transition.js');
const {
  TRANSITION_COPY,
  TRANSITION_FADE_MS,
  TRANSITION_FADE_REDUCED_MS,
  canPrefetchNow,
  createTransitionController,
  prefersReducedMotion,
  runInChunks,
  scheduleIdlePrefetch,
  transitionLabel,
  waitForPaint,
  yieldToMain,
  warmWebGLRenderer
} = mod;

function makeDom() {
  const host = {
    hidden: true,
    classList: {
      _set: new Set(),
      add(...xs) { xs.forEach((x) => this._set.add(x)); },
      remove(...xs) { xs.forEach((x) => this._set.delete(x)); },
      contains(x) { return this._set.has(x); },
      toggle(x, on) { if (on) this._set.add(x); else this._set.delete(x); }
    },
    attrs: {},
    setAttribute(k, v) { this.attrs[k] = String(v); },
    removeAttribute(k) { delete this.attrs[k]; },
    querySelector(sel) {
      if (sel === '[data-pt-transition-label]') return label;
      if (sel === '[data-pt-transition-bar]') return bar;
      if (sel === '[data-pt-transition-fill]') return fill;
      return null;
    }
  };
  const label = { textContent: '' };
  const bar = {
    classList: {
      _set: new Set(),
      add(x) { this._set.add(x); },
      remove(x) { this._set.delete(x); },
      contains(x) { return this._set.has(x); },
      toggle(x, on) { if (on) this._set.add(x); else this._set.delete(x); }
    }
  };
  const fill = { style: { width: '' } };
  return { host, label, bar, fill };
}

function makeWin(opts) {
  const w = {
    raf: [],
    idle: [],
    timeouts: [],
    now: 0,
    document: { hidden: !!(opts && opts.hidden) },
    matchMedia(q) {
      return { matches: !!(opts && opts.reduced && /prefers-reduced-motion/.test(q)) };
    },
    requestAnimationFrame(fn) {
      this.raf.push(fn);
      return this.raf.length;
    },
    requestIdleCallback(fn, _o) {
      this.idle.push(fn);
      return this.idle.length;
    },
    setTimeout(fn, ms) {
      const id = this.timeouts.length + 1;
      this.timeouts.push({ id, fn, ms });
      return id;
    },
    clearTimeout(id) {
      this.timeouts = this.timeouts.filter((t) => t.id !== id);
    },
    flushRaf() {
      const q = this.raf.splice(0);
      q.forEach((fn) => fn());
    },
    flushIdle() {
      const q = this.idle.splice(0);
      q.forEach((fn) => fn());
    },
    flushTimeouts() {
      const q = this.timeouts.splice(0);
      q.forEach((t) => t.fn());
    }
  };
  return w;
}

test('過場文案與 reduced-motion 偵測', () => {
  assert.equal(transitionLabel('boot'), '準備中…');
  assert.equal(transitionLabel('floor2'), '前往二樓…');
  assert.equal(transitionLabel('aquarium'), '注水中…');
  assert.equal(transitionLabel('unknown'), '準備中…');
  assert.ok(TRANSITION_COPY.tv);
  assert.equal(prefersReducedMotion(makeWin({ reduced: true })), true);
  assert.equal(prefersReducedMotion(makeWin()), false);
});

test('第一次 show 會打開面板，第二次同一 key 不再打開', async () => {
  const dom = makeDom();
  const win = makeWin();
  const ctl = createTransitionController({ host: dom.host, win, reducedMotion: true, doc: { querySelector: () => dom.host } });
  assert.equal(ctl.show('floor2'), true);
  assert.equal(dom.host.hidden, false);
  assert.equal(dom.host.classList.contains('is-open'), true);
  assert.equal(dom.label.textContent, '前往二樓…');
  assert.equal(dom.bar.classList.contains('is-indeterminate'), true);
  await ctl.hide('floor2', { force: true });
  assert.equal(dom.host.hidden, true);
  assert.equal(ctl.wasShown('floor2'), true);
  assert.equal(ctl.show('floor2'), false);
  assert.equal(dom.host.hidden, true);
});

test('cover：暖機完成後才關閉；已看過的 key 直接做工作不再顯示', async () => {
  const dom = makeDom();
  const win = makeWin();
  const ctl = createTransitionController({ host: dom.host, win, reducedMotion: true, doc: { querySelector: () => dom.host } });
  const order = [];
  const work = ctl.cover('aquarium', async () => {
    order.push('work');
    assert.equal(ctl.isOpen(), true);
    return 'ok';
  }, {
    forcePaint: true,
    warm: async () => { order.push('warm'); }
  });
  // paint frames
  win.flushRaf();
  win.flushRaf();
  const result = await work;
  assert.equal(result, 'ok');
  assert.deepEqual(order, ['work', 'warm']);
  assert.equal(ctl.wasShown('aquarium'), true);
  // hide starts leaving; force already used reduced fade via timeout
  win.flushTimeouts();
  assert.equal(ctl.isOpen(), false);

  let ran = 0;
  const second = await ctl.cover('aquarium', async () => {
    ran += 1;
    return 7;
  });
  assert.equal(second, 7);
  assert.equal(ran, 1);
  assert.equal(ctl.isOpen(), false);
});

test('cover always：已看過的 key 仍再顯示（傳送門每次都要短過場）', async () => {
  const dom = makeDom();
  const win = makeWin();
  const ctl = createTransitionController({ host: dom.host, win, reducedMotion: true, doc: { querySelector: () => dom.host } });
  const first = ctl.cover('pipeline', async () => 'a', { forcePaint: true, always: true });
  win.flushRaf();
  win.flushRaf();
  assert.equal(await first, 'a');
  win.flushTimeouts();
  assert.equal(ctl.wasShown('pipeline'), true);
  assert.equal(ctl.isOpen(), false);

  const again = ctl.cover('pipeline', async () => 'again', { forcePaint: true, always: true });
  win.flushRaf();
  win.flushRaf();
  assert.equal(await again, 'again');
  win.flushTimeouts();
  assert.equal(ctl.isOpen(), false);

  let ran = 0;
  const second = ctl.cover('pipelineExit', async () => {
    ran += 1;
    assert.equal(ctl.isOpen(), true);
    return 'back';
  }, { forcePaint: true, always: true });
  win.flushRaf();
  win.flushRaf();
  assert.equal(await second, 'back');
  assert.equal(ran, 1);
  win.flushTimeouts();
});

test('真實進度與不定進度可切換', () => {
  const dom = makeDom();
  const win = makeWin();
  const ctl = createTransitionController({ host: dom.host, win, reducedMotion: true, doc: { querySelector: () => dom.host } });
  ctl.show('boot');
  ctl.setProgress(0.4);
  assert.equal(dom.bar.classList.contains('is-indeterminate'), false);
  assert.equal(dom.fill.style.width, '40%');
  assert.equal(dom.host.attrs['aria-valuenow'], '40');
  ctl.setProgress(null);
  assert.equal(dom.bar.classList.contains('is-indeterminate'), true);
});

test('runInChunks 會讓出主執行緒且不漏項', async () => {
  const seen = [];
  let yields = 0;
  await runInChunks([1, 2, 3, 4, 5], (x) => seen.push(x), async () => { yields += 1; }, 2);
  assert.deepEqual(seen, [1, 2, 3, 4, 5]);
  assert.equal(yields, 2);
});

test('分頁隱藏時不預載，可見時才跑 task', () => {
  const win = makeWin({ hidden: true });
  let n = 0;
  const cancel = scheduleIdlePrefetch(win, () => { n += 1; }, { delay: 0, idleTimeout: 0, coarse: false });
  win.flushTimeouts();
  win.flushIdle();
  assert.equal(n, 0);
  assert.equal(canPrefetchNow(win), false);
  win.document.hidden = true;
  cancel();

  const win2 = makeWin({ hidden: false });
  let m = 0;
  scheduleIdlePrefetch(win2, () => { m += 1; }, { delay: 0, idleTimeout: 0, coarse: false });
  win2.flushTimeouts();
  win2.flushIdle();
  assert.equal(m, 1);
  assert.equal(canPrefetchNow(win2), true);
});

test('reduced-motion 手機預載會被跳過（避免閒置還跑重活）', () => {
  const win = makeWin();
  let n = 0;
  scheduleIdlePrefetch(win, () => { n += 1; }, { delay: 0, coarse: true, reducedMotion: true });
  win.flushTimeouts();
  win.flushIdle();
  assert.equal(n, 0);
});

test('waitForPaint / yieldToMain 會使用 rAF 與 idle callback', async () => {
  const win = makeWin();
  let painted = false;
  const p = waitForPaint(win, 2).then(() => { painted = true; });
  assert.equal(painted, false);
  win.flushRaf();
  assert.equal(painted, false);
  win.flushRaf();
  await p;
  assert.equal(painted, true);

  let yielded = false;
  const y = yieldToMain(win).then(() => { yielded = true; });
  win.flushIdle();
  await y;
  assert.equal(yielded, true);
  assert.ok(TRANSITION_FADE_MS > TRANSITION_FADE_REDUCED_MS);
});


test('warmWebGLRenderer 沒有 compileAsync 時會 compile、initTexture 並畫暖機幀', async () => {
  const win = makeWin();
  const calls = [];
  const tex = { id: 'tex' };
  const renderer = {
    compile(scene, camera) { calls.push('compile'); },
    initTexture(t) { calls.push('init:' + t.id); },
    render() { calls.push('render'); }
  };
  const scene = {
    traverse(fn) { fn({ material: { map: tex, emissiveMap: tex } }); }
  };
  const p = warmWebGLRenderer(renderer, scene, { name: 'cam' }, win, { frames: 2 });
  for (let i = 0; i < 8 && win.raf.length; i++) {
    win.flushRaf();
    await Promise.resolve();
  }
  await p;
  assert.equal(calls[0], 'compile');
  assert.ok(calls.includes('init:tex'));
  assert.equal(calls.filter((c) => c === 'render').length, 2);
});

test('warmWebGLRenderer 優先用 compileAsync，不用同步 compile', async () => {
  const win = makeWin();
  const calls = [];
  const tex = { id: 'tex' };
  const renderer = {
    compile() { calls.push('compile'); },
    compileAsync: async () => { calls.push('compileAsync'); },
    initTexture(t) { calls.push('init:' + t.id); },
    render() { calls.push('render'); }
  };
  const scene = {
    traverse(fn) { fn({ material: { map: tex } }); }
  };
  const p = warmWebGLRenderer(renderer, scene, { name: 'cam' }, win, { frames: 1 });
  for (let i = 0; i < 20; i++) {
    await Promise.resolve();
    if (win.raf && win.raf.length) win.flushRaf();
    if (calls.includes('render')) break;
  }
  await p;
  assert.equal(calls[0], 'compileAsync');
  assert.equal(calls.includes('compile'), false);
  assert.ok(calls.includes('init:tex'));
  assert.equal(calls.filter((c) => c === 'render').length, 1);
});

test('管線室過場文案', () => {
  assert.equal(TRANSITION_COPY.pipeline, '前往超時空…');
  assert.equal(TRANSITION_COPY.pipelineExit, '返回辦公室…');
  assert.equal(transitionLabel('pipeline'), '前往超時空…');
  assert.equal(transitionLabel('pipelineExit'), '返回辦公室…');
});
