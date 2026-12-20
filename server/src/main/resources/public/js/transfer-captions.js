/**
 * 傳檔／上傳比較久時的「遊戲讀條＋吐槽」小語。純邏輯，方便單元測試。
 *
 * - 開始後未滿 5 秒：不顯示（短時間完成的傳輸保持乾淨）。
 * - 依進度分三段：0–39% 前段、40–79% 中段、80–99% 後段。
 * - 超過 30 秒：把兩句「傳超久彩蛋」混進目前階段的句子裡輪流出現。
 * - 每 9 秒換一句，不連續重複同一句。
 */

export const CAPTION_SHOW_AFTER_MS = 5000;
export const CAPTION_ROTATE_MS = 9000;
export const CAPTION_LONG_AFTER_MS = 30000;

export const EARLY_CAPTIONS = Object.freeze([
  '正在詠唱大型傳送術，請勿打斷施法…',
  '小兵已派出，正在把封包扛去前線',
  '偵測到大型 Boss 檔案，先喝瓶藍水再說',
  '提示：盯著進度條並不會讓傳輸速度 +1%'
]);

export const MID_CAPTIONS = Object.freeze([
  '已抵達中繼存檔點，趁現在可以去倒杯水',
  '進度條沒有卡死，它只是在回耐力',
  '經驗條穩定推進中，剩下那半條理論上差不多久',
  '伺服器正在爆氣連打，請勿拍打螢幕'
]);

export const LATE_CAPTIONS = Object.freeze([
  'Boss 殘血了！這次真的不會卡 99%',
  '終點傳送門已開啟，手先離開關閉鍵',
  '正在結算戰利品，馬上送達'
]);

export const LONG_CAPTIONS = Object.freeze([
  '讀條時間快超過一場團戰…要不要先轉轉肩膀伸展一下？',
  '還在跑，至少比以前 56K 撥接下載快一點'
]);

/** 進度百分比 → 階段名稱；不知道進度（null／undefined／NaN）當前段。 */
export function captionStage(percent) {
  const p = Number(percent);
  if (!Number.isFinite(p)) return 'early';
  if (p >= 80) return 'late';
  if (p >= 40) return 'mid';
  return 'early';
}

function stagePool(stage) {
  if (stage === 'late') return LATE_CAPTIONS;
  if (stage === 'mid') return MID_CAPTIONS;
  return EARLY_CAPTIONS;
}

/** 目前可用的句子：階段句子；滿 30 秒後在最後面接上彩蛋。 */
export function captionPool(percent, elapsedMs) {
  const pool = stagePool(captionStage(percent)).slice();
  if (elapsedMs >= CAPTION_LONG_AFTER_MS) pool.push(...LONG_CAPTIONS);
  return pool;
}

/** 建立一個輪播狀態（每個傳輸各自一個）。 */
export function createCaptionRotation() {
  return { slot: -1, text: '' };
}

/**
 * 依「已過時間」與「進度百分比」算出此刻要顯示的小語；未滿 5 秒回傳空字串。
 * 同一個 9 秒輪播格內句子固定；跨格或換階段時才換句，且不和上一句相同。
 */
export function nextCaption(state, percent, elapsedMs) {
  if (!(elapsedMs >= CAPTION_SHOW_AFTER_MS)) {
    state.slot = -1;
    state.text = '';
    return '';
  }
  const slot = Math.floor((elapsedMs - CAPTION_SHOW_AFTER_MS) / CAPTION_ROTATE_MS);
  const stage = captionStage(percent) + (elapsedMs >= CAPTION_LONG_AFTER_MS ? '+long' : '');
  const key = slot + ':' + stage;
  if (state.text && state.slot === key) return state.text;
  const pool = captionPool(percent, elapsedMs);
  let idx = slot % pool.length;
  if (pool[idx] === state.text && pool.length > 1) idx = (idx + 1) % pool.length;
  state.slot = key;
  state.text = pool[idx];
  return state.text;
}

/**
 * 建立上傳進度小幫手：綁在狀態文字下方的進度列與小語元素（元素不存在時安靜略過，方便測試替身）。
 *
 * els: { doc, win, bar, fill, text, caption }
 */
