<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { Download, Menu, X } from 'lucide-vue-next';
import BrandMark from './BrandMark.vue';

defineProps({
  release: { type: Object, required: true },
});

const links = [
  { id: 'features', label: 'Features' },
  { id: 'preview', label: 'Preview' },
  { id: 'speech', label: 'Speech' },
  { id: 'architecture', label: 'Architecture' },
  { id: 'performance', label: 'Performance' },
  { id: 'download', label: 'Download' },
  { id: 'docs', label: 'Docs' },
];

const scrolled = ref(false);
const menuOpen = ref(false);
const active = ref('top');
let observer;
let sectionEls = [];

function onScroll() {
  scrolled.value = window.scrollY > 18;
}

function closeMenu() {
  menuOpen.value = false;
}

watch(menuOpen, (open) => {
  document.body.classList.toggle('no-scroll', open);
});

function onKeydown(e) {
  if (e.key === 'Escape') closeMenu();
}

function onResize() {
  if (window.innerWidth > 1120) closeMenu();
}

onMounted(() => {
  onScroll();
  window.addEventListener('scroll', onScroll, { passive: true });
  window.addEventListener('keydown', onKeydown);
  window.addEventListener('resize', onResize);

  sectionEls = ['top', ...links.map((l) => l.id)]
    .map((id) => document.getElementById(id))
    .filter(Boolean);
  if ('IntersectionObserver' in window) {
    observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) active.value = entry.target.id;
        }
      },
      { rootMargin: '-35% 0px -55% 0px', threshold: 0 }
    );
    sectionEls.forEach((el) => observer.observe(el));
  }
});

onBeforeUnmount(() => {
  window.removeEventListener('scroll', onScroll);
  window.removeEventListener('keydown', onKeydown);
  window.removeEventListener('resize', onResize);
  observer?.disconnect();
  document.body.classList.remove('no-scroll');
});
</script>

<template>
  <header class="header" :class="{ 'is-scrolled': scrolled, 'is-open': menuOpen }">
    <div class="container header__inner">
      <a href="#top" class="brand" aria-label="PDF Reader — back to top" @click="closeMenu">
        <BrandMark :size="38" />
        <span class="brand__text">
          <span class="brand__name">PDF READER</span>
          <span class="brand__sub"><i>//</i> READ · SEARCH · LISTEN</span>
        </span>
      </a>

      <nav class="nav" aria-label="Primary">
        <a
          v-for="link in links"
          :key="link.id"
          :href="`#${link.id}`"
          class="nav__link"
          :class="{ 'is-active': active === link.id }"
        >
          {{ link.label }}
        </a>
      </nav>

      <div class="header__actions">
        <span class="version-chip mono">v{{ release.version }}</span>
        <a
          class="btn btn-primary btn-sm header__download"
          :href="release.apk.latestUrl"
          :download="release.apk.latestFile"
          target="_blank"
          rel="noopener"
        >
          <Download :size="15" :stroke-width="2.4" />
          <span>Download APK</span>
        </a>
        <button
          class="icon-button mobile-toggle"
          type="button"
          :aria-expanded="menuOpen"
          aria-controls="mobile-nav"
          :aria-label="menuOpen ? 'Close menu' : 'Open menu'"
          @click="menuOpen = !menuOpen"
        >
          <X v-if="menuOpen" :size="19" />
          <Menu v-else :size="19" />
        </button>
      </div>
    </div>

    <div v-if="menuOpen" id="mobile-nav" class="mobile-panel glass">
      <a
        v-for="link in links"
        :key="link.id"
        :href="`#${link.id}`"
        class="mobile-panel__link"
        @click="closeMenu"
      >
        {{ link.label }}
      </a>
      <a
        class="btn btn-primary mobile-panel__cta"
        :href="release.apk.latestUrl"
        target="_blank"
        rel="noopener"
        @click="closeMenu"
      >
        <Download :size="16" />
        Download APK · v{{ release.version }}
      </a>
    </div>
  </header>
</template>

<style scoped>
.header {
  position: fixed;
  inset: 0 0 auto 0;
  z-index: 100;
  padding: 14px 0;
  transition: background 0.25s, border-color 0.25s, padding 0.25s, backdrop-filter 0.25s;
  border-bottom: 1px solid transparent;
}

.header.is-scrolled,
.header.is-open {
  padding: 9px 0;
  background: rgba(6, 8, 15, 0.82);
  border-bottom-color: rgba(168, 186, 255, 0.12);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
}

.header__inner {
  display: flex;
  align-items: center;
  gap: 20px;
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: 11px;
  flex: none;
}

.brand__text {
  display: flex;
  flex-direction: column;
  line-height: 1.1;
}

.brand__name {
  font-size: 15px;
  font-weight: 680;
  letter-spacing: 0.08em;
}

.brand__sub {
  margin-top: 3px;
  font-family: var(--font-mono);
  font-size: 8.5px;
  letter-spacing: 0.13em;
  color: var(--faint);
}

.brand__sub i {
  font-style: normal;
  color: var(--gold);
}

.nav {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-left: auto;
}

.nav__link {
  position: relative;
  padding: 8px 10px;
  border-radius: 9px;
  font-size: 13px;
  font-weight: 500;
  color: var(--muted);
  transition: color 0.18s, background 0.18s;
}

.nav__link:hover {
  color: var(--text);
  background: rgba(255, 255, 255, 0.045);
}

.nav__link.is-active {
  color: var(--text);
}

.nav__link.is-active::after {
  content: '';
  position: absolute;
  left: 50%;
  bottom: 2px;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: var(--gold);
  transform: translateX(-50%);
  box-shadow: 0 0 8px var(--gold);
}

.header__actions {
  display: flex;
  align-items: center;
  gap: 9px;
  flex: none;
}

.version-chip {
  padding: 5px 9px;
  border-radius: 8px;
  border: 1px solid var(--stroke);
  background: rgba(255, 255, 255, 0.03);
  font-size: 10px;
  color: var(--muted);
}

.icon-button {
  display: inline-grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  border: 1px solid var(--stroke);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text);
  cursor: pointer;
}

.mobile-toggle {
  display: none;
}

.mobile-panel {
  display: none;
  position: absolute;
  left: 16px;
  right: 16px;
  top: calc(100% + 8px);
  padding: 12px;
  flex-direction: column;
  gap: 2px;
  border-radius: 20px;
  background: var(--panel-strong);
  box-shadow: 0 30px 80px rgba(0, 0, 0, 0.55);
}

.mobile-panel__link {
  padding: 12px 14px;
  border-radius: 11px;
  font-size: 15px;
  font-weight: 500;
  color: #dbe2f2;
}

.mobile-panel__link:hover {
  background: rgba(255, 255, 255, 0.05);
}

.mobile-panel__cta {
  margin-top: 8px;
}

@media (max-width: 1120px) {
  .nav {
    display: none;
  }
  .header__actions {
    margin-left: auto;
  }
  .mobile-toggle {
    display: inline-grid;
  }
  .mobile-panel {
    display: flex;
  }
}

@media (max-width: 560px) {
  .brand__sub {
    display: none;
  }
  .version-chip {
    display: none;
  }
  .header__download span {
    display: none;
  }
  .header__download {
    padding: 9px 11px;
  }
}
</style>
