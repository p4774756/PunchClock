/**
 * #1372 / #1383 經絡頁回魚缸：角落常駐低調小魚，點一下經水波轉場回到魚缸首頁。
 * 另有偶爾漂過的半透明小氣泡。八段錦覆蓋層開著時氣泡不出現。不改經絡控制或模特檔。
 */
import { playPortalRipple, prefersReducedMotion } from './page-portal-ripple.js';

export const PORTAL_MIN_MS = 12000;
export const PORTAL_MAX_MS = 25000;
export const PORTAL_FIRST_MIN_MS = 1200;
export const PORTAL_FIRST_MAX_MS = 5000;
export const PORTAL_DRIFT_MS = 9000;
export const PORTAL_HREF = '/';
export const PORTAL_LABEL = '回魚缸';
export const HOME_LABEL = '回魚缸';

const HOME_FISH_HTML = [
  '<svg class="mh-aqua-home-fish mh-aqua-home-fish--smooth" viewBox="0 0 24 14" aria-hidden="true">',
  '<path fill="currentColor" fill-rule="evenodd" d="M2.4 1.1 8 6.4 2.4 12.5 4.1 7.2zm5.7 5.3c.1-3.5 4.2-5.5 8.6-4.5 2.7.7 4.9 2.4 5.1 4.5-.2 2.1-2.4 3.8-5.1 4.5-4.4 1-8.5-1-8.6-4.5zm9.7-1.7a1.05 1.05 0 1 0 .02 0z"/>',
  '<path fill="currentColor" d="M12.1 2.5 13.6.5 15.4 2.9z"/>',
  '</svg>',
  '<svg class="mh-aqua-home-fish mh-aqua-home-fish--pixel" viewBox="0 0 16 10" shape-rendering="crispEdges" aria-hidden="true">',
  '<rect x="0" y="3" width="1" height="4" fill="currentColor"/>',
  '<rect x="1" y="2" width="1" height="2" fill="currentColor"/>',
  '<rect x="1" y="6" width="1" height="2" fill="currentColor"/>',
  '<rect x="2" y="3" width="2" height="4" fill="currentColor"/>',
  '<rect x="7" y="0" width="3" height="1" fill="currentColor"/>',
  '<rect x="5" y="1" width="6" height="1" fill="currentColor"/>',
  '<rect x="4" y="2" width="8" height="1" fill="currentColor"/>',
  '<rect x="4" y="3" width="6" height="1" fill="currentColor"/>',
  '<rect x="11" y="3" width="2" height="1" fill="currentColor"/>',
  '<rect x="4" y="4" width="10" height="1" fill="currentColor"/>',
  '<rect x="4" y="5" width="9" height="1" fill="currentColor"/>',
  '<rect x="4" y="6" width="8" height="1" fill="currentColor"/>',
  '<rect x="5" y="7" width="6" height="1" fill="currentColor"/>',
  '<rect x="7" y="8" width="3" height="1" fill="currentColor"/>',
  '</svg>'
].join('');

export function nextPortalDelay(rng, first) {
  const r = typeof rng === 'function' ? rng() : Math.random();
  const u = Math.max(0, Math.min(1, Number(r) || 0));
  if (first) {
    return PORTAL_FIRST_MIN_MS + Math.floor(u * (PORTAL_FIRST_MAX_MS - PORTAL_FIRST_MIN_MS));
  }
  return PORTAL_MIN_MS + Math.floor(u * (PORTAL_MAX_MS - PORTAL_MIN_MS));
}

export function isBaduanjinOpen(win) {
  return !!(win && win.__baduanjin && win.__baduanjin.state && win.__baduanjin.state.open);
}

export function shouldForceShow(win) {
  try {
    const q = new URLSearchParams((win && win.location && win.location.search) || '');
    return q.get('mhPortal') === '1' || q.get('portal') === '1';
  } catch (_e) {
    return false;
  }
}

