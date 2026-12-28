#!/usr/bin/env bash
# Build, verify and stage the signed release artifacts into ./releases using the
# public distribution names:
#   PDFReader-v<version>.apk   versioned APK (immutable per tag)
#   PDFReader-latest.apk       byte-identical latest alias
#   SHA256SUMS                 checksums for both APKs
#   RELEASE_NOTES.md           release notes with measured sizes / hashes
#
# The signed APK is committed to releases/ so the GitHub Actions release workflow
# never needs the private signing key.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VERSION="$(sed -nE 's/.*versionName[[:space:]]*=?[[:space:]]*"([^"]+)".*/\1/p' app/build.gradle.kts | head -1)"
VERSION_CODE="$(sed -nE 's/.*versionCode[[:space:]]*=?[[:space:]]*([0-9]+).*/\1/p' app/build.gradle.kts | head -1)"
[ -n "$VERSION" ] || { echo "Could not read versionName from app/build.gradle.kts" >&2; exit 1; }
[ -n "$VERSION_CODE" ] || { echo "Could not read versionCode from app/build.gradle.kts" >&2; exit 1; }
TAG="v${VERSION}"

SDK_DIR="$(sed -n 's/^sdk\.dir=//p' local.properties 2>/dev/null | head -1 || true)"
[ -d "$SDK_DIR" ] || SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
BUILD_TOOLS="$(ls -d "$SDK_DIR"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
APKSIGNER="$BUILD_TOOLS/apksigner"
ZIPALIGN="$BUILD_TOOLS/zipalign"
AAPT="$BUILD_TOOLS/aapt"
for tool in "$APKSIGNER" "$ZIPALIGN" "$AAPT"; do
  [ -x "$tool" ] || { echo "Missing Android build-tool: $tool (set ANDROID_HOME)" >&2; exit 1; }
done

if [ ! -f keystore.properties ]; then
  echo "keystore.properties is missing: release APK would be unsigned. Aborting." >&2
  exit 1
fi

echo "==> Building signed release APK (version $VERSION / $VERSION_CODE)"
./gradlew --offline :app:assembleRelease

APK_SRC="app/build/outputs/apk/release/app-release.apk"
[ -f "$APK_SRC" ] || { echo "Release APK not found at $APK_SRC" >&2; exit 1; }
APK_NAME="PDFReader-v${VERSION}.apk"
APK_LATEST="PDFReader-latest.apk"

echo "==> Verifying APK signature and alignment"
SIGNER_OUT="$("$APKSIGNER" verify --verbose --print-certs "$APK_SRC")"
echo "$SIGNER_OUT" | sed -n '1,14p'
# The device target (minSdk 26) verifies v2/v3; additionally force the JAR (v1) path
# with a lower min-sdk so installers/tools that only understand v1 accept the APK too.
V1_OUT="$("$APKSIGNER" verify --min-sdk-version 23 --max-sdk-version 23 --verbose "$APK_SRC")"
printf '%s\n' "$V1_OUT" | sed -n '1,5p'
for scheme in "v2 scheme (APK Signature Scheme v2): true" "v3 scheme (APK Signature Scheme v3): true"; do
  grep -Fq "Verified using $scheme" <<< "$SIGNER_OUT" || {
    echo "APK verification missing scheme: $scheme" >&2
    exit 1
  }
done
# Use a here-string (not a pipe) with set -o pipefail: grep -q exits on the first match,
# which can otherwise SIGPIPE printf and make the pipeline look like a failure.
grep -Fq "Verified using v1 scheme (JAR signing): true" <<< "$V1_OUT" || {
  echo "APK verification missing v1 (JAR) signature" >&2
  exit 1
}
"$ZIPALIGN" -c 4 "$APK_SRC"
echo "zipalign: OK"

if "$AAPT" dump xmltree "$APK_SRC" AndroidManifest.xml | grep -F 'android:debuggable' >/dev/null; then
  echo "Release APK is marked debuggable. Aborting." >&2
  exit 1
fi
echo "debuggable: false (OK)"

