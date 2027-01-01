import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

const YT = {
  yijinjing: { id: '3AGco6h3FtM', title: '易筋經' },
  mawangdui: { id: 'jNQk0_BjdiM', title: '馬王堆導引術' },
};

// ── 極簡 DOM：只實作 bindQigongYoutube 用到的 API，讓 node:test 不必依賴瀏覽器 ──
class El {
  constructor(tag, attrs = {}) {
    this.tagName = tag.toUpperCase();
    this.attrs = { ...attrs };
    this.children = [];
    this.parent = null;
    this.hidden = 'hidden' in attrs;
    this.listeners = {};
    this._text = '';
  }
  get firstChild() { return this.children[0] || null; }
  appendChild(c) { c.parent = this; this.children.push(c); return c; }
  removeChild(c) { this.children = this.children.filter((x) => x !== c); c.parent = null; return c; }
  setAttribute(k, v) { this.attrs[k] = String(v); if (k === 'hidden') this.hidden = true; }
  getAttribute(k) { return k in this.attrs ? this.attrs[k] : null; }
  set textContent(v) { this._text = String(v); this.children = []; }
  get textContent() { return this._text + this.children.map((c) => c.textContent).join(''); }
  set href(v) { this.attrs.href = v; }
  get href() { return this.attrs.href; }
  addEventListener(t, fn) { (this.listeners[t] ||= []).push(fn); }
  click() { for (const fn of this.listeners.click || []) fn({ target: this }); }
  descendants() { return this.children.flatMap((c) => [c, ...c.descendants()]); }
  closest(sel) {
    let n = this;
    while (n) { if (matches(n, sel)) return n; n = n.parent; }
    return null;
  }
  querySelector(sel) { return this.descendants().find((n) => matches(n, sel)) || null; }
  querySelectorAll(sel) { return this.descendants().filter((n) => matches(n, sel)); }
}
class TextNode { constructor(t) { this.text = t; this.children = []; } get textContent() { return this.text; } descendants() { return []; } }

