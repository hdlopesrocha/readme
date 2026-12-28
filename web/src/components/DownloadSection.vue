<script setup>
import { computed, onMounted, ref } from 'vue';
import {
  ArrowUpRight,
  Check,
  CheckCircle2,
  Copy,
  Cpu,
  Download,
  Fingerprint,
  HardDrive,
  ShieldCheck,
  Smartphone,
  WifiOff,
  Zap,
} from 'lucide-vue-next';
import { asset } from '../utils/asset';
import { copyText, shortHash } from '../utils/clipboard';

const props = defineProps({
  release: { type: Object, required: true },
});

// The APK is distributed from GitHub Releases (published by the "Release APK"
// workflow from the committed files in releases/).
const apkHref = computed(() => props.release.apk.url);
const latestHref = computed(() => props.release.apk.latestUrl);
const sumsHref = computed(() => props.release.checksumsUrl);
const notesHref = computed(() => props.release.notesUrl);

const copied = ref('');
const isAndroid = ref(false);
let copyTimer = null;

async function copy(value, key) {
  if (await copyText(value)) {
    copied.value = key;
    clearTimeout(copyTimer);
    copyTimer = setTimeout(() => (copied.value = ''), 1900);
  }
}

onMounted(() => {
  isAndroid.value = /Android/i.test(navigator.userAgent || '');
});
</script>

