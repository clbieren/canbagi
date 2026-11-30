import { defineConfig, type UserConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

const nodeEnv = (globalThis as { process?: { env?: Record<string, string | undefined> } }).process?.env;
const API_TARGET = nodeEnv?.VITE_API_TARGET || 'http://127.0.0.1:8080';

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

const TILE_PROXY = {
  target: 'https://tile.openstreetmap.org',
  changeOrigin: true,
  rewrite: (path: string) => path.replace(/^\/tiles/, ''),
  headers: {
    'User-Agent': 'CanBagi-Panel/0.4 (local-test)',
    Referer: ''
  }
};

export default defineConfig({
  plugins: [react()] as unknown as UserConfig['plugins'],
  server: {
    port: 5173,
    headers: DEV_SECURITY_HEADERS,
    proxy: {
      '/v1': {
        target: API_TARGET,
        changeOrigin: true
      },
      '/tiles': TILE_PROXY
    }
  },
  preview: {
    port: 4173,
    headers: SECURITY_HEADERS,
    proxy: {
      '/v1': {
        target: API_TARGET,
        changeOrigin: true
      },
      '/tiles': TILE_PROXY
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
