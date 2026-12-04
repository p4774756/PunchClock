import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const R = await loadPublicModule('roadmap-panel.js');
const publicRoot = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public');

const issues = [
  { number: 1301, state: 'open', status: 'queued', updatedAt: '2026-12-04T06:00:00Z', order: 4 },
  { number: 1276, state: 'open', status: 'in_progress', active: true, updatedAt: '2026-12-04T01:00:00Z' },
  { number: 1299, state: 'open', status: 'queued', updatedAt: '2026-12-04T09:00:00Z', order: 2 },
  { number: 1259, state: 'open', status: 'queued', updatedAt: '2026-12-03T00:00:00Z' },
  { number: 1300, state: 'open', status: 'queued', updatedAt: '2026-12-02T00:00:00Z', order: 3 },
  { number: 1322, state: 'open', status: 'queued', updatedAt: '2026-12-05T02:00:00Z' },
  { number: 1310, state: 'closed', status: 'closed', updatedAt: '2026-12-05T00:50:00Z' }
];
const nums = (list) => list.map((i) => i.number);

test('編號新→舊（預設）：分組後編號由大到小', () => {
  assert.deepEqual(nums(R.sortRoadmapIssuesBy(issues)), [1276, 1322, 1301, 1300, 1299, 1259, 1310]);
  assert.deepEqual(nums(R.sortRoadmapIssuesBy(issues, 'newest')), [1276, 1322, 1301, 1300, 1299, 1259, 1310]);
  assert.deepEqual(nums(R.sortRoadmapIssuesBy(issues, 'bogus')), [1276, 1322, 1301, 1300, 1299, 1259, 1310]);
});

test('編號舊→新', () => {
  assert.deepEqual(nums(R.sortRoadmapIssuesBy(issues, 'oldest')), [1276, 1259, 1299, 1300, 1301, 1322, 1310]);
});

test('最近更新', () => {
  assert.deepEqual(nums(R.sortRoadmapIssuesBy(issues, 'updated')), [1276, 1322, 1299, 1301, 1259, 1300, 1310]);
});

test('施工順序：進行中置頂、依順序 label、沒有順序排最後再依編號', () => {
  assert.deepEqual(nums(R.sortRoadmapIssuesBy(issues, 'build')), [1276, 1299, 1300, 1301, 1259, 1322, 1310]);
  assert.equal(R.issueBuildOrder({ order: 3 }), 3);
  assert.equal(R.issueBuildOrder({}), null);
  assert.equal(R.issueBuildOrder({ order: 0 }), null);
});

test('排序選擇記在 localStorage，壞值回預設', () => {
  const store = new Map();
  const storage = { getItem: (k) => store.get(k) ?? null, setItem: (k, v) => store.set(k, v) };
  assert.equal(R.loadRoadmapSort(storage), 'newest');
  R.saveRoadmapSort(storage, 'build');
  assert.equal(store.get(R.ROADMAP_SORT_KEY), 'build');
  assert.equal(R.loadRoadmapSort(storage), 'build');
  store.set(R.ROADMAP_SORT_KEY, 'x');
  assert.equal(R.loadRoadmapSort(storage), 'newest');
  assert.equal(R.loadRoadmapSort({ getItem() { throw new Error('denied'); } }), 'newest');
  assert.equal(R.loadRoadmapSort(null), 'newest');
});

test('主控台標記有排序下拉四個選項', () => {
  const html = readFileSync(join(publicRoot, 'console.html'), 'utf8');
  assert.match(html, /data-roadmap-sort/);
  for (const s of R.ROADMAP_SORTS) {
    assert.ok(html.includes('<option value="' + s.id + '">' + s.label + '</option>'), s.id);
  }
});
