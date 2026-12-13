#!/usr/bin/env node
// #1841 給 routes.py 用：讀 acupoints.json，印出每張圖、每條經絡由 buildRoute 組出的穴位串（不含 routes 的轉折點與斷點）。
// 用法：node scripts/acupoints-bake/dump-chains.mjs <acupoints.json> [--curves]
//   --curves 則改用 routes 資料，輸出平滑曲線的取樣點（檢查圖用）。
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const mod = await import(path.join(here, '../../server/src/main/resources/public/js/meridian-pwa.js'));
const data = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
const curves = process.argv.includes('--curves');
if (!curves) delete data.routes;
const out = {};
for (const v of data.views) {
  const views = {};
  for (const m of data.meridians) {
    const r = mod.buildRoute(data, m.id, v.id);
    if (!r.chains.length) continue;
    views[m.id] = r.chains.map((c, i) => ({
      side: r.sides[i],
      codes: c.map((p) => p.code),
      pts: c.map((p) => [p.x, p.y]),
      path: curves ? r.paths[i].map((p) => [p.x, p.y]) : undefined,
      curve: curves ? mod.sampleSmooth(r.paths[i], 12).map((p) => [p.x, p.y]) : undefined
    }));
  }
  out[v.id] = views;
}
process.stdout.write(JSON.stringify(out));
