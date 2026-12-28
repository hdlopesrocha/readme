# Native Android PDF Reader

Offline-first PDF reader written in Kotlin with Jetpack Compose and Material 3, now with
**spatial reading**: the preserved standard reader, an ARCore augmented-reality reader and a
camera-less immersive virtual reader with 6-DoF navigation (AR) / 3-DoF orientation plus
labelled software locomotion (virtual), lazy GLES2 page rendering, spatial page management and
optional **ROTATIONAL NAVIGATION — 360°**. PDF rendering, text extraction, OCR,
document-structure recognition, incremental text-to-speech, search, annotations and bookmarks
all run on-device; the app declares no `INTERNET` permission.

## Published release (v1.1.0 — signed, GitHub Releases + GitHub Pages)

- **Web showcase (GitHub Pages):** <https://hdlopesrocha.github.io/readme/>
- **GitHub Release:** <https://github.com/hdlopesrocha/readme/releases/tag/v1.1.0>
- **Source repository:** <https://github.com/hdlopesrocha/readme> (`master`, tag `v1.1.0`) · published site branch: `gh-pages`
- **Always-latest APK:** <https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk>
- **Versioned APK:** <https://github.com/hdlopesrocha/readme/releases/download/v1.1.0/PDFReader-v1.1.0.apk>

Release assets (staged in `releases/`, attached to the GitHub Release, and linked from the web app):

| Asset | Purpose |
|---|---|
| `PDFReader-v1.1.0.apk` | Signed, zipaligned APK pinned to this release (57.67 MB) |
| `PDFReader-latest.apk` | Byte-identical “latest” alias; `/releases/latest/download/PDFReader-latest.apk` always resolves to the newest release |
| `SHA256SUMS` / `RELEASE_NOTES.md` | Checksums and release notes |

```bash
# install the published APK
curl -L -o PDFReader-v1.1.0.apk \
  https://github.com/hdlopesrocha/readme/releases/download/v1.1.0/PDFReader-v1.1.0.apk
adb install -r PDFReader-v1.1.0.apk
adb shell am start -n com.pdfreader.app/.MainActivity
```

Release details:

