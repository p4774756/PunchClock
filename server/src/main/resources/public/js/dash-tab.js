// 主控台的起始分頁。#1290 起預設開「施工進度」；網址 hash（#devices 等）仍可指定，
// 不再還原上次記住的分頁，每次打開裝置管理都先看到施工進度。簡報牆移除後，舊的 photos 也改開預設分頁。
(function (root) {
  const ZONES = ['roadmap', 'devices', 'gallery'];
  const DEFAULT_TAB = 'roadmap';
  const AUTH_ONLY = { devices: true, gallery: true };
  const REMOVED = { photos: true, system: true };

  function normalizeDashTabToken(raw) {
    if (raw == null) return '';
    let token = String(raw).trim();
    if (!token) return '';
    if (token.charAt(0) === '#') token = token.slice(1).trim();
    while (token.charAt(0) === '/') token = token.slice(1);
    if (token.indexOf('panel-') === 0) token = token.slice('panel-'.length);
    let end = token.length;
    while (end > 0 && (token.charAt(end - 1) === '/' || token.charAt(end - 1) === '#')) end -= 1;
    token = token.slice(0, end).trim();
    const query = token.search(/[?&]/);
    if (query >= 0) token = token.slice(0, query);
    return token;
  }

  function interpretDashTab(raw) {
    const token = normalizeDashTabToken(raw);
    if (!token) return '';
    if (REMOVED[token]) return DEFAULT_TAB;
    if (ZONES.indexOf(token) >= 0) return token;
    return '';
  }

  function parseOpenFromSearch(search) {
    const raw = search == null ? '' : String(search);
    const qs = raw.startsWith('?') ? raw.slice(1) : raw;
    if (!qs) return '';
    try {
      return new URLSearchParams(qs).get('open') || '';
    } catch (e) {
      return '';
    }
  }

  function resolveInitialDashTab(_saved, hash, search) {
    const hashToken = normalizeDashTabToken(hash);
    if (hashToken) {
      const fromHash = interpretDashTab(hash);
      if (fromHash) return fromHash;
    }
    const openToken = normalizeDashTabToken(parseOpenFromSearch(search));
    if (openToken) {
      const fromOpen = interpretDashTab(openToken);
      if (fromOpen) return fromOpen;
    }
    return DEFAULT_TAB;
  }

  function isRemovedDashTab(raw) {
    return !!REMOVED[normalizeDashTabToken(raw)];
  }

  function isAuthOnlyDashTab(raw) {
    const token = normalizeDashTabToken(raw);
    return !!AUTH_ONLY[token];
  }

  /** 訪客僅能看施工進度；網址若在裝置／圖庫則改開預設並標示需登入的分頁名稱。 */
  function resolveGuestInitialDashTab(hash, search) {
    const hashToken = normalizeDashTabToken(hash);
    if (hashToken) {
      const fromHash = interpretDashTab(hash);
      if (fromHash && AUTH_ONLY[fromHash]) {
        return { tab: DEFAULT_TAB, loginHintTab: fromHash };
      }
      if (fromHash === DEFAULT_TAB) {
        return { tab: DEFAULT_TAB, loginHintTab: '' };
      }
    }
    const openToken = normalizeDashTabToken(parseOpenFromSearch(search));
    if (openToken) {
      const fromOpen = interpretDashTab(openToken);
      if (fromOpen && AUTH_ONLY[fromOpen]) {
        return { tab: DEFAULT_TAB, loginHintTab: fromOpen };
      }
      if (fromOpen === DEFAULT_TAB) {
        return { tab: DEFAULT_TAB, loginHintTab: '' };
      }
    }
    return { tab: DEFAULT_TAB, loginHintTab: '' };
  }

  function buildConsoleLoginNextPath(hash) {
    const hashToken = normalizeDashTabToken(hash);
    if (hashToken && AUTH_ONLY[hashToken]) {
      return '/console#' + hashToken;
    }
    return '/console';
  }

  function buildConsoleLoginHref(hash) {
    return '/login?next=' + encodeURIComponent(buildConsoleLoginNextPath(hash));
  }

  root.PunchclockDashTab = {
    zones: ZONES,
    defaultTab: DEFAULT_TAB,
    normalizeDashTabToken: normalizeDashTabToken,
    resolveInitialDashTab: resolveInitialDashTab,
    resolveGuestInitialDashTab: resolveGuestInitialDashTab,
    isAuthOnlyDashTab: isAuthOnlyDashTab,
    isRemovedDashTab: isRemovedDashTab,
    buildConsoleLoginNextPath: buildConsoleLoginNextPath,
    buildConsoleLoginHref: buildConsoleLoginHref
  };
})(typeof globalThis !== 'undefined' ? globalThis : this);
