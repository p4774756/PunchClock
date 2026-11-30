import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const jsRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js');
const read = (f) => readFileSync(join(jsRoot, f), 'utf8');

const aq = await loadPublicModule('private-team-scene-aquarium.js');
const tr = await loadPublicModule('private-team-transition.js');

test('水族箱的燈開場就在場景裡（亮度 0），顯示時只開亮度，不改變燈光數量（#1085）', () => {
  const added = [];
  const parent = { add: (...xs) => added.push(...xs) };
  const lights = aq.createFloorAquariumLights(parent);
  assert.equal(added.length, 4);
  for (const l of added) assert.equal(l.intensity, 0);
  const group = { visible: false };
  const st = aq.revealFloorAquarium({ group, lights, revealed: false });
  assert.equal(group.visible, true);
  assert.equal(st.revealed, true);
  assert.equal(lights.underHemi.intensity, aq.PRIVATE_TEAM_AQUARIUM_LIGHT_INTENSITY.underHemi);
  assert.equal(lights.underGlow.intensity, aq.PRIVATE_TEAM_AQUARIUM_UNDER_GLOW);
  aq.setFloorAquariumLightsOn(lights, false);
  assert.equal(lights.aquaGlow.intensity, 0);
});

test('秘書建構時就放燈；閒置預建藏起來，顯示時不再 new 燈（#1085）', () => {
  const sec = read('private-team-scene-build-secretary.js');
  assert.match(sec, /const floorAquariumLights = createFloorAquariumLights\(root\)/);
  assert.match(sec, /buildFloorAquarium\(root, WATER_Y, \{ lights: floorAquariumLights, hidden: true \}\)/);
  assert.match(sec, /floorAquariumWarmed\) return Promise\.resolve\(buildFloorAquariumNow\(\)\)/);
  // 池底改半透明要換 shader：先用藏起來的同款材質預編譯，顯示時 needsUpdate 直接拿快取。
  assert.match(sec, /aquariumPeekShaderProbe/);
  assert.match(sec, /tubFloor\.material\.needsUpdate = true/);
  const aqSrc = read('private-team-scene-aquarium.js');
  const build = aqSrc.slice(aqSrc.indexOf('export function buildFloorAquarium'), aqSrc.indexOf('export const PRIVATE_TEAM_AQUARIUM_LIGHT_INTENSITY'));
  assert.doesNotMatch(build, /new THREE\.(Point|Hemisphere)Light/, '燈只在 createFloorAquariumLights 建');
});

test('閒置預載：水族箱、留言板、其他彈窗 CSS 都排進去（#1085）', () => {
  const page = read('private-team-page.js');
  const block = page.slice(page.indexOf('function scheduleIdleAssetPrefetch'), page.indexOf('function scheduleMountScene'));
  assert.match(block, /prefetchFloorAquarium\(\)/);
  assert.match(block, /prefetchJournalPanel\(win, doc\)/);
  assert.match(block, /ensureHomeLoginCss/);
  assert.match(block, /prefetchFloor2Network\(\)/);
  assert.match(block, /prefetchFloor2\(\)/);
  assert.ok(block.indexOf('prefetchFloor2Network') < block.indexOf('prefetchFloorAquarium'), '二樓網路預載排在水族箱預建前');
  assert.ok(block.indexOf('scene.prefetchFloorAquarium') < block.indexOf('scene.prefetchFloor2('), '二樓預建排在水族箱之後');
  assert.match(block, /yieldToMain\(win\)/);
  // 網路類預載不等手機 4 秒延遲、不排在水族箱後面。
  assert.match(block, /\{ delay: 300, idleTimeout: 1500 \}/);
  assert.ok(block.indexOf('prefetchJournalPanel') < block.indexOf('prefetchFloorAquarium'), '留言板預載排在水族箱前');
  assert.match(page, /cancelPanelPrefetch\(\)/);
  const scene = read('private-team-scene.js');
  assert.match(scene, /prefetchFloorAquarium\(\) \{\s*\n?\s*return typeof warmFloorAquarium === 'function'/);
  assert.match(scene, /prefetchFloor2Network\(\)/);
  assert.match(scene, /prefetchFloor2\(\)/);
  assert.match(scene, /warmObject\(sceneState\.floor2\.group\)/);
  const journal = read('home-journal-panel.js');
  assert.match(journal, /export function prefetchJournalPanel/);
});

test('warmWebGLObject 用 compileAsync 預編譯藏起來的物件並上傳貼圖', async () => {
  const calls = [];
  const tex = { id: 't' };
  const obj = { traverse(fn) { fn({ material: { map: tex } }); fn({}); } };
  const renderer = {
    compileAsync: async (o, cam, sc) => { calls.push(['compileAsync', o === obj, sc]); },
    initTexture: (t) => calls.push(['initTexture', t === tex])
  };
  await tr.warmWebGLObject(renderer, obj, 'scene', {});
  assert.deepEqual(calls, [['compileAsync', true, 'scene'], ['initTexture', true]]);
  await tr.warmWebGLObject(null, obj, 'scene', {});
});

function fakeHost() {
  const set = new Set();
  return {
    hidden: true,
    classList: {
      add: (...x) => x.forEach((c) => set.add(c)), remove: (...x) => x.forEach((c) => set.delete(c)),
      contains: (c) => set.has(c), toggle: (c, on) => (on ? set.add(c) : set.delete(c))
    },
    setAttribute() {}, removeAttribute() {}, querySelector() { return null; }, _set: set
  };
}
const realWin = {
  setTimeout: (f, ms) => setTimeout(f, ms), clearTimeout: (id) => clearTimeout(id),
  requestAnimationFrame: (f) => setTimeout(f, 16), performance, matchMedia: () => ({ matches: false })
};

test('instant 過場：不淡入、至少停 minVisibleMs 再收（不會一閃即逝）', async () => {
  const host = fakeHost();
  const c = tr.createTransitionController({ host, win: realWin, reducedMotion: false });
  let sawInstant = false;
  const t0 = performance.now();
  await c.cover('aquarium', async () => { sawInstant = host._set.has('is-instant') && host._set.has('is-open'); }, { instant: true, minVisibleMs: 200 });
  assert.equal(sawInstant, true);
  assert.ok(performance.now() - t0 >= 190, '至少停 200ms');
  assert.equal(host._set.has('is-instant'), false, '收的時候拿掉 instant 讓淡出照常');
});

test('CSS：is-instant 關掉淡入', () => {
  const css = readFileSync(join(jsRoot, '../css/private-team.css'), 'utf8');
  assert.match(css, /\.pt-transition\.is-instant \{\s*transition: none;/);
});
