# Native Android PDF Reader

Offline-first PDF reader written in Kotlin with Jetpack Compose and Material 3.
PDF rendering, text extraction, OCR, document-structure recognition, incremental
text-to-speech, search, annotations and bookmarks all run on-device; the app
declares no `INTERNET` permission.

## Published release (v1.0.6 — signed, GitHub Releases + GitHub Pages)

- **Web showcase (GitHub Pages):** <https://hdlopesrocha.github.io/readme/>
- **GitHub Release:** <https://github.com/hdlopesrocha/readme/releases/tag/v1.0.6>
- **Source repository:** <https://github.com/hdlopesrocha/readme> (`master`, tag `v1.0.6`) · published site branch: `gh-pages`
- **Always-latest APK:** <https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk>
- **Versioned APK:** <https://github.com/hdlopesrocha/readme/releases/download/v1.0.6/PDFReader-v1.0.6.apk>

Release assets (staged in `releases/`, attached to the GitHub Release, and linked from the web app):

| Asset | Purpose |
|---|---|
| `PDFReader-v1.0.6.apk` | Signed, zipaligned APK pinned to this release (57.14 MB) |
| `PDFReader-latest.apk` | Byte-identical “latest” alias; `/releases/latest/download/PDFReader-latest.apk` always resolves to the newest release |
| `SHA256SUMS` / `RELEASE_NOTES.md` | Checksums and release notes |

```bash
# install the published APK
curl -L -o PDFReader-v1.0.6.apk \
  https://github.com/hdlopesrocha/readme/releases/download/v1.0.6/PDFReader-v1.0.6.apk
adb install -r PDFReader-v1.0.6.apk
adb shell am start -n com.pdfreader.app/.MainActivity
```

Release details:

- `versionName 1.0.6`, `versionCode 7`, `minSdk 26` (Android 8.0), `targetSdk 35`, ABIs `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `debuggable=false`. Native libraries are stored compressed and extracted on install (`extractNativeLibs=true`) so all four ABIs fit comfortably in the release APK.
- Signed with APK Signature Scheme v1 (JAR) + v2 + v3 (RSA 4096), 4-byte zipalign verified.
- APK SHA-256: `8000905870d6d22449fc668b6516287eceb03bdaf9c31fb1f6c0b74916a662dd` (both `PDFReader-v1.0.6.apk` and `PDFReader-latest.apk`).
- Signer certificate SHA-256: `fe4a7fb83d297610cddc567cc14da42b466842462f31f04be9eccb37c4cc5770`.
- Signing key: `keystore/pdfreader-release.jks` (alias `pdfreader`), credentials in `keystore.properties`. Both are git-ignored — **back them up** and keep them private; use the same key for every future update. The signed release APK is committed in `releases/` so the CI release workflow never needs the signing key.
- Release process: see [`AGENTS.md`](AGENTS.md) and `scripts/publish_release.sh`.

Rebuild the Vue showcase and stage a release:

```bash
./scripts/publish_release.sh          # assembleRelease + verify + stage releases/
cd web && npm ci && npm run build     # syncs screenshots/docs/release.json, builds web/dist
```

- Pushing tag `v*` triggers `.github/workflows/release.yml`, which verifies the staged assets and creates/updates the GitHub Release with `PDFReader-v1.0.6.apk`, `PDFReader-latest.apk`, `SHA256SUMS` and `RELEASE_NOTES.md`.
- Pushing `master` triggers `.github/workflows/pages.yml`, which builds `web/` and force-pushes `web/dist` to `gh-pages`; GitHub Pages serves it at <https://hdlopesrocha.github.io/readme/>.

Screenshots captured from signed release builds on the emulator live in `docs/screenshots/web/` (library from v1.0.5, plus viewer, paragraph action bar and table of contents).

## Documentation (LaTeX, compiled to PDF under `docs/`)

| Report | Contents |
|---|---|
| `docs/android_pdf_reader_architecture.tex` | Pre-implementation architecture baseline (written before any source code). |
| `docs/android_pdf_reader_implementation.tex` | Phase-by-phase implementation, verification log, deviations, known limitations. |
| `docs/android_pdf_reader_performance.tex` | Benchmark harness and measured results on the Android 15 emulator. |

## Modules

- `app` — `MainActivity`, `AppNavigation`, `PdfReaderApplication`, Hilt bindings, WorkManager scheduler and `@HiltWorker`s.
- `core:common` — domain models, repository interfaces, service ports, `PriorityProcessingCoordinator`, text utilities, voice resolution policy.
- `core:database` — Room v2 on the bundled SQLite driver (SQLite compiled with FTS5): explicit `MIGRATION_1_2` for both driver and SupportSQLite callbacks, exported schemas, lazy `FtsIndex` (FTS5 virtual table + triggers) with transparent LIKE fallback, driver-based raw queries/transactions.
- `core:datastore` — Preferences DataStore.
- `core:filesystem` — SAF folder grants plus optional direct storage browsing (`file://` trees, mounted volumes, removable SD cards), recursive scanning, MediaStore discovery, work-copy cache, thumbnail and TTS audio caches.
- `core:pdf-engine` — `PdfEngine` abstraction, PDFium and `PdfRenderer` engines, PDFBox text/outline extraction, tile grid/maths, tiered tile cache, tile render controller.
- `core:media` — Media3 `MediaSessionService` (`PdfPlaybackService`) and playback connection.
- `core:design-system` — Material 3 theme, reader colour matrices, shared components.
- `core:testing` — fakes and in-memory repositories for tests.
- `feature:library` — folder grants, scanning, `Browse storage` screen (volumes, existing folders, add-to-library), thumbnails, filters and sorting.
- `feature:viewer`, `feature:tts`, `feature:document-structure`, `feature:ocr`, `feature:search`, `feature:annotations`, `feature:bookmarks`, `feature:settings`.
- `build-logic` — Gradle convention plugins.

