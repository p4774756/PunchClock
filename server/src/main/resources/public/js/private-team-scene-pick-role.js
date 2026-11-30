/**
 * 一樓／二樓點擊優先順序：與 three / 場景輸入分開，方便單元測試。
 */

/**
 * 一樓 clickables 射線命中（由近到遠的 pickRole）。
 * 掌機仍最優先（窗台區常被泡泡擋住）；留言板優先於窗景玻璃與秘書泡泡，
 * 避免靠窗側轉的留言板「有時點了沒反應」。
 */
export function preferOfficePickRole(roles) {
  const list = Array.isArray(roles) ? roles : [];
  let fallback = null;
  let hasJournal = false;
  let hasVinyl = false;
  let hasStairs = false;
  for (let i = 0; i < list.length; i++) {
    const role = list[i];
    if (!role) continue;
    if (role === 'handheld') return 'handheld';
    if (role === '2f:stairs') hasStairs = true;
    if (role === 'journal') hasJournal = true;
    if (role === 'vinyl') hasVinyl = true;
    if (!fallback) fallback = role;
  }
  // 旋轉梯在一樓房間裡，是上樓的入口；不要被後方的留言板或窗景搶走。
  if (hasStairs) return '2f:stairs';
  if (hasJournal) return 'journal';
  if (hasVinyl && fallback === 'secretary') return 'vinyl';
  return fallback || null;
}

/** 二樓道具（時鐘、書架、樓梯、超時空傳送門）。點這些時不要被模特身體的泛用命中搶走。 */
export const FLOOR2_PROP_ROLES = ['2f:bamboo-shelf', '2f:ziwu-clock', '2f:stairs', '2f:pipeline-portal'];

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

export function isFloor2PickRole(role) {
  return !!role && String(role).indexOf('2f:') === 0;
}

/** 旋轉梯建在一樓 root，連一樓與二樓；超時空不走樓梯。 */
export function isSharedStairRole(role) {
  return role === '2f:stairs';
}

/**
 * 只回傳目前所在樓層可點的角色。二樓地板／牆壁即使沒列在 clickables，
 * 一樓物件在二樓或超時空也不可點（含從樓梯開口「穿過」一樓的情況）。
 * floor：1 辦公室、2 經絡研習室、3 超時空。
 */
export function pickRoleForFloor(floor, role2, clickableRoles) {
  const n = Number(floor);
  if (n === 3) return null;
  const roles = Array.isArray(clickableRoles) ? clickableRoles : [];
  if (n === 2) {
    let clickable2f = null;
    for (let i = 0; i < roles.length; i++) {
      const role = roles[i];
      if (!isFloor2PickRole(role)) continue;
      if (isFloor2PropRole(role)) return preferFloor2PickRole(role2, role);
      if (!clickable2f) clickable2f = role;
    }
    return preferFloor2PickRole(role2, clickable2f);
  }
  const onlyOffice = [];
  for (let i = 0; i < roles.length; i++) {
    const role = roles[i];
    if (!role) continue;
    // 旋轉梯是一樓／二樓共用入口，一樓要點得到；其他 2f: 角色仍忽略。
    if (isFloor2PickRole(role) && !isSharedStairRole(role)) continue;
    onlyOffice.push(role);
  }
  return preferOfficePickRole(onlyOffice);
}
