const { defineConfig } = require('@playwright/test');

module.exports = defineConfig({
  testDir: './tests/browser',
  testMatch: 'workspace.spec.cjs',
  workers: 1,
  use: {
    baseURL: 'http://127.0.0.1:5184',
    channel: process.env.COMMERCE_BROWSER_CHANNEL || 'chrome',
    headless: true,
  },
  webServer: {
    command: 'pnpm exec vite --mode admin --host 127.0.0.1 --port 5184 --strictPort',
    url: 'http://127.0.0.1:5184/admin/',
    reuseExistingServer: false,
  },
});
