const { test, expect } = require('@playwright/test');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18094';
test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function apiPut(page, path, body) {
  const csrf = await (await page.request.get(base + '/api/auth/csrf')).json();
  return page.request.put(base + path, {
    headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    data: body,
  });
}

test('加购后变价必须显式确认才能按新价提交订单', async ({ browser }) => {
  test.setTimeout(60000);
  const adminCtx = await browser.newContext();
  const admin = await adminCtx.newPage();
  await admin.goto(base + '/admin/');
  await admin.getByLabel('用户名').fill('admin');
  await admin.getByLabel('密码').fill('CommerceDemo123!');
  await admin.getByRole('button', { name: '登录', exact: true }).click();
  await expect(admin.getByRole('button', { name: '商品与库存', exact: true })).toBeVisible();
  const context = await browser.newContext();
  const page = await context.newPage();
  try {
    await page.goto(base + '/shop/');
    await page.getByLabel('用户名').fill('customer-a');
    await page.getByLabel('密码').fill('CommerceDemo123!');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await expect(page.getByRole('region', { name: '选购商品' })).toBeVisible();

    const csrf = await (await page.request.get(base + '/api/auth/csrf')).json();
    const existing = await (await page.request.get(base + '/api/customer/cart')).json();
    for (const item of existing) {
      await page.request.delete(base + `/api/customer/cart/items/${item.id}?revision=${item.revision}`,
        { headers: { [csrf.headerName]: csrf.token } });
    }
    await page.reload();
    await page.getByRole('button', { name: '棉麻收纳篮 加入购物车' }).click();
    await page.getByRole('button', { name: '确认添加 1 件' }).click();

    const changed = await apiPut(admin, '/api/admin/business/skus/1', {
      code: 'HOME-01', name: '棉麻收纳篮', specification: '', productId: 1,
      categoryId: 1, unitPrice: 139, status: 'ACTIVE', description: '',
    });
    expect(changed.status()).toBe(200);
    await page.reload();

    await page.getByRole('button', { name: /购物车/ }).first().click();
    await page.getByRole('button', { name: '去结算' }).click();
    await page.getByLabel('收货人').fill('浏览器验收顾客');
    await page.getByLabel('联系电话').fill('13800000000');
    await page.getByLabel('详细地址').fill('测试路 12 号');
    await page.getByRole('button', { name: '提交订单' }).click();

    await expect(page.getByRole('alert')).toContainText('商品售价已变化');
    await expect(page.getByRole('alert')).toContainText('139.00');
    await page.getByRole('button', { name: '确认当前价并重新预览' }).click();

    const detail = page.getByRole('region', { name: '订单详情' });
    await expect(detail).toContainText('待支付 · ¥139.00');
    await detail.getByRole('button', { name: '关闭订单' }).click();
    await expect(detail).toContainText('已关闭');
  } finally {
    await apiPut(admin, '/api/admin/business/skus/1', {
      code: 'HOME-01', name: '棉麻收纳篮', specification: '', productId: 1,
      categoryId: 1, unitPrice: 129, status: 'ACTIVE', description: '',
    });
    await context.close();
    await adminCtx.close();
  }
});
