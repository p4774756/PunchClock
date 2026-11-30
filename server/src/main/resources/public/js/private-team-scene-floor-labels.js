/**
 * 一樓／二樓的對話泡泡與文字標籤只畫在自己的樓層。
 * 特助泡泡在一樓關掉 depthTest（避免被牆和電視擋住），所以上二樓或進超時空時必須隱藏，
 * 不能靠深度測試被樓板擋住。
 */

/** @param {number} homeFloor 標籤所屬樓層（1 或 2）
 *  @param {number} currentFloor 目前樓層（1、2，超時空為 3）
 */
export function floorBoundLabelVisible(homeFloor, currentFloor) {
  const home = Number(homeFloor);
  const cur = Number(currentFloor);
  if (cur === 3) return false;
  return home === cur;
}

/** 目前用於樓層標籤的樓層：超時空開著時視為 3。 */
export function effectiveOfficeFloor(sceneState) {
  if (!sceneState) return 1;
  if (sceneState.pipelineOpen) return 3;
  const f = Number(sceneState.currentFloor);
  return f === 2 || f === 3 ? f : 1;
}

/** 特助一樓標籤：身體與畫卷仍可見；只有泡泡和「特助休息中」要跟樓層走。 */
export function okiStaffLabelFlags({ active, summoned, floor }) {
  const show = floorBoundLabelVisible(1, floor);
  const idle = !active && !summoned;
  return {
    restLabel: show && idle,
    bubble: show && !idle
  };
}
