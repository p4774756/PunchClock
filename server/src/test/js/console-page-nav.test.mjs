import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('裝置頁頂欄為裝置管理、裝置、施工進度與右上角關閉鍵', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const roadmapIdx = html.indexOf('data-tab="roadmap">施工進度</button>');
  const devicesIdx = html.indexOf('data-tab="devices" data-auth-only>裝置</button>');
  const galleryIdx = html.indexOf('data-tab="gallery" data-auth-only>圖庫</button>');
  assert.ok(roadmapIdx >= 0 && devicesIdx > roadmapIdx && galleryIdx > devicesIdx, '頁籤順序：施工進度 → 裝置 → 圖庫');
  assert.match(html, /<title>Oki Reef · 裝置管理 · v\{\{SERVER_VERSION\}\}<\/title>/);
  assert.match(html, /<strong>Oki Reef · 裝置管理<\/strong>/);
  assert.doesNotMatch(html, /私人女秘書/);
  assert.match(html, /data-tab="devices" data-auth-only>裝置<\/button>/);
  assert.match(html, /data-tab="gallery" data-auth-only>圖庫<\/button>/);
  assert.match(html, /id="consoleGuestRoadmapHint"/);
  assert.match(html, /<h2 id="consoleSheetTitle">裝置<\/h2>/);
  assert.match(html, /id="panel-devices" data-label="裝置"/);
  assert.match(html, /id="consoleGuestHint">請點右上角「登入」後操作「裝置」。/);
  assert.doesNotMatch(html, /前往登入/);
  assert.doesNotMatch(html, /data-tab="devices">任務<\/button>/);
  assert.doesNotMatch(html, /<h2 id="consoleSheetTitle">任務<\/h2>/);
  assert.match(html, /data-tab="devices"/);
  assert.match(html, /data-tab="roadmap">施工進度<\/button>/);
  assert.doesNotMatch(html, /data-open-roadmap/);
  assert.doesNotMatch(html, /id="roadmapBoard"[^>]*role="dialog"/);
  assert.doesNotMatch(html, /<section[^>]*id="roadmapBoard"/);
  assert.match(html, /id="panel-roadmap"/);
  assert.doesNotMatch(html, /href="\/">水族箱<\/a>/);
  assert.match(
    html,
    /<a class="roadmap-close-x console-close-x" href="\/" aria-label="關閉並回到水族箱" title="回到水族箱">×<\/a>/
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

test('裝置頁結構：未登入閘門、裝置清單與儀表板腳本', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /id="panel-guest-gate"/);
  assert.match(html, /id="panel-devices"/);
  assert.match(html, /id="clientContainer"/);
  assert.match(html, /\/js\/dash-tab\.js/);
  assert.match(html, /\/js\/dashboard\.js/);
  assert.match(html, /\/js\/console-boot\.js/);
  assert.match(html, /\{\{AUTH_BODY_CLASS\}\}/);
  assert.match(html, /\{\{AUTH_JS_BOOL\}\}/);
});

test('儀表板認得 /console.html 路徑', () => {
  const js = readFileSync(join(publicRoot, 'js/dashboard.js'), 'utf8');
  assert.match(js, /path === '\/console\.html'/);
  assert.match(js, /let currentConsoleTab = 'roadmap'/);
  assert.match(js, /const CONSOLE_ZONES = \['roadmap', 'devices', 'gallery'\]/);
});

test('未登入裝置頁只留右上角登入，並內建登入彈窗', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/login.css'), 'utf8');
  const boot = readFileSync(join(publicRoot, 'js/console-boot.js'), 'utf8');
  const dash = readFileSync(join(publicRoot, 'js/dashboard.js'), 'utf8');
  const headerLogins = html.match(/<a href="\/login\?next=%2Fconsole" data-guest-only>登入<\/a>/g) || [];
  assert.equal(headerLogins.length, 1);
  assert.doesNotMatch(html, /前往登入/);
  assert.match(html, /href="\/css\/login\.css"/);
  assert.match(html, /id="consoleLoginModal"/);
  assert.match(html, /data-console-login-dismiss/);
  assert.match(html, /id="consoleLoginPassword"/);
  assert.match(html, /data-console-login-toggle/);
  assert.match(html, /data-console-login-form/);
  assert.match(html, /data-console-login-error/);
  assert.match(html, /aria-labelledby="consoleLoginTitle"/);
  assert.match(css, /\.console-login-modal\s*\{/);
  assert.match(css, /\.console-login-backdrop/);
  assert.match(boot, /import \{ wireConsoleLoginModal \} from '\.\/console-login-modal\.js'/);
  assert.match(boot, /wireConsoleLoginModal\(\)/);
  assert.match(dash, /function isConsoleAuthenticated\(/);
  assert.match(dash, /refreshAuth:\s*\(\) => refreshAfterLogin\(\)/);
  assert.match(dash, /consoleGuestRoadmapHint/);
  assert.match(dash, /punchclock:auth-changed/);
  assert.match(dash, /resolveGuestInitialDashTab/);
  assert.match(dash, /syncGuestLoginLinks/);
  assert.doesNotMatch(dash, /showGuestLoginGate/);
});
