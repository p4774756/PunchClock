/**
 * #1811 經絡穴位手機版（PWA）。資料直接讀 /meridian-data/acupoints.json，
 * #1839 起資料與人體圖由 server 單獨維護（public/meridian-data），桌面穴位外掛已移除。
 * 清單：搜尋（只比對穴名與主治，穴名符合優先並分組標示）＋依經絡或部位篩選；
 * 詳細：網址 #/代碼，含定位、主治、人體圖標點、同經穴位、上一個／下一個。
 * #1843 子午流注：網址 #/ziwu（或 #/ziwu/GB），十二時辰照氣血循行順序在全身圖上走一圈。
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

/* ───────────── 子午流注：十二經脈氣血循行（一天十二時辰走一圈） ───────────── */

/**
 * 十二經脈氣血循行順序：寅時從手太陰肺經開始，一條接一條，丑時肝經再接回肺經。
 * 十二經與任督脈的穴位編號由小到大就是氣血流向（見 orderedCodes），所以「起 → 終」就是這個方向。
 */
export const ZIWU = [
  { idx: 0, branch: '寅', start: 3, id: 'LU', full: '手太陰肺經', short: '肺', from: '胸', to: '手' },
  { idx: 1, branch: '卯', start: 5, id: 'LI', full: '手陽明大腸經', short: '大腸', from: '手', to: '頭' },
  { idx: 2, branch: '辰', start: 7, id: 'ST', full: '足陽明胃經', short: '胃', from: '頭', to: '足' },
  { idx: 3, branch: '巳', start: 9, id: 'SP', full: '足太陰脾經', short: '脾', from: '足', to: '胸' },
  { idx: 4, branch: '午', start: 11, id: 'HT', full: '手少陰心經', short: '心', from: '胸', to: '手' },
  { idx: 5, branch: '未', start: 13, id: 'SI', full: '手太陽小腸經', short: '小腸', from: '手', to: '頭' },
  { idx: 6, branch: '申', start: 15, id: 'BL', full: '足太陽膀胱經', short: '膀胱', from: '頭', to: '足' },
  { idx: 7, branch: '酉', start: 17, id: 'KI', full: '足少陰腎經', short: '腎', from: '足', to: '胸' },
  { idx: 8, branch: '戌', start: 19, id: 'PC', full: '手厥陰心包經', short: '心包', from: '胸', to: '手' },
  { idx: 9, branch: '亥', start: 21, id: 'TE', full: '手少陽三焦經', short: '三焦', from: '手', to: '頭' },
  { idx: 10, branch: '子', start: 23, id: 'GB', full: '足少陽膽經', short: '膽', from: '頭', to: '足' },
  { idx: 11, branch: '丑', start: 1, id: 'LR', full: '足厥陰肝經', short: '肝', from: '足', to: '胸' }
];

/** 每一條經在全身圖上最清楚的主要視角（流光預設用這張；其他視角有線的也能手動切換）。 */
export const ZIWU_PRIMARY_VIEW = { LU: 'front', LI: 'front', ST: 'front', SP: 'front', HT: 'front', SI: 'back',
  BL: 'back', KI: 'front', PC: 'front', TE: 'back', GB: 'front', LR: 'front' };

/** 全身視角（子午流注只在這三張全身圖上走流光）。 */
export const ZIWU_VIEWS = ['front', 'back', 'side'];

/** 一個時辰（兩小時）的時段文字：start 到 start + 2，跨午夜的子時是 23:00–01:00。 */
export function ziwuRange(e) {
  const p = (h) => String(h % 24).padStart(2, '0') + ':00';
  return p(e.start) + '–' + p(e.start + 2);
}

/** 短時段（格陣用）：03-05。 */
export function ziwuRangeShort(e) {
  const p = (h) => String(h % 24).padStart(2, '0');
  return p(e.start) + '-' + p(e.start + 2);
}

/** 幾點（0–23）落在哪個時辰（ZIWU 的索引）：23 與 0 點是子時，1–2 點是丑時，3–4 點是寅時……。 */
export function ziwuIndexForHour(hour) {
  const h = ((Math.floor(Number(hour)) % 24) + 24) % 24;
  const zhi = Math.floor(((h + 1) % 24) / 2); // 子 = 0、丑 = 1、寅 = 2 …
  return (zhi + 10) % 12; // ZIWU 從寅開始
}

/** 依一個 Date（用裝置本機時間）找目前時辰。 */
export function ziwuForDate(date) {
  const d = date || new Date();
  return ZIWU[ziwuIndexForHour(d.getHours())];
}

/** 下一個／上一個時辰（循環，丑時下一個回到寅時）。 */
export function ziwuStep(idx, delta) {
  return (((idx + (delta || 0)) % 12) + 12) % 12;
}

/** 交接：這條經走完接到哪一條（氣血交給下一個時辰的經）。 */
export function ziwuHandover(idx) {
  return ZIWU[ziwuStep(idx, 1)];
}

/** 講義寫法的循行方向文字：「胸走手」「手走頭」「頭走足」「足走胸」。 */
export function ziwuDirection(e) {
  return e.from + '走' + e.to;
}

/**
 * 依經絡 id 取講義寫法的循行方向；任脈、督脈、經外奇穴不在十二經循行裡，回傳空字串（不顯示標籤）。
 */
export function meridianDirection(id) {
  const e = ZIWU.find((x) => x.id === id);
  return e ? ziwuDirection(e) : '';
}

/** #1863 經絡規則頁的網址 #/rules。 */
export function isRulesHash(hash) {
  return parseHash(hash) === 'rules';
}

/** 神經速查分頁的網址 #/nerves。 */
export function isNervesHash(hash) {
  return parseHash(hash) === 'nerves';
}

/**
 * 神經速查：分組 → 神經 → 走向、常見狀況、常用對應穴位（代碼必須存在於 acupoints.json，測試會逐一核對）。
 * 對應穴位是按摩／針灸學習上常用來放鬆該區域的穴位，不代表醫療處置。
 */
export const NERVE_INTRO = '全身神經大致分三大類：12 對腦神經（頭面部的感覺、表情與吞嚥，迷走神經是第 10 對，一路往胸腹走）、31 對脊神經（從脊椎左右分出，管頸部以下的肌肉與皮膚感覺），以及自律神經（交感負責緊繃衝刺、副交感負責放鬆修復）。';
export const NERVE_GROUPS = [
  { title: '自律與腦神經', nerves: [
    { name: '迷走神經', sub: '第 10 對腦神經，副交感主力',
      path: '腦幹 → 耳周、頸側 → 心肺 → 胃、肝、腸道',
      sym: '壓力緊繃、心悸、失眠、胃脹與消化不良',
      pts: ['PC6', 'ST36', 'HT7', 'GV20', 'CV17'],
      rel: { PC6: 'reflex', ST36: 'reflex', HT7: 'reflex', GV20: 'reflex', CV17: 'reflex' } },
    { name: '自律神經', sub: '交感／副交感',
      path: '自動調節心跳、血壓、出汗與腸胃蠕動；交感讓身體進入備戰，副交感讓身體休息修復',
      sym: '失眠、焦慮、手腳冰冷或容易流汗、腸胃敏感',
      pts: ['PC6', 'HT7', 'SP6', 'LR3', 'GV20'],
      rel: { PC6: 'reflex', HT7: 'reflex', SP6: 'reflex', LR3: 'reflex', GV20: 'reflex' } },
    { name: '三叉神經', sub: '第 5 對腦神經',
      path: '分成三支，管額頭、臉頰與下巴的感覺，以及咀嚼肌',
      sym: '臉部抽痛、偏頭痛、牙痛、眼眶痠痛',
      pts: ['LI4', 'ST7', 'ST6', 'ST2', 'BL2', 'EX-HN5'],
      rel: { LI4: 'reflex', ST7: 'direct', ST6: 'direct', ST2: 'direct', BL2: 'direct', 'EX-HN5': 'direct' } },
    { name: '顏面神經', sub: '第 7 對腦神經',
      path: '從耳後翳風附近出顱，分支到臉部的表情肌',
      sym: '口眼歪斜、眼皮跳、臉部緊繃僵硬',
      pts: ['TE17', 'ST4', 'ST6', 'GB14', 'LI20', 'LI4'],
      rel: { TE17: 'direct', ST4: 'direct', ST6: 'direct', GB14: 'direct', LI20: 'direct', LI4: 'reflex' } },
  ] },
  { title: '頭頸與上肢', nerves: [
    { name: '枕大神經', sub: '頸脊神經的分支',
      path: '後頸枕骨下方穿出 → 後腦勺與頭頂',
      sym: '後腦抽痛、緊縮性頭痛、低頭族肩頸僵硬',
      pts: ['GB20', 'BL10', 'GV20'],
      rel: { GB20: 'direct', BL10: 'direct', GV20: 'direct' } },
    { name: '正中神經', sub: '臂神經叢',
      path: '臂神經叢 → 前臂內側正中 → 腕隧道 → 拇指、食指、中指',
      sym: '腕隧道症候群、手掌前三指麻木、滑鼠手',
      pts: ['PC6', 'PC7', 'PC8', 'PC3'],
      rel: { PC6: 'direct', PC7: 'direct', PC8: 'direct', PC3: 'direct' } },
    { name: '尺神經', sub: '臂神經叢',
      path: '上臂內側 → 手肘內側的肘隧道（麻筋）→ 小指與無名指',
      sym: '手肘撞到麻筋、小指與無名指發麻、肘隧道症候群',
      pts: ['SI8', 'HT3', 'HT7', 'SI6'],
      rel: { SI8: 'direct', HT3: 'direct', HT7: 'direct', SI6: 'direct' } },
    { name: '橈神經', sub: '臂神經叢',
      path: '上臂外側 → 手肘外側 → 前臂背面與手背',
      sym: '網球肘周圍痠麻、手腕無力垂手、前臂外側緊繃',
      pts: ['LI11', 'LI10', 'LI4', 'TE5'],
      rel: { LI11: 'direct', LI10: 'direct', LI4: 'direct', TE5: 'direct' } },
  ] },
  { title: '軀幹與下肢', nerves: [
    { name: '肋間神經', sub: '胸脊神經的分支',
      path: '胸椎兩側沿肋骨之間的縫隙，繞向胸腹前側',
      sym: '胸脅刺痛、側胸緊繃、深呼吸時拉扯痛',
      pts: ['LR14', 'PC1', 'CV17', 'ST18', 'TE5'],
      rel: { LR14: 'direct', PC1: 'direct', CV17: 'direct', ST18: 'direct', TE5: 'reflex' } },
    { name: '坐骨神經', sub: '人體最粗的神經',
      path: '腰薦椎 → 臀部梨狀肌下方 → 大腿後側 → 小腿與足底',
      sym: '下背痛、臀部與腿部放射痠麻、梨狀肌症候群',
      pts: ['GB30', 'BL54', 'BL36', 'BL40', 'BL57', 'BL60'],
      rel: { GB30: 'direct', BL54: 'direct', BL36: 'direct', BL40: 'direct', BL57: 'direct', BL60: 'direct' } },
    { name: '腓總神經／脛神經', sub: '坐骨神經往下的分支',
      path: '腓總神經：膝外側腓骨頭 → 小腿前外側與足背；脛神經：膝後 → 小腿後側與足底',
      sym: '小腿外側痠麻、足背無力、足底緊繃抽筋',
      pts: ['GB34', 'ST36', 'GB39', 'SP6', 'KI3', 'KI1'],
      rel: { GB34: 'direct', ST36: 'direct', GB39: 'direct', SP6: 'direct', KI3: 'direct', KI1: 'direct' } },
  ] },
];

