import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const {
  DIVE_GEOM_DEFAULTS,
  DIVE_SPRITE_URLS,
  diveEnterMsBeforeSwim,
  diveExitTotalMs,
  diveIsUnderwater,
  diveSkipElapsedMs,
  diveTimeline,
  diveTotalMs,
  isDiveSwimPhase,
  secretaryDiveStateAt
} = await loadPublicModule('private-team-scene-dive.js');

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const geom = Object.assign({}, DIVE_GEOM_DEFAULTS, { startX: 1.38, startZ: -0.3, fromLounge: true, reduced: false });

function phaseAt(ms, g = geom) {
  return secretaryDiveStateAt(ms, g).phase;
}

test('時間軸依序：走到板緣、跳、沉，然後停在游泳', () => {
  const names = diveTimeline(true, false).map((s) => s.name);
  assert.deepEqual(names, ['standup', 'walk', 'prep', 'jump', 'sink', 'swim']);
  assert.deepEqual(diveTimeline(false, false).map((s) => s.name), ['prep', 'jump', 'sink', 'swim']);
  assert.equal(phaseAt(0), 'standup');
  const afterEnter = secretaryDiveStateAt(diveEnterMsBeforeSwim(true, false) + 50, geom);
  assert.equal(afterEnter.phase, 'swim');
  assert.equal(afterEnter.done, false);
  assert.equal(isDiveSwimPhase(afterEnter), true);
  assert.equal(secretaryDiveStateAt(diveTotalMs(true, false) + 1, geom).done, false);
});

test('起點在沙發，腳底在地板上；入水後不會自動走回', () => {
  const start = secretaryDiveStateAt(0, geom);
  assert.ok(Math.abs(start.x - geom.startX) < 1e-6 && Math.abs(start.z - geom.startZ) < 1e-6);
  assert.ok(Math.abs(start.feetY - geom.floorY) < 0.05);
  const midSwim = secretaryDiveStateAt(diveEnterMsBeforeSwim(true, false) + 200, geom);
  assert.equal(midSwim.phase, 'swim');
  assert.ok(midSwim.feetY < geom.waterY - 0.4);
});

test('跳躍是拋物線：中點最高、落點在水面', () => {
  let t = 0;
  for (const seg of diveTimeline(true, false)) {
    if (seg.name === 'jump') break;
    t += seg.ms;
  }
  const jumpMs = diveTimeline(true, false).find((s) => s.name === 'jump').ms;
  const mid = secretaryDiveStateAt(t + jumpMs / 2, geom);
  const early = secretaryDiveStateAt(t + jumpMs * 0.1, geom);
  const end = secretaryDiveStateAt(t + jumpMs - 1, geom);
  assert.ok(mid.feetY > early.feetY);
  assert.ok(mid.feetY > geom.floorY + 0.2);
  assert.ok(Math.abs(end.feetY - geom.waterY) < 0.05);
  assert.equal(mid.sprite, 'plunge');
});

test('下沉後完全沒入水中，改用游泳姿勢，不再用 idle 坐姿', () => {
  let t = 0;
  for (const seg of diveTimeline(true, false)) {
    if (seg.name === 'sink') break;
    t += seg.ms;
  }
  const sinking = secretaryDiveStateAt(t + 200, geom);
  assert.equal(sinking.phase, 'sink');
  assert.equal(sinking.sprite, 'plunge');
  const lateSink = secretaryDiveStateAt(t + 1000, geom);
  assert.equal(lateSink.phase, 'sink');
  assert.equal(lateSink.sprite, 'swim');
  const swim = secretaryDiveStateAt(diveEnterMsBeforeSwim(true, false) + 100, geom);
  assert.equal(swim.phase, 'swim');
  assert.equal(swim.sprite, 'swim');
  assert.equal(diveIsUnderwater(swim, geom), true);
  assert.ok(swim.submerge > 0.9);
});

test('上岸：從目前位置走 exit 時間軸浮起，不會倒退，也不再用坐姿圖', () => {
  const skipped = diveSkipElapsedMs(1000, true, false);
  assert.equal(phaseAt(skipped), 'swim');
  const exitGeom = Object.assign({}, geom, {
    track: 'exit',
    exitX: 0.2,
    exitZ: 0.4,
    exitY: -1.2
  });
  const rise = secretaryDiveStateAt(10, exitGeom);
  assert.equal(rise.phase, 'rise');
  assert.ok(rise.sprite === 'swim' || rise.sprite === 'standup');
  assert.notEqual(rise.sprite, 'idle');
  const late = secretaryDiveStateAt(diveExitTotalMs(true, false) - 1, exitGeom);
  assert.equal(late.phase, 'walkBack');
  assert.equal(secretaryDiveStateAt(diveExitTotalMs(true, false) + 1, exitGeom).done, true);
  assert.equal(diveSkipElapsedMs(1e9, true, false), 1e9);
});

