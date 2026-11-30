/** 協調牆上播放與浮窗：桌面貼在電視上，手機畫面太小時才改開浮窗。 */

import { wireOfficeTvModal } from './office-tv-modal.js';
import { wireOfficeTvInWall } from './office-tv-inwall.js';
import {
  OFFICE_TV_FLOATING_FORWARD,
  OFFICE_TV_FLOATING_SCALE,
  fitOfficeTvFloatingOrbit,
  isOfficeTvMobileViewport,
  officeTvFloatingViewportBox,
  shouldUseOfficeTvModalFallback
} from './office-tv-quad.js';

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

  function applyFloatingCamera(on) {
    const scene = getScene ? getScene() : null;
    if (!on) {
      if (scene && savedOrbit && typeof scene.setOrbit === 'function') {
        scene.setOrbit(savedOrbit);
      }
      savedOrbit = null;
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
    const box = officeTvFloatingViewportBox(vw, vh, { barHeight: barH });
    fitOfficeTvFloatingOrbit({
      getOrbit: () => scene.getOrbit(),
      setOrbit: (o) => scene.setOrbit(o),
      getQuad: () => readQuad(floatingQuadOpts()),
      box,
      maxSteps: 24
    });
    if (inwall && typeof inwall.sync === 'function') inwall.sync();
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
      applyFloatingCamera(false);
      inwall.destroy();
      modal.destroy();
    }
  };
}
