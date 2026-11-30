/**
 * OKI-239：講義「陸、基準穴」12 區。主名單優先；背俞依椎骨歸入背部或腰部（已在主名單者不重複）。
 * 講義用字對應：翼風→翳風、瘡門→瘂門、膓俞→肓俞、膏育→膏肓、大杳→大杼、髋→髖。
 */

import { ACUPOINT_MERIDIANS, acupointCardModel } from './private-team-2f-acupoints.js';

/** 選一區時預設轉背面（背／腰／臀）。其餘先正面，單穴再視需要轉身。 */
export const REGION_BACK_DEFAULT = new Set(['back', 'waist', 'buttock']);

/** 單穴即使在正面區，也需要背面（頭頸後項、委中）。 */
export const REGION_BACK_POINT_CODES = new Set(['GV16', 'GB20', 'GV15', 'BL10', 'GV14', 'BL40']);

export const ACUPOINT_REGIONS = [
  {
    id: 'head-neck',
    no: 1,
    name: '頭頸部',
    title: '一、頭頸部',
    note: '',
    codes: [
      'GV20', 'GV23', 'GV24+', 'GV26', 'CV24', 'CV23', 'CV22',
      'BL2', 'BL1', 'LI20', 'GB14', 'EX-HN4', 'ST1', 'ST2', 'ST3', 'ST4', 'ST9',
      'TE23', 'EX-HN5', 'GB1', 'SI18', 'TE21', 'SI19', 'GB2', 'ST6', 'TE17',
      'GB21', 'ST12', 'GV16', 'GB20', 'GV15', 'BL10', 'GV14'
    ]
  },
  {
    id: 'chest',
    no: 2,
    name: '胸部',
    title: '二、胸部',
    note: '橫膈膜以上',
    codes: ['CV17', 'KI23', 'ST17', 'PC1', 'SP18'],
    extraCodes: ['LU2', 'LU1']
  },
  {
    id: 'abdomen',
    no: 3,
    name: '腹部',
    title: '三、腹部',
    note: '橫膈膜以下',
    codes: ['CV14', 'CV8', 'KI16', 'ST25', 'SP15', 'GB26']
  },
  {
    id: 'back',
    no: 4,
    name: '背部',
    title: '四、背部',
    note: '',
    codes: ['BL14', 'BL43', 'SI11', 'SI9'],
    extraCodes: ['BL11', 'BL12', 'BL13', 'BL15', 'BL16', 'BL17', 'BL18', 'BL19', 'BL20', 'BL21']
  },
  {
    id: 'waist',
    no: 5,
    name: '腰部',
    title: '五、腰部',
    note: '',
    codes: ['GV4', 'BL23', 'BL52'],
    extraCodes: ['BL22']
  },
  {
    id: 'buttock',
    no: 6,
    name: '臀部',
    title: '六、臀部',
    note: '',
    codes: ['GV2', 'BL34', 'BL30', 'BL54']
  },
  {
    id: 'shoulder',
    no: 7,
    name: '肩關節',
    title: '七、肩關節',
    note: '',
    codes: ['LI15', 'TE14', 'SI10']
  },
  {
    id: 'elbow',
    no: 8,
    name: '肘關節',
    title: '八、肘關節',
    note: '',
    codes: ['LU5', 'PC3', 'HT3', 'LI11', 'TE10', 'SI8']
  },
  {
    id: 'wrist',
    no: 9,
    name: '腕關節',
    title: '九、腕關節',
    note: '',
    codes: ['LU9', 'PC7', 'HT7', 'LI5', 'TE4', 'SI5']
  },
  {
    id: 'hip',
    no: 10,
    name: '髖關節',
    title: '十、髖關節',
    note: '',
    codes: ['GB30', 'SP12']
  },
  {
    id: 'knee',
    no: 11,
    name: '膝關節',
    title: '十一、膝關節',
    note: '',
    codes: ['ST35', 'GB34', 'BL40', 'SP9', 'LR8', 'KI10']
  },
  {
    id: 'ankle',
    no: 12,
    name: '踝關節',
    title: '十二、踝關節',
    note: '',
    codes: ['ST41', 'GB40', 'BL60', 'LR4', 'SP5', 'KI3']
  }
];

const REGION_BY_ID = new Map(ACUPOINT_REGIONS.map((r) => [r.id, r]));

/** 主名單＋背俞補穴（已在主名單者不會重複），照講義再椎骨順序。 */
export function regionCodes(region) {
  const r = typeof region === 'string' ? REGION_BY_ID.get(region) : region;
  if (!r) return [];
  const seen = new Set();
  const out = [];
  for (const c of r.codes.concat(r.extraCodes || [])) {
    if (seen.has(c)) continue;
    seen.add(c);
    out.push(c);
  }
  return out;
}

export function acupointRegion(id) {
  return REGION_BY_ID.get(id) || null;
}

/** 一穴所屬區域（主名單優先，其次補穴）。查不到回傳 null。 */
export function regionForCode(code) {
  for (const r of ACUPOINT_REGIONS) {
    if (r.codes.indexOf(code) >= 0) return r;
  }
  for (const r of ACUPOINT_REGIONS) {
    if ((r.extraCodes || []).indexOf(code) >= 0) return r;
  }
  return null;
}

