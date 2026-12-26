import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');
const anim = () => loadPublicModule('meridian-qigong-anim.js');

const YJJ = ['韋馱獻杵第一勢', '韋馱獻杵第二勢', '韋馱獻杵第三勢', '摘星換斗勢', '倒拽九牛尾勢', '出爪亮翅勢', '九鬼拔馬刀勢', '三盤落地勢', '青龍探爪勢', '臥虎撲食勢', '打躬勢', '掉尾勢'];
const LZ = ['噓字訣', '呵字訣', '呼字訣', '呬字訣', '吹字訣', '嘻字訣'];

function cardMeridians(html, attr, n) {
  const out = [];
  for (let i = 1; i <= n; i++) {
    const start = html.indexOf('data-' + attr + '-form="' + i + '"');
    const end = html.indexOf('</article>', start);
    const body = html.slice(start, end);
    const pts = [...body.matchAll(/data-qg-point="([A-Z]+)\d+"/g)].map((m) => m[1]);
    out.push({ title: /<h2[^>]*>(.*?)<\/h2>/.exec(body)[1], pts, focus: (/對應[^<]*<\/span>(.*?)<\/p>/.exec(body) || [])[1] || '' });
  }
  return out;
}

test('易筋經 3D 示範：12 勢名稱、順序與對應經絡和養生功法頁一致', async () => {
  const m = await anim();
  assert.deepEqual(m.validateQigongForms('yijinjing'), []);
  assert.equal(m.YIJINJING_FORMS.length, 12);
  assert.deepEqual(m.YIJINJING_FORMS.map((f) => f.short), YJJ);
  const cards = cardMeridians(read('meridian.html'), 'yjj', 12);
  cards.forEach((c, i) => {
    assert.ok(c.title.endsWith(YJJ[i]), c.title);
    const mer = m.YIJINJING_FORMS[i].meridian;
    assert.ok(c.pts.includes(mer), YJJ[i] + ' 的經絡 ' + mer + ' 不在卡片關聯穴位 ' + c.pts.join(','));
  });
  assert.deepEqual(m.YIJINJING_FORMS.map((f) => f.meridian), ['CV', 'LU', 'TE', 'GB', 'LI', 'LU', 'GB', 'KI', 'LR', 'GV', 'KI', 'BL']);
  assert.equal(m.QIGONG_SETS.yijinjing.label, '易筋經');
});

test('六字訣 3D 示範：6 訣名稱、順序與對應經絡和養生功法頁一致', async () => {
  const m = await anim();
  assert.deepEqual(m.validateQigongForms('liuzijue'), []);
  assert.equal(m.LIUZIJUE_FORMS.length, 6);
  assert.deepEqual(m.LIUZIJUE_FORMS.map((f) => f.short), LZ);
  const cards = cardMeridians(read('meridian.html'), 'lz', 6);
  cards.forEach((c, i) => {
    assert.ok(c.title.endsWith(LZ[i]), c.title);
    assert.ok(c.pts.includes(m.LIUZIJUE_FORMS[i].meridian), LZ[i]);
  });
  assert.deepEqual(m.LIUZIJUE_FORMS.map((f) => f.meridian), ['LR', 'HT', 'SP', 'LU', 'KI', 'TE']);
  assert.deepEqual(m.validateQigongForms('nope'), ['未知功法 nope']);
});

for (const [set, n] of [['yijinjing', 12], ['liuzijue', 6]]) {
  test(set + ' 3D 示範：取樣為有限單位四元數、頭尾回預備勢、相鄰取樣連續', async () => {
    const m = await anim();
    for (const f of m.getQigongSet(set).forms) {
      let prev = null;
      for (let i = 0; i <= 200; i++) {
        const s = m.sampleQigongPose(set, f.id, i / 200);
        assert.equal(s.form, f.id);
        assert.equal(s.set, set);
        assert.equal(s.meridian, f.meridian);
        assert.ok(typeof s.cue === 'string' && s.cue.length > 0);
        assert.ok(Number.isFinite(s.pelvisY) && Math.abs(s.pelvisY) <= 0.25);
        assert.ok(s.fist >= 0 && s.fist <= 1);
        for (const bone of m.QIGONG_BONES) {
          const q = s.quats[bone];
          assert.ok(q.every((v) => Number.isFinite(v)), f.title + ' ' + bone);
          assert.ok(Math.abs(Math.hypot(...q) - 1) < 1e-6, f.title + ' ' + bone + ' 不是單位四元數');
          if (prev) {
            const a = prev.quats[bone];
            const dot = Math.abs(a[0] * q[0] + a[1] * q[1] + a[2] * q[2] + a[3] * q[3]);
            assert.ok(dot > 0.99, f.title + ' ' + bone + ' 跳動');
          }
        }
        prev = s;
      }
      for (const u of [0, 1]) {
        const s = m.sampleQigongPose(set, f.id, u);
        assert.ok(Math.abs(s.pelvisY) < 1e-9);
        assert.equal(s.fist, 0);
        for (const bone of m.QIGONG_BONES) assert.ok(Math.abs(Math.abs(s.quats[bone][3]) - 1) < 1e-6, f.title + ' 起訖應為預備勢');
      }
      assert.ok(f.frames.some((k) => k.cue !== '預備勢' && k.cue !== '回到預備勢'));
    }
    assert.equal(m.sampleQigongPose(set, n + 1, 0.5), null);
  });
}

