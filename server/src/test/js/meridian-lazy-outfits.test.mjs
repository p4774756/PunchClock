import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const pub = new URL('../../main/resources/public/', import.meta.url);
const js = readFileSync(new URL('js/meridian-3d.js', pub), 'utf8');

function setup({ fail = false } = {}) {
  const body = { isSkinnedMesh: true, skeleton: {} };
  const calls = [];
  const pending = [];
  const ctx = {
    builtOccupations: new Set(),
    occupationLoadPromises: new Map(),
    occupationGlbApplied: new Set(),
    bodyMeshes: [body],
    activeOutfit: 'nurse',
    disposed: false,
    normalizeOccupation: (id) => id,
    OCCUPATION_GLB_CONFIG: { nurse: [{ url: 'nurse.glb' }], doctor: [{ url: 'doctor.glb' }], yoga: [] },
    loadGlbPieces: (url) => {
      calls.push('load:' + url);
      return new Promise((resolve) => pending.push(() => resolve(fail ? [] : [{ url }])));
    },
    buildOccupationPieces: (_body, id, opts = {}) => {
      calls.push('build:' + id + (opts.withGlb ? ':overlay' : ''));
      return [{}];
    },
    fitOccupationAccessories: (glbPieces, overlays) => {
      assert.equal(glbPieces.length, 1);
      assert.equal(overlays.length, 1);
      calls.push('fit:' + ctx.activeOutfit);
    },
    addOccupationPieceMeshes: (_body, id, _pieces, tag) => calls.push('add:' + id + ':' + tag),
    syncCoverupVisibility() {},
    applyOccupationColors() {},
    renderOnce() {},
  };
  vm.createContext(ctx);
  const start = js.indexOf('  function loadOccupationGlb(outfitId)');
  const end = js.indexOf('  function applyOccupationColors()');
  vm.runInContext(js.slice(start, end), ctx);
  return { ctx, calls, pending };
}

test('只建立選取的服裝，並快取已建立的服裝', async () => {
  const { ctx, calls, pending } = setup();
  const first = ctx.ensureOccupationMeshes();
  pending.shift()();
  await first;
  assert.deepEqual(calls, ['load:nurse.glb', 'add:nurse:glb', 'build:nurse:overlay', 'fit:nurse', 'add:nurse:overlay']);
  await ctx.ensureOccupationMeshes();
  assert.equal(calls.length, 5);

  ctx.activeOutfit = 'yoga';
  await ctx.ensureOccupationMeshes();
  assert.deepEqual(calls.slice(5), ['build:yoga', 'add:yoga:proc']);
});

test('連續切換時不安裝已取消的服裝；載入失敗時建立替代服裝', async () => {
  const { ctx, calls, pending } = setup({ fail: true });
  const nurse = ctx.ensureOccupationMeshes();
  ctx.activeOutfit = 'doctor';
  const doctor = ctx.ensureOccupationMeshes();
  pending.shift()();
  await nurse;
  assert.equal(ctx.builtOccupations.has('nurse'), false);
  pending.shift()();
  await doctor;
  assert.deepEqual([...ctx.builtOccupations], ['doctor']);
  assert.ok(calls.includes('add:doctor:proc'));
});

test('下載完成後分階段回報建立進度', () => {
  const init = js.slice(js.indexOf('  async function init()'));
  for (const text of ['設定人體材質與骨架', '設定內衣褲與髮型', '綁定穴位與經絡', '準備目前選擇的服裝']) {
    assert.ok(init.includes(text), text);
  }
  const pwa = readFileSync(new URL('js/meridian-pwa.js', pub), 'utf8');
  assert.match(pwa, /initialOutfit: activeOutfit3d/);
});
