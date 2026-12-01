/** 首頁水族箱純 Web Audio 合成療癒音效（#1226）。預設靜音，不載入外部音檔。 */

export const AUDIO_PREF_KEY = 'punchclock-aquarium-audio';
export const AMBIENT_GAIN = 0.042;
export const FADE_MS = 380;
export const BUBBLE_THROTTLE_MS = 120;
export const SCRUB_THROTTLE_MS = 140;
export const FEED_THROTTLE_MS = 90;
export const POKE_THROTTLE_MS = 80;

export function canUseAudio(win, Ctor) {
  const ctor = Ctor || (win && (win.AudioContext || win.webkitAudioContext));
  return typeof ctor === 'function';
}

export function readAudioPreference(storage) {
  if (!storage || typeof storage.getItem !== 'function') return false;
  try {
    const raw = storage.getItem(AUDIO_PREF_KEY);
    return raw === '1' || raw === 'on' || raw === 'true';
  } catch (_e) {
    return false;
  }
}

export function writeAudioPreference(storage, on) {
  if (!storage || typeof storage.setItem !== 'function') return false;
  try {
    storage.setItem(AUDIO_PREF_KEY, on ? '1' : '0');
    return true;
  } catch (_e) {
    return false;
  }
}

export function shouldThrottle(lastTime, now, interval) {
  if (lastTime == null) return false;
  const span = Number(interval);
  if (!(span > 0)) return false;
  return (Number(now) - Number(lastTime)) < span;
}

function nowOf(opts, ctx) {
  if (opts && typeof opts.nowFn === 'function') return opts.nowFn();
  if (ctx && typeof ctx.currentTime === 'number') return ctx.currentTime * 1000;
  if (typeof performance !== 'undefined' && performance && typeof performance.now === 'function') {
    return performance.now();
  }
  return Date.now();
}

function safeRamp(param, value, at, seconds) {
  if (!param) return;
  try {
    if (typeof param.cancelScheduledValues === 'function') param.cancelScheduledValues(at);
    const from = typeof param.value === 'number' ? param.value : 0;
    if (typeof param.setValueAtTime === 'function') param.setValueAtTime(from, at);
    if (typeof param.linearRampToValueAtTime === 'function') {
      param.linearRampToValueAtTime(value, at + Math.max(0.02, seconds));
      return;
    }
  } catch (_e) { /* 部分測試用假節點或瀏覽器限制 */ }
  try { param.value = value; } catch (_e2) { /* ignore */ }
}

function fillSoftNoise(data) {
  let acc = 0;
  for (let i = 0; i < data.length; i++) {
    acc = acc * 0.97 + (Math.random() * 2 - 1) * 0.03;
    data[i] = acc * 3.2;
  }
}

function connectChain(nodes) {
  for (let i = 0; i < nodes.length - 1; i++) {
    if (nodes[i] && typeof nodes[i].connect === 'function') nodes[i].connect(nodes[i + 1]);
  }
}

function envGain(ctx, dest, peak, attack, release) {
  const g = ctx.createGain();
  const t = ctx.currentTime;
  try { g.gain.setValueAtTime(0.0001, t); } catch (_e) { g.gain.value = 0.0001; }
  try {
    g.gain.exponentialRampToValueAtTime(Math.max(0.0002, peak), t + attack);
    g.gain.exponentialRampToValueAtTime(0.0001, t + attack + release);
  } catch (_e2) {
    try { g.gain.value = peak; } catch (_e3) { /* ignore */ }
  }
  if (dest && typeof g.connect === 'function') g.connect(dest);
  return g;
}

function startOsc(ctx, dest, opts) {
  const o = ctx.createOscillator();
  o.type = opts.type || 'sine';
  const t = ctx.currentTime;
  try {
    o.frequency.setValueAtTime(opts.freq, t);
    if (opts.freqEnd && typeof o.frequency.exponentialRampToValueAtTime === 'function') {
      o.frequency.exponentialRampToValueAtTime(Math.max(20, opts.freqEnd), t + (opts.glide || 0.12));
    }
  } catch (_e) {
    try { o.frequency.value = opts.freq; } catch (_e2) { /* ignore */ }
  }
  if (dest && typeof o.connect === 'function') o.connect(dest);
  try { o.start(t); } catch (_e3) { /* ignore */ }
  try { o.stop(t + (opts.dur || 0.2)); } catch (_e4) { /* ignore */ }
  return o;
}

function startNoiseBurst(ctx, dest, dur) {
  const length = Math.max(32, Math.floor((ctx.sampleRate || 44100) * dur));
  let buffer;
  try {
    buffer = ctx.createBuffer(1, length, ctx.sampleRate || 44100);
    fillSoftNoise(buffer.getChannelData(0));
  } catch (_e) {
    return null;
  }
  const src = ctx.createBufferSource();
  src.buffer = buffer;
  if (dest && typeof src.connect === 'function') src.connect(dest);
  try { src.start(); } catch (_e2) { /* ignore */ }
  return src;
}

