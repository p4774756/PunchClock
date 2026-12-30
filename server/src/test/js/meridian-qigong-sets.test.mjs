import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

const YJJ = ['韋馱獻杵第一勢', '韋馱獻杵第二勢', '韋馱獻杵第三勢', '摘星換斗勢', '倒拽九牛尾勢', '出爪亮翅勢', '九鬼拔馬刀勢', '三盤落地勢', '青龍探爪勢', '臥虎撲食勢', '打躬勢', '掉尾勢'];
const LZ = ['噓字訣', '呵字訣', '呼字訣', '呬字訣', '吹字訣', '嘻字訣'];

// 使用者指定的四支 YouTube 示範影片（皆已用 YouTube oEmbed 確認可播放）
const YT = {
  baduanjin: 'https://youtu.be/acgew9JEH1c',
  yijinjing: 'https://youtu.be/3AGco6h3FtM',
  liuzijue: 'https://youtu.be/xMwGhbKDdYA',
  wuqinxi: 'https://youtu.be/wm8SreLMYA8',
  zuoshi: 'https://youtube.com/shorts/VNc7PYAdhOU',
  mawangdui: 'https://youtu.be/jNQk0_BjdiM',
  shierduanjin: 'https://youtu.be/j2IH607Rb3I',
};

function cardTitles(html, attr, n) {
  const out = [];
  for (let i = 1; i <= n; i++) {
    const start = html.indexOf('data-' + attr + '-form="' + i + '"');
    assert.ok(start >= 0, attr + ' 第 ' + i + ' 張卡片');
    const end = html.indexOf('</article>', start);
    const body = html.slice(start, end);
    out.push(/<h2[^>]*>(.*?)<\/h2>/.exec(body)[1]);
  }
  return out;
}

