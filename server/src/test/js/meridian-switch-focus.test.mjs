import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const base = new URL('../../main/resources/public/', import.meta.url);
const read = (name) => fs.readFileSync(new URL(name, base), 'utf8');
const js = read('js/meridian-pwa.js');
const data = JSON.parse(read('meridian-data/acupoints.json'));

function between(start, end) {
  const a = js.indexOf(start);
  const b = js.indexOf(end, a + start.length);
  assert.ok(a >= 0 && b > a, `找不到程式片段：${start}`);
  return js.slice(a, b);
}

function setup(hash = '#/3d/LI15', ready = true) {
  const frames = [];
  const card = { hidden: false, code: null };
  let change = null;
  const viewer = {
    ready, meridian: 'LI', region: null, focused: 'LI15', focus: [],
    isReady() { return this.ready; },
    resize() {},
    setHairVisible() {},
    setCoverupOpacity() {},
    setMeridian(id) { this.meridian = id; this.region = null; },
    setRegion(id) { this.meridian = 'all'; this.region = id; },
    focusCode(code, opts) { this.focused = code; this.focus.push({ code, opts: { ...opts } }); },
  };
  let options;
  const ctx = {
    state: { data, byCode: new Map(data.points.map((p) => [p.code, p])) },
    viewer3d: viewer, viewer3dPromise: null, active3dCode: 'LI15',
    doc: { title: '' },
    win: {
      location: { pathname: '/meridian', search: '', hash },
      history: { replaceState(_, __, url) { ctx.win.location.hash = url.slice(url.indexOf('#')); } },
      requestAnimationFrame(fn) { frames.push(fn); },
      setTimeout(fn) { frames.push(fn); },
    },
    merSel3d: { value: 'LI', addEventListener(_, fn) { change = fn; } },
    $: () => null,
    show3dCard(code) { ctx.active3dCode = code && ctx.state.byCode.has(code) ? code : null; card.code = ctx.active3dCode; card.hidden = !code; },
    populate3dMeridians() {},
    close3dSearch() {}, set3dSearchOpen() {}, search3dEl: null,
    host3d: null, loading3d: null, err3d: null, status3d: null,
    syncPosePanelInset() {}, applyOutfitStyleToViewer3d() {}, opSlider3d: null, hairOn3d: true,
    view3d: { hidden: false },
  };
  const onReady = between('        onReady: () => {', '        onSelectPoint: (code) => {');
  const src = [
    between('  function parse3dCode(hash) {', '  function populate3dMeridians() {'),
    between('  function step3dPoint(dir) {', '  function ensureViewer3d() {'),
    between('  function parse3dMeridian(hash) {', '  /* ── #1863 經絡規則頁 ── */'),
    between('  if (merSel3d) merSel3d.addEventListener(', '  if (view3d) view3d.addEventListener('),
    between('  function pick3dSearchResult(code) {', '  if (search3dEl) {'),
    `globalThis.readyHandlers = ({${onReady}});`,
    'globalThis.api = { enter3d, step3dPoint, pick3dSearchResult, cancelPending3dFilter, first3dMeridianPoint };',
  ].join('\n');
  // ensureViewer3d 在尚未載入時由瀏覽器延後呼叫
  ctx.ensureViewer3d = () => {};
  vm.createContext(ctx);
  vm.runInContext(src, ctx);
  const flush = () => { let n = 0; while (frames.length) { assert.ok(n++ < 100); frames.shift()(); } };
  return {
    ctx, viewer, card, flush,
    change(val) { ctx.merSel3d.value = val; change(); },
    ready() { viewer.ready = true; ctx.readyHandlers.onReady(); },
    api: ctx.api,
  };
}

test('3D 切換每條經絡（含任脈、督脈、經外奇穴）會選取第一穴並移動鏡頭', () => {
  const t = setup();
  for (const m of data.meridians) {
    t.change(m.id);
    assert.equal(t.card.code, m.codes[0], m.id);
    assert.equal(t.card.hidden, false);
    assert.equal(t.ctx.win.location.hash, '#/3d/m/' + m.id);
    t.flush();
    assert.equal(t.ctx.merSel3d.value, m.id);
    assert.equal(t.viewer.meridian, m.id);
    assert.equal(t.viewer.focused, m.codes[0]);
    assert.notEqual(t.viewer.focus.at(-1).opts.moveCamera, false);
    t.api.step3dPoint(1);
    assert.equal(t.card.code, m.codes[1]);
    assert.equal(t.ctx.win.location.hash, '#/3d/' + encodeURIComponent(m.codes[1]));
    t.api.step3dPoint(-1);
    assert.equal(t.card.code, m.codes[0]);
  }
  assert.equal(t.api.first3dMeridianPoint('LU'), 'LU1');
});

test('3D 深連結：經絡連結定位第一穴，指定穴位連結以該穴為準', () => {
  for (const ready of [false, true]) {
    for (const m of data.meridians) {
      const t = setup('#/3d/m/' + m.id, ready);
      t.api.enter3d(null);
      if (!ready) t.ready();
      assert.equal(t.card.code, m.codes[0], m.id);
      assert.equal(t.viewer.meridian, m.id);
      assert.equal(t.viewer.focused, m.codes[0]);
    }
    for (const hash of ['#/3d/LU5', '#/3d/p/LU5']) {
      const t = setup(hash, ready);
      t.api.enter3d('LU5');
      if (!ready) t.ready();
      assert.equal(t.card.code, 'LU5');
      assert.equal(t.viewer.focused, 'LU5');
      assert.equal(t.ctx.merSel3d.value, 'LU');
    }
  }
});

test('3D 快速切換與模型載入前切換，以最後選擇為準；搜尋可取消尚未完成的切換', () => {
  const t = setup();
  t.change('LU');
  t.change('GV');
  t.flush();
  assert.equal(t.card.code, 'GV26');
  assert.equal(t.viewer.focused, 'GV26');

  t.change('BL');
  t.api.pick3dSearchResult('LI4');
  t.flush();
  assert.equal(t.card.code, 'LI4');
  assert.equal(t.viewer.focused, 'LI4');
  assert.equal(t.viewer.meridian, 'LI');
  assert.equal(t.ctx.win.location.hash, '#/3d/LI4');

  const loading = setup('#/3d/LI15', false);
  loading.change('LU');
  loading.flush();
  loading.ready();
  assert.equal(loading.card.code, 'LU1');
  assert.equal(loading.viewer.focused, 'LU1');
  assert.equal(loading.ctx.merSel3d.value, 'LU');
});

test('3D 依部位與全部經絡維持原有篩選，且不再保留舊的經絡網址', () => {
  const t = setup();
  t.change('LU');
  t.flush();
  t.change('region:back');
  t.flush();
  assert.equal(t.viewer.region, 'back');
  assert.equal(t.card.hidden, true);
  assert.equal(t.ctx.win.location.hash, '#/3d');

  t.change('all');
  t.flush();
  assert.equal(t.viewer.meridian, 'all');
  assert.equal(t.viewer.region, null);
});
