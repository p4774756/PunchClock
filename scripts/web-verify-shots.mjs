#!/usr/bin/env node
/**
 * 網頁畫面驗收截圖工具（只用 Node 內建模組＋系統 Chrome／Chromium，不需要 npm 套件）。
 *
 * 透過 Chrome DevTools Protocol 啟動無頭 Chrome，等頁面載入、字型與 JS 穩定後截圖；
 * 一次可以跑多個頁面 × 多種視窗尺寸（預設桌機 1280x800、手機 390x844），
 * 也可以另外拍滑鼠移過（--hover）或鍵盤焦點（--focus）某個元素的狀態，方便檢查反白／選中列的對比。
 *
 * 用法：
 *   node scripts/web-verify-shots.mjs
 *   node scripts/web-verify-shots.mjs --url http://localhost:8080 --pages /,/meridian --out /tmp/shots
 *   node scripts/web-verify-shots.mjs --pages / --hover '.device-row' --full-page
 *
 * 詳細選項見 --help。
 */
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readdirSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { homedir, tmpdir, platform } from 'node:os';
import { delimiter, join } from 'node:path';
import { pathToFileURL } from 'node:url';

export const DEFAULTS = {
  url: 'https://ping-pong-server-jbot.onrender.com',
  pages: '/,/meridian',
  out: '/tmp/web-verify-shots',
  viewports: 'desktop:1280x800,mobile:390x844',
  wait: 800,
};

export const HELP = [
  '網頁畫面驗收截圖工具（無頭 Chrome，透過 DevTools Protocol）',
  '',
  '用法：',
  '  node scripts/web-verify-shots.mjs [選項]',
  '',
  '選項：',
  '  --url <網址>          網站基底網址（預設 ' + DEFAULTS.url + '）',
  '  --pages <清單>        要截圖的頁面，逗號分隔（預設 ' + DEFAULTS.pages + '）；也可以直接寫完整網址',
  '  --out <資料夾>        截圖輸出資料夾（預設 ' + DEFAULTS.out + '）',
  '  --viewports <清單>    視窗尺寸，逗號分隔，格式 名稱:寬x高（預設 ' + DEFAULTS.viewports + '）',
  '  --hover <選擇器>      另外拍一張滑鼠移到第一個符合元素上的截圖（檢查 hover／反白對比）',
  '  --focus <選擇器>      另外拍一張鍵盤焦點在符合元素上的截圖',
  '  --click <選擇器>      截圖前先點一下第一個符合的元素（例如展開選單、切換分頁）',
  '  --wait <毫秒>         頁面載入後再等幾毫秒讓字型／JS 穩定（預設 ' + DEFAULTS.wait + '）',
  '  --full-page           截整頁（不只視窗看得到的部分）',
  '  --timeout <毫秒>      單頁載入逾時（預設 60000）',
  '  --chrome <路徑>       指定 Chrome／Chromium 執行檔（也可用環境變數 CHROME_BIN）',
  '  -h, --help            顯示這段說明',
  '',
  '輸出檔名：<頁面>-<尺寸>[-hover|-focus].png，例如 home-desktop.png、meridian-mobile-hover.png。',
  '',
].join('\n');

/** 解析命令列參數；錯誤時丟出 Error。 */
export function parseArgs(argv) {
  const opts = {
    ...DEFAULTS,
    hover: null,
    focus: null,
    click: null,
    fullPage: false,
    timeout: 60000,
    chrome: process.env.CHROME_BIN || null,
    help: false,
  };
  const takesValue = {
    '--url': 'url', '--pages': 'pages', '--out': 'out', '--viewports': 'viewports',
    '--hover': 'hover', '--focus': 'focus', '--click': 'click', '--wait': 'wait',
    '--timeout': 'timeout', '--chrome': 'chrome',
  };
  for (let i = 0; i < argv.length; i++) {
    let arg = argv[i];
    if (arg === '-h' || arg === '--help') { opts.help = true; continue; }
    if (arg === '--full-page') { opts.fullPage = true; continue; }
    let value;
    const eq = arg.indexOf('=');
    if (arg.startsWith('--') && eq > 0) { value = arg.slice(eq + 1); arg = arg.slice(0, eq); }
    const key = takesValue[arg];
    if (!key) throw new Error('不認得的選項：' + argv[i]);
    if (value === undefined) {
      value = argv[++i];
      if (value === undefined) throw new Error(arg + ' 需要一個值');
    }
    opts[key] = value;
  }
  for (const k of ['wait', 'timeout']) {
    const n = Number(opts[k]);
    if (!Number.isFinite(n) || n < 0 || !Number.isInteger(n)) throw new Error('--' + k + ' 必須是不小於 0 的整數毫秒');
    opts[k] = n;
  }
  opts.pageList = String(opts.pages).split(',').map((s) => s.trim()).filter(Boolean);
  if (!opts.pageList.length) throw new Error('--pages 至少要有一個頁面');
  opts.viewportList = parseViewports(opts.viewports);
  try { new URL(opts.url); } catch { throw new Error('--url 不是合法網址：' + opts.url); }
  return opts;
}