<template>
  <section id="download" class="section download">
    <div class="container">
      <div class="download__panel glass" v-reveal>
        <div class="download__aura" aria-hidden="true"></div>

        <!-- Left: download -->
        <div class="download__left">
          <span class="eyebrow eyebrow--gold">Download release</span>
          <h2 class="download__title">Put the reader <em>in your pocket.</em></h2>
          <p class="download__lead">
            One signed {{ release.apk.sizeLabel }} APK, hosted on GitHub Releases. No account, no
            ads, no INTERNET permission — PDFium, ML Kit OCR, FTS5 search and text-to-speech are
            already inside.
          </p>

          <div class="download__primary">
            <a
              class="btn btn-primary btn-xl"
              :href="apkHref"
              :download="release.apk.file"
              target="_blank"
              rel="noopener"
            >
              <Download :size="20" :stroke-width="2.4" />
              <span class="download__btn-copy">
                <b>Download APK</b>
                <small class="mono">{{ release.apk.file }} · {{ release.apk.sizeLabel }} · {{ release.tag }}</small>
              </span>
            </a>
            <div class="download__alt">
              <a
                class="btn btn-soft btn-sm"
                :href="latestHref"
                :download="release.apk.latestFile"
                target="_blank"
                rel="noopener"
              >
                <Download :size="15" />
                <span class="mono">{{ release.apk.latestFile }}</span> · latest alias
              </a>
              <a class="text-link mono" :href="sumsHref" target="_blank" rel="noopener">
                SHA256SUMS <ArrowUpRight :size="13" />
              </a>
              <a class="text-link mono" :href="notesHref" target="_blank" rel="noopener">
                Release notes <ArrowUpRight :size="13" />
              </a>
            </div>
          </div>

          <div class="hashbox">
            <div class="hashbox__head">
              <span class="mono">APK SHA-256</span>
              <button type="button" class="hashbox__copy mono" @click="copy(release.apk.sha256, 'apk')">
                <Check v-if="copied === 'apk'" :size="13" />
                <Copy v-else :size="13" />
                {{ copied === 'apk' ? 'Copied' : 'Copy checksum' }}
              </button>
            </div>
            <code class="hashbox__value">{{ release.apk.sha256 }}</code>
          </div>

          <div class="cert-line">
            <Fingerprint :size="14" />
            <span class="mono">SIGNER CERT SHA-256</span>
            <code class="mono">{{ shortHash(release.certSha256, 16, 12) }}</code>
            <button
              type="button"
              class="cert-line__copy"
              :aria-label="copied === 'cert' ? 'Certificate fingerprint copied' : 'Copy certificate fingerprint'"
              @click="copy(release.certSha256, 'cert')"
            >
              <Check v-if="copied === 'cert'" :size="13" />
              <Copy v-else :size="13" />
            </button>
          </div>

          <div class="req-chips">
            <span><Smartphone :size="14" /> Android 8.0+ · API 26–35</span>
            <span><Cpu :size="14" /> arm64-v8a · armeabi-v7a · x86 · x86_64</span>
            <span><HardDrive :size="14" /> {{ release.apk.sizeLabel }}</span>
            <span><ShieldCheck :size="14" /> v2 signed · zipalign</span>
            <span><WifiOff :size="14" /> No INTERNET permission</span>
          </div>
        </div>

        <!-- Right: install & proof -->
        <div class="download__right">
          <div class="install">
            <div class="install__head">
              <span class="mono"><Zap :size="14" /> INSTALL IN THREE STEPS</span>
              <span v-if="isAndroid" class="install__os mono">ANDROID DETECTED</span>
            </div>
            <ol class="install__steps">
              <li>
                <span class="install__num mono">1</span>
                <div>
                  <b class="install__step-title">Download the signed APK</b>
                  <p>
                    Tap “Download APK” to fetch <span class="mono">{{ release.apk.file }}</span> from
                    GitHub Releases. <span class="mono">{{ release.apk.latestFile }}</span> is the same
                    APK under a moving latest tag.
                  </p>
                </div>
              </li>
              <li>
                <span class="install__num mono">2</span>
                <div>
                  <b class="install__step-title">Open it on the device</b>
                  <p>If Android asks, allow installs from this source for this one file, then tap Install.</p>
                </div>
              </li>
              <li>
                <span class="install__num mono">3</span>
                <div>
                  <b class="install__step-title">Explore storage or grant a folder</b>
                  <p>
                    In Library, tap <span class="install__inline">Browse storage</span> to explore
                    existing folders on internal storage or an SD card (allow file access when asked),
                    or tap <span class="install__inline">Add folder</span> to pick an individual
                    folder in the system picker and tap Allow. PDFs stay where they are; thumbnails,
                    structure and search indexes are built on-device.
                  </p>
                </div>
              </li>
            </ol>
          </div>

          <div class="verified">
            <h3 class="mono">VERIFIED AT PUBLICATION</h3>
            <ul>
              <li><CheckCircle2 :size="15" /> APK Signature Scheme v1 + v2 + v3 · RSA 4096 · zipalign · debuggable = false</li>
              <li><CheckCircle2 :size="15" /> 106 JVM unit tests passing (74 existing + 32 spatial; rotational 360°, maths, layouts, persistence)</li>
              <li><CheckCircle2 :size="15" /> Debug APK + instrumented-test APK compile with ARCore 1.45.0 optional</li>
              <li><CheckCircle2 :size="15" /> ARCore, real 6-DoF, GL runtime and spatial UI are compile-verified but NOT hardware-verified in v1.1.0 (no emulator/device/headset)</li>
              <li><CheckCircle2 :size="15" /> Previous 2-D emulator verification (v1.0.6): 34 instrumented tests, real 11-page paper, FTS5, OCR, TTS, storage browsing</li>
              <li><CheckCircle2 :size="15" /> Camera-less virtual mode never requests or opens the camera</li>
            </ul>
          </div>

          <figure class="download__preview">
            <img
              :src="asset('media/screens/library.webp')"
              alt="PDF Reader library with the Browse storage card, ReaderSample folder and an 11-page paper"
              width="720"
              height="1600"
              loading="lazy"
              decoding="async"
            />
            <figcaption class="mono">REAL CAPTURE · LIBRARY · BROWSE STORAGE · THUMBNAILS</figcaption>
          </figure>
        </div>
      </div>

      <p class="download__foot">
        Hosted on GitHub Releases:
        <a class="mono download__foot-link" :href="release.releaseUrl" target="_blank" rel="noopener">{{ release.repo }} · {{ release.tag }} ↗</a>.
        <span class="mono">{{ release.apk.file }}</span> is pinned to {{ release.tag }};
        <span class="mono">{{ release.apk.latestFile }}</span> always resolves to the newest release.
        Package <span class="mono">{{ release.package }}</span> · versionCode {{ release.versionCode }} ·
        built {{ release.apkModified }}. Android 8.0+ (API 26–35) · 4 ABIs (ARM + x86).
      </p>
    </div>
  </section>
