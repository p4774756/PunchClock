import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const {
  PRIVATE_TEAM_CAM_BASE,
  PRIVATE_TEAM_CAM_LOOK,
  PRIVATE_TEAM_PITCH_MAX_UP_DEG,
  PRIVATE_TEAM_PITCH_MAX_DOWN_DEG,
  PRIVATE_TEAM_PITCH_MAX_DOWN_RAD,
  PRIVATE_TEAM_PITCH_ZENITH_MARGIN_DEG,
  clampPrivateTeamPitch,
  privateTeamBaseElevationRadians,
  privateTeamOrbitHorizontalDot,
  privateTeamOrbitOffset,
  privateTeamPitchFromDragDelta,
  privateTeamPitchDragVelocityRadPerMs,
  privateTeamPitchMaxDownRadians,
  privateTeamPitchMomentumTick
} = await loadPublicModule('private-team-scene-controls.js');

const PITCH_UP_RAD = (PRIVATE_TEAM_PITCH_MAX_UP_DEG * Math.PI) / 180;
const PITCH_DOWN_RAD = PRIVATE_TEAM_PITCH_MAX_DOWN_RAD;
const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js');

test('俯仰角夾在上／下限內', () => {
  assert.equal(PRIVATE_TEAM_PITCH_MAX_UP_DEG, 24);
  assert.equal(PRIVATE_TEAM_PITCH_ZENITH_MARGIN_DEG, 12);
  assert.ok(PRIVATE_TEAM_PITCH_MAX_DOWN_DEG > 47);
  assert.ok(PRIVATE_TEAM_PITCH_MAX_DOWN_DEG < 64);
  assert.equal(clampPrivateTeamPitch(0), 0);
  assert.ok(Math.abs(clampPrivateTeamPitch(PITCH_UP_RAD) - PITCH_UP_RAD) < 1e-9);
  assert.ok(Math.abs(clampPrivateTeamPitch(-PITCH_DOWN_RAD) + PITCH_DOWN_RAD) < 1e-9);
  assert.ok(Math.abs(clampPrivateTeamPitch(PITCH_UP_RAD * 2) - PITCH_UP_RAD) < 1e-9);
  assert.ok(Math.abs(clampPrivateTeamPitch(-PITCH_DOWN_RAD * 2) + PITCH_DOWN_RAD) < 1e-9);
});

test('垂直拖曳：上拉為正、下拉為負', () => {
  const h = 800;
  const upHalf = privateTeamPitchFromDragDelta(-h / 2, h, 0);
  assert.ok(upHalf > 0);
  const downHalf = privateTeamPitchFromDragDelta(h / 2, h, 0);
  assert.ok(downHalf < 0);
  const atUp = privateTeamPitchFromDragDelta(-h * 2, h, 0);
  assert.ok(Math.abs(atUp - PITCH_UP_RAD) < 1e-6);
  const atDown = privateTeamPitchFromDragDelta(h * 2, h, 0);
  assert.ok(Math.abs(atDown + PITCH_DOWN_RAD) < 1e-6);
});

test('俯仰慣性（窄螢幕與桌面）', () => {
  const velUp = privateTeamPitchDragVelocityRadPerMs(-120, 80, 844);
  assert.ok(velUp > 0);
  assert.equal(privateTeamPitchDragVelocityRadPerMs(-8, 8, 844), 0);
  const narrowStep = privateTeamPitchMomentumTick(0.05, velUp, 32, 844);
  assert.ok(narrowStep.pitch > 0.05);
  const desktopVel = privateTeamPitchDragVelocityRadPerMs(100, 80, 800);
  assert.ok(desktopVel < 0);
  const desktopStep = privateTeamPitchMomentumTick(-0.05, desktopVel, 32, 800);
  assert.ok(desktopStep.pitch < -0.05);
  assert.ok(desktopStep.pitch >= -PITCH_DOWN_RAD - 1e-6);
});

