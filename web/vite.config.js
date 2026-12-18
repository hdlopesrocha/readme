import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

// Relative base so the built site works from any folder or static host, including
// https://hdlopesrocha.github.io/readme/ served from the gh-pages branch.
export default defineConfig({
  base: './',
  plugins: [vue()],
  server: { host: '0.0.0.0', port: 5173 },
  preview: { host: '0.0.0.0', port: 4173 },
  build: { target: 'es2022', outDir: 'dist', assetsInlineLimit: 4096 },
});
