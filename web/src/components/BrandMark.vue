<script setup>
defineProps({
  size: { type: Number, default: 36 },
});
</script>

<template>
  <svg :width="size" :height="size" viewBox="0 0 64 64" fill="none" aria-hidden="true" class="brand-mark">
    <rect width="64" height="64" rx="15" fill="#0d1526" />
    <rect x="0.75" y="0.75" width="62.5" height="62.5" rx="14.25" fill="none" stroke="#f2c879" stroke-opacity="0.4" stroke-width="1.5" />
    <path d="M19 12h18l9 9v31a3 3 0 0 1-3 3H19a3 3 0 0 1-3-3V15a3 3 0 0 1 3-3Z" fill="#f6ecd6" />
    <path d="M37 12v9h9" fill="#e4c78f" />
    <path d="M22.5 28h17M22.5 33.5h17M22.5 39h11" stroke="#182238" stroke-opacity="0.55" stroke-width="2.2" stroke-linecap="round" />
    <circle cx="44.5" cy="45" r="9.5" fill="#5bd6c8" />
    <path d="M42 41.2v7.6l6.2-3.8Z" fill="#062a28" />
    <path d="M56 25.5c2.6 2.6 2.6 6.4 0 9M59.5 21c5 5 5 13 0 18" fill="none" stroke="#5bd6c8" stroke-width="2.2" stroke-linecap="round" stroke-opacity="0.85" />
  </svg>
</template>

<style scoped>
.brand-mark {
  display: block;
  flex: none;
  border-radius: 12px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.35);
}
</style>
