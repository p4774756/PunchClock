/**
 * 二樓經絡模特泳裝：固定為 E 款高領短上衣＋高腰褲、酒紅色。
 * 著色在 private-team-2f-girl.js 用遮罩合成，這裡不碰 Three。
 * 不再提供款式／顏色挑選面板。
 */
export const SWIM_STORAGE_KEY = 'punchclock.office.meridianSwim.v1';

export const SWIM_STYLES = [
  { id: 'E', label: '高領短上衣+高腰褲' }
];

export const SWIM_COLORS = [
  { id: 'wine', label: '酒紅', rgb: [122, 28, 48] }
];

export const SWIM_DEFAULT = { style: 'E', color: 'wine' };

const STYLE_IDS = new Set(SWIM_STYLES.map((s) => s.id));
const COLOR_IDS = new Set(SWIM_COLORS.map((c) => c.id));

export function swimStyle(id) {
  return SWIM_STYLES.find((s) => s.id === id) || SWIM_STYLES[0];
}

export function swimColor(id) {
  return SWIM_COLORS.find((c) => c.id === id) || SWIM_COLORS[0];
}

export function normalizeSwimChoice(raw) {
  const src = raw && typeof raw === 'object' ? raw : {};
  const style = STYLE_IDS.has(src.style) ? src.style : SWIM_DEFAULT.style;
  const color = COLOR_IDS.has(src.color) ? src.color : SWIM_DEFAULT.color;
  return { style, color };
}

export function loadSwimChoice(store) {
  if (!store || typeof store.getItem !== 'function') return { ...SWIM_DEFAULT };
  try {
    const raw = store.getItem(SWIM_STORAGE_KEY);
    if (!raw) return { ...SWIM_DEFAULT };
    const next = normalizeSwimChoice(JSON.parse(raw));
    try {
      const parsed = JSON.parse(raw);
      if (parsed.style !== next.style || parsed.color !== next.color) {
        store.setItem(SWIM_STORAGE_KEY, JSON.stringify(next));
      }
    } catch (e) {
      /* 隱私模式寫不進去就略過。 */
    }
    return next;
  } catch (e) {
    return { ...SWIM_DEFAULT };
  }
}

export function saveSwimChoice(store, choice) {
  if (!store || typeof store.setItem !== 'function') return normalizeSwimChoice(choice);
  const next = normalizeSwimChoice(choice);
  try {
    store.setItem(SWIM_STORAGE_KEY, JSON.stringify(next));
  } catch (e) {
    /* 隱私模式寫不進去就略過，畫面仍可使用預設。 */
  }
  return next;
}

/** 遮罩快取版本；柔邊或剪裁更新時請遞增，避免瀏覽器沿用舊的 mask-e.webp。 */
export const SWIM_MASK_CACHE = '1082';

export function swimMaskUrl(styleId) {
  const id = (STYLE_IDS.has(styleId) ? styleId : SWIM_DEFAULT.style).toLowerCase();
  return '/assets/private-team/2f/swim/mask-' + id + '.webp?v=' + SWIM_MASK_CACHE;
}

/**
 * 把皮膚底圖與款式遮罩合成到 dest 的 2d context。
 * 遮罩：R＝布料（含柔邊）、G＝保留但不使用（不再畫邊線）、B＝布料深淺（128 為中）。
 * 著色為單一顏色，只用 B 頻道深淺，不加輪廓線。合成時用線性過濾與 mipmap，避免鋸齒。
 */
export function composeSwimInto(destCtx, skinImg, maskImg, colorId) {
  const w = destCtx.canvas.width;
  const h = destCtx.canvas.height;
  destCtx.clearRect(0, 0, w, h);
  destCtx.drawImage(skinImg, 0, 0, w, h);
  if (!maskImg) return;
  const doc = destCtx.canvas.ownerDocument || (typeof document !== 'undefined' ? document : null);
  if (!doc) return;
  const tmp = doc.createElement('canvas');
  tmp.width = w;
  tmp.height = h;
  const mctx = tmp.getContext('2d');
  mctx.drawImage(maskImg, 0, 0, w, h);
  const base = destCtx.getImageData(0, 0, w, h);
  const mask = mctx.getImageData(0, 0, w, h);
  const bd = base.data;
  const md = mask.data;
  const col = swimColor(colorId);
  const cr = col.rgb[0], cg = col.rgb[1], cb = col.rgb[2];
  const isWhite = colorId === 'white';
  const toneLo = isWhite ? 0.82 : 0.55;
  const toneHi = isWhite ? 0.18 : 0.45;
  for (let i = 0; i < bd.length; i += 4) {
    const cov = md[i] / 255;
    if (cov <= 0.01) continue;
    const shade = md[i + 2] > 0 ? md[i + 2] / 255 : 0.92;
    const tone = Math.min(1, toneLo + toneHi * shade);
    bd[i] = Math.round(bd[i] * (1 - cov) + cr * tone * cov);
    bd[i + 1] = Math.round(bd[i + 1] * (1 - cov) + cg * tone * cov);
    bd[i + 2] = Math.round(bd[i + 2] * (1 - cov) + cb * tone * cov);
    bd[i + 3] = 255;
  }
  destCtx.putImageData(base, 0, 0);
}
