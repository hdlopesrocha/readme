// Copies web-optimised screenshots and the LaTeX report PDFs into web/public and
// generates downloads/release.json from the staged GitHub release artifacts in ../releases.
//
// The Android APK is distributed from GitHub Releases (not bundled into the static site):
// https://github.com/hdlopesrocha/readme/releases
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const webRoot = path.resolve(here, '..');
const repoRoot = path.resolve(webRoot, '..');
const publicDir = path.join(webRoot, 'public');

const GITHUB_REPO = process.env.GITHUB_REPO || 'hdlopesrocha/readme';
const GITHUB_PAGES_URL = process.env.GITHUB_PAGES_URL || 'https://hdlopesrocha.github.io/readme/';

const screensDir = path.join(publicDir, 'media', 'screens');
const docsDir = path.join(publicDir, 'docs');
const downloadsDir = path.join(publicDir, 'downloads');

for (const dir of [screensDir, docsDir, downloadsDir]) {
  fs.rmSync(dir, { recursive: true, force: true });
  fs.mkdirSync(dir, { recursive: true });
}

// ---- 1. Real emulator screenshots (720×1600 WebP)
const webShots = path.join(repoRoot, 'docs', 'screenshots', 'web');
if (!fs.existsSync(webShots)) {
  throw new Error(`Missing web screenshots in ${webShots}.`);
}
let screenCount = 0;
for (const file of fs.readdirSync(webShots).filter((f) => f.endsWith('.webp')).sort()) {
  fs.copyFileSync(path.join(webShots, file), path.join(screensDir, file));
  screenCount++;
}

// ---- 2. LaTeX reports (PDF)
const docs = [
  'android_pdf_reader_architecture.pdf',
  'android_pdf_reader_spatial_architecture.pdf',
  'android_pdf_reader_implementation.pdf',
  'android_pdf_reader_spatial_implementation.pdf',
  'android_pdf_reader_performance.pdf',
];
let docCount = 0;
for (const file of docs) {
  const src = path.join(repoRoot, 'docs', file);
  if (!fs.existsSync(src)) throw new Error(`Missing report ${src}. Compile docs/*.tex first.`);
  fs.copyFileSync(src, path.join(docsDir, file));
  docCount++;
}

// ---- 3. Release metadata from app/build.gradle.kts + releases/
const gradle = fs.readFileSync(path.join(repoRoot, 'app', 'build.gradle.kts'), 'utf8');
const convention = fs.readFileSync(
  path.join(
    repoRoot,
    'build-logic',
    'convention',
    'src',
    'main',
    'kotlin',
    'AndroidApplicationConventionPlugin.kt'
  ),
  'utf8'
);
const version = gradle.match(/versionName\s*=\s*"([^"]+)"/)?.[1];
const versionCode = Number(gradle.match(/versionCode\s*=\s*(\d+)/)?.[1] ?? 0);
const minSdk = Number(convention.match(/minSdk\s*=\s*(\d+)/)?.[1] ?? 0);
const targetSdk = Number(convention.match(/targetSdk\s*=\s*(\d+)/)?.[1] ?? 0);
const abiBlock = gradle.match(/abiFilters\s*\+?=\s*listOf\(([^)]+)\)/)?.[1] ?? '';
const abis = [...abiBlock.matchAll(/"([^"]+)"/g)].map((m) => m[1]);
if (!version) throw new Error('Could not read versionName from app/build.gradle.kts');
if (!abis.length) throw new Error('Could not read abiFilters from app/build.gradle.kts');
const tag = `v${version}`;

const releasesDir = path.join(repoRoot, 'releases');
const sumsPath = path.join(releasesDir, 'SHA256SUMS');
const notesPath = path.join(releasesDir, 'RELEASE_NOTES.md');
const sums = {};
for (const line of fs.readFileSync(sumsPath, 'utf8').split('\n')) {
  const m = line.trim().match(/^([a-f0-9]{64})\s+(.+)$/);
  if (m) sums[m[2].trim()] = m[1];
}
const notes = fs.readFileSync(notesPath, 'utf8');
const certSha256 = notes.match(/APK signer certificate SHA-256:\*\*\s*`([a-f0-9]{64})`/i)?.[1] ?? '';

const apkFile = `PDFReader-v${version}.apk`;
const apkLatestFile = 'PDFReader-latest.apk';
const apkPath = path.join(releasesDir, apkFile);
const apkLatestPath = path.join(releasesDir, apkLatestFile);
for (const f of [apkPath, apkLatestPath]) {
  if (!fs.existsSync(f)) {
    throw new Error(`Missing release artifact ${f}. Run scripts/publish_release.sh and commit releases/ first.`);
  }
}

function sha256File(file) {
  return crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
}
function mbLabel(bytes) {
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}
function kbLabel(bytes) {
  return `${Math.round(bytes / 1024)} KB`;
}

const apkSha = sha256File(apkPath);
const latestSha = sha256File(apkLatestPath);
if (apkSha !== sums[apkFile]) {
  throw new Error(`SHA256SUMS mismatch for ${apkFile}: got ${apkSha}, expected ${sums[apkFile]}`);
}
if (latestSha !== sums[apkLatestFile]) {
  throw new Error(`SHA256SUMS mismatch for ${apkLatestFile}: got ${latestSha}, expected ${sums[apkLatestFile]}`);
}
if (latestSha !== apkSha) {
  throw new Error(`${apkLatestFile} must be byte-identical to ${apkFile}`);
}

const downloadBase = `https://github.com/${GITHUB_REPO}/releases/download/${tag}`;
const latestBase = `https://github.com/${GITHUB_REPO}/releases/latest/download`;
const apkSize = fs.statSync(apkPath).size;

const release = {
  name: 'PDF Reader',
  version,
  versionCode,
  tag,
  package: 'com.pdfreader.app',
  minSdk,
  targetSdk,
  abis,
  certSha256,
  repo: GITHUB_REPO,
  pagesUrl: GITHUB_PAGES_URL,
  releaseUrl: `https://github.com/${GITHUB_REPO}/releases/tag/${tag}`,
  latestReleaseUrl: `https://github.com/${GITHUB_REPO}/releases/latest`,
  apk: {
    file: apkFile,
    latestFile: apkLatestFile,
    size: apkSize,
    sizeLabel: mbLabel(apkSize),
    kbLabel: kbLabel(apkSize),
    sha256: apkSha,
    url: `${downloadBase}/${apkFile}`,
    latestUrl: `${latestBase}/${apkLatestFile}`,
  },
  checksumsFile: 'SHA256SUMS',
  checksumsUrl: `${downloadBase}/SHA256SUMS`,
  notesFile: 'RELEASE_NOTES.md',
  notesUrl: `${downloadBase}/RELEASE_NOTES.md`,
  apkModified: fs.statSync(apkPath).mtime.toISOString().slice(0, 10),
};
fs.writeFileSync(path.join(downloadsDir, 'release.json'), JSON.stringify(release, null, 2) + '\n', 'utf8');

console.log(`Synced ${screenCount} screenshots and ${docCount} report PDFs`);
console.log(`Linked release ${tag} (${release.apk.kbLabel} APK) from github.com/${GITHUB_REPO}`);
console.log(`  latest alias : ${release.apk.latestUrl}`);
console.log(`  versioned APK: ${release.apk.url}`);
console.log(`  APK sha256   : ${apkSha}`);
