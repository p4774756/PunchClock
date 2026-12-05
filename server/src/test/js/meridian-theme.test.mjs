import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  MERIDIAN_THEME_EVENT,
  MERIDIAN_THEME_ORDER,
  MERIDIAN_THEME_STORAGE_KEY,
  MERIDIAN_THEMES,
  applyMeridianTheme,
  isMeridianTheme,
  isSwitchableMeridianTheme,
  nextMeridianTheme,
  normalizeMeridianTheme,
  readThemeFromSearch,
  readThemeFromStorage,
  resolveMeridianTheme,
  studioPaletteFor,
  mountMeridianThemeToggle
} from '../../main/resources/public/js/meridian-theme.js';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const read = (rel) => readFileSync(join(publicRoot, rel), 'utf8');

function memoryStorage(initial = {}) {
  const map = new Map(Object.entries(initial));
  return {
    getItem: (k) => (map.has(k) ? map.get(k) : null),
    setItem: (k, v) => { map.set(k, String(v)); },
    removeItem: (k) => { map.delete(k); },
    raw: map
  };
}

test('主題 id：classic、pixel 可切換；ink、holo 已預留', () => {
  assert.deepEqual([...MERIDIAN_THEME_ORDER], ['classic', 'pixel']);
  assert.ok(isMeridianTheme('classic') && isMeridianTheme('pixel'));
  assert.ok(isMeridianTheme('ink') && isMeridianTheme('holo'));
  assert.ok(isSwitchableMeridianTheme('pixel'));
  assert.equal(isSwitchableMeridianTheme('ink'), false);
  assert.equal(isSwitchableMeridianTheme('holo'), false);
  assert.equal(normalizeMeridianTheme('PIXEL'), 'pixel');
  assert.equal(normalizeMeridianTheme('nope'), 'classic');
  assert.equal(nextMeridianTheme('classic'), 'pixel');
  assert.equal(nextMeridianTheme('pixel'), 'classic');
  assert.equal(MERIDIAN_THEMES.ink.label, '古風水墨');
  assert.equal(MERIDIAN_THEMES.holo.label, '深色全息');
});

test('解析主題：網址參數優先，其次 localStorage，最後 classic', () => {
  const storage = memoryStorage({ [MERIDIAN_THEME_STORAGE_KEY]: 'pixel' });
  assert.equal(resolveMeridianTheme({}), 'classic');
  assert.equal(resolveMeridianTheme({ storage }), 'pixel');
  assert.equal(resolveMeridianTheme({ search: '?theme=classic', storage }), 'classic');
  assert.equal(resolveMeridianTheme({ search: '?theme=pixel' }), 'pixel');
  assert.equal(resolveMeridianTheme({ search: 'theme=pixel&x=1' }), 'pixel');
  assert.equal(readThemeFromSearch('?theme=unknown'), null);
  assert.equal(resolveMeridianTheme({ search: '?theme=unknown', storage }), 'pixel');
  assert.equal(readThemeFromStorage(memoryStorage({ [MERIDIAN_THEME_STORAGE_KEY]: 'ink' })), 'ink');
  assert.equal(readThemeFromStorage(memoryStorage({ [MERIDIAN_THEME_STORAGE_KEY]: 'bad' })), null);
});

test('套用主題會寫 data-mh-theme，且只有 persist 時才寫 localStorage', () => {
  const events = [];
  const els = [];
  const mer = { setAttribute(k, v) { this[k] = v; }, className: 'meridian-page' };
  mer.setAttribute = function setAttribute(k, v) { this[k] = v; };
  const html = { setAttribute(k, v) { this[k] = v; } };
  const doc = {
    documentElement: html,
    querySelectorAll(sel) {
      if (String(sel).includes('meridian-page')) return [mer];
      return [];
    },
    dispatchEvent(ev) { events.push(ev); }
  };
  const storage = memoryStorage();
  assert.equal(applyMeridianTheme('pixel', { doc, storage, persist: false }), 'pixel');
  assert.equal(html['data-mh-theme'], 'pixel');
  assert.equal(mer['data-mh-theme'], 'pixel');
  assert.equal(storage.getItem(MERIDIAN_THEME_STORAGE_KEY), null);
  assert.equal(events[0] && events[0].type, MERIDIAN_THEME_EVENT);
  assert.equal(events[0].detail.theme, 'pixel');
  applyMeridianTheme('classic', { doc, storage, persist: true });
  assert.equal(storage.getItem(MERIDIAN_THEME_STORAGE_KEY), 'classic');
  assert.equal(html['data-mh-theme'], 'classic');
});