/** 解析 "desktop:1280x800,mobile:390x844"；沒寫名稱時用「寬x高」當名稱。 */
export function parseViewports(spec) {
  const list = [];
  for (const raw of String(spec).split(',').map((s) => s.trim()).filter(Boolean)) {
    const m = /^(?:([A-Za-z0-9_-]+):)?(\d+)x(\d+)$/.exec(raw);
    if (!m) throw new Error('視窗尺寸格式錯誤：' + raw + '（應為 名稱:寬x高，例如 mobile:390x844）');
    const width = Number(m[2]);
    const height = Number(m[3]);
    if (width < 1 || height < 1) throw new Error('視窗尺寸必須大於 0：' + raw);
    const name = m[1] || (width + 'x' + height);
    if (list.some((v) => v.name === name)) throw new Error('視窗尺寸名稱重複：' + name);
    list.push({ name, width, height, mobile: width <= 600 });
  }
  if (!list.length) throw new Error('--viewports 至少要有一個尺寸');
  return list;
}

/** 把頁面路徑轉成檔名片段：'/' -> home、'/meridian' -> meridian、'/a/b?x=1' -> a-b-x-1。 */
export function pageSlug(page) {
  let p = String(page);
  if (/^https?:\/\//i.test(p)) {
    const u = new URL(p);
    p = u.pathname + u.search;
  }
  p = p.replace(/^\/+/, '').replace(/[?#]/g, '-').replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^-+|-+$/g, '');
  return p || 'home';
}

/** 組出頁面完整網址。 */
export function pageUrl(base, page) {
  if (/^https?:\/\//i.test(page)) return page;
  return new URL(page, base.endsWith('/') ? base : base + '/').href;
}

/** 輸出檔名。 */
export function shotName(page, viewportName, state = '') {
  return pageSlug(page) + '-' + viewportName + (state ? '-' + state : '') + '.png';
}

function which(cmd) {
  for (const dir of (process.env.PATH || '').split(delimiter)) {
    if (!dir) continue;
    const p = join(dir, cmd);
    try { if (statSync(p).isFile()) return p; } catch { /* 不存在 */ }
  }
  return null;
}

/** 找 Playwright 下載的 Chromium（Linux 或 macOS）。 */
function playwrightChromium() {
  const roots = [process.env.PLAYWRIGHT_BROWSERS_PATH, join(homedir(), '.cache', 'ms-playwright'),
    join(homedir(), 'Library', 'Caches', 'ms-playwright')].filter(Boolean);
  for (const root of roots) {
    if (!existsSync(root)) continue;
    let dirs;
    try { dirs = readdirSync(root); } catch { continue; }
    for (const d of dirs.filter((x) => /^chromium/.test(x)).sort().reverse()) {
      for (const rel of ['chrome-linux64/chrome', 'chrome-linux/chrome',
        'chrome-headless-shell-linux64/chrome-headless-shell',
        'chrome-mac/Chromium.app/Contents/MacOS/Chromium', 'chrome-mac-arm64/Chromium.app/Contents/MacOS/Chromium',
        'chrome-mac/headless_shell', 'chrome-mac-arm64/headless_shell']) {
        const p = join(root, d, rel);
        if (existsSync(p)) return p;
      }
    }
  }
  return null;
}

/** 自動尋找 Chrome／Chromium；找不到回傳 null。 */
export function findChrome(explicit) {
  if (explicit) {
    if (!existsSync(explicit)) throw new Error('找不到指定的 Chrome：' + explicit);
    return explicit;
  }
  if (platform() === 'darwin') {
    for (const p of ['/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
      join(homedir(), 'Applications/Google Chrome.app/Contents/MacOS/Google Chrome'),
      '/Applications/Chromium.app/Contents/MacOS/Chromium']) {
      if (existsSync(p)) return p;
    }
  }
  for (const cmd of ['google-chrome', 'google-chrome-stable', 'chromium', 'chromium-browser', 'chrome']) {
    const p = which(cmd);
    if (p) return p;
  }
  return playwrightChromium();
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** 極簡 CDP 用戶端（Node 22+ 內建 WebSocket）。 */
class Cdp {
  constructor(ws) {
    this.ws = ws;
    this.id = 0;
    this.pending = new Map();
    this.listeners = [];
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString());
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject } = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        if (msg.error) reject(new Error(msg.error.message + (msg.error.data ? '：' + msg.error.data : '')));
        else resolve(msg.result);
      } else if (msg.method) {
        for (const l of this.listeners) l(msg);
      }
    });
  }

  static async connect(url) {
    const ws = new WebSocket(url);
    await new Promise((resolve, reject) => {
      ws.addEventListener('open', resolve, { once: true });
      ws.addEventListener('error', () => reject(new Error('無法連上 Chrome DevTools')), { once: true });
    });
    return new Cdp(ws);
  }

  send(method, params = {}, sessionId) {
    const id = ++this.id;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }));
    });
  }

  once(method, sessionId, timeoutMs) {
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.listeners = this.listeners.filter((x) => x !== l);
        reject(new Error('等待 ' + method + ' 逾時'));
      }, timeoutMs);
      const l = (msg) => {
        if (msg.method === method && (!sessionId || msg.sessionId === sessionId)) {
          clearTimeout(timer);
          this.listeners = this.listeners.filter((x) => x !== l);
          resolve(msg.params);
        }
      };
      this.listeners.push(l);
    });
  }

  close() { try { this.ws.close(); } catch { /* 已關閉 */ } }
}

