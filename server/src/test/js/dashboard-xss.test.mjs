// 主控台 dashboard.js：裝置 ID／任務 ID 由桌面端回報，不可拼進 inline onclick 或未跳脫的屬性（儲存型 XSS）。
// 用 headless Chrome 載入真正的 /console 頁面，餵入含引號、角括號的惡意 ID，確認不會注入，且按鈕仍以原始 ID 運作。
import assert from 'node:assert/strict';
import test from 'node:test';
import { spawn } from 'node:child_process';
import { mkdtempSync, rmSync, readFileSync, existsSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { dirname, extname, join, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';
import { findChrome } from '../../../../scripts/web-verify-shots.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicDir = join(here, '..', '..', 'main', 'resources', 'public');
const dashSrc = readFileSync(join(publicDir, 'js', 'dashboard.js'), 'utf8');

const EVIL_CLIENT = `foo');alert(1)//`;
const EVIL_CLIENT_2 = `" onclick="alert(1)`;
const EVIL_TASK = `t"><img src=x onerror=alert(1)>`;
const EVIL_TASK_2 = `x');alert(2)//`;

test('dashboard.js 不再把動態值拼進 inline on* 屬性', () => {
  assert.doesNotMatch(dashSrc, /\son[a-z]+\s*=\s*["']/i);
  assert.doesNotMatch(dashSrc, /onclick=/);
  assert.doesNotMatch(dashSrc, /id="log-' \+/);
  assert.match(dashSrc, /data-action="cancel-task" data-client-id="'\s*\+ escapeHtml\(clientId\)/);
  assert.match(dashSrc, /data-log-client="' \+ escapeHtml\(c\.clientId\)/);
});

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

class Cdp {
  constructor(ws) {
    this.ws = ws;
    this.id = 0;
    this.pending = new Map();
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString());
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject } = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        if (msg.error) reject(new Error(msg.error.message));
        else resolve(msg.result);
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
  close() { try { this.ws.close(); } catch { /* ignore */ } }
}

async function launchChrome(bin) {
  const profile = mkdtempSync(join(tmpdir(), 'dash-xss-chrome-'));
  const args = ['--headless=new', '--remote-debugging-port=0', '--user-data-dir=' + profile, '--no-first-run',
    '--no-default-browser-check', '--disable-gpu', '--disable-extensions', 'about:blank'];
  if (typeof process.getuid === 'function' && process.getuid() === 0) args.unshift('--no-sandbox');
  const proc = spawn(bin, args, { stdio: ['ignore', 'ignore', 'pipe'] });
  let stderr = '';
  const wsUrl = await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Chrome 啟動逾時：' + stderr)), 20000);
    proc.stderr.on('data', (d) => {
      stderr += d;
      const m = /DevTools listening on (ws:\/\/\S+)/.exec(stderr);
      if (m) { clearTimeout(timer); resolve(m[1]); }
    });
    proc.on('exit', () => { clearTimeout(timer); reject(new Error('Chrome 結束：' + stderr)); });
  });
  return {
    wsUrl,
    async close() {
      proc.kill('SIGKILL');
      await sleep(200);
      try { rmSync(profile, { recursive: true, force: true }); } catch { /* ignore */ }
    },
  };
}

const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css', '.png': 'image/png', '.svg': 'image/svg+xml' };

function startServer(clients, posts) {
  const server = createServer((req, res) => {
    const url = new URL(req.url, 'http://127.0.0.1');
    const path = url.pathname;
    if (path === '/console' || path === '/console.html') {
      let html = readFileSync(join(publicDir, 'console.html'), 'utf8');
      html = html
        .replace(/\{\{AUTH_JS_BOOL\}\}/g, 'true')
        .replace(/\{\{AUTH_ADMIN_JS_BOOL\}\}/g, 'true')
        .replace(/\{\{AUTH_BODY_CLASS\}\}/g, 'is-authenticated')
        .replace(/\{\{[A-Z_]+\}\}/g, '');
      res.writeHead(200, { 'content-type': MIME['.html'] });
      res.end(html);
      return;
    }
    if (path === '/api/status') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ clients }));
      return;
    }
    if (path.startsWith('/api/')) {
      if (req.method === 'POST' || req.method === 'DELETE') posts.push({ method: req.method, path });
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ success: true }));
      return;
    }
    const file = normalize(join(publicDir, decodeURIComponent(path)));
    if (file.startsWith(publicDir) && existsSync(file) && !file.endsWith('/')) {
      res.writeHead(200, { 'content-type': MIME[extname(file)] || 'application/octet-stream' });
      res.end(readFileSync(file));
      return;
    }
    res.writeHead(404);
    res.end('not found');
  });
  return new Promise((resolve) => server.listen(0, '127.0.0.1', () => resolve(server)));
}

