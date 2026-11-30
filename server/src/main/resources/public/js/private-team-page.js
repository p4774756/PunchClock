import { notifyAuthChanged } from './admin-session.js';
import { wireHomeLoginModal } from './home-login-modal.js';
import { wireGameBoyModal } from './private-team-pocket.js';
import { wireOfficeTvPlayer } from './office-tv-player.js';
import { OKI_STAFF_HUD_LABEL, okiLookForView } from './private-team-oki-staff.js';
import { officeWorkViewFromPublic } from './private-team-office-work.js';
import {
  OKI_STATUS_TITLE,
  OKI_SUMMON_MS,
  fillOkiStatusCard,
  okiPillView,
  okiStatusView,
  rememberOkiWork
} from './private-team-oki-status.js';
import {
  bubbleTextForStatus,
  completedTodayKeys,
  fetchOfficePublicWithRetry,
  fetchSecretaryDevQueue,
  fillStatusCard,
  renderStageProgress,
  syncStatusBodyScroll,
  hasNewCompletedToday,
  secretarySpriteUrlForStatus,
  taskProgressFromTiger,
  progressBoardViewFromTiger,
  tigerFromPublic
} from './private-team-office.js';
import {
  readSecretaryOutfitFromStorage,
  writeSecretaryOutfitToStorage,
  secretaryAvatarUrlForOutfit,
  parseSecretaryOutfitId,
  nextSecretaryOutfitId,
  secretaryOutfitLabel,
  SECRETARY_OUTFIT_STORAGE_KEY
} from './private-team-secretary-outfit.js';
import { isEditableKeyboardTarget, isSwimKeyCode, swimInputFromKeySet } from './private-team-scene-swim.js';
import {
  canPrefetchNow,
  createTransitionController,
  scheduleIdlePrefetch,
  yieldToMain
} from './private-team-transition.js';

export { SECRETARY_OUTFIT_STORAGE_KEY, parseSecretaryOutfitId, readSecretaryOutfitFromStorage, writeSecretaryOutfitToStorage };

/** 首頁舞台高度與 visualViewport 同步，填滿網址列上可見區（供單測與執行期） */
export function syncPrivateTeamPageViewport(doc, win, rootEl) {
  if (!doc || !win || !rootEl) return;
  const vv = win.visualViewport;
  const fallbackH = win.innerHeight > 0 ? Math.round(win.innerHeight) : 0;
  const h = vv && vv.height > 0 ? Math.round(vv.height) : fallbackH;
  const top = vv && vv.offsetTop > 0 ? Math.round(vv.offsetTop) : 0;
  if (h > 0) {
    rootEl.style.setProperty('--pt-vv-height', h + 'px');
  }
  rootEl.style.setProperty('--pt-vv-offset-top', top + 'px');
}

/** 監聽 visualViewport，回傳解除綁定函式 */
export function bindPrivateTeamPageViewport(doc, win, rootEl) {
  const sync = () => syncPrivateTeamPageViewport(doc, win, rootEl);
  sync();
  const onResize = () => sync();
  const vv = win.visualViewport;
  if (vv && typeof vv.addEventListener === 'function') {
    vv.addEventListener('resize', onResize);
    vv.addEventListener('scroll', onResize);
  }
  if (typeof win.addEventListener === 'function') {
    win.addEventListener('resize', onResize);
  }
  return () => {
    if (vv && typeof vv.removeEventListener === 'function') {
      vv.removeEventListener('resize', onResize);
      vv.removeEventListener('scroll', onResize);
    }
    if (typeof win.removeEventListener === 'function') {
      win.removeEventListener('resize', onResize);
    }
    if (rootEl && rootEl.style) {
      rootEl.style.removeProperty('--pt-vv-height');
      rootEl.style.removeProperty('--pt-vv-offset-top');
    }
  };
}

/** 登出選單貼在左上徽章下，並夾在 viewport 內（供單測與執行期） */
export function layoutAuthMenuInViewport(doc, win, menuEl, taskBtnEl, marginPx) {
  if (!menuEl || !taskBtnEl) return;
  const margin = Number.isFinite(marginPx) ? marginPx : 10;
  menuEl.style.transform = '';
  menuEl.style.left = '0';
  menuEl.style.right = 'auto';
  const badge = taskBtnEl.querySelector('.pt-a-frame');
  const fh = badge && badge.offsetHeight > 0 ? badge.offsetHeight : 58;
  menuEl.style.top = fh + 8 + 'px';
  if (menuEl.hidden) return;
  const vw = win.innerWidth || (doc.documentElement && doc.documentElement.clientWidth) || 1024;
  const anchor = badge || taskBtnEl;
  const ar = anchor.getBoundingClientRect();
  const mr = menuEl.getBoundingClientRect();
  let shift = 0;
  if (ar.left + mr.width > vw - margin) {
    shift = vw - margin - (ar.left + mr.width);
  }
  if (ar.left + shift < margin) {
    shift = margin - ar.left;
  }
  menuEl.style.transform = shift ? 'translateX(' + shift + 'px)' : '';
}

export const GUEST_MONITOR_HINT_TEXT = '請先從左上角登入';
export const GUEST_MONITOR_HINT_MS = 4000;
export const GUEST_MONITOR_HINT_TOAST_CLASS = 'pt-guest-hint-toast';
export const GUEST_MONITOR_HINT_PULSE_CLASS = 'pt-hud-task--hint-pulse';

/** 浮窗／工作狀態面板／牆上電視是否該暫停 3D，或只在鏡頭移動時補畫。 */
export function privateTeamOverlaysPauseScene(flags) {
  const f = flags || {};
  const animationPaused = !!(f.modalPaused || f.cardOpen || f.okiCardOpen || f.pipelineOpen);
  return {
    animationPaused,
    renderOnChange: !!(f.tvInWallOpen && !animationPaused)
  };
}

let guestMonitorHintDismiss = null;
let guestMonitorHintTimer = null;
let guestMonitorHintClear = null;

function clearGuestMonitorHintTimer() {
  if (guestMonitorHintTimer != null && typeof guestMonitorHintClear === 'function') {
    guestMonitorHintClear(guestMonitorHintTimer);
  }
  guestMonitorHintTimer = null;
  guestMonitorHintClear = null;
}

function createScenePlaceholder() {
  const noop = () => {};
  return {
    setSceneInputEnabled: noop,
    setBubbleText: noop,
    setSceneAnimationPaused: noop,
    setSceneRenderOnChange: noop,
    playSecretaryWave: noop,
    playSecretaryDance: noop,
    playSecretaryDive: noop,
    noteTigerStatus: noop,
    setSecretarySprite: noop,
    setSecretaryOutfit: noop,
    setMonitorHud: noop,
    setOkiDirect: noop,
    destroy: noop
  };
}

function removeDomNode(node) {
  if (!node) return;
  const parent = node.parentNode || node.parent;
  if (parent && typeof parent.removeChild === 'function') {
    parent.removeChild(node);
  }
}

export function dismissGuestMonitorHintToast(doc) {
  clearGuestMonitorHintTimer();
  if (guestMonitorHintDismiss) {
    guestMonitorHintDismiss();
    guestMonitorHintDismiss = null;
  }
  if (!doc || !doc.querySelector) return;
  const existing = doc.querySelector('[data-pt-guest-monitor-hint]');
  removeDomNode(existing);
}

function pulseGuestLoginBadge(doc, on) {
  if (!doc || !doc.querySelector) return null;
  const badge = doc.querySelector('[data-pt-task-btn]');
  if (!badge || !badge.classList) return null;
  if (on && typeof badge.classList.add === 'function') {
    badge.classList.add(GUEST_MONITOR_HINT_PULSE_CLASS);
  } else if (!on && typeof badge.classList.remove === 'function') {
    badge.classList.remove(GUEST_MONITOR_HINT_PULSE_CLASS);
  }
  return badge;
}

/** 訪客點桌邊小螢幕：輕量引導至左上角登入，不開密碼視窗 */
export function showGuestMonitorHintToast(doc, win) {
  if (!doc || !doc.body) return null;
  dismissGuestMonitorHintToast(doc);
  const wrap = doc.createElement('div');
  wrap.className = 'dev-login-toast maple-window donate-toast ' + GUEST_MONITOR_HINT_TOAST_CLASS;
  wrap.setAttribute('data-pt-guest-monitor-hint', '1');
  wrap.setAttribute('role', 'status');
  wrap.setAttribute('aria-live', 'polite');
  const msg = doc.createElement('p');
  msg.className = 'dev-login-toast-msg donate-toast-msg';
  msg.textContent = GUEST_MONITOR_HINT_TEXT;
  const close = doc.createElement('button');
  close.type = 'button';
  close.className = 'dev-login-toast-close';
  close.setAttribute('aria-label', '關閉');
  close.textContent = '×';
  pulseGuestLoginBadge(doc, true);
  const teardown = () => {
    if (guestMonitorHintDismiss !== teardown) return;
    clearGuestMonitorHintTimer();
    if (doc.removeEventListener) doc.removeEventListener('keydown', onKey, true);
    pulseGuestLoginBadge(doc, false);
    removeDomNode(wrap);
    guestMonitorHintDismiss = null;
  };
  const onKey = (ev) => {
    if (ev.key !== 'Escape') return;
    if (!(wrap.parentNode || wrap.parent)) return;
    if (ev.stopPropagation) ev.stopPropagation();
    if (ev.preventDefault) ev.preventDefault();
    teardown();
  };
  close.addEventListener('click', teardown);
  if (doc.addEventListener) doc.addEventListener('keydown', onKey, true);
  wrap.appendChild(msg);
  wrap.appendChild(close);
  doc.body.appendChild(wrap);
  guestMonitorHintDismiss = teardown;
  const schedule = win && typeof win.setTimeout === 'function' ? win.setTimeout : setTimeout;
  const clear = win && typeof win.clearTimeout === 'function' ? win.clearTimeout : clearTimeout;
  guestMonitorHintClear = clear;
  guestMonitorHintTimer = schedule(teardown, GUEST_MONITOR_HINT_MS);
  return wrap;
}

