import * as THREE from './vendor/three.module.min.js';
import { DIVE_GEOM_DEFAULTS, DIVE_SPRITE_URLS, DIVE_TOWEL_OFFSET, diveIsUnderwater, diveSkipElapsedMs, secretaryDiveStateAt } from './private-team-scene-dive.js';
import { createDiveFx } from './private-team-scene-dive-fx.js';
import { SECRETARY_SPRITE_URL_IDLE, SECRETARY_WAVE_MS, SECRETARY_YEAH_MS, SECRETARY_SPRITE_HEIGHT, secretaryCelebrateFrameUrlAt, secretaryTypingDisplayUrl, shouldIgnoreStandbyIdleSpriteUpdate, isStandbyTigerStatus, secretaryTubFallbackUrlForStatus, isSecretarySofaSpriteUrl, secretarySpritePackForOutfit, secretaryCelebrateStepsForOutfit, secretaryStandbyIdleUrlsForOutfit, secretaryDanceDurationMsForSteps, secretaryEquivalentSpriteUrl, secretaryOutfitPreloadUrls, parseSecretaryOutfitId } from './private-team-scene-secretary.js';
import { softShadowTexture, spriteAspectFromTexture, applyUnderwaterTint, stripUnderwaterTint } from './private-team-scene-room.js';
import { SECRETARY_TUB_POSITION, SECRETARY_TUB_SCALE, SECRETARY_TUB_ROOT_Y, SECRETARY_SOFA_POSITION, SECRETARY_SHADOW_TUB, SECRETARY_SOFA_ROTATION_Y, secretarySofaShadowLocal, SECRETARY_BUBBLE_TUB, SECRETARY_BUBBLE_SOFA, secretaryAtLoungePose, secretarySofaPlacementForOutfit } from './private-team-scene-lounge.js';
import { buildFloorAquarium, addSecretaryBathLegs, PRIVATE_TEAM_BATH_LEGS_VISIBLE, applyTubFloorAquariumPeek } from './private-team-scene-aquarium.js';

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

  function ensureFloorAquarium() {
    if (sceneState.floorAquariumState) return;
    sceneState.floorAquariumState = buildFloorAquarium(root, WATER_Y);
    applyTubFloorAquariumPeek(tubFloor);
    for (let li = 0; li < tubLinings.length; li++) tubLinings[li].visible = false;
  }

  function notifyDiveChange(active) {
    if (onDiveChange) onDiveChange(!!active);
  }

  function diveSpriteUrl(kind) {
    if (DIVE_SPRITE_URLS[kind]) return DIVE_SPRITE_URLS[kind];
    if (kind === 'yeah') return sceneState.secretaryPack.yeah;
    if (kind === 'wave') return sceneState.secretaryPack.wave;
    return sceneState.secretaryPack.idle;
  }

  /** 跳水：第一次呼叫開始；播放中再呼叫＝直接上岸。 */
  function playSecretaryDive(now) {
    const t = Number.isFinite(now) ? now : performance.now();
    if (sceneState.divePlayback) {
      const elapsed = t - sceneState.divePlayback.startMs;
      const next = diveSkipElapsedMs(elapsed, sceneState.divePlayback.geom.fromLounge, sceneState.divePlayback.geom.reduced);
      sceneState.divePlayback.startMs = t - next;
      return 'skip';
    }
    if (!sceneState.secretarySprite) return 'none';
    if (sceneState.dancePlayback) stopSecretaryDance();
    sceneState.overlayActive = null;
    overlayPending = null;
    if (!sceneState.reducedMotion) ensureFloorAquarium();
    primeDiveSprites();
    const spriteH = SECRETARY_SPRITE_HEIGHT * SECRETARY_TUB_SCALE;
    const geom = Object.assign({}, DIVE_GEOM_DEFAULTS, {
      startX: secretaryRoot.position.x,
      startZ: secretaryRoot.position.z,
      fromLounge: sceneState.secretaryInLoungePose,
      reduced: sceneState.reducedMotion,
      waterY: WATER_Y,
      spriteH
    });
    sceneState.divePlayback = { startMs: t, geom, phase: '', sprite: '', lastBubbleMs: 0 };
    stripUnderwaterTint(sceneState.secretarySprite.material);
    sceneState.syncSecretaryPlacement();
    if (!sceneState.reducedMotion && !diveFx) diveFx = createDiveFx(root);
    notifyDiveChange(true);
    return 'start';
  }

  function endSecretaryDive() {
    if (!sceneState.divePlayback) return;
    sceneState.divePlayback = null;
    if (diveFx) diveFx.clear();
    if (diveTowel) diveTowel.visible = false;
    if (sceneState.secretarySprite) sceneState.secretarySprite.scale.x = 1;
    bubble.visible = true;
    shadow.visible = true;
    if (sceneState.secretarySprite && sceneState.secretarySprite.material) {
      sceneState.secretarySprite.material.color.setRGB(1, 1, 1);
      sceneState.secretarySprite.material.opacity = 1;
    }
    refreshSecretaryDisplay();
    sceneState.syncSecretaryPlacement();
    if (!sceneState.secretaryInLoungePose && sceneState.secretarySprite && sceneState.secretarySprite.material) {
      applyUnderwaterTint(sceneState.secretarySprite.material, waterYUniform);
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
    if (!dp) return;
    const st = secretaryDiveStateAt(now - dp.startMs, dp.geom);
    if (st.done) {
      endSecretaryDive();
      return;
    }
    const s = SECRETARY_TUB_SCALE;
    secretaryRoot.position.set(st.x, st.feetY - 0.02 * s, st.z);
    secretaryRoot.scale.set(s, s, s);
    secretaryRoot.rotation.y = 0;
    bubble.visible = false;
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
      sceneState.secretarySprite.scale.x = st.flipX ? -1 : 1;
      sceneState.secretarySprite.rotateZ(st.rotZ);
      const m = sceneState.secretarySprite.material;
      m.color.setRGB(1 - 0.5 * st.submerge, 1 - 0.18 * st.submerge, 1 - 0.1 * st.submerge);
      m.opacity = 1 - 0.18 * st.submerge;
      m.transparent = true;
    }
    if (diveFx) {
      if (st.phase !== dp.phase) {
        if (st.phase === 'sink') diveFx.splash(st.x, WATER_Y, st.z, 18);
        if (st.phase === 'hop') diveFx.splash(st.x, WATER_Y, st.z, 10);
      }
      if (diveIsUnderwater(st, dp.geom) && now - dp.lastBubbleMs > 170) {
        dp.lastBubbleMs = now;
        diveFx.bubble(st.x, st.feetY + dp.geom.spriteH * 0.8, st.z);
      }
      diveFx.tick(dtMs / 1000, WATER_Y);
    }
    dp.phase = st.phase;
  }

  function noteTigerStatus(status, now) {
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
    if (sceneState.overlayActive && sceneState.overlayActive.url === url) {
      sceneState.overlayActive.until = Math.max(sceneState.overlayActive.until, now + ms);
      return;
    }
    if (sceneState.overlayActive) {
      overlayPending = { url, ms };
      return;
    }
    sceneState.overlayActive = { url, until: now + ms };
    applySecretarySpriteUrl(url);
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
      applyUnderwaterTint(mat, waterYUniform);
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
      applyUnderwaterTint(sceneState.secretarySprite.material, waterYUniform);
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
    refreshSecretaryDisplay();
    sceneState.syncSecretaryPlacement();
  }

  refreshPoseAnimMode();
  applySecretarySpriteUrl(resolveRestSpriteUrl());

  sceneState.syncSecretaryPlacement = function syncSecretaryPlacementImpl() {
    const wantLounge = !sceneState.dancePlayback && !sceneState.divePlayback && secretaryAtLoungePose(sceneState.tigerStatus, true);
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
        applyUnderwaterTint(sceneState.secretarySprite.material, waterYUniform);
      }
      if (bathLegsGroup) bathLegsGroup.visible = PRIVATE_TEAM_BATH_LEGS_VISIBLE;
    }
  };
  sceneState.syncSecretaryPlacement();

  return {
    applySecretarySpriteUrl,
    bathLegsGroup,
    endSecretaryOverlay,
    ensureFloorAquarium,
    noteTigerStatus,
    playSecretaryDance,
    playSecretaryDive,
    playSecretaryWave,
    playSecretaryYeah,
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
