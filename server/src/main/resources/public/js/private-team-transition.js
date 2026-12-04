/**
 * 第一次載入過場：遮住首屏、上樓、水族箱等第一次明顯卡頓。
 * 已完成的 key 在同一個頁面生命週期內不再顯示（重新整理會再出現首屏過場）。
 */

export const TRANSITION_COPY = {
  boot: '準備中…',
  meridian: '載入經絡模特…',
  floor2: '前往二樓…',
  aquarium: '注水中…',
  tv: '開啟影音…',
  projection: '展開投影…',
  dive: '入水中…',
  outfit: '準備服裝…',
  lounge: '準備座位…',
  panel: '載入面板…',
  pipeline: '前往超時空…',
  pipelineExit: '返回辦公室…'
};

export const TRANSITION_KEYS = Object.keys(TRANSITION_COPY);

export const TRANSITION_SAFETY_MS = 20000;
export const TRANSITION_FADE_MS = 320;
export const TRANSITION_FADE_REDUCED_MS = 80;

export function transitionLabel(key) {
  return TRANSITION_COPY[key] || TRANSITION_COPY.boot;
}

export function prefersReducedMotion(win) {
  try {
    return !!(win && win.matchMedia && win.matchMedia('(prefers-reduced-motion: reduce)').matches);
  } catch (_e) {
    return false;
  }
}

export function waitForPaint(win, frames) {
  const w = win || globalThis;
  const n = Math.max(1, Number(frames) || 2);
  return new Promise((resolve) => {
    let left = n;
    const step = () => {
      left -= 1;
      if (left <= 0) {
        resolve();
        return;
      }
      if (typeof w.requestAnimationFrame === 'function') w.requestAnimationFrame(step);
      else w.setTimeout(step, 16);
    };
    if (typeof w.requestAnimationFrame === 'function') w.requestAnimationFrame(step);
    else w.setTimeout(step, 0);
  });
}

export function yieldToMain(win) {
  const w = win || globalThis;
  return new Promise((resolve) => {
    if (typeof w.requestIdleCallback === 'function') {
      w.requestIdleCallback(() => resolve(), { timeout: 48 });
      return;
    }
    if (typeof w.requestAnimationFrame === 'function') {
      w.requestAnimationFrame(() => resolve());
      return;
    }
    w.setTimeout(resolve, 0);
  });
}

/** 把工作拆成每塊最多 chunkSize 個，中間把主執行緒讓出來。 */
export async function runInChunks(items, fn, yieldFn, chunkSize) {
  const list = items || [];
  const size = Math.max(1, Number(chunkSize) || 1);
  const yieldStep = typeof yieldFn === 'function' ? yieldFn : null;
  for (let i = 0; i < list.length; i += size) {
    const end = Math.min(list.length, i + size);
    for (let j = i; j < end; j++) fn(list[j], j);
    if (end < list.length && yieldStep) await yieldStep();
  }
}

function isOpenEl(el) {
  return !!(el && !el.hidden && el.classList.contains('is-open'));
}

/**
 * @param {{ doc?: Document, win?: Window, host?: Element, reducedMotion?: boolean }} opts
 */
