const { defineConfig } = require('@playwright/test');

// 独立前端端口，不启动后端；测试阻断全部 API 网络请求，防止模拟遗漏被真实服务掩盖。
module.exports = defineConfig({
  testDir: './tests/browser', testMatch: 'development.spec.cjs', workers: 1,
  timeout: 30000, reporter: 'list',
  use: { headless: true, channel: process.env.COMMERCE_BROWSER_CHANNEL || 'chrome', trace: 'retain-on-failure', actionTimeout: 7000 },
  webServer: [
    { command: 'node node_modules/vite/bin/vite.js --mode shop --host 127.0.0.1 --port 15173 --strictPort --bypass-lock', url: 'http://127.0.0.1:15173/shop/', reuseExistingServer: false },
    { command: 'node node_modules/vite/bin/vite.js --mode admin --host 127.0.0.1 --port 15174 --strictPort --bypass-lock', url: 'http://127.0.0.1:15174/admin/', reuseExistingServer: false },
  ],
});
