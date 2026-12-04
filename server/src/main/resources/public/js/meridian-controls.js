// /meridian 的視角按鈕、流光開關、穴位清單。模特（girl）載入是非同步的，所以每次操作才去取。
import { STUDIO_VIEWS } from './meridian-studio.js';

function el(doc, tag, cls, text) {
  const e = doc.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}

export function mountMeridianControls({ doc, win, host, scene }) {
  const girl = () => {
    const f2 = scene && scene.getFloor2 ? scene.getFloor2() : null;
    return f2 && f2.girl ? f2.girl : null;
  };
  const stop = (ev) => ev.stopPropagation();

  const root = el(doc, 'div', 'mc-root');
  root.setAttribute('data-mc-root', '');
  root.addEventListener('pointerdown', stop);

  // 視角
  const views = el(doc, 'div', 'mc-row mc-views');
  views.setAttribute('role', 'group');
  views.setAttribute('aria-label', '視角');
  const viewBtns = STUDIO_VIEWS.map((v) => {
    const b = el(doc, 'button', 'mc-btn', v.label);
    b.type = 'button';
    b.setAttribute('data-mc-view', v.id);
    b.addEventListener('click', () => {
      scene.setView(v.id);
      viewBtns.forEach((x) => x.classList.toggle('is-on', x === b));
    });
    views.appendChild(b);
    return b;
  });

  // 流光（預設關）
  const flow = el(doc, 'div', 'mc-row mc-flow');
  const flowToggle = el(doc, 'button', 'mc-btn mc-toggle', '流光 關');
  flowToggle.type = 'button';
  flowToggle.setAttribute('data-mc-flow', '');
  flowToggle.setAttribute('aria-pressed', 'false');
  flowToggle.title = '開啟後，選中的那條經絡會有光點慢慢流動（預設關閉）';
  const speeds = el(doc, 'span', 'mc-seg');
  speeds.hidden = true;
  const speedBtns = [['slow', '慢'], ['mid', '中'], ['fast', '快']].map(([id, label]) => {
    const b = el(doc, 'button', 'mc-btn', label);
    b.type = 'button';
    b.setAttribute('data-mc-flow-speed', id);
    b.addEventListener('click', () => { const g = girl(); if (g) g.setFlowSpeed(id); paintFlow(); });
    speeds.appendChild(b);
    return [id, b];
  });
  const pauseBtn = el(doc, 'button', 'mc-btn', '⏸');
  pauseBtn.type = 'button';
  pauseBtn.hidden = true;
  pauseBtn.setAttribute('data-mc-flow-pause', '');
  pauseBtn.setAttribute('aria-label', '暫停流光');
  function paintFlow() {
    const g = girl();
    const o = g ? g.getFlowOptions() : { enabled: false, paused: false, speed: 'slow' };
    flowToggle.textContent = '流光 ' + (o.enabled ? '開' : '關');
    flowToggle.classList.toggle('is-on', o.enabled);
    flowToggle.setAttribute('aria-pressed', o.enabled ? 'true' : 'false');
    speeds.hidden = !o.enabled;
    pauseBtn.hidden = !o.enabled;
    speedBtns.forEach(([id, b]) => b.classList.toggle('is-on', id === o.speed));
    pauseBtn.textContent = o.paused ? '▶' : '⏸';
    pauseBtn.setAttribute('aria-label', o.paused ? '繼續流光' : '暫停流光');
  }
  flowToggle.addEventListener('click', () => {
    const g = girl();
    if (!g) return;
    g.setFlowEnabled(!g.getFlowOptions().enabled);
    paintFlow();
    scene.markActive();
  });
  pauseBtn.addEventListener('click', () => {
    const g = girl();
    if (!g) return;
    g.setFlowPaused(!g.getFlowOptions().paused);
    paintFlow();
  });
  flow.append(flowToggle, speeds, pauseBtn);

  // 穴位清單
  const listBtn = el(doc, 'button', 'mc-btn mc-list-open', '穴位清單');
  listBtn.type = 'button';
  listBtn.setAttribute('data-mc-list-open', '');
  listBtn.setAttribute('aria-expanded', 'false');
  flow.appendChild(listBtn);

  const sheet = el(doc, 'div', 'mc-sheet');
  sheet.hidden = true;
  sheet.setAttribute('data-mc-sheet', '');
  const sheetHead = el(doc, 'div', 'mc-sheet-head');
  const sheetTitle = el(doc, 'b', '', '穴位清單');
  const sheetHint = el(doc, 'span', 'mc-sheet-hint', '點一個穴位，鏡頭會轉過去（腳底穴位會轉到下方）');
  const sheetClose = el(doc, 'button', 'mc-btn', '✕');
  sheetClose.type = 'button';
  sheetClose.setAttribute('aria-label', '關閉穴位清單');
  sheetHead.append(sheetTitle, sheetClose);
  const sheetList = el(doc, 'div', 'mc-sheet-list');
  sheetList.setAttribute('data-mc-points', '');
  sheet.append(sheetHead, sheetHint, sheetList);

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
        // 手機上清單會蓋住畫面，點完就收起來，讓鏡頭轉過去的結果看得到
        if (win.innerWidth < 720) openList(false);
      });
      sheetList.appendChild(b);
    }
  }
  function openList(on) {
    sheet.hidden = !on;
    listBtn.setAttribute('aria-expanded', on ? 'true' : 'false');
    listBtn.classList.toggle('is-on', on);
    if (on) paintList();
  }
  listBtn.addEventListener('click', () => openList(sheet.hidden));
  sheetClose.addEventListener('click', () => openList(false));

  root.append(views, flow);
  host.appendChild(root);
  host.appendChild(sheet);
  sheet.addEventListener('pointerdown', stop);

  // 模特載入後綁定篩選變更（換經絡時更新清單、流光依設定重啟）
  let bound = false;
  const timer = win.setInterval(() => {
    const g = girl();
    if (g && !bound) {
      bound = true;
      g.onFilterChange(() => { if (!sheet.hidden) paintList(); paintFlow(); });
      paintFlow();
      if (!sheet.hidden) paintList();
    }
  }, 500);
  paintFlow();
  viewBtns[0].classList.add('is-on');

  return {
    root,
    sheet,
    openList,
    destroy() {
      win.clearInterval(timer);
      root.remove();
      sheet.remove();
    }
  };
}