function ensureStyle(doc) {
  if (!doc || !doc.getElementById || doc.getElementById('mh-aqua-portal-style')) return;
  const el = doc.createElement('style');
  el.id = 'mh-aqua-portal-style';
  el.textContent = `
.mh-aqua-home{position:fixed;left:.65rem;bottom:calc(env(safe-area-inset-bottom,0px) + 6.8rem);z-index:16;width:36px;height:36px;padding:0;margin:0;border:0;background:transparent;cursor:pointer;opacity:.5;appearance:none;-webkit-appearance:none}
.mh-aqua-home:hover,.mh-aqua-home:focus-visible{opacity:.95}
.mh-aqua-home:focus{outline:none}
.mh-aqua-home:focus-visible{outline:2px solid rgba(200,236,255,.7);outline-offset:3px;border-radius:50%}
.mh-aqua-home-fish{display:block;width:22px;height:13px;margin:11px auto 0;color:rgba(200,236,255,.95);filter:drop-shadow(0 0 3px rgba(160,220,255,.4));overflow:visible}
.mh-aqua-home-fish--pixel{display:none}
.mh-aqua-portal{position:fixed;left:calc(.65rem + 2.05rem);bottom:calc(env(safe-area-inset-bottom,0px) + 7.05rem);z-index:15;width:22px;height:22px;padding:0;margin:0;border:0;background:transparent;cursor:pointer;opacity:0;pointer-events:none;appearance:none;-webkit-appearance:none}
.mh-aqua-portal.is-in{pointer-events:auto;animation:mh-aqua-portal-drift 9s linear forwards}
.mh-aqua-portal.is-in.is-instant{opacity:.72;animation:none;transform:translate(36px,-10px)}
.mh-aqua-portal:focus{outline:none}
.mh-aqua-portal:focus-visible{outline:2px solid rgba(200,236,255,.7);outline-offset:3px;border-radius:50%}
.mh-aqua-portal-dot{display:block;width:11px;height:11px;margin:5px auto 0;border-radius:50%;background:radial-gradient(circle at 35% 30%,rgba(255,255,255,.9),rgba(150,214,240,.45) 45%,rgba(80,160,200,.22) 70%,rgba(80,160,200,0) 100%);box-shadow:0 0 0 1px rgba(200,236,255,.28),0 0 6px rgba(160,220,255,.25);opacity:.7}
@media (max-width:720px){
  .mh-aqua-home{left:.5rem;bottom:calc(env(safe-area-inset-bottom,0px) + 6.15rem)}
  .mh-aqua-portal{left:calc(.5rem + 2.05rem);bottom:calc(env(safe-area-inset-bottom,0px) + 6.4rem)}
}
@media (prefers-reduced-motion:reduce){
  .mh-aqua-portal.is-in{animation:none;opacity:.72}
}
@keyframes mh-aqua-portal-drift{
  0%{opacity:0;transform:translate(0,8px)}
  8%{opacity:.72;transform:translate(8px,0)}
  80%{opacity:.6;transform:translate(72px,-14px)}
  100%{opacity:0;transform:translate(88px,-18px)}
}
`;
  const host = doc.head || doc.documentElement || doc.body;
  if (host && host.appendChild) host.appendChild(el);
}

function makeButton(doc, className, dataAttr, label, html) {
  const btn = doc.createElement('button');
  btn.type = 'button';
  btn.className = className;
  if (typeof btn.setAttribute === 'function') {
    btn.setAttribute(dataAttr, '');
    btn.setAttribute('aria-label', label);
    btn.setAttribute('title', label);
  }
  btn.innerHTML = html;
  return btn;
}

