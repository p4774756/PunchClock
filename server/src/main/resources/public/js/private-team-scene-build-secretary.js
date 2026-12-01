import * as THREE from './vendor/three.module.min.js';
import { DIVE_GEOM_DEFAULTS, DIVE_SPRITE_URLS, DIVE_TOWEL_OFFSET, diveEnterMsBeforeSwim, diveExitTotalMs, diveIsUnderwater, isDiveSwimPhase, secretaryDiveStateAt } from './private-team-scene-dive.js';
import { DESK_CHAIR_SPRITE_HEIGHT, DESK_CHAIR_SPRITE_URL, SWIM_SPRITE_HEIGHT, applySwimMovement, defaultSwimBounds, secretarySwimSpriteUrl, secretarySwimSpriteUrlsForOutfit, shouldParkDeskChair, swimBobY, swimFlipFromVelocity, swimLookTarget, swimStrokeFrame } from './private-team-scene-swim.js';
import { createDiveFx } from './private-team-scene-dive-fx.js';
import { SECRETARY_SPRITE_URL_IDLE, SECRETARY_WAVE_MS, SECRETARY_YEAH_MS, SECRETARY_SPRITE_HEIGHT, secretaryCelebrateFrameUrlAt, secretaryTypingDisplayUrl, shouldIgnoreStandbyIdleSpriteUpdate, isStandbyTigerStatus, secretaryTubFallbackUrlForStatus, isSecretarySofaSpriteUrl, secretaryLoungeSafeSpriteUrl, secretarySpritePackForOutfit, secretaryCelebrateStepsForOutfit, secretaryStandbyIdleUrlsForOutfit, secretaryDanceDurationMsForSteps, secretaryEquivalentSpriteUrl, secretaryOutfitPreloadUrls, parseSecretaryOutfitId } from './private-team-scene-secretary.js';
import { softShadowTexture, spriteAspectFromTexture, applyUnderwaterTint, stripUnderwaterTint, UNDERWATER_TINT_FADE_DESK } from './private-team-scene-room.js';
import {
  SECRETARY_DESK_LEGS_URL,
  secretaryDeskLegsShouldShow,
  secretaryDeskLegsLayout
} from './private-team-scene-desk-legs.js';
import { SECRETARY_TUB_POSITION, SECRETARY_TUB_SCALE, SECRETARY_TUB_ROOT_Y, SECRETARY_SOFA_POSITION, SECRETARY_SHADOW_TUB, SECRETARY_SOFA_ROTATION_Y, secretarySofaShadowLocal, SECRETARY_BUBBLE_TUB, SECRETARY_BUBBLE_SOFA, secretaryAtLoungePose, secretarySofaPlacementForOutfit } from './private-team-scene-lounge.js';
import { buildFloorAquarium, addSecretaryBathLegs, PRIVATE_TEAM_BATH_LEGS_VISIBLE, applyTubFloorAquariumPeek, createFloorAquariumLights, revealFloorAquarium } from './private-team-scene-aquarium.js';
import { effectiveOfficeFloor, floorBoundLabelVisible } from './private-team-scene-floor-labels.js';

