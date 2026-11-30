/** 協調牆上播放與浮窗：桌面貼在電視上，手機畫面太小時才改開浮窗。 */

import { wireOfficeTvModal } from './office-tv-modal.js';
import { wireOfficeTvInWall } from './office-tv-inwall.js';
import {
  OFFICE_TV_FLOATING_FORWARD,
  OFFICE_TV_FLOATING_MARGIN,
  OFFICE_TV_FLOATING_MARGIN_NARROW,
  OFFICE_TV_FLOATING_SCALE,
  fitOfficeTvFloatingOrbit,
  isOfficeTvMobileViewport,
  officeTvFloatingViewportBox,
  shouldUseOfficeTvModalFallback
} from './office-tv-quad.js';

const FLOATING_ORBIT_ANIM_MS = 480;

function easeInOutCubic(u) {
  const t = Math.max(0, Math.min(1, Number(u) || 0));
  return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
}

function shouldAnimateOrbit(win) {
  if (!win || typeof win.requestAnimationFrame !== 'function') return false;
  try {
    if (typeof win.matchMedia !== 'function') return false;
    return !win.matchMedia('(prefers-reduced-motion: reduce)').matches;
  } catch (_e) {
    return false;
  }
}

function lerpOrbit(from, to, t) {
  const a = from || { yaw: 0, pitch: 0, zoom: 1 };
  const b = to || a;
  return {
    yaw: (Number(a.yaw) || 0) + ((Number(b.yaw) || 0) - (Number(a.yaw) || 0)) * t,
    pitch: (Number(a.pitch) || 0) + ((Number(b.pitch) || 0) - (Number(a.pitch) || 0)) * t,
    zoom: (Number(a.zoom) || 1) + ((Number(b.zoom) || 1) - (Number(a.zoom) || 1)) * t
  };
}

function floatingQuadOpts() {
  return { scale: OFFICE_TV_FLOATING_SCALE, forward: OFFICE_TV_FLOATING_FORWARD };
}

