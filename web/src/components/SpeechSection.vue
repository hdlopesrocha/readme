<script setup>
import { AudioLines, Play, ShieldCheck, Sparkles } from 'lucide-vue-next';
import { speechPipeline, voicePolicy } from '../data/app.js';
</script>

<template>
  <section id="speech" class="section speech">
    <div class="container">
      <div class="section-head" v-reveal>
        <span class="eyebrow eyebrow--rose">Incremental speech, strict voices</span>
        <h2 class="section-title">It starts speaking <em>before the page is finished.</em></h2>
        <p class="section-lead">
          A bounded producer/consumer pipeline chunks text sentence by sentence, detects the
          language of each section and resolves a voice before synthesis starts. Playback
          begins as soon as the first chunk is ready, while the next chunks are still being
          synthesised.
        </p>
      </div>

      <div class="speech__grid">
        <div class="speech__flow glass" v-reveal>
          <div class="speech__flow-head">
            <span class="mono"><AudioLines :size="14" /> SPEECH PIPELINE</span>
            <span class="tag">lossless speech → source map</span>
          </div>
          <ol class="flow">
            <li v-for="item in speechPipeline" :key="item.step" class="flow__item">
              <span class="flow__num mono">{{ item.step }}</span>
              <div>
                <b>{{ item.title }}</b>
                <p>{{ item.body }}</p>
              </div>
            </li>
          </ol>

          <div class="speech__sync">
            <span class="mono">HIGHLIGHT SYNC</span>
            <p class="speech__excerpt">
              “Incremental speech synthesis starts as soon as the
              <mark>first chunk is ready</mark> and keeps reading the document aloud while the
              rest is being prepared.”
            </p>
            <div class="speech__legend">
              <span><i class="dot dot--precise"></i> streaming · real <span class="mono">onRangeStart</span> word range</span>
              <span><i class="dot dot--estimate"></i> buffered · time-proportional estimate</span>
            </div>
          </div>
        </div>

        <div class="speech__side">
          <div class="speech__card glass" v-reveal="{ delay: 80 }">
            <div class="speech__card-head">
              <span class="mono"><ShieldCheck :size="14" /> STRICT VOICE RESOLVER</span>
              <span class="tag">no substitution</span>
            </div>
            <div class="policy">
              <div v-for="row in voicePolicy" :key="row.code" class="policy__row">
                <div class="policy__top">
                  <b class="mono policy__code" :class="`policy__code--${row.tone}`">{{ row.code }}</b>
                  <span class="policy__lang">{{ row.lang }}</span>
                  <span class="policy__measured mono">{{ row.measured }}</span>
                </div>
                <p>{{ row.rule }}</p>
              </div>
            </div>
          </div>

          <div class="speech__card glass" v-reveal="{ delay: 140 }">
            <div class="speech__card-head">
              <span class="mono"><Sparkles :size="14" /> MEASURED END-TO-END · GOOGLE TTS</span>
              <span class="tag">Android 15 emulator</span>
            </div>
            <div class="tts-stats">
              <div class="tts-stat">
                <span class="tts-stat__label mono">BUFFERED · MEDIA3</span>
                <div class="tts-stat__value">2.30<span>s</span></div>
                <p>
                  to first audio, including engine init and first chunk synthesis. 3 chunks spoken
                  (<span class="mono">pt-PT → pt-PT → en-GB</span>), session reached
                  <span class="mono">COMPLETED</span>, progress persisted, temporary audio cache
                  cleaned to 0 bytes; ranges are time-estimated (<span class="mono">precise=false</span>).
                </p>
              </div>
              <div class="tts-stat">
                <span class="tts-stat__label mono">STREAMING · DIRECT</span>
                <div class="tts-stat__value">52<span>/55</span></div>
                <p>
                  highlight updates were precise word ranges delivered by the engine’s
                  <span class="mono">onRangeStart</span> callback
                  (<span class="mono">pt-PT → pt-PT → en-US</span>, <span class="mono">COMPLETED</span>).
                </p>
              </div>
            </div>
            <p class="speech__device">
              <Play :size="12" />
              Test engine reported 442 voices — 9 pt-PT, 17 en-US, 13 en-GB — all with
              <span class="mono">UNKNOWN</span> gender on Google TTS, so the male/female
              preference falls back to an unlabelled voice of the same language and region,
              never another language.
            </p>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.speech__grid {
  display: grid;
  grid-template-columns: minmax(0, 1.04fr) minmax(0, 0.96fr);
  gap: 18px;
  align-items: start;
}

.speech__flow {
  padding: 22px 22px 20px;
  background: linear-gradient(165deg, rgba(17, 24, 43, 0.82), rgba(8, 11, 22, 0.9));
}

.speech__flow-head,
.speech__card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding-bottom: 14px;
  border-bottom: 1px solid rgba(168, 186, 255, 0.1);
}