/**
 * 神經走向示意圖：每條神經選一張站內人體圖（view），paths 是神經主幹與分支的轉折點（圖片寬高比例 0..1），
 * crop 是圖上要顯示的範圍 [x0, y0, x1, y1]（省略＝整張圖）。對應穴位直接取該神經 pts 在這個視角上的座標。
 */
export const NERVE_DIAGRAMS = {"迷走神經":{"view":"front","crop":[0.25,0.03,0.78,0.8],"paths":[[[0.455,0.15],[0.462,0.158],[0.47,0.172],[0.484,0.196],[0.505,0.222],[0.515,0.25],[0.505,0.285],[0.5,0.32],[0.498,0.355]],[[0.515,0.25],[0.535,0.262],[0.552,0.278]],[[0.515,0.25],[0.49,0.262],[0.47,0.272]],[[0.5,0.32],[0.47,0.34],[0.452,0.362]],[[0.498,0.355],[0.52,0.378],[0.54,0.4]],[[0.498,0.355],[0.482,0.385],[0.47,0.415]]],"reflexPaths":[[[0.288,0.489],[0.297,0.471],[0.303,0.44],[0.31,0.4],[0.318,0.36],[0.332,0.31],[0.35,0.265],[0.372,0.225],[0.4,0.198],[0.43,0.183],[0.45,0.172],[0.462,0.158],[0.485,0.153]],[[0.712,0.489],[0.704,0.471],[0.697,0.44],[0.69,0.4],[0.682,0.36],[0.668,0.31],[0.65,0.265],[0.628,0.225],[0.6,0.198],[0.57,0.183],[0.55,0.172],[0.538,0.158],[0.515,0.153]],[[0.405,0.741],[0.412,0.68],[0.42,0.62],[0.432,0.56],[0.45,0.515],[0.475,0.485],[0.5,0.465]],[[0.596,0.74],[0.588,0.68],[0.58,0.62],[0.568,0.56],[0.55,0.515],[0.525,0.485],[0.5,0.465]],[[0.5,0.465],[0.5,0.4],[0.5,0.3],[0.5,0.2],[0.5,0.153]]]},"自律神經":{"view":"front","crop":[0.18,0.02,0.82,0.97],"paths":[[[0.5,0.075],[0.5,0.15],[0.502,0.19],[0.502,0.26],[0.5,0.335],[0.5,0.42],[0.5,0.47]],[[0.502,0.215],[0.44,0.225],[0.4,0.24]],[[0.502,0.215],[0.565,0.225],[0.605,0.24]],[[0.502,0.235],[0.47,0.25],[0.445,0.265]],[[0.502,0.235],[0.535,0.25],[0.56,0.265]],[[0.5,0.33],[0.475,0.35],[0.46,0.372]],[[0.5,0.33],[0.525,0.35],[0.54,0.372]]],"reflexPaths":[[[0.502,0.225],[0.42,0.222],[0.36,0.27],[0.325,0.355],[0.3,0.44],[0.29,0.49],[0.285,0.53]],[[0.502,0.225],[0.585,0.222],[0.645,0.27],[0.678,0.355],[0.7,0.44],[0.712,0.49],[0.715,0.53]],[[0.5,0.47],[0.455,0.52],[0.435,0.62],[0.415,0.72],[0.42,0.82],[0.435,0.89],[0.45,0.925]],[[0.5,0.47],[0.545,0.52],[0.565,0.62],[0.585,0.72],[0.58,0.82],[0.565,0.89],[0.55,0.925]]]},"三叉神經":{"view":"head-side","paths":[[[0.52,0.335],[0.6,0.305],[0.66,0.285],[0.71,0.25],[0.745,0.225]],[[0.52,0.335],[0.62,0.35],[0.7,0.375],[0.745,0.39],[0.755,0.398]],[[0.52,0.335],[0.53,0.385],[0.55,0.41],[0.62,0.438],[0.69,0.44]]]},"顏面神經":{"view":"head-front","paths":[[[0.715,0.405],[0.69,0.44],[0.66,0.45]],[[0.66,0.45],[0.64,0.38],[0.598,0.316],[0.56,0.27]],[[0.66,0.45],[0.66,0.405],[0.64,0.395]],[[0.66,0.45],[0.62,0.47],[0.56,0.491]],[[0.66,0.45],[0.648,0.543],[0.593,0.553]],[[0.66,0.45],[0.64,0.58],[0.58,0.61]],[[0.285,0.405],[0.31,0.44],[0.34,0.45]],[[0.34,0.45],[0.36,0.38],[0.404,0.316],[0.44,0.27]],[[0.34,0.45],[0.34,0.405],[0.36,0.395]],[[0.34,0.45],[0.38,0.47],[0.447,0.491]],[[0.34,0.45],[0.361,0.545],[0.417,0.553]],[[0.34,0.45],[0.36,0.58],[0.42,0.61]]]},"枕大神經":{"view":"back","crop":[0.28,0.0,0.72,0.24],"paths":[[[0.535,0.15],[0.536,0.138],[0.54,0.11],[0.53,0.075],[0.512,0.045],[0.502,0.039]],[[0.466,0.15],[0.466,0.138],[0.462,0.11],[0.472,0.075],[0.49,0.045],[0.502,0.039]],[[0.536,0.138],[0.557,0.123],[0.565,0.095]],[[0.466,0.138],[0.445,0.123],[0.437,0.095]]]},"正中神經":{"view":"front","crop":[0.55,0.18,0.86,0.62],"paths":[[[0.615,0.225],[0.65,0.29],[0.686,0.357],[0.698,0.415],[0.704,0.471],[0.725,0.49],[0.706,0.498]],[[0.706,0.498],[0.735,0.52],[0.748,0.535]],[[0.706,0.498],[0.725,0.535],[0.73,0.558]],[[0.706,0.498],[0.712,0.54],[0.711,0.55]]]},"尺神經":{"view":"back","crop":[0.56,0.18,0.82,0.61],"paths":[[[0.64,0.225],[0.655,0.29],[0.674,0.355],[0.69,0.41],[0.706,0.45],[0.718,0.48],[0.726,0.505],[0.73,0.525]],[[0.73,0.525],[0.729,0.54],[0.729,0.548]],[[0.73,0.525],[0.74,0.54],[0.743,0.553]]]},"橈神經":{"view":"back","crop":[0.56,0.18,0.84,0.61],"paths":[[[0.65,0.215],[0.67,0.28],[0.675,0.354],[0.697,0.376],[0.705,0.42],[0.709,0.466],[0.727,0.494],[0.735,0.53]],[[0.735,0.53],[0.745,0.55]],[[0.735,0.53],[0.73,0.552]]]},"肋間神經":{"view":"front","crop":[0.33,0.17,0.67,0.4],"paths":[[[0.505,0.222],[0.44,0.226],[0.405,0.24]],[[0.505,0.222],[0.565,0.226],[0.6,0.24]],[[0.503,0.24],[0.44,0.25],[0.4,0.262]],[[0.503,0.24],[0.565,0.25],[0.605,0.262]],[[0.502,0.26],[0.44,0.272],[0.398,0.284]],[[0.502,0.26],[0.562,0.272],[0.604,0.284]],[[0.502,0.282],[0.447,0.296],[0.4,0.306]],[[0.502,0.282],[0.555,0.296],[0.602,0.306]],[[0.501,0.305],[0.447,0.318],[0.405,0.326]],[[0.501,0.305],[0.555,0.318],[0.597,0.326]]]},"坐骨神經":{"view":"back","crop":[0.36,0.34,0.7,0.95],"paths":[[[0.535,0.42],[0.555,0.46],[0.59,0.49],[0.6,0.515],[0.589,0.544],[0.588,0.6],[0.576,0.677],[0.585,0.7]],[[0.585,0.7],[0.598,0.74],[0.596,0.8],[0.588,0.85],[0.575,0.885]],[[0.585,0.7],[0.579,0.78],[0.585,0.84],[0.59,0.89]],[[0.465,0.42],[0.445,0.46],[0.41,0.49],[0.4,0.515],[0.411,0.544],[0.412,0.6],[0.424,0.677],[0.415,0.7]],[[0.415,0.7],[0.402,0.74],[0.404,0.8],[0.412,0.85],[0.425,0.885]],[[0.415,0.7],[0.421,0.78],[0.415,0.84],[0.41,0.89]]]},"腓總神經／脛神經":{"view":"front","crop":[0.34,0.64,0.68,0.98],"paths":[[[0.614,0.69],[0.612,0.722],[0.598,0.77],[0.594,0.815],[0.586,0.856],[0.582,0.9],[0.575,0.925]],[[0.58,0.69],[0.576,0.76],[0.57,0.82],[0.564,0.846],[0.566,0.89],[0.58,0.935]],[[0.386,0.69],[0.388,0.722],[0.402,0.77],[0.406,0.815],[0.414,0.856],[0.418,0.9],[0.425,0.925]],[[0.42,0.69],[0.424,0.76],[0.43,0.82],[0.436,0.846],[0.434,0.89],[0.42,0.935]]]}};

