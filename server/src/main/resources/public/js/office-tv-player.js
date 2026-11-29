/** 協調牆上播放與浮窗：桌面貼在電視上，手機畫面太小時才改開浮窗。 */

import { wireOfficeTvModal } from './office-tv-modal.js';
import { wireOfficeTvInWall } from './office-tv-inwall.js';
import {
  isOfficeTvMobileViewport,
  shouldUseOfficeTvModalFallback
} from './office-tv-quad.js';

export function wireOfficeTvPlayer(opts) {
  const doc = (opts && opts.doc) || globalThis.document;
  const win = (opts && opts.win) || globalThis;
  const onCyclePoster = opts && opts.onCyclePoster;
  const officeModal = opts && opts.officeModal;
  const getScene = typeof (opts && opts.getScene) === 'function' ? opts.getScene : null;
  const onModalOpenChange = typeof (opts && opts.onModalOpenChange) === 'function' ? opts.onModalOpenChange : null;
  const onInWallOpenChange = typeof (opts && opts.onInWallOpenChange) === 'function' ? opts.onInWallOpenChange : null;
  const clips = opts && opts.clips;

  const modal = wireOfficeTvModal({
    doc,
    win,
    clips,
    officeModal,
    onCyclePoster,
    onOpenChange(open) {
      if (onModalOpenChange) onModalOpenChange(open);
    }
  });

  function readQuad() {
    const scene = getScene ? getScene() : null;
    if (scene && typeof scene.projectLeftPosterQuad === 'function') {
      return scene.projectLeftPosterQuad();
    }
    return null;
  }

  const inwall = wireOfficeTvInWall({
    doc,
    win,
    clips,
    onCyclePoster,
    getQuad: readQuad,
    onOpenChange(open) {
      if (onInWallOpenChange) onInWallOpenChange(open);
    },
    onExpand(index) {
      inwall.close({ silent: true });
      if (onInWallOpenChange) onInWallOpenChange(false);
      if (typeof modal.setIndex === 'function') modal.setIndex(index);
      modal.open({ autoplay: true });
    }
  });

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
    isModalOpen() { return modal.isOpen(); },
    getIndex() { return inwall.isOpen() ? inwall.getIndex() : modal.getIndex(); },
    destroy() {
      inwall.destroy();
      modal.destroy();
    }
  };
}
