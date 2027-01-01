import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const publicRoot = join(process.cwd(), 'server/src/main/resources/public');
const acu = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints.json'), 'utf8'));
const p3d = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints-3d.json'), 'utf8'));
const skin = JSON.parse(readFileSync(join(publicRoot, 'meridian-data/acupoints-3d-skin-v16.json'), 'utf8'));
const html = readFileSync(join(publicRoot, 'meridian.html'), 'utf8');

const EXPECTED_14 = {
  LU: 11, LI: 20, ST: 45, SP: 21, HT: 9, SI: 19, BL: 67,
  KI: 27, PC: 9, TE: 23, GB: 44, LR: 14, CV: 24, GV: 28,
};

test('完整 361 十四經標準穴位＋3 經外奇穴＝364 穴，各經絡穴數精確無重複', () => {
  assert.equal(acu.points.length, 364);
  assert.equal(p3d.pointCount, 364);
  assert.equal(p3d.points.length, 364);
  assert.equal(skin.pointCount, 364);
  assert.equal(skin.totalSites, 675);

  const ids = new Set(acu.points.map((p) => p.code));
  assert.equal(ids.size, 364, '所有穴位代碼應唯一');

  const merMap = new Map(acu.meridians.map((m) => [m.id, m]));
  let sum14 = 0;
  for (const [mid, exp] of Object.entries(EXPECTED_14)) {
    const m = merMap.get(mid);
    assert.ok(m, '缺少經絡: ' + mid);
    const stdCodes = m.codes.filter((c) => !c.endsWith('+') && !c.startsWith('EX'));
    assert.equal(stdCodes.length, exp, mid + ' 應有 ' + exp + ' 穴，實為 ' + stdCodes.length);
    for (let i = 1; i <= exp; i++) {
      assert.ok(ids.has(mid + i), '缺少標準穴位: ' + mid + i);
    }
    sum14 += exp;
  }
  assert.equal(sum14, 361);
  for (const ex of ['EX-HN4', 'EX-HN5', 'GV24+']) {
    assert.ok(ids.has(ex), '應保留既有經外奇穴: ' + ex);
  }
});

test('全部 364 穴皆有注音、定位、主治、解剖，原有 165 穴保留講義編號，新增 199 穴無講義編號且 LU6 維持尺澤下3寸', () => {
  let withHandout = 0;
  let withoutHandout = 0;
  for (const p of acu.points) {
    assert.ok(p.name && p.name.trim(), p.code + ' 缺穴名');
    assert.ok(p.zhuyin && p.zhuyin.trim(), p.code + ' 缺注音');
    assert.ok(p.loc && p.loc.trim(), p.code + ' 缺定位');
    assert.ok(p.fx && p.fx.trim() && p.fxLine && p.fxLine.trim(), p.code + ' 缺主治');
    assert.ok(p.anatomy && p.anatomy.trim().length >= 4, p.code + ' 缺解剖說明');
    assert.doesNotMatch(JSON.stringify(p), /打卡/, p.code + ' 不應出現禁用詞');
    if (p.handout) withHandout++;
    else withoutHandout++;
  }
  assert.ok(withHandout >= 160, '應保留既有講義穴編號');
  assert.ok(withoutHandout >= 199, '新增標準定位穴不應有講義編號');
  const lu6 = acu.points.find((p) => p.code === 'LU6');
  assert.match(lu6.loc, /尺澤\)?下\s*3\s*寸/, 'LU6 孔最應維持使用者指定的講義定位「尺澤下3寸」');
});

test('全部 675 處 3D 點位皆具左右對稱（雙側）或正中線（任督），且同側不重疊', () => {
  const byCode = new Map(p3d.points.map((p) => [p.code, p]));
  let midCount = 0;
  let biCount = 0;
  const rightPts = [];
  for (const p of acu.points) {
    const e = byCode.get(p.code);
    assert.ok(e && Array.isArray(e.pts), p.code + ' 缺 3D 點位');
    const isMid = p.meridianId === 'CV' || p.meridianId === 'GV' || p.code === 'GV24+';
    if (isMid) {
      assert.equal(e.pts.length, 1, p.code + ' 正中線穴位應為 1 點');
      assert.ok(Math.abs(e.pts[0][0]) < 0.002, p.code + ' 應在 X=0 正中線');
      midCount++;
    } else {
      assert.equal(e.pts.length, 2, p.code + ' 雙側穴位應為 2 點');
      const [r, l] = e.pts;
      assert.ok(r[0] > 0 && l[0] < 0, p.code + ' 左右側符號應相反');
      assert.ok(Math.abs(r[0] + l[0]) < 0.006, p.code + ' 左右 X 不對稱');
      assert.ok(Math.abs(r[1] - l[1]) < 0.006, p.code + ' 左右 Y 不對稱');
      assert.ok(Math.abs(r[2] - l[2]) < 0.006, p.code + ' 左右 Z 不對稱');
      biCount++;
    }
    rightPts.push([p.code, e.pts[0].slice(0, 3)]);
  }
  assert.equal(midCount, 53);
  assert.equal(biCount, 311);
  assert.equal(midCount + biCount * 2, 675);

  // No accidental duplicate/overlapping points closer than 2.5mm on the same side
  for (let i = 0; i < rightPts.length; i++) {
    const [c1, p1] = rightPts[i];
    for (let j = i + 1; j < rightPts.length; j++) {
      const [c2, p2] = rightPts[j];
      const d = Math.hypot(p1[0] - p2[0], p1[1] - p2[1], p1[2] - p2[2]);
      assert.ok(d >= 0.0025, `${c1} 與 ${c2} 距離僅 ${(d * 1000).toFixed(1)}mm，疑似重疊`);
    }
  }
});

test('奇經八脈交會穴與八脈交會穴皆已收錄並在經絡規則頁與 3D 頁可點擊跳轉', () => {
  const byCode = new Map(acu.points.map((p) => [p.code, p]));
  for (const c of ['SP4', 'PC6', 'GB41', 'TE5', 'SI3', 'BL62', 'LU7', 'KI6', 'CV1', 'ST30', 'KI9', 'BL63', 'GB26', 'GB27', 'GB28']) {
    assert.ok(byCode.has(c), '應收錄奇經交會穴: ' + c);
    assert.ok(html.includes('#/3d/' + c), 'meridian.html 應包含可點擊連結 #/3d/' + c);
  }
  assert.match(html, /共 364 穴/);
  assert.match(html, /675 點位/);
});
