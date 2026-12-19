import assert from 'node:assert/strict';
import test from 'node:test';
import { existsSync, readFileSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const serverRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/java/com/example/server/ServerApp.java');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

test('東方古鎮：首頁功能選單有「穿越異世界」(/world，快速鍵 W) 與傳送門過場', () => {
  const html = read('index.html');
  assert.match(html, /<li class="bbs-item" data-bbs-key="w">/);
  assert.match(html, /<a class="bbs-link home-world" data-world-portal href="\/world">穿越異世界<\/a>/);
  assert.match(html, /data-home-portal-fx/);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/home-portal\.js/);
  assert.doesNotMatch(html, /打卡/);
  const js = read('js/home-portal.js');
  assert.match(js, /export const PORTAL_MS = 700/);
  assert.match(js, /metaKey \|\| ev\.ctrlKey/, '中鍵／Ctrl 點擊照原本連結行為');
  assert.match(js, /pageshow/, '上一頁回來時清掉過場');
  const css = read('css/home.css');
  assert.match(css, /\.home-portal\.is-active/);
  assert.match(css, /prefers-reduced-motion/);
});

test('東方古鎮：/world 頁面結構、HUD 與本地 three 副本（CSP self）', () => {
  const html = read('world.html');
  assert.match(html, /<title>東方古鎮｜Oki Reef<\/title>/);
  assert.match(html, /id="worldCanvas"/);
  assert.match(html, /\/css\/world\.css\?v=\{\{SERVER_ASSET_QUERY\}\}/);
  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/world\.js/);
  assert.match(html, /data-world-back[^>]*>◀ 返回現實|href="\/" data-world-back>◀ 返回現實/);
  assert.match(html, /data-world-time/);
  assert.match(html, /data-world-tour[^>]*>▶ 自動漫遊/);
  assert.match(html, /data-world-stick/);
  assert.match(html, /data-world-fallback hidden/);
  assert.match(html, /無法使用 WebGL/);
  assert.doesNotMatch(html, /https?:\/\/(cdn|unpkg|cdnjs|esm\.sh)/, '不依賴外部 CDN');
  assert.doesNotMatch(html, /打卡/);
  const js = read('js/world.js');
  assert.match(js, /from '\.\/vendor\/three\.module\.min\.js'/);
  assert.match(js, /from '\.\/vendor\/BufferGeometryUtils\.js'/);
  assert.doesNotMatch(js, /from ['"]three['"]|https?:\/\//);
  assert.ok(existsSync(join(publicRoot, 'js/vendor/three.module.min.js')));
  assert.ok(statSync(join(publicRoot, 'js/vendor/three.module.min.js')).size > 100000);
  const css = read('css/world.css');
  assert.match(css, /touch-action:\s*none/);
});

test('東方古鎮：場景元素齊全（月夜／黃昏、水面、石拱橋、飛簷、燈籠、垂柳、螢火蟲、天燈、傳送印記）', () => {
  const js = read('js/world.js');
  for (const token of ['FogExp2', 'starfield|starCount', 'moonGlow', 'mountainLayer', 'waterMat', 'bridgeDeckY',
    'roofGeometry', '飛簷翹角', 'latticeTexture', '東方古鎮', 'lanternSpots', 'InstancedMesh', 'willow', 'fireCount',
    'skyLanterns', 'portalGroup', 'setDusk', '自動漫遊|setTour', 'isWalkable', 'groundHeight']) {
    assert.match(js, new RegExp(token), token);
  }
  assert.match(read('world.html'), /☾ 月夜/);
  assert.match(js, /☀ 黃昏/);
});

test('東方古鎮：可行走範圍與橋面高度', async () => {
  const src = read('js/world.js');
  // 只取出純函式區塊，避免在 node 載入 three
  const start = src.indexOf('export const LAYOUT');
  const end = src.indexOf('/* ───────── 程序化貼圖');
  const mod = await import('data:text/javascript;base64,' + Buffer.from(src.slice(start, end)).toString('base64'));
  const { LAYOUT, isWalkable, groundHeight, bridgeDeckY } = mod;
  assert.equal(isWalkable(-8.8, -11), true, '左岸街上可走');
  assert.equal(isWalkable(8.8, 20), true, '右岸街上可走');
  assert.equal(isWalkable(0, 0), false, '河道不可走');
  assert.equal(isWalkable(0, LAYOUT.bridgeZ), true, '石拱橋上可走');
  assert.equal(isWalkable(-13.5, 0), false, '建築內不可走');
  assert.ok(Math.abs(bridgeDeckY(0) - LAYOUT.bridgeTop) < 1e-9);
  assert.ok(bridgeDeckY(0) > bridgeDeckY(8));
  assert.ok(Math.abs(groundHeight(0, LAYOUT.bridgeZ) - LAYOUT.bridgeTop) < 1e-9);
  assert.equal(groundHeight(-8.8, -11), LAYOUT.streetY);
});

test('東方古鎮：ServerApp 註冊 /world 路由', () => {
  const java = readFileSync(serverRoot, 'utf8');
  assert.match(java, /app\.get\("\/world", this::publicWorld\)/);
  assert.match(java, /app\.get\("\/world\.html", ctx -> ctx\.redirect\("\/world"\)\)/);
  assert.match(java, /readResource\("\/public\/world\.html"\)/);
});
