const { defineConfig } = require('@playwright/test');

// 公开目录与商城页面的真实后端浏览器验收；需要先启动隔离应用与演示图片。
module.exports = defineConfig({
  testDir: './tests/browser',
  testMatch: 'catalog.spec.cjs',
  workers: 1,
  use: { headless: true, channel: process.env.COMMERCE_BROWSER_CHANNEL || 'chrome' },
});