/** 其他視角的走向圖：卡片上有對應穴位落在主視角以外時，圖上方出現視角切換按鈕。paths 空＝該視角看不到神經本體，只畫反射傳導路徑。 */
const NERVE_DIAGRAM_ALT_VIEWS = {"迷走神經":[{"view":"back","label":"頭頸背面","crop":[0.28,0.0,0.72,0.24],"paths":[],"reflexPaths":[[[0.502,0.039],[0.503,0.07],[0.502,0.1],[0.501,0.135],[0.501,0.17]]]}],"自律神經":[{"view":"back","label":"背面","paths":[],"reflexPaths":[[[0.502,0.039],[0.502,0.08],[0.501,0.12],[0.5,0.16]],[[0.434,0.846],[0.43,0.78],[0.428,0.7],[0.44,0.62],[0.455,0.55],[0.47,0.5],[0.485,0.46]],[[0.564,0.846],[0.568,0.78],[0.572,0.7],[0.56,0.62],[0.545,0.55],[0.53,0.5],[0.515,0.46]],[[0.5,0.47],[0.5,0.4],[0.5,0.3],[0.5,0.22],[0.5,0.16]]]}],"三叉神經":[{"view":"head-front","label":"臉部正面","paths":[[[0.285,0.405],[0.31,0.36],[0.34,0.3],[0.385,0.262],[0.421,0.265]],[[0.34,0.3],[0.39,0.31],[0.44,0.335],[0.463,0.354],[0.47,0.385]],[[0.285,0.405],[0.31,0.43],[0.35,0.445],[0.407,0.451],[0.445,0.465]],[[0.285,0.405],[0.31,0.48],[0.335,0.525],[0.361,0.545],[0.4,0.575]],[[0.715,0.405],[0.69,0.36],[0.66,0.3],[0.615,0.262],[0.579,0.265]],[[0.66,0.3],[0.61,0.31],[0.56,0.335],[0.537,0.354],[0.53,0.385]],[[0.715,0.405],[0.69,0.43],[0.65,0.445],[0.593,0.451],[0.555,0.465]],[[0.715,0.405],[0.69,0.48],[0.665,0.525],[0.639,0.545],[0.6,0.575]]]},{"view":"hand-back","label":"手背（遠端反射）","paths":[],"reflexPaths":[[[0.637,0.49],[0.6,0.55],[0.55,0.62],[0.515,0.7],[0.5,0.8],[0.49,0.9],[0.485,0.985]]]}],"顏面神經":[{"view":"head-side","label":"頭頸側面","paths":[[[0.47,0.398],[0.49,0.41],[0.52,0.4],[0.56,0.36],[0.6,0.315]],[[0.47,0.398],[0.52,0.43],[0.58,0.44],[0.64,0.43]],[[0.47,0.398],[0.51,0.45],[0.56,0.48],[0.62,0.475]],[[0.47,0.398],[0.5,0.46],[0.55,0.5],[0.6,0.5]]]},{"view":"hand-back","label":"手背（遠端反射）","paths":[],"reflexPaths":[[[0.637,0.49],[0.6,0.55],[0.55,0.62],[0.515,0.7],[0.5,0.8],[0.49,0.9],[0.485,0.985]]]}],"尺神經":[{"view":"front","label":"正面","crop":[0.55,0.18,0.86,0.62],"paths":[[[0.66,0.24],[0.672,0.3],[0.679,0.354],[0.69,0.41],[0.705,0.46],[0.714,0.489],[0.722,0.515],[0.735,0.55]]]}],"肋間神經":[{"view":"hand-back","label":"手背（遠端反射）","paths":[],"reflexPaths":[[[0.5,0.807],[0.49,0.87],[0.485,0.93],[0.482,0.985]]]}],"腓總神經／脛神經":[{"view":"back","label":"背面","crop":[0.36,0.6,0.66,0.95],"paths":[[[0.575,0.64],[0.578,0.7],[0.575,0.78],[0.566,0.83],[0.56,0.882]],[[0.425,0.64],[0.422,0.7],[0.425,0.78],[0.434,0.83],[0.439,0.882]]]}]};
for (const [n, v] of Object.entries(NERVE_DIAGRAM_ALT_VIEWS)) if (NERVE_DIAGRAMS[n]) NERVE_DIAGRAMS[n].altViews = v;

/** 一張神經卡的所有走向圖視角（第一個是主視角）。 */
export function nerveDiagramViews(dg) {
  return dg ? [dg, ...(dg.altViews || [])] : [];
}

/** 走向圖預設收合時按鈕上的字；展開後改成「▼ 收起圖」。 */
export const NERVE_DIAGRAM_OPEN_LABEL = '▶ 看走向圖';
export const NERVE_DIAGRAM_CLOSE_LABEL = '▼ 收起圖';

/** 神經卡走向圖區塊：預設收合（aria-expanded=false、圖區 hidden 且空白，展開時才載入人體圖與畫 SVG）。沒有定義走向圖的神經不輸出。 */
export function nerveDiagramHtml(name, diagrams) {
  const dg = (diagrams || NERVE_DIAGRAMS)[name];
  if (!dg) return '';
  return '<div class="mer-n-diag"><button type="button" class="mer-anat-toggle mer-n-diag-toggle" data-nerve-diagram="' + esc(name)
    + '" aria-expanded="false">' + NERVE_DIAGRAM_OPEN_LABEL + '</button>'
    + '<div class="mer-n-diag-box" data-nerve-diagram-box hidden></div></div>';
}

/**
 * 走向圖專用的穴位點微調（只影響神經走向圖，不改穴位位置圖的座標）：
 * 少數穴位在人體圖上的座標落在皮膚外的深色背景，這裡把它們移回皮膚上。
 * 鍵＝「視角|穴位代碼|原 x（四位小數）」，值＝[新 x, 新 y]。
 */
export const NERVE_DIAGRAM_MARK_NUDGE = {
  'back|SI6|0.6987': [0.716, 0.4767], // 尺神經 養老：原點在手腕內側與身體之間的空隙
  'back|BL60|0.3995': [0.424, 0.8904], // 坐骨神經 左崑崙：原點在外踝外側的背景
  'back|BL60|0.5976': [0.59, 0.891], // 坐骨神經 右崑崙：原點貼在外踝外緣外
};

/** 走向圖穴位名稱的位置微調：[dx, dy] 以字級為單位（正值往右、往下），讓相鄰的字分開。 */
export const NERVE_DIAGRAM_LABEL_NUDGE = {
  'head-front|ST4|0.5930': [0.15, 0.75], // 顏面神經 圖右 地倉：與右上方的頰車拉開
};

/** 這條神經的對應穴位中，在走向圖視角上看得到的穴位點（雙側穴位左右各一個點）。 */
export function nerveDiagramMarks(data, nerve, diagram) {
  const byCode = new Map(((data && data.points) || []).map((p) => [p.code, p]));
  const out = [];
  for (const code of (nerve && nerve.pts) || []) {
    const p = byCode.get(code);
    if (!p) continue;
    const c = diagram.crop;
    for (const m of p.marks || []) {
      if (m.view !== diagram.view) continue;
      if (c && (m.x < c[0] || m.x > c[2] || m.y < c[1] || m.y > c[3])) continue; // 裁掉的另一側不標
      const nudge = NERVE_DIAGRAM_MARK_NUDGE[diagram.view + '|' + code + '|' + m.x.toFixed(4)];
      out.push({ code, name: p.name, x: nudge ? nudge[0] : m.x, y: nudge ? nudge[1] : m.y, rel: ((nerve && nerve.rel) || {})[code] === 'reflex' ? 'reflex' : 'direct' });
    }
  }
  return out;
}

/**
 * 穴位名稱標籤的簡易避讓：每個標籤依序試「右側、左側、右上、左上、右下、左下、上方、下方」等位置，
 * 挑第一個不壓到已放好的標籤、其他穴位點、且不超出圖框的位置；都壓到時選重疊最少的。
 * marks 的 x、y 與回傳的 lx、ly（文字基準線）都是螢幕像素；回傳另含 anchor。
 */
export function placeNerveLabels(marks, W, H, fontPx) {
  const fs = fontPx;
  const gap = fs * 0.65;
  const placed = [];
  const out = [];
  const order = marks.map((m, i) => i).sort((a, b) => marks[a].y - marks[b].y || marks[a].x - marks[b].x);
  const rectOf = (lx, ly, anchor, w) => {
    const x0 = anchor === 'start' ? lx : anchor === 'end' ? lx - w : lx - w / 2;
    return { x0, x1: x0 + w, y0: ly - fs * 0.85, y1: ly + fs * 0.25 };
  };
  const overlap = (a, b) => Math.max(0, Math.min(a.x1, b.x1) - Math.max(a.x0, b.x0)) * Math.max(0, Math.min(a.y1, b.y1) - Math.max(a.y0, b.y0));
  for (const i of order) {
    const m = marks[i];
    const w = String(m.name).length * fs * 1.02;
    const cands = [
      [m.x + gap, m.y + fs * 0.35, 'start'],
      [m.x - gap, m.y + fs * 0.35, 'end'],
      [m.x + gap, m.y - fs * 0.55, 'start'],
      [m.x - gap, m.y - fs * 0.55, 'end'],
      [m.x + gap, m.y + fs * 1.3, 'start'],
      [m.x - gap, m.y + fs * 1.3, 'end'],
      [m.x, m.y - gap - fs * 0.25, 'middle'],
      [m.x, m.y + gap + fs * 0.95, 'middle'],
      [m.x, m.y - gap - fs * 1.4, 'middle'],
      [m.x, m.y + gap + fs * 2.1, 'middle'],
    ];
    // 靠圖框左半邊的點優先把字放左邊、右半邊優先放右邊，字比較不會擠在身體中間
    const leftFirst = m.x < W / 2;
    const ordered = leftFirst ? [cands[1], cands[0], cands[3], cands[2], cands[5], cands[4]].concat(cands.slice(6)) : cands;
    let best = null;
    for (const c of ordered) {
      const r = rectOf(c[0], c[1], c[2], w);
      let pen = 0;
      if (r.x0 < 1 || r.x1 > W - 1 || r.y0 < 1 || r.y1 > H - 1) pen += 1e6;
      for (const q of placed) pen += overlap(r, q) * 10;
      // 已排好的字旁邊多留一點空隙，相鄰字不會黏在一起
      for (const q of placed) pen += overlap(r, { x0: q.x0 - fs * 0.25, x1: q.x1 + fs * 0.25, y0: q.y0 - fs * 0.15, y1: q.y1 + fs * 0.15 }) * 0.5;
      for (let j = 0; j < marks.length; j++) {
        const o = marks[j];
        const dr = { x0: o.x - fs * 0.45, x1: o.x + fs * 0.45, y0: o.y - fs * 0.45, y1: o.y + fs * 0.45 };
        pen += overlap(r, dr) * 10;
      }
      if (!best || pen < best.pen) best = { pen, c, r };
      if (pen === 0) break;
    }
    placed.push(best.r);
    out[i] = { lx: best.c[0], ly: best.c[1], anchor: best.c[2] };
  }
  return out;
}

