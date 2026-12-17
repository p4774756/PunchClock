/**
 * #1528 裝置主控台掛到任意容器：mountConsole(el)。
 * 首頁面板用它把 /console 的同一份畫面放進來（不用 iframe），沒登入先在同一個面板登入，登入後才載入儀表板程式。
 * /console 直接開時 console-boot.js 也走同一套登入與啟動流程。
 */
import { applySignedInSession, persistCsrf } from './admin-session.js';
import { submitConsoleLogin, toggleLoginPasswordVisibility } from './console-login-modal.js';

export const CONSOLE_STYLES = [
  '/css/dashboard.css',
  '/css/console.css',
  '/css/confirm-edit.css',
  '/css/maple-base.css',
  '/css/dev-guest-ui.css',
  '/css/login.css',
  '/css/gallery-admin.css',
  '/css/bbs.css',
  '/css/bbs-console.css'
];

let started = null;

export function ensureConsoleStyles(doc) {
  const d = doc || document;
  const head = d.head || d.getElementsByTagName('head')[0];
  if (!head) return 0;
  let added = 0;
  // 沿用首頁 CSS 的版本參數（?v=…），避開手機快取的舊檔
  let query = '';
  for (const l of Array.from(d.querySelectorAll('link[rel="stylesheet"]'))) {
    const h = l.getAttribute('href') || '';
    const q = h.indexOf('?v=');
    if (h.startsWith('/css/') && q > 0) { query = h.slice(q); break; }
  }
  for (const href of CONSOLE_STYLES) {
    const exists = Array.from(d.querySelectorAll('link[rel="stylesheet"]')).some((l) => {
      const h = l.getAttribute('href') || '';
      return h === href || h.split('?')[0] === href;
    });
    if (exists) continue;
    const link = d.createElement('link');
    link.rel = 'stylesheet';
    link.href = href + query;
    head.appendChild(link);
    added += 1;
  }
  return added;
}

/** 從 /console 的 HTML 取出 #consoleRoot 內容。 */
export function extractConsoleRoot(html, doc) {
  const d = doc || document;
  const Parser = (d.defaultView && d.defaultView.DOMParser) || (typeof DOMParser !== 'undefined' ? DOMParser : null);
  if (!html || !Parser) return null;
  const parsed = new Parser().parseFromString(String(html), 'text/html');
  const root = parsed.getElementById('consoleRoot');
  return root ? root.innerHTML : null;
}

export function setRootAuth(root, authed, isAdmin) {
  if (!root || !root.classList) return;
  root.classList.toggle('is-authenticated', !!authed);
  root.classList.toggle('is-guest', !authed);
  // #1926 沒傳 isAdmin 時沿用頁面上的身分（window.PUNCHCLOCK_IS_ADMIN）
  const admin = isAdmin === undefined
    ? (typeof window !== 'undefined' && window.PUNCHCLOCK_IS_ADMIN !== false)
    : !!isAdmin;
  root.classList.toggle('is-admin', !!authed && admin);
  root.classList.toggle('is-member', !!authed && !admin);
}

/** 載入並啟動儀表板程式（只做一次）。 */
export function startConsole(opts) {
  if (started) return started;
  const o = opts || {};
  started = (async () => {
    await import('./dash-tab.js');
    await Promise.all([import('./device-fold.js'), import('./device-head-badge.js'), import('./relative-time.js')]);
    await import('./dashboard.js');
    const boot = await import('./console-boot.js');
    boot.bootConsole({ embedded: !!o.embedded });
  })();
  started.catch(() => { started = null; });
  return started;
}

/**
 * 登入表單（data-console-login-form）：送出走既有 POST /login JSON；成功後 onSignedIn()。
 * 取消（data-console-login-cancel）交給 onCancel()。
 */
export function wireInlineLogin(root, opts) {
  const o = opts || {};
  const w = o.win || window;
  const d = o.doc || document;
  if (!root || root.getAttribute('data-login-wired') === 'yes') return;
  root.setAttribute('data-login-wired', 'yes');
  root.addEventListener('submit', async (ev) => {
    const form = ev.target;
    if (!form || !form.hasAttribute || !form.hasAttribute('data-console-login-form')) return;
    ev.preventDefault();
    const input = d.getElementById('consoleLoginPassword');
    const userInput = d.getElementById('consoleLoginUsername');
    const result = await submitConsoleLogin(w, d, input ? input.value : '', userInput ? userInput.value : '');
    if (result && result.ok) {
      setRootAuth(root, true, !(result.data && result.data.admin === false));
      if (typeof o.onSignedIn === 'function') await o.onSignedIn(result.data);
    }
  });
  root.addEventListener('click', (ev) => {
    const t = ev.target;
    if (!t || typeof t.closest !== 'function') return;
    if (t.closest('[data-console-login-toggle]')) {
      ev.preventDefault();
      toggleLoginPasswordVisibility(d);
      return;
    }
    if (t.closest('[data-console-login-cancel]')) {
      ev.preventDefault();
      if (typeof o.onCancel === 'function') o.onCancel();
    }
  });
}

async function fetchSession(w) {
  try {
    const res = await w.fetch('/api/auth/session', { credentials: 'same-origin', headers: { Accept: 'application/json' } });
    return res.ok ? await res.json() : null;
  } catch (_e) {
    return null;
  }
}

/**
 * 把主控台掛進 el（首頁面板）。重複呼叫只回傳同一個結果；登入狀態跟首頁共用（同一個 cookie／CSRF）。
 * opts.onClose：按 ✕ 或取消登入時呼叫（首頁面板用來關閉）。
 */
export async function mountConsole(el, opts) {
  const o = opts || {};
  const w = o.win || window;
  const d = o.doc || document;
  if (!el) throw new Error('mountConsole: no element');
  if (el.__consoleMount) return el.__consoleMount;
  el.__consoleMount = (async () => {
    w.PUNCHCLOCK_CONSOLE_EMBEDDED = true;
    ensureConsoleStyles(d);
    const [session, html] = await Promise.all([
      fetchSession(w),
      w.fetch('/console', { credentials: 'same-origin', headers: { Accept: 'text/html' } }).then((r) => {
        if (!r.ok) throw new Error('console ' + r.status);
        return r.text();
      })
    ]);
    const inner = extractConsoleRoot(html, d);
    if (inner == null) throw new Error('console markup missing');
    el.innerHTML = inner;
    el.classList.add('console-root');
    const authed = !!(session && session.authenticated);
    if (authed) {
      applySignedInSession(w, d, session);
    } else {
      w.PUNCHCLOCK_AUTHENTICATED = false;
      if (session && session.csrfToken) persistCsrf(w, session.csrfToken);
    }
    setRootAuth(el, authed, !(session && session.admin === false));
    el.addEventListener('click', (ev) => {
      const x = ev.target && typeof ev.target.closest === 'function' ? ev.target.closest('.console-close-x') : null;
      if (x && el.contains(x)) {
        ev.preventDefault();
        if (typeof o.onClose === 'function') o.onClose();
      }
    });
    wireInlineLogin(el, {
      win: w,
      doc: d,
      onCancel: () => { if (typeof o.onClose === 'function') o.onClose(); },
      onSignedIn: () => startConsole({ embedded: true })
    });
    if (authed) await startConsole({ embedded: true });
    return { authed };
  })();
  el.__consoleMount.catch(() => { el.__consoleMount = null; });
  return el.__consoleMount;
}