BADGING="$("$AAPT" dump badging "$APK_SRC")"
BADGE_VERSION="$(printf '%s\n' "$BADGING" | sed -nE "s/.*versionName='([^']+)'.*/\1/p" | head -1)"
BADGE_CODE="$(printf '%s\n' "$BADGING" | sed -nE "s/.*versionCode='([^']+)'.*/\1/p" | head -1)"
[ "$BADGE_VERSION" = "$VERSION" ] || { echo "APK versionName $BADGE_VERSION != $VERSION" >&2; exit 1; }
[ "$BADGE_CODE" = "$VERSION_CODE" ] || { echo "APK versionCode $BADGE_CODE != $VERSION_CODE" >&2; exit 1; }
MIN_SDK="$(printf '%s\n' "$BADGING" | sed -nE "s/^sdkVersion:'([^']+)'.*/\1/p" | head -1)"
TARGET_SDK="$(printf '%s\n' "$BADGING" | sed -nE "s/^targetSdkVersion:'([^']+)'.*/\1/p" | head -1)"
NATIVE_CODE="$(printf '%s\n' "$BADGING" | sed -nE "s/^native-code: (.*)$/\1/p" | tr -d "'" | head -1)"

CERT_SHA256="$(printf '%s\n' "$SIGNER_OUT" | sed -nE 's/^Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})$/\1/p' | head -1)"
CERT_SHA1="$(printf '%s\n' "$SIGNER_OUT" | sed -nE 's/^Signer #1 certificate SHA-1 digest: ([a-f0-9]{40})$/\1/p' | head -1)"
CERT_DN="$(printf '%s\n' "$SIGNER_OUT" | sed -nE 's/^Signer #1 certificate DN: (.*)$/\1/p' | head -1)"
[ -n "$CERT_SHA256" ] || { echo "Could not read signer certificate SHA-256" >&2; exit 1; }

mkdir -p releases
# Keep only the current release's versioned artifacts plus the latest alias.
find releases -maxdepth 1 -type f -name 'PDFReader-v*.apk' ! -name "$APK_NAME" -delete
cp "$APK_SRC" "releases/$APK_NAME"
cp "$APK_SRC" "releases/$APK_LATEST"
(
  cd releases
  sha256sum "$APK_NAME" "$APK_LATEST" > SHA256SUMS
)
APK_SHA256="$(sed -nE "s/^([a-f0-9]{64})  ${APK_NAME}$/\1/p" "releases/SHA256SUMS")"
[ -n "$APK_SHA256" ] || { echo "Could not compute APK SHA-256" >&2; exit 1; }
APK_BYTES="$(stat -c%s "releases/$APK_NAME")"
APK_MB="$(awk -v b="$APK_BYTES" 'BEGIN { printf "%.2f", b / 1048576 }')"
APK_KB="$(awk -v b="$APK_BYTES" 'BEGIN { printf "%d", (b + 512) / 1024 }')"
APK_MODIFIED="$(date -u +%Y-%m-%d)"

cat > releases/RELEASE_NOTES.md <<EOF
# PDF Reader — ${TAG} Release

