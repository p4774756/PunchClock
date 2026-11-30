/**
 * 二樓點擊優先順序（#1053）：與 three / 場景輸入分開，方便單元測試。
 */

/** 二樓道具（時鐘、書架、樓梯）。點這些時不要被模特身體的泛用命中搶走。 */
export const FLOOR2_PROP_ROLES = ['2f:bamboo-shelf', '2f:ziwu-clock', '2f:stairs'];

export function isFloor2PropRole(role) {
  return FLOOR2_PROP_ROLES.indexOf(role) >= 0;
}

/**
 * 穴位仍最優先；其次是書架／時鐘／樓梯；最後才是 2f:girl（翻面）。
 * 點擊時兩邊都要算，不能因為模特身體先命中就跳過道具的 raycast。
 */
export function preferFloor2PickRole(role2, clickableRole) {
  if (role2 && String(role2).indexOf('2f:acu:') === 0) return role2;
  if (isFloor2PropRole(clickableRole)) return clickableRole;
  return role2 || clickableRole || null;
}
