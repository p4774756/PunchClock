import { wireLogoutLinks } from './admin-session.js';
import { wireInlineLogin } from './console-mount.js';
import { wireEmbedClose } from './embed-close.js';
import { createGalleryController } from './gallery-panel.js';
import { createHomePhotoController } from './home-photo-panel.js';
import { createHomeAboutController } from './home-about-panel.js';

let booted = false;

/** 主控台的登出、圖庫與首頁照片面板（/console 與首頁面板共用，只啟動一次）。 */
export function bootConsole(opts) {
  if (booted) return false;
  booted = true;
  const o = opts || {};
  wireLogoutLinks();
  if (!o.embedded) wireEmbedClose();
  const homePhoto = createHomePhotoController({});
  const homeAbout = createHomeAboutController({});
  const gallery = createGalleryController({
    onPickHomePhoto: (item) => {
      homePhoto.setFromGallery(item.id);
      const box = document.querySelector('[data-home-photo]');
      if (box && box.scrollIntoView) box.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
    }
  });
  window.PunchclockConsoleGallery = { refresh: () => { homePhoto.refresh(); homeAbout.refresh(); gallery.refresh(); } };
  if (window.PunchclockConsoleChrome && window.PunchclockConsoleChrome.currentTab() === 'gallery') window.PunchclockConsoleGallery.refresh();
  return true;
}

// 直接開 /console：同一套登入表單，取消就回首頁（#1528 不再有「需登入」空白頁）。
if (typeof document !== 'undefined' && document.body && document.body.classList.contains('console-page')) {
  bootConsole({ embedded: false });
  const root = document.getElementById('consoleRoot');
  wireInlineLogin(root, {
    onCancel: () => { window.location.href = '/'; }
  });
  if (!window.PUNCHCLOCK_AUTHENTICATED) {
    const input = document.getElementById('consoleLoginPassword');
    if (input && typeof input.focus === 'function') input.focus();
  }
}
