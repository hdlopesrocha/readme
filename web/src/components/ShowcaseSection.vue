<script setup>
import { computed, ref } from 'vue';
import { CheckCircle2, MousePointerClick } from 'lucide-vue-next';
import { screenshots } from '../data/app.js';
import { asset } from '../utils/asset';

const activeId = ref(screenshots[0].id);
const active = computed(() => screenshots.find((s) => s.id === activeId.value) ?? screenshots[0]);
const activeIndex = computed(() => screenshots.findIndex((s) => s.id === activeId.value));
</script>

<template>
  <section id="preview" class="section showcase">
    <div class="container">
      <div class="section-head" v-reveal>
        <span class="eyebrow eyebrow--gold">Real screens, real paper</span>
        <h2 class="section-title">Captured from the <em>signed release build.</em></h2>
        <p class="section-lead">
          Four screenshots captured on the Android 15 emulator (the Library capture is from the signed
          <span class="mono showcase__mono">PDFReader-v1.0.5.apk</span> build and shows the Browse storage
          entry point), reading an actual 11-page two-column scientific paper after scanning a Storage Access
          Framework folder.
        </p>
      </div>

      <div class="showcase__layout" v-reveal>
        <div class="showcase__stage glass">
          <div class="showcase__tabs" role="tablist" aria-label="App screens">
            <button
              v-for="(shot, index) in screenshots"
              :key="shot.id"
              type="button"
              role="tab"
              class="showcase__tab"
              :class="{ 'is-active': activeId === shot.id }"
              :aria-selected="activeId === shot.id"
              @click="activeId = shot.id"
            >
              <span class="mono">0{{ index + 1 }}</span>
              {{ shot.label }}
            </button>
          </div>

          <div class="showcase__phone-wrap">
            <div class="showcase__phone">
              <Transition name="shot" mode="out-in">
                <img
                  :key="active.id"
                  :src="asset(active.image)"
                  :alt="active.alt"
                  width="720"
                  height="1600"
                  decoding="async"
                />
              </Transition>
            </div>
            <div class="showcase__badge glass mono">
              <MousePointerClick :size="13" />
              {{ activeIndex + 1 }} / {{ screenshots.length }} · {{ active.label }}
            </div>
          </div>
        </div>

        <div class="showcase__copy">
          <span class="mono showcase__kicker">SCREENSHOT 0{{ activeIndex + 1 }} — {{ active.label.toUpperCase() }}</span>
          <h3>{{ active.title }}</h3>
          <Transition name="fade" mode="out-in">
            <ul :key="active.id" class="showcase__points">
              <li v-for="point in active.points" :key="point">
                <CheckCircle2 :size="16" />
                <span>{{ point }}</span>
              </li>
            </ul>
          </Transition>

          <div class="showcase__note glass">
            <span class="mono">ABOUT THESE CAPTURES</span>
            <p>
              All four screens are the real Android app running on the emulator. The paragraph
              action bar opens after a single tap on a text block, and the table of contents was
              produced by the app’s structure analysis from page layout — merged with embedded
              outlines when a PDF provides them.
            </p>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.showcase__mono {
  color: #e3e8f8;
  font-size: 12px;
}

.showcase__layout {
  display: grid;
  grid-template-columns: minmax(0, 0.95fr) minmax(0, 1.05fr);
  gap: 34px;
  align-items: start;
}

.showcase__stage {
  padding: 18px 18px 22px;
  background: linear-gradient(165deg, rgba(17, 24, 43, 0.82), rgba(8, 11, 22, 0.9));
}

.showcase__tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 14px;
}

.showcase__tab {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 8px 12px;
  border-radius: 10px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--muted);
  font-size: 12.5px;
  font-weight: 550;
  cursor: pointer;
  transition: all 0.18s;
}

.showcase__tab span {
  font-size: 9.5px;
  color: var(--faint);
}

.showcase__tab:hover {
  color: var(--text);
  background: rgba(255, 255, 255, 0.04);
}

.showcase__tab.is-active {
  color: var(--gold);
  background: rgba(242, 200, 121, 0.1);
  border-color: rgba(242, 200, 121, 0.32);
}

.showcase__tab.is-active span {
  color: var(--gold);
}

.showcase__phone-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  padding: 8px 0 2px;
}

.showcase__phone {
  width: min(300px, 82%);
  border-radius: 38px;
  padding: 8px;
  background: linear-gradient(160deg, #26324e, #0b1120 45%, #1b243d);
  border: 1px solid rgba(190, 205, 255, 0.2);
  box-shadow: 0 34px 80px rgba(0, 0, 0, 0.55);
}

.showcase__phone img {
  width: 100%;
  height: auto;
  aspect-ratio: 720 / 1600;
  border-radius: 30px;
  object-fit: cover;
}

.showcase__badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 11px;
  border-radius: 9px;
  border: 1px solid var(--stroke);
  background: rgba(255, 255, 255, 0.03);
  color: var(--muted);
  font-size: 10px;
  letter-spacing: 0.04em;
}

.showcase__copy {
  padding-top: 14px;
}

.showcase__kicker {
  font-size: 10.5px;
  letter-spacing: 0.12em;
  color: var(--gold);
}

.showcase__copy h3 {
  margin-top: 12px;
  font-size: clamp(26px, 3vw, 38px);
  line-height: 1.08;
  letter-spacing: -0.03em;
  font-weight: 620;
}

.showcase__points {
  display: flex;
  flex-direction: column;
  gap: 13px;
  margin-top: 22px;
}

.showcase__points li {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  color: #c8d0e4;
  font-size: 14.5px;
  line-height: 1.6;
}

.showcase__points svg {
  flex: none;
  margin-top: 3px;
  color: var(--teal);
}

.showcase__note {
  margin-top: 26px;
  padding: 16px 18px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.025);
}

.showcase__note span {
  font-size: 9.5px;
  letter-spacing: 0.12em;
  color: var(--faint);
}

.showcase__note p {
  margin-top: 7px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.62;
}

.shot-enter-active,
.shot-leave-active {
  transition: opacity 0.22s ease, transform 0.22s ease;
}

.shot-enter-from {
  opacity: 0;
  transform: translateY(8px) scale(0.985);
}

.shot-leave-to {
  opacity: 0;
  transform: translateY(-6px) scale(0.985);
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.18s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

@media (max-width: 980px) {
  .showcase__layout {
    grid-template-columns: 1fr;
  }
  .showcase__copy {
    padding-top: 0;
  }
}
</style>
