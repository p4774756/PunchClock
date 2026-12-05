/**
 * 首頁水族箱跨裝置即時互動同步（#1234）。
 * 只同步「互動事件」（灑飼料、吐泡泡、逗魚、刷青苔）與同缸人數；魚的游動仍各自在本機算。
 * 後端不可用或瀏覽器沒有 EventSource 時完全降級成本機單機模式，不丟錯、不顯示任何東西。
 * #1235：feed 帶 foodType（flake／shrimp／algae）；另收共養魚缸的 tank（整缸狀態）與 notice（一行提示）。
 */

import {
  ALGAE_HIT_RADIUS, FOOD_TYPES, blowBubbles, cheerNearbyFish, dropFood, hitFish, pokeFish,
  scrubAlgae, spawnBubble, spawnHearts
} from './pixel-aquarium-sim.js';

export const STREAM_PATH = '/api/aquarium/stream';
export const EVENTS_PATH = '/api/aquarium/events';
/** #1360 潛水艇駕駛動作（claim／pose／release）。 */
export const SUB_PATH = '/api/aquarium/sub';
export const SYNC_TYPES = Object.freeze(['feed', 'bubble', 'poke', 'scrub']);
/** 各互動最短送出間隔（毫秒）；泡泡長按時約每 90ms 一次，降到 ~6/s。 */
export const SEND_MIN_GAP_MS = Object.freeze({ feed: 120, bubble: 160, poke: 120, scrub: 120 });
/** 全部類型合計每秒最多送幾次（伺服器上限是 8）。 */
export const SEND_MAX_PER_SECOND = 7;
export const RECONNECT_BASE_MS = 1000;
export const RECONNECT_MAX_MS = 30000;
/** 分頁隱藏多久後才斷線（短暫切換不要抖動人數）。 */
export const HIDDEN_GRACE_MS = 30000;

const CLIENT_ID_RE = /^[A-Za-z0-9_-]{8,64}$/;

export function isValidClientId(id) {
  return typeof id === 'string' && CLIENT_ID_RE.test(id);
}

/** 每個分頁隨機產生；只存在記憶體，不含個資。 */
export function generateClientId(win) {
  const c = win && win.crypto;
  if (c && typeof c.randomUUID === 'function') {
    try { return c.randomUUID(); } catch (_e) { /* fall through */ }
  }
  let out = '';
  if (c && typeof c.getRandomValues === 'function') {
    try {
      const buf = new Uint8Array(16);
      c.getRandomValues(buf);
      for (const b of buf) out += (b < 16 ? '0' : '') + b.toString(16);
      return out;
    } catch (_e) { /* fall through */ }
  }
  for (let i = 0; i < 24; i++) out += Math.floor(Math.random() * 36).toString(36);
  return out;
}

function clamp01(v) {
  const n = Number(v);
  if (!Number.isFinite(n)) return 0;
  return n < 0 ? 0 : n > 1 ? 1 : n;
}

/** 畫布座標 → 0..1 相對座標（手機與電腦尺寸不同也對得上）。 */
export function normalizePoint(x, y, width, height) {
  const w = Number(width) > 0 ? Number(width) : 1;
  const h = Number(height) > 0 ? Number(height) : 1;
  return {
    x: Math.round(clamp01(Number(x) / w) * 10000) / 10000,
    y: Math.round(clamp01(Number(y) / h) * 10000) / 10000
  };
}

/** 0..1 相對座標 → 本機畫布座標。 */
export function denormalizePoint(nx, ny, width, height) {
  return { x: clamp01(nx) * (Number(width) || 0), y: clamp01(ny) * (Number(height) || 0) };
}

/**
 * 解析伺服器推來的 action 事件；非法、未知類型、或是自己送出的（clientId 相同）回傳 null。
 */
export function parseRemoteAction(data, myClientId) {
  let o = data;
  if (typeof data === 'string') {
    try { o = JSON.parse(data); } catch (_e) { return null; }
  }
  if (!o || typeof o !== 'object') return null;
  if (!isValidClientId(o.clientId)) return null;
  if (myClientId && o.clientId === myClientId) return null;
  if (SYNC_TYPES.indexOf(o.type) < 0) return null;
  const x = Number(o.x);
  const y = Number(o.y);
  if (!Number.isFinite(x) || !Number.isFinite(y)) return null;
  const out = { clientId: o.clientId, type: o.type, x: clamp01(x), y: clamp01(y) };
  if (o.type === 'feed' && o.foodType != null) {
    out.foodType = FOOD_TYPES.indexOf(o.foodType) >= 0 ? o.foodType : 'flake';
  }
  return out;
}