export function mountMeridianAquaPortal(opts) {
  const o = opts || {};
  const win = o.win || globalThis;
  const doc = o.doc || (win && win.document);
  if (!doc || typeof doc.createElement !== 'function') return null;
  ensureStyle(doc);
  const parent = (doc.getElementById && doc.getElementById('meridianPage')) || doc.body || doc.documentElement;
  const btn = makeButton(doc, 'mh-aqua-portal', 'data-mh-aqua-portal', PORTAL_LABEL, '<span class="mh-aqua-portal-dot" aria-hidden="true"></span>');
  btn.hidden = true;
  const home = makeButton(doc, 'mh-aqua-home', 'data-mh-aqua-home', HOME_LABEL, HOME_FISH_HTML);
  if (parent && parent.appendChild) {
    parent.appendChild(home);
    parent.appendChild(btn);
  }

  let showTimer = 0;
  let hideTimer = 0;
  let visible = false;
  let firstSchedule = true;
  const reduced = prefersReducedMotion(win);
  const driftMs = o.driftMs != null ? o.driftMs : (reduced ? 0 : PORTAL_DRIFT_MS);
  const rng = o.rng || Math.random;

  function overlayOpen() {
    return typeof o.isOverlayOpen === 'function' ? !!o.isOverlayOpen() : isBaduanjinOpen(win);
  }

  function clearTimers() {
    if (win && typeof win.clearTimeout === 'function') {
      if (showTimer) win.clearTimeout(showTimer);
      if (hideTimer) win.clearTimeout(hideTimer);
    }
    showTimer = 0;
    hideTimer = 0;
  }

  function hide() {
    visible = false;
    btn.hidden = true;
    btn.classList.remove('is-in', 'is-instant');
    if (hideTimer && win && typeof win.clearTimeout === 'function') win.clearTimeout(hideTimer);
    hideTimer = 0;
  }

  function show() {
    if (overlayOpen()) {
      hide();
      schedule();
      return;
    }
    visible = true;
    btn.hidden = false;
    btn.classList.toggle('is-instant', driftMs <= 0);
    btn.classList.add('is-in');
    if (driftMs > 0 && win && typeof win.setTimeout === 'function') {
      hideTimer = win.setTimeout(() => {
        hide();
        schedule();
      }, driftMs);
    }
  }

  function schedule() {
    if (o.auto === false) return;
    if (showTimer && win && typeof win.clearTimeout === 'function') win.clearTimeout(showTimer);
    let delay;
    if (o.nextDelay != null) delay = o.nextDelay;
    else if (firstSchedule) {
      firstSchedule = false;
      delay = nextPortalDelay(rng, true);
    } else {
      delay = nextPortalDelay(rng, false);
    }
    if (win && typeof win.setTimeout === 'function') {
      showTimer = win.setTimeout(() => {
        showTimer = 0;
        show();
      }, delay);
    }
  }

  function onClick(ev) {
    if (ev && typeof ev.preventDefault === 'function') ev.preventDefault();
    if (ev && typeof ev.stopPropagation === 'function') ev.stopPropagation();
    playPortalRipple({ win, doc, href: o.href || PORTAL_HREF, assign: o.assign });
  }

  if (btn.addEventListener) btn.addEventListener('click', onClick);
  if (home.addEventListener) home.addEventListener('click', onClick);

  let poll = 0;
  function watchOverlay() {
    if (overlayOpen() && visible) hide();
  }
  if (win && typeof win.setInterval === 'function') poll = win.setInterval(watchOverlay, 500);

  if (shouldForceShow(win) || o.showNow) {
    firstSchedule = false;
    show();
  } else schedule();

  const api = {
    button: btn,
    homeButton: home,
    showNow: show,
    hide,
    isVisible: () => visible && !btn.hidden,
    destroy() {
      clearTimers();
      if (poll && win && typeof win.clearInterval === 'function') win.clearInterval(poll);
      if (btn.removeEventListener) btn.removeEventListener('click', onClick);
      if (home.removeEventListener) home.removeEventListener('click', onClick);
      if (btn.parentNode && btn.parentNode.removeChild) btn.parentNode.removeChild(btn);
      if (home.parentNode && home.parentNode.removeChild) home.parentNode.removeChild(home);
    }
  };
  if (win) win.__meridianAquaPortal = api;
  return api;
}

if (typeof document !== 'undefined') {
  mountMeridianAquaPortal({ doc: document, win: window });
}
