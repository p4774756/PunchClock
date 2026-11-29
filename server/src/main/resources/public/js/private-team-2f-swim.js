/**
 * 二樓經絡模特泳裝：款式／顏色資料、localStorage，以及挑選面板 HTML。
 * 著色在 private-team-2f-girl.js 用遮罩合成，這裡不碰 Three。
 *
 * 加新款（例如 F 綁帶、G 荷葉邊）只需：
 *   1. 在 SWIM_STYLES 加 { id: 'F', label: '綁帶' }
 *   2. 把 mask-f.webp 放到 /assets/private-team/2f/swim/
 * 挑選面板、儲存與換色會自動跟上，不必改其他邏輯。
 */
export const SWIM_STORAGE_KEY = 'punchclock.office.meridianSwim.v1';

export const SWIM_STYLES = [
  { id: 'A', label: '抹胸+三角褲' },
  { id: 'B', label: '運動短上衣+平口褲' },
  { id: 'C', label: '露背連身泳裝' },
  { id: 'D', label: '繞頸比基尼' },
  { id: 'E', label: '高領短上衣+高腰褲' },
  { id: 'F', label: '綁帶比基尼' },
  { id: 'G', label: '荷葉邊比基尼' },
  { id: 'H', label: '交叉帶比基尼' },
  { id: 'I', label: '高衩開背連身' },
  { id: 'J', label: '小裙比基尼' }
];

/**
 * 青綠是現況預設，另外 6 色與示意圖相同。
 * 沒有白色滾邊：邊緣用同一顏色略深的色（見 EDGE_SHADE）。
 */
export const SWIM_COLORS = [
  { id: 'teal', label: '青綠', rgb: [8, 158, 152] },
  { id: 'white', label: '白色', rgb: [255, 255, 255] },
  { id: 'black', label: '黑色', rgb: [22, 22, 26] },
  { id: 'pink', label: '粉紅', rgb: [216, 128, 148] },
  { id: 'navy', label: '深藍', rgb: [22, 50, 102] },
  { id: 'wine', label: '酒紅', rgb: [122, 28, 48] },
  { id: 'lavender', label: '薰衣草紫', rgb: [155, 124, 184] }
];

/** 邊緣相對布料的亮度（略深，不是白邊）。 */
export const SWIM_EDGE_SHADE = 0.78;

export const SWIM_DEFAULT = { style: 'A', color: 'teal' };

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
    return normalizeSwimChoice(JSON.parse(raw));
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
    /* 隱私模式寫不進去就略過，畫面仍可切換。 */
  }
  return next;
}

export function swimMaskUrl(styleId) {
  const id = (STYLE_IDS.has(styleId) ? styleId : SWIM_DEFAULT.style).toLowerCase();
  return '/assets/private-team/2f/swim/mask-' + id + '.webp';
}

/**
 * 把皮膚底圖與款式遮罩合成到 dest 的 2d context。
 * 遮罩：R＝布料、G＝邊緣（同色略深，不是白邊）、B＝布料深淺（128 為中）。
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
  const edge = isWhite ? 0.9 : SWIM_EDGE_SHADE;
  const toneLo = isWhite ? 0.82 : 0.55;
  const toneHi = isWhite ? 0.18 : 0.45;
  for (let i = 0; i < bd.length; i += 4) {
    const cov = md[i] / 255;
    if (cov <= 0.01) continue;
    const rim = md[i + 1] / 255;
    const shade = md[i + 2] > 0 ? md[i + 2] / 255 : 0.92;
    const tone = Math.min(1, (toneLo + toneHi * shade) * (1 - rim * (1 - edge)));
    bd[i] = Math.round(bd[i] * (1 - cov) + cr * tone * cov);
    bd[i + 1] = Math.round(bd[i + 1] * (1 - cov) + cg * tone * cov);
    bd[i + 2] = Math.round(bd[i + 2] * (1 - cov) + cb * tone * cov);
    bd[i + 3] = 255;
  }
  destCtx.putImageData(base, 0, 0);
}

function esc(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
  }[c]));
}

/** 二樓服裝鈕打開的夜間 HUD 挑選面板。 */
export function swimPickerHtml(choice) {
  const cur = normalizeSwimChoice(choice);
  const styles = SWIM_STYLES.map((s) => {
    const on = s.id === cur.style;
    return (
      '<button type="button" class="pt-2f-swim-style" data-pt-2f-swim-style="' +
      s.id +
      '" aria-pressed="' +
      (on ? 'true' : 'false') +
      '"><span class="pt-2f-swim-style-id">' +
      s.id +
      '</span><span class="pt-2f-swim-style-label">' +
      esc(s.label) +
      '</span></button>'
    );
  }).join('');
  const colors = SWIM_COLORS.map((c) => {
    const on = c.id === cur.color;
    const rgb = 'rgb(' + c.rgb.join(',') + ')';
    return (
      '<button type="button" class="pt-2f-swim-swatch" data-pt-2f-swim-color="' +
      c.id +
      '" aria-pressed="' +
      (on ? 'true' : 'false') +
      '" aria-label="' +
      esc(c.label) +
      '" title="' +
      esc(c.label) +
      '" style="--sw:' +
      rgb +
      '"></button>'
    );
  }).join('');
  return (
    '<div class="pt-2f-swim-picker" data-pt-2f-swim-picker hidden role="dialog" aria-label="經絡模特服裝">' +
    '<p class="pt-2f-swim-heading">款式</p>' +
    '<div class="pt-2f-swim-styles" role="group" aria-label="泳裝款式">' +
    styles +
    '</div>' +
    '<p class="pt-2f-swim-heading">顏色</p>' +
    '<div class="pt-2f-swim-colors" role="group" aria-label="泳裝顏色">' +
    colors +
    '</div></div>'
  );
}

export function paintSwimPicker(root, choice) {
  if (!root) return;
  const cur = normalizeSwimChoice(choice);
  root.querySelectorAll('[data-pt-2f-swim-style]').forEach((btn) => {
    btn.setAttribute('aria-pressed', btn.getAttribute('data-pt-2f-swim-style') === cur.style ? 'true' : 'false');
  });
  root.querySelectorAll('[data-pt-2f-swim-color]').forEach((btn) => {
    btn.setAttribute('aria-pressed', btn.getAttribute('data-pt-2f-swim-color') === cur.color ? 'true' : 'false');
  });
}
