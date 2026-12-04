// /meridian 獨立分享頁：只掛二樓經絡研習室，不進入一樓或超時空。

import {
  cycleMeridianPeriodMode,
  meridianPeriodLabel,
  mountMeridianScene
} from './private-team-meridian-scene.js';
import { createTransitionController } from './private-team-transition.js';
import { mountMeridianControls } from './meridian-controls.js';
import { mountBaduanjin } from './baduanjin-page.js';

function syncViewport(doc, win, rootEl) {
  if (!doc || !win || !rootEl) return;
  const vv = win.visualViewport;
  const fallbackH = win.innerHeight > 0 ? Math.round(win.innerHeight) : 0;
  const h = vv && vv.height > 0 ? Math.round(vv.height) : fallbackH;
  const top = vv && vv.offsetTop > 0 ? Math.round(vv.offsetTop) : 0;
  if (h > 0) rootEl.style.setProperty('--pt-vv-height', h + 'px');
  rootEl.style.setProperty('--pt-vv-offset-top', top + 'px');
}

function bindViewport(doc, win, rootEl) {
  const sync = () => syncViewport(doc, win, rootEl);
  sync();
  const vv = win.visualViewport;
  if (vv && typeof vv.addEventListener === 'function') {
    vv.addEventListener('resize', sync);
    vv.addEventListener('scroll', sync);
  }
  if (typeof win.addEventListener === 'function') win.addEventListener('resize', sync);
  return () => {
    if (vv && typeof vv.removeEventListener === 'function') {
      vv.removeEventListener('resize', sync);
      vv.removeEventListener('scroll', sync);
    }
    if (typeof win.removeEventListener === 'function') win.removeEventListener('resize', sync);
  };
}

function ignoreNavigationKeys(ev) {
  // 獨立頁沒有樓層或超時空快捷鍵；避開可能被其他腳本解讀的組合。
  if (!ev) return;
  const key = ev.key || '';
  if (key === '1' || key === '2' || key === '3') ev.stopPropagation();
}

export function mountMeridianPage(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis;
  const root =
    (typeof doc.getElementById === 'function' && doc.getElementById('meridianPage')) ||
    doc.querySelector('.meridian-page');
  const stage = doc.querySelector('[data-private-team-stage]');
  if (!stage) return { destroy() {} };

  const unbindViewport = root ? bindViewport(doc, win, root) : null;
  const transition = createTransitionController({
    doc,
    win,
    host: stage.querySelector('[data-pt-transition]')
  });

  let canvas = stage.querySelector('[data-private-team-canvas]');
  if (!canvas) {
    canvas = doc.createElement('canvas');
    canvas.className = 'private-team-canvas';
    canvas.setAttribute('data-private-team-canvas', '');
    canvas.setAttribute('tabindex', '0');
    stage.insertBefore(canvas, stage.firstChild);
  }

  let hud = stage.querySelector('.private-team-hud');
  if (!hud) {
    hud = doc.createElement('div');
    hud.className = 'private-team-hud';
    hud.setAttribute('aria-label', '經絡研習操作介面');
    hud.innerHTML =
      '<div class="pt-hud-tl"></div>' +
      '<div class="pt-hud-br" aria-label="光影">' +
      '<button type="button" class="pt-hud-sq pt-hud-period" data-pt-meridian-period aria-label="切換光影時段" title="光影">' +
      '<span class="pt-hud-sq-label" data-pt-meridian-period-label>光影</span></button>' +
      '</div>';
    stage.appendChild(hud);
  }

  let sceneRef = null;
  const baduanjin = mountBaduanjin({
    doc,
    win,
    host: stage,
    loadThree: () => import('./vendor/three.module.min.js'),
    loadRig: () => import('./baduanjin-rig.js'),
    // 八段錦覆蓋層開著時暫停底下的經絡場景，省電
    onOpen: () => { if (sceneRef) sceneRef.setAnimationPaused(true); },
    onClose: () => { if (sceneRef) sceneRef.setAnimationPaused(false); }
  });
  if (win) win.__baduanjin = baduanjin;

  const scene = mountMeridianScene(canvas, { doc, win, standalone: true });
  sceneRef = scene;
  if (win) win.__meridianScene = scene;
  const controls = mountMeridianControls({ doc, win, host: stage, scene });
  const periodBtn = hud.querySelector('[data-pt-meridian-period]');
  const periodLabel = hud.querySelector('[data-pt-meridian-period-label]');

  function paintPeriod() {
    if (!periodLabel || !scene) return;
    const mode = scene.getPeriodMode();
    const period = scene.getPeriod();
    const text = meridianPeriodLabel(mode, period);
    periodLabel.textContent = text;
    if (periodBtn) {
      periodBtn.title = '光影：' + text + '（點一下切換）';
      periodBtn.setAttribute('aria-label', '切換光影時段，目前' + text);
    }
  }
  paintPeriod();

  if (periodBtn) {
    periodBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      scene.setPeriodMode(cycleMeridianPeriodMode(scene.getPeriodMode()));
      paintPeriod();
    });
    periodBtn.addEventListener('pointerdown', (ev) => ev.stopPropagation());
  }

  if (typeof doc.addEventListener === 'function') {
    doc.addEventListener('keydown', ignoreNavigationKeys, true);
  }

  function markReady() {
    const apply = (el) => {
      if (!el || !el.setAttribute) return;
      el.setAttribute('data-pt-meridian-ready', '1');
      el.setAttribute('data-pt-meridian-floor', String(scene.getFloor()));
      el.setAttribute('data-pt-meridian-stair', scene.hasStair() ? '1' : '0');
      el.setAttribute('data-pt-meridian-portal', scene.hasPortal() ? '1' : '0');
      el.setAttribute('data-pt-meridian-girl', scene.hasGirl() ? '1' : '0');
    };
    apply(stage);
    apply(root);
  }

  const boot = Promise.resolve()
    .then(() => transition.cover('meridian', () => scene.ensureReady(), { always: true }))
    .then(() => {
      markReady();
    })
    .catch((err) => {
      if (typeof console !== 'undefined') console.warn('[meridian] 經絡模特載入失敗', err);
      markReady();
    });

  return {
    destroy() {
      if (typeof doc.removeEventListener === 'function') {
        doc.removeEventListener('keydown', ignoreNavigationKeys, true);
      }
      if (controls && controls.destroy) controls.destroy();
      if (baduanjin && baduanjin.destroy) baduanjin.destroy();
      if (unbindViewport) unbindViewport();
      if (scene && scene.destroy) scene.destroy();
    },
    scene,
    ready: boot
  };
}

if (typeof document !== 'undefined') {
  mountMeridianPage({ doc: document, win: window });
}
