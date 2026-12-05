import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const art = await loadPublicModule('pixel-aquarium-art.js');
const sim = await loadPublicModule('pixel-aquarium-sim.js');

test('首頁只有滿版像素水族箱 canvas、左上角狀態卡與右下角快捷圖示', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  assert.match(html, /<title>Oki Reef<\/title>/);
  assert.match(html, /property="og:title" content="Oki Reef"/);
  assert.match(html, /data-aquarium-canvas/);
  assert.match(html, /data-aquarium-status/);
  assert.match(html, /data-aquarium-status-btn/);
  assert.match(html, /Oki 待命中/);
  assert.match(html, /<a class="aq-icon aq-gear" href="\/console\.html" aria-label="裝置管理" title="裝置頁面"/);
  assert.match(html, /data-aquarium-corner/);
  assert.match(html, /data-aquarium-avatar/);
  assert.match(html, /\/img\/oki-avatar\.webp/);
  assert.match(html, /alt="火辣女特助"/);
  assert.doesNotMatch(html, /data-aquarium-avatar-lg/, '#1326 不再有重複的放大頭貼卡');
  assert.doesNotMatch(html, /aq-status-pop-head/);
  assert.match(html, /<a class="aq-icon aq-download" href="\/download" aria-label="下載 SysHelper" title="下載 JAR \/ SysHelper"/);
  assert.match(html, /<button type="button" class="aq-icon aq-speaker" data-aquarium-speaker/);
  assert.match(html, /aria-label="開啟水族箱音效"/);
  assert.match(html, /aria-pressed="false"/);
  assert.doesNotMatch(html, /data-aquarium-book/);
  assert.doesNotMatch(html, /data-aquarium-drawer/);
  assert.doesNotMatch(html, /魚缸圖鑑/);

  assert.match(html, /\{\{SERVER_JS_BASE\}\}\/pixel-aquarium\.js/);
  assert.match(html, /\/css\/pixel-aquarium\.css/);
  assert.doesNotMatch(html, /three|private-team|office-page|meridian|lab-office|downloadBoard|tasksBoard/i);
  assert.doesNotMatch(html, /CSRF|PUNCHCLOCK_AUTHENTICATED/, '首頁不需要登入 token');
  const css = readFileSync(join(publicRoot, 'css/pixel-aquarium.css'), 'utf8');
  assert.match(css, /image-rendering:\s*pixelated/);
  assert.match(css, /overflow:\s*hidden/);
  assert.match(css, /\.aq-status\s*\{/);
  assert.match(css, /\.aq-status-avatar\s*\{/);
  assert.match(css, /object-fit:\s*cover/);
  assert.doesNotMatch(css, /\.aq-drawer\s*\{/);
  assert.doesNotMatch(css, /\.aq-book\s*\{/);
  assert.match(css, /\.aq-speaker\s*\{/);
  assert.match(css, /\.aq-overlay\s*\{/);
  assert.match(css, /env\(safe-area-inset-top/);
  assert.match(css, /env\(safe-area-inset-left/);
  assert.doesNotMatch(css, /overflow:\s*(auto|scroll)/);
  const boot = readFileSync(join(publicRoot, 'js/pixel-aquarium.js'), 'utf8');
  assert.match(boot, /mountAquariumStatus/);
  assert.match(boot, /pixel-aquarium-status\.js/);
  assert.match(boot, /createTouchController/);
  assert.match(boot, /pixel-aquarium-overlay\.js/);
  assert.match(boot, /pixel-aquarium-audio\.js/);
  assert.match(boot, /mountAquariumAudio/);
  assert.doesNotMatch(boot, /pixel-aquarium-raising\.js/);
  assert.doesNotMatch(boot, /pixel-aquarium-drawer\.js/);
  assert.doesNotMatch(boot, /\/api\/aquarium/);
  const avatar = join(publicRoot, 'img/oki-avatar.webp');
  assert.equal(existsSync(avatar), true, '火辣女特助頭像要在 public/img');
  const buf = readFileSync(avatar);
  assert.ok(buf.length > 1000);
  assert.equal(buf.subarray(0, 4).toString('ascii'), 'RIFF');
  assert.equal(buf.subarray(8, 12).toString('ascii'), 'WEBP');
  // 夜班洋裝女特助頭像（df85b301^ secretary-oki-knit-avatar.webp），不是粉髮女秘書
  assert.equal(buf.length, 5162);
  for (const name of ['oki-pose-idle.webp', 'oki-pose-coffee.webp', 'oki-pose-working.webp', 'oki-pose-done.webp']) {
    const pose = join(publicRoot, 'img', name);
    assert.equal(existsSync(pose), true, name + ' 要在 public/img');
    const pbuf = readFileSync(pose);
    assert.ok(pbuf.length > 1000 && pbuf.length < 20000, name + ' 應為輕量 webp');
    assert.equal(pbuf.subarray(0, 4).toString('ascii'), 'RIFF');
    assert.equal(pbuf.subarray(8, 12).toString('ascii'), 'WEBP');
  }
  for (const name of ['oki-portrait-blouse.webp', 'oki-portrait-shirt.webp', 'oki-portrait-blazer.webp']) {
    const portrait = join(publicRoot, 'img', name);
    assert.equal(existsSync(portrait), true, name + ' 要在 public/img');
    const pbuf = readFileSync(portrait);
    assert.ok(pbuf.length >= 30000 && pbuf.length <= 70000, name + ' 應為 512 寫實 webp（約 30–70 KB），實際 ' + pbuf.length);
    assert.equal(pbuf.subarray(0, 4).toString('ascii'), 'RIFF');
    assert.equal(pbuf.subarray(8, 12).toString('ascii'), 'WEBP');
  }
});

test('辦公室、經絡與超時空前端仍已移除', () => {
  const js = readdirSync(join(publicRoot, 'js'));
  assert.equal(js.some((f) => /^office-|^home-|^journal-|^private-team|^meridian-|^baduanjin-/.test(f)), false);
  assert.equal(existsSync(join(publicRoot, 'meridian.html')), false);
  assert.equal(existsSync(join(publicRoot, 'assets/private-team/secretary-avatar.webp')), false);
  assert.equal(existsSync(join(publicRoot, 'audio')), false);
});

test('裝置頁仍掛儀表板並保留登入提示', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /id="panel-guest-gate"/);
  assert.match(html, /href="\/login\?next=%2Fconsole"/);
  assert.match(html, /\/js\/dashboard\.js/);
  assert.match(html, /window\.PUNCHCLOCK_CSRF = "\{\{CSRF_TOKEN\}\}"/);
});

test('舊書籤 ?open=tasks / ?open=download 導到裝置頁與下載頁', async () => {
  const page = await loadPublicModule('pixel-aquarium.js');
  assert.equal(page.legacyRedirectTarget('?open=tasks'), '/console.html');
  assert.equal(page.legacyRedirectTarget('?x=1&open=download'), '/download');
  assert.equal(page.legacyRedirectTarget(''), null);
  assert.equal(page.legacyRedirectTarget('?open=journal'), null);
});

test('背景水色與沙地完全不透明，水色由上往下越來越深', () => {
  const layout = sim.tankLayout(256, 160);
  const buf = art.buildBackgroundPixels(layout);
  assert.equal(buf.length, 256 * 160 * 4);
  for (let i = 3; i < buf.length; i += 4) {
    if (buf[i] !== 255) assert.fail('背景有透明像素 @' + (i >> 2));
  }
  assert.ok(art.waterBandIndex(128, layout.surface, layout) < art.waterBandIndex(128, layout.sandTop - 2, layout));
  const top = art.hexToRgb(art.WATER_BANDS[0]);
  const lum = (r) => r[0] + r[1] + r[2];
  const px = (x, y) => [buf[(y * 256 + x) * 4], buf[(y * 256 + x) * 4 + 1], buf[(y * 256 + x) * 4 + 2]];
  assert.ok(lum(px(128, layout.sandTop - 3)) < lum(top));
  assert.ok(lum(px(128, 158)) > lum(px(128, layout.sandTop - 3)), '沙地比深水亮');
});

test('造景（石頭、陶罐、珊瑚）只畫在下半部，且只用調色盤裡的實色', () => {
  const layout = sim.tankLayout(256, 160);
  const scene = sim.sceneLayout(layout);
  const buf = art.buildSceneryPixels(layout, scene);
  let painted = 0;
  for (let y = 0; y < 160; y++) {
    for (let x = 0; x < 256; x++) {
      const a = buf[(y * 256 + x) * 4 + 3];
      assert.ok(a === 0 || a === 255, '像素不是半透明');
      if (a) {
        painted++;
        assert.ok(y > layout.height * 0.45, '造景不該跑到上半部：' + x + ',' + y);
      }
    }
  }
  assert.ok(painted > 500);
  const pot = scene.pot;
  assert.equal(buf[((pot.cy) * 256 + pot.cx) * 4 + 3], 255, '陶罐有畫到');
});

test('生物精靈格：尺寸對齊模擬、兩格動畫不同、翻面正確', () => {
  for (const kind of ['clown', 'tang', 'tetra']) {
    const g0 = art.spriteGrid(kind, 0);
    const g1 = art.spriteGrid(kind, 1);
    assert.equal(g0.length, sim.FISH_SPECS[kind].h, kind + ' 高');
    assert.equal(g0[0].length, sim.FISH_SPECS[kind].w, kind + ' 寬');
    assert.notDeepEqual(g0, g1, kind + ' 要有擺尾動畫');
    const right = art.gridToPixels(g0, false);
    const left = art.gridToPixels(g0, true);
    const w = right.width;
    for (let y = 0; y < right.height; y++) {
      for (let x = 0; x < w; x++) {
        assert.equal(right.data[(y * w + x) * 4 + 3], left.data[(y * w + (w - 1 - x)) * 4 + 3]);
      }
    }
  }
  const shrimp = art.spriteGrid('shrimp', 0);
  assert.equal(shrimp.length, sim.SHRIMP_SIZE.h);
  assert.equal(shrimp[0].length, sim.SHRIMP_SIZE.w);
  const clown = art.spriteGrid('clown', 0).flat();
  assert.ok(clown.includes('#ffffff') && clown.includes('#f27a1d') && clown.includes('#14161c'), '小丑魚橘白黑');
  assert.ok(art.spriteGrid('tang', 0).flat().includes('#ffd21f'), '黃三角是黃色');
  const tetra = art.spriteGrid('tetra', 0).flat();
  assert.ok(tetra.includes('#45f0ff') && tetra.includes('#ff3d6e'), '燈魚有藍綠與紅紋');
});

test('水母收縮時鐘體變窄變高', () => {
  const relaxed = art.jellyBellRows(0);
  const squeezed = art.jellyBellRows(1);
  assert.ok(squeezed.width < relaxed.width);
  assert.ok(squeezed.height > relaxed.height);
  assert.ok(relaxed.width <= sim.JELLY_SIZE.w);
  for (const r of relaxed.rows) assert.ok(Number.isInteger(r) && r >= 1);
});

test('水族箱頁會載入狀態卡模組並擋住誤觸飼料', async () => {
  const src = readFileSync(join(publicRoot, 'js/pixel-aquarium.js'), 'utf8');
  assert.match(src, /from '\.\/pixel-aquarium-status\.js'/);
  assert.match(src, /shouldDropFoodFromEvent/);
  assert.match(src, /mountAquariumStatus/);
  const page = await loadPublicModule('pixel-aquarium.js');
  assert.equal(typeof page.shouldDropFoodFromEvent, 'undefined');
  assert.equal(typeof page.legacyRedirectTarget, 'function');
});