export function deployVersionLabel(win, opts) {
  const ver = win && typeof win.PUNCHCLOCK_SERVER_VERSION === 'string'
    ? win.PUNCHCLOCK_SERVER_VERSION.trim()
    : '';
  let bt = win && typeof win.PUNCHCLOCK_SERVER_BUILD_TIME === 'string'
    ? win.PUNCHCLOCK_SERVER_BUILD_TIME.trim()
    : '';
  if (!ver || !bt || ver.includes('{{') || bt.includes('{{')) {
    return '';
  }
  if (opts && opts.compact) {
    const short = /^(\d{4})-(\d{2}-\d{2})(\s+\d{2}:\d{2}(?:\s|$).*)/.exec(bt);
    if (short) bt = short[2] + short[3];
  }
  return '網站 v' + ver + ' · ' + bt;
}

function mountDeployVersion(hud, win, doc) {
  if (!hud) return;
  let el = hud.querySelector('[data-pt-deploy-ver]');
  if (!el) {
    el = doc.createElement('p');
    el.className = 'pt-hud-deploy-ver';
    el.setAttribute('data-pt-deploy-ver', '');
    hud.appendChild(el);
  }
  const narrow = (win.innerWidth || 1024) <= 520;
  const label = deployVersionLabel(win, { compact: narrow });
  if (!label) {
    el.textContent = '';
    el.hidden = true;
    el.setAttribute('aria-hidden', 'true');
    return;
  }
  el.textContent = label;
  el.hidden = false;
  el.removeAttribute('aria-hidden');
}

/** OKI-236：上下樓圖示（階梯）。 */
const FLOOR_SVG =
  '<svg class="pt-hud-sq-icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M3 20h5v-5h5v-5h5V5h3" fill="none" stroke="#fff" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round"/></svg>';
/** 超時空仍由 goFloor(3)／傳送門進出，不進樓層選單。 */
export const PRIVATE_TEAM_PIPELINE_FLOOR = Object.freeze({ floor: 3, label: '超時空', name: '管線室' });
/** 樓層選單只列一樓、二樓；超時空改走傳送門。 */
export const PRIVATE_TEAM_FLOORS = Object.freeze([
  Object.freeze({ floor: 2, label: '二樓', name: '經絡研習室' }),
  Object.freeze({ floor: 1, label: '一樓', name: '辦公室' })
]);

/** 右上「下載」只在一樓顯示；二樓與超時空都隱藏。 */
export function isDownloadHudVisibleForFloor(floor) {
  return Number(floor) === 1;
}

/** 右上樓層鈕在超時空隱藏，只靠回程環（與 Esc）回去。 */
export function isFloorHudVisibleForFloor(floor) {
  return Number(floor) !== 3;
}

export function syncFloorHudVisibility(floorWrap, floor) {
  if (!floorWrap) return false;
  const show = isFloorHudVisibleForFloor(floor);
  floorWrap.hidden = !show;
  if (show) floorWrap.removeAttribute('aria-hidden');
  else floorWrap.setAttribute('aria-hidden', 'true');
  return show;
}

export function syncDownloadHudVisibility(downloadBtn, floor) {
  if (!downloadBtn) return false;
  const show = isDownloadHudVisibleForFloor(floor);
  downloadBtn.hidden = !show;
  if (show) downloadBtn.removeAttribute('aria-hidden');
  else downloadBtn.setAttribute('aria-hidden', 'true');
  return show;
}

const DL_SVG =
  '<svg class="pt-hud-sq-icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4v11" stroke="#fff" stroke-width="2.5" stroke-linecap="round"/><path d="M8 12l4 4 4-4" fill="none" stroke="#fff" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/><rect x="5" y="18" width="14" height="2" fill="#fff"/></svg>';

const OUTFIT_SVG =
  '<svg class="pt-hud-sq-icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M9 3L3 6.5l2 4 2.5-1V21h9V9.5l2.5 1 2-4L15 3c-.6 1.6-1.7 2.4-3 2.4S9.6 4.6 9 3z" fill="none" stroke="#fff" stroke-width="2" stroke-linejoin="round"/></svg>';
const DIVE_SVG =
  '<svg class="pt-hud-sq-icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v9" stroke="#fff" stroke-width="2.5" stroke-linecap="round"/><path d="M8.5 9l3.5 4 3.5-4" fill="none" stroke="#fff" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/><path d="M3 16c2 0 2-1.6 4.5-1.6S9.5 16 12 16s2-1.6 4.5-1.6S19 16 21 16M3 20c2 0 2-1.6 4.5-1.6S9.5 20 12 20s2-1.6 4.5-1.6S19 20 21 20" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round"/></svg>';
const SWIM_ARROW_SVG =
  '<svg class="pt-hud-swim-ico" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M12 5.2 6.2 12.4h3.4V18.8h4.8V12.4h3.4z"/></svg>';
/** 游遠：透視廊道縮向遠端，表示往缸深處游。 */
const SWIM_FAR_SVG =
  '<svg class="pt-hud-swim-ico" viewBox="0 0 24 24" aria-hidden="true">' +
  '<path fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" d="M4.5 19.5 9 7.5h6l4.5 12z"/>' +
  '<rect x="10" y="8.4" width="4" height="3.2" fill="none" stroke="currentColor" stroke-width="1.5" rx="0.4"/>' +
  '</svg>';
/** 游近：前景較大的框，表示往鏡頭游來。 */
const SWIM_NEAR_SVG =
  '<svg class="pt-hud-swim-ico" viewBox="0 0 24 24" aria-hidden="true">' +
  '<rect x="8.2" y="3.6" width="7.6" height="5.2" fill="none" stroke="currentColor" stroke-width="1.5" rx="0.4"/>' +
  '<path fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" d="M3.5 20.2 8.2 8.4h7.6l4.7 11.8z"/>' +
  '</svg>';

const FRAME_CORNER_SVG =
  '<svg viewBox="0 0 22 22" fill="none" aria-hidden="true">' +
  '<path d="M3 19 V6 Q3 3 6 3 H19" stroke="#f3e3a6" stroke-width="2.4" stroke-linecap="square"/>' +
  '<path d="M6 19 V8 Q6 6 8 6 H19" stroke="#8a6a28" stroke-width="1.2"/>' +
  '<rect x="2" y="2" width="4.2" height="4.2" fill="#f3e3a6" stroke="#8a6a28" stroke-width="0.8"/></svg>';

function frameCornerSpans() {
  return (
    '<span class="pt-a-corner pt-a-corner-tl" aria-hidden="true">' + FRAME_CORNER_SVG + '</span>' +
    '<span class="pt-a-corner pt-a-corner-tr" aria-hidden="true">' + FRAME_CORNER_SVG + '</span>' +
    '<span class="pt-a-corner pt-a-corner-bl" aria-hidden="true">' + FRAME_CORNER_SVG + '</span>' +
    '<span class="pt-a-corner pt-a-corner-br" aria-hidden="true">' + FRAME_CORNER_SVG + '</span>'
  );
}

function taskHudMarkup() {
  return (
    '<div class="pt-hud-auth-wrap pt-hud-id-wrap" data-pt-auth-wrap>' +
    '<button type="button" class="pt-hud-task" data-pt-task-btn aria-haspopup="true" aria-expanded="false" aria-label="訪客・點此登入">' +
    '<span class="pt-a-frame">' +
    '<span class="pt-a-frame-inner">' +
    '<img src="/assets/private-team/secretary-avatar.webp" data-pt-secretary-avatar alt="" aria-hidden="true" width="192" height="192" decoding="async">' +
    '</span>' +
    frameCornerSpans() +
    '</span>' +
    '<span class="pt-a-plate">' +
    '<span class="pt-a-name" data-pt-auth-label>訪客・點此登入</span>' +
    '<span class="pt-a-bar-row" data-pt-task-bar hidden>' +
    '<span class="pt-a-bar-label">今日完成</span>' +
    '<span class="pt-a-bar" aria-hidden="true"><i data-pt-task-bar-fill></i></span>' +
    '<span class="pt-a-bar-count" data-pt-task-bar-count></span>' +
    '</span></span></button>' +
    '<div class="pt-hud-id-menu" data-pt-auth-menu hidden role="menu" aria-label="帳號選單">' +
    '<button type="button" class="pt-hud-id-logout" data-pt-logout role="menuitem">登出</button>' +
    '</div></div>'
  );
}

/** 左上角 Oki 小卡常駐：上工／休息都能點開她自己的工作狀態。 */
function okiStaffHudMarkup() {
  return (
    '<button type="button" class="pt-hud-oki-staff is-idle" data-pt-oki-staff aria-live="polite">' +
    '<span class="pt-oki-staff-frame"><img data-pt-oki-staff-avatar alt="" aria-hidden="true" width="40" height="40" decoding="async"></span>' +
    '<span class="pt-oki-staff-text">' +
    '<span class="pt-oki-staff-title" data-pt-oki-staff-title>' + OKI_STAFF_HUD_LABEL + '</span>' +
    '<span class="pt-oki-staff-sub" data-pt-oki-staff-sub></span>' +
    '</span></button>'
  );
}

