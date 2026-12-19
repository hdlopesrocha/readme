# PDF Reader — v1.0.6 Release

**Tag:** `v1.0.6`
**Package:** `com.pdfreader.app`
**Version:** `1.0.6` (versionCode `7`)
**Min SDK:** 26 (Android 8.0) · **Target/Compile SDK:** 35 (Android 15)
**Native ABIs:** arm64-v8a armeabi-v7a x86 x86_64
**Build type:** Release, `debuggable=false`, signed with APK Signature Scheme v1 (JAR) + v2 + v3 and 4-byte zipaligned.

**Web showcase:** https://hdlopesrocha.github.io/readme/
**Source repository:** https://github.com/hdlopesrocha/readme
**Release page:** https://github.com/hdlopesrocha/readme/releases/tag/v1.0.6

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
- **Architecture:** 18 Gradle modules, Clean Architecture + MVVM, Hilt, Room, DataStore, SAF
  with optional direct storage browsing, `PriorityProcessingCoordinator` (P0–P5, per-lane
  permits, bounded queues), WorkManager workers.

## Assets

| File | Purpose | Size | SHA-256 |
|---|---|---|---|
| `PDFReader-v1.0.6.apk` | Signed, zipaligned APK pinned to this release | 59912286 B (57.14 MB; 58508 KB) | `8000905870d6d22449fc668b6516287eceb03bdaf9c31fb1f6c0b74916a662dd` |
| `PDFReader-latest.apk` | Byte-identical “latest” alias of the APK | 59912286 B (57.14 MB; 58508 KB) | `8000905870d6d22449fc668b6516287eceb03bdaf9c31fb1f6c0b74916a662dd` |
| `SHA256SUMS` | Machine-readable checksums | — | — |
| `RELEASE_NOTES.md` | This file | — | — |

### Direct download URLs

- Versioned APK: `https://github.com/hdlopesrocha/readme/releases/download/v1.0.6/PDFReader-v1.0.6.apk`
- Latest alias: `https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk`
- Checksums: `https://github.com/hdlopesrocha/readme/releases/download/v1.0.6/SHA256SUMS`
- Release notes: `https://github.com/hdlopesrocha/readme/releases/download/v1.0.6/RELEASE_NOTES.md`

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
  debuggable; version 1.0.6 (7); SDK 26/35; ABIs
  arm64-v8a armeabi-v7a x86 x86_64; no `INTERNET` permission.
- 74 JVM unit tests pass (including six zoom/pan math tests and phrase-safe TTS chunking
  tests). The instrumented suite has 34 tests covering database/FTS5, PDF engines, letter-spaced
  headings, OCR, Media3 playback, end-to-end TTS buffered and streaming, file:// storage
  access including the removable SD card volume, Browse-storage UI flows opening an existing
  folder on the SD card and adding it to the library, benchmarks, Compose UI smoke and viewer
  flows — including the toolbar Read aloud button, the navigation-bar inset regression check
  for the Read page button (verified on Android 15 with 3-button navigation), two-finger
  pinch zoom, page save/restore and TTS seek-to-page — plus optional real-paper verification.
  In the final v1.0.6 emulator session 33/34 instrumented tests passed: the streaming TTS
  test, the viewer inset regression check and all other tests passed, while the pre-existing
  buffered en-GB Google TTS test failed with Google TTS engine error -4 after the emulator's
  TTS voice data was reset during testing (TTS code is unchanged from v1.0.5, where all 34
  passed together).
- LaTeX reports in `docs/`: architecture (25 pp), implementation (15 pp),
  performance (6 pp) compiled to PDF.

Staged on 2026-12-19.
