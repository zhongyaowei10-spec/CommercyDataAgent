const { test, expect } = require('@playwright/test');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18082';

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function signIn(page) {
  await page.goto(`${base}/shop/`);
  await page.getByLabel('用户名').fill('customer-a');
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('region', { name: '选购商品' })).toBeVisible();
}

test('SHOP-03 加入购物车、抽屉加数量、Esc 关闭', async ({ page }) => {
  await signIn(page);
  await clearCart(page);
  await page.reload();
  await page.getByRole('button', { name: '棉麻收纳篮 加入购物车' }).click();
  await page.getByRole('button', { name: '确认添加 1 件' }).click();

  await page.getByRole('button', { name: /购物车/ }).first().click();
  const dialog = page.getByRole('dialog', { name: '购物车' });
  await expect(dialog).toBeVisible();
  await expect(dialog).toContainText('棉麻收纳篮');

  const items = await (await page.request.get(base + '/api/customer/cart')).json();
  const unit = items[0].confirmedUnitPrice;
  expect(unit).toBeGreaterThan(0);
  await expect(dialog).toContainText(`¥${unit.toFixed(2)}`);
  await dialog.getByRole('button', { name: '增加 棉麻收纳篮 数量' }).click();
  await expect(dialog.locator('.num').last()).toHaveText(`¥${(unit * 2).toFixed(2)}`);

  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
});

async function clearCart(page) {
  const csrfResponse = await page.request.get(base + '/api/auth/csrf');
  expect(csrfResponse.ok()).toBeTruthy();
  const csrf = await csrfResponse.json();
  const itemsResponse = await page.request.get(base + '/api/customer/cart');
  expect(itemsResponse.ok()).toBeTruthy();
  const items = await itemsResponse.json();
  for (const item of items) {
    const removed = await page.request.delete(base + `/api/customer/cart/items/${item.id}?revision=${item.revision}`,
      { headers: { [csrf.headerName]: csrf.token } });
    expect(removed.ok()).toBeTruthy();
  }
}

test('持久购物车跨刷新与重新登录恢复，且按账号隔离', async ({ page }) => {
  await signIn(page);
  await clearCart(page);
  await page.reload();
  await page.getByRole('button', { name: '棉麻收纳篮 加入购物车' }).click();
  await page.getByRole('button', { name: '确认添加 1 件' }).click();
  await expect(page.locator('.cart')).toContainText('1');
  await page.keyboard.press('Escape');
  await page.reload();
  await expect(page.locator('.cart')).toContainText('1');

  await page.getByRole('button', { name: '退出登录' }).click();
  await expect(page.getByLabel('用户名')).toBeVisible();
  await signIn(page);
  await expect(page.locator('.cart')).toContainText('1');

  await page.getByRole('button', { name: '退出登录' }).click();
  await expect(page.getByLabel('用户名')).toBeVisible();
  await page.getByLabel('用户名').fill('customer-b');
  await page.getByLabel('密码', { exact: true }).fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('region', { name: '选购商品' })).toBeVisible();
  await expect(page.locator('.cart .badge')).toHaveCount(0);
  await clearCart(page);
});
