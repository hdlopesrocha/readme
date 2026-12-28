<script setup>
import { Cpu, Layers3, Workflow } from 'lucide-vue-next';
import { moduleGroups } from '../data/app.js';

const priorities = [
  { level: 'P0', label: 'Visible page tile rendering', tone: 'gold' },
  { level: 'P1', label: 'Current page text extraction · current TTS chunk', tone: 'gold' },
  { level: 'P2', label: 'Upcoming TTS chunks · OCR needed by playback', tone: 'teal' },
  { level: 'P3', label: 'Adjacent page prefetch rendering', tone: 'teal' },
  { level: 'P4', label: 'Indexing of other documents · remaining OCR pages', tone: 'blue' },
  { level: 'P5', label: 'Thumbnail generation', tone: 'blue' },
];

const lanes = [
  { name: 'RENDER', slots: 2 },
  { name: 'TEXT', slots: 2 },
  { name: 'OCR', slots: 1 },
  { name: 'TTS', slots: 1 },
  { name: 'INDEX', slots: 1 },
  { name: 'IO', slots: 4 },
];

const workers = [
  {
    name: 'ThumbnailWorker',
    tag: 'P5',
    body: 'Generates missing page-1 thumbnails, at most 40 per run, only when the battery is not low.',
  },
  {
    name: 'DocumentIndexingWorker',
    tag: 'P4',
    body: 'Extracts text, builds structure and writes search entries for recently opened documents; flags pages without a text layer and hands them to OCR.',
  },
  {
    name: 'OcrWorker',
    tag: 'P2 / P4',
    body: 'Runs ML Kit OCR for pages needed by playback first, then remaining pages. Bounded per run; re-enqueues itself while pages remain and resumes after process restarts.',
  },
  {
    name: 'CacheCleanupWorker',
    tag: '12 h',
    body: 'Periodic cleanup of stale TTS sessions, bounded thumbnail and work-copy caches.',
  },
];

const stack = [
  'Kotlin 2.1.0',
  'Jetpack Compose · BOM 2025.02',
  'Material 3',
  'Hilt 2.56.2',
  'Room 2.7.1',
  'Bundled SQLite 2.5.2 · FTS5',
  'Media3 1.5.1',
  'WorkManager 2.10',
  'PDFium-Android 1.9.2',
  'PDFBox-Android 2.0.27.0',
  'ML Kit 16.0.1',
  'minSdk 26 · targetSdk 35',
];
</script>

<template>
  <section id="architecture" class="section arch">
    <div class="container">
      <div class="section-head" v-reveal>
        <span class="eyebrow">Under the hood</span>
        <h2 class="section-title">Clean architecture in <em>19 Gradle modules.</em></h2>
        <p class="section-lead">
          One app module, eight core modules and ten feature modules (including the spatial reader) wired with Hilt, following Clean Architecture and MVVM. Every expensive operation submits to a single bounded
          priority coordinator, and persistent work survives process death through WorkManager.
        </p>
      </div>

      <div class="arch__grid">
        <div class="arch__card glass" v-reveal>
          <div class="arch__card-head">
            <span class="mono"><Cpu :size="14" /> PriorityProcessingCoordinator</span>
            <span class="tag">P0–P5 · 6 lanes</span>
          </div>
          <p class="arch__intro">
            Per-lane concurrency permits, a bounded global wait queue, FIFO tie-break and dynamic
            re-prioritisation driven by user activity (idle, viewing page, TTS playback,
            searching). Overflow is rejected explicitly rather than growing without bound.
          </p>
          <ul class="prio">
            <li v-for="p in priorities" :key="p.level" class="prio__row">
              <span class="prio__level mono" :class="`prio__level--${p.tone}`">{{ p.level }}</span>
              <span>{{ p.label }}</span>
            </li>
          </ul>
          <div class="lanes">
            <span v-for="lane in lanes" :key="lane.name" class="tag lanes__tag">
              {{ lane.name }} <b class="mono">×{{ lane.slots }}</b>
            </span>
          </div>
        </div>

        <div class="arch__card glass" v-reveal="{ delay: 80 }">
          <div class="arch__card-head">
            <span class="mono"><Workflow :size="14" /> Persistent background work</span>
            <span class="tag">WorkManager + Hilt</span>
          </div>
          <ul class="workers">
            <li v-for="w in workers" :key="w.name">
              <div class="workers__top">
                <b class="mono">{{ w.name }}</b>
                <span class="tag">{{ w.tag }}</span>
              </div>
              <p>{{ w.body }}</p>
            </li>
          </ul>
        </div>
      </div>

      <div class="modules" v-reveal>
        <div class="modules__head">
          <span class="mono"><Layers3 :size="14" /> MODULE MAP</span>
          <span class="mono">19 Gradle modules · 98 Kotlin source files in main</span>
        </div>
        <div class="modules__grid">
          <div v-for="group in moduleGroups" :key="group.name" class="modules__group" :class="`modules__group--${group.tone}`">
            <h3 class="mono">{{ group.name }}</h3>
            <ul>
              <li v-for="m in group.modules" :key="m.name">
                <b class="mono">{{ m.name }}</b>
                <span>{{ m.note }}</span>
              </li>
            </ul>
          </div>
        </div>
        <div class="stack">
          <span v-for="tech in stack" :key="tech" class="tag">{{ tech }}</span>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.arch__grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 18px;
  align-items: stretch;
}

