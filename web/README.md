# PDF Reader — Vue showcase and download site

Vue 3 + Vite single-page site describing the PDF Reader Android app, showing real emulator
screenshots, architecture, measured performance and a download section for the signed APK
hosted on GitHub Releases.

```bash
npm ci
npm run dev     # syncs assets, starts Vite on http://localhost:5173
npm run preview # serves the production build on http://localhost:4173
npm run build   # syncs assets, builds web/dist
```

`npm run build` runs `scripts/sync-assets.mjs` first, which:

- copies `docs/screenshots/web/*.webp` to `public/media/screens/`;
- copies the three LaTeX report PDFs from `docs/` to `public/docs/`;
- validates `releases/PDFReader-v<version>.apk` and `releases/PDFReader-latest.apk` against
  `releases/SHA256SUMS` and generates `public/downloads/release.json` with the download URLs,
  sizes, hashes and signer certificate fingerprint.

The APK itself is not bundled into the static site: the download buttons point at
`https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk` (and the
versioned asset pinned to the current tag). Pushing to `master` triggers
`.github/workflows/pages.yml`, which builds this site and publishes `web/dist` to the
`gh-pages` branch, served at https://hdlopesrocha.github.io/readme/.
