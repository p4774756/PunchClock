import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

const {
  AUDIO_PREF_KEY,
  AMBIENT_GAIN,
  BUBBLE_THROTTLE_MS,
  SCRUB_THROTTLE_MS,
  canUseAudio,
  readAudioPreference,
  writeAudioPreference,
  shouldThrottle,
  mountAquariumAudio
} = await loadPublicModule('pixel-aquarium-audio.js');

test('首頁右下角有像素小喇叭按鈕，風格與下載／齒輪並列', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(html, /data-aquarium-speaker/);
  assert.match(html, /class="aq-icon aq-speaker"/);
  assert.match(html, /aria-label="開啟水族箱音效"/);
  assert.match(html, /aria-pressed="false"/);
  assert.match(html, /<button type="button" class="aq-icon aq-speaker"/);
  const boot = readFileSync(join(publicRoot, 'js/pixel-aquarium.js'), 'utf8');
  assert.match(boot, /pixel-aquarium-audio\.js/);
  assert.match(boot, /mountAquariumAudio/);
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  assert.match(css, /\.aq-speaker\s*\{/);
  assert.match(css, /aria-pressed/);
});

test('偏好讀寫預設關閉，壞掉的 storage 不會丟例外', () => {
  assert.equal(readAudioPreference(null), false);
  assert.equal(readAudioPreference({ getItem() { return null; } }), false);
  const mem = {};
  const storage = {
    getItem(k) { return Object.prototype.hasOwnProperty.call(mem, k) ? mem[k] : null; },
    setItem(k, v) { mem[k] = String(v); }
  };
  assert.equal(readAudioPreference(storage), false);
  assert.equal(writeAudioPreference(storage, true), true);
  assert.equal(storage.getItem(AUDIO_PREF_KEY), '1');
  assert.equal(readAudioPreference(storage), true);
  writeAudioPreference(storage, false);
  assert.equal(readAudioPreference(storage), false);
  assert.equal(writeAudioPreference({ setItem() { throw new Error('quota'); } }, true), false);
  assert.equal(readAudioPreference({ getItem() { throw new Error('blocked'); } }), false);
});

test('shouldThrottle 會擋住間隔內的重複觸發', () => {
  assert.equal(shouldThrottle(null, 100, BUBBLE_THROTTLE_MS), false);
  assert.equal(shouldThrottle(100, 100 + BUBBLE_THROTTLE_MS - 1, BUBBLE_THROTTLE_MS), true);
  assert.equal(shouldThrottle(100, 100 + BUBBLE_THROTTLE_MS, BUBBLE_THROTTLE_MS), false);
  assert.equal(shouldThrottle(10, 10 + SCRUB_THROTTLE_MS - 1, SCRUB_THROTTLE_MS), true);
});

function param() {
  return {
    value: 0,
    times: [],
    setValueAtTime(v, t) { this.value = v; this.times.push(['set', v, t]); },
    linearRampToValueAtTime(v, t) { this.value = v; this.times.push(['lin', v, t]); },
    exponentialRampToValueAtTime(v, t) { this.value = v; this.times.push(['exp', v, t]); },
    cancelScheduledValues() { this.times.push(['cancel']); }
  };
}

function mockAudioContext() {
  const created = { sources: 0, osc: 0, gains: 0, filters: 0 };
  const ctx = {
    state: 'running',
    currentTime: 0,
    sampleRate: 44100,
    destination: { kind: 'dest' },
    created,
    resume() { this.state = 'running'; return Promise.resolve(); },
    close() { this.state = 'closed'; return Promise.resolve(); },
    createGain() {
      created.gains += 1;
      return { gain: param(), connect() { return this; }, disconnect() {} };
    },
    createOscillator() {
      created.osc += 1;
      return {
        type: 'sine',
        frequency: param(),
        connect() { return this; },
        disconnect() {},
        start() { this.started = true; },
        stop() { this.stopped = true; }
      };
    },
    createBiquadFilter() {
      created.filters += 1;
      return {
        type: 'lowpass',
        frequency: param(),
        Q: param(),
        connect() { return this; },
        disconnect() {}
      };
    },
    createBuffer(channels, length, rate) {
      const data = [new Float32Array(length)];
      return {
        numberOfChannels: channels,
        length,
        sampleRate: rate,
        getChannelData(i) { return data[i]; }
      };
    },
    createBufferSource() {
      created.sources += 1;
      return {
        buffer: null,
        loop: false,
        connect() { return this; },
        disconnect() {},
        start() { this.started = true; },
        stop() { this.stopped = true; }
      };
    }
  };
  return ctx;
}

