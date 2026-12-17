import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const mod = await loadPublicModule('device-log-format.js');

test('#1925 新格式：開頭的新狀態上色，其餘跳脫', () => {
  const html = mod.formatDeviceLogLineHtml('[下午6:20:19] 【成功】任務【發射!】（原：等待中）｜單次已完成');
  assert.equal(html,
    '[下午6:20:19] <span class="log-status log-status-success">【成功】</span>任務【發射!】（原：等待中）｜單次已完成');
});

test('#1925 舊格式（部署前留下的）轉成新格式，空的原因整個拿掉', () => {
  assert.equal(mod.formatDeviceLogLine('[下午6:12:30] 任務【發射!】 已取消 → 等待中  原因：'),
    '[下午6:12:30] 【等待中】任務【發射!】（原：已取消）');
  assert.equal(mod.formatDeviceLogLine('[下午6:12:30] 任務【發射!】已取消 → 等待中；原因：'),
    '[下午6:12:30] 【等待中】任務【發射!】（原：已取消）');
  assert.equal(mod.formatDeviceLogLine('[下午6:20:19] 任務【發射!】 等待中 → 成功；原因：單次已完成 | [成功] 執行成功!'),
    '[下午6:20:19] 【成功】任務【發射!】（原：等待中）｜單次已完成 | [成功] 執行成功!');
  assert.equal(mod.formatDeviceLogLine('[1] 任務【a】回報執行結果：失敗；原因：逾時'), '[1] 【失敗】任務【a】回報執行結果｜逾時');
  assert.equal(mod.formatDeviceLogLine('[1] 任務【a】上報狀態：等待中（08:00）'), '[1] 【等待中】任務【a】上報狀態（08:00）');
});

test('#1925 每種狀態各自的顏色 class，非任務狀態不上色', () => {
  const cases = { '成功': 'success', '失敗': 'failed', '等待中': 'scheduled', '執行中': 'running', '已取消': 'cancelled', '待命中': 'pending' };
  for (const [label, cls] of Object.entries(cases)) {
    const html = mod.formatDeviceLogLineHtml('[t] 【' + label + '】任務【x】（原：等待中）');
    assert.ok(html.includes('log-status-' + cls), label);
  }
  assert.equal(mod.formatDeviceLogLineHtml('[t] 【發射】不是狀態'), '[t] 【發射】不是狀態');
  assert.equal(mod.formatDeviceLogLineHtml('[t] 同事【amy】傳來訊息'), '[t] 同事【amy】傳來訊息');
});

test('#1925 不會有 XSS：任務名稱、原因、一般訊息都跳脫', () => {
  const html = mod.formatDeviceLogLineHtml('[t] 【成功】任務【<img src=x onerror=alert(1)>】（原：等待中）｜<script>x</script>');
  assert.ok(!html.includes('<img'));
  assert.ok(!html.includes('<script>'));
  assert.ok(html.includes('&lt;img src=x onerror=alert(1)&gt;'));
  const legacy = mod.formatDeviceLogLineHtml('[t] 任務【"a"&b】 等待中 → 成功；原因：<b>x</b>');
  assert.ok(legacy.includes('&quot;a&quot;&amp;b'));
  assert.ok(legacy.includes('&lt;b&gt;x&lt;/b&gt;'));
  assert.ok(legacy.startsWith('[t] <span class="log-status log-status-success">'));
  assert.equal(mod.formatDeviceLogLineHtml('<b>hi</b>'), '&lt;b&gt;hi&lt;/b&gt;');
});

test('#1925 多行以 <br> 串起', () => {
  assert.equal(mod.formatDeviceLogHtml(['a', '<b>']), 'a<br>&lt;b&gt;');
  assert.equal(mod.formatDeviceLogHtml(null), '');
});
