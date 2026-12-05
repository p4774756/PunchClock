// /meridian 的視角切換條、流光開關，以及右側（手機為底部）側欄：穴位清單，說明卡從上方展開。
// 模特（girl）載入是非同步的，所以每次操作才去取。
import { STUDIO_VIEWS } from './meridian-studio.js';

function el(doc, tag, cls, text) {
  const e = doc.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}

/**
 * 側欄打開時，把模特（canvas）往側欄的反方向挪一半寬／高，讓她落在剩下的空白中央。
 * 桌機：側欄在右，往左挪；手機（窄）：側欄在下，往上挪。
 */
export function sideShift({ narrow, panelW, panelH }) {
  if (narrow) return { x: 0, y: -Math.round((panelH || 0) / 2) };
  return { x: -Math.round((panelW || 0) / 2), y: 0 };
}

/**
 * 側欄內容要展開哪一層。
 * back：按了「回清單」，全部收起。
 * pointOpen：已選穴位，展開說明卡；showPassage 再展開該穴所屬經絡的原文。
 * 沒選穴位但 showPassage：只展開已選經絡的原文（清單上方的「經絡原文」）。
 */
export function sideDetail({ pointOpen, showPassage, back }) {
  if (back) return { detail: false, passage: false };
  if (pointOpen) return { detail: true, passage: !!showPassage };
  if (showPassage) return { detail: true, passage: true };
  return { detail: false, passage: false };
}

let passageModPromise = null;
function loadPassageMod() {
  if (!passageModPromise) passageModPromise = import('./private-team-2f-neijing.js');
  return passageModPromise;
}

function setHidden(node, v) { if (node && node.hidden !== v) node.hidden = v; }

