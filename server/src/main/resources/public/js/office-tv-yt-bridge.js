/** 控制牆上 YouTube iframe 的播放／暫停，並聽取真實播放狀態。 */

export const OFFICE_TV_YT_UNSTARTED = -1;
export const OFFICE_TV_YT_ENDED = 0;
export const OFFICE_TV_YT_PLAYING = 1;
export const OFFICE_TV_YT_PAUSED = 2;
export const OFFICE_TV_YT_BUFFERING = 3;
export const OFFICE_TV_YT_CUED = 5;

export const OFFICE_TV_YT_ORIGINS = [
  'https://www.youtube.com',
  'https://www.youtube-nocookie.com'
];

export function isOfficeTvYtOrigin(origin) {
  const s = origin == null ? '' : String(origin);
  if (!s) return false;
  for (let i = 0; i < OFFICE_TV_YT_ORIGINS.length; i += 1) {
    const o = OFFICE_TV_YT_ORIGINS[i];
    if (s === o) return true;
  }
  return false;
}

/** 播放中或緩衝中時，控制列應顯示「暫停」。 */
export function officeTvYtIsPlaying(state) {
  const n = Number(state);
  return n === OFFICE_TV_YT_PLAYING || n === OFFICE_TV_YT_BUFFERING;
}

export function parseOfficeTvYtMessage(raw) {
  let data = raw;
  if (typeof data === 'string') {
    const s = data.trim();
    if (!s || (s.charAt(0) !== '{' && s.charAt(0) !== '[')) return null;
    try {
      data = JSON.parse(s);
    } catch (_e) {
      return null;
    }
  }
  if (!data || typeof data !== 'object') return null;
  let state = null;
  if (data.event === 'onStateChange') {
    if (typeof data.info === 'number') state = data.info;
    else if (data.info && typeof data.info.playerState === 'number') state = data.info.playerState;
  } else if (
    (data.event === 'infoDelivery' || data.event === 'initialDelivery')
    && data.info
    && typeof data.info.playerState === 'number'
  ) {
    state = data.info.playerState;
  }
  return { event: data.event || '', state, raw: data };
}

export function officeTvYtCommandPayload(func, args) {
  return JSON.stringify({
    event: 'command',
    func: String(func || ''),
    args: Array.isArray(args) ? args : []
  });
}

export function officeTvYtListeningPayload(id) {
  return JSON.stringify({ event: 'listening', id: id == null ? 1 : id });
}

export function bindOfficeTvYtIframe(opts) {
  const iframe = opts && opts.iframe;
  const win = (opts && opts.win) || globalThis;
  const onStateChange = typeof (opts && opts.onStateChange) === 'function' ? opts.onStateChange : null;
  if (!iframe) {
    return { destroy() {}, play() {}, pause() {}, handshake() {} };
  }

  function post(payload) {
    try {
      if (iframe.contentWindow && typeof iframe.contentWindow.postMessage === 'function') {
        iframe.contentWindow.postMessage(payload, '*');
      }
    } catch (_e) { /* 跨網域尚未就緒時忽略 */ }
  }

  function handshake() {
    post(officeTvYtListeningPayload(1));
  }

  function onMessage(ev) {
    if (!ev || !isOfficeTvYtOrigin(ev.origin)) return;
    try {
      if (iframe.contentWindow && ev.source && ev.source !== iframe.contentWindow) return;
    } catch (_e) { /* 讀 source 失敗時仍嘗試解析 */ }
    const parsed = parseOfficeTvYtMessage(ev.data);
    if (parsed && parsed.state != null && onStateChange) onStateChange(parsed.state);
  }

  function onLoad() {
    handshake();
  }

  if (typeof iframe.addEventListener === 'function') iframe.addEventListener('load', onLoad);
  if (win && typeof win.addEventListener === 'function') win.addEventListener('message', onMessage);
  handshake();

  return {
    play() { post(officeTvYtCommandPayload('playVideo')); },
    pause() { post(officeTvYtCommandPayload('pauseVideo')); },
    handshake,
    destroy() {
      if (typeof iframe.removeEventListener === 'function') iframe.removeEventListener('load', onLoad);
      if (win && typeof win.removeEventListener === 'function') win.removeEventListener('message', onMessage);
    }
  };
}
