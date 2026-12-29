const { test, expect } = require('@playwright/test');

async function offline(page) {
  const apiRequests = [];
  const errors = [];
  page.on('pageerror', failure => errors.push(failure.message));
  await page.route('**/api/**', route => { apiRequests.push(route.request().url()); return route.abort(); });
  return () => { expect(apiRequests).toEqual([]); expect(errors).toEqual([]); };
}
async function login(page, area) {
  await page.goto(`http://127.0.0.1:${area === 'shop' ? '15173/shop/' : '15174/admin/'}`);
  await expect(page.getByRole('button', { name: '登录', exact: true })).toBeEnabled();
  await page.getByLabel('用户名', { exact: true }).fill('Admin');
  await page.getByLabel('密码', { exact: true }).fill('1234');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('complementary', { name: '开发模拟环境' })).toBeVisible();
}

test('无后端商城登录、商品规格、购物车结算、支付、刷新及重置', async ({ page }) => {
  const verify = await offline(page);
  await login(page, 'shop');
  await expect(page.getByText('陶瓷马克杯', { exact: true }).first()).toBeVisible();
  await page.getByRole('button', { name: '查看 陶瓷马克杯 详情', exact: true }).click();
  await page.getByRole('button', { name: '将所选规格加入购物车' }).click();
  await expect(page.getByRole('button', { name: '将所选规格加入购物车' })).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole('complementary', { name: '开发模拟环境' })).toBeVisible();
  // 通过页面真实客户端生成的本地数据验证加入购物车持久化，继续 UI 结算。
  const cart = await page.evaluate(() => JSON.parse(localStorage.getItem('commerce-development-business:v1')).cart);
  expect(cart).toHaveLength(1);
  await page.getByRole('button', { name: /购物车/ }).first().click();
  await page.getByRole('button', { name: /去结算|结算所选|前往结算/ }).click();
  await page.getByRole('button', { name: '提交订单', exact: true }).click();
  await page.getByRole('button', { name: '模拟支付', exact: true }).click();
  await expect(page.getByRole('region', { name: '订单详情', exact: true })).toContainText('待发货');
  await page.getByRole('button', { name: '关闭我的订单', exact: true }).click();
  page.once('dialog', dialog => dialog.accept());
  await page.getByRole('button', { name: '重置模拟数据', exact: true }).click();
  await expect.poll(() => page.evaluate(() => JSON.parse(localStorage.getItem('commerce-development-business:v1'))?.cart.length)).toBe(0);
  verify();
});

test('无后端后台履约、商品库存、看板、问数和知识页面', async ({ page }) => {
  const verify = await offline(page);
  await login(page, 'admin');
  await page.getByRole('button', { name: 'DEMO-1002', exact: true }).click();
  await page.getByLabel('承运商').fill('离线快递');
  await page.getByLabel('运单号').fill('OFFLINE001');
  await page.getByRole('button', { name: /确认发货|提交发货/ }).click();
  await expect(page.getByText('离线快递', { exact: false })).toBeVisible();
  await page.getByRole('button', { name: '商品与库存', exact: true }).click();
  await expect(page.getByRole('heading', { name: '商品与库存' })).toBeVisible();
  await expect(page.getByRole('cell', { name: '陶瓷马克杯 / 标准款', exact: true })).toBeVisible();
  await page.getByRole('button', { name: '编辑SKU 10', exact: true }).click();
  await page.getByLabel('SKU售价', { exact: true }).fill('39.00');
  await page.getByRole('button', { name: '保存SKU', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('目录已保存');
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await expect(page.getByRole('heading', { name: '经营看板' })).toBeVisible();
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  await page.getByRole('textbox', { name: /问题|提问/ }).fill('本周实付多少');
  await page.getByRole('button', { name: /发送|提交问题/ }).click();
  await expect(page.getByText(/【前端模拟】当前模拟实付金额/)).toBeVisible();
  await page.getByRole('button', { name: '知识与规则', exact: true }).click();
  await expect(page.getByRole('heading', { name: '知识与规则' })).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);
  verify();
});

test('无后端评测集、任务、逐题报告和批次对比', async ({ page }) => {
  const verify = await offline(page);
  await login(page, 'admin');
  await page.getByRole('button', { name: '评测中心', exact: true }).click();
  await expect(page.getByRole('button', { name: '前端模拟评测集 #1', exact: true })).toBeVisible();
  await page.getByRole('button', { name: '任务', exact: true }).click();
  await expect(page.getByRole('alert')).toHaveCount(0);
  await page.getByRole('button', { name: '逐题报告', exact: true }).click();
  await expect(page.getByRole('heading', { name: /评测报告 · 任务/ })).toBeVisible();
  await page.getByRole('button', { name: '批次对比', exact: true }).click();
  await page.getByRole('combobox', { name: /^基线任务/ }).selectOption('1');
  await page.getByRole('combobox', { name: /^目标任务/ }).selectOption('2');
  await page.getByRole('button', { name: '对比批次', exact: true }).click();
  await expect(page.getByText(/同口径可比：/)).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);
  verify();
});
