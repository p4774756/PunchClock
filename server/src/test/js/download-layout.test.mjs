import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('#1629 下載按鈕和自己的大小說明包成同一組（按鈕在上、說明在正下方）', () => {
  const html = readFileSync(join(publicRoot, 'download.html'), 'utf8');
  const jar = html.match(/<div class="download-option download-option-jar"[^>]*>([\s\S]*?)<\/div>/);
  assert.ok(jar, 'jar 的 download-option');
  assert.ok(jar[1].indexOf('data-download-jar ') < jar[1].indexOf('data-download-jar-size'), 'jar 按鈕在前、大小在後');
  assert.doesNotMatch(jar[1], /不用裝 Java/, '不該出現 exe 的說明');
});

test('#1629 下載按鈕和下方大小說明不拆開', () => {
  const css = readFileSync(join(publicRoot, 'css/download.css'), 'utf8');
  assert.match(css, /\.download-option\s*\{[^}]*flex:\s*1 1 0;[^}]*flex-direction:\s*column/);
  assert.match(css, /\.download-option\[hidden\]/);
  const narrow = css.slice(css.indexOf('@media (max-width: 719px)'));
  assert.match(narrow, /\.download-actions\s*\{\s*flex-direction:\s*column;/);
});

test('下載視窗只留 SysHelper-core.jar：沒有 Windows 版與完整版', () => {
  const html = readFileSync(join(publicRoot, 'download.html'), 'utf8');
  assert.match(html, /下載 \{\{JAR_FILENAME\}\}/);
  assert.match(html, /data-download-jar-size/);
  assert.match(html, /目前版本：v\{\{CLIENT_VERSION\}\}/);
  assert.match(html, /如何執行/);
  assert.match(html, /只有主程式、不含任何外掛工具/);
  assert.doesNotMatch(html, /Windows 版/);
  assert.doesNotMatch(html, /完整版/);
  assert.doesNotMatch(html, /data-download-win|download-option-win|download-win-note|data-download-full|download-alt/);
  assert.doesNotMatch(html, /\{\{WIN_|\{\{FULL_/);
  for (const cssName of ['css/download.css', 'css/bbs.css']) {
    const css = readFileSync(join(publicRoot, cssName), 'utf8');
    assert.doesNotMatch(css, /download-btn-win|download-win-note|download-alt/, cssName + ' 不留已移除項目的樣式');
  }
});
