import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const tank = await loadPublicModule('pixel-aquarium-tank.js');

function firstSeed(pred, from = 0) {
  for (let s = from; s < from + 200000; s++) if (pred(s)) return s;
  throw new Error('找不到符合的種子');
}

test('稀有色違機率低（約 1/RARE_ODDS），三種花色都會出現', () => {
  const counts = [0, 0, 0, 0];
  const N = 40000;
  for (let s = 0; s < N; s++) counts[tank.rareVariantOf(s * 7919 + 13)]++;
  const rare = counts[1] + counts[2] + counts[3];
  const expect = N / tank.RARE_ODDS;
  assert.ok(rare > expect * 0.7 && rare < expect * 1.3, '稀有數量 ' + rare + ' 應接近 ' + expect);
  for (let k = 1; k <= 3; k++) assert.ok(counts[k] > expect / 3 * 0.6, '第 ' + k + ' 種：' + counts[k]);
});

test('由種子決定：同一隻魚每次、每位觀看者都一樣（後端存的 variantSeed 就是持久化）', () => {
  const seed = firstSeed((s) => tank.rareVariantOf(s) > 0);
  assert.equal(tank.rareVariantOf(seed), tank.rareVariantOf(seed));
  assert.ok(tank.rareVariantInfo(seed).label);
  assert.equal(tank.rareVariantOf(null), 0);
  assert.equal(tank.rareVariantOf('abc'), 0);
});

test('精靈花色編號：稀有 4..6，一般 0..3', () => {
  const rareSeed = firstSeed((s) => tank.rareVariantOf(s) === 2);
  assert.equal(tank.spriteVariantOf(rareSeed), tank.RARE_SPRITE_BASE + 1);
  const plain = firstSeed((s) => tank.rareVariantOf(s) === 0 && tank.variantOf(s) === 3);
  assert.equal(tank.spriteVariantOf(plain), 3);
  assert.equal(tank.normalizeSpriteVariant(6), 6);
  assert.equal(tank.normalizeSpriteVariant(9), 1);
});

test('稀有調色盤明顯可辨：黑雪變炭黑留白紋、冰藍半透明、金鱗金黃', () => {
  const orange = [242, 122, 29, 255];
  const white = [255, 255, 255, 255];
  const outline = [20, 22, 28, 255];
  const px = new Uint8ClampedArray([...orange, ...white, ...outline]);
  const black = tank.tintPixels(px, tank.RARE_SPRITE_BASE);
  assert.ok(black[0] < 90 && black[1] < 90 && black[2] < 100, '橘色變炭黑');
  assert.deepEqual([...black.slice(4, 8)], white, '白紋保留');
  assert.deepEqual([...black.slice(8, 12)], outline, '輪廓不動');
  const ice = tank.tintPixels(px, tank.RARE_SPRITE_BASE + 1);
  assert.ok(ice[2] > ice[0], '冰藍：藍大於紅');
  assert.ok(ice[3] < 255, '冰藍半透明');
  const gold = tank.tintPixels(px, tank.RARE_SPRITE_BASE + 2);
  assert.ok(gold[0] > 200 && gold[1] > 150 && gold[2] < 120, '金鱗金黃');
});

test('tooltip 標示「稀有色違」', () => {
  const seed = firstSeed((s) => tank.rareVariantOf(s) === 1);
  const cap = tank.creatureCaption({ species: 'clown', generation: 2, stage: 'adult', variantSeed: seed });
  assert.match(cap, /^第 2 代.+・稀有色違（黑雪）・成魚$/);
  const plain = firstSeed((s) => tank.rareVariantOf(s) === 0);
  assert.doesNotMatch(tank.creatureCaption({ species: 'clown', generation: 1, stage: 'adult', variantSeed: plain }), /稀有/);
});
