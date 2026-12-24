import { defineConfig, devices } from '@playwright/test';

// The tests drive the production build in a real browser and answer the API calls
// themselves (see e2e/api.js), so they need no backend.
export default defineConfig({
  testDir: 'e2e',
  forbidOnly: Boolean(process.env.CI),
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['github'], ['html', { open: 'never' }]] : 'list',
  use: { baseURL: 'http://localhost:4173', trace: 'retain-on-failure' },
  projects: [{ name: 'chromium', use: devices['Desktop Chrome'] }],
  webServer: {
    command: 'npm run build -- --outDir dist-e2e && npm run preview -- --outDir dist-e2e --port 4173 --strictPort',
    url: 'http://localhost:4173',
    reuseExistingServer: false,
    timeout: 120_000,
    env: {
      VITE_API_URL: 'http://localhost:8080',
      VITE_STRIPE_PUBLISHABLE_KEY: 'pk_test_e2e',
      VITE_RECAPTCHA_SITE_KEY: 'e2e',
      VITE_GOOGLE_CLIENT_ID: 'e2e',
    },
  },
});
