// /meridian 的視角切換條、流光開關，以及右側（手機為底部）合併側欄：穴位清單／穴位說明／原文。
// 模特（girl）載入是非同步的，所以每次操作才去取。
import { STUDIO_VIEWS } from './meridian-studio.js';

function el(doc, tag, cls, text) {
  const e = doc.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}

const TABS = [
  { id: 'list', label: '穴位清單' },
  { id: 'point', label: '穴位說明' },
  { id: 'text', label: '原文' }
];

/**
 * 側欄打開時，把模特（canvas）往側欄的反方向挪一半寬／高，讓她落在剩下的空白中央。
 * 桌機：側欄在右，往左挪；手機（窄）：側欄在下，往上挪。
 */
export function sideShift({ narrow, panelW, panelH }) {
  if (narrow) return { x: 0, y: -Math.round((panelH || 0) / 2) };
  return { x: -Math.round((panelW || 0) / 2), y: 0 };
}

/** 側欄要切到哪個分頁：新出現的說明／原文卡優先，否則維持目前分頁。 */
export function nextTab(current, { pointOpen, textOpen, pointOpened, textOpened }) {
  if (pointOpened && pointOpen) return 'point';
  if (textOpened && textOpen) return 'text';
  if (current === 'point' && !pointOpen) return textOpen ? 'text' : 'list';
  if (current === 'text' && !textOpen) return pointOpen ? 'point' : 'list';
  return TABS.some((t) => t.id === current) ? current : 'list';
}

