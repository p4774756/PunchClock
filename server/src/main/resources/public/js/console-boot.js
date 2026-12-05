import { wireLogoutLinks } from './admin-session.js';
import { wireConsoleLoginModal } from './console-login-modal.js';
import { wireEmbedClose } from './embed-close.js';
import { createGraffitiController } from './graffiti-panel.js';
import { createRoadmapController } from './roadmap-panel.js';
import { createGalleryController } from './gallery-panel.js';
import { applyRoadmapOpenParam } from './dev-machines-format.js';
import {
  buildConsoleRoadmapUrl,
  buildConsoleTasksUrl,
  roadmapOpenFromPopstateHref
} from './console-nav-history.js';

wireLogoutLinks();
wireConsoleLoginModal();
wireEmbedClose();

createGraffitiController({});
const roadmap = createRoadmapController({});
const gallery = createGalleryController({});
window.PunchclockConsoleGallery = { refresh: () => gallery.refresh() };
if (window.PunchclockConsoleChrome && window.PunchclockConsoleChrome.currentTab() === 'gallery') gallery.refresh();

function switchConsoleTab(tabId) {
  if (window.PunchclockConsoleChrome && typeof window.PunchclockConsoleChrome.switchTab === 'function') {
    window.PunchclockConsoleChrome.switchTab(tabId);
    return;
  }
  try {
    const path = window.location.pathname || '/console';
    const next = tabId === 'roadmap' ? buildConsoleRoadmapUrl(path) : buildConsoleTasksUrl(path, 'devices');
    window.history.replaceState(null, '', next);
  } catch (e) {
    /* ignore */
  }
}

window.PunchclockConsoleRoadmap = {
  close: () => switchConsoleTab('devices'),
  open: () => {
    switchConsoleTab('roadmap');
    roadmap.refresh();
  },
  isOpen: () => {
    if (window.PunchclockConsoleChrome && typeof window.PunchclockConsoleChrome.currentTab === 'function') {
      return window.PunchclockConsoleChrome.currentTab() === 'roadmap';
    }
    return roadmapOpenFromPopstateHref(window.location && window.location.href);
  },
  refresh: () => roadmap.refresh()
};

applyRoadmapOpenParam(window, () => window.PunchclockConsoleRoadmap.open());
roadmap.refresh();

window.addEventListener('popstate', () => {
  const wantOpen = roadmapOpenFromPopstateHref(window.location.href);
  if (wantOpen) {
    window.PunchclockConsoleRoadmap.open();
    return;
  }
  if (window.PunchclockConsoleRoadmap.isOpen()) {
    window.PunchclockConsoleRoadmap.close();
  }
});
