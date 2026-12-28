<script setup>
import { ArrowUpRight, FileText } from 'lucide-vue-next';
import { docs, REPO_URL } from '../data/app.js';
import { asset } from '../utils/asset';
</script>

<template>
  <section id="docs" class="section docs">
    <div class="container">
      <div class="section-head" v-reveal>
        <span class="eyebrow eyebrow--gold">Documentation</span>
        <h2 class="section-title">Five LaTeX reports, <em>compiled to PDF.</em></h2>
        <p class="section-lead">
          Written alongside the implementation: pre-code architecture baselines for the 2-D reader and spatial extension, phase-by-phase implementation and verification reports with honest hardware boundaries and known limitations, and the measured performance report.
        </p>
      </div>

      <div class="docs__grid">
        <article v-for="(doc, index) in docs" :key="doc.file" class="doc glass" v-reveal="{ delay: index * 70 }">
          <div class="doc__top">
            <span class="doc__icon"><FileText :size="19" /></span>
            <span class="tag">{{ doc.pages }}</span>
          </div>
          <h3>{{ doc.title }}</h3>
          <p>{{ doc.body }}</p>
          <div class="doc__actions">
            <a class="btn btn-soft btn-sm" :href="asset(doc.file)" target="_blank" rel="noopener">
              Open PDF <ArrowUpRight :size="14" />
            </a>
            <a
              class="text-link mono"
              :href="`${REPO_URL}/blob/master/docs/${doc.file.split('/').pop().replace('.pdf', '.tex')}`"
              target="_blank"
              rel="noopener"
            >
              LaTeX source <ArrowUpRight :size="12" />
            </a>
          </div>
        </article>
      </div>

      <p class="docs__note" v-reveal>
        Also in the repository:
        <a :href="`${REPO_URL}/blob/master/README.md`" target="_blank" rel="noopener">README.md</a> ·
        <a :href="`${REPO_URL}/blob/master/AGENTS.md`" target="_blank" rel="noopener">AGENTS.md</a>
        (APK release standard) ·
        <a :href="`${REPO_URL}/releases/latest/download/RELEASE_NOTES.md`" target="_blank" rel="noopener">release notes</a>.
      </p>
    </div>
  </section>
</template>

<style scoped>
.docs__grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.doc {
  padding: 22px;
  display: flex;
  flex-direction: column;
  gap: 11px;
  transition: transform 0.2s var(--ease-out), border-color 0.2s, box-shadow 0.25s;
}

.doc:hover {
  transform: translateY(-4px);
  border-color: rgba(242, 200, 121, 0.32);
  box-shadow: 0 22px 50px rgba(0, 0, 0, 0.4);
}

.doc__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.doc__icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  border: 1px solid rgba(242, 200, 121, 0.22);
  background: rgba(242, 200, 121, 0.1);
  color: var(--gold);
}

.doc h3 {
  font-size: 21px;
  font-weight: 620;
  letter-spacing: -0.02em;
}

.doc p {
  color: var(--muted);
  font-size: 13px;
  line-height: 1.64;
  flex: 1;
}

.doc__actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 16px;
  padding-top: 4px;
}

.docs__note {
  margin-top: 22px;
  text-align: center;
  color: var(--faint);
  font-size: 12px;
}

.docs__note a {
  color: var(--muted);
  font-family: var(--font-mono);
  font-size: 11px;
}

.docs__note a:hover {
  color: var(--gold);
  text-decoration: underline;
}

@media (max-width: 900px) {
  .docs__grid {
    grid-template-columns: 1fr;
  }
}
</style>
