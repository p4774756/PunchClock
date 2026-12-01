import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const acu = await loadPublicModule('private-team-2f-acupoints.js');
const { ACUPOINT_DATA, ACUPOINT_DEFAULT_CODES, ACUPOINT_MERIDIANS, acupointsByCodes, acupointsByMeridian, acupointCardModel, acupointMeridianPairs, sampleMeridianPolyline } = acu;

test('OKI-236 二樓穴位：講義十二經絡＋任脈全收，代碼不重複', () => {
  const codes = ACUPOINT_DATA.map((p) => p.code);
  assert.equal(new Set(codes).size, codes.length);
  assert.ok(ACUPOINT_DATA.filter((p) => p.source === 'handout').length >= 151);
  for (const c of ['LU5', 'LI4', 'ST36', 'SP6', 'HT7', 'SI19', 'BL40', 'KI1', 'PC6', 'TE23', 'GB34', 'LR3', 'CV12', 'GV20']) {
    assert.ok(codes.includes(c), c);
  }
  assert.deepEqual(acupointsByCodes(ACUPOINT_DEFAULT_CODES).length, ACUPOINT_DATA.length);
});

test('肺經講義外補中府、雲門：標準取穴、注音、左右都在體表', () => {
  const lu1 = ACUPOINT_DATA.find((p) => p.code === 'LU1');
  const lu2 = ACUPOINT_DATA.find((p) => p.code === 'LU2');
  assert.ok(lu1 && lu2);
  assert.equal(lu1.name, '中府');
  assert.equal(lu2.name, '雲門');
  assert.equal(lu1.zhuyin, 'ㄓㄨㄥ ㄈㄨˇ');
  assert.equal(lu2.zhuyin, 'ㄩㄣˊ ㄇㄣˊ');
  assert.equal(lu1.source, 'standard');
  assert.equal(lu2.source, 'standard');
  assert.equal(lu1.group, '講義外');
  assert.equal(lu2.group, '講義外');
  assert.match(lu1.fx, /募穴/);
  assert.equal(lu1.pts.length, 2);
  assert.equal(lu2.pts.length, 2);
  assert.ok(lu1.pts[0][0] > 0 && lu1.pts[1][0] < 0);
  assert.ok(lu2.pts[0][0] > 0 && lu2.pts[1][0] < 0);
  assert.ok(lu2.pts[0][1] > lu1.pts[0][1], '雲門應在中府上方');
  const lu5 = ACUPOINT_DATA.find((p) => p.code === 'LU5');
  assert.ok(lu1.pts[0][1] > lu5.pts[0][1], '中府應在尺澤上方');
  const lu = ACUPOINT_MERIDIANS.find((m) => m.id === 'LU');
  assert.deepEqual(lu.paths[0], ['LU1', 'LU2', 'LU5', 'LU6', 'LU7', 'LU9', 'LU10', 'LU11']);
  assert.equal(ACUPOINT_DATA.length, 164);
  assert.ok(ACUPOINT_DEFAULT_CODES.includes('LU1') && ACUPOINT_DEFAULT_CODES.includes('LU2'));
  const card = acupointCardModel(lu1);
  assert.equal(card.title, '中府');
  assert.equal(card.group, '講義外');
  assert.doesNotMatch(JSON.stringify(card), /zhongfu|yunmen|pinyin|[āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]/i);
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


test('任脈天突到膻中會沿表面取樣，避免直線穿胸', () => {
  const cv17 = ACUPOINT_DATA.find((p) => p.code === 'CV17').pts[0];
  const cv22 = ACUPOINT_DATA.find((p) => p.code === 'CV22').pts[0];
  const a = cv17.slice(0, 3);
  const na = cv17.slice(3);
  const b = cv22.slice(0, 3);
  const nb = cv22.slice(3);
  const len = Math.hypot(b[0] - a[0], b[1] - a[1], b[2] - a[2]);
  assert.ok(len > 0.12, '天突與膻中距離應明顯長於一般相鄰穴');
  const poly = sampleMeridianPolyline(a, na, b, nb, null, 0.012);
  assert.ok(poly.length >= 10, '長距要切成多段，現在是 ' + poly.length);
  const dense = sampleMeridianPolyline(a, na, b, nb, null);
  assert.ok(dense.length >= poly.length, '預設間距應更密');
  const near = (p, q) => p.every((v, i) => Math.abs(v - q[i]) < 1e-9);
  assert.ok(near(poly[0], a), '起點應是膻中');
  assert.ok(near(poly[poly.length - 1], b), '終點應是天突');
  const short = sampleMeridianPolyline(a, na, a, na, null, 0.012);
  assert.equal(short.length, 2);
  const lifted = sampleMeridianPolyline(a, na, b, nb, (p, n) => [p[0] + n[0] * 0.01, p[1] + n[1] * 0.01, p[2] + n[2] * 0.01], 0.02);
  assert.ok(lifted.length >= 7);
  assert.notDeepEqual(lifted[0], a);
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

const { readFileSync } = await import('node:fs');
const { dirname, join } = await import('node:path');
const { fileURLToPath } = await import('node:url');
const regions = await loadPublicModule('private-team-2f-regions.js');
const {
  ACUPOINT_REGIONS,
  acuFilterCompactLabel,
  acuFilterHtml,
  acupointCardModelWithRegion,
  regionCodes,
  regionDefaultFacingBack,
  regionForCode,
  regionInfoText,
  regionOrder
} = regions;

const PRIMARY_NAMES = {
  'head-neck': ['百會', '上星', '印堂', '水溝', '承漿', '廉泉', '天突', '攢竹', '睛明', '迎香', '陽白', '魚腰', '承泣', '四白', '巨髎', '地倉', '人迎', '絲竹空', '太陽', '瞳子髎', '顴髎', '耳門', '聽宮', '聽會', '頰車', '翳風', '肩井', '缺盆', '風府', '風池', '瘂門', '天柱', '大椎'],
  chest: ['膻中', '神封', '乳中', '天池', '天谿'],
  abdomen: ['巨闕', '神闕', '肓俞', '天樞', '大橫', '帶脈'],
  back: ['厥陰俞', '膏肓', '天宗', '肩貞'],
  waist: ['命門', '腎俞', '志室'],
  buttock: ['腰俞', '下髎', '白環俞', '秩邊'],
  shoulder: ['肩髃', '肩髎', '臑俞'],
  elbow: ['尺澤', '曲澤', '少海', '曲池', '天井', '小海'],
  wrist: ['太淵', '大陵', '神門', '陽谿', '陽池', '陽谷'],
  hip: ['環跳', '衝門'],
  knee: ['犢鼻', '陽陵泉', '委中', '陰陵泉', '曲泉', '陰谷'],
  ankle: ['解谿', '丘墟', '崑崙', '中封', '商丘', '太谿']
};

const byCode = new Map(ACUPOINT_DATA.map((p) => [p.code, p]));

test('講義基準穴 12 區：主名單人數與穴名都在穴位資料裡', () => {
  assert.equal(ACUPOINT_REGIONS.length, 12);
  for (const r of ACUPOINT_REGIONS) {
    const names = PRIMARY_NAMES[r.id];
    assert.ok(names, r.id);
    assert.equal(r.codes.length, names.length, r.title + ' count');
    assert.deepEqual(r.codes.map((c) => {
      const p = byCode.get(c);
      assert.ok(p, r.title + ' missing ' + c);
      return p.name;
    }), names, r.title);
  }
  assert.equal(PRIMARY_NAMES['head-neck'].length, 33);
  assert.equal(PRIMARY_NAMES.knee.length, 6);
  assert.equal(PRIMARY_NAMES.ankle.length, 6);
});

test('背俞依椎骨補進背部或腰部，主名單不重複', () => {
  const back = ACUPOINT_REGIONS.find((r) => r.id === 'back');
  const waist = ACUPOINT_REGIONS.find((r) => r.id === 'waist');
  assert.deepEqual(back.extraCodes, ['BL11', 'BL12', 'BL13', 'BL15', 'BL16', 'BL17', 'BL18', 'BL19', 'BL20', 'BL21']);
  assert.deepEqual(waist.extraCodes, ['BL22']);
  for (const c of back.extraCodes.concat(waist.extraCodes)) {
    assert.ok(byCode.has(c), c);
    assert.equal(back.codes.includes(c) || waist.codes.includes(c), false, 'primary dup ' + c);
  }
  assert.equal(regionCodes(back).length, 14);
  assert.equal(regionCodes(waist).length, 4);
  assert.equal(regionForCode('BL13').id, 'back');
  assert.equal(regionForCode('BL22').id, 'waist');
  assert.equal(regionForCode('BL14').id, 'back');
  assert.equal(regionForCode('BL23').id, 'waist');
});

test('胸部補上講義外的雲門、中府，主名單不重複', () => {
  const chest = ACUPOINT_REGIONS.find((r) => r.id === 'chest');
  assert.deepEqual(chest.extraCodes, ['LU2', 'LU1']);
  assert.equal(chest.codes.includes('LU1') || chest.codes.includes('LU2'), false);
  assert.equal(regionCodes(chest).length, 7);
  assert.equal(regionForCode('LU1').id, 'chest');
  assert.equal(regionForCode('LU2').id, 'chest');
  assert.equal(regionInfoText('chest'), '二、胸部・7 穴');
});


test('區域說明卡與上一穴／下一穴照講義順序', () => {
  assert.equal(regionInfoText('knee'), '十一、膝關節・6 穴');
  assert.equal(regionInfoText('back'), '四、背部・14 穴');
  const order = regionOrder(ACUPOINT_DATA, 'knee');
  assert.deepEqual(order.map((i) => ACUPOINT_DATA[i].name), PRIMARY_NAMES.knee);
  const card = acupointCardModelWithRegion(byCode.get('ST35'));
  assert.equal(card.title, '犢鼻');
  assert.equal(card.region, '十一、膝關節');
  assert.doesNotMatch(JSON.stringify(card), /[āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]/);
  assert.equal(regionDefaultFacingBack('back'), true);
  assert.equal(regionDefaultFacingBack('waist'), true);
  assert.equal(regionDefaultFacingBack('buttock'), true);
  assert.equal(regionDefaultFacingBack('knee'), false);
  assert.equal(regionDefaultFacingBack('hip'), false);
});

test('下拉選單：經絡是全部加 14 條，區域是 12 區，不再用按鈕格', () => {
  const mer = acuFilterHtml('meridian', 'GV');
  assert.match(mer, /data-pt-2f-mode="meridian"/);
  assert.match(mer, /data-pt-2f-mode="region"/);
  assert.match(mer, />經絡</);
  assert.match(mer, />區域</);
  assert.match(mer, /data-pt-2f-drop/);
  assert.match(mer, /data-pt-2f-menu/);
  assert.match(mer, />全部</);
  for (const m of ACUPOINT_MERIDIANS) assert.match(mer, new RegExp('>' + m.short + '<'));
  assert.equal((mer.match(/data-pt-2f-opt=/g) || []).length, 15);
  assert.match(mer, /data-pt-2f-opt="GV"[^>]*aria-selected="true"/);
  assert.doesNotMatch(mer, /pt-2f-mer-chip|pt-2f-mer-list/);
  assert.match(mer, /data-pt-2f-mer-compact/);
  assert.match(mer, /經絡・督脈/);
  assert.equal(acuFilterCompactLabel('meridian', ''), '經絡・全部');
  assert.equal(acuFilterCompactLabel('meridian', 'ST'), '經絡・胃經');
  assert.equal(acuFilterCompactLabel('region', 'head-neck'), '區域・頭頸部');
  assert.equal(acuFilterCompactLabel('region', 'knee'), '區域・膝關節');
  const reg = acuFilterHtml('region', 'knee');
  assert.match(reg, /十一、膝關節/);
  assert.equal((reg.match(/data-pt-2f-opt=/g) || []).length, 12);
  assert.match(reg, /aria-label="選區域"/);
  assert.doesNotMatch(reg, /全部/);
});

test('二樓隱藏跳水與服裝鈕，回一樓再顯示', () => {
  const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
  const page = readFileSync(join(root, 'js/private-team-page.js'), 'utf8');
  assert.match(page, /dive\.hidden = floor === 2/);
  assert.match(page, /data-pt-dive-btn/);
  assert.match(page, /data-pt-secretary-outfit-btn/);
  assert.match(page, /outfit\.hidden = floor === 2/);
  assert.doesNotMatch(page, /data-pt-2f-swim-picker/);
  const girl = readFileSync(join(root, 'js/private-team-2f-girl.js'), 'utf8');
  assert.match(girl, /meridian-girl-v5\.glb/);
  assert.match(girl, /setMeridianSwim/);
  assert.match(girl, /private-team-2f-swim\.js/);
  assert.match(girl, /經絡模特/);
  assert.doesNotMatch(girl, /經絡少女/);
  assert.doesNotMatch(girl, /meridian-girl-v1\.glb/);
  assert.doesNotMatch(girl, /meridian-girl-v2\.glb/);
  assert.doesNotMatch(girl, /meridian-girl-v3\.glb/);
  assert.doesNotMatch(girl, /meridian-girl-v4\.glb/);
  assert.match(girl, /setFilter/);
  assert.match(girl, /acuFilterHtml/);
  assert.match(girl, /querySelector\('\.pt-hud-tl'\)/);
  assert.doesNotMatch(girl, /pt-2f-mer-chip/);
  assert.match(girl, /data-pt-2f-mer-compact/);
  assert.match(girl, /setPanelExpanded/);
  const css = readFileSync(join(root, 'css/private-team.css'), 'utf8');
  assert.match(css, /不要蓋住/);
  assert.match(css, /position: relative;/);
  assert.match(css, /button\.pt-hud-sq\[hidden\]/);
  assert.match(css, /\.pt-2f-mer\[hidden\]/);
  assert.match(css, /\.pt-2f-mer-menu\[hidden\]/);
  assert.match(css, /OKI-246/);
  assert.match(css, /border: 2px solid #c9a64a/);
  assert.match(css, /\.pt-2f-mer-mode\[aria-pressed='true'\]/);
  assert.match(css, /var\(--maple-gold/);
  assert.match(css, /\.pt-2f-mer-caret/);
  assert.match(css, /\.pt-2f-mer-info/);
  assert.doesNotMatch(css, /top: 86px/);
  assert.doesNotMatch(css, /top: 132px/);
  assert.doesNotMatch(css, /rgba\(255, 251, 242, 0\.92\)/);
  assert.doesNotMatch(css, /rgba\(255, 251, 242, 0\.95\)/);
});

test('手機直式收合左上 HUD，桌面鏡頭維持原距', () => {
  const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
  const src = readFileSync(join(root, 'js/private-team-scene-2f.js'), 'utf8');
  const css = readFileSync(join(root, 'css/private-team.css'), 'utf8');
  assert.match(src, /export function floor2UsesCompactHud/);
  assert.match(src, /export function floor2DefaultZoomMul/);
  assert.match(src, /0\.78/);
  assert.match(src, /floor2ViewLookY/);
  assert.match(css, /pt-2f-mer-compact/);
  assert.doesNotMatch(css, /pt-2f-ziwu-chip/);
  assert.doesNotMatch(css, /pt-2f-ziwu-short/);
  assert.match(css, /max-width: 639px/);
  assert.match(css, /#1061/);
});

test('二樓經絡／區域面板緊湊寬度，不再跟左上小卡同寬拉伸（#1173）', () => {
  const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
  const css = readFileSync(join(root, 'css/private-team.css'), 'utf8');
  const merBlock = css.slice(css.indexOf('OKI-246'), css.indexOf('.pt-2f-mer[hidden]'));
  assert.match(merBlock, /#1173/);
  assert.match(merBlock, /align-self:\s*flex-start/);
  assert.match(merBlock, /width:\s*10\.75rem/);
  assert.match(merBlock, /min-width:\s*10\.75rem/);
  assert.match(merBlock, /max-width:\s*min\(10\.75rem, 100%\)/);
  assert.doesNotMatch(merBlock, /align-self:\s*stretch/);
  assert.doesNotMatch(merBlock, /min-width:\s*200px/);
  assert.match(css, /\.pt-2f-mer-opt[\s\S]*white-space:\s*nowrap/);
  assert.match(css, /\.pt-2f-mer-info[\s\S]*overflow-wrap:\s*anywhere/);
  const compact = css.slice(css.indexOf('#1061'), css.indexOf('.pt-2f-flow-caption'));
  assert.match(compact, /\.pt-2f-mer:not\(\.is-expanded\)[\s\S]*width:\s*max-content/);
  assert.match(compact, /\.pt-2f-mer\.is-expanded[\s\S]*width:\s*10\.75rem/);
  assert.doesNotMatch(compact, /align-self:\s*stretch/);
});