/** #1235：SSE tank／notice 事件的 JSON 解析（壞資料回 null）。 */
export function parseJsonEvent(data) {
  let o = data;
  if (typeof data === 'string') {
    try { o = JSON.parse(data); } catch (_e) { return null; }
  }
  return o && typeof o === 'object' && !Array.isArray(o) ? o : null;
}

export function parseViewers(data) {
  let o = data;
  if (typeof data === 'string') {
    try { o = JSON.parse(data); } catch (_e) { return null; }
  }
  const n = o && Number(o.count);
  if (!Number.isFinite(n) || n < 0) return null;
  return Math.min(9999, Math.floor(n));
}

/** 同缸人數標：>= 2 才顯示，1 人時完全隱藏。 */
export function viewersBadgeState(count) {
  const n = Number(count);
  if (!Number.isFinite(n) || n < 2) return { visible: false, text: '' };
  return { visible: true, text: Math.floor(n) + ' 人同缸' };
}

export function applyViewersBadge(el, count) {
  if (!el) return viewersBadgeState(count);
  const state = viewersBadgeState(count);
  el.hidden = !state.visible;
  if (typeof el.setAttribute === 'function') {
    if (state.visible) el.setAttribute('aria-label', state.text);
    else if (typeof el.removeAttribute === 'function') el.removeAttribute('aria-label');
  }
  el.textContent = state.text;
  return state;
}

/** 節流：同類型最短間隔＋全部合計每秒上限；回傳 true 才該送出。 */
export function createSendThrottle(opts) {
  const o = opts || {};
  const gaps = o.minGapMs || SEND_MIN_GAP_MS;
  const maxPerSecond = o.maxPerSecond || SEND_MAX_PER_SECOND;
  const lastByType = Object.create(null);
  let recent = [];
  return {
    allow(type, now) {
      const t = Number(now);
      const gap = gaps[type] == null ? 120 : gaps[type];
      const last = lastByType[type];
      if (last != null && t - last < gap) return false;
      recent = recent.filter((s) => t - s < 1000);
      if (recent.length >= maxPerSecond) return false;
      lastByType[type] = t;
      recent.push(t);
      return true;
    },
    reset() {
      for (const k of Object.keys(lastByType)) delete lastByType[k];
      recent = [];
    }
  };
}

/** 指數退避（1s、2s、4s…最多 30s），加一點抖動避免大家同秒重連。 */
export function reconnectDelay(attempt, rand) {
  const a = Math.max(0, Math.floor(Number(attempt) || 0));
  const base = Math.min(RECONNECT_MAX_MS, RECONNECT_BASE_MS * Math.pow(2, Math.min(a, 10)));
  const r = typeof rand === 'function' ? rand() : Math.random();
  return Math.min(RECONNECT_MAX_MS, Math.round(base * (0.85 + 0.3 * r)));
}

function nearestFish(state, x, y, radius) {
  let best = null;
  let bestD = radius * radius;
  for (const f of state.fish || []) {
    const dx = f.cx - x;
    const dy = f.cy - y;
    const d = dx * dx + dy * dy;
    if (d <= bestD) { bestD = d; best = f; }
  }
  return best;
}

function nearestAlgae(state, x, y, radius) {
  let best = null;
  let bestD = radius * radius;
  for (const a of state.algae || []) {
    const dx = a.x - x;
    const dy = a.y - y;
    const d = dx * dx + dy * dy;
    if (d <= bestD) { bestD = d; best = a; }
  }
  return best;
}

/**
 * 在本機水族箱重播別人的互動（x、y 為本機畫布座標）。
 * 每台裝置的魚與青苔位置不同，所以逗魚／刷青苔找最近的目標，找不到就只播效果。
 * 回傳實際播放的動作名稱。
 */
export function applyRemoteAction(state, type, x, y, foodType) {
  if (!state || !state.layout) return null;
  switch (type) {
    case 'feed':
      dropFood(state, x, y, foodType == null ? 'flake' : foodType);
      return 'feed';
    case 'bubble':
      blowBubbles(state, x, y, 1);
      return 'bubble';
    case 'poke': {
      const fish = hitFish(state, x, y) || nearestFish(state, x, y, 36);
      if (fish) pokeFish(state, fish);
      else {
        spawnBubble(state, x, y, 1);
        spawnHearts(state, x, y, 2);
      }
      return 'poke';
    }
    case 'scrub': {
      const patch = nearestAlgae(state, x, y, ALGAE_HIT_RADIUS * 2.5);
      if (patch) scrubAlgae(state, patch);
      else {
        for (let k = 0; k < 4; k++) spawnBubble(state, x + (k - 1.5), y - 1, k % 3);
        spawnHearts(state, x, y, 3);
        cheerNearbyFish(state, x, y);
      }
      return 'scrub';
    }
    default:
      return null;
  }
}

