/**
 * 把歷史精靈格輸出成 PNG，給 SysHelper Swing 水族箱外掛直接貼圖
 * （與 #1359 畫風同一份像素資料）。
 *
 * 網頁前端檔已在 #1465 拿掉，這個腳本改從 git 讀 913368ee 的原始檔到暫存目錄再匯出。
 * 現行 PNG（src/main/resources/aquarium/）才是外掛的來源；只有要重產精靈時才跑這支。
 *
 * 用法：在倉庫根目錄執行
 *   node plugins/aquarium/scripts/export-aquarium-sprites.mjs
 */
import { deflateSync } from 'zlib';
import { execFileSync } from 'child_process';
import { mkdtempSync, mkdirSync, writeFileSync, rmSync } from 'fs';
import { dirname, join } from 'path';
import { fileURLToPath, pathToFileURL } from 'url';
import { tmpdir } from 'os';

const SCRIPT_DIR = dirname(fileURLToPath(import.meta.url));
const REV = '913368ee';
const SOURCES = ['pixel-aquarium-art.js', 'pixel-aquarium-sub.js'];

function gitRoot() {
  return execFileSync('git', ['rev-parse', '--show-toplevel'], {
    cwd: SCRIPT_DIR,
    encoding: 'utf8'
  }).trim();
}

function extractSources(root) {
  const dir = mkdtempSync(join(tmpdir(), 'aq-sprites-'));
  for (const name of SOURCES) {
    const path = `server/src/main/resources/public/js/${name}`;
    let body = execFileSync('git', ['show', `${REV}:${path}`], {
      cwd: root,
      encoding: 'utf8',
      maxBuffer: 8 * 1024 * 1024
    });
    // sub.js 頂層有 import，載入時用不到；拿掉才能單獨匯入 subGrid。
    if (name === 'pixel-aquarium-sub.js') {
      body = body.replace(/^import\s+.*?from\s+['"][^'"]+['"];?\n/gm, '');
    }
    writeFileSync(join(dir, name), body);
  }
  return dir;
}

const root = gitRoot();
const srcDir = extractSources(root);
const { spriteGrid, gridToPixels, hash2 } = await import(pathToFileURL(join(srcDir, 'pixel-aquarium-art.js')).href);
const { subGrid, SUB_PROP_FRAMES } = await import(pathToFileURL(join(srcDir, 'pixel-aquarium-sub.js')).href);

const outDir = join(SCRIPT_DIR, '../src/main/resources/aquarium');
mkdirSync(outDir, { recursive: true });

const KINDS = [
  'clown', 'tang', 'tetra', 'shrimp', 'puffer', 'angelfish', 'turtle',
  'seahorse', 'crab', 'hermit', 'snail', 'treasure_chest', 'glowing_coral',
  'shell_lamp', 'mini_shipwreck'
];

function crc32(buf) {
  let c = ~0;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1));
  }
  return ~c >>> 0;
}

function chunk(type, data) {
  const t = Buffer.from(type);
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length);
  const crcBuf = Buffer.concat([t, data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(crcBuf));
  return Buffer.concat([len, t, data, crc]);
}

function writePng(path, w, h, rgba) {
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[(w * 4 + 1) * y] = 0;
    rgba.copy(raw, (w * 4 + 1) * y + 1, y * w * 4, (y + 1) * w * 4);
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8;
  ihdr[9] = 6;
  const png = Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    chunk('IHDR', ihdr),
    chunk('IDAT', deflateSync(raw, { level: 9 })),
    chunk('IEND', Buffer.alloc(0))
  ]);
  writeFileSync(path, png);
}

function pixelsToBuf(p) {
  return Buffer.from(p.data);
}

let count = 0;
for (const kind of KINDS) {
  for (const frame of [0, 1]) {
    let grid;
    try {
      grid = spriteGrid(kind, frame);
    } catch {
      continue;
    }
    const pix = gridToPixels(grid, false);
    writePng(join(outDir, `sprite-${kind}-${frame}.png`), pix.width, pix.height, pixelsToBuf(pix));
    count++;
  }
}

// subGrid 回傳字元列，要用潛水艇自己的色盤，不能走 art.js 的 hex 格。
const SUB_C = {
  O: '#2a1803', Y: '#f6c12a', H: '#ffe566', L: '#fffbd8', y: '#d4901a', d: '#a8660e', k: '#7a4509', b: '#5e3507',
  W: '#7fd8ff', w: '#f2fdff', G: '#ffd98a', g: '#ffb347', P: '#9aa0aa', p: '#5b6170', R: '#6b7280', Q: '#3e4350'
};
function subPixels(grid) {
  const h = grid.length;
  const w = grid[0].length;
  const data = Buffer.alloc(w * h * 4);
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      const ch = grid[y][x];
      const hex = SUB_C[ch];
      if (!hex) continue;
      const i = (y * w + x) * 4;
      data[i] = parseInt(hex.slice(1, 3), 16);
      data[i + 1] = parseInt(hex.slice(3, 5), 16);
      data[i + 2] = parseInt(hex.slice(5, 7), 16);
      data[i + 3] = 255;
    }
  }
  return { width: w, height: h, data };
}
for (let frame = 0; frame < SUB_PROP_FRAMES; frame++) {
  const pix = subPixels(subGrid(frame));
  writePng(join(outDir, `sprite-sub-${frame}.png`), pix.width, pix.height, pix.data);
  count++;
}

// 給 Java 對照用的 hash2 樣本，確保雜湊實作一致
const samples = [];
for (const [x, y, s] of [[0, 0, 7], [11, 23, 5], [80, 40, 31], [-3, 9, 101], [319, 179, 7]]) {
  samples.push({ x, y, s, v: hash2(x, y, s) });
}
writeFileSync(join(outDir, 'hash2-samples.json'), JSON.stringify(samples, null, 2));
rmSync(srcDir, { recursive: true, force: true });
console.log(`wrote ${count} sprites and hash samples to ${outDir}`);
