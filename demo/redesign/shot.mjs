import { chromium } from '@playwright/test';

const dir = 'C:/Users/wodoux/.codex/worktrees/1e09/CommerceDataAgent/demo/redesign/screens';
const base = 'http://127.0.0.1:4180/';

const browser = await chromium.launch({ channel: 'chrome' });
const page = await browser.newPage({ viewport: { width: 1440, height: 940 }, deviceScaleFactor: 2 });

await page.goto(base + '#shop', { waitUntil: 'networkidle' });
await page.waitForTimeout(400);
await page.screenshot({ path: dir + '/shop-top.png' });
await page.screenshot({ path: dir + '/shop-full.png', fullPage: true });

await page.click('[data-add="1"]');
await page.click('#close-cart');
await page.click('[data-add="6"]');
await page.waitForTimeout(350);
await page.screenshot({ path: dir + '/shop-cart.png' });
await page.click('#close-cart');

await page.goto(base + '#admin', { waitUntil: 'networkidle' });
await page.waitForTimeout(400);
await page.screenshot({ path: dir + '/admin-top.png' });
await page.screenshot({ path: dir + '/admin-full.png', fullPage: true });

await page.click('[data-panel="agent"]');
await page.waitForTimeout(300);
await page.click('[data-q="只看家居"]');
await page.waitForTimeout(300);
await page.screenshot({ path: dir + '/admin-agent.png' });

await page.click('[data-panel="knowledge"]');
await page.waitForTimeout(300);
await page.screenshot({ path: dir + '/admin-knowledge.png' });

await page.click('[data-panel="fulfillment"]');
await page.waitForTimeout(300);
await page.screenshot({ path: dir + '/admin-fulfillment.png' });

await page.setViewportSize({ width: 1180, height: 860 });
await page.goto(base + '#shop', { waitUntil: 'networkidle' });
await page.waitForTimeout(300);
await page.screenshot({ path: dir + '/shop-1180.png' });

await browser.close();
console.log('shots done');