export function createUploadProgressUi(els) {
  const { doc, win } = els;
  const now = () => (win && win.performance && typeof win.performance.now === 'function'
    ? win.performance.now() : Date.now());
  const setTimer = (fn, ms) => (win && typeof win.setInterval === 'function' ? win.setInterval(fn, ms) : setInterval(fn, ms));
  const clearTimer = (id) => (win && typeof win.clearInterval === 'function' ? win.clearInterval(id) : clearInterval(id));
  let startedAt = 0;
  let loaded = 0;
  let total = 0;
  let timer = null;
  let rotation = createCaptionRotation();
  let active = false;

  function percent() {
    if (!(total > 0)) return 0;
    return Math.max(0, Math.min(100, Math.floor((loaded * 100) / total)));
  }

  function rateText(elapsed) {
    if (!(loaded > 0) || elapsed < 500) return '';
    const bps = loaded / (elapsed / 1000);
    if (bps < 1024) return Math.round(bps) + ' B/s';
    if (bps < 1024 * 1024) return (bps / 1024).toFixed(1) + ' KB/s';
    return (bps / (1024 * 1024)).toFixed(1) + ' MB/s';
  }

  function render() {
    if (!active) return;
    const elapsed = now() - startedAt;
    const p = percent();
    if (els.fill) els.fill.style.width = p + '%';
    if (els.bar) els.bar.setAttribute('aria-valuenow', String(p));
    if (els.text) {
      const rate = rateText(elapsed);
      els.text.textContent = p + '%' + (rate ? ' · ' + rate : '');
    }
    if (els.caption) {
      const line = nextCaption(rotation, p, elapsed);
      els.caption.textContent = line;
      els.caption.hidden = !line;
    }
  }

  function hide(el) { if (el) el.hidden = true; }
  function show(el) { if (el) el.hidden = false; }

  return {
    /** 開始一次上傳（多檔時整批算一次）。 */
    start(totalBytes) {
      active = true;
      startedAt = now();
      loaded = 0;
      total = Math.max(0, totalBytes || 0);
      rotation = createCaptionRotation();
      show(els.bar && els.bar.parentNode && els.bar.parentNode.classList
        && els.bar.parentNode.classList.contains && els.bar.parentNode.classList.contains('transfer-progress')
        ? els.bar.parentNode : els.bar);
      if (els.text) els.text.hidden = false;
      hide(els.caption);
      if (els.caption) els.caption.textContent = '';
      render();
      if (timer == null) timer = setTimer(render, 1000);
    },
    /** 更新已上傳位元組（整批累計）。 */
    update(loadedBytes, totalBytes) {
      if (!active) return;
      loaded = Math.max(loaded, loadedBytes || 0);
      if (totalBytes > 0) total = totalBytes;
      render();
    },
    /** 上傳結束（成功、失敗都一樣）：收起進度列與小語。 */
    stop() {
      active = false;
      if (timer != null) { clearTimer(timer); timer = null; }
      const wrap = els.bar && els.bar.parentNode && els.bar.parentNode.classList
        && els.bar.parentNode.classList.contains && els.bar.parentNode.classList.contains('transfer-progress')
        ? els.bar.parentNode : els.bar;
      hide(wrap);
      hide(els.caption);
      if (els.caption) els.caption.textContent = '';
      void doc;
    }
  };
}

/**
 * 以 XMLHttpRequest POST 表單，回報上傳進度；環境沒有 XMLHttpRequest 時退回 fetchFn。
 * 回傳值與 fetch Response 相容（ok／status／json()）。
 */
export function postFormWithProgress(win, url, body, headers, onProgress, fetchFallback) {
  const w = win || globalThis;
  if (typeof w.XMLHttpRequest !== 'function') {
    return fetchFallback(url, body);
  }
  return new Promise((resolve, reject) => {
    const xhr = new w.XMLHttpRequest();
    xhr.open('POST', url);
    xhr.withCredentials = true;
    for (const [k, v] of Object.entries(headers || {})) xhr.setRequestHeader(k, v);
    if (xhr.upload && typeof onProgress === 'function') {
      xhr.upload.onprogress = (e) => {
        if (e && e.lengthComputable) onProgress(e.loaded, e.total);
      };
    }
    xhr.onload = () => {
      const text = xhr.responseText || '';
      resolve({
        ok: xhr.status >= 200 && xhr.status < 300,
        status: xhr.status,
        json: async () => JSON.parse(text)
      });
    };
    xhr.onerror = () => reject(new Error('network error'));
    xhr.onabort = () => reject(new Error('aborted'));
    xhr.send(body);
  });
}