function chromeBin() {
  try { return findChrome(); } catch { return null; }
}

test('惡意 clientId／taskId 不會注入 inline 腳本或屬性，按鈕仍以原始 ID 運作', { timeout: 80000 }, async (t) => {
  const bin = chromeBin();
  if (!bin) {
    t.skip('找不到 Chrome，略過瀏覽器驗證');
    return;
  }
  const clients = [
    {
      clientId: EVIL_CLIENT, status: 'ONLINE', message: 'ok',
      tasks: [
        { id: EVIL_TASK, name: 'a', status: 'SCHEDULED', targetTime: '10:00' },
        { id: 'plain-2', name: 'b', status: 'SCHEDULED', targetTime: '11:00' },
      ],
      eventLog: [],
    },
    {
      clientId: EVIL_CLIENT_2, status: 'ONLINE', message: 'ok',
      tasks: [
        { id: EVIL_TASK_2, name: 'c', status: 'SCHEDULED', targetTime: '10:00' },
        { id: 'plain-4', name: 'd', status: 'SCHEDULED', targetTime: '11:00' },
      ],
      eventLog: [],
    },
  ];
  const posts = [];
  const server = await startServer(clients, posts);
  const port = server.address().port;
  const chrome = await launchChrome(bin);
  let cdp;
  try {
    cdp = await Cdp.connect(chrome.wsUrl);
    const { targetId } = await cdp.send('Target.createTarget', { url: 'about:blank' });
    const { sessionId } = await cdp.send('Target.attachToTarget', { targetId, flatten: true });
    await cdp.send('Page.enable', {}, sessionId);
    await cdp.send('Runtime.enable', {}, sessionId);
    await cdp.send('Page.addScriptToEvaluateOnNewDocument', {
      source: `
        window.__alerts = [];
        window.__confirms = [];
        window.alert = (m) => { window.__alerts.push(String(m)); };
        window.confirm = (m) => { window.__confirms.push(String(m)); return true; };
      `,
    }, sessionId);
    await cdp.send('Page.navigate', { url: `http://127.0.0.1:${port}/console` }, sessionId);

    const evaluate = async (expression) => {
      const r = await cdp.send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true }, sessionId);
      if (r.exceptionDetails) throw new Error('頁面執行錯誤：' + JSON.stringify(r.exceptionDetails.exception || r.exceptionDetails.text));
      return r.result.value;
    };

    let ready = false;
    for (let i = 0; i < 100 && !ready; i++) {
      ready = await evaluate(`document.querySelectorAll('#clientContainer button[data-action="cancel-task"]').length >= 2
        && document.querySelectorAll('#clientContainer button[data-action="cancel-all"]').length >= 2
        && document.querySelectorAll('#clientContainer button[data-action="clear-log"]').length >= 2`);
      if (!ready) await sleep(150);
    }
    assert.ok(ready, '主控台應畫出兩台裝置的取消／全部取消／清空按鈕');

    const audit = await evaluate(`(() => {
      const root = document.getElementById('clientContainer');
      const inline = [];
      for (const el of root.querySelectorAll('*')) {
        for (const a of el.attributes) if (/^on/i.test(a.name)) inline.push(el.tagName + '[' + a.name + ']');
      }
      const buttons = [...root.querySelectorAll('button[data-action]')].map((b) => ({
        action: b.getAttribute('data-action'),
        clientId: b.getAttribute('data-client-id'),
        taskId: b.getAttribute('data-task-id'),
        onclick: b.getAttribute('onclick'),
      }));
      return {
        inline,
        buttons,
        injectedImgs: root.querySelectorAll('img[onerror], img[src="x"]').length,
        logClients: [...root.querySelectorAll('.log-box')].map((b) => b.getAttribute('data-log-client')),
        logIds: [...root.querySelectorAll('.log-box')].map((b) => b.id),
        alerts: window.__alerts,
        exposed: ['remoteCancelTask', 'remoteCancelSchedule', 'clearClientLog'].filter((n) => typeof window[n] === 'function'),
      };
    })()`);

    assert.deepEqual(audit.inline, [], '不應有任何 inline on* 屬性');
    assert.equal(audit.injectedImgs, 0, '惡意 taskId 不應插入元素');
    assert.deepEqual(audit.alerts, []);
    assert.deepEqual(audit.exposed, [], '不再把處理函式掛到 window');
    for (const b of audit.buttons) assert.equal(b.onclick, null);

    const cancelTasks = audit.buttons.filter((b) => b.action === 'cancel-task');
    assert.ok(cancelTasks.some((b) => b.clientId === EVIL_CLIENT && b.taskId === EVIL_TASK), '取消按鈕保留原始 clientId／taskId');
    assert.ok(cancelTasks.some((b) => b.clientId === EVIL_CLIENT_2 && b.taskId === EVIL_TASK_2), '取消按鈕保留原始 clientId／taskId');
    for (const action of ['cancel-all', 'clear-log']) {
      const ids = audit.buttons.filter((b) => b.action === action).map((b) => b.clientId);
      assert.ok(ids.includes(EVIL_CLIENT) && ids.includes(EVIL_CLIENT_2), action + ' 按鈕保留原始 clientId');
    }
    assert.ok(audit.logClients.includes(EVIL_CLIENT) && audit.logClients.includes(EVIL_CLIENT_2), '紀錄框以 data-log-client 對應原始 ID');
    assert.deepEqual(audit.logIds, ['', ''], '紀錄框不再用 id="log-..."');

    // 點「清空」：只清掉該裝置的紀錄框
    const cleared = await evaluate(`(() => {
      const boxes = [...document.querySelectorAll('#clientContainer .log-box')];
      const target = boxes.find((b) => b.getAttribute('data-log-client') === ${JSON.stringify(EVIL_CLIENT_2)});
      const btn = [...document.querySelectorAll('#clientContainer button[data-action="clear-log"]')]
        .find((b) => b.getAttribute('data-client-id') === ${JSON.stringify(EVIL_CLIENT_2)});
      btn.click();
      return target.textContent;
    })()`);
    assert.match(cleared, /紀錄已清空/, '清空按鈕應找到對應的紀錄框');

    // 點「取消」單筆任務
    await evaluate(`[...document.querySelectorAll('#clientContainer button[data-action="cancel-task"]')]
      .find((b) => b.getAttribute('data-client-id') === ${JSON.stringify(EVIL_CLIENT)} && b.getAttribute('data-task-id') === ${JSON.stringify(EVIL_TASK)}).click()`);
    // 點「全部取消」
    await evaluate(`[...document.querySelectorAll('#clientContainer button[data-action="cancel-all"]')]
      .find((b) => b.getAttribute('data-client-id') === ${JSON.stringify(EVIL_CLIENT_2)}).click()`);

    for (let i = 0; i < 40 && posts.length < 2; i++) await sleep(100);
    const decoded = posts.map((p) => p.method + ' ' + decodeURIComponent(p.path));
    assert.ok(decoded.includes('POST /api/clients/' + EVIL_CLIENT + '/cancel-task/' + EVIL_TASK), '取消單筆應帶原始 ID：' + JSON.stringify(decoded));
    assert.ok(decoded.includes('POST /api/clients/' + EVIL_CLIENT_2 + '/cancel-schedule'), '全部取消應帶原始 ID：' + JSON.stringify(decoded));

    const confirms = await evaluate('window.__confirms');
    assert.ok(confirms.some((m) => m.includes(EVIL_CLIENT) && m.includes(EVIL_TASK)), '確認訊息含原始 ID');
    assert.deepEqual(await evaluate('window.__alerts'), []);
  } finally {
    if (cdp) cdp.close();
    await chrome.close();
    server.close();
  }
});
