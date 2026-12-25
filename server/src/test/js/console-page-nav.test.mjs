import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('裝置頁頂欄為裝置管理、裝置、關於我、圖庫與右上角關閉鍵', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const devicesIdx = html.indexOf('data-tab="devices" data-auth-only>裝置</button>');
  const galleryIdx = html.indexOf('data-tab="gallery" data-auth-only data-admin-only>圖庫</button>');
  const aboutIdx = html.indexOf('data-tab="about" data-auth-only data-admin-only>關於我</button>');
  assert.ok(devicesIdx >= 0 && aboutIdx > devicesIdx && galleryIdx > aboutIdx, '頁籤順序：裝置 → 關於我 → 圖庫');
  assert.equal((html.match(/data-tab="/g) || []).length, 4, '裝置、關於我、圖庫、帳號（只給 admin）四個分頁');
  assert.match(html, /<title>Oki Reef · 裝置管理 · v\{\{SERVER_VERSION\}\}<\/title>/);
  assert.match(html, /<strong>Oki Reef · 裝置管理<\/strong>/);
  assert.doesNotMatch(html, /私人女秘書/);
  assert.match(html, /data-tab="devices" data-auth-only>裝置<\/button>/);
  assert.match(html, /data-tab="gallery" data-auth-only data-admin-only>圖庫<\/button>/);
  assert.match(html, /<h2 id="consoleSheetTitle">裝置<\/h2>/);
  assert.match(html, /id="panel-devices" data-label="裝置"/);
  assert.doesNotMatch(html, /consoleGuestHint|panel-guest-gate|需登入/, '#1528 不再有「需登入」空白頁');
  assert.doesNotMatch(html, /前往登入/);
  assert.doesNotMatch(html, /data-tab="devices">任務<\/button>/);
  assert.doesNotMatch(html, /<h2 id="consoleSheetTitle">任務<\/h2>/);
  assert.match(html, /data-tab="devices"/);
  assert.doesNotMatch(html, /施工進度|roadmap/i);
  assert.doesNotMatch(html, /graffiti/i, '簽到本已移除，主控台也沒有');
  assert.doesNotMatch(html, /data-open-roadmap/);
  assert.doesNotMatch(html, /href="\/">水族箱<\/a>/);
  assert.match(
    html,
    /<a class="maple-close-x console-close-x" href="\/" aria-label="關閉並回到首頁" title="回到首頁">×<\/a>/
  );
  assert.doesNotMatch(html, /辦公室<\/a>/);
  assert.doesNotMatch(html, /data-tab="system"/);
  assert.doesNotMatch(html, /id="panel-system"/);
  assert.doesNotMatch(html, /href="\/dev-status"/);
  assert.doesNotMatch(html, /開發機狀態/);
  assert.match(html, /<a href="\/logout" data-auth-only>登出<\/a>/);
  const css = readFileSync(join(publicRoot, 'css/console.css'), 'utf8');
  assert.doesNotMatch(css, /\.console-auth a\[href="\/logout"\]\s*\{[^}]*display:\s*none\s*!important/);
  assert.match(css, /\.console-auth a\[href="\/logout"\]\s*\{[^}]*display:\s*inline-flex/);
  assert.match(css, /\.is-guest \[data-auth-only\]\s*\{[^}]*display:\s*none\s*!important/);
  assert.match(css, /\.is-authenticated \[data-guest-only\]\s*\{[^}]*display:\s*none\s*!important/);
  assert.match(css, /\.console-head-end\s*\{[^}]*display:\s*flex/);
  assert.match(css, /\.console-head\s*\{[^}]*position:\s*relative/);
  assert.match(css, /\.console-auth a\s*\{[^}]*min-height:\s*44px/);
});

test('已登入時頂欄顯示可點的登出，並走 CSRF POST', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/console.css'), 'utf8');
  const boot = readFileSync(join(publicRoot, 'js/console-boot.js'), 'utf8');
  assert.match(html, /<a href="\/logout" data-auth-only>登出<\/a>/);
  assert.match(html, /class="console-page \{\{AUTH_BODY_CLASS\}\}"/);
  assert.match(css, /\.is-guest \[data-auth-only\]\s*\{[^}]*display:\s*none\s*!important/);
  assert.doesNotMatch(css, /\.is-authenticated \[data-auth-only\]/);
  assert.doesNotMatch(css, /\.console-auth a\[href="\/logout"\]\s*\{[^}]*display:\s*none\s*!important/);
  assert.match(css, /\.console-auth a\[href="\/logout"\]\s*\{[^}]*display:\s*inline-flex/);
  assert.match(boot, /import \{ wireLogoutLinks \} from '\.\/admin-session\.js'/);
  assert.match(boot, /wireLogoutLinks\(\)/);
});

test('裝置頁結構：登入表單、裝置清單與儀表板腳本', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /id="consoleRoot"/);
  assert.match(html, /id="consoleLoginView" data-guest-only/);
  assert.match(html, /id="panel-devices"/);
  assert.match(html, /id="clientContainer"/);
  assert.match(html, /\/js\/dash-tab\.js/);
  assert.match(html, /<script type="module" src="\/js\/dashboard\.js"><\/script>/);
  assert.match(html, /\/js\/console-boot\.js/);
  assert.match(html, /\{\{AUTH_BODY_CLASS\}\}/);
  assert.match(html, /\{\{AUTH_JS_BOOL\}\}/);
});

