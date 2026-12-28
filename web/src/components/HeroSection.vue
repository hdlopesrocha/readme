<script setup>
import { ArrowUpRight, Download, Github, Search, ShieldCheck, Volume2, Zap } from 'lucide-vue-next';
import { REPO_URL } from '../data/app.js';
import { asset } from '../utils/asset';

defineProps({
  release: { type: Object, required: true },
});

const proof = [
  { value: '19', label: 'Gradle modules' },
  { value: '25.1k', label: 'lines of Kotlin (main)' },
  { value: '106', label: 'JVM unit tests · 0 failures' },
  { value: 'AR + VR', label: 'spatial reading · 360° nav' },
];
</script>

<template>
  <section id="top" class="hero">
    <div class="container hero__grid">
      <div class="hero__copy">
        <span class="eyebrow">Android · Offline-first · Kotlin + Jetpack Compose</span>
        <h1>
          Every page, <em>read aloud</em> — entirely on your device.
        </h1>
        <p class="hero__lead">
          PDF Reader renders, understands, searches and narrates PDF documents without a
          network connection: PDFium tile rendering, PDFBox text and structure analysis,
          ML Kit OCR, incremental text-to-speech in strict pt-PT / en-US / en-GB voices,
          SQLite FTS5 search, highlights and bookmarks — plus ARCore and camera-less immersive
          spatial reading with optional rotational 360° navigation.
        </p>

        <div class="hero__cta">
          <a
            class="btn btn-primary btn-lg hero__download"
            :href="release.apk.latestUrl"
            :download="release.apk.latestFile"
            target="_blank"
            rel="noopener"
          >
            <Download :size="19" :stroke-width="2.4" />
            <span class="hero__btn-copy">
              <b>Download APK · v{{ release.version }}</b>
              <small class="mono">{{ release.apk.latestFile }} · {{ release.apk.sizeLabel }}</small>
            </span>
          </a>
          <a class="btn btn-ghost btn-lg" :href="REPO_URL" target="_blank" rel="noopener">
            <Github :size="18" />
            View source
            <ArrowUpRight :size="15" />
          </a>
        </div>

        <ul class="hero__chips">
          <li>Android 8.0+ · API 26–35</li>
          <li>ARM + x86 · all 4 ABIs</li>
          <li>No INTERNET permission</li>
          <li>Signed release · zipaligned</li>
        </ul>

        <p class="hero__note">
          <ShieldCheck :size="14" />
          Hosted on GitHub Releases —
          <a :href="release.releaseUrl" target="_blank" rel="noopener">{{ release.repo }} · {{ release.tag }} ↗</a>
        </p>
      </div>

      <div class="hero__visual" aria-label="PDF Reader viewer on Android">
        <div class="hero-phone">
          <div class="hero-phone__frame">
            <img
              :src="asset('media/screens/viewer.webp')"
              alt="PDF Reader viewer showing page 1 of 11 of a two-column scientific paper rendered with PDFium"
              width="720"
              height="1600"
              decoding="async"
            />
          </div>
        </div>

        <div class="float-card float-card--voice glass">
          <span class="float-card__icon float-card__icon--teal"><Volume2 :size="15" /></span>
          <div>
            <b class="mono">pt-PT → en-GB</b>
            <small>strict voice resolver · 3 chunks spoken</small>
          </div>
        </div>

        <div class="float-card float-card--search glass">
          <span class="float-card__icon float-card__icon--gold"><Search :size="15" /></span>
          <div>
            <b class="mono">FTS5 · 27 ms<span> avg</span></b>
            <small>SQLite compiled with FTS5 · bm25</small>
          </div>
        </div>

        <div class="float-card float-card--tile glass">
          <span class="float-card__icon float-card__icon--blue"><Zap :size="15" /></span>
          <div>
            <b class="mono">17 ms<span> first tile</span></b>
            <small>PDFium · 512 px tile pipeline</small>
          </div>
        </div>
      </div>
    </div>

    <div class="container">
      <dl class="hero__proof glass" v-reveal>
        <div v-for="item in proof" :key="item.label" class="hero__proof-cell">
          <dt class="mono">{{ item.label }}</dt>
          <dd>{{ item.value }}</dd>
        </div>
      </dl>
    </div>
  </section>
</template>

<style scoped>
.hero {
  position: relative;
  padding: 142px 0 40px;
}

.hero__grid {
  display: grid;
  grid-template-columns: minmax(0, 1.06fr) minmax(0, 0.94fr);
  align-items: center;
  gap: 48px;
}