- `versionName 1.1.0`, `versionCode 8`, `minSdk 26` (Android 8.0), `targetSdk 35`, ABIs
  `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `debuggable=false`. Native libraries are stored
  compressed and extracted on install so all four ABIs fit comfortably in the release APK.
- Signed with APK Signature Scheme v1 (JAR) + v2 + v3 (RSA 4096), 4-byte zipalign verified.
- APK SHA-256: `fe9a058641b7bcae515b981358e4f129171f1f4319c6b124789a42117f826e41` (both `PDFReader-v1.1.0.apk` and `PDFReader-latest.apk`).
- Signer certificate SHA-256: `fe4a7fb83d297610cddc567cc14da42b466842462f31f04be9eccb37c4cc5770`.
- Signing key: `keystore/pdfreader-release.jks` (alias `pdfreader`), credentials in
  `keystore.properties`. Both are git-ignored — **back them up** and keep them private; use the
  same key for every future update. The signed release APK is committed in `releases/` so the
  CI release workflow never needs the signing key.
- Release process: see [`AGENTS.md`](AGENTS.md) and `scripts/publish_release.sh`.

Rebuild the Vue showcase and stage a release:

```bash
./scripts/publish_release.sh          # assembleRelease + verify + stage releases/
cd web && npm ci && npm run build     # syncs screenshots/docs/release.json, builds web/dist
```

- Pushing tag `v*` triggers `.github/workflows/release.yml`, which verifies the staged assets
  and creates/updates the GitHub Release with `PDFReader-v1.1.0.apk`, `PDFReader-latest.apk`,
  `SHA256SUMS` and `RELEASE_NOTES.md`.
- Pushing `master` triggers `.github/workflows/pages.yml`, which builds `web/` and force-pushes
  `web/dist` to `gh-pages`; GitHub Pages serves it at <https://hdlopesrocha.github.io/readme/>.

Screenshots captured from signed release builds on the emulator live in
`docs/screenshots/web/` (library and viewer/selection/TOC screenshots from earlier releases;
no emulator was available for new spatial screenshots in this session).

## Spatial reading (v1.1.0)

The standard PDF reader is preserved unchanged in behaviour. A spatial entry point in the
viewer toolbar and overflow menu opens the current document/page in either:

- **Augmented Reality (AR)** — ARCore 1.45.0 (`com.google.ar:core`, optional in the manifest):
  real camera feed as the GL background, world tracking, horizontal/vertical plane detection,
  manual validated placement with ARCore anchors, world-locked / reader-facing pages, page
  move/rotate/resize/height/distance/recentre/reset, and 6-DoF physical camera navigation
  (walking towards/around pages changes perspective naturally while pages retain physical
  dimensions). Camera permission is requested only when AR is selected; non-ARCore devices get
  an explicit fallback panel. ARCore runtime, physical anchors and 6-DoF movement are
  **compile-verified but not hardware-verified** (no ARCore device/emulator was available).
- **Virtual immersive (camera-less)** — never opens the camera or ARCore: black/deep-blue/
  dark-grey solid background, floating pages, physical 3-DoF device orientation from Android's
  rotation-vector sensor fused with the gyroscope, plus clearly labelled software locomotion
  (direction buttons, swipe, gamepad) for virtual camera movement. It reports orientation-only
  tracking honestly and never claims simulated position is physical tracking.
- **Navigation and layouts** — single page, double page, continuous shelf and circular ring;
  per-page position/rotation/size/height/distance; World-Locked or Reader-Facing.
- **ROTATIONAL NAVIGATION — 360°** — relative-yaw (no magnetic north) circular navigation:
  clockwise rotates to the next page, counterclockwise previous, configurable degrees per page
  (10–180°), sensitivity, transition duration, speed, haptics, calibration and recentring.
  Page indices wrap modulo the page count. Debounce, single-sample jump/gap/speed
  discontinuity rejection, pause/tracking-loss re-anchoring and stationary drift compensation
  prevent accidental multi-page skips. Calibration/recentring never change the current page;
  translation never triggers page navigation; zoom never modifies tracking.
- **Spatial menu and PDF tools** — collapsible/repositionable menu covering Reading, Spatial
  controls, Navigation, Document tools, Audio and Environment; integrates existing PDF
  rendering, TOC, thumbnails, go-to-page, FTS5 search with spatial highlights, OCR
  (`DocumentTextProvider`), block selection with highlights/notes/bookmarks/copy, and TTS with
  play/pause/stop, speed, strict pt-PT/en-US/en-GB voice selection, spatial sentence
  highlighting and optional follow-playback page navigation. Audio continues independently of
  spatial movement.
- **Persistence** — spatial/navigation/tracking/layout/rotation/menu/background settings are
  stored in the existing Preferences DataStore; reading progress, annotations, bookmarks,
  search and TTS use the existing Room repositories, so reading progress is independent of
  presentation mode.
- **Rendering/memory** — lazy full-page rasterisation through the existing `PdfEngine` and
  `PriorityProcessingCoordinator`, current page 1024 px / neighbours 512 px, adjacent-page
  prefetch, byte-bounded LRU (12–32 MB), GL texture reuse/eviction, memory-trim clearing.

Hardware limitations and the full feature-by-feature status table are in
`docs/android_pdf_reader_spatial_architecture.pdf` and
`docs/android_pdf_reader_spatial_implementation.pdf`. In particular, headsets/controllers use
the Android gamepad/orientation fallback (no vendor headset SDK/hand tracking), AR placement
validates detected planes only (not arbitrary physical collision meshes), and AR/headset/GL
runtime behaviour has not been verified on this machine because no emulator image, ARCore
device or headset was available.

## Documentation (LaTeX, compiled to PDF under `docs/`)

| Report | Contents |
|---|---|
| `docs/android_pdf_reader_architecture.tex` | Pre-implementation baseline for the original 2-D reader. |
| `docs/android_pdf_reader_spatial_architecture.tex` | Pre-implementation spatial architecture: ARCore, immersive rendering, tracking capabilities, 6-DoF maths, rotational navigation, performance, phases and testing strategy. |
| `docs/android_pdf_reader_implementation.tex` | Phase-by-phase implementation of the original reader, verification log, deviations, known limitations. |
| `docs/android_pdf_reader_spatial_implementation.tex` | Spatial implementation report: architecture decisions, ARCore/immersive rendering, maths, test results, honest hardware verification boundary and limitations. |
| `docs/android_pdf_reader_performance.tex` | Benchmark harness and measured results on the Android 15 emulator (original reader; no spatial device performance claims). |

## Modules

- `app` — `MainActivity`, `AppNavigation`, `PdfReaderApplication`, Hilt bindings, WorkManager
  scheduler and `@HiltWorker`s.
- `core:common` — domain models (including spatial models/preferences), repository interfaces,
  service ports, `PriorityProcessingCoordinator`, text utilities, voice resolution policy.
- `core:database` — Room v2 on the bundled SQLite driver (FTS5), DAOs, migrations.
- `core:datastore` — Preferences DataStore (including all spatial preferences).
- `core:filesystem` — SAF folder grants plus optional direct storage browsing, recursive
  scanning, MediaStore discovery, work-copy cache, thumbnail and TTS audio caches.
- `core:pdf-engine` — `PdfEngine` abstraction, PDFium and `PdfRenderer` engines, PDFBox
  text/outline extraction, tile grid/maths, tiered tile cache, tile render controller.
- `core:media` — Media3 `MediaSessionService` playback.
- `core:design-system` — Material 3 theme, reader colour matrices, shared components.
- `core:testing` — fakes and in-memory repositories for tests.
- `feature:library` — folder grants, scanning, `Browse storage`, thumbnails, filters and sorting.
- `feature:viewer` — standard PDF viewer and spatial entry points.
- `feature:spatial` — ARCore session/world tracking, camera-less orientation tracker and sensor
  fusion, spatial maths, rotational 360° navigator, layouts/picking/placement validation,
  GLES2 renderer, lazy page cache, spatial ViewModel, Compose spatial menu/sheets and settings
  integration hooks.
- `feature:tts`, `feature:document-structure`, `feature:ocr`, `feature:search`,
  `feature:annotations`, `feature:bookmarks`, `feature:settings`.
- `build-logic` — Gradle convention plugins.
- 19 Gradle modules in total (plus the `build-logic` included build).

## Build and test

```bash
export JAVA_HOME=~/.jdks/jdk-21.0.13.1+2     # any JDK 17+ works
export ANDROID_HOME=~/android-sdk            # SDK platform 35

