import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const jsRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js');
const read = (f) => readFileSync(join(jsRoot, f), 'utf8');

const tr = await loadPublicModule('private-team-transition.js');
const girl = await loadPublicModule('private-team-2f-girl.js');

test('#1106 記憶體小於 4GB 不預掛二樓模特，沒有 deviceMemory 則預建', () => {
  assert.equal(tr.shouldPrebuildFloor2({ navigator: { deviceMemory: 2 } }), false);
  assert.equal(tr.shouldPrebuildFloor2({ navigator: { deviceMemory: 3.5 } }), false);
  assert.equal(tr.shouldPrebuildFloor2({ navigator: { deviceMemory: 4 } }), true);
  assert.equal(tr.shouldPrebuildFloor2({ navigator: { deviceMemory: 8 } }), true);
  assert.equal(tr.shouldPrebuildFloor2({ navigator: {} }), true);
  assert.equal(tr.shouldPrebuildFloor2({}), true);
});

test('#1106 經絡模特外連貼圖是 13 張 t00–t12.webp，預載會連 GLB 一起抓', async () => {
  const urls = girl.meridianGirlTextureUrls();
  assert.equal(urls.length, 13);
  assert.equal(urls[0], '/assets/private-team/2f/meridian-girl-v5/t00.webp');
  assert.equal(urls[12], '/assets/private-team/2f/meridian-girl-v5/t12.webp');
  const fetched = [];
  const imgSrc = [];
  const win = {
    fetch(u, opts) {
      fetched.push({ u, cache: opts && opts.cache });
      return Promise.resolve({ ok: true });
    },
    Image: class {
      set src(v) { imgSrc.push(v); queueMicrotask(() => this.onload && this.onload()); }
    }
  };
  await girl.prefetchMeridianAssets(win);
  const names = fetched.map((x) => x.u);
  assert.ok(names.includes(girl.MERIDIAN_GIRL_URL));
  for (const u of urls) assert.ok(names.includes(u), u);
  assert.ok(fetched.every((x) => x.cache === 'force-cache'));
  assert.ok(imgSrc.some((s) => s.includes('mask-e.webp')));
});

test('#1106 二樓惰性模組清單用相對路徑，含 girl、穴位、GLTFLoader、內經', () => {
  const src = read('private-team-scene-2f.js');
  assert.match(src, /export const FLOOR2_LAZY_MODULES/);
  for (const f of [
    './private-team-2f-girl.js',
    './private-team-2f-acupoints.js',
    './private-team-2f-skin-bvh.js',
    './vendor/GLTFLoader.js',
    './private-team-2f-neijing-ui.js'
  ]) {
    assert.ok(src.includes(f), f);
  }
  assert.match(src, /export function prefetchFloor2Network/);
  assert.ok(src.includes('prefetchFloor2()'));
  assert.equal(src.includes("from './private-team-2f-girl.js'"), false, '不可靜態 import 經絡模特模組，免得拖進一樓首屏');
});

test('#1106 一樓站穩後的閒置預載：先網路預抓二樓，再預建編譯', () => {
  const page = read('private-team-page.js');
  const block = page.slice(page.indexOf('function scheduleIdleAssetPrefetch'), page.indexOf('function scheduleMountScene'));
  assert.match(block, /delay: 300/);
  const net = block.indexOf('prefetchFloor2Network');
  const aq = block.indexOf('prefetchFloorAquarium');
  const build = block.indexOf('scene.prefetchFloor2()');
  assert.ok(net >= 0 && aq >= 0 && build >= 0);
  assert.ok(net < aq, '二樓網路預載在 300ms 那批，早於水族箱預建');
  assert.ok(aq < build, '二樓預建排在水族箱之後');
});

test('#1106 過場開啟或分頁隱藏時不要再做閒置預建', () => {
  assert.equal(tr.canPrefetchNow({ document: { hidden: false, querySelector: () => null } }), true);
  assert.equal(tr.canPrefetchNow({ document: { hidden: true, querySelector: () => null } }), false);
  const open = { classList: { contains: (c) => c === 'is-open' } };
  assert.equal(tr.canPrefetchNow({
    document: { hidden: false, querySelector: (sel) => (sel === '.pt-transition.is-open' ? open : null) }
  }), false);
});

test('#1123 立刻上樓仍用 warmObject 編譯二樓，不用整場同步 compile', () => {
  const src = read('private-team-scene-2f.js');
  const blockStart = src.indexOf("trans.cover('floor2'");
  assert.ok(blockStart >= 0);
  const block = src.slice(blockStart, blockStart + 1200);
  assert.ok(block.includes('warmObject'), '過場應優先 warmObject(group)');
  assert.ok(block.includes('setProgress'), '過場可更新既有進度條');
  assert.match(read('private-team-2f-girl.js'), /buildBvhFromTriangles/);
  assert.match(read('private-team-transition.js'), /compileAsync/);
});

test('#1132 立刻上樓的過場在模特出現後即關閉，經絡線與編譯改背景補完', () => {
  const src = read('private-team-scene-2f.js');
  const blockStart = src.indexOf("trans.cover('floor2'");
  assert.ok(blockStart >= 0);
  const block = src.slice(blockStart, blockStart + 1200);
  assert.equal(block.includes('whenLinesReady'), false, '過場不應等待全部經絡線');
  assert.equal(block.includes('await sceneState.warmObject'), false, '編譯改在背景，不擋過場');
  assert.ok(block.includes('warmObject'), 'shader 仍要預編譯');
  assert.ok(block.includes('waitForPaint'), '模特掛上後再等一幀再關過場');
  const girl = read('private-team-2f-girl.js');
  assert.match(girl, /applyVisibleLines/);
  assert.match(girl, /floor2CoverStillOpen/);
});
