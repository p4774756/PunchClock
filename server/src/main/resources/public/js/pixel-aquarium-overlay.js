/** 首頁右下角齒輪／下載改為同源 iframe 浮層開啟，不跳轉網址（#1220）。 */

import { CLOSE_OVERLAY_TYPE, isCloseOverlayMessage } from './embed-close.js';

export { CLOSE_OVERLAY_TYPE, isCloseOverlayMessage };

const OVERLAY_LABELS = {
  console: '裝置管理',
  download: '下載 SysHelper'
};

export function isPlainPrimaryClick(ev) {
  if (!ev) return false;
  if (typeof ev.button === 'number' && ev.button !== 0) return false;
  if (ev.metaKey || ev.ctrlKey || ev.shiftKey || ev.altKey) return false;
  return true;
}

/** 把齒輪／下載的 href 轉成浮層 iframe 位址（加上 embed=1）。 */
export function overlaySrcForHref(href) {
  const raw = String(href || '').trim();
  if (!raw) return null;
  let path = raw;
  const hashAt = path.indexOf('#');
  if (hashAt >= 0) path = path.slice(0, hashAt);
  const qAt = path.indexOf('?');
  if (qAt >= 0) path = path.slice(0, qAt);
  if (path === '/console.html' || path === '/console') return '/console.html?embed=1';
  if (path === '/download') return '/download?embed=1';
  return null;
}

export function overlayKindFromSrc(src) {
  const raw = String(src || '');
  if (raw.indexOf('/download') === 0) return 'download';
  return 'console';
}

function setHidden(el, hidden) {
  if (!el) return;
  if (hidden) el.setAttribute('hidden', '');
  else el.removeAttribute('hidden');
}

function ensureOverlay(doc) {
  let root = doc.querySelector('[data-aquarium-overlay]');
  if (root) return root;
  root = doc.createElement('div');
  root.className = 'aq-overlay';
  root.setAttribute('data-aquarium-overlay', '');
  root.setAttribute('hidden', '');
  root.setAttribute('role', 'dialog');
  root.setAttribute('aria-modal', 'true');
  root.setAttribute('aria-label', OVERLAY_LABELS.console);

  const backdrop = doc.createElement('div');
  backdrop.className = 'aq-overlay-backdrop';
  backdrop.setAttribute('data-aquarium-overlay-backdrop', '');

  const panel = doc.createElement('div');
  panel.className = 'aq-overlay-panel';
  panel.setAttribute('data-aquarium-overlay-panel', '');

  const frame = doc.createElement('iframe');
  frame.className = 'aq-overlay-iframe';
  frame.setAttribute('data-aquarium-overlay-iframe', '');
  frame.setAttribute('title', OVERLAY_LABELS.console);
  frame.setAttribute('allow', 'same-origin');

  panel.appendChild(frame);
  root.appendChild(backdrop);
  root.appendChild(panel);
  const host = doc.body || doc.documentElement;
  host.appendChild(root);
  return root;
}

export function isAquariumOverlayOpen(doc) {
  const root = doc && doc.querySelector && doc.querySelector('[data-aquarium-overlay]');
  return !!(root && !root.hasAttribute('hidden'));
}

