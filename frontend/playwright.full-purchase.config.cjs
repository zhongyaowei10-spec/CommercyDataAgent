const { defineConfig } = require('@playwright/test');

module.exports = defineConfig({
  testDir: './tests/browser',
  testMatch: 'full-purchase.spec.cjs',
  workers: 1,
  use: { headless: true, channel: process.env.COMMERCE_BROWSER_CHANNEL || 'chrome' },
});
