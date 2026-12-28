# PDF Reader — v1.1.0 Release

**Tag:** `v1.1.0`
**Package:** `com.pdfreader.app`
**Version:** `1.1.0` (versionCode `8`)
**Min SDK:** 26 (Android 8.0) · **Target/Compile SDK:** 35 (Android 15)
**Native ABIs:** arm64-v8a armeabi-v7a x86 x86_64
**Build type:** Release, `debuggable=false`, signed with APK Signature Scheme v1 (JAR) + v2 + v3 and 4-byte zipaligned.

**Web showcase:** https://hdlopesrocha.github.io/readme/
**Source repository:** https://github.com/hdlopesrocha/readme
**Release page:** https://github.com/hdlopesrocha/readme/releases/tag/v1.1.0

## What is PDF Reader?

An offline-first native Android PDF reader written in Kotlin with Jetpack Compose and
Material 3. PDF rendering (PDFium with an Android `PdfRenderer` fallback), PDFBox text
extraction, ML Kit OCR, document-structure analysis, incremental text-to-speech through
Media3, SQLite FTS5 search, annotations and bookmarks all run on-device. The app declares
no `INTERNET` permission.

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
  `pt-PT`, never `pt-BR`; English is `en-US` or `en-GB`; no cross-language/region
  substitution), Media3 `MediaSessionService` playback (buffered) or direct streaming with
  `onRangeStart` word highlighting, speed/seek/sleep timer/auto-continue, foreground
  notification.
- **Search:** Room on the bundled SQLite driver (SQLite compiled with FTS5) with bm25 ranking,
  snippets, accent-insensitive history, automatic LIKE fallback.
- **Annotations and bookmarks:** highlights, notes, page/passage/TTS bookmarks, reading
  progress, favourites and recents.
- **Storage browsing:** the Library home has a **Browse storage** card (and overflow-menu
  entry) that lists internal shared storage and removable SD card volumes so existing folders
  can be explored directly. On Android 11+ this optional mode requests All files access; on
  Android 8–10 it uses the legacy storage read permission (SAF folder grants need neither).
  Any browsed folder or whole volume can be added to the library as a `file://` tree grant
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
  with optional direct storage browsing, `PriorityProcessingCoordinator` (P0–P5, per-lane
  permits, bounded queues), WorkManager workers.

## Assets

| File | Purpose | Size | SHA-256 |
|---|---|---|---|
| `PDFReader-v1.1.0.apk` | Signed, zipaligned APK pinned to this release | 60471444 B (57.67 MB; 59054 KB) | `fe9a058641b7bcae515b981358e4f129171f1f4319c6b124789a42117f826e41` |
| `PDFReader-latest.apk` | Byte-identical “latest” alias of the APK | 60471444 B (57.67 MB; 59054 KB) | `fe9a058641b7bcae515b981358e4f129171f1f4319c6b124789a42117f826e41` |
| `SHA256SUMS` | Machine-readable checksums | — | — |
| `RELEASE_NOTES.md` | This file | — | — |

### Direct download URLs

- Versioned APK: `https://github.com/hdlopesrocha/readme/releases/download/v1.1.0/PDFReader-v1.1.0.apk`
- Latest alias: `https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk`
- Checksums: `https://github.com/hdlopesrocha/readme/releases/download/v1.1.0/SHA256SUMS`
- Release notes: `https://github.com/hdlopesrocha/readme/releases/download/v1.1.0/RELEASE_NOTES.md`

`https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk` always resolves
to the newest published PDFReader-latest.apk asset.

## Signing

- **Key:** RSA 4096, PKCS#12 keystore `keystore/pdfreader-release.jks`, alias `pdfreader`,
  validity 10,000 days. The keystore and `keystore.properties` are git-ignored and kept
  private — **back them up**; future APKs installed over this release must use the same key.
- **APK signature schemes:** v1 (JAR), v2 and v3 all verified by `apksigner`; 4-byte zipalign verified. Android 8+ verifies with v2/v3; v1 is also valid for legacy installers and tools.
- **APK signer certificate DN:** `CN=PDF Reader, OU=Release, O=PDF Reader, L=Local, ST=Local, C=US`
- **APK signer certificate SHA-256:** `fe4a7fb83d297610cddc567cc14da42b466842462f31f04be9eccb37c4cc5770`
- **APK signer certificate SHA-1:** `d6e7e850a2da8115c2f0250ccb4b9d16f59d8995`

## Verification performed for this release

- `./scripts/publish_release.sh` → `:app:assembleRelease` succeeded; `apksigner verify`
  → Verifies (v1 with `--min-sdk-version 23`, v2, v3); `zipalign -c 4` → OK; manifest not
  debuggable; version 1.1.0 (8); SDK 26/35; ABIs
  arm64-v8a armeabi-v7a x86 x86_64; no `INTERNET` permission.
- 106 JVM unit tests pass: 74 pre-existing plus 32 new spatial tests covering relative-yaw
  rotational navigation (advance/reverse, thresholds, wrap, calibration, discontinuities,
  pause/tracking recovery, debounce, drift), spatial orientation/fusion/matrices/picking/
  placement, layouts/overrides/world-locked/reader-facing and preference persistence.
- Debug APK and androidTest APK compile/package successfully with ARCore 1.45.0 merged as
  optional. No emulator image or physical device/headset is installed on the build machine,
  so the existing 34-test instrumented suite and spatial Compose/AR flows were not executed
  in this session. ARCore session/camera/plane/anchor/6-DoF runtime behaviour and headset
  input are therefore hardware-unverified (see docs/android_pdf_reader_spatial_implementation.pdf).
- LaTeX reports in `docs/`: architecture (25 pp), spatial architecture (13 pp),
  implementation (15 pp), spatial implementation (10 pp), performance (6 pp) compiled to PDF.

Staged on 2026-12-28.