function mockNode(tag, attrs = {}) {
  const node = {
    tagName: String(tag).toUpperCase(),
    className: attrs.className || '',
    type: attrs.type || '',
    attrs: { ...attrs },
    children: [],
    parent: null,
    listeners: {},
    hidden: !!attrs.hidden,
    setAttribute(k, v) {
      this.attrs[k] = String(v);
      if (k === 'hidden') this.hidden = true;
    },
    getAttribute(k) {
      return Object.prototype.hasOwnProperty.call(this.attrs, k) ? this.attrs[k] : null;
    },
    hasAttribute(k) {
      return Object.prototype.hasOwnProperty.call(this.attrs, k);
    },
    removeAttribute(k) {
      delete this.attrs[k];
      if (k === 'hidden') this.hidden = false;
    },
    appendChild(child) {
      child.parent = this;
      this.children.push(child);
      return child;
    },
    querySelector(sel) {
      const want = String(sel);
      const match = (n) => {
        if (want.startsWith('.')) return (n.className || '').split(/\s+/).includes(want.slice(1));
        if (want.startsWith('[')) {
          const key = want.replace(/^\[/, '').replace(/\]$/, '');
          return n.hasAttribute && n.hasAttribute(key);
        }
        return false;
      };
      const walk = (n) => {
        for (const c of n.children || []) {
          if (match(c)) return c;
          const hit = walk(c);
          if (hit) return hit;
        }
        return null;
      };
      return walk(this);
    },
    addEventListener(type, fn) {
      (this.listeners[type] || (this.listeners[type] = [])).push(fn);
    },
    removeEventListener(type, fn) {
      this.listeners[type] = (this.listeners[type] || []).filter((f) => f !== fn);
    },
    classList: {
      toggle(c, on) {
        const parts = node.className.split(/\s+/).filter(Boolean);
        const has = parts.includes(c);
        if (on === false || (!on && on !== true && has)) {
          node.className = parts.filter((x) => x !== c).join(' ');
        } else if (!has) {
          parts.push(c);
          node.className = parts.join(' ');
        }
      }
    }
  };
  for (const [k, v] of Object.entries(attrs)) {
    if (k !== 'className' && k !== 'type') node.setAttribute(k, v);
  }
  return node;
}

function audioDom() {
  const waves = mockNode('g', { className: 'aq-speaker-waves' });
  waves.setAttribute('hidden', '');
  const mute = mockNode('g', { className: 'aq-speaker-mute' });
  const svg = mockNode('svg');
  svg.appendChild(waves);
  svg.appendChild(mute);
  const btn = mockNode('button', {
    className: 'aq-icon aq-speaker',
    type: 'button',
    'data-aquarium-speaker': '',
    'aria-pressed': 'false',
    'aria-label': '開啟水族箱音效'
  });
  btn.appendChild(svg);
  const corner = mockNode('nav', { 'data-aquarium-corner': '' });
  corner.appendChild(btn);
  const created = [];
  const doc = {
    hidden: false,
    listeners: {},
    createElement(tag) {
      const el = mockNode(tag);
      created.push(el);
      return el;
    },
    querySelector(sel) {
      if (sel === '[data-aquarium-speaker]') return btn;
      if (sel === '[data-aquarium-corner]') return corner;
      return null;
    },
    addEventListener(type, fn) {
      (this.listeners[type] || (this.listeners[type] = [])).push(fn);
    },
    removeEventListener(type, fn) {
      this.listeners[type] = (this.listeners[type] || []).filter((f) => f !== fn);
    }
  };
  const win = {
    localStorage: (() => {
      const mem = {};
      return {
        getItem(k) { return Object.prototype.hasOwnProperty.call(mem, k) ? mem[k] : null; },
        setItem(k, v) { mem[k] = String(v); }
      };
    })(),
    setTimeout(fn) { this._timeouts.push(fn); return this._timeouts.length; },
    clearTimeout() {},
    _timeouts: []
  };
  return { doc, win, btn, corner };
}

test('預設靜音：不建立 AudioContext，按鈕 aria-pressed 為 false', () => {
  const { doc, win, btn } = audioDom();
  let constructed = 0;
  function AudioContext() { constructed += 1; return mockAudioContext(); }
  const audio = mountAquariumAudio({ doc, win, AudioContext, storage: win.localStorage });
  assert.equal(audio.isEnabled(), false);
  assert.equal(audio.isMuted(), true);
  assert.equal(audio.getContext(), null);
  assert.equal(constructed, 0);
  assert.equal(btn.getAttribute('aria-pressed'), 'false');
  assert.equal(btn.getAttribute('aria-label'), '開啟水族箱音效');
  assert.equal(audio.playFeed(), false);
  assert.equal(audio.playBubbles(), false);
  audio.destroy();
});

test('點擊小喇叭會解鎖 AudioContext、淡入背景水聲，再點會靜音淡出', () => {
  const { doc, win, btn } = audioDom();
  const audio = mountAquariumAudio({ doc, win, AudioContext: mockAudioContext, storage: win.localStorage });
  assert.equal(audio.isEnabled(), false);
  const on = audio.toggle();
  assert.equal(on, true);
  assert.equal(audio.isEnabled(), true);
  assert.ok(audio.getContext());
  assert.equal(audio.getAmbientTarget(), AMBIENT_GAIN);
  assert.equal(btn.getAttribute('aria-pressed'), 'true');
  assert.equal(btn.getAttribute('aria-label'), '關閉水族箱音效');
  assert.equal(win.localStorage.getItem(AUDIO_PREF_KEY), '1');
  assert.equal(audio.playFeed(), true);
  assert.equal(audio.playPoke(), true);

  const off = audio.toggle();
  assert.equal(off, false);
  assert.equal(audio.isEnabled(), false);
  assert.equal(audio.getAmbientTarget(), 0);
  assert.equal(btn.getAttribute('aria-pressed'), 'false');
  assert.equal(win.localStorage.getItem(AUDIO_PREF_KEY), '0');
  assert.equal(audio.playFeed(), false);
  audio.destroy();
});

