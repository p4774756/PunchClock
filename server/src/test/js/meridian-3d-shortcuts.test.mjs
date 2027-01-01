import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import vm from 'node:vm';

const root = join(process.cwd(), 'server/src/main/resources/public');
const js = readFileSync(join(root, 'js/meridian-pwa.js'), 'utf8');
const html = readFileSync(join(root, 'meridian.html'), 'utf8');

function el(tagName, extra = {}) {
  const out = { tagName, isContentEditable: false, closest: () => null }; return Object.defineProperties(out, Object.getOwnPropertyDescriptors(extra));
}

function setup() {
  const changes = [];
  const steps = [];
  const select = el('SELECT', {
    options: ['all', 'LU', 'LI', 'CV', 'DAI', 'EX', 'region:head-neck', 'region:chest'].map((value) => ({ value, disabled: false })),
    selectedIndex: 0,
    get value() { return this.options[this.selectedIndex].value; },
    set value(v) { this.selectedIndex = this.options.findIndex((o) => o.value === v); },
    dispatchEvent(e) { if (e.type === 'change') changes.push(this.value); return true; },
  });
  let listener = null;
  const doc = {
    activeElement: null,
    querySelector: () => null,
    addEventListener: (type, fn) => { if (type === 'keydown') listener = fn; },
  };
  const a = js.indexOf('  const isTyping = (el) => {');
  const b = js.indexOf('  /** 穴位詳情按 V：');
  const c = js.indexOf('  function cycle3dMeridian(dir) {');
  const d = js.indexOf('  /* ── 選經絡時避免卡住畫面：');
  assert.ok(a >= 0 && b > a && c >= 0 && d > c);
  const ctx = vm.createContext({
    doc,
    win: { Event },
    view3d: { hidden: false },
    merSel3d: select,
    active3dCode: 'LU1',
    card3d: { hidden: false },
    step3dPoint: (dir) => steps.push(dir),
    escape3d: () => {},
  });
  vm.runInContext(js.slice(c, d) + '\n' + js.slice(a, b), ctx);
  function press(key, target = el('BODY'), extra = {}) {
    const e = {
      key, target, defaultPrevented: false,
      preventDefault() { this.defaultPrevented = true; },
      ...extra,
    };
    listener(e);
    return e;
  }
  return { select, changes, steps, press };
}

test('3D：↓／↑ 依下拉選單順序切換經脈，含全部經絡與奇經，並循環', () => {
  const t = setup();
  const seq = [];
  for (let i = 0; i < 6; i++) {
    assert.equal(t.press('ArrowDown').defaultPrevented, true);
    seq.push(t.select.value);
  }
  assert.deepEqual(seq, ['LU', 'LI', 'CV', 'DAI', 'EX', 'all']);
  t.press('ArrowUp');
  assert.equal(t.select.value, 'EX');
  t.press('Up');
  assert.equal(t.select.value, 'DAI');
  t.press('Down', t.select);
  assert.equal(t.select.value, 'EX');
  // 從依部位可回到經脈循環
  t.select.value = 'region:head-neck';
  t.press('ArrowDown');
  assert.equal(t.select.value, 'all');
  t.select.value = 'region:chest';
  t.press('ArrowUp');
  assert.equal(t.select.value, 'EX');
  assert.equal(t.changes.length, 11, '每次切換都觸發與下拉選單相同的 change 流程');
});

test('3D：經脈下拉選單保留焦點時，←／→ 仍切換穴位', () => {
  const t = setup();
  assert.equal(t.press('ArrowRight', t.select).defaultPrevented, true);
  assert.equal(t.press('ArrowLeft', t.select).defaultPrevented, true);
  assert.deepEqual(t.steps, [1, -1]);
  assert.deepEqual(t.changes, []);
});

test('3D：搜尋框、其他輸入欄位與其他下拉選單不被方向鍵快捷鍵接管', () => {
  const t = setup();
  const targets = [
    el('INPUT', { type: 'search' }),
    el('TEXTAREA'),
    el('SELECT'),
    el('DIV', { isContentEditable: true }),
  ];
  for (const target of targets) {
    for (const key of ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown']) {
      assert.equal(t.press(key, target).defaultPrevented, false);
    }
  }
  const result = el('BUTTON', { closest: (s) => (s === '[data-mer-3d-search-box]' ? {} : null) });
  t.press('ArrowDown', result);
  for (const extra of [{ ctrlKey: true }, { metaKey: true }, { altKey: true }, { shiftKey: true }, { isComposing: true }]) {
    t.press('ArrowDown', el('BODY'), extra);
  }
  assert.deepEqual(t.steps, []);
  assert.deepEqual(t.changes, []);
  assert.equal(t.select.value, 'all');
});

test('3D 底部提示列顯示 ↑／↓ 切換經脈', () => {
  const i = html.indexOf('data-mer-keys-3d');
  const bar = html.slice(i, html.indexOf('</span>', i));
  assert.ok(bar.includes('<b>[↑↓]</b> 切換經脈'));
  assert.ok(bar.includes('<b>[← / →]</b> 上一穴／下一穴'));
});
