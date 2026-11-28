import { addWindowSillHandheld } from './private-team-scene-room.js';
import { addLoungeFurnishings } from './private-team-scene-lounge.js';
import { createOfficeMusic, OFFICE_MUSIC_URL } from './private-team-scene-music.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildLoungeProps(ctx) {
  const {
    backZ,
    root,
    sillMugX,
    sillY,
    sillZ,
    texLoader,
    win,
    winBottom
  } = ctx;


  const windowSillHandheld = addWindowSillHandheld(root, sillY, sillZ, sillMugX);

  const loungeFurnishing = addLoungeFurnishings(root, texLoader, { backZ, winBottom });
  const vinylDisc = loungeFurnishing.vinylDisc;
  const vinylNotes = loungeFurnishing.vinylNotes;
  const vinylArm = loungeFurnishing.vinylArm;
  const vinylHint = loungeFurnishing.vinylHint;
  const vinylTurntable = loungeFurnishing.vinylTurntable;
  // 背景音樂：只有點唱片機（使用者手勢）才開始播，瀏覽器才不會擋。
  const officeMusic = createOfficeMusic({ win, url: OFFICE_MUSIC_URL });

  return {
    officeMusic,
    vinylArm,
    vinylDisc,
    vinylHint,
    vinylNotes,
    vinylTurntable,
    windowSillHandheld
  };
}
