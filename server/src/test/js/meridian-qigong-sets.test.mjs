import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

const YJJ = ['韋馱獻杵第一勢', '韋馱獻杵第二勢', '韋馱獻杵第三勢', '摘星換斗勢', '倒拽九牛尾勢', '出爪亮翅勢', '九鬼拔馬刀勢', '三盤落地勢', '青龍探爪勢', '臥虎撲食勢', '打躬勢', '掉尾勢'];

// 使用者指定的兩支 YouTube 示範影片（皆已用 YouTube oEmbed 確認可播放）
const YT = {
  yijinjing: 'https://youtu.be/3AGco6h3FtM',
  mawangdui: 'https://youtu.be/jNQk0_BjdiM',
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

test('養生功法：兩套功法各有一顆 YouTube 示範影片按鈕，展開後附在 YouTube 開啟的備用連結', () => {
  const html = read('meridian.html');
  for (const [set, url] of Object.entries(YT)) {
    const re = new RegExp('<button type="button" class="[^"]*mer-qg-yt" data-qg-yt="' + set + '" data-qg-yt-video="' + url.split('/').pop() + '" aria-expanded="false"[^>]*>▶ YouTube 示範影片（完整版）</button><a class="mer-qg-yt-ext" href="' + url.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '" target="_blank" rel="noopener noreferrer"[^>]*>在 YouTube 開啟 ↗</a>.*?<span class="mer-qg-yt-meta">[^<]+｜[^<]+</span>');
    assert.match(html, re, set);
    const panel = html.indexOf('data-qg-panel="' + set + '"');
    const at = html.indexOf('data-qg-yt="' + set + '"');
    assert.ok(panel >= 0 && at > panel, set + ' 的連結應在該套功法區塊內');
  }
  assert.equal((html.match(/data-qg-yt="/g) || []).length, 2);
  const links = [...html.matchAll(/href="(https:\/\/(?:youtu\.be|(?:www\.)?youtube\.com)\/[^"]*)"/g)].map((m) => m[1]);
  assert.deepEqual(links.sort(), Object.values(YT).sort());
  for (const u of links) assert.doesNotMatch(u, /[?&]si=/, '不保留分享追蹤參數');
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-yt-meta/);
});

test('養生功法：易筋經 12 勢的卡片名稱與順序維持不變', () => {
  const html = read('meridian.html');
  cardTitles(html, 'yjj', 12).forEach((t, i) => assert.ok(t.endsWith(YJJ[i]), t));
});

test('養生功法：只有易筋經、馬王堆導引術依序排列，頂端有兩顆快速跳轉按鈕，其他五套已刪除', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const view = html.slice(html.indexOf('data-mer-baduanjin-view'), html.indexOf('data-mer-3d-view'));
  assert.deepEqual([...html.matchAll(/data-qg-panel="([^"]+)"/g)].map((m) => m[1]), ['yijinjing', 'mawangdui']);
  assert.deepEqual([...view.matchAll(/<h2 class="mer-qg-set-title">([^<]+)<\/h2>/g)].map((m) => m[1]), ['易筋經', '馬王堆導引術']);
  const order = ['id="qigong-yijinjing"', 'id="qigong-mawangdui"'].map((k) => view.indexOf(k));
  assert.ok(order[0] > 0 && order[0] < order[1], '順序：易筋經 → 馬王堆導引術');
  assert.ok(view.indexOf('mer-qg-jumpbar') > 0 && view.indexOf('mer-qg-jumpbar') < order[0], '快速跳轉列在易筋經之前');
  assert.deepEqual([...view.matchAll(/data-qg-jump-set="([a-z]+)">([^<]+)<span aria-hidden="true">↓<\/span>/g)].map((m) => [m[1], m[2].trim()]),
    [['yijinjing', '易筋經'], ['mawangdui', '馬王堆導引術']]);
  assert.equal((view.match(/data-qg-jump-set=/g) || []).length, 2);
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-jumpbar \{[^}]*grid-template-columns: repeat\(2, minmax\(0, 1fr\)\)/);
  assert.equal((view.match(/class="mer-r-scroll"/g) || []).length, 1);
  assert.doesNotMatch(view, /data-qg-panel="[a-z]+" hidden/);
  assert.doesNotMatch(html, /mer-qg-sub|data-qg-sub=/);
  assert.match(html, /data-mer-qigong-open aria-selected="false" title="養生功法：易筋經、馬王堆導引術的動作要領與練習要點">養生功法<\/button>/);
  assert.match(js, /scrollQigongTo\(qigongSetEl\(setJump\.getAttribute\('data-qg-jump-set'\)\)\)/);
  for (const prefix of ['yjj', 'mwd']) {
    assert.deepEqual([...view.matchAll(new RegExp('data-qg-jump="' + prefix + ':([0-9]+)"', 'g'))].map((m) => Number(m[1])), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
  }
  assert.match(js, /\/\^\(yjj\|mwd\):/);
  // 刪除的五套功法、影片與其他分頁指向它們的連結都不存在
  assert.doesNotMatch(html, /八段錦|六字訣|五禽戲|id="qigong-(?:baduanjin|liuzijue|wuqinxi|zuoshi|shierduanjin)"|data-(?:bdj|lz|wq|zs|sdj)-form|data-bdj-jump|acgew9JEH1c|xMwGhbKDdYA|wm8SreLMYA8|VNc7PYAdhOU|j2IH607Rb3I/);
  assert.doesNotMatch(html, /href="#\/(?:qigong\/)?(?:baduanjin|liuzijue|wuqinxi|zuoshi|seated-baduanjin|shierduanjin)/);
  assert.doesNotMatch(view, /僅供學習參考/, '內容區不重複免責文字');
  assert.doesNotMatch(html, /打卡/);
  assert.match(read('meridian-sw.js'), /meridian-v100-/);
});

test('養生功法：馬王堆導引術為第二套，含起勢、十二式、收勢與對應十二正經', () => {
  const view = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const mwd = view.slice(view.indexOf('id="qigong-mawangdui"'), view.indexOf('data-mer-3d-view'));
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
  for (const k of ['yijinjing', 'mawangdui']) assert.ok(html.includes('data-qg-panel="' + k + '"'), k);
  assert.match(html, /data-qg-meridian="CV"/);
  assert.match(html, /關聯經絡/);
  assert.doesNotMatch(html, /關聯穴位|data-qg-point=|data-bdj-point=/);
  // 舊的示範網址導回對應的養生功法子分頁
  assert.ok(pwa.includes('wuqinxi|zuoshi|seated-baduanjin|shierduanjin'));
  assert.doesNotMatch(html, /打卡/);
  assert.match(read('meridian-sw.js'), /meridian-v100-/);
  assert.match(read('meridian-sw.js'), /MODEL_CACHE = 'meridian-model-v19'/);
});

test('養生功法：重複的經絡文字併入可點選的對應經絡列，功效另外列出', () => {
  const html = read('meridian.html');
  const expected = {
    yjj: ['2', '6', '8', '9'],
    mwd: ['prep', ...Array.from({ length: 12 }, (_, i) => String(i + 1)), 'end'],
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
  assert.match(read('css/meridian-pwa.css'), /\.mer-bdj-meridians \{ align-items: center;/);
});
