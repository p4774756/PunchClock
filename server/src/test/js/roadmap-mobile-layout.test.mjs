import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const R = await loadPublicModule('roadmap-panel.js');
const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

test('#1443 窄螢幕摘要一行，不含「張」，可帶時分', () => {
  assert.equal(
    R.compactSummaryCopy({ inProgressCount: 3, queuedCount: 5, closedCount: 42 }),
    '進行中 3・待開發 5・近期完成 42'
  );
  assert.equal(
    R.compactSummaryCopy({ inProgressCount: 3, queuedCount: 5, closedCount: 42 }, '05:43'),
    '進行中 3・待開發 5・近期完成 42・05:43 更新'
  );
  assert.equal(
    R.compactSummaryCopy({ openCount: 3, closedCount: 12 }, ' 22:42 '),
    '進行中 0・待開發 3・近期完成 12・22:42 更新'
  );
  // 桌機用的完整摘要維持不變
  assert.equal(
    R.summaryCopy({ inProgressCount: 3, queuedCount: 5, closedCount: 42 }),
    '進行中 3 張 · 待開發 5 張 · 近期已完成 42 張'
  );
});

test('#1443 台北時分從完整時間戳取出', () => {
  assert.equal(R.formatTaipeiClock('2026-12-01T14:42:18Z'), '22:42');
  assert.equal(R.formatTaipeiClock(null), '');
  assert.equal(R.formatTaipeiClock('not-a-date'), '');
});

test('#1443 主控台有精簡摘要節點，樣式只在 480 以下生效', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /data-roadmap-compact-summary/);
  assert.match(html, /class="roadmap-banner-compact"/);
  const css = readFileSync(join(publicRoot, 'css/roadmap.css'), 'utf8');
  assert.match(css, /@media \(max-width:\s*480px\)/);
  assert.match(css, /position:\s*sticky/);
  // 桌機預設隱藏精簡列
  const def = css.split('@media (max-width: 480px)')[0];
  assert.match(def, /\.roadmap-banner-compact\s*\{[^}]*display:\s*none/);
});
