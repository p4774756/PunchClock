import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  PRIVATE_TEAM_SCENE_TARGET_FPS,
  privateTeamSceneFrameIntervalMs,
  privateTeamSceneRenderDue,
  privateTeamSceneAnimationPaused
} = await loadPublicModule('private-team-scene-controls.js');

const { HOLOGRAM_HUD_REDRAW_MS, shouldRedrawHologramHud } = await loadPublicModule(
  'private-team-scene-room.js'
);

test('場景目標幀間隔為 60 FPS', () => {
  assert.equal(PRIVATE_TEAM_SCENE_TARGET_FPS, 60);
  assert.ok(Math.abs(privateTeamSceneFrameIntervalMs() - 1000 / 60) < 1e-9);
});

test('privateTeamSceneRenderDue 依上次 render 時刻節流', () => {
  const base = 1000;
  const step = privateTeamSceneFrameIntervalMs();
  assert.equal(privateTeamSceneRenderDue(0, base), true);
  assert.equal(privateTeamSceneRenderDue(base, base + 10), false);
  assert.equal(privateTeamSceneRenderDue(base, base + step + 0.01), true);
  assert.equal(privateTeamSceneRenderDue(base, base + 1), false);
});

test('modal 與分頁 hidden 合取暫停', () => {
  assert.equal(privateTeamSceneAnimationPaused(false, false), false);
  assert.equal(privateTeamSceneAnimationPaused(true, false), true);
  assert.equal(privateTeamSceneAnimationPaused(false, true), true);
  assert.equal(privateTeamSceneAnimationPaused(true, true), true);
});

test('全息 HUD 貼圖重繪節流約每秒', () => {
  assert.equal(HOLOGRAM_HUD_REDRAW_MS, 1000);
  assert.equal(shouldRedrawHologramHud(0, 200), true);
  assert.equal(shouldRedrawHologramHud(100, 500), false);
  assert.equal(shouldRedrawHologramHud(100, 1101), true);
});
const {
  PRIVATE_TEAM_SCENE_IDLE_FPS,
  PRIVATE_TEAM_SCENE_IDLE_MS,
  PRIVATE_TEAM_SCENE_HOLD_MS,
  PRIVATE_TEAM_WINDOW_OVERLAY_FPS,
  PRIVATE_TEAM_SCENE_MOBILE_PIXEL_RATIO_CAP,
  PRIVATE_TEAM_SCENE_DESKTOP_PIXEL_RATIO_CAP,
  privateTeamSceneIdlePhase,
  privateTeamSceneTargetFpsForPhase,
  privateTeamSceneShouldRender,
  privateTeamWindowOverlayDue,
  privateTeamSceneIsCoarseOrNarrow,
  privateTeamSceneAntialiasEnabled,
  privateTeamScenePixelRatio
} = await loadPublicModule('private-team-scene-controls.js');

test('前景閒置先降到 30fps，再久改成 hold', () => {
  assert.equal(PRIVATE_TEAM_SCENE_IDLE_FPS, 30);
  assert.equal(privateTeamSceneIdlePhase(0), 'active');
  assert.equal(privateTeamSceneIdlePhase(PRIVATE_TEAM_SCENE_IDLE_MS - 1), 'active');
  assert.equal(privateTeamSceneIdlePhase(PRIVATE_TEAM_SCENE_IDLE_MS), 'idle');
  assert.equal(privateTeamSceneIdlePhase(PRIVATE_TEAM_SCENE_HOLD_MS - 1), 'idle');
  assert.equal(privateTeamSceneIdlePhase(PRIVATE_TEAM_SCENE_HOLD_MS), 'hold');
  assert.equal(privateTeamSceneTargetFpsForPhase('active'), 60);
  assert.equal(privateTeamSceneTargetFpsForPhase('idle'), 30);
  assert.equal(privateTeamSceneTargetFpsForPhase('hold'), 30);
});

test('hold 階段沒有髒標記或必須播放的動畫就不畫', () => {
  const now = 20_000;
  assert.equal(
    privateTeamSceneShouldRender({ phase: 'hold', dirty: false, mustShow: false, lastRenderMs: now - 1000, now }),
    false
  );
  assert.equal(
    privateTeamSceneShouldRender({ phase: 'hold', dirty: true, mustShow: false, lastRenderMs: now - 1, now }),
    true
  );
  assert.equal(
    privateTeamSceneShouldRender({ phase: 'hold', dirty: false, mustShow: true, lastRenderMs: now, now: now + 10 }),
    false
  );
  assert.equal(
    privateTeamSceneShouldRender({
      phase: 'hold',
      dirty: false,
      mustShow: true,
      lastRenderMs: now,
      now: now + 1000 / PRIVATE_TEAM_SCENE_IDLE_FPS + 1
    }),
    true
  );
});

test('hidden 或浮窗暫停時不畫', () => {
  assert.equal(privateTeamSceneShouldRender({ phase: 'active', hidden: true, lastRenderMs: 0, now: 1000 }), false);
  assert.equal(privateTeamSceneShouldRender({ phase: 'active', paused: true, lastRenderMs: 0, now: 1000 }), false);
  assert.equal(privateTeamSceneShouldRender({ phase: 'active', lastRenderMs: 0, now: 1000 }), true);
});

test('窗外燈塔／飛機貼圖約 12fps 才需要重傳', () => {
  assert.equal(PRIVATE_TEAM_WINDOW_OVERLAY_FPS, 12);
  const step = 1000 / 12;
  assert.equal(privateTeamWindowOverlayDue(1000, 1000 + 10), false);
  assert.equal(privateTeamWindowOverlayDue(1000, 1000 + step + 0.01), true);
});

test('窄螢幕或觸控關閉抗鋸齒，pixelRatio 上限 1.25', () => {
  assert.equal(PRIVATE_TEAM_SCENE_MOBILE_PIXEL_RATIO_CAP, 1.25);
  assert.equal(PRIVATE_TEAM_SCENE_DESKTOP_PIXEL_RATIO_CAP, 2);
  const desktop = { innerWidth: 1440, devicePixelRatio: 2, matchMedia: () => ({ matches: false }) };
  const phone = { innerWidth: 393, devicePixelRatio: 2.75, matchMedia: () => ({ matches: true }) };
  const narrow = { innerWidth: 412, devicePixelRatio: 3, matchMedia: () => ({ matches: false }) };
  assert.equal(privateTeamSceneIsCoarseOrNarrow(desktop), false);
  assert.equal(privateTeamSceneAntialiasEnabled(desktop), true);
  assert.equal(privateTeamScenePixelRatio(desktop), 2);
  assert.equal(privateTeamSceneAntialiasEnabled(phone), false);
  assert.equal(privateTeamScenePixelRatio(phone), 1.25);
  assert.equal(privateTeamSceneAntialiasEnabled(narrow), false);
  assert.equal(privateTeamScenePixelRatio(narrow), 1.25);
});
