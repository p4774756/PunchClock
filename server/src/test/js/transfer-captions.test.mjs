import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const M = await loadPublicModule('transfer-captions.js');
const publicDir = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'main', 'resources', 'public');

test('未滿 5 秒不顯示小語', () => {
  const s = M.createCaptionRotation();
  assert.equal(M.nextCaption(s, 0, 0), '');
  assert.equal(M.nextCaption(s, 50, 4999), '');
  assert.notEqual(M.nextCaption(s, 10, 5000), '');
});

test('依進度分前段／中段／後段', () => {
  assert.equal(M.captionStage(null), 'early');
  assert.equal(M.captionStage(0), 'early');
  assert.equal(M.captionStage(39), 'early');
  assert.equal(M.captionStage(40), 'mid');
  assert.equal(M.captionStage(79), 'mid');
  assert.equal(M.captionStage(80), 'late');
  assert.equal(M.captionStage(99), 'late');
  const s = M.createCaptionRotation();
  assert.ok(M.EARLY_CAPTIONS.includes(M.nextCaption(s, 20, 6000)));
  assert.ok(M.MID_CAPTIONS.includes(M.nextCaption(s, 55, 6500)));
  assert.ok(M.LATE_CAPTIONS.includes(M.nextCaption(s, 90, 7000)));
});

test('同一輪播格句子固定；換句不連續重複；滿 30 秒混入彩蛋', () => {
  const s = M.createCaptionRotation();
  const first = M.nextCaption(s, 10, 5000);
  assert.equal(M.nextCaption(s, 12, 8000), first);
  assert.equal(M.nextCaption(s, 15, 13999), first);
  let prev = first;
  const seen = [first];
  const changes = [5000];
  for (let t = 14000; t < 150000; t += 500) {
    const cur = M.nextCaption(s, 20, t);
    if (cur !== prev) {
      changes.push(t);
      prev = cur;
      seen.push(cur);
    }
  }
  for (const line of M.EARLY_CAPTIONS) assert.ok(seen.includes(line), line);
  const before30 = seen.slice(0, changes.findIndex((t) => t >= 30000));
  assert.ok(!before30.some((l) => M.LONG_CAPTIONS.includes(l)), '未滿 30 秒不出現彩蛋');
  assert.ok(seen.some((l) => M.LONG_CAPTIONS.includes(l)), '滿 30 秒後出現彩蛋');
  // 換句間隔約 9 秒（階段切換那次除外，至少不會比 9 秒更頻繁地一直跳）
  for (let i = 1; i < changes.length; i++) assert.ok(changes[i] - changes[i - 1] >= 1000, '換句太頻繁');
});

test('使用核准過的句子（遊戲吐槽風）', () => {
  assert.deepEqual([...M.EARLY_CAPTIONS], [
    '正在詠唱大型傳送術，請勿打斷施法…',
    '小兵已派出，正在把封包扛去前線',
    '偵測到大型 Boss 檔案，先喝瓶藍水再說',
    '提示：盯著進度條並不會讓傳輸速度 +1%'
  ]);
  assert.deepEqual([...M.MID_CAPTIONS], [
    '已抵達中繼存檔點，趁現在可以去倒杯水',
    '進度條沒有卡死，它只是在回耐力',
    '經驗條穩定推進中，剩下那半條理論上差不多久',
    '伺服器正在爆氣連打，請勿拍打螢幕'
  ]);
  assert.deepEqual([...M.LATE_CAPTIONS], [
    'Boss 殘血了！這次真的不會卡 99%',
    '終點傳送門已開啟，手先離開關閉鍵',
    '正在結算戰利品，馬上送達'
  ]);
  assert.deepEqual([...M.LONG_CAPTIONS], [
    '讀條時間快超過一場團戰…要不要先轉轉肩膀伸展一下？',
    '還在跑，至少比以前 56K 撥接下載快一點'
  ]);
});

test('主控台三個上傳區都有進度列與小語元素，平常隱藏', () => {
  const html = readFileSync(join(publicDir, 'console.html'), 'utf8');
  for (const key of ['gallery', 'private-gallery', 'home-photo']) {
    assert.match(html, new RegExp('class="transfer-progress" data-' + key + '-progress-wrap hidden'));
    assert.match(html, new RegExp('class="transfer-caption" data-' + key + '-caption[^>]* hidden'));
  }
});

test('沒有 XMLHttpRequest 時退回 fetch', async () => {
  let called = null;
  const res = await M.postFormWithProgress({}, '/x', 'body', {}, null, async (u, b) => { called = [u, b]; return { ok: true }; });
  assert.deepEqual(called, ['/x', 'body']);
  assert.equal(res.ok, true);
});

test('有 XMLHttpRequest 時用 XHR 上傳並回報進度，帶 CSRF 標頭', async () => {
  const sent = {};
  class FakeXhr {
    constructor() { this.upload = {}; this.status = 201; this.responseText = '{"success":true}'; }
    open(m, u) { sent.method = m; sent.url = u; }
    setRequestHeader(k, v) { (sent.headers ||= {})[k] = v; }
    send(body) {
      sent.body = body;
      this.upload.onprogress({ lengthComputable: true, loaded: 50, total: 100 });
      setTimeout(() => this.onload(), 0);
    }
  }
  const progress = [];
  const res = await M.postFormWithProgress({ XMLHttpRequest: FakeXhr }, '/api/admin/illustrations', 'form',
    { 'X-Csrf-Token': 'abc' }, (l, t) => progress.push([l, t]), async () => { throw new Error('不應退回 fetch'); });
  assert.equal(sent.method, 'POST');
  assert.equal(sent.withCredentials, undefined);
  assert.equal(sent.headers['X-Csrf-Token'], 'abc');
  assert.deepEqual(progress, [[50, 100]]);
  assert.equal(res.ok, true);
  assert.equal(res.status, 201);
  assert.deepEqual(await res.json(), { success: true });
});
