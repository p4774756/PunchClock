/** 一樓左牆電視：把官方 YouTube iframe 貼在畫面裡，對準 16:9 海報。 */

import {
  OFFICE_TV_CLIPS,
  officeTvClipAt,
  officeTvEmbedUrl,
  officeTvIndexAfter,
  officeTvWatchUrl
} from './office-tv-clips.js';
import {
  OFFICE_TV_INWALL_LAYOUT,
  rectangleToQuadMatrix3d
} from './office-tv-quad.js';

/** 對齊 iframe 的迴圈不必跟著螢幕刷新率跑。 */
export const OFFICE_TV_INWALL_ALIGN_FPS = 15;

export function wireOfficeTvInWall(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis;
  const onOpenChange = typeof (opts && opts.onOpenChange) === 'function' ? opts.onOpenChange : null;
  const onExpand = typeof (opts && opts.onExpand) === 'function' ? opts.onExpand : null;
  const getQuad = typeof (opts && opts.getQuad) === 'function' ? opts.getQuad : null;
  const clips = (opts && Array.isArray(opts.clips) && opts.clips.length) ? opts.clips : OFFICE_TV_CLIPS;

  const root = doc && doc.getElementById ? doc.getElementById('officeTvInWall') : null;
  if (!root) {
    return {
      open() {},
      close() {},
      isOpen() { return false; },
      getIndex() { return 0; },
      setIndex() {},
      destroy() {},
      sync() {}
    };
  }

  const screenEl = root.querySelector('[data-tv-inwall-screen]');
  const frameHost = root.querySelector('[data-tv-inwall-frame]');
  const barEl = root.querySelector('[data-tv-inwall-bar]');
  const countEl = root.querySelector('[data-tv-inwall-count]');
  const closeBtn = root.querySelector('[data-tv-inwall-close]');
  const prevBtn = root.querySelector('[data-tv-inwall-prev]');
  const nextBtn = root.querySelector('[data-tv-inwall-next]');
  const expandBtn = root.querySelector('[data-tv-inwall-expand]');
  const watchLink = root.querySelector('[data-tv-inwall-watch]');

  let openState = false;
  let index = 0;
  let iframeEl = null;
  let raf = 0;
  let autoplayNext = false;
  let lastAlignMs = 0;
  let pageHidden = !!(doc && (doc.hidden || doc.visibilityState === 'hidden'));

  function paintMeta() {
    const clip = officeTvClipAt(index, clips);
    if (countEl) countEl.textContent = (index + 1) + ' / ' + clips.length;
    if (watchLink) {
      const href = clip ? officeTvWatchUrl(clip.id) : '';
      if (href) watchLink.setAttribute('href', href);
      watchLink.setAttribute('aria-label', '在 YouTube 觀看');
      watchLink.setAttribute('title', '在 YouTube 觀看');
    }
    if (root) root.setAttribute('aria-label', clip ? ('辦公室電視：' + clip.title) : '辦公室電視');
    if (screenEl) screenEl.setAttribute('aria-label', clip ? clip.title : '辦公室電視');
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
      iframeEl.className = 'pt-tv-inwall-iframe';
      frameHost.appendChild(iframeEl);
    }
    if (iframeEl.getAttribute('src') !== src) iframeEl.setAttribute('src', src);
  }

  function applyQuad(quad) {
    if (!screenEl || !quad || !quad.tl) {
      if (screenEl) screenEl.style.visibility = 'hidden';
      if (barEl) barEl.style.visibility = 'hidden';
      return;
    }
    const layoutW = OFFICE_TV_INWALL_LAYOUT.width;
    const layoutH = OFFICE_TV_INWALL_LAYOUT.height;
    const mapped = rectangleToQuadMatrix3d(layoutW, layoutH, quad.tl, quad.tr, quad.br, quad.bl);
    screenEl.style.width = layoutW + 'px';
    screenEl.style.height = layoutH + 'px';
    screenEl.style.left = '0px';
    screenEl.style.top = '0px';
    screenEl.style.transformOrigin = '0 0';
    if (mapped.ok && quad.visible !== false) {
      screenEl.style.transform = mapped.matrix3d;
      screenEl.style.visibility = 'visible';
    } else {
      screenEl.style.visibility = 'hidden';
    }
    if (barEl) {
      const midX = (quad.bl.x + quad.br.x) / 2;
      const midY = Math.max(quad.bl.y, quad.br.y) + 8;
      const vw = (win && win.innerWidth) || 0;
      const vh = (win && win.innerHeight) || 0;
      const pad = 8;
      const barW = barEl.offsetWidth || 0;
      const barH = barEl.offsetHeight || 48;
      const half = barW / 2;
      let x = midX;
      let y = midY;
      // 控制列以 translate(-50%) 置中，水平夾取要用半寬，避免窄螢幕左半超出。
      if (vw) {
        const minX = pad + half;
        const maxX = vw - pad - half;
        if (minX <= maxX) x = Math.min(Math.max(x, minX), maxX);
        else x = vw / 2;
      }
      if (vh) y = Math.min(Math.max(y, pad), vh - barH - pad);
      barEl.style.left = x + 'px';
      barEl.style.top = y + 'px';
      barEl.style.visibility = 'visible';
    }
  }

  function sync() {
    if (!openState || !getQuad) return;
    applyQuad(getQuad());
  }

  function stopLoop() {
    if (raf && win && typeof win.cancelAnimationFrame === 'function') {
      win.cancelAnimationFrame(raf);
    }
    raf = 0;
  }

  function loop(now) {
    raf = 0;
    if (!openState || pageHidden) return;
    const t = Number(now);
    const minMs = 1000 / OFFICE_TV_INWALL_ALIGN_FPS;
    if (!(lastAlignMs > 0) || (Number.isFinite(t) && t - lastAlignMs >= minMs)) {
      lastAlignMs = Number.isFinite(t) ? t : lastAlignMs;
      sync();
    }
    if (win && typeof win.requestAnimationFrame === 'function') {
      raf = win.requestAnimationFrame(loop);
    }
  }

  function startLoop() {
    stopLoop();
    lastAlignMs = 0;
    sync();
    if (pageHidden) return;
    if (win && typeof win.requestAnimationFrame === 'function') {
      raf = win.requestAnimationFrame(loop);
    }
  }

  function showIndex(nextIndex, play) {
    index = officeTvIndexAfter(nextIndex, 0, clips.length);
    if (play) autoplayNext = true;
    paintMeta();
    if (openState) mountFrame();
  }

  function setOpen(want, meta) {
    const next = !!want;
    if (next === openState) return;
    openState = next;
    root.hidden = !openState;
    root.setAttribute('aria-hidden', openState ? 'false' : 'true');
    if (openState) {
      autoplayNext = !!(meta && meta.autoplay);
      paintMeta();
      mountFrame();
      startLoop();
    } else {
      stopLoop();
      clearFrame();
      if (screenEl) screenEl.style.visibility = 'hidden';
    }
    if (onOpenChange) onOpenChange(openState);
  }

  if (closeBtn) closeBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    ev.stopPropagation();
    setOpen(false);
  });
  if (prevBtn) prevBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    ev.stopPropagation();
    showIndex(officeTvIndexAfter(index, -1, clips.length), true);
  });
  if (nextBtn) nextBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    ev.stopPropagation();
    showIndex(officeTvIndexAfter(index, 1, clips.length), true);
  });
  if (expandBtn) expandBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    ev.stopPropagation();
    if (onExpand) onExpand(index);
  });
  if (root) {
    root.addEventListener('click', (ev) => ev.stopPropagation());
  }

  function onKeyDown(ev) {
    if (!openState || !ev) return;
    if (ev.key === 'Escape' || ev.key === 'Esc') {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      setOpen(false);
    }
  }
  function onVisibilityChange() {
    pageHidden = !!(doc && (doc.hidden || doc.visibilityState === 'hidden' || doc.visibilityState !== 'visible'));
    if (!openState) return;
    if (pageHidden) {
      stopLoop();
      clearFrame();
      if (screenEl) screenEl.style.visibility = 'hidden';
    } else {
      autoplayNext = true;
      mountFrame();
      startLoop();
    }
  }
  if (doc && typeof doc.addEventListener === 'function') {
    doc.addEventListener('keydown', onKeyDown);
    doc.addEventListener('visibilitychange', onVisibilityChange);
  }
  function onViewport() {
    if (openState) sync();
  }
  if (win && typeof win.addEventListener === 'function') {
    win.addEventListener('resize', onViewport);
    win.addEventListener('scroll', onViewport, true);
    if (win.visualViewport && typeof win.visualViewport.addEventListener === 'function') {
      win.visualViewport.addEventListener('resize', onViewport);
      win.visualViewport.addEventListener('scroll', onViewport);
    }
  }

  return {
    root,
    open(meta) { setOpen(true, meta); },
    close(meta) {
      if (!openState) return;
      const silent = meta && meta.silent;
      openState = false;
      root.hidden = true;
      root.setAttribute('aria-hidden', 'true');
      stopLoop();
      clearFrame();
      if (screenEl) screenEl.style.visibility = 'hidden';
      if (!silent && onOpenChange) onOpenChange(false);
    },
    isOpen() { return openState; },
    getIndex() { return index; },
    setIndex(nextIndex) {
      index = officeTvIndexAfter(nextIndex, 0, clips.length);
      paintMeta();
      if (openState) mountFrame();
    },
    sync,
    destroy() {
      if (doc && typeof doc.removeEventListener === 'function') {
        doc.removeEventListener('keydown', onKeyDown);
        doc.removeEventListener('visibilitychange', onVisibilityChange);
      }
      if (win && typeof win.removeEventListener === 'function') {
        win.removeEventListener('resize', onViewport);
        win.removeEventListener('scroll', onViewport, true);
      }
      if (win && win.visualViewport && typeof win.visualViewport.removeEventListener === 'function') {
        win.visualViewport.removeEventListener('resize', onViewport);
        win.visualViewport.removeEventListener('scroll', onViewport);
      }
      setOpen(false);
    }
  };
}