test('儀表板認得 /console.html 路徑', () => {
  const js = readFileSync(join(publicRoot, 'js/dashboard.js'), 'utf8');
  assert.match(js, /path === '\/console\.html'/);
  assert.match(js, /const DEFAULT_CONSOLE_TAB = 'devices'/);
  assert.match(js, /let currentConsoleTab = DEFAULT_CONSOLE_TAB/);
  assert.match(js, /const CONSOLE_ZONES = \['devices', 'about', 'gallery', 'accounts'\]/);
  assert.doesNotMatch(js, /roadmap/i);
});

test('未登入裝置頁直接顯示同一套登入表單（#1528）', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const boot = readFileSync(join(publicRoot, 'js/console-boot.js'), 'utf8');
  const mount = readFileSync(join(publicRoot, 'js/console-mount.js'), 'utf8');
  const dash = readFileSync(join(publicRoot, 'js/dashboard.js'), 'utf8');
  assert.doesNotMatch(html, /href="\/login\?next=%2Fconsole" data-guest-only/, '頂欄不再放登入連結');
  assert.doesNotMatch(html, /前往登入/);
  assert.doesNotMatch(html, /id="consoleLoginModal"/);
  assert.match(html, /id="consoleLoginPassword"/);
  assert.match(html, /data-console-login-toggle/);
  assert.match(html, /data-console-login-form/);
  assert.match(html, /data-console-login-error/);
  assert.match(html, /data-console-login-cancel/);
  assert.match(html, /aria-labelledby="consoleLoginTitle"/);
  assert.match(html, /href="\/css\/site-modal\.css"/);
  assert.match(boot, /import \{ wireInlineLogin \} from '\.\/console-mount\.js'/);
  assert.match(boot, /export function bootConsole/);
  assert.match(mount, /export async function mountConsole\(el, opts\)/);
  assert.match(mount, /import\('\.\/dashboard\.js'\)/);
  assert.doesNotMatch(mount, /<iframe|createElement\('iframe'\)/);
  assert.match(dash, /function isConsoleAuthenticated\(/);
  assert.match(dash, /refreshAuth:\s*\(\) => refreshAfterLogin\(\)/);
  assert.match(dash, /punchclock:auth-changed/);
  assert.match(dash, /PUNCHCLOCK_CONSOLE_EMBEDDED/);
  assert.doesNotMatch(dash, /onclick=/);
  assert.doesNotMatch(dash, /showGuestLoginGate/);
});

test('私人圖庫分頁已移除：只剩裝置、關於我、圖庫、帳號，底部提示改為 [1-4] 分頁', () => {
  const pub = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'main', 'resources', 'public');
  const html = readFileSync(join(pub, 'console.html'), 'utf8');
  const index = readFileSync(join(pub, 'index.html'), 'utf8');
  assert.doesNotMatch(html, /private-gallery|私人圖庫/);
  const tabs = [...html.matchAll(/data-tab="([^"]+)"/g)].map((m) => m[1]);
  assert.deepEqual(tabs, ['devices', 'about', 'gallery', 'accounts']);
  assert.match(index, /<b>\[1-4\]<\/b> 分頁/);
  assert.doesNotMatch(index, /\[1-5\]/);
});
