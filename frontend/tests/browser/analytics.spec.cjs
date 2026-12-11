const { test, expect } = require('@playwright/test');
const { execFileSync } = require('node:child_process');
const path = require('node:path');
const { randomUUID } = require('node:crypto');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18087';
const project = process.env.COMMERCE_TEST_PROJECT ?? 'commerce-dataagent-task3-test';
const fixture = 'MET-BROWSER-' + randomUUID().replaceAll('-', '');

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });
function sql(statement) {
  if (!project.endsWith('-test')) throw new Error('Use an isolated test project.');
  return execFileSync('docker', ['compose', '-p', project, 'exec', '-T', 'mysql', 'sh', '-c',
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -N -u "$MYSQL_USER" "$MYSQL_DATABASE"'],
  { cwd: path.resolve(__dirname, '../../..'), input: statement, encoding: 'utf8' }).trim();
}

test.beforeAll(() => {
  sql(`SET time_zone='+00:00';
    INSERT INTO orders (order_number,customer_id,order_status,total_amount,created_at)
      VALUES ('${fixture}',1,'PENDING_SHIPMENT',318,'2026-12-08 15:55:00');
    SET @order_id=LAST_INSERT_ID();
    INSERT INTO order_items (order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity)
      VALUES (@order_id,1,'HOME-01','棉麻收纳篮',1,'家居',129,2),(@order_id,2,'DIGITAL-01','桌面充电线',2,'数码',60,1);
    INSERT INTO order_events (order_id,event_type,amount,occurred_at)
      VALUES (@order_id,'PAYMENT',318,'2026-12-08 16:05:00');`);
});
test.afterAll(() => sql(`DELETE FROM orders WHERE order_number='${fixture}';`));

test('MET-01/02/04/07 看板筛选、排行下钻和空区间', async ({ page }) => {
  await page.goto(base + '/admin/');
  await page.getByLabel('用户名').fill('operator-a');
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await page.getByLabel('开始日期').fill('2026-12-09');
  await page.getByLabel('结束日期').fill('2026-12-09');
  const dashboardResponse = page.waitForResponse(response => response.url().includes('/analytics/dashboard?') && response.status() === 200);
  await page.getByRole('button', { name: '查询', exact: true }).click();
  const snapshot = await (await dashboardResponse).json();
  const metrics = page.getByRole('region', { name: '经营指标' });
  await expect(metrics.getByText('¥318.00', { exact: true })).toBeVisible();
  await expect(metrics).toContainText('支付订单数');
  await expect(page.getByText('规则版本 V1')).toBeVisible();
  await expect(page.getByRole('img', { name: '实付金额日趋势' })).toBeVisible();
  const detailRequest = page.waitForRequest(request => request.url().includes('/analytics/details?'));
  await page.getByRole('region', { name: '品类排行' }).getByRole('button', { name: /家居/ }).click();
  expect(new URL((await detailRequest).url()).searchParams.get('rangeEnd')).toBe(snapshot.range.end);
  const details = page.getByRole('region', { name: '交易明细' });
  await expect(details).toContainText('¥258.00');
  await expect(details).toContainText(fixture);
  await expect(details).not.toContainText('桌面充电线');
  await page.getByRole('combobox', { name: /^品类/ }).selectOption('1');
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect(metrics.getByText('¥258.00', { exact: true })).toBeVisible();
  await page.getByLabel('开始日期').fill('2020-01-01');
  await page.getByLabel('结束日期').fill('2020-01-02');
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect(page.getByText('所选区间暂无交易。', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: '查看实付明细' }).click();
  await expect(details).toContainText('暂无数据');
});

test('筛选选项加载失败后保留原因并可重试', async ({ page }) => {
  let attempts = 0;
  await page.route('**/api/admin/analytics/options', async route => {
    attempts++;
    if (attempts === 1) {
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ detail: '筛选服务暂不可用' }) });
    } else {
      await route.continue();
    }
  });
  await page.goto(base + '/admin/');
  await page.getByLabel('用户名').fill('operator-a');
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('筛选服务暂不可用');
  await page.getByRole('button', { name: '重新加载筛选项' }).click();
  await expect(page.getByRole('alert')).toHaveCount(0);
  await expect(page.getByRole('combobox', { name: /^品类/ })).toContainText('家居');
});
