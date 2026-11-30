import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  OFFICE_TV_YT_PLAYING,
  OFFICE_TV_YT_PAUSED,
  OFFICE_TV_YT_BUFFERING,
  OFFICE_TV_YT_ENDED,
  isOfficeTvYtOrigin,
  officeTvYtIsPlaying,
  parseOfficeTvYtMessage,
  officeTvYtCommandPayload,
  officeTvYtListeningPayload,
  bindOfficeTvYtIframe
} = await loadPublicModule('office-tv-yt-bridge.js');

test('只接受 YouTube 來源，並把播放與緩衝視為播放中', () => {
  assert.equal(isOfficeTvYtOrigin('https://www.youtube-nocookie.com'), true);
  assert.equal(isOfficeTvYtOrigin('https://www.youtube.com'), true);
  assert.equal(isOfficeTvYtOrigin('https://evil.example'), false);
  assert.equal(officeTvYtIsPlaying(OFFICE_TV_YT_PLAYING), true);
  assert.equal(officeTvYtIsPlaying(OFFICE_TV_YT_BUFFERING), true);
  assert.equal(officeTvYtIsPlaying(OFFICE_TV_YT_PAUSED), false);
  assert.equal(officeTvYtIsPlaying(OFFICE_TV_YT_ENDED), false);
});

test('能解析 onStateChange 與 infoDelivery', () => {
  assert.equal(parseOfficeTvYtMessage('{"event":"onStateChange","info":1}').state, 1);
  assert.equal(parseOfficeTvYtMessage({ event: 'infoDelivery', info: { playerState: 2 } }).state, 2);
  assert.equal(parseOfficeTvYtMessage('not-json'), null);
  assert.equal(parseOfficeTvYtMessage({ event: 'infoDelivery', info: {} }).state, null);
});

test('對 iframe 送 play／pause，並把狀態回傳', () => {
  const posts = [];
  const iframe = {
    contentWindow: {
      postMessage(msg, origin) { posts.push({ msg, origin }); }
    },
    listeners: {},
    addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); },
    removeEventListener(type, fn) {
      this.listeners[type] = (this.listeners[type] || []).filter((f) => f !== fn);
    }
  };
  const win = {
    listeners: {},
    addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); },
    removeEventListener(type, fn) {
      this.listeners[type] = (this.listeners[type] || []).filter((f) => f !== fn);
    }
  };
  const states = [];
  const player = bindOfficeTvYtIframe({
    iframe,
    win,
    onStateChange(s) { states.push(s); }
  });
  assert.ok(posts.some((p) => p.msg === officeTvYtListeningPayload(1)));
  player.play();
  player.pause();
  assert.ok(posts.some((p) => p.msg === officeTvYtCommandPayload('playVideo')));
  assert.ok(posts.some((p) => p.msg === officeTvYtCommandPayload('pauseVideo')));
  win.listeners.message[0]({
    origin: 'https://www.youtube-nocookie.com',
    source: iframe.contentWindow,
    data: JSON.stringify({ event: 'onStateChange', info: 1 })
  });
  win.listeners.message[0]({
    origin: 'https://evil.example',
    source: iframe.contentWindow,
    data: JSON.stringify({ event: 'onStateChange', info: 2 })
  });
  assert.deepEqual(states, [1]);
  player.destroy();
  assert.equal((win.listeners.message || []).length, 0);
});
