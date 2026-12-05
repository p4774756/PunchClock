/**
 * /meridian 介面主題。
 * 預設 classic（現在的深藍金）；pixel 跟魚缸首頁同一套像素風。
 * ink（古風水墨）、holo（深色全息）先佔位，之後只要補 CSS 變數組，並把 id 加進 MERIDIAN_THEME_ORDER。
 */

export const MERIDIAN_THEME_STORAGE_KEY = 'punchclock-meridian-theme';
export const MERIDIAN_THEME_EVENT = 'mh-themechange';

export const MERIDIAN_THEMES = Object.freeze({
  classic: { id: 'classic', label: '經典深藍金' },
  pixel: { id: 'pixel', label: '像素風' },
  ink: { id: 'ink', label: '古風水墨' },
  holo: { id: 'holo', label: '深色全息' }
});

/** 切換鈕會輪到的主題；ink、holo 做好再加進來。 */
export const MERIDIAN_THEME_ORDER = Object.freeze(['classic', 'pixel']);

/** 3D 攝影棚配色。classic 必須跟現在一樣。 */
export const MERIDIAN_STUDIO_PALETTE = Object.freeze({
  classic: Object.freeze({
    bg: Object.freeze({
      day: Object.freeze(['#34406a', '#1c2542', '#0f1426']),
      sunset: Object.freeze(['#4a3a5e', '#251d3d', '#120f22']),
      night: Object.freeze(['#141c34', '#0b1124', '#04060d'])
    }),
    dither: false,
    stage: '#0d1428',
    plat: 0x2a3250,
    platEmissive: 0x141c38,
    rim: 0x9cc0ff,
    glowInner: 'rgba(140,180,255,0.55)',
    glowOuter: 'rgba(140,180,255,0)'
  }),
  pixel: Object.freeze({
    bg: Object.freeze({
      day: Object.freeze(['#1a5a78', '#0d3c58', '#082830']),
      sunset: Object.freeze(['#2a4860', '#163048', '#0c202c']),
      night: Object.freeze(['#0a1c2c', '#071420', '#040a12'])
    }),
    dither: true,
    stage: '#061931',
    plat: 0x163848,
    platEmissive: 0x0a2430,
    rim: 0xd4b45a,
    glowInner: 'rgba(201,166,74,0.55)',
    glowOuter: 'rgba(201,166,74,0)'
  })
});


export function themeHexNumber(hex) {
  const h = String(hex || '').replace('#', '');
  return parseInt(h, 16);
}

const BAYER4 = [
  [0, 8, 2, 10],
  [12, 4, 14, 6],
  [3, 11, 1, 9],
  [15, 7, 13, 5]
];

function hexRgb(hex) {
  const h = String(hex || '').replace('#', '');
  return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
}

function lerpRgb(a, b, t) {
  return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t];
}

/** 在 2D canvas 上畫出該主題的攝影棚背景（classic 柔和漸層、pixel 較細的點陣）。 */
export function fillMeridianStudioCanvas(ctx, width, height, theme, period) {
  const pal = studioPaletteFor(theme);
  const colors = pal.bg[period] && pal.bg[period].length ? pal.bg[period] : pal.bg.day;
  if (!pal.dither) {
    const grd = ctx.createLinearGradient(0, 0, 0, height);
    grd.addColorStop(0, colors[0]);
    grd.addColorStop(0.55, colors[1]);
    grd.addColorStop(1, colors[2]);
    ctx.fillStyle = grd;
    ctx.fillRect(0, 0, width, height);
    return pal;
  }
  const c0 = hexRgb(colors[0]);
  const c1 = hexRgb(colors[1]);
  const c2 = hexRgb(colors[2]);
  const img = ctx.createImageData(width, height);
  const data = img.data;
  for (let y = 0; y < height; y++) {
    const ty = y / Math.max(1, height - 1);
    const col = ty < 0.55 ? lerpRgb(c0, c1, ty / 0.55) : lerpRgb(c1, c2, (ty - 0.55) / 0.45);
    for (let x = 0; x < width; x++) {
      const th = (BAYER4[y & 3][x & 3] + 0.5) / 16 - 0.5;
      const i = (y * width + x) * 4;
      const step = 16;
      data[i] = Math.max(0, Math.min(255, Math.round((col[0] + th * 20) / step) * step));
      data[i + 1] = Math.max(0, Math.min(255, Math.round((col[1] + th * 20) / step) * step));
      data[i + 2] = Math.max(0, Math.min(255, Math.round((col[2] + th * 20) / step) * step));
      data[i + 3] = 255;
    }
  }
  ctx.putImageData(img, 0, 0);
  return pal;
}

export function isMeridianTheme(id) {
  return !!(id && MERIDIAN_THEMES[id]);
}

export function isSwitchableMeridianTheme(id) {
  return MERIDIAN_THEME_ORDER.includes(id);
}

export function normalizeMeridianTheme(raw) {
  const id = String(raw == null ? '' : raw).trim().toLowerCase();
  return isMeridianTheme(id) ? id : 'classic';
}

export function studioPaletteFor(theme) {
  const id = normalizeMeridianTheme(theme);
  return MERIDIAN_STUDIO_PALETTE[id] || MERIDIAN_STUDIO_PALETTE.classic;
}

export function readThemeFromSearch(search) {
  const raw = typeof search === 'string' ? search : '';
  if (!raw) return null;
  const q = raw.charAt(0) === '?' ? raw.slice(1) : raw;
  let params;
  try {
    params = new URLSearchParams(q);
  } catch {
    return null;
  }
  const t = params.get('theme');
  if (t == null || String(t).trim() === '') return null;
  const id = String(t).trim().toLowerCase();
  return isMeridianTheme(id) ? id : null;
}

