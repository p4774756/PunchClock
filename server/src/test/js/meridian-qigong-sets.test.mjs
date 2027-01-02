import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

const YJJ = ['韋馱獻杵第一勢', '韋馱獻杵第二勢', '韋馱獻杵第三勢', '摘星換斗勢', '倒拽九牛尾勢', '出爪亮翅勢', '九鬼拔馬刀勢', '三盤落地勢', '青龍探爪勢', '臥虎撲食勢', '打躬勢', '掉尾勢'];

// 使用者指定的 YouTube 示範影片（皆已用 YouTube oEmbed 確認可播放）
const YT = {
  yijinjing: 'https://youtu.be/3AGco6h3FtM',
  wuqinxi: 'https://youtu.be/wm8SreLMYA8',
};
// 五禽戲各式卡片的影片段落連結（秒數取自影片畫面上的式名標題）
const WQ_TIMES = { prep: 44, 1: 76, 2: 148, 3: 236, 4: 288, 5: 360, 6: 401, 7: 467, 8: 516, 9: 593, 10: 647, end: 711 };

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

test('養生功法：易筋經與五禽戲各有一顆 YouTube 示範影片按鈕，展開後附在 YouTube 開啟的備用連結', () => {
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
  const timed = Object.values(WQ_TIMES).map((t) => 'https://www.youtube.com/watch?v=wm8SreLMYA8&amp;t=' + t + 's');
  assert.deepEqual(links.sort(), [...Object.values(YT), ...timed].sort());
  for (const u of links) assert.doesNotMatch(u, /[?&]si=/, '不保留分享追蹤參數');
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-yt-meta/);
});

test('養生功法：易筋經 12 勢的卡片名稱與順序維持不變', () => {
  const html = read('meridian.html');
  cardTitles(html, 'yjj', 12).forEach((t, i) => assert.ok(t.endsWith(YJJ[i]), t));
});

