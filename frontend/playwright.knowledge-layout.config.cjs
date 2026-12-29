const { defineConfig } = require('@playwright/test');
module.exports = defineConfig({
  testDir: './tests/browser',
  testMatch: 'knowledge-layout.spec.cjs',
  workers: 1,
  timeout: 30000,
  reporter: 'list',
  use: { headless: true, channel: process.env.COMMERCE_BROWSER_CHANNEL || 'chrome', actionTimeout: 7000, trace: 'retain-on-failure' },
});
