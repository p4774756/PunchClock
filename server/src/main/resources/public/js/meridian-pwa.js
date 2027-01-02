/**
 * #1811 經絡穴位手機版（PWA）。資料直接讀 /meridian-data/acupoints.json，
 * #1839 起資料與人體圖由 server 單獨維護（public/meridian-data），桌面穴位外掛已移除。
 * 清單：搜尋（只比對穴名與主治，穴名符合優先並分組標示）＋依經絡或部位篩選；
 * 詳細：網址 #/代碼，含定位、主治、人體圖標點、同經穴位、上一個／下一個。
 */

import { mountMeridianPicker } from './meridian-picker.js';
import { mountQigongGlossary } from './meridian-qigong-glossary.js';
import { OCCUPATION_PALETTES, normalizeOccupation, normalizeOccupationColor, occupationOf } from './meridian-outfits.js';
import { decideStaleModuleRecovery, isStaleModuleError } from './meridian-stale-module.js';

export const DATA_URL = '/meridian-data/acupoints.json';
export const FIGURE_BASE = '/meridian-data/';

/** 搜尋用的比對字串：去空白、轉小寫、注音去聲調。 */
export function normalize(s) {
  return String(s == null ? '' : s)
    .toLowerCase()
    .replace(/[ˊˇˋ˙]/g, '')
    .replace(/[\s　、，,。．·:：;；()（）]+/g, '');
}

/** 搜尋只比對穴名與主治（不比對代碼、注音、經絡、定位、解剖）。 */
export function pointHaystack(p) {
  return normalize([p.name, p.fx].join('|'));
}

function queryTerms(query) {
  return String(query || '').trim().split(/\s+/).map(normalize).filter(Boolean);
}

// 穴位卡片「解剖」列：只有資料有 anatomy 文字的穴位才顯示
export function anatomyText(p) {
  return p && typeof p.anatomy === 'string' ? p.anatomy.trim() : '';
}

/**
 * 搜尋分組：'name' 穴名符合（每個關鍵字都出現在穴名）、'fx' 主治符合（每個關鍵字都出現在穴名或主治）、'' 不符合。
 * 關鍵字可用空白隔開多個，全部都要命中（AND）。沒有關鍵字時回傳 ''。
 */
export function searchGroupOf(p, query) {
  const terms = queryTerms(query);
  if (!terms.length) return '';
  const name = normalize(p.name);
  if (terms.every((t) => name.indexOf(t) !== -1)) return 'name';
  const hay = pointHaystack(p);
  return terms.every((t) => hay.indexOf(t) !== -1) ? 'fx' : '';
}

/**
 * 3D 搜尋：比對穴位代碼（LU5）、穴名（尺澤）、主治、定位（肘紋）與經絡名稱；多個關鍵字以空白隔開，全部都要命中（AND）。
 * 排序：代碼完全符合 → 穴名符合 → 代碼開頭符合 → 主治符合 → 定位／經絡符合。
 */
export function search3dPoints(points, query, limit) {
  const terms = queryTerms(query);
  if (!terms.length) return [];
  const out = [];
  for (const p of points || []) {
    const code = normalize(p.code);
    const name = normalize(p.name);
    const fx = normalize([p.fx, p.fxLine].filter(Boolean).join('|'));
    const loc = normalize(p.loc);
    const mer = normalize([p.meridian, p.meridianShort, p.meridianId].filter(Boolean).join('|'));
    const hay = [code, name, fx, loc, mer].join('|');
    if (!terms.every((t) => hay.indexOf(t) !== -1)) continue;
    let rank = 4;
    if (terms.length === 1 && code === terms[0]) rank = 0;
    else if (terms.every((t) => name.indexOf(t) !== -1)) rank = 1;
    else if (terms.length === 1 && code.indexOf(terms[0]) === 0) rank = 2;
    else if (terms.every((t) => (name + '|' + fx).indexOf(t) !== -1)) rank = 3;
    out.push({ p, rank, i: out.length });
  }
  out.sort((a, b) => a.rank - b.rank || a.i - b.i);
  const list = out.map((o) => o.p);
  return limit > 0 ? list.slice(0, limit) : list;
}

/** 舊的清單網址 #/list：現在預設就是 3D。 */
export function isLegacyListHash(hash) {
  const h = parseHash(hash);
  return !!h && /^list\/?$/i.test(h);
}

/** 關鍵字可用空白隔開多個，全部都要命中（AND）；只比對穴名與主治。 */
export function matchesQuery(p, query) {
  if (!queryTerms(query).length) return true;
  return searchGroupOf(p, query) !== '';
}

/**
 * 搜尋結果分組：穴名符合在前、主治符合在後，各組內維持原本順序。
 * 沒有關鍵字時回傳 { active: false, name: 全部, fx: [] }。
 */
export function groupSearchResults(points, query) {
  const list = (points || []).slice();
  if (!queryTerms(query).length) return { active: false, name: list, fx: [] };
  const name = [];
  const fx = [];
  for (const p of list) {
    const g = searchGroupOf(p, query);
    if (g === 'name') name.push(p);
    else if (g === 'fx') fx.push(p);
  }
  return { active: true, name, fx };
}

/** 篩選代碼集合：mode = 'meridian' | 'region'，key = 經絡 id／部位 id；空 key 表示全部。 */
export function codesForFilter(data, mode, key) {
  if (!key) return null;
  if (mode === 'region') {
    const r = (data.regions || []).find((x) => x.id === key);
    return r ? new Set([].concat(r.codes || [], r.extraCodes || [])) : new Set();
  }
  const m = (data.meridians || []).find((x) => x.id === key);
  return m ? new Set(m.codes || []) : new Set();
}

export function filterPoints(data, opts) {
  const o = opts || {};
  const codes = codesForFilter(data, o.mode, o.key);
  const pts = (data.points || []).filter((p) => (!codes || codes.has(p.code)) && matchesQuery(p, o.query));
  if (o.mode === 'region' && o.key) {
    // #1839 依部位：照講義「陸、基準穴」的部位內順序（acupoints.json regions[].codes），不照經絡順序
    const order = regionOrder(data, o.key);
    const rank = new Map(order.map((c, i) => [c, i]));
    pts.sort((a, b) => rank.get(a.code) - rank.get(b.code));
  }
  if (queryTerms(o.query).length) {
    // 搜尋時穴名符合的排前面，主治符合的排後面
    const g = groupSearchResults(pts, o.query);
    return g.name.concat(g.fx);
  }
  return pts;
}

/**
 * 依經絡篩選某條經絡時，清單上方顯示的主功能摘要；「全部」或依部位時回傳 null（不顯示）。
 * 回傳 { name: 經絡全名, summary: 一句話主功能 }。
 */
export function meridianSummaryFor(data, mode, key) {
  if (mode !== 'meridian' || !key || !data) return null;
  const m = (data.meridians || []).find((x) => x.id === key);
  if (!m || !m.summary) return null;
  return { name: m.full || m.name || '', summary: m.summary };
}

/** #1839 某部位的穴位代碼，依講義順序（codes 再接 extraCodes，去重）。 */
export function regionOrder(data, regionId) {
  const r = (data.regions || []).find((x) => x.id === regionId);
  if (!r) return [];
  const out = [];
  for (const c of [].concat(r.codes || [], r.extraCodes || [])) if (out.indexOf(c) === -1) out.push(c);
  return out;
}

/** 把標點依人體圖分組，保持資料裡的順序。 */
export function groupMarks(marks) {
  const out = [];
  const byView = new Map();
  for (const m of marks || []) {
    if (!byView.has(m.view)) {
      const g = { view: m.view, marks: [] };
      byView.set(m.view, g);
      out.push(g);
    }
    byView.get(m.view).marks.push(m);
  }
  return out;
}

export function parseHash(hash) {
  const h = String(hash || '').replace(/^#\/?/, '');
  if (!h) return null;
  try {
    return decodeURIComponent(h);
  } catch (e) {
    return h;
  }
}

const ESC = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
export function esc(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ESC[c]);
}

/** 兩側對稱的人體圖：左右各一個標點，路線要左連左、右連右。 */
export const BILATERAL_VIEWS = ['front', 'back', 'low-back', 'head-front', 'head-back', 'chest-front', 'abdomen-front', 'upper-back'];

/** 依循行方向排序：十二經與任督脈的穴位編號由小到大就是氣血流向（資料裡任脈是倒著列的）。 */
export function orderedCodes(codes) {
  const num = (c) => {
    const m = /(\d+)/.exec(c);
    return m ? parseInt(m[1], 10) : 0;
  };
  return (codes || []).map((c, i) => ({ c, i })).sort((a, b) => num(a.c) - num(b.c) || a.i - b.i).map((o) => o.c);
}

function dist2(a, b) {
  return (a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y);
}

/** 某條經絡的循行順序：有 branches（BL 內外兩條線等分支）就各自一串，否則依穴位編號排。 */
export function meridianSequences(mer) {
  if (mer && Array.isArray(mer.branches) && mer.branches.length) return mer.branches.map((b) => b.slice());
  return [orderedCodes(mer ? mer.codes : [])];
}

/**
 * #1841 經絡線的轉折點與斷點（資料在 acupoints.json 的 routes[view][經絡]，由 scripts/acupoints-bake/routes.py 產生）：
 * vias["A>B"]（兩側對稱圖用 "A>B@L"／"A>B@R"）是 A 到 B 之間貼著身體輪廓的中繼轉折點（圖片比例座標）；
 * breaks 列出 "A>B"，表示經絡在這裡繞到別的視角（例如繞去後腦），這兩穴之間不連線。
 */
function routeHint(data, viewId, meridianId) {
  const r = data && data.routes && data.routes[viewId];
  return (r && r[meridianId]) || null;
}

function pairKey(a, b, side) {
  return a.code + '>' + b.code + (side ? '@' + side : '');
}

/** 把錨點串依斷點切成幾段，並在相鄰兩穴之間補上轉折點；回傳 { chains（只含穴位）, paths（含轉折點，code 為空字串）}。 */
function applyHints(chain, hint, side) {
  const chains = [];
  const paths = [];
  let cur = [];
  let curPath = [];
  const flush = () => {
    if (cur.length >= 2) {
      chains.push(cur);
      paths.push(curPath);
    }
    cur = [];
    curPath = [];
  };
  for (let i = 0; i < chain.length; i++) {
    const pt = chain[i];
    if (i > 0) {
      const prev = chain[i - 1];
      const k = pairKey(prev, pt, side);
      const k2 = pairKey(prev, pt, '');
      const breaks = (hint && hint.breaks) || [];
      if (breaks.indexOf(k) !== -1 || breaks.indexOf(k2) !== -1) flush();
      else {
        const vias = (hint && hint.vias) || {};
        const v = vias[k] || vias[k2];
        if (v) for (const q of v) curPath.push({ code: '', x: q[0], y: q[1] });
      }
    }
    cur.push(pt);
    curPath.push(pt);
  }
  flush();
  return { chains, paths };
}

/**
 * 某條經絡在某張人體圖上的路線。回傳 { chains, paths, dots }：
 * chains 是一到多條折線（每個點 {code,x,y}，依流向排好；奇穴不連線，所以是空陣列），
 * paths 與 chains 一一對應，但在穴位之間補了貼合身體輪廓的轉折點（code 為空字串），畫圖時用 smoothPath 轉成平滑曲線；
 * 經絡繞到另一面、這張圖上接不起來的地方（routes 的 breaks）會自然斷開，不硬拉直線。
 * dots 是這張圖上這條經絡所有的標點（可點擊切換）。
 */
export function buildRoute(data, meridianId, viewId, opts) {
  const only = opts && opts.codes ? new Set(opts.codes) : null; // #1858 只取這幾穴（走一圈分段用）
  const mer = (data.meridians || []).find((m) => m.id === meridianId);
  const out = { chains: [], paths: [], sides: [], seqs: [], dots: [] };
  if (!mer) return out;
  const byCode = new Map((data.points || []).map((p) => [p.code, p]));
  const hint = routeHint(data, viewId, meridianId);
  const seqs = [];
  const seenDots = new Set();
  for (const codes of meridianSequences(mer)) {
    const seq = [];
    for (const code of codes) {
      const p = byCode.get(code);
      if (!p || (only && !only.has(code))) continue;
      const marks = (p.marks || []).filter((m) => m.view === viewId);
      if (!marks.length) continue;
      seq.push({ code, marks });
      if (!seenDots.has(code)) for (const m of marks) out.dots.push({ code, x: m.x, y: m.y });
      seenDots.add(code);
    }
    seqs.push(seq);
  }
  if (meridianId === 'EX') return out;
  const bilateral = BILATERAL_VIEWS.indexOf(viewId) !== -1 && seqs.some((seq) => seq.some((s) => s.marks.length >= 2));
  let seqIdx = 0;
  const add = (chain, side) => {
    const r = applyHints(chain, hint, side);
    out.chains.push(...r.chains);
    out.paths.push(...r.paths);
    for (let i = 0; i < r.chains.length; i++) {
      out.sides.push(bilateral ? side : '');
      out.seqs.push(seqIdx); // #1845 第幾條循行（0 是主線，其他是 branches 的分支，例如膀胱經外側線）
    }
  };
  for (let si = 0; si < seqs.length; si++) {
    const seq = seqs[si];
    seqIdx = si;
    if (seq.length < 2) continue;
    if (bilateral) {
      const left = [];
      const right = [];
      for (const s of seq) {
        if (s.marks.length === 1) {
          const m = s.marks[0];
          const pt = { code: s.code, x: m.x, y: m.y };
          if (Math.abs(m.x - 0.5) <= 0.06) {
            left.push(pt);
            right.push(pt);
          } else (m.x < 0.5 ? left : right).push(pt);
        } else {
          for (const m of s.marks) (m.x < 0.5 ? left : right).push({ code: s.code, x: m.x, y: m.y });
        }
      }
      add(left, 'L');
      add(right, 'R');
    } else {
      const chain = [];
      for (const s of seq) {
        let best = s.marks[0];
        if (chain.length) {
          const prev = chain[chain.length - 1];
          best = s.marks.reduce((a, b) => (dist2(a, prev) <= dist2(b, prev) ? a : b));
        }
        chain.push({ code: s.code, x: best.x, y: best.y });
      }
      add(chain, '');
    }
  }
  return out;
}

/**
 * #1841 把一串點（[{x,y}]）轉成通過每個點的平滑三次貝茲曲線（各段切線取相鄰兩點方向、長度取該段弦長的 1/3，
 * 不會在長短段相接處過衝）。回傳 [[p0, c1, c2, p1], ...]；少於 2 點回傳空陣列。
 */
export function bezierSegments(pts) {
  const n = pts ? pts.length : 0;
  if (n < 2) return [];
  const unit = (a, b) => {
    const dx = b.x - a.x;
    const dy = b.y - a.y;
    const len = Math.sqrt(dx * dx + dy * dy) || 1;
    return { x: dx / len, y: dy / len };
  };
  const tan = [];
  for (let i = 0; i < n; i++) {
    tan.push(i === 0 ? unit(pts[0], pts[1]) : i === n - 1 ? unit(pts[n - 2], pts[n - 1]) : unit(pts[i - 1], pts[i + 1]));
  }
  const segs = [];
  for (let i = 0; i < n - 1; i++) {
    const a = pts[i];
    const b = pts[i + 1];
    const k = Math.sqrt(dist2(a, b)) / 3;
    segs.push([a, { x: a.x + tan[i].x * k, y: a.y + tan[i].y * k }, { x: b.x - tan[i + 1].x * k, y: b.y - tan[i + 1].y * k }, b]);
  }
  return segs;
}

/** 平滑曲線的 SVG path d 字串（座標可為任何單位，dec 為小數位數）。 */
export function smoothPath(pts, dec) {
  const segs = bezierSegments(pts);
  if (!segs.length) return '';
  const f = (v) => v.toFixed(dec == null ? 1 : dec);
  let d = 'M' + f(segs[0][0].x) + ' ' + f(segs[0][0].y);
  for (const s of segs) d += ' C' + f(s[1].x) + ' ' + f(s[1].y) + ' ' + f(s[2].x) + ' ' + f(s[2].y) + ' ' + f(s[3].x) + ' ' + f(s[3].y);
  return d;
}

/** 平滑曲線上每段取 steps 個取樣點（檢查工具與測試用），含起點與終點。 */
export function sampleSmooth(pts, steps) {
  const segs = bezierSegments(pts);
  const out = [];
  const n = steps || 12;
  segs.forEach((s, i) => {
    for (let j = i === 0 ? 0 : 1; j <= n; j++) {
      const t = j / n;
      const u = 1 - t;
      const w = [u * u * u, 3 * u * u * t, 3 * u * t * t, t * t * t];
      out.push({ x: w[0] * s[0].x + w[1] * s[1].x + w[2] * s[2].x + w[3] * s[3].x, y: w[0] * s[0].y + w[1] * s[1].y + w[2] * s[2].y + w[3] * s[3].y });
    }
  });
  return out;
}

/**
 * 詳細頁左欄「同組快捷穴位」清單要列哪一組：
 * - 從「依部位」選了特定部位進來、而且目前穴位在目前篩選結果（shown）裡：列該部位的篩選結果，
 *   與右上計數、上一頁／下一頁完全一致，標題為「<部位名>（N 穴）」。
 * - 其他情況（依經絡、全部、直接深連結，或目前穴位不在篩選結果裡）：列該穴所屬經絡，標題為「<經絡全名>（N 穴）」。
 * 回傳 { kind, key, title, points }。
 */
export function siblingGroup(data, opts) {
  const o = opts || {};
  const points = data.points || [];
  const byCode = new Map(points.map((p) => [p.code, p]));
  const shown = o.shown || [];
  if (o.mode === 'region' && o.key && shown.some((x) => x.code === o.code)) {
    const r = (data.regions || []).find((x) => x.id === o.key);
    if (r) {
      const list = shown.slice();
      return { kind: 'region', key: 'region:' + r.id + ':' + (o.query || '') + ':' + list.map((x) => x.code).join(','),
        title: r.name + '（' + list.length + ' 穴）', points: list };
    }
  }
  const p = byCode.get(o.code);
  const mer = p ? (data.meridians || []).find((m) => m.id === p.meridianId) : null;
  const sibs = mer ? orderedCodes(mer.codes).map((c) => byCode.get(c)).filter(Boolean) : [];
  return { kind: 'meridian', key: mer ? 'meridian:' + mer.id : '', title: mer ? mer.full + '（' + sibs.length + ' 穴）' : '', points: sibs };
}

/**
 * 詳情頁「切換經絡／部位」下拉選單的選項：經絡、部位兩組，value 為「meridian:ID」／「region:ID」。
 */
export function jumpOptions(data) {
  return {
    meridians: (data.meridians || []).map((m) => ({ value: 'meridian:' + m.id, label: (m.full || m.name) + '（' + (m.codes || []).length + ' 穴）' })),
    regions: (data.regions || []).map((r) => ({ value: 'region:' + r.id, label: r.name + '（' + new Set([].concat(r.codes || [], r.extraCodes || [])).size + ' 穴）' }))
  };
}

/**
 * 下拉選單目前應對齊哪一項：依部位且選了特定部位 → 該部位；依經絡且選了特定經絡 → 該經絡；
 * 其他（全部、直接深連結）→ 目前穴位所屬經絡。
 */
export function jumpValue(data, opts) {
  const o = opts || {};
  if (o.key && (o.mode === 'region' || o.mode === 'meridian')) return o.mode + ':' + o.key;
  const p = (data.points || []).find((x) => x.code === o.code);
  return p && p.meridianId ? 'meridian:' + p.meridianId : '';
}

/**
 * #1861 詳情頁「上一經／下一經」：依下拉選單的順序，在同一組（經絡或部位）裡前後移一格，頭尾接起來繞一圈。
 * value 是「meridian:ID」／「region:ID」；對不到、或那一組只有一項時回傳 null。
 */