.hero__copy {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

h1 {
  margin-top: 18px;
  font-size: clamp(40px, 5.6vw, 72px);
  line-height: 0.98;
  letter-spacing: -0.045em;
  font-weight: 640;
  max-width: 640px;
}

h1 em {
  font-style: normal;
  background: linear-gradient(120deg, var(--gold) 0%, var(--gold-soft) 45%, var(--teal) 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.hero__lead {
  margin-top: 22px;
  max-width: 590px;
  color: var(--muted);
  font-size: 16.5px;
  line-height: 1.68;
}

.hero__cta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin-top: 30px;
}

.hero__btn-copy {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  line-height: 1.15;
  text-align: left;
}

.hero__btn-copy b {
  font-size: 15px;
  font-weight: 660;
  letter-spacing: -0.015em;
}

.hero__btn-copy small {
  margin-top: 3px;
  font-size: 9.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
  opacity: 0.72;
}

.hero__chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 26px;
}

.hero__chips li {
  padding: 6px 11px;
  border-radius: 9px;
  border: 1px solid var(--stroke);
  background: rgba(255, 255, 255, 0.03);
  color: #c3cde6;
  font-size: 11.5px;
  white-space: nowrap;
}

.hero__note {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 18px;
  color: var(--faint);
  font-size: 12px;
}

.hero__note svg {
  color: var(--teal);
}

.hero__note a {
  color: var(--teal);
  font-family: var(--font-mono);
  font-size: 11px;
}

.hero__note a:hover {
  text-decoration: underline;
}

/* Visual */
.hero__visual {
  position: relative;
  display: flex;
  justify-content: center;
  padding: 14px 0 26px;
  min-height: 620px;
}

.hero-phone {
  position: relative;
  z-index: 1;
}

.hero-phone::before {
  content: '';
  position: absolute;
  inset: 8% -12% -6% -12%;
  background: radial-gradient(closest-side, rgba(242, 200, 121, 0.28), rgba(91, 214, 200, 0.12) 55%, transparent 75%);
  filter: blur(46px);
  z-index: -1;
}

.hero-phone__frame {
  width: clamp(250px, 25vw, 318px);
  border-radius: 44px;
  padding: 9px;
  background: linear-gradient(160deg, #26324e, #0b1120 45%, #1b243d);
  border: 1px solid rgba(190, 205, 255, 0.22);
  box-shadow:
    0 46px 100px rgba(0, 0, 0, 0.62),
    inset 0 1px 0 rgba(255, 255, 255, 0.14);
}

.hero-phone__frame img {
  width: 100%;
  height: auto;
  border-radius: 35px;
  aspect-ratio: 720 / 1600;
  object-fit: cover;
}

.float-card {
  position: absolute;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px 13px;
  border-radius: 16px;
  background: rgba(12, 17, 31, 0.9);
  box-shadow: 0 20px 50px rgba(0, 0, 0, 0.5);
  animation: float 7s ease-in-out infinite;
}

.float-card b {
  display: block;
  font-size: 12px;
  font-weight: 600;
  color: #f0f3fb;
  letter-spacing: -0.01em;
}

.float-card b span {
  color: var(--muted);
  font-weight: 500;
}

.float-card small {
  display: block;
  margin-top: 2px;
  font-size: 10px;
  color: var(--faint);
  line-height: 1.35;
}

.float-card__icon {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 10px;
  flex: none;
}

.float-card__icon--teal {
  background: rgba(91, 214, 200, 0.14);
  color: var(--teal);
}

.float-card__icon--gold {
  background: rgba(242, 200, 121, 0.14);
  color: var(--gold);
}

.float-card__icon--blue {
  background: rgba(143, 168, 255, 0.15);
  color: var(--blue);
}

.float-card--voice {
  top: 14%;
  left: -22px;
}

.float-card--search {
  top: 44%;
  right: -22px;
  animation-delay: -2.4s;
}

.float-card--tile {
  bottom: 10%;
  left: -12px;
  animation-delay: -4.6s;
}

@keyframes float {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-9px); }
}

/* Proof strip */
.hero__proof {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  margin-top: 46px;
  overflow: hidden;
  border-radius: 20px;
}

.hero__proof-cell {
  padding: 20px 22px;
  display: flex;
  flex-direction: column-reverse;
  gap: 5px;
}

.hero__proof-cell + .hero__proof-cell {
  border-left: 1px solid rgba(168, 186, 255, 0.1);
}

.hero__proof dd {
  margin: 0;
  font-size: clamp(24px, 2.5vw, 32px);
  font-weight: 640;
  letter-spacing: -0.03em;
  color: var(--text);
}

.hero__proof dt {
  color: var(--faint);
  font-size: 10px;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

@media (max-width: 1060px) {
  .hero__grid {
    grid-template-columns: 1fr;
    gap: 30px;
  }
  .hero__visual {
    min-height: 0;
    padding-top: 26px;
    order: 2;
  }
  .float-card--voice {
    left: max(0px, calc(50% - 270px));
  }
  .float-card--search {
    right: max(0px, calc(50% - 280px));
  }
  .float-card--tile {
    left: max(0px, calc(50% - 250px));
  }
}

@media (max-width: 760px) {
  .hero {
    padding-top: 118px;
  }
  .hero__proof {
    grid-template-columns: repeat(2, 1fr);
  }
  .hero__proof-cell:nth-child(3) {
    border-left: none;
  }
  .hero__proof-cell:nth-child(n + 3) {
    border-top: 1px solid rgba(168, 186, 255, 0.1);
  }
  .float-card {
    display: none;
  }
  .hero__visual {
    padding-top: 0;
  }
}

@media (max-width: 480px) {
  .hero__cta {
    width: 100%;
  }
  .hero__cta .btn {
    width: 100%;
  }
}
</style>
