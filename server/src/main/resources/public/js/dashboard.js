/**
 * 裝置主控台儀表板（ES module）。/console 直接載入；首頁面板按下「裝置主控台」後才用動態 import() 載入（#1528）。
 * 依賴先載入的 dash-tab.js（window.PunchclockDashTab）與 device-* 模組，畫面元素需先在文件裡。
 */
import { formatDeviceLogHtml } from './device-log-format.js';
import {
  HIDDEN_TASKS_KEY, isActiveTask, isFinishedTask, taskResult, taskBadgeLabel,
  taskHideKey, taskGroup, readHiddenTasks, writeHiddenTasks
} from './dashboard-tasks.js';
import { visibleDevices, otherAccountDeviceCount, ownerBadgeText } from './device-visibility.js';
import { wireConsoleKeys } from './console-keys.js';
import { buildDeviceRemoveHtml } from './device-remove.js';
import { countPendingTasks } from './device-head-badge.js';
    function punchclockAdminHeaders() {
      var token = window.PUNCHCLOCK_CSRF;
      return token ? { 'X-Csrf-Token': token } : {};
    }

    let ws;
    let clientData = [];
    /** #1926 伺服器給的完整清單（admin 含其他帳號的裝置）；clientData 是套用「顯示全部裝置」後要畫的。 */
    let allClientData = [];
    let showAllDevices = false;
    let clientLogs = {};
    let lastClientState = {};
    let logSkipCount = {};
    let expandedClients = new Set();
    let lastStructureFingerprint = '';
    let lastContentFingerprint = '';
    let lastLogFingerprints = {};
    const pendingTaskCancels = new Set();
    const pendingCancelAllClients = new Set();
    const pendingSince = new Map();
    const PENDING_CANCEL_MAX_MS = 45000;
    function cancelPendingKey(clientId, taskId) {
      return clientId + '|' + taskId;
    }

    function isTaskCancelPending(clientId, taskId) {
      return pendingTaskCancels.has(cancelPendingKey(clientId, taskId))
        || pendingCancelAllClients.has(clientId);
    }

    function markTaskCancelPending(clientId, taskId) {
      const key = cancelPendingKey(clientId, taskId);
      pendingTaskCancels.add(key);
      pendingSince.set(key, Date.now());
    }

    function clearTaskCancelPending(clientId, taskId) {
      const key = cancelPendingKey(clientId, taskId);
      pendingTaskCancels.delete(key);
      pendingSince.delete(key);
    }

    function markCancelAllPending(clientId) {
      pendingCancelAllClients.add(clientId);
      pendingSince.set(clientId + '|*', Date.now());
    }

    function clearCancelAllPending(clientId) {
      pendingCancelAllClients.delete(clientId);
      pendingSince.delete(clientId + '|*');
    }

    function isTerminalTaskStatus(status) {
      return status === 'CANCELLED' || status === 'SUCCESS' || status === 'FAILED';
    }

    function isRemoteCancelMessage(message) {
      const text = String(message || '');
      return text.includes('遠端取消') || text.includes('槽位已停用') || text.includes('取消全部');
    }

    function eventTimeMs(e) {
      if (!e || !e.time) return NaN;
      return Date.parse(e.time);
    }

    /** 僅認可「本次取消請求」之後寫入的狀態轉換，避免舊日誌誤判為已確認 */
    function isTaskCancelAckEvent(e, task, pendingAt) {
      const text = String(e.text || '');
      if (!text.includes('→ 已取消')) return false;
      const label = task.name || task.id || '';
      if (!text.includes(label) && !text.includes(task.id)) return false;
      if (pendingAt == null) return true;
      const eventMs = eventTimeMs(e);
      return !Number.isNaN(eventMs) && eventMs >= pendingAt;
    }

    function syncPendingFromEventLog(c) {
      if (!c) return;
      const events = Array.isArray(c.eventLog) ? c.eventLog : [];
      const tasks = Array.isArray(c.tasks) ? c.tasks : [];
      for (let i = 0; i < tasks.length; i++) {
        const task = tasks[i];
        if (!isTaskCancelPending(c.clientId, task.id)) continue;
        const pendingAt = pendingSince.get(cancelPendingKey(c.clientId, task.id));
        const confirmed = events.some((e) => isTaskCancelAckEvent(e, task, pendingAt));
        if (confirmed) {
          clearTaskCancelPending(c.clientId, task.id);
        }
      }
    }

    function syncCancelPendingFromTasks(clientId, tasks) {
      const now = Date.now();
      for (let i = 0; i < (tasks || []).length; i++) {
        const t = tasks[i];
        const key = cancelPendingKey(clientId, t.id);
        const pendingAt = pendingSince.get(key);
        const timedOut = pendingAt != null && (now - pendingAt) > PENDING_CANCEL_MAX_MS;
        if (isTerminalTaskStatus(t.status) || isRemoteCancelMessage(t.message) || timedOut) {
          clearTaskCancelPending(clientId, t.id);
        }
      }
      const allKey = clientId + '|*';
      const allPendingAt = pendingSince.get(allKey);
      const allTimedOut = allPendingAt != null && (now - allPendingAt) > PENDING_CANCEL_MAX_MS;
      const hasActive = (tasks || []).some((t) => t.status === 'SCHEDULED' || t.status === 'CHECKING_IN');
      if (!hasActive || allTimedOut) {
        clearCancelAllPending(clientId);
      }
    }

    function buildTaskStatusBadgeHtml(status, clientId, taskId, task) {
      if (status === 'SCHEDULED' && isTaskCancelPending(clientId, taskId)) {
        return '<span class="chip chip-pending" title="已送出取消指令，等候桌面端心跳確認">取消中…</span>';
      }
      const label = taskBadgeLabel(task || { status: status });
      if (label) {
        const cls = status === 'CANCELLED' ? 'chip-task-missed' : 'chip-task-standby';
        return '<span class="chip ' + cls + '">' + escapeHtml(label) + '</span>';
      }
      return getStatusBadgeHtml(status);
    }

    let hiddenTasksMemory = new Set();
    let hiddenTasksStorageFailed = false;
    const expandedTaskSections = new Set();

    function hiddenTasks() {
      if (hiddenTasksStorageFailed) return new Set(hiddenTasksMemory);
      let storage;
      try { storage = window.localStorage; } catch (e) { return new Set(hiddenTasksMemory); }
      hiddenTasksMemory = readHiddenTasks(storage, hiddenTasksMemory);
      return new Set(hiddenTasksMemory);
    }

    function setTaskHidden(key, hide) {
      const keys = hiddenTasks();
      keys.delete(key);
      if (hide) keys.add(key);
      hiddenTasksMemory = keys;
      try {
        window.localStorage.setItem(HIDDEN_TASKS_KEY, writeHiddenTasks(keys));
        hiddenTasksStorageFailed = false;
      } catch (e) {
        hiddenTasksStorageFailed = true;
      }
    }

    function refreshDeviceTaskList(clientId) {
      const root = deviceEl(clientId);
      const c = clientData.find((x) => String(x.clientId) === String(clientId));
      if (!root || !c) return;
      const host = root.querySelector('[data-role="task-list"]');
      if (host) patchTaskListHost(c, c.status !== 'OFFLINE', host);
    }

    function buildCancelButtonHtml(clientId, taskId, isConnected, taskStatus) {
      if (!isConnected || taskStatus !== 'SCHEDULED') return '';
      if (isTaskCancelPending(clientId, taskId)) return '';
      // 不用 inline onclick：裝置 ID／任務 ID 由桌面端回報，放進 data-* 屬性並跳脫，點擊由事件委派處理。
      return '<button type="button" class="btn btn-ghost-danger" data-action="cancel-task" data-client-id="'
        + escapeHtml(clientId) + '" data-task-id="' + escapeHtml(taskId) + '">取消</button>';
    }

    function hasCancellableTasks(tasks) {
      return (tasks || []).some((t) => t.status === 'SCHEDULED' || t.status === 'CHECKING_IN');
    }

    function deviceHeadBadgeHelpers() {
      const g = typeof window !== 'undefined' ? window : globalThis;
      return (g && g.PunchclockDeviceHeadBadge) || {};
    }

    function headBadgeFn(name, fallback) {
      const fn = deviceHeadBadgeHelpers()[name];
      return typeof fn === 'function' ? fn : fallback;
    }

    function buildDeviceHeadConnectionText(isConnected) {
      return headBadgeFn('buildDeviceHeadConnectionText', (c) => (c ? '辦公室上班中' : '已離線'))(isConnected);
    }

    function buildDeviceHeadTaskLabelText(isConnected, tasks) {
      return headBadgeFn('buildDeviceHeadTaskLabelText', () => null)(isConnected, tasks);
    }

    function buildDeviceHeadTaskChipClass(isConnected, tasks) {
      return headBadgeFn('buildDeviceHeadTaskChipClass', () => null)(isConnected, tasks);
    }

    function buildDeviceCardTierClass(isConnected, tasks) {
      return headBadgeFn('buildDeviceCardTierClass', () => 'device-tier-idle')(isConnected, tasks);
    }

    function syncDeviceCardTier(root, isConnected, tasks) {
      if (!root) return;
      root.classList.remove('device-tier-active', 'device-tier-idle', 'device-tier-offline');
      root.classList.add(buildDeviceCardTierClass(isConnected, tasks));
    }

    function buildDeviceHeadConnectionChipClass(isConnected) {
      return headBadgeFn('buildDeviceHeadConnectionChipClass', (c) => (c ? 'chip-online' : 'chip-idle'))(isConnected);
    }

    function buildDeviceHeadScheduleAriaLabel(isConnected, tasks) {
      return headBadgeFn('buildDeviceHeadScheduleAriaLabel', () => null)(isConnected, tasks);
    }

    function buildDeviceHeadScheduleDotChipClass(isConnected, tasks) {
      return headBadgeFn('buildDeviceHeadScheduleDotChipClass', () => 'chip-idle')(isConnected, tasks);
    }

    function buildDeviceHeadBadgeText(isConnected, transportLabel, tasks) {
      const fn = deviceHeadBadgeHelpers().buildDeviceHeadBadgeText;
      return typeof fn === 'function'
        ? fn(isConnected, transportLabel, tasks)
        : (isConnected ? '辦公室上班中' : '離線');
    }

    function buildDeviceHeadChipClass(isConnected, tasks) {
      const fn = deviceHeadBadgeHelpers().buildDeviceHeadChipClass;
      if (typeof fn === 'function') return fn(isConnected, tasks);
      return buildDeviceHeadConnectionChipClass(isConnected);
    }

    function syncDeviceHeadChips(root, isConnected, tasks) {
      const liveDot = isConnected ? '<span class="dot dot-live"></span>' : '<span class="dot"></span>';
      const connText = buildDeviceHeadConnectionText(isConnected);
      const connClass = buildDeviceHeadConnectionChipClass(isConnected);

      let connChip = root.querySelector('[data-role="head-connection-chip"]');
      if (!connChip) {
        const host = root.querySelector('.device-head-chips');
        if (host) {
          connChip = document.createElement('span');
          connChip.setAttribute('data-role', 'head-connection-chip');
          host.prepend(connChip);
        }
      }
      if (connChip) {
        connChip.className = 'chip chip-conn-dot ' + connClass;
        connChip.innerHTML = liveDot;
        connChip.setAttribute('role', 'img');
        connChip.setAttribute('title', connText);
        connChip.setAttribute('aria-label', connText);
        connChip.setAttribute('data-status', connText);
      }

      const legacyDot = root.querySelector('[data-role="head-schedule-dot"]');
      if (legacyDot) legacyDot.remove();

      const taskText = buildDeviceHeadTaskLabelText(isConnected, tasks);
      let taskChip = root.querySelector('[data-role="head-task-label"]');
      if (!taskText) {
        if (taskChip) taskChip.remove();
        return;
      }
      const taskClass = buildDeviceHeadTaskChipClass(isConnected, tasks) || 'chip-task-idle';
      if (!taskChip) {
        const host = root.querySelector('.device-head-chips');
        if (!host) return;
        taskChip = document.createElement('span');
        taskChip.setAttribute('data-role', 'head-task-label');
        host.appendChild(taskChip);
      }
      taskChip.className = 'chip ' + taskClass;
      taskChip.textContent = taskText;
      taskChip.setAttribute('aria-label', taskText);
      taskChip.setAttribute('title', taskText);
    }

    function buildDeviceHeadChipsHtml(isConnected, tasks) {
      const liveDot = isConnected ? '<span class="dot dot-live"></span>' : '<span class="dot"></span>';
      const connClass = buildDeviceHeadConnectionChipClass(isConnected);
      const connText = buildDeviceHeadConnectionText(isConnected);
      let html =
        '<span class="chip chip-conn-dot ' +
        connClass +
        '" data-role="head-connection-chip" role="img" data-status="' +
        escapeHtml(connText) +
        '" title="' +
        escapeHtml(connText) +
        '" aria-label="' +
        escapeHtml(connText) +
        '">' +
        liveDot +
        '</span>';
      const taskText = buildDeviceHeadTaskLabelText(isConnected, tasks);
      if (taskText) {
        const taskClass = buildDeviceHeadTaskChipClass(isConnected, tasks) || 'chip-task-idle';
        html +=
          '<span class="chip ' +
          taskClass +
          '" data-role="head-task-label" aria-label="' +
          escapeHtml(taskText) +
          '" title="' +
          escapeHtml(taskText) +
          '">' +
          escapeHtml(taskText) +
          '</span>';
      }
      return '<div class="device-head-chips">' + html + '</div>';
    }

    function buildCancelAllButtonHtml(clientId, isConnected, tasks) {
      if (pendingCancelAllClients.has(clientId)) {
        return '<button class="btn btn-danger btn-pending" data-role="cancel-all" disabled title="已送出取消全部指令，等候桌面端心跳確認">取消中…</button>';
      }
      if ((tasks || []).length === 0 || !hasCancellableTasks(tasks)) {
        return '';
      }
      const canCancel = isConnected && hasCancellableTasks(tasks);
      const disabled = canCancel ? '' : 'disabled';
      const title = canCancel
        ? '只取消等待中與執行中的任務；不會移除已結束或未啟用的卡片，要移除卡片請按「隱藏」'
        : '裝置離線，無法取消任務';
      return '<button type="button" class="btn btn-danger" data-role="cancel-all" data-action="cancel-all" data-client-id="'
        + escapeHtml(clientId) + '" title="' + title + '" ' + disabled + '>取消等待中與執行中的任務</button>'
        + '<span class="task-cancel-hint">不會移除已結束的任務卡片</span>';
    }

    function refreshTaskCancelUi(clientId, taskId) {
      const root = deviceEl(clientId);
      if (!root) return;
      const c = clientData.find((x) => x.clientId === clientId);
      if (!c) return;
      const t = (c.tasks || []).find((x) => x.id === taskId);
      if (!t) return;
      const card = findByAttr(root, '.task-card[data-task-id]', 'data-task-id', taskId);
      if (card) patchTaskCard(card, c, t, c.status !== 'OFFLINE');
    }

    function refreshCancelAllUi(clientId) {
      const root = deviceEl(clientId);
      if (!root) return;
      const c = clientData.find((x) => x.clientId === clientId);
      if (!c) return;
      const tasks = Array.isArray(c.tasks) ? c.tasks : [];
      const actionRow = root.querySelector('.action-row');
      if (actionRow) {
        const isConnected = c.status !== 'OFFLINE';
        actionRow.innerHTML = buildCancelAllButtonHtml(clientId, isConnected, tasks);
      }
      const taskListHost = root.querySelector('[data-role="task-list"]');
      if (taskListHost) {
        patchTaskListHost(c, c.status !== 'OFFLINE', taskListHost);
      }
    }

    function isCancelAllAckMessage(message) {
      const text = String(message || '');
      return text.includes('遠端取消全部') || text.includes('取消全部任務');
    }

    function syncPendingCancelAllFromEventLog(c) {
      if (!c || !pendingCancelAllClients.has(c.clientId)) return;
      const events = Array.isArray(c.eventLog) ? c.eventLog : [];
      const tasks = Array.isArray(c.tasks) ? c.tasks : [];
      const allCancelled = tasks.length > 0 && tasks.every((t) => t.status === 'CANCELLED');
      const pendingAt = pendingSince.get(c.clientId + '|*');
      const logAck = events.some((e) => {
        const text = String(e.text || '');
        if (!text.includes('取消全部') || !(text.includes('→ 已取消') || text.includes('已停止'))) return false;
        if (pendingAt == null) return true;
        const eventMs = eventTimeMs(e);
        return !Number.isNaN(eventMs) && eventMs >= pendingAt;
      });
      if (!allCancelled && !logAck) return;
      clearCancelAllPending(c.clientId);
      for (let i = 0; i < tasks.length; i++) {
        clearTaskCancelPending(c.clientId, tasks[i].id);
      }
    }

    /** 取消全部等待中：任務仍顯示等待屬正常，等桌面端心跳回報後才解除「取消中…」 */
    function reconcileCancelAllClientState(c) {
      if (!c || !pendingCancelAllClients.has(c.clientId)) return;
      const tasks = Array.isArray(c.tasks) ? c.tasks : [];
      const hasActive = tasks.some((t) => t.status === 'SCHEDULED' || t.status === 'CHECKING_IN');
      if (hasActive) return;
      clearCancelAllPending(c.clientId);
      for (let i = 0; i < tasks.length; i++) {
        clearTaskCancelPending(c.clientId, tasks[i].id);
      }
    }

    /** 裝置 / 任務 id / app 版本變了才需要整頁重建 */
    function clientsStructureFingerprint(clients) {
      return JSON.stringify((clients || []).map((c) => ({
        id: c.clientId,
        offline: c.status === 'OFFLINE',
        appVersion: c.appVersion || '',
        appReleaseTime: c.appReleaseTime || '',
        tasks: (c.tasks || []).map((t) => t.id).sort()
      })));
    }

    /** 狀態 / 日誌等內容變了只做局部更新（不含 lastSeen，心跳秒數另處理） */
    function clientsContentFingerprint(clients) {
      return JSON.stringify((clients || []).map((c) => ({
        id: c.clientId,
        status: c.status,
        message: c.message,
        transport: c.transport,
        appVersion: c.appVersion,
        tasks: (c.tasks || []).map((t) => ({
          id: t.id,
          name: t.name,
          status: t.status,
          targetTime: t.targetTime,
          actualTime: t.actualTime,
          targetUrl: t.targetUrl,
          buttonId: t.buttonId,
          useRandomOffset: t.useRandomOffset,
          message: t.message,
          lastResultStatus: t.lastResultStatus,
          lastResultMessage: t.lastResultMessage
        })),
        eventLog: (c.eventLog || []).map((e) => (e.time || '') + '|' + (e.text || ''))
      })));
    }

    function deviceEl(clientId) {
      return findByAttr(document, '.device[data-client-id]', 'data-client-id', clientId);
    }

    /** 依屬性值找元素：直接比對屬性，ID 含引號等字元時不會弄壞選擇器。 */
    function findByAttr(root, selector, attr, value) {
      if (!root || value == null) return null;
      const want = String(value);
      const nodes = root.querySelectorAll(selector);
      for (let i = 0; i < nodes.length; i++) {
        if (nodes[i].getAttribute(attr) === want) return nodes[i];
      }
      return null;
    }

    function logBoxEl(clientId) {
      return findByAttr(document, '.log-box[data-log-client]', 'data-log-client', clientId);
    }

    function relTime() {
      const g = typeof window !== 'undefined' ? window : globalThis;
      return (g && g.PunchclockRelativeTime) || null;
    }

    /** #1323 相對時間（共用 relative-time.js；模組還沒載入時用同規則的備援）。 */
    function formatRelative(value) {
      const rt = relTime();
      if (rt) return rt.formatRelativeTime(value);
      const ms = Date.parse(value);
      if (!Number.isFinite(ms)) return '';
      const min = Math.floor(Math.max(0, Date.now() - ms) / 60000);
      if (min < 1) return '剛剛';
      if (min < 60) return min + ' 分鐘前';
      if (min < 1440) return Math.floor(min / 60) + ' 小時前';
      return Math.floor(min / 1440) + ' 天前';
    }

    function formatTaipeiFull(value) {
      const rt = relTime();
      if (rt) return rt.formatTaipeiDateTime(value);
      const d = new Date(value);
      return isNaN(d.getTime()) ? '' : d.toLocaleString('zh-TW', { hour12: false, timeZone: 'Asia/Taipei' });
    }

    function formatTaipeiShort(value) {
      const rt = relTime();
      if (rt) return rt.formatTaipeiShort(value);
      return formatTaipeiFull(value);
    }

    function formatHeartbeat(lastSeen) {
      const rel = formatRelative(lastSeen);
      return rel || '-';
    }

    function heartbeatTitle(lastSeen) {
      const full = formatTaipeiFull(lastSeen);
      return full ? '最後心跳 ' + full + ' 台北' : '';
    }

    function parseTaskTime(value) {
      if (!value) return null;
      const m = String(value).match(/^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})/);
      if (m) {
        return new Date(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +m[6]);
      }
      const parsed = new Date(value);
      return isNaN(parsed.getTime()) ? null : parsed;
    }

    function formatCountdown(seconds) {
      if (seconds <= 0) return '即將觸發';
      const days = Math.floor(seconds / 86400);
      const hours = Math.floor((seconds % 86400) / 3600);
      const minutes = Math.floor((seconds % 3600) / 60);
      const secs = seconds % 60;
      const hms = String(hours).padStart(2, '0') + ':'
        + String(minutes).padStart(2, '0') + ':'
        + String(secs).padStart(2, '0');
      return days > 0 ? (days + '天 ' + hms) : hms;
    }

    function countdownLabel(status, actualTime) {
      if (status !== 'SCHEDULED') return '—';
      const t = parseTaskTime(actualTime);
      if (!t) return '—';
      return formatCountdown(Math.floor((t.getTime() - Date.now()) / 1000));
    }

    function updateCountdowns() {
      const nodes = document.querySelectorAll('.task-countdown');
      for (let i = 0; i < nodes.length; i++) {
        const status = nodes[i].getAttribute('data-status');
        const actual = nodes[i].getAttribute('data-actual-time');
        nodes[i].textContent = countdownLabel(status, actual);
      }
    }

    function updateHeartbeatMetrics() {
      const nodes = document.querySelectorAll('.heartbeat-value');
      for (let i = 0; i < nodes.length; i++) {
        const id = nodes[i].getAttribute('data-client-id');
        const c = clientData.find((x) => x.clientId === id);
        if (!c) continue;
        const rel = formatHeartbeat(c.lastSeen);
        const text = nodes[i].classList.contains('last-seen-hint') ? '最後連線 ' + rel : rel;
        if (nodes[i].textContent !== text) nodes[i].textContent = text;
        const title = heartbeatTitle(c.lastSeen);
        if (nodes[i].getAttribute('title') !== title) nodes[i].setAttribute('title', title);
      }
    }

    function isConsoleAdmin() {
      return window.PUNCHCLOCK_IS_ADMIN === true;
    }

    function syncShowAllToggle() {
      const box = document.querySelector('[data-show-all-devices]');
      if (box) box.checked = showAllDevices;
      const hint = document.querySelector('[data-show-all-hint]');
      if (hint) {
        const others = otherAccountDeviceCount(allClientData);
        hint.textContent = others > 0 ? '其他帳號 ' + others + ' 台' : '';
      }
    }

    function bindShowAllToggle() {
      const box = document.querySelector('[data-show-all-devices]');
      if (!box || box.getAttribute('data-bound') === 'yes') return;
      box.setAttribute('data-bound', 'yes');
      box.addEventListener('change', () => {
        showAllDevices = !!box.checked;
        applyClientSnapshot(allClientData, true);
      });
    }

    function applyClientSnapshot(clients, forceRender) {
      allClientData = clients || [];
      clientData = visibleDevices(allClientData, { isAdmin: isConsoleAdmin(), showAll: showAllDevices });
      syncShowAllToggle();
      for (let i = 0; i < clientData.length; i++) {
        reconcileCancelAllClientState(clientData[i]);
        syncPendingFromEventLog(clientData[i]);
        syncPendingCancelAllFromEventLog(clientData[i]);
        syncCancelPendingFromTasks(clientData[i].clientId, clientData[i].tasks || []);
      }
      syncClientLogs(clientData);

      const structFp = clientsStructureFingerprint(clientData);
      const contentFp = clientsContentFingerprint(clientData);
      const needsFullRender = forceRender
        || structFp !== lastStructureFingerprint
        || clientData.length === 0
        || !document.querySelector('.device[data-client-id]');

      if (needsFullRender) {
        lastStructureFingerprint = structFp;
        lastContentFingerprint = contentFp;
        renderClients();
        return;
      }

      if (contentFp !== lastContentFingerprint) {
        lastContentFingerprint = contentFp;
        patchAllClients();
      }
      updateHeartbeatMetrics();
    }

    function patchAllClients() {
      for (let i = 0; i < clientData.length; i++) {
        patchClient(clientData[i]);
      }
    }

    function patchClient(c) {
      const root = deviceEl(c.clientId);
      if (!root) return;

      const isConnected = c.status !== 'OFFLINE';
      const tasks = Array.isArray(c.tasks) ? c.tasks.slice() : [];
      syncDeviceHeadChips(root, isConnected, tasks);
      syncDeviceCardTier(root, isConnected, tasks);

      syncDeviceFoldChrome(root, c.clientId);

      const taskCountEl = root.querySelector('.metric-value[data-role="task-count"]');
      if (taskCountEl) taskCountEl.textContent = countPendingTasks(tasks) + ' 筆';

      const msgEl = root.querySelector('.metric-value[data-role="latest-message"]');
      if (msgEl) {
        msgEl.textContent = cleanMessage(c.message);
        msgEl.style.color = getStatusColor(c.status);
      }

      const taskListHost = root.querySelector('[data-role="task-list"]');
      syncPendingFromEventLog(c);
      syncPendingCancelAllFromEventLog(c);
      syncCancelPendingFromTasks(c.clientId, tasks);
      if (taskListHost) {
        patchTaskListHost(c, isConnected, taskListHost);
      }

      const actionRow = root.querySelector('.action-row');
      if (actionRow) {
        actionRow.innerHTML = buildCancelAllButtonHtml(c.clientId, isConnected, tasks);
      } else {
        const cancelAllBtn = root.querySelector('[data-role="cancel-all"]');
        if (cancelAllBtn) {
          cancelAllBtn.disabled = !isConnected || !hasCancellableTasks(tasks);
        }
      }

      updateClientLogBox(c);
    }

    function updateClientLogBox(c) {
      const box = logBoxEl(c.clientId);
      if (!box) return;
      const fp = visibleLogLines(c).join('\n');
      if (lastLogFingerprints[c.clientId] === fp) return;
      lastLogFingerprints[c.clientId] = fp;

      const lines = visibleLogLines(c);
      const html = lines.length > 0
        ? formatDeviceLogHtml(lines)
        : ('[' + new Date().toLocaleTimeString('zh-TW') + '] 系統連線就緒');
      const atBottom = box.scrollHeight - box.scrollTop - box.clientHeight < 32;
      box.innerHTML = html;
      if (atBottom) box.scrollTop = box.scrollHeight;
    }

    function formatEventClock(iso) {
      const d = new Date(iso);
      if (isNaN(d.getTime())) return '--';
      return d.toLocaleTimeString('zh-TW');
    }

    function visibleLogLines(c) {
      const skip = logSkipCount[c.clientId] || 0;
      const events = Array.isArray(c.eventLog) ? c.eventLog.slice(skip) : [];
      const serverLines = events.map((e) => '[' + formatEventClock(e.time) + '] ' + (e.text || ''));
      const localLines = clientLogs[c.clientId] || [];
      return serverLines.concat(localLines);
    }

    function taskStatusLabel(status) {
      if (status === 'SCHEDULED') return '等待中';
      if (status === 'CHECKING_IN') return '執行中';
      if (status === 'SUCCESS') return '成功';
      if (status === 'FAILED') return '失敗';
      if (status === 'CANCELLED') return '已取消';
      if (status === 'PENDING') return '待命中';
      return status || '未知';
    }

    function syncClientLogs(clients) {
      if (!clients || !Array.isArray(clients)) return;
      clients.forEach(c => {
        if (Array.isArray(c.eventLog) && c.eventLog.length > 0) {
          lastClientState[c.clientId] = (c.status || '') + '|' + (c.message || '');
          return;
        }

        const currentStateKey = (c.status || '') + '|' + (c.message || '') + '|'
          + (c.tasks || []).map((t) => (t.id || '') + ':' + (t.status || '')).join(',');
        const prevStateKey = lastClientState[c.clientId];

        if (prevStateKey !== undefined && prevStateKey !== currentStateKey) {
          const timeStr = new Date().toLocaleTimeString('zh-TW');
          if (c.status === 'CHECKING_IN') {
            appendLog(c.clientId, '[' + timeStr + '] 正在做…');
          } else if (c.message && c.message.trim() !== '') {
            appendLog(c.clientId, '[' + timeStr + '] ' + c.message);
          }
          (c.tasks || []).forEach((t) => {
            if (!t) return;
            appendLog(c.clientId, '[' + timeStr + '] 這筆任務【' + (t.name || t.id) + '】狀態：' + taskStatusLabel(t.status));
          });
        } else if (prevStateKey === undefined) {
          if (c.message && c.message.trim() !== '') {
            const timeStr = new Date().toLocaleTimeString('zh-TW');
            appendLog(c.clientId, '[' + timeStr + '] ' + c.message);
          }
        }
        lastClientState[c.clientId] = currentStateKey;
      });
    }

    function deviceFoldHelpers() {
      return (typeof window !== 'undefined' && window.PunchclockDeviceFold) || {};
    }

    function deviceChevronHtml(expanded) {
      const fn = deviceFoldHelpers().deviceChevronMarkup;
      return typeof fn === 'function' ? fn(expanded) : '';
    }

    function deviceFoldText(expanded) {
      const fn = deviceFoldHelpers().deviceFoldLabel;
      return typeof fn === 'function' ? fn(expanded) : (expanded ? '收合' : '展開');
    }

    function deviceFoldAriaLabel(expanded, clientId) {
      const fn = deviceFoldHelpers().deviceFoldAriaLabel;
      if (typeof fn === 'function') return fn(expanded, clientId);
      const id = clientId == null ? '' : String(clientId);
      return deviceFoldText(expanded) + (id ? ' ' + id : '');
    }

    function syncDeviceFoldChrome(root, clientId) {
      if (!root) return;
      const expanded = expandedClients.has(clientId);
      const collapsed = !expanded;
      const body = root.querySelector('.device-body');
      const head = root.querySelector('.device-head');
      if (body) body.classList.toggle('collapsed', collapsed);
      root.classList.toggle('device-is-collapsed', collapsed);
      if (head) {
        head.setAttribute('aria-expanded', expanded ? 'true' : 'false');
        head.setAttribute('aria-label', deviceFoldAriaLabel(expanded, clientId));
      }
      const chevronSlot = root.querySelector('.device-chevron-slot');
      if (chevronSlot) chevronSlot.innerHTML = deviceChevronHtml(expanded);
    }

    function toggleCollapse(clientId) {
      if (expandedClients.has(clientId)) {
        expandedClients.delete(clientId);
      } else {
        expandedClients.add(clientId);
      }
      const root = deviceEl(clientId);
      if (!root) {
        renderClients();
        return;
      }
      syncDeviceFoldChrome(root, clientId);
    }

    function connectWebSocket() {
      const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
      ws = new WebSocket(protocol + '//' + window.location.host + '/ws/dashboard');

      ws.onopen = () => console.log('Connected to Dashboard WebSocket');

      ws.onmessage = (event) => {
        try {
          const data = JSON.parse(event.data);
          if (data.type === 'STATUS_UPDATE') {
            applyClientSnapshot(data.clients || []);
          } else if (data.type === 'CHECKIN_RESULT') {
            appendLog(data.clientId, '[' + new Date().toLocaleTimeString('zh-TW') + '] 收到回覆: ' + data.message);
          }
        } catch (e) {
          console.error('WS Parse Error', e);
        }
      };

      ws.onclose = () => {
        checkSessionStillValid().then((ok) => { if (ok) setTimeout(connectWebSocket, 3000); });
      };
    }

    function formatChartTime(ms) {
      const d = new Date(ms);
      const mm = String(d.getMonth() + 1).padStart(2, '0');
      const dd = String(d.getDate()).padStart(2, '0');
      const hh = String(d.getHours()).padStart(2, '0');
      const mi = String(d.getMinutes()).padStart(2, '0');
      return mm + '/' + dd + ' ' + hh + ':' + mi;
    }

    function buildAppVersionHintHtml(c) {
      if (!c.appVersion) return '';
      const releaseMs = Date.parse(c.appReleaseTime || '');
      const title = Number.isFinite(releaseMs)
        ? '此版建置於 ' + formatTaipeiShort(releaseMs) + '（台北）'
        : '舊版 app 未回報建置時間';
      return '<span class="app-version-hint" title="' + escapeHtml(title) + '">App v' + escapeHtml(c.appVersion) + '</span>';
    }

    /** #1323 裝置卡標題列：真正的最後連線時間（依最後心跳）。 */
    function buildLastSeenHintHtml(c) {
      if (!c.lastSeen) return '';
      return '<span class="last-seen-hint heartbeat-value" data-client-id="' + escapeHtml(c.clientId) + '" title="'
        + escapeHtml(heartbeatTitle(c.lastSeen)) + '">最後連線 ' + escapeHtml(formatHeartbeat(c.lastSeen)) + '</span>';
    }

    /** #1926 admin 打開「顯示全部裝置」時，其他帳號的裝置標所屬帳號。 */
    function buildOwnerBadgeHtml(c) {
      const owner = ownerBadgeText(c, { isAdmin: isConsoleAdmin() });
      if (!owner) return '';
      return '<span class="device-owner-badge" title="所屬帳號">' + escapeHtml(owner) + '</span>';
    }

    /** #1926 WebSocket 斷線或 API 回 401 時確認登入是否還有效；帳號被停用就回到登入畫面。 */
    async function checkSessionStillValid() {
      try {
        const res = await fetch('/api/auth/session', { credentials: 'same-origin', headers: { Accept: 'application/json' } });
        const data = res.ok ? await res.json() : null;
        if (data && data.authenticated === false && isConsoleAuthenticated()) {
          window.location.reload();
          return false;
        }
      } catch (e) {}
      return true;
    }

    async function fetchStatus() {
      try {
        const res = await fetch('/api/status');
        const data = await res.json();
        applyClientSnapshot(data.clients || []);
      } catch (e) {
        console.error('狀態更新失敗', e);
      }
    }

    function getStatusBadgeHtml(status) {
      if (status === 'SCHEDULED') return '<span class="chip">等待中</span>';
      if (status === 'CHECKING_IN') return '<span class="chip chip-admin">執行中</span>';
      if (status === 'SUCCESS') return '<span class="chip chip-online">成功</span>';
      if (status === 'FAILED') return '<span class="chip chip-offline">失敗</span>';
      if (status === 'CANCELLED') return '<span class="chip">已取消</span>';
      return '<span class="chip">' + (status || '在線') + '</span>';
    }

    function getStatusColor(status) {
      if (status === 'FAILED') return 'var(--bad)';
      if (status === 'SUCCESS') return 'var(--ok)';
      return 'var(--ink-soft)';
    }

    function cleanMessage(msg) {
      if (!msg) return '連線正常';
      const str = String(msg);
      const httpIdx = str.indexOf('http://');
      const httpsIdx = str.indexOf('https://');
      let idx = -1;
      if (httpIdx !== -1 && httpsIdx !== -1) idx = Math.min(httpIdx, httpsIdx);
      else if (httpIdx !== -1) idx = httpIdx;
      else if (httpsIdx !== -1) idx = httpsIdx;
      if (idx !== -1) return str.substring(0, idx) + '[網址已隱蔽]';
      return str;
    }

    function escapeHtml(s) {
      return String(s)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;');
    }

    function formatActualTriggerTime(t) {
      if (!t || !t.actualTime) return '—';
      return t.actualTime + (t.useRandomOffset ? ' ±' : '');
    }

    function taskResultText(t) {
      const result = taskResult(t);
      if (!result.message) {
        if (t.status === 'PENDING' && t.message) return cleanMessage(t.message);
        return '';
      }
      let msg = result.message;
      if (msg === '單次已過期，未執行') msg = '已錯過，未執行';
      // 執行時間已另列一欄；結果只保留可讀的說明與耗時
      msg = msg.replace(/\s*\(觸發:\s*\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}(?:,\s*完成:\s*\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2})?(?:,\s*耗時:\s*([^)]*))?\)/,
        (all, duration) => duration ? '（耗時 ' + duration + '）' : '');
      return cleanMessage(msg);
    }

    function buildTaskFieldsHtml(t) {
      const actualTimeStr = formatActualTriggerTime(t);
      const countdown = countdownLabel(t.status, t.actualTime || t.targetTime);
      const countdownAttr = escapeHtml(t.actualTime || t.targetTime || '');
      const result = taskResult(t);
      let html =
          '<div class="task-field"><dt>設定時間</dt><dd class="time-set">' + escapeHtml(t.targetTime || '-') + '</dd></div>' +
          '<div class="task-field"><dt>預計觸發</dt><dd class="time-actual">' + escapeHtml(actualTimeStr) + '</dd></div>';
      if (isFinishedTask(t)) {
        const run = result.runTime
          ? result.runTime + (result.finishTime ? '（完成 ' + result.finishTime.slice(11) + '）' : '')
          : '—';
        html += '<div class="task-field"><dt>執行時間</dt><dd class="time-run">' + escapeHtml(run) + '</dd></div>';
      }
      const resultText = taskResultText(t);
      if (resultText) {
        html += '<div class="task-field task-field-result"><dt>' + (isFinishedTask(t) ? '執行結果' : '說明') + '</dt><dd class="time-result">' + escapeHtml(resultText) + '</dd></div>';
      }
      html +=
          '<div class="task-field"><dt>倒數</dt><dd class="task-countdown" data-status="' + escapeHtml(t.status || '') + '" data-actual-time="' + countdownAttr + '">' + escapeHtml(countdown) + '</dd></div>' +
          '<div class="task-field"><dt>網址</dt><dd class="task-url" title="' + escapeHtml(t.targetUrl || '') + '">' + escapeHtml(t.targetUrl || '-') + '</dd></div>' +
          '<div class="task-field"><dt>ID</dt><dd class="task-sel">' + escapeHtml(t.buttonId || '-') + '</dd></div>';
      return html;
    }

    function buildTaskHideButtonHtml(c, t) {
      if (isActiveTask(t)) return '';
      const hidden = hiddenTasks().has(taskHideKey(c.clientId, t));
      const action = hidden ? 'show-task' : 'hide-task';
      const label = hidden ? '恢復顯示' : '隱藏';
      return '<div class="task-card-footer"><button type="button" class="btn btn-ghost task-hide-btn" data-action="' + action
        + '" data-client-id="' + escapeHtml(c.clientId) + '" data-task-id="' + escapeHtml(t.id || '')
        + '" title="' + (hidden ? '在這個瀏覽器重新顯示這張卡片' : '只在這個瀏覽器隱藏這張卡片，不會刪除或變更桌面端的任務')
        + '">' + label + '</button></div>';
    }

    function buildTaskCardHtml(c, t, isConnected) {
      const statusBadge = buildTaskStatusBadgeHtml(t.status, c.clientId, t.id, t);
      const cancelBtn = buildCancelButtonHtml(c.clientId, t.id, isConnected, t.status);
      const countdown = countdownLabel(t.status, t.actualTime || t.targetTime);
      const countdownAttr = escapeHtml(t.actualTime || t.targetTime || '');

      return '<article class="task-card" data-task-id="' + escapeHtml(t.id || '') + '">' +
          '<div class="task-card-top">' +
            '<strong class="task-card-name">' + escapeHtml(t.name || '未命名任務') + '</strong>' +
            '<div class="task-card-actions">' +
              '<span class="task-countdown" data-status="' + escapeHtml(t.status || '') + '" data-actual-time="' + countdownAttr + '">' + escapeHtml(countdown) + '</span>' +
              statusBadge + cancelBtn +
            '</div>' +
          '</div>' +
          '<dl class="task-card-fields">' + buildTaskFieldsHtml(t) + '</dl>' +
          buildTaskHideButtonHtml(c, t) +
        '</article>';
    }

    function sortedTasks(c) {
      const tasks = Array.isArray(c.tasks) ? c.tasks.filter(Boolean) : [];
      tasks.sort((a, b) => (a.actualTime || a.targetTime || '').localeCompare(b.actualTime || b.targetTime || ''));
      return tasks;
    }

    function groupedTasks(c) {
      const groups = { current: [], older: [], hidden: [] };
      const hidden = hiddenTasks();
      const now = Date.now();
      for (const t of sortedTasks(c)) groups[taskGroup(c.clientId, t, hidden, now)].push(t);
      return groups;
    }

    function taskLayoutKey(c) {
      const g = groupedTasks(c);
      return JSON.stringify(['current', 'older', 'hidden'].map((k) =>
        g[k].map((t) => [String(t.id || ''), t.status === 'PENDING' ? taskBadgeLabel(t) : ''])));
    }

    function taskSectionKey(c, group) {
      return JSON.stringify([String(c.clientId), group]);
    }

    function buildTaskSectionHtml(c, isConnected, group, tasks) {
      if (!tasks.length) return '';
      const key = taskSectionKey(c, group);
      const label = group === 'older' ? '較早的任務' : '已隱藏的任務';
      return '<details class="task-group" data-task-group="' + group + '" data-client-id="' + escapeHtml(c.clientId) + '"'
        + (expandedTaskSections.has(key) ? ' open' : '') + '>'
        + '<summary>' + label + '（' + tasks.length + '）</summary>'
        + '<div class="task-group-body">' + tasks.map((t) => buildTaskCardHtml(c, t, isConnected)).join('') + '</div>'
        + '</details>';
    }

    function buildTaskListInnerHtml(c, isConnected) {
      const tasks = sortedTasks(c);
      if (tasks.length === 0) {
        return '<p class="empty-tasks">目前沒有排程任務</p>';
      }
      const g = groupedTasks(c);
      let html = g.current.map((t) => buildTaskCardHtml(c, t, isConnected)).join('');
      if (!g.current.length) {
        html += '<p class="empty-tasks">目前沒有進行中或近期的任務</p>';
      }
      html += buildTaskSectionHtml(c, isConnected, 'older', g.older);
      html += buildTaskSectionHtml(c, isConnected, 'hidden', g.hidden);
      return html;
    }

    function patchTaskCard(card, c, t, isConnected) {
      if (isTerminalTaskStatus(t.status) || isRemoteCancelMessage(t.message)) {
        clearTaskCancelPending(c.clientId, t.id);
      }
      const countdown = countdownLabel(t.status, t.actualTime || t.targetTime);
      const countdownAttr = t.actualTime || t.targetTime || '';

      const nameEl = card.querySelector('.task-card-name');
      if (nameEl) nameEl.textContent = t.name || '未命名任務';
      const actions = card.querySelector('.task-card-actions');
      if (actions) {
        const html =
            '<span class="task-countdown" data-status="' + escapeHtml(t.status || '') + '" data-actual-time="' + escapeHtml(countdownAttr) + '">' + escapeHtml(countdown) + '</span>' +
            buildTaskStatusBadgeHtml(t.status, c.clientId, t.id, t) + buildCancelButtonHtml(c.clientId, t.id, isConnected, t.status);
        if (actions.__taskHtml !== html) {
          actions.innerHTML = html;
          actions.__taskHtml = html;
        }
      }
      const fields = card.querySelector('.task-card-fields');
      if (fields) {
        const html = buildTaskFieldsHtml(t);
        if (fields.__taskHtml !== html) {
          fields.innerHTML = html;
          fields.__taskHtml = html;
        }
      }
      const footerHtml = buildTaskHideButtonHtml(c, t);
      const footer = card.querySelector('.task-card-footer');
      if (footer) {
        if (!footerHtml) footer.remove();
        else if (footer.outerHTML !== footerHtml && footer.__taskHtml !== footerHtml) {
          footer.outerHTML = footerHtml;
        }
      } else if (footerHtml) {
        card.insertAdjacentHTML('beforeend', footerHtml);
      }
    }

    function patchTaskListHost(c, isConnected, host) {
      const tasks = Array.isArray(c.tasks) ? c.tasks.slice() : [];
      if (tasks.length === 0) {
        host.removeAttribute('data-task-ids');
        host.innerHTML = '<p class="empty-tasks">目前沒有排程任務</p>';
        return;
      }
      const key = taskLayoutKey(c);
      if (host.getAttribute('data-task-ids') === key && host.querySelector('.task-card')) {
        for (const t of tasks) {
          const card = findByAttr(host, '.task-card[data-task-id]', 'data-task-id', t.id);
          if (card) patchTaskCard(card, c, t, isConnected);
        }
        return;
      }
      host.setAttribute('data-task-ids', key);
      host.innerHTML = buildTaskListInnerHtml(c, isConnected);
    }

    /** 時間經過也可能讓任務變成較早的任務或「未啟用（時間已過）」；資料沒變時也要更新。 */
    function refreshAgedTaskLists() {
      for (const c of clientData || []) {
        const root = deviceEl(c.clientId);
        if (!root) continue;
        const host = root.querySelector('[data-role="task-list"]');
        if (!host || !Array.isArray(c.tasks) || c.tasks.length === 0) continue;
        if (host.getAttribute('data-task-ids') !== taskLayoutKey(c)) {
          patchTaskListHost(c, c.status !== 'OFFLINE', host);
        }
      }
    }

    function renderClients() {
      const container = document.getElementById('clientContainer');
      if (!clientData || clientData.length === 0) {
        container.innerHTML = '<div class="empty-state"><p>還沒有設備連上來</p><p>請打開桌面端，並勾選雲端狀態回報</p></div>';
        return;
      }

      let html = '';
      for (let i = 0; i < clientData.length; i++) {
        const c = clientData[i];
        const isConnected = c.status !== 'OFFLINE';
        const isCollapsed = !expandedClients.has(c.clientId);
        const tasks = Array.isArray(c.tasks) ? c.tasks.slice() : [];

        const logLines = visibleLogLines(c);
        const logContent = logLines.length > 0
          ? formatDeviceLogHtml(logLines)
          : ('[' + new Date().toLocaleTimeString('zh-TW') + '] 系統連線就緒');

        const tasksInnerHtml = buildTaskListInnerHtml(c, isConnected);

        // #1970 管理員：任何裝置（含仍在線）都能直接移除；一般帳號維持只在離線時顯示「移除」
        const deleteBtnHtml = buildDeviceRemoveHtml({
          clientId: c.clientId,
          isConnected,
          isAdmin: isConsoleAdmin(),
          confirming: removeConfirmClientId === c.clientId
        });
        const cancelAllBtnHtml = buildCancelAllButtonHtml(c.clientId, isConnected, tasks);
        const expanded = !isCollapsed;
        const bodyClass = isCollapsed ? 'collapsed' : '';
        const bodyDomId = 'device-body-' + escapeHtml(c.clientId).replace(/[^a-zA-Z0-9_-]/g, '_');
        const headDomId = 'device-head-' + escapeHtml(c.clientId).replace(/[^a-zA-Z0-9_-]/g, '_');
        const ariaExpanded = isCollapsed ? 'false' : 'true';
        const ariaLabel = escapeHtml(deviceFoldAriaLabel(expanded, c.clientId));
        const collapsedSectionClass = isCollapsed ? ' device-is-collapsed' : '';
        const tierClass = buildDeviceCardTierClass(isConnected, tasks);
        const statusColor = getStatusColor(c.status);
        const safeMsg = escapeHtml(cleanMessage(c.message));
        const chevronHtml = deviceChevronHtml(expanded);
        const versionHint = buildAppVersionHintHtml(c);
        const lastSeenHint = buildLastSeenHintHtml(c);
        const subParts = [versionHint, lastSeenHint].filter(Boolean);
        const subMeta = subParts.length
          ? '<div class="device-id-sub">' + subParts.join('<span class="device-id-sep" aria-hidden="true"> · </span>') + '</div>'
          : '';

        html += '<section class="device' + collapsedSectionClass + ' ' + tierClass + '" data-client-id="' + escapeHtml(c.clientId) + '">' +
          '<div class="device-head" id="' + headDomId + '" role="button" tabindex="0"' +
            ' aria-expanded="' + ariaExpanded + '" aria-controls="' + bodyDomId + '"' +
            ' aria-label="' + ariaLabel + '">' +
            '<div class="device-id">' +
              '<span class="device-chevron-slot" aria-hidden="true">' + chevronHtml + '</span>' +
              '<div class="device-id-text">' +
                '<strong>' + escapeHtml(c.clientId) + '</strong>' +
                buildOwnerBadgeHtml(c) +
                subMeta +
              '</div>' +
            '</div>' +
            '<div class="device-head-right">' +
              buildDeviceHeadChipsHtml(isConnected, tasks) +
              deleteBtnHtml +
            '</div>' +
          '</div>' +
          '<div class="device-body ' + bodyClass + '" id="' + bodyDomId + '">' +
            '<div class="metrics">' +
              '<div class="metric"><span class="metric-label">最後連線</span><span class="metric-value heartbeat-value" data-client-id="' + escapeHtml(c.clientId) + '" title="' + escapeHtml(heartbeatTitle(c.lastSeen)) + '">' + formatHeartbeat(c.lastSeen) + '</span></div>' +
              '<div class="metric"><span class="metric-label">待辦</span><span class="metric-value" data-role="task-count">' + countPendingTasks(tasks) + ' 筆</span></div>' +
              '<div class="metric"><span class="metric-label">最新動態</span><span class="metric-value" data-role="latest-message" style="color:' + statusColor + ';font-size:0.88rem;">' + safeMsg + '</span></div>' +
            '</div>' +
            '<div>' +
              '<div class="section-label">任務</div>' +
              '<div class="task-list" data-role="task-list" data-task-ids="' + escapeHtml(taskLayoutKey(c)) + '">' + tasksInnerHtml + '</div>' +
              '<div class="action-row">' +
                cancelAllBtnHtml +
              '</div>' +
            '</div>' +
            '<div>' +
              '<div class="log-head">' +
                '<div class="section-label" style="margin:0">設備紀錄</div>' +
                '<button type="button" class="btn btn-ghost" data-action="clear-log" data-client-id="' + escapeHtml(c.clientId) + '">清空</button>' +
              '</div>' +
              '<div class="log-box" data-log-client="' + escapeHtml(c.clientId) + '">' + logContent + '</div>' +
            '</div>' +
          '</div>' +
        '</section>';
      }

      container.innerHTML = html;

      for (let i = 0; i < clientData.length; i++) {
        lastLogFingerprints[clientData[i].clientId] = visibleLogLines(clientData[i]).join('\n');
        const box = logBoxEl(clientData[i].clientId);
        if (box) box.scrollTop = box.scrollHeight;
      }
    }

    function clearClientLog(clientId) {
      clientLogs[clientId] = [];
      const c = clientData.find((x) => x.clientId === clientId);
      logSkipCount[clientId] = (c && Array.isArray(c.eventLog)) ? c.eventLog.length : 0;
      lastLogFingerprints[clientId] = '[' + new Date().toLocaleTimeString('zh-TW') + '] 紀錄已清空';
      const box = logBoxEl(clientId);
      if (box) {
        box.innerHTML = escapeHtml(lastLogFingerprints[clientId]);
      }
    }

    /** #1970 管理員行內兩段確認中的裝置 ID。 */
    let removeConfirmClientId = null;

    function setRemoveConfirm(clientId) {
      removeConfirmClientId = clientId;
      renderClients();
    }

    /** 取消單筆／全部任務、清空紀錄：按鈕只帶 data-action 與跳脫過的 data-* ID，這裡統一委派點擊。 */
    function bindClientActionButtons() {
      const container = document.getElementById('clientContainer');
      if (!container || container.getAttribute('data-actions-bound') === 'yes') return;
      container.setAttribute('data-actions-bound', 'yes');
      container.addEventListener('click', (ev) => {
        const target = ev.target;
        const btn = target && target.closest ? target.closest('button[data-action]') : null;
        if (!btn || !container.contains(btn) || btn.disabled) return;
        const action = btn.getAttribute('data-action');
        const clientId = btn.getAttribute('data-client-id');
        if (!clientId) return;
        if (action === 'cancel-task') {
          const taskId = btn.getAttribute('data-task-id');
          if (taskId == null) return;
          ev.stopPropagation();
          remoteCancelTask(clientId, taskId);
        } else if (action === 'cancel-all') {
          ev.stopPropagation();
          remoteCancelSchedule(clientId);
        } else if (action === 'clear-log') {
          ev.stopPropagation();
          clearClientLog(clientId);
        } else if (action === 'hide-task' || action === 'show-task') {
          ev.stopPropagation();
          const taskId = btn.getAttribute('data-task-id');
          const c = clientData.find((x) => String(x.clientId) === String(clientId));
          const t = c && Array.isArray(c.tasks) ? c.tasks.find((x) => x && String(x.id) === String(taskId)) : null;
          if (!t || isActiveTask(t)) return;
          setTaskHidden(taskHideKey(c.clientId, t), action === 'hide-task');
          refreshDeviceTaskList(c.clientId);
        }
      });
    }

    function bindTaskSectionEvents() {
      const container = document.getElementById('clientContainer');
      if (!container || container.getAttribute('data-task-sections-bound') === 'yes') return;
      container.setAttribute('data-task-sections-bound', 'yes');
      container.addEventListener('toggle', (ev) => {
        const section = ev.target;
        if (!section || !section.matches || !section.matches('details[data-task-group]') || !section.isConnected) return;
        const key = JSON.stringify([String(section.getAttribute('data-client-id')), section.getAttribute('data-task-group')]);
        if (section.open) expandedTaskSections.add(key);
        else expandedTaskSections.delete(key);
      }, true);
      window.addEventListener('storage', (ev) => {
        if (ev.key === HIDDEN_TASKS_KEY || ev.key === null) {
          hiddenTasksStorageFailed = false;
          for (const c of clientData || []) refreshDeviceTaskList(c.clientId);
        }
      });
    }

    function bindDeviceRemoveButtons() {
      const container = document.getElementById('clientContainer');
      if (!container || container.getAttribute('data-remove-bound') === 'yes') return;
      container.setAttribute('data-remove-bound', 'yes');
      container.addEventListener('click', (ev) => {
        const btn = ev.target.closest('[data-device-remove]');
        if (!btn || !container.contains(btn)) return;
        ev.stopPropagation();
        const action = btn.getAttribute('data-device-remove');
        const clientId = btn.getAttribute('data-client-id');
        if (!clientId) return;
        if (action === 'ask') {
          setRemoveConfirm(clientId);
          const next = container.querySelector('[data-device-remove="confirm"]');
          if (next) next.focus();
        } else if (action === 'cancel') {
          setRemoveConfirm(null);
        } else if (action === 'confirm') {
          removeConfirmClientId = null;
          removeDeviceNow(clientId);
        } else if (action === 'offline') {
          deleteClient(clientId);
        }
      });
      // 按鈕上按 Enter／空白只觸發按鈕本身，不要讓標題列跟著展開／收合
      container.addEventListener('keydown', (ev) => {
        if ((ev.key === 'Enter' || ev.key === ' ') && ev.target.closest('[data-device-remove]')) {
          ev.stopPropagation();
        }
      });
    }

    async function removeDeviceNow(clientId) {
      try {
        const res = await fetch('/api/clients/' + encodeURIComponent(clientId), { method: 'DELETE', headers: punchclockAdminHeaders() });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || !data.success) {
          alert(data.message || '移除失敗');
          return;
        }
        // 先從畫面上拿掉，再立刻重新抓清單，不必等下一次推播
        applyClientSnapshot(allClientData.filter((c) => c && c.clientId !== clientId), true);
        expandedClients.delete(clientId);
        await fetchStatus();
      } catch (err) {
        console.error(err);
        alert('移除失敗');
      }
    }

    function deleteClient(clientId) {
      if (confirm('確定要把【' + clientId + '】從設備名單移除嗎？')) {
        fetch('/api/clients/' + encodeURIComponent(clientId), { method: 'DELETE', headers: punchclockAdminHeaders() })
          .then(res => res.json())
          .then(data => { if (!data.success) alert(data.message || '刪除失敗'); })
          .catch(err => console.error(err));
      }
    }

    function remoteCancelTask(clientId, taskId) {
      if (isTaskCancelPending(clientId, taskId)) return;
      if (!confirm('確定要取消【' + clientId + '】的這筆任務【' + taskId + '】嗎？')) return;

      markTaskCancelPending(clientId, taskId);
      refreshTaskCancelUi(clientId, taskId);
      appendLog(clientId, '[' + new Date().toLocaleTimeString('zh-TW') + '] 正在取消這筆任務 (' + taskId + ')…');
      fetch('/api/clients/' + encodeURIComponent(clientId) + '/cancel-task/' + encodeURIComponent(taskId), { method: 'POST', headers: punchclockAdminHeaders() })
        .then(res => res.json())
        .then(data => {
          if (data.success) {
            appendLog(clientId, '[' + new Date().toLocaleTimeString('zh-TW') + '] 已送出取消囉，等對方收到就會處理');
          } else {
            clearTaskCancelPending(clientId, taskId);
            refreshTaskCancelUi(clientId, taskId);
            alert(data.message || '這筆任務沒取消成');
          }
        }).catch(err => {
          clearTaskCancelPending(clientId, taskId);
          refreshTaskCancelUi(clientId, taskId);
          console.error(err);
        });
    }

    async function remoteCancelSchedule(clientId) {
      if (pendingCancelAllClients.has(clientId)) return;
      const c = clientData.find((x) => x.clientId === clientId);
      const tasks = c && Array.isArray(c.tasks) ? c.tasks : [];
      if (!hasCancellableTasks(tasks)) return;
      if (!confirm('確定要取消【' + clientId + '】等待中與執行中的任務嗎？\n已結束的任務卡片不會被移除；不想看到的卡片可以按「隱藏」。')) return;

      markCancelAllPending(clientId);
      refreshCancelAllUi(clientId);
      appendLog(clientId, '[' + new Date().toLocaleTimeString('zh-TW') + '] 正在取消全部任務…');
      try {
        const res = await fetch('/api/clients/' + encodeURIComponent(clientId) + '/cancel-schedule', { method: 'POST', headers: punchclockAdminHeaders() });
        const data = await res.json();
        if (data.success) {
          appendLog(clientId, '[' + new Date().toLocaleTimeString('zh-TW') + '] 已送出取消囉，等對方收到就會全部取消');
        } else {
          clearCancelAllPending(clientId);
          refreshCancelAllUi(clientId);
          alert(data.message || '指令發送失敗');
        }
      } catch (e) {
        clearCancelAllPending(clientId);
        refreshCancelAllUi(clientId);
        console.error('Remote cancel error', e);
      }
    }

    function appendLog(clientId, text) {
      if (!clientLogs[clientId]) clientLogs[clientId] = [];
      clientLogs[clientId].push(text);
      const c = clientData.find((x) => x.clientId === clientId);
      if (c) {
        updateClientLogBox(c);
        return;
      }
      const box = logBoxEl(clientId);
      if (box) {
        box.innerHTML = formatDeviceLogHtml(clientLogs[clientId]);
        box.scrollTop = box.scrollHeight;
      }
    }

    const CONSOLE_ZONES = ['devices', 'about', 'gallery', 'accounts'];
    /** #1926 一般帳號只看得到「裝置」。 */
    const ADMIN_ONLY_ZONES = { about: true, gallery: true, accounts: true };
    const DEFAULT_CONSOLE_TAB = 'devices';
    function isConsoleAuthenticated() {
      return document.body.classList.contains('is-authenticated')
        || window.PUNCHCLOCK_AUTHENTICATED === true;
    }
    let suppressConsoleHashWrite = false;
    let currentConsoleTab = DEFAULT_CONSOLE_TAB;

    function onConsolePage() {
      try {
        const path = window.location.pathname || '';
        return path === '/console' || path.endsWith('/console') || path === '/console.html';
      } catch (e) {
        return false;
      }
    }

    function zoneLabel(tabId) {
      const panel = document.getElementById('panel-' + tabId);
      return panel ? (panel.getAttribute('data-label') || tabId) : tabId;
    }

    function setActiveConsoleChrome(next) {
      currentConsoleTab = next || DEFAULT_CONSOLE_TAB;
      document.querySelectorAll('.console-tab[data-tab]').forEach(btn => {
        const active = btn.getAttribute('data-tab') === next;
        btn.classList.toggle('is-active', active);
        btn.setAttribute('aria-pressed', active ? 'true' : 'false');
      });
      document.body.classList.toggle('console-sheet-open', !!next);
    }

    window.PunchclockConsoleChrome = {
      switchTab: (tabId) => switchDashTab(tabId),
      currentTab: () => currentConsoleTab,
      refreshAuth: () => refreshAfterLogin()
    };

    function writeConsoleUrlForTab(tabId) {
      if (suppressConsoleHashWrite || !onConsolePage()) return;
      if (!isConsoleAuthenticated()) return;
      try {
        const path = window.location.pathname || '/console';
        const hash = tabId ? '#' + tabId : '';
        let search = window.location.search || '';
        try {
          const raw = search.startsWith('?') ? search.slice(1) : search;
          const params = new URLSearchParams(raw);
          params.delete('open');
          const nextSearch = params.toString();
          search = nextSearch ? '?' + nextSearch : '';
        } catch (e) {}
        const next = path + search + hash;
        if (window.location.pathname + window.location.search + window.location.hash !== next) {
          window.history.replaceState(null, '', next);
        }
      } catch (e) {}
    }

    function showGuestLoginHint(tabId) {
      const hint = document.getElementById('consoleGuestHint');
      if (!hint) return;
      hint.textContent = '請點右上角「登入」後操作「' + zoneLabel(tabId || DEFAULT_CONSOLE_TAB) + '」。';
    }

    function syncGuestLoginLinks() {
      if (isConsoleAuthenticated() || !onConsolePage()) return;
      const api = window.PunchclockDashTab;
      if (!api || typeof api.buildConsoleLoginHref !== 'function') return;
      const href = api.buildConsoleLoginHref(readDashTabHash());
      document.querySelectorAll('a[data-guest-only][href^="/login"]').forEach((a) => {
        a.setAttribute('href', href);
      });
    }

    function switchDashTab(tabId) {
      const panels = document.querySelectorAll('.dash-panel');
      if (!panels.length) return;
      const authed = isConsoleAuthenticated();
      let next = CONSOLE_ZONES.indexOf(tabId) >= 0 ? tabId : '';
      if (next && ADMIN_ONLY_ZONES[next] && !isConsoleAdmin()) next = DEFAULT_CONSOLE_TAB;
      if (!authed) {
        // 兩個分頁都要登入：訪客只看到登入提示，不開任何分頁。
        showGuestLoginHint(next || DEFAULT_CONSOLE_TAB);
        next = '';
      }
      panels.forEach(panel => {
        const active = next !== '' && panel.id === 'panel-' + next;
        panel.classList.toggle('is-active', active);
        if (active) {
          panel.removeAttribute('hidden');
        } else {
          panel.setAttribute('hidden', '');
        }
      });
      const sheet = document.getElementById('consoleSheet');
      const title = document.getElementById('consoleSheetTitle');
      if (sheet) {
        // #1528 訪客改顯示同一個面板裡的登入表單，不再有「需登入」空白頁
        if (next) {
          sheet.hidden = false;
          if (title) title.textContent = zoneLabel(next);
        } else {
          sheet.hidden = true;
        }
      }
      try {
        if (authed) {
          window.sessionStorage.setItem('punchclock.dashTab', next);
        }
      } catch (e) {}
      setActiveConsoleChrome(next);
      if (next && authed) {
        writeConsoleUrlForTab(next);
      }
      syncGuestLoginLinks();
      if ((next === 'about' || next === 'gallery') && window.PunchclockConsoleGallery
          && typeof window.PunchclockConsoleGallery.refresh === 'function') {
        window.PunchclockConsoleGallery.refresh();
      }
      if (next === 'accounts' && window.PunchclockConsoleAccounts
          && typeof window.PunchclockConsoleAccounts.refresh === 'function') {
        window.PunchclockConsoleAccounts.refresh();
      }
    }

    function readDashTabHash() {
      try {
        return (window.location && window.location.hash) || '';
      } catch (e) {
        return '';
      }
    }

    function forgetRemovedDashHash() {
      const api = window.PunchclockDashTab;
      if (!api || typeof api.isRemovedDashTab !== 'function' || !api.isRemovedDashTab(readDashTabHash())) {
        return;
      }
      try {
        window.history.replaceState(null, '', window.location.pathname + window.location.search);
      } catch (e) {}
    }

    function initialAuthenticatedDashTab() {
      const api = window.PunchclockDashTab;
      const resolve = api && api.resolveInitialDashTab;
      if (typeof resolve !== 'function') return DEFAULT_CONSOLE_TAB;
      try {
        const next = resolve(null, readDashTabHash(), window.location.search || '');
        return CONSOLE_ZONES.indexOf(next) >= 0 ? next : DEFAULT_CONSOLE_TAB;
      } catch (e) {
        return DEFAULT_CONSOLE_TAB;
      }
    }

    /** 訪客沒有可開的分頁，回傳的是登入提示要寫的分頁名稱。 */
    function initialGuestLoginHintTab() {
      const api = window.PunchclockDashTab;
      if (api && typeof api.resolveGuestInitialDashTab === 'function') {
        const resolved = api.resolveGuestInitialDashTab(readDashTabHash(), (window.location && window.location.search) || '');
        if (resolved && resolved.loginHintTab) return resolved.loginHintTab;
      }
      return DEFAULT_CONSOLE_TAB;
    }

    function bindDashTabs() {
      document.querySelectorAll('[data-tab]').forEach(el => {
        el.addEventListener('click', () => {
          switchDashTab(el.getAttribute('data-tab'));
        });
      });
      if (isConsoleAuthenticated()) {
        forgetRemovedDashHash();
        switchDashTab(initialAuthenticatedDashTab());
      } else {
        switchDashTab(initialGuestLoginHintTab());
      }
    }

    function bindClientContainerFold() {
      const container = document.getElementById('clientContainer');
      if (!container || container.getAttribute('data-fold-bound') === 'yes') return;
      container.setAttribute('data-fold-bound', 'yes');
      const shouldToggleKey = (key) => {
        const fn = deviceFoldHelpers().shouldToggleDeviceFold;
        if (typeof fn === 'function') return fn(key);
        return key === 'Enter' || key === ' ';
      };
      container.addEventListener('click', (ev) => {
        const device = ev.target.closest('.device');
        if (!device) return;
        if (ev.target.closest('.device-head-right button')) return;
        if (ev.target.closest('.device-body button, .device-body a, .device-body input, .log-box, .task-list')) return;
        const clientId = device.getAttribute('data-client-id');
        if (!clientId) return;
        toggleCollapse(clientId);
      });
      container.addEventListener('keydown', (ev) => {
        // #1970 標題列上的移除按鈕自己處理 Enter／空白
        if (ev.target.closest && ev.target.closest('.device-head-right button')) return;
        const head = ev.target.closest('.device-head');
        if (!head || !shouldToggleKey(ev.key)) return;
        ev.preventDefault();
        const device = head.closest('.device');
        const clientId = device && device.getAttribute('data-client-id');
        if (clientId) toggleCollapse(clientId);
      });
    }

    let consoleHashNavBound = false;
    function bindConsoleHashNav() {
      if (consoleHashNavBound || !onConsolePage()) return;
      consoleHashNavBound = true;
      window.addEventListener('hashchange', () => {
        if (!isConsoleAuthenticated()) {
          syncGuestLoginLinks();
          return;
        }
        const api = window.PunchclockDashTab;
        if (!api || typeof api.resolveInitialDashTab !== 'function') return;
        suppressConsoleHashWrite = true;
        try {
          const tab = api.resolveInitialDashTab(null, readDashTabHash(), window.location.search || '');
          if (tab && tab !== currentConsoleTab) {
            switchDashTab(tab);
          }
        } finally {
          suppressConsoleHashWrite = false;
        }
      });
    }

    let homeDashboardLive = isConsoleAuthenticated();

    function startHomeDashboardLive() {
      const authed =
        document.body.classList.contains('is-authenticated') || window.PUNCHCLOCK_AUTHENTICATED === true;
      if (!authed) return;
      fetchStatus();
      if (!ws || ws.readyState !== WebSocket.OPEN) connectWebSocket();
      if (homeDashboardLive) return;
      homeDashboardLive = true;
      setInterval(() => {
        updateHeartbeatMetrics();
        updateCountdowns();
        refreshAgedTaskLists();
      }, 1000);
      setInterval(async () => {
        if (!ws || ws.readyState !== WebSocket.OPEN) {
          try {
            const res = await fetch('/api/status');
            const data = await res.json();
            applyClientSnapshot(data.clients || []);
          } catch (e) {
            console.error('狀態更新失敗', e);
          }
        }
      }, 5000);
    }

    function prepareHomeDevicesPanel() {
      const authed =
        document.body.classList.contains('is-authenticated') || window.PUNCHCLOCK_AUTHENTICATED === true;
      if (!authed) return;
      const panel = document.getElementById('panel-devices');
      if (panel) {
        panel.classList.add('is-active');
        panel.removeAttribute('hidden');
      }
      startHomeDashboardLive();
      renderClients();
    }

    window.PunchclockHomeDevicesPanel = { prepare: prepareHomeDevicesPanel };

    function refreshAfterLogin() {
      if (!isConsoleAuthenticated()) return;
      forgetRemovedDashHash();
      bindConsoleHashNav();
      startHomeDashboardLive();
      const tab = currentConsoleTab || initialAuthenticatedDashTab();
      switchDashTab(tab);
    }

    function onConsoleAuthChanged() {
      // #1528 首頁面板裡的主控台也要跟著登入狀態切換（不寫網址 hash）
      if (!onConsolePage() && window.PUNCHCLOCK_CONSOLE_EMBEDDED !== true) return;
      if (isConsoleAuthenticated()) {
        refreshAfterLogin();
        return;
      }
      suppressConsoleHashWrite = true;
      try {
        switchDashTab(DEFAULT_CONSOLE_TAB);
      } finally {
        suppressConsoleHashWrite = false;
      }
    }

    window.addEventListener('punchclock:auth-changed', onConsoleAuthChanged);

    bindDashTabs();
    bindShowAllToggle();
    bindClientContainerFold();
    bindDeviceRemoveButtons();
    bindClientActionButtons();
    bindTaskSectionEvents();
    // #1964 BBS 鍵盤操控：↑↓ 選裝置、Enter/→ 展開收合、1–4 切分頁
    wireConsoleKeys({
      isAuthenticated: isConsoleAuthenticated,
      currentTab: () => currentConsoleTab,
      switchTab: (tabId) => switchDashTab(tabId),
      toggleCollapse: (clientId) => toggleCollapse(clientId)
    });
    bindConsoleHashNav();
    if (isConsoleAuthenticated()) {
      startHomeDashboardLive();
    }

    // 舊版曾把這幾個函式掛到 window 供 inline onclick 呼叫；現在改由事件委派處理，不再外露。
