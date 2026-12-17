/**
 * #1926 裝置主控台分帳號：admin 預設只看自己的裝置，打開「顯示全部裝置」才看到其他帳號的裝置。
 * 一般帳號的清單已由伺服器過濾，這裡只負責 admin 的開關與所屬帳號標籤。
 */

export const ADMIN_USERNAME = 'admin';

export function deviceOwner(client) {
  const owner = client && typeof client.owner === 'string' ? client.owner.trim() : '';
  return owner || ADMIN_USERNAME;
}

/** 依登入身分與開關挑出要顯示的裝置。 */
export function visibleDevices(clients, opts) {
  const list = Array.isArray(clients) ? clients : [];
  const o = opts || {};
  if (!o.isAdmin) return list.slice();
  if (o.showAll) return list.slice();
  return list.filter((c) => deviceOwner(c) === ADMIN_USERNAME);
}

/** 其他帳號裝置的數量（開關旁提示用）。 */
export function otherAccountDeviceCount(clients) {
  return (Array.isArray(clients) ? clients : []).filter((c) => deviceOwner(c) !== ADMIN_USERNAME).length;
}

/** 只有 admin 打開全部裝置時，非 admin 的裝置才標所屬帳號。 */
export function ownerBadgeText(client, opts) {
  const o = opts || {};
  if (!o.isAdmin) return '';
  const owner = deviceOwner(client);
  return owner === ADMIN_USERNAME ? '' : owner;
}
