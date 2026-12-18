/** 同源浮層內嵌頁（裝置管理／下載／登入）的關閉與登出導向（#1220）。 */

export const CLOSE_OVERLAY_TYPE = 'punchclock:close-overlay';

export function isEmbeddedWindow(win) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : undefined);
  if (!w) return false;
  try {
    if (w.parent && w.parent !== w) return true;
  } catch (_e) {
    return true;
  }
  try {
    const search = (w.location && w.location.search) || '';
    return /(?:^|[?&])embed=1(?:&|#|$)/.test(String(search));
  } catch (_e) {
    return false;
  }
}

export function closeOverlayMessage() {
  return { type: CLOSE_OVERLAY_TYPE };
}

export function isCloseOverlayMessage(event, expectedOrigin) {
  if (!event) return false;
  if (event.origin !== expectedOrigin) return false;
  const data = event.data;
  return !!(data && typeof data === 'object' && data.type === CLOSE_OVERLAY_TYPE);
}

export function postCloseOverlay(win) {
  const w = win || (typeof globalThis !== 'undefined' ? globalThis : undefined);
  if (!w || !w.parent || w.parent === w) return false;
  const origin = (w.location && w.location.origin) || '*';
  if (typeof w.parent.postMessage !== 'function') return false;
  w.parent.postMessage(closeOverlayMessage(), origin);
  return true;
}

export function embeddedLogoutTarget() {
  return '/console.html?embed=1';
}

/** 把既有 next 改成帶 embed=1 的裝置頁，保留 hash 與 open= 參數。 */
export function withEmbedNext(rawNext) {
  const raw = String(rawNext == null ? '' : rawNext).trim() || '/console.html';
  let path = raw;
  let query = '';
  let hash = '';
  const hashAt = path.indexOf('#');
  if (hashAt >= 0) {
    hash = path.slice(hashAt);
    path = path.slice(0, hashAt);
  }
  const qAt = path.indexOf('?');
  if (qAt >= 0) {
    query = path.slice(qAt + 1);
    path = path.slice(0, qAt);
  }
  if (path === '/console' || path === '/' || path === '') {
    path = '/console.html';
  }
  if (path !== '/console.html') {
    path = '/console.html';
  }
  const params = new URLSearchParams(query);
  params.set('embed', '1');
  const kept = [];
  if (params.get('embed') === '1') kept.push('embed=1');
  const open = params.get('open');
  if (open === 'tasks') {
    kept.push('open=' + open);
  }
  return path + (kept.length ? '?' + kept.join('&') : '') + hash;
}

export function rewriteLoginHref(href) {
  const raw = String(href || '');
  let url;
  try {
    url = new URL(raw, 'http://punchclock.local');
  } catch (_e) {
    return raw;
  }
  if (url.pathname !== '/login') return raw;
  const next = withEmbedNext(url.searchParams.get('next') || '/console.html');
  const params = new URLSearchParams();
  if (url.searchParams.get('error') === '1') params.set('error', '1');
  params.set('next', next);
  const search = params.toString();
  return url.pathname + (search ? '?' + search : '') + url.hash;
}

export function rewriteLoginLinksForEmbed(doc, win) {
  if (!doc || !isEmbeddedWindow(win)) return;
  const links = doc.querySelectorAll && doc.querySelectorAll('a[href^="/login"]');
  if (links) {
    for (const a of links) {
      const href = a.getAttribute && a.getAttribute('href');
      if (!href) continue;
      a.setAttribute('href', rewriteLoginHref(href));
    }
  }
  const inputs = doc.querySelectorAll && doc.querySelectorAll('form[action="/login"] input[name="next"], form.form-signin input[name="next"]');
  if (inputs && inputs.length) {
    for (const input of inputs) {
      input.setAttribute('value', withEmbedNext(input.getAttribute('value') || input.value || ''));
    }
  } else if (doc.querySelectorAll) {
    const forms = doc.querySelectorAll('form[action="/login"], form.form-signin');
    for (const form of forms) {
      const hidden = (doc.createElement && doc.createElement('input')) || null;
      if (!hidden) continue;
      hidden.type = 'hidden';
      hidden.name = 'next';
      hidden.setAttribute('name', 'next');
      hidden.setAttribute('value', withEmbedNext('/console.html'));
      if (typeof form.appendChild === 'function') form.appendChild(hidden);
    }
  }
}

