import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    // The browser only talks to this origin, so the BFF needs no CORS rules (ADR 0013).
    proxy: { '/api': 'http://127.0.0.1:8090' },
  },
  test: { environment: 'jsdom' },
});