export function jumpStep(data, value, dir) {
  const o = jumpOptions(data);
  const i = String(value || '').indexOf(':');
  if (i < 0) return null;
  const list = value.slice(0, i) === 'region' ? o.regions : o.meridians;
  const at = list.findIndex((it) => it.value === value);
  if (at < 0 || list.length < 2) return null;
  return list[(at + (dir < 0 ? -1 : 1) + list.length) % list.length].value;
}

/**
 * 換穴位時要看哪張圖：使用者偏好的視角有標點就留在原視角；
 * 其次（#1837 依部位時）用這個部位預設特寫組裡、這個穴位有標點的第一張；都沒有才用這個穴位的第一張。
 * #1839 依部位時特寫優先：偏好視角只有在它本身就是這個部位的特寫之一時才沿用，否則一律先開特寫。
 */
export function pickView(groups, preferred, preferViews, explicit) {
  if (!groups || !groups.length) return null;
  const has = (v) => groups.find((g) => g.view === v);
  if (preferViews && preferViews.length) {
    const close = groups.filter((g) => preferViews.indexOf(g.view) !== -1);
    // 使用者在詳情頁親手點了「正面／背面」等視角（explicit）時照選的顯示；否則依部位仍先開特寫。
    if (explicit && has(preferred)) return has(preferred);
    if (close.length) return close.find((g) => g.view === preferred) || close[0];
  }
  return has(preferred) || groups[0];
}

/** #1837 依部位瀏覽時這個部位的預設特寫組（acupoints.json 的 regionSets → sets）；沒有就空陣列。 */
export function regionCloseupViews(data, regionId) {
  const setId = data && data.regionSets ? data.regionSets[regionId] : null;
  const set = setId ? (data.sets || []).find((s) => s.id === setId) : null;
  return set ? set.views.filter((v) => v !== 'front' && v !== 'back') : [];
}

/** 圖的顯示大小：在可用範圍內等比例縮放（不變形）。 */
export function fitSize(boxW, boxH, imgW, imgH) {
  if (!(boxW > 0 && boxH > 0 && imgW > 0 && imgH > 0)) return { w: 0, h: 0 };
  const s = Math.min(boxW / imgW, boxH / imgH);
  return { w: Math.floor(imgW * s), h: Math.floor(imgH * s) };
}

/** 箭頭（V 形）在 (x,y) 朝 angle 方向，size 是箭頭長度。 */
export function chevronPoints(x, y, angle, size) {
  const f = (a, d) => (x + Math.cos(a) * d).toFixed(1) + ',' + (y + Math.sin(a) * d).toFixed(1);
  const back = angle + Math.PI;
  const wing = 0.5;
  return f(angle, size * 0.6) + ' ' + f(back + wing, size) + ' ' + f(back, size * 0.35) + ' ' + f(back - wing, size);
}

/**
 * 沿一條路線稀疏地放方向箭頭：依累計距離平均分配，每條路線最多 maxCount 個、
 * 間隔至少 spacing（座標與 spacing 同一單位），落在比 minSeg 短的線段上就不放。
 * pts 為 [{x,y}]，回傳 [{x,y,angle}]。
 */
export function planArrows(pts, spacing, maxCount, minSeg) {
  const out = [];
  if (!pts || pts.length < 2) return out;
  const segLen = [];
  let total = 0;
  for (let i = 0; i < pts.length - 1; i++) {
    const len = Math.sqrt(dist2(pts[i], pts[i + 1]));
    segLen.push(len);
    total += len;
  }
  if (total <= 0) return out;
  let n = Math.min(maxCount, Math.floor(total / spacing));
  if (n < 1 && total >= spacing * 0.6) n = 1;
  for (let k = 0; k < n; k++) {
    const target = total * (k + 0.5) / n;
    let acc = 0;
    for (let i = 0; i < segLen.length; i++) {
      if (target <= acc + segLen[i] || i === segLen.length - 1) {
        if (segLen[i] >= minSeg) {
          const t = segLen[i] ? (target - acc) / segLen[i] : 0.5;
          const a = pts[i];
          const b = pts[i + 1];
          out.push({ x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t, angle: Math.atan2(b.y - a.y, b.x - a.x) });
        }
        break;
      }
      acc += segLen[i];
    }
  }
  return out;
}

/* ───────────── 十二經循行方向（講義寫法「X走Y」） ───────────── */

/** 十二經的循行起訖：穴位詳情經絡名旁的「X走Y」走向標籤用。十二經與任督脈的穴位編號由小到大就是氣血流向（見 orderedCodes）。 */
export const MERIDIAN_DIRECTION = {
  LU: '胸走手', LI: '手走頭', ST: '頭走足', SP: '足走胸', HT: '胸走手', SI: '手走頭',
  BL: '頭走足', KI: '足走胸', PC: '胸走手', TE: '手走頭', GB: '頭走足', LR: '足走胸'
};

/**
 * 依經絡 id 取講義寫法的循行方向；任脈、督脈、經外奇穴不在十二經循行裡，回傳空字串（不顯示標籤）。
 */
export function meridianDirection(id) {
  return MERIDIAN_DIRECTION[id] || '';
}

/** 已移除的舊分頁網址 #/ziwu 或 #/ziwu/GB：改回穴位清單。 */
export function isLegacyZiwuHash(hash) {
  const h = parseHash(hash);
  return !!h && /^ziwu(?:\/[A-Za-z]+)?$/i.test(h);
}


/** #1863 經絡規則頁的網址 #/rules。 */
export function isRulesHash(hash) {
  return parseHash(hash) === 'rules';
}

/** 養生功法分頁：易筋經、五禽戲由上往下接在同一頁長捲動；網址 #/qigong 開頁首，#/qigong/<功法>、#/yijinjing、#/wuqinxi 開養生功法並捲到該套功法。已移除的八式太極拳舊網址 #/taiji、#/qigong/taiji 回到養生功法頁首。 */
export const QIGONG_TABS = ['yijinjing', 'wuqinxi'];
export const QIGONG_LABEL = { yijinjing: '易筋經', wuqinxi: '五禽戲' };
const QIGONG_HASH = /^(?:qigong(?:\/(yijinjing|wuqinxi))?|(yijinjing|wuqinxi))\/?$/i;
// 已移除功法的舊網址，以及不存在的養生功法子網址：統一開養生功法頁首
const QIGONG_LEGACY_HASH = /^(?:qigong\/.+|(?:baduanjin|liuzijue|taiji|zuoshi|seated-baduanjin|shierduanjin|mawangdui)(?:\/.*)?)$/i;

export function isLegacyQigongHash(hash) {
  const h = parseHash(hash);
  return !!h && !QIGONG_HASH.test(h) && QIGONG_LEGACY_HASH.test(h);
}

/** 養生功法分頁網址：不是養生功法網址回傳 null；#/qigong 與舊網址回傳 'qigong'（停在頁首），指定功法時回傳該功法代碼。 */
export function qigongTabFromHash(hash) {
  const h = parseHash(hash);
  const m = h ? QIGONG_HASH.exec(h) : null;
  if (!m) return isLegacyQigongHash(hash) ? 'qigong' : null;
  return (m[1] || m[2] || 'qigong').toLowerCase();
}

/** 養生功法示範影片：點按鈕才在原地載入 youtube-nocookie 內嵌播放器，收合時把 iframe 從 DOM 移除以停止播放。 */
export const QIGONG_YT_VIDEOS = {
  yijinjing: { id: '3AGco6h3FtM', title: '易筋經完整動作示範影片', url: 'https://youtu.be/3AGco6h3FtM' },
  wuqinxi: { id: 'wm8SreLMYA8', title: '五禽戲完整動作示範影片', url: 'https://youtu.be/wm8SreLMYA8' },
};
export const QIGONG_YT_LABEL_OPEN = '▶ YouTube 示範影片（完整版）';
export const QIGONG_YT_LABEL_CLOSE = '▼ 收合示範影片';
export const QIGONG_YT_OFFLINE_TEXT = '目前離線，連線後即可播放內嵌影片';

/** 內嵌播放網址：用 youtube-nocookie，rel=0 減少推薦其他頻道，playsinline=1 讓手機在頁內播放。 */
export function qigongYoutubeEmbedSrc(id) {
  return 'https://www.youtube-nocookie.com/embed/' + encodeURIComponent(String(id || '')) + '?rel=0&playsinline=1';
}

/**
 * 綁定養生功法的示範影片按鈕。回傳 { collapseAll, openSet }：
 * collapseAll 收合目前展開的播放器並移除 iframe（離開養生功法分頁時呼叫）。
 */
export function bindQigongYoutube(doc, win) {
  const buttons = Array.prototype.slice.call(doc.querySelectorAll('button[data-qg-yt]'));
  let open = null;

  function parts(set) {
    const btn = doc.querySelector('button[data-qg-yt="' + set + '"]');
    const block = btn && btn.closest ? btn.closest('[data-qg-yt-block]') : null;
    const scope = block || doc;
    return {
      btn,
      slot: scope.querySelector('[data-qg-yt-slot="' + set + '"]'),
      ext: scope.querySelector('[data-qg-yt-ext="' + set + '"]'),
    };
  }

  function clearSlot(slot) {
    if (!slot) return;
    // 移除 iframe 會立刻停止影片與聲音
    while (slot.firstChild) slot.removeChild(slot.firstChild);
    slot.hidden = true;
  }

  function collapse(set) {
    const p = parts(set);
    clearSlot(p.slot);
    if (p.btn) {
      p.btn.setAttribute('aria-expanded', 'false');
      p.btn.textContent = QIGONG_YT_LABEL_OPEN;
    }
    if (p.ext) p.ext.hidden = true;
    if (open === set) open = null;
  }

  function collapseAll() {
    if (open) collapse(open);
    // 保險：把任何殘留的播放器內容清掉
    Array.prototype.slice.call(doc.querySelectorAll('[data-qg-yt-slot]')).forEach((slot) => {
      if (slot.firstChild) clearSlot(slot);
    });
    open = null;
  }

  function isOffline() {
    const nav = win && win.navigator ? win.navigator : (typeof navigator !== 'undefined' ? navigator : null);
    return !!nav && nav.onLine === false;
  }

  function expand(set) {
    const info = QIGONG_YT_VIDEOS[set];
    const p = parts(set);
    if (!info || !p.btn || !p.slot) return;
    if (open && open !== set) collapse(open);
    clearSlot(p.slot);
    if (isOffline()) {
      const note = doc.createElement('p');
      note.className = 'mer-qg-yt-offline';
      note.setAttribute('role', 'status');
      note.appendChild(doc.createTextNode(QIGONG_YT_OFFLINE_TEXT + '　'));
      const a = doc.createElement('a');
      a.href = info.url;
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
      a.textContent = '在 YouTube 開啟 ↗';
      note.appendChild(a);
      p.slot.appendChild(note);
    } else {
      const frame = doc.createElement('div');
      frame.className = 'mer-qg-yt-frame';
      const f = doc.createElement('iframe');
      f.setAttribute('src', qigongYoutubeEmbedSrc(p.btn.getAttribute('data-qg-yt-video') || info.id));
      f.setAttribute('title', info.title);
      // YouTube 需要收到來源網域，否則會出現錯誤 153
      f.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
      f.setAttribute('allow', 'accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share');
      f.setAttribute('allowfullscreen', '');
      f.setAttribute('loading', 'lazy');
      frame.appendChild(f);
      p.slot.appendChild(frame);
    }
    p.slot.hidden = false;
    p.btn.setAttribute('aria-expanded', 'true');
    p.btn.textContent = QIGONG_YT_LABEL_CLOSE;
    if (p.ext) p.ext.hidden = false;
    open = set;
  }

  buttons.forEach((btn) => {
    btn.addEventListener('click', () => {
      const set = btn.getAttribute('data-qg-yt');
      if (!QIGONG_YT_VIDEOS[set]) return;
      if (open === set && btn.getAttribute('aria-expanded') === 'true') collapse(set);
      else expand(set);
    });
  });

  return { collapseAll, openSet: () => open };
}

/** 養生功法分頁的網址（含已移除功法的舊網址）。 */
export function isQigongHash(hash) {
  return qigongTabFromHash(hash) !== null;
}

/** 已移除的神經速查分頁網址 #/nerves（含子路徑）：改回穴位清單。 */
export function isLegacyNervesHash(hash) {
  const h = parseHash(hash);
  return !!h && /^nerves(?:\/.*)?$/i.test(h);
}

/** 在取樣好的曲線點（[{x,y}]）上，依比例 t（0–1）取沿線距離對應的位置，流光亮頭用。 */
export function pointAlong(pts, t) {
  if (!pts || !pts.length) return null;
  if (pts.length === 1) return { x: pts[0].x, y: pts[0].y };
  const f = Math.max(0, Math.min(1, Number(t) || 0));
  let total = 0;
  const seg = [];
  for (let i = 0; i < pts.length - 1; i++) {
    const l = Math.sqrt(dist2(pts[i], pts[i + 1]));
    seg.push(l);
    total += l;
  }
  if (total <= 0) return { x: pts[0].x, y: pts[0].y };
  let target = total * f;
  for (let i = 0; i < seg.length; i++) {
    if (target <= seg[i] || i === seg.length - 1) {
      const k = seg[i] ? Math.min(1, target / seg[i]) : 0;
      return { x: pts[i].x + (pts[i + 1].x - pts[i].x) * k, y: pts[i].y + (pts[i + 1].y - pts[i].y) * k };
    }
    target -= seg[i];
  }
  return { x: pts[pts.length - 1].x, y: pts[pts.length - 1].y };
}

/* ───────────── #1845 流光：純光點沿平滑曲線走、分支同步匯合、經過穴位標注 ───────────── */

/** 一條路徑（含轉折點，像素座標）的平滑曲線取樣，at[k] 是第 k 個點在曲線上的累計長度比例（0–1）。 */
export function pathTimeline(pathPx, steps) {
  const n = steps || 10;
  const samples = sampleSmooth(pathPx, n);
  const cum = [0];
  for (let i = 1; i < samples.length; i++) cum.push(cum[i - 1] + Math.sqrt(dist2(samples[i - 1], samples[i])));
  const total = cum.length ? cum[cum.length - 1] : 0;
  const at = (pathPx || []).map((_, i) => (total ? cum[Math.min(i * n, cum.length - 1)] / total : 0));
  return { samples, total, at };
}

/**
 * 一條經絡在一張圖上的流光時間表（不碰 DOM）。route 是 buildRoute 的結果，W／H 是圖的像素寬高。
 * - 同一側的主線（seqs 為 0）各段依曲線長度接續，整體進度 p 從 0 走到 1。
 * - 分支（例如膀胱經外側線）若終點落在主線上（委中），就在「主線走到與分支起點同高的穴位」時出發、
 *   與主線「同時」抵達會合點，之後只剩主線一顆光點往下走；接不回主線的分支整段與主線同步。
 * - 左右兩側各自一份、用同一個 p，所以雙側同步。
 * 回傳 { chains: [{ side, seq, samples, a, b, merge, anchors: [{code,x,y,t}] }], labelSide }，
 * labelSide 是要標穴名的那一側（雙側只標畫面右側 R，避免左右各跳一個相同的字）。
 */
export function planFlow(route, W, H) {
  const chains = (route.paths || []).map((path, i) => {
    const px = path.map((c) => ({ x: c.x * W, y: c.y * H, code: c.code }));
    const tl = pathTimeline(px, 10);
    return { side: (route.sides && route.sides[i]) || '', seq: (route.seqs && route.seqs[i]) || 0, px, samples: tl.samples,
      total: tl.total, at: tl.at, a: 0, b: 1, merge: '', anchors: [] };
  });
  const sides = [];
  for (const c of chains) if (sides.indexOf(c.side) === -1) sides.push(c.side);
  for (const side of sides) {
    const mine = chains.filter((c) => c.side === side);
    const prim = mine.filter((c) => c.seq === 0);
    const sum = prim.reduce((acc, c) => acc + c.total, 0) || 1;
    let acc = 0;
    const times = new Map();
    for (const c of prim) {
      c.a = acc / sum;
      acc += c.total;
      c.b = acc / sum;
      c.px.forEach((q, k) => { if (q.code && !times.has(q.code)) times.set(q.code, { t: c.a + (c.b - c.a) * c.at[k], y: q.y }); });
    }
    for (const c of mine) {
      if (c.seq === 0) continue;
      const last = c.px[c.px.length - 1];
      const m = last && times.get(last.code);
      if (!m) { c.a = 0; c.b = 1; continue; }
      const first = c.px[0];
      let best = null;
      for (const v of times.values()) {
        if (v.t < m.t && (!best || Math.abs(v.y - first.y) < Math.abs(best.y - first.y))) best = v;
      }
      c.a = best ? best.t : 0;
      c.b = m.t;
      c.merge = last.code;
      if (c.b - c.a < 0.02) { c.a = 0; c.b = 1; c.merge = ''; }
    }
  }
  for (const c of chains) {
    c.anchors = [];
    c.px.forEach((q, k) => {
      if (!q.code || (c.merge && k === c.px.length - 1)) return; // 會合點交給主線標
      c.anchors.push({ code: q.code, x: q.x, y: q.y, t: c.a + (c.b - c.a) * c.at[k] });
    });
  }
  return { chains, labelSide: sides.indexOf('R') !== -1 ? 'R' : sides.indexOf('') !== -1 ? '' : (sides[0] || '') };
}

/** 穴位點的比對鍵（像素座標取整），流光經過時用來把那顆點亮起來。 */
export function flowHitKey(code, x, y) {
  return code + '@' + Math.round(x) + ',' + Math.round(y);
}

/**
 * 進度 p（0–1；大於 1 表示這一輪已走完、什麼都不顯示）時的畫面：
 * heads[i] 是第 i 條的光點位置（不在它的時間窗內為 null；匯合的分支到會合點就交棒消失），
 * hits 是剛被光點經過、要亮起的穴位鍵，label 是要標名字的那一穴（labelSide 那一側、最近剛經過的一穴；hold 內有效）。
 */
export function flowFrame(plan, p, hold) {
  const h = hold == null ? 0.08 : hold;
  const heads = plan.chains.map((c) => {
    if (!(c.b > c.a) || p < c.a || p > c.b) return null;
    if (c.merge && p >= c.b) return null;
    return pointAlong(c.samples, (p - c.a) / (c.b - c.a));
  });
  const hits = new Set();
  let label = null;
  for (const c of plan.chains) {
    for (const an of c.anchors) {
      if (p >= an.t && p - an.t <= h) {
        hits.add(flowHitKey(an.code, an.x, an.y));
        if (c.side === plan.labelSide && (!label || an.t > label.t)) label = an;
      }
    }
  }
  return { heads, hits, label };
}

/** 穴名小標籤的位置：放在點的右邊（太靠右就放左邊），整個膠囊框不超出圖框。回傳 { x, y, w, h, tx, ty, fs }。 */
export function flowLabelBox(an, text, u, W, H) {
  const fs = 12 * u;
  const w = String(text).length * fs + 10 * u;
  const h = fs + 8 * u;
  let x = an.x < W * 0.62 ? an.x + 10 * u : an.x - 10 * u - w;
  x = Math.max(2 * u, Math.min(W - w - 2 * u, x));
  const y = Math.max(2 * u, Math.min(H - h - 2 * u, an.y - h / 2));
  return { x, y, w, h, tx: x + 5 * u, ty: y + h / 2 + fs * 0.36, fs };
}

/** #1936 清單鍵盤游標：上下循環（同首頁 BBS wrapIndex）。 */
export function wrapCursor(current, delta, length) {
  if (!length) return -1;
  const base = current < 0 ? (delta > 0 ? -1 : 0) : current;
  return (((base + delta) % length) + length) % length;
}

