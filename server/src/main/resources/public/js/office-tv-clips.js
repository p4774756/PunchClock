/** 一樓辦公室電視：只收官方頻道、已確認可嵌入的 YouTube 影片。 */

export const OFFICE_TV_CLIPS = [
  {
    id: '6n9ESFJTnHs',
    title: '《摩登時代》工廠場景',
    officialTitle: 'Charlie Chaplin - Factory Scene - Modern Times (1936)',
    channel: 'Charlie Chaplin 官方頻道',
    channelUrl: 'https://www.youtube.com/@TheChaplinFilms',
    whyOfficial: '卓別林官方頻道 TheChaplinFilms，著作權 Roy Export SAS'
  },
  {
    id: 'ZdvEGPt4s0Y',
    title: '《摩登時代》捲進機器',
    officialTitle: 'Charlie Chaplin Swallowed by a Factory Machine - Modern Times (1936)',
    channel: 'Charlie Chaplin 官方頻道',
    channelUrl: 'https://www.youtube.com/@TheChaplinFilms',
    whyOfficial: '卓別林官方頻道 TheChaplinFilms，著作權 Roy Export SAS'
  },
  {
    id: 'UwahG1s4dqI',
    title: '《摩登時代》餵食機',
    officialTitle: 'Charlie Chaplin - Feeding Machine - Modern Times',
    channel: 'Charlie Chaplin 官方頻道',
    channelUrl: 'https://www.youtube.com/@TheChaplinFilms',
    whyOfficial: '卓別林官方頻道 TheChaplinFilms，著作權 Roy Export SAS'
  },
  {
    id: 'GLeDdzGUTq0',
    title: '《摩登時代》預告',
    officialTitle: 'Charlie Chaplin - Modern Times (Trailer)',
    channel: 'Charlie Chaplin 官方頻道',
    channelUrl: 'https://www.youtube.com/@TheChaplinFilms',
    whyOfficial: '卓別林官方頻道 TheChaplinFilms，著作權 Roy Export SAS'
  },
  {
    id: 'KEWUDWYDdYs',
    title: '《少林足球》官方預告',
    officialTitle: 'Shaolin Soccer | Official Trailer (HD) - Stephen Chow, Wei Zhao | MIRAMAX',
    channel: 'Miramax',
    channelUrl: 'https://www.youtube.com/@miramax',
    whyOfficial: '美國發行商 Miramax 官方頻道'
  },
  {
    id: 'wmxPJS7CYZw',
    title: '《長江七號》官方預告',
    officialTitle: 'CJ7 | Official Trailer (2008)',
    channel: 'Sony Pictures Classics',
    channelUrl: 'https://www.youtube.com/@SonyPicturesClassics',
    whyOfficial: '美國發行商 Sony Pictures Classics 官方頻道'
  },
  {
    id: 'QOqo4sbzLCw',
    title: '《新喜劇之王》前導預告',
    officialTitle: '[前導預告]《新喜劇之王》(The New King of Comedy) 大年初一 豬多喜事',
    channel: '安樂影片 Edko Films',
    channelUrl: 'https://www.youtube.com/@edkofilms',
    whyOfficial: '香港發行商安樂影片官方頻道'
  },
  {
    id: 'QXlx0IgIGkQ',
    title: '《西遊降魔篇》預告',
    officialTitle: '周星馳《西游•降魔篇》新预告片 Journey To The West New Trailer',
    channel: '20th Century Studios Malaysia',
    channelUrl: 'https://www.youtube.com/@20thCenturyStudiosMY',
    whyOfficial: '20th Century Studios 馬來西亞官方頻道'
  }
];

const YT_ID_RE = /^[A-Za-z0-9_-]{11}$/;

export function sanitizeOfficeTvId(raw) {
  const id = raw == null ? '' : String(raw).trim();
  return YT_ID_RE.test(id) ? id : '';
}

export function officeTvEmbedUrl(id, opts) {
  const safe = sanitizeOfficeTvId(id);
  if (!safe) return '';
  let url = 'https://www.youtube-nocookie.com/embed/' + encodeURIComponent(safe)
    + '?rel=0&modestbranding=1&playsinline=1&enablejsapi=1';
  const origin = opts && opts.origin != null ? String(opts.origin).trim() : '';
  if (/^https?:\/\//i.test(origin)) {
    url += '&origin=' + encodeURIComponent(origin);
  }
  if (opts && opts.autoplay) url += '&autoplay=1';
  return url;
}

export function officeTvThumbUrl(id) {
  const safe = sanitizeOfficeTvId(id);
  if (!safe) return '';
  return 'https://i.ytimg.com/vi/' + encodeURIComponent(safe) + '/hqdefault.jpg';
}

export function officeTvWatchUrl(id) {
  const safe = sanitizeOfficeTvId(id);
  if (!safe) return '';
  return 'https://www.youtube.com/watch?v=' + encodeURIComponent(safe);
}

export function officeTvClipAt(index, list) {
  const clips = Array.isArray(list) && list.length ? list : OFFICE_TV_CLIPS;
  if (!clips.length) return null;
  const n = clips.length;
  const i = ((Number(index) || 0) % n + n) % n;
  return clips[i];
}

export function officeTvIndexAfter(index, delta, length) {
  const n = length == null ? OFFICE_TV_CLIPS.length : Number(length);
  if (!Number.isFinite(n) || n <= 0) return 0;
  const d = delta == null ? 0 : Number(delta);
  const cur = Number(index) || 0;
  return ((cur + d) % n + n) % n;
}

export function isOfficeTvOfficialId(id, list) {
  const safe = sanitizeOfficeTvId(id);
  if (!safe) return false;
  const clips = Array.isArray(list) && list.length ? list : OFFICE_TV_CLIPS;
  return clips.some((clip) => clip && clip.id === safe);
}
