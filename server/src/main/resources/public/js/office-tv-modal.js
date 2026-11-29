/** 一樓辦公室電視浮窗：延遲載入官方 YouTube iframe。 */

import { ensureHomeRoadmapCss } from './home-panel-css-loader.js';
import {
  OFFICE_TV_CLIPS,
  officeTvClipAt,
  officeTvEmbedUrl,
  officeTvIndexAfter,
  officeTvThumbUrl,
  officeTvWatchUrl
} from './office-tv-clips.js';

export function wireOfficeTvModal(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis;
  const onOpenChange = typeof (opts && opts.onOpenChange) === 'function' ? opts.onOpenChange : null;
  const onCyclePoster = typeof (opts && opts.onCyclePoster) === 'function' ? opts.onCyclePoster : null;
  const officeModal = opts && opts.officeModal;
  const clips = (opts && Array.isArray(opts.clips) && opts.clips.length) ? opts.clips : OFFICE_TV_CLIPS;

  const board = doc && doc.getElementById ? doc.getElementById('officeTvBoard') : null;
  if (!board) {
    return {
      open() {},
      close() {},
      isOpen() { return false; },
      getIndex() { return 0; },
      destroy() {}
    };
  }

  const frameHost = board.querySelector('[data-tv-frame]');
  const titleEl = board.querySelector('[data-tv-title]');
  const channelEl = board.querySelector('[data-tv-channel]');
  const countEl = board.querySelector('[data-tv-count]');
  const closeBtn = board.querySelector('[data-tv-close]');
  const prevBtn = board.querySelector('[data-tv-prev]');
  const nextBtn = board.querySelector('[data-tv-next]');
  const posterBtn = board.querySelector('[data-tv-cycle-poster]');
  const watchLink = board.querySelector('[data-tv-watch]');
  const panel = board.querySelector('.pt-tv-panel') || board.querySelector('.roadmap-panel');

  let openState = false;
  let index = 0;
  let iframeEl = null;
  let autoplayNext = false;

  function paintMeta() {
    const clip = officeTvClipAt(index, clips);
    if (titleEl) titleEl.textContent = clip ? clip.title : '';
    if (channelEl) channelEl.textContent = clip ? ('頻道：' + clip.channel) : '';
    if (countEl) countEl.textContent = (index + 1) + ' / ' + clips.length;
    if (watchLink) {
      const href = clip ? officeTvWatchUrl(clip.id) : '';
      if (href) watchLink.setAttribute('href', href);
      watchLink.textContent = clip ? ('在 YouTube 觀看：' + clip.channel) : '在 YouTube 官方頻道觀看';
    }
    if (board) board.setAttribute('aria-label', clip ? ('辦公室電視：' + clip.title) : '辦公室電視');
  }

  function clearFrame() {
    if (!frameHost) return;
    if (iframeEl && iframeEl.parentNode) iframeEl.parentNode.removeChild(iframeEl);
    iframeEl = null;
    frameHost.textContent = '';
  }

  function mountFrame() {
    if (!frameHost) return;
    const clip = officeTvClipAt(index, clips);
    const src = clip ? officeTvEmbedUrl(clip.id, { autoplay: autoplayNext }) : '';
    autoplayNext = false;
    if (!src) {
      clearFrame();
      return;
    }
    if (!iframeEl) {
      iframeEl = doc.createElement('iframe');
      iframeEl.setAttribute('title', 'YouTube 官方影片播放器');
      iframeEl.setAttribute('allowfullscreen', '');
      iframeEl.setAttribute('allow', 'accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen');
      iframeEl.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
      iframeEl.setAttribute('loading', 'lazy');
      iframeEl.className = 'pt-tv-iframe';
      frameHost.appendChild(iframeEl);
    }
    if (iframeEl.getAttribute('src') !== src) iframeEl.setAttribute('src', src);
  }

  function showIndex(nextIndex) {
    index = officeTvIndexAfter(nextIndex, 0, clips.length);
    paintMeta();
    if (openState) mountFrame();
  }

  function setOpen(want, meta) {
    const next = !!want;
    if (next === openState) return;
    openState = next;
    board.hidden = !openState;
    board.setAttribute('aria-hidden', openState ? 'false' : 'true');
    if (openState) {
      ensureHomeRoadmapCss(win, doc).catch(() => {});
      paintMeta();
      autoplayNext = !!(meta && meta.autoplay);
      mountFrame();
      if (officeModal) officeModal.notifyOpened('tv', meta && meta.trigger);
      const focusTarget = closeBtn || panel;
      if (focusTarget && typeof focusTarget.focus === 'function') {
        try { focusTarget.focus({ preventScroll: true }); } catch (_e) { /* ignore */ }
      }
    } else {
      clearFrame();
      if (!meta || !meta.silent) {
        if (officeModal) officeModal.notifyClosed('tv');
      }
    }
    if (onOpenChange) onOpenChange(openState);
  }

  if (closeBtn) closeBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    setOpen(false);
  });
  if (prevBtn) prevBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    showIndex(officeTvIndexAfter(index, -1, clips.length));
  });
  if (nextBtn) nextBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    showIndex(officeTvIndexAfter(index, 1, clips.length));
  });
  if (posterBtn) {
    posterBtn.hidden = !onCyclePoster;
    posterBtn.addEventListener('click', (ev) => {
      ev.preventDefault();
      if (onCyclePoster) onCyclePoster();
    });
  }

  if (board) {
    board.addEventListener('click', (ev) => {
      if (ev.target === board) setOpen(false);
    });
  }
  if (panel) panel.addEventListener('click', (ev) => ev.stopPropagation());

  function onKeyDown(ev) {
    if (!openState || !ev) return;
    if (ev.key === 'Escape' || ev.key === 'Esc') {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      setOpen(false);
      return;
    }
    if (ev.key === 'ArrowLeft') {
      ev.preventDefault();
      showIndex(officeTvIndexAfter(index, -1, clips.length));
    } else if (ev.key === 'ArrowRight') {
      ev.preventDefault();
      showIndex(officeTvIndexAfter(index, 1, clips.length));
    }
  }
  if (doc && typeof doc.addEventListener === 'function') {
    doc.addEventListener('keydown', onKeyDown);
  }

  return {
    root: board,
    open(meta) { setOpen(true, meta); },
    setIndex(nextIndex) {
      index = officeTvIndexAfter(nextIndex, 0, clips.length);
      paintMeta();
      if (openState) mountFrame();
    },
    close(meta) {
      const silent = meta && meta.silent;
      const fromManager = meta && meta.fromManager;
      if (fromManager || silent) {
        if (!openState) return;
        openState = false;
        board.hidden = true;
        board.setAttribute('aria-hidden', 'true');
        clearFrame();
        if (!silent && officeModal) officeModal.notifyClosed('tv');
        if (onOpenChange) onOpenChange(false);
        return;
      }
      setOpen(false, meta);
    },
    isOpen() { return openState; },
    getIndex() { return index; },
    thumbUrlForIndex(i) {
      const clip = officeTvClipAt(i, clips);
      return clip ? officeTvThumbUrl(clip.id) : '';
    },
    destroy() {
      if (doc && typeof doc.removeEventListener === 'function') {
        doc.removeEventListener('keydown', onKeyDown);
      }
      setOpen(false, { silent: true });
    }
  };
}
