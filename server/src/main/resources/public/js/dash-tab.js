// 主控台的起始分頁。#1491 起只剩「裝置」「圖庫」，#1623 再拆出「關於我」；預設開「裝置」；網址 hash（#about、#gallery）仍可指定，
// 不還原上次記住的分頁。施工進度、簡報牆等已移除的 hash 一律改開預設分頁。
(function (root) {
  const ZONES = ['devices', 'about', 'gallery', 'private-gallery', 'accounts'];
  const DEFAULT_TAB = 'devices';
  const AUTH_ONLY = { devices: true, about: true, gallery: true, 'private-gallery': true, accounts: true };
  const REMOVED = { photos: true, system: true, roadmap: true };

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

  /**
   * 訪客每個分頁都要登入：不開任何分頁（tab 為空字串），畫面只顯示登入提示，
   * loginHintTab 是提示裡要寫的分頁名稱（網址指定的關於我／圖庫，其餘都是預設的裝置）。
   */
  function resolveGuestInitialDashTab(hash, search) {
    const fromHash = interpretDashTab(hash);
    if (fromHash && AUTH_ONLY[fromHash]) return { tab: '', loginHintTab: fromHash };
    const fromOpen = interpretDashTab(parseOpenFromSearch(search));
    if (fromOpen && AUTH_ONLY[fromOpen]) return { tab: '', loginHintTab: fromOpen };
    return { tab: '', loginHintTab: DEFAULT_TAB };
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
