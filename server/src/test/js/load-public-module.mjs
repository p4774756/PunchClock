// 把 public/js 的 ES module（含相對 import）放到暫存「type: module」目錄再 import，
// 讓 node:test 不依賴 repo 根 package.json 的 "type"。
//
// 舊作法把依賴樹編成巢狀 data: URL，依賴深時字串會暴增、CI 偶發逾時（#971），
// 所以改成整個 js 目錄複製到暫存目錄再用 file: URL import。
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { tmpdir } from 'node:os';
import { fileURLToPath, pathToFileURL } from 'node:url';

const jsDir = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'main', 'resources', 'public', 'js');

let esmJsDir;
const loadCache = new Map();

function ensureEsmJsDir() {
  if (esmJsDir) return esmJsDir;
  const root = mkdtempSync(join(tmpdir(), 'punchclock-js-esm-'));
  writeFileSync(join(root, 'package.json'), '{"type":"module"}\n');
  const dest = join(root, 'js');
  cpSync(jsDir, dest, { recursive: true, dereference: true });
  esmJsDir = dest;
  process.on('exit', () => {
    try {
      rmSync(root, { recursive: true, force: true });
    } catch {
      /* 測試行程結束時清暫存，失敗可忽略 */
    }
  });
  return esmJsDir;
}

/** 仍供少數測試把單一檔與相對依賴編成 data URL（請勿拿來載完整場景圖）。 */
export function bundleSource(name, stack = [], cache) {
  if (!cache) cache = new Map();
  if (stack.indexOf(name) !== -1) throw new Error('循環引用 ' + name);
  if (cache.has(name)) return cache.get(name);
  const next = stack.concat(name);
  let source = readFileSync(join(jsDir, name), 'utf8');
  source = source.replace(/from\s+(['"])\.\/([^'"]+)\1/g, (all, quote, dep) => {
    const bundled = bundleSource(dep, next, cache);
    const url = 'data:text/javascript;base64,' + Buffer.from(bundled).toString('base64');
    return 'from ' + quote + url + quote;
  });
  cache.set(name, source);
  return source;
}

export async function loadPublicModule(name) {
  const cached = loadCache.get(name);
  if (cached) return cached;
  if (!/^[A-Za-z0-9._/-]+$/.test(name) || name.includes('..')) {
    throw new Error('不合理的模組名稱：' + name);
  }
  const loaded = import(pathToFileURL(join(ensureEsmJsDir(), name)).href);
  loadCache.set(name, loaded);
  return loaded;
}
