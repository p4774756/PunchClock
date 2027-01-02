import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { MERIDIAN_LINE_COLORS } from '../../main/resources/public/js/meridian-picker.js';

const read = (p) => readFileSync(new URL('../../main/resources/public/' + p, import.meta.url), 'utf8');

test('經絡下拉選單色票與 3D 經絡線顏色一致，且支援離線使用', () => {
  const data = JSON.parse(read('meridian-data/acupoints-3d.json'));
  for (const m of data.meridians) assert.equal(MERIDIAN_LINE_COLORS[m.id], m.color || '#f5d061', m.id);
  const sw = read('meridian-sw.js');
  assert.ok(sw.includes("  JS_BASE + '/meridian-picker.js',"));
  assert.ok(sw.includes("url.pathname === JS_BASE + '/meridian-picker.js'"));
  assert.match(read('js/meridian-pwa.js'), /mountMeridianPicker\(doc, win, merSel3d, view3d/);
});

test('3D 工具列使用直角按鈕，內含四個圖示與可存取名稱', () => {
  const html = read('meridian.html');
  const css = read('css/meridian-pwa.css');
  for (const [k, label] of [['view','視角'],['layers','圖層'],['pose','姿勢'],['outfit','服裝']]) {
    const button = html.match(new RegExp('<button[^>]*data-mer-3d-' + k + '-toggle[^>]*>[\\s\\S]*?</button>'));
    assert.ok(button, k);
    assert.ok(button[0].includes('aria-label="' + label + '"'), label);
    assert.match(button[0], /<svg[^>]*aria-hidden="true"/);
  }
  assert.match(css, /\.mer-3d-view,\s*\.mer-3d-view \*,[\s\S]*?border-radius: 0 !important;/);
  assert.match(css, /\.mer-3d-stage \.mer-3d-edge-btn\[aria-expanded="true"\][^{]*\{[\s\S]*?background: var\(--m-yellow\);/);
});