test('減少動態：直接停在游泳，沒有拋物線，也不自動結束', () => {
  const g = Object.assign({}, geom, { reduced: true });
  assert.deepEqual(diveTimeline(true, true).map((s) => s.name), ['swim']);
  const s = secretaryDiveStateAt(500, g);
  assert.equal(s.phase, 'swim');
  assert.equal(s.rotZ, 0);
  assert.equal(s.sprite, 'swim');
  assert.equal(secretaryDiveStateAt(1e9, g).done, false);
});

test('場景接上跳水：按鈕、游泳方向鍵、API、不用 emoji、不動 onBeforeCompile 為 null', () => {
  const page = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const scene =
    readFileSync(join(publicRoot, 'js/private-team-scene.js'), 'utf8') +
    readFileSync(join(publicRoot, 'js/private-team-scene-build-secretary.js'), 'utf8');
  const fx = readFileSync(join(publicRoot, 'js/private-team-scene-dive-fx.js'), 'utf8');
  assert.match(page, /data-pt-dive-btn/);
  assert.match(page, /data-pt-dive-label>跳水<\/span>/);
  assert.match(page, /data-pt-swim-pad/);
  assert.match(page, /scene\.playSecretaryDive\(/);
  assert.match(page, /setSecretarySwimInput/);
  assert.match(scene, /playSecretaryDive/);
  assert.match(scene, /setSecretarySwimInput/);
  assert.match(scene, /refreshSecretaryDisplay\(\) \{\s*if \(sceneState\.dancePlayback \|\| sceneState\.divePlayback\) return;/);
  assert.doesNotMatch(scene + fx, /onBeforeCompile\s*=\s*null/);
  assert.doesNotMatch(page + scene + fx, /[\u{1F300}-\u{1FAFF}]/u);
});

test('OKI-234 跳水分鏡：起身 → 抱毛巾走 → 預備 → 垂直入水 → 水下改游泳；毛巾放池邊', () => {
  const tl = diveTimeline(true, false);
  const at = (name, frac) => {
    let t = 0;
    for (const seg of tl) {
      if (seg.name === name) return secretaryDiveStateAt(t + (Number.isFinite(seg.ms) ? seg.ms * frac : 200), geom);
      t += Number.isFinite(seg.ms) ? seg.ms : 0;
    }
    throw new Error(name);
  };
  assert.equal(at('standup', 0.5).sprite, 'standup');
  assert.equal(at('walk', 0.5).sprite, 'walkTowel');
  assert.equal(at('walk', 0.5).towel, false);
  assert.equal(at('prep', 0.5).sprite, 'ready');
  assert.equal(at('prep', 0.5).towel, true);
  assert.equal(at('jump', 0.5).sprite, 'plunge');
  assert.equal(at('sink', 0.2).sprite, 'plunge');
  assert.equal(at('sink', 0.8).sprite, 'swim');
  assert.equal(at('swim', 0.5).sprite, 'swim');
  assert.equal(at('swim', 0.5).towel, true);
  const exitGeom = Object.assign({}, geom, { track: 'exit' });
  const riseLate = secretaryDiveStateAt(1099 * 0.9, exitGeom);
  assert.ok(riseLate.sprite === 'standup' || riseLate.sprite === 'swim');
  const hop = secretaryDiveStateAt(1100 + 400, exitGeom);
  assert.equal(hop.sprite, 'standup');
  const back = secretaryDiveStateAt(1100 + 850 + 600, exitGeom);
  assert.equal(back.sprite, 'walkTowel');
  assert.equal(back.flipX, true);
  assert.equal(back.towel, false);
  const g2 = Object.assign({}, geom, { fromLounge: false });
  assert.equal(secretaryDiveStateAt(100, g2).towel, false);
  for (const k of ['standup', 'walkTowel', 'ready', 'plunge']) {
    const url = DIVE_SPRITE_URLS[k];
    assert.match(url, /^\/assets\/private-team\/secretary-dive-[a-z-]+\.webp$/);
    const buf = readFileSync(join(publicRoot, url.replace(/^\//, '')));
    assert.equal(buf.toString('ascii', 0, 4), 'RIFF');
    assert.equal(buf.toString('ascii', 8, 12), 'WEBP');
  }
});
