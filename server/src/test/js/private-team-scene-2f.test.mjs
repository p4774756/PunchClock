import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const acu = await loadPublicModule('private-team-2f-acupoints.js');
const { ACUPOINT_DATA, ACUPOINT_DEFAULT_CODES, ACUPOINT_MERIDIANS, acupointsByCodes, acupointsByMeridian, acupointCardModel, acupointMeridianPairs } = acu;

test('OKI-236 二樓穴位：講義十二經絡＋任脈全收，代碼不重複', () => {
  const codes = ACUPOINT_DATA.map((p) => p.code);
  assert.equal(new Set(codes).size, codes.length);
  assert.ok(ACUPOINT_DATA.filter((p) => p.source === 'handout').length >= 151);
  for (const c of ['LU5', 'LI4', 'ST36', 'SP6', 'HT7', 'SI19', 'BL40', 'KI1', 'PC6', 'TE23', 'GB34', 'LR3', 'CV12', 'GV20']) {
    assert.ok(codes.includes(c), c);
  }
  assert.deepEqual(acupointsByCodes(ACUPOINT_DEFAULT_CODES).length, ACUPOINT_DATA.length);
});

test('每個穴都有注音（帶聲調符號、沒有拼音）與 3D 位置', () => {
  for (const p of ACUPOINT_DATA) {
    assert.match(p.zhuyin, /^[\u3105-\u3129\u02ca\u02c7\u02cb\u02d9 ]+$/, p.code + ' ' + p.zhuyin);
    assert.equal(p.zhuyin.split(' ').length, [...p.name].length, p.code);
    assert.doesNotMatch(JSON.stringify(acupointCardModel(p)), /[āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]/);
    assert.ok(p.pts.length === 1 || p.pts.length === 2, p.code);
    for (const v of p.pts) {
      assert.equal(v.length, 6);
      assert.ok(v[1] > -0.01 && v[1] < 1.7, p.code + ' y');
    }
  }
});

test('台灣讀音：背俞的俞讀ㄕㄨˋ、少商的少讀ㄕㄠˋ、曲池的曲讀ㄑㄩ', () => {
  const z = (c) => ACUPOINT_DATA.find((p) => p.code === c).zhuyin;
  assert.equal(z('BL13'), 'ㄈㄟˋ ㄕㄨˋ');
  assert.equal(z('LU11'), 'ㄕㄠˋ ㄕㄤ');
  assert.equal(z('LI11'), 'ㄑㄩ ㄔˊ');
  assert.equal(z('BL2'), 'ㄘㄨㄢˊ ㄓㄨˊ');
});

test('經絡走向：paths 剛好包住該經所有穴，連線不跨經', () => {
  assert.equal(ACUPOINT_MERIDIANS.length, 14);
  for (const m of ACUPOINT_MERIDIANS) {
    const own = new Set(acupointsByMeridian(m.id).map((p) => p.code));
    const inPath = new Set(m.paths.flat());
    assert.deepEqual([...own].sort(), [...inPath].sort(), m.id);
    assert.ok(m.direction && m.short && /^#[0-9a-f]{6}$/i.test(m.color), m.id);
    for (const [a, , b, , mid] of acupointMeridianPairs(ACUPOINT_DATA, m.id)) {
      assert.equal(mid, m.id);
      assert.equal(ACUPOINT_DATA[a].meridianId, m.id);
      assert.equal(ACUPOINT_DATA[b].meridianId, m.id);
    }
  }
});

test('督脈（講義 15–26）與三焦經（125–132）都是講義資料', () => {
  const gv = acupointsByMeridian('GV').map((p) => p.code);
  assert.deepEqual(gv, ['GV2', 'GV3', 'GV4', 'GV8', 'GV11', 'GV14', 'GV15', 'GV16', 'GV20', 'GV23', 'GV24', 'GV26']);
  for (const p of acupointsByMeridian('TE')) assert.equal(p.source, 'handout', p.code);
  assert.equal(ACUPOINT_DATA.find((p) => p.code === 'GV24+').meridianId, 'EX');
});

test('說明卡用講義文字', () => {
  const p = ACUPOINT_DATA.find((x) => x.code === 'ST36');
  const card = acupointCardModel(p);
  assert.equal(card.title, '足三里');
  assert.match(card.loc, /3寸/);
  assert.ok(card.fx.length > 0);
});
