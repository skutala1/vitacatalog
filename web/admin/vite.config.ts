import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5174,
    strictPort: true,
    // Vite lets pages from other local ports read answers by default. The storefront has no business here.
    cors: false,
    // No other page may show this site in a frame and trick staff into clicking. A real host has to set this too.
    headers: { 'Content-Security-Policy': "frame-ancestors 'none'" },
    // The browser only talks to this origin, so the admin server needs no CORS rules (ADR 0013).
    proxy: { '/api': 'http://127.0.0.1:8091' },
  },
  test: { environment: 'jsdom' },
});