test('下俯上限由基準鏡位算出，不會越過天頂', () => {
  const elev = privateTeamBaseElevationRadians();
  const maxDown = privateTeamPitchMaxDownRadians();
  const margin = (PRIVATE_TEAM_PITCH_ZENITH_MARGIN_DEG * Math.PI) / 180;
  assert.ok(Math.abs(elev * (180 / Math.PI) - 25.811) < 0.02);
  assert.ok(Math.abs(maxDown - (Math.PI / 2 - margin - elev)) < 1e-12);
  assert.ok(elev + maxDown <= Math.PI / 2 - margin + 1e-12);
  assert.ok(maxDown > 0.82, '仍須能達到水族箱水面減淡結束角（約 47°）');
});

test('舊的 78° 下俯會讓鏡頭翻到對面，安全上限不會', () => {
  const unsafe = (78 * Math.PI) / 180;
  assert.ok(privateTeamOrbitHorizontalDot(0, -unsafe) < 0);
  assert.ok(privateTeamOrbitHorizontalDot(-0.25, -unsafe) < 0);
  const offsetUnsafe = privateTeamOrbitOffset(0, -unsafe);
  assert.ok(offsetUnsafe.x < 0 && offsetUnsafe.z < 0);

  assert.ok(privateTeamOrbitHorizontalDot(0, 0) > 0);
  assert.ok(privateTeamOrbitHorizontalDot(0, PITCH_UP_RAD) > 0);
  assert.ok(privateTeamOrbitHorizontalDot(0, -PITCH_DOWN_RAD) > 0);
  assert.ok(privateTeamOrbitHorizontalDot(-0.25, -PITCH_DOWN_RAD) > 0);
  assert.ok(privateTeamOrbitHorizontalDot(0, -unsafe / 2) > 0);
  const atLimit = privateTeamOrbitOffset(0, -PITCH_DOWN_RAD);
  assert.ok(atLimit.x > 0 && atLimit.z > 0);
  const elevAtLimit = Math.atan2(atLimit.y, Math.hypot(atLimit.x, atLimit.z));
  assert.ok(elevAtLimit <= Math.PI / 2 - (PRIVATE_TEAM_PITCH_ZENITH_MARGIN_DEG * Math.PI) / 180 + 1e-9);
});

test('長距離垂直拖曳與慣性都停在安全上限，不會翻面', () => {
  const down = privateTeamPitchFromDragDelta(4000, 844, 0);
  assert.ok(Math.abs(down + PITCH_DOWN_RAD) < 1e-9);
  assert.ok(privateTeamOrbitHorizontalDot(0, down) > 0);
  const coast = privateTeamPitchMomentumTick(-PITCH_DOWN_RAD + 0.01, -0.02, 32, 844);
  assert.ok(coast.pitch >= -PITCH_DOWN_RAD - 1e-9);
  assert.ok(privateTeamOrbitHorizontalDot(-0.25, coast.pitch) > 0);
});

test('controls 的基準鏡頭常數與 private-team-scene.js 一致', () => {
  const src = readFileSync(join(publicRoot, 'private-team-scene.js'), 'utf8');
  const lookRe = /const camLook = new THREE\.Vector3\(\s*([-\d.]+),\s*([-\d.]+),\s*([-\d.]+)\s*\)/;
  const baseRe = /const camBase = new THREE\.Vector3\(\s*([-\d.]+),\s*([-\d.]+),\s*([-\d.]+)\s*\)/;
  const look = src.match(lookRe);
  const base = src.match(baseRe);
  assert.ok(look && base, '場景檔需保留 camLook／camBase');
  assert.equal(Number(look[1]), PRIVATE_TEAM_CAM_LOOK.x);
  assert.equal(Number(look[2]), PRIVATE_TEAM_CAM_LOOK.y);
  assert.equal(Number(look[3]), PRIVATE_TEAM_CAM_LOOK.z);
  assert.equal(Number(base[1]), PRIVATE_TEAM_CAM_BASE.x);
  assert.equal(Number(base[2]), PRIVATE_TEAM_CAM_BASE.y);
  assert.equal(Number(base[3]), PRIVATE_TEAM_CAM_BASE.z);
});
