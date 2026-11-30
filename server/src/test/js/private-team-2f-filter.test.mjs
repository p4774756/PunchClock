import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import { acuFilterGeomAction, meridianPathCacheKey } from '../../main/resources/public/js/private-team-2f-filter.js';

const root = join(dirname(fileURLToPath(import.meta.url)), '../../main/resources/public/js');
const girl = readFileSync(join(root, 'private-team-2f-girl.js'), 'utf8');

test('同一篩選再點一次不做幾何更新', () => {
  assert.equal(
    acuFilterGeomAction(
      { mode: 'region', region: 'waist', meridian: null },
      { mode: 'region', region: 'waist', meridian: null }
    ),
    'noop'
  );
  assert.equal(
    acuFilterGeomAction(
      { mode: 'meridian', meridian: null, region: null },
      { mode: 'meridian', meridian: null, region: null }
    ),
    'noop'
  );
  assert.equal(
    acuFilterGeomAction(
      { mode: 'meridian', meridian: 'CV', region: null },
      { mode: 'meridian', meridian: 'CV', region: null }
    ),
    'noop'
  );
});

test('切區域只更新穴點，不重建全部經絡線', () => {
  assert.equal(
    acuFilterGeomAction(
      { mode: 'meridian', meridian: null, region: null },
      { mode: 'region', region: 'waist', meridian: null }
    ),
    'dots-only'
  );
  assert.equal(
    acuFilterGeomAction(
      { mode: 'region', region: 'waist', meridian: null },
      { mode: 'region', region: 'chest', meridian: null }
    ),
    'dots-only'
  );
});

test('切到單條經絡或全部經絡時才更新線段／圓管（應走快取）', () => {
  assert.equal(
    acuFilterGeomAction(
      { mode: 'region', region: 'waist', meridian: null },
      { mode: 'meridian', meridian: null, region: null }
    ),
    'lines-and-dots'
  );
  assert.equal(
    acuFilterGeomAction(
      { mode: 'meridian', meridian: null, region: null },
      { mode: 'meridian', meridian: 'BL', region: null }
    ),
    'lines-and-dots'
  );
  assert.equal(meridianPathCacheKey(null), '');
  assert.equal(meridianPathCacheKey('CV'), 'CV');
});

test('girl.js 用快取與 acuFilterGeomAction，切篩選不再每次 dispose 重建線', () => {
  assert.match(girl, /from '\.\/private-team-2f-filter\.js'/);
  assert.match(girl, /acuFilterGeomAction/);
  assert.match(girl, /polylineCache/);
  assert.match(girl, /lineGeoCache/);
  assert.match(girl, /tubeGeoCache/);
  assert.match(girl, /action === 'noop'/);
  assert.match(girl, /getLineGeometry/);
  assert.match(girl, /getTubeGeometry/);
  assert.match(girl, /polylinesFor/);
  // 區域模式不可再呼叫 linePositions(null)／重建全部經絡線
  assert.match(girl, /if \(action === 'lines-and-dots'\)/);
  // 不再每次 setFilter 都 dispose 圓管幾何
  assert.doesNotMatch(girl, /tubes\.geometry\.dispose\(\)/);
});