test('養生功法：易筋經與五禽戲同一頁長捲動，頂端有兩顆快速跳轉按鈕', () => {
  const html = read('meridian.html');
  const js = read('js/meridian-pwa.js');
  const view = html.slice(html.indexOf('data-mer-baduanjin-view'), html.indexOf('data-mer-3d-view'));
  assert.deepEqual([...html.matchAll(/data-qg-panel="([^"]+)"/g)].map((m) => m[1]), ['yijinjing', 'wuqinxi']);
  assert.deepEqual([...view.matchAll(/<h2 class="mer-qg-set-title">([^<]+)<\/h2>/g)].map((m) => m[1]), ['易筋經', '五禽戲']);
  assert.ok(view.indexOf('id="qigong-yijinjing"') > 0 && view.indexOf('id="qigong-wuqinxi"') > view.indexOf('id="qigong-yijinjing"'));
  assert.match(view, /<nav class="mer-qg-jumpbar" aria-label="養生功法快速跳轉">/);
  assert.deepEqual([...view.matchAll(/data-qg-jump-set="([^"]+)"/g)].map((m) => m[1]), ['yijinjing', 'wuqinxi']);
  assert.ok(view.indexOf('mer-qg-jumpbar') < view.indexOf('id="qigong-yijinjing"'), '快速跳轉列在兩套功法之前');
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-jumpbar \{ display: grid; grid-template-columns: repeat\(2/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-qg-set \+ \.mer-qg-set \{/);
  assert.equal((view.match(/class="mer-r-scroll"/g) || []).length, 1);
  assert.doesNotMatch(view, /data-qg-panel="[a-z]+" hidden/);
  assert.doesNotMatch(html, /mer-qg-sub|data-qg-sub=/);
  assert.match(html, /data-mer-qigong-open aria-selected="false" title="養生功法：易筋經與五禽戲的動作要領與練習要點">養生功法<\/button>/);
  assert.match(js, /closest\('\[data-qg-jump-set\]'\)/);
  for (const prefix of ['yjj']) {
    assert.deepEqual([...view.matchAll(new RegExp('data-qg-jump="' + prefix + ':([0-9]+)"', 'g'))].map((m) => Number(m[1])), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
  }
  assert.match(js, /\/\^\(yjj|wq\):/);
  // 刪除的五套功法、影片與其他分頁指向它們的連結都不存在
  assert.doesNotMatch(html, /八段錦|六字訣|八式太極拳|id="qigong-(?:baduanjin|liuzijue|taiji|zuoshi|shierduanjin)"|data-(?:bdj|lz|tj|zs|sdj)-form|data-bdj-jump|acgew9JEH1c|xMwGhbKDdYA|CVEPvol6wZA|VNc7PYAdhOU|j2IH607Rb3I/);
  assert.doesNotMatch(html, /href="#\/(?:qigong\/)?(?:baduanjin|liuzijue|taiji|zuoshi|seated-baduanjin|shierduanjin)/);
  assert.doesNotMatch(view, /僅供學習參考/, '內容區不重複免責文字');
  assert.doesNotMatch(html, /打卡/);
  assert.match(read('meridian-sw.js'), /meridian-v107-/);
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
  for (const k of ['yijinjing']) assert.ok(html.includes('data-qg-panel="' + k + '"'), k);
  assert.match(html, /data-qg-meridian="CV"/);
  assert.match(html, /關聯經絡/);
  assert.doesNotMatch(html, /關聯穴位|data-qg-point=|data-bdj-point=/);
  // 舊的示範網址導回對應的養生功法子分頁
  assert.ok(pwa.includes('taiji|zuoshi|seated-baduanjin|shierduanjin'));
  assert.doesNotMatch(html, /打卡/);
  assert.match(read('meridian-sw.js'), /meridian-v107-/);
  assert.match(read('meridian-sw.js'), /MODEL_CACHE = 'meridian-model-v19'/);
});

test('養生功法：重複的經絡文字併入可點選的對應經絡列，功效另外列出', () => {
  const html = read('meridian.html');
  const expected = {
    yjj: ['2', '6', '8', '9'],
  };
  const cards = [...html.matchAll(/<article class="mer-r-sec mer-bdj-card" data-(\w+)-form="([^"]+)">([\s\S]*?)<\/article>/g)];
  const chipRe = /<a class="mer-bdj-chip mer-qg-mer" href="#\/3d\/m\/([A-Z]+)" data-qg-meridian="([A-Z]+)">([^<]+)<\/a>/g;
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
  assert.match(html, /<a class="mer-bdj-chip mer-qg-mer"/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-bdj-meridians \{ align-items: center;/);
});

test('養生功法：馬王堆導引術的內容、影片、用語與跨頁連結皆已移除', () => {
  for (const p of ['meridian.html', 'js/meridian-pwa.js', 'js/meridian-qigong-glossary.js', 'js/meridian-3d.js', 'css/meridian-pwa.css', 'meridian-data/acupoints.json']) {
    let text = read(p);
    // 路由保留舊網址名稱，只為了將舊連結轉回 #/qigong。
    if (p === 'js/meridian-pwa.js') text = text.replace(/^const QIGONG_LEGACY_HASH = .*$/m, '');
    assert.doesNotMatch(text, /mawangdui|馬王堆|mwd|jNQk0_BjdiM/i, p);
  }
});

test('養生功法：五禽戲依影片順序由起勢、十式到收勢，每張卡片附動作要領、呼吸、注意事項、影片段落與關聯經絡', () => {
  const html = read('meridian.html');
  const panel = html.slice(html.indexOf('data-qg-panel="wuqinxi"'));
  const order = ['prep', '1', '2', '3', '4', '5', '6', '7', '8', '9', '10', 'end'];
  const titles = ['起勢', '第一式 · 虎舉（虎戲）', '第二式 · 虎撲（虎戲）', '第三式 · 鹿抵（鹿戲）', '第四式 · 鹿奔（鹿戲）', '第五式 · 熊運（熊戲）', '第六式 · 熊晃（熊戲）', '第七式 · 猿提（猿戲）', '第八式 · 猿摘（猿戲）', '第九式 · 鳥伸（鳥戲）', '第十式 · 鳥飛（鳥戲）', '收勢'];
  const cards = [...panel.matchAll(/<article class="mer-r-sec mer-bdj-card" data-wq-form="([^"]+)">([\s\S]*?)<\/article>/g)];
  assert.deepEqual(cards.map((c) => c[1]), order);
  cards.forEach((c, i) => {
    const body = c[2];
    assert.equal(/<h2[^>]*>(.*?)<\/h2>/.exec(body)[1], titles[i]);
    for (const label of ['動作要領', '呼吸配合', '注意事項', '影片段落', '關聯經絡']) assert.ok(body.includes('>' + label + '</'), c[1] + ' ' + label);
    assert.ok(body.includes('<ol class="mer-bdj-steps">'), c[1]);
    const t = WQ_TIMES[c[1]];
    assert.ok(body.includes('href="https://www.youtube.com/watch?v=wm8SreLMYA8&amp;t=' + t + 's" target="_blank" rel="noopener noreferrer"'), c[1] + ' 影片段落連結');
  });
  assert.deepEqual([...panel.matchAll(/data-qg-jump="wq:([0-9]+)"/g)].map((m) => Number(m[1])), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
  assert.match(panel, /後漢書·華佗傳/);
  assert.match(panel, /國家體育總局健身氣功管理中心/);
  assert.doesNotMatch(html, /打卡/);
});