function matches(n, sel) {
  if (!(n instanceof El)) return false;
  const m = /^([a-z]+)?(?:\[([a-z0-9-]+)(?:="([^"]*)")?\])?$/i.exec(sel);
  if (!m) throw new Error('測試用選擇器不支援：' + sel);
  if (m[1] && n.tagName !== m[1].toUpperCase()) return false;
  if (m[2]) {
    if (!(m[2] in n.attrs)) return false;
    if (m[3] !== undefined && n.attrs[m[2]] !== m[3]) return false;
  }
  return true;
}

function makeDoc() {
  const doc = new El('#document');
  doc.createElement = (t) => new El(t);
  doc.createTextNode = (t) => new TextNode(t);
  for (const [set, v] of Object.entries(YT)) {
    const block = new El('div', { 'data-qg-yt-block': set });
    const bar = new El('div');
    bar.appendChild(new El('button', { 'data-qg-yt': set, 'data-qg-yt-video': v.id, 'aria-expanded': 'false' }));
    bar.children[0].textContent = '▶ YouTube 示範影片（完整版）';
    bar.appendChild(new El('a', { 'data-qg-yt-ext': set, href: v.url || 'https://youtu.be/' + v.id, hidden: '' }));
    block.appendChild(bar);
    block.appendChild(new El('div', { 'data-qg-yt-slot': set, hidden: '' }));
    doc.appendChild(block);
  }
  return doc;
}

const btn = (doc, set) => doc.querySelector('button[data-qg-yt="' + set + '"]');
const slot = (doc, set) => doc.querySelector('[data-qg-yt-slot="' + set + '"]');
const ext = (doc, set) => doc.querySelector('[data-qg-yt-ext="' + set + '"]');
const iframes = (doc) => doc.querySelectorAll('iframe');

async function setup(online = true) {
  const mod = await loadPublicModule('meridian-pwa.js');
  const doc = makeDoc();
  const win = { navigator: { onLine: online } };
  const ctl = mod.bindQigongYoutube(doc, win);
  return { mod, doc, win, ctl };
}

test('養生功法：示範影片改為按鈕，初始沒有 iframe，展開後才在原地載入', () => {
  const html = read('meridian.html');
  assert.doesNotMatch(html, /<iframe/i, '初始 HTML 不應有 iframe');
  for (const [set, v] of Object.entries(YT)) {
    const re = new RegExp('<button type="button" class="[^"]*mer-qg-yt" data-qg-yt="' + set + '" data-qg-yt-video="' + v.id + '" aria-expanded="false" aria-controls="qg-yt-slot-' + set + '">▶ YouTube 示範影片（完整版）</button>'
      + '<a class="mer-qg-yt-ext" href="' + (v.url || 'https://youtu.be/' + v.id).replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '" target="_blank" rel="noopener noreferrer" data-qg-yt-ext="' + set + '"[^>]* hidden>在 YouTube 開啟 ↗</a>');
    assert.match(html, re, set);
    assert.ok(html.includes('id="qg-yt-slot-' + set + '" data-qg-yt-slot="' + set + '" hidden'), set + ' 播放器位置初始隱藏');
  }
  assert.equal((html.match(/<button type="button" class="[^"]*mer-qg-yt"/g) || []).length, 2);
  assert.doesNotMatch(html, /<a class="[^"]*mer-qg-yt"/, '示範影片不再是直接跳出的連結');
  const links = [...html.matchAll(/href="(https:\/\/(?:youtu\.be|(?:www\.)?youtube\.com)\/[^"]*)"/g)].map((m) => m[1]);
  assert.deepEqual(links.sort(), Object.values(YT).map((v) => v.url || 'https://youtu.be/' + v.id).sort());
  const css = read('css/meridian-pwa.css');
  assert.match(css, /\.mer-qg-yt-frame \{[^}]*aspect-ratio: 16 \/ 9/);
  assert.match(css, /button\.mer-qg-yt/);
  assert.match(read('js/meridian-pwa.js'), /if \(qgYt\) qgYt\.collapseAll\(\);/);
  assert.match(read('meridian-sw.js'), /meridian-v100-/);
  assert.match(read('meridian-sw.js'), /MODEL_CACHE = 'meridian-model-v19'/);
  assert.doesNotMatch(html, /打卡/);
});

test('內嵌播放：點按鈕才建立 youtube-nocookie iframe，帶 strict-origin-when-cross-origin', async () => {
  const { doc } = await setup();
  assert.equal(iframes(doc).length, 0, '初始沒有 iframe');
  btn(doc, 'yijinjing').click();
  const list = iframes(doc);
  assert.equal(list.length, 1);
  const f = list[0];
  assert.equal(f.getAttribute('src'), 'https://www.youtube-nocookie.com/embed/3AGco6h3FtM?rel=0&playsinline=1');
  assert.equal(f.getAttribute('referrerpolicy'), 'strict-origin-when-cross-origin');
  assert.equal(f.getAttribute('allow'), 'accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share');
  assert.equal(f.getAttribute('allowfullscreen'), '');
  assert.equal(f.getAttribute('loading'), 'lazy');
  assert.match(f.getAttribute('title'), /易筋經/);
  assert.equal(f.closest('[data-qg-yt-slot]').getAttribute('data-qg-yt-slot'), 'yijinjing', '播放器在該套功法的按鈕下方');
  assert.equal(slot(doc, 'yijinjing').hidden, false);
  assert.equal(btn(doc, 'yijinjing').getAttribute('aria-expanded'), 'true');
  assert.equal(btn(doc, 'yijinjing').textContent, '▼ 收合示範影片');
  assert.equal(ext(doc, 'yijinjing').hidden, false, '展開後顯示「在 YouTube 開啟」');
});

test('內嵌播放：再點一次收合，iframe 從 DOM 移除並恢復按鈕文字', async () => {
  const { doc } = await setup();
  btn(doc, 'yijinjing').click();
  assert.equal(iframes(doc).length, 1);
  assert.match(iframes(doc)[0].getAttribute('src'), /embed\/3AGco6h3FtM\?/);
  btn(doc, 'yijinjing').click();
  assert.equal(iframes(doc).length, 0);
  assert.equal(slot(doc, 'yijinjing').hidden, true);
  assert.equal(btn(doc, 'yijinjing').getAttribute('aria-expanded'), 'false');
  assert.equal(btn(doc, 'yijinjing').textContent, '▶ YouTube 示範影片（完整版）');
  assert.equal(ext(doc, 'yijinjing').hidden, true);
});

test('內嵌播放：同時只開一支，展開馬王堆導引術會收合易筋經', async () => {
  const { doc, ctl } = await setup();
  btn(doc, 'yijinjing').click();
  btn(doc, 'mawangdui').click();
  assert.equal(iframes(doc).length, 1);
  assert.match(iframes(doc)[0].getAttribute('src'), /embed\/jNQk0_BjdiM\?/);
  assert.equal(btn(doc, 'yijinjing').getAttribute('aria-expanded'), 'false');
  assert.equal(slot(doc, 'yijinjing').firstChild, null);
  btn(doc, 'yijinjing').click();
  assert.equal(iframes(doc).length, 1);
  assert.match(iframes(doc)[0].getAttribute('src'), /embed\/3AGco6h3FtM\?/);
  assert.equal(btn(doc, 'mawangdui').getAttribute('aria-expanded'), 'false');
  assert.equal(ctl.openSet(), 'yijinjing');
});

test('內嵌播放：離開養生功法分頁時收合並移除 iframe', async () => {
  const { doc, ctl } = await setup();
  btn(doc, 'mawangdui').click();
  assert.equal(iframes(doc).length, 1);
  ctl.collapseAll();
  assert.equal(iframes(doc).length, 0);
  assert.equal(btn(doc, 'mawangdui').getAttribute('aria-expanded'), 'false');
  assert.equal(ctl.openSet(), null);
  const js = read('js/meridian-pwa.js');
  const leave = js.slice(js.indexOf('function leaveBaduanjin()'), js.indexOf('function activeQigongScroll()'));
  assert.match(leave, /qgYt\.collapseAll\(\)/, 'leaveBaduanjin 會清掉內嵌影片');
});

test('內嵌播放：離線時不載入 iframe，顯示離線提示與 YouTube 連結', async () => {
  const { doc } = await setup(false);
  btn(doc, 'yijinjing').click();
  assert.equal(iframes(doc).length, 0);
  const s = slot(doc, 'yijinjing');
  assert.equal(s.hidden, false);
  assert.match(s.textContent, /目前離線，連線後即可播放內嵌影片/);
  const a = s.querySelector('a');
  assert.equal(a.getAttribute('href'), 'https://youtu.be/3AGco6h3FtM');
  assert.equal(btn(doc, 'yijinjing').getAttribute('aria-expanded'), 'true');
  btn(doc, 'yijinjing').click();
  assert.equal(s.firstChild, null);
  assert.equal(btn(doc, 'yijinjing').getAttribute('aria-expanded'), 'false');
});







test('內嵌播放：馬王堆導引術點按鈕展開 jNQk0_BjdiM 的 youtube-nocookie 播放器，再點一次收合並移除 iframe', async () => {
  const { mod, doc } = await setup();
  assert.deepEqual(mod.QIGONG_YT_VIDEOS.mawangdui, { id: 'jNQk0_BjdiM', title: '馬王堆導引術完整動作示範影片', url: 'https://youtu.be/jNQk0_BjdiM' });
  assert.equal(iframes(doc).length, 0, '初始沒有 iframe');
  btn(doc, 'mawangdui').click();
  assert.equal(iframes(doc).length, 1);
  const f = iframes(doc)[0];
  assert.equal(f.getAttribute('src'), 'https://www.youtube-nocookie.com/embed/jNQk0_BjdiM?rel=0&playsinline=1');
  assert.equal(f.getAttribute('referrerpolicy'), 'strict-origin-when-cross-origin');
  assert.match(f.getAttribute('title'), /馬王堆導引術/);
  assert.equal(f.closest('[data-qg-yt-slot]').getAttribute('data-qg-yt-slot'), 'mawangdui');
  assert.equal(btn(doc, 'mawangdui').textContent, '▼ 收合示範影片');
  assert.equal(ext(doc, 'mawangdui').hidden, false);
  btn(doc, 'mawangdui').click();
  assert.equal(iframes(doc).length, 0);
  assert.equal(slot(doc, 'mawangdui').hidden, true);
  assert.equal(btn(doc, 'mawangdui').getAttribute('aria-expanded'), 'false');
  assert.equal(btn(doc, 'mawangdui').textContent, '▶ YouTube 示範影片（完整版）');
  assert.equal(ext(doc, 'mawangdui').hidden, true);
});

test('內嵌播放：馬王堆導引術與易筋經互斥，展開馬王堆導引術會收合前一支，反之亦然', async () => {
  const { doc, ctl } = await setup();
  for (const other of ['yijinjing']) {
    btn(doc, other).click();
    btn(doc, 'mawangdui').click();
    assert.equal(iframes(doc).length, 1, other);
    assert.match(iframes(doc)[0].getAttribute('src'), /embed\/jNQk0_BjdiM\?/);
    assert.equal(btn(doc, other).getAttribute('aria-expanded'), 'false', other);
    assert.equal(slot(doc, other).firstChild, null, other);
    assert.equal(ctl.openSet(), 'mawangdui');
    btn(doc, other).click();
    assert.equal(iframes(doc).length, 1, other);
    assert.equal(btn(doc, 'mawangdui').getAttribute('aria-expanded'), 'false', other);
    assert.equal(slot(doc, 'mawangdui').firstChild, null, other);
  }
  ctl.collapseAll();
  assert.equal(iframes(doc).length, 0, '離開分頁時收合');
});

test('內嵌播放：馬王堆導引術離線時不載入 iframe，顯示離線提示與 YouTube 連結', async () => {
  const { doc } = await setup(false);
  btn(doc, 'mawangdui').click();
  assert.equal(iframes(doc).length, 0);
  const s = slot(doc, 'mawangdui');
  assert.equal(s.hidden, false);
  assert.match(s.textContent, /目前離線，連線後即可播放內嵌影片/);
  assert.equal(s.querySelector('a').getAttribute('href'), 'https://youtu.be/jNQk0_BjdiM');
});



