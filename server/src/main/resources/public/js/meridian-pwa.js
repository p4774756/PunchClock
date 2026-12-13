/**
 * #1811 經絡穴位手機版（PWA）。資料直接讀 /meridian-data/acupoints.json，
 * 這份檔案就是 SysHelper 穴位外掛（plugins/acupoints）用的同一份，建置時共用、不另抄。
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
  return (data.points || []).filter((p) => (!codes || codes.has(p.code)) && matchesQuery(p, o.query));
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

/* ───────────── 以下是畫面（瀏覽器才跑） ───────────── */

function mount(doc, win) {
  const $ = (sel) => doc.querySelector(sel);
  const listView = $('[data-mer-list-view]');
  const detailView = $('[data-mer-detail-view]');
  const listEl = $('[data-mer-list]');
  const emptyEl = $('[data-mer-empty]');
  const loadingEl = $('[data-mer-loading]');
  const countEl = $('[data-mer-count]');
  const searchEl = $('[data-mer-search]');
  const clearEl = $('[data-mer-clear]');
  const chipsEl = $('[data-mer-chips]');
  const offlineEl = $('[data-mer-offline]');
  const installEl = $('[data-mer-install]');

  const state = { data: null, mode: 'meridian', key: '', query: '', shown: [], byCode: new Map(), viewByPoint: new Map(), scrollY: 0 };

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

  function figureHtml(p, group) {
    const view = (state.data.views || []).find((v) => v.id === group.view);
    const file = (view && view.file) || (state.data.figures || {})[group.view];
    if (!file) return '';
    const dots = group.marks.map((m) => '<span class="mer-dot" style="left:' + (m.x * 100).toFixed(2) + '%;top:'
      + (m.y * 100).toFixed(2) + '%"></span>').join('');
    return '<div class="mer-fig"><img src="' + esc(FIGURE_BASE + file) + '" alt="' + esc(p.name + '位置（' + (view ? view.name : group.view) + '）')
      + '" loading="lazy" decoding="async">' + dots + '</div>';
  }

  function renderDetail(code) {
    const p = state.byCode.get(code);
    if (!p) {
      detailView.innerHTML = '<p class="mer-empty">找不到穴位「' + esc(code) + '」。</p><p><a class="mer-back" href="#">◀ 回清單</a></p>';
      return;
    }
    const groups = groupMarks(p.marks);
    const want = state.viewByPoint.get(code);
    const cur = groups.find((g) => g.view === want) || groups[0];
    const viewName = (id) => { const v = (state.data.views || []).find((x) => x.id === id); return v ? v.name : id; };
    const seq = state.shown.length && state.shown.some((x) => x.code === code) ? state.shown : state.data.points;
    const idx = seq.findIndex((x) => x.code === code);
    const prev = idx > 0 ? seq[idx - 1] : null;
    const next = idx >= 0 && idx < seq.length - 1 ? seq[idx + 1] : null;
    const mer = (state.data.meridians || []).find((m) => m.id === p.meridianId);
    const siblings = mer ? mer.codes.map((c) => state.byCode.get(c)).filter(Boolean) : [];
    detailView.innerHTML = ''
      + '<div class="mer-detail-bar"><button type="button" class="mer-back" data-mer-back>◀ 回清單</button>'
      + '<span class="mer-pos">' + (idx >= 0 ? (idx + 1) + ' / ' + seq.length : '') + '</span></div>'
      + '<article class="mer-card">'
      + '<h1 class="mer-d-title"><span class="mer-d-name">' + esc(p.name) + '</span><span class="mer-d-code">' + esc(p.code) + '</span></h1>'
      + '<p class="mer-d-sub"><span class="mer-zhuyin">' + esc(p.zhuyin) + '</span><span class="mer-d-mer">' + esc(p.meridian) + '</span>'
      + (p.handout ? '<span class="mer-tag">[' + esc(p.handout) + ']</span>' : '') + '</p>'
      + '<dl class="mer-d-list"><dt>定位</dt><dd>' + esc(p.loc) + '</dd><dt>主治</dt><dd>' + esc(p.fx) + '</dd></dl>'
      + (groups.length ? '<div class="mer-figs">'
        + (groups.length > 1 ? '<div class="mer-views" role="tablist" aria-label="人體圖">' + groups.map((g) => '<button type="button" role="tab" class="mer-view-btn'
          + (g === cur ? ' is-on' : '') + '" aria-selected="' + (g === cur) + '" data-view="' + esc(g.view) + '">' + esc(viewName(g.view)) + '</button>').join('') + '</div>' : '')
        + figureHtml(p, cur) + '</div>' : '')
      + '</article>'
      + '<nav class="mer-pager" aria-label="上一個／下一個">'
      + (prev ? '<a class="mer-page-btn" href="#/' + encodeURIComponent(prev.code) + '">◀ ' + esc(prev.name) + '</a>' : '<span class="mer-page-btn is-off">◀ 已是第一個</span>')
      + (next ? '<a class="mer-page-btn" href="#/' + encodeURIComponent(next.code) + '">' + esc(next.name) + ' ▶</a>' : '<span class="mer-page-btn is-off">已是最後一個 ▶</span>')
      + '</nav>'
      + (siblings.length ? '<section class="mer-sib"><h2 class="mer-sib-title">' + esc(mer.full) + '（' + siblings.length + ' 穴）</h2><div class="mer-sib-list">'
        + siblings.map((s) => '<a class="mer-sib-chip' + (s.code === code ? ' is-on' : '') + '" href="#/' + encodeURIComponent(s.code) + '">'
          + '<b>' + esc(s.code) + '</b> ' + esc(s.name) + '</a>').join('') + '</div></section>' : '');
  }

  function route() {
    if (!state.data) return;
    const code = parseHash(win.location.hash);
    if (code) {
      if (!listView.hidden) state.scrollY = win.scrollY || 0;
      listView.hidden = true;
      detailView.hidden = false;
      renderDetail(code);
      win.scrollTo(0, 0);
      const p = state.byCode.get(code);
      doc.title = (p ? p.name + ' ' + p.code + '｜' : '') + '經絡穴位';
    } else {
      detailView.hidden = true;
      listView.hidden = false;
      doc.title = '經絡穴位｜Oki Reef';
      win.scrollTo(0, state.scrollY || 0);
    }
  }

  listEl.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-code]');
    if (btn) win.location.hash = '#/' + encodeURIComponent(btn.getAttribute('data-code'));
  });
  chipsEl.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-key]');
    if (!btn) return;
    state.key = btn.getAttribute('data-key');
    renderChips();
    renderList();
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
  detailView.addEventListener('click', (e) => {
    if (e.target.closest('[data-mer-back]')) {
      win.history.pushState(null, '', win.location.pathname + win.location.search);
      route();
      return;
    }
    const v = e.target.closest('[data-view]');
    if (v) {
      const code = parseHash(win.location.hash);
      state.viewByPoint.set(code, v.getAttribute('data-view'));
      renderDetail(code);
    }
  });
  win.addEventListener('hashchange', route);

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
