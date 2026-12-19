/**
 * 首頁「穿越異世界」：點擊後播放約 0.7 秒的全螢幕傳送門光渦過場，再前往 /world。
 * 中鍵、Ctrl／Cmd 點擊等照原本連結行為；從 /world 按上一頁回來時清掉過場。
 */
export const PORTAL_MS = 700;

export function wireHomePortal(opts) {
  const o = opts || {};
  const doc = o.doc || (typeof document !== 'undefined' ? document : null);
  const win = o.win || (typeof window !== 'undefined' ? window : null);
  if (!doc || !win) return null;
  const link = doc.querySelector('[data-world-portal]');
  const fx = doc.querySelector('[data-home-portal-fx]');
  if (!link || !fx) return null;
  const go = o.navigate || ((href) => { win.location.href = href; });
  const wait = o.setTimeout || ((fn, ms) => win.setTimeout(fn, ms));
  let busy = false;

  function onClick(ev) {
    if (!ev || ev.defaultPrevented || ev.button > 0 || ev.metaKey || ev.ctrlKey || ev.shiftKey || ev.altKey) return;
    ev.preventDefault();
    if (busy) return;
    busy = true;
    fx.classList.add('is-active');
    const href = link.getAttribute('href') || '/world';
    wait(() => go(href), PORTAL_MS);
  }

  function reset() {
    busy = false;
    fx.classList.remove('is-active');
  }

  link.addEventListener('click', onClick);
  if (typeof win.addEventListener === 'function') win.addEventListener('pageshow', reset);
  return { link, fx, reset };
}

if (typeof document !== 'undefined') {
  wireHomePortal();
}
