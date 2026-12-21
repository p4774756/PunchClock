import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const M = await loadPublicModule('device-head-badge.js');

test('離線：已離線、無任務標籤、層級 offline', () => {
  assert.equal(M.buildDeviceHeadConnectionText(false), '已離線');
  assert.equal(M.buildDeviceHeadConnectionChipClass(false), 'chip-idle');
  assert.equal(M.buildDeviceHeadTaskLabelText(false, [{ status: 'SCHEDULED' }]), null);
  assert.equal(M.buildDeviceHeadTaskChipClass(false, [{ status: 'CHECKING_IN' }]), null);
  assert.equal(M.buildDeviceHeadCheckInText(false, [{ status: 'SCHEDULED' }]), null);
  assert.equal(M.buildDeviceHeadCheckInChipClass(false, []), null);
  assert.equal(M.buildDeviceHeadScheduleAriaLabel(false, [{ status: 'SCHEDULED' }]), null);
  assert.equal(M.buildDeviceHeadBadgeText(false, 'HTTP', [{ status: 'SCHEDULED' }]), '已離線');
  assert.equal(M.buildDeviceHeadChipClass(false, []), 'chip-idle');
  assert.equal(M.resolveDeviceCardTier(false, [{ status: 'CHECKING_IN' }]), 'offline');
  assert.equal(M.buildDeviceCardTierClass(false, []), 'device-tier-offline');
});

test('連線任務啟動中：任務執行中標籤與 active 層級', () => {
  const scheduled = [{ name: '每日排程', status: 'SCHEDULED' }];
  assert.equal(M.buildDeviceHeadConnectionText(true), '辦公室上班中');
  assert.equal(M.buildDeviceHeadConnectionChipClass(true), 'chip-online');
  assert.equal(M.buildDeviceHeadTaskLabelText(true, scheduled), '任務執行中');
  assert.equal(M.buildDeviceHeadTaskChipClass(true, scheduled), 'chip-task-active');
  assert.equal(M.buildDeviceHeadScheduleAriaLabel(true, scheduled), '任務執行中');
  assert.equal(M.buildDeviceHeadScheduleDotChipClass(true, scheduled), 'chip-task-active');
  assert.equal(M.resolveDeviceCardTier(true, scheduled), 'active');
  assert.equal(M.buildDeviceCardTierClass(true, scheduled), 'device-tier-active');

  const checking = [{ status: 'CHECKING_IN' }];
  assert.equal(M.buildDeviceHeadTaskLabelText(true, checking), '任務執行中');
  assert.equal(M.buildDeviceHeadTaskChipClass(true, checking), 'chip-task-active');

  const both = [{ status: 'SCHEDULED' }, { status: 'CHECKING_IN' }];
  assert.equal(M.buildDeviceHeadTaskLabelText(true, both), '任務執行中');
  assert.doesNotMatch(String(M.buildDeviceHeadTaskLabelText(true, both)), /打卡/);
});

test('在線未啟動：未啟動標籤與 idle 層級', () => {
  assert.equal(M.buildDeviceHeadTaskLabelText(true, []), '未啟動');
  assert.equal(M.buildDeviceHeadTaskChipClass(true, []), 'chip-task-idle');
  assert.equal(M.buildDeviceHeadScheduleAriaLabel(true, []), '未啟動');
  assert.equal(M.buildDeviceHeadScheduleDotChipClass(true, []), 'chip-task-idle');
  assert.equal(M.buildDeviceHeadCheckInText(true, []), null);
  assert.equal(M.buildDeviceHeadScheduleAriaLabel(true, [{ status: 'SUCCESS' }]), '未啟動');
  assert.equal(M.buildDeviceHeadScheduleAriaLabel(true, [{ status: 'PENDING' }]), '未啟動');
  assert.equal(M.resolveDeviceCardTier(true, []), 'idle');
  assert.equal(M.buildDeviceCardTierClass(true, [{ status: 'SUCCESS' }]), 'device-tier-idle');
});
test('裝置列連線狀態只顯示燈號圓點，完整狀態文字保留在 title／aria-label', async () => {
  const { readFile } = await import('node:fs/promises');
  const dash = await readFile(new URL('../../main/resources/public/js/dashboard.js', import.meta.url), 'utf8');
  const css = await readFile(new URL('../../main/resources/public/css/bbs-console.css', import.meta.url), 'utf8');
  // 初始渲染：圓點晶片帶 role=img、title、aria-label，內文不再串接狀態文字
  assert.match(dash, /chip chip-conn-dot ' \+\s*connClass/);
  assert.match(dash, /'" aria-label="' \+\s*escapeHtml\(connText\)/);
  assert.doesNotMatch(dash, /liveDot \+ connText/);
  // 即時更新：同步 title／aria-label
  assert.match(dash, /connChip\.setAttribute\('aria-label', connText\)/);
  assert.match(dash, /connChip\.setAttribute\('title', connText\)/);
  // 樣式：拿掉 [ ] 括號、在線亮綠、離線灰、反白時變黑
  assert.match(css, /\.chip-conn-dot::before,[\s\S]*?content: none;/);
  assert.match(css, /\.chip-conn-dot\.chip-online \.dot \{\s*background: #33ff33;/);
  assert.match(css, /\.chip-conn-dot\.chip-idle \.dot \{/);
  assert.match(css, /device-head:hover \.chip-conn-dot \.dot/);
});

test('「待辦」筆數只算等待中與執行中，已取消／成功／失敗／待命中不算', async () => {
  assert.equal(typeof M.countPendingTasks, 'function');
  // 使用者回報情境：一筆已取消、一筆等待中 → 待辦 1 筆
  assert.equal(M.countPendingTasks([{ status: 'CANCELLED' }, { status: 'SCHEDULED' }]), 1);
  assert.equal(M.countPendingTasks([{ status: 'SCHEDULED' }, { status: 'CHECKING_IN' }]), 2);
  assert.equal(M.countPendingTasks([{ status: 'CANCELLED' }, { status: 'SUCCESS' }, { status: 'FAILED' }]), 0);
  assert.equal(M.countPendingTasks([{ status: 'PENDING' }]), 0);
  assert.equal(M.countPendingTasks([]), 0);
  assert.equal(M.countPendingTasks(null), 0);
  assert.equal(M.countPendingTasks([null, { status: 'SCHEDULED' }]), 1);

  const { readFile } = await import('node:fs/promises');
  const dash = await readFile(new URL('../../main/resources/public/js/dashboard.js', import.meta.url), 'utf8');
  assert.match(dash, /import \{ countPendingTasks \} from '\.\/device-head-badge\.js'/);
  assert.equal((dash.match(/data-role="task-count"/g) || []).length, 2, '初始繪製與局部更新各一處');
  assert.doesNotMatch(dash, /tasks\.length \+ ' 筆/);
  assert.equal((dash.match(/countPendingTasks\(tasks\) \+ ' 筆/g) || []).length, 2);
});
