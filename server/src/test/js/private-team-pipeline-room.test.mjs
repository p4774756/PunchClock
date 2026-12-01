import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadPublicModule } from './load-public-module.mjs';

const {
  PIPELINE_CORE,
  PIPELINE_FIGURE_URLS,
  PIPELINE_GATE_ANGLES,
  PIPELINE_HUB_SCALE_PORTRAIT,
  PIPELINE_MOBILE_PIXEL_RATIO_CAP,
  PIPELINE_RING_R,
  pipelineLabelMax,
  pipelinePadPlacement,
  pipelinePathPoints,
  pipelineRingPoint,
  pipelineRoomBudget
} = await loadPublicModule('private-team-pipeline-room.js');

const here = dirname(fileURLToPath(import.meta.url));
const pub = join(here, '..', '..', 'main', 'resources', 'public');

function fakeWin(width, dpr, coarse) {
  return { innerWidth: width, devicePixelRatio: dpr, matchMedia: (q) => ({ matches: !!coarse && q.includes('coarse') }) };
}

test('手機降規：pixel ratio 上限、資料雨與星點較少', () => {
  const m = pipelineRoomBudget(fakeWin(412, 3, true));
  const d = pipelineRoomBudget(fakeWin(1280, 2, false));
  assert.equal(m.mobile, true);
  assert.equal(m.pixelRatio, PIPELINE_MOBILE_PIXEL_RATIO_CAP);
  assert.equal(m.antialias, false);
  assert.ok(m.rainColumns < d.rainColumns);
  assert.ok(m.stars < d.stars);
  assert.ok(m.packetsPerPath < d.packetsPerPath);
  assert.equal(d.mobile, false);
  assert.equal(d.pixelRatio, 2);
  assert.equal(pipelineRoomBudget(fakeWin(1280, 1, true)).mobile, true);
});

test('環軌點在半徑上、四道關卡角度依流向遞減', () => {
  for (const a of PIPELINE_GATE_ANGLES) {
    const p = pipelineRingPoint(a);
    const d = Math.hypot(p.x - PIPELINE_CORE.x, p.y - PIPELINE_CORE.y, p.z - PIPELINE_CORE.z);
    assert.ok(Math.abs(d - PIPELINE_RING_R) < 1e-9);
  }
  for (let i = 1; i < PIPELINE_GATE_ANGLES.length; i++) {
    assert.ok(PIPELINE_GATE_ANGLES[i] < PIPELINE_GATE_ANGLES[i - 1]);
  }
});

test('管線路徑：從浮台出發；越後面的關卡路徑越長；合併會收進奇點', () => {
  const p0 = pipelinePathPoints('qinglong', 0);
  const p2 = pipelinePathPoints('qinglong', 2);
  const p3 = pipelinePathPoints('qinglong', 3);
  const pad = pipelinePadPlacement('qinglong', false);
  assert.equal(p0[0].x, pad.x);
  assert.equal(p0[0].z, pad.z);
  assert.ok(p2.length > p0.length);
  assert.ok(p3.length > p2.length);
  const end = p3[p3.length - 1];
  const d = Math.hypot(end.x - PIPELINE_CORE.x, end.y - PIPELINE_CORE.y, end.z - PIPELINE_CORE.z);
  assert.ok(d < 0.2, 'merge 結尾應在奇點附近，實際 ' + d);
  assert.deepEqual(pipelinePathPoints('nobody', 1), []);
});

test('直式手機：浮台往中間收、環軌整組縮放', () => {
  const land = pipelinePadPlacement('xuanwu', false);
  const port = pipelinePadPlacement('xuanwu', true);
  assert.ok(Math.abs(port.x) < Math.abs(land.x));
  assert.ok(port.s < 1);
  assert.equal(land.s, 1);
  const pts = pipelinePathPoints('xuanwu', 3, true);
  const end = pts[pts.length - 1];
  assert.ok(Math.abs(end.y - PIPELINE_CORE.y * PIPELINE_HUB_SCALE_PORTRAIT) < 0.2);
});

test('標籤字數：手機較短', () => {
  assert.ok(pipelineLabelMax(true) < pipelineLabelMax(false));
});

test('立繪檔案都在 public/assets 底下', () => {
  for (const url of Object.values(PIPELINE_FIGURE_URLS)) {
    assert.ok(url.startsWith('/assets/private-team/'));
    const buf = readFileSync(join(pub, url));
    assert.ok(buf.length > 1000);
  }
});

test('管線室模組用相對路徑 import（#873 版本化網址），不寫死 /js/', () => {
  const src = readFileSync(join(pub, 'js', 'private-team-pipeline-room.js'), 'utf8');
  assert.ok(!/from\s+['"]\/js\//.test(src));
  assert.ok(!/import\(\s*['"]\/js\//.test(src));
  const page = readFileSync(join(pub, 'js', 'private-team-page.js'), 'utf8');
  assert.ok(page.includes("import('./private-team-pipeline-room.js')"));
  // #851：不要把 onBeforeCompile 設成 null。
  assert.ok(!/onBeforeCompile\s*=\s*null/.test(src));
});

test('浮台標籤：特助工作中顯示關卡，休息才寫休息中', () => {
  const src = readFileSync(new URL('../../main/resources/public/js/private-team-pipeline-room.js', import.meta.url), 'utf8');
  assert.match(src, /active \? pipelinePadStatusText\(pv\) : \(queuePreview\.shown\.length \? '排隊中' : \(pad\.isOki \? '休息中' : '待命'\)\)/);
  assert.doesNotMatch(src, /active \? '親自開發中'/);
});

test('浮台標籤會列出排隊清單，且用相對路徑匯入預覽函式', () => {
  const src = readFileSync(join(pub, 'js', 'private-team-pipeline-room.js'), 'utf8');
  assert.match(src, /pipelineQueuePreview/);
  assert.match(src, /pipelineWorkPreview/);
  assert.match(src, /pipelineWorkLabelParts/);
  assert.match(src, /pt-pipe-tag-queue/);
  assert.match(src, /pt-pipe-tag-stage/);
  assert.match(src, /排隊中/);
  assert.doesNotMatch(src, /from\s+['"]\/js\//);
});