.speech__flow-head > span:first-child,
.speech__card-head > span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.1em;
  color: var(--teal);
}

.speech__card-head > span:first-child {
  color: var(--gold);
}

.flow {
  display: flex;
  flex-direction: column;
  padding: 8px 0 4px;
}

.flow__item {
  position: relative;
  display: flex;
  gap: 14px;
  padding: 13px 0;
}

.flow__item + .flow__item {
  border-top: 1px solid rgba(168, 186, 255, 0.07);
}

.flow__num {
  flex: none;
  width: 32px;
  height: 32px;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1px solid rgba(91, 214, 200, 0.3);
  background: rgba(91, 214, 200, 0.09);
  color: var(--teal);
  font-size: 10.5px;
  font-weight: 600;
}

.flow__item b {
  display: block;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: -0.01em;
}

.flow__item p {
  margin-top: 2px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.55;
}

.speech__sync {
  margin-top: 12px;
  padding: 16px 16px 14px;
  border-radius: 16px;
  border: 1px solid rgba(168, 186, 255, 0.12);
  background: rgba(5, 8, 16, 0.5);
}

.speech__sync > span {
  font-size: 9px;
  letter-spacing: 0.12em;
  color: var(--faint);
}

.speech__excerpt {
  margin-top: 8px;
  font-family: var(--font-serif);
  font-size: 15px;
  line-height: 1.66;
  color: #efe7d2;
}

.speech__excerpt mark {
  background: rgba(91, 214, 200, 0.28);
  color: #ffffff;
  padding: 1px 2px;
  border-radius: 3px;
  box-shadow: 0 0 0 1px rgba(91, 214, 200, 0.32);
}

.speech__legend {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  margin-top: 12px;
  color: var(--faint);
  font-size: 10.5px;
}

.speech__legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}

.dot--precise {
  background: var(--teal);
}

.dot--estimate {
  background: var(--gold);
}

.speech__side {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.speech__card {
  padding: 22px;
  background: rgba(13, 18, 32, 0.72);
}

.policy {
  display: flex;
  flex-direction: column;
}

.policy__row {
  padding: 12px 0;
}

.policy__row + .policy__row {
  border-top: 1px solid rgba(168, 186, 255, 0.07);
}

.policy__top {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.policy__code {
  padding: 3px 8px;
  border-radius: 7px;
  font-size: 10.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
}

.policy__code--gold {
  background: rgba(242, 200, 121, 0.13);
  color: var(--gold);
  border: 1px solid rgba(242, 200, 121, 0.28);
}

.policy__code--teal {
  background: rgba(91, 214, 200, 0.12);
  color: var(--teal);
  border: 1px solid rgba(91, 214, 200, 0.28);
}

.policy__code--blue {
  background: rgba(143, 168, 255, 0.13);
  color: var(--blue);
  border: 1px solid rgba(143, 168, 255, 0.3);
}

.policy__code--rose {
  background: rgba(255, 143, 177, 0.11);
  color: var(--rose);
  border: 1px solid rgba(255, 143, 177, 0.28);
}

.policy__lang {
  font-size: 13px;
  font-weight: 600;
}

.policy__measured {
  margin-left: auto;
  color: var(--faint);
  font-size: 10px;
}

.policy__row p {
  margin-top: 5px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.55;
}

.tts-stats {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  padding-top: 14px;
}

.tts-stat {
  padding: 14px;
  border-radius: 14px;
  border: 1px solid rgba(168, 186, 255, 0.11);
  background: rgba(255, 255, 255, 0.025);
}

.tts-stat__label {
  font-size: 8.5px;
  letter-spacing: 0.1em;
  color: var(--faint);
}

.tts-stat__value {
  margin-top: 7px;
  font-size: 32px;
  line-height: 1;
  font-weight: 650;
  letter-spacing: -0.04em;
  color: var(--gold);
}

.tts-stat__value span {
  font-size: 14px;
  font-weight: 500;
  color: var(--muted);
  letter-spacing: 0;
  margin-left: 2px;
}

.tts-stat:nth-child(2) .tts-stat__value {
  color: var(--teal);
}

.tts-stat p {
  margin-top: 8px;
  color: var(--muted);
  font-size: 11.5px;
  line-height: 1.55;
}

.tts-stat p .mono {
  color: #dbe2f2;
  font-size: 10.5px;
}

.speech__device {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  margin-top: 14px;
  padding-top: 13px;
  border-top: 1px solid rgba(168, 186, 255, 0.09);
  color: var(--faint);
  font-size: 11px;
  line-height: 1.55;
}

.speech__device svg {
  flex: none;
  margin-top: 3px;
  color: var(--rose);
}

.speech__device .mono {
  color: var(--muted);
  font-size: 10.5px;
}

@media (max-width: 1000px) {
  .speech__grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .tts-stats {
    grid-template-columns: 1fr;
  }
  .policy__measured {
    margin-left: 0;
    flex-basis: 100%;
  }
}
</style>
