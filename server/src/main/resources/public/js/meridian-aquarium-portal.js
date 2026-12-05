/**
 * #1372 經絡頁角落偶爾漂過的半透明小氣泡：點一下經水波轉場回到魚缸首頁。
 * 八段錦覆蓋層開著時不出現。不改經絡控制或模特檔。
 */
import { playPortalRipple, prefersReducedMotion } from './page-portal-ripple.js';

export const PORTAL_MIN_MS = 40000;
export const PORTAL_MAX_MS = 90000;
export const PORTAL_DRIFT_MS = 9000;
export const PORTAL_HREF = '/';
export const PORTAL_LABEL = '回到像素魚缸';

export function nextPortalDelay(rng) {
  const r = typeof rng === 'function' ? rng() : Math.random();
  const u = Math.max(0, Math.min(1, Number(r) || 0));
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
.mh-aqua-portal{position:fixed;left:0.7rem;bottom:calc(env(safe-area-inset-bottom,0px) + 5.6rem);z-index:15;width:22px;height:22px;padding:0;margin:0;border:0;background:transparent;cursor:pointer;opacity:0;pointer-events:none;appearance:none;-webkit-appearance:none}
.mh-aqua-portal.is-in{pointer-events:auto;animation:mh-aqua-portal-drift 9s linear forwards}
.mh-aqua-portal.is-in.is-instant{opacity:.72;animation:none;transform:translate(36px,-10px)}
.mh-aqua-portal:focus{outline:none}
.mh-aqua-portal:focus-visible{outline:2px solid rgba(200,236,255,.7);outline-offset:3px;border-radius:50%}
.mh-aqua-portal-dot{display:block;width:11px;height:11px;margin:5px auto 0;border-radius:50%;background:radial-gradient(circle at 35% 30%,rgba(255,255,255,.9),rgba(150,214,240,.45) 45%,rgba(80,160,200,.22) 70%,rgba(80,160,200,0) 100%);box-shadow:0 0 0 1px rgba(200,236,255,.28),0 0 6px rgba(160,220,255,.25);opacity:.7}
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

export function mountMeridianAquaPortal(opts) {
  const o = opts || {};
  const win = o.win || globalThis;
  const doc = o.doc || (win && win.document);
  if (!doc || typeof doc.createElement !== 'function') return null;
  ensureStyle(doc);
  const btn = doc.createElement('button');
  btn.type = 'button';
  btn.className = 'mh-aqua-portal';
  btn.setAttribute('data-mh-aqua-portal', '');
  btn.setAttribute('aria-label', PORTAL_LABEL);
  btn.setAttribute('title', PORTAL_LABEL);
  btn.hidden = true;
  btn.innerHTML = '<span class="mh-aqua-portal-dot" aria-hidden="true"></span>';
  const parent = (doc.getElementById && doc.getElementById('meridianPage')) || doc.body || doc.documentElement;
  if (parent && parent.appendChild) parent.appendChild(btn);

  let showTimer = 0;
  let hideTimer = 0;
  let visible = false;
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
    const delay = o.nextDelay != null ? o.nextDelay : nextPortalDelay(rng);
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

  let poll = 0;
  function watchOverlay() {
    if (overlayOpen() && visible) hide();
  }
  if (win && typeof win.setInterval === 'function') poll = win.setInterval(watchOverlay, 500);

  if (shouldForceShow(win) || o.showNow) show();
  else schedule();

  const api = {
    button: btn,
    showNow: show,
    hide,
    isVisible: () => visible && !btn.hidden,
    destroy() {
      clearTimers();
      if (poll && win && typeof win.clearInterval === 'function') win.clearInterval(poll);
      if (btn.removeEventListener) btn.removeEventListener('click', onClick);
      if (btn.parentNode && btn.parentNode.removeChild) btn.parentNode.removeChild(btn);
    }
  };
  if (win) win.__meridianAquaPortal = api;
  return api;
}

if (typeof document !== 'undefined') {
  mountMeridianAquaPortal({ doc: document, win: window });
}