test('易筋經 3D 示範：握拳的勢有握拳權重，左右交替的勢左右對稱', async () => {
  const m = await anim();
  assert.ok(m.sampleQigongPose('yijinjing', 5, 0.36).fist > 0.99, '倒拽九牛尾勢應握拳');
  assert.equal(m.sampleQigongPose('liuzijue', 2, 0.4).fist, 0);
  const angle = (q) => 2 * Math.acos(Math.min(1, Math.abs(q[3])));
  for (const [id, uL, uR] of [[4, 0.36, 0.76], [5, 0.37, 0.85], [7, 0.38, 0.78], [9, 0.45, 0.86], [10, 0.42, 0.82]]) {
    // 第 4、7 勢的右側動作在前半，左側在後半；第 5、9、10 勢左側在前半
    const first = m.sampleQigongPose('yijinjing', id, uL);
    const second = m.sampleQigongPose('yijinjing', id, uR);
    for (const bone of m.QIGONG_BONES.filter((b) => b.endsWith('_l'))) {
      const other = bone.slice(0, -2) + '_r';
      assert.ok(Math.abs(angle(first.quats[bone]) - angle(second.quats[other])) < 1e-6, id + ' ' + bone + ' 左右不對稱');
    }
  }
});

test('養生功法 3D 示範：解析 #/3d/yijinjing 與 #/3d/liuzijue 網址，八段錦解析維持不變', async () => {
  const m = await anim();
  for (let i = 1; i <= 12; i++) assert.deepEqual(m.parseQigongDemoHash('#/3d/yijinjing/' + i), { set: 'yijinjing', form: i, all: false });
  for (let i = 1; i <= 6; i++) assert.deepEqual(m.parseQigongDemoHash('#/3d/liuzijue/' + i), { set: 'liuzijue', form: i, all: false });
  assert.deepEqual(m.parseQigongDemoHash('#/3d/yijinjing/all'), { set: 'yijinjing', form: 1, all: true });
  assert.deepEqual(m.parseQigongDemoHash('#/3d/LIUZIJUE/ALL'), { set: 'liuzijue', form: 1, all: true });
  assert.deepEqual(m.parseQigongDemoHash('#/3d/baduanjin/8'), { set: 'baduanjin', form: 8, all: false });
  for (const h of ['#/3d', '#/3d/LU1', '#/3d/yijinjing', '#/3d/yijinjing/0', '#/3d/yijinjing/13', '#/3d/yijinjing/01', '#/3d/liuzijue/7', '#/3d/liuzijue/x', '#/yijinjing', '#/3d/baduanjin/9', '']) {
    assert.equal(m.parseQigongDemoHash(h), null, h);
  }
  assert.equal(m.qigongDemoHash('yijinjing', 12, false), '#/3d/yijinjing/12');
  assert.equal(m.qigongDemoHash('liuzijue', 3, true), '#/3d/liuzijue/all');
  assert.equal(m.qigongDemoHash('liuzijue', 9, false), '#/3d/liuzijue/6');
  for (let i = 1; i <= 8; i++) assert.deepEqual(m.parseBaduanjinDemoHash('#/3d/baduanjin/' + i), { form: i, all: false });
  assert.equal(m.parseBaduanjinDemoHash('#/3d/yijinjing/1'), null);
  assert.equal(m.baduanjinDemoHash(3, true), '#/3d/baduanjin/all');
});

test('養生功法 3D 示範：播放狀態在各套內循環與連播', async () => {
  const m = await anim();
  const y = m.createQigongPlayer({ set: 'yijinjing', form: 12, all: true });
  assert.equal(y.state().set, 'yijinjing');
  y.advance(m.getQigongForm('yijinjing', 12).duration + 0.2);
  assert.equal(y.state().form, 1, '易筋經第十二勢後回到第一勢');
  y.goto(1);
  y.prev();
  assert.equal(y.state().form, 12);
  y.next();
  assert.equal(y.state().form, 1);
  const single = m.createQigongPlayer({ set: 'liuzijue', form: 6 });
  single.advance(m.getQigongForm('liuzijue', 6).duration + 0.1);
  assert.equal(single.state().form, 6, '單式循環留在同一訣');
  single.next();
  assert.equal(single.state().form, 1);
  single.goto(2, true, 'baduanjin');
  assert.equal(single.state().set, 'baduanjin');
  assert.equal(single.sample().set, 'baduanjin');
  single.goto(12);
  assert.equal(single.state().form, 8, '八段錦最多第 8 式');
  const b = m.createBaduanjinPlayer({ form: 8, all: true });
  b.advance(m.getBaduanjinForm(8).duration + 0.5);
  assert.equal(b.state().form, 1);
});

test('養生功法 3D 示範：易筋經、六字訣頁面按鈕與播放整合', async () => {
  const html = read('meridian.html');
  for (let i = 1; i <= 12; i++) assert.match(html, new RegExp('href="#/3d/yijinjing/' + i + '" data-yjj-demo="' + i + '">▶ 3D 示範<'));
  for (let i = 1; i <= 6; i++) assert.match(html, new RegExp('href="#/3d/liuzijue/' + i + '" data-lz-demo="' + i + '">▶ 3D 示範<'));
  assert.match(html, /href="#\/3d\/yijinjing\/all" data-yjj-demo="all">▶ 3D 連播全套</);
  assert.match(html, /href="#\/3d\/liuzijue\/all" data-lz-demo="all">▶ 3D 連播全套</);
  assert.doesNotMatch(html, /打卡/);
  const pwa = read('js/meridian-pwa.js');
  assert.match(pwa, /parseQigongDemoHash\(win\.location\.hash\)/);
  assert.match(pwa, /createQigongPlayer/);
  assert.match(pwa, /win\.location\.hash = '#\/' \+ back;/);
  const js3d = read('js/meridian-3d.js');
  assert.match(js3d, /pose\.set !== 'baduanjin'/);
  assert.match(js3d, /pose\.fist/);
  assert.match(read('meridian-sw.js'), /meridian-v60-/);
  assert.match(read('meridian-sw.js'), /MODEL_CACHE = 'meridian-model-v17'/);
});