./gradlew :app:assembleDebug                 # debug APK (all 4 ABIs)
./gradlew :app:assembleDebugAndroidTest      # instrumented test APK (compiles)
./gradlew test                               # 106 JVM unit tests (74 existing + 32 spatial)
./scripts/publish_release.sh                 # signed release APK + verification (needs keystore.properties)

# Instrumented tests (with an emulator/device connected; not available in the v1.1.0 session)
./gradlew :app:assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm grant com.pdfreader.app android.permission.POST_NOTIFICATIONS
# Optional: enables the 4 storage-browser tests (they are skipped without it)
adb shell appops set com.pdfreader.app MANAGE_EXTERNAL_STORAGE allow
adb shell am instrument -w com.pdfreader.app.test/androidx.test.runner.AndroidJUnitRunner
# Optional: real-paper verification (RealPaperVerificationTest is skipped when absent)
adb push paper.pdf /sdcard/Android/data/com.pdfreader.app/files/real-paper.pdf
```

Room schemas are exported to `core/database/schemas` and added to the `androidTest` assets for
`MigrationTestHelper`.

## Key design points

- **PDF engine abstraction.** `PdfEngine` hides PDFium (`com.github.mhiew:pdfium-android:1.9.2`),
  Android `PdfRenderer` and PDFBox-Android text extraction. PDFium is preferred with automatic
  fallback. Pages are rasterised on background dispatchers into 512 px tiles at resolution
  levels 512–3072 px for the standard viewer and into bounded full-page textures for spatial
  rendering; no Vulkan.
- **Spatial rendering.** GLES2 textured quads with page textures uploaded from a bounded
  lazy page cache; AR background via ARCore external OES texture; overlays for annotations,
  search matches, selected block and TTS highlight; virtual background is a solid clear colour.
- **Tracking.** ARCore camera pose (6-DoF) only in AR; Android rotation vector + gyroscope
  fusion (3-DoF) in virtual mode with explicitly labelled software locomotion; no camera in
  virtual mode.
- **Rotational navigation.** Pure-Kotlin relative-yaw state machine with modulo wrap,
  thresholds, debounce, discontinuity rejection, pause/tracking re-anchoring and drift
  compensation; 12 dedicated JVM tests.
- **Incremental TTS** and **strict language voices** are unchanged and reused by the spatial
  menu/TTS bar (pt-PT, en-US, en-GB only).
- **Search.** Room on bundled SQLite (FTS5 compiled in) with bm25 ranking, snippets, history
  and transparent LIKE fallback.
- **Storage access.** SAF folder picker plus optional Browse storage / direct volumes;
  offline-first with no `INTERNET` permission.

## Verification status (summary)

- **JVM unit tests:** 106 unique tests pass, 0 failures (74 pre-existing + 32 new spatial
  tests: `RotationalNavigatorTest` 12, `SpatialMathTest` 9, `SpatialSceneTest` 8,
  `SpatialPersistenceTest` 3).
- **Builds:** debug APK and instrumented-test APK compile/package successfully with ARCore
  1.45.0 merged as optional; signed release APK v1.1.0 (60,471,444 bytes, 57.67 MB) built and
  verified with `apksigner` (v1/v2/v3), 4-byte zipalign, `debuggable=false`, correct version
  and SDK, both versioned and latest alias byte-identical with matching SHA-256.
- **NOT hardware-verified in this session:** no emulator image, physical device or headset was
  available. ARCore session startup, camera background, plane detection, anchors, real
  physical 6-DoF movement, GL rendering on device, touch/gamepad/headset interaction and the
  spatial Compose UI were not executed at runtime; the existing 34-test instrumented suite was
  not re-run (it was last run on the v1.0.6 emulator session). These limitations are documented
  honestly in `docs/android_pdf_reader_spatial_implementation.pdf`.
- **Previous 2-D reader verification (v1.0.6, historical):** 74 JVM tests passed; the
  instrumented suite had 34 tests (33/34 on the final v1.0.6 emulator session; TTS voice data
  reset caused one pre-existing buffered en-GB TTS failure) covering database/FTS5, PDF
  engines, OCR, Media3/TTS, storage browsing and viewer flows, verified on an Android 15
  emulator with a virtual SD card. Details are retained in
  `docs/android_pdf_reader_implementation.tex` and
  `docs/android_pdf_reader_performance.tex`.
