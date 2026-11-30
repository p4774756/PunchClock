/** 一樓左牆電視：把官方 YouTube iframe 貼在畫面裡，對準 16:9 海報。 */

import {
  OFFICE_TV_CLIPS,
  officeTvClipAt,
  officeTvEmbedUrl,
  officeTvIndexAfter
} from './office-tv-clips.js';
import { bindOfficeTvYtIframe, officeTvYtIsPlaying } from './office-tv-yt-bridge.js';
import {
  OFFICE_TV_FLOATING_FORWARD,
  OFFICE_TV_FLOATING_SCALE,
  OFFICE_TV_INWALL_LAYOUT,
  rectangleToQuadMatrix3d
} from './office-tv-quad.js';

/** 對齊 iframe 的迴圈不必跟著螢幕刷新率跑。 */
export const OFFICE_TV_INWALL_ALIGN_FPS = 15;

export function wireOfficeTvInWall(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis;
  const onOpenChange = typeof (opts && opts.onOpenChange) === 'function' ? opts.onOpenChange : null;
  const onFloatingChange = typeof (opts && opts.onFloatingChange) === 'function' ? opts.onFloatingChange : null;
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
  const fullscreenBtn = root.querySelector('[data-tv-inwall-fullscreen]');
  const playBtn = root.querySelector('[data-tv-inwall-play]');
  const playIco = root.querySelector('[data-tv-inwall-ico-play]');
  const pauseIco = root.querySelector('[data-tv-inwall-ico-pause]');
  const playLbl = root.querySelector('[data-tv-inwall-play-lbl]');

  let openState = false;
  let floating = false;
  let index = 0;
  let iframeEl = null;
  let ytPlayer = null;
  let playing = false;
  let raf = 0;
  let autoplayNext = false;
  let lastAlignMs = 0;
  let pageHidden = !!(doc && (doc.hidden || doc.visibilityState === 'hidden'));

  function pageOrigin() {
    try {
      const origin = win && win.location && win.location.origin;
      return /^https?:\/\//i.test(String(origin || '')) ? String(origin) : '';
    } catch (_e) {
      return '';
    }
  }

  function setHidden(el, hide) {
    if (!el) return;
    el.hidden = !!hide;
    if (typeof el.setAttribute === 'function' && typeof el.removeAttribute === 'function') {
      if (hide) el.setAttribute('hidden', '');
      else el.removeAttribute('hidden');
    }
  }

  function paintPlay(on) {

    const playingOn = !!on;
    const label = playingOn ? '暫停' : '播放';
    if (playBtn) {
      playBtn.setAttribute('aria-label', label);
      playBtn.setAttribute('title', label);
    }
    if (playIco) setHidden(playIco, playingOn);
    if (pauseIco) setHidden(pauseIco, !playingOn);
    if (playLbl) playLbl.textContent = label;
  }

  function paintMeta() {
    const clip = officeTvClipAt(index, clips);
    if (countEl) countEl.textContent = (index + 1) + ' / ' + clips.length;
    if (root) root.setAttribute('aria-label', clip ? ('辦公室電視：' + clip.title) : '辦公室電視');
    if (screenEl) screenEl.setAttribute('aria-label', clip ? clip.title : '辦公室電視');
  }

  function paintFloatingChrome() {
    if (root && root.classList) {
      if (floating) root.classList.add('pt-tv-inwall-floating');
      else root.classList.remove('pt-tv-inwall-floating');
    }
    if (fullscreenBtn) {
      const label = floating ? '離開全螢幕' : '全螢幕';
      fullscreenBtn.setAttribute('aria-label', label);
      fullscreenBtn.setAttribute('title', label);
      fullscreenBtn.setAttribute('aria-pressed', floating ? 'true' : 'false');
    }
  }

  function resetFloating() {
    if (!floating) {
      paintFloatingChrome();
      return;
    }
    floating = false;
    paintFloatingChrome();
  }

  function unbindYt() {
    if (ytPlayer && typeof ytPlayer.destroy === 'function') ytPlayer.destroy();
    ytPlayer = null;
  }

  function clearFrame() {
    unbindYt();
    playing = false;
    paintPlay(false);
    if (!frameHost) return;
    if (iframeEl && iframeEl.parentNode) iframeEl.parentNode.removeChild(iframeEl);
    iframeEl = null;
    frameHost.textContent = '';
  }

  function bindYt() {
    unbindYt();
    if (!iframeEl) return;
    ytPlayer = bindOfficeTvYtIframe({
      iframe: iframeEl,
      win,
      onStateChange(state) {
        playing = officeTvYtIsPlaying(state);
        paintPlay(playing);
      }
    });
  }

  function mountFrame() {
    if (!frameHost) return;
    const clip = officeTvClipAt(index, clips);
    const wantAuto = autoplayNext;
    autoplayNext = false;
    const src = clip ? officeTvEmbedUrl(clip.id, { autoplay: wantAuto, origin: pageOrigin() }) : '';
    if (!src) {
      clearFrame();
      return;
    }
    const prevSrc = iframeEl ? iframeEl.getAttribute('src') : null;
    if (!iframeEl) {
      iframeEl = doc.createElement('iframe');
      iframeEl.setAttribute('title', 'YouTube 官方影片播放器');
      iframeEl.setAttribute('allowfullscreen', '');
      iframeEl.setAttribute('allow', 'accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen');
      iframeEl.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
      iframeEl.className = 'pt-tv-inwall-iframe';
      frameHost.appendChild(iframeEl);
    }
    if (prevSrc !== src) {
      unbindYt();
      iframeEl.setAttribute('src', src);
    }
    playing = !!wantAuto;
    paintPlay(playing);
    bindYt();
  }

  function placeBar(quad) {
    if (!barEl) return;
    const vw = (win && win.innerWidth) || 0;
    const vh = (win && win.innerHeight) || 0;
    const pad = 8;
    const barW = barEl.offsetWidth || 0;
    const barH = barEl.offsetHeight || 48;
    const half = barW / 2;
    let x;
    let y;
    if (floating) {
      // 全螢幕時控制列固定在視窗底部，避免被超大投影擋住。
      x = vw ? vw / 2 : 0;
      y = vh ? vh - barH - pad : pad;
    } else {
      const midX = (quad.bl.x + quad.br.x) / 2;
      const midY = Math.max(quad.bl.y, quad.br.y) + 8;
      x = midX;
      y = midY;
    }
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
    placeBar(quad);
  }

  function sync() {
    if (!openState || !getQuad) return;
    const quadOpts = floating
      ? { scale: OFFICE_TV_FLOATING_SCALE, forward: OFFICE_TV_FLOATING_FORWARD }
      : undefined;
    applyQuad(getQuad(quadOpts));
  }

  function setFloating(want) {
    if (!openState) return;
    const next = !!want;
    if (next === floating) return;
    floating = next;
    paintFloatingChrome();
    // 只改投影位置，不重掛 iframe，播放可連續。
    sync();
    if (onFloatingChange) onFloatingChange(floating);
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
      paintFloatingChrome();
      mountFrame();
      startLoop();
    } else {
      stopLoop();
      resetFloating();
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
  if (playBtn) playBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    ev.stopPropagation();
    if (!ytPlayer) return;
    if (playing) ytPlayer.pause();
    else ytPlayer.play();
    playing = !playing;
    paintPlay(playing);
  });
  if (fullscreenBtn) fullscreenBtn.addEventListener('click', (ev) => {
    ev.preventDefault();
    ev.stopPropagation();
    setFloating(!floating);
  });
  if (root) {
    root.addEventListener('click', (ev) => ev.stopPropagation());
  }

  function onKeyDown(ev) {
    if (!openState || !ev) return;
    if (ev.key === 'Escape' || ev.key === 'Esc') {
      if (typeof ev.preventDefault === 'function') ev.preventDefault();
      if (typeof ev.stopImmediatePropagation === 'function') ev.stopImmediatePropagation();
      if (floating) setFloating(false);
      else setOpen(false);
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
      resetFloating();
      clearFrame();
      if (screenEl) screenEl.style.visibility = 'hidden';
      if (!silent && onOpenChange) onOpenChange(false);
    },
    isOpen() { return openState; },
    isFloating() { return !!(openState && floating); },
    setFloating,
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
