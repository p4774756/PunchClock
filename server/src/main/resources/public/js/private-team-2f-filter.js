/**
 * 二樓經絡／區域篩選要不要重建幾何。
 * 線段與圓管要靠快取，同一篩選再點一次或切區域時不要重算 projectToSkin。
 */
export function acuFilterGeomAction(prev, next) {
  const prevMode = prev && prev.mode === 'region' ? 'region' : 'meridian';
  const nextMode = next && next.mode === 'region' ? 'region' : 'meridian';
  const prevMer = prevMode === 'meridian' ? (prev && prev.meridian) || null : null;
  const nextMer = nextMode === 'meridian' ? (next && next.meridian) || null : null;
  const prevReg = prevMode === 'region' ? (prev && prev.region) || null : null;
  const nextReg = nextMode === 'region' ? (next && next.region) || null : null;
  if (prevMode === nextMode && prevMer === nextMer && prevReg === nextReg) return 'noop';
  if (nextMode === 'region') return 'dots-only';
  return 'lines-and-dots';
}

export function meridianPathCacheKey(meridianId) {
  return meridianId || '';
}