/** 神經速查頁的 HTML：每張神經卡列出走向、常見狀況，對應穴位做成可點的按鈕（data-nerve-point＝穴位代碼）。 */
export function nervesHtml(data, groups) {
  const byCode = new Map(((data && data.points) || []).map((p) => [p.code, p]));
  const list = groups || NERVE_GROUPS;
  let out = '<article class="mer-r-sec mer-n-intro"><h2 class="mer-r-h">神經速查</h2><p>' + esc(NERVE_INTRO)
    + '</p><p class="mer-r-hint">點穴位名稱可直接看那個穴位的位置圖；按「◀ 回清單」或上一頁會回到這裡。</p></article>';
  for (const g of list) {
    out += '<h2 class="mer-n-group">' + esc(g.title) + '</h2>';
    for (const n of g.nerves) {
      const chips = n.pts.map((code) => {
        const p = byCode.get(code);
        if (!p) return '';
        return '<button type="button" class="mer-n-pt" data-nerve-point="' + esc(code) + '" title="' + esc(p.name) + '">' + esc(p.name) + '</button>';
      }).join('');
      out += '<article class="mer-r-sec mer-n-card" data-nerve="' + esc(n.name) + '"><h3 class="mer-r-h">' + esc(n.name)
        + (n.sub ? '<small>' + esc(n.sub) + '</small>' : '') + '</h3>'
        + '<dl class="mer-n-dl"><dt>走向</dt><dd>' + esc(n.path) + '</dd>'
        + '<dt>常見狀況</dt><dd>' + esc(n.sym) + '</dd>'
        + '<dt>對應穴位</dt><dd class="mer-n-pts">' + chips + '</dd></dl>'
        + nerveDiagramHtml(n.name) + '</article>';
    }
  }
  return out;
}

/** 走向圖上沒畫出來的對應穴位（所有視角都沒標到），依卡片順序列出穴位名稱。diagram 可以是單一視角或視角陣列。 */
export function nerveDiagramUnplotted(data, nerve, diagram) {
  const byCode = new Map(((data && data.points) || []).map((p) => [p.code, p]));
  const shown = new Set();
  for (const dg of Array.isArray(diagram) ? diagram : [diagram]) {
    for (const m of nerveDiagramMarks(data, nerve, dg)) shown.add(m.code);
  }
  const out = [];
  for (const code of (nerve && nerve.pts) || []) {
    const p = byCode.get(code);
    if (p && !shown.has(code)) out.push(p.name);
  }
  return out;
}

/** 走向圖下方的圖例：有畫到的類別才列出（實心＝神經直接經過，空心＝反射調節）。 */
export function nerveDiagramLegendHtml(marks, unplotted, reflexPaths) {
  const has = (r) => (marks || []).some((m) => m.rel === r);
  let keys = '';
  if (has('direct')) keys += '<span class="mer-n-diag-key"><i class="mer-n-key-dot mer-n-key-direct"></i>神經直接經過</span>';
  if (has('reflex')) keys += '<span class="mer-n-diag-key"><i class="mer-n-key-dot mer-n-key-reflex"></i>反射調節</span>';
  if (reflexPaths) keys += '<span class="mer-n-diag-key"><i class="mer-n-key-line mer-n-key-reflex-path"></i>反射傳導路徑</span>';
  let html = keys ? '<span class="mer-n-diag-keys">' + keys + '</span>' : '';
  if (unplotted && unplotted.length) {
    html += '<span class="mer-n-diag-miss">未標於此視角：' + esc(unplotted.join('、')) + '（點上方按鈕看位置圖）</span>';
  }
  return html;
}

/** 網址 #/ziwu 或 #/ziwu/GB：回傳 { id }（id 可為空）；不是子午流注網址回傳 null。 */
export function parseZiwuHash(hash) {
  const h = parseHash(hash);
  if (!h) return null;
  const m = /^ziwu(?:\/([A-Za-z]+))?$/.exec(h);
  if (!m) return null;
  const id = m[1] ? m[1].toUpperCase() : '';
  return { id: ZIWU.some((e) => e.id === id) ? id : '' };
}

/**
 * #1858 走一圈的「視圖路線」：一條經的穴位依循行順序，分成幾段，每段在同一張全身圖（正面／背面／側面）上看得到。
 * - 每個穴位優先留在目前視圖；目前視圖沒有這個穴位才換，換到「從這個穴位起能連續涵蓋最多穴位」的視圖（同長時主要視角優先），所以切換次數最少。
 * - 不在主線上的穴位（例如膀胱經外側線）併入第一個有這個穴位的視圖那一段。
 * 回傳 { id, segs: [{ view, codes, a, b }], missing }：a、b 是這一段在整條經 0–1 進度上的區間（依線長分配，短段至少佔約 12%），
 * missing 是全身三張圖都沒有標點的穴位（資料正常時為空，測試會檢查）。
 */
export function ziwuWalk(data, id) {
  const out = { id, segs: [], missing: [] };
  const mer = (data.meridians || []).find((m) => m.id === id);
  if (!mer) return out;
  const byCode = new Map((data.points || []).map((p) => [p.code, p]));
  const viewsOf = (code) => {
    const s = new Set();
    const p = byCode.get(code);
    if (p) for (const m of p.marks || []) if (ZIWU_VIEWS.indexOf(m.view) !== -1) s.add(m.view);
    return s;
  };
  const seqs = meridianSequences(mer);
  const main = seqs[0] || [];
  const mainSet = new Set(main);
  const extras = [];
  for (const seq of seqs.slice(1)) for (const c of seq) if (!mainSet.has(c) && extras.indexOf(c) === -1) extras.push(c);
  const list = [];
  for (const c of main) (viewsOf(c).size ? list : out.missing).push(c);
  const primary = ZIWU_PRIMARY_VIEW[id] || 'front';
  const order = [primary].concat(ZIWU_VIEWS.filter((v) => v !== primary));
  const runLen = (i, v) => {
    let n = 0;
    while (i + n < list.length && viewsOf(list[i + n]).has(v)) n++;
    return n;
  };
  for (let i = 0; i < list.length;) {
    let best = null;
    let bn = 0;
    for (const v of order) {
      const n = runLen(i, v);
      if (n > bn) { best = v; bn = n; }
    }
    out.segs.push({ view: best, codes: list.slice(i, i + bn), a: 0, b: 1 });
    i += bn;
  }
  for (const c of extras) {
    const vs = viewsOf(c);
    if (!vs.size) { out.missing.push(c); continue; }
    const seg = out.segs.find((s) => vs.has(s.view));
    if (seg) seg.codes.push(c);
    else out.segs.push({ view: order.find((v) => vs.has(v)), codes: [c], a: 0, b: 1 });
  }
  const W = (data.figureSize && data.figureSize[0]) || 540;
  const H = (data.figureSize && data.figureSize[1]) || 960;
  const lens = out.segs.map((s) => {
    const plan = planFlow(ziwuSegmentRoute(data, id, s), W, H);
    return plan.chains.filter((c) => c.side === plan.labelSide && c.seq === 0).reduce((acc, c) => acc + c.total, 0);
  });
  const sum = lens.reduce((acc, l) => acc + l, 0);
  const floor = Math.max(sum * 0.12, 1);
  const ws = lens.map((l) => Math.max(l, floor));
  const tot = ws.reduce((acc, l) => acc + l, 0) || 1;
  let acc = 0;
  out.segs.forEach((s, k) => {
    s.a = acc / tot;
    acc += ws[k];
    s.b = k === out.segs.length - 1 ? 1 : acc / tot;
  });
  return out;
}

/**
 * #1858 走一圈某一段的路線（buildRoute 只取這一段的穴位）。連不成線的穴位（單點，或被斷點隔開）補一條幾乎零長度的
 * 小路線，光點照樣在那一穴出現、亮起並標名字。
 */
export function ziwuSegmentRoute(data, id, seg) {
  const r = buildRoute(data, id, seg.view, { codes: seg.codes });
  const covered = new Set();
  for (const p of r.paths) for (const q of p) if (q.code) covered.add(q.code);
  const bilateral = BILATERAL_VIEWS.indexOf(seg.view) !== -1 && r.dots.some((d, i) => r.dots.some((e, j) => j !== i && e.code === d.code));
  const seen = new Set();
  for (const d of r.dots) {
    const key = d.code + '@' + d.x + ',' + d.y;
    if (covered.has(d.code) || seen.has(key)) continue;
    seen.add(key);
    const a = { code: d.code, x: d.x, y: d.y };
    r.chains.push([a]);
    r.paths.push([a, { code: '', x: d.x + 0.0005, y: d.y }]);
    r.sides.push(bilateral ? (d.x < 0.5 ? 'L' : 'R') : '');
    r.seqs.push(0);
  }
  return r;
}

/** 這一輪在哪一段：進度 p（0–1）落在第幾段。 */
export function ziwuSegmentAt(walk, p) {
  const segs = walk.segs;
  for (let i = 0; i < segs.length; i++) if (p < segs[i].b) return i;
  return Math.max(0, segs.length - 1);
}

