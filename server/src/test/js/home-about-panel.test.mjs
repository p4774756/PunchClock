import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');
const M = await loadPublicModule('home-about-panel.js');

test('關於我文字：字數以字元計，上限 500', () => {
  assert.equal(M.charCount('東海'), 2);
  assert.equal(M.charCount(''), 0);
  assert.equal(M.MAX_LENGTH, 500);
});

test('主控台圖庫分頁有關於我文字欄、儲存、恢復預設；面板用 value／textContent', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const section = html.slice(html.indexOf('data-home-photo'), html.indexOf('data-gallery'));
  assert.match(section, /data-home-about-input/);
  assert.match(section, /data-home-about-save>儲存</);
  assert.match(section, /data-home-about-reset>恢復預設</);
  const js = readFileSync(join(publicRoot, 'js/home-about-panel.js'), 'utf8');
  assert.doesNotMatch(js, /innerHTML/);
  const boot = readFileSync(join(publicRoot, 'js/console-boot.js'), 'utf8');
  assert.match(boot, /createHomeAboutController/);
});
