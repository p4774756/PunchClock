import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const publicRoot = join(here, '../../main/resources/public');
const read = (p) => readFileSync(join(publicRoot, p), 'utf8');

test('視角、圖層、姿勢、服裝面板在桌面開在右側按鍵旁，手機改為底部面板', () => {
  const css = read('css/meridian-pwa.css');
  assert.match(css, /@media \(min-width: 760px\) \{\s*\.mer-3d-stage \.mer-3d-pose-panel \{\s*left: auto;\s*right: 3\.85rem;/);
  assert.match(css, /@media \(max-width: 759px\) \{\s*\.mer-3d-stage \.mer-3d-pose-panel \{[\s\S]*?bottom: 0\.35rem;/);
  assert.match(css, /\.mer-3d-stage:has\(\[data-mer-3d-outfit-panel\]:not\(\[hidden\]\)\) \.mer-3d-card/);
  const pwa = read('js/meridian-pwa.js');
  assert.match(pwa, /viewer3d\.setPosePanelInset\(0\);/);
  assert.match(read('meridian-sw.js'), /meridian-v100-/);
});

test('服裝面板桌面不使用內層捲軸', () => {
  const css = read('css/meridian-pwa.css');
  const block = css.slice(css.indexOf('服裝面板改版'), css.indexOf('右側浮動鍵的面板'));
  assert.match(block, /\.mer-3d-outfit-panel \{[\s\S]*?overflow: visible;/);
  assert.doesNotMatch(block, /overflow-x:\s*auto/);
});
