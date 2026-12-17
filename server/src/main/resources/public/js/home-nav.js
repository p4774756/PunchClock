/**
 * #1528 首頁導覽統一：「App 下載」在首頁開彈窗、「裝置主控台」在首頁開面板（沒登入先在面板裡登入）。
 * 主控台程式（dashboard.js 等）按下時才用動態 import() 載入，首頁初次載入不含。
 */
import { closeModal, openModal, wireModal } from './site-modal.js';

/** 從 /download 的 HTML 取出內容區（跟直接開 /download 同一份）。 */
export function extractDownloadBody(html, doc) {
  const d = doc || (typeof document !== 'undefined' ? document : null);
  if (!html || !d) return null;
  const Parser = (d.defaultView && d.defaultView.DOMParser) || (typeof DOMParser !== 'undefined' ? DOMParser : null);
  if (!Parser) return null;
  const parsed = new Parser().parseFromString(String(html), 'text/html');
  const body = parsed.querySelector('.download-body');
  return body ? body.innerHTML : null;
}

function navigate(win, href) {
  try { win.location.href = href; } catch (_e) { /* ignore */ }
}

export function wireDownloadModal(opts) {
  const o = opts || {};
  const doc = o.doc || document;
  const win = o.win || window;
  const fetchFn = o.fetch || ((url, init) => win.fetch(url, init));
  const modal = doc.getElementById('downloadModal');
  const opener = doc.querySelector('[data-open-download]');
  if (!modal || !opener) return null;
  const slot = modal.querySelector('[data-download-slot]');
  let loaded = false;
  let loading = null;
  wireModal(modal);

  async function load() {
    if (loaded) return true;
    if (loading) return loading;
    loading = (async () => {
      try {
        const res = await fetchFn('/download', { credentials: 'same-origin', headers: { Accept: 'text/html' } });
        if (!res || !res.ok) return false;
        const inner = extractDownloadBody(await res.text(), doc);
        if (inner == null) return false;
        if (slot) {
          slot.innerHTML = inner;
          slot.classList.add('download-body');
        }
        loaded = true;
        return true;
      } catch (_e) {
        return false;
      } finally {
        loading = null;
      }
    })();
    return loading;
  }

  opener.addEventListener('click', async (ev) => {
    if (ev.defaultPrevented || ev.button > 0 || ev.metaKey || ev.ctrlKey || ev.shiftKey || ev.altKey) return;
    ev.preventDefault();
    openModal(modal, opener);
    const ok = await load();
    if (!ok) {
      // 載不到內容就退回原本的下載頁
      closeModal(modal);
      navigate(win, opener.getAttribute('href') || '/download');
    }
  });
  return { modal, load };
}

export function wireConsolePanel(opts) {
  const o = opts || {};
  const doc = o.doc || document;
  const win = o.win || window;
  const modal = doc.getElementById('consoleModal');
  const opener = doc.querySelector('[data-open-console]');
  if (!modal || !opener) return null;
  const mountEl = modal.querySelector('[data-console-mount]');
  let mounting = null;
  wireModal(modal);

  opener.addEventListener('click', async (ev) => {
    if (ev.defaultPrevented || ev.button > 0 || ev.metaKey || ev.ctrlKey || ev.shiftKey || ev.altKey) return;
    ev.preventDefault();
    openModal(modal, opener);
    if (!mounting) {
      const importer = o.importConsole || (() => import('./console-mount.js'));
      mounting = Promise.resolve()
        .then(importer)
        .then((mod) => mod.mountConsole(mountEl, { onClose: () => closeModal(modal) }))
        .catch(() => {
          mounting = null;
          closeModal(modal);
          navigate(win, opener.getAttribute('href') || '/console');
        });
    }
    await mounting;
    if (modal.classList.contains('is-open') || !modal.hidden) {
      const focus = mountEl && (mountEl.querySelector('#consoleLoginUsername') || mountEl.querySelector('#consoleLoginPassword'));
      if (focus && focus.offsetParent !== null && typeof focus.focus === 'function') focus.focus();
    }
  });
  return { modal };
}

if (typeof document !== 'undefined' && document.getElementById('downloadModal')) {
  wireDownloadModal();
  wireConsolePanel();
}
