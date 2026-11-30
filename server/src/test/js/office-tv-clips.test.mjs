import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const tv = await loadPublicModule('office-tv-clips.js');

const {
  OFFICE_TV_CLIPS,
  sanitizeOfficeTvId,
  officeTvEmbedUrl,
  officeTvThumbUrl,
  officeTvWatchUrl,
  officeTvClipAt,
  officeTvIndexAfter,
  isOfficeTvOfficialId
} = tv;

test('片單有 8 部、ID 合法且不重複', () => {
  assert.equal(OFFICE_TV_CLIPS.length, 8);
  const ids = OFFICE_TV_CLIPS.map((c) => c.id);
  assert.equal(new Set(ids).size, 8);
  for (const clip of OFFICE_TV_CLIPS) {
    assert.equal(sanitizeOfficeTvId(clip.id), clip.id);
    assert.ok(clip.title);
    assert.ok(clip.channel);
    assert.ok(clip.channelUrl.startsWith('https://www.youtube.com/'));
    assert.ok(clip.whyOfficial);
  }
});

test('只收已確認的官方頻道影片', () => {
  const expected = {
    '6n9ESFJTnHs': 'TheChaplinFilms',
    'ZdvEGPt4s0Y': 'TheChaplinFilms',
    'UwahG1s4dqI': 'TheChaplinFilms',
    'GLeDdzGUTq0': 'TheChaplinFilms',
    'KEWUDWYDdYs': 'miramax',
    'wmxPJS7CYZw': 'SonyPicturesClassics',
    'QOqo4sbzLCw': 'edkofilms',
    'QXlx0IgIGkQ': '20thCenturyStudiosMY'
  };
  for (const clip of OFFICE_TV_CLIPS) {
    assert.ok(isOfficeTvOfficialId(clip.id));
    assert.ok(
      clip.channelUrl.toLowerCase().includes(expected[clip.id].toLowerCase()),
      clip.id + ' channelUrl should be official: ' + clip.channelUrl
    );
  }
  assert.equal(isOfficeTvOfficialId('FtE9-o6dBEI'), false); // 非官方 Kung Fu Hustle
  assert.equal(isOfficeTvOfficialId('abcdefghijk'), false);
});

test('embed 只用 youtube-nocookie，而且不要自動播放', () => {
  const url = officeTvEmbedUrl('6n9ESFJTnHs');
  assert.equal(
    url,
    'https://www.youtube-nocookie.com/embed/6n9ESFJTnHs?rel=0&modestbranding=1&playsinline=1&enablejsapi=1'
  );
  assert.doesNotMatch(url, /autoplay=1/);
  const withOrigin = officeTvEmbedUrl('6n9ESFJTnHs', { origin: 'https://example.com' });
  assert.match(withOrigin, /enablejsapi=1/);
  assert.match(withOrigin, /origin=https%3A%2F%2Fexample.com/);
  const auto = officeTvEmbedUrl('6n9ESFJTnHs', { autoplay: true });
  assert.match(auto, /autoplay=1/);
  assert.match(auto, /youtube-nocookie\.com\/embed\/6n9ESFJTnHs/);
  assert.equal(officeTvEmbedUrl('bad'), '');
  assert.equal(officeTvEmbedUrl('https://www.youtube.com/watch?v=6n9ESFJTnHs'), '');
  assert.equal(officeTvThumbUrl('6n9ESFJTnHs'), 'https://i.ytimg.com/vi/6n9ESFJTnHs/hqdefault.jpg');
  assert.equal(officeTvWatchUrl('6n9ESFJTnHs'), 'https://www.youtube.com/watch?v=6n9ESFJTnHs');
});

test('上一則／下一則會循環', () => {
  assert.equal(officeTvIndexAfter(0, 1, 8), 1);
  assert.equal(officeTvIndexAfter(7, 1, 8), 0);
  assert.equal(officeTvIndexAfter(0, -1, 8), 7);
  assert.equal(officeTvClipAt(0).id, '6n9ESFJTnHs');
  assert.equal(officeTvClipAt(-1).id, 'QXlx0IgIGkQ');
});
