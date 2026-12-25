const { defineConfig } = require('@playwright/test');

// 商品图片的真实后端浏览器验收，需要先启动隔离应用并配置 COMMERCE_MEDIA_DIRECTORY。
module.exports = defineConfig({
  testDir: './tests/browser',
  testMatch: 'media.spec.cjs',
  workers: 1,
  use: { headless: true, channel: process.env.COMMERCE_BROWSER_CHANNEL || 'chrome' },
});