test('重整後即使偏好曾開啟，仍保持靜音、不自動播放', () => {
  const { doc, win } = audioDom();
  win.localStorage.setItem(AUDIO_PREF_KEY, '1');
  const audio = mountAquariumAudio({ doc, win, AudioContext: mockAudioContext, storage: win.localStorage });
  assert.equal(readAudioPreference(win.localStorage), true);
  assert.equal(audio.isEnabled(), false);
  assert.equal(audio.getContext(), null);
  audio.destroy();
});

test('沒有 AudioContext 時安全降級，切換不會丟例外', () => {
  const { doc, win, btn } = audioDom();
  const audio = mountAquariumAudio({ doc, win, AudioContext: null, storage: win.localStorage });
  assert.equal(canUseAudio(win, null), false);
  assert.doesNotThrow(() => audio.toggle());
  assert.equal(audio.isEnabled(), false);
  assert.equal(audio.getContext(), null);
  assert.equal(btn.getAttribute('aria-pressed'), 'false');
  assert.doesNotThrow(() => audio.playFeed());
  assert.doesNotThrow(() => audio.playBubbles());
  assert.doesNotThrow(() => audio.playPoke());
  assert.doesNotThrow(() => audio.playScrub());
  assert.doesNotThrow(() => audio.setOverlayOpen(true));
  assert.doesNotThrow(() => audio.destroy());
});

test('浮層開啟或分頁隱藏時會把背景水聲 duck 掉，回來再恢復', () => {
  const { doc, win } = audioDom();
  const audio = mountAquariumAudio({ doc, win, AudioContext: mockAudioContext, storage: win.localStorage });
  audio.setEnabled(true);
  assert.equal(audio.isDucked(), false);
  assert.equal(audio.getAmbientTarget(), AMBIENT_GAIN);
  assert.equal(audio.playBubbles(), true);

  audio.setOverlayOpen(true);
  assert.equal(audio.isDucked(), true);
  assert.equal(audio.getAmbientTarget(), 0);
  assert.equal(audio.playBubbles(), false, '浮層開啟時不應再放互動音效');

  audio.setOverlayOpen(false);
  assert.equal(audio.isDucked(), false);
  assert.equal(audio.isEnabled(), true);
  assert.equal(audio.getAmbientTarget(), AMBIENT_GAIN);

  audio.setDocumentHidden(true);
  assert.equal(audio.isDucked(), true);
  assert.equal(audio.getAmbientTarget(), 0);
  audio.setDocumentHidden(false);
  assert.equal(audio.isDucked(), false);
  assert.equal(audio.getAmbientTarget(), AMBIENT_GAIN);
  audio.destroy();
});

test('visibilitychange 會接到 setDocumentHidden', () => {
  const { doc, win } = audioDom();
  const audio = mountAquariumAudio({ doc, win, AudioContext: mockAudioContext, storage: win.localStorage });
  audio.setEnabled(true);
  doc.hidden = true;
  doc.listeners.visibilitychange[0]();
  assert.equal(audio.isDucked(), true);
  assert.equal(audio.getAmbientTarget(), 0);
  doc.hidden = false;
  doc.listeners.visibilitychange[0]();
  assert.equal(audio.isDucked(), false);
  assert.equal(audio.getAmbientTarget(), AMBIENT_GAIN);
  audio.destroy();
});

test('氣泡與刷青苔音效有節流，間隔內只會響一次', () => {
  const { doc, win } = audioDom();
  let t = 1000;
  const audio = mountAquariumAudio({
    doc,
    win,
    AudioContext: mockAudioContext,
    storage: win.localStorage,
    nowFn: () => t
  });
  audio.setEnabled(true);
  assert.equal(audio.playBubbles(), true);
  t += BUBBLE_THROTTLE_MS - 10;
  assert.equal(audio.playBubbles(), false);
  t += 20;
  assert.equal(audio.playBubbles(), true);

  t += 500;
  assert.equal(audio.playScrub(), true);
  t += SCRUB_THROTTLE_MS - 10;
  assert.equal(audio.playScrub(), false);
  t += 20;
  assert.equal(audio.playScrub(), true);
  audio.destroy();
});

test('點小喇叭會 stopPropagation，避免被當成灑飼料', () => {
  const { doc, win, btn } = audioDom();
  const audio = mountAquariumAudio({ doc, win, AudioContext: mockAudioContext, storage: win.localStorage });
  let stopped = false;
  let prevented = false;
  btn.listeners.click[0]({
    preventDefault() { prevented = true; },
    stopPropagation() { stopped = true; }
  });
  assert.equal(prevented, true);
  assert.equal(stopped, true);
  assert.equal(audio.isEnabled(), true);
  audio.destroy();
});
