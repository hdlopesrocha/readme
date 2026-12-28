<script setup>
import {
  AudioLines,
  Box,
  BookOpen,
  Bookmark,
  FolderOpen,
  Languages,
  Layers,
  Monitor,
  Orbit,
  ScanText,
  Search,
  ShieldCheck,
} from 'lucide-vue-next';
import { features } from '../data/app.js';

const icons = {
  monitor: Monitor,
  book: BookOpen,
  layers: Layers,
  scan: ScanText,
  audio: AudioLines,
  languages: Languages,
  search: Search,
  bookmark: Bookmark,
  folder: FolderOpen,
  shield: ShieldCheck,
  box: Box,
  orbit: Orbit,
};
</script>

<template>
  <section id="features" class="section">
    <div class="container">
      <div class="section-head" v-reveal>
        <span class="eyebrow">What it does</span>
        <h2 class="section-title">A complete reader, <em>not a viewer wrapper.</em></h2>
        <p class="section-lead">
          Every expensive step — rendering, text extraction, OCR, structure analysis, speech
          synthesis and search indexing — is built in, bounded and scheduled through one
          priority coordinator. Nothing leaves the device.
        </p>
      </div>

      <div class="features">
        <article
          v-for="(feature, index) in features"
          :key="feature.title"
          class="feature glass"
          v-reveal="{ delay: (index % 3) * 70 }"
        >
          <div class="feature__top">
            <span class="feature__icon" :class="`feature__icon--${index % 4}`">
              <component :is="icons[feature.icon]" :size="20" />
            </span>
            <span class="tag">{{ feature.tag }}</span>
          </div>
          <h3>{{ feature.title }}</h3>
          <p>{{ feature.body }}</p>
        </article>
      </div>
    </div>
  </section>
</template>

<style scoped>
.features {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.feature {
  padding: 22px 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 11px;
  transition: transform 0.2s var(--ease-out), border-color 0.2s, box-shadow 0.25s, background 0.25s;
}

.feature:hover {
  transform: translateY(-4px);
  border-color: rgba(242, 200, 121, 0.35);
  background: rgba(17, 23, 41, 0.82);
  box-shadow: 0 22px 54px rgba(0, 0, 0, 0.42);
}

.feature__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 4px;
}

.feature__icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  border: 1px solid var(--stroke);
}

.feature__icon--0 {
  background: rgba(242, 200, 121, 0.12);
  color: var(--gold);
}

.feature__icon--1 {
  background: rgba(91, 214, 200, 0.12);
  color: var(--teal);
}

.feature__icon--2 {
  background: rgba(143, 168, 255, 0.13);
  color: var(--blue);
}

.feature__icon--3 {
  background: rgba(185, 162, 255, 0.13);
  color: var(--violet);
}

.feature h3 {
  font-size: 18px;
  font-weight: 620;
  letter-spacing: -0.02em;
}

.feature p {
  color: var(--muted);
  font-size: 13.5px;
  line-height: 1.64;
}

@media (max-width: 1020px) {
  .features {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 680px) {
  .features {
    grid-template-columns: 1fr;
  }
}
</style>
