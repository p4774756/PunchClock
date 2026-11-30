import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

import {
  ANONYMOUS,
  containsForbiddenLink,
  escapeHtmlText,
  normalizeNickname
} from '../../main/resources/public/js/journal-core.js';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('暱稱空白時用預設稱謂', () => {
  assert.equal(normalizeNickname(''), ANONYMOUS);
  assert.equal(normalizeNickname('  '), ANONYMOUS);
});

test('拒絕留言中的連結', () => {
  assert.equal(containsForbiddenLink('看 www.evil.test'), true);
  assert.equal(containsForbiddenLink('純文字'), false);
});

test('跳脫 HTML 字元', () => {
  assert.equal(escapeHtmlText('<b>"\''), '&lt;b&gt;&quot;\'');
});

test('首屏不載入留言板樣式與模組', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  const officeJs = readFileSync(join(publicRoot, 'js/office-page.js'), 'utf8');
  assert.doesNotMatch(html, /journal\.css/);
  assert.doesNotMatch(html, /journal-panel\.js/);
  assert.match(html, /id="journalBoard"/);
  assert.match(officeJs, /home-journal-panel/);
  assert.match(officeJs, /applyJournalOpenParam/);
  assert.doesNotMatch(officeJs, /from '\.\/journal-panel\.js'/);
});
test('可見文案為留言板且短文上限 280', () => {
  const html = readFileSync(join(publicRoot, 'index.html'), 'utf8');
  const page = readFileSync(join(publicRoot, 'js/private-team-page.js'), 'utf8');
  const room = readFileSync(join(publicRoot, 'js/private-team-scene-room.js'), 'utf8');
  const core = readFileSync(join(publicRoot, 'js/journal-core.js'), 'utf8');
  const panel = readFileSync(join(publicRoot, 'js/journal-panel.js'), 'utf8');
  assert.match(html, /aria-label="留言板"/);
  assert.match(html, /<h2>留言板<\/h2>/);
  assert.match(html, /placeholder="寫點什麼…"/);
  assert.match(html, /maxlength="280"/);
  assert.doesNotMatch(html, /心得動態牆|心得牆|<h2>心得<\/h2>|寫下心得/);
  assert.doesNotMatch(page, /data-pt-open-journal|pt-hud-journal|JOURNAL_SVG/, 'HUD 不再有留言板按鈕，只留 3D 場景留言板');
  assert.doesNotMatch(page, /心得牆/);
  assert.match(room, /fillText\('留言板'/);
  assert.doesNotMatch(room, /fillText\('心得'|fillText\('動態牆'/);
  assert.match(core, /BODY_MAX = 280/);
  assert.match(panel, /尚無留言/);
});

test('3D 留言板是軟木板：木框、便利貼、圖釘、銘牌、光暈提示（#926）', () => {
  const room = readFileSync(join(publicRoot, 'js/private-team-scene-room.js'), 'utf8');
  const tick = readFileSync(join(publicRoot, 'js/private-team-scene-build-tick.js'), 'utf8');
  const input = readFileSync(join(publicRoot, 'js/private-team-scene-build-input.js'), 'utf8');
  assert.match(room, /journalBoardFrame/);
  assert.match(room, /journalBoardPin/);
  assert.match(room, /journalBoardPlaque/);
  assert.match(room, /journalBoardGlow/);
  assert.match(room, /journalBoardHitbox/);
  assert.match(room, /JOURNAL_NOTE_SPECS/);
  assert.match(room, /fillText\('留言板', 128, 42\)/);
  assert.match(tick, /tickJournalBoard\(journalBoard/);
  assert.match(input, /journalBoard\.hovered = hover === 'journal'/);
  assert.match(input, /journalBoard\.tapUntil/);
});

test('tickJournalBoard：滑過／剛點過變亮，減少動態時不呼吸', async () => {
  const { loadPublicModule } = await import('./load-public-module.mjs');
  const { tickJournalBoard } = await loadPublicModule('private-team-scene-room.js');
  const mk = () => ({
    glow: { material: { opacity: 0 }, scale: { set(x, y) { this.x = x; this.y = y; } } },
    plane: { material: { emissiveIntensity: 0 } },
    hovered: false,
    tapUntil: 0
  });
  const idle = mk();
  tickJournalBoard(idle, 0.4, false, 1000);
  assert.ok(idle.glow.material.opacity >= 0.2 && idle.glow.material.opacity <= 0.34);
  const hov = mk();
  hov.hovered = true;
  tickJournalBoard(hov, 0.4, false, 1000);
  assert.ok(hov.glow.material.opacity > idle.glow.material.opacity + 0.3);
  const tap = mk();
  tap.tapUntil = 1500;
  tickJournalBoard(tap, 0.4, false, 1000);
  assert.ok(tap.glow.material.opacity > 0.6);
  tickJournalBoard(tap, 0.4, true, 2000);
  assert.ok(tap.glow.material.opacity < 0.4);
  assert.doesNotThrow(() => tickJournalBoard(null, 0, false, 0));
});
