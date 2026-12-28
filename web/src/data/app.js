export const REPO = 'hdlopesrocha/readme';
export const REPO_URL = `https://github.com/${REPO}`;
export const PAGES_URL = 'https://hdlopesrocha.github.io/readme/';
export const PORTFOLIO_URL = 'https://hdlopesrocha.github.io/';

export const features = [
  {
    icon: 'box',
    title: 'ARCore & immersive spatial reading',
    tag: 'Spatial',
    body: 'Standard reading is preserved. ARCore AR mode renders the real camera feed with plane detection, validated manual anchored placement, 6-DoF physical movement and world-locked / reader-facing pages. Camera-less virtual mode uses a solid background, 3-DoF orientation and clearly labelled software locomotion — never presented as physical tracking. Lazy GLES2 page rendering, bounded cache and a collapsible spatial menu integrate TOC, thumbnails, search, OCR, annotations, bookmarks and TTS.',
  },
  {
    icon: 'orbit',
    title: 'Rotational navigation — 360°',
    tag: 'Navigation',
    body: 'Optional relative-yaw circular navigation: clockwise rotates to the next page, counterclockwise to the previous, with configurable degrees per page, sensitivity, transition speed, haptics, calibration and recentring. Modulo wrap, debounce, discontinuity rejection on jumps/gaps/speed, pause and tracking-loss re-anchoring and stationary drift compensation prevent accidental multi-page skips. Translation never triggers page navigation and software zoom never modifies tracking.',
  },
  {
    icon: 'monitor',
    title: 'PDFium tile renderer',
    tag: 'Rendering',
    body: 'Lazy per-page PDFium sessions rasterise pages into 512 px tiles across five resolution levels (512–3072 px), with an LRU tile cache, bounded prefetch and cancellation. Android PdfRenderer is the automatic fallback.',
  },
  {
    icon: 'book',
    title: 'Single, continuous & two-page',
    tag: 'Reading',
    body: 'Zoom and fit-width / fit-page, page thumbnails, outline and synthesised table of contents, automatic / original / sepia / night appearances, go-to-page, reading progress, favourites and recents.',
  },
  {
    icon: 'layers',
    title: 'Text and document structure',
    tag: 'Analysis',
    body: 'PDFBox extraction with glyph-geometry word reconstruction (letter-spaced headings handled), body-font profile, two-column gutter detection, reading order, EN/PT heading hierarchy, footnotes, lists, tables, title classification and citation filtering.',
  },
  {
    icon: 'scan',
    title: 'On-device OCR',
    tag: 'ML Kit',
    body: 'Bundled ML Kit Latin text recognition turns scanned pages into positioned text, cached per page. OCR runs on its own permit lane and continues across process restarts through WorkManager.',
  },
  {
    icon: 'audio',
    title: 'Incremental text-to-speech',
    tag: 'Media3',
    body: 'A visible Read aloud button in the PDF viewer toolbar starts speech at the current page (and pauses/resumes active sessions). Phrase-safe paragraph and sentence chunks with a lossless speech → display → PDF character map: sentences stay whole so speech never breaks mid-phrase. Buffered playback through Media3 or direct streaming with real onRangeStart word ranges, speed control, ±10 s seek, sleep timer, auto-continue and a foreground notification.',
  },
  {
    icon: 'languages',
    title: 'Strict language voices',
    tag: 'Speech policy',
    body: 'Portuguese is always pt-PT — never pt-BR. English uses the selected en-US or en-GB variant. No cross-language or cross-region substitution, network voices excluded, missing voices reported explicitly with a system-settings path.',
  },
  {
    icon: 'search',
    title: 'SQLite FTS5 search',
    tag: 'Search',
    body: 'Room runs on the bundled SQLite driver with FTS5 compiled in: bm25 ranking, snippets, phrase and prefix queries, accent- and diacritic-insensitive history, and a transparent LIKE fallback.',
  },
  {
    icon: 'bookmark',
    title: 'Highlights, notes & bookmarks',
    tag: 'Annotations',
    body: 'Four highlight colours, paragraph notes, page, passage and TTS bookmarks, favourites and a unified annotations & bookmarks sheet — all stored locally with normalised PDF coordinates.',
  },
  {
    icon: 'folder',
    title: 'SD card & existing folders',
    tag: 'Storage',
    body: 'Browse storage lists internal storage and removable SD card volumes, explores existing folders and opens PDFs in place. Any folder or whole volume can be added to the library as a file:// tree grant for scanning and indexing. Optional All files access on Android 11+ (legacy storage read on Android 8–10); the SAF folder picker remains the fallback.',
  },
  {
    icon: 'shield',
    title: 'Offline-first by construction',
    tag: 'Privacy',
    body: 'No INTERNET permission. SAF folders and optionally browsed storage volumes are read in place through a bounded work-copy cache; thumbnails and TTS audio caches are size-limited and cleaned by a Worker. Hilt, Clean Architecture and MVVM across 19 Gradle modules.',
  },
];

