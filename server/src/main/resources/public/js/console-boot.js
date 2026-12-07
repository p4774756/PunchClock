import { wireLogoutLinks } from './admin-session.js';
import { wireConsoleLoginModal } from './console-login-modal.js';
import { wireEmbedClose } from './embed-close.js';
import { createGalleryController } from './gallery-panel.js';
import { createHomePhotoController } from './home-photo-panel.js';

wireLogoutLinks();
wireConsoleLoginModal();
wireEmbedClose();

const homePhoto = createHomePhotoController({});
const gallery = createGalleryController({
  onPickHomePhoto: (item) => {
    homePhoto.setFromGallery(item.id);
    const box = document.querySelector('[data-home-photo]');
    if (box && box.scrollIntoView) box.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }
});
window.PunchclockConsoleGallery = { refresh: () => { homePhoto.refresh(); gallery.refresh(); } };
if (window.PunchclockConsoleChrome && window.PunchclockConsoleChrome.currentTab() === 'gallery') window.PunchclockConsoleGallery.refresh();
