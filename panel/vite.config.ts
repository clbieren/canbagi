import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

const API_TARGET = process.env.VITE_API_TARGET || 'http://127.0.0.1:8080';

// Faz 4 B5: Sıkı güvenlik başlıkları (üretim/preview için inline script YOK, OSM karoları açıkça izinli)
const SECURITY_HEADERS = {
  'Content-Security-Policy':
    "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; " +
    "img-src 'self' data: blob: https://tile.openstreetmap.org https://*.tile.openstreetmap.org; " +
    "connect-src 'self' https://tile.openstreetmap.org https://*.tile.openstreetmap.org; " +
    "worker-src 'self' blob:; frame-ancestors 'none'; base-uri 'self'; form-action 'self'",
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'strict-origin-when-cross-origin'
};

// Yalnızca Vite dev sunucusu (5173): @vitejs/plugin-react HMR preamble inline script ve WebSocket izinli
const DEV_SECURITY_HEADERS = {
  ...SECURITY_HEADERS,
  'Content-Security-Policy':
    "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
    "img-src 'self' data: blob: https://tile.openstreetmap.org https://*.tile.openstreetmap.org; " +
    "connect-src 'self' ws: wss: https://tile.openstreetmap.org https://*.tile.openstreetmap.org; " +
    "worker-src 'self' blob:; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"
};

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    headers: DEV_SECURITY_HEADERS,
    proxy: {
      '/v1': {
        target: API_TARGET,
        changeOrigin: true
      }
    }
  },
  preview: {
    port: 4173,
    headers: SECURITY_HEADERS,
    proxy: {
      '/v1': {
        target: API_TARGET,
        changeOrigin: true
      }
    }
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    coverage: {
      provider: 'v8',
      reporter: ['text', 'json-summary'],
      include: ['src/**/*.{ts,tsx}'],
      exclude: ['src/main.tsx', 'src/test/**']
    }
  }
});
