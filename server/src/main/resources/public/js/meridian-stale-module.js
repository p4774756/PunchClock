/** 舊版快取的動態模組載入失敗時：短時間內只自動重新整理一次，否則請使用者按「重新整理」。 */
export const STALE_RELOAD_KEY = 'meridian-stale-reload';
export const STALE_RELOAD_WINDOW_MS = 20000;

export function isStaleModuleError(err) {
  const msg = String((err && err.message) || err || '');
  return /meridian-3d|meridian-qigong-anim|dynamically imported module|Importing a module script failed|Failed to fetch/i.test(msg);
}

export function decideStaleModuleRecovery(storage, now = Date.now()) {
  let last = 0;
  try { last = Number(storage && storage.getItem(STALE_RELOAD_KEY)) || 0; } catch (e) { last = 0; }
  if (!last || now - last > STALE_RELOAD_WINDOW_MS) {
    try { storage && storage.setItem(STALE_RELOAD_KEY, String(now)); } catch (e) { /* 略過 */ }
    return 'reload';
  }
  return 'prompt';
}