function updateButton(btn, enabled) {
  if (!btn || typeof btn.setAttribute !== 'function') return;
  btn.setAttribute('aria-pressed', enabled ? 'true' : 'false');
  btn.setAttribute('aria-label', enabled ? '關閉水族箱音效' : '開啟水族箱音效');
  btn.setAttribute('title', enabled ? '關閉音效' : '開啟音效');
  if (btn.classList && typeof btn.classList.toggle === 'function') {
    btn.classList.toggle('is-on', !!enabled);
  }
  const waves = typeof btn.querySelector === 'function' ? btn.querySelector('.aq-speaker-waves') : null;
  const mute = typeof btn.querySelector === 'function' ? btn.querySelector('.aq-speaker-mute') : null;
  if (waves) {
    if (enabled) waves.removeAttribute && waves.removeAttribute('hidden');
    else if (waves.setAttribute) waves.setAttribute('hidden', '');
  }
  if (mute) {
    if (enabled) mute.setAttribute && mute.setAttribute('hidden', '');
    else if (mute.removeAttribute) mute.removeAttribute('hidden');
  }
}

function ensureSpeakerButton(doc) {
  if (!doc) return null;
  let btn = typeof doc.querySelector === 'function' ? doc.querySelector('[data-aquarium-speaker]') : null;
  if (btn) return btn;
  const corner = typeof doc.querySelector === 'function' ? doc.querySelector('[data-aquarium-corner]') : null;
  if (!corner || typeof doc.createElement !== 'function') return null;
  btn = doc.createElement('button');
  btn.type = 'button';
  btn.className = 'aq-icon aq-speaker';
  btn.setAttribute('data-aquarium-speaker', '');
  btn.setAttribute('aria-pressed', 'false');
  btn.setAttribute('aria-label', '開啟水族箱音效');
  btn.setAttribute('title', '開啟音效');
  if (typeof corner.insertBefore === 'function' && corner.firstChild) corner.insertBefore(btn, corner.firstChild);
  else if (typeof corner.appendChild === 'function') corner.appendChild(btn);
  return btn;
}

/**
 * 掛上右下角小喇叭並管理背景水聲／互動音效。
 * 預設靜音，不自動播放；重整後一律從靜音開始（遵守瀏覽器 autoplay）。
 * 偏好可寫入 localStorage，但不會在載入時自動開聲。
 */
