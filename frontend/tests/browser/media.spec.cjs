const { test, expect } = require('@playwright/test');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18092';
const png = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAEElEQVR4XmMwTpsJRwzEcQDrIxMh7pn1qwAAAABJRU5ErkJggg==',
  'base64');

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function login(page, username) {
  await page.goto(base + '/admin/');
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('button', { name: '商品与库存', exact: true })).toBeVisible();
  await page.getByRole('button', { name: '商品与库存', exact: true }).click();
  await page.getByLabel('选择商品维护图片').selectOption('1');
}

test('真实上传、保存主图、公开读取与未关联图片清理', async ({ page, browser }) => {
  await login(page, 'admin');

  await page.getByLabel('选择图片文件').setInputFiles({ name: 'product.png', mimeType: 'image/png', buffer: png });
  await page.getByRole('button', { name: '上传图片', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('图片已上传但尚未关联');
  await expect(page.getByText('待关联')).toBeVisible();

  await page.getByRole('button', { name: '保存图片关联', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('图片关联已保存');
  await expect(page.locator('.primary-badge')).toHaveText('主图');
  await expect(page.getByText('已关联').first()).toBeVisible();

  const image = page.locator('img[alt^="商品图片 "]').first();
  const src = await image.getAttribute('src');
  expect(src).toMatch(/^\/api\/media\/\d+$/);
  const guest = await browser.newContext();
  const response = await guest.request.get(base + src);
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toContain('image/png');
  expect(response.headers()['x-content-type-options']).toBe('nosniff');
  expect(response.headers()['cache-control']).toBe('no-store');
  const other = await guest.request.get(base + src.replace(/\/(\d+)$/, '/999999'));
  expect(other.status()).toBe(404);
  await guest.close();

  await page.getByLabel('选择图片文件').setInputFiles({
    name: 'extra.png', mimeType: 'image/png', buffer: png,
  });
  await page.getByRole('button', { name: '上传图片', exact: true }).click();
  await expect(page.getByText('待关联')).toBeVisible();
  await page.getByRole('button', { name: '清理此图片', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('未关联图片已清理');
  await expect(page.getByRole('button', { name: '清理此图片', exact: true })).toHaveCount(0);
});

test('非法图片显示服务端错误且原关联未被破坏', async ({ page }) => {
  await login(page, 'admin');
  await page.getByLabel('选择图片文件').setInputFiles({
    name: 'fake.png', mimeType: 'image/png', buffer: Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"></svg>'),
  });
  await page.getByRole('button', { name: '上传图片', exact: true }).click();

  await expect(page.getByRole('alert')).toContainText('不支持 SVG');
  await expect(page.getByRole('button', { name: '保存图片关联', exact: true })).toBeVisible();
});

test('普通顾客不能调用管理端图片写入', async ({ browser }) => {
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(base + '/shop/');
  await page.getByLabel('用户名').fill('customer-a');
  await page.getByLabel('密码', { exact: true }).fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('region', { name: '账号资料' })).toBeVisible();

  const response = await context.request.post(base + '/api/admin/business/media');
  expect(response.status()).toBe(403);
  await context.close();
});