export function createTransitionController(opts) {
  const doc = (opts && opts.doc) || (typeof document !== 'undefined' ? document : null);
  const win = (opts && opts.win) || (typeof window !== 'undefined' ? window : globalThis);
  const reduced = opts && typeof opts.reducedMotion === 'boolean'
    ? opts.reducedMotion
    : prefersReducedMotion(win);
  const done = new Set();
  let host = (opts && opts.host) || (doc && doc.querySelector('[data-pt-transition]'));
  let labelEl = null;
  let barEl = null;
  let fillEl = null;
  let currentKey = null;
  let hideTimer = 0;
  let safetyTimer = 0;
  let hideWaiters = [];
  let shownAt = 0;

  function now() {
    return win && win.performance && typeof win.performance.now === 'function' ? win.performance.now() : Date.now();
  }

  function bind() {
    if (!host && doc) host = doc.querySelector('[data-pt-transition]');
    if (!host) return;
    labelEl = host.querySelector('[data-pt-transition-label]');
    barEl = host.querySelector('[data-pt-transition-bar]');
    fillEl = host.querySelector('[data-pt-transition-fill]') || (barEl && barEl.querySelector('i'));
    if (reduced) host.classList.add('is-reduced');
    else host.classList.remove('is-reduced');
  }

  function clearSafety() {
    if (safetyTimer && win && typeof win.clearTimeout === 'function') {
      win.clearTimeout(safetyTimer);
    }
    safetyTimer = 0;
  }

  function armSafety() {
    clearSafety();
    if (!win || typeof win.setTimeout !== 'function') return;
    safetyTimer = win.setTimeout(() => {
      safetyTimer = 0;
      hide(currentKey || 'boot', { force: true });
    }, TRANSITION_SAFETY_MS);
    if (safetyTimer && typeof safetyTimer.unref === 'function') safetyTimer.unref();
  }

  function setProgress(value) {
    bind();
    if (!barEl) return;
    const n = value == null || value === '' ? NaN : Number(value);
    const determinate = Number.isFinite(n);
    barEl.classList.toggle('is-indeterminate', !determinate);
    if (fillEl) {
      const pct = determinate ? Math.max(0, Math.min(1, n)) * 100 : 0;
      fillEl.style.width = determinate ? pct + '%' : '';
    }
    if (host) {
      if (determinate) host.setAttribute('aria-valuenow', String(Math.round(Math.max(0, Math.min(1, n)) * 100)));
      else host.removeAttribute('aria-valuenow');
    }
  }

  function show(key, progress, showOpts) {
    bind();
    const k = TRANSITION_COPY[key] ? key : 'boot';
    if (done.has(k) && k !== 'boot') return false;
    // boot 只在這個頁面還沒關過時顯示；關過就不再擋。
    if (done.has('boot') && k === 'boot' && host && !isOpenEl(host)) return false;
    currentKey = k;
    if (!host) return false;
    if (hideTimer && win && typeof win.clearTimeout === 'function') {
      win.clearTimeout(hideTimer);
      hideTimer = 0;
    }
    host.hidden = false;
    host.classList.remove('is-leaving');
    // OKI-1085：instant 不淡入，下一幀就完整蓋住，接著的同步工作才不會「卡完才閃一下」。
    host.classList.toggle('is-instant', !!(showOpts && showOpts.instant));
    host.classList.add('is-open');
    shownAt = now();
    host.setAttribute('aria-busy', 'true');
    host.setAttribute('aria-hidden', 'false');
    if (labelEl) labelEl.textContent = transitionLabel(k);
    setProgress(progress == null ? null : progress);
    armSafety();
    return true;
  }

  function hide(key, hideOpts) {
    bind();
    const force = !!(hideOpts && hideOpts.force);
    const k = key || currentKey;
    if (k) done.add(k);
    // 首屏關過之後，這個頁面不再因 boot 打開。
    if (k === 'boot' || currentKey === 'boot') done.add('boot');
    clearSafety();
    if (!host || !isOpenEl(host)) {
      currentKey = null;
      hideWaiters.splice(0).forEach((fn) => fn());
      return Promise.resolve();
    }
    const fade = reduced ? 0 : TRANSITION_FADE_MS;
    host.classList.remove('is-instant');
    host.classList.add('is-leaving');
    host.classList.remove('is-open');
    host.setAttribute('aria-busy', 'false');
    host.setAttribute('aria-hidden', 'true');
    currentKey = null;
    return new Promise((resolve) => {
      hideWaiters.push(resolve);
      const finish = () => {
        if (hideTimer && win && typeof win.clearTimeout === 'function') win.clearTimeout(hideTimer);
        hideTimer = 0;
        if (host) {
          host.hidden = true;
          host.classList.remove('is-leaving');
        }
        hideWaiters.splice(0).forEach((fn) => fn());
      };
      if (force || reduced || fade <= 0) {
        finish();
        return;
      }
      hideTimer = win.setTimeout(finish, fade + 40);
    });
  }

  async function cover(key, work, coverOpts) {
    const k = TRANSITION_COPY[key] ? key : 'boot';
    const already = wasShown(k);
    const always = !!(coverOpts && coverOpts.always);
    if (already && !always) {
      return typeof work === 'function' ? work() : work;
    }
    show(k, coverOpts && 'progress' in coverOpts ? coverOpts.progress : null, { instant: !!(coverOpts && coverOpts.instant) });
    const paintFrames = (coverOpts && coverOpts.paintFrames) || 2;
    if (!reduced || (coverOpts && coverOpts.forcePaint)) {
      await waitForPaint(win, paintFrames);
    } else {
      await waitForPaint(win, 1);
    }
    let result;
    try {
      result = await (typeof work === 'function' ? work() : work);
      if (coverOpts && typeof coverOpts.warm === 'function') await coverOpts.warm();
    } catch (err) {
      await hide(k, { force: true });
      throw err;
    }
    // OKI-1085：出現了就至少停 minVisibleMs，看得到字再淡出，不會一閃即逝。
    const minVisible = Number(coverOpts && coverOpts.minVisibleMs) || 0;
    const left = minVisible - (now() - shownAt);
    if (left > 0 && !reduced && win && typeof win.setTimeout === 'function') {
      await new Promise((resolve) => win.setTimeout(resolve, left));
    }
    await hide(k);
    return result;
  }

  function wasShown(key) {
    return done.has(key);
  }

  function isOpen() {
    bind();
    return isOpenEl(host);
  }

  function remember(key) {
    if (key) done.add(key);
  }

  function resetForTests() {
    done.clear();
    currentKey = null;
    clearSafety();
    if (hideTimer && win && typeof win.clearTimeout === 'function') win.clearTimeout(hideTimer);
    hideTimer = 0;
    if (host) {
      host.hidden = true;
      host.classList.remove('is-open', 'is-leaving');
      host.setAttribute('aria-busy', 'false');
    }
  }

  bind();
  return {
    show,
    hide,
    cover,
    setProgress,
    wasShown,
    isOpen,
    remember,
    resetForTests,
    get key() {
      return currentKey;
    },
    get host() {
      return host;
    },
    reducedMotion: reduced
  };
}

