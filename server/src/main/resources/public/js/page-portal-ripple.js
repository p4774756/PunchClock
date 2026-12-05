/**
 * #1372 魚缸 ↔ 經絡頁隱藏傳送門共用的短水波／氣泡轉場。
 * 約 0.5 秒；prefers-reduced-motion 時略過動畫直接換頁。
 */
export const PORTAL_RIPPLE_MS = 500;
export const PORTAL_STYLE_ID = 'aq-page-portal-ripple-style';

export function prefersReducedMotion(win) {
  const w = win || globalThis;
  const q = w && w.matchMedia && w.matchMedia('(prefers-reduced-motion: reduce)');
  return !!(q && q.matches);
}

function ensureRippleStyle(doc) {
  if (!doc || !doc.getElementById || doc.getElementById(PORTAL_STYLE_ID)) return;
  const el = doc.createElement('style');
  el.id = PORTAL_STYLE_ID;
  el.textContent = `
.aq-page-portal-ripple{position:fixed;inset:0;z-index:9999;overflow:hidden;pointer-events:none;background:rgba(6,25,49,0);animation:aq-portal-fade ${PORTAL_RIPPLE_MS}ms ease-in forwards}
.aq-page-portal-ripple i{position:absolute;left:50%;top:58%;border:2px solid rgba(168,228,255,.9);border-radius:50%;box-sizing:border-box;animation:aq-portal-ring ${PORTAL_RIPPLE_MS}ms ease-out forwards}
.aq-page-portal-ripple i:nth-child(1){width:10px;height:10px;margin:-5px 0 0 -5px}
.aq-page-portal-ripple i:nth-child(2){width:10px;height:10px;margin:-5px 0 0 -5px;animation-delay:80ms;border-color:rgba(255,255,255,.55)}
.aq-page-portal-ripple b{position:absolute;border-radius:50%;background:rgba(200,236,255,.85);box-shadow:0 0 0 1px rgba(255,255,255,.35) inset;animation:aq-portal-bubble 480ms ease-out forwards}
.aq-page-portal-ripple b:nth-child(3){left:46%;bottom:38%;width:5px;height:5px;animation-delay:40ms}
.aq-page-portal-ripple b:nth-child(4){left:53%;bottom:36%;width:3px;height:3px;animation-delay:120ms}
.aq-page-portal-ripple b:nth-child(5){left:50%;bottom:42%;width:4px;height:4px;animation-delay:20ms}
@keyframes aq-portal-fade{from{background:rgba(6,25,49,0)}to{background:rgba(6,25,49,.62)}}
@keyframes aq-portal-ring{from{transform:scale(1);opacity:.95}to{transform:scale(48);opacity:0}}
@keyframes aq-portal-bubble{from{transform:translateY(0);opacity:.9}to{transform:translateY(-70px);opacity:0}}
@media (prefers-reduced-motion:reduce){.aq-page-portal-ripple,.aq-page-portal-ripple i,.aq-page-portal-ripple b{animation:none!important}}
`;
  const host = doc.head || doc.documentElement || doc.body;
  if (host && host.appendChild) host.appendChild(el);
}

/**
 * 播放短水波轉場後前往 href。
 * opts.assign 可替換 win.location 賦值（測試用）。
 * 回傳 Promise，在導向當下 resolve。
 */
export function playPortalRipple(opts) {
  const o = opts || {};
  const win = o.win || globalThis;
  const doc = o.doc || (win && win.document);
  const href = o.href;
  const duration = o.duration != null ? o.duration : PORTAL_RIPPLE_MS;
  const assign = o.assign || ((url) => {
    if (win && win.location) win.location.assign ? win.location.assign(url) : (win.location.href = url);
  });
  if (href == null || href === '') return Promise.resolve();
  if (!doc || prefersReducedMotion(win) || duration <= 0) {
    assign(href);
    return Promise.resolve();
  }
  ensureRippleStyle(doc);
  const layer = doc.createElement('div');
  layer.className = 'aq-page-portal-ripple';
  layer.setAttribute('aria-hidden', 'true');
  layer.innerHTML = '<i></i><i></i><b></b><b></b><b></b>';
  const parent = doc.body || doc.documentElement;
  if (parent && parent.appendChild) parent.appendChild(layer);
  return new Promise((resolve) => {
    const go = () => {
      assign(href);
      resolve();
    };
    if (win && typeof win.setTimeout === 'function') win.setTimeout(go, duration);
    else go();
  });
}