export const screenshots = [
  {
    id: 'library',
    label: 'Library',
    title: 'Your PDFs, in place',
    image: 'media/screens/library.webp',
    alt: 'PDF Reader library screen showing the Browse storage card, ReaderSample folder and paper.pdf with 11 pages',
    points: [
      'Browse storage explores existing folders on internal storage or an SD card; individual folders can also be granted through the Storage Access Framework. Files stay where they are and are never copied to a server.',
      'Thumbnails, indexing and structure analysis are scheduled as WorkManager workers with Hilt.',
      'Continue reading, favourites, recents and a bounded work-copy cache for content URIs.',
    ],
  },
  {
    id: 'viewer',
    label: 'Viewer',
    title: 'PDFium pages, sharp at every zoom',
    image: 'media/screens/viewer.webp',
    alt: 'PDF Reader viewer rendering page 1 of 11 of a two-column scientific paper with the PDFIUM page indicator',
    points: [
      '512 px tiles across five resolution levels keep memory bounded while zooming and scrolling.',
      'Single page, continuous scroll and two-page book modes; fit width or fit page; automatic, original, sepia and night colours.',
      'Genuine paper rendered through PDFium on Android 15: page 1 of 11 with extracted text layer and synthesised sections.',
    ],
  },
  {
    id: 'selection',
    label: 'Actions',
    title: 'Tap a paragraph to act on it',
    image: 'media/screens/selection.webp',
    alt: 'PDF Reader viewer with a paragraph selected and an action bar offering Read from here, four highlight colours, Note and Bookmark',
    points: [
      'Tapping a text block opens Read from here, four highlight colours, Note and Bookmark.',
      '“Read from here” starts TTS at the exact block with the speech → source mapping active.',
      'Highlights store normalised PDF rectangles so they survive rotation and zoom.',
    ],
  },
  {
    id: 'toc',
    label: 'Contents',
    title: 'Structure the app found itself',
    image: 'media/screens/toc.webp',
    alt: 'Table of contents sheet listing eight clean sections of the paper, from 1 Background to References',
    points: [
      'Synthesised from body-font, layout and numbering heuristics — merged with embedded PDF outlines when available.',
      'The real 11-page paper yields exactly eight clean sections; numbered bibliography entries and the display title are not promoted.',
      'Tapping a section jumps straight to its page.',
    ],
  },
];

export const speechPipeline = [
  {
    step: '01',
    title: 'Page text & structure',
    body: 'PDFBox or OCR supplies positioned text blocks; structure analysis groups sections and languages.',
  },
  {
    step: '02',
    title: 'Chunk & map',
    body: 'Sentences are grouped into bounded chunks with a lossless character map back to display text and PDF block rectangles. Whole sentences are kept intact (up to 3,000 characters); long paragraphs split only between sentences and extreme sentences only at clause punctuation.',
  },
  {
    step: '03',
    title: 'Detect & resolve voices',
    body: 'Per-section language detection feeds a strict resolver: pt-PT, en-US or en-GB only, with explicit unavailability.',
  },
  {
    step: '04',
    title: 'Synthesise & play',
    body: 'Buffered WAV chunks through Media3 PdfPlaybackService, or direct streaming when word ranges are wanted.',
  },
  {
    step: '05',
    title: 'Highlight the source',
    body: 'Speech ranges map back to displayed text and PDF bounds — precise onRangeStart ranges in streaming mode, estimated ranges for buffered audio.',
  },
];