/**
 * 閒置時預載。隱藏分頁不跑；手機（coarse）延後較久。
 * task 應自己再檢查 document.hidden。
 */
export function scheduleIdlePrefetch(win, task, prefetchOpts) {
  const w = win || globalThis;
  const opts = prefetchOpts || {};
  const coarse = typeof opts.coarse === 'boolean'
    ? opts.coarse
    : !!(w.matchMedia && w.matchMedia('(pointer: coarse)').matches);
  const delay = Number.isFinite(opts.delay) ? opts.delay : (coarse ? 4000 : 1200);
  const idleTimeout = Number.isFinite(opts.idleTimeout) ? opts.idleTimeout : (coarse ? 8000 : 4000);
  let cancelled = false;
  const doc = w.document;
  const run = () => {
    if (cancelled) return;
    if (doc && doc.hidden) return;
    if (opts.reducedMotion && coarse) return;
    try {
      const result = task();
      if (result && typeof result.then === 'function') result.catch(() => {});
    } catch (_e) { /* 預載失敗可忽略 */ }
  };
  const kick = () => {
    if (cancelled) return;
    if (typeof w.requestIdleCallback === 'function') w.requestIdleCallback(run, { timeout: idleTimeout });
    else w.setTimeout(run, 0);
  };
  const timer = w.setTimeout(kick, delay);
  return () => {
    cancelled = true;
    if (typeof w.clearTimeout === 'function') w.clearTimeout(timer);
  };
}