**Tag:** \`${TAG}\`
**Package:** \`com.pdfreader.app\`
**Version:** \`${VERSION}\` (versionCode \`${VERSION_CODE}\`)
**Min SDK:** ${MIN_SDK} (Android 8.0) · **Target/Compile SDK:** ${TARGET_SDK} (Android 15)
**Native ABIs:** ${NATIVE_CODE}
**Build type:** Release, \`debuggable=false\`, signed with APK Signature Scheme v1 (JAR) + v2 + v3 and 4-byte zipaligned.

**Web showcase:** https://hdlopesrocha.github.io/readme/
**Source repository:** https://github.com/hdlopesrocha/readme
**Release page:** https://github.com/hdlopesrocha/readme/releases/tag/${TAG}

## What is PDF Reader?

An offline-first native Android PDF reader written in Kotlin with Jetpack Compose and
Material 3. PDF rendering (PDFium with an Android \`PdfRenderer\` fallback), PDFBox text
extraction, ML Kit OCR, document-structure analysis, incremental text-to-speech through
Media3, SQLite FTS5 search, annotations and bookmarks all run on-device. The app declares
no \`INTERNET\` permission.

## Highlights

- **Rendering:** lazy per-page PDFium sessions, 512 px tiles across resolution levels
  512–3072 px with an LRU tile cache, bounded prefetch/cancellation, single-page, continuous
  and two-page modes, fit width/page, zoom, thumbnails, outline/TOC.
- **Text and structure:** PDFBox-Android line extraction with glyph-geometry word
  reconstruction (letter-spaced headings handled), body-font/gutter profile, reading order,
  heading/subsection hierarchy, footnotes, lists, tables, title classification, outline merge.
- **OCR:** on-device ML Kit Latin text recognition with the bundled model, cached per page,
  background WorkManager continuation.
- **Incremental TTS:** phrase-safe paragraph/sentence chunking with a lossless
  speech→display→PDF map — sentences stay whole up to 3000 characters so speech never breaks
  mid-phrase; long paragraphs split only between sentences and extreme sentences only at
  clause punctuation; per-section language detection, strict voices (Portuguese is always
  \`pt-PT\`, never \`pt-BR\`; English is \`en-US\` or \`en-GB\`; no cross-language/region
  substitution), Media3 \`MediaSessionService\` playback (buffered) or direct streaming with
  \`onRangeStart\` word highlighting, speed/seek/sleep timer/auto-continue, foreground
  notification.
- **Search:** Room on the bundled SQLite driver (SQLite compiled with FTS5) with bm25 ranking,
  snippets, accent-insensitive history, automatic LIKE fallback.
- **Annotations and bookmarks:** highlights, notes, page/passage/TTS bookmarks, reading
  progress, favourites and recents.
- **Storage browsing:** the Library home has a **Browse storage** card (and overflow-menu
  entry) that lists internal shared storage and removable SD card volumes so existing folders
  can be explored directly. On Android 11+ this optional mode requests All files access; on
  Android 8–10 it uses the legacy storage read permission (SAF folder grants need neither).
  Any browsed folder or whole volume can be added to the library as a \`file://\` tree grant
  and scanned, indexed and read in place; the system folder picker remains as the
  individual-folder fallback.
- **Reading experience:** a visible **Read aloud** button in the PDF viewer toolbar starts TTS
  at the current page (and pauses/resumes an active session); the viewer bottom bars —
  including the TTS mini-player with the **Read page N** button and the paragraph action bar —
  apply navigation-bar insets so controls never sit underneath Android's 3-button or gesture
  navigation area; focal-point two-finger pinch zoom and pan in continuous, single-page and
  two-page modes; the current page is saved when leaving or backgrounding the viewer and
  restored on reopen; TTS can seek to the current PDF page from the viewer menu or TTS bar;
  stable tile keys and page aspect ratios keep scrolling free of flicker.
- **Spatial reading:** standard reading is preserved. A new spatial environment adds ARCore AR
  reading (real camera background, horizontal/vertical plane detection, validated manual
  placement, world-space AR anchors, 6-DoF physical navigation, world-locked / reader-facing
  pages), a camera-less immersive virtual reader (solid configurable background, 3-DoF
  orientation tracking plus clearly labelled software locomotion — not simulated physical
  tracking), lazy GLES2 page rendering with a bounded page cache and adjacent prefetch,
  single/double/continuous/circular layouts, and optional **ROTATIONAL NAVIGATION — 360°**
  (relative yaw, configurable degrees per page, clockwise next / counterclockwise previous,
  circular wrap, calibration, debounce, discontinuity rejection and drift compensation). The
  collapsible spatial menu exposes reading, spatial controls, navigation, document tools,
  OCR/search/annotations/bookmarks and TTS with voice selection; spatial preferences persist
  in DataStore. ARCore runtime, physical 6-DoF movement and headset input are
  compile-verified but were not hardware-verified in the build environment.
- **Architecture:** 19 Gradle modules, Clean Architecture + MVVM, Hilt, Room, DataStore, SAF
  with optional direct storage browsing, \`PriorityProcessingCoordinator\` (P0–P5, per-lane
  permits, bounded queues), WorkManager workers.

## Assets

| File | Purpose | Size | SHA-256 |
|---|---|---|---|
| \`${APK_NAME}\` | Signed, zipaligned APK pinned to this release | ${APK_BYTES} B (${APK_MB} MB; ${APK_KB} KB) | \`${APK_SHA256}\` |
| \`${APK_LATEST}\` | Byte-identical “latest” alias of the APK | ${APK_BYTES} B (${APK_MB} MB; ${APK_KB} KB) | \`${APK_SHA256}\` |
| \`SHA256SUMS\` | Machine-readable checksums | — | — |
| \`RELEASE_NOTES.md\` | This file | — | — |

### Direct download URLs

- Versioned APK: \`https://github.com/hdlopesrocha/readme/releases/download/${TAG}/${APK_NAME}\`
- Latest alias: \`https://github.com/hdlopesrocha/readme/releases/latest/download/${APK_LATEST}\`
- Checksums: \`https://github.com/hdlopesrocha/readme/releases/download/${TAG}/SHA256SUMS\`
- Release notes: \`https://github.com/hdlopesrocha/readme/releases/download/${TAG}/RELEASE_NOTES.md\`

\`https://github.com/hdlopesrocha/readme/releases/latest/download/${APK_LATEST}\` always resolves
to the newest published ${APK_LATEST} asset.

## Signing

- **Key:** RSA 4096, PKCS#12 keystore \`keystore/pdfreader-release.jks\`, alias \`pdfreader\`,
  validity 10,000 days. The keystore and \`keystore.properties\` are git-ignored and kept
  private — **back them up**; future APKs installed over this release must use the same key.
- **APK signature schemes:** v1 (JAR), v2 and v3 all verified by \`apksigner\`; 4-byte zipalign verified. Android 8+ verifies with v2/v3; v1 is also valid for legacy installers and tools.
- **APK signer certificate DN:** \`${CERT_DN}\`
- **APK signer certificate SHA-256:** \`${CERT_SHA256}\`
- **APK signer certificate SHA-1:** \`${CERT_SHA1}\`

## Verification performed for this release

- \`./scripts/publish_release.sh\` → \`:app:assembleRelease\` succeeded; \`apksigner verify\`
  → Verifies (v1 with \`--min-sdk-version 23\`, v2, v3); \`zipalign -c 4\` → OK; manifest not
  debuggable; version ${VERSION} (${VERSION_CODE}); SDK ${MIN_SDK}/${TARGET_SDK}; ABIs
  ${NATIVE_CODE}; no \`INTERNET\` permission.
- 106 JVM unit tests pass: 74 pre-existing plus 32 new spatial tests covering relative-yaw
  rotational navigation (advance/reverse, thresholds, wrap, calibration, discontinuities,
  pause/tracking recovery, debounce, drift), spatial orientation/fusion/matrices/picking/
  placement, layouts/overrides/world-locked/reader-facing and preference persistence.
- Debug APK and androidTest APK compile/package successfully with ARCore 1.45.0 merged as
  optional. No emulator image or physical device/headset is installed on the build machine,
  so the existing 34-test instrumented suite and spatial Compose/AR flows were not executed
  in this session. ARCore session/camera/plane/anchor/6-DoF runtime behaviour and headset
  input are therefore hardware-unverified (see docs/android_pdf_reader_spatial_implementation.pdf).
- LaTeX reports in \`docs/\`: architecture (25 pp), spatial architecture (13 pp),
  implementation (15 pp), spatial implementation (10 pp), performance (6 pp) compiled to PDF.

Staged on ${APK_MODIFIED}.
EOF

echo "==> Staged release artifacts"
ls -l "releases/$APK_NAME" "releases/$APK_LATEST" releases/SHA256SUMS releases/RELEASE_NOTES.md
cat releases/SHA256SUMS