/** 由 private-team-scene.js 拆出（OKI-232）：不改行為，只搬位置。 */
export function buildSecretary(ctx) {
  const {
    WATER_Y,
    bubble,
    clickables,
    onDiveChange,
    root,
    sceneState,
    secretaryBubbleX,
    tubFloor,
    tubLinings,
    waterYUniform
  } = ctx;


  const secretaryRoot = new THREE.Group();
  secretaryRoot.position.set(SECRETARY_TUB_POSITION.x, SECRETARY_TUB_ROOT_Y, SECRETARY_TUB_POSITION.z);
  secretaryRoot.scale.set(SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE);
  root.add(secretaryRoot);

  const shadowMat = new THREE.MeshBasicMaterial({
    map: softShadowTexture(),
    transparent: true,
    depthWrite: false
  });
  const shadow = new THREE.Mesh(new THREE.PlaneGeometry(1.16, 0.6), shadowMat);
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.set(SECRETARY_SHADOW_TUB.x, SECRETARY_SHADOW_TUB.y, SECRETARY_SHADOW_TUB.z);
  shadow.renderOrder = 1;
  secretaryRoot.add(shadow);
  addSecretaryBathLegs(secretaryRoot);
  const bathLegsGroup = secretaryRoot.getObjectByName('secretaryBathLegs');
  function setSecretaryBubbleWanted(on) {
    if (!bubble) return;
    bubble.userData.wanted = !!on;
    bubble.visible = !!on && floorBoundLabelVisible(1, effectiveOfficeFloor(sceneState));
  }
  sceneState.setSecretaryBubbleWanted = setSecretaryBubbleWanted;

  sceneState.floorAquariumState = null;

  let secretarySofaSpriteOk = false;
  sceneState.secretaryInLoungePose = false;
  sceneState.syncSecretaryPlacement = () => {};

  sceneState.secretarySprite = null;
  const spriteBaseY = SECRETARY_SPRITE_HEIGHT / 2 + 0.02;
  sceneState.spriteAnimMode = 'idle';
  sceneState.statusBaseUrl = SECRETARY_SPRITE_URL_IDLE;
  sceneState.typingShowB = false;
  sceneState.lastTypingFlipMs = 0;
  sceneState.overlayActive = null;
  let overlayPending = null;
  sceneState.dancePlayback = null;
  sceneState.divePlayback = null;
  let diveFx = null;
  sceneState.tigerStatus = '待命中';
  sceneState.standbySinceMs = performance.now();
  sceneState.lastIdleRotateMs = null;
  sceneState.lastIdleDanceMs = null;
  sceneState.danceDisplayFrame = -1;
  let currentSpriteUrl = '';
  let desiredSpriteUrl = '';
  let spriteLoadSeq = 0;
  const loader = new THREE.TextureLoader();

  const deskLegsLayout0 = secretaryDeskLegsLayout(SECRETARY_SPRITE_HEIGHT, SECRETARY_SPRITE_HEIGHT / 2 + 0.02);
  const deskLegsMat = new THREE.MeshBasicMaterial({
    transparent: true,
    alphaTest: 0.02,
    depthWrite: false,
    // depthTest 由 syncSecretaryDeskLegs 依鏡頭高度切換：一樓俯視關閉，以免坑底擋住小腿。
    depthTest: true,
    side: THREE.DoubleSide
  });
  const deskLegsMesh = new THREE.Mesh(
    new THREE.PlaneGeometry(deskLegsLayout0.width, deskLegsLayout0.height),
    deskLegsMat
  );
  deskLegsMesh.name = 'secretaryDeskLegs';
  deskLegsMesh.position.set(deskLegsLayout0.x, deskLegsLayout0.y, 0);
  deskLegsMesh.renderOrder = 1;
  deskLegsMesh.visible = false;
  deskLegsMesh.frustumCulled = false;
  secretaryRoot.add(deskLegsMesh);
  loader.load(SECRETARY_DESK_LEGS_URL, (tex) => {
    tex.colorSpace = THREE.SRGBColorSpace;
    tex.premultiplyAlpha = true;
    deskLegsMat.map = tex;
    deskLegsMat.needsUpdate = true;
    applyUnderwaterTint(deskLegsMat, waterYUniform, UNDERWATER_TINT_FADE_DESK);
    sceneState.renderDirty = true;
  }, undefined, () => {});

  function refreshDeskLegsVisible() {
    const show = secretaryDeskLegsShouldShow({
      inLoungePose: !!sceneState.secretaryInLoungePose,
      divePlayback: !!sceneState.divePlayback,
      // 工作中回到水池時不是桌邊坐姿，不要顯示會穿出池緣的椅腳與小腿（#1082）。
      inPoolPose: !sceneState.secretaryInLoungePose && !sceneState.divePlayback
    });
    deskLegsMesh.visible = show;
    if (show && deskLegsMat.map && !deskLegsMat.onBeforeCompile) {
      applyUnderwaterTint(deskLegsMat, waterYUniform, UNDERWATER_TINT_FADE_DESK);
    }
  }


  sceneState.secretaryOutfitId = 'default';
  sceneState.secretaryPack = secretarySpritePackForOutfit('default');
  sceneState.secretaryCelebrateSteps = secretaryCelebrateStepsForOutfit('default');
  let secretaryStandbyIdleUrls = secretaryStandbyIdleUrlsForOutfit('default');
  sceneState.secretaryDanceDurationMs = secretaryDanceDurationMsForSteps(sceneState.secretaryCelebrateSteps);

  function preloadSecretaryOutfitUrls(outfitId) {
    const urls = secretaryOutfitPreloadUrls(outfitId);
    for (let i = 0; i < urls.length; i++) {
      const url = urls[i];
      if (url) loader.load(url, () => {}, undefined, () => {});
    }
  }
  preloadSecretaryOutfitUrls('stage');

  // OKI-234：跳水專用貼圖先載好，按下跳水時才不會閃一下舊圖。
  let diveSpritesPrimed = false;
  function primeDiveSprites() {
    if (diveSpritesPrimed) return;
    diveSpritesPrimed = true;
    const keys = Object.keys(DIVE_SPRITE_URLS);
    for (let i = 0; i < keys.length; i++) {
      loader.load(DIVE_SPRITE_URLS[keys[i]], () => {}, undefined, () => {});
    }
    const swimUrls = secretarySwimSpriteUrlsForOutfit(sceneState.secretaryOutfitId).concat(
      secretarySwimSpriteUrlsForOutfit(sceneState.secretaryOutfitId === 'stage' ? 'default' : 'stage')
    );
    swimUrls.push(DESK_CHAIR_SPRITE_URL);
    const seen = new Set();
    for (let i = 0; i < swimUrls.length; i++) {
      if (!swimUrls[i] || seen.has(swimUrls[i])) continue;
      seen.add(swimUrls[i]);
      loader.load(swimUrls[i], () => {}, undefined, () => {});
    }
  }

  let secretaryCelebrateFramesPrimed = false;
  let secretaryStandbyIdleFramesPrimed = false;

  function preloadSecretaryCelebrateFrames() {
    const seen = new Set();
    for (let i = 0; i < sceneState.secretaryCelebrateSteps.length; i++) {
      const step = sceneState.secretaryCelebrateSteps[i];
      if (step.kind !== 'frame') continue;
      const url = step.url;
      if (!url || seen.has(url)) continue;
      seen.add(url);
      loader.load(url, () => {}, undefined, () => {});
    }
  }

  function preloadSecretaryStandbyIdleFrames() {
    for (let i = 0; i < secretaryStandbyIdleUrls.length; i++) {
      const url = secretaryStandbyIdleUrls[i];
      if (url) loader.load(url, () => {}, undefined, () => {});
    }
  }

  function primeSecretaryCelebrateFramesIfNeeded() {
    if (secretaryCelebrateFramesPrimed) return;
    secretaryCelebrateFramesPrimed = true;
    preloadSecretaryCelebrateFrames();
  }

  function primeSecretaryStandbyIdleFramesIfNeeded() {
    if (secretaryStandbyIdleFramesPrimed) return;
    secretaryStandbyIdleFramesPrimed = true;
    preloadSecretaryStandbyIdleFrames();
  }

  function refreshPoseAnimMode() {
    sceneState.spriteAnimMode = spriteAnimModeForUrl(sceneState.statusBaseUrl);
  }

  function resolveRestSpriteUrl() {
    return secretaryTypingDisplayUrl(sceneState.statusBaseUrl, sceneState.typingShowB, sceneState.reducedMotion, sceneState.secretaryPack);
  }

  function applySecretarySpriteUrl(url) {
    const next = url == null ? '' : String(url).trim();
    if (!next || next === desiredSpriteUrl) return;
    desiredSpriteUrl = next;
    const seq = ++spriteLoadSeq;
    loader.load(
      next,
      (tex) => {
        if (seq !== spriteLoadSeq || desiredSpriteUrl !== next) {
          disposeUnusedSpriteTexture(tex);
          return;
        }
        if (isSecretarySofaSpriteUrl(next)) {
          secretarySofaSpriteOk = true;
        }
        if (sceneState.secretarySprite) retextureSecretarySprite(tex, next);
        else mountSecretarySprite(tex, next);
        sceneState.syncSecretaryPlacement();
      },
      undefined,
      () => {
        if (seq !== spriteLoadSeq) return;
        desiredSpriteUrl = currentSpriteUrl;
        if (isSecretarySofaSpriteUrl(next)) {
          secretarySofaSpriteOk = false;
          const fallback = secretaryTubFallbackUrlForStatus(sceneState.tigerStatus, sceneState.secretaryPack);
          if (fallback && fallback !== next) {
            applySecretarySpriteUrl(fallback);
            return;
          }
        }
        if (sceneState.secretaryOutfitId === 'stage') {
          const fallback = secretaryEquivalentSpriteUrl(next, 'default');
          if (fallback && fallback !== next) {
            applySecretarySpriteUrl(fallback);
            return;
          }
        }
        sceneState.syncSecretaryPlacement();
      }
    );
  }

  function refreshSecretaryDisplay() {
    if (sceneState.dancePlayback || sceneState.divePlayback) return;
    if (sceneState.overlayActive) {
      applySecretarySpriteUrl(sceneState.overlayActive.url);
      return;
    }
    applySecretarySpriteUrl(resolveRestSpriteUrl());
  }

  function stopSecretaryDance() {
    sceneState.dancePlayback = null;
    sceneState.danceDisplayFrame = -1;
    refreshSecretaryDisplay();
    sceneState.syncSecretaryPlacement();
  }

  function playSecretaryDance(now) {
    if (sceneState.reducedMotion) return;
    sceneState.renderDirty = true;
    if (typeof sceneState.startLoop === 'function') sceneState.startLoop();
    primeSecretaryCelebrateFramesIfNeeded();
    const t = Number.isFinite(now) ? now : performance.now();
    sceneState.overlayActive = null;
    overlayPending = null;
    sceneState.dancePlayback = { startMs: t };
    sceneState.syncSecretaryPlacement();
    sceneState.danceDisplayFrame = -1;
    const url = secretaryCelebrateFrameUrlAt(0, sceneState.secretaryCelebrateSteps);
    if (url) applySecretarySpriteUrl(url);
  }

  // OKI-1085：水族箱的燈在開場就放進場景（亮度 0），開場暖機時一起編譯 shader；
  // 之後建水族箱不再改變燈光數量，房間其他材質不必重編，第一次看水池就不會卡住。
  const floorAquariumLights = createFloorAquariumLights(root);

  function prebuildFloorAquarium() {
    if (sceneState.floorAquariumState) return sceneState.floorAquariumState;
    if (!sceneState.floorAquariumPrebuilt) {
      const st = buildFloorAquarium(root, WATER_Y, { lights: floorAquariumLights, hidden: true });
      const octopusGroup = st && st.octopus && st.octopus.group;
      if (octopusGroup && clickables.indexOf(octopusGroup) === -1) {
        clickables.push(octopusGroup);
      }
      // 池底變半透明（看得到下面的水族箱）要換 shader；先用一個藏起來的同款材質一起預編譯。
      if (tubFloor && tubFloor.material && typeof tubFloor.material.clone === 'function') {
        const probeMat = tubFloor.material.clone();
        applyTubFloorAquariumPeek({ material: probeMat });
        const probe = new THREE.Mesh(tubFloor.geometry, probeMat);
        probe.name = 'aquariumPeekShaderProbe';
        probe.visible = false;
        st.group.add(probe);
      }
      sceneState.floorAquariumPrebuilt = st;
    }
    return sceneState.floorAquariumPrebuilt;
  }

  function buildFloorAquariumNow() {
    if (sceneState.floorAquariumState) return sceneState.floorAquariumState;
    const st = revealFloorAquarium(prebuildFloorAquarium());
    applyTubFloorAquariumPeek(tubFloor);
    // 透明度改了要讓 three.js 換成半透明版 shader（已預編譯，直接從快取拿）。
    if (tubFloor && tubFloor.material) tubFloor.material.needsUpdate = true;
    for (let li = 0; li < tubLinings.length; li++) tubLinings[li].visible = false;
    sceneState.floorAquariumPrebuilt = null;
    sceneState.floorAquariumState = st;
    if (typeof sceneState.markSceneDirty === 'function') sceneState.markSceneDirty();
    return st;
  }

  /** 閒置時預建＋預編譯（藏起來，不顯示、不開過場）。 */
  function warmFloorAquarium() {
    if (sceneState.floorAquariumState) return Promise.resolve(sceneState.floorAquariumState);
    if (sceneState.floorAquariumWarming) return sceneState.floorAquariumWarming;
    sceneState.floorAquariumWarming = (async () => {
      const st = prebuildFloorAquarium();
      if (typeof sceneState.warmObject === 'function') await sceneState.warmObject(st.group);
      sceneState.floorAquariumWarmed = true;
      return st;
    })().catch(() => {
      sceneState.floorAquariumWarming = null;
      return null;
    });
    return sceneState.floorAquariumWarming;
  }

  function whenAquariumReady() {
    if (sceneState.floorAquariumState) return Promise.resolve(sceneState.floorAquariumState);
    // 閒置預建已完成：只切換顯示，同一幀就好，不開「注水中」。
    if (sceneState.floorAquariumWarmed) return Promise.resolve(buildFloorAquariumNow());
    if (sceneState.floorAquariumPending) return sceneState.floorAquariumPending;
    const work = async () => {
      await warmFloorAquarium();
      const st = buildFloorAquariumNow();
      // #1085 追加：沒有平行編譯的瀏覽器，第一次真正畫出來才會等 shader 連結；
      // 讓這幾幀在「注水中」蓋著時畫完，收起過場後就不會再卡。
      const raf = typeof requestAnimationFrame === 'function' ? requestAnimationFrame : (fn) => setTimeout(fn, 16);
      for (let i = 0; i < 3; i++) await new Promise((resolve) => raf(() => resolve()));
      return st;
    };
    const trans = sceneState.transition;
    const canCover = trans && typeof trans.wasShown === 'function' && !trans.wasShown('aquarium') && typeof trans.cover === 'function';
    // 還沒預建好（開頁馬上往下看）：過場先完整畫出來再建，並至少停一下，不會卡完才閃一下。
    const p = canCover ? trans.cover('aquarium', work, { instant: true, minVisibleMs: 450 }) : work();
    sceneState.floorAquariumPending = Promise.resolve(p).catch(() => sceneState.floorAquariumState).finally(() => {
      sceneState.floorAquariumPending = null;
    });
    return sceneState.floorAquariumPending;
  }

  function ensureFloorAquarium() {
    if (sceneState.floorAquariumState) return sceneState.floorAquariumState;
    whenAquariumReady();
    return sceneState.floorAquariumState;
  }

  function notifyDiveChange(active) {
    if (onDiveChange) onDiveChange(!!active);
  }

  function diveSpriteUrl(kind) {
    if (kind === 'swim' || kind === 'swimA') {
      return secretarySwimSpriteUrl(sceneState.secretaryOutfitId, 'a');
    }
    if (kind === 'swimB') {
      return secretarySwimSpriteUrl(sceneState.secretaryOutfitId, 'b');
    }
    if (DIVE_SPRITE_URLS[kind]) return DIVE_SPRITE_URLS[kind];
    if (kind === 'yeah') return sceneState.secretaryPack.yeah;
    if (kind === 'wave') return sceneState.secretaryPack.wave;
    return sceneState.secretaryPack.idle;
  }

  function isSwimSpriteKind(kind) {
    return kind === 'swim' || kind === 'swimA' || kind === 'swimB';
  }

  function diveRootScale(spriteKind) {
    if (isSwimSpriteKind(spriteKind)) {
      return SWIM_SPRITE_HEIGHT / SECRETARY_SPRITE_HEIGHT;
    }
    return SECRETARY_TUB_SCALE;
  }

  if (!sceneState.swimInput) sceneState.swimInput = { x: 0, y: 0, z: 0 };

  function setSecretarySwimInput(next) {
    const cur = sceneState.swimInput;
    cur.x = Number(next && next.x) || 0;
    cur.y = Number(next && next.y) || 0;
    cur.z = Number(next && next.z) || 0;
  }

  function isSecretarySwimming() {
    const dp = sceneState.divePlayback;
    return !!(dp && (dp.mode === 'swim' || dp.phase === 'swim'));
  }

  let deskChair = null;
  function ensureDeskChair() {
    if (deskChair) return deskChair;
    const grp = new THREE.Group();
    grp.name = 'secretaryDeskChair';
    grp.visible = false;
    const mat = new THREE.MeshBasicMaterial({
      transparent: true,
      alphaTest: 0.02,
      depthWrite: false,
      side: THREE.DoubleSide
    });
    const mesh = new THREE.Mesh(new THREE.PlaneGeometry(DESK_CHAIR_SPRITE_HEIGHT * 0.62, DESK_CHAIR_SPRITE_HEIGHT), mat);
    mesh.position.y = DESK_CHAIR_SPRITE_HEIGHT / 2;
    mesh.name = 'secretaryDeskChairSprite';
    mesh.renderOrder = 2;
    grp.add(mesh);
    grp.position.set(0.7, DIVE_GEOM_DEFAULTS.floorY, 0.18);
    root.add(grp);
    deskChair = grp;
    loader.load(DESK_CHAIR_SPRITE_URL, (tex) => {
      tex.colorSpace = THREE.SRGBColorSpace;
      tex.premultiplyAlpha = true;
      const aspect = spriteAspectFromTexture(tex);
      const prev = mesh.geometry;
      mesh.geometry = new THREE.PlaneGeometry(DESK_CHAIR_SPRITE_HEIGHT * aspect, DESK_CHAIR_SPRITE_HEIGHT);
      if (prev) prev.dispose();
      mesh.material.map = tex;
      mesh.material.needsUpdate = true;
    }, undefined, () => {});
    return grp;
  }

  function setDeskChairVisible(show) {
    const chair = ensureDeskChair();
    chair.visible = !!show;
  }

  function beginDiveExit(t) {
    const dp = sceneState.divePlayback;
    if (!dp) return 'none';
    if (dp.geom.reduced) {
      endSecretaryDive();
      return 'end';
    }
    if (dp.mode === 'exit') {
      const total = diveExitTotalMs(dp.geom.fromLounge, dp.geom.reduced);
      const elapsed = t - dp.startMs;
      if (elapsed < total - 500) dp.startMs = t - Math.max(total - 500, 0);
      return 'skip';
    }
    const landPhases = { standup: 1, walk: 1, prep: 1 };
    if (dp.mode === 'enter' && landPhases[dp.phase]) {
      endSecretaryDive();
      return 'end';
    }
    dp.mode = 'exit';
    dp.geom.track = 'exit';
    dp.geom.exitX = secretaryRoot.position.x;
    dp.geom.exitZ = secretaryRoot.position.z;
    dp.geom.exitY = Number.isFinite(dp.geom.swimY) ? dp.geom.swimY : secretaryRoot.position.y;
    dp.startMs = t;
    dp.phase = '';
    dp.sprite = '';
    return 'exit';
  }

  /** 跳水：第一次呼叫開始；播放中再呼叫＝上岸。 */
  function playSecretaryDive(now) {
    const t = Number.isFinite(now) ? now : performance.now();
    if (sceneState.divePlayback) return beginDiveExit(t);
    if (!sceneState.secretarySprite) return 'none';
    if (sceneState.dancePlayback) stopSecretaryDance();
    sceneState.overlayActive = null;
    overlayPending = null;
    if (!sceneState.floorAquariumState) {
      whenAquariumReady().then(() => playSecretaryDive(t)).catch(() => {});
      return 'pending';
    }
    primeDiveSprites();
    const spriteH = SECRETARY_SPRITE_HEIGHT * SECRETARY_TUB_SCALE;
    const fromLounge = sceneState.secretaryInLoungePose;
    const geom = Object.assign({}, DIVE_GEOM_DEFAULTS, {
      startX: secretaryRoot.position.x,
      startZ: secretaryRoot.position.z,
      fromLounge,
      reduced: sceneState.reducedMotion,
      waterY: WATER_Y,
      spriteH,
      track: 'enter'
    });
    sceneState.divePlayback = {
      startMs: t,
      geom,
      mode: 'enter',
      phase: '',
      sprite: '',
      lastBubbleMs: 0,
      flipX: false,
      swimStarted: false
    };
    sceneState.swimInput = { x: 0, y: 0, z: 0 };
    stripUnderwaterTint(sceneState.secretarySprite.material);
    sceneState.syncSecretaryPlacement();
    setDeskChairVisible(shouldParkDeskChair(fromLounge));
    if (!sceneState.reducedMotion && !diveFx) diveFx = createDiveFx(root);
    notifyDiveChange(true);
    return 'start';
  }

  function endSecretaryDive() {
    if (!sceneState.divePlayback) return;
    sceneState.divePlayback = null;
    sceneState.swimCameraPos = null;
    sceneState.swimInput = { x: 0, y: 0, z: 0 };
    if (diveFx) diveFx.clear();
    if (diveTowel) diveTowel.visible = false;
    setDeskChairVisible(false);
    if (sceneState.secretarySprite) sceneState.secretarySprite.scale.x = 1;
    setSecretaryBubbleWanted(true);
    shadow.visible = true;
    if (sceneState.secretarySprite && sceneState.secretarySprite.material) {
      sceneState.secretarySprite.material.color.setRGB(1, 1, 1);
      sceneState.secretarySprite.material.opacity = 1;
    }
    refreshSecretaryDisplay();
    sceneState.syncSecretaryPlacement();
    if (!sceneState.secretaryInLoungePose && sceneState.secretarySprite && sceneState.secretarySprite.material) {
      applyUnderwaterTint(sceneState.secretarySprite.material, waterYUniform, UNDERWATER_TINT_FADE_DESK);
    }
    notifyDiveChange(false);
  }

  // 池邊的彩虹毛巾（跳水時放下、走回沙發時撿走）。
  let diveTowel = null;
  function ensureDiveTowel() {
    if (diveTowel) return diveTowel;
    const c = document.createElement('canvas');
    c.width = 64;
    c.height = 16;
    const g = c.getContext('2d');
    const stripes = ['#ff8fa3', '#ffc36b', '#fff08a', '#9be38f', '#8fd3ff', '#b49bff'];
    for (let i = 0; i < stripes.length; i++) {
      g.fillStyle = stripes[i];
      g.fillRect(Math.round((i * 64) / stripes.length), 0, Math.ceil(64 / stripes.length), 16);
    }
    const tex = new THREE.CanvasTexture(c);
    tex.colorSpace = THREE.SRGBColorSpace;
    const mat = new THREE.MeshLambertMaterial({ map: tex, emissive: 0x2a2018, emissiveIntensity: 0.35 });
    const grp = new THREE.Group();
    grp.name = 'diveTowel';
    const fold = new THREE.Mesh(new THREE.BoxGeometry(0.24, 0.035, 0.15), mat);
    fold.position.y = 0.05;
    grp.add(fold);
    const roll = new THREE.Mesh(new THREE.CylinderGeometry(0.04, 0.04, 0.15, 14), mat);
    roll.rotation.x = Math.PI / 2;
    roll.position.set(0.1, 0.09, 0);
    grp.add(roll);
    grp.rotation.y = 0.5;
    grp.visible = false;
    root.add(grp);
    diveTowel = grp;
    return grp;
  }

  function tickSecretaryDive(now, dtMs) {
    const dp = sceneState.divePlayback;
    if (!dp) {
      sceneState.swimCameraPos = null;
      return;
    }
    if (deskChair && deskChair.visible && sceneState.secretarySprite) {
      deskChair.children[0] && deskChair.children[0].lookAt && null;
    }

    if (dp.mode !== 'exit' && !dp.swimStarted) {
      const entered = secretaryDiveStateAt(now - dp.startMs, dp.geom);
      if (isDiveSwimPhase(entered) || dp.geom.reduced || entered.phase === 'swim') {
        const tubScale = SECRETARY_TUB_SCALE;
        const centerY = entered.feetY + SECRETARY_SPRITE_HEIGHT * tubScale * 0.45;
        dp.geom.swimX = Number.isFinite(entered.x) ? entered.x : DIVE_GEOM_DEFAULTS.landX;
        dp.geom.swimZ = Number.isFinite(entered.z) ? entered.z : DIVE_GEOM_DEFAULTS.landZ;
        dp.geom.swimY = centerY - SWIM_SPRITE_HEIGHT * 0.5;
        dp.swimStarted = true;
        dp.mode = 'swim';
        dp.phase = 'swim';
        dp.geom.track = 'enter';
      }
    }

    if (dp.mode === 'swim') {
      const bounds = defaultSwimBounds(WATER_Y);
      const prevX = Number(dp.geom.swimX);
      const prevZ = Number(dp.geom.swimZ);
      const moved = applySwimMovement(
        { x: dp.geom.swimX, y: dp.geom.swimY, z: dp.geom.swimZ },
        sceneState.swimInput || { x: 0, y: 0, z: 0 },
        (Number(dtMs) || 0) / 1000,
        bounds,
        {
          waterY: WATER_Y,
          camForward: sceneState.swimCamForward,
          camRight: sceneState.swimCamRight
        }
      );
      dp.geom.swimX = moved.x;
      dp.geom.swimY = moved.y;
      dp.geom.swimZ = moved.z;
      const inp = sceneState.swimInput || { x: 0, y: 0, z: 0 };
      const moving = Math.abs(inp.x) + Math.abs(inp.y) + Math.abs(inp.z) > 0;
      dp.geom.swimFrame = swimStrokeFrame(now - dp.startMs, moving);
      dp.flipX = swimFlipFromVelocity(moved.x - prevX, moved.z - prevZ, sceneState.swimCamRight, dp.flipX);
      dp.geom.flipX = dp.flipX;
    }

    const st = secretaryDiveStateAt(now - dp.startMs, dp.geom);
    if (st.done) {
      endSecretaryDive();
      return;
    }

    const swimLike = isSwimSpriteKind(st.sprite);
    const s = diveRootScale(st.sprite);
    let feetY = st.feetY;
    if (dp.mode === 'swim' && swimLike) {
      feetY = st.feetY + swimBobY(now - dp.startMs, dp.geom.reduced);
    }
    secretaryRoot.position.set(st.x, feetY - 0.02 * s, st.z);
    secretaryRoot.scale.set(s, s, s);
    secretaryRoot.rotation.y = 0;
    setSecretaryBubbleWanted(false);
    shadow.visible = false;
    if (bathLegsGroup) bathLegsGroup.visible = false;
    if (st.sprite !== dp.sprite) {
      dp.sprite = st.sprite;
      applySecretarySpriteUrl(diveSpriteUrl(st.sprite));
    }
    if (st.towel) {
      const towel = ensureDiveTowel();
      towel.position.set(dp.geom.edgeX + DIVE_TOWEL_OFFSET.x, dp.geom.floorY - 0.03, dp.geom.edgeZ + DIVE_TOWEL_OFFSET.z);
      towel.visible = true;
    } else if (diveTowel) {
      diveTowel.visible = false;
    }
    if (sceneState.secretarySprite && sceneState.secretarySprite.material) {
      sceneState.secretarySprite.scale.x = st.flipX || dp.flipX ? -1 : 1;
      if (st.rotZ) sceneState.secretarySprite.rotateZ(st.rotZ);
      const m = sceneState.secretarySprite.material;
      const sub = swimLike ? Math.max(st.submerge, 0.55) : st.submerge;
      m.color.setRGB(1 - 0.5 * sub, 1 - 0.18 * sub, 1 - 0.1 * sub);
      m.opacity = 1 - 0.18 * sub;
      m.transparent = true;
    }
    if (diveFx) {
      if (st.phase !== dp.phase) {
        if (st.phase === 'sink') diveFx.splash(st.x, WATER_Y, st.z, 18);
        if (st.phase === 'hop') diveFx.splash(st.x, WATER_Y, st.z, 10);
      }
      const under = swimLike || diveIsUnderwater(st, dp.geom);
      if (under && now - dp.lastBubbleMs > 220) {
        dp.lastBubbleMs = now;
        diveFx.bubble(st.x, feetY + (swimLike ? SWIM_SPRITE_HEIGHT * 0.45 : dp.geom.spriteH * 0.8), st.z);
      }
      diveFx.tick(dtMs / 1000, WATER_Y);
    }
    dp.phase = st.phase;
    if (dp.mode === 'swim' || st.phase === 'sink') {
      sceneState.swimCameraPos = { x: st.x, y: feetY + (swimLike ? SWIM_SPRITE_HEIGHT * 0.4 : 0.5), z: st.z };
    } else if (st.phase === 'rise') {
      sceneState.swimCameraPos = { x: st.x, y: feetY + 0.5, z: st.z };
    } else {
      sceneState.swimCameraPos = null;
    }
    if (deskChair && deskChair.visible) {
      const sprite = deskChair.children[0];
      if (sprite && sceneState.swimCamForward) {
        /* 椅子面向預設鏡頭即可，不跟著轉以免晃 */
      }
    }
  }

  function noteTigerStatus(status, now) {
    sceneState.renderDirty = true;
    if (typeof sceneState.startLoop === 'function') sceneState.startLoop();
    const next = status == null ? '' : String(status).trim() || '待命中';
    const t = Number.isFinite(now) ? now : performance.now();
    const wasStandby = isStandbyTigerStatus(sceneState.tigerStatus);
    sceneState.tigerStatus = next;
    if (isStandbyTigerStatus(sceneState.tigerStatus)) {
      if (!wasStandby || sceneState.standbySinceMs == null) {
        sceneState.standbySinceMs = t;
        sceneState.lastIdleRotateMs = t;
      }
    } else {
      sceneState.standbySinceMs = null;
      sceneState.lastIdleRotateMs = null;
    }
    sceneState.syncSecretaryPlacement();
  }

  function endSecretaryOverlay(now) {
    sceneState.overlayActive = null;
    if (overlayPending) {
      const pending = overlayPending;
      overlayPending = null;
      sceneState.overlayActive = { url: pending.url, until: now + pending.ms };
      applySecretarySpriteUrl(pending.url);
      return;
    }
    refreshSecretaryDisplay();
  }

  function enqueueSecretaryOverlay(url, ms, now) {
    const safeUrl = sceneState.secretaryInLoungePose
      ? secretaryLoungeSafeSpriteUrl(url, sceneState.secretaryPack)
      : url;
    if (sceneState.overlayActive && sceneState.overlayActive.url === safeUrl) {
      sceneState.overlayActive.until = Math.max(sceneState.overlayActive.until, now + ms);
      return;
    }
    if (sceneState.overlayActive) {
      overlayPending = { url: safeUrl, ms };
      return;
    }
    sceneState.overlayActive = { url: safeUrl, until: now + ms };
    applySecretarySpriteUrl(safeUrl);
  }

  function playSecretaryWave() {
    if (sceneState.dancePlayback) return;
    enqueueSecretaryOverlay(sceneState.secretaryPack.wave, SECRETARY_WAVE_MS, performance.now());
  }

  function playSecretaryYeah() {
    if (sceneState.dancePlayback) return;
    if (sceneState.overlayActive && sceneState.overlayActive.url === sceneState.secretaryPack.yeah) {
      return;
    }
    enqueueSecretaryOverlay(sceneState.secretaryPack.yeah, SECRETARY_YEAH_MS, performance.now());
  }

  function spriteAnimModeForUrl(url) {
    if (url === sceneState.secretaryPack.typing || url === sceneState.secretaryPack.typingB) return 'working';
    if (url === sceneState.secretaryPack.sleep) return 'sleep';
    return 'idle';
  }

  function mountSecretarySprite(tex, url) {
    tex.colorSpace = THREE.SRGBColorSpace;
    tex.premultiplyAlpha = true;
    const aspect = spriteAspectFromTexture(tex);
    const spriteW = SECRETARY_SPRITE_HEIGHT * aspect;
    const mat = new THREE.MeshBasicMaterial({
      map: tex,
      transparent: true,
      alphaTest: 0.02,
      depthWrite: false,
      side: THREE.DoubleSide
    });
    if (sceneState.secretaryInLoungePose || sceneState.divePlayback) {
      stripUnderwaterTint(mat);
    } else {
      applyUnderwaterTint(mat, waterYUniform, UNDERWATER_TINT_FADE_DESK);
    }
    sceneState.secretarySprite = new THREE.Mesh(new THREE.PlaneGeometry(spriteW, SECRETARY_SPRITE_HEIGHT), mat);
    sceneState.secretarySprite.position.set(0, spriteBaseY, 0);
    sceneState.secretarySprite.renderOrder = 2;
    sceneState.secretarySprite.name = 'secretarySprite';
    secretaryRoot.add(sceneState.secretarySprite);
    sceneState.secretarySprite.userData.pickRole = 'secretary';
    if (clickables.indexOf(sceneState.secretarySprite) === -1) {
      clickables.push(sceneState.secretarySprite);
    }
    currentSpriteUrl = url;
  }

  function retextureSecretarySprite(tex, url) {
    tex.colorSpace = THREE.SRGBColorSpace;
    tex.premultiplyAlpha = true;
    const aspect = spriteAspectFromTexture(tex);
    const spriteW = SECRETARY_SPRITE_HEIGHT * aspect;
    const prev = sceneState.secretarySprite.geometry;
    sceneState.secretarySprite.geometry = new THREE.PlaneGeometry(spriteW, SECRETARY_SPRITE_HEIGHT);
    if (prev) prev.dispose();
    const oldMap = sceneState.secretarySprite.material.map;
    sceneState.secretarySprite.material.map = tex;
    sceneState.secretarySprite.material.needsUpdate = true;
    if (sceneState.secretaryInLoungePose || sceneState.divePlayback) {
      stripUnderwaterTint(sceneState.secretarySprite.material);
    } else {
      applyUnderwaterTint(sceneState.secretarySprite.material, waterYUniform, UNDERWATER_TINT_FADE_DESK);
    }
    if (oldMap && oldMap !== tex) oldMap.dispose();
    if (sceneState.dancePlayback) {
      sceneState.secretarySprite.position.x = 0;
      sceneState.secretarySprite.position.z = 0;
    } else {
      sceneState.secretarySprite.position.set(0, spriteBaseY, 0);
      sceneState.secretarySprite.rotation.set(0, 0, 0);
    }
    currentSpriteUrl = url;
  }

  function disposeUnusedSpriteTexture(tex) {
    if (tex && typeof tex.dispose === 'function') tex.dispose();
  }

  function setSecretarySprite(url) {
    sceneState.renderDirty = true;
    if (typeof sceneState.startLoop === 'function') sceneState.startLoop();
    const next = url == null ? '' : String(url).trim();
    if (!next) return;
    if (shouldIgnoreStandbyIdleSpriteUpdate(sceneState.statusBaseUrl, next, sceneState.secretaryPack)) return;
    if (next === sceneState.statusBaseUrl) return;
    sceneState.statusBaseUrl = next;
    sceneState.typingShowB = false;
    sceneState.lastTypingFlipMs = performance.now();
    refreshPoseAnimMode();
    refreshSecretaryDisplay();
    sceneState.syncSecretaryPlacement();
  }

  function setSecretaryOutfit(outfitId) {
    const nextId = parseSecretaryOutfitId(outfitId);
    const nextPack = secretarySpritePackForOutfit(nextId);
    if (nextPack.typing === sceneState.secretaryPack.typing && nextPack.sofa === sceneState.secretaryPack.sofa) return;
    sceneState.secretaryOutfitId = nextId;
    sceneState.secretaryPack = nextPack;
    sceneState.secretaryCelebrateSteps = secretaryCelebrateStepsForOutfit(nextId);
    secretaryStandbyIdleUrls = secretaryStandbyIdleUrlsForOutfit(nextId);
    sceneState.secretaryDanceDurationMs = secretaryDanceDurationMsForSteps(sceneState.secretaryCelebrateSteps);
    secretaryCelebrateFramesPrimed = false;
    secretaryStandbyIdleFramesPrimed = false;
    preloadSecretaryOutfitUrls(nextId);
    sceneState.statusBaseUrl = secretaryEquivalentSpriteUrl(sceneState.statusBaseUrl, nextId);
    if (sceneState.overlayActive) {
      sceneState.overlayActive = {
        url: secretaryEquivalentSpriteUrl(sceneState.overlayActive.url, nextId),
        until: sceneState.overlayActive.until
      };
    }
    if (overlayPending) {
      overlayPending = {
        url: secretaryEquivalentSpriteUrl(overlayPending.url, nextId),
        ms: overlayPending.ms
      };
    }
    if (sceneState.dancePlayback) {
      const elapsed = performance.now() - sceneState.dancePlayback.startMs;
      const url = secretaryCelebrateFrameUrlAt(elapsed, sceneState.secretaryCelebrateSteps);
      if (url) applySecretarySpriteUrl(url);
    }
    sceneState.typingShowB = false;
    refreshPoseAnimMode();
    if (sceneState.divePlayback) {
      const urls = secretarySwimSpriteUrlsForOutfit(nextId);
      for (let i = 0; i < urls.length; i++) loader.load(urls[i], () => {}, undefined, () => {});
      sceneState.divePlayback.sprite = '';
      return;
    }
    refreshSecretaryDisplay();
    sceneState.syncSecretaryPlacement();
  }

  refreshPoseAnimMode();
  applySecretarySpriteUrl(resolveRestSpriteUrl());

  sceneState.syncSecretaryPlacement = function syncSecretaryPlacementImpl() {
    if (sceneState.divePlayback) {
      sceneState.secretaryInLoungePose = false;
      if (bathLegsGroup) bathLegsGroup.visible = false;
      refreshDeskLegsVisible();
      return;
    }
    // 慶祝舞不把人從沙發搬到水池，避免帶椅舊圖或無椅拍手在水裡看起來像破圖。
    const wantLounge = !sceneState.divePlayback && secretaryAtLoungePose(sceneState.tigerStatus, true);
    const poseChanged = sceneState.secretaryInLoungePose !== wantLounge;
    sceneState.secretaryInLoungePose = wantLounge;
    if (wantLounge) {
      const sofaPlace = secretarySofaPlacementForOutfit(sceneState.secretaryOutfitId);
      const px = Number(sofaPlace.position.x);
      const py = Number(sofaPlace.position.y);
      const pz = Number(sofaPlace.position.z);
      const scale = Number(sofaPlace.scale);
      const finite = [px, py, pz, scale].every(Number.isFinite) && scale > 0;
      const pos = finite ? { x: px, y: py, z: pz } : SECRETARY_SOFA_POSITION;
      const sc = finite ? scale : 1;
      secretaryRoot.position.set(pos.x, pos.y, pos.z);
      secretaryRoot.scale.set(sc, sc, sc);
      secretaryRoot.rotation.y = SECRETARY_SOFA_ROTATION_Y;
      const shadowLocal = secretarySofaShadowLocal({ position: pos, scale: sc });
      shadow.position.set(shadowLocal.x, shadowLocal.y, shadowLocal.z);
      const bubbleY = sofaPlace.bubble.y == null ? bubble.position.y : sofaPlace.bubble.y;
      const bx = Number(sofaPlace.bubble.x);
      const bz = Number(sofaPlace.bubble.z);
      const by = Number(bubbleY);
      if ([bx, bz, by].every(Number.isFinite)) {
        bubble.position.set(bx, by, bz);
      } else {
        bubble.position.set(SECRETARY_BUBBLE_SOFA.x, bubble.position.y, SECRETARY_BUBBLE_SOFA.z);
      }
      if (poseChanged && sceneState.secretarySprite && sceneState.secretarySprite.material) {
        stripUnderwaterTint(sceneState.secretarySprite.material);
      }
      if (bathLegsGroup) bathLegsGroup.visible = false;
      refreshDeskLegsVisible();
    } else {
      secretaryRoot.position.set(
        SECRETARY_TUB_POSITION.x,
        SECRETARY_TUB_ROOT_Y,
        SECRETARY_TUB_POSITION.z
      );
      secretaryRoot.scale.set(SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE, SECRETARY_TUB_SCALE);
      secretaryRoot.rotation.y = 0;
      shadow.position.set(SECRETARY_SHADOW_TUB.x, SECRETARY_SHADOW_TUB.y, SECRETARY_SHADOW_TUB.z);
      bubble.position.set(secretaryBubbleX, bubble.position.y, SECRETARY_BUBBLE_TUB.z);
      if (poseChanged && sceneState.secretarySprite && sceneState.secretarySprite.material && !sceneState.divePlayback) {
        applyUnderwaterTint(sceneState.secretarySprite.material, waterYUniform, UNDERWATER_TINT_FADE_DESK);
      }
      if (bathLegsGroup) bathLegsGroup.visible = PRIVATE_TEAM_BATH_LEGS_VISIBLE;
      refreshDeskLegsVisible();
    }
  };
  sceneState.syncSecretaryPlacement();

  return {
    applySecretarySpriteUrl,
    bathLegsGroup,
    deskLegsMesh,
    endSecretaryOverlay,
    ensureFloorAquarium,
    warmFloorAquarium,
    noteTigerStatus,
    playSecretaryDance,
    playSecretaryDive,
    playSecretaryWave,
    playSecretaryYeah,
    setSecretarySwimInput,
    isSecretarySwimming,
    primeSecretaryStandbyIdleFramesIfNeeded,
    refreshPoseAnimMode,
    refreshSecretaryDisplay,
    secretaryRoot,
    setSecretaryOutfit,
    setSecretarySprite,
    spriteBaseY,
    stopSecretaryDance,
    tickSecretaryDive
  };
}
