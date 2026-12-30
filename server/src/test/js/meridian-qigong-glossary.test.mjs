import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { loadPublicModule } from './load-public-module.mjs';

const root = new URL('../../main/resources/public/', import.meta.url);
const read = (p) => readFileSync(new URL(p, root), 'utf8');

test('養生功法註解：術語皆有定義，並存在於功法卡片中', async () => {
  const { QIGONG_GLOSSARY: g, findQigongTerms } = await loadPublicModule('meridian-qigong-glossary.js');
  const html = read('meridian.html');
  const cards = [...html.matchAll(/<article class="mer-r-sec mer-bdj-card"[^>]*>([\s\S]*?)<\/article>/g)].map((m) => m[1]);
  const used = new Set();
  for (const card of cards) {
    const seen = new Set();
    const body = card.replace(/<h2[^>]*>[\s\S]*?<\/h2>/g, '');
    const text = [...body.matchAll(/<(p|li)\b[^>]*>([\s\S]*?)<\/\1>/g)]
      .map((m) => m[2].replace(/<a\b[^>]*>[\s\S]*?<\/a>/g, '').replace(/<span class="mer-bdj-label">[\s\S]*?<\/span>/g, '').replace(/<[^>]+>/g, '\n'))
      .join('\n');
    for (const f of findQigongTerms(text, seen)) {
      assert.equal(text.slice(f.start, f.end), f.text);
      used.add(f.term);
    }
  }
  for (const [term, def] of Object.entries(g)) {
    assert.ok(typeof def === 'string' && def.trim().length > 0, term);
    assert.ok(used.has(term), term + ' 未出現在功法卡片');
  }
  assert.equal(g['頂髖'], '上半身與雙腳不動，把髖部（骨盆）往側邊推出；拉弓方向的反側頂出，使側腰與脅肋拉長');
  assert.deepEqual(findQigongTerms('下丹田、丹田、虛領').map((f) => [f.text, f.term]),
    [['下丹田', '丹田'], ['虛領', '虛領']]);
  assert.equal(Object.keys(g).length, 12);
  for (const t of ['百會虛領', '立項豎脊', '八字掌', '虎爪', '猿鉤', '熊掌', '虎口', '握固', '通天指', '鳴天鼓', '坐腕', '逆腹式呼吸', '提肛', '內視', '意守']) assert.equal(t in g, false, t);
  assert.deepEqual(findQigongTerms('頂髖，再次頂髖').map((f) => f.term), ['頂髖']);
});

test('養生功法註解：頁面載入註解模組，離線有快取，並提供可存取的深色提示', () => {
  const js = read('js/meridian-pwa.js');
  const sw = read('meridian-sw.js');
  const css = read('css/meridian-pwa.css');
  const glossary = read('js/meridian-qigong-glossary.js');
  assert.match(js, /import \{ mountQigongGlossary \} from '\.\/meridian-qigong-glossary\.js'/);
  assert.match(js, /mountQigongGlossary\(doc, win\)/);
  assert.ok(sw.slice(sw.indexOf('const PRECACHE'), sw.indexOf('function isModelAsset')).includes("JS_BASE + '/meridian-qigong-glossary.js'"));
  assert.ok(sw.includes("url.pathname === JS_BASE + '/meridian-qigong-glossary.js'"));
  assert.match(glossary, /setAttribute\('role', 'tooltip'\)/);
  assert.match(glossary, /aria-describedby/);
  assert.match(glossary, /aria-expanded/);
  assert.match(css, /\.mer-qg-term \{[^}]*text-decoration: underline dotted/);
  assert.match(css, /\.mer-qg-tip \{[^}]*background: #000; color: #fff;/);
});