## Build and test

```bash
export JAVA_HOME=~/.jdks/jdk-21.0.63.1+2     # any JDK 17+ works
export ANDROID_HOME=~/android-sdk            # SDK platform 35

./gradlew :app:assembleDebug                 # -> app/build/outputs/apk/debug/app-debug.apk (67 MB debug, all 4 ABIs)
./gradlew :app:assembleRelease               # signed release APK (needs keystore.properties)
./gradlew testDebugUnitTest test             # 74 JVM unit tests

# Instrumented tests (with an emulator/device connected)
./gradlew :app:assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm grant com.pdfreader.app android.permission.POST_NOTIFICATIONS
# Optional: enables the 4 storage-browser tests (they are skipped without it)
adb shell appops set com.pdfreader.app MANAGE_EXTERNAL_STORAGE allow
adb shell am instrument -w com.pdfreader.app.test/androidx.test.runner.AndroidJUnitRunner

# Optional: real-paper verification (RealPaperVerificationTest is skipped when absent)
adb push paper.pdf /sdcard/Android/data/com.pdfreader.app/files/real-paper.pdf
# Optional: launch the emulator with a virtual SD card to exercise a removable volume:
#   emulator -avd pdfreader_test -sdcard /path/to/sdcard.img ...
```

Room schemas are exported to `core/database/schemas` and added to the `androidTest`
assets for `MigrationTestHelper`.

## Key design points

- **PDF engine abstraction.** `PdfEngine` hides PDFium (`com.github.mhiew:pdfium-android:1.9.2`),
  Android `PdfRenderer` and PDFBox-Android text extraction. PDFium is preferred with automatic
  fallback to `PdfRenderer`. Pages are rasterised on background dispatchers into 512 px tiles at
  resolution levels 512–3072 px and presented by Compose/HWUI (no Vulkan).
- **Incremental TTS.** Paragraph/sentence-aware chunking with a lossless speech→display→PDF
  character mapping; per-section language detection (Portuguese is always `pt-PT`, never `pt-BR`;
  English is `en-US` or `en-GB`); strict voice resolution with explicit unavailability and a
  system-settings path; bounded producer/consumer pipeline feeding Media3 via
  `MediaSessionService` (default) or a direct streaming foreground service.
- **Coordinator.** All expensive work passes through `PriorityProcessingCoordinator`
  (P0–P5, per-lane permits, bounded queue, activity-based dynamic re-prioritisation).
- **Storage access.** `Browse storage` lists mounted internal storage and removable SD card
  volumes so existing folders can be explored directly: tap a folder to browse it and open
  PDFs in place, or add a folder or whole volume to the library as a `file://` tree grant that
  is scanned and indexed like a SAF grant. Direct browsing is optional: Android 11+ asks for
  `All files access` (Android 8–10 use `READ_EXTERNAL_STORAGE` with legacy external storage);
  the system folder picker remains available without broad access for individual folders. Path
  resolution is canonical and confined to the granted root, symlinks and hidden files are
  skipped, and Android/data / Android/obb remain restricted by Android.
- **Search.** Search entries are written with every persisted page. Room runs on
  `androidx.sqlite:sqlite-bundled` (SQLite compiled with FTS5) so FTS5 + bm25 is active on
  stock Android, where the platform SQLite has no FTS5 module; `FtsIndex` creates the virtual
  table and triggers lazily and falls back transparently to LIKE queries over the same
  normalised text if a SQLite build without FTS5 is ever used.

## Verification status (summary)

