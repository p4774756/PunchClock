import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const { pocketSoundPlan, wireGameBoyModal } = await loadPublicModule('private-team-pocket.js');

test('pocketSoundPlan：每種事件都有可聽見的音符，勝利比下注長且音階上行', () => {
  for (const kind of ['bet', 'tick', 'start', 'win', 'lose', 'refill', 'on', 'unknown']) {
    const plan = pocketSoundPlan(kind);
    assert.ok(plan.length >= 1, kind);
    for (const n of plan) {
      assert.ok(n.freq >= 100 && n.freq <= 2000, `${kind} freq`);
      assert.ok(n.dur >= 0.03, `${kind} dur`);
      assert.ok(n.gain >= 0.06 && n.gain <= 0.3, `${kind} gain 夠大又不爆音`);
      assert.ok(n.at >= 0);
    }
  }
  const win = pocketSoundPlan('win');
  assert.ok(win.length >= 4);
  for (let i = 1; i < win.length; i++) assert.ok(win[i].freq > win[i - 1].freq, '勝利音階上行');
  const lose = pocketSoundPlan('lose');
  assert.ok(lose[lose.length - 1].freq < lose[0].freq, '落空音階下行');
  assert.notDeepEqual(pocketSoundPlan('bet'), pocketSoundPlan('tick'));
});

function fakeEnv({ soundStored }) {
  const listeners = {};
  const mkEl = (attrs = {}) => ({
    attrs,
    cls: new Set(),
    hidden: false,
    listeners: {},
    textContent: '',
    addEventListener(t, fn) {
      this.listeners[t] = fn;
    },
    removeEventListener() {},
    setAttribute(k, v) {
      this.attrs[k] = v;
    },
    getAttribute(k) {
      return this.attrs[k];
    },
    classList: {
      toggle() {},
      add() {},
      remove() {}
    },
    focus() {},
    style: { setProperty() {} },
    getContext: () => null
  });
  const soundBtn = mkEl();
  const startBtn = mkEl({ 'data-pocket-btn': 'start' });
  const aBtn = mkEl({ 'data-pocket-btn': 'a' });
  const closeBtn = mkEl();
  const fit = mkEl();
  const board = mkEl();
  board.querySelector = (sel) => {
    if (sel === '[data-pocket-sound]') return soundBtn;
    if (sel === '[data-pocket-close]') return closeBtn;
    if (sel === '.pt-pocket-fit') return fit;
    if (sel.startsWith('[data-pocket-btn=')) return null;
    return null;
  };
  board.querySelectorAll = (sel) => (sel === '[data-pocket-btn]' ? [startBtn, aBtn] : []);
  const store = new Map();
  if (soundStored) store.set('punchclock-pocket-sound:guest', '1');
  const created = [];
  class FakeAudioContext {
    constructor() {
      this.state = 'suspended';
      this.currentTime = 1;
      this.destination = {};
      this.resumed = 0;
      this.closed = false;
      this.oscs = [];
      created.push(this);
    }
    resume() {
      this.resumed++;
      this.state = 'running';
      return Promise.resolve();
    }
    close() {
      this.closed = true;
      return Promise.resolve();
    }
    createGain() {
      return {
        gain: { setValueAtTime() {}, linearRampToValueAtTime() {}, exponentialRampToValueAtTime() {} },
        connect() {}
      };
    }
    createOscillator() {
      const o = {
        type: '',
        frequency: { setValueAtTime() {} },
        connect() {},
        start() {
          o.started = true;
        },
        stop() {}
      };
      this.oscs.push(o);
      return o;
    }
  }
  const doc = {
    getElementById: (id) => (id === 'pocketBoard' ? board : null),
    activeElement: null,
    addEventListener() {},
    removeEventListener() {}
  };
  const win = {
    PUNCHCLOCK_USERNAME: '',
    localStorage: {
      getItem: (k) => (store.has(k) ? store.get(k) : null),
      setItem: (k, v) => store.set(k, String(v)),
      removeItem: (k) => store.delete(k)
    },
    AudioContext: FakeAudioContext,
    setInterval: () => 1,
    clearInterval() {},
    setTimeout: () => 1,
    clearTimeout() {},
    requestAnimationFrame: () => 1,
    cancelAnimationFrame() {},
    addEventListener(t, fn) {
      listeners[t] = fn;
    },
    removeEventListener() {},
    innerWidth: 400,
    innerHeight: 800
  };
  return { doc, win, soundBtn, startBtn, aBtn, store, created, board };
}

test('音效開：按鍵在手勢內建立並 resume 共用 AudioContext，之後重用同一個', () => {
  const env = fakeEnv({ soundStored: true });
  const modal = wireGameBoyModal({ doc: env.doc, win: env.win });
  modal.open();
  assert.equal(env.created.length, 0, '開窗不建 context');
  env.aBtn.listeners.pointerdown({ preventDefault() {} });
  assert.equal(env.created.length, 1);
  assert.ok(env.created[0].resumed >= 1, '手勢內 resume，避免 suspended 靜音');
  assert.ok(env.created[0].oscs.length >= 1 && env.created[0].oscs[0].started, '真的有振盪器開始');
  env.aBtn.listeners.pointerdown({ preventDefault() {} });
  assert.equal(env.created.length, 1, '重用同一個 context');
  modal.close();
  assert.ok(env.created[0].closed, '關窗釋放 AudioContext');
});

test('音效關：按鍵不建 AudioContext；打開音效鈕會立刻響一聲確認', () => {
  const env = fakeEnv({ soundStored: false });
  const modal = wireGameBoyModal({ doc: env.doc, win: env.win });
  modal.open();
  env.aBtn.listeners.pointerdown({ preventDefault() {} });
  assert.equal(env.created.length, 0);
  env.soundBtn.listeners.click({ preventDefault() {} });
  assert.equal(env.created.length, 1);
  assert.ok(env.created[0].oscs.length >= 2, '確認音是兩個音');
  assert.equal(env.soundBtn.textContent, '音效開');
  env.soundBtn.listeners.click({ preventDefault() {} });
  assert.ok(env.created[0].closed);
  assert.equal(env.soundBtn.textContent, '音效關');
});