async function launchChrome(bin) {
  const profile = mkdtempSync(join(tmpdir(), 'web-verify-chrome-'));
  const args = ['--headless=new', '--remote-debugging-port=0', '--user-data-dir=' + profile, '--no-first-run',
    '--no-default-browser-check', '--disable-gpu', '--disable-extensions', '--hide-scrollbars',
    '--force-device-scale-factor=1', 'about:blank'];
  if (typeof process.getuid === 'function' && process.getuid() === 0) args.unshift('--no-sandbox');
  const proc = spawn(bin, args, { stdio: ['ignore', 'ignore', 'pipe'] });
  let stderr = '';
  let wsUrl = null;
  proc.stderr.on('data', (d) => {
    stderr += d;
    const m = /DevTools listening on (ws:\/\/\S+)/.exec(stderr);
    if (m) wsUrl = m[1];
  });
  const cleanup = () => {
    try { proc.kill('SIGKILL'); } catch { /* 已結束 */ }
    try { rmSync(profile, { recursive: true, force: true }); } catch { /* 略過 */ }
  };
  const deadline = Date.now() + 30000;
  while (!wsUrl && Date.now() < deadline) {
    if (proc.exitCode !== null) {
      cleanup();
      throw new Error('Chrome 啟動失敗（結束碼 ' + proc.exitCode + '）：\n' + stderr.slice(-2000));
    }
    await sleep(50);
  }
  if (!wsUrl) { cleanup(); throw new Error('等待 Chrome DevTools 啟動逾時'); }
  return { wsUrl, cleanup };
}

async function evaluate(cdp, sessionId, expression) {
  const r = await cdp.send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true }, sessionId);
  if (r.exceptionDetails) throw new Error('頁面執行錯誤：' + r.exceptionDetails.text);
  return r.result.value;
}

/** 找出元素中心點（先捲到畫面內）；找不到回傳 null。 */
async function elementCenter(cdp, sessionId, selector) {
  return evaluate(cdp, sessionId, '(() => {'
    + 'const el = document.querySelector(' + JSON.stringify(selector) + ');'
    + 'if (!el) return null;'
    + "el.scrollIntoView({ block: 'center', inline: 'nearest' });"
    + 'const r = el.getBoundingClientRect();'
    + 'if (!r.width || !r.height) return null;'
    + 'return { x: Math.round(r.left + r.width / 2), y: Math.round(r.top + r.height / 2) };'
    + '})()');
}

async function capture(cdp, sessionId, file, fullPage) {
  const params = { format: 'png' };
  if (fullPage) {
    const m = await cdp.send('Page.getLayoutMetrics', {}, sessionId);
    const size = m.cssContentSize || m.contentSize;
    params.captureBeyondViewport = true;
    params.clip = { x: 0, y: 0, width: Math.ceil(size.width), height: Math.ceil(size.height), scale: 1 };
  }
  const { data } = await cdp.send('Page.captureScreenshot', params, sessionId);
  writeFileSync(file, Buffer.from(data, 'base64'));
}

