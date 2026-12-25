const { test, expect } = require('@playwright/test');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18082';

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function signIn(page, area, username) {
  await page.goto(`${base}/${area}/`);
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('region', { name: area === 'shop' ? '选购商品' : '履约订单' })).toBeVisible();
}

async function prepareCart(page, quantities) {
  // 交易场景通过真实接口准备数量；页面加购交互由目录及购物车用例单独覆盖。
  const csrf = await (await page.request.get(base + '/api/auth/csrf')).json();
  const headers = { [csrf.headerName]: csrf.token };
  const existing = await (await page.request.get(base + '/api/customer/cart')).json();
  for (const line of existing) {
    expect((await page.request.delete(base + `/api/customer/cart/items/${line.id}?revision=${line.revision}`, { headers })).ok()).toBeTruthy();
  }
  for (const [skuId, quantity] of quantities) {
    expect((await page.request.post(base + '/api/customer/cart', { headers, data: { skuId, quantity } })).ok()).toBeTruthy();
  }
  await page.reload();
  await page.getByRole('button', { name: '购物车', exact: true }).click();
  await page.getByRole('button', { name: '去结算' }).click();
}

async function checkout(page) {
  await prepareCart(page, [[1, 2], [2, 1]]);
  await fillAddress(page);
  await page.getByRole('button', { name: '提交订单' }).click();
  const detail = page.getByRole('region', { name: '订单详情' });
  await expect(detail).toContainText('待支付');
  return detail;
}

async function fillAddress(page) {
  await page.getByLabel('收货人').fill('浏览器验收顾客');
  await page.getByLabel('联系电话').fill('13800000000');
  await page.getByLabel('详细地址').fill('测试路 12 号');
}

test('SHOP-01 顾客购买两种 SKU 并查看 ¥318 待支付订单', async ({ page }) => {
  await signIn(page, 'shop', 'customer-a');
  const detail = await checkout(page);
  await expect(detail).toContainText('¥318.00');
  await expect(detail).toContainText('棉麻收纳篮');
  await expect(detail).toContainText('桌面充电线');
  await expect(detail).toContainText('测试路 12 号');
  await detail.getByRole('button', { name: '关闭订单' }).click();
  await expect(detail).toContainText('已关闭');
});

test('SHOP-02 选中的商品售罄后还能提交其余商品', async ({ page, browser }) => {
  await signIn(page, 'shop', 'customer-a');
  await prepareCart(page, [[1, 2], [2, 1]]);
  const product = await (await page.request.get(base + '/api/public/catalog/products/2')).json();
  const available = product.skus.find(sku => sku.skuId === 2).availableQuantity;
  await fillAddress(page);

  const second = await browser.newContext();
  try {
    const otherShop = await second.newPage();
    await signIn(otherShop, 'shop', 'customer-b');
    await prepareCart(otherShop, [[2, available]]);
    await fillAddress(otherShop);
    await otherShop.getByRole('button', { name: '提交订单' }).click();
    const otherOrder = otherShop.getByRole('region', { name: '订单详情' });
    await expect(otherOrder).toContainText('待支付');

    await page.getByRole('button', { name: '提交订单' }).click();
    await expect(page.getByRole('alert')).toContainText('库存不足');
    await expect(page.getByText('合计 ¥258.00')).toBeVisible();
    await page.getByRole('button', { name: '提交订单' }).click();
    const reducedOrder = page.getByRole('region', { name: '订单详情' });
    await expect(reducedOrder).toContainText('待支付 · ¥258.00');
    await reducedOrder.getByRole('button', { name: '关闭订单' }).click();
    await otherOrder.getByRole('button', { name: '关闭订单' }).click();
    await expect(otherOrder).toContainText('已关闭');
  } finally {
    await second.close();
  }
});

async function orderNumber(detail) {
  const label = detail.getByText(/^订单号 /);
  return (await label.innerText()).slice('订单号 '.length);
}

test('SHOP-05–07 两笔订单分别完成收货和整单退款', async ({ page, browser }) => {
  await signIn(page, 'shop', 'customer-a');
  const shipped = await checkout(page);
  const shippedNumber = await orderNumber(shipped);
  await shipped.getByRole('button', { name: '模拟支付' }).click();
  await expect(shipped).toContainText('待发货');

  const operations = await browser.newContext();
  try {
    const admin = await operations.newPage();
    await signIn(admin, 'admin', 'operator-a');
    const orderList = admin.getByRole('region', { name: '履约订单' });
    await orderList.getByRole('button', { name: shippedNumber }).click();
    const management = admin.getByRole('region', { name: '履约详情' });
    await management.getByLabel('承运商').fill('演示物流');
    await management.getByLabel('运单号').fill('PLAYWRIGHT-1001');
    await management.getByRole('button', { name: '确认发货' }).click();
    await expect(management).toContainText('已发货');

    await page.getByRole('region', { name: '我的订单' }).getByRole('button', { name: shippedNumber }).click();
    await expect(shipped).toContainText('PLAYWRIGHT-1001');
    await shipped.getByRole('button', { name: '确认收货' }).click();
    await expect(shipped).toContainText('已完成');

    const refund = await checkout(page);
    const refundNumber = await orderNumber(refund);
    await refund.getByRole('button', { name: '模拟支付' }).click();
    await refund.getByLabel('退款申请原因').fill('重复购买');
    await refund.getByRole('button', { name: '申请整单退款' }).click();
    await expect(refund).toContainText('退款待审核');

    await admin.reload();
    await orderList.getByRole('button', { name: refundNumber }).click();
    await management.getByLabel('审核说明').fill('验收通过');
    await management.getByRole('button', { name: '批准退款' }).click();
    await management.getByRole('button', { name: '模拟退款' }).click();
    await expect(management).toContainText('已退款');
    await expect(management).toContainText('operator-a');
    await expect(management).toContainText('退款 ¥318.00');

    await page.getByRole('region', { name: '我的订单' }).getByRole('button', { name: refundNumber }).click();
    await expect(refund).toContainText('已退款');
    await expect(refund).toContainText('¥318.00');
  } finally {
    await operations.close();
  }
});
