import { wireLogoutLinks } from './admin-session.js';
import { wireConsoleLoginModal } from './console-login-modal.js';
import { wireEmbedClose } from './embed-close.js';
import { createGalleryController } from './gallery-panel.js';

wireLogoutLinks();
wireConsoleLoginModal();
wireEmbedClose();

const gallery = createGalleryController({});
window.PunchclockConsoleGallery = { refresh: () => gallery.refresh() };
if (window.PunchclockConsoleChrome && window.PunchclockConsoleChrome.currentTab() === 'gallery') gallery.refresh();
