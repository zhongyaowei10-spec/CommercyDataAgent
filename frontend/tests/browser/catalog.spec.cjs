const { test, expect } = require('@playwright/test');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18093';
const stamp = Date.now().toString(36);
const skuCode = 'BROWSER-SKU-' + stamp;
let extraSkuId = null;

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function login(page, area, username) {
  await page.goto(`${base}/${area}/`);
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('region', { name: '选购商品' })).toBeVisible();
}

async function adminApi(page, method, path, body) {
  const csrf = await (await page.request.get(base + '/api/auth/csrf')).json();
  return page.request.fetch(base + path, {
    method,
    headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    data: body,
  });
}

test.beforeAll(async ({ browser }) => {
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(base + '/admin/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('button', { name: '商品与库存', exact: true })).toBeVisible();
  const created = await adminApi(page, 'POST', '/api/admin/business/skus', {
    code: skuCode, name: '棉麻收纳篮小号', specification: '小号', productId: 1,
    categoryId: 1, unitPrice: 99, status: 'ACTIVE', description: '',
  });
  expect(created.status()).toBe(200);
  extraSkuId = (await created.json()).id;
  const stocked = await adminApi(page, 'POST', '/api/admin/business/skus/' + extraSkuId + '/adjust', {
    quantity: 10, reason: 'REPLENISH', remark: '目录验收', key: 'catalog-it-' + stamp,
  });
  expect(stocked.status()).toBe(200);
  await context.close();
});

test.afterAll(async ({ browser }) => {
  if (extraSkuId === null) return;
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto(base + '/admin/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('button', { name: '商品与库存', exact: true })).toBeVisible();
  await adminApi(page, 'PUT', '/api/admin/business/skus/' + extraSkuId, {
    code: skuCode, name: '棉麻收纳篮小号', specification: '小号', productId: 1,
    categoryId: 1, unitPrice: 99, status: 'INACTIVE', description: '',
  });
  await context.close();
});

test('游客无需登录即可浏览和查看详情', async ({ page }) => {
  await page.goto(base + '/shop/index.html');
  const guest = page.getByRole('region', { name: '游客商品目录' });
  await expect(guest).toBeVisible();
  await expect(guest.getByText('棉麻收纳篮', { exact: true })).toBeVisible();

  await guest.getByLabel('游客搜索商品').fill('充电');
  await guest.getByRole('button', { name: '搜索', exact: true }).click();
  await expect(guest.getByText('桌面充电线', { exact: true })).toBeVisible();
  await expect(guest.getByText('棉麻收纳篮', { exact: true })).toHaveCount(0);

  await guest.getByRole('button', { name: /查看 .* 详情/ }).first().click();
  const detail = page.getByRole('dialog', { name: '游客商品详情' });
  await expect(detail).toContainText('¥');
  await expect(detail.getByRole('link', { name: '登录后购买' })).toHaveAttribute('href', /return=/);
});

test('游客可读公开目录与详情，不能写公开路径', async ({ browser }) => {
  const context = await browser.newContext();
  const categories = await context.request.get(base + '/api/public/catalog/categories');
  expect(categories.status()).toBe(200);
  expect(await categories.json()).toEqual(expect.arrayContaining([
    expect.objectContaining({ name: '家居' }), expect.objectContaining({ name: '数码' }),
  ]));

  const products = await context.request.get(base + '/api/public/catalog/products?keyword=%E6%94%B6%E7%BA%B3&offset=0&limit=12');
  expect(products.status()).toBe(200);
  const page = await products.json();
  expect(page.total).toBe(1);
  expect(page.items[0].name).toContain('收纳篮');
  expect(page.items[0].primaryImageUrl).toMatch(/^\/api\/media\/\d+$/);

  const detail = await context.request.get(base + '/api/public/catalog/products/1');
  expect(detail.status()).toBe(200);
  const product = await detail.json();
  expect(product.imageUrls.length).toBeGreaterThan(0);
  expect(product.skus.length).toBe(2);
  expect(JSON.stringify(product)).not.toContain('passwordHash');

  const write = await context.request.post(base + '/api/public/catalog/products');
  expect(write.status()).toBeGreaterThanOrEqual(400);
  await context.close();
});

test('搜索、分类与空结果由真实目录驱动', async ({ page }) => {
  await login(page, 'shop', 'customer-a');
  const section = page.getByRole('region', { name: '选购商品' });

  await page.getByLabel('搜索商品').fill('充电');
  await page.getByRole('button', { name: '搜索', exact: true }).click();
  await expect(section.getByText('桌面充电线', { exact: true })).toBeVisible();
  await expect(section.getByText('棉麻收纳篮', { exact: true })).toHaveCount(0);

  await page.getByLabel('搜索商品').fill('不存在的商品');
  await page.getByRole('button', { name: '搜索', exact: true }).click();
  await expect(section.getByText('没有符合条件的商品，请调整搜索或分类。')).toBeVisible();

  await page.getByLabel('搜索商品').fill('');
  await page.getByRole('button', { name: '搜索', exact: true }).click();
  await page.getByRole('button', { name: '家居', exact: true }).click();
  await expect(section.getByText('棉麻收纳篮', { exact: true })).toBeVisible();
  await expect(section.getByText('桌面充电线', { exact: true })).toHaveCount(0);
});

test('详情切换规格后按实际价格加入购物车', async ({ page }) => {
  await login(page, 'shop', 'customer-a');
  await page.getByRole('button', { name: '查看 棉麻收纳篮 详情' }).first().click();
  const dialog = page.getByRole('dialog', { name: '商品详情' });
  await expect(dialog).toContainText('¥99.00');

  await dialog.getByText('棉麻收纳篮小号').click();
  await dialog.getByRole('button', { name: '将所选规格加入购物车' }).click();

  await page.getByRole('button', { name: /购物车/ }).first().click();
  const cart = page.getByRole('dialog', { name: '购物车' });
  await expect(cart).toContainText('棉麻收纳篮小号');
});


test('小目录保持三栏首屏和标准商品卡，规格与个人信息按需显示', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await login(page, 'shop', 'customer-b');
  const csrf = await (await page.request.get(base + '/api/auth/csrf')).json();
  const existing = await (await page.request.get(base + '/api/customer/cart')).json();
  for (const line of existing) await page.request.delete(base + `/api/customer/cart/items/${line.id}?revision=${line.revision}`, { headers: { [csrf.headerName]: csrf.token } });
  await page.reload();
  await expect(page.getByRole('region', { name: '选购商品' })).toBeVisible();
  const catalog = page.getByRole('region', { name: '选购商品' });
  await expect(catalog.locator('.product-card')).toHaveCount(2);
  await expect(page.locator('dialog[open]')).toHaveCount(0);
  const card = catalog.locator('.product-card').filter({ hasText: '棉麻收纳篮' });
  await expect(card).toContainText('可售');
  const [first, second] = await catalog.locator('.product-card').evaluateAll(cards =>
    cards.map(card => card.getBoundingClientRect().toJSON()));
  const bounds = await catalog.boundingBox();
  expect(first.y).toBeCloseTo(second.y);
  expect(first.width).toBeCloseTo(second.width, 1);
  expect(first.right).toBeLessThan(second.x);
  expect(first.x).toBeCloseTo(bounds.x);
  expect(first.width * 5 + (second.x - first.right) * 4).toBeCloseTo(bounds.width, 0);
  const categories = await page.getByRole('navigation', { name: '商品分类', exact: true }).boundingBox();
  const hero = await page.locator('.hero').boundingBox();
  const account = await page.locator('.shortcuts').boundingBox();
  expect(categories.x + categories.width).toBeLessThan(hero.x);
  expect(hero.x + hero.width).toBeLessThan(account.x);
  expect(hero.y + hero.height).toBeCloseTo(account.y + account.height, 0);
  await card.getByRole('button', { name: /选择规格/ }).click();
  const spec = page.getByRole('dialog', { name: '选择商品规格' });
  await expect(spec.getByRole('radio')).toHaveCount(2);
  await page.keyboard.press('Escape');
  expect(await (await page.request.get(base + '/api/customer/cart')).json()).toHaveLength(0);
  await card.getByRole('button', { name: /选择规格/ }).click();
  await spec.getByRole('button', { name: '确认添加 1 件' }).click();
  await expect(spec).not.toBeVisible();
  const lines = await (await page.request.get(base + '/api/customer/cart')).json();
  expect(lines).toHaveLength(1);
  expect(lines[0].quantity).toBe(1);
  await page.getByRole('button', { name: /^收货地址/ }).click();
  await expect(page.getByRole('region', { name: '收货地址' })).toBeVisible();
  await page.getByRole('button', { name: '关闭收货地址' }).click();
  await page.getByRole('button', { name: /^账户设置/ }).click();
  await expect(page.getByRole('dialog', { name: '账户设置' })).toBeVisible();
  await page.keyboard.press('Escape');
  for (const width of [1440, 768, 390, 320]) {
    await page.setViewportSize({ width, height: 900 });
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
    if (width <= 390) {
      const cards = catalog.locator('.product-card');
      const left = await cards.first().boundingBox();
      const right = await cards.last().boundingBox();
      expect(right.y).toBeCloseTo(left.y);
      expect(right.x).toBeGreaterThan(left.x + left.width);
    }
  }
  const cleanupCsrf = await (await page.request.get(base + '/api/auth/csrf')).json();
  for (const line of lines) await page.request.delete(base + `/api/customer/cart/items/${line.id}?revision=${line.revision}`, { headers: { [cleanupCsrf.headerName]: cleanupCsrf.token } });
});

test('按商品卡片渲染、推荐轮播与详情多图兼容', async ({ page }) => {
  await login(page, 'shop', 'customer-a');
  const detailRequests = [];
  page.on('request', request => {
    if (/\/api\/public\/catalog\/products\/\d+/.test(request.url())) detailRequests.push(request.url());
  });
  await page.reload();
  const section = page.getByRole('region', { name: '选购商品' });
  await expect(section).toBeVisible();
  const cards = await section.locator('.product-card').count();
  expect(cards).toBeGreaterThan(0);
  expect(detailRequests).toHaveLength(0);
  await expect(section.getByText(/共 \d+ 件商品/)).toBeVisible();
  await expect(section.locator('.product-card').first()).toContainText('起');

  const dots = page.locator('.slide-dot');
  expect(await dots.count()).toBeLessThanOrEqual(5);
  if (await dots.count() > 1) {
    const before = await page.locator('.slide-dot[aria-pressed=true]').getAttribute('aria-label');
    await expect(page.locator('.slide-dot[aria-pressed=true]')).not.toHaveAttribute('aria-label', before, { timeout: 6500 });
    await page.getByRole('button', { name: '暂停' }).click();
    const paused = await page.locator('.slide-dot[aria-pressed=true]').getAttribute('aria-label');
    await page.waitForTimeout(4500);
    expect(await page.locator('.slide-dot[aria-pressed=true]').getAttribute('aria-label')).toBe(paused);
  }
  await page.getByRole('button', { name: '查看 棉麻收纳篮 详情' }).first().click();
  const dialog = page.getByRole('dialog', { name: '商品详情' });
  await expect(dialog.locator('.detail-images img').first()).toBeVisible();
});
