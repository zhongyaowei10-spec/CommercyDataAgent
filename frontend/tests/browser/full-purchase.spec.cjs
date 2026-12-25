const { test, expect } = require('@playwright/test');
const fs = require('node:fs');
const path = require('node:path');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18095';
const username = 'demo-buyer-' + Date.now().toString(36);
const password = 'Commerce123!';
const evidencePath = path.resolve(__dirname, '../../../reports/2026-12-23-7.1-full-purchase.json');

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

function shanghaiToday() {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai' }).format(new Date());
}

async function dashboard(page) {
  const today = shanghaiToday();
  const response = await page.request.get(
    base + `/api/admin/analytics/dashboard?startDate=${today}&endDate=${today}`);
  expect(response.ok()).toBeTruthy();
  return response.json();
}

async function createOrder(page, addressFilled) {
  const opened = page.locator('dialog[open]');
  if (await opened.count()) await opened.locator('header button').click();
  for (const name of ['棉麻收纳篮', '棉麻收纳篮', '桌面充电线']) {
    await page.getByRole('button', { name: name + ' 选择规格' }).click();
    await page.getByRole('button', { name: '确认添加 1 件' }).click();
  }
  await page.getByRole('button', { name: /购物车/ }).first().click();
  await page.getByRole('button', { name: '去结算' }).click();
  if (!addressFilled) {
    await page.getByLabel('收货人').fill('张小橙');
    await page.getByLabel('联系电话').fill('13800138000');
    await page.getByLabel('详细地址').fill('深圳市南山区科技园 1 号');
  }
  await expect(page.getByRole('region', { name: '结算' }).getByText(/^合计 ¥/)).toHaveText('合计 ¥318.00');
  await page.getByRole('button', { name: '提交订单' }).click();
  const detail = page.getByRole('region', { name: '订单详情' });
  await expect(detail).toContainText('待支付 · ¥318.00');
  await expect(detail).toContainText('棉麻收纳篮');
  await expect(detail).toContainText('桌面充电线');
  const number = (await detail.getByText(/^订单号 /).innerText()).slice('订单号 '.length);
  return { detail, number };
}

