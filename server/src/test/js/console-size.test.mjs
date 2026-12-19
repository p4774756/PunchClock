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

test('#1628 首頁主控台彈窗尺寸：寬 1040、上限 760', () => {
  const r = rule(css('site-modal.css'), '.site-modal .site-card.console-card');
  assert.match(r, /width:\s*min\(100%,\s*1040px\)/);
  assert.match(r, /height:\s*auto/);
  assert.match(r, /max-height:\s*min\(100%,\s*760px\)/);
  assert.doesNotMatch(r, /1180px|880px/);
});

test('#1628 獨立 /console 頁寬 1040、不硬撐高度；手機維持滿版', () => {
  const text = css('console.css');
  const r = rule(text, '.console-page .site-card.console-card');
  assert.match(r, /width:\s*min\(100%,\s*1040px\)/);
  assert.doesNotMatch(r, /min-height/);
  const modal = css('site-modal.css');
  const m = modal.slice(modal.indexOf('@media (max-width: 720px)'));
  assert.match(m, /\.site-modal \.site-card\.console-card,\s*\.site-modal \.site-card\.console-card\.is-authenticated\s*\{[^}]*width:\s*100%;[^}]*height:\s*100%/);
});

test('登入後的主控台彈窗固定高度，分頁內容在框內捲動，切分頁不會忽高忽低', () => {
  const text = css('site-modal.css');
  const card = rule(text, '.site-modal .site-card.console-card.is-authenticated');
  assert.match(card, /height:\s*min\(100%,\s*760px\)/);
  assert.match(card, /overflow:\s*hidden/);
  assert.doesNotMatch(card, /height:\s*auto/);
  const head = rule(text, '.site-modal .console-card.is-authenticated > .console-head');
  assert.match(head, /flex:\s*none/);
  const sheet = rule(text, '.site-modal .console-card.is-authenticated > .console-sheet');
  assert.match(sheet, /flex:\s*1 1 auto/);
  assert.match(sheet, /min-height:\s*0/);
  assert.match(sheet, /overflow-y:\s*auto/);
  // 未登入的登入視窗不要套固定高度
  assert.doesNotMatch(text, /\.console-card\.is-guest\s*\{[^}]*height:\s*min/);
  // 手機滿版規則仍在，且排在固定高度規則之後
  const mobile = text.indexOf('@media (max-width: 720px)');
  assert.ok(mobile > text.indexOf('.site-modal .console-card.is-authenticated > .console-sheet'));
  assert.match(text.slice(mobile), /\.site-modal \.site-card\.console-card\.is-authenticated\s*\{[^}]*height:\s*100%/);
});
