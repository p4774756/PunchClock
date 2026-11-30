import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const jsRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js');
const read = (f) => readFileSync(join(jsRoot, f), 'utf8');

test('泡泡畫布尺寸變了就 dispose 貼圖，避免暖機先上傳的「…」尺寸卡住變成「- - -」', () => {
  const room = read('private-team-scene-room.js');
  const start = room.indexOf('export function makeBubbleDrawer()');
  const block = room.slice(start, room.indexOf('export function lampGlowTexture', start));
  assert.match(block, /canvas\.width !== uploadedW \|\| canvas\.height !== uploadedH/);
  assert.match(block, /tex\.dispose\(\)/);
  assert.ok(block.indexOf('tex.dispose()') < block.indexOf('tex.needsUpdate = true'), '要先 dispose 再標記更新');
  // 過場暖機確實會先 initTexture，這就是會卡住尺寸的原因。
  assert.match(read('private-team-transition.js'), /renderer\.initTexture\(tex\)/);
});

test('特助泡泡畫在最上層，不會被左牆那側吃掉半邊', () => {
  const oki = read('private-team-scene-oki-staff.js');
  assert.match(oki, /map: bubbleDrawer\.tex, transparent: true, depthWrite: false, depthTest: false/);
});