export const voicePolicy = [
  {
    lang: 'Portuguese',
    code: 'pt-PT',
    rule: 'Always European Portuguese. pt-BR and other variants are rejected even if no pt-PT voice is installed.',
    measured: '9 pt-PT voices on the test engine',
    tone: 'gold',
  },
  {
    lang: 'English (US)',
    code: 'en-US',
    rule: 'Used when the English variant is set to en-US; never substituted by en-GB or another language.',
    measured: '17 en-US voices on the test engine',
    tone: 'teal',
  },
  {
    lang: 'English (UK)',
    code: 'en-GB',
    rule: 'Used when the English variant is set to en-GB; never substituted by en-US or another language.',
    measured: '13 en-GB voices on the test engine',
    tone: 'blue',
  },
  {
    lang: 'Anything else',
    code: 'LANGUAGE_NOT_SUPPORTED',
    rule: 'Reported explicitly. No other language is ever spoken in place of the requested one.',
    measured: 'Strict resolver tested per language',
    tone: 'rose',
  },
];

export const metrics = [
  {
    group: 'Rendering',
    items: [
      { label: 'Time to first tile', value: '17', unit: 'ms', note: '1080 px: open + page info + first tile' },
      { label: '512 px tile', value: '0.83', unit: 'ms avg', note: '6 tiles per A4 page; 5 ms page total' },
      { label: 'Full page render', value: '6.63', unit: 'ms avg', note: '1024 px, PDFium software emulator' },
      { label: 'Open 100-page PDF', value: '14.33', unit: 'ms avg', note: 'PDFium lazy open on the emulator' },
    ],
  },
  {
    group: 'Text & structure',
    items: [
      { label: 'PDFBox text extraction', value: '156.5', unit: 'ms/page', note: 'avg, min 60 ms — dominant cost' },
      { label: 'Structure analysis', value: '5.03', unit: 'ms/page', note: '30-page document in 151 ms (run 3)' },
    ],
  },
  {
    group: 'Search & OCR',
    items: [
      { label: 'FTS5 query', value: '27.33', unit: 'ms avg', note: 'max 69 ms; bm25 + snippets' },
      { label: 'Index 400 blocks', value: '117', unit: 'ms', note: 'page writes + search entries + FTS5' },
      { label: 'ML Kit OCR', value: '1.2–5.1', unit: 's/page', note: '1600 px page, model init + variance' },
    ],
  },
  {
    group: 'Speech & memory',
    items: [
      { label: 'First audio (buffered)', value: '2.30', unit: 's', note: 'incl. engine init + first chunk synthesis' },
      { label: 'Precise word ranges', value: '52 / 55', unit: 'updates', note: 'streaming onRangeStart highlights' },
      { label: 'Java heap after bench', value: '6.4', unit: 'MB', note: 'total PSS 246 MB incl. ML Kit' },
    ],
  },
];

