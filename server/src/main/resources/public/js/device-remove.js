/**
 * #1970 裝置管理：管理員可直接移除任何裝置（含仍顯示在線的），不必等 5 分鐘變離線。
 * 決定標題列右側要畫哪一種移除按鈕，以及行內兩段確認的畫面。
 */

export const REMOVE_ATTR = 'data-device-remove';

function esc(s) {
  return String(s == null ? '' : s)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

/**
 * @param {{clientId: string, isConnected: boolean, isAdmin: boolean, confirming?: boolean}} opts
 * @returns {string} 按鈕 HTML；不該顯示時回空字串
 */
export function buildDeviceRemoveHtml(opts) {
  const o = opts || {};
  const id = esc(o.clientId);
  if (o.isAdmin) {
    if (o.confirming) {
      return '<span class="device-remove-confirm" role="group" aria-label="確認移除 ' + id + '">' +
        '<span class="device-remove-ask">確定移除？</span>' +
        '<button type="button" class="btn btn-ghost-danger device-remove-btn" ' + REMOVE_ATTR + '="confirm" data-client-id="' + id + '" title="立刻移除這台裝置並解除綁定">確定移除</button>' +
        '<button type="button" class="btn btn-ghost device-remove-btn" ' + REMOVE_ATTR + '="cancel" data-client-id="' + id + '">取消</button>' +
        '</span>';
    }
    return '<button type="button" class="btn btn-ghost-danger device-remove-btn" ' + REMOVE_ATTR + '="ask" data-client-id="' + id + '" title="立刻從伺服器移除這台裝置並解除綁定，不必等它離線">移除裝置</button>';
  }
  if (o.isConnected) return '';
  return '<button type="button" class="btn btn-ghost-danger" ' + REMOVE_ATTR + '="offline" data-client-id="' + id + '" title="移除離線設備紀錄">移除</button>';
}
