<script setup>
import { Activity, CheckCircle2, Gauge } from 'lucide-vue-next';
import { metrics, verification } from '../data/app.js';
</script>

<template>
  <section id="performance" class="section">
    <div class="container">
      <div class="section-head" v-reveal>
        <span class="eyebrow eyebrow--gold">Measured, not estimated</span>
        <h2 class="section-title">Performance on the <em>Android 15 emulator.</em></h2>
        <p class="section-lead">
          Every number below was measured by the in-app benchmark suite on the final build
          (run 3: bundled SQLite with FTS5 active), on an x86_64 software-rendered emulator
          (API 35). No physical device was available — treat these as emulator baselines and
          re-measure on real hardware.
        </p>
      </div>

      <div class="metrics__grid">
        <div
          v-for="(group, index) in metrics"
          :key="group.group"
          class="metric-group glass"
          v-reveal="{ delay: (index % 2) * 80 }"
        >
          <div class="metric-group__head">
            <span class="mono"><Gauge :size="13" /> {{ group.group.toUpperCase() }}</span>
          </div>
          <div class="metric-group__items">
            <div v-for="item in group.items" :key="item.label" class="metric">
              <span class="metric__label">{{ item.label }}</span>
              <div class="metric__value">
                {{ item.value }}<span>{{ item.unit }}</span>
              </div>
              <span class="metric__note">{{ item.note }}</span>
            </div>
          </div>
        </div>
      </div>

      <div class="verify glass" v-reveal>
        <div class="verify__left">
          <span class="mono verify__eyebrow"><Activity :size="13" /> VERIFIED IN THE FINAL BUILD</span>
          <h3>Tests, checks and real-paper evidence</h3>
          <ul class="verify__list">
            <li v-for="item in verification" :key="item">
              <CheckCircle2 :size="16" />
              <span>{{ item }}</span>
            </li>
          </ul>
          <p class="verify__note">
            The optional real-paper check runs when the 11-page fixture is pushed to the app’s
            external files directory; it produced eight clean headings/sections and excluded
            the display title and numbered bibliography entries.
          </p>
        </div>

        <div class="verify__stats">
          <div class="verify__stat">
            <b>106</b>
            <span class="mono">JVM unit tests</span>
            <small>0 failures · 14 test files · 32 spatial</small>
          </div>
          <div class="verify__stat">
            <b>34</b>
            <span class="mono">instrumented tests</span>
            <small>compiled · not re-run in v1.1.0 (no emulator)</small>
          </div>
          <div class="verify__stat">
            <b>0</b>
            <span class="mono">JVM failures</span>
            <small>debug and release unit tests</small>
          </div>
          <div class="verify__stat">
            <b>5</b>
            <span class="mono">LaTeX reports</span>
            <small>25 + 13 + 15 + 10 + 6 pages</small>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.metrics__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.metric-group {
  padding: 20px 22px 18px;
}

.metric-group__head {
  padding-bottom: 12px;
  border-bottom: 1px solid rgba(168, 186, 255, 0.1);
}

.metric-group__head span {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.11em;
  color: var(--gold);
}

.metric-group__items {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px 22px;
  padding-top: 15px;
}

.metric {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.metric__label {
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}

.metric__value {
  font-size: clamp(26px, 2.8vw, 34px);
  line-height: 1.05;
  font-weight: 650;
  letter-spacing: -0.035em;
  color: var(--text);
}

.metric__value span {
  margin-left: 4px;
  font-family: var(--font-mono);
  font-size: 10.5px;
  font-weight: 500;
  letter-spacing: 0.02em;
  color: var(--faint);
}

.metric__note {
  color: var(--faint);
  font-size: 10.5px;
  line-height: 1.4;
}

/* Verification */
.verify {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 0.85fr);
  gap: 28px;
  margin-top: 18px;
  padding: 26px 26px 24px;
  background: linear-gradient(160deg, rgba(16, 23, 42, 0.86), rgba(8, 11, 21, 0.92));
}

.verify__eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 9.5px;
  letter-spacing: 0.1em;
  color: var(--teal);
}

.verify h3 {
  margin-top: 10px;
  font-size: clamp(22px, 2.4vw, 30px);
  letter-spacing: -0.03em;
  line-height: 1.1;
  font-weight: 620;
}

.verify__list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 9px 18px;
  margin-top: 18px;
}

.verify__list li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  color: #ccd4e8;
  font-size: 12.5px;
  line-height: 1.45;
}

.verify__list svg {
  flex: none;
  margin-top: 2px;
  color: var(--teal);
}

.verify__note {
  margin-top: 16px;
  padding-top: 13px;
  border-top: 1px solid rgba(168, 186, 255, 0.09);
  color: var(--faint);
  font-size: 11.5px;
  line-height: 1.58;
}

.verify__stats {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  align-content: start;
}

.verify__stat {
  padding: 15px 15px 13px;
  border-radius: 15px;
  border: 1px solid rgba(168, 186, 255, 0.12);
  background: rgba(255, 255, 255, 0.028);
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.verify__stat b {
  font-size: 30px;
  line-height: 1;
  font-weight: 650;
  letter-spacing: -0.04em;
  color: var(--gold);
}

.verify__stat span {
  font-size: 9.5px;
  letter-spacing: 0.06em;
  color: #d5dcf0;
}

.verify__stat small {
  color: var(--faint);
  font-size: 10px;
}

@media (max-width: 900px) {
  .verify {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .metrics__grid {
    grid-template-columns: 1fr;
  }
  .verify__list {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 400px) {
  .metric-group__items {
    grid-template-columns: 1fr;
  }
}
</style>
