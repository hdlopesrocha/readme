# AGENTS.md — readme (PDF Reader)

PDF Reader — offline-first native Android PDF reader (Kotlin, Jetpack Compose, Material 3,
Clean Architecture/MVVM, 18 Gradle modules) with a Vue 3 showcase and download site in `web/`.

## Android APK release standard (mandatory)

All hdlopesrocha projects with Android APKs share one GitHub Releases asset naming convention:

| Asset | Pattern | Purpose |
| --- | --- | --- |
| Versioned APK | `<App>-v<X.Y.Z>.apk` | Immutable APK for release tag `vX.Y.Z` |
| Latest alias | `<App>-latest.apk` | Byte-identical copy of the versioned APK, refreshed on every stable release |

Rules:

- Every stable GitHub Release MUST attach both the versioned APK and the latest alias (plus
  `SHA256SUMS` and `RELEASE_NOTES.md`).
- Public download links MUST target the latest alias via
  `https://github.com/hdlopesrocha/<repo>/releases/latest/download/<App>-latest.apk` so they
  always resolve to the newest stable release.
- Never publish debug or unsigned APKs; never move, delete or reuse a published tag — bump the
  version instead.
- Keep the Vue showcase, release workflow, release notes and portfolio links aligned with these
  asset names.
- For this repository `<App>` is `PDFReader`:
  - `PDFReader-vX.Y.Z.apk`
  - `PDFReader-latest.apk`
  - latest URL: `https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk`

## Release procedure

```bash
# 1. Bump versionCode / versionName in app/build.gradle.kts and update the static
#    highlights/verification text in scripts/publish_release.sh if needed.
# 2. Build, verify and stage the signed release APK (+ SHA256SUMS + RELEASE_NOTES.md):
./scripts/publish_release.sh
# 3. Commit the staged artifacts, then create and push the annotated tag:
git add releases AGENTS.md README.md
git commit -m "release: vX.Y.Z"
git tag -a vX.Y.Z -m "PDF Reader vX.Y.Z"
git push origin master --tags
```

`scripts/publish_release.sh` builds `:app:assembleRelease` with the signing key from
`keystore.properties` (git-ignored, together with `keystore/`), verifies the signature with
`apksigner` (v2), checks 4-byte zipalign, checks `debuggable=false` and version, and stages:

- `releases/PDFReader-vX.Y.Z.apk`
- `releases/PDFReader-latest.apk` (byte-identical)
- `releases/SHA256SUMS`
- `releases/RELEASE_NOTES.md`

`.github/workflows/release.yml` verifies those staged assets and publishes them to the GitHub
Release when a `v*` tag is pushed (or on `workflow_dispatch`).

`web/scripts/sync-assets.mjs` validates the checksums, copies the emulator screenshots and the
three LaTeX report PDFs, and generates `web/public/downloads/release.json` for the Vue site.
`.github/workflows/pages.yml` builds `web/` and force-pushes `web/dist` to `gh-pages`;
GitHub Pages serves it at `https://hdlopesrocha.github.io/readme/`.

## Verification

- `./gradlew :app:assembleRelease` (signing key in `keystore/pdfreader-release.jks`)
- `apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk`
- `zipalign -c 4 app/build/outputs/apk/release/app-release.apk`
- Confirm `releases/PDFReader-vX.Y.Z.apk` and `releases/PDFReader-latest.apk` are byte-identical
  and match `releases/SHA256SUMS`.
- `cd web && npm ci && npm run build`
- `curl -sIL https://github.com/hdlopesrocha/readme/releases/latest/download/PDFReader-latest.apk | grep -i '^HTTP/'`