</template>

<style scoped>
.download {
  padding-bottom: 88px;
}

.download__panel {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 1.02fr) minmax(0, 0.98fr);
  gap: 38px;
  padding: 38px 36px 34px;
  border-radius: 30px;
  background: linear-gradient(155deg, rgba(20, 26, 52, 0.84), rgba(8, 11, 22, 0.94));
  border-color: rgba(242, 200, 121, 0.22);
  overflow: hidden;
  box-shadow: 0 40px 100px rgba(0, 0, 0, 0.45);
}

.download__aura {
  position: absolute;
  top: -180px;
  left: -120px;
  width: 560px;
  height: 560px;
  background: radial-gradient(circle, rgba(242, 200, 121, 0.2), rgba(91, 214, 200, 0.14) 45%, transparent 70%);
  filter: blur(50px);
  pointer-events: none;
}

.download__left,
.download__right {
  position: relative;
  z-index: 1;
}

.download__title {
  margin-top: 16px;
  font-size: clamp(32px, 4vw, 52px);
  line-height: 1.0;
  letter-spacing: -0.04em;
  font-weight: 630;
  max-width: 540px;
}

.download__title em {
  font-style: normal;
  color: var(--muted);
  font-weight: 420;
}

.download__lead {
  margin-top: 17px;
  max-width: 520px;
  color: var(--muted);
  font-size: 15px;
  line-height: 1.66;
}

.download__primary {
  margin-top: 26px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  align-items: flex-start;
}

.download__btn-copy {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  line-height: 1.15;
  text-align: left;
}

.download__btn-copy b {
  font-size: 16px;
  font-weight: 650;
  letter-spacing: -0.015em;
}

.download__btn-copy small {
  font-size: 9.5px;
  font-weight: 600;
  letter-spacing: 0.02em;
  opacity: 0.72;
  margin-top: 3px;
}

.download__alt {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
}

.hashbox {
  margin-top: 22px;
  border-radius: 16px;
  border: 1px solid rgba(168, 186, 255, 0.18);
  background: rgba(5, 8, 18, 0.62);
  overflow: hidden;
}

.hashbox__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 12px 8px 14px;
  border-bottom: 1px solid rgba(168, 186, 255, 0.12);
  font-size: 9.5px;
  font-weight: 600;
  letter-spacing: 0.1em;
  color: var(--faint);
}

.hashbox__copy {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 8px;
  border-radius: 7px;
  border: 1px solid rgba(168, 186, 255, 0.18);
  background: rgba(255, 255, 255, 0.04);
  color: var(--muted);
  font-size: 9.5px;
  letter-spacing: 0;
  cursor: pointer;
  transition: color 0.2s, border-color 0.2s;
}

.hashbox__copy:hover {
  color: var(--text);
  border-color: rgba(242, 200, 121, 0.45);
}

.hashbox__value {
  display: block;
  padding: 12px 14px;
  font-family: var(--font-mono);
  font-size: 11.5px;
  line-height: 1.65;
  color: #dbe3fa;
  word-break: break-all;
  letter-spacing: 0.01em;
}

.cert-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: 12px;
  font-size: 9px;
  color: var(--faint);
  letter-spacing: 0.05em;
}

.cert-line svg {
  color: var(--gold);
}

.cert-line code {
  color: #c6d1f0;
  font-size: 10px;
  letter-spacing: 0;
}

.cert-line__copy {
  display: inline-grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border: 1px solid rgba(168, 186, 255, 0.16);
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.035);
  color: var(--muted);
  cursor: pointer;
}

.cert-line__copy:hover {
  color: var(--gold);
}

.req-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 20px;
}

.req-chips span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border-radius: 9px;
  border: 1px solid rgba(168, 186, 255, 0.15);
  background: rgba(255, 255, 255, 0.03);
  color: #bcc6e2;
  font-size: 11.5px;
  white-space: nowrap;
}

