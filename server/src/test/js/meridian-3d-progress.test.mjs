import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

const root = join(process.cwd(), 'server/src/main/resources/public');
const mod = await import(pathToFileURL(join(root, 'js/meridian-3d.js')).href);
const read = (p) => readFileSync(join(root, p), 'utf8');

test('3D 下載進度：已知模型大小與實際檔案一致', () => {
  assert.equal(mod.MODEL_FILE_BYTES, statSync(join(root, 'meridian-data/model/meridian-white-bikini-v19.glb')).size);
});

test('3D 下載進度：依實際下載量計算，缺少或壓縮的 Content-Length 改用已知檔案大小', () => {
  const size = mod.MODEL_FILE_BYTES;
  const half = mod.modelDownloadProgress({ lengthComputable: true, loaded: size / 2, total: size });
  assert.equal(half.percent, 45);
  assert.equal(half.total, size);
  assert.equal(half.stage, 'download');

  for (const ev of [
    { lengthComputable: false, loaded: size / 2, total: 0 },
    { loaded: size / 2 },
    { lengthComputable: true, loaded: size / 2, total: 2000000 },
  ]) {
    const p = mod.modelDownloadProgress(ev);
    assert.equal(p.total, size);
    assert.equal(p.percent, 45);
  }

  assert.equal(mod.modelDownloadProgress({ loaded: 0 }).percent, 5);
  const full = mod.modelDownloadProgress({ loaded: size + 10 });
  assert.equal(full.percent, 85, '下載完成後保留後續階段，不能先到 100%');
  assert.equal(full.loaded, size);

  const unknown = mod.modelDownloadProgress({ loaded: 100, total: 0, lengthComputable: false }, 0);
  assert.equal(unknown.percent, null);
  assert.equal(unknown.total, 0);
});

test('3D 載入遮罩：進度條、百分比、容量與各載入階段', () => {
  const html = read('meridian.html');
  const a = html.indexOf('data-mer-3d-loading');
  const overlay = html.slice(a, html.indexOf('data-mer-3d-error', a));
  assert.match(overlay, /role="progressbar"/);
  assert.match(overlay, /data-mer-3d-progress-fill/);
  assert.match(overlay, /data-mer-3d-progress-bytes/);
  assert.match(overlay, /data-mer-3d-progress-pct/);

  const js = read('js/meridian-3d.js');
  const order = ["stage: 'parse', percent: 87", "stage: 'build', percent: 92", "stage: 'render', percent: 97", "stage: 'done', percent: 100"].map((s) => js.indexOf(s));
  assert.match(js, /const percent = \[92, 93, 94, 95\]\[completed\]/);
  assert.match(js, /stage: completed === 0 \? 'build' : 'build-step', percent/);
  const build = js.indexOf("if (!await buildStep(");
  const actual = [order[0], build, order[2], order[3]];
  assert.ok(actual.every((i) => i >= 0));
  assert.deepEqual([...actual].sort((x, y) => x - y), actual);
  assert.ok(order[3] < js.indexOf('onReady({ pointCount'));
  const pwa = read('js/meridian-pwa.js');
  assert.match(pwa, /onProgress: \(msg, info\) =>/);
  assert.match(pwa, /progress3d\.setAttribute\('aria-valuenow'/);
  assert.match(read('css/meridian-pwa.css'), /\.mer-3d-progress-track\.is-indeterminate/);
});
