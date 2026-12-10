import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('#1629 每顆下載按鈕和自己的大小說明包成同一組（按鈕在上、說明在正下方）', () => {
  const html = readFileSync(join(publicRoot, 'download.html'), 'utf8');
  const jar = html.match(/<div class="download-option download-option-jar"[^>]*>([\s\S]*?)<\/div>/);
  const win = html.match(/<div class="download-option download-option-win"[^>]*>([\s\S]*?)<\/div>/);
  assert.ok(jar && win, '兩組 download-option');
  assert.ok(jar[1].indexOf('data-download-jar ') < jar[1].indexOf('data-download-jar-size'), 'jar 按鈕在前、大小在後');
  assert.ok(win[1].indexOf('data-download-win ') < win[1].indexOf('data-download-win-size'), 'exe 按鈕在前、大小在後');
  assert.doesNotMatch(jar[1], /不用裝 Java/, 'exe 的說明不會跑到 jar 那組');
  assert.match(win[1], /不用裝 Java/);
  assert.match(win[0], /data-download-option-win\{\{WIN_HIDDEN\}\}/, '沒有 exe 時整組隱藏');
  assert.ok(html.indexOf('download-option-jar') < html.indexOf('download-option-win'), '左 jar、右 exe');
});

test('#1629 桌機兩組並排、窄螢幕上下堆疊', () => {
  const css = readFileSync(join(publicRoot, 'css/download.css'), 'utf8');
  assert.match(css, /\.download-option\s*\{[^}]*flex:\s*1 1 0;[^}]*flex-direction:\s*column/);
  assert.match(css, /\.download-option\[hidden\]/);
  const narrow = css.slice(css.indexOf('@media (max-width: 719px)'));
  assert.match(narrow, /\.download-actions\s*\{\s*flex-direction:\s*column;/);
});