export const moduleGroups = [
  {
    name: 'app',
    tone: 'gold',
    modules: [
      { name: 'app', note: 'MainActivity, 4-tab navigation, Hilt bindings, 4 WorkManager workers' },
    ],
  },
  {
    name: 'core',
    tone: 'teal',
    modules: [
      { name: 'common', note: 'domain models, repository ports, voice resolver, priority coordinator' },
      { name: 'database', note: 'Room v2 on bundled SQLite + FTS5, DAOs, migrations' },
      { name: 'datastore', note: 'Preferences DataStore settings' },
      { name: 'filesystem', note: 'SAF + direct storage browsing, file provider, thumbnail & TTS audio caches' },
      { name: 'pdf-engine', note: 'PDFium, PdfRenderer, PDFBox text, tiles, LRU cache' },
      { name: 'media', note: 'Media3 MediaSessionService playback' },
      { name: 'design-system', note: 'Material 3 theme, reader colour matrices' },
      { name: 'testing', note: 'fakes and in-memory repositories' },
    ],
  },
  {
    name: 'feature',
    tone: 'blue',
    modules: [
      { name: 'library', note: 'SAF folders, Browse storage, sorting, filtering, recents, favourites' },
      { name: 'viewer', note: 'tile canvas, zoom, TOC, thumbnails, block actions' },
      { name: 'tts', note: 'chunker, language detector, controllers, services, UI' },
      { name: 'document-structure', note: 'profile, reading order, heading hierarchy' },
      { name: 'ocr', note: 'ML Kit Latin recognition + text mapping' },
      { name: 'search', note: 'full-library and in-document search UI' },
      { name: 'annotations', note: 'highlights, notes, geometry' },
      { name: 'bookmarks', note: 'page, passage and TTS bookmarks' },
      { name: 'settings', note: 'voices, appearance, spatial prefs, cache, diagnostics' },
      { name: 'spatial', note: 'ARCore session/anchors/planes, 3-DoF sensor fusion, GLES2 renderer, lazy cache, rotational 360° navigator, spatial menu' },
    ],
  },
];

export const docs = [
  {
    file: 'docs/android_pdf_reader_architecture.pdf',
    title: 'Architecture',
    pages: '25 pages',
    body: 'Pre-implementation baseline: requirements, module boundaries, data model, rendering, text/structure pipeline, TTS, search, workers and performance budgets.',
  },
  {
    file: 'docs/android_pdf_reader_spatial_architecture.pdf',
    title: 'Spatial architecture',
    pages: '13 pages',
    body: 'Pre-implementation spatial baseline: repository audit, ARCore session/world tracking, camera-less sensor fusion, GLES2 rendering, cache budgets, 6-DoF maths, rotational 360° algorithm, persistence and honest hardware-test strategy.',
  },
  {
    file: 'docs/android_pdf_reader_implementation.pdf',
    title: 'Implementation',
    pages: '15 pages',
    body: 'Phase-by-phase implementation log, verification evidence, deviations, the gap-closure pass (FTS5, letter-spaced headings, TTS end-to-end, UI flows, direct storage browsing) and known limitations.',
  },
  {
    file: 'docs/android_pdf_reader_spatial_implementation.pdf',
    title: 'Spatial implementation',
    pages: '10 pages',
    body: 'Feature-by-feature status, ARCore/immersive rendering decisions, tracking provenance, rotational navigation rules, 32 new spatial unit tests, signed build evidence and the explicit hardware-verification boundary.',
  },
  {
    file: 'docs/android_pdf_reader_performance.pdf',
    title: 'Performance',
    pages: '6 pages',
    body: 'Benchmark harness and three complete measured runs on the Android 15 emulator, including real FTS5 timings, TTS latency and memory.',
  },
];

export const verification = [
  '106 JVM unit tests, 0 failures (74 existing + 32 new spatial tests)',
  'Signed release v1.1.0: v1/v2/v3 signatures, 4-byte zipalign, debuggable=false, ARCore 1.45.0 optional',
  'Debug APK and instrumented-test APK compile with 19 Gradle modules',
  'Rotational 360°: 12 unit tests for wrap, thresholds, calibration, discontinuities, debounce and drift',
  'Spatial maths/layout/picking/placement: 17 tests; preferences persistence: 3 tests',
  'No emulator/device/headset available: ARCore, real 6-DoF, GL runtime and spatial UI are hardware-unverified',
  'Previous 2-D emulator verification (v1.0.6): 34 instrumented tests, FTS5, OCR, TTS, storage browsing',
  'Real 11-page paper: 8 clean sections, title & citations excluded',
];
