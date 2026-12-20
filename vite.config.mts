import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// In development the API (node server.js on :3000) is proxied, live updates (SSE) included.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: { '/api': { target: 'http://127.0.0.1:3000', changeOrigin: false } }
  },
  build: { outDir: 'dist', sourcemap: false }
});