.req-chips svg {
  color: var(--teal);
}

/* Right column */
.download__right {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
}

.install {
  padding: 18px 18px 8px;
  border-radius: 20px;
  border: 1px solid rgba(168, 186, 255, 0.16);
  background: rgba(255, 255, 255, 0.03);
}

.install__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-bottom: 13px;
  border-bottom: 1px solid rgba(168, 186, 255, 0.12);
  font-size: 9.5px;
  font-weight: 600;
  letter-spacing: 0.09em;
  color: var(--teal);
}

.install__head > span:first-child {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}

.install__os {
  padding: 3px 7px;
  border-radius: 5px;
  border: 1px solid rgba(242, 200, 121, 0.28);
  background: rgba(242, 200, 121, 0.08);
  color: var(--gold-soft);
  font-size: 8px;
  letter-spacing: 0.06em;
}

.install__steps {
  display: flex;
  flex-direction: column;
}

.install__steps li {
  display: flex;
  gap: 12px;
  padding: 13px 0;
}

.install__steps li + li {
  border-top: 1px solid rgba(168, 186, 255, 0.1);
}

.install__num {
  flex: none;
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border-radius: 9px;
  border: 1px solid rgba(168, 186, 255, 0.22);
  background: rgba(143, 168, 255, 0.08);
  color: #dfe6ff;
  font-size: 11px;
  font-weight: 600;
  margin-top: 1px;
}

.install__step-title {
  display: block;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: -0.01em;
}

.install__inline {
  color: #e8edf9;
  font-weight: 600;
}

.install__steps p {
  margin-top: 3px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.55;
}

.install__steps p .mono {
  color: #d6def6;
  font-size: 11.5px;
}

.verified {
  padding: 16px 18px 15px;
  border-radius: 20px;
  border: 1px solid rgba(91, 214, 200, 0.18);
  background: rgba(91, 214, 200, 0.035);
}

.verified h3 {
  font-size: 9.5px;
  font-weight: 600;
  letter-spacing: 0.1em;
  color: var(--teal);
  margin-bottom: 10px;
}

.verified li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  color: #c3cde9;
  font-size: 12.5px;
  line-height: 1.5;
  padding: 3px 0;
}

.verified li svg {
  flex: none;
  margin-top: 2px;
  color: var(--teal);
}

.download__preview {
  border-radius: 18px;
  overflow: hidden;
  border: 1px solid rgba(168, 186, 255, 0.15);
  background: #060714;
}

.download__preview img {
  width: 100%;
  height: 220px;
  object-fit: cover;
  object-position: 50% 22%;
}

.download__preview figcaption {
  padding: 9px 12px 10px;
  border-top: 1px solid rgba(168, 186, 255, 0.12);
  font-size: 8.5px;
  letter-spacing: 0.07em;
  color: var(--faint);
  line-height: 1.5;
}

.download__foot {
  margin-top: 18px;
  color: var(--faint);
  font-size: 11.5px;
  line-height: 1.6;
  text-align: center;
  padding: 0 8px;
}

.download__foot .mono {
  color: var(--muted);
  font-size: 11px;
}

.download__foot-link {
  color: var(--gold) !important;
  white-space: nowrap;
}

.download__foot-link:hover {
  text-decoration: underline;
}

@media (max-width: 980px) {
  .download__panel {
    grid-template-columns: 1fr;
    gap: 30px;
    padding: 30px 24px 26px;
  }
  .download__preview {
    display: none;
  }
}

@media (max-width: 640px) {
  .download {
    padding-bottom: 62px;
  }
  .download__panel {
    padding: 24px 17px 20px;
    border-radius: 24px;
  }
  .download__primary,
  .download__alt {
    align-items: stretch;
    width: 100%;
  }
  .hashbox__value {
    font-size: 10.5px;
  }
  .req-chips span {
    font-size: 10.5px;
  }
  .install {
    padding: 15px 14px 5px;
  }
  .verified {
    padding: 14px 14px 12px;
  }
}
</style>
