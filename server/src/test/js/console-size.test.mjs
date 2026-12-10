import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const css = (name) => readFileSync(join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/css', name), 'utf8');

function rule(text, selector) {
  const i = text.indexOf(selector + ' {');
  assert.ok(i >= 0, `找不到 ${selector}`);
  return text.slice(i, text.indexOf('}', i));
}

test('#1628 首頁主控台彈窗尺寸比照簽到本：寬 1040、高度隨內容、上限 760', () => {
  const r = rule(css('site-modal.css'), '.site-modal .site-card.console-card');
  assert.match(r, /width:\s*min\(100%,\s*1040px\)/);
  assert.match(r, /height:\s*auto/);
  assert.match(r, /max-height:\s*min\(100%,\s*760px\)/);
  assert.doesNotMatch(r, /1180px|880px/);
  const g = rule(css('graffiti.css'), '.graffiti-panel');
  assert.match(g, /width:\s*min\(1040px,\s*100%\)/);
  assert.match(g, /max-height:\s*min\(100%,\s*760px\)/);
});

test('#1628 獨立 /console 頁寬 1040、不硬撐高度；手機維持滿版', () => {
  const text = css('console.css');
  const r = rule(text, '.console-page .site-card.console-card');
  assert.match(r, /width:\s*min\(100%,\s*1040px\)/);
  assert.doesNotMatch(r, /min-height/);
  const modal = css('site-modal.css');
  const m = modal.slice(modal.indexOf('@media (max-width: 720px)'));
  assert.match(m, /\.site-modal \.site-card\.console-card\s*\{[^}]*width:\s*100%;[^}]*height:\s*100%/);
});