export function wireOfficeTvPlayer(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis;
  const officeModal = opts && opts.officeModal;
  const getScene = typeof (opts && opts.getScene) === 'function' ? opts.getScene : null;
  const onModalOpenChange = typeof (opts && opts.onModalOpenChange) === 'function' ? opts.onModalOpenChange : null;
  const onInWallOpenChange = typeof (opts && opts.onInWallOpenChange) === 'function' ? opts.onInWallOpenChange : null;
  const onFloatingChange = typeof (opts && opts.onFloatingChange) === 'function' ? opts.onFloatingChange : null;
  const clips = opts && opts.clips;

  const modal = wireOfficeTvModal({
    doc,
    win,
    clips,
    officeModal,
    onOpenChange(open) {
      if (onModalOpenChange) onModalOpenChange(open);
    },
    onFullscreen(index) {
      enterFloating(index);
    }
  });

  function readQuad(opts) {
    const scene = getScene ? getScene() : null;
    if (scene && typeof scene.projectLeftPosterQuad === 'function') {
      return scene.projectLeftPosterQuad(opts);
    }
    return null;
  }

  const inwall = wireOfficeTvInWall({
    doc,
    win,
    clips,
    getQuad: readQuad,
    onOpenChange(open) {
      if (onInWallOpenChange) onInWallOpenChange(open);
    },
    onExpand(index) {
      inwall.close({ silent: true });
      if (onInWallOpenChange) onInWallOpenChange(false);
      if (typeof modal.setIndex === 'function') modal.setIndex(index);
      modal.open({ autoplay: true });
    },
    onFloatingChange(floating) {
      applyFloatingCamera(!!floating);
      if (!floating) maybeFallbackToModal();
      if (onFloatingChange) onFloatingChange(!!(inwall.isFloating && inwall.isFloating()));
    }
  });

  let savedOrbit = null;
  let orbitAnim = null;

  function cancelOrbitAnim() {
    if (orbitAnim && orbitAnim.id != null && win && typeof win.cancelAnimationFrame === 'function') {
      try { win.cancelAnimationFrame(orbitAnim.id); } catch (_e) { /* ignore */ }
    }
    orbitAnim = null;
  }

  function syncInWall() {
    if (inwall && typeof inwall.sync === 'function') inwall.sync();
  }

  function animateOrbit(scene, from, to) {
    cancelOrbitAnim();
    if (!scene || typeof scene.setOrbit !== 'function') return;
    if (!shouldAnimateOrbit(win)) {
      scene.setOrbit(to);
      syncInWall();
      return;
    }
    scene.setOrbit(from);
    syncInWall();
    const t0 = (win.performance && typeof win.performance.now === 'function')
      ? win.performance.now()
      : Date.now();
    function tick(nowRaw) {
      if (!orbitAnim) return;
      const now = Number(nowRaw);
      const t = Number.isFinite(now) ? now : Date.now();
      const u = Math.min(1, (t - t0) / FLOATING_ORBIT_ANIM_MS);
      scene.setOrbit(lerpOrbit(from, to, easeInOutCubic(u)));
      syncInWall();
      if (u < 1) {
        orbitAnim = { id: win.requestAnimationFrame(tick) };
      } else {
        orbitAnim = null;
        scene.setOrbit(to);
        syncInWall();
      }
    }
    orbitAnim = { id: win.requestAnimationFrame(tick) };
  }

  function applyFloatingCamera(on) {
    const scene = getScene ? getScene() : null;
    if (!on) {
      const restore = savedOrbit;
      savedOrbit = null;
      if (scene && restore && typeof scene.setOrbit === 'function') {
        const current = typeof scene.getOrbit === 'function' ? scene.getOrbit() : restore;
        animateOrbit(scene, current, restore);
      } else {
        cancelOrbitAnim();
      }
      return;
    }
    if (scene && typeof scene.getOrbit === 'function' && !savedOrbit) {
      savedOrbit = scene.getOrbit();
    }
    if (!scene || typeof scene.setOrbit !== 'function' || typeof scene.getOrbit !== 'function') return;
    const barEl = inwall && inwall.root && inwall.root.querySelector
      ? inwall.root.querySelector('[data-tv-inwall-bar]')
      : null;
    const barH = barEl && Number(barEl.offsetHeight) > 0 ? Number(barEl.offsetHeight) : 56;
    const vw = viewportWidth();
    const vh = (win && Number(win.innerHeight) > 0) ? Number(win.innerHeight) : 0;
    const narrow = isOfficeTvMobileViewport(vw) && vh > vw;
    const margin = narrow ? OFFICE_TV_FLOATING_MARGIN_NARROW : OFFICE_TV_FLOATING_MARGIN;
    const box = officeTvFloatingViewportBox(vw, vh, { barHeight: barH, margin });
    const result = fitOfficeTvFloatingOrbit({
      getOrbit: () => scene.getOrbit(),
      setOrbit: (o) => scene.setOrbit(o),
      getQuad: () => readQuad(floatingQuadOpts()),
      box,
      narrowPortrait: narrow
    });
    if (result && result.changed) {
      animateOrbit(scene, result.start, result.orbit);
    } else {
      cancelOrbitAnim();
      syncInWall();
    }
  }

  function maybeFallbackToModal() {
    const quad = readQuad();
    const mobile = isOfficeTvMobileViewport(viewportWidth());
    const screenWidth = quad && Number(quad.width) ? Number(quad.width) : 0;
    if (!shouldUseOfficeTvModalFallback({ isMobile: mobile, screenWidth })) return false;
    const idx = inwall.getIndex();
    if (inwall.isOpen()) inwall.close({ silent: true });
    if (onInWallOpenChange) onInWallOpenChange(false);
    if (typeof modal.setIndex === 'function') modal.setIndex(idx);
    modal.open({ autoplay: true });
    return true;
  }

  function enterFloating(index) {
    const idx = index == null
      ? (inwall.isOpen() ? inwall.getIndex() : modal.getIndex())
      : index;
    if (modal.isOpen()) modal.close({ silent: true, fromManager: true });
    if (typeof inwall.setIndex === 'function') inwall.setIndex(idx);
    if (!inwall.isOpen()) inwall.open({ autoplay: true });
    if (inwall.setFloating) inwall.setFloating(true);
  }

  function exitFloating() {
    if (!inwall.isFloating || !inwall.isFloating()) return;
    inwall.setFloating(false);
  }

  function viewportWidth() {
    if (win && Number(win.innerWidth) > 0) return Number(win.innerWidth);
    const el = doc && doc.documentElement;
    return el && Number(el.clientWidth) > 0 ? Number(el.clientWidth) : 0;
  }

  function openFromPoster(trigger) {
    const quad = readQuad();
    const mobile = isOfficeTvMobileViewport(viewportWidth());
    const screenWidth = quad && Number(quad.width) ? Number(quad.width) : 0;
    // 手機上天視投影太窄時，YouTube 控制項會擠在一起，改回浮窗。
    if (!quad || shouldUseOfficeTvModalFallback({ isMobile: mobile, screenWidth })) {
      if (inwall.isOpen()) inwall.close({ silent: true });
      modal.open({ trigger, autoplay: true });
      return { mode: 'modal', screenWidth, mobile };
    }
    if (modal.isOpen()) modal.close({ silent: true, fromManager: true });
    inwall.setIndex(modal.getIndex());
    inwall.open({ trigger, autoplay: true });
    return { mode: 'inwall', screenWidth, mobile };
  }

  function close(meta) {
    applyFloatingCamera(false);
    if (inwall.isOpen()) inwall.close(meta);
    if (modal.isOpen()) modal.close(meta);
  }

  return {
    modal,
    inwall,
    openFromPoster,
    open(meta) { return openFromPoster(meta && meta.trigger); },
    openModal(meta) { modal.open(meta); },
    close,
    isOpen() { return modal.isOpen() || inwall.isOpen(); },
    isInWall() { return inwall.isOpen(); },
    isFloating() { return !!(inwall.isFloating && inwall.isFloating()); },
    setFloating(next) {
      if (next) enterFloating();
      else exitFloating();
    },
    isModalOpen() { return modal.isOpen(); },
    getIndex() { return inwall.isOpen() ? inwall.getIndex() : modal.getIndex(); },
    destroy() {
      cancelOrbitAnim();
      const restore = savedOrbit;
      savedOrbit = null;
      if (restore) {
        const scene = getScene ? getScene() : null;
        if (scene && typeof scene.setOrbit === 'function') scene.setOrbit(restore);
      }
      inwall.destroy();
      modal.destroy();
    }
  };
}