test('切換鈕會掛到舞台上，點一下輪換並記住', () => {
  const storage = memoryStorage();
  const kids = [];
  const host = {
    querySelector() { return kids[0] || null; },
    appendChild(el) { kids.push(el); return el; }
  };
  const doc = {
    documentElement: { setAttribute() {} },
    querySelectorAll() { return []; },
    dispatchEvent() {},
    createElement(tag) {
      const el = {
        tagName: tag,
        type: '',
        className: '',
        title: '',
        innerHTML: '',
        attrs: {},
        listeners: {},
        parentNode: host,
        setAttribute(k, v) { this.attrs[k] = v; },
        querySelector() { return this.icon; },
        addEventListener(type, fn) { this.listeners[type] = fn; },
        removeEventListener(type) { delete this.listeners[type]; }
      };
      return el;
    }
  };
  const ui = mountMeridianThemeToggle({
    doc,
    win: { localStorage: storage, location: { search: '' } },
    host
  });
  assert.equal(ui.getTheme(), 'classic');
  assert.equal(kids.length, 1);
  assert.equal(kids[0].className, 'mh-theme-toggle');
  assert.equal(kids[0].attrs['data-mh-theme-toggle'], '');
  kids[0].listeners.click({ preventDefault() {} });
  assert.equal(ui.getTheme(), 'pixel');
  assert.equal(storage.getItem(MERIDIAN_THEME_STORAGE_KEY), 'pixel');
  assert.equal(kids[0].attrs['data-mh-theme-current'], 'pixel');
  ui.destroy();
});

test('?theme=pixel 進頁面就套用，但不偷偷改掉已存的選擇', () => {
  const storage = memoryStorage({ [MERIDIAN_THEME_STORAGE_KEY]: 'classic' });
  const html = { setAttribute(k, v) { this[k] = v; } };
  const doc = {
    documentElement: html,
    querySelectorAll() { return []; },
    dispatchEvent() {},
    createElement() { return { setAttribute() {}, querySelector() { return null; }, addEventListener() {}, innerHTML: '' }; }
  };
  const host = { querySelector() { return null; }, appendChild() {} };
  const ui = mountMeridianThemeToggle({
    doc,
    win: { localStorage: storage, location: { search: '?theme=pixel' } },
    host
  });
  assert.equal(ui.getTheme(), 'pixel');
  assert.equal(html['data-mh-theme'], 'pixel');
  assert.equal(storage.getItem(MERIDIAN_THEME_STORAGE_KEY), 'classic');
});

test('攝影棚配色：classic 跟現在一樣，pixel 是水下沙金', () => {
  const classic = studioPaletteFor('classic');
  assert.deepEqual(classic.bg.day, ['#34406a', '#1c2542', '#0f1426']);
  assert.equal(classic.plat, 0x2a3250);
  assert.equal(classic.rim, 0x9cc0ff);
  assert.equal(classic.dither, false);
  assert.equal(classic.stage, '#0d1428');
  const pixel = studioPaletteFor('pixel');
  assert.equal(pixel.dither, true);
  assert.equal(pixel.stage, '#061931');
  assert.equal(pixel.rim, 0xd4b45a);
  assert.notEqual(pixel.plat, classic.plat);
});

test('CSS 抽出變數，預設與像素主題都在；預留 ink、holo', () => {
  const css = read('css/meridian.css');
  assert.equal(css.split('{').length, css.split('}').length);
  assert.match(css, /--mh-color-accent:\s*#f6c453/);
  assert.match(css, /--mh-font:/);
  assert.match(css, /--mh-radius-btn:/);
  assert.match(css, /--mh-btn-bg:/);
  assert.match(css, /\[data-mh-theme=['"]pixel['"]\]/);
  assert.match(css, /\[data-mh-theme=['"]ink['"]\]/);
  assert.match(css, /\[data-mh-theme=['"]holo['"]\]/);
  assert.match(css, /\.mh-theme-toggle/);
  assert.match(css, /var\(--mh-color-accent\)/);
  assert.match(css, /var\(--mh-font\)/);
  assert.match(css, /var\(--mh-radius-btn\)/);
  // 像素主題去圓角、用魚缸那套粗陰影與字型後備
  assert.match(css, /\[data-mh-theme=['"]pixel['"]\][\s\S]*--mh-radius-btn:\s*0/);
  assert.match(css, /ui-monospace/);
  assert.match(css, /2px 2px 0 #04111f/);
});

test('頁面會掛主題模組；場景會聽主題變化', () => {
  const page = read('js/meridian-page.js');
  assert.match(page, /mountMeridianThemeToggle/);
  assert.match(page, /meridian-theme\.js/);
  const scene = read('js/private-team-meridian-scene.js');
  assert.match(scene, /studioBackground\(/);
  assert.match(scene, /MERIDIAN_THEME_EVENT|mh-themechange/);
  assert.match(scene, /setStudioTheme|studioPaletteFor/);
  const floor = read('js/private-team-scene-2f.js');
  assert.match(floor, /setTheme/);
  assert.match(floor, /studioPaletteFor/);
  const bdj = read('js/baduanjin-page.js');
  assert.match(bdj, /applyBdjTheme/);
  const rig = read('js/baduanjin-rig.js');
  assert.match(rig, /setStudioTheme/);
});