async function shootPage(cdp, opts, page, vp, results) {
  const { targetId } = await cdp.send('Target.createTarget', { url: 'about:blank' });
  const { sessionId } = await cdp.send('Target.attachToTarget', { targetId, flatten: true });
  const warnings = [];
  try {
    await cdp.send('Page.enable', {}, sessionId);
    await cdp.send('Runtime.enable', {}, sessionId);
    await cdp.send('Emulation.setDeviceMetricsOverride', {
      width: vp.width, height: vp.height, deviceScaleFactor: 1, mobile: vp.mobile,
    }, sessionId);
    if (vp.mobile) await cdp.send('Emulation.setTouchEmulationEnabled', { enabled: true }, sessionId);
    const loaded = cdp.once('Page.loadEventFired', sessionId, opts.timeout).catch(() => null);
    const url = pageUrl(opts.url, page);
    const nav = await cdp.send('Page.navigate', { url }, sessionId);
    if (nav.errorText) throw new Error('無法開啟 ' + url + '：' + nav.errorText);
    await loaded;
    // 等字型載入完成（最多 10 秒），再多等 --wait 讓 JS 渲染穩定。
    await Promise.race([
      evaluate(cdp, sessionId, 'document.fonts ? document.fonts.ready.then(() => true) : true').catch(() => null),
      sleep(10000),
    ]);
    await sleep(opts.wait);

    if (opts.click) {
      const c = await elementCenter(cdp, sessionId, opts.click);
      if (!c) warnings.push('找不到可點的 ' + opts.click);
      else {
        for (const type of ['mousePressed', 'mouseReleased']) {
          await cdp.send('Input.dispatchMouseEvent', { type, x: c.x, y: c.y, button: 'left', clickCount: 1 }, sessionId);
        }
        await sleep(Math.max(300, Math.min(opts.wait, 1500)));
      }
    }

    const save = async (state) => {
      const file = join(opts.out, shotName(page, vp.name, state));
      await capture(cdp, sessionId, file, opts.fullPage);
      results.push({ file });
    };
    await save('');

    if (opts.hover) {
      await cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: 0, y: 0 }, sessionId);
      const c = await elementCenter(cdp, sessionId, opts.hover);
      if (!c) warnings.push('找不到可 hover 的 ' + opts.hover);
      else {
        await cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: c.x, y: c.y }, sessionId);
        await sleep(300);
        await save('hover');
      }
      await cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: 0, y: 0 }, sessionId);
    }

    if (opts.focus) {
      const ok = await evaluate(cdp, sessionId, '(() => {'
        + 'const el = document.querySelector(' + JSON.stringify(opts.focus) + ');'
        + 'if (!el) return false;'
        + 'if (document.activeElement && document.activeElement.blur) document.activeElement.blur();'
        + "el.scrollIntoView({ block: 'center', inline: 'nearest' });"
        + 'el.focus({ preventScroll: true });'
        + 'return document.activeElement === el || el.contains(document.activeElement);'
        + '})()');
      if (!ok) warnings.push('找不到可取得焦點的 ' + opts.focus);
      else { await sleep(200); await save('focus'); }
    }
  } finally {
    await cdp.send('Target.closeTarget', { targetId }).catch(() => {});
  }
  return warnings;
}

export async function run(opts) {
  const bin = findChrome(opts.chrome);
  if (!bin) throw new Error('找不到 Chrome／Chromium，請用 --chrome <路徑> 或 CHROME_BIN 指定');
  if (typeof WebSocket === 'undefined') throw new Error('需要 Node 22 以上（內建 WebSocket）');
  mkdirSync(opts.out, { recursive: true });
  const chrome = await launchChrome(bin);
  const results = [];
  let failures = 0;
  let cdp;
  try {
    cdp = await Cdp.connect(chrome.wsUrl);
    for (const page of opts.pageList) {
      for (const vp of opts.viewportList) {
        const before = results.length;
        try {
          const warnings = await shootPage(cdp, opts, page, vp, results);
          for (const r of results.slice(before)) console.log('已存 ' + r.file);
          for (const w of warnings) console.warn('  注意：' + w);
        } catch (e) {
          failures++;
          console.error('失敗 ' + page + '（' + vp.name + '）：' + e.message);
        }
      }
    }
  } finally {
    if (cdp) cdp.close();
    chrome.cleanup();
  }
  return { results, failures };
}

async function main() {
  let opts;
  try {
    opts = parseArgs(process.argv.slice(2));
  } catch (e) {
    console.error('錯誤：' + e.message + '\n');
    console.error(HELP);
    process.exit(2);
  }
  if (opts.help) { process.stdout.write(HELP); return; }
  try {
    const { results, failures } = await run(opts);
    console.log('完成：' + results.length + ' 張截圖，輸出在 ' + opts.out + (failures ? '，' + failures + ' 組失敗' : ''));
    if (failures || !results.length) process.exitCode = 1;
  } catch (e) {
    console.error('錯誤：' + e.message);
    process.exitCode = 1;
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main();
}