- Signed release APK builds (57.14 MB, ABIs arm64-v8a + armeabi-v7a + x86 + x86_64; includes native PDFium, bundled SQLite and the ML Kit model) and was installed and launched on the Android 15 emulator, where it scanned a real 11-page paper, rendered it through PDFium and produced its table of contents.
- v1.0.6 fixes the viewer TTS bottom bar so the **Read page N** button (and the paragraph action bar) sit above Android's 3-button and gesture navigation buttons via navigation-bar insets; covered by a regression assertion in `ViewerFlowUiTest` and verified on the release build on a 3-button emulator (button bottom 2253 px vs navigation inset start 2274 px).
- v1.0.5 adds **Browse storage** for existing folders on internal storage and SD cards: the Library card opens a volume browser listing mounted storage volumes and their folders, opens existing PDFs in place and can add any browsed folder or volume to the library as a `file://` tree grant for recursive scanning/indexing. Direct browsing uses optional All files access on Android 11+ (or the legacy read permission on Android 8–10); the SAF folder picker stays available as the fallback. Verified on an Android 15 emulator with a virtual removable SD card volume (`/storage/0000-0000`): existing SD-card folders were browsed, a PDF opened in the viewer and a folder added to the library and scanned.
- v1.0.4 added a visible **Read aloud** button to the PDF viewer toolbar: tapping it starts TTS at the current page and turns into pause/resume while a session is active for the document.
- v1.0.3 made TTS chunking phrase-safe: sentences stay whole up to 3,000 characters (long paragraphs split only between sentences, extreme sentences only at clause punctuation) so speech no longer breaks phrases mid-sentence; dotted acronyms and extra abbreviations stay inside their sentence.
- v1.0.2 added focal-point two-finger pinch zoom and pan, saving/restoring the current page on close/reopen, TTS seek-to-current-page, and flicker-free tile scrolling.
- v1.0.4 builds on v1.0.1 (all four ABIs; v1 + v2 + v3 signatures), which superseded v1.0.0 after its APK was reported invalid; if an older debug build of `com.pdfreader.app` is installed, uninstall it first (debug and release builds use different signing keys).
- Debug APK builds (67 MB with all four ABIs and compressed native libraries); the validation run in `docs/` used an earlier uncompressed 4-ABI debug APK of 112 MB. 74 JVM unit tests pass.
- The instrumented suite has 34 tests (all 34 passed together on the v1.0.5 emulator run with a virtual removable SD card attached; on the v1.0.6 inset-fix run with 3-button navigation 33/34 passed, with the 8 viewer flows including the new navigation-bar inset check passing and the pre-existing buffered en-GB Google TTS test failing with Google TTS engine error -4 after the emulator's Google TTS voice data was reset — TTS code unchanged):
  - database: real FTS5 search/ranking/phrases + LIKE fallback + 1→2 migration (7);
  - PDF engines: PDFium and platform renderer, PDFBox text coordinates, tile controller/cancellation,
    120-page PDF, letter-spaced heading reconstruction (7);
  - OCR with bundled ML Kit model (1);
  - Media3 `PdfPlaybackService` playback + TTS engine voice discovery (2);
  - real end-to-end `TtsController` sessions with Google TTS: buffered Media3 backend and
    streaming backend, bilingual pt-PT → en-GB/en-US switching, progress, highlights (2);
  - direct storage access: `file://` folder browsing and recursive scanning, metadata/streams/
    fingerprint, path-traversal rejection, storage-volume enumeration and existing folders
    including the removable SD card volume (2);
  - Browse-storage Compose flows: existing folder on the SD card → PDF opened in the viewer
    with `FILESYSTEM` source; existing folder added to the library and scanned (2);
  - benchmark suite (1);
  - Compose UI: four main tabs (1) and viewer flows — open, zoom/fit, thumbnails, TOC, paragraph
    highlight/note/bookmarks, in-document search, bookmarks tab resume, two-finger pinch zoom,
    page save on close + restore on reopen, toolbar Read aloud button, TTS seek-to-current-page,
    and the Read page button navigation-bar inset check (8);
  - optional real-paper check (1, runs when `real-paper.pdf` is pushed): 8 clean sections on an
    actual two-column paper.
- Manual on-device walkthrough verified SAF folder grant → scan → thumbnail/indexing workers →
  viewer rendering → table of contents on a real 11-page paper. With a virtual SD card attached
  (`-sdcard`), the storage browser flows above ran against the removable volume `/storage/0000-0000`.
- Not device-automated: pause/resume/sleep timer/auto-continue/screen-off playback, double-tap
  zoom, single-page/two-page pinch gestures, rotation, annotation drag-rectangle mode, physical
  SD card / physical-device performance (storage browsing was verified against the emulator's
  virtual removable SD card; all numbers are from the emulator). See the implementation
  report, Section "Known limitations and open items".
