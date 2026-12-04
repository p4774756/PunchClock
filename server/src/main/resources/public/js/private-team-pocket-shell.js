/** 不透明霧面機殼色盤。改 POCKET_SHELL_COLOR_ID 即可換色。 */

export const POCKET_SHELL_COLORS = {
  cream: { id: 'cream', name: '奶油白', body: '#EDE6D6' },
  berry: { id: 'berry', name: '莓紅', body: '#A8264A' },
  mint: { id: 'mint', name: '薄荷綠', body: '#7FC4AE' },
  navy: { id: 'navy', name: '海軍藍', body: '#2A3E7A' },
  yellow: { id: 'yellow', name: '奶油黃', body: '#F2B632' },
  pink: { id: 'pink', name: '櫻花粉', body: '#E57C98' },
  orange: { id: 'orange', name: '橙', body: '#EE7A1E' },
  charcoal: { id: 'charcoal', name: '炭黑金', body: '#2B2B2B', accent: 'gold' }
};

/** 目前機殼色：使用者選了 5 奶油黃（不透明霧面）。 */
export const POCKET_SHELL_COLOR_ID = 'yellow';

function clampByte(n) {
  return Math.max(0, Math.min(255, Math.round(n)));
}

export function hexToRgb(hex) {
  const raw = String(hex || '').trim().replace('#', '');
  const h = raw.length === 3 ? raw.split('').map((c) => c + c).join('') : raw;
  const n = parseInt(h, 16);
  if (!Number.isFinite(n) || h.length !== 6) return { r: 0, g: 0, b: 0 };
  return { r: (n >> 16) & 255, g: (n >> 8) & 255, b: n & 255 };
}

export function rgbToHex(r, g, b) {
  const h = (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
  return '#' + h.toString(16).padStart(6, '0');
}

function mixHex(hex, other, t) {
  const a = hexToRgb(hex);
  const b = hexToRgb(other);
  const k = Math.max(0, Math.min(1, Number(t) || 0));
  return rgbToHex(a.r + (b.r - a.r) * k, a.g + (b.g - a.g) * k, a.b + (b.b - a.b) * k);
}

function relativeLuma(hex) {
  const { r, g, b } = hexToRgb(hex);
  return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255;
}

export function pocketShellTheme(colorId) {
  const id = colorId == null || colorId === '' ? POCKET_SHELL_COLOR_ID : colorId;
  const entry = POCKET_SHELL_COLORS[id] || POCKET_SHELL_COLORS.yellow;
  const gold = entry.accent === 'gold';
  const light = relativeLuma(entry.body) > 0.45;
  return {
    id: entry.id,
    name: entry.name,
    body: entry.body,
    bodyHi: mixHex(entry.body, '#ffffff', 0.22),
    bodyLo: mixHex(entry.body, '#000000', 0.18),
    bodyBorder: mixHex(entry.body, '#000000', 0.32),
    dpad: gold ? '#C9A227' : '#2A2A2E',
    ab: gold ? '#C9A227' : '#2A2A2E',
    pill: gold ? '#B88918' : '#4A4A50',
    label: light ? '#3A3220' : 'rgba(255,255,255,0.86)',
    meta: light ? '#3A3220' : 'rgba(255,255,255,0.88)',
    speaker: mixHex(entry.body, '#000000', 0.38),
    bezel: '#2A2A30',
    faceLabel: '#C8C4C0'
  };
}

const CSS_VARS = [
  ['body', '--pt-pocket-shell'],
  ['bodyHi', '--pt-pocket-shell-hi'],
  ['bodyLo', '--pt-pocket-shell-lo'],
  ['bodyBorder', '--pt-pocket-shell-border'],
  ['dpad', '--pt-pocket-dpad'],
  ['ab', '--pt-pocket-ab'],
  ['pill', '--pt-pocket-pill'],
  ['label', '--pt-pocket-label'],
  ['meta', '--pt-pocket-meta'],
  ['speaker', '--pt-pocket-speaker'],
  ['bezel', '--pt-pocket-bezel'],
  ['faceLabel', '--pt-pocket-face-label']
];

/** 把色盤寫進元素的 CSS 變數，彈窗機身與 3D 共用同一套數字。 */
export function applyPocketShellTheme(el, colorId) {
  const theme = pocketShellTheme(colorId);
  if (!el || !el.style || typeof el.style.setProperty !== 'function') return theme;
  for (const [key, prop] of CSS_VARS) {
    el.style.setProperty(prop, theme[key]);
  }
  return theme;
}

export function pocketShellThreeColor(colorId) {
  const { r, g, b } = hexToRgb(pocketShellTheme(colorId).body);
  return (r << 16) | (g << 8) | b;
}