test('養生功法：七套功法各有一顆 YouTube 示範影片按鈕，展開後附在 YouTube 開啟的備用連結', () => {
  const html = read('meridian.html');
  for (const [set, url] of Object.entries(YT)) {
    const re = new RegExp('<button type="button" class="[^"]*mer-qg-yt" data-qg-yt="' + set + '" data-qg-yt-video="' + url.split('/').pop() + '" aria-expanded="false"[^>]*>▶ YouTube 示範影片（完整版）</button><a class="mer-qg-yt-ext" href="' + url.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '" target="_blank" rel="noopener noreferrer"[^>]*>在 YouTube 開啟 ↗</a>.*?<span class="mer-qg-yt-meta">[^<]+｜[^<]+</span>');
    assert.match(html, re, set);
    const panel = html.indexOf('data-qg-panel="' + set + '"');
    const at = html.indexOf('data-qg-yt="' + set + '"');
    assert.ok(panel >= 0 && at > panel, set + ' 的連結應在該套功法區塊內');
  }
  assert.equal((html.match(/data-qg-yt="/g) || []).length, 7);
  const links = [...html.matchAll(/href="(https:\/\/(?:youtu\.be|(?:www\.)?youtube\.com)\/[^"]*)"/g)].map((m) => m[1]);
  assert.deepEqual(links.sort(), Object.values(YT).sort());
  for (const u of links) assert.doesNotMatch(u, /[?&]si=/, '不保留分享追蹤參數');
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-yt-meta/);
});

test('養生功法：易筋經 12 勢與六字訣 6 訣的卡片名稱與順序維持不變', () => {
  const html = read('meridian.html');
  cardTitles(html, 'yjj', 12).forEach((t, i) => assert.ok(t.endsWith(YJJ[i]), t));
  cardTitles(html, 'lz', 6).forEach((t, i) => assert.ok(t.endsWith(LZ[i]), t));
});

test('養生功法：八段錦、易筋經、六字訣、五禽戲由上往下接在同一頁，頂端有七顆快速跳轉按鈕，沒有子分頁切換', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const view = html.slice(html.indexOf('data-mer-baduanjin-view'), html.indexOf('data-mer-3d-view'));
  const order = ['id="qigong-baduanjin"', 'id="qigong-yijinjing"', 'id="qigong-liuzijue"', 'id="qigong-wuqinxi"', 'id="qigong-zuoshi"', 'id="qigong-mawangdui"', 'id="qigong-shierduanjin"'].map((k) => view.indexOf(k));
  assert.ok(order[0] > 0 && order[0] < order[1] && order[1] < order[2] && order[2] < order[3] && order[3] < order[4] && order[4] < order[5] && order[5] < order[6], '順序：八段錦 → 易筋經 → 六字訣 → 五禽戲 → 坐式八段錦 → 馬王堆導引術 → 十二段錦');
  assert.ok(view.indexOf('mer-qg-jumpbar') > 0 && view.indexOf('mer-qg-jumpbar') < order[0], '快速跳轉列在八段錦之前');
  assert.deepEqual([...view.matchAll(/data-qg-jump-set="([a-z]+)">([^<]+)<span aria-hidden="true">↓<\/span>/g)].map((m) => [m[1], m[2].trim()]),
    [['baduanjin', '八段錦'], ['yijinjing', '易筋經'], ['liuzijue', '六字訣'], ['wuqinxi', '五禽戲'], ['zuoshi', '坐式八段錦'], ['mawangdui', '馬王堆導引術'], ['shierduanjin', '十二段錦']]);
  // 七顆快速跳轉按鈕排成 3 列 × 2 欄，第七顆十二段錦獨佔最後一列，390px 手機寬度不會擠壓換行或留下落單空隙
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-jumpbar \.mer-qg-setjump\[data-qg-jump-set="shierduanjin"\] \{ grid-column: 1 \/ -1; \}/);
  assert.doesNotMatch(read('css/meridian-pwa.css'), /\.mer-qg-jumpbar \.mer-qg-setjump\[data-qg-jump-set="zuoshi"\] \{ grid-column: 1 \/ -1; \}/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-jumpbar \{[^}]*grid-template-columns: repeat\(2, minmax\(0, 1fr\)\)/);
  // 只有一個捲動區，四套功法都在裡面，沒有 hidden 子面板
  assert.equal((view.match(/class="mer-r-scroll"/g) || []).length, 1);
  assert.doesNotMatch(view, /data-qg-panel="[a-z]+" hidden/);
  assert.doesNotMatch(html, /mer-qg-sub|data-qg-sub=/);
  assert.match(html, /data-mer-qigong-open aria-selected="false"[^>]*>養生功法<\/button>/);
  assert.match(js, /scrollQigongTo\(qigongSetEl\(setJump\.getAttribute\('data-qg-jump-set'\)\)\)/);
  // 易筋經一覽 12 勢、六字訣速查 6 列都可往下跳到對應說明卡片
  assert.deepEqual([...view.matchAll(/data-qg-jump="yjj:([0-9]+)"/g)].map((m) => Number(m[1])), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
  assert.deepEqual([...view.matchAll(/data-qg-jump="lz:([0-9]+)"/g)].map((m) => Number(m[1])), [1, 2, 3, 4, 5, 6]);
  // 五禽戲十式一覽 10 式都可往下跳到對應說明卡片
  assert.deepEqual([...view.matchAll(/data-qg-jump="wq:([0-9]+)"/g)].map((m) => Number(m[1])), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
  for (let i = 1; i <= 10; i++) assert.ok(view.includes('data-wq-form="' + i + '"'), '五禽戲第 ' + i + ' 式卡片');
  assert.match(js, /\/\^\(yjj\|lz\|wq\|zs\|mwd\|sdj\):/);
  const wqOverview = view.slice(view.indexOf('五禽戲十式一覽'), view.indexOf('data-qg-yt="wuqinxi"'));
  assert.deepEqual([...wqOverview.matchAll(/<span class="mer-bdj-jump-text">([^<]+)<\/span>/g)].map((m) => m[1]),
    ['虎舉（虎戲）', '虎撲（虎戲）', '鹿抵（鹿戲）', '鹿奔（鹿戲）', '熊運（熊戲）', '熊晃（熊戲）', '猿提（猿戲）', '猿摘（猿戲）', '鳥伸（鳥戲）', '鳥飛（鳥戲）']);
  assert.match(view, /<h2 class="mer-qg-set-title">五禽戲<\/h2>/);
  assert.match(view, /《五禽戲》第18節 五禽戲完整動作訓練【學國學網】｜感謝訂閱學國學網/);
  // 坐式八段錦八式一覽 8 式都可往下跳到對應說明卡片，名稱依示範影片封面的八式
  assert.deepEqual([...view.matchAll(/data-qg-jump="zs:([0-9]+)"/g)].map((m) => Number(m[1])), [1, 2, 3, 4, 5, 6, 7, 8]);
  for (let i = 1; i <= 8; i++) assert.ok(view.includes('data-zs-form="' + i + '"'), '坐式八段錦第 ' + i + ' 式卡片');
  assert.ok(view.includes('data-zs-form="prep"') && view.includes('data-zs-form="end"'), '坐式八段錦預備勢與收勢');
  const zsOverview = view.slice(view.indexOf('坐式八段錦八式一覽'), view.indexOf('data-qg-yt="zuoshi"'));
  assert.deepEqual([...zsOverview.matchAll(/<span class="mer-bdj-jump-text">([^<]+)<\/span><span class="mer-bdj-jump-arrow" aria-hidden="true">↓<\/span>/g)].map((m) => m[1]),
    ['扣齒鳴鼓', '微撼天柱', '掌抱崑崙', '扭轉轆轤', '托天按頂', '俯身攀足', '磨掌盤腿', '搖身晃海']);
  assert.match(zsOverview, /class="mer-bdj-poem mer-yjj-list mer-wq-list/);
  assert.match(view, /<h2 class="mer-qg-set-title">坐式八段錦<\/h2>/);
  assert.match(view, /<span class="mer-qg-yt-meta">坐式八段錦鍛鍊。｜華夏氣功傳承<\/span>/);
  const zs = view.slice(view.indexOf('id="qigong-zuoshi"'), view.indexOf('id="qigong-mawangdui"'));
  for (const label of ['練習要點', '預備勢', '收勢', '對應經絡', '功效', '動作要領', '呼吸吐納', '關聯經絡']) assert.ok(zs.includes(label), '坐式八段錦 ' + label);
  const allowed = new Set(['GV', 'CV', 'BL', 'KI', 'GB', 'ST', 'SP', 'LU', 'HT', 'PC', 'LR', 'TE']);
  const zsMers = [...zs.matchAll(/data-qg-meridian="([A-Z]+)"/g)].map((m) => m[1]);
  assert.ok(zsMers.length >= 16);
  for (const m of zsMers) assert.ok(allowed.has(m), '坐式八段錦關聯經絡 ' + m);
  assert.equal((view.match(/data-bdj-jump="[1-8]"/g) || []).length, 8);
  assert.doesNotMatch(view, /僅供學習參考/, '內容區不重複免責文字');
  assert.match(read('meridian-sw.js'), /meridian-v85-/);
});

test('養生功法：馬王堆導引術為第六套，含起勢、十二式、收勢與對應十二正經', () => {
  const view = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const mwd = view.slice(view.indexOf('id="qigong-mawangdui"'), view.indexOf('id="qigong-shierduanjin"'));
  const expected = [["挽弓", "LU"], ["引背", "LI"], ["鳧浴", "ST"], ["龍登", "SP"], ["鳥伸", "HT"], ["引腹", "SI"], ["鴟視", "BL"], ["引腰", "KI"], ["雁飛", "PC"], ["鶴舞", "TE"], ["仰呼", "GB"], ["折陰", "LR"]];
  assert.match(mwd, /<h2 class="mer-qg-set-title">馬王堆導引術<\/h2>/);
  const overview = mwd.slice(mwd.indexOf('馬王堆導引術十二式一覽'), mwd.indexOf('data-qg-yt="mawangdui"'));
  for (const t of ['1973 年', '長沙馬王堆三號漢墓', '《導引圖》', '西元前 168 年', '44 個人像', '國家體育總局健身氣功管理中心']) assert.ok(overview.includes(t), t);
  assert.deepEqual([...overview.matchAll(/data-qg-jump="mwd:([0-9]+)"/g)].map((m) => Number(m[1])), expected.map((_, i) => i + 1));
  assert.deepEqual([...overview.matchAll(/<span class="mer-bdj-jump-text">([^<]+)<\/span><span class="mer-bdj-jump-arrow"/g)].map((m) => m[1]), expected.map((e) => e[0]));
  assert.deepEqual([...mwd.matchAll(/data-mwd-form="([^"]+)"/g)].map((m) => m[1]), ['prep', ...expected.map((_, i) => String(i + 1)), 'end']);
  cardTitles(mwd, 'mwd', 12).forEach((t, i) => assert.ok(t.endsWith(expected[i][0]), t));
  const data = JSON.parse(read('meridian-data/acupoints.json'));
  const dataText = JSON.stringify(data.meridians);
  expected.forEach(([name, code], i) => {
    const start = mwd.indexOf('data-mwd-form="' + (i + 1) + '"');
    const body = mwd.slice(start, mwd.indexOf('</article>', start));
    for (const label of ['<span class="mer-bdj-label">對應經絡</span>', '<span class="mer-bdj-label">功效</span>', '動作要領', '呼吸吐納']) assert.ok(body.includes(label), name + ' ' + label);
    assert.ok(!body.includes('關聯經絡') && !body.includes('對應經絡／功效'), name + ' 不重複列出經絡');
    assert.deepEqual([...body.matchAll(/<a class="mer-bdj-chip mer-qg-mer" href="#\/3d\/m\/([A-Z]+)" data-qg-meridian="([A-Z]+)"/g)].map((m) => [m[1], m[2]]), [[code, code]], name);
    assert.ok(dataText.includes('"' + code + '"'), name + ' 經絡存在於資料中 ' + code);
  });
  for (const t of ['練習要點', '>起勢<', '>收勢<']) assert.ok(mwd.includes(t), t);
  assert.match(mwd, /<span class="mer-qg-yt-meta">【馬王堆導引術】完整動作練習 2023｜曉武會館<\/span>/);
  assert.match(js, /data-' \+ m\[1\] \+ '-form=/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-bdj-card\[data-mwd-form\][^{]*\{ scroll-margin-top: 0\.5rem; \}/);
});


test('養生功法：十二段錦為第七套，含預備勢、十二式、收勢，以及功效、動作要領、注意事項與呼吸', () => {
  const view = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const sdj = view.slice(view.indexOf('id="qigong-shierduanjin"'), view.indexOf('data-mer-3d-view'));
  const expected = ['冥心握固', '叩齒鳴鼓', '微撼天柱', '掌抱崑崙', '搖轉轆轤', '托天按頂', '俯身攀足', '背摩精門', '前撫脘腹', '溫煦臍輪', '搖身晃海', '鼓漱吞津'];
  assert.ok(view.indexOf('id="qigong-mawangdui"') < view.indexOf('id="qigong-shierduanjin"'), '十二段錦接在馬王堆導引術之後');
  assert.match(sdj, /<h2 class="mer-qg-set-title">十二段錦<\/h2>/);
  const overview = sdj.slice(sdj.indexOf('十二段錦十二式一覽'), sdj.indexOf('data-qg-yt="shierduanjin"'));
  for (const t of ['閉目冥心坐，握固靜思神', '《壽世傳真》', '坐式八段錦', '國家體育總局健身氣功管理中心', '按摩、導引、入靜、存想']) assert.ok(overview.includes(t), t);
  assert.deepEqual([...overview.matchAll(/data-qg-jump="sdj:([0-9]+)"/g)].map((m) => Number(m[1])), expected.map((_, i) => i + 1));
  assert.deepEqual([...overview.matchAll(/<span class="mer-bdj-jump-text">([^<]+)<\/span><span class="mer-bdj-jump-arrow"/g)].map((m) => m[1]), expected);
  assert.deepEqual([...sdj.matchAll(/data-sdj-form="([^"]+)"/g)].map((m) => m[1]), ['prep', ...expected.map((_, i) => String(i + 1)), 'end']);
  cardTitles(sdj, 'sdj', 12).forEach((t, i) => assert.equal(t, '第' + ['一', '二', '三', '四', '五', '六', '七', '八', '九', '十', '十一', '十二'][i] + '式 · ' + expected[i]));
  const data = JSON.parse(read('meridian-data/acupoints.json'));
  const dataText = JSON.stringify(data.meridians);
  for (const form of ['prep', ...expected.map((_, i) => String(i + 1)), 'end']) {
    const start = sdj.indexOf('data-sdj-form="' + form + '"');
    const body = sdj.slice(start, sdj.indexOf('</article>', start));
    for (const label of ['對應經絡／功效', '動作要領', '注意事項', '呼吸吐納']) assert.ok(body.includes(label), form + ' ' + label);
    for (const m of body.matchAll(/<a class="mer-bdj-chip mer-qg-mer" href="#\/3d\/m\/([A-Z]+)" data-qg-meridian="([A-Z]+)"/g)) {
      assert.equal(m[1], m[2], form);
      assert.ok(dataText.includes('"' + m[1] + '"'), form + ' 經絡存在於資料中 ' + m[1]);
    }
  }
  const form8 = sdj.slice(sdj.indexOf('data-sdj-form="8"'), sdj.indexOf('data-sdj-form="9"'));
  assert.ok(form8.includes('腎俞'), '背摩精門提到腎俞');
  for (const t of ['練習要點', '>預備勢<', '>收勢<']) assert.ok(sdj.includes(t), t);
  assert.match(sdj, /<span class="mer-qg-yt-meta">健身氣功-十二段錦（劉曉蕾）｜MotionTek MST<\/span>/);
  assert.match(js, /\/\^\(yjj\|lz\|wq\|zs\|mwd\|sdj\):/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-bdj-card\[data-sdj-form\] \{ scroll-margin-top: 0\.5rem; \}/);
  // 原本的坐式八段錦維持不變
  assert.match(view, /<h2 class="mer-qg-set-title">坐式八段錦<\/h2>/);
  assert.doesNotMatch(sdj, /打卡/);
});

test('養生功法：3D 動作示範已移除，穴位 3D 模型與手動姿勢保留', () => {
  assert.equal(existsSync(join(publicRoot, 'js/meridian-qigong-anim.js')), false);
  const html = read('meridian.html');
  const pwa = read('js/meridian-pwa.js');
  const js3d = read('js/meridian-3d.js');
  const css = read('css/meridian-pwa.css');
  for (const src of [html, pwa, js3d, css, read('js/meridian-stale-module.js')]) {
    assert.doesNotMatch(src, /meridian-qigong-anim/);
  }
  assert.doesNotMatch(html, /#\/3d\/(baduanjin|yijinjing|liuzijue|wuqinxi)/);
  assert.doesNotMatch(html, /3D 示範|3D 連播全套|data-mer-qigong-bar|data-mer-3d-qigong-start|八段錦示範/);
  assert.doesNotMatch(pwa, /applyQigongPose|createQigongPlayer|parseQigongDemoHash|qgSyncRoute/);
  assert.doesNotMatch(js3d, /applyQigongPose|clearQigongPose|curlFistsForForm7|qigongActive/);
  assert.doesNotMatch(css, /mer-3d-qigong-bar|mer-qg-btn/);
  // 穴位 3D 模型、手動姿勢面板與養生功法分頁保留
  assert.match(html, /data-mer-3d-pose-panel/);
  for (const p of ['neutral', 'arms', 'legs', 'open']) assert.ok(html.includes('data-mer-3d-pose-preset="' + p + '"'), p);
  assert.match(html, /data-mer-3d-pose-slider="kneeBend"/);
  for (const k of ['baduanjin', 'yijinjing', 'liuzijue', 'wuqinxi', 'zuoshi', 'mawangdui']) assert.ok(html.includes('data-qg-panel="' + k + '"'), k);
  assert.match(html, /data-qg-meridian="CV"/);
  assert.match(html, /關聯經絡/);
  assert.doesNotMatch(html, /關聯穴位|data-qg-point=|data-bdj-point=/);
  // 舊的示範網址導回對應的養生功法子分頁
  assert.match(pwa, /#\\\/3d\\\/\(baduanjin\|yijinjing\|liuzijue\|wuqinxi\)/);
  assert.doesNotMatch(html, /打卡/);
  assert.match(read('meridian-sw.js'), /meridian-v85-/);
  assert.match(read('meridian-sw.js'), /MODEL_CACHE = 'meridian-model-v19'/);
});

test('養生功法：重複的經絡文字併入可點選的對應經絡列，功效另外列出', () => {
  const html = read('meridian.html');
  const expected = {
    bdj: ['1', '2', '3', '5', '6', '7'],
    yjj: ['2', '6', '8', '9'],
    lz: ['1', '2', '3', '4', '5', '6'],
    wq: [],
    zs: ['2', '3', '6'],
    mwd: ['prep', ...Array.from({ length: 12 }, (_, i) => String(i + 1)), 'end'],
    sdj: [],
  };
  const cards = [...html.matchAll(/<article class="mer-r-sec mer-bdj-card" data-(\w+)-form="([^"]+)">([\s\S]*?)<\/article>/g)];
  const chipRe = /<a class="mer-bdj-chip mer-qg-mer" href="#\/3d\/m\/([A-Z]+)" data-qg-meridian="([A-Z]+)">([^<]+)<\/a>/g;
  const get = (kind, form) => cards.find((c) => c[1] === kind && c[2] === form)[3];
  for (const [kind, forms] of Object.entries(expected)) {
    const merged = cards.filter((c) => c[1] === kind && c[3].includes('mer-bdj-meridians'));
    assert.deepEqual(merged.map((c) => c[2]), forms, kind);
    for (const [, , form, body] of merged) {
      const name = kind + ':' + form;
      const rows = [...body.matchAll(/<p class="mer-bdj-points mer-bdj-meridians">([\s\S]*?)<\/p>/g)];
      assert.equal(rows.length, 1, name);
      assert.match(rows[0][1], /<span class="mer-bdj-label">對應經絡<\/span>/, name);
      const chips = [...rows[0][1].matchAll(chipRe)];
      assert.ok(chips.length > 0, name);
      assert.equal(chips.length, (body.match(/data-qg-meridian=/g) || []).length, name);
      for (const c of chips) {
        assert.equal(c[1], c[2], name);
        assert.equal(body.split(c[3].split(' ')[1]).length - 1 >= 1, true, name);
      }
      const effect = /<p class="mer-bdj-focus"><span class="mer-bdj-label">功效<\/span>([^<]+)<\/p>/.exec(body);
      assert.ok(effect, name + ' 功效');
      for (const c of chips) assert.ok(!effect[1].includes(c[3].split(' ')[1]), name + ' 功效不重複經絡');
      assert.ok(!body.includes('關聯經絡'), name);
      assert.ok(body.indexOf(rows[0][0]) < body.indexOf(effect[0]) && body.indexOf(effect[0]) < body.indexOf('動作要領'), name);
    }
    for (const c of cards.filter((c) => c[1] === kind && !forms.includes(c[2]))) {
      if (c[3].includes('data-qg-meridian=')) assert.ok(c[3].includes('>關聯經絡</p>'), kind + ':' + c[2]);
    }
  }
  assert.match(get('mwd', '1'), /對應經絡<\/span>\s*<a[^>]+data-qg-meridian="LU">LU 手太陰肺經<\/a>\s*<\/p>\s*<p class="mer-bdj-focus"><span class="mer-bdj-label">功效<\/span>疏肝、宣肺<\/p>/);
  const ids = (body) => [...body.matchAll(/data-qg-meridian="([A-Z]+)"/g)].map((m) => m[1]);
  assert.deepEqual(ids(get('mwd', 'prep')), ['CV', 'GV']);
  assert.deepEqual(ids(get('mwd', 'end')), ['CV', 'KI']);
  assert.match(get('mwd', 'prep'), />功效<\/span>調整身心 · 進入練功狀態</);
  assert.match(get('mwd', 'end'), />功效<\/span>三環抱氣 · 引氣歸元，靜養心神</);
  assert.match(get('lz', '1'), />臟腑五行<\/span>木｜肝</);
  assert.match(read('css/meridian-pwa.css'), /\.mer-bdj-meridians \{ align-items: center;/);
});