export function mountMeridianControls({ doc, win, host, scene }) {
  const girl = () => {
    const f2 = scene && scene.getFloor2 ? scene.getFloor2() : null;
    return f2 && f2.girl ? f2.girl : null;
  };
  const stop = (ev) => ev.stopPropagation();
  const isNarrow = () => win.innerWidth < 720;

  // ---- 左下角：流光開關（上）＋視角分段條（下）
  const root = el(doc, 'div', 'mc-root');
  root.setAttribute('data-mc-root', '');
  root.addEventListener('pointerdown', stop);

  const flow = el(doc, 'div', 'mc-row mc-flow');
  const flowSwitch = el(doc, 'label', 'mc-switch');
  flowSwitch.title = '開啟後，選中的那條經絡會有光點慢慢流動（預設關閉）';
  const flowInput = el(doc, 'input');
  flowInput.type = 'checkbox';
  flowInput.setAttribute('data-mc-flow', '');
  flowInput.setAttribute('role', 'switch');
  flowSwitch.append(flowInput, el(doc, 'span', 'mc-switch-track'), el(doc, 'span', 'mc-switch-text', '流光'));
  const speeds = el(doc, 'span', 'mc-seg');
  speeds.hidden = true;
  const speedBtns = [['slow', '慢'], ['mid', '中'], ['fast', '快']].map(([id, label]) => {
    const b = el(doc, 'button', 'mc-btn mc-btn-sm', label);
    b.type = 'button';
    b.setAttribute('data-mc-flow-speed', id);
    b.addEventListener('click', () => { const g = girl(); if (g) g.setFlowSpeed(id); paintFlow(); });
    speeds.appendChild(b);
    return [id, b];
  });
  const pauseBtn = el(doc, 'button', 'mc-btn mc-btn-sm', '⏸');
  pauseBtn.type = 'button';
  pauseBtn.hidden = true;
  pauseBtn.setAttribute('data-mc-flow-pause', '');
  pauseBtn.setAttribute('aria-label', '暫停流光');
  function paintFlow() {
    const g = girl();
    const o = g ? g.getFlowOptions() : { enabled: false, paused: false, speed: 'slow' };
    flowInput.checked = !!o.enabled;
    flowInput.setAttribute('aria-checked', o.enabled ? 'true' : 'false');
    speeds.hidden = !o.enabled;
    pauseBtn.hidden = !o.enabled;
    speedBtns.forEach(([id, b]) => b.classList.toggle('is-on', id === o.speed));
    pauseBtn.textContent = o.paused ? '▶' : '⏸';
    pauseBtn.setAttribute('aria-label', o.paused ? '繼續流光' : '暫停流光');
  }
  flowInput.addEventListener('change', () => {
    const g = girl();
    if (!g) { flowInput.checked = false; return; }
    g.setFlowEnabled(flowInput.checked);
    paintFlow();
    scene.markActive();
  });
  pauseBtn.addEventListener('click', () => {
    const g = girl();
    if (!g) return;
    g.setFlowPaused(!g.getFlowOptions().paused);
    paintFlow();
  });
  flow.append(flowSwitch, speeds, pauseBtn);

  const views = el(doc, 'div', 'mc-views');
  views.setAttribute('role', 'group');
  views.setAttribute('aria-label', '視角');
  const viewBtns = STUDIO_VIEWS.map((v) => {
    const b = el(doc, 'button', 'mc-view', v.label);
    b.type = 'button';
    b.setAttribute('data-mc-view', v.id);
    b.addEventListener('click', () => {
      scene.setView(v.id);
      viewBtns.forEach((x) => x.classList.toggle('is-on', x === b));
    });
    views.appendChild(b);
    return b;
  });
  root.append(flow, views);

  // ---- 右側欄（手機：底部抽屜）：穴位清單；說明卡從清單上方展開
  const side = el(doc, 'aside', 'mc-side');
  side.hidden = true;
  side.setAttribute('data-mc-side', '');
  side.setAttribute('aria-label', '穴位清單');
  side.addEventListener('pointerdown', stop);

  const sideHead = el(doc, 'div', 'mc-side-head');
  const title = el(doc, 'h2', 'mc-side-title', '穴位清單');
  const merTextBtn = el(doc, 'button', 'mc-mer-text', '經絡原文');
  merTextBtn.type = 'button';
  merTextBtn.setAttribute('data-mc-meridian-text', '');
  merTextBtn.hidden = true;
  const sideClose = el(doc, 'button', 'mc-side-close', '✕');
  sideClose.type = 'button';
  sideClose.setAttribute('aria-label', '收起側欄');
  sideClose.setAttribute('data-mc-side-close', '');
  sideHead.append(title, merTextBtn, sideClose);

  const hint = el(doc, 'p', 'mc-sheet-hint', '點穴位看說明；腳底穴位鏡頭會轉到下方');

  const detail = el(doc, 'div', 'mc-detail');
  detail.setAttribute('data-mc-detail', '');
  detail.hidden = true;
  const backBtn = el(doc, 'button', 'mc-back', '← 回清單');
  backBtn.type = 'button';
  backBtn.setAttribute('data-mc-back', '');
  const cardSlot = el(doc, 'div', 'mc-card-slot');
  const lookBtn = el(doc, 'button', 'mc-look-text', '看原文');
  lookBtn.type = 'button';
  lookBtn.setAttribute('data-mc-look-text', '');
  lookBtn.setAttribute('aria-expanded', 'false');
  lookBtn.hidden = true;
  const passageEl = el(doc, 'div', 'mc-passage pt-2f-neijing-card');
  passageEl.setAttribute('data-mc-passage', '');
  passageEl.hidden = true;
  const actions = el(doc, 'div', 'mc-detail-actions');
  actions.append(backBtn, lookBtn);
  detail.append(actions, cardSlot, passageEl);

  const listPane = el(doc, 'div', 'mc-pane');
  const sheetList = el(doc, 'div', 'mc-sheet-list');
  sheetList.setAttribute('data-mc-points', '');
  listPane.appendChild(sheetList);
  side.append(sideHead, hint, detail, listPane);

  // 關掉後用來重新打開側欄（左上角不再放重複的「穴位清單」按鈕）
  const toggle = el(doc, 'button', 'mc-side-toggle', '穴位');
  toggle.type = 'button';
  toggle.setAttribute('data-mc-side-toggle', '');
  toggle.setAttribute('aria-label', '打開穴位清單');
  toggle.addEventListener('pointerdown', stop);
  toggle.addEventListener('click', (ev) => { ev.stopPropagation(); openSide(true); });

  let showPassage = false;
  let passageReq = 0;
  let paintedPassageId = null;
  let lastPointOpen = false;
  let pointCard = null;

  function paintList() {
    const g = girl();
    sheetList.textContent = '';
    if (!g) {
      sheetList.appendChild(el(doc, 'p', 'mc-empty', '模特載入中…'));
      return;
    }
    const sel = g.getSelectedCode();
    const pts = g.listPoints();
    if (!pts.length) sheetList.appendChild(el(doc, 'p', 'mc-empty', '沒有穴位'));
    for (const p of pts) {
      const b = el(doc, 'button', 'mc-pt');
      b.type = 'button';
      b.setAttribute('data-mc-pt', p.code);
      b.classList.toggle('is-on', p.code === sel);
      b.appendChild(el(doc, 'span', 'mc-pt-code', p.code));
      b.appendChild(el(doc, 'span', 'mc-pt-name', p.name || ''));
      b.addEventListener('click', () => {
        g.selectCode(p.code);
        highlightList();
        syncCards();
      });
      sheetList.appendChild(b);
    }
  }

  function selectedPoint(g) {
    if (!g) return null;
    const code = g.getSelectedCode();
    if (!code) return null;
    return (g.listPoints() || []).find((p) => p.code === code) || { code };
  }

  function currentMeridianId(g) {
    const pt = selectedPoint(g);
    if (pt && pt.meridianId) return pt.meridianId;
    const f = g && g.getFilter ? g.getFilter() : null;
    if (f && f.mode === 'meridian' && f.meridian) return f.meridian;
    return null;
  }

  async function renderPassage(id) {
    if (showPassage && id && paintedPassageId === id && !passageEl.hidden) return;
    const req = ++passageReq;
    paintedPassageId = null;
    if (!id) {
      passageEl.innerHTML = '';
      passageEl.hidden = true;
      return;
    }
    const mod = await loadPassageMod();
    if (req !== passageReq) return;
    const html = mod.passageCardHtmlFromId(id);
    if (req !== passageReq || !showPassage) return;
    passageEl.innerHTML = html || '<p class="mc-empty">這條經絡沒有原文。</p>';
    passageEl.hidden = false;
    paintedPassageId = id;
  }

  async function refreshLookAndLink() {
    const g = girl();
    const pointOpen = isOpen(pointCard);
    const id = currentMeridianId(g);
    const f = g && g.getFilter ? g.getFilter() : null;
    let hasPassage = !!id;
    if (id) {
      try {
        const mod = await loadPassageMod();
        hasPassage = !!mod.passageFor(id);
      } catch (err) {
        hasPassage = false;
      }
    }
    const st = sideDetail({ pointOpen, showPassage, back: false });
    lookBtn.hidden = !(pointOpen && hasPassage);
    lookBtn.setAttribute('aria-expanded', st.passage ? 'true' : 'false');
    lookBtn.textContent = st.passage ? '收起原文' : '看原文';
    const merId = f && f.mode === 'meridian' ? f.meridian : null;
    let merHas = !!merId;
    if (merId) {
      try {
        const mod = await loadPassageMod();
        merHas = !!mod.passageFor(merId);
      } catch (err) {
        merHas = false;
      }
    }
    merTextBtn.hidden = !(merHas && !pointOpen);
    merTextBtn.setAttribute('aria-expanded', (!pointOpen && showPassage) ? 'true' : 'false');
  }

  const isOpen = (c) => !!c && !c.hidden;

  function applyDetail() {
    const pointOpen = isOpen(pointCard);
    const st = sideDetail({ pointOpen, showPassage, back: false });
    setHidden(detail, !st.detail);
    detail.classList.toggle('is-passage', !!st.passage);
    if (st.passage) renderPassage(currentMeridianId(girl())).then(() => {
      if (!passageEl.hidden) passageEl.scrollIntoView({ block: 'start', inline: 'nearest' });
    });
    else if (!passageEl.hidden || passageEl.innerHTML) {
      passageReq += 1;
      paintedPassageId = null;
      passageEl.hidden = true;
      passageEl.innerHTML = '';
    }
    refreshLookAndLink();
  }

  function adopt() {
    const pc = host.querySelector('.pt-2f-card');
    if (pc && pc.parentNode !== cardSlot) {
      cardSlot.appendChild(pc);
      pointCard = pc;
    } else if (pc) {
      pointCard = pc;
    }
    // 舊的浮動原文卡不再顯示（改由側欄展開）
    const floating = host.querySelectorAll('.pt-2f-neijing-card:not([data-mc-passage])');
    floating.forEach((n) => { n.hidden = true; });
  }

  let syncing = false;
  function syncCards() {
    if (syncing) return;
    syncing = true;
    try { syncCardsBody(); } finally { syncing = false; }
  }
  function syncCardsBody() {
    adopt();
    const pointOpen = isOpen(pointCard);
    const pointOpened = pointOpen && !lastPointOpen;
    if (!pointOpen && lastPointOpen) showPassage = false;
    lastPointOpen = pointOpen;
    if (pointOpened) {
      showPassage = false;
      openSide(true);
    }
    applyDetail();
    highlightList();
  }

  function highlightList() {
    const g = girl();
    const sel = g ? g.getSelectedCode() : null;
    sheetList.querySelectorAll('[data-mc-pt]').forEach((x) => x.classList.toggle('is-on', x.getAttribute('data-mc-pt') === sel));
  }

  function backToList() {
    showPassage = false;
    const g = girl();
    if (g && g.closeCard) g.closeCard();
    lastPointOpen = false;
    applyDetail();
    highlightList();
  }

  backBtn.addEventListener('click', backToList);
  lookBtn.addEventListener('click', () => {
    showPassage = !showPassage;
    applyDetail();
  });
  merTextBtn.addEventListener('click', () => {
    showPassage = !showPassage;
    if (showPassage) openSide(true);
    applyDetail();
  });

  function applyShift() {
    const c = host.querySelector('canvas[data-private-team-canvas]');
    if (!c) return;
    if (side.hidden) { c.style.transform = ''; c.classList.remove('mc-shifted'); return; }
    const sh = sideShift({ narrow: isNarrow(), panelW: side.offsetWidth, panelH: side.offsetHeight });
    c.classList.add('mc-shifted');
    c.style.transform = 'translate(' + sh.x + 'px,' + sh.y + 'px)';
  }
  function openSide(on) {
    setHidden(side, !on);
    setHidden(toggle, on);
    host.classList.toggle('mc-side-open', on);
    toggle.setAttribute('aria-expanded', on ? 'true' : 'false');
    if (on) { paintList(); applyDetail(); applyShift(); } else applyShift();
  }
  function openList(on) {
    if (on) { openSide(true); } else openSide(false);
  }
  sideClose.addEventListener('click', () => openSide(false));
  win.addEventListener('resize', applyShift);

  host.appendChild(root);
  host.appendChild(side);
  host.appendChild(toggle);

  // 只盯說明卡的 hidden，不要觀察整個 host（重建清單、搬卡都會觸發，容易把自己打進無限迴圈）
  let mo = null;
  let watchedCard = null;
  function watchPointCard() {
    if (typeof win.MutationObserver !== 'function') return;
    if (!mo) mo = new win.MutationObserver(() => { syncCards(); });
    if (pointCard && watchedCard !== pointCard) {
      mo.disconnect();
      mo.observe(pointCard, { attributes: true, attributeFilter: ['hidden'] });
      watchedCard = pointCard;
    }
  }

  let bound = false;
  const timer = win.setInterval(() => {
    const g = girl();
    if (!bound) paintList();
    syncCards();
    watchPointCard();
    if (g && !bound) {
      bound = true;
      g.onFilterChange(() => {
        showPassage = false;
        paintList();
        paintFlow();
        syncCards();
      });
      paintFlow();
      paintList();
    }
  }, 500);
  paintFlow();
  viewBtns[0].classList.add('is-on');

  return {
    root,
    side,
    sheet: side,
    openList,
    openSide,
    destroy() {
      win.clearInterval(timer);
      if (mo) mo.disconnect();
      win.removeEventListener('resize', applyShift);
      const c = host.querySelector('canvas[data-private-team-canvas]');
      if (c) c.style.transform = '';
      host.classList.remove('mc-side-open');
      toggle.remove();
      root.remove();
      side.remove();
    }
  };
}