export function mountPrivateTeamPage(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis;
  const fetchFn = (opts && opts.fetch) || (win.fetch ? win.fetch.bind(win) : null);
  const stage = doc.querySelector('[data-private-team-stage]');
  if (!stage) return { destroy() {} };

  const pageRoot =
    (typeof doc.getElementById === 'function' && doc.getElementById('officePage')) ||
    (stage.closest && stage.closest('.private-team-page'));
  let unbindPageViewport =
    pageRoot ? bindPrivateTeamPageViewport(doc, win, pageRoot) : null;

  let sessionAuthed = !!(win.PUNCHCLOCK_AUTHENTICATED);
  const pageHooks = (opts && opts.hooks) || {};
  const officeModal = opts && opts.officeModal;
  const openTasks = typeof pageHooks.openTasks === 'function' ? pageHooks.openTasks : null;
  const closeTasks = typeof pageHooks.closeTasks === 'function' ? pageHooks.closeTasks : null;
  const openDownload =
    typeof pageHooks.openDownload === 'function' ? pageHooks.openDownload : null;
  const closeDownload =
    typeof pageHooks.closeDownload === 'function' ? pageHooks.closeDownload : null;
  const openJournal =
    typeof pageHooks.openJournal === 'function' ? pageHooks.openJournal : null;
  const closeJournal =
    typeof pageHooks.closeJournal === 'function' ? pageHooks.closeJournal : null;

  const transition = createTransitionController({
    doc,
    win,
    host: stage.querySelector('[data-pt-transition]')
  });
  let cancelPrefetch = null;

  let canvas = stage.querySelector('[data-private-team-canvas]');
  if (!canvas) {
    canvas = doc.createElement('canvas');
    canvas.className = 'private-team-canvas';
    canvas.setAttribute('data-private-team-canvas', '');
    canvas.setAttribute('tabindex', '0');
    stage.insertBefore(canvas, stage.firstChild);
  } else {
    canvas.removeAttribute('aria-hidden');
    canvas.setAttribute('tabindex', '0');
  }

  let hud = stage.querySelector('.private-team-hud');
  if (!hud) {
    hud = doc.createElement('div');
    hud.className = 'private-team-hud';
    hud.setAttribute('aria-label', '操作介面');
    hud.innerHTML =
      '<div class="pt-hud-tl">' +
      taskHudMarkup() +
      okiStaffHudMarkup() +
      '</div>' +
      '<div class="pt-hud-actions" aria-label="功能按鈕">' +
      // 樓層鈕打開選單，選一樓或二樓。超時空改由傳送門進出；人在超時空時仍可用選單回辦公室。
      '<div class="pt-floor-wrap">' +
      '<button type="button" class="pt-hud-download pt-hud-floor pt-hud-sq" data-pt-floor-btn aria-label="切換樓層（目前一樓）" title="樓層" aria-haspopup="menu" aria-expanded="false">' + FLOOR_SVG +
      '<span class="pt-hud-sq-label" data-pt-floor-label>樓層</span></button>' +
      '<div class="pt-floor-menu" data-pt-floor-menu role="menu" aria-label="選樓層" hidden>' +
      PRIVATE_TEAM_FLOORS.map((f) =>
        '<button type="button" class="pt-floor-opt" role="menuitemradio" aria-checked="false" data-pt-floor-go="' + f.floor + '">' +
        '<span class="pt-floor-opt-num">' + f.label + '</span><span class="pt-floor-opt-name">' + f.name + '</span></button>'
      ).join('') +
      '</div></div>' +
      '<button type="button" class="pt-hud-download pt-hud-sq" data-pt-open-download aria-label="下載 App" title="下載 App">' + DL_SVG +
      '<span class="pt-hud-sq-label">下載</span></button></div>' +
      // 水中方向盤放左下、版本列上方；跳水／服裝留在右下，互不擋住。
      '<div class="pt-hud-swim" data-pt-swim-pad hidden>' +
      '<div class="pt-hud-swim-pad" role="group" aria-label="水中移動">' +
      '<button type="button" class="pt-hud-swim-btn pt-hud-swim-up" data-pt-swim-axis="y" data-pt-swim-dir="1" aria-label="上浮" title="上浮（W／↑）">' + SWIM_ARROW_SVG + '</button>' +
      '<button type="button" class="pt-hud-swim-btn pt-hud-swim-left" data-pt-swim-axis="x" data-pt-swim-dir="-1" aria-label="向左" title="向左（A／←）">' + SWIM_ARROW_SVG + '</button>' +
      '<span class="pt-hud-swim-dot" aria-hidden="true"></span>' +
      '<button type="button" class="pt-hud-swim-btn pt-hud-swim-down" data-pt-swim-axis="y" data-pt-swim-dir="-1" aria-label="下潛" title="下潛（S／↓）">' + SWIM_ARROW_SVG + '</button>' +
      '<button type="button" class="pt-hud-swim-btn pt-hud-swim-right" data-pt-swim-axis="x" data-pt-swim-dir="1" aria-label="向右" title="向右（D／→）">' + SWIM_ARROW_SVG + '</button>' +
      '</div>' +
      '<div class="pt-hud-swim-vert" role="group" aria-label="游遠游近">' +
      '<button type="button" class="pt-hud-swim-btn pt-hud-swim-far" data-pt-swim-axis="z" data-pt-swim-dir="1" aria-label="游遠，往缸深處游" title="游遠（E）">' + SWIM_FAR_SVG + '<span class="pt-hud-swim-depth-label">遠</span></button>' +
      '<button type="button" class="pt-hud-swim-btn pt-hud-swim-near" data-pt-swim-axis="z" data-pt-swim-dir="-1" aria-label="游近，往鏡頭游" title="游近（Q）">' + SWIM_NEAR_SVG + '<span class="pt-hud-swim-depth-label">近</span></button>' +
      '</div>' +
      '<p class="pt-hud-swim-keys">W／↑ 上浮・S／↓ 下潛・A D 左右・E 游遠・Q 游近</p>' +
      '</div>' +
      // OKI-233：跳水、服裝移到右下角，兩顆分開放，在左下版本列上方的高度。
      '<div class="pt-hud-br" aria-label="秘書動作">' +
      '<button type="button" class="pt-hud-dive pt-hud-sq" data-pt-dive-btn aria-label="秘書跳水，跳進下方水缸" title="跳水">' +
      DIVE_SVG +
      '<span class="pt-hud-sq-label" data-pt-dive-label>跳水</span></button>' +
      '<button type="button" class="pt-hud-outfit pt-hud-sq" data-pt-secretary-outfit-btn aria-label="秘書服裝：預設，點一下換成舞台服" title="換服裝">' +
      OUTFIT_SVG +
      '<span class="pt-hud-sq-label" aria-hidden="true">服裝</span>' +
      '<span class="pt-hud-sr-only" aria-hidden="true" data-pt-secretary-outfit-name>預設</span>' +
      '</button>' +
      '<span class="pt-hud-sr-only" role="status" aria-live="polite" data-pt-secretary-outfit-status></span>' +
      '</div>' +
      '<p class="pt-hud-deploy-ver" data-pt-deploy-ver hidden aria-hidden="true"></p>';
    stage.appendChild(hud);
  }
  mountDeployVersion(hud, win, doc);

  let cardBackdrop = stage.querySelector('[data-pt-status-card]');
  let cardBody = null;
  let cardScroll = null;
  let closeBtn = null;
  if (!cardBackdrop) {
    cardBackdrop = doc.createElement('div');
    cardBackdrop.className = 'pt-status-backdrop';
    cardBackdrop.setAttribute('data-pt-status-card', '');
    cardBackdrop.hidden = true;
    cardBackdrop.innerHTML =
      '<div class="pt-status-card maple-window" role="dialog" aria-modal="true" aria-labelledby="pt-status-title" tabindex="-1">' +
      '<button type="button" class="pt-status-close" data-pt-status-close aria-label="關閉工作狀態">×</button>' +
      '<h2 id="pt-status-title" class="pt-status-title">私人女秘書・工作狀態</h2>' +
      '<div class="pt-status-scroll" data-pt-status-scroll>' +
      '<div class="pt-status-body" data-pt-status-body></div>' +
      '</div>' +
      '</div>';
    stage.appendChild(cardBackdrop);
  }
  const cardDialog = cardBackdrop.querySelector('.pt-status-card');
  cardScroll = cardBackdrop.querySelector('[data-pt-status-scroll]');
  cardBody = cardBackdrop.querySelector('[data-pt-status-body]');
  closeBtn = cardBackdrop.querySelector('[data-pt-status-close]');

  let okiCardBackdrop = stage.querySelector('[data-pt-oki-status-card]');
  if (!okiCardBackdrop) {
    okiCardBackdrop = doc.createElement('div');
    okiCardBackdrop.className = 'pt-status-backdrop';
    okiCardBackdrop.setAttribute('data-pt-oki-status-card', '');
    okiCardBackdrop.hidden = true;
    okiCardBackdrop.innerHTML =
      '<div class="pt-status-card pt-oki-status-card maple-window" role="dialog" aria-modal="true" aria-labelledby="pt-oki-status-title" tabindex="-1">' +
      '<button type="button" class="pt-status-close" data-pt-oki-status-close aria-label="關閉 Oki 工作狀態">×</button>' +
      '<div class="pt-oki-status-heading">' +
      '<img class="pt-oki-status-avatar" data-pt-oki-status-avatar alt="" width="56" height="56" />' +
      '<h2 id="pt-oki-status-title" class="pt-status-title">' + OKI_STATUS_TITLE + '</h2>' +
      '</div>' +
      '<div class="pt-status-scroll" data-pt-oki-status-scroll>' +
      '<div class="pt-status-body" data-pt-oki-status-body></div>' +
      '</div>' +
      '</div>';
    stage.appendChild(okiCardBackdrop);
  }
  const okiCardDialog = okiCardBackdrop.querySelector('.pt-oki-status-card');
  const okiCardBody = okiCardBackdrop.querySelector('[data-pt-oki-status-body]');
  const okiCloseBtn = okiCardBackdrop.querySelector('[data-pt-oki-status-close]');
  const okiAvatarEl = okiCardBackdrop.querySelector('[data-pt-oki-status-avatar]');

  function refreshStatusBodyScroll() {
    syncStatusBodyScroll(cardScroll, cardBody);
  }

  if (cardBody && cardBody.getAttribute('data-pt-scroll-bound') !== '1') {
    cardBody.setAttribute('data-pt-scroll-bound', '1');
    cardBody.addEventListener('scroll', refreshStatusBodyScroll, { passive: true });
  }

  const taskBtn = hud.querySelector('[data-pt-task-btn]');
  const authWrap = hud.querySelector('[data-pt-auth-wrap]');
  const authLabel = hud.querySelector('[data-pt-auth-label]');
  const authMenu = hud.querySelector('[data-pt-auth-menu]');
  const taskBarRow = hud.querySelector('[data-pt-task-bar]');
  const taskBarFill = hud.querySelector('[data-pt-task-bar-fill]');
  const taskBarCount = hud.querySelector('[data-pt-task-bar-count]');

  let secretaryOutfitId = readSecretaryOutfitFromStorage(win.localStorage);
  let tigerView = { status: '待命中', active: [], completedToday: [] };
  let seenCompletedKeys = null;
  let pendingCompletedFlash = false;
  let devQueue = [];
  const statusUi = { doneExpanded: false, queueExpanded: false };
  let cardOpen = false;
  let authMenuOpen = false;
  let loginOpen = false;
  let pendingOpenTasksAfterLogin = false;
  let lastFocus = null;

  function authDisplayName() {
    const raw =
      typeof win.PUNCHCLOCK_USERNAME === 'string' ? win.PUNCHCLOCK_USERNAME.trim() : '';
    if (sessionAuthed) return raw || 'root';
    return '';
  }

  function paintAuthHud() {
    if (!authLabel || !taskBtn) return;
    if (sessionAuthed) {
      const name = authDisplayName();
      authLabel.textContent = name;
      taskBtn.setAttribute('aria-label', name + '，開啟登出選單');
    } else {
      authLabel.textContent = '訪客・點此登入';
      taskBtn.setAttribute('aria-label', '訪客・點此登入');
    }
    taskBtn.setAttribute('aria-expanded', authMenuOpen ? 'true' : 'false');
  }

  function syncAuthMenuLayout() {
    layoutAuthMenuInViewport(doc, win, authMenu, taskBtn);
  }

  function closeAuthMenu() {
    if (!authMenu || !authMenuOpen) return;
    authMenuOpen = false;
    authMenu.hidden = true;
    if (authMenu) authMenu.style.transform = '';
    paintAuthHud();
  }

  function toggleAuthMenu() {
    if (!authMenu || !sessionAuthed) return;
    authMenuOpen = !authMenuOpen;
    authMenu.hidden = !authMenuOpen;
    paintAuthHud();
    if (authMenuOpen) {
      if (typeof win.requestAnimationFrame === 'function') {
        win.requestAnimationFrame(() => syncAuthMenuLayout());
      } else {
        syncAuthMenuLayout();
      }
    } else if (authMenu) {
      authMenu.style.transform = '';
    }
  }

  function bindOpenLoginHandlers(root) {
    if (!root || typeof root.querySelectorAll !== 'function') return;
    const nodes = root.querySelectorAll('[data-pt-open-login]');
    for (let i = 0; i < nodes.length; i++) {
      const node = nodes[i];
      if (node.getAttribute('data-pt-login-bound') === '1') continue;
      node.setAttribute('data-pt-login-bound', '1');
      node.addEventListener('click', (ev) => {
        ev.preventDefault();
        ev.stopPropagation();
        closeAuthMenu();
        closeStatusCard();
        loginModal.open(node);
      });
    }
  }

  function applySessionAuthed() {
    sessionAuthed = true;
    win.PUNCHCLOCK_AUTHENTICATED = true;
    if (!win.PUNCHCLOCK_USERNAME) win.PUNCHCLOCK_USERNAME = 'root';
    if (doc.body) {
      doc.body.classList.remove('is-guest');
      doc.body.classList.add('is-authenticated');
    }
    notifyAuthChanged(win);
    closeAuthMenu();
    paintAuthHud();
    if (pendingOpenTasksAfterLogin) {
      pendingOpenTasksAfterLogin = false;
      if (openTasks) openTasks();
    }
  }

  let loginModal = {
    open() {},
    close() {},
    destroy() {},
    isOpen() {
      return false;
    }
  };

  function bubbleLabel() {
    return bubbleTextForStatus(tigerView.status);
  }

  function refreshCanvasA11y() {
    const label = bubbleLabel();
    canvas.setAttribute(
      'aria-label',
      '私人女秘書場景，目前' + label + '。點選秘書或泡泡，或按 Enter 查看工作狀態。'
    );
  }

  function closeStatusCard() {
    if (!cardOpen) return;
    cardOpen = false;
    cardBackdrop.hidden = true;
    if (lastFocus && typeof lastFocus.focus === 'function') {
      try {
        lastFocus.focus({ preventScroll: true });
      } catch (_e) { /* ignore */ }
    }
    lastFocus = null;
    applyScenePower();
  }

  let okiCardOpen = false;
  let okiLastFocus = null;
  let okiWorkCache = { note: '', since: null, issue: 0, issueUrl: '' };
  let okiSummoned = false;
  let okiSummonTimer = null;

  function paintOkiStatusCard() {
    if (!okiCardBody) return;
    const view = okiStatusView(okiDirectView, okiWorkCache, Date.now(), okiSummoned);
    const look = okiLookForView({ ...view, summoned: okiSummoned || !!(view && view.summoned) }, Date.now());
    if (okiAvatarEl && okiAvatarEl.getAttribute('src') !== look.avatar) {
      okiAvatarEl.setAttribute('src', look.avatar);
    }
    fillOkiStatusCard(okiCardBody, view, {
      fillPipeline: (mount, item) => {
        if (!mount || !item) return;
        mount.appendChild(renderStageProgress(doc, {
          issue: item.issue,
          title: item.note || item.title,
          pr: item.pr,
          stage: item.stage
        }));
      },
      onSummon: summonOkiFigure,
      onDismiss: dismissOkiFigure
    });
  }

  function closeOkiStatusCard() {
    if (!okiCardOpen) return;
    okiCardOpen = false;
    okiCardBackdrop.hidden = true;
    if (okiLastFocus && typeof okiLastFocus.focus === 'function') {
      try {
        okiLastFocus.focus({ preventScroll: true });
      } catch (_e) { /* ignore */ }
    }
    okiLastFocus = null;
    applyScenePower();
  }

  function openOkiStatusCard() {
    closeStatusCard();
    paintOkiStatusCard();
    if (okiCardOpen) return;
    okiLastFocus = doc.activeElement;
    okiCardOpen = true;
    okiCardBackdrop.hidden = false;
    if (okiCloseBtn) okiCloseBtn.focus({ preventScroll: true });
    applyScenePower();
  }

  function clearOkiSummonTimer() {
    if (okiSummonTimer != null) {
      const clear = win.clearTimeout || clearTimeout;
      clear(okiSummonTimer);
      okiSummonTimer = null;
    }
  }

  function dismissOkiFigure() {
    okiSummoned = false;
    clearOkiSummonTimer();
    if (scene && typeof scene.setOkiSummoned === 'function') scene.setOkiSummoned(false);
    if (okiCardOpen) paintOkiStatusCard();
  }

  function summonOkiFigure() {
    if (okiDirectView && okiDirectView.active) return;
    okiSummoned = true;
    clearOkiSummonTimer();
    const start = win.setTimeout || setTimeout;
    okiSummonTimer = unrefTimer(start(() => {
      okiSummonTimer = null;
      dismissOkiFigure();
    }, OKI_SUMMON_MS));
    if (scene && typeof scene.setOkiSummoned === 'function') scene.setOkiSummoned(true);
    if (okiCardOpen) paintOkiStatusCard();
  }

  function statusCardUiOpts() {
    return {
      canLinkGithub: sessionAuthed,
      doneExpanded: statusUi.doneExpanded,
      queueExpanded: statusUi.queueExpanded,
      onToggleDone: () => {
        statusUi.doneExpanded = !statusUi.doneExpanded;
        paintStatusCard();
      },
      onToggleQueue: () => {
        statusUi.queueExpanded = !statusUi.queueExpanded;
        paintStatusCard();
      }
    };
  }

  function paintStatusCard() {
    const ui = Object.assign({}, statusCardUiOpts(), {
      flashCompleted: pendingCompletedFlash
    });
    pendingCompletedFlash = false;
    fillStatusCard(doc, cardBody, { tiger: tigerView, queue: devQueue }, ui);
    if (typeof requestAnimationFrame === 'function') {
      requestAnimationFrame(refreshStatusBodyScroll);
    } else {
      refreshStatusBodyScroll();
    }
  }

  function openStatusCard() {
    closeOkiStatusCard();
    if (cardOpen) return;
    lastFocus = doc.activeElement;
    paintStatusCard();
    cardOpen = true;
    cardBackdrop.hidden = false;
    if (closeBtn) closeBtn.focus({ preventScroll: true });
    applyScenePower();
  }

  function onSceneActivate(target) {
    if (target === 'okiStaff') {
      openOkiStatusCard();
      return;
    }
    if (target === 'monitor') {
      if (!sessionAuthed) {
        showGuestMonitorHintToast(doc, win);
        return;
      }
      if (openTasks) openTasks();
      return;
    }
    if (target === 'handheld') {
      closeStatusCard();
      closeAuthMenu();
      pocketModal.open(canvas);
      return;
    }
    if (target === 'journal') {
      closeStatusCard();
      closeAuthMenu();
      if (openJournal) openJournal();
      return;
    }
    if (target === 'pipeline-portal') {
      closeStatusCard();
      closeAuthMenu();
      goFloor(3);
      return;
    }
    if (target === 'leftPoster') {
      closeStatusCard();
      closeAuthMenu();
      tvPlayer.openFromPoster(canvas);
      return;
    }
    openStatusCard();
  }

  let tasksOpen = false;
  let downloadOpen = false;
  let journalOpen = false;
  let pocketOpen = false;
  let tvOpen = false;
  let tvInWallOpen = false;
  let modalPaused = false;
  let pipelineOpen = false;

  function applyScenePower() {
    const power = privateTeamOverlaysPauseScene({
      modalPaused,
      cardOpen,
      okiCardOpen,
      tvInWallOpen,
      pipelineOpen
    });
    scene.setSceneAnimationPaused(power.animationPaused);
    if (scene && typeof scene.setSceneRenderOnChange === 'function') {
      scene.setSceneRenderOnChange(power.renderOnChange);
    }
  }


  let scene = createScenePlaceholder();
  let sceneMounted = false;
  let officeWorkView = null;
  let okiDirectView = { active: false, staff: 'f', note: '', since: null, lastNote: '', lastSince: null, issue: 0, issueUrl: '', pr: 0, prUrl: '', stage: null, items: [], queue: [] };

  function syncSceneOverlay() {
    const sceneBlocked = tasksOpen || downloadOpen || journalOpen || pocketOpen || tvOpen;
    stage.classList.toggle('pt-roadmap-open', sceneBlocked);
    stage.classList.toggle('pt-pocket-open', pocketOpen);
    scene.setSceneInputEnabled(!sceneBlocked && !loginOpen && !pipelineOpen);
  }

  function setTasksOpen(open) {
    tasksOpen = !!open;
    syncSceneOverlay();
    if (tasksOpen) {
      closeStatusCard();
      closeAuthMenu();
      loginModal.close({ fromManager: true, silent: true });
      if (closeDownload) closeDownload();
    }
  }

  function setDownloadOpen(open) {
    downloadOpen = !!open;
    syncSceneOverlay();
    if (downloadOpen) {
      closeStatusCard();
      closeAuthMenu();
      loginModal.close({ fromManager: true, silent: true });
      if (tasksOpen && closeTasks) closeTasks();
    }
  }

  function setJournalOpen(open) {
    journalOpen = !!open;
    syncSceneOverlay();
    if (journalOpen) {
      closeStatusCard();
      closeAuthMenu();
      loginModal.close({ fromManager: true, silent: true });
      if (tasksOpen && closeTasks) closeTasks();
      if (closeDownload) closeDownload();
    }
  }

  function syncSecretaryOutfitHud() {
    const avatarImg = hud && hud.querySelector ? hud.querySelector('[data-pt-secretary-avatar]') : null;
    if (avatarImg) avatarImg.src = secretaryAvatarUrlForOutfit(secretaryOutfitId);
    const outfitBtn = hud && hud.querySelector ? hud.querySelector('[data-pt-secretary-outfit-btn]') : null;
    if (outfitBtn) {
      const cur = parseSecretaryOutfitId(secretaryOutfitId);
      const curLabel = secretaryOutfitLabel(cur);
      const nextLabel = secretaryOutfitLabel(nextSecretaryOutfitId(cur));
      const nameEl = outfitBtn.querySelector('[data-pt-secretary-outfit-name]');
      if (nameEl) nameEl.textContent = curLabel;
      outfitBtn.setAttribute('data-outfit', cur);
      const on2f = typeof scene.getFloor === 'function' && scene.getFloor() === 2;
      if (!on2f) {
        outfitBtn.setAttribute('aria-label', '秘書服裝：' + curLabel + '，點一下換成' + nextLabel);
        outfitBtn.setAttribute('title', '換成' + nextLabel);
        outfitBtn.removeAttribute('aria-haspopup');
        outfitBtn.setAttribute('aria-expanded', 'false');
      }
    }
  }

  function applySecretaryOutfitChoice(nextRaw) {
    const next = parseSecretaryOutfitId(nextRaw);
    if (next === secretaryOutfitId) return;
    secretaryOutfitId = next;
    writeSecretaryOutfitToStorage(win.localStorage, secretaryOutfitId);
    syncSecretaryOutfitHud();
    scene.setSecretaryOutfit(secretaryOutfitId);
    paintSceneFromTiger();
  }

  function paintSceneFromTiger() {
    const now = typeof performance !== 'undefined' && performance.now ? performance.now() : Date.now();
    scene.noteTigerStatus(tigerView.status, now);
    scene.setSecretarySprite(secretarySpriteUrlForStatus(tigerView.status, secretaryOutfitId));
    scene.setBubbleText(bubbleLabel());
    const board = progressBoardViewFromTiger(tigerView, devQueue.length);
    scene.setMonitorHud({
      cpuPercent: tigerView.cpuPercent,
      ramPercent: tigerView.ramPercent,
      status: tigerView.status,
      issueLine: board.issueLine
    });
  }

  /* SCENE_MOUNT_START */
  function mountSceneWhenReady() {
    if (sceneMounted) return Promise.resolve(scene);
    sceneMounted = true;
    return import('./private-team-scene.js')
      .then(({ mountPrivateTeamScene }) => {
        if (!canvas.parentElement) return null;
        scene.destroy();
        scene = mountPrivateTeamScene(canvas, {
          win,
          doc,
          onActivate: onSceneActivate,
          onDiveChange: paintDiveBtn,
          onFloorChange: paintFloorBtn,
          transition
        });
        canvas.__privateTeamScene = scene;
        scene.setSecretaryOutfit(secretaryOutfitId);
        paintSceneFromTiger();
        if (typeof scene.setOkiDirect === 'function') scene.setOkiDirect(okiDirectView);
        refreshCanvasA11y();
        syncSceneOverlay();
        paintFloorBtn(typeof scene.getFloor === 'function' ? scene.getFloor() : currentFloor());
        return scene;
      })
      .catch(() => {
        sceneMounted = false;
        return null;
      });
  }

  /**
   * OKI-1085：開場後閒置時把「第一次用」才載的東西先備好，第一次點才不會卡：
   * 水族箱（預建＋預編譯，藏起來）、留言板與其他彈窗的 CSS／模組、超時空模組、二樓經絡素材。
   * 一項做完讓出主執行緒再做下一項。
   */
  let cancelPanelPrefetch = null;
  function scheduleIdleAssetPrefetch() {
    // #1085 追加：留言板／彈窗 CSS、超時空模組只花網路、主執行緒很輕，開場後馬上（不等手機的 4 秒延遲）
    // 平行先抓，不排在水族箱預建後面；實測手機原本 6 秒內還沒輪到留言板，第一次點仍要 1.2 秒。
    if (!cancelPanelPrefetch) {
      cancelPanelPrefetch = scheduleIdlePrefetch(win, () => {
        if (!canPrefetchNow(win)) return null;
        const quiet = (p) => Promise.resolve(p).catch(() => null);
        return Promise.all([
          quiet(import('./home-journal-panel.js').then((m) => (typeof m.prefetchJournalPanel === 'function' ? m.prefetchJournalPanel(win, doc) : null))),
          quiet(import('./home-panel-css-loader.js').then((m) => Promise.all([
            typeof m.ensureHomeLoginCss === 'function' ? m.ensureHomeLoginCss(win, doc) : null,
            typeof m.ensureHomeDownloadCss === 'function' ? m.ensureHomeDownloadCss(win, doc) : null
          ]))),
          quiet(loadPipelineModules()),
          // #1106：二樓模組／GLB／外連貼圖只花網路，跟留言板一樣提早抓，不必等水族箱預建。
          quiet(scene && typeof scene.prefetchFloor2Network === 'function' ? scene.prefetchFloor2Network() : null)
        ]);
      }, { delay: 300, idleTimeout: 1500 });
    }
    if (cancelPrefetch) return;
    cancelPrefetch = scheduleIdlePrefetch(win, async () => {
      const steps = [
        () => (scene && typeof scene.prefetchFloorAquarium === 'function' ? scene.prefetchFloorAquarium() : null),
        () => (scene && typeof scene.prefetchFloor2 === 'function' ? scene.prefetchFloor2() : null)
      ];
      for (let i = 0; i < steps.length; i++) {
        if (!canPrefetchNow(win)) return;
        if (scene && typeof scene.getFloor === 'function' && scene.getFloor() === 2) return;
        try { await steps[i](); } catch (_e) { /* 預載失敗可忽略，第一次用時再載 */ }
        await yieldToMain(win);
      }
    });
  }


  function scheduleMountScene() {
    const run = () => {
      const work = transition.cover('boot', async () => {
        const mounted = await mountSceneWhenReady();
        if (mounted && typeof mounted.warmUp === 'function') await mounted.warmUp();
      });
      Promise.resolve(work).then(scheduleIdleAssetPrefetch).catch(() => {
        scheduleIdleAssetPrefetch();
      });
    };
    if (typeof win.requestAnimationFrame === 'function') {
      win.requestAnimationFrame(() => {
        if (typeof win.requestIdleCallback === 'function') {
          win.requestIdleCallback(run, { timeout: 400 });
        } else {
          win.setTimeout(run, 0);
        }
      });
    } else {
      win.setTimeout(run, 0);
    }
  }
  /* SCENE_MOUNT_END */

  refreshCanvasA11y();

  const pocketModal = wireGameBoyModal({
    doc,
    win,
    officeModal,
    onOpenChange: (open) => {
      pocketOpen = !!open;
      syncSceneOverlay();
      if (open) {
        closeStatusCard();
        closeAuthMenu();
        loginModal.close({ fromManager: true, silent: true });
      }
    }
  });

  const tvPlayer = wireOfficeTvPlayer({
    doc,
    win,
    officeModal,
    getScene: () => scene,
    onModalOpenChange: (open) => {
      tvOpen = !!open;
      syncSceneOverlay();
      if (open) {
        closeStatusCard();
        closeAuthMenu();
        loginModal.close({ fromManager: true, silent: true });
      }
    },
    onInWallOpenChange: (open) => {
      tvInWallOpen = !!open;
      applyScenePower();
      if (scene && typeof scene.setLeftPosterPlaying === 'function') {
        scene.setLeftPosterPlaying(open);
      }
      if (!open && stage) stage.classList.remove('pt-tv-floating-open');
      if (open) {
        closeStatusCard();
        closeAuthMenu();
        loginModal.close({ fromManager: true, silent: true });
      }
    },
    onFloatingChange: (floating) => {
      if (stage) stage.classList.toggle('pt-tv-floating-open', !!floating);
    }
  });
  const tvModal = tvPlayer.modal;
  if (officeModal && typeof officeModal.register === 'function') {
    officeModal.register('tv', tvModal);
  }

  loginModal = wireHomeLoginModal({
    doc,
    win,
    fetch: fetchFn,
    officeModal,
    onAuthed: applySessionAuthed,
    onOpenChange: (open) => {
      loginOpen = !!open;
      stage.classList.toggle('pt-login-open', loginOpen);
      scene.setSceneInputEnabled(!loginOpen && !tasksOpen && !downloadOpen && !pocketOpen && !tvOpen);
      if (loginOpen) {
        closeStatusCard();
        closeAuthMenu();
      }
    }
  });

  bindOpenLoginHandlers(hud);

  if (taskBtn) {
    taskBtn.addEventListener('click', (ev) => {
      ev.stopPropagation();
      if (sessionAuthed) {
        closeStatusCard();
        toggleAuthMenu();
        return;
      }
      closeAuthMenu();
      loginModal.open(taskBtn);
    });
  }

  const outfitBtn = hud.querySelector('[data-pt-secretary-outfit-btn]');
  if (outfitBtn) {
    syncSecretaryOutfitHud();
    const stopSceneDrag = (ev) => {
      if (ev.stopPropagation) ev.stopPropagation();
    };
    outfitBtn.addEventListener('pointerdown', stopSceneDrag);
    outfitBtn.addEventListener('mousedown', stopSceneDrag);
    /* 一樓：循環切換秘書服裝。二樓只留固定的 E 款酒紅，隱藏服裝鈕。 */
    outfitBtn.addEventListener('click', (ev) => {
      stopSceneDrag(ev);
      if (ev.preventDefault) ev.preventDefault();
      const floor = typeof scene.getFloor === 'function' ? scene.getFloor() : 1;
      if (floor === 2) return;
      applySecretaryOutfitChoice(nextSecretaryOutfitId(secretaryOutfitId));
      const live = hud.querySelector('[data-pt-secretary-outfit-status]');
      if (live) live.textContent = '已換成' + secretaryOutfitLabel(secretaryOutfitId);
    });
  }

  const downloadBtn = hud.querySelector('[data-pt-open-download]');
  if (downloadBtn && openDownload) {
    downloadBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      closeStatusCard();
      closeAuthMenu();
      openDownload(downloadBtn);
    });
  }

  const floorBtn = hud.querySelector('[data-pt-floor-btn]');
  const floorMenu = hud.querySelector('[data-pt-floor-menu]');
  let floorMenuOpen = false;
  function currentFloor() {
    if (pipelineOpen) return 3;
    return typeof scene.getFloor === 'function' && scene.getFloor() === 2 ? 2 : 1;
  }
  function paintFloorMenu() {
    const cur = currentFloor();
    const name = cur === 3 ? '超時空' : cur === 2 ? '二樓' : '一樓';
    if (floorBtn) {
      floorBtn.setAttribute('aria-label', '切換樓層（目前' + name + '）');
      floorBtn.title = '樓層：目前' + name;
      floorBtn.setAttribute('aria-expanded', floorMenuOpen ? 'true' : 'false');
      const label = floorBtn.querySelector('[data-pt-floor-label]');
      if (label) label.textContent = cur === 1 ? '樓層' : name;
      floorBtn.classList.toggle('is-up', cur !== 1);
    }
    if (floorMenu) {
      floorMenu.querySelectorAll('[data-pt-floor-go]').forEach((opt) => {
        const on = Number(opt.getAttribute('data-pt-floor-go')) === cur;
        opt.setAttribute('aria-checked', on ? 'true' : 'false');
        opt.classList.toggle('is-current', on);
      });
    }
    const floorWrap = floorBtn && floorBtn.closest ? floorBtn.closest('.pt-floor-wrap') : null;
    if (!isFloorHudVisibleForFloor(cur) && floorMenuOpen) {
      floorMenuOpen = false;
      if (floorMenu) floorMenu.hidden = true;
    }
    syncFloorHudVisibility(floorWrap, cur);
    const showDl = syncDownloadHudVisibility(downloadBtn, cur);
    if (!showDl && closeDownload) closeDownload();
  }
  function paintFloorBtn(floor) {
    paintFloorMenu();
    const dive = hud.querySelector('[data-pt-dive-btn]');
    if (dive) dive.hidden = floor === 2;
    const pad = hud.querySelector('[data-pt-swim-pad]');
    if (pad && floor === 2) {
      pad.hidden = true;
      pad.setAttribute('aria-hidden', 'true');
    }
    const outfit = hud.querySelector('[data-pt-secretary-outfit-btn]');
    if (outfit) outfit.hidden = floor === 2;
    if (floor !== 2) syncSecretaryOutfitHud();
  }
  function setFloorMenuOpen(open, focusCurrent) {
    const canShow = isFloorHudVisibleForFloor(currentFloor());
    floorMenuOpen = !!open && !!floorMenu && canShow;
    if (floorMenu) floorMenu.hidden = !floorMenuOpen;
    paintFloorMenu();
    if (floorMenuOpen && focusCurrent && floorMenu) {
      const cur = floorMenu.querySelector('.pt-floor-opt.is-current') || floorMenu.querySelector('.pt-floor-opt');
      if (cur && typeof cur.focus === 'function') cur.focus();
    }
  }
  function closeFirstFloorOverlays() {
    closeStatusCard();
    closeOkiStatusCard();
    closeAuthMenu();
    if ((tvOpen || tvInWallOpen) && tvPlayer && typeof tvPlayer.close === 'function') {
      tvPlayer.close();
    }
    if (journalOpen && closeJournal) closeJournal();
  }

  function dismissSecondFloorOverlays() {
    const f2 = typeof scene.getFloor2 === 'function' ? scene.getFloor2() : null;
    const nj = (f2 && f2.neijing) || (canvas && canvas.__privateTeamNeijing);
    if (nj && typeof nj.setActive === 'function') nj.setActive(false);
    else if (nj && typeof nj.closeShelf === 'function') nj.closeShelf();
    const girl = f2 && f2.girl;
    if (girl && typeof girl.setActive === 'function') girl.setActive(false);
    if (canvas && 'title' in canvas) canvas.title = '';
  }

  function restoreSecondFloorOverlaysIfNeeded() {
    if (pipelineOpen) return;
    if (typeof scene.getFloor !== 'function' || scene.getFloor() !== 2) return;
    const f2 = typeof scene.getFloor2 === 'function' ? scene.getFloor2() : null;
    if (f2 && f2.neijing && typeof f2.neijing.setActive === 'function') f2.neijing.setActive(true);
    if (f2 && f2.girl && typeof f2.girl.setActive === 'function') f2.girl.setActive(true);
  }

  function goFloor(n) {
    setFloorMenuOpen(false);
    closeFirstFloorOverlays();
    if (n !== 2) dismissSecondFloorOverlays();
    if (n === 3) {
      openPipelineRoom();
      return;
    }
    const finishOfficeFloor = () => {
      if (typeof scene.setFloor !== 'function') return;
      const cur = typeof scene.getFloor === 'function' ? scene.getFloor() : 1;
      paintFloorBtn(cur === n ? cur : scene.setFloor(n));
      if (n === 2) restoreSecondFloorOverlaysIfNeeded();
    };
    if (pipelineOpen) {
      Promise.resolve(closePipelineRoom({ transition: true })).then(finishOfficeFloor);
      return;
    }
    finishOfficeFloor();
  }
  if (floorBtn) {
    const stopFloorDrag = (ev) => {
      if (ev.stopPropagation) ev.stopPropagation();
    };
    floorBtn.addEventListener('pointerdown', stopFloorDrag);
    floorBtn.addEventListener('mousedown', stopFloorDrag);
    floorBtn.addEventListener('click', (ev) => {
      stopFloorDrag(ev);
      if (ev.preventDefault) ev.preventDefault();
      setFloorMenuOpen(!floorMenuOpen, ev.detail === 0);
    });
  }
  if (floorMenu) {
    floorMenu.addEventListener('pointerdown', (ev) => ev.stopPropagation());
    floorMenu.addEventListener('mousedown', (ev) => ev.stopPropagation());
    floorMenu.addEventListener('click', (ev) => {
      const opt = ev.target && ev.target.closest ? ev.target.closest('[data-pt-floor-go]') : null;
      if (!opt) return;
      ev.preventDefault();
      ev.stopPropagation();
      goFloor(Number(opt.getAttribute('data-pt-floor-go')));
    });
    floorMenu.addEventListener('keydown', (ev) => {
      if (ev.key !== 'ArrowDown' && ev.key !== 'ArrowUp') return;
      const opts = Array.from(floorMenu.querySelectorAll('[data-pt-floor-go]'));
      const at = opts.indexOf(doc.activeElement);
      const next = opts[(at + (ev.key === 'ArrowDown' ? 1 : opts.length - 1)) % opts.length];
      if (next) {
        ev.preventDefault();
        next.focus();
      }
    });
  }
  function onFloorMenuOutside(ev) {
    if (!floorMenuOpen) return;
    const t = ev.target;
    if (t && t.closest && t.closest('.pt-floor-wrap')) return;
    setFloorMenuOpen(false);
  }
  doc.addEventListener('pointerdown', onFloorMenuOutside, true);

  /* OKI-1050：管線室（3F）。第一次進入用統一過場；離開就整個釋放。 */
  let pipelineRoom = null;
  let pipelineMods = null;
  let pipelineToken = 0;
  function pipelineStatusView() {
    if (officeWorkView && officeWorkView.pipeline) return officeWorkView.pipeline;
    if (!pipelineMods) return null;
    return pipelineMods.status.pipelineViewFromOffice(tigerView, okiDirectView);
  }
  function syncPipelineStatus() {
    if (pipelineRoom) pipelineRoom.setStatus(pipelineStatusView());
  }
  function paintPipeBtn() {
    stage.classList.toggle('pt-pipe-open', pipelineOpen);
    paintFloorMenu();
  }
  paintFloorMenu();
  function loadPipelineModules() {
    if (pipelineMods) return Promise.resolve(pipelineMods);
    return Promise.all([
      import('./private-team-pipeline-room.js'),
      import('./private-team-pipeline-status.js')
    ]).then(([room, status]) => {
      pipelineMods = { room, status };
      return pipelineMods;
    });
  }
  function openPipelineRoom() {
    if (pipelineOpen) return Promise.resolve(pipelineRoom);
    pipelineOpen = true;
    if (scene && typeof scene.setPipelineOpen === 'function') scene.setPipelineOpen(true);
    const token = ++pipelineToken;
    closeFirstFloorOverlays();
    dismissSecondFloorOverlays();
    paintPipeBtn();
    applyScenePower();
    syncSceneOverlay();
    const build = async () => {
      const mods = await loadPipelineModules();
      if (token !== pipelineToken || !pipelineOpen) return null;
      const room = await mods.room.mountPipelineRoom({
        host: stage,
        before: hud,
        win,
        doc,
        onExit: () => closePipelineRoom({ transition: true })
      });
      if (token !== pipelineToken || !pipelineOpen) {
        room.destroy();
        return null;
      }
      pipelineRoom = room;
      stage.__pipelineRoom = room;
      room.setStatus(pipelineStatusView());
      room.setActive(true);
      await room.warmUp();
      return room;
    };
    return transition.cover('pipeline', build, { always: true }).catch((e) => {
      if (typeof console !== 'undefined') console.warn('[3F] 管線室載入失敗', e);
      if (token === pipelineToken) closePipelineRoom();
      return null;
    });
  }
  function finishClosePipelineRoom() {
    if (!pipelineOpen && !pipelineRoom) return;
    pipelineOpen = false;
    if (scene && typeof scene.setPipelineOpen === 'function') scene.setPipelineOpen(false);
    pipelineToken++;
    if (pipelineRoom) {
      pipelineRoom.destroy();
      pipelineRoom = null;
      stage.__pipelineRoom = null;
    }
    paintPipeBtn();
    applyScenePower();
    syncSceneOverlay();
    restoreSecondFloorOverlaysIfNeeded();
    if (canvas && typeof canvas.focus === 'function') {
      try { canvas.focus({ preventScroll: true }); } catch (_e) { /* 略過 */ }
    }
  }
  function closePipelineRoom(opts) {
    const withTransition = !!(opts && opts.transition);
    if (!withTransition) {
      finishClosePipelineRoom();
      return;
    }
    if (!pipelineOpen && !pipelineRoom) return Promise.resolve();
    return transition.cover('pipelineExit', async () => {
      finishClosePipelineRoom();
    }, { always: true });
  }
  const diveBtn = hud.querySelector('[data-pt-dive-btn]');
  const swimPad = hud.querySelector('[data-pt-swim-pad]');
  function paintDiveBtn(active) {
    if (!diveBtn) return;
    const diveLabel = diveBtn.querySelector('[data-pt-dive-label]');
    if (diveLabel) diveLabel.textContent = active ? '上岸' : '跳水';
    diveBtn.setAttribute('aria-pressed', active ? 'true' : 'false');
    diveBtn.setAttribute('aria-label', active ? '秘書上岸，回到座位' : '秘書跳水，跳進下方水缸');
    diveBtn.title = active ? '上岸' : '跳水';
    if (swimPad) {
      const show = !!active && !diveBtn.hidden;
      swimPad.hidden = !show;
      swimPad.setAttribute('aria-hidden', show ? 'false' : 'true');
    }
  }
  if (diveBtn) {
    const stopSceneDrag = (ev) => {
      if (ev.stopPropagation) ev.stopPropagation();
    };
    diveBtn.addEventListener('pointerdown', stopSceneDrag);
    diveBtn.addEventListener('mousedown', stopSceneDrag);
    diveBtn.addEventListener('click', (ev) => {
      stopSceneDrag(ev);
      if (ev.preventDefault) ev.preventDefault();
      closeStatusCard();
      closeAuthMenu();
      const now = typeof win.performance !== 'undefined' && win.performance.now ? win.performance.now() : Date.now();
      scene.playSecretaryDive(now);
    });
  }

  const swimHeld = { x: 0, y: 0, z: 0 };
  const swimKeyCodes = new Set();
  function publishSwimInput() {
    if (typeof scene.setSecretarySwimInput !== 'function') return;
    const keys = swimInputFromKeySet(swimKeyCodes);
    scene.setSecretarySwimInput({
      x: keys.x || swimHeld.x,
      y: keys.y || swimHeld.y,
      z: keys.z || swimHeld.z
    });
  }
  function clearSwimInput() {
    swimHeld.x = 0;
    swimHeld.y = 0;
    swimHeld.z = 0;
    swimKeyCodes.clear();
    publishSwimInput();
  }
  if (swimPad) {
    const stopPad = (ev) => {
      if (ev.stopPropagation) ev.stopPropagation();
      if (ev.preventDefault) ev.preventDefault();
    };
    const buttons = swimPad.querySelectorAll('[data-pt-swim-axis]');
    for (let i = 0; i < buttons.length; i++) {
      const btn = buttons[i];
      const axis = btn.getAttribute('data-pt-swim-axis');
      const dir = Number(btn.getAttribute('data-pt-swim-dir')) || 0;
      const press = (ev) => {
        stopPad(ev);
        if (axis === 'x' || axis === 'y' || axis === 'z') swimHeld[axis] = dir;
        if (btn.classList && btn.classList.add) btn.classList.add('is-pressed');
        publishSwimInput();
      };
      const release = (ev) => {
        stopPad(ev);
        if ((axis === 'x' || axis === 'y' || axis === 'z') && swimHeld[axis] === dir) swimHeld[axis] = 0;
        if (btn.classList && btn.classList.remove) btn.classList.remove('is-pressed');
        publishSwimInput();
      };
      btn.addEventListener('pointerdown', press);
      btn.addEventListener('pointerup', release);
      btn.addEventListener('pointerleave', release);
      btn.addEventListener('pointercancel', release);
      btn.addEventListener('mousedown', stopPad);
    }
    if (doc.addEventListener) {
      doc.addEventListener('pointerup', () => {
        const pressed = swimPad.querySelectorAll('.is-pressed');
        for (let p = 0; p < pressed.length; p++) {
          if (pressed[p].classList && pressed[p].classList.remove) pressed[p].classList.remove('is-pressed');
        }
        if (swimHeld.x || swimHeld.y || swimHeld.z) {
          swimHeld.x = 0;
          swimHeld.y = 0;
          swimHeld.z = 0;
          publishSwimInput();
        }
      });
    }
  }

  doc.addEventListener('click', (ev) => {
    if (authMenu && authMenuOpen) {
      if (!authWrap || (!authWrap.contains(ev.target) && !(taskBtn && taskBtn.contains(ev.target)))) {
        closeAuthMenu();
      }
    }
  });

  paintAuthHud();
  scheduleMountScene();

  if (closeBtn) {
    closeBtn.addEventListener('click', () => closeStatusCard());
  }

  cardBackdrop.addEventListener('click', (ev) => {
    if (ev.target === cardBackdrop) closeStatusCard();
  });

  if (cardDialog) {
    cardDialog.addEventListener('click', (ev) => ev.stopPropagation());
  }

  okiCardBackdrop.addEventListener('click', (ev) => {
    if (ev.target === okiCardBackdrop) closeOkiStatusCard();
  });
  if (okiCardDialog) {
    okiCardDialog.addEventListener('click', (ev) => ev.stopPropagation());
  }
  if (okiCloseBtn) {
    okiCloseBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      closeOkiStatusCard();
    });
  }
  const okiChipBtn = hud.querySelector('[data-pt-oki-staff]');
  if (okiChipBtn) {
    okiChipBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      openOkiStatusCard();
    });
  }

  function onKeyDown(ev) {
    const diving = typeof scene.isSecretaryDiving === 'function' && scene.isSecretaryDiving();
    if (diving && isSwimKeyCode(ev.code) && !isEditableKeyboardTarget(ev.target)) {
      ev.preventDefault();
      swimKeyCodes.add(ev.code);
      publishSwimInput();
      return;
    }
    if (ev.key === 'Escape') {
      if (floorMenuOpen) {
        ev.preventDefault();
        setFloorMenuOpen(false);
        if (floorBtn && typeof floorBtn.focus === 'function') floorBtn.focus();
        return;
      }
      if (pipelineOpen && !cardOpen && !okiCardOpen) {
        ev.preventDefault();
        closePipelineRoom({ transition: true });
        return;
      }
      if (tvOpen || tvInWallOpen) {
        ev.preventDefault();
        if (tvInWallOpen && tvPlayer.isFloating && tvPlayer.isFloating()) {
          tvPlayer.setFloating(false);
          return;
        }
        tvPlayer.close();
        return;
      }
      if (pocketOpen) {
        ev.preventDefault();
        pocketModal.close();
        return;
      }
      if (tasksOpen) {
        ev.preventDefault();
        if (closeTasks) closeTasks();
        return;
      }
      if (loginOpen) {
        ev.preventDefault();
        loginModal.close();
        return;
      }
      if (okiCardOpen) {
        ev.preventDefault();
        closeOkiStatusCard();
        return;
      }
      if (cardOpen) {
        ev.preventDefault();
        closeStatusCard();
        return;
      }
      if (authMenuOpen) {
        ev.preventDefault();
        closeAuthMenu();
        return;
      }
    }
    if (
      !tasksOpen &&
      !downloadOpen &&
      !journalOpen &&
      !pocketOpen &&
      !tvOpen &&
      !tvInWallOpen &&
      !cardOpen &&
      (ev.key === 'Enter' || ev.key === ' ') &&
      ev.target === canvas
    ) {
      ev.preventDefault();
      scene.playSecretaryWave();
      openStatusCard();
    }
  }
  function onKeyUp(ev) {
    if (!swimKeyCodes.size) return;
    if (isSwimKeyCode(ev.code)) {
      ev.preventDefault();
      swimKeyCodes.delete(ev.code);
      publishSwimInput();
    }
  }
  function onWindowBlur() {
    if (swimKeyCodes.size || swimHeld.x || swimHeld.y || swimHeld.z) clearSwimInput();
  }
  doc.addEventListener('keydown', onKeyDown);
  doc.addEventListener('keyup', onKeyUp);
  if (win && win.addEventListener) win.addEventListener('blur', onWindowBlur);

  /** 進度列永遠顯示：沒資料（載入中／失敗／今日還沒有任務）時用「今日完成 —」佔位，不再整列消失。 */
  function applyTaskBar(tiger) {
    if (!taskBarRow) return;
    const prog = taskProgressFromTiger(tiger);
    taskBarRow.hidden = false;
    if (!prog) {
      taskBarRow.setAttribute('aria-label', '今日完成 —');
      if (taskBarFill) taskBarFill.style.width = '0%';
      if (taskBarCount) taskBarCount.textContent = '—';
      return;
    }
    taskBarRow.setAttribute(
      'aria-label',
      '今日完成 ' + prog.completed + '／' + prog.total + '（不含排隊）'
    );
    if (taskBarFill) {
      taskBarFill.style.width = Math.round(prog.fraction * 100) + '%';
    }
    if (taskBarCount) {
      taskBarCount.textContent = prog.completed + '/' + prog.total;
    }
  }

  function applyTiger(tiger) {
    if (!tiger) return;
    const now = typeof performance !== 'undefined' && performance.now ? performance.now() : Date.now();
    if (seenCompletedKeys != null && hasNewCompletedToday(seenCompletedKeys, tiger.completedToday)) {
      scene.playSecretaryDance(now);
      pendingCompletedFlash = true;
    }
    seenCompletedKeys = completedTodayKeys(tiger.completedToday);
    tigerView = tiger;
    paintSceneFromTiger();
    syncPipelineStatus();
    refreshCanvasA11y();
    applyTaskBar(tiger);
    if (cardOpen) paintStatusCard();
  }

  function refreshDevQueue() {
    if (!fetchFn) return;
    fetchSecretaryDevQueue(fetchFn).then((rows) => {
      devQueue = rows;
      if (cardOpen) paintStatusCard();
    });
  }

  /** Node 單測環境的計時器不要拖住行程結束（瀏覽器回傳數字，這裡不動作）。 */
  function unrefTimer(t) {
    if (t && typeof t === 'object' && typeof t.unref === 'function') t.unref();
    return t;
  }
  let officeLoadedOnce = false;
  let officeRecheckTimer = null;
  let officeRecheckCount = 0;
  function scheduleOfficeRecheck() {
    // 失敗或今日資料還是空的（剛冷啟動／重新部署）：不要等 60 秒輪詢，短時間內再補抓，最多 4 次。
    if (officeRecheckTimer != null || officeRecheckCount >= 4) return;
    officeRecheckCount++;
    officeRecheckTimer = unrefTimer((win.setTimeout || setTimeout)(() => {
      officeRecheckTimer = null;
      refreshOfficePublic();
    }, 12_000));
  }

  function applyOkiDirect(view) {
    okiDirectView = view || { active: false, staff: 'f', note: '', since: null, lastNote: '', lastSince: null, issue: 0, issueUrl: '', pr: 0, prUrl: '', stage: null, items: [], queue: [] };
    okiWorkCache = rememberOkiWork(okiWorkCache, okiDirectView);
    if (okiDirectView.active && okiSummoned) {
      dismissOkiFigure();
    }
    if (scene && typeof scene.setOkiDirect === 'function') scene.setOkiDirect(okiDirectView);
    syncPipelineStatus();
    const chip = hud && hud.querySelector ? hud.querySelector('[data-pt-oki-staff]') : null;
    if (!chip) return;
    const pill = okiPillView(okiDirectView, okiWorkCache);
    const look = okiLookForView({ ...okiDirectView, summoned: okiSummoned }, Date.now());
    const img = chip.querySelector('[data-pt-oki-staff-avatar]');
    if (img && img.getAttribute('src') !== look.avatar) img.setAttribute('src', look.avatar);
    const titleEl = chip.querySelector('[data-pt-oki-staff-title]');
    if (titleEl) titleEl.textContent = pill.title;
    const sub = chip.querySelector('[data-pt-oki-staff-sub]');
    if (sub) sub.textContent = pill.sub;
    chip.setAttribute('data-staff', okiDirectView.staff === 'g' ? 'g' : 'f');
    chip.setAttribute('data-look', look.id);
    chip.setAttribute('aria-label', pill.ariaLabel);
    chip.classList.toggle('is-idle', !pill.active);
    chip.hidden = false;
    if (okiCardOpen) paintOkiStatusCard();
  }

  function refreshOfficePublic() {
    if (!fetchFn) return;
    fetchOfficePublicWithRetry(fetchFn, {
      url: '/api/office/public',
      sleep: (ms) => new Promise((resolve) => unrefTimer((win.setTimeout || setTimeout)(resolve, ms)))
    }).then((body) => {
      if (body) {
        const work = officeWorkViewFromPublic(body, Date.now());
        officeWorkView = work;
        applyOkiDirect(work.okiDirect);
        officeLoadedOnce = true;
        applyTiger(work.tiger);
        if (taskProgressFromTiger(work.tiger)) officeRecheckCount = 0;
        else scheduleOfficeRecheck();
        return;
      }
      // 全部重試都失敗：已有舊資料就保留（不要用空資料蓋掉進度列與狀態）；第一次就失敗才畫預設值。
      if (!officeLoadedOnce) applyTiger({ status: '待命中', active: [], completedToday: [] });
      scheduleOfficeRecheck();
    });
  }

  applyTaskBar(null);
  refreshOfficePublic();
  refreshDevQueue();
  const poll = win.setInterval(() => {
    refreshOfficePublic();
    refreshDevQueue();
  }, 60_000);

  return {
    setTasksOpen,
    setDownloadOpen,
    setJournalOpen,
    getLoginModal() {
      return loginModal;
    },
    getTvModal() {
      return tvModal;
    },
    openTv(trigger) {
      tvPlayer.openFromPoster(trigger);
    },
    closeTv(meta) {
      tvPlayer.close(meta);
    },
    openFromPoster(trigger) {
      return tvPlayer.openFromPoster(trigger);
    },
    isTvInWall() {
      return tvPlayer.isInWall();
    },
    setSceneAnimationPaused(paused) {
      modalPaused = !!paused;
      applyScenePower();
    },
    openPipelineRoom,
    closePipelineRoom,
    isPipelineOpen() {
      return pipelineOpen;
    },
    destroy() {
      if (typeof cancelPrefetch === 'function') cancelPrefetch();
      if (typeof cancelPanelPrefetch === 'function') cancelPanelPrefetch();
      if (unbindPageViewport) {
        unbindPageViewport();
        unbindPageViewport = null;
      }
      win.clearInterval(poll);
      if (officeRecheckTimer != null) (win.clearTimeout || clearTimeout)(officeRecheckTimer);
      doc.removeEventListener('keydown', onKeyDown);
      doc.removeEventListener('pointerdown', onFloorMenuOutside, true);
      loginModal.destroy();
      closeAuthMenu();
      closeStatusCard();
      closeOkiStatusCard();
      clearOkiSummonTimer();
      closePipelineRoom();
      setTasksOpen(false);
      if (closeTasks) closeTasks();
      scene.destroy();
    }
  };
}