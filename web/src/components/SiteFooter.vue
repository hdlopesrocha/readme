<script setup>
import BrandMark from './BrandMark.vue';
import { REPO, REPO_URL, PAGES_URL, PORTFOLIO_URL } from '../data/app.js';

defineProps({
  release: { type: Object, required: true },
});
</script>

<template>
  <footer class="footer">
    <div class="container footer__inner">
      <div class="footer__brand">
        <BrandMark :size="34" />
        <div>
          <p class="footer__name">PDF Reader</p>
          <p class="footer__tag">Offline-first native Android PDF reader · Kotlin + Jetpack Compose</p>
        </div>
      </div>

      <nav class="footer__links" aria-label="Project links">
        <a :href="REPO_URL" target="_blank" rel="noopener">GitHub repository ↗</a>
        <a :href="release.latestReleaseUrl" target="_blank" rel="noopener">Releases ↗</a>
        <a :href="`${REPO_URL}/releases/download/${release.tag}/SHA256SUMS`" target="_blank" rel="noopener">Checksums ↗</a>
        <a :href="PAGES_URL" target="_blank" rel="noopener">{{ PAGES_URL.replace('https://', '') }} ↗</a>
        <a :href="PORTFOLIO_URL" target="_blank" rel="noopener">Portfolio ↗</a>
      </nav>
    </div>

    <div class="container footer__base">
      <span class="mono">PDFReader {{ release.tag }} · {{ release.package }} · no INTERNET permission</span>
      <span class="mono">Built from {{ REPO }}</span>
    </div>
  </footer>
</template>

<style scoped>
.footer {
  position: relative;
  border-top: 1px solid rgba(168, 186, 255, 0.1);
  padding: 42px 0 30px;
  background: rgba(5, 7, 13, 0.7);
}

.footer__inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 26px;
  flex-wrap: wrap;
}

.footer__brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.footer__name {
  font-weight: 650;
  font-size: 15px;
  letter-spacing: 0.04em;
}

.footer__tag {
  margin-top: 3px;
  color: var(--muted);
  font-size: 12.5px;
}

.footer__links {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 20px;
  font-size: 12.5px;
  color: var(--muted);
}

.footer__links a {
  transition: color 0.18s;
}

.footer__links a:hover {
  color: var(--gold);
}

.footer__base {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 26px;
  padding-top: 18px;
  border-top: 1px solid rgba(168, 186, 255, 0.08);
  color: var(--faint);
  font-size: 10px;
  letter-spacing: 0.04em;
}
</style>
