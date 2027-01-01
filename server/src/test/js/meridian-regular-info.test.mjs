import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const base = new URL('../../main/resources/public/', import.meta.url);
const read = (n) => readFileSync(new URL(n, base), 'utf8');
const data = JSON.parse(read('meridian-data/acupoints.json'));
const js = read('js/meridian-pwa.js');
const byCode = new Map(data.points.map((p) => [p.code, p]));
const pairs = [['LU', 'LI'], ['ST', 'SP'], ['HT', 'SI'], ['BL', 'KI'], ['PC', 'TE'], ['GB', 'LR']];
const ids = pairs.flat();

const start = js.indexOf('  function regularMeridianDetails(');
const end = js.indexOf('  /** 上方經絡簡介卡不蓋住', start);
const ctx = {
  state: { data, byCode },
  find3dMeridian: (id) => data.meridians.find((m) => m.id === id),
  esc: (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]),
};
vm.createContext(ctx);
vm.runInContext(js.slice(start, end) + String.fromCharCode(10) + 'globalThis.render = regularMeridianDetails;', ctx);

test('十二正經皆有完整且可互相對應的簡介資料', () => {
  assert.deepEqual(data.meridians.filter((m) => m.regularInfo).map((m) => m.id).sort(), [...ids].sort());
  for (const id of ids) {
    const m = data.meridians.find((x) => x.id === id);
    const i = m.regularInfo;
    for (const k of ['paired', 'time', 'direction', 'course', 'moving', 'generated', 'yuan', 'luo', 'xi', 'mu', 'shu']) {
      assert.equal(typeof i[k], 'string', id + ' ' + k);
      assert.ok(i[k].trim(), id + ' 缺少 ' + k);
    }
    assert.ok(pairs.some((p) => p.includes(id) && p.includes(i.paired) && id !== i.paired), id + ' 表裡經錯誤');
    assert.equal(data.meridians.find((x) => x.id === i.paired).regularInfo.paired, id);
    assert.match(i.time, /^[子丑寅卯辰巳午未申酉戌亥]時 \d+–\d+ 點$/);
    assert.ok(['胸走手', '手走頭', '頭走足', '足走腹胸'].includes(i.direction), id);
    assert.match(i.course, /^起於/);
    assert.match(i.course, /止於|末穴/);
    assert.equal(i.five.length, 5, id + ' 五輸穴');
    assert.equal(new Set(i.five).size, 5);
    for (const c of [i.yuan, i.luo, i.xi, ...i.five]) assert.equal(byCode.get(c)?.meridianId, id, id + ' ' + c);
    assert.equal(byCode.get(i.shu)?.meridianId, 'BL');
    assert.doesNotMatch(JSON.stringify(i), /打卡/);
  }
  const si = data.meridians.find((m) => m.id === 'SI').regularInfo;
  assert.equal(si.time, '未時 13–15 點');
  assert.deepEqual([si.yuan, si.luo, si.xi, ...si.five], ['SI4', 'SI7', 'SI6', 'SI1', 'SI2', 'SI3', 'SI5', 'SI8']);
  assert.equal(new Set(ids.map((id) => data.meridians.find((m) => m.id === id).regularInfo.time)).size, 12);
});

test('十二正經卡片的每個穴位晶片與表裡經連結皆指向存在的資料', () => {
  for (const id of ids) {
    const html = ctx.render(id);
    for (const label of ['循行', '表裡經', '流注時辰', '特定穴', '五輸穴', '主治概要']) assert.ok(html.includes('<dt>' + label + '</dt>'), id + label);
    const chips = [...html.matchAll(/data-mer-v-point="([^"]+)"/g)].map((m) => m[1]);
    assert.equal(chips.length, 10, id);
    for (const c of chips) {
      assert.ok(byCode.has(c), id + ' 不存在的穴位 ' + c);
      assert.ok(html.includes('href="#/3d/' + c + '"'));
    }
    const pair = [...html.matchAll(/data-mer-v-meridian="([^"]+)"/g)];
    assert.equal(pair.length, 1);
    assert.ok(ids.includes(pair[0][1]));
    assert.ok(html.includes('href="#/3d/m/' + pair[0][1] + '"'));
  }
  assert.equal(ctx.render('CV'), '');
  assert.ok(read('meridian.html').includes('data-mer-3d-v="regular"'));
});