export function isEmbedTypingTarget(el) {
  if (!el || !el.tagName) return false;
  const tag = String(el.tagName).toLowerCase();
  if (tag === 'input' || tag === 'textarea' || tag === 'select') return true;
  if (el.isContentEditable) return true;
  if (typeof el.getAttribute === 'function') {
    const ce = el.getAttribute('contenteditable');
    if (ce != null && ce !== 'false') return true;
  }
  return false;
}

function isEmbedCloseLink(el) {
  if (!el || typeof el.closest !== 'function') return null;
  return el.closest('a.maple-close-x, a.console-close-x, [data-embed-close]');
}

/** 下載頁內嵌時，點到卡片（.download-root）以外的地方算點背景。 */
export function isDownloadBackdropClick(doc, target) {
  const body = doc && doc.body;
  if (!body || !body.classList || typeof body.classList.contains !== 'function' || !body.classList.contains('download-page')) return false;
  if (!target || typeof target.closest !== 'function') return true;
  return !target.closest('.download-root');
}

const wired = new WeakSet();

export function wireEmbedClose(opts) {
  const o = opts || {};
  const w = o.win || (typeof window !== 'undefined' ? window : undefined);
  const d = o.doc || (w && w.document);
  if (!w || !d) return null;
  if (wired.has(d)) return { already: true };
  wired.add(d);

  function onClick(ev) {
    const el = ev && ev.target;
    // #1290 下載浮層：內嵌時只有白色卡片，點卡片以外的空白處（等同點背景）關閉
    if (isEmbeddedWindow(w) && isDownloadBackdropClick(d, el)) {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      postCloseOverlay(w);
      return;
    }
    const link = isEmbedCloseLink(el) || (el && el.parentElement && isEmbedCloseLink(el.parentElement));
    if (!link) return;
    if (!isEmbeddedWindow(w)) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    postCloseOverlay(w);
  }

  function onKey(ev) {
    if (!ev) return;
    const esc = ev.key === 'Escape' || ev.key === 'Esc';
    // #1964 底下提示寫 [← / Esc]：← 也關閉內嵌視窗（打字中、或有子視窗開著時除外）
    const left = ev.key === 'ArrowLeft' || ev.key === 'Left';
    if (!esc && !left) return;
    if (left) {
      if (ev.defaultPrevented || ev.ctrlKey || ev.metaKey || ev.altKey || ev.shiftKey) return;
      if (isEmbedTypingTarget(ev.target) || isEmbedTypingTarget(d.activeElement)) return;
      if (d.body && d.body.classList && typeof d.body.classList.contains === 'function'
          && d.body.classList.contains('console-login-open')) return;
    }
    const loginModal = d.getElementById && d.getElementById('consoleLoginModal');
    if (loginModal && loginModal.hidden !== true && !(typeof loginModal.hasAttribute === 'function' && loginModal.hasAttribute('hidden'))) {
      return;
    }
    if (!isEmbeddedWindow(w)) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    postCloseOverlay(w);
  }

  if (typeof d.addEventListener === 'function') d.addEventListener('click', onClick);
  if (typeof w.addEventListener === 'function') w.addEventListener('keydown', onKey);

  const apply = () => rewriteLoginLinksForEmbed(d, w);
  if (d.readyState === 'loading' && typeof d.addEventListener === 'function') {
    d.addEventListener('DOMContentLoaded', apply);
  } else {
    apply();
  }
  if (isEmbeddedWindow(w) && d.documentElement && d.documentElement.classList) {
    d.documentElement.classList.add('is-embed');
  }
  if (isEmbeddedWindow(w) && d.body && d.body.classList) {
    d.body.classList.add('is-embed');
  }

  return {
    onClick,
    onKey,
    destroy() {
      if (typeof d.removeEventListener === 'function') d.removeEventListener('click', onClick);
      if (typeof w.removeEventListener === 'function') w.removeEventListener('keydown', onKey);
      wired.delete(d);
    }
  };
}

if (typeof window !== 'undefined' && typeof document !== 'undefined') {
  wireEmbedClose({ win: window, doc: document });
}
