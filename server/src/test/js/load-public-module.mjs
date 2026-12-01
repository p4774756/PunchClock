// 把 public/js 的 ES module（含相對 import）放到暫存「type: module」目錄再 import，
// 讓 node:test 不依賴 repo 根 package.json 的 "type"。
//
// 舊作法把依賴樹編成巢狀 data: URL：每個檔的 import 都會把子模組（含
// three.module.min.js）再包一層 base64。private-team-scene.js 的依賴很深，
// 頂層字串可脹到兩億字元、import 佔數 GB 記憶體，CI 平行跑時偶發超過
// 60 秒檔案逾時（#971）。
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { tmpdir } from 'node:os';
import { fileURLToPath, pathToFileURL } from 'node:url';

const jsDir = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'main', 'resources', 'public', 'js');

const SCENE_BUNDLE_FILES = [
  'private-team-scene.js',
  'private-team-scene-secretary.js',
  'private-team-scene-controls.js',
  'private-team-scene-window.js',
  'private-team-scene-room.js',
  'private-team-scene-lounge.js',
  'private-team-scene-aquarium.js',
  'private-team-scene-octopus.js',
  'private-team-scene-reef.js',
  'private-team-scene-gallery-lighting.js',
  'private-team-scene-music.js',
  'private-team-scene-build-tub.js',
  'private-team-scene-build-walls.js',
  'private-team-scene-build-window-vista.js',
  'private-team-scene-build-window-frame.js',
  'private-team-scene-build-lounge-props.js',
  'private-team-scene-build-moonlight.js',
  'private-team-scene-build-poster.js',
  'private-team-scene-build-desk.js',
  'private-team-scene-build-secretary.js',
  'private-team-scene-desk-legs.js',
  'private-team-scene-build-input.js',
  'private-team-scene-build-window-period.js',
  'private-team-scene-build-tick.js',
  'private-team-scene-oki-staff.js',
  'private-team-scene-portal.js'
];

/** 拆檔後單元測試仍可 grep 完整場景原始碼（與舊版讀單檔行為等價）。 */
export function readPrivateTeamSceneBundle() {
  return SCENE_BUNDLE_FILES.map((name) => readFileSync(join(jsDir, name), 'utf8')).join('\n');
}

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
