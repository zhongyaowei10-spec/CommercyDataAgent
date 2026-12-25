const { defineConfig } = require('@playwright/test');

// 顾客账号、资料、密码与地址簿的真实后端浏览器验收，需要先启动隔离应用。
module.exports = defineConfig({
  testDir: './tests/browser',
  testMatch: 'shop-account.spec.cjs',
  workers: 1,
  use: { headless: true, channel: process.env.COMMERCE_BROWSER_CHANNEL || 'chrome' },
});
