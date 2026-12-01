import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

const Roadmap = await loadPublicModule('roadmap-panel.js');

test('施工進度改為即時 Issues 卡片，不再寫里程碑子項或群島文案', () => {
  const js = readFileSync(join(publicRoot, 'js/roadmap-panel.js'), 'utf8');
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  const css = readFileSync(join(publicRoot, 'css/roadmap.css'), 'utf8');
  assert.match(js, /進行中 /);
  assert.match(js, /近期已完成 /);
  assert.doesNotMatch(js, /群島完工/);
  assert.doesNotMatch(js, /里程碑子項/);
  assert.doesNotMatch(js, /虛擬辦公室/);
  assert.doesNotMatch(js, /經絡研習室/);
  assert.match(html, /data-roadmap-filter="in_progress"/);
  assert.match(html, /data-roadmap-filter="queued"/);
  assert.match(html, /待開發/);
  assert.match(css, /\.roadmap-issue/);
  assert.match(css, /\.roadmap-filter/);
});

test('formatLabDevScreenLines 可列多筆現在在做', () => {
  const lines = Roadmap.formatLabDevScreenLines({
    success: true,
    now: {
      current: [
        { pair: 'i10', title: 'A', status: '實作中' },
        { pair: 'i20（p200）', title: 'B', status: '審核中' }
      ],
      next: { pair: 'i30', title: 'C', status: '排隊' },
      queue: [{ order: 3, pair: 'i30', title: 'C', status: '排隊' }]
    },
    stats: { mergedThisWeek: 1, openIssues: 3 }
  });
  const joined = lines.join('\n');
  assert.match(joined, /現在在做/);
  assert.match(joined, /i10/);
  assert.match(joined, /i20/);
  assert.match(joined, /下一張：i30/);
  assert.doesNotMatch(joined, /進度表/);
});

test('formatLabDevScreenLines 相容舊版單一 current 物件', () => {
  const lines = Roadmap.formatLabDevScreenLines({
    success: true,
    now: {
      current: { pair: 'i40', title: 'D', status: '實作中' },
      next: null,
      queue: []
    },
    stats: {}
  });
  assert.ok(lines.some((line) => line.includes('i40')));
});

test('摘要、搜尋與狀態篩選', () => {
  const issues = [
    { number: 1213, title: '施工進度改接即時 GitHub Issues', state: 'open', updatedAt: '2026-12-01T14:42:18Z' },
    { number: 1207, title: '收合指針桌鐘', state: 'closed', updatedAt: '2026-12-01T06:00:00Z' }
  ];
  assert.equal(Roadmap.summaryCopy({ openCount: 3, closedCount: 12 }), '進行中 0 張 · 待開發 3 張 · 近期已完成 12 張');
  assert.equal(Roadmap.summaryCopy({ inProgressCount: 1, queuedCount: 2, closedCount: 12 }), '進行中 1 張 · 待開發 2 張 · 近期已完成 12 張');
  const openOnly = Roadmap.filterIssues(issues, 'open', { kind: 'none' });
  assert.equal(openOnly.length, 1);
  assert.equal(openOnly[0].number, 1213);
  const hit = Roadmap.filterIssues(issues, 'all', { kind: 'issue', n: 1207 });
  assert.equal(hit.length, 1);
  assert.equal(hit[0].title, '收合指針桌鐘');
  const byTitle = Roadmap.filterIssues(issues, 'all', { kind: 'text', text: '指針' });
  assert.equal(byTitle.length, 1);
  const taipei = Roadmap.formatTaipeiTime('2026-12-01T14:42:18Z');
  assert.match(taipei, /2026\/12\/01 22:42 台北/);
});