/**
 * 連上 SSE 並提供 send()。
 * 選項：win、doc、fetchFn、EventSource（可注入）、clientId、onAction(ev)、onViewers(n)、
 *       now()（毫秒時鐘）、random()、setTimeout/clearTimeout（可注入）。
 */
export function mountAquariumSync(opts) {
  const o = opts || {};
  const win = o.win || null;
  const doc = o.doc || null;
  const ES = o.EventSource !== undefined ? o.EventSource : (win && win.EventSource) || null;
  const fetchFn = o.fetchFn || (win && typeof win.fetch === 'function' ? win.fetch.bind(win) : null);
  const clientId = isValidClientId(o.clientId) ? o.clientId : generateClientId(win);
  const setT = o.setTimeout || (win && win.setTimeout ? win.setTimeout.bind(win) : (typeof setTimeout === 'function' ? setTimeout : null));
  const clearT = o.clearTimeout || (win && win.clearTimeout ? win.clearTimeout.bind(win) : (typeof clearTimeout === 'function' ? clearTimeout : null));
  const nowFn = typeof o.now === 'function' ? o.now : () => Date.now();
  const onAction = typeof o.onAction === 'function' ? o.onAction : () => {};
  const onViewers = typeof o.onViewers === 'function' ? o.onViewers : () => {};
  const onTank = typeof o.onTank === 'function' ? o.onTank : null;
  const onNotice = typeof o.onNotice === 'function' ? o.onNotice : null;
  const onOpen = typeof o.onOpen === 'function' ? o.onOpen : null;
  const onSub = typeof o.onSub === 'function' ? o.onSub : null;
  const onClose = typeof o.onClose === 'function' ? o.onClose : null;
  /** #1235：餵食會記進全站共養成長，所以就算只有自己也要送（其他互動仍只在有人同缸時送）。 */
  const persistFeed = !!o.persistFeed;
  const throttle = createSendThrottle();
  const supported = typeof ES === 'function';

  let source = null;
  let connected = false;
  let viewers = 0;
  let attempt = 0;
  let reconnectTimer = 0;
  let hiddenTimer = 0;
  let paused = false;
  let destroyed = false;

  function setViewers(n) {
    if (viewers === n) return;
    viewers = n;
    try { onViewers(n); } catch (_e) { /* ignore */ }
  }

  function clearReconnect() {
    if (reconnectTimer && clearT) clearT(reconnectTimer);
    reconnectTimer = 0;
  }

  function closeSource() {
    if (source) {
      try { source.close(); } catch (_e) { /* ignore */ }
    }
    const wasConnected = connected;
    source = null;
    connected = false;
    setViewers(0);
    if (wasConnected && onClose) {
      try { onClose(); } catch (_e) { /* ignore */ }
    }
  }

  function scheduleReconnect() {
    if (destroyed || paused || reconnectTimer || !setT) return;
    const wait = reconnectDelay(attempt, o.random);
    attempt += 1;
    reconnectTimer = setT(() => {
      reconnectTimer = 0;
      connect();
    }, wait);
  }

  function connect() {
    if (!supported || destroyed || paused || source) return;
    let es;
    try {
      es = new ES(STREAM_PATH + '?clientId=' + encodeURIComponent(clientId));
    } catch (_e) {
      scheduleReconnect();
      return;
    }
    source = es;
    es.onopen = () => {
      if (source !== es) return;
      connected = true;
      attempt = 0;
      if (onOpen) {
        try { onOpen(); } catch (_e) { /* ignore */ }
      }
    };
    es.addEventListener('tank', (ev) => {
      if (source !== es || !onTank) return;
      const tank = parseJsonEvent(ev && ev.data);
      if (!tank) return;
      try { onTank(tank); } catch (_e) { /* ignore */ }
    });
    es.addEventListener('sub', (ev) => {
      if (source !== es || !onSub) return;
      const snap = parseJsonEvent(ev && ev.data);
      if (!snap) return;
      try { onSub(snap); } catch (_e) { /* ignore */ }
    });
    es.addEventListener('notice', (ev) => {
      if (source !== es || !onNotice) return;
      const n = parseJsonEvent(ev && ev.data);
      if (!n || typeof n.text !== 'string') return;
      try { onNotice(n); } catch (_e) { /* ignore */ }
    });
    es.addEventListener('viewers', (ev) => {
      if (source !== es) return;
      const n = parseViewers(ev && ev.data);
      if (n != null) setViewers(n);
    });
    es.addEventListener('action', (ev) => {
      if (source !== es) return;
      const action = parseRemoteAction(ev && ev.data, clientId);
      if (!action) return;
      try { onAction(action); } catch (_e) { /* 播放失敗不能影響連線 */ }
    });
    es.onerror = () => {
      if (source !== es) return;
      // 不依賴瀏覽器內建重連（遇到 4xx／5xx 會永久關閉）：自己關掉再指數退避。
      closeSource();
      scheduleReconnect();
    };
  }

  function pause() {
    paused = true;
    clearReconnect();
    closeSource();
  }

  function resume() {
    if (destroyed || !paused) return;
    paused = false;
    attempt = 0;
    connect();
  }

  function onVisibility() {
    if (!doc) return;
    if (doc.hidden) {
      if (hiddenTimer || !setT) return;
      hiddenTimer = setT(() => { hiddenTimer = 0; pause(); }, HIDDEN_GRACE_MS);
    } else {
      if (hiddenTimer && clearT) clearT(hiddenTimer);
      hiddenTimer = 0;
      resume();
    }
  }
  function onOffline() { pause(); }
  function onOnline() { if (!doc || !doc.hidden) resume(); }
  function onPageHide() { pause(); }
  function onPageShow() { if (!doc || !doc.hidden) resume(); }

  if (supported) {
    if (doc && typeof doc.addEventListener === 'function') doc.addEventListener('visibilitychange', onVisibility);
    if (win && typeof win.addEventListener === 'function') {
      win.addEventListener('offline', onOffline);
      win.addEventListener('online', onOnline);
      win.addEventListener('pagehide', onPageHide);
      win.addEventListener('pageshow', onPageShow);
    }
    connect();
  }

  return {
    clientId,
    supported,
    isConnected: () => connected,
    getViewers: () => viewers,
    /**
     * 本機互動送出：只在連線且有別人同缸時才送，且經節流。回傳是否真的發出。
     * extra.foodType（feed 專用）；persistFeed 時 feed 不論人數都送（記進共養成長）。
     */
    send(type, nx, ny, extra) {
      if (destroyed || !fetchFn) return false;
      if (SYNC_TYPES.indexOf(type) < 0) return false;
      const alwaysSend = persistFeed && type === 'feed';
      if (!alwaysSend && (!supported || !connected || viewers < 2)) return false;
      if (!throttle.allow(type, nowFn())) return false;
      const payload = { clientId, type, x: clamp01(nx), y: clamp01(ny) };
      if (type === 'feed' && extra && extra.foodType != null) {
        payload.foodType = FOOD_TYPES.indexOf(extra.foodType) >= 0 ? extra.foodType : 'flake';
      }
      const body = JSON.stringify(payload);
      try {
        const p = fetchFn(EVENTS_PATH, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body,
          keepalive: true
        });
        if (p && typeof p.catch === 'function') p.catch(() => {});
      } catch (_e) { /* 同步失敗也不影響本機互動 */ }
      return true;
    },
    /**
     * #1360 送出潛水艇駕駛動作；不經 send() 的人數與節流規則（節流由駕駛端控制器負責）。
     * 回傳 Promise<{status, body}|null>；連不上回 null。
     */
    sendSub(action, payload) {
      if (destroyed || !fetchFn) return Promise.resolve(null);
      const body = JSON.stringify({ ...(payload || {}), clientId, action });
      try {
        const p = fetchFn(SUB_PATH, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body,
          keepalive: true
        });
        if (!p || typeof p.then !== 'function') return Promise.resolve(null);
        return p.then((res) => {
          if (!res) return null;
          if (typeof res.json !== 'function') return { status: res.status, body: null };
          return res.json().then((b) => ({ status: res.status, body: b }), () => ({ status: res.status, body: null }));
        }, () => null);
      } catch (_e) {
        return Promise.resolve(null);
      }
    },
    destroy() {
      destroyed = true;
      clearReconnect();
      if (hiddenTimer && clearT) clearT(hiddenTimer);
      hiddenTimer = 0;
      closeSource();
      if (doc && typeof doc.removeEventListener === 'function') doc.removeEventListener('visibilitychange', onVisibility);
      if (win && typeof win.removeEventListener === 'function') {
        win.removeEventListener('offline', onOffline);
        win.removeEventListener('online', onOnline);
        win.removeEventListener('pagehide', onPageHide);
        win.removeEventListener('pageshow', onPageShow);
      }
    }
  };
}

export default {
  generateClientId, isValidClientId, normalizePoint, denormalizePoint, parseRemoteAction, parseJsonEvent,
  viewersBadgeState, createSendThrottle, reconnectDelay, applyRemoteAction, mountAquariumSync
};
