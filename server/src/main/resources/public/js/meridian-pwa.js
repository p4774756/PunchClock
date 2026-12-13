/**
 * #1811 經絡穴位手機版（PWA）。資料直接讀 /meridian-data/acupoints.json，
 * #1839 起資料與人體圖由 server 單獨維護（public/meridian-data），桌面穴位外掛已移除。
 * 清單：搜尋（穴名／代碼／注音／經絡／主治／定位）＋依經絡或部位篩選；
 * 詳細：網址 #/代碼，含定位、主治、人體圖標點、同經穴位、上一個／下一個。
 */

export const DATA_URL = '/meridian-data/acupoints.json';
export const FIGURE_BASE = '/meridian-data/';

/** 搜尋用的比對字串：去空白、轉小寫、注音去聲調。 */
export function normalize(s) {
  return String(s == null ? '' : s)
    .toLowerCase()
    .replace(/[ˊˇˋ˙]/g, '')
    .replace(/[\s　、，,。．·:：;；()（）]+/g, '');
}

export function pointHaystack(p) {
  return normalize([p.code, p.name, p.zhuyin, p.meridian, p.meridianShort, p.loc, p.fx, p.handout].join('|'));
}

/** 關鍵字可用空白隔開多個，全部都要命中（AND）。 */
export function matchesQuery(p, query) {
  const terms = String(query || '').trim().split(/\s+/).map(normalize).filter(Boolean);
  if (!terms.length) return true;
  const hay = p._hay || pointHaystack(p);
  return terms.every((t) => hay.indexOf(t) !== -1);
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
  return pts;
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
export function buildRoute(data, meridianId, viewId) {
  const mer = (data.meridians || []).find((m) => m.id === meridianId);
  const out = { chains: [], paths: [], sides: [], dots: [] };
  if (!mer) return out;
  const byCode = new Map((data.points || []).map((p) => [p.code, p]));
  const hint = routeHint(data, viewId, meridianId);
  const seqs = [];
  const seenDots = new Set();
  for (const codes of meridianSequences(mer)) {
    const seq = [];
    for (const code of codes) {
      const p = byCode.get(code);
      if (!p) continue;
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
  const add = (chain, side) => {
    const r = applyHints(chain, hint, side);
    out.chains.push(...r.chains);
    out.paths.push(...r.paths);
    for (let i = 0; i < r.chains.length; i++) out.sides.push(bilateral ? side : '');
  };
  for (const seq of seqs) {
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
 * 換穴位時要看哪張圖：使用者偏好的視角有標點就留在原視角；
 * 其次（#1837 依部位時）用這個部位預設特寫組裡、這個穴位有標點的第一張；都沒有才用這個穴位的第一張。
 * #1839 依部位時特寫優先：偏好視角只有在它本身就是這個部位的特寫之一時才沿用，否則一律先開特寫。
 */
export function pickView(groups, preferred, preferViews) {
  if (!groups || !groups.length) return null;
  const has = (v) => groups.find((g) => g.view === v);
  if (preferViews && preferViews.length) {
    const close = groups.filter((g) => preferViews.indexOf(g.view) !== -1);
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

/* ───────────── 以下是畫面（瀏覽器才跑） ───────────── */

function mount(doc, win) {
  const $ = (sel) => doc.querySelector(sel);
  const shell = $('[data-mer-shell]');
  const listView = $('[data-mer-list-view]');
  const detailView = $('[data-mer-detail-view]');
  const listScroll = $('[data-mer-list-scroll]');
  const listEl = $('[data-mer-list]');
  const emptyEl = $('[data-mer-empty]');
  const loadingEl = $('[data-mer-loading]');
  const countEl = $('[data-mer-count]');
  const searchEl = $('[data-mer-search]');
  const clearEl = $('[data-mer-clear]');
  const chipsEl = $('[data-mer-chips]');
  const offlineEl = $('[data-mer-offline]');
  const installEl = $('[data-mer-install]');
  const posEl = $('[data-mer-pos]');
  const viewsEl = $('[data-mer-views]');
  const routeBtn = $('[data-mer-route]');
  const stage = $('[data-mer-stage]');
  const fig = $('[data-mer-fig]');
  const img = $('[data-mer-img]');
  const svg = $('[data-mer-svg]');
  const jumpSel = $('[data-mer-jump]');
  const sibTitle = $('[data-mer-sib-title]');
  const sibList = $('[data-mer-sib-list]');
  const prevBtn = $('[data-mer-prev]');
  const nextBtn = $('[data-mer-next]');
  const field = (n) => doc.querySelector('[data-d="' + n + '"]');

  // 經絡線與穴位點常駐；這個開關只控制沿經絡流動的光點（舊的 meridian-route 設定沿用）
  let showFlow = true;
  try { showFlow = win.localStorage.getItem('meridian-route') !== 'off'; } catch (e) { /* 無痕模式 */ }

  const state = {
    data: null, mode: 'meridian', key: '', query: '', shown: [], byCode: new Map(),
    preferredView: null, // 使用者最後點選的人體圖視角；換穴位時盡量留在這個視角
    code: null, view: null, fromList: false, listTop: 0, chipsMer: null, // chipsMer：目前左欄快捷清單的群組 key
    dims: new Map(), swapToken: 0, figW: 540, figH: 960
  };

  const viewInfo = (id) => (state.data.views || []).find((v) => v.id === id);

  /* ── 清單 ── */
  function renderChips() {
    const d = state.data;
    const items = state.mode === 'region'
      ? (d.regions || []).map((r) => ({ id: r.id, label: r.name }))
      : (d.meridians || []).map((m) => ({ id: m.id, label: m.name }));
    const all = [{ id: '', label: '全部' }].concat(items);
    chipsEl.innerHTML = all.map((c) => '<button type="button" class="mer-chip' + (c.id === state.key ? ' is-on' : '')
      + '" data-key="' + esc(c.id) + '" aria-pressed="' + (c.id === state.key) + '">' + esc(c.label) + '</button>').join('');
    doc.querySelectorAll('[data-mer-mode]').forEach((b) => {
      const on = b.getAttribute('data-mer-mode') === state.mode;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-selected', String(on));
    });
  }

  function renderList() {
    const pts = filterPoints(state.data, state);
    state.shown = pts;
    listEl.innerHTML = pts.map((p) => '<li><button type="button" class="mer-row" data-code="' + esc(p.code) + '">'
      + '<span class="mer-row-l1"><span class="mer-code">' + esc(p.code) + '</span>'
      + '<span class="mer-name">' + esc(p.name) + '</span>'
      + '<span class="mer-zhuyin">' + esc(p.zhuyin) + '</span>'
      + '<span class="mer-row-mer">' + esc(p.meridianShort) + '</span></span>'
      + '<span class="mer-row-l2">' + esc(p.fxLine || p.fx) + '</span>'
      + '</button></li>').join('');
    emptyEl.hidden = pts.length > 0;
    const total = state.data.points.length;
    countEl.textContent = pts.length === total ? '共 ' + total + ' 穴' : pts.length + ' / ' + total + ' 穴';
    clearEl.hidden = !state.query;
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
    // 依部位（選了特定部位且目前穴位在該部位清單裡）：只標該部位清單的穴位，不畫經絡線與流光
    const grp = siblingGroup(state.data, { mode: state.mode, key: state.key, query: state.query, code: p.code, shown: state.shown });
    const regionOnly = grp.kind === 'region';
    if (routeBtn) routeBtn.hidden = regionOnly;
    if (!regionOnly) {
      for (const chain of route.paths) {
        // #1841 經絡線是穿過各穴位與身體輪廓轉折點的平滑曲線（不是兩點一直線）；流光沿同一條 path 走
        const chainPx = chain.map((c) => ({ x: c.x * W, y: c.y * H }));
        const d = smoothPath(chainPx, 1);
        out += '<path class="mer-line-bg" d="' + d + '" style="stroke-width:' + (3.4 * u).toFixed(2) + '"/>'
          + '<path class="mer-line" d="' + d + '" style="stroke-width:' + (1.8 * u).toFixed(2) + '"/>';
        // 流動光點：沿循行方向（路徑起點 → 終點）緩慢滑過；pathLength=100 讓 dash 以路徑百分比計
        let chainLen = 0;
        for (let i = 0; i < chainPx.length - 1; i++) chainLen += Math.sqrt(dist2(chainPx[i], chainPx[i + 1]));
        const single = chainLen < 90 * u; // 很短的路線只放 1 顆光點
        if (showFlow) {
          out += '<path class="mer-flow mer-flow-glow' + (single ? ' is-single' : '') + '" d="' + d + '" pathLength="100" style="stroke-width:' + (6.5 * u).toFixed(2) + '"/>'
            + '<path class="mer-flow mer-flow-core' + (single ? ' is-single' : '') + '" d="' + d + '" pathLength="100" style="stroke-width:' + (3.4 * u).toFixed(2) + '"/>';
          // 無障礙退回：系統要求減少動態時，改顯示少量靜態箭頭
          for (const ar of planArrows(chainPx, 65 * u, 4, 14 * u)) {
            out += '<polygon class="mer-arrow" points="' + chevronPoints(ar.x, ar.y, ar.angle, 7 * u)
              + '" style="stroke-width:' + (0.9 * u).toFixed(2) + '"/>';
          }
        }
      }
    }
    {
      const seen = new Set();
      const dot = (d, region) => {
        if (d.code === state.code) return '';
        const key = d.code + '@' + d.x + ',' + d.y;
        if (seen.has(key)) return '';
        seen.add(key);
        const q = state.byCode.get(d.code);
        return '<g class="mer-pt' + (region ? ' is-region' : '') + '" data-code="' + esc(d.code) + '"><title>' + esc(d.code + ' ' + (q ? q.name : '')) + '</title>'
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
    svg.innerHTML = out;
  }

  /** 顯示某張圖：同一張不碰 img.src；不同張先預載、解碼完才一次換圖與路線。 */
  async function showView(viewId) {
    state.view = viewId;
    const v = viewInfo(viewId);
    const file = v && v.file;
    if (!file) return;
    const token = ++state.swapToken;
    if (img.getAttribute('data-file') === file) {
      layoutFigure();
      return;
    }
    if (!state.dims.has(file)) await loadImage(file);
    if (token !== state.swapToken) return; // 又換了別的，丟掉這次
    const dm = state.dims.get(file);
    if (dm) { state.figW = dm.w; state.figH = dm.h; }
    img.setAttribute('data-file', file);
    img.src = FIGURE_BASE + file;
    layoutFigure();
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
      setText('name', '找不到'); setText('code', code); setText('zhuyin', ''); setText('meridian', ''); setText('handout', '');
      setText('loc', '沒有這個穴位。'); setText('fx', '');
      viewsEl.innerHTML = '';
      return;
    }
    state.code = code;
    const groups = groupMarks(p.marks);
    const regionId = state.mode === 'region' && state.key ? String(state.key).replace(/^region:/, '') : '';
    const g = pickView(groups, state.preferredView, regionId ? regionCloseupViews(state.data, regionId) : null);
    setText('name', p.name);
    setText('code', p.code);
    setText('zhuyin', p.zhuyin || '');
    setText('meridian', p.meridian || '');
    setText('handout', p.handout ? '[' + p.handout + ']' : '');
    setText('loc', p.loc || '');
    setText('fx', p.fx || '');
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
  }

  function route() {
    if (!state.data) return;
    const code = parseHash(win.location.hash);
    if (code) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      listView.hidden = true;
      detailView.hidden = false;
      setMode('detail');
      renderDetail(code);
    } else {
      detailView.hidden = true;
      listView.hidden = false;
      setMode('list');
      state.code = null;
      doc.title = '經絡穴位｜Oki Reef';
      listScroll.scrollTop = state.listTop || 0;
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
    win.location.hash = '#/' + encodeURIComponent(btn.getAttribute('data-code'));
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
    const mode = b.getAttribute('data-mer-mode');
    if (mode === state.mode) return;
    state.mode = mode;
    state.key = '';
    renderChips();
    renderList();
  }));
  let t = 0;
  searchEl.addEventListener('input', () => {
    win.clearTimeout(t);
    t = win.setTimeout(() => { state.query = searchEl.value; renderList(); }, 80);
  });
  searchEl.addEventListener('keydown', (e) => { if (e.key === 'Enter') searchEl.blur(); });
  clearEl.addEventListener('click', () => { searchEl.value = ''; state.query = ''; renderList(); searchEl.focus(); });

  $('[data-mer-back]').addEventListener('click', leaveDetail);
  prevBtn.addEventListener('click', () => goTo(prevBtn.getAttribute('data-code')));
  nextBtn.addEventListener('click', () => goTo(nextBtn.getAttribute('data-code')));
  if (jumpSel) jumpSel.addEventListener('change', () => jumpTo(jumpSel.value));
  sibList.addEventListener('click', (e) => {
    const c = e.target.closest('[data-code]');
    if (c) goTo(c.getAttribute('data-code'));
  });
  svg.addEventListener('click', (e) => {
    const c = e.target.closest('[data-code]');
    if (c) goTo(c.getAttribute('data-code'));
  });
  viewsEl.addEventListener('click', (e) => {
    const v = e.target.closest('[data-view]');
    if (!v) return;
    state.preferredView = v.getAttribute('data-view'); // 之後換穴位都盡量留在這個視角
    renderDetail(state.code);
  });
  const syncRouteBtn = () => {
    routeBtn.classList.toggle('is-on', showFlow);
    routeBtn.setAttribute('aria-pressed', String(showFlow));
    routeBtn.textContent = '經絡流光 ' + (showFlow ? '開' : '關');
  };
  routeBtn.addEventListener('click', () => {
    showFlow = !showFlow;
    try { win.localStorage.setItem('meridian-route', showFlow ? 'on' : 'off'); } catch (e) { /* 略過 */ }
    syncRouteBtn();
    drawOverlay();
  });
  syncRouteBtn();
  doc.addEventListener('keydown', (e) => {
    if (detailView.hidden || e.altKey || e.ctrlKey || e.metaKey) return;
    const tag = e.target && e.target.tagName ? String(e.target.tagName).toLowerCase() : '';
    if (tag === 'input' || tag === 'textarea' || tag === 'select') return;
    if (e.key === 'ArrowRight') goTo(nextBtn.getAttribute('data-code'));
    else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));
    else if (e.key === 'Escape') leaveDetail();
  });
  win.addEventListener('hashchange', route);
  if (typeof win.ResizeObserver === 'function') new win.ResizeObserver(() => { if (!detailView.hidden) layoutFigure(); }).observe(stage);
  else win.addEventListener('resize', () => { if (!detailView.hidden) layoutFigure(); });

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