/** #1936 分類標籤 [ ／ ]：在「全部」＋各經絡／部位之間循環。 */
export function cycleChipKey(keys, current, delta) {
  const list = keys || [];
  if (!list.length) return current;
  const i = list.indexOf(current);
  return list[wrapCursor(i < 0 ? 0 : i, delta, list.length)];
}

/** 1–3 對應上方三個分頁：3D、經絡規則、養生功法。 */
export const TAB_KEYS = { 1: '3d', 2: 'rules', 3: 'qigong' };

/** 穴位分頁的篩選方式：依經絡／依部位。 */
export const FILTER_MODES = ['meridian', 'region'];
export const FILTER_MODE_LABEL = { meridian: '依經絡', region: '依部位' };

/** 切換篩選方式：依經絡 ↔ 依部位。 */
export function otherFilterMode(mode) {
  return mode === 'region' ? 'meridian' : 'region';
}

/**
 * 舊網址相容：合併前「依經絡」「依部位」各自是一個分頁，舊書籤可能帶 #/region、#/parts、#/body、#/meridian，
 * 或 ?tab=／?mode=／?view= 參數。回傳 'meridian'／'region'（要落在穴位分頁的哪種篩選），不是舊分頁網址回傳 null。
 */
export function legacyTabMode(hash, search) {
  const alias = (v) => {
    const k = String(v || '').trim().toLowerCase().replace(/^[?#/]+/, '');
    if (['region', 'regions', 'parts', 'part', 'body', '依部位'].indexOf(k) !== -1) return 'region';
    if (['meridian', 'meridians', 'points', 'point', '穴位', '依經絡'].indexOf(k) !== -1) return 'meridian';
    return null;
  };
  const h = parseHash(hash);
  const byHash = h ? alias(h) : null;
  if (byHash) return byHash;
  const q = String(search || '').replace(/^\?/, '');
  for (const pair of q.split('&')) {
    if (!pair) continue;
    const i = pair.indexOf('=');
    const name = (i < 0 ? pair : pair.slice(0, i)).toLowerCase();
    if (['tab', 'mode', 'view'].indexOf(name) === -1) continue;
    let val = i < 0 ? '' : pair.slice(i + 1);
    try { val = decodeURIComponent(val); } catch (e) { /* 保持原樣 */ }
    const m = alias(val);
    if (m) return m;
  }
  return null;
}

/* ───────────── 以下是畫面（瀏覽器才跑） ───────────── */

function mount(doc, win) {
  mountQigongGlossary(doc, win);
  const $ = (sel) => doc.querySelector(sel);
  const shell = $('[data-mer-shell]');
  const listView = $('[data-mer-list-view]');
  // 2D 平面照片詳情頁已移除：點穴位一律進 3D。保留這個永遠隱藏的替身，舊的詳情頁程式不會誤動作。
  const detailView = $('[data-mer-detail-view]') || { hidden: true };
  const listScroll = $('[data-mer-list-scroll]');
  const listEl = $('[data-mer-list]');
  const summaryEl = $('[data-mer-meridian-summary]');
  const summaryNameEl = $('[data-mer-summary-name]');
  const summaryTextEl = $('[data-mer-summary-text]');
  const emptyEl = $('[data-mer-empty]');
  const loadingEl = $('[data-mer-loading]');
  const countEl = $('[data-mer-count]');
  const searchEl = $('[data-mer-search]');
  const clearEl = $('[data-mer-clear]');
  const chipsEl = $('[data-mer-chips]');
  const filterToggle = $('[data-mer-filter-toggle]');
  const filterLabel = $('[data-mer-filter-label]');
  const offlineEl = $('[data-mer-offline]');
  const installEl = $('[data-mer-install]');
  const posEl = $('[data-mer-pos]');
  const viewsEl = $('[data-mer-views]');
  const routeBtn = $('[data-mer-route]');
  const infoEl = $('.mer-d-info');
  const stage = $('[data-mer-stage]');
  const fig = $('[data-mer-fig]');
  const img = $('[data-mer-img]');
  const svg = $('[data-mer-svg]');
  const jumpSel = $('[data-mer-jump]');
  const jumpPrev = $('[data-mer-jump-prev]');
  const jumpNext = $('[data-mer-jump-next]');
  const backListBtn = $('[data-mer-back]');
  const sibTitle = $('[data-mer-sib-title]');
  const sibList = $('[data-mer-sib-list]');
  const prevBtn = $('[data-mer-prev]');
  const nextBtn = $('[data-mer-next]');
  const field = (n) => doc.querySelector('[data-d="' + n + '"]');
  const rView = $('[data-mer-rules-view]');
  const rScroll = $('[data-r-scroll]');
  const bView = $('[data-mer-baduanjin-view]');
  const bScroll = $('[data-bdj-scroll]');
  const btn3dOpen = $('[data-mer-3d-open]');
  const view3d = $('[data-mer-3d-view]');
  const host3d = $('[data-mer-3d-host]');
  const loading3d = $('[data-mer-3d-loading]');
  const status3d = $('[data-mer-3d-status]');
  const progress3d = $('[data-mer-3d-progress]');
  const progressFill3d = $('[data-mer-3d-progress-fill]');
  const progressBytes3d = $('[data-mer-3d-progress-bytes]');
  const progressPct3d = $('[data-mer-3d-progress-pct]');
  let progressValue3d = 0;
  const formatMB3d = (bytes) => (bytes / (1024 * 1024)).toFixed(1);
  const err3d = $('[data-mer-3d-error]');
  const errMsg3d = $('[data-mer-3d-error-msg]');
  const retryBtn3d = $('[data-mer-3d-retry]');
  const outfitPanel3d = $('[data-mer-3d-outfit-panel]');
  const outfitToggleBtn3d = $('[data-mer-3d-outfit-toggle]');
  const outfitCloseBtn3d = $('[data-mer-3d-outfit-close]');
  const search3dEl = $('[data-mer-3d-search]');
  const search3dClear = $('[data-mer-3d-search-clear]');
  const search3dResults = $('[data-mer-3d-search-results]');
  const search3dBox = $('[data-mer-3d-search-box]');
  const search3dToggle = $('[data-mer-3d-search-toggle]');
  const search3dCloseBtn = $('[data-mer-3d-search-close]');
  const viewToggleBtn3d = $('[data-mer-3d-view-toggle]');
  const viewPanel3d = $('[data-mer-3d-view-panel]');
  const viewCloseBtn3d = $('[data-mer-3d-view-close]');
  const toTopBtn = $('[data-mer-to-top]');
  const merSel3d = $('[data-mer-3d-meridian]');
  const hairBtn3d = $('[data-mer-3d-hair]');
  let hairOn3d = true;
  const opSlider3d = $('[data-mer-3d-opacity]');
  const opVal3d = $('[data-mer-3d-opacity-val]');
  const outfitBtns3d = Array.from(doc.querySelectorAll('[data-mer-3d-outfit]'));
  const poseToggleBtn3d = $('[data-mer-3d-pose-toggle]');
  const posePanel3d = $('[data-mer-3d-pose-panel]');
  const poseCloseBtn3d = $('[data-mer-3d-pose-close]');
  const layersToggleBtn3d = $('[data-mer-3d-layers-toggle]');
  const layersPanel3d = $('[data-mer-3d-layers-panel]');
  const layersCloseBtn3d = $('[data-mer-3d-layers-close]');
  const skinModeBtns3d = Array.from(doc.querySelectorAll('[data-mer-3d-skin-mode]'));
  const anatomyBtns3d = Array.from(doc.querySelectorAll('[data-mer-3d-anatomy]'));
  const anatomyHint3d = $('[data-mer-3d-anatomy-hint]');
  const anatomyStatus3d = $('[data-mer-3d-anatomy-status]');
  const poseLockNote3d = $('[data-mer-3d-pose-lock-note]');
  let anatomyState3d = { skin: 'opaque', muscles: false, skeleton: false, organs: false, active: false };
  const posePresetBtns3d = Array.from(doc.querySelectorAll('[data-mer-3d-pose-preset]'));
  const poseSliders3d = Array.from(doc.querySelectorAll('[data-mer-3d-pose-slider]'));
  let activeOutfit3d = 'nurse';
  // 服裝面板：外罩顏色、內衣褲顏色與材質（記在 localStorage，值無效時回到預設）
  const OUTFIT_STYLE_KEYS_3D = {
    coverupColor: 'meridian-coverup-color',
    underwearColor: 'meridian-underwear-color',
    underwearFabric: 'meridian-underwear-fabric',
    underwearStyle: 'meridian-underwear-style',
  };
  const outfitStyle3d = { coverupColor: 'ivory', underwearColor: 'white', underwearFabric: 'cotton', underwearStyle: 'classic' };
  function storedOutfitStyle3d(key, attr, fallback) {
    let v = null;
    try { v = win.localStorage.getItem(key); } catch (e) { v = null; }
    if (!v) return fallback;
    return Array.from(doc.querySelectorAll('[' + attr + ']')).some((b) => b.getAttribute(attr) === v) ? v : fallback;
  }
  const OUTFIT_ID_KEY_3D = 'meridian-outfit';
  function storedRaw3d(key) {
    try { return win.localStorage.getItem(key); } catch (e) { return null; }
  }
  activeOutfit3d = normalizeOccupation(storedRaw3d(OUTFIT_ID_KEY_3D) || 'nurse');
  outfitStyle3d.coverupColor = normalizeOccupationColor(activeOutfit3d, storedRaw3d(OUTFIT_STYLE_KEYS_3D.coverupColor));
  outfitStyle3d.underwearColor = storedOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.underwearColor, 'data-mer-3d-uw-color', 'white');
  outfitStyle3d.underwearFabric = storedOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.underwearFabric, 'data-mer-3d-uw-fabric', 'cotton');
  outfitStyle3d.underwearStyle = storedOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.underwearStyle, 'data-mer-3d-uw-style', 'classic');
  function saveOutfitStyle3d(key, value) {
    try { win.localStorage.setItem(key, value); } catch (e) { /* 無痕模式略過 */ }
  }
  function updateSwatchUI3d(attr, nameAttr, id) {
    let label = '';
    doc.querySelectorAll('[' + attr + ']').forEach((b) => {
      const on = b.getAttribute(attr) === id;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-pressed', String(on));
      if (on) label = b.getAttribute('title') || '';
    });
    const name = doc.querySelector('[' + nameAttr + ']');
    if (name && label) name.textContent = label;
  }
  function updateFabricUI3d(id) {
    doc.querySelectorAll('[data-mer-3d-uw-fabric]').forEach((b) => {
      const on = b.getAttribute('data-mer-3d-uw-fabric') === id;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-pressed', String(on));
    });
  }
  function updateUwStyleUI3d(id) {
    doc.querySelectorAll('[data-mer-3d-uw-style]').forEach((b) => {
      const on = b.getAttribute('data-mer-3d-uw-style') === id;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-pressed', String(on));
    });
  }
  function applyOutfitStyleToViewer3d() {
    if (!viewer3d || !viewer3d.isReady()) return;
    if (typeof viewer3d.setCoverupColor === 'function') viewer3d.setCoverupColor(outfitStyle3d.coverupColor);
    if (typeof viewer3d.setUnderwearColor === 'function') viewer3d.setUnderwearColor(outfitStyle3d.underwearColor);
    if (typeof viewer3d.setUnderwearFabric === 'function') viewer3d.setUnderwearFabric(outfitStyle3d.underwearFabric);
    if (typeof viewer3d.setUnderwearStyle === 'function') viewer3d.setUnderwearStyle(outfitStyle3d.underwearStyle);
  }
  updateSwatchUI3d('data-mer-3d-cover-color', 'data-mer-3d-cover-color-name', outfitStyle3d.coverupColor);
  updateSwatchUI3d('data-mer-3d-uw-color', 'data-mer-3d-uw-color-name', outfitStyle3d.underwearColor);
  updateFabricUI3d(outfitStyle3d.underwearFabric);
  updateUwStyleUI3d(outfitStyle3d.underwearStyle);

  function renderCoverColors3d() {
    const box = doc.querySelector('[data-mer-3d-cover-colors]');
    if (!box) return;
    const palette = OCCUPATION_PALETTES[activeOutfit3d] || OCCUPATION_PALETTES.nurse;
    outfitStyle3d.coverupColor = normalizeOccupationColor(activeOutfit3d, outfitStyle3d.coverupColor);
    box.innerHTML = '';
    for (const c of palette) {
      const b = doc.createElement('button');
      b.type = 'button';
      b.className = 'mer-3d-swatch';
      b.setAttribute('data-mer-3d-cover-color', c.id);
      b.style.setProperty('--sw', c.hex);
      b.title = c.label;
      b.setAttribute('aria-label', '外罩顏色：' + c.label);
      b.setAttribute('aria-pressed', 'false');
      box.appendChild(b);
    }
    updateSwatchUI3d('data-mer-3d-cover-color', 'data-mer-3d-cover-color-name', outfitStyle3d.coverupColor);
  }
  function syncOpacityLock3d() {
    const locked = !!occupationOf(activeOutfit3d).opaque;
    const block = doc.querySelector('[data-mer-3d-opacity-block]');
    const note = doc.querySelector('[data-mer-3d-opaque-note]');
    if (block) block.hidden = locked;
    if (note) note.hidden = !locked;
    if (opSlider3d) {
      opSlider3d.disabled = locked;
      if (locked) opSlider3d.value = '100';
    }
    doc.querySelectorAll('[data-mer-3d-op-preset]').forEach((b) => { b.disabled = locked; });
    if (locked) updateOpacityUI(100);
  }
  function setClothTab3d(tab) {
    const next = tab === 'inner' ? 'inner' : 'outer';
    doc.querySelectorAll('[data-mer-3d-cloth-tab]').forEach((b) => {
      const on = b.getAttribute('data-mer-3d-cloth-tab') === next;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-selected', String(on));
    });
    doc.querySelectorAll('[data-mer-3d-cloth-pane]').forEach((pane) => {
      pane.hidden = pane.getAttribute('data-mer-3d-cloth-pane') !== next;
    });
  }
  renderCoverColors3d();
  syncOpacityLock3d();
  updateOutfitUI(activeOutfit3d);

  let poseState3d = { armRaise: 0, armForward: 0, legSpread: 0, kneeBend: 0, elbowFlex: 0, armRotate: 0 };
  const POSE_PRESETS_3D = {
    neutral: { armRaise: 0, armForward: 0, legSpread: 0, kneeBend: 0, elbowFlex: 0, armRotate: 0 },
    arms:    { armRaise: 112, armForward: 10, legSpread: 0, kneeBend: 0, elbowFlex: 0, armRotate: 0 },
    legs:    { armRaise: 0, armForward: 0, legSpread: 28, kneeBend: 8, elbowFlex: 0, armRotate: 0 },
    open:    { armRaise: 112, armForward: 10, legSpread: 28, kneeBend: 8, elbowFlex: 0, armRotate: 0 },
  };
  const card3d = $('[data-mer-3d-card]');
  const cardClose3d = $('[data-mer-3d-card-close]');
  const cardPrev3d = $('[data-mer-3d-prev]');
  const cardNext3d = $('[data-mer-3d-next]');
  const c3d = (n) => doc.querySelector('[data-mer-3d-c="' + n + '"]');
  let viewer3d = null;
  let viewer3dPromise = null;
  let active3dCode = null;

  // 經絡線與穴位點常駐；這個開關只控制沿經絡流動的光點（舊的 meridian-route 設定沿用）
  let showFlow = true;
  try { showFlow = win.localStorage.getItem('meridian-route') !== 'off'; } catch (e) { /* 無痕模式 */ }

  const state = {
    data: null, mode: 'meridian', key: '', query: '', shown: [], byCode: new Map(),
    preferredView: null, // 使用者最後點選的人體圖視角；換穴位時盡量留在這個視角
    explicitView: false, // 詳情頁內親手點過視角（或按 [V]）；回清單後重設，依部位再進來仍先開特寫
    code: null, view: null, fromList: false, listTop: 0, chipsMer: null, // chipsMer：目前左欄快捷清單的群組 key
    dims: new Map(), swapToken: 0, figW: 540, figH: 960,
    cursor: 0, cursorOn: false // #1936 清單鍵盤反白游標（用過鍵盤才顯示，觸控／滑鼠點選不受影響）
  };

  const viewInfo = (id) => (state.data.views || []).find((v) => v.id === id);
  const reduceMotion = () => !!(win.matchMedia && win.matchMedia('(prefers-reduced-motion: reduce)').matches);

  /* ── #1845 流光共用：純光點（柔和光暈）＋經過穴位亮起＋單側穴名標籤 ── */
  function flowMarkup(plan, u) {
    let out = '';
    plan.chains.forEach((c, i) => {
      out += '<g class="mer-fh" data-fh="' + i + '" visibility="hidden"><circle class="mer-fh-halo" r="' + (8 * u).toFixed(2) + '"/>'
        + '<circle class="mer-fh-core" r="' + (3.6 * u).toFixed(2) + '" style="stroke-width:' + (1 * u).toFixed(2) + '"/></g>';
    });
    return out + '<g class="mer-fl" data-fl=""><rect class="mer-fl-bg" style="stroke-width:' + (1 * u).toFixed(2) + '"/><text class="mer-fl-text"></text></g>';
  }

  function applyFlowFrame(root, plan, fr, u, W, H) {
    root.querySelectorAll('[data-fh]').forEach((el) => {
      const pt = fr.heads[Number(el.getAttribute('data-fh'))];
      el.setAttribute('visibility', pt ? 'visible' : 'hidden');
      if (pt) el.setAttribute('transform', 'translate(' + pt.x.toFixed(1) + ' ' + pt.y.toFixed(1) + ')');
    });
    root.querySelectorAll('[data-hk]').forEach((el) => el.classList.toggle('is-hit', fr.hits.has(el.getAttribute('data-hk'))));
    const lab = root.querySelector('[data-fl]');
    if (!lab) return;
    const an = fr.label;
    const key = an ? flowHitKey(an.code, an.x, an.y) : '';
    if (an && lab.getAttribute('data-fl') !== key) {
      const q = state.byCode.get(an.code);
      const text = q ? q.name : an.code;
      const b = flowLabelBox(an, text, u, W, H);
      const rect = lab.querySelector('rect');
      rect.setAttribute('x', b.x.toFixed(1)); rect.setAttribute('y', b.y.toFixed(1));
      rect.setAttribute('width', b.w.toFixed(1)); rect.setAttribute('height', b.h.toFixed(1));
      rect.setAttribute('rx', (b.h / 2).toFixed(1));
      const tx = lab.querySelector('text');
      tx.setAttribute('x', b.tx.toFixed(1)); tx.setAttribute('y', b.ty.toFixed(1));
      tx.setAttribute('style', 'font-size:' + b.fs.toFixed(2) + 'px');
      tx.textContent = text;
      lab.setAttribute('data-fl', key);
    }
    lab.classList.toggle('is-on', !!an);
  }

  // 依經絡詳情頁的流光計時器：只在詳情頁顯示、流光開著且沒要求減少動態時跑；離開詳情就停
  let dFlow = null;
  let dTimer = null;
  function stopDetailFlow() {
    if (dTimer !== null) { win.clearInterval(dTimer); dTimer = null; }
  }
  function tickDetailFlow() {
    if (!dFlow || detailView.hidden) { stopDetailFlow(); dFlow = null; return; }
    if (doc.hidden) return;
    const el = win.performance.now() - dFlow.t0;
    const cycle = dFlow.dur * 1.15; // 走完停一下再從頭
    const p = (el % cycle) / dFlow.dur;
    applyFlowFrame(svg, dFlow.plan, flowFrame(dFlow.plan, p > 1 ? 2 : p, 600 / dFlow.dur), dFlow.u, dFlow.W, dFlow.H);
  }

  /* ── 清單 ── */
  function renderChips() {
    const d = state.data;
    const items = state.mode === 'region'
      ? (d.regions || []).map((r) => ({ id: r.id, label: r.name }))
      : (d.meridians || []).map((m) => ({ id: m.id, label: m.name }));
    const all = [{ id: '', label: '全部' }].concat(items);
    if (filterLabel) filterLabel.textContent = FILTER_MODE_LABEL[state.mode] || FILTER_MODE_LABEL.meridian;
    if (filterToggle) filterToggle.setAttribute('data-filter-mode', state.mode);
    chipsEl.innerHTML = all.map((c) => '<button type="button" class="mer-chip' + (c.id === state.key ? ' is-on' : '')
      + '" data-key="' + esc(c.id) + '" aria-pressed="' + (c.id === state.key) + '">' + esc(c.label) + '</button>').join('');
    syncTabs();
  }

  /** 依經絡選了某條經絡時，在清單上方顯示主功能摘要；其餘情況隱藏。 */
  function renderMeridianSummary() {
    if (!summaryEl) return;
    const s = meridianSummaryFor(state.data, state.mode, state.key);
    if (!s) {
      summaryEl.hidden = true;
      return;
    }
    summaryNameEl.textContent = s.name;
    summaryTextEl.textContent = s.summary;
    summaryEl.hidden = false;
  }

  function renderList() {
    renderMeridianSummary();
    const pts = filterPoints(state.data, state);
    state.shown = pts;
    const rowHtml = (p) => '<li><button type="button" class="mer-row" data-code="' + esc(p.code) + '">'
      + '<span class="mer-row-l1"><span class="mer-code">' + esc(p.code) + '</span>'
      + '<span class="mer-name">' + esc(p.name) + '</span>'
      + '<span class="mer-zhuyin">' + esc(p.zhuyin) + '</span>'
      + '<span class="mer-row-mer">' + esc(p.meridianShort) + '</span></span>'
      + '<span class="mer-row-l2">' + esc(p.fxLine || p.fx) + '</span>'
      + '</button></li>';
    const groups = groupSearchResults(pts, state.query);
    if (groups.active) {
      // 搜尋時用分組標題區隔「穴名符合」與「主治符合」（只列有結果的組）
      const head = (label, n, kind) => '<li class="mer-search-group" data-search-group="' + kind + '" role="presentation">' + label + '（' + n + ' 穴）</li>';
      listEl.innerHTML = (groups.name.length ? head('穴名符合', groups.name.length, 'name') + groups.name.map(rowHtml).join('') : '')
        + (groups.fx.length ? head('主治符合', groups.fx.length, 'fx') + groups.fx.map(rowHtml).join('') : '');
    } else {
      listEl.innerHTML = pts.map(rowHtml).join('');
    }
    emptyEl.hidden = pts.length > 0;
    updateCount();
    clearEl.hidden = !state.query;
    state.cursor = 0; // #1936 重新篩選後游標回到第 1 筆
    paintCursor(false);
  }

  function rows() {
    return Array.from(listEl.querySelectorAll('.mer-row'));
  }

  /** #1936 畫清單反白游標。 */
  function paintCursor(scroll) {
    const rs = rows();
    if (state.cursor >= rs.length) state.cursor = Math.max(0, rs.length - 1);
    rs.forEach((b, i) => {
      const on = state.cursorOn && i === state.cursor;
      b.classList.toggle('is-kbd', on);
      if (on) b.setAttribute('aria-current', 'true'); else b.removeAttribute('aria-current');
    });
    if (scroll && state.cursorOn && rs[state.cursor] && typeof rs[state.cursor].scrollIntoView === 'function') {
      rs[state.cursor].scrollIntoView({ block: 'nearest' });
    }
  }

  function moveCursor(delta) {
    const n = rows().length;
    if (!n) return;
    state.cursor = state.cursorOn ? wrapCursor(state.cursor, delta, n) : (delta > 0 ? 0 : n - 1);
    state.cursorOn = true;
    paintCursor(true);
  }

  function openCursor() {
    const rs = rows();
    if (!rs.length) return;
    const b = rs[Math.min(state.cursor, rs.length - 1)];
    state.cursorOn = true;
    if (doc.activeElement && doc.activeElement !== doc.body && typeof doc.activeElement.blur === 'function') doc.activeElement.blur();
    b.click();
  }

  function showCursorOn(btn) {
    const i = rows().indexOf(btn);
    if (i < 0) return;
    state.cursor = i;
  }

  /** 切換上方分頁：points（穴位）回清單並保留目前的依經絡／依部位篩選，rules 開經絡規則頁，qigong 開養生功法。 */
  function switchTab(tab) {
    if (tab === 'qigong') {
      if (bView && !bView.hidden) return;
      win.location.hash = '#/qigong';
      return;
    }
    if (tab === 'rules') {
      if (rView && !rView.hidden) return;
      state.rulesFromList = !detailView.hidden ? state.fromList : true;
      win.location.hash = '#/rules';
      return;
    }
    // points／3d：回到 3D 檢視
    if (view3d && !view3d.hidden) return;
    win.location.hash = '#/3d';
  }

  /** 單排篩選列左邊的切換鍵／M：依經絡 ↔ 依部位，切換後回到「全部」並從清單頂端顯示。 */
  function toggleFilterMode() {
    state.mode = otherFilterMode(state.mode);
    state.key = '';
    state.listTop = 0;
    renderChips();
    renderList();
    listScroll.scrollTop = 0;
    if (chipsEl) chipsEl.scrollLeft = 0;
  }

  /** 舊分頁網址：改成穴位分頁的對應篩選方式，並把網址整理成 /meridian。 */
  function applyLegacyTab() {
    const legacy = legacyTabMode(win.location.hash, win.location.search);
    if (!legacy) return;
    state.mode = legacy;
    state.key = '';
    state.listTop = 0;
    renderChips();
    renderList();
    win.history.replaceState(null, '', win.location.pathname);
  }

  function cycleChip(delta) {
    const chips = Array.from(chipsEl.querySelectorAll('[data-key]'));
    if (!chips.length) return;
    const keys = chips.map((c) => c.getAttribute('data-key'));
    state.key = cycleChipKey(keys, state.key, delta);
    renderChips();
    renderList();
    listScroll.scrollTop = 0;
    const on = chipsEl.querySelector('.mer-chip.is-on');
    if (on && typeof on.scrollIntoView === 'function') on.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }

  function updateCount() {
    const total = state.data.points.length;
    const n = state.shown.length;
    countEl.textContent = n === total ? '共 ' + total + ' 穴' : n + ' / ' + total + ' 穴';
  }

  /* ── 詳細頁：DOM 與 <img> 常駐，只改文字、標點與路線 ── */
  function loadImage(file) {
    const url = FIGURE_BASE + file;
    return new Promise((resolve) => {
      const im = new win.Image();
      im.decoding = 'async';
      im.onload = () => {
        const done = () => { state.dims.set(file, { w: im.naturalWidth, h: im.naturalHeight }); resolve(true); };
        if (im.decode) im.decode().then(done, done); else done();
      };
      im.onerror = () => resolve(false);
      im.src = url;
    });
  }

  function layoutFigure() {
    const cs = win.getComputedStyle(stage);
    const bw = stage.clientWidth - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight);
    const bh = stage.clientHeight - parseFloat(cs.paddingTop) - parseFloat(cs.paddingBottom);
    const s = fitSize(bw, bh, state.figW, state.figH);
    if (!s.w) return;
    fig.style.width = s.w + 'px';
    fig.style.height = s.h + 'px';
    drawOverlay();
  }

  function drawOverlay() {
    const p = state.byCode.get(state.code);
    if (!p || !state.view) { svg.innerHTML = ''; return; }
    const W = state.figW;
    const H = state.figH;
    const shownW = parseFloat(fig.style.width) || W;
    const u = W / shownW; // 1 螢幕像素 = u 個圖座標，線寬與圓點才不會隨圖放大縮小
    svg.setAttribute('viewBox', '0 0 ' + W + ' ' + H);
    const X = (x) => (x * W).toFixed(1);
    const Y = (y) => (y * H).toFixed(1);
    let out = '';
    const route = buildRoute(state.data, p.meridianId, state.view);
    let plan = null;
    // 依部位（選了特定部位且目前穴位在該部位清單裡）：只標該部位清單的穴位，不畫經絡線與流光
    const grp = siblingGroup(state.data, { mode: state.mode, key: state.key, query: state.query, code: p.code, shown: state.shown });
    const regionOnly = grp.kind === 'region';
    if (routeBtn) routeBtn.hidden = regionOnly;
    if (!regionOnly) {
      for (const chain of route.paths) {
        // #1841 經絡線是穿過各穴位與身體輪廓轉折點的平滑曲線（不是兩點一直線）；流光沿同一條 path 走
        const chainPx = chain.map((c) => ({ x: c.x * W, y: c.y * H }));
        const d = smoothPath(chainPx, 1);
        // #1845 只留極細半透明的參考線，不再畫粗黃線；流光改由光點本身沿曲線走（見 flowMarkup）
        out += '<path class="mer-line-bg" d="' + d + '" style="stroke-width:' + (2.2 * u).toFixed(2) + '"/>'
          + '<path class="mer-line" d="' + d + '" style="stroke-width:' + (1 * u).toFixed(2) + '"/>';
        if (showFlow) {
          // 無障礙退回：系統要求減少動態時，改顯示少量靜態箭頭
          for (const ar of planArrows(chainPx, 65 * u, 4, 14 * u)) {
            out += '<polygon class="mer-arrow" points="' + chevronPoints(ar.x, ar.y, ar.angle, 7 * u)
              + '" style="stroke-width:' + (0.9 * u).toFixed(2) + '"/>';
          }
        }
      }
      if (showFlow && route.paths.length && !reduceMotion()) plan = planFlow(route, W, H);
    }
    {
      const seen = new Set();
      const dot = (d, region) => {
        if (d.code === state.code) return '';
        const key = d.code + '@' + d.x + ',' + d.y;
        if (seen.has(key)) return '';
        seen.add(key);
        const q = state.byCode.get(d.code);
        return '<g class="mer-pt' + (region ? ' is-region' : '') + '" data-code="' + esc(d.code) + '" data-hk="' + esc(flowHitKey(d.code, d.x * W, d.y * H)) + '"><title>' + esc(d.code + ' ' + (q ? q.name : '')) + '</title>'
          + '<circle class="mer-pt-hit" cx="' + X(d.x) + '" cy="' + Y(d.y) + '" r="' + (15 * u).toFixed(2) + '"/>'
          + '<circle class="mer-pt-dot" cx="' + X(d.x) + '" cy="' + Y(d.y) + '" r="' + (3.2 * u).toFixed(2)
          + '" style="stroke-width:' + (1 * u).toFixed(2) + '"/></g>';
      };
      if (regionOnly) {
        // 依部位：只畫該部位清單（＝左欄快捷清單）在這張圖上的穴位
        for (const s of grp.points) {
          for (const k of s.marks || []) if (k.view === state.view) out += dot({ code: s.code, x: k.x, y: k.y }, true);
        }
      } else {
        for (const d of route.dots) out += dot(d, false);
      }
    }
    const curMarks = p.marks.filter((k) => k.view === state.view);
    const pair = curMarks.length >= 2 && BILATERAL_VIEWS.indexOf(state.view) !== -1;
    const labelMark = pair ? curMarks.reduce((a, b) => (b.x > a.x ? b : a)) : null;
    for (const m of curMarks) {
      const cx = X(m.x);
      const cy = Y(m.y);
      const right = pair ? true : m.x < 0.62;
      const label = !pair || m === labelMark;
      out += '<g class="mer-cur"><circle class="mer-cur-ring" cx="' + cx + '" cy="' + cy + '" r="' + (11 * u).toFixed(2)
        + '" style="stroke-width:' + (2 * u).toFixed(2) + '"/>'
        + '<circle class="mer-cur-dot" cx="' + cx + '" cy="' + cy + '" r="' + (6 * u).toFixed(2)
        + '" style="stroke-width:' + (2 * u).toFixed(2) + '"/>'
        + (label ? '<text class="mer-cur-label" x="' + (m.x * W + (right ? 15 : -15) * u).toFixed(1) + '" y="' + (m.y * H + 4 * u).toFixed(1)
        + '" text-anchor="' + (right ? 'start' : 'end') + '" style="font-size:' + (13 * u).toFixed(2) + 'px;stroke-width:' + (3.5 * u).toFixed(2) + '">'
        + esc(p.name) + '</text>' : '') + '</g>';
    }
    if (plan) out += flowMarkup(plan, u);
    svg.innerHTML = out;
    if (plan) {
      const len = plan.chains.filter((c) => c.seq === 0 && c.side === plan.labelSide).reduce((a, c) => a + c.total, 0) / u;
      const dur = Math.max(3000, Math.min(9000, len * 22));
      const keep = dFlow && dFlow.code === p.code && dFlow.view === state.view;
      dFlow = { plan, u, W, H, dur, code: p.code, view: state.view, t0: keep ? dFlow.t0 : win.performance.now() };
      if (dTimer === null) dTimer = win.setInterval(tickDetailFlow, 40);
      tickDetailFlow();
    } else {
      dFlow = null;
      stopDetailFlow();
    }
  }

  /** 全部 21 張人體圖（3 張全身＋18 張局部特寫）皆為深炭灰底，舞台與底框統一加上 is-dark-fig。 */
  function markDarkFigure(figEl, stageEl, file) {
    const dark = Boolean(file && file.startsWith('figure-'));
    if (figEl) figEl.classList.toggle('is-dark-fig', dark);
    if (stageEl) stageEl.classList.toggle('is-dark-fig', dark);
  }

  /** 顯示某張圖：同一張不碰 img.src；不同張先預載、解碼完才一次換圖與路線。 */
  async function showView(viewId) {
    state.view = viewId;
    const v = viewInfo(viewId);
    const file = v && v.file;
    if (!file) return;
    const token = ++state.swapToken;
    if (img.getAttribute('data-file') === file) {
      markDarkFigure(fig, stage, file);
      layoutFigure();
      return;
    }
    if (!state.dims.has(file)) await loadImage(file);
    if (token !== state.swapToken) return; // 又換了別的，丟掉這次
    const dm = state.dims.get(file);
    if (dm) { state.figW = dm.w; state.figH = dm.h; }
    img.setAttribute('data-file', file);
    img.src = FIGURE_BASE + file;
    markDarkFigure(fig, stage, file);
    layoutFigure();
  }

  /** 依經絡詳情：在經絡名旁邊加上講義寫法的走向標籤（任督脈等沒有就隱藏）。 */
  function renderDetailDirection(meridianId) {
    const el = field('direction');
    if (!el) return;
    const dir = meridianDirection(meridianId);
    el.textContent = dir;
    el.hidden = !dir;
  }

  /* 解剖說明預設收合，點「▶ 解剖」才展開；換到另一個穴位時自動收回（同一穴位只切換視角不算） */
  let anatomyOpen = false;
  let anatomyCode = null;
  const anatToggle = $('[data-mer-anat-toggle]');
  const anatCaret = $('[data-mer-anat-caret]');
  function applyAnatomyOpen(hasText) {
    const open = !!hasText && anatomyOpen;
    const dd = field('anatomy');
    if (dd) dd.hidden = !open;
    if (anatToggle) anatToggle.setAttribute('aria-expanded', open ? 'true' : 'false');
    if (anatCaret) anatCaret.textContent = open ? '▼' : '▶';
  }

  function renderAnatomy(p) {
    const text = anatomyText(p);
    const code = p && p.code ? p.code : '';
    if (code !== anatomyCode) { anatomyOpen = false; anatomyCode = code; }
    setText('anatomy', text);
    const label = field('anatLabel');
    if (label) label.hidden = !text;
    applyAnatomyOpen(!!text);
  }

  if (anatToggle) {
    anatToggle.addEventListener('click', () => {
      anatomyOpen = !anatomyOpen;
      applyAnatomyOpen(!!anatomyText(state.byCode.get(state.code)));
    });
  }

  function setText(name, text) {
    const el = field(name);
    if (el && el.textContent !== text) el.textContent = text;
  }

  function renderViewTabs(groups, cur) {
    viewsEl.innerHTML = groups.map((g) => {
      const v = viewInfo(g.view);
      return '<button type="button" role="tab" class="mer-view-btn' + (g.view === cur ? ' is-on' : '') + '" aria-selected="' + (g.view === cur)
        + '" data-view="' + esc(g.view) + '">' + esc(v ? v.name : g.view) + '</button>';
    }).join('');
  }

  function renderSiblings(p) {
    const grp = siblingGroup(state.data, { mode: state.mode, key: state.key, query: state.query, code: p.code, shown: state.shown });
    if (state.chipsMer !== grp.key) {
      state.chipsMer = grp.key;
      sibTitle.textContent = grp.title;
      sibList.innerHTML = grp.points.map((s) => '<button type="button" class="mer-sib-chip" data-code="' + esc(s.code) + '"><b>'
        + esc(s.code) + '</b> ' + esc(s.name) + '</button>').join('');
    }
    let on = null;
    sibList.querySelectorAll('.mer-sib-chip').forEach((c) => {
      const is = c.getAttribute('data-code') === p.code;
      c.classList.toggle('is-on', is);
      if (is) on = c;
    });
    if (on && sibList.scrollWidth > sibList.clientWidth) {
      sibList.scrollLeft = on.offsetLeft - (sibList.clientWidth - on.offsetWidth) / 2;
    }
  }

  function renderJump(code) {
    if (!jumpSel) return;
    if (!jumpSel.options.length) {
      const o = jumpOptions(state.data);
      const grp = (label, items) => '<optgroup label="' + label + '">' + items.map((it) => '<option value="' + esc(it.value)
        + '">' + esc(it.label) + '</option>').join('') + '</optgroup>';
      jumpSel.innerHTML = grp('經絡', o.meridians) + grp('部位', o.regions);
    }
    const v = jumpValue(state.data, { mode: state.mode, key: state.key, code });
    if (jumpSel.value !== v) jumpSel.value = v;
    // #1861 上一經／下一經：依下拉選單順序前後切換（頭尾接起來）；選到部位時字樣改成部位
    const unit = v.startsWith('region:') ? '部位' : '經';
    const off = !jumpStep(state.data, v, 1);
    if (jumpPrev) { jumpPrev.textContent = '◀ 上一' + unit; jumpPrev.disabled = off; }
    if (jumpNext) { jumpNext.textContent = '下一' + unit + ' ▶'; jumpNext.disabled = off; }
  }

  function stepJump(dir) {
    const next = jumpStep(state.data, jumpSel ? jumpSel.value : '', dir);
    if (next) jumpTo(next);
  }

  /** 詳情頁切換經絡／部位：更新篩選（同步清單頁），直接跳到該組第 1 個穴位。 */
  function jumpTo(value) {
    const i = String(value || '').indexOf(':');
    if (i < 0) return;
    const mode = value.slice(0, i);
    const key = value.slice(i + 1);
    if (mode !== 'meridian' && mode !== 'region') return;
    state.mode = mode;
    state.key = key;
    let pts = filterPoints(state.data, state);
    if (!pts.length && state.query) { // 搜尋字讓這組沒有穴位時清掉搜尋，才跳得到這組
      state.query = '';
      searchEl.value = '';
      pts = filterPoints(state.data, state);
    }
    renderChips();
    renderList();
    listScroll.scrollTop = 0;
    state.listTop = 0;
    if (!pts.length) { renderDetail(state.code); return; }
    const first = pts[0].code;
    if (first !== state.code) {
      win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/' + encodeURIComponent(first));
    }
    renderDetail(first);
  }

  function sequence(code) {
    return state.shown.some((x) => x.code === code) ? state.shown : state.data.points;
  }

  function renderDetail(code) {
    const p = state.byCode.get(code);
    if (!p) {
      setText('name', '找不到'); setText('code', code); setText('zhuyin', ''); setText('meridian', ''); setText('handout', ''); renderDetailDirection('');
      setText('loc', '沒有這個穴位。'); setText('fx', '');
      renderAnatomy(null);
      viewsEl.innerHTML = '';
      return;
    }
    state.code = code;
    const groups = groupMarks(p.marks);
    const regionId = state.mode === 'region' && state.key ? String(state.key).replace(/^region:/, '') : '';
    const g = pickView(groups, state.preferredView, regionId ? regionCloseupViews(state.data, regionId) : null, state.explicitView);
    setText('name', p.name);
    setText('code', p.code);
    setText('zhuyin', p.zhuyin || '');
    setText('meridian', p.meridian || '');
    renderDetailDirection(p.meridianId);
    setText('handout', p.handout ? '[' + p.handout + ']' : '標準定位'); const hoEl = detailEl && detailEl.querySelector('[data-mer-d="handout"]'); if (hoEl) hoEl.classList.toggle('is-std', !p.handout);
    setText('loc', p.loc || '');
    setText('fx', p.fx || '');
    renderAnatomy(p);
    if (infoEl && infoEl.scrollTop) infoEl.scrollTop = 0;
    renderViewTabs(groups, g ? g.view : null);
    renderSiblings(p);
    renderJump(code);
    const seq = sequence(code);
    const i = seq.findIndex((x) => x.code === code);
    const prev = i > 0 ? seq[i - 1] : null;
    const next = i >= 0 && i < seq.length - 1 ? seq[i + 1] : null;
    posEl.textContent = i >= 0 ? (i + 1) + ' / ' + seq.length : '';
    prevBtn.disabled = !prev;
    nextBtn.disabled = !next;
    prevBtn.setAttribute('data-code', prev ? prev.code : '');
    nextBtn.setAttribute('data-code', next ? next.code : '');
    prevBtn.textContent = prev ? '◀ ' + prev.name : '◀ 已是第一個';
    nextBtn.textContent = next ? next.name + ' ▶' : '已是最後一個 ▶';
    img.alt = p.name + '位置';
    doc.title = p.name + ' ' + p.code + '｜經絡穴位';
    if (g) {
      if (state.view === g.view && img.getAttribute('data-file')) drawOverlay();
      showView(g.view);
    }
  }


  function setMode(mode) {
    shell.setAttribute('data-mode', mode);
    syncTabs();
  }

  /** 共用頂部分頁列：3D／經絡規則／養生功法，依目前畫面標示目前分頁。 */
  const tabsEl = $('[data-mer-tabs]') || $('.mer-mode');
  function syncTabs() {
    const mode = shell.getAttribute('data-mode');
    const cur = mode === 'rules' ? 'rules' : mode === 'qigong' ? 'qigong' : '3d';
    if (tabsEl) tabsEl.hidden = false;
    doc.querySelectorAll('.mer-mode [role="tab"]').forEach((b) => {
      const id = b.hasAttribute('data-mer-rules-open') ? 'rules' : b.hasAttribute('data-mer-qigong-open') ? 'qigong' : '3d';
      const on = id === cur;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-selected', String(on));
    });
    syncToTop();
  }

  function is3dHash(hash) {
    return /^#\/3d(?:\/|$)/i.test(String(hash || ''));
  }

  function parse3dCode(hash) {
    // #/3d/<代碼> 或 #/3d/p/<代碼>
    const m = /^#\/3d\/(?:p\/)?([^/?#]+)\/?$/i.exec(String(hash || ''));
    if (!m) return null;
    try { return decodeURIComponent(m[1]); } catch (e) { return m[1]; }
  }

  function get3dRegion(val) {
    if (!state.data || typeof val !== 'string' || !val.startsWith('region:')) return null;
    const id = val.slice('region:'.length);
    return (state.data.regions || []).find((r) => r.id === id) || null;
  }

  function find3dMeridian(id) {
    if (!state.data || !id) return null;
    return (state.data.meridians || []).find((m) => m.id === id)
      || (state.data.extraordinaryVessels || []).find((v) => v.id === id)
      || null;
  }

  function findExtraordinaryVessel(id) {
    if (!state.data || !id) return null;
    return (state.data.extraordinaryVessels || []).find((v) => v.id === id) || null;
  }

  function isEightExtraordinary(id) {
    return id === 'CV' || id === 'GV' || !!findExtraordinaryVessel(id);
  }

  const vesselIntro3d = $('[data-mer-3d-vessel-intro]');
  const vesselToggle3d = $('[data-mer-3d-vessel-toggle]');
  const vesselBody3d = $('[data-mer-3d-vessel-body]');
  const v3d = (k) => vesselIntro3d && vesselIntro3d.querySelector('[data-mer-3d-v="' + k + '"]');
  let vesselIntroOpen = false;
  let vesselIntroId = null;
  let vesselIntroRendered = null;

  function regularMeridianDetails(id) {
    const m = find3dMeridian(id);
    const info = m && m.regularInfo;
    if (!info) return '';
    const chip = (c, prefix) => {
      const pt = state.byCode.get(c);
      if (!pt) return '';
      return '<a class="mer-v-chip" href="#/3d/' + encodeURIComponent(c) + '" data-mer-v-point="' + esc(c) + '" title="' + esc(pt.name + '（' + c + '）') + '">'
        + (prefix ? '<span class="mer-v-chip-type">' + esc(prefix) + '</span>' : '') + esc(pt.name) + ' <small>' + esc(c) + '</small></a>';
    };
    const pair = find3dMeridian(info.paired);
    const pairHtml = '<a class="mer-v-pair" href="#/3d/m/' + encodeURIComponent(info.paired) + '" data-mer-v-meridian="' + esc(info.paired) + '">'
      + esc(pair ? (pair.full || pair.name) : info.paired) + '</a>';
    const rows = [
      ['循行', '<div>' + esc('走向：' + info.direction) + '</div><div>' + esc(info.course) + '</div>'],
      ['表裡經', pairHtml],
      ['流注時辰', esc(info.time)],
      ['特定穴', chip(info.yuan, '原') + chip(info.luo, '絡') + chip(info.xi, '郄') + chip(info.mu, '募') + chip(info.shu, '背俞')],
      ['五輸穴', info.five.map((c, i) => chip(c, ['井', '滎', '輸', '經', '合'][i])).join('')],
      ['主治概要', '<div>是動病：' + esc(info.moving) + '</div><div>所生病：' + esc(info.generated) + '</div>'],
    ];
    return rows.map(([k, v]) => '<dt>' + esc(k) + '</dt><dd>' + v + '</dd>').join('');
  }

  /** 上方經絡簡介卡不蓋住下方或重疊位置的穴位卡，超出的內容在簡介卡內捲動。 */
  function syncVesselIntroSpace() {
    if (!vesselIntro3d || !vesselIntro3d.style) return;
    if (vesselIntro3d.hidden || typeof vesselIntro3d.getBoundingClientRect !== 'function') return;
    const top = vesselIntro3d.getBoundingClientRect();
    const parent = vesselIntro3d.offsetParent || vesselIntro3d.parentElement;
    let bottom = parent && parent.getBoundingClientRect ? parent.getBoundingClientRect().bottom - 8 : Infinity;
    let overlap = false;
    if (card3d && !card3d.hidden && card3d.getBoundingClientRect) {
      const c = card3d.getBoundingClientRect();
      const horizontal = c.width > 0 && c.left < top.right && c.right > top.left;
      if (horizontal) {
        if (c.top > top.top + 40) bottom = Math.min(bottom, c.top - 8);
        else overlap = true;
      }
    }
    vesselIntro3d.classList.toggle('beside-point', overlap);
    if (overlap) {
      const c = card3d.getBoundingClientRect();
      vesselIntro3d.style.maxWidth = Math.max(0, c.left - top.left - 8) + 'px';
    } else vesselIntro3d.style.maxWidth = '';
    if (Number.isFinite(bottom)) {
      vesselIntro3d.style.maxHeight = Math.max(0, Math.floor(bottom - top.top)) + 'px';
      vesselIntro3d.classList.add('has-space-limit');
    }
  }

  function applyVesselIntroOpen() {
    if (!vesselBody3d || !vesselToggle3d) return;
    vesselBody3d.hidden = !vesselIntroOpen;
    if (vesselIntro3d) vesselIntro3d.classList.toggle('is-open', vesselIntroOpen);
    vesselToggle3d.setAttribute('aria-expanded', vesselIntroOpen ? 'true' : 'false');
    vesselToggle3d.textContent = vesselIntroOpen ? '收合 ▴' : '詳情 ▾';
    syncVesselIntroSpace();
  }

  if (vesselToggle3d) {
    vesselToggle3d.addEventListener('click', () => {
      vesselIntroOpen = !vesselIntroOpen;
      applyVesselIntroOpen();
    });
  }

  function update3dVesselIntro(id) {
    if (!vesselIntro3d) return;
    const regular = find3dMeridian(id);
    const regularInfo = regular && regular.regularInfo;
    if (!isEightExtraordinary(id) && !regularInfo) {
      vesselIntro3d.hidden = true;
      vesselIntroId = null;
      vesselIntroOpen = false;
      return;
    }
    const v = find3dMeridian(id);
    if (!v) { vesselIntro3d.hidden = true; return; }
    if (id !== vesselIntroId) {
      vesselIntroId = id;
      vesselIntroOpen = false;
    }
    const regularEl = v3d('regular');
    if (regularEl) {
      regularEl.hidden = !regularInfo;
      vesselBody3d.classList.toggle('is-regular', !!regularInfo);
      vesselIntro3d.classList.toggle('is-regular', !!regularInfo);
      vesselIntro3d.setAttribute('aria-label', regularInfo ? '十二正經簡介' : '奇經八脈簡介');
      for (const el of vesselBody3d.querySelectorAll('[data-mer-3d-extra]')) {
        if (regularInfo) el.hidden = true;
        else if (el.getAttribute('data-mer-3d-v') !== 'crossingRow' && el.getAttribute('data-mer-3d-v') !== 'crossing') el.hidden = false;
      }
    }
    if (regularInfo) {
      if (vesselBody3d && regularEl && vesselIntroRendered !== id) {
        regularEl.innerHTML = regularMeridianDetails(id);
        vesselIntroRendered = id;
      }
      const titleEl = v3d('title');
      const briefEl = v3d('brief');
      if (titleEl) titleEl.textContent = (v.full || v.name) + '（十二正經）';
      if (briefEl) briefEl.textContent = regularInfo.direction + '・' + regularInfo.time + '。' + (v.summary || '');
      applyVesselIntroOpen();
      vesselIntro3d.hidden = false;
      syncVesselIntroSpace();
      return;
    }
    const isCrossingOnly = !!findExtraordinaryVessel(id);
    const titleEl = v3d('title');
    const briefEl = v3d('brief');
    const courseEl = v3d('course');
    const summaryEl = v3d('summary');
    const confluentEl = v3d('confluent');
    const crossingRowEl = v3d('crossingRow');
    const crossingEl = v3d('crossing');
    if (titleEl) titleEl.textContent = (v.full || v.name) + '（奇經八脈）';
    if (briefEl) briefEl.textContent = (v.confluent ? v.confluent + '。' : '') + (v.summary || '');
    if (courseEl) courseEl.textContent = v.course || '';
    if (summaryEl) summaryEl.textContent = v.summary || '';
    if (confluentEl) confluentEl.textContent = v.confluent || '';
    if (crossingRowEl && crossingEl) {
      const showCrossing = isCrossingOnly && !!v.allCrossing;
      crossingRowEl.hidden = !showCrossing;
      crossingEl.hidden = !showCrossing;
      if (showCrossing) {
        const avail = (v.codes || []).filter((c) => state.byCode.has(c));
        const links = avail.map((c) => {
          const pt = state.byCode.get(c);
          const label = pt ? pt.name + '（' + pt.code + '）' : c;
          return '<a class="mer-v-link" href="#/3d/' + encodeURIComponent(c) + '">' + esc(label) + '</a>';
        }).join('、');
        crossingEl.innerHTML = esc(v.allCrossing) + (links ? '｜本站收錄：' + links : '');
      }
    }
    applyVesselIntroOpen();
    vesselIntro3d.hidden = false;
    syncVesselIntroSpace();
  }

  if (vesselIntro3d && vesselIntro3d.addEventListener) {
    vesselIntro3d.addEventListener('click', (e) => {
      if (e.defaultPrevented || e.button > 0 || e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
      const t = e.target;
      if (!t || !t.closest) return;
      const pair = t.closest('[data-mer-v-meridian]');
      if (pair) {
        e.preventDefault();
        const id = pair.getAttribute('data-mer-v-meridian');
        if (merSel3d && find3dMeridian(id)) {
          merSel3d.value = id;
          merSel3d.dispatchEvent(new win.Event('change', { bubbles: true }));
        }
        return;
      }
      const point = t.closest('[data-mer-v-point]');
      if (!point) return;
      e.preventDefault();
      const code = point.getAttribute('data-mer-v-point');
      const pt = state.byCode.get(code);
      if (!pt) return;
      cancelPending3dFilter();
      applyCancelled3dFilter();
      win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d/' + encodeURIComponent(code));
      show3dCard(code);
      active3dCode = code;
      if (viewer3d && viewer3d.isReady()) viewer3d.focusCode(code, { syncMeridian: false });
      // 手機上收合簡介，讓定位後的穴位與穴位卡清楚可見。
      if (win.matchMedia && win.matchMedia('(max-width: 640px)').matches) {
        vesselIntroOpen = false;
        applyVesselIntroOpen();
      }
      syncVesselIntroSpace();
    });
    if (typeof win.ResizeObserver === 'function') {
      const vro = new win.ResizeObserver(() => syncVesselIntroSpace());
      if (vesselIntro3d.parentElement) vro.observe(vesselIntro3d.parentElement);
      if (card3d) vro.observe(card3d);
    }
    if (typeof win.MutationObserver === 'function' && card3d) {
      const vmo = new win.MutationObserver(() => syncVesselIntroSpace());
      vmo.observe(card3d, { attributes: true, attributeFilter: ['hidden', 'class'], childList: true, subtree: true, characterData: true });
    }
    if (win.addEventListener) win.addEventListener('resize', syncVesselIntroSpace);
  }


  /** 依「上一穴／下一穴」使用的經絡順序，取該經在網站上收錄的第一個穴位。 */
  function first3dMeridianPoint(id) {
    if (!state.data) return null;
    const mer = find3dMeridian(id);
    if (!mer) return null;
    return (mer.codes || []).find((c) => state.byCode.has(c)) || null;
  }

  function focusFirst3dMeridianPoint(id) {
    const first = first3dMeridianPoint(id);
    update3dVesselIntro(id);
    show3dCard(first);
    active3dCode = first;
    if (viewer3d && viewer3d.isReady()) {
      apply3dFilter(id, { moveCamera: false });
      viewer3d.focusCode(first, first ? { syncMeridian: false } : { moveCamera: false });
    }
  }

  function apply3dFilter(val, opts) {
    update3dVesselIntro(val);
    if (!viewer3d || !viewer3d.isReady()) return;
    const reg = get3dRegion(val);
    if (reg) viewer3d.setRegion(reg.id, reg.codes, opts);
    else viewer3d.setMeridian(val || 'all');
  }

  function populate3dMeridians() {
    if (!merSel3d || !state.data || merSel3d.options.length > 0) return;
    const allOpt = doc.createElement('option');
    allOpt.value = 'all';
    allOpt.textContent = '全部經絡（' + (state.data.points ? state.data.points.length : 364) + ' 穴）';
    merSel3d.appendChild(allOpt);
    const regulars = (state.data.meridians || []).filter((m) => m.id !== 'CV' && m.id !== 'GV' && m.id !== 'EX');
    const cvGv = (state.data.meridians || []).filter((m) => m.id === 'CV' || m.id === 'GV');
    const exMer = (state.data.meridians || []).find((m) => m.id === 'EX');
    const extraList = [...cvGv, ...(state.data.extraordinaryVessels || [])];
    const regMerGroup = doc.createElement('optgroup');
    regMerGroup.label = '十二正經';
    for (const m of regulars) {
      const o = doc.createElement('option');
      o.value = m.id;
      o.textContent = m.full || m.name;
      regMerGroup.appendChild(o);
    }
    merSel3d.appendChild(regMerGroup);
    if (extraList.length) {
      const extraGroup = doc.createElement('optgroup');
      extraGroup.label = '奇經八脈';
      for (const m of extraList) {
        const o = doc.createElement('option');
        o.value = m.id;
        o.textContent = m.full || m.name;
        extraGroup.appendChild(o);
      }
      merSel3d.appendChild(extraGroup);
    }
    if (exMer) {
      const exGroup = doc.createElement('optgroup');
      exGroup.label = '經外奇穴';
      const o = doc.createElement('option');
      o.value = exMer.id;
      o.textContent = exMer.full || exMer.name;
      exGroup.appendChild(o);
      merSel3d.appendChild(exGroup);
    }
    if ((state.data.regions || []).length) {
      const regGroup = doc.createElement('optgroup');
      regGroup.label = '依部位';
      for (const r of state.data.regions) {
        const o = doc.createElement('option');
        o.value = 'region:' + r.id;
        const n = new Set((r.codes || []).filter((c) => state.byCode.has(c))).size;
        o.textContent = r.name + '（' + n + ' 穴）';
        regGroup.appendChild(o);
      }
      merSel3d.appendChild(regGroup);
    }
  }

  function updateOutfitUI(id) {
    activeOutfit3d = normalizeOccupation(id || activeOutfit3d);
    for (const b of outfitBtns3d) {
      const on = b.getAttribute('data-mer-3d-outfit') === activeOutfit3d;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-pressed', String(on));
    }
    if (typeof renderCoverColors3d === 'function') renderCoverColors3d();
    if (typeof syncOpacityLock3d === 'function') syncOpacityLock3d();
  }

  function updatePoseUI(pose) {
    if (pose) poseState3d = Object.assign({}, poseState3d, pose);
    for (const sl of poseSliders3d) {
      const k = sl.getAttribute('data-mer-3d-pose-slider');
      const v = Math.round(Number(poseState3d[k] || 0));
      if (String(sl.value) !== String(v)) sl.value = String(v);
      const out = doc.querySelector('[data-mer-3d-pose-val="' + k + '"]');
      if (out) out.textContent = v + '°';
    }
    for (const b of posePresetBtns3d) {
      const pid = b.getAttribute('data-mer-3d-pose-preset');
      const preset = POSE_PRESETS_3D[pid];
      const match = !!preset && Object.keys(preset).every((k) => Math.round(Number(poseState3d[k] || 0)) === preset[k]);
      b.classList.toggle('is-on', match);
    }
  }

  function setLayersPanelOpen(open) {
    if (!layersPanel3d) return;
    if (open) {
      setOutfitPanelOpen(false);
      setPosePanelOpen(false);
      setViewPanelOpen(false);
      set3dSearchOpen(false);
    }
    layersPanel3d.hidden = !open;
    if (layersToggleBtn3d) {
      layersToggleBtn3d.classList.toggle('is-on', !!open || !!anatomyState3d.active);
      layersToggleBtn3d.setAttribute('aria-expanded', String(!!open));
    }
  }

  function updateAnatomyUI(next) {
    if (next) anatomyState3d = Object.assign({}, anatomyState3d, next);
    const active = Boolean(anatomyState3d.muscles || anatomyState3d.skeleton || anatomyState3d.organs || anatomyState3d.skin !== 'opaque');
    anatomyState3d.active = active;
    for (const b of skinModeBtns3d) {
      const on = b.getAttribute('data-mer-3d-skin-mode') === anatomyState3d.skin;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-pressed', String(on));
    }
    for (const b of anatomyBtns3d) {
      const k = b.getAttribute('data-mer-3d-anatomy');
      const on = !!anatomyState3d[k];
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-pressed', String(on));
    }
    if (anatomyHint3d) anatomyHint3d.hidden = !active;
    if (layersToggleBtn3d) {
      const panelOpen = !!(layersPanel3d && !layersPanel3d.hidden);
      layersToggleBtn3d.classList.toggle('is-on', panelOpen || active);
    }
    if (poseLockNote3d) poseLockNote3d.hidden = !active;
    for (const sl of poseSliders3d) sl.disabled = active;
    for (const b of posePresetBtns3d) b.disabled = active;
    if (active) updatePoseUI(POSE_PRESETS_3D.neutral);
  }

  async function applyAnatomyPatch3d(patch, loadingLabel) {
    if (anatomyStatus3d && loadingLabel) {
      anatomyStatus3d.textContent = loadingLabel;
      anatomyStatus3d.hidden = false;
    }
    try {
      if (viewer3d && typeof viewer3d.setAnatomyLayers === 'function') {
        const res = await viewer3d.setAnatomyLayers(patch);
        updateAnatomyUI(res);
      } else {
        updateAnatomyUI(patch);
      }
      if (anatomyStatus3d) {
        anatomyStatus3d.textContent = '';
        anatomyStatus3d.hidden = true;
      }
    } catch (err) {
      if (anatomyStatus3d) {
        anatomyStatus3d.textContent = '解剖模型載入失敗，請確認網路連線後重試。';
        anatomyStatus3d.hidden = false;
      }
      if (viewer3d && typeof viewer3d.getAnatomyLayers === 'function') {
        updateAnatomyUI(viewer3d.getAnatomyLayers());
      }
    }
  }

  /* ── OKI-751：視角浮動面板與搜尋浮層；視角／圖層／姿勢／服裝四個面板互斥，搜尋浮層打開時也收合面板 ── */
  function setViewPanelOpen(open) {
    if (!viewPanel3d) return;
    if (open) {
      if (layersPanel3d && !layersPanel3d.hidden) setLayersPanelOpen(false);
      setOutfitPanelOpen(false);
      setPosePanelOpen(false);
      set3dSearchOpen(false);
    }
    viewPanel3d.hidden = !open;
    if (viewToggleBtn3d) {
      viewToggleBtn3d.classList.toggle('is-on', !!open);
      viewToggleBtn3d.setAttribute('aria-expanded', String(!!open));
    }
  }

  function set3dSearchOpen(open) {
    if (!search3dBox) return;
    if (open) {
      if (layersPanel3d && !layersPanel3d.hidden) setLayersPanelOpen(false);
      setOutfitPanelOpen(false);
      setPosePanelOpen(false);
      setViewPanelOpen(false);
    }
    const wasOpen = !search3dBox.hidden;
    search3dBox.hidden = !open;
    if (search3dToggle) {
      search3dToggle.classList.toggle('is-on', !!open);
      search3dToggle.setAttribute('aria-expanded', String(!!open));
    }
    if (!open && wasOpen) close3dSearch(true);
  }

  function setOutfitPanelOpen(open) {
    if (!outfitPanel3d) return;
    if (open && layersPanel3d && !layersPanel3d.hidden) setLayersPanelOpen(false);
    if (open) {
      setViewPanelOpen(false);
      set3dSearchOpen(false);
    }
    outfitPanel3d.hidden = !open;
    if (outfitToggleBtn3d) {
      outfitToggleBtn3d.classList.toggle('is-on', !!open);
      outfitToggleBtn3d.setAttribute('aria-expanded', String(!!open));
    }
  }

  function setPosePanelOpen(open) {
    if (!posePanel3d || !poseToggleBtn3d) return;
    if (open) setOutfitPanelOpen(false); // 姿勢、服裝與圖層面板不同時打開，避免互相遮住
    if (open && layersPanel3d && !layersPanel3d.hidden) setLayersPanelOpen(false);
    if (open) {
      setViewPanelOpen(false);
      set3dSearchOpen(false);
    }
    posePanel3d.hidden = !open;
    poseToggleBtn3d.classList.toggle('is-on', !!open);
    poseToggleBtn3d.setAttribute('aria-expanded', String(!!open));
    syncPosePanelInset();
  }

  function syncPosePanelInset() {
    if (!viewer3d || typeof viewer3d.setPosePanelInset !== 'function') return;
    if (!posePanel3d || posePanel3d.hidden) {
      viewer3d.setPosePanelInset(0);
      return;
    }
    const panel = posePanel3d.getBoundingClientRect();
    const host = host3d ? host3d.getBoundingClientRect() : panel;
    // 姿勢面板已改到右側或底部，不再從上方蓋住模特兒，不必再把畫面往下推。
    viewer3d.setPosePanelInset(0);
  }

  function updateOpacityUI(pct) {
    const v = Math.max(0, Math.min(100, Math.round(pct)));
    if (opSlider3d) { if (String(opSlider3d.value) !== String(v)) opSlider3d.value = String(v); opSlider3d.style.setProperty('--pct', v + '%'); }
    if (opVal3d) opVal3d.textContent = v + '%';
    doc.querySelectorAll('[data-mer-3d-op-preset]').forEach((b) => {
      b.classList.toggle('is-on', Number(b.getAttribute('data-mer-3d-op-preset')) === v);
    });
  }

  /* 3D 底部穴位卡片的「解剖」預設收合，點「▶ 解剖」才展開；換到另一個穴位或關閉卡片後重新收合 */
  let anatomy3dOpen = false;
  let anatomy3dCode = null;
  const anatToggle3d = $('[data-mer-3d-anat-toggle]');
  const anatCaret3d = $('[data-mer-3d-anat-caret]');
  const anatHint3d = $('[data-mer-3d-anat-hint]');
  function apply3dAnatomyOpen(hasText) {
    const open = !!hasText && anatomy3dOpen;
    const dd = c3d('anatomy');
    if (dd) dd.hidden = !open;
    if (anatToggle3d) anatToggle3d.setAttribute('aria-expanded', open ? 'true' : 'false');
    if (anatCaret3d) anatCaret3d.textContent = open ? '▼' : '▶';
    if (anatHint3d) anatHint3d.textContent = open ? '收合' : '點擊展開';
  }

  function show3dCard(code) {
    if (!card3d) return;
    const p = code ? state.byCode.get(code) : null;
    if (!p) {
      active3dCode = null;
      anatomy3dOpen = false;
      anatomy3dCode = null;
      card3d.hidden = true;
      return;
    }
    active3dCode = p.code;
    c3d('name').textContent = p.name || '';
    c3d('code').textContent = p.code || '';
    c3d('zhuyin').textContent = p.zhuyin || '';
    c3d('meridian').textContent = p.meridian || '';
    const crossingEl = c3d('crossing');
    if (crossingEl) {
      const activeVessel = findExtraordinaryVessel(merSel3d && merSel3d.value);
      const isCrossing = !!(activeVessel && (activeVessel.codes || []).includes(p.code));
      crossingEl.textContent = isCrossing ? activeVessel.name + '交會穴' : '';
      crossingEl.hidden = !isCrossing;
    }
    const ho3d = c3d('handout'); if (ho3d) { ho3d.textContent = p.handout ? '[' + p.handout + ']' : '標準定位'; ho3d.classList.toggle('is-std', !p.handout); }
    const dirEl = c3d('direction');
    if (dirEl) {
      const dir = meridianDirection(p.meridianId);
      dirEl.textContent = dir;
      dirEl.hidden = !dir;
    }
    c3d('loc').textContent = p.loc || '';
    c3d('fx').textContent = p.fxLine || p.fx || '';
    const anat = anatomyText(p);
    if (p.code !== anatomy3dCode) { anatomy3dOpen = false; anatomy3dCode = p.code; }
    c3d('anatRow').hidden = !anat;
    c3d('anatomy').textContent = anat;
    apply3dAnatomyOpen(!!anat);
    card3d.hidden = false;
  }

  if (anatToggle3d) {
    anatToggle3d.addEventListener('click', () => {
      anatomy3dOpen = !anatomy3dOpen;
      apply3dAnatomyOpen(!!anatomyText(active3dCode ? state.byCode.get(active3dCode) : null));
    });
  }

  function step3dPoint(dir) {
    if (!state.data || !active3dCode) return;
    const p = state.byCode.get(active3dCode);
    if (!p) return;
    const activeReg = get3dRegion(merSel3d && merSel3d.value);
    const activeVessel = findExtraordinaryVessel(merSel3d && merSel3d.value);
    const mer = (state.data.meridians || []).find((m) => m.id === p.meridianId);
    const list = activeReg
      ? [...new Set((activeReg.codes || []).filter((c) => state.byCode.has(c)))]
      : (activeVessel && activeVessel.codes && activeVessel.codes.length)
        ? activeVessel.codes.filter((c) => state.byCode.has(c))
        : (mer && mer.codes && mer.codes.length)
          ? mer.codes
          : (state.data.points || []).map((x) => x.code);
    const idx = list.indexOf(p.code);
    if (idx === -1 || list.length < 2) return;
    const nextCode = list[(idx + dir + list.length) % list.length];
    cancelPending3dFilter();
    applyCancelled3dFilter();
    win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d/' + encodeURIComponent(nextCode));
    show3dCard(nextCode);
    if (viewer3d && viewer3d.isReady()) {
      viewer3d.focusCode(nextCode, { syncMeridian: false });
    }
  }

  function ensureViewer3d() {
    if (viewer3dPromise) return viewer3dPromise;
    viewer3dPromise = import('./meridian-3d.js').then((mod) => {
      viewer3d = mod.createMeridian3DViewer({
        container: host3d,
        initialOutfit: activeOutfit3d,
        onProgress: (msg, info) => {
          if (status3d) status3d.textContent = msg;
          if (!info || !progress3d) return;
          const indeterminate = info.percent === null;
          progress3d.classList.toggle('is-indeterminate', indeterminate);
          if (indeterminate) {
            progress3d.removeAttribute('aria-valuenow');
            if (progressPct3d) progressPct3d.textContent = '';
          } else {
            progressValue3d = Math.max(progressValue3d, Math.min(100, Math.max(0, Math.round(Number(info.percent) || 0))));
            progress3d.setAttribute('aria-valuenow', String(progressValue3d));
            progress3d.setAttribute('aria-valuetext', msg + ' ' + progressValue3d + '%');
            if (progressFill3d) progressFill3d.style.width = progressValue3d + '%';
            if (progressPct3d) progressPct3d.textContent = progressValue3d + '%';
          }
          if (progressBytes3d) {
            if (info.total > 0) progressBytes3d.textContent = formatMB3d(info.loaded || 0) + ' / ' + formatMB3d(info.total) + ' MB';
            else if (indeterminate) progressBytes3d.textContent = formatMB3d(info.loaded || 0) + ' MB';
            else progressBytes3d.textContent = '';
          }
        },
        onReady: () => {
          if (loading3d) loading3d.hidden = true;
          if (err3d) err3d.hidden = true;
          syncPosePanelInset();
          if (opSlider3d) viewer3d.setCoverupOpacity(Number(opSlider3d.value) / 100);
          if (typeof viewer3d.setOutfit === 'function') viewer3d.setOutfit(activeOutfit3d);
          applyOutfitStyleToViewer3d();
          if (typeof viewer3d.setPose === 'function') viewer3d.setPose(poseState3d);
          if (merSel3d && merSel3d.value) apply3dFilter(merSel3d.value);
          viewer3d.setHairVisible(hairOn3d);
          const merWanted = parse3dMeridian(win.location.hash);
          if (merWanted) {
            if (merSel3d) merSel3d.value = merWanted;
            focusFirst3dMeridianPoint(merWanted);
          } else {
            const wanted = parse3dCode(win.location.hash) || active3dCode;
            if (wanted && state.byCode.has(wanted)) {
              const p = state.byCode.get(wanted);
              if (merSel3d) merSel3d.value = p.meridianId || 'all';
              viewer3d.setMeridian(p.meridianId || 'all');
              update3dVesselIntro(p.meridianId || 'all');
              viewer3d.focusCode(wanted, { syncMeridian: false });
              show3dCard(wanted);
            }
          }
        },
        onSelectPoint: (code) => {
          cancelPending3dFilter();
          applyCancelled3dFilter();
          win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d/' + encodeURIComponent(code));
          show3dCard(code);
        },
        onOpacityChange: (op) => updateOpacityUI(op * 100),
        onOutfitChange: (id) => updateOutfitUI(id),
        onPoseChange: (p) => updatePoseUI(p),
        onError: (err) => {
          if (loading3d) loading3d.hidden = true;
          if (err3d) err3d.hidden = false;
          if (errMsg3d) errMsg3d.textContent = (err && err.message) ? err.message : '3D 模型載入失敗，請確認網路後重試。';
        },
      });
      return viewer3d.init();
    }).catch((err) => {
      viewer3dPromise = null;
      if (isStaleModuleError(err)) {
        let store = null;
        try { store = win.sessionStorage; } catch (e) { store = null; }
        if (decideStaleModuleRecovery(store) === 'reload') {
          win.location.reload();
          return;
        }
        showStaleReloadButton();
      }
      if (loading3d) loading3d.hidden = true;
      if (err3d) err3d.hidden = false;
      if (errMsg3d) errMsg3d.textContent = (err && err.message) ? err.message : '3D 模型載入失敗，請確認網路後重新載入。';
    });
    return viewer3dPromise;
  }

  /**
   * 3D 按 Esc：搜尋結果開著先收合搜尋；側邊面板開著就收合面板；穴位資訊卡開著就關閉卡片；
   * 從經絡規則／養生功法點經絡進來的（fromList），回到原本那一頁並保留捲動位置；其餘情況留在 3D。
   */
  function escape3d() {
    if (search3dResults && !search3dResults.hidden) {
      close3dSearch(true);
      return;
    }
    for (const [panel, close, toggle] of [
      [viewPanel3d, setViewPanelOpen, viewToggleBtn3d],
      [layersPanel3d, setLayersPanelOpen, layersToggleBtn3d],
      [posePanel3d, setPosePanelOpen, poseToggleBtn3d],
      [outfitPanel3d, setOutfitPanelOpen, outfitToggleBtn3d]
    ]) {
      if (panel && !panel.hidden) {
        const restoreFocus = !!doc.activeElement && panel.contains(doc.activeElement);
        close(false);
        if (restoreFocus && toggle) toggle.focus({ preventScroll: true });
        return;
      }
    }
    if (card3d && !card3d.hidden) {
      cancelPending3dFilter();
      applyCancelled3dFilter();
      show3dCard(null);
      if (viewer3d && viewer3d.isReady()) viewer3d.focusCode(null, { moveCamera: false });
      win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d');
      return;
    }
    if (state.fromList && win.history.length > 1) {
      state.fromList = false;
      win.history.back();
    }
  }

  /**
   * 舊網址相容：2D 詳情 #/代碼、#/point/代碼、#/p/代碼 改成 3D 定位 #/3d/代碼；
   * 舊清單的經絡網址 #/m/經絡代碼 改成 #/3d/m/經絡代碼（用 replaceState，不新增瀏覽紀錄）。
   */
  function redirectLegacyPointHash() {
    const h = parseHash(win.location.hash);
    if (!h || is3dHash(win.location.hash)) return;
    const mm = /^m\/([A-Za-z]+)\/?$/.exec(h);
    if (mm) {
      const id = mm[1].toUpperCase();
      if (find3dMeridian(id)) {
        win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d/m/' + id);
      }
      return;
    }
    const m = /^(?:point|p)\/(.+)$/i.exec(h);
    const code = m ? m[1] : h;
    if (!state.byCode.has(code)) return;
    win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d/' + encodeURIComponent(code));
  }

  /** 養生功法關聯經絡的 3D 網址 #/3d/m/<經絡代碼>：回傳大寫經絡代碼，不是或代碼不存在時回傳 null。 */
  function parse3dMeridian(hash) {
    const m = /^#\/3d\/m\/([A-Za-z]+)\/?$/.exec(String(hash || ''));
    if (!m) return null;
    const id = m[1].toUpperCase();
    if (state.data && !find3dMeridian(id)) return null;
    return id;
  }

  function enter3d(code) {
    // 不重設 fromList：從清單／經絡規則進來時保留，讓「◀ 回清單」能回到原頁
    populate3dMeridians();
    // 養生功法的關聯經絡：#/3d/m/<經絡代碼> 直接在 3D 選取並顯示整條經絡
    const merWanted = parse3dMeridian(win.location.hash);
    if (merWanted) {
      if (merSel3d) merSel3d.value = merWanted;
      if (viewer3d && viewer3d.isReady()) {
        if (loading3d) loading3d.hidden = true;
        viewer3d.resize();
        focusFirst3dMeridianPoint(merWanted);
      } else {
        focusFirst3dMeridianPoint(merWanted);
        if (loading3d) loading3d.hidden = false;
        win.requestAnimationFrame(() => { ensureViewer3d(); });
      }
      return;
    }
    if (err3d) err3d.hidden = true;
    doc.title = '3D 經絡模型｜Oki Reef';
    const wanted = code && state.byCode.has(code) ? code : null;
    if (wanted) {
      const p = state.byCode.get(wanted);
      if (merSel3d) merSel3d.value = p.meridianId || 'all';
      update3dVesselIntro(p.meridianId || 'all');
      show3dCard(wanted);
    }
    if (viewer3d && viewer3d.isReady()) {
      if (loading3d) loading3d.hidden = true;
      viewer3d.resize();
      if (wanted) {
        viewer3d.setMeridian(state.byCode.get(wanted).meridianId || 'all');
        update3dVesselIntro(state.byCode.get(wanted).meridianId || 'all');
        viewer3d.focusCode(wanted, { syncMeridian: false });
      } else {
        apply3dFilter(merSel3d ? merSel3d.value : 'all');
      }
    } else {
      if (loading3d) loading3d.hidden = false;
      // 先讓 3D 畫面與載入提示畫出來，再開始載入模型。
      win.requestAnimationFrame(() => { ensureViewer3d(); });
    }
  }

  /* ── #1863 經絡規則頁 ── */
  function enterRules() {
    countEl.textContent = '經絡規則';
    doc.title = '經絡規則｜經絡穴位';
    if (rScroll) rScroll.scrollTop = state.rulesTop || 0;
  }

  function leaveRules() {
    if (rScroll) state.rulesTop = rScroll.scrollTop;
    rView.hidden = true;
  }

  /** 點經絡名稱：在 3D 顯示那條經絡。 */
  function openMeridianList(id) {
    if (!find3dMeridian(id)) return;
    state.fromList = true;
    win.location.hash = '#/3d/m/' + encodeURIComponent(id);
  }

  /* ── 養生功法分頁：易筋經 → 五禽戲，同一頁由上往下長捲動 ── */
  let qgShown = false;
  let qgTop = 0;
  let qgLastHash = null;

  /** 把養生功法捲動區裡的某個元素平滑捲到頂端（留一點上緣空隙）。 */
  function scrollQigongTo(el) {
    if (!bScroll || !el) return;
    const top = el.getBoundingClientRect().top - bScroll.getBoundingClientRect().top + bScroll.scrollTop - 6;
    const target = Math.max(0, top);
    if (typeof bScroll.scrollTo === 'function') bScroll.scrollTo({ top: target, behavior: reduceMotion() ? 'auto' : 'smooth' });
    else bScroll.scrollTop = target;
  }

  function qigongSetEl(set) {
    return bScroll && QIGONG_TABS.includes(set) ? bScroll.querySelector('#qigong-' + set) : null;
  }

  function showQigongTab(tab, reenter) {
    countEl.textContent = '養生功法';
    doc.title = '養生功法｜經絡穴位';
    if (!bScroll) return;
    const hash = String(win.location.hash || '');
    const hashChanged = qgLastHash !== hash;
    qgLastHash = hash;
    if (isLegacyQigongHash(hash)) {
      // 舊功法網址：改寫成養生功法網址並回到頁首
      qgTop = 0;
      if (typeof bScroll.scrollTo === 'function') bScroll.scrollTo({ top: 0, behavior: 'auto' });
      bScroll.scrollTop = 0;
      win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/qigong');
      qgLastHash = '#/qigong';
    } else if (QIGONG_TABS.includes(tab)) {
      // 網址指定某一套功法：捲到該套功法的開頭
      if (reenter || hashChanged) scrollQigongTo(qigongSetEl(tab));
    } else if (reenter) {
      bScroll.scrollTop = qgTop;
    }
  }

  function enterBaduanjin(tab) {
    const reenter = !qgShown;
    qgShown = true;
    showQigongTab(tab, reenter);
  }

  /** 易筋經一覽／五禽戲一覽往下跳：捲到該勢／該式的說明卡片。 */
  function jumpToQigongForm(ref) {
    const m = /^(yjj|wq):([0-9]{1,2})$/.exec(String(ref || ''));
    if (!m || !bScroll) return;
    scrollQigongTo(bScroll.querySelector('[data-' + m[1] + '-form="' + m[2] + '"]'));
  }

  let qgYt = null;

  function leaveBaduanjin() {
    // 離開養生功法分頁：收合內嵌影片並移除 iframe，避免在背景繼續播放
    if (qgYt) qgYt.collapseAll();
    if (bScroll) qgTop = bScroll.scrollTop;
    qgShown = false;
    qgLastHash = null;
    bView.hidden = true;
  }

  /** 養生功法捲動區（鍵盤捲動用）。 */
  function activeQigongScroll() {
    return bScroll;
  }

  function route() {
    if (!state.data) return;
    applyLegacyTab();
    cancelPending3dFilter();
    const oldDemo = /^#\/3d\/(baduanjin|yijinjing|liuzijue|wuqinxi|zuoshi|seated-baduanjin|shierduanjin)(?:\/|$)/i.exec(String(win.location.hash || ''));
    if (oldDemo) {
      // 舊的養生功法 3D 示範網址改導回該套功法的子分頁（示範已改為 YouTube 連結）
      win.location.replace(win.location.pathname + win.location.search + '#/' + oldDemo[1].toLowerCase());
      return;
    }
    redirectLegacyPointHash();
    if (is3dHash(win.location.hash) && view3d) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      if (!rView.hidden) leaveRules();
      if (bView && !bView.hidden) leaveBaduanjin();
      listView.hidden = true;
      detailView.hidden = true;
      rView.hidden = true;
      view3d.hidden = false;
      setMode('3d');
      enter3d(parse3dCode(win.location.hash));
      return;
    }
    if (view3d && !view3d.hidden) view3d.hidden = true;
    const qgTab = qigongTabFromHash(win.location.hash);
    if (qgTab && bView) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      if (!rView.hidden) leaveRules();
      listView.hidden = true;
      detailView.hidden = true;
      rView.hidden = true;
      bView.hidden = false;
      setMode('qigong');
      enterBaduanjin(qgTab);
      return;
    }
    if (bView && !bView.hidden) leaveBaduanjin();
    if (isRulesHash(win.location.hash)) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      listView.hidden = true;
      detailView.hidden = true;
      rView.hidden = false;
      setMode('rules');
      enterRules();
      return;
    }
    if (!rView.hidden) leaveRules();
    // 預設畫面是 3D：沒有 hash、#/、舊清單 #/list、已移除的舊分頁 #/ziwu、#/nerves，
    // 以及不是穴位代碼的未知網址（例如已刪除的穴位），都直接開 3D。
    const h = parseHash(win.location.hash);
    if (h) {
      win.history.replaceState(null, '', win.location.pathname + win.location.search);
    }
    listView.hidden = true;
    detailView.hidden = true;
    rView.hidden = true;
    state.explicitView = false;
    if (view3d) {
      view3d.hidden = false;
      setMode('3d');
      enter3d(null);
    }
  }

  /** 詳細頁內換穴位：不新增瀏覽紀錄、不捲動、不重建畫面。 */
  function goTo(code) {
    if (!code || code === state.code) return;
    win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/' + encodeURIComponent(code));
    renderDetail(code);
  }

  function leaveDetail() {
    if (state.fromList && win.history.length > 1) {
      win.history.back();
    } else {
      win.history.replaceState(null, '', win.location.pathname + win.location.search);
      route();
    }
  }

  listEl.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-code]');
    if (!btn) return;
    state.fromList = true;
    showCursorOn(btn); // #1936 點選的穴位就是游標位置，回清單時停在同一穴
    win.location.hash = '#/3d/' + encodeURIComponent(btn.getAttribute('data-code'));
  });
  listEl.addEventListener('focusin', (e) => {
    const btn = e.target.closest && e.target.closest('.mer-row');
    if (btn) showCursorOn(btn);
  });
  listEl.addEventListener('mouseover', (e) => {
    const btn = e.target.closest && e.target.closest('.mer-row');
    if (!btn || !state.cursorOn) return;
    showCursorOn(btn);
    paintCursor(false);
  });
  chipsEl.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-key]');
    if (!btn) return;
    state.key = btn.getAttribute('data-key');
    renderChips();
    renderList();
    listScroll.scrollTop = 0;
  });
  doc.querySelectorAll('[data-mer-mode]').forEach((b) => b.addEventListener('click', () => {
    switchTab('3d');
  }));
  if (filterToggle) filterToggle.addEventListener('click', toggleFilterMode);
  let t = 0;
  searchEl.addEventListener('input', () => {
    win.clearTimeout(t);
    t = win.setTimeout(() => { state.query = searchEl.value; renderList(); }, 80);
  });
  searchEl.addEventListener('keydown', (e) => {
    if (e.key !== 'Enter' && e.key !== 'Escape' && e.key !== 'Esc') return;
    // #1936 Enter／Esc 離開搜尋框回到清單鍵盤操作；Esc 不清掉已輸入的關鍵字
    e.preventDefault();
    e.stopPropagation();
    win.clearTimeout(t);
    if (state.query !== searchEl.value) { state.query = searchEl.value; renderList(); }
    searchEl.blur();
  });
  clearEl.addEventListener('click', () => { searchEl.value = ''; state.query = ''; renderList(); searchEl.focus(); });
  // 搜尋框取得焦點時，底部按鍵提示改成搜尋模式；離開後還原
  searchEl.addEventListener('focus', () => shell.setAttribute('data-search', 'on'));
  searchEl.addEventListener('blur', () => shell.removeAttribute('data-search'));

  if (backListBtn) backListBtn.addEventListener('click', leaveDetail);
  if (jumpPrev) jumpPrev.addEventListener('click', () => stepJump(-1));
  if (jumpNext) jumpNext.addEventListener('click', () => stepJump(1));
  if (prevBtn) prevBtn.addEventListener('click', () => goTo(prevBtn.getAttribute('data-code')));
  if (nextBtn) nextBtn.addEventListener('click', () => goTo(nextBtn.getAttribute('data-code')));
  if (jumpSel) jumpSel.addEventListener('change', () => jumpTo(jumpSel.value));
  if (sibList) sibList.addEventListener('click', (e) => {
    const c = e.target.closest('[data-code]');
    if (c) goTo(c.getAttribute('data-code'));
  });
  if (svg) svg.addEventListener('click', (e) => {
    const c = e.target.closest('[data-code]');
    if (c) goTo(c.getAttribute('data-code'));
  });
  if (viewsEl) viewsEl.addEventListener('click', (e) => {
    const v = e.target.closest('[data-view]');
    if (!v) return;
    state.preferredView = v.getAttribute('data-view'); // 之後換穴位都盡量留在這個視角
    state.explicitView = true; // 部位模式下也能切到全身「正面／背面」
    renderDetail(state.code);
  });
  const syncRouteBtn = () => {
    routeBtn.classList.toggle('is-on', showFlow);
    routeBtn.setAttribute('aria-pressed', String(showFlow));
    routeBtn.textContent = '經絡流光 ' + (showFlow ? '開' : '關');
  };
  if (routeBtn) routeBtn.addEventListener('click', () => {
    showFlow = !showFlow;
    try { win.localStorage.setItem('meridian-route', showFlow ? 'on' : 'off'); } catch (e) { /* 略過 */ }
    syncRouteBtn();
    drawOverlay();
  });
  if (routeBtn) syncRouteBtn();
  const isTyping = (el) => {
    if (!el || !el.tagName) return false;
    const tag = String(el.tagName).toLowerCase();
    if (tag === 'input' || tag === 'textarea' || tag === 'select') return true;
    return !!el.isContentEditable;
  };
  const focusedControl = (target) => [target, doc.activeElement].some((el) => {
    if (!el || !el.tagName) return false;
    const tag = String(el.tagName).toLowerCase();
    return tag === 'button' || tag === 'a' || tag === 'summary' || tag === 'select' || isTyping(el);
  });
  const overlayOpen = () => !!doc.querySelector('dialog[open], [aria-modal="true"]:not([hidden])');
  doc.addEventListener('keydown', (e) => {
    if (e.defaultPrevented) return;
    if (e.altKey || e.ctrlKey || e.metaKey) return;
    if (view3d && !view3d.hidden) {
      // 從下拉選單選完經脈後焦點會留在選單上；此選單的方向鍵仍用於操作 3D，
      // 搜尋框等其他輸入欄位與下拉選單則維持原本的輸入操作。
      const onMerSel3d = (!!merSel3d && e.target === merSel3d) || (!!e.target && typeof e.target.hasAttribute === 'function' && e.target.hasAttribute('data-mer-3d-picker-trigger'));
      if (!onMerSel3d && isTyping(e.target)) return;
      if (e.isComposing) return;
      if (e.key === 'Escape' || e.key === 'Esc') {
        e.preventDefault();
        escape3d();
        return;
      }
      const up3d = e.key === 'ArrowUp' || e.key === 'Up';
      const down3d = e.key === 'ArrowDown' || e.key === 'Down';
      const inSearch3d = !!(e.target && e.target.closest && e.target.closest('[data-mer-3d-search-box]'));
      if ((up3d || down3d) && !e.shiftKey && !inSearch3d && !overlayOpen() && merSel3d) {
        e.preventDefault();
        cycle3dMeridian(down3d ? 1 : -1);
        return;
      }
      if (onMerSel3d && (e.key === 'ArrowLeft' || e.key === 'ArrowRight') && !e.shiftKey) {
        // 不讓瀏覽器把經脈選單改成上一項／下一項
        e.preventDefault();
      }
      if ((e.key === 'ArrowLeft' || e.key === 'ArrowRight') && !e.shiftKey && active3dCode && card3d && !card3d.hidden) {
        e.preventDefault();
        step3dPoint(e.key === 'ArrowLeft' ? -1 : 1);
      }
      return;
    }
    if (detailView.hidden) {
      const onRules = !!(rView && !rView.hidden);
      const onBdj = !!(bView && !bView.hidden);
      const onDoc = onRules || onBdj;
      const docScroll = onBdj ? activeQigongScroll() : rScroll;
      const onList = !onDoc && !!listView && !listView.hidden;
      if (isTyping(e.target) || isTyping(doc.activeElement) || overlayOpen()) return;
      const k = e.key;
      if (onDoc && docScroll) {
        const rScroll = docScroll;
        const page = Math.max(40, Math.round(rScroll.clientHeight * 0.9));
        const behavior = reduceMotion() ? 'auto' : 'smooth';
        let handled = true;
        if (k === 'ArrowDown' || k === 'Down') rScroll.scrollBy({ top: 48, behavior });
        else if (k === 'ArrowUp' || k === 'Up') rScroll.scrollBy({ top: -48, behavior });
        else if (k === 'PageDown' || ((k === ' ' || k === 'Spacebar' || k === 'Space') && !e.shiftKey)) {
          if ((k === ' ' || k === 'Spacebar' || k === 'Space') && focusedControl(e.target)) return;
          rScroll.scrollBy({ top: page, behavior });
        } else if (k === 'PageUp' || ((k === ' ' || k === 'Spacebar' || k === 'Space') && e.shiftKey)) {
          rScroll.scrollBy({ top: -page, behavior });
        } else if (k === 'Home') rScroll.scrollTop = 0;
        else if (k === 'End') rScroll.scrollTop = rScroll.scrollHeight;
        else handled = false;
        if (handled) { e.preventDefault(); return; }
      }
      if (TAB_KEYS[k] && !e.shiftKey && (onList || onDoc)) {
        e.preventDefault();
        switchTab(TAB_KEYS[k]);
        return;
      }
      if (!onList) return;
      if (k === 'ArrowDown' || k === 'Down') { e.preventDefault(); moveCursor(1); return; }
      if (k === 'ArrowUp' || k === 'Up') { e.preventDefault(); moveCursor(-1); return; }
      if (k === 'ArrowRight' || k === 'Right') { e.preventDefault(); openCursor(); return; }
      if (k === 'Enter') {
        const tag = e.target && e.target.tagName ? String(e.target.tagName).toLowerCase() : '';
        if (tag === 'a' || tag === 'summary') return;
        if (tag === 'button' && !(e.target.classList && e.target.classList.contains('mer-row'))) return;
        e.preventDefault();
        openCursor();
        return;
      }
      if (k === '[' || k === ']') { e.preventDefault(); cycleChip(k === ']' ? 1 : -1); return; }
      if ((k === 'm' || k === 'M') && !e.shiftKey) { e.preventDefault(); toggleFilterMode(); return; }
      if (k === '/') { e.preventDefault(); searchEl.focus(); return; }
    }
    if (isTyping(e.target)) return;
    if (e.key === 'ArrowRight') goTo(nextBtn.getAttribute('data-code'));
    else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));
    else if (e.key === 'Escape' || e.key === 'Esc') leaveDetail();
    else if (e.key === '[' || e.key === ']') { e.preventDefault(); stepJump(e.key === ']' ? 1 : -1); }
    else if (e.key === 'v' || e.key === 'V') { e.preventDefault(); cycleDetailView(); }
    else if ((e.key === 'f' || e.key === 'F') && routeBtn && !routeBtn.hidden) { e.preventDefault(); routeBtn.click(); }
  });

  /** 穴位詳情按 V：輪流切換目前可選的人體圖視角。 */
  function cycleDetailView() {
    const btns = Array.from(viewsEl.querySelectorAll('[data-view]'));
    if (btns.length < 2) return;
    const i = btns.findIndex((b) => b.classList.contains('is-on'));
    btns[(i + 1) % btns.length].click();
  }
  const bdjOpen = $('[data-mer-qigong-open]');
  if (bdjOpen) bdjOpen.addEventListener('click', () => {
    // 點上方「養生功法」
    if (bView && !bView.hidden) return;
    win.location.hash = '#/qigong';
  });
  if (bView) qgYt = bindQigongYoutube(doc, win);

  if (bView) bView.addEventListener('click', (e) => {
    const setJump = e.target.closest && e.target.closest('[data-qg-jump-set]');
    if (setJump) {
      scrollQigongTo(qigongSetEl(setJump.getAttribute('data-qg-jump-set')));
      return;
    }
    const formJump = e.target.closest && e.target.closest('[data-qg-jump]');
    if (formJump) {
      jumpToQigongForm(formJump.getAttribute('data-qg-jump'));
      return;
    }
    const a = e.target.closest && e.target.closest('[data-qg-meridian]');
    // 從養生功法點關聯經絡進 3D：記下可以回到原頁，「◀ 回清單」與 Esc 會回到原本子分頁的捲動位置
    if (a) state.fromList = true;
  });
  const rulesOpen = $('[data-mer-rules-open]');
  if (rulesOpen) rulesOpen.addEventListener('click', () => {
    state.rulesFromList = true;
    win.location.hash = '#/rules';
  });
  if (btn3dOpen) btn3dOpen.addEventListener('click', () => {
    // 上方「3D」分頁：從經絡規則／養生功法切回 3D
    if (view3d && !view3d.hidden) return;
    state.fromList = false;
    if (is3dHash(win.location.hash)) route();
    else win.location.hash = '#/3d';
  });
  if (retryBtn3d) retryBtn3d.addEventListener('click', () => win.location.reload());
  if (hairBtn3d) hairBtn3d.addEventListener('click', () => {
    hairOn3d = !hairOn3d;
    hairBtn3d.classList.toggle('is-on', hairOn3d);
    hairBtn3d.setAttribute('aria-pressed', String(hairOn3d));
    hairBtn3d.textContent = hairOn3d ? '頭髮 開' : '頭髮 關';
    if (viewer3d && viewer3d.isReady()) viewer3d.setHairVisible(hairOn3d);
  });
  mountMeridianPicker(doc, win, merSel3d, view3d, () => state.data);
  if (merSel3d) merSel3d.addEventListener('change', () => {
    const val = merSel3d.value;
    update3dVesselIntro(val);
    const first = first3dMeridianPoint(val);
    // 立刻更新資訊卡與網址；模型尚未載入時，onReady 會依此定位。
    if (first) {
      win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d/m/' + encodeURIComponent(val));
      show3dCard(first);
    } else {
      // 改看全部或依部位時，不要留下會在重新整理時還原經絡的網址。
      const reg = get3dRegion(val);
      if (reg && active3dCode && !(reg.codes || []).includes(active3dCode)) {
        show3dCard(null);
      }
      if (parse3dMeridian(win.location.hash)) {
        const hash = !reg && active3dCode ? '#/3d/' + encodeURIComponent(active3dCode) : '#/3d';
        win.history.replaceState(null, '', win.location.pathname + win.location.search + hash);
      }
    }
    request3dFilter(val);
  });

  /** ↑／↓：依下拉選單順序切換上一條／下一條經脈（含全部經絡、奇經、經外奇穴；不含依部位），到底後循環。 */
  function cycle3dMeridian(dir) {
    if (!merSel3d) return;
    const opts = Array.from(merSel3d.options);
    const n = opts.length;
    let i = merSel3d.selectedIndex;
    if (i < 0) i = dir > 0 ? -1 : 0;
    for (let step = 1; step <= n; step++) {
      const idx = (((i + dir * step) % n) + n) % n;
      const o = opts[idx];
      if (o.disabled || String(o.value).startsWith('region:')) continue;
      if (idx === merSel3d.selectedIndex) return;
      merSel3d.value = o.value;
      // 與手動從下拉選單選擇走同一條流程
      merSel3d.dispatchEvent(new win.Event('change', { bubbles: true }));
      return;
    }
  }

  /* ── 選經絡時避免卡住畫面：若裸身表面加速結構還沒在背景建好，
     先讓下拉選單收起、顯示「繪製經絡中…」，再分段建置，完成後才畫經絡線。
     連續快速切換時只保留最後一次選擇。 ── */
  const drawing3d = $('[data-mer-3d-drawing]');
  let filterSeq3d = 0;
  let pending3dFilter = false;
  let cancelled3dFilter = false;
  function setDrawing3d(on) {
    if (drawing3d) drawing3d.hidden = !on;
  }
  function cancelPending3dFilter() {
    // route 只會在資料載入後執行，此時下方宣告已完成初始化
    if (!pending3dFilter) return;
    pending3dFilter = false;
    cancelled3dFilter = true;
    filterSeq3d++;
    setDrawing3d(false);
  }
  function applyCancelled3dFilter() {
    if (!cancelled3dFilter) return;
    cancelled3dFilter = false;
    if (merSel3d) apply3dFilter(merSel3d.value, { moveCamera: false });
  }
  function request3dFilter(val) {
    pending3dFilter = true;
    cancelled3dFilter = false;
    const seq = ++filterSeq3d;
    const ready = viewer3d && viewer3d.isReady();
    const isRegion = typeof val === 'string' && val.startsWith('region:');
    const needsWait = ready && !isRegion && typeof viewer3d.meridianBuildNeedsAccel === 'function'
      && viewer3d.meridianBuildNeedsAccel(val || 'all');
    if (!needsWait) {
      setDrawing3d(false);
      win.requestAnimationFrame(() => {
        if (seq !== filterSeq3d) return;
        apply3dFilterLater(val);
      });
      return;
    }
    setDrawing3d(true);
    const step = () => {
      if (seq !== filterSeq3d) return;
      let done = true;
      try { done = viewer3d.stepSurfaceAccel(8); } catch (e) { done = true; }
      if (!done) {
        win.setTimeout(step, 0);
        return;
      }
      if (seq !== filterSeq3d) return;
      apply3dFilterLater(val);
      setDrawing3d(false);
    };
    // 先讓一幀畫面更新（下拉選單收合、提示出現），再開始分段建置
    win.requestAnimationFrame(() => win.requestAnimationFrame(() => {
      if (seq === filterSeq3d) step();
    }));
  }
  function apply3dFilterLater(val) {
    pending3dFilter = false;
    cancelled3dFilter = false;
    if (first3dMeridianPoint(val)) {
      focusFirst3dMeridianPoint(val);
      return;
    }
    const reg = get3dRegion(val);
    if (reg && active3dCode && !(reg.codes || []).includes(active3dCode)) {
      show3dCard(null);
      if (viewer3d && viewer3d.isReady()) viewer3d.focusCode(null, { moveCamera: false });
      win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d');
    }
    apply3dFilter(val);
  }
  if (view3d) view3d.addEventListener('click', (e) => {
    const pBtn = e.target.closest('[data-mer-3d-preset]');
    if (pBtn && viewer3d && viewer3d.isReady()) {
      viewer3d.setPreset(pBtn.getAttribute('data-mer-3d-preset'));
      for (const b of viewPanel3d ? viewPanel3d.querySelectorAll('[data-mer-3d-preset]') : []) b.classList.toggle('is-on', b === pBtn);
      // 面板保持開啟，讓使用者可以連續切換視角。
      return;
    }
    const tabBtn = e.target.closest('[data-mer-3d-cloth-tab]');
    if (tabBtn) {
      setClothTab3d(tabBtn.getAttribute('data-mer-3d-cloth-tab'));
      return;
    }
    const oBtn = e.target.closest('[data-mer-3d-op-preset]');
    if (oBtn) {
      if (occupationOf(activeOutfit3d).opaque || oBtn.disabled) return;
      const v = Number(oBtn.getAttribute('data-mer-3d-op-preset'));
      updateOpacityUI(v);
      if (viewer3d && viewer3d.isReady()) viewer3d.setCoverupOpacity(v / 100);
      return;
    }
    const fitBtn = e.target.closest('[data-mer-3d-outfit]');
    if (fitBtn) {
      const id = normalizeOccupation(fitBtn.getAttribute('data-mer-3d-outfit'));
      updateOutfitUI(id);
      saveOutfitStyle3d(OUTFIT_ID_KEY_3D, id);
      outfitStyle3d.coverupColor = normalizeOccupationColor(id, outfitStyle3d.coverupColor);
      saveOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.coverupColor, outfitStyle3d.coverupColor);
      if (viewer3d && viewer3d.isReady() && typeof viewer3d.setOutfit === 'function') {
        viewer3d.setOutfit(id);
      } else if (opSlider3d && Number(opSlider3d.value) <= 0) {
        updateOpacityUI(100);
      }
      return;
    }
    const ccBtn = e.target.closest('[data-mer-3d-cover-color]');
    if (ccBtn) {
      outfitStyle3d.coverupColor = ccBtn.getAttribute('data-mer-3d-cover-color');
      updateSwatchUI3d('data-mer-3d-cover-color', 'data-mer-3d-cover-color-name', outfitStyle3d.coverupColor);
      saveOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.coverupColor, outfitStyle3d.coverupColor);
      if (viewer3d && viewer3d.isReady() && typeof viewer3d.setCoverupColor === 'function') viewer3d.setCoverupColor(outfitStyle3d.coverupColor);
      return;
    }
    const ucBtn = e.target.closest('[data-mer-3d-uw-color]');
    if (ucBtn) {
      outfitStyle3d.underwearColor = ucBtn.getAttribute('data-mer-3d-uw-color');
      updateSwatchUI3d('data-mer-3d-uw-color', 'data-mer-3d-uw-color-name', outfitStyle3d.underwearColor);
      saveOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.underwearColor, outfitStyle3d.underwearColor);
      if (viewer3d && viewer3d.isReady() && typeof viewer3d.setUnderwearColor === 'function') viewer3d.setUnderwearColor(outfitStyle3d.underwearColor);
      return;
    }
    const usBtn = e.target.closest('[data-mer-3d-uw-style]');
    if (usBtn) {
      outfitStyle3d.underwearStyle = usBtn.getAttribute('data-mer-3d-uw-style');
      updateUwStyleUI3d(outfitStyle3d.underwearStyle);
      saveOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.underwearStyle, outfitStyle3d.underwearStyle);
      if (viewer3d && viewer3d.isReady() && typeof viewer3d.setUnderwearStyle === 'function') viewer3d.setUnderwearStyle(outfitStyle3d.underwearStyle);
      return;
    }
    const ufBtn = e.target.closest('[data-mer-3d-uw-fabric]');
    if (ufBtn) {
      outfitStyle3d.underwearFabric = ufBtn.getAttribute('data-mer-3d-uw-fabric');
      updateFabricUI3d(outfitStyle3d.underwearFabric);
      saveOutfitStyle3d(OUTFIT_STYLE_KEYS_3D.underwearFabric, outfitStyle3d.underwearFabric);
      if (viewer3d && viewer3d.isReady() && typeof viewer3d.setUnderwearFabric === 'function') viewer3d.setUnderwearFabric(outfitStyle3d.underwearFabric);
      return;
    }
    const ppBtn = e.target.closest('[data-mer-3d-pose-preset]');
    if (ppBtn) {
      const pid = ppBtn.getAttribute('data-mer-3d-pose-preset');
      const preset = POSE_PRESETS_3D[pid] || POSE_PRESETS_3D.neutral;
      updatePoseUI(preset);
      if (viewer3d && viewer3d.isReady() && typeof viewer3d.setPosePreset === 'function') {
        viewer3d.setPosePreset(pid);
      }
    }
  });
  if (poseToggleBtn3d) poseToggleBtn3d.addEventListener('click', () => {
    setPosePanelOpen(!!(posePanel3d && posePanel3d.hidden));
  });
  if (outfitToggleBtn3d) outfitToggleBtn3d.addEventListener('click', () => {
    const open = !!(outfitPanel3d && outfitPanel3d.hidden);
    if (open) setPosePanelOpen(false);
    setOutfitPanelOpen(open);
  });
  if (outfitCloseBtn3d) outfitCloseBtn3d.addEventListener('click', () => setOutfitPanelOpen(false));
  if (poseCloseBtn3d) poseCloseBtn3d.addEventListener('click', () => setPosePanelOpen(false));
  if (layersToggleBtn3d) layersToggleBtn3d.addEventListener('click', () => {
    setLayersPanelOpen(!!(layersPanel3d && layersPanel3d.hidden));
  });
  if (layersCloseBtn3d) layersCloseBtn3d.addEventListener('click', () => setLayersPanelOpen(false));
  if (viewToggleBtn3d) viewToggleBtn3d.addEventListener('click', () => {
    setViewPanelOpen(!!(viewPanel3d && viewPanel3d.hidden));
  });
  if (viewCloseBtn3d) viewCloseBtn3d.addEventListener('click', () => setViewPanelOpen(false));
  // 操作姿勢或服裝面板的拉桿後，焦點會留在輸入控制項上；此時 Esc 仍可收合面板。
  doc.addEventListener('keydown', (e) => {
    if (e.defaultPrevented || e.altKey || e.ctrlKey || e.metaKey || e.isComposing) return;
    if (e.key !== 'Escape' && e.key !== 'Esc') return;
    if (!view3d || view3d.hidden || !isTyping(e.target)) return;
    if ([viewPanel3d, layersPanel3d, posePanel3d, outfitPanel3d].some((panel) => panel && !panel.hidden && panel.contains(e.target))) {
      e.preventDefault();
      escape3d();
    }
  });
  if (search3dToggle) search3dToggle.addEventListener('click', () => {
    const open = !!(search3dBox && search3dBox.hidden);
    set3dSearchOpen(open);
    if (open && search3dEl) search3dEl.focus();
  });
  if (search3dCloseBtn) search3dCloseBtn.addEventListener('click', () => {
    set3dSearchOpen(false);
    if (search3dToggle) search3dToggle.focus();
  });
  for (const b of skinModeBtns3d) {
    b.addEventListener('click', () => {
      const mode = b.getAttribute('data-mer-3d-skin-mode');
      applyAnatomyPatch3d({ skin: mode });
    });
  }
  for (const b of anatomyBtns3d) {
    b.addEventListener('click', () => {
      const kind = b.getAttribute('data-mer-3d-anatomy');
      const nextOn = !anatomyState3d[kind];
      const label = nextOn ? (kind === 'muscles' ? '肌肉載入中…' : (kind === 'skeleton' ? '骨骼載入中…' : '臟腑載入中…')) : '';
      applyAnatomyPatch3d({ [kind]: nextOn }, label);
    });
  }
  for (const sl of poseSliders3d) {
    sl.addEventListener('input', () => {
      const k = sl.getAttribute('data-mer-3d-pose-slider');
      poseState3d = Object.assign({}, poseState3d, { [k]: Number(sl.value) });
      updatePoseUI(poseState3d);
      if (viewer3d && viewer3d.isReady() && typeof viewer3d.setPose === 'function') {
        viewer3d.setPose(poseState3d);
      }
    });
  }
  if (opSlider3d) opSlider3d.addEventListener('input', () => {
    if (occupationOf(activeOutfit3d).opaque) {
      opSlider3d.value = '100';
      updateOpacityUI(100);
      if (viewer3d && viewer3d.isReady()) viewer3d.setCoverupOpacity(1);
      return;
    }
    const v = Number(opSlider3d.value);
    updateOpacityUI(v);
    if (viewer3d && viewer3d.isReady()) viewer3d.setCoverupOpacity(v / 100);
  });
  if (cardClose3d) cardClose3d.addEventListener('click', () => {
    cancelPending3dFilter();
    applyCancelled3dFilter();
    show3dCard(null);
    if (viewer3d && viewer3d.isReady()) viewer3d.focusCode(null, { moveCamera: false });
    win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d');
  });
  if (cardPrev3d) cardPrev3d.addEventListener('click', () => step3dPoint(-1));
  if (cardNext3d) cardNext3d.addEventListener('click', () => step3dPoint(1));
  if (rView) rView.addEventListener('click', (e) => {
    const b = e.target.closest('[data-mer-link]');
    if (b) openMeridianList(b.getAttribute('data-mer-link'));
  });


  /* ── 3D 搜尋：穴名、代碼、症狀（主治）、定位 ── */
  function close3dSearch(clear) {
    if (clear && search3dEl) search3dEl.value = '';
    if (search3dResults) {
      search3dResults.hidden = true;
      search3dResults.innerHTML = '';
    }
    if (search3dEl) search3dEl.setAttribute('aria-expanded', 'false');
    if (search3dClear && search3dEl) search3dClear.hidden = !search3dEl.value;
  }

  function render3dSearch() {
    if (!search3dEl || !search3dResults || !state.data) return;
    const q = search3dEl.value;
    if (search3dClear) search3dClear.hidden = !q;
    if (!queryTermsSafe(q).length) {
      close3dSearch(false);
      return;
    }
    const hits = search3dPoints(state.data.points, q, 30);
    if (!hits.length) {
      search3dResults.innerHTML = '<li class="mer-3d-search-empty">找不到符合的穴位，換個關鍵字試試。</li>';
    } else {
      search3dResults.innerHTML = hits.map((p) => '<li role="option"><button type="button" class="mer-3d-search-item" data-mer-3d-search-code="' + esc(p.code) + '">'
        + '<span class="mer-3d-search-code">' + esc(p.code) + '</span>'
        + '<span class="mer-3d-search-name">' + esc(p.name) + '</span>'
        + '<span class="mer-3d-search-mer">' + esc(p.meridianShort || p.meridian || '') + '</span>'
        + '<span class="mer-3d-search-fx">' + esc(p.fxLine || p.fx || '') + '</span>'
        + '</button></li>').join('');
    }
    search3dResults.hidden = false;
    search3dResults.scrollTop = 0;
    search3dEl.setAttribute('aria-expanded', 'true');
  }

  function queryTermsSafe(q) {
    return String(q || '').trim().split(/\s+/).map(normalize).filter(Boolean);
  }

  /** 從搜尋結果選穴位：收合結果、選取該穴、打開資訊卡，鏡頭平滑飛過去。 */
  function pick3dSearchResult(code) {
    const p = state.byCode.get(code);
    if (!p) return;
    cancelPending3dFilter();
    close3dSearch(true);
    if (search3dEl) search3dEl.blur();
    set3dSearchOpen(false);
    if (view3d && view3d.hidden) return;
    if (merSel3d) merSel3d.value = p.meridianId || 'all';
    update3dVesselIntro(p.meridianId || 'all');
    show3dCard(code);
    win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/3d/' + encodeURIComponent(code));
    if (viewer3d && viewer3d.isReady()) {
      viewer3d.setMeridian(p.meridianId || 'all');
      viewer3d.focusCode(code, { syncMeridian: false });
    } else {
      active3dCode = code;
    }
  }

  if (search3dEl) {
    let st = 0;
    search3dEl.addEventListener('input', () => {
      win.clearTimeout(st);
      st = win.setTimeout(render3dSearch, 60);
    });
    search3dEl.addEventListener('focus', () => { if (search3dEl.value.trim()) render3dSearch(); });
    search3dEl.addEventListener('keydown', (e) => {
      if (e.key === 'Escape' || e.key === 'Esc') {
        e.preventDefault();
        e.stopPropagation();
        close3dSearch(true);
        search3dEl.blur();
        set3dSearchOpen(false);
        if (search3dToggle) search3dToggle.focus();
      } else if (e.key === 'Enter') {
        e.preventDefault();
        const first = search3dResults && search3dResults.querySelector('[data-mer-3d-search-code]');
        if (first) pick3dSearchResult(first.getAttribute('data-mer-3d-search-code'));
      } else if (e.key === 'ArrowDown' && search3dResults && !search3dResults.hidden) {
        const first = search3dResults.querySelector('[data-mer-3d-search-code]');
        if (first) { e.preventDefault(); first.focus(); }
      }
    });
  }
  if (search3dClear) search3dClear.addEventListener('click', () => {
    close3dSearch(true);
    if (search3dEl) search3dEl.focus();
  });
  if (search3dResults) {
    search3dResults.addEventListener('click', (e) => {
      const b = e.target.closest && e.target.closest('[data-mer-3d-search-code]');
      if (b) pick3dSearchResult(b.getAttribute('data-mer-3d-search-code'));
    });
    // 結果裡按上下鍵移動、Esc 收合
    search3dResults.addEventListener('keydown', (e) => {
      const items = Array.from(search3dResults.querySelectorAll('[data-mer-3d-search-code]'));
      const i = items.indexOf(doc.activeElement);
      if (e.key === 'ArrowDown' && i >= 0 && i < items.length - 1) { e.preventDefault(); items[i + 1].focus(); }
      else if (e.key === 'ArrowUp' && i > 0) { e.preventDefault(); items[i - 1].focus(); }
      else if (e.key === 'ArrowUp' && i === 0 && search3dEl) { e.preventDefault(); search3dEl.focus(); }
      else if (e.key === 'Escape' || e.key === 'Esc') {
        e.preventDefault();
        e.stopPropagation();
        close3dSearch(true);
        if (search3dEl) search3dEl.focus();
      }
    });
  }
  doc.addEventListener('pointerdown', (e) => {
    const box = search3dBox;
    const inToggle = !!(search3dToggle && e.target instanceof Node && search3dToggle.contains(e.target));
    if (box && !box.hidden && !box.contains(e.target) && !inToggle) {
      set3dSearchOpen(false); // 點搜尋浮層以外的地方就收合
      return;
    }
    if (!search3dResults || search3dResults.hidden) return;
    if (box && !box.contains(e.target)) close3dSearch(false);
  });

  /* ── 回到頂部：經絡規則／養生功法往下捲超過 240px 才顯示 ── */
  function activeScrollEl() {
    if (view3d && !view3d.hidden) return null;
    if (rView && !rView.hidden) return rScroll;
    if (bView && !bView.hidden) return activeQigongScroll();
    return null;
  }
  function syncToTop() {
    if (!toTopBtn) return;
    const el = activeScrollEl();
    toTopBtn.hidden = !(el && el.scrollTop > 240);
  }
  doc.addEventListener('scroll', (e) => {
    if (e.target && e.target.classList && (e.target.classList.contains('mer-r-scroll') || e.target.classList.contains('mer-list-scroll'))) syncToTop();
  }, true);
  if (toTopBtn) toTopBtn.addEventListener('click', () => {
    const el = activeScrollEl();
    if (!el) return;
    if (typeof el.scrollTo === 'function') el.scrollTo({ top: 0, behavior: reduceMotion() ? 'auto' : 'smooth' });
    else el.scrollTop = 0;
  });

  win.addEventListener('hashchange', route);
  const relayout = () => {
    if (!detailView.hidden) layoutFigure();
  };
  if (typeof win.ResizeObserver === 'function') {
    const ro = new win.ResizeObserver(relayout);
    if (stage) ro.observe(stage);
  } else win.addEventListener('resize', relayout);

  let deferred = null;
  win.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); deferred = e; installEl.hidden = false; });
  installEl.addEventListener('click', async () => {
    if (!deferred) return;
    deferred.prompt();
    try { await deferred.userChoice; } catch (err) { /* 使用者取消 */ }
    deferred = null;
    installEl.hidden = true;
  });
  win.addEventListener('appinstalled', () => { installEl.hidden = true; });

  const setOffline = () => {
    offlineEl.textContent = win.navigator.onLine === false ? '● 離線中（使用已存資料）' : '';
    offlineEl.classList.toggle('is-off', win.navigator.onLine === false);
  };
  win.addEventListener('online', setOffline);
  win.addEventListener('offline', setOffline);
  setOffline();

  if ('serviceWorker' in win.navigator) {
    win.navigator.serviceWorker.register('/meridian-sw.js', { scope: '/meridian' }).then(() => {
      if (win.navigator.onLine !== false) offlineEl.textContent = '● 已可離線使用';
    }).catch(() => { /* 不支援或被擋就當一般網頁用 */ });
  }

  win.fetch(DATA_URL).then((r) => {
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return r.json();
  }).then((data) => {
    for (const p of data.points || []) {
      p._hay = pointHaystack(p);
      state.byCode.set(p.code, p);
    }
    state.data = data;
    loadingEl.hidden = true;
    renderChips();
    renderList();
    route();
  }).catch(() => {
    loadingEl.textContent = '穴位資料載入失敗，請確認網路後重新整理。';
    loadingEl.classList.add('is-error');
  });
}

if (typeof document !== 'undefined' && typeof window !== 'undefined' && document.querySelector('[data-mer-list]')) {
  mount(document, window);
}


function showStaleReloadButton() {
  if (document.getElementById('mer-stale-reload')) return;
  const b = document.createElement('button');
  b.id = 'mer-stale-reload';
  b.type = 'button';
  b.textContent = '重新整理';
  b.style.cssText = 'position:fixed;left:50%;bottom:18%;transform:translateX(-50%);z-index:80;min-height:44px;padding:0 1.1rem;border-radius:8px;border:1px solid #7fd;background:#123;color:#fff;font-size:1rem;';
  b.addEventListener('click', () => location.reload());
  document.body.appendChild(b);
}