export function mountAquariumAudio(opts) {
  const o = opts || {};
  const doc = o.doc;
  const win = o.win;
  const storage = o.storage || (win && win.localStorage) || (doc && doc.defaultView && doc.defaultView.localStorage) || null;
  const AudioCtor = o.AudioContext || o.AudioContextCtor || (win && (win.AudioContext || win.webkitAudioContext)) || null;
  const btn = o.button || ensureSpeakerButton(doc);

  let ctx = null;
  let master = null;
  let ambientGain = null;
  let ambientSrc = null;
  let ambientFilter = null;
  let plinkTimer = 0;
  let enabled = false;
  let overlayOpen = false;
  let documentHidden = !!(doc && doc.hidden);
  let ambientTarget = 0;
  let lastBubbleAt = null;
  let lastScrubAt = null;
  let lastFeedAt = null;
  let lastPokeAt = null;
  let destroyed = false;

  function ducked() {
    return !!(overlayOpen || documentHidden);
  }

  function canPlay() {
    return !!(enabled && !ducked() && ctx && master);
  }

  function clearPlinks() {
    if (plinkTimer && win && typeof win.clearTimeout === 'function') {
      win.clearTimeout(plinkTimer);
    }
    plinkTimer = 0;
  }

  function fadeAmbient(target, ms) {
    ambientTarget = target;
    if (!ambientGain || !ctx) return;
    safeRamp(ambientGain.gain, target, ctx.currentTime, (ms == null ? FADE_MS : ms) / 1000);
  }

  function schedulePlink() {
    clearPlinks();
    if (!canPlay() || !win || typeof win.setTimeout !== 'function') return;
    const wait = 1800 + Math.random() * 3800;
    plinkTimer = win.setTimeout(() => {
      plinkTimer = 0;
      if (!canPlay()) return;
      try { playDistantPlink(); } catch (_e) { /* ignore */ }
      schedulePlink();
    }, wait);
  }

  function playDistantPlink() {
    if (!canPlay()) return;
    const filt = ctx.createBiquadFilter();
    filt.type = 'lowpass';
    try { filt.frequency.value = 900; } catch (_e) { /* ignore */ }
    const g = envGain(ctx, master, 0.022, 0.02, 0.35);
    if (typeof filt.connect === 'function') filt.connect(g);
    startOsc(ctx, filt, {
      type: 'sine',
      freq: 380 + Math.random() * 260,
      freqEnd: 240 + Math.random() * 80,
      glide: 0.28,
      dur: 0.32
    });
  }

  function startAmbient() {
    if (!ctx || !master) return;
    stopAmbient(true);
    try {
      const seconds = 2;
      const rate = ctx.sampleRate || 44100;
      const buffer = ctx.createBuffer(1, Math.max(rate, Math.floor(rate * seconds)), rate);
      fillSoftNoise(buffer.getChannelData(0));
      const src = ctx.createBufferSource();
      src.buffer = buffer;
      src.loop = true;
      const hp = ctx.createBiquadFilter();
      hp.type = 'highpass';
      try { hp.frequency.value = 80; } catch (_e) { /* ignore */ }
      const lp = ctx.createBiquadFilter();
      lp.type = 'lowpass';
      try { lp.frequency.value = 720; } catch (_e2) { /* ignore */ }
      const g = ctx.createGain();
      try { g.gain.value = 0; } catch (_e3) { /* ignore */ }
      connectChain([src, hp, lp, g, master]);
      try { src.start(); } catch (_e4) { /* ignore */ }
      ambientSrc = src;
      ambientFilter = lp;
      ambientGain = g;
    } catch (_e) {
      ambientSrc = null;
      ambientGain = null;
    }
  }

  function stopAmbient(immediate) {
    clearPlinks();
    if (ambientGain && ctx && !immediate) fadeAmbient(0, FADE_MS);
    const src = ambientSrc;
    ambientSrc = null;
    if (src) {
      const halt = () => {
        try { if (typeof src.stop === 'function') src.stop(); } catch (_e) { /* ignore */ }
        try { if (typeof src.disconnect === 'function') src.disconnect(); } catch (_e2) { /* ignore */ }
      };
      if (immediate || !win || typeof win.setTimeout !== 'function') halt();
      else win.setTimeout(halt, FADE_MS + 40);
    }
    if (immediate) ambientGain = null;
  }

  function syncAmbient() {
    if (!enabled || !ctx) {
      fadeAmbient(0);
      clearPlinks();
      return;
    }
    if (ducked()) {
      fadeAmbient(0);
      clearPlinks();
      return;
    }
    if (!ambientSrc) startAmbient();
    fadeAmbient(AMBIENT_GAIN);
    schedulePlink();
  }

  function ensureContext() {
    if (ctx) {
      if (ctx.state === 'suspended' && typeof ctx.resume === 'function') {
        try {
          const p = ctx.resume();
          if (p && typeof p.catch === 'function') p.catch(() => {});
        } catch (_e) { /* 遵守 autoplay，失敗就等下次手勢 */ }
      }
      return ctx;
    }
    if (!canUseAudio(win, AudioCtor)) return null;
    try {
      ctx = new AudioCtor();
    } catch (_e) {
      ctx = null;
      return null;
    }
    try {
      master = ctx.createGain();
      try { master.gain.value = 1; } catch (_e2) { /* ignore */ }
      if (ctx.destination && typeof master.connect === 'function') master.connect(ctx.destination);
    } catch (_e3) {
      master = null;
    }
    if (ctx.state === 'suspended' && typeof ctx.resume === 'function') {
      try {
        const p = ctx.resume();
        if (p && typeof p.catch === 'function') p.catch(() => {});
      } catch (_e4) { /* ignore */ }
    }
    return ctx;
  }

  function setEnabled(next) {
    if (destroyed) return enabled;
    const want = !!next;
    if (want) {
      const ready = ensureContext();
      if (!ready) {
        enabled = false;
        updateButton(btn, false);
        return false;
      }
      enabled = true;
      writeAudioPreference(storage, true);
      updateButton(btn, true);
      syncAmbient();
      return true;
    }
    enabled = false;
    writeAudioPreference(storage, false);
    updateButton(btn, false);
    fadeAmbient(0);
    stopAmbient(false);
    return false;
  }

  function toggle() {
    return setEnabled(!enabled);
  }

  function setOverlayOpen(open) {
    overlayOpen = !!open;
    if (enabled) syncAmbient();
    return ducked();
  }

  function setDocumentHidden(hidden) {
    documentHidden = !!hidden;
    if (enabled) syncAmbient();
    return ducked();
  }

  function onVisibility() {
    setDocumentHidden(!!(doc && doc.hidden));
  }

  function playFeed() {
    const t = nowOf(o, ctx);
    if (!canPlay()) return false;
    if (shouldThrottle(lastFeedAt, t, FEED_THROTTLE_MS)) return false;
    lastFeedAt = t;
    try {
      const lp = ctx.createBiquadFilter();
      lp.type = 'lowpass';
      try { lp.frequency.value = 1400; } catch (_e) { /* ignore */ }
      const g = envGain(ctx, master, 0.07, 0.008, 0.2);
      if (typeof lp.connect === 'function') lp.connect(g);
      startNoiseBurst(ctx, lp, 0.09);
      startOsc(ctx, g, { type: 'sine', freq: 240, freqEnd: 110, glide: 0.16, dur: 0.2 });
    } catch (_e2) { /* ignore */ }
    return true;
  }

  function playBubbles() {
    const t = nowOf(o, ctx);
    if (!canPlay()) return false;
    if (shouldThrottle(lastBubbleAt, t, BUBBLE_THROTTLE_MS)) return false;
    lastBubbleAt = t;
    try {
      const bp = ctx.createBiquadFilter();
      bp.type = 'bandpass';
      try { bp.frequency.value = 700 + Math.random() * 280; bp.Q && (bp.Q.value = 2.2); } catch (_e) { /* ignore */ }
      const g = envGain(ctx, master, 0.045, 0.01, 0.12);
      if (typeof bp.connect === 'function') bp.connect(g);
      startOsc(ctx, bp, {
        type: 'sine',
        freq: 420 + Math.random() * 180,
        freqEnd: 760 + Math.random() * 200,
        glide: 0.1,
        dur: 0.14
      });
    } catch (_e2) { /* ignore */ }
    return true;
  }

  function playPoke() {
    const t = nowOf(o, ctx);
    if (!canPlay()) return false;
    if (shouldThrottle(lastPokeAt, t, POKE_THROTTLE_MS)) return false;
    lastPokeAt = t;
    try {
      const g = envGain(ctx, master, 0.055, 0.006, 0.14);
      startOsc(ctx, g, { type: 'triangle', freq: 620, freqEnd: 880, glide: 0.08, dur: 0.12 });
      startOsc(ctx, g, { type: 'sine', freq: 980, freqEnd: 520, glide: 0.1, dur: 0.13 });
    } catch (_e) { /* ignore */ }
    return true;
  }

  function playScrub() {
    const t = nowOf(o, ctx);
    if (!canPlay()) return false;
    if (shouldThrottle(lastScrubAt, t, SCRUB_THROTTLE_MS)) return false;
    lastScrubAt = t;
    try {
      const bp = ctx.createBiquadFilter();
      bp.type = 'bandpass';
      try { bp.frequency.value = 1100; bp.Q && (bp.Q.value = 1.4); } catch (_e) { /* ignore */ }
      const g = envGain(ctx, master, 0.028, 0.005, 0.08);
      if (typeof bp.connect === 'function') bp.connect(g);
      startNoiseBurst(ctx, bp, 0.05);
    } catch (_e2) { /* ignore */ }
    return true;
  }

  function onClick(ev) {
    if (ev && typeof ev.preventDefault === 'function') ev.preventDefault();
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    if (ev && typeof ev.stopImmediatePropagation === 'function') ev.stopImmediatePropagation();
    toggle();
  }

  function onPointer(ev) {
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
  }

  if (btn && typeof btn.addEventListener === 'function') {
    btn.addEventListener('click', onClick);
    btn.addEventListener('pointerdown', onPointer);
  }
  if (doc && typeof doc.addEventListener === 'function') {
    doc.addEventListener('visibilitychange', onVisibility);
  }

  // 重整後一律靜音；不依偏好自動播放。
  enabled = false;
  updateButton(btn, false);

  return {
    isEnabled: () => enabled,
    isDucked: () => ducked(),
    isMuted: () => !enabled,
    canPlay,
    getAmbientTarget: () => ambientTarget,
    getContext: () => ctx,
    getButton: () => btn,
    toggle,
    setEnabled,
    setOverlayOpen,
    setDocumentHidden,
    playFeed,
    playBubbles,
    playPoke,
    playScrub,
    destroy() {
      destroyed = true;
      enabled = false;
      clearPlinks();
      stopAmbient(true);
      updateButton(btn, false);
      if (btn && typeof btn.removeEventListener === 'function') {
        btn.removeEventListener('click', onClick);
        btn.removeEventListener('pointerdown', onPointer);
      }
      if (doc && typeof doc.removeEventListener === 'function') {
        doc.removeEventListener('visibilitychange', onVisibility);
      }
      if (ctx && typeof ctx.close === 'function') {
        try {
          const p = ctx.close();
          if (p && typeof p.catch === 'function') p.catch(() => {});
        } catch (_e) { /* ignore */ }
      }
      ctx = null;
      master = null;
    }
  };
}

export default { mountAquariumAudio, canUseAudio, readAudioPreference, writeAudioPreference, shouldThrottle };