/** 這條經在哪幾張全身圖上有穴位／路線；走一圈起點所在的視圖排第一，其餘依 正面、背面、側面。沒有資料時回傳空陣列。 */
export function ziwuViewsFor(data, id) {
  const walk = ziwuWalk(data, id);
  const used = new Set(walk.segs.map((s) => s.view));
  const has = ZIWU_VIEWS.filter((v) => used.has(v) || buildRoute(data, id, v).chains.length > 0);
  if (!has.length) return [];
  const first = walk.segs.length ? walk.segs[0].view : has[0];
  return [first].concat(has.filter((v) => v !== first));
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

/** 一條經絡在 1× 速度下流完的毫秒數（十二條約 84 秒走完一圈）。 */
export const ZIWU_MS_PER_MERIDIAN = 7000;

/**
 * 子午流注走一圈的播放器（不碰 DOM，方便測試）：
 * env = { now(), setInterval(fn, ms), clearInterval(id), onChange(state, kind) }，kind 為 'frame'（流光前進）或 'step'（換了時辰、播放狀態或速度）。
 * state = { index, progress（0–1，目前這條流到哪）, playing, speed }。播放時一條流完就自動銜接下一個時辰，十二條繞完再回到寅時（循環）。
 * stop() 一定會清掉計時器；離開子午流注或換頁時呼叫，不會殘留計時器。
 * #2073 重播本經：replayCurrent() 只播目前這一條，從起點流到終點（progress = 1）就停在同一條、不接下一個時辰；
 * 之後按 ▶ 走一圈會從這一條起點重新開始並照常往下銜接。走一圈／上一時辰／下一時辰／跳到某時辰都會清掉只播本經的狀態。
 */
export function createZiwuPlayer(env, startIndex) {
  const st = { index: ziwuStep(startIndex || 0, 0), progress: 0, playing: false, speed: 1 };
  let timer = null;
  let last = 0;
  let one = false; // #2073 重播本經：只播目前這一條，流完就停
  const emit = (kind) => { if (env.onChange) env.onChange(Object.assign({}, st), kind); };
  const clear = () => {
    if (timer !== null) { env.clearInterval(timer); timer = null; }
  };
  const tick = () => {
    const t = env.now();
    const dt = Math.max(0, Math.min(t - last, 500)); // 分頁被凍結後回來不要一次跳好幾條
    last = t;
    st.progress += dt * st.speed / ZIWU_MS_PER_MERIDIAN;
    if (one && st.progress >= 1) { // #2073 本經流完：停在同一條的終點
      st.progress = 1;
      st.playing = false;
      one = false;
      clear();
      emit('step');
      return;
    }
    let stepped = false;
    while (st.progress >= 1) {
      st.progress -= 1;
      st.index = ziwuStep(st.index, 1);
      stepped = true;
    }
    emit(stepped ? 'step' : 'frame');
  };
  const api = {
    state: () => Object.assign({}, st),
    isTimerActive: () => timer !== null,
    play() {
      if (st.playing) return;
      one = false;
      if (st.progress >= 1) st.progress = 0; // #2073 重播本經停在終點後，走一圈從這一條起點重新開始
      st.playing = true;
      last = env.now();
      timer = env.setInterval(tick, 40);
      emit('step');
    },
    pause() {
      if (!st.playing) return;
      st.playing = false;
      clear();
      emit('step');
    },
    toggle() { if (st.playing) api.pause(); else api.play(); },
    /** #2073 重播本經：目前這一條從起點重流，流完停在同一條。播放中（走一圈或重播本經）按也一樣從頭重播本經。 */
    replayCurrent() {
      one = true;
      st.progress = 0;
      last = env.now();
      if (!st.playing) {
        st.playing = true;
        timer = env.setInterval(tick, 40);
      }
      emit('step');
    },
    isReplayOne: () => one,
    goto(i) { one = false; st.index = ziwuStep(i, 0); st.progress = 0; if (st.playing) last = env.now(); emit('step'); },
    next() { api.goto(st.index + 1); },
    prev() { api.goto(st.index - 1); },
    setSpeed(s) { st.speed = s === 2 ? 2 : 1; emit('step'); },
    stop() {
      const was = st.playing;
      st.playing = false;
      clear();
      if (was) emit('step');
    }
  };
  return api;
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

/** 1–4 對應上方四個分頁：穴位、子午流注、經絡規則、神經（原本的「依經絡」「依部位」合併成「穴位」）。 */
export const TAB_KEYS = { 1: 'points', 2: 'ziwu', 3: 'rules', 4: 'nerves' };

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

/** 回首頁時讓首頁 BBS 選單游標停在 (J) 經絡穴位：離開 /meridian 前寫入，首頁 bbs-nav.js 讀一次就清掉。 */
export const HOME_CURSOR_KEY = 'bbs-home-cursor';
export function rememberHomeCursor(storage, key) {
  try { if (storage) storage.setItem(HOME_CURSOR_KEY, key); } catch (e) { /* 無痕模式或被封鎖 */ }
}

/* ───────────── 以下是畫面（瀏覽器才跑） ───────────── */

function mount(doc, win) {
  const $ = (sel) => doc.querySelector(sel);
  const shell = $('[data-mer-shell]');
  const listView = $('[data-mer-list-view]');
  const detailView = $('[data-mer-detail-view]');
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
  const backZiBtn = $('[data-mer-back-ziwu]');
  const backListBtn = $('[data-mer-back]');
  const backZiKeyHint = $('[data-mer-keys-back-ziwu]');
  const escListKeyHint = $('[data-mer-keys-esc-list]');
  const sibTitle = $('[data-mer-sib-title]');
  const sibList = $('[data-mer-sib-list]');
  const prevBtn = $('[data-mer-prev]');
  const nextBtn = $('[data-mer-next]');
  const field = (n) => doc.querySelector('[data-d="' + n + '"]');
  const zView = $('[data-mer-ziwu-view]');
  const rView = $('[data-mer-rules-view]');
  const rScroll = $('[data-r-scroll]');
  const nView = $('[data-mer-nerves-view]');
  const nScroll = $('[data-n-scroll]');
  const nBody = $('[data-mer-nerves-body]');
  const zStage = $('[data-z-stage]');
  const zFig = $('[data-z-fig]');
  const zImg = $('[data-z-img]');
  const zSvg = $('[data-z-svg]');
  const zViewsEl = $('[data-z-views]');
  const zGrid = $('[data-z-grid]');
  const zPlayBtn = $('[data-z-play]');

  // 經絡線與穴位點常駐；這個開關只控制沿經絡流動的光點（舊的 meridian-route 設定沿用）
  let showFlow = true;
  try { showFlow = win.localStorage.getItem('meridian-route') !== 'off'; } catch (e) { /* 無痕模式 */ }

  const state = {
    data: null, mode: 'meridian', key: '', query: '', shown: [], byCode: new Map(),
    preferredView: null, // 使用者最後點選的人體圖視角；換穴位時盡量留在這個視角
    explicitView: false, // 詳情頁內親手點過視角（或按 [V]）；回清單後重設，依部位再進來仍先開特寫
    code: null, view: null, fromList: false, fromZiwu: false, listTop: 0, chipsMer: null, // chipsMer：目前左欄快捷清單的群組 key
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

  /** 切換上方分頁：points（穴位）回清單並保留目前的依經絡／依部位篩選，ziwu／rules 開對應頁。 */
  function switchTab(tab) {
    if (tab === 'ziwu') {
      if (!zView.hidden) return;
      state.fromList = true;
      win.location.hash = '#/ziwu';
      return;
    }
    if (tab === 'nerves') {
      if (nView && !nView.hidden) return;
      state.fromList = true;
      win.location.hash = '#/nerves';
      return;
    }
    if (tab === 'rules') {
      if (rView && !rView.hidden) return;
      state.rulesFromList = !detailView.hidden ? state.fromList : true;
      win.location.hash = '#/rules';
      return;
    }
    const onList = !listView.hidden;
    if (!onList) {
      // 從子午流注／經絡規則回到穴位清單：重畫分類與清單，右上計數從「經絡規則」等字樣還原成穴數
      renderChips();
      renderList();
    }
    if (!onList) {
      state.fromZiwu = false;
      win.history.replaceState(null, '', win.location.pathname + win.location.search);
      route();
      listScroll.scrollTop = state.listTop || 0;
      paintCursor(state.cursorOn);
    }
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
    setText('handout', p.handout ? '[' + p.handout + ']' : '');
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


  /* ── #1843 子午流注：十二時辰走一圈 ── */
  const z = { active: false, idx: -1, nowIdx: -1, view: null, manual: null, avail: [], walk: null, seg: 0, plan: null, u: 1, W: 540, H: 960, dims: state.dims, swap: 0, figW: 540, figH: 960 };
  const zField = (n) => doc.querySelector('[data-z="' + n + '"]');
  const zSet = (n, text) => { const el = zField(n); if (el && el.textContent !== text) el.textContent = text; };

  const player = createZiwuPlayer({
    now: () => win.performance.now(),
    setInterval: (f, ms) => win.setInterval(f, ms),
    clearInterval: (id) => win.clearInterval(id),
    onChange: (s, kind) => zOnChange(s, kind)
  }, 0);

  function zRefreshNow() {
    const i = ziwuIndexForHour(new win.Date().getHours());
    if (i === z.nowIdx) return false;
    z.nowIdx = i;
    zMarkGrid(player.state());
    return true;
  }

  function zRenderGrid() {
    zGrid.innerHTML = ZIWU.map((e) => '<button type="button" class="mer-z-cell" data-zi="' + e.idx + '" aria-label="' + e.branch + '時 ' + ziwuRange(e) + ' ' + esc(e.short) + '經">'
      + '<span class="mer-z-c1"><b>' + e.branch + '</b> ' + esc(e.short) + '</span><span class="mer-z-c2">' + ziwuRangeShort(e) + '</span></button>').join('');
  }

  function zMarkGrid(s) {
    zGrid.querySelectorAll('.mer-z-cell').forEach((c) => {
      const i = Number(c.getAttribute('data-zi'));
      c.classList.toggle('is-on', i === s.index);
      c.classList.toggle('is-now', i === z.nowIdx);
      c.setAttribute('aria-pressed', String(i === s.index));
    });
    const rp = $('[data-z-replay]');
    if (rp) rp.classList.toggle('is-on', !!s.playing && player.isReplayOne());
    const isNow = s.index === z.nowIdx;
    const tag = zField('nowtag');
    if (tag) tag.hidden = !isNow;
    const nowBtn = $('[data-z-now]');
    if (nowBtn) nowBtn.disabled = isNow;
  }

  function zRenderViews() {
    zViewsEl.innerHTML = z.avail.map((v) => {
      const info = viewInfo(v);
      return '<button type="button" role="tab" class="mer-view-btn' + (v === z.view ? ' is-on' : '') + '" aria-selected="' + (v === z.view)
        + '" data-view="' + esc(v) + '">' + esc(info ? info.name : v) + '</button>';
    }).join('');
  }

  function zLayout() {
    const cs = win.getComputedStyle(zStage);
    const bw = zStage.clientWidth - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight);
    const bh = zStage.clientHeight - parseFloat(cs.paddingTop) - parseFloat(cs.paddingBottom);
    const sz = fitSize(bw, bh, z.figW, z.figH);
    if (!sz.w) return;
    zFig.style.width = sz.w + 'px';
    zFig.style.height = sz.h + 'px';
    zDraw();
  }

  /** 畫目前這條經的平滑曲線（暗底線）、亮起的流光線、流光亮頭與淡顯的穴位點；之後每一格只改亮起的長度。 */
  function zDraw() {
    z.plan = null;
    const e = ZIWU[z.idx];
    if (!e || !z.view || !state.data) { zSvg.innerHTML = ''; return; }
    const W = z.figW;
    const H = z.figH;
    const shownW = parseFloat(zFig.style.width) || W;
    const u = W / shownW;
    zSvg.setAttribute('viewBox', '0 0 ' + W + ' ' + H);
    const route = buildRoute(state.data, e.id, z.view);
    const seg = !z.manual && z.walk ? z.walk.segs[z.seg] : null; // #1858 自動換視圖時，流光只走這一段；手動選視圖就走這張圖上整條線
    let out = '';
    for (const chain of route.paths) {
      const px = chain.map((c) => ({ x: c.x * W, y: c.y * H }));
      const d = smoothPath(px, 1);
      // #1845 只留極細半透明參考線；不畫隨進度填滿的粗黃線
      out += '<path class="mer-line-bg" d="' + d + '" style="stroke-width:' + (2.2 * u).toFixed(2) + '"/>'
        + '<path class="mer-z-base" d="' + d + '" style="stroke-width:' + (1 * u).toFixed(2) + '"/>';
    }
    const seen = new Set();
    for (const dt of route.dots) {
      const key = dt.code + '@' + dt.x + ',' + dt.y;
      if (seen.has(key)) continue;
      seen.add(key);
      out += '<circle class="mer-z-dot" data-hk="' + esc(flowHitKey(dt.code, dt.x * W, dt.y * H)) + '" cx="' + (dt.x * W).toFixed(1) + '" cy="' + (dt.y * H).toFixed(1) + '" r="' + (2.8 * u).toFixed(2)
        + '" style="stroke-width:' + (0.9 * u).toFixed(2) + '"/>';
    }
    z.plan = planFlow(seg && seg.view === z.view ? ziwuSegmentRoute(state.data, e.id, seg) : route, W, H);
    z.u = u;
    z.W = W;
    z.H = H;
    out += flowMarkup(z.plan, u);
    zSvg.innerHTML = out;
    zUpdateFrame(player.state());
  }

  /** 每一格：光點位置、經過的穴位亮起與穴名標籤（閒置時只顯示整條細參考線與穴位點，開始播放才從起點流）。 */
  function zUpdateFrame(s) {
    const active = s.playing || s.progress > 0; // #2073 重播本經停在 progress = 1 時保留流完的畫面
    // #1858 光點走到哪一段，就切到有這一段穴位的視圖；閒置時顯示起點所在的視圖
    if (!z.manual && z.walk && z.walk.segs.length) {
      const k = active ? ziwuSegmentAt(z.walk, s.progress) : 0;
      if (k !== z.seg) { zSwitchSeg(k); return; }
    }
    if (!z.plan) return;
    const seg = !z.manual && z.walk ? z.walk.segs[z.seg] : null;
    if (seg && seg.view === z.view) {
      const span = Math.max(seg.b - seg.a, 0.001);
      const q = active ? Math.max(0, Math.min(1, (s.progress - seg.a) / span)) : 10;
      applyFlowFrame(zSvg, z.plan, flowFrame(z.plan, q, Math.min(1, 0.1 / span)), z.u, z.W, z.H);
      return;
    }
    applyFlowFrame(zSvg, z.plan, flowFrame(z.plan, active ? s.progress : 2, 0.1), z.u, z.W, z.H);
  }

  /** 換到走一圈的第 k 段：視圖分頁同步高亮，圖淡出再淡入。 */
  function zSwitchSeg(k) {
    const seg = z.walk.segs[k];
    z.seg = k;
    z.plan = null; // 換圖期間先不更新，換好再畫
    if (seg.view !== z.view || !zImg.getAttribute('data-file')) {
      z.view = seg.view;
      zRenderViews();
      zShowView(seg.view, true);
    } else {
      zDraw();
    }
  }

  async function zShowView(viewId, fade) {
    z.view = viewId;
    const v = viewInfo(viewId);
    const file = v && v.file;
    if (!file) return;
    const token = ++z.swap;
    if (zImg.getAttribute('data-file') === file) { markDarkFigure(zFig, zStage, file); zFig.classList.remove('is-swap'); zLayout(); return; }
    // #1858 自動換視圖：舊圖淡出、換好新圖與路線再淡入（圖已預載，幾乎不卡）
    const wait = fade && zImg.getAttribute('data-file') ? new Promise((res) => win.setTimeout(res, 100)) : null;
    if (wait) zFig.classList.add('is-swap');
    if (!z.dims.has(file)) await loadImage(file);
    if (wait) await wait;
    if (token !== z.swap) return;
    const dm = z.dims.get(file);
    if (dm) { z.figW = dm.w; z.figH = dm.h; }
    zImg.setAttribute('data-file', file);
    zImg.src = FIGURE_BASE + file;
    markDarkFigure(zFig, zStage, file);
    zLayout();
    if (zImg.decode) { try { await zImg.decode(); } catch (err) { /* 解不開就直接顯示 */ } }
    if (token === z.swap) zFig.classList.remove('is-swap');
  }

  function zRenderCard(s) {
    const e = ZIWU[s.index];
    const nx = ziwuHandover(s.index);
    zSet('time', e.branch + '時 ' + ziwuRange(e));
    zSet('name', e.full);
    zSet('code', e.id);
    zSet('dir', ziwuDirection(e));
    zSet('next', '交接 → ' + nx.branch + '時 ' + nx.short + '經');
    zImg.alt = e.full + '循行路線';
    doc.title = e.branch + '時 ' + e.full + '｜子午流注';
  }

  function zRenderControls(s) {
    zPlayBtn.textContent = s.playing ? '⏸ 暫停' : '▶ 走一圈';
    zPlayBtn.setAttribute('aria-pressed', String(s.playing));
    zPlayBtn.classList.toggle('is-on', s.playing);
    doc.querySelectorAll('[data-z-speed]').forEach((b) => {
      const on = Number(b.getAttribute('data-z-speed')) === s.speed;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-pressed', String(on));
    });
  }

  function zOnChange(s, kind) {
    if (!z.active || !state.data) return;
    zRefreshNow();
    if (kind === 'frame' && s.index === z.idx) { zUpdateFrame(s); return; }
    const changed = s.index !== z.idx;
    z.idx = s.index;
    zRenderCard(s);
    zRenderControls(s);
    zMarkGrid(s);
    if (changed) {
      z.manual = null;
      z.walk = ziwuWalk(state.data, ZIWU[s.index].id);
      z.seg = 0;
      z.avail = ziwuViewsFor(state.data, ZIWU[s.index].id); // #1858 起點所在的視圖排第一，剛選到這個時辰就先顯示它
      z.view = z.avail[0] || null;
      zRenderViews();
      for (const sg of z.walk.segs) { // 預載這條經會經過的圖，走一圈換圖時不會卡
        const vi = viewInfo(sg.view);
        if (vi && vi.file && !z.dims.has(vi.file)) loadImage(vi.file);
      }
      if (z.view) zShowView(z.view); else { zSvg.innerHTML = ''; z.plan = null; }
    } else {
      zUpdateFrame(s);
    }
  }

  function enterZiwu(zh) {
    z.active = true;
    zRefreshNow();
    zRenderGrid();
    countEl.textContent = '十二時辰';
    const want = zh.id ? ZIWU.findIndex((e) => e.id === zh.id) : z.nowIdx;
    z.idx = -1; // 強制整張重畫
    player.stop();
    player.goto(want);
    zMarkGrid(player.state());
  }

  function leaveZiwu() {
    player.stop();
    z.active = false;
    zView.hidden = true;
    if (state.data) updateCount();
    doc.title = '經絡穴位｜Oki Reef';
  }

  function zOpenMeridian() {
    const e = ZIWU[z.idx];
    const mer = (state.data.meridians || []).find((m) => m.id === e.id);
    const first = mer ? orderedCodes(mer.codes)[0] : null;
    if (!first) return;
    win.history.replaceState(null, '', win.location.pathname + win.location.search + '#/ziwu/' + e.id); // 從詳情按上一頁回到這一條
    state.mode = 'meridian';
    state.key = e.id;
    state.query = '';
    searchEl.value = '';
    renderChips();
    renderList();
    state.fromList = true;
    state.fromZiwu = true; // #1861 詳情頁多一顆「回十二時辰」
    win.location.hash = '#/' + encodeURIComponent(first);
  }

  zGrid.addEventListener('click', (e) => {
    const c = e.target.closest('[data-zi]');
    if (!c) return;
    const i = Number(c.getAttribute('data-zi'));
    if (i === player.state().index) zReplayCurrent(); // #2073 再點一次目前的時辰：重播本經
    else player.goto(i);
  });
  zViewsEl.addEventListener('click', (e) => {
    const v = e.target.closest('[data-view]');
    if (!v) return;
    // #1858 播放中手動點視圖：停止自動換視圖，這個時辰剩下的時間都在使用者選的視圖走整條線；下一個時辰再從起點的視圖開始
    z.manual = v.getAttribute('data-view');
    z.view = z.manual;
    zRenderViews();
    zShowView(z.manual);
  });
  /** #2073 重播本經：回到這一條起點的視圖，自動換視圖重新開始。 */
  function zReplayCurrent() {
    z.manual = null;
    player.replayCurrent();
    if (z.walk && z.walk.segs.length && (z.seg !== 0 || z.view !== z.walk.segs[0].view)) zSwitchSeg(0); // 手動選過別的視圖時也回到起點視圖
  }
  zPlayBtn.addEventListener('click', () => player.toggle());
  const zReplayBtn = $('[data-z-replay]');
  if (zReplayBtn) zReplayBtn.addEventListener('click', zReplayCurrent);
  $('[data-z-prev]').addEventListener('click', () => player.prev());
  $('[data-z-next]').addEventListener('click', () => player.next());
  $('[data-z-now]').addEventListener('click', () => { zRefreshNow(); player.goto(z.nowIdx); });
  doc.querySelectorAll('[data-z-speed]').forEach((b) => b.addEventListener('click', () => player.setSpeed(Number(b.getAttribute('data-z-speed')))));
  $('[data-z-go]').addEventListener('click', zOpenMeridian);
  $('[data-mer-ziwu-open]').addEventListener('click', () => {
    state.fromList = true;
    win.location.hash = '#/ziwu';
  });
  win.addEventListener('pagehide', () => player.stop());
  doc.addEventListener('visibilitychange', () => {
    if (!z.active) return;
    if (doc.hidden) player.pause();
    else { zRefreshNow(); zMarkGrid(player.state()); }
  });

  function setMode(mode) {
    shell.setAttribute('data-mode', mode);
    syncTabs();
  }

  /** 1–3 共用頂部三分頁列：依目前畫面（穴位清單、子午流注、經絡規則）移動黃色亮條；穴位詳情是子頁，分頁列隱藏。 */
  const tabsEl = $('[data-mer-tabs]') || $('.mer-mode');
  function syncTabs() {
    const mode = shell.getAttribute('data-mode');
    const cur = mode === 'ziwu' ? 'ziwu' : mode === 'rules' ? 'rules' : mode === 'nerves' ? 'nerves' : 'points';
    if (tabsEl) tabsEl.hidden = mode === 'detail';
    doc.querySelectorAll('.mer-mode [role="tab"]').forEach((b) => {
      const id = b.hasAttribute('data-mer-ziwu-open') ? 'ziwu' : b.hasAttribute('data-mer-rules-open') ? 'rules' : b.hasAttribute('data-mer-nerves-open') ? 'nerves' : 'points';
      const on = mode !== 'detail' && id === cur;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-selected', String(on));
    });
  }

  /** 回首頁前記下首頁游標要停在 (J)。 */
  function goHome() {
    let store = null;
    try { store = win.sessionStorage; } catch (e) { /* 略過 */ }
    rememberHomeCursor(store, 'j');
    win.location.href = '/';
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

  /* ── 神經速查分頁 ── */
  function enterNerves() {
    if (nBody && !nBody.firstChild) nBody.innerHTML = nervesHtml(state.data);
    countEl.textContent = '神經速查';
    doc.title = '神經速查｜經絡穴位';
    if (nScroll) nScroll.scrollTop = state.nervesTop || 0;
  }

  function leaveNerves() {
    if (nScroll) state.nervesTop = nScroll.scrollTop;
    nView.hidden = true;
  }

  /* ── 神經走向示意圖 ── */
  const nerveByName = new Map(NERVE_GROUPS.flatMap((g) => g.nerves).map((n) => [n.name, n]));

  function nerveViewInfo(viewId) {
    return ((state.data && state.data.views) || []).find((v) => v.id === viewId) || null;
  }

  /** 展開時才建立：視角切換按鈕（有多個視角時）＋裁切框＋人體圖＋SVG（神經線、反射虛線與可點的穴位點、穴名）。 */
  function buildNerveDiagram(box, name) {
    const dg = NERVE_DIAGRAMS[name];
    const nerve = nerveByName.get(name);
    if (!dg || !nerve) return;
    const views = nerveDiagramViews(dg);
    box.dataset.nerveViewIndex = '0';
    let tabs = '';
    if (views.length > 1) {
      tabs = '<div class="mer-n-views" role="tablist" aria-label="' + esc(name + '走向圖視角') + '">'
        + views.map((v, i) => {
          const info = nerveViewInfo(v.view);
          const label = v.label || (info && info.name) || v.view;
          return '<button type="button" class="mer-n-view-btn" role="tab" data-nerve-view="' + i + '" aria-selected="' + (i === 0) + '">' + esc(label) + '</button>';
        }).join('') + '</div>';
    }
    box.innerHTML = tabs + '<div class="mer-n-diag-view"></div>';
    renderNerveDiagramView(box, name);
  }

  function nerveDiagramCurrentView(box, name) {
    const views = nerveDiagramViews(NERVE_DIAGRAMS[name]);
    const i = Math.max(0, Math.min(views.length - 1, Number(box.dataset.nerveViewIndex || 0)));
    return views[i];
  }

  /** 依目前選的視角重畫人體圖、說明與圖例。 */
  function renderNerveDiagramView(box, name) {
    const dg = nerveDiagramCurrentView(box, name);
    const nerve = nerveByName.get(name);
    const view = dg && nerveViewInfo(dg.view);
    const host = box.querySelector('.mer-n-diag-view');
    if (!dg || !nerve || !view || !host) return;
    const crop = dg.crop || [0, 0, 1, 1];
    const cw = crop[2] - crop[0];
    const ch = crop[3] - crop[1];
    const hasReflex = !!(dg.reflexPaths && dg.reflexPaths.length);
    const allViews = nerveDiagramViews(NERVE_DIAGRAMS[name]);
    host.innerHTML = '<figure class="mer-n-fig" style="aspect-ratio:' + cw.toFixed(4) + ' / ' + ch.toFixed(4) + '">'
      + '<img alt="' + esc(name + '走向示意圖（' + view.name + '）') + '" decoding="async" src="' + FIGURE_BASE + esc(view.file) + '"'
      + ' style="width:' + (100 / cw).toFixed(3) + '%;left:' + (-crop[0] / cw * 100).toFixed(3) + '%;top:' + (-crop[1] / ch * 100).toFixed(3) + '%">'
      + '<svg class="mer-n-svg" role="group" aria-label="' + esc(name + '走向與對應穴位') + '"></svg></figure>'
      + '<p class="mer-n-diag-cap">' + esc(view.name) + '｜' + (dg.paths.length ? '發光線＝神經走向，' : '') + (hasReflex ? '粉紅虛線＝反射傳導路徑，' : '') + '圓點＝對應穴位（點穴位可看位置圖）'
      + nerveDiagramLegendHtml(nerveDiagramMarks(state.data, nerve, dg), nerveDiagramUnplotted(state.data, nerve, allViews), hasReflex) + '</p>';
    const fig = host.querySelector('.mer-n-fig');
    fig.dataset.nerveName = name;
    const img = fig.querySelector('img');
    const draw = () => drawNerveDiagram(fig, name);
    if (img.complete && img.naturalWidth) draw();
    img.addEventListener('load', draw);
    if (typeof win.ResizeObserver === 'function') new win.ResizeObserver(draw).observe(fig);
  }

  function switchNerveDiagramView(btn) {
    const box = btn.closest('[data-nerve-diagram-box]');
    const card = btn.closest('.mer-n-card');
    if (!box || !card) return;
    box.dataset.nerveViewIndex = btn.getAttribute('data-nerve-view');
    for (const b of box.querySelectorAll('[data-nerve-view]')) b.setAttribute('aria-selected', String(b === btn));
    renderNerveDiagramView(box, card.getAttribute('data-nerve'));
  }

  function drawNerveDiagram(fig, name) {
    const box = fig.closest('[data-nerve-diagram-box]');
    const dg = box ? nerveDiagramCurrentView(box, name) : NERVE_DIAGRAMS[name];
    const nerve = nerveByName.get(name);
    const img = fig.querySelector('img');
    const svg = fig.querySelector('svg');
    const W = img.naturalWidth;
    const H = img.naturalHeight;
    const shownW = fig.clientWidth;
    if (!dg || !nerve || !W || !H || !shownW) return;
    const crop = dg.crop || [0, 0, 1, 1];
    const cw = crop[2] - crop[0];
    const ch = crop[3] - crop[1];
    fig.style.aspectRatio = (cw * W) + ' / ' + (ch * H);
    const u = (cw * W) / shownW; // 1 螢幕像素 = u 個圖座標
    svg.setAttribute('viewBox', [crop[0] * W, crop[1] * H, cw * W, ch * H].map((v) => v.toFixed(1)).join(' '));
    const gid = 'mer-n-glow-' + dg.view;
    let out = '<defs><filter id="' + gid + '" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="' + (2.2 * u).toFixed(2) + '"/></filter></defs>';
    // 反射調節穴位的粉紅細虛線：先畫在黃色實線底下，免得蓋住神經本體
    for (const path of dg.reflexPaths || []) {
      const d = smoothPath(path.map((c) => ({ x: c[0] * W, y: c[1] * H })), 1);
      out += '<path class="mer-n-reflex-bg" d="' + d + '" style="stroke-width:' + (3 * u).toFixed(2) + '"/>'
        + '<path class="mer-n-reflex-path" d="' + d + '" style="stroke-width:' + (2 * u).toFixed(2) + ';stroke-dasharray:' + (5 * u).toFixed(2) + ' ' + (3.5 * u).toFixed(2) + '"/>';
    }
    for (const path of dg.paths) {
    const d = smoothPath(path.map((c) => ({ x: c[0] * W, y: c[1] * H })), 1);
      out += '<path class="mer-n-nerve-glow" d="' + d + '" filter="url(#' + gid + ')" style="stroke-width:' + (6 * u).toFixed(2) + '"/>'
        + '<path class="mer-n-nerve-bg" d="' + d + '" style="stroke-width:' + (4.2 * u).toFixed(2) + '"/>'
        + '<path class="mer-n-nerve" d="' + d + '" style="stroke-width:' + (2 * u).toFixed(2) + '"/>';
    }
    const marks = nerveDiagramMarks(state.data, nerve, dg);
    // 標籤避讓在「裁切框的螢幕像素」座標上計算
    const scr = marks.map((m) => ({ code: m.code, name: m.name, x: (m.x - crop[0]) / cw * shownW, y: (m.y - crop[1]) / ch * (shownW * ch * H / (cw * W)) }));
    const shownH = shownW * (ch * H) / (cw * W);
    const fs = Math.max(12, Math.min(15, shownW / 24));
    const labels = placeNerveLabels(scr, shownW, shownH, fs);
    marks.forEach((m, i) => {
      const cx = m.x * W;
      const cy = m.y * H;
      const L = labels[i];
      const ln = NERVE_DIAGRAM_LABEL_NUDGE[dg.view + '|' + m.code + '|' + m.x.toFixed(4)];
      const lx = crop[0] * W + (L.lx + (ln ? ln[0] * fs : 0)) * u;
      const ly = crop[1] * H + (L.ly + (ln ? ln[1] * fs : 0)) * u;
      out += '<g class="mer-n-mark' + (m.rel === 'reflex' ? ' mer-n-mark-reflex' : ' mer-n-mark-direct') + '" data-nerve-rel="' + m.rel + '" data-nerve-point="' + esc(m.code) + '" role="button" tabindex="0" aria-label="' + esc(m.name + '，看位置圖') + '">'
        + '<title>' + esc(m.name) + '</title>'
        + '<circle class="mer-n-mark-hit" cx="' + cx.toFixed(1) + '" cy="' + cy.toFixed(1) + '" r="' + (13 * u).toFixed(2) + '"/>'
        + '<circle class="mer-n-mark-ring" cx="' + cx.toFixed(1) + '" cy="' + cy.toFixed(1) + '" r="' + (6.5 * u).toFixed(2) + '" style="stroke-width:' + (1.2 * u).toFixed(2) + '"/>'
        + '<circle class="mer-n-mark-dot" cx="' + cx.toFixed(1) + '" cy="' + cy.toFixed(1) + '" r="' + ((m.rel === 'reflex' ? 4.2 : 3.6) * u).toFixed(2) + '" style="stroke-width:' + ((m.rel === 'reflex' ? 2 : 1.2) * u).toFixed(2) + '"/>'
        + '<text class="mer-n-mark-label" x="' + lx.toFixed(1) + '" y="' + ly.toFixed(1) + '" text-anchor="' + L.anchor
        + '" style="font-size:' + (fs * u).toFixed(2) + 'px;stroke-width:' + (3.2 * u).toFixed(2) + '">' + esc(m.name) + '</text></g>';
    });
    svg.innerHTML = out;
  }

  function toggleNerveDiagram(btn) {
    const card = btn.closest('.mer-n-card');
    const box = card && card.querySelector('[data-nerve-diagram-box]');
    if (!box) return;
    const open = btn.getAttribute('aria-expanded') !== 'true';
    btn.setAttribute('aria-expanded', String(open));
    btn.textContent = open ? NERVE_DIAGRAM_CLOSE_LABEL : NERVE_DIAGRAM_OPEN_LABEL;
    if (open && !box.firstChild) buildNerveDiagram(box, btn.getAttribute('data-nerve-diagram'));
    box.hidden = !open;
    if (open) {
      const fig = box.querySelector('.mer-n-fig');
      if (fig) drawNerveDiagram(fig, btn.getAttribute('data-nerve-diagram'));
    }
  }

  /** 點神經卡上的穴位：進該穴位詳情，上一頁／「◀ 回清單」回到神經頁原本的捲動位置。 */
  function openNervePoint(code) {
    if (!state.byCode.has(code)) return;
    state.fromList = true;
    state.fromZiwu = false;
    win.location.hash = '#/' + encodeURIComponent(code);
  }

  /** 點經絡名稱：切到依經絡，顯示那條經絡的穴位清單。 */
  function openMeridianList(id) {
    if (!(state.data.meridians || []).some((m) => m.id === id)) return;
    state.mode = 'meridian';
    state.key = id;
    state.query = '';
    searchEl.value = '';
    state.listTop = 0;
    renderChips();
    renderList();
    state.fromList = true;
    win.location.hash = '';
  }

  function route() {
    if (!state.data) return;
    applyLegacyTab();
    if (isNervesHash(win.location.hash) && nView) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      if (!zView.hidden) leaveZiwu();
      if (!rView.hidden) leaveRules();
      listView.hidden = true;
      detailView.hidden = true;
      nView.hidden = false;
      setMode('nerves');
      state.fromZiwu = false;
      enterNerves();
      return;
    }
    if (nView && !nView.hidden) leaveNerves();
    if (isRulesHash(win.location.hash)) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      if (!zView.hidden) leaveZiwu();
      listView.hidden = true;
      detailView.hidden = true;
      rView.hidden = false;
      setMode('rules');
      state.fromZiwu = false;
      enterRules();
      return;
    }
    if (!rView.hidden) leaveRules();
    const zh = parseZiwuHash(win.location.hash);
    if (zh) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      listView.hidden = true;
      detailView.hidden = true;
      zView.hidden = false;
      setMode('ziwu');
      state.fromZiwu = false;
      enterZiwu(zh);
      return;
    }
    if (!zView.hidden) leaveZiwu();
    const code = parseHash(win.location.hash);
    if (code) {
      if (listView.hidden === false) state.listTop = listScroll.scrollTop;
      listView.hidden = true;
      detailView.hidden = false;
      setMode('detail');
      if (backZiBtn) backZiBtn.hidden = !state.fromZiwu;
      if (backListBtn) backListBtn.hidden = !!state.fromZiwu; // 從十二時辰進來只留「◀ 回十二時辰」
      if (backZiKeyHint) backZiKeyHint.hidden = !state.fromZiwu; // 底部提示列改顯示 [Esc / T] 回十二時辰
      if (escListKeyHint) escListKeyHint.hidden = !!state.fromZiwu;
      renderDetail(code);
    } else {
      detailView.hidden = true;
      listView.hidden = false;
      setMode('list');
      state.explicitView = false;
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

  /** #1861 從子午流注進來的詳情頁按「回清單」：直接回該經絡的穴位清單（不是回十二時辰）。 */
  function leaveToList() {
    if (!state.fromZiwu) { leaveDetail(); return; }
    state.fromZiwu = false;
    win.history.replaceState(null, '', win.location.pathname + win.location.search);
    route();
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
    win.location.hash = '#/' + encodeURIComponent(btn.getAttribute('data-code'));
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
    if (listView.hidden) switchTab('points'); // 從子午流注／經絡規則點回 1 穴位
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

  // 「◀ 首頁」連結回首頁時也記住游標
  const homeLink = $('[data-mer-home]');
  if (homeLink) homeLink.addEventListener('click', () => {
    let store = null;
    try { store = win.sessionStorage; } catch (e) { /* 略過 */ }
    rememberHomeCursor(store, 'j');
  });

  backListBtn.addEventListener('click', leaveToList);
  if (backZiBtn) backZiBtn.addEventListener('click', leaveDetail); // history.back() 回到 #/ziwu/經絡
  if (jumpPrev) jumpPrev.addEventListener('click', () => stepJump(-1));
  if (jumpNext) jumpNext.addEventListener('click', () => stepJump(1));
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
    state.explicitView = true; // 部位模式下也能切到全身「正面／背面」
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
    if (detailView.hidden && zView.hidden) {
      const onNerves = !!(nView && !nView.hidden);
      const onRules = !!(rView && !rView.hidden) || onNerves;
      const docScroll = onNerves ? nScroll : rScroll;
      const onList = !onRules && !!listView && !listView.hidden;
      if (isTyping(e.target) || isTyping(doc.activeElement) || overlayOpen()) return;
      const k = e.key;
      if (onRules && (k === 'ArrowLeft' || k === 'Left' || k === 'Escape' || k === 'Esc')) {
        // 經絡規則是第 3 個分頁：←／Esc 與清單一樣回首頁
        if (e.shiftKey) return;
        e.preventDefault();
        goHome();
        return;
      }
      if (onRules && docScroll) {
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
      if (TAB_KEYS[k] && !e.shiftKey && (onList || onRules)) {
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
      // #1932 穴位清單頁按 ← 回首頁；規則頁、輸入框裡與浮層開著時不動作
      if (k !== 'ArrowLeft' && k !== 'Left') return;
      if (e.shiftKey) return;
      e.preventDefault();
      goHome();
      return;
    }
    if (isTyping(e.target)) return;
    if (!zView.hidden) {
      if (TAB_KEYS[e.key] && e.key !== '2') { e.preventDefault(); switchTab(TAB_KEYS[e.key]); return; }
      // 子午流注：Space 走一圈／暫停、Enter 看此經穴位；焦點在按鈕／連結上時保留原本行為，避免重複觸發
      if (e.key === ' ' || e.key === 'Spacebar' || e.key === 'Space') {
        if (e.shiftKey || focusedControl(e.target)) return;
        e.preventDefault();
        player.toggle();
        return;
      }
      if (e.key === 'Enter') {
        if (focusedControl(e.target)) return;
        e.preventDefault();
        zOpenMeridian();
        return;
      }
      if (e.key === 'r' || e.key === 'R') { e.preventDefault(); zReplayCurrent(); return; } // #2073 [R] 重播本經
      if (e.key === 'ArrowRight') player.next();
      else if (e.key === 'ArrowLeft') player.prev();
      else if (e.key === 'Escape') leaveDetail();
      return;
    }
    if (e.key === 'ArrowRight') goTo(nextBtn.getAttribute('data-code'));
    else if (e.key === 'ArrowLeft') goTo(prevBtn.getAttribute('data-code'));
    else if (e.key === 'Escape' || e.key === 'Esc') { if (state.fromZiwu) leaveDetail(); else leaveToList(); } // 從十二時辰進來：Esc 等同 T 回十二時辰；從清單進來：回清單
    else if (e.key === '[' || e.key === ']') { e.preventDefault(); stepJump(e.key === ']' ? 1 : -1); }
    else if (e.key === 'v' || e.key === 'V') { e.preventDefault(); cycleDetailView(); }
    else if ((e.key === 'f' || e.key === 'F') && routeBtn && !routeBtn.hidden) { e.preventDefault(); routeBtn.click(); }
    else if ((e.key === 't' || e.key === 'T') && !e.shiftKey && backZiBtn && !backZiBtn.hidden
        && !isTyping(doc.activeElement)) {
      // 從十二時辰進來的詳情頁：T 等同按「◀ 回十二時辰」
      e.preventDefault();
      backZiBtn.click();
    }
  });

  /** 穴位詳情按 V：輪流切換目前可選的人體圖視角。 */
  function cycleDetailView() {
    const btns = Array.from(viewsEl.querySelectorAll('[data-view]'));
    if (btns.length < 2) return;
    const i = btns.findIndex((b) => b.classList.contains('is-on'));
    btns[(i + 1) % btns.length].click();
  }
  const rulesOpen = $('[data-mer-rules-open]');
  if (rulesOpen) rulesOpen.addEventListener('click', () => {
    state.rulesFromList = true;
    win.location.hash = '#/rules';
  });
  const nervesOpen = $('[data-mer-nerves-open]');
  if (nervesOpen) nervesOpen.addEventListener('click', () => {
    state.fromList = true;
    win.location.hash = '#/nerves';
  });
  if (nView) nView.addEventListener('click', (e) => {
    const vb = e.target.closest('[data-nerve-view]');
    if (vb) { switchNerveDiagramView(vb); return; }
    const t = e.target.closest('[data-nerve-diagram]');
    if (t) { toggleNerveDiagram(t); return; }
    const b = e.target.closest('[data-nerve-point]');
    if (b) openNervePoint(b.getAttribute('data-nerve-point'));
  });
  if (nView) nView.addEventListener('keydown', (e) => {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    const m = e.target.closest && e.target.closest('.mer-n-mark[data-nerve-point]');
    if (m) { e.preventDefault(); openNervePoint(m.getAttribute('data-nerve-point')); }
  });
  if (rView) rView.addEventListener('click', (e) => {
    const b = e.target.closest('[data-mer-link]');
    if (b) openMeridianList(b.getAttribute('data-mer-link'));
  });
  win.addEventListener('hashchange', route);
  const relayout = () => {
    if (!detailView.hidden) layoutFigure();
    if (!zView.hidden) zLayout();
  };
  if (typeof win.ResizeObserver === 'function') {
    const ro = new win.ResizeObserver(relayout);
    ro.observe(stage);
    ro.observe(zStage);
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