export function canPrefetchNow(win) {
  const w = win || globalThis;
  const doc = w.document;
  if (doc && doc.hidden) return false;
  // #1106：過場（含第一次上樓的「前往二樓…」）進行中不要再啟動預建，避免跟 setFloor 的 warmUp 搶編譯。
  if (doc && typeof doc.querySelector === 'function' && doc.querySelector('.pt-transition.is-open')) return false;
  return true;
}

/**
 * #1106：裝置回報的記憶體小於 4GB 時，二樓只做網路預載，不預掛經絡模特，以免一樓就佔掉手機記憶體。
 * 沒有 deviceMemory（例如 iOS）時照常預建。
 */
export function shouldPrebuildFloor2(win) {
  const w = win || globalThis;
  const nav = w && w.navigator;
  const mem = nav ? Number(nav.deviceMemory) : NaN;
  if (Number.isFinite(mem) && mem < 4) return false;
  return true;
}


/**
 * OKI-1085：只預編譯一個物件（可藏起來）的材質，用場景的燈光；有 KHR_parallel_shader_compile 時
 * compileAsync 在背景編，不擋主執行緒。接著 initTexture 先上傳貼圖。
 */
export async function warmWebGLObject(renderer, obj, scene, camera) {
  if (!renderer || !obj || !camera) return;
  try {
    if (typeof renderer.compileAsync === 'function') await renderer.compileAsync(obj, camera, scene || obj);
    else if (typeof renderer.compile === 'function') renderer.compile(obj, camera, scene || obj);
  } catch (_e) { /* 編譯失敗就留給第一次畫 */ }
  if (typeof renderer.initTexture === 'function' && typeof obj.traverse === 'function') {
    obj.traverse((o) => {
      const raw = o && o.material;
      const mats = Array.isArray(raw) ? raw : raw ? [raw] : [];
      for (let i = 0; i < mats.length; i++) {
        const m = mats[i];
        if (!m) continue;
        for (let k = 0; k < TEXTURE_KEYS.length; k++) {
          const tex = m[TEXTURE_KEYS[k]];
          if (tex) {
            try { renderer.initTexture(tex); } catch (_e) { /* 略過 */ }
          }
        }
      }
    });
  }
}

const TEXTURE_KEYS = ['map', 'emissiveMap', 'normalMap', 'roughnessMap', 'metalnessMap', 'alphaMap', 'gradientMap', 'sheenColorMap', 'clearcoatMap'];

/** 過場關掉前暖機：編譯 shader、initTexture、先畫幾幀。沒有 renderer 時靜默略過。
 * 有 compileAsync 時走非同步編譯（KHR_parallel_shader_compile），避免同步 compile 卡住主執行緒。
 */
export async function warmWebGLRenderer(renderer, scene, camera, win, warmOpts) {
  if (!renderer) return;
  try {
    if (scene && camera && typeof renderer.compileAsync === 'function') {
      await renderer.compileAsync(scene, camera);
    } else if (scene && camera && typeof renderer.compile === 'function') {
      renderer.compile(scene, camera);
    }
  } catch (_e) { /* 編譯失敗仍繼續畫幀 */ }
  if (typeof renderer.initTexture === 'function' && scene && typeof scene.traverse === 'function') {
    scene.traverse((obj) => {
      const raw = obj && obj.material;
      const mats = Array.isArray(raw) ? raw : raw ? [raw] : [];
      for (let i = 0; i < mats.length; i++) {
        const m = mats[i];
        if (!m) continue;
        for (let k = 0; k < TEXTURE_KEYS.length; k++) {
          const tex = m[TEXTURE_KEYS[k]];
          if (tex) {
            try { renderer.initTexture(tex); } catch (_e) { /* 略過 */ }
          }
        }
      }
    });
  }
  const frames = Math.max(0, Number(warmOpts && warmOpts.frames) || 3);
  for (let i = 0; i < frames; i++) {
    try {
      if (scene && camera && typeof renderer.render === 'function') renderer.render(scene, camera);
    } catch (_e) { /* 略過 */ }
    if (win) await waitForPaint(win, 1);
  }
}