/** 區域模式下，說明卡上一穴／下一穴照講義（主名單再補穴）順序。 */
export function regionOrder(points, regionId) {
  const codes = regionCodes(regionId);
  const idx = new Map(points.map((p, i) => [p.code, i]));
  const out = [];
  const seen = new Set();
  for (const c of codes) {
    const i = idx.get(c);
    if (i !== undefined && !seen.has(i)) {
      seen.add(i);
      out.push(i);
    }
  }
  return out;
}

export function regionInfoText(region) {
  const r = typeof region === 'string' ? acupointRegion(region) : region;
  if (!r) return '';
  const n = regionCodes(r).length;
  return r.title + '・' + n + ' 穴';
}

export function acupointCardModelWithRegion(p) {
  const model = acupointCardModel(p);
  if (!model || !p) return model;
  const r = regionForCode(p.code);
  if (r) model.region = r.title;
  return model;
}

export function regionDefaultFacingBack(regionId) {
  const r = acupointRegion(regionId);
  return !!(r && REGION_BACK_DEFAULT.has(r.id));
}

export function pointNeedsBack(code, regionId) {
  if (REGION_BACK_POINT_CODES.has(code)) return true;
  return regionDefaultFacingBack(regionId);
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

function optionHtml(id, label, color, selected) {
  return (
    '<li role="option" class="pt-2f-mer-opt" data-pt-2f-opt="' + esc(id) + '"' +
    (color ? ' style="--mer:' + esc(color) + '"' : '') +
    ' aria-selected="' + (selected ? 'true' : 'false') + '">' + esc(label) + '</li>'
  );
}

/** 手機收合按鈕上的短標：經絡・胃經／區域・頭頸部。 */
export function acuFilterCompactLabel(mode, selectedId) {
  const isMer = mode !== 'region';
  if (isMer) {
    if (!selectedId) return '經絡・全部';
    const m = ACUPOINT_MERIDIANS.find((x) => x.id === selectedId);
    return '經絡・' + (m ? m.short : '全部');
  }
  const r = ACUPOINT_REGIONS.find((x) => x.id === selectedId) || ACUPOINT_REGIONS[0];
  return '區域・' + r.name;
}

/**
 * 經絡／區域下拉選單 HTML。mode 為 'meridian' 或 'region'。
 * 經絡：全部 + 14 條；區域：12 區（預設第一區）。
 * 開頭的 compact 按鈕只在手機直式顯示，桌面用 CSS 隱藏。
 */
export function acuFilterHtml(mode, selectedId) {
  const isMer = mode !== 'region';
  const sid = selectedId || (isMer ? '' : ACUPOINT_REGIONS[0].id);
  const merOpts = [{ id: '', label: '全部', color: '' }].concat(
    ACUPOINT_MERIDIANS.map((m) => ({ id: m.id, label: m.short, color: m.color }))
  );
  const regOpts = ACUPOINT_REGIONS.map((r) => ({ id: r.id, label: r.title, color: '' }));
  const opts = isMer ? merOpts : regOpts;
  const current = opts.find((o) => o.id === sid) || opts[0];
  const compact = acuFilterCompactLabel(isMer ? 'meridian' : 'region', sid);
  return (
    '<button type="button" class="pt-2f-mer-compact" data-pt-2f-mer-compact aria-expanded="false" aria-label="' +
    esc(compact) +
    '，點一下展開篩選"><span data-pt-2f-mer-compact-label>' +
    esc(compact) +
    '</span><span class="pt-2f-mer-caret" aria-hidden="true"></span></button>' +
    '<div class="pt-2f-mer-toolbar">' +
    '<div class="pt-2f-mer-modes" role="group" aria-label="穴位看法">' +
    '<button type="button" class="pt-2f-mer-mode" data-pt-2f-mode="meridian" aria-pressed="' +
    (isMer ? 'true' : 'false') +
    '">經絡</button>' +
    '<button type="button" class="pt-2f-mer-mode" data-pt-2f-mode="region" aria-pressed="' +
    (isMer ? 'false' : 'true') +
    '">區域</button>' +
    '</div>' +
    '<div class="pt-2f-mer-drop">' +
    '<button type="button" class="pt-2f-mer-select" data-pt-2f-drop aria-haspopup="listbox" aria-expanded="false" aria-label="' +
    (isMer ? '選經絡' : '選區域') +
    '"><span class="pt-2f-mer-select-label" data-pt-2f-drop-label>' +
    esc(current.label) +
    '</span><span class="pt-2f-mer-caret" aria-hidden="true"></span></button>' +
    '<ul class="pt-2f-mer-menu" data-pt-2f-menu hidden role="listbox" aria-label="' +
    (isMer ? '選經絡' : '選區域') +
    '">' +
    opts.map((o) => optionHtml(o.id, o.label, o.color, o.id === current.id)).join('') +
    '</ul></div></div>' +
    '<p class="pt-2f-mer-info" data-pt-2f-mer-info></p>'
  );
}

/** @deprecated 舊的 15 顆按鈕格，改走 acuFilterHtml。 */
export function meridianBarHtml(currentId) {
  return acuFilterHtml('meridian', currentId || '');
}