export function readThemeFromStorage(storage) {
  if (!storage || typeof storage.getItem !== 'function') return null;
  try {
    const v = storage.getItem(MERIDIAN_THEME_STORAGE_KEY);
    if (v == null || String(v).trim() === '') return null;
    const id = String(v).trim().toLowerCase();
    return isMeridianTheme(id) ? id : null;
  } catch {
    return null;
  }
}

/**
 * 解析要用的主題：網址 ?theme= 優先（方便測試），再來是 localStorage，最後是 classic。
 * 網址參數本身不會寫進 localStorage，要等使用者按切換鈕才記住。
 */
export function resolveMeridianTheme({ search, storage } = {}) {
  const fromUrl = readThemeFromSearch(search);
  if (fromUrl) return fromUrl;
  const fromStore = readThemeFromStorage(storage);
  if (fromStore) return fromStore;
  return 'classic';
}

function setThemeAttr(el, id) {
  if (el && typeof el.setAttribute === 'function') el.setAttribute('data-mh-theme', id);
}

export function applyMeridianTheme(theme, { doc, storage, persist = false } = {}) {
  const id = normalizeMeridianTheme(theme);
  const document = doc || (typeof globalThis.document !== 'undefined' ? globalThis.document : null);
  if (document) {
    setThemeAttr(document.documentElement, id);
    if (typeof document.querySelectorAll === 'function') {
      document.querySelectorAll('.meridian-page, .bdj-root, [data-mh-theme-root]').forEach((el) => {
        setThemeAttr(el, id);
      });
    }
    if (typeof document.dispatchEvent === 'function') {
      let ev;
      try {
        ev = new CustomEvent(MERIDIAN_THEME_EVENT, { detail: { theme: id } });
      } catch {
        ev = { type: MERIDIAN_THEME_EVENT, detail: { theme: id } };
      }
      document.dispatchEvent(ev);
    }
  }
  if (persist && storage && typeof storage.setItem === 'function') {
    try {
      storage.setItem(MERIDIAN_THEME_STORAGE_KEY, id);
    } catch {
      /* private mode 等寫不進去就略過 */
    }
  }
  return id;
}

export function nextMeridianTheme(current) {
  const cur = normalizeMeridianTheme(current);
  const i = MERIDIAN_THEME_ORDER.indexOf(cur);
  const idx = i < 0 ? 0 : (i + 1) % MERIDIAN_THEME_ORDER.length;
  return MERIDIAN_THEME_ORDER[idx];
}

function syncToggleButton(btn, theme) {
  if (!btn) return;
  const meta = MERIDIAN_THEMES[theme] || MERIDIAN_THEMES.classic;
  const next = MERIDIAN_THEMES[nextMeridianTheme(theme)];
  const title = `介面風格：${meta.label}（點一下換成${next.label}）`;
  btn.title = title;
  btn.setAttribute('aria-label', title);
  btn.setAttribute('data-mh-theme-current', theme);
  if (!btn.querySelector('.mh-theme-toggle-icon')) {
    btn.innerHTML = '<span class="mh-theme-toggle-icon" aria-hidden="true"></span>';
  }
}

/**
 * 套用主題並在舞台右上角（八段錦左邊）放一顆低調切換鈕。
 */
export function mountMeridianThemeToggle({ doc, win, host } = {}) {
  const document = doc || (typeof globalThis.document !== 'undefined' ? globalThis.document : null);
  const windowObj = win || globalThis;
  const storage = windowObj && windowObj.localStorage;
  const search = windowObj && windowObj.location && windowObj.location.search;
  let theme = resolveMeridianTheme({ search, storage });
  applyMeridianTheme(theme, { doc: document, storage, persist: false });

  const parent = host
    || (document && typeof document.querySelector === 'function'
      && (document.querySelector('[data-private-team-stage]') || document.querySelector('.meridian-page')));
  if (!document || !parent) {
    return {
      getTheme: () => theme,
      setTheme(id, opts) {
        theme = applyMeridianTheme(id, { doc: document, storage, persist: !opts || opts.persist !== false });
        return theme;
      },
      destroy() {}
    };
  }

  let btn = typeof parent.querySelector === 'function' ? parent.querySelector('[data-mh-theme-toggle]') : null;
  if (!btn && typeof document.createElement === 'function') {
    btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'mh-theme-toggle';
    btn.setAttribute('data-mh-theme-toggle', '');
    parent.appendChild(btn);
  }
  syncToggleButton(btn, theme);

  function onClick(ev) {
    if (ev && ev.preventDefault) ev.preventDefault();
    theme = nextMeridianTheme(theme);
    applyMeridianTheme(theme, { doc: document, storage, persist: true });
    syncToggleButton(btn, theme);
  }
  if (btn && typeof btn.addEventListener === 'function') btn.addEventListener('click', onClick);

  return {
    getTheme: () => theme,
    setTheme(id, opts) {
      theme = applyMeridianTheme(id, { doc: document, storage, persist: !opts || opts.persist !== false });
      syncToggleButton(btn, theme);
      return theme;
    },
    destroy() {
      if (btn && typeof btn.removeEventListener === 'function') btn.removeEventListener('click', onClick);
      if (btn && btn.parentNode && typeof btn.parentNode.removeChild === 'function') {
        btn.parentNode.removeChild(btn);
      }
    }
  };
}
