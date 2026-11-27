import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './e2e',
  timeout: 45_000,
  use: {
    baseURL: process.env.PANEL_BASE_URL || 'http://127.0.0.1:4173',
    viewport: { width: 1280, height: 800 }
  }
});