function setHidden(node, v) { if (node.hidden !== v) node.hidden = v; }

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

  // ---- 右側欄（手機：底部抽屜）：穴位清單／穴位說明／原文
  const side = el(doc, 'aside', 'mc-side');
  side.hidden = true;
  side.setAttribute('data-mc-side', '');
  side.setAttribute('aria-label', '穴位資訊');
  side.addEventListener('pointerdown', stop);
  const sideHead = el(doc, 'div', 'mc-side-head');
  const tabsEl = el(doc, 'div', 'mc-tabs');
  tabsEl.setAttribute('role', 'tablist');
  const tabBtns = TABS.map((t) => {
    const b = el(doc, 'button', 'mc-tab', t.label);
    b.type = 'button';
    b.setAttribute('role', 'tab');
    b.setAttribute('data-mc-tab', t.id);
    b.addEventListener('click', () => setTab(t.id));
    tabsEl.appendChild(b);
    return b;
  });
  const sideClose = el(doc, 'button', 'mc-side-close', '✕');
  sideClose.type = 'button';
  sideClose.setAttribute('aria-label', '收起側欄');
  sideClose.setAttribute('data-mc-side-close', '');
  sideHead.append(tabsEl, sideClose);
  const panes = {};
  for (const t of TABS) {
    const pane = el(doc, 'div', 'mc-pane mc-pane-' + t.id);
    pane.setAttribute('role', 'tabpanel');
    pane.setAttribute('data-mc-pane', t.id);
    panes[t.id] = pane;
  }
  const hintList = el(doc, 'p', 'mc-sheet-hint', '點一個穴位，鏡頭會轉過去，並切到它的說明（腳底穴位會轉到下方）');
  const sheetList = el(doc, 'div', 'mc-sheet-list');
  sheetList.setAttribute('data-mc-points', '');
  panes.list.append(hintList, sheetList);
  const emptyPoint = el(doc, 'p', 'mc-empty', '還沒選穴位。到「穴位清單」點一個，或直接點人偶身上的穴位。');
  const emptyText = el(doc, 'p', 'mc-empty', '選一條經絡後，這裡會出現《黃帝內經》相關原文。');
  panes.point.appendChild(emptyPoint);
  panes.text.appendChild(emptyText);
  side.append(sideHead, panes.list, panes.point, panes.text);

  let tab = 'list';
  function setTab(id) {
    tab = id;
    tabBtns.forEach((b) => {
      const on = b.getAttribute('data-mc-tab') === id;
      b.classList.toggle('is-on', on);
      b.setAttribute('aria-selected', on ? 'true' : 'false');
    });
    for (const t of TABS) setHidden(panes[t.id], t.id !== id);
    if (id === 'list') paintList();
  }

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
        sheetList.querySelectorAll('.mc-pt').forEach((x) => x.classList.toggle('is-on', x === b));
        syncCards(); // 說明卡出現後自動切到「穴位說明」
      });
      sheetList.appendChild(b);
    }
  }

  // 把模特／內經各自彈出的卡搬進側欄（它們自己仍負責內容與 hidden 狀態）
  let pointCard = null;
  let textCard = null;
  let lastPointOpen = false;
  let lastTextOpen = false;
  function adopt() {
    const pc = host.querySelector('.pt-2f-card');
    if (pc && pc.parentNode !== panes.point) { panes.point.insertBefore(pc, emptyPoint); pointCard = pc; }
    const tc = host.querySelector('.pt-2f-neijing-card');
    if (tc && tc.parentNode !== panes.text) { panes.text.insertBefore(tc, emptyText); textCard = tc; }
  }
  const isOpen = (c) => !!c && !c.hidden;
  function syncCards() {
    adopt();
    const pointOpen = isOpen(pointCard);
    const textOpen = isOpen(textCard);
    setHidden(emptyPoint, pointOpen);
    setHidden(emptyText, textOpen);
    const pointOpened = pointOpen && !lastPointOpen;
    const textOpened = textOpen && !lastTextOpen;
    lastPointOpen = pointOpen;
    lastTextOpen = textOpen;
    tabBtns.forEach((b) => {
      const id = b.getAttribute('data-mc-tab');
      b.classList.toggle('has-content', (id === 'point' && pointOpen) || (id === 'text' && textOpen));
    });
    const want = nextTab(tab, { pointOpen, textOpen, pointOpened, textOpened });
    if (pointOpened || textOpened) openSide(true);
    if (want !== tab) setTab(want);
  }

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
    host.classList.toggle('mc-side-open', on);
    listBtn.setAttribute('aria-expanded', on ? 'true' : 'false');
    listBtn.classList.toggle('is-on', on);
    if (on) { setTab(tab); applyShift(); } else applyShift();
  }
  function openList(on) {
    if (on) { openSide(true); setTab('list'); } else openSide(false);
  }
  sideClose.addEventListener('click', () => openSide(false));
  win.addEventListener('resize', applyShift);

  // 穴位清單入口：放在左上角「經絡／區域」面板裡（下拉選單底下）
  const listBtn = el(doc, 'button', 'mc-list-open', '穴位清單');
  listBtn.type = 'button';
  listBtn.setAttribute('data-mc-list-open', '');
  listBtn.setAttribute('aria-expanded', 'false');
  listBtn.addEventListener('pointerdown', stop);
  listBtn.addEventListener('click', (ev) => { ev.stopPropagation(); openList(side.hidden || tab !== 'list'); });
  let listBtnHost = null;
  function placeListBtn() {
    const bar = host.querySelector('.pt-2f-mer');
    if (bar && listBtnHost !== bar) { bar.appendChild(listBtn); listBtnHost = bar; return true; }
    return !!listBtnHost;
  }
  if (!placeListBtn()) host.appendChild(listBtn); // 模特還沒載入前先放著，載入後再搬

  host.appendChild(root);
  host.appendChild(side);
  setTab('list');

  // 卡片 hidden 屬性一變就同步分頁；子元素新增（模特／內經延遲載入）時也搬一次
  let mo = null;
  if (typeof win.MutationObserver === 'function') {
    mo = new win.MutationObserver(() => { placeListBtn(); syncCards(); });
    mo.observe(host, { childList: true, subtree: true, attributes: true, attributeFilter: ['hidden'] });
  }

  // 模特載入後綁定篩選變更（換經絡時更新清單、流光依設定重啟）
  let bound = false;
  const timer = win.setInterval(() => {
    const g = girl();
    placeListBtn();
    syncCards();
    if (g && !bound) {
      bound = true;
      g.onFilterChange(() => { if (tab === 'list') paintList(); paintFlow(); syncCards(); });
      paintFlow();
      if (tab === 'list') paintList();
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
    setTab,
    destroy() {
      win.clearInterval(timer);
      if (mo) mo.disconnect();
      win.removeEventListener('resize', applyShift);
      const c = host.querySelector('canvas[data-private-team-canvas]');
      if (c) c.style.transform = '';
      host.classList.remove('mc-side-open');
      listBtn.remove();
      root.remove();
      side.remove();
    }
  };
}