export function mountAquariumOverlay(opts) {
  const o = opts || {};
  const doc = o.doc;
  const win = o.win;
  if (!doc) return null;
  const root = o.root || ensureOverlay(doc);
  const backdrop = root.querySelector('[data-aquarium-overlay-backdrop]');
  const iframe = root.querySelector('[data-aquarium-overlay-iframe]');
  const gear = o.gear || doc.querySelector('[data-aquarium-gear]');
  const download = o.download || doc.querySelector('[data-aquarium-download]');
  let open = false;
  let lastSrc = '';
  let lastOpener = null;

  function setLabel(kind) {
    const label = OVERLAY_LABELS[kind] || OVERLAY_LABELS.console;
    root.setAttribute('aria-label', label);
    root.setAttribute('data-overlay-kind', kind === 'download' ? 'download' : 'console');
    if (iframe) iframe.setAttribute('title', label);
  }

  function setOpen(next, src) {
    const wasOpen = open;
    open = !!next;
    setHidden(root, !open);
    if (doc.body && doc.body.classList) {
      doc.body.classList.toggle('aq-overlay-open', open);
    }
    if (open) {
      const kind = overlayKindFromSrc(src || lastSrc);
      setLabel(kind);
      if (iframe && src && iframe.getAttribute('src') !== src) {
        iframe.setAttribute('src', src);
        lastSrc = src;
      } else if (iframe && src && !iframe.getAttribute('src')) {
        iframe.setAttribute('src', src);
        lastSrc = src;
      }
      if (typeof o.onOpen === 'function' && !wasOpen) o.onOpen(src || lastSrc);
      try {
        if (iframe && typeof iframe.focus === 'function') iframe.focus();
      } catch (_e) { /* ignore */ }
    } else {
      if (iframe) iframe.setAttribute('src', 'about:blank');
      lastSrc = '';
      if (typeof o.onClose === 'function' && wasOpen) o.onClose();
      const opener = lastOpener;
      lastOpener = null;
      try {
        if (opener && typeof opener.focus === 'function') opener.focus();
      } catch (_e) { /* ignore */ }
    }
    return open;
  }

  function openOverlay(src, opener) {
    if (!src) return false;
    if (opener) lastOpener = opener;
    return setOpen(true, src);
  }

  function closeOverlay() {
    return setOpen(false);
  }

  function onTriggerClick(ev) {
    if (!isPlainPrimaryClick(ev)) return;
    const t = ev && ev.target;
    const link = t && typeof t.closest === 'function'
      ? (t.closest('[data-aquarium-gear], [data-aquarium-download]'))
      : null;
    if (!link) return;
    const src = overlaySrcForHref(link.getAttribute('href'));
    if (!src) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    if (typeof ev.stopPropagation === 'function') ev.stopPropagation();
    openOverlay(src, link);
  }

  function onBackdrop(ev) {
    if (!open) return;
    if (typeof ev.stopPropagation === 'function') ev.stopPropagation();
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    closeOverlay();
  }

  function onKey(ev) {
    if (!open) return;
    if (!ev || (ev.key !== 'Escape' && ev.key !== 'Esc')) return;
    if (typeof ev.preventDefault === 'function') ev.preventDefault();
    closeOverlay();
  }

  function onMessage(ev) {
    const origin = (win && win.location && win.location.origin) || (o.origin || '');
    if (!isCloseOverlayMessage(ev, origin)) return;
    closeOverlay();
  }

  function onOverlayPointer(ev) {
    if (typeof ev.stopPropagation === 'function') ev.stopPropagation();
  }

  if (gear) gear.addEventListener('click', onTriggerClick);
  if (download) download.addEventListener('click', onTriggerClick);
  if (backdrop) {
    backdrop.addEventListener('click', onBackdrop);
    backdrop.addEventListener('pointerdown', onOverlayPointer);
  }
  if (root) {
    root.addEventListener('pointerdown', onOverlayPointer);
    root.addEventListener('click', onOverlayPointer);
  }
  if (win && typeof win.addEventListener === 'function') {
    win.addEventListener('keydown', onKey);
    win.addEventListener('message', onMessage);
  }

  setOpen(false);

  return {
    isOpen: () => open,
    open: openOverlay,
    close: closeOverlay,
    getSrc: () => lastSrc,
    getRoot: () => root,
    destroy() {
      closeOverlay();
      if (gear) gear.removeEventListener('click', onTriggerClick);
      if (download) download.removeEventListener('click', onTriggerClick);
      if (backdrop) {
        backdrop.removeEventListener('click', onBackdrop);
        backdrop.removeEventListener('pointerdown', onOverlayPointer);
      }
      if (root) {
        root.removeEventListener('pointerdown', onOverlayPointer);
        root.removeEventListener('click', onOverlayPointer);
      }
      if (win && typeof win.removeEventListener === 'function') {
        win.removeEventListener('keydown', onKey);
        win.removeEventListener('message', onMessage);
      }
    }
  };
}