test('完整购买、支付、发货、收货、独立退款与经营对账', async ({ browser }) => {
  test.setTimeout(120000);
  const adminCtx = await browser.newContext();
  const admin = await adminCtx.newPage();
  await admin.goto(base + '/admin/');
  await admin.getByLabel('用户名').fill('admin');
  await admin.getByLabel('密码').fill('CommerceDemo123!');
  await admin.getByRole('button', { name: '登录', exact: true }).click();
  await expect(admin.getByRole('button', { name: '商品与库存', exact: true })).toBeVisible();
  const baseline = await dashboard(admin);

  const context = await browser.newContext();
  const page = await context.newPage();
  const steps = [];

  // 游客搜索与详情
  await page.goto(base + '/shop/index.html');
  await page.getByLabel('游客搜索商品').fill('收纳');
  await page.getByRole('button', { name: '搜索', exact: true }).click();
  await expect(page.getByRole('region', { name: '游客商品目录' }).getByText('棉麻收纳篮', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: /查看 .* 详情/ }).first().click();
  await expect(page.getByRole('dialog', { name: '游客商品详情' })).toContainText('¥129.00');
  await page.getByRole('link', { name: '登录后购买' }).click();
  steps.push('游客搜索、查看详情并进入注册登录');

  // 注册并登录
  await page.getByRole('button', { name: '注册顾客账号' }).click();
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('昵称（选填）').fill('演示顾客');
  await page.getByLabel('密码', { exact: true }).fill(password);
  await page.getByRole('button', { name: '注册', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('注册成功');
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('密码', { exact: true }).fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await page.getByRole('button', { name: /^收货地址/ }).click();
  await expect(page.getByRole('region', { name: '收货地址' })).toBeVisible();
  steps.push('注册顾客账号并登录，返回商城');

  // 地址与首笔 ¥318 订单
  const book = page.getByRole('region', { name: '收货地址' });
  await book.getByRole('button', { name: '新增地址' }).click();
  await book.getByLabel('收货人').fill('张小橙');
  await book.getByLabel('联系电话').fill('13800138000');
  await book.getByLabel('详细地址').fill('深圳市南山区科技园 1 号');
  await book.getByRole('button', { name: '保存地址' }).click();
  await expect(book.getByText('默认')).toBeVisible();
  steps.push('新增本人默认地址');

  const paid = await createOrder(page, false);
  await paid.detail.getByRole('button', { name: '模拟支付' }).click();
  await expect(paid.detail).toContainText('待发货');
  steps.push(`订单 ${paid.number} 预览 ¥318/零运费、幂等提交并模拟支付`);

  // 后台发货
  await admin.getByLabel('筛选顾客账号').fill(username);
  await admin.getByRole('button', { name: '查询', exact: true }).click();
  await admin.getByRole('button', { name: paid.number }).click();
  const management = admin.getByRole('region', { name: '履约详情' });
  await management.getByLabel('承运商').fill('演示物流');
  await management.getByLabel('运单号').fill('DEMO-TRACK-001');
  await management.getByRole('button', { name: '确认发货' }).click();
  await expect(management).toContainText('已发货');
  steps.push(`后台筛选 ${username} 并发货 ${paid.number}`);

  // 顾客收货
  await page.getByRole('region', { name: '我的订单' }).getByRole('button', { name: paid.number }).click();
  await expect(paid.detail).toContainText('DEMO-TRACK-001');
  await paid.detail.getByRole('button', { name: '确认收货' }).click();
  await expect(paid.detail).toContainText('已完成');
  steps.push('顾客确认收货，首笔订单完成');

  // 独立退款订单
  const refunded = await createOrder(page, true);
  await refunded.detail.getByRole('button', { name: '模拟支付' }).click();
  await expect(refunded.detail).toContainText('待发货');
  await refunded.detail.getByLabel('退款申请原因').fill('演示整单退款');
  await refunded.detail.getByRole('button', { name: '申请整单退款' }).click();
  await expect(refunded.detail).toContainText('退款待审核');
  await admin.getByRole('button', { name: '查询', exact: true }).click();
  await admin.getByRole('button', { name: refunded.number }).click();
  await management.getByLabel('审核说明').fill('演示整单退款');
  await management.getByRole('button', { name: '批准退款' }).click();
  await management.getByRole('button', { name: '模拟退款' }).click();
  await expect(management).toContainText('已退款');
  await expect(management).toContainText('退款 ¥318.00');
  steps.push(`独立订单 ${refunded.number} 审核通过并模拟整单退款 ¥318`);

  const after = await dashboard(admin);
  const delta = {
    paidAmount: after.metrics.paidAmount - baseline.metrics.paidAmount,
    paidOrders: after.metrics.paidOrders - baseline.metrics.paidOrders,
    quantity: after.metrics.quantity - baseline.metrics.quantity,
    refundAmount: after.metrics.refundAmount - baseline.metrics.refundAmount,
  };
  expect(delta.paidAmount).toBe(636);
  expect(delta.paidOrders).toBe(2);
  expect(delta.quantity).toBe(6);
  expect(delta.refundAmount).toBe(318);
  steps.push('经营看板当日增量对账：实付 +¥636/2 单/6 件，退款 +¥318');

  const stock = await (await admin.request.get(base + '/api/public/catalog/products/1')).json();
  expect(stock.skus[0].availableQuantity).toBe(18);
  const stock2 = await (await admin.request.get(base + '/api/public/catalog/products/2')).json();
  expect(stock2.skus[0].availableQuantity).toBe(19);
  steps.push('库存从 20/20 经两次支付扣减 4/2 件与一次整单退款回补 2/1 件，最终 18/19，仅回补一次');

  fs.mkdirSync(path.dirname(evidencePath), { recursive: true });
  fs.writeFileSync(evidencePath, JSON.stringify({
    date: shanghaiToday(), username, base, steps,
    paidOrder: paid.number, refundOrder: refunded.number,
    baseline: baseline.metrics, after: after.metrics, delta,
    stockAfter: { sku1: stock.skus[0].availableQuantity, sku2: stock2.skus[0].availableQuantity },
  }, null, 2));

  await context.close();
  await adminCtx.close();
});
