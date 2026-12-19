import { wireLogoutLinks } from './admin-session.js';
import { wireInlineLogin } from './console-mount.js';
import { wireEmbedClose } from './embed-close.js';
import { createGalleryController } from './gallery-panel.js';
import { createHomePhotoController } from './home-photo-panel.js';
import { createHomeAboutController } from './home-about-panel.js';
import { createAccountsController } from './accounts-panel.js';
import { createPrivateGalleryController } from './private-gallery-panel.js';
import { wireChangePassword } from './change-password.js';

let booted = false;

/** 主控台的登出、圖庫與首頁照片面板（/console 與首頁面板共用，只啟動一次）。 */
export function bootConsole(opts) {
  if (booted) return false;
  booted = true;
  const o = opts || {};
  wireLogoutLinks();
  // 一般帳號自助改密碼
  wireChangePassword();
  if (!o.embedded) wireEmbedClose();
  const homePhoto = createHomePhotoController({});
  const homeAbout = createHomeAboutController({});
  const gallery = createGalleryController({
    // #1623 首頁照片在「關於我」分頁；在圖庫按「設為首頁照片」只在圖庫這裡提示結果，不切分頁。
    onPickHomePhoto: (item) => homePhoto.setFromGallery(item.id)
  });
  window.PunchclockConsoleGallery = { refresh: () => { homePhoto.refresh(); homeAbout.refresh(); gallery.refresh(); } };
  // #1926 帳號管理（只有 admin 看得到這個分頁；後端也會擋）
  const accounts = createAccountsController({});
  window.PunchclockConsoleAccounts = { refresh: () => accounts.refresh() };
  // admin 專用「私人圖庫」（後端也只給 admin）
  const privateGallery = createPrivateGalleryController({});
  window.PunchclockConsolePrivateGallery = { refresh: () => privateGallery.refresh() };
  const tab = window.PunchclockConsoleChrome && window.PunchclockConsoleChrome.currentTab();
  if (tab === 'about' || tab === 'gallery') window.PunchclockConsoleGallery.refresh();
  if (tab === 'accounts') window.PunchclockConsoleAccounts.refresh();
  if (tab === 'private-gallery') window.PunchclockConsolePrivateGallery.refresh();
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
    const input = document.getElementById('consoleLoginUsername') || document.getElementById('consoleLoginPassword');
    if (input && typeof input.focus === 'function') input.focus();
  }
}
