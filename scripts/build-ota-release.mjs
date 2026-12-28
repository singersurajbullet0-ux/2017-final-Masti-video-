import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import zlib from 'zlib';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const rootDir = path.resolve(__dirname, '..');

const CRC32_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[i] = c >>> 0;
  }
  return table;
})();

const crc32 = (buf) => {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c = CRC32_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
};

const collectFiles = (dir, baseDir = dir) => {
  const entries = fs.readdirSync(dir, { withFileTypes: true });
  const files = [];
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      files.push(...collectFiles(full, baseDir));
    } else if (entry.isFile()) {
      const rel = path.relative(baseDir, full).replace(/\\/g, '/');
      if (!rel || rel.startsWith('..')) continue;
      files.push({ rel, full });
    }
  }
  files.sort((a, b) => a.rel.localeCompare(b.rel));
  return files;
};

const buildZipBuffer = (sourceDir) => {
  const files = collectFiles(sourceDir);
  const localParts = [];
  const centralParts = [];
  let offset = 0;

  for (const f of files) {
    const raw = fs.readFileSync(f.full);
    const compressed = zlib.deflateRawSync(raw, { level: 6 });
    const nameBuf = Buffer.from(f.rel, 'utf-8');
    const crc = crc32(raw);

    const local = Buffer.alloc(30 + nameBuf.length);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x0800, 6);
    local.writeUInt16LE(8, 8);
    local.writeUInt16LE(0, 10);
    local.writeUInt16LE(0x5421, 12);
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(compressed.length, 18);
    local.writeUInt32LE(raw.length, 22);
    local.writeUInt16LE(nameBuf.length, 26);
    local.writeUInt16LE(0, 28);
    nameBuf.copy(local, 30);

    localParts.push(local, compressed);

    const central = Buffer.alloc(46 + nameBuf.length);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0x0800, 8);
    central.writeUInt16LE(8, 10);
    central.writeUInt16LE(0, 12);
    central.writeUInt16LE(0x5421, 14);
    central.writeUInt32LE(crc, 16);
    central.writeUInt32LE(compressed.length, 20);
    central.writeUInt32LE(raw.length, 24);
    central.writeUInt16LE(nameBuf.length, 28);
    central.writeUInt16LE(0, 30);
    central.writeUInt16LE(0, 32);
    central.writeUInt16LE(0, 34);
    central.writeUInt16LE(0, 36);
    central.writeUInt32LE(0, 38);
    central.writeUInt32LE(offset, 42);
    nameBuf.copy(central, 46);

    centralParts.push(central);
    offset += local.length + compressed.length;
  }

  const centralBuf = Buffer.concat(centralParts);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(0, 4);
  eocd.writeUInt16LE(0, 6);
  eocd.writeUInt16LE(files.length, 8);
  eocd.writeUInt16LE(files.length, 10);
  eocd.writeUInt32LE(centralBuf.length, 12);
  eocd.writeUInt32LE(offset, 16);
  eocd.writeUInt16LE(0, 20);

  return Buffer.concat([...localParts, centralBuf, eocd]);
};

const distDir = path.join(rootDir, 'dist');
if (!fs.existsSync(path.join(distDir, 'index.html'))) {
  console.error('[build-ota-release] dist/index.html missing. Run npm run build first.');
  process.exit(1);
}

let version = '1.0.11';
let versionCode = 12;
try {
  const pkg = JSON.parse(fs.readFileSync(path.join(rootDir, 'package.json'), 'utf-8'));
  if (pkg?.version) version = String(pkg.version).trim();
} catch {}
try {
  const gradle = fs.readFileSync(path.join(rootDir, 'android/app/build.gradle'), 'utf-8');
  const vc = gradle.match(/versionCode\s+(\d+)/);
  if (vc?.[1]) versionCode = Number(vc[1]) || 12;
  const vn = gradle.match(/versionName\s+"([^"]+)"/);
  if (vn?.[1]) version = vn[1].trim();
} catch {}

const outDir = path.join(rootDir, 'build-output');
fs.mkdirSync(outDir, { recursive: true });

const zipBuf = buildZipBuffer(distDir);
const bundleHash = crypto.createHash('sha256').update(zipBuf).digest('hex');
const zipPath = path.join(outDir, 'ota-bundle.zip');
fs.writeFileSync(zipPath, zipBuf);

const githubRepo = String(process.env.GITHUB_REPOSITORY || process.env.VITE_GITHUB_REPO || '').trim();
const bundleUrl = githubRepo
  ? `https://github.com/${githubRepo}/releases/latest/download/ota-bundle.zip`
  : '';
const apkUrl = githubRepo
  ? `https://github.com/${githubRepo}/releases/latest/download/Masti-Video-Release.apk`
  : '';

const manifest = {
  success: true,
  version,
  versionCode,
  bundleHash,
  bundleSize: zipBuf.length,
  bundleUrl,
  apkUrl,
  mandatory: false,
  autoApply: true,
  releaseNotes: `Masti Video v${version} automatic update`,
  updatedAt: new Date().toISOString(),
};

fs.writeFileSync(path.join(outDir, 'ota-manifest.json'), JSON.stringify(manifest, null, 2), 'utf-8');
console.log(`[build-ota-release] Built ota-bundle.zip (${zipBuf.length} bytes, hash=${bundleHash.slice(0, 12)}) for v${version} (${versionCode})`);