.arch__card {
  padding: 22px;
  display: flex;
  flex-direction: column;
}

.arch__card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding-bottom: 14px;
  border-bottom: 1px solid rgba(168, 186, 255, 0.1);
}

.arch__card-head > span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 10.5px;
  font-weight: 600;
  letter-spacing: 0.03em;
  color: var(--gold);
}

.arch__intro {
  margin-top: 14px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.62;
}

.prio {
  display: flex;
  flex-direction: column;
  margin-top: 14px;
}

.prio__row {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 8px 0;
  font-size: 12.5px;
  color: #c8d0e4;
}

.prio__row + .prio__row {
  border-top: 1px solid rgba(168, 186, 255, 0.06);
}

.prio__level {
  flex: none;
  width: 30px;
  text-align: center;
  padding: 3px 0;
  border-radius: 7px;
  font-size: 10px;
  font-weight: 600;
}

.prio__level--gold {
  background: rgba(242, 200, 121, 0.13);
  color: var(--gold);
}

.prio__level--teal {
  background: rgba(91, 214, 200, 0.11);
  color: var(--teal);
}

.prio__level--blue {
  background: rgba(143, 168, 255, 0.12);
  color: var(--blue);
}

.lanes {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: auto;
  padding-top: 16px;
}

.lanes__tag b {
  color: var(--gold);
  font-weight: 600;
}

.workers {
  display: flex;
  flex-direction: column;
  padding-top: 4px;
}

.workers li {
  padding: 11px 0;
}

.workers li + li {
  border-top: 1px solid rgba(168, 186, 255, 0.07);
}

.workers__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.workers__top b {
  font-size: 12px;
  font-weight: 600;
  color: #e8edf9;
}

.workers p {
  margin-top: 4px;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.55;
}

/* Module map */
.modules {
  margin-top: 18px;
  padding: 22px;
  border-radius: var(--radius);
  border: 1px solid var(--stroke);
  background: rgba(11, 15, 28, 0.62);
}

.modules__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  color: var(--faint);
  font-size: 10px;
  letter-spacing: 0.08em;
  margin-bottom: 16px;
}

.modules__head span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--teal);
}

.modules__grid {
  display: grid;
  grid-template-columns: minmax(0, 0.72fr) minmax(0, 1.28fr) minmax(0, 1.2fr);
  gap: 14px;
}

.modules__group {
  border-radius: 16px;
  border: 1px solid rgba(168, 186, 255, 0.1);
  background: rgba(255, 255, 255, 0.022);
  padding: 15px 16px;
}

.modules__group h3 {
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  margin-bottom: 10px;
}

.modules__group--gold h3 { color: var(--gold); }
.modules__group--teal h3 { color: var(--teal); }
.modules__group--blue h3 { color: var(--blue); }

.modules__group li {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 7px 0;
}

.modules__group li + li {
  border-top: 1px solid rgba(168, 186, 255, 0.06);
}

.modules__group li b {
  font-size: 11.5px;
  font-weight: 600;
  color: #e6ebf8;
}

.modules__group li span {
  color: var(--muted);
  font-size: 11.5px;
  line-height: 1.45;
}

.stack {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px solid rgba(168, 186, 255, 0.09);
}

@media (max-width: 1020px) {
  .arch__grid {
    grid-template-columns: 1fr;
  }
  .modules__grid {
    grid-template-columns: 1fr;
  }
}
</style>
