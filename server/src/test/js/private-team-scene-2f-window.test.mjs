import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const srcPath = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js/private-team-scene-2f.js');
const src = readFileSync(srcPath, 'utf8');
const {
  FLOOR2_WINDOW,
  FLOOR2_WALL_H,
  FLOOR2_WINDOW_FRAME,
  FLOOR2_PLANT,
  FLOOR2_GIRL_ANCHOR
} = await loadPublicModule('private-team-scene-2f.js');
const { FLOOR_SIZE, FLOOR_HALF, COL } = await loadPublicModule('private-team-scene-room.js');

test('二樓落地窗：接近地板到天花板，寬度佔後牆大部分', () => {
  const w = FLOOR2_WINDOW;
  assert.ok(w.y0 <= 0.08, '窗下緣接近地板，got ' + w.y0);
  assert.ok(w.y1 >= FLOOR2_WALL_H - 0.12, '窗上緣接近天花板，got ' + w.y1);
  assert.ok(w.y1 - w.y0 >= FLOOR2_WALL_H * 0.85, '窗高不夠');
  assert.ok(w.x1 - w.x0 >= FLOOR_SIZE * 0.7, '窗寬應佔後牆大部分');
  assert.ok(w.x0 > -FLOOR_HALF && w.x1 < FLOOR_HALF, '窗要留兩側牆');
});

test('細深色窗櫺與一樓框色相同，日夜都不改色', () => {
  assert.equal(FLOOR2_WINDOW_FRAME, 0x141c28);
  assert.equal(FLOOR2_WINDOW_FRAME, COL.frame);
  assert.match(src, /floor2WindowMullion/);
  assert.match(src, /name = 'floor2WindowMullion'/);
  assert.doesNotMatch(src, /mats\.frame\.color\.setHex|mats\.frame\.emissive/);
});

test('夜空底部有靜態城市光暈；天空貼圖不會在 tick 裡重畫或重傳', () => {
  assert.match(src, /城市光暈/);
  assert.match(src, /#5a3a38/);
  assert.match(src, /canvasTex\(512, 512/);
  const tickAt = src.indexOf('function tick(');
  assert.ok(tickAt > 0);
  const tickBody = src.slice(tickAt, src.indexOf('\n  const api', tickAt));
  assert.doesNotMatch(tickBody, /needsUpdate|canvasTex|skyTexture|skyMat|getContext\(/);
  assert.match(src, /tick 絕不重畫或重傳/);
});

test('踢腳板不橫過玻璃，盆栽與模特在窗前、不穿過玻璃', () => {
  assert.match(src, /不要橫過落地窗玻璃/);
  const backZ = -FLOOR_HALF;
  assert.ok(FLOOR2_PLANT.z > backZ + 0.25, '盆栽要在窗牆前方');
  assert.ok(FLOOR2_GIRL_ANCHOR.z > backZ + 0.8, '模特要離後牆夠遠');
  assert.ok(FLOOR2_PLANT.x > FLOOR2_WINDOW.x0 && FLOOR2_PLANT.x < FLOOR2_WINDOW.x1 + 0.2);
  assert.ok(FLOOR2_GIRL_ANCHOR.x > FLOOR2_WINDOW.x0 && FLOOR2_GIRL_ANCHOR.x < FLOOR2_WINDOW.x1);
});
