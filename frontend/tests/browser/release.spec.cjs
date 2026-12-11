const { test, expect } = require('@playwright/test');
const { execFileSync } = require('node:child_process');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18089';
const project = process.env.COMMERCE_TEST_PROJECT ?? 'commerce-dataagent-task5-test';
const fixture = 'REL-BROWSER-' + randomUUID().replaceAll('-', '');
test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });
test.describe.configure({ mode: 'serial' });

function sql(statement) {
  if (!project.endsWith('-test')) throw new Error('Use an isolated test project.');
  return execFileSync('docker', ['compose', '-p', project, 'exec', '-T', 'mysql', 'sh', '-c',
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -N -u "$MYSQL_USER" "$MYSQL_DATABASE"'],
    { cwd: path.resolve(__dirname, '../../..'), input: statement, encoding: 'utf8' }).trim();
}

async function login(page, name = 'operator-a') {
  await page.goto(base + '/admin/');
  await page.getByLabel('用户名').fill(name);
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('button', { name: '经营问数', exact: true })).toBeVisible();
}

async function ask(page, question) {
  await page.getByLabel('经营问题').fill(question);
  const response = page.waitForResponse(r => /\/conversations\/\d+\/turns$/.test(r.url()) && r.request().method() === 'POST');
  await page.getByRole('button', { name: '发送问题', exact: true }).click();
  const result = await (await response).json();
  const article = page.locator('[data-turn-id="' + result.id + '"]');
  await expect(article).toBeVisible();
  return { article, result };
}

async function openKnowledge(page) {
  await page.getByRole('button', { name: '知识与规则', exact: true }).click();
  await expect(page.getByRole('button', { name: '新建草稿', exact: true })).toBeVisible();
}

async function draftId(page) {
  const text = await page.locator('p', { hasText: '当前草稿' }).first().innerText();
  return /当前草稿 (\d+)/.exec(text)[1];
}

async function buildAndPublish(page, timeField) {
  const created = page.waitForResponse(r => r.url().endsWith('/api/admin/knowledge/drafts') && r.request().method() === 'POST');
  await page.getByRole('button', { name: '新建草稿', exact: true }).click();
  const id = String((await (await created).json()).id);
  await page.getByLabel('选择指标').selectOption('paidAmount');
  await page.getByLabel('统计时间字段').selectOption(timeField);
  await page.getByRole('button', { name: '保存指标规则', exact: true }).click();
  await page.getByRole('button', { name: '校验规则', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('规则校验通过');
  await page.getByRole('button', { name: '构建候选索引', exact: true }).click();
  const item = page.locator('li', { hasText: '草稿 ' + id + ' / R' });
  await expect(item.getByRole('button', { name: '发布生效', exact: true })).toBeVisible({ timeout: 120000 });
  page.once('dialog', dialog => dialog.accept());
  await item.getByRole('button', { name: '发布生效', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('已生效', { timeout: 60000 });
}

test.beforeAll(() => sql(`SET time_zone='+00:00';
  UPDATE analytics_active_release SET release_version='V1' WHERE singleton_id=1;
  INSERT INTO orders(order_number,customer_id,order_status,total_amount,created_at)
    VALUES('${fixture}',1,'PENDING_SHIPMENT',318,'2026-12-08 15:55:00');
  SET @id=LAST_INSERT_ID();
  INSERT INTO order_items(order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity)
    VALUES(@id,1,'HOME-01','棉麻收纳篮',1,'家居',129,2),(@id,2,'DIGITAL-01','桌面充电线',2,'数码',60,1);
  INSERT INTO order_events(order_id,event_type,amount,occurred_at) VALUES(@id,'PAYMENT',318,'2026-12-08 16:05:00');`));
test.afterAll(() => sql(`UPDATE analytics_active_release SET release_version='V1' WHERE singleton_id=1;
  DELETE FROM orders WHERE order_number='${fixture}'`));

test('E2E-01 看板与问数同条件取得 ¥318、1 笔、3 件并打开授权明细', async ({ page }) => {
  await login(page);
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await page.getByLabel('开始日期').fill('2026-12-09');
  await page.getByLabel('结束日期').fill('2026-12-09');
  const response = page.waitForResponse(r => r.url().includes('/analytics/dashboard?') && r.status() === 200);
  await page.getByRole('button', { name: '查询', exact: true }).click();
  const dashboard = await (await response).json();
  expect(dashboard.metrics.paidAmount).toBe(318);
  expect(dashboard.metrics.paidOrders).toBe(1);
  expect(dashboard.metrics.quantity).toBe(3);
  await page.getByRole('button', { name: '带当前条件问数', exact: true }).click();
  await expect(page.getByLabel('经营问题')).toBeVisible();
  const answer = await ask(page, '实付多少');
  expect(answer.result.status).toBe('QUERY');
  expect(answer.result.conditions.rangeStart).toBe(dashboard.range.start);
  expect(answer.result.conditions.rangeEnd).toBe(dashboard.range.end);
  expect(answer.result.dashboard.metrics.paidAmount).toBe(318);
  expect(answer.result.dashboard.metrics.paidOrders).toBe(1);
  expect(answer.result.dashboard.metrics.quantity).toBe(3);
  await answer.article.getByRole('button', { name: '查看本轮授权明细' }).click();
  const detail = page.getByRole('region', { name: '本轮授权明细', exact: true });
  await expect(detail).toContainText(fixture);
  const home = await ask(page, '只看家居');
  expect(home.result.dashboard.metrics.paidAmount).toBe(258);
  expect(home.result.dashboard.metrics.quantity).toBe(2);
});

test('E2E-02/6.3 发布改归属日期的规则后新查询重算且历史答案保留', async ({ page, browser }) => {
  test.setTimeout(180000);
  await login(page);
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  const before = await ask(page, '2026-12-09 实付');
  expect(before.result.status).toBe('QUERY');
  expect(before.result.dashboard.metrics.paidAmount).toBe(318);
  const kept = before.result.id;
  const conversationId = /#agent-(\d+)/.exec(page.url())[1];

  const admin = await browser.newContext();
  const adminPage = await admin.newPage();
  await login(adminPage, 'admin');
  await openKnowledge(adminPage);
  await buildAndPublish(adminPage, 'ORDER_CREATED_AT');

  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  const after = await ask(page, '2026-12-09 实付');
  expect(after.result.status).toBe('QUERY');
  expect(after.result.dashboard.metrics.paidAmount).toBe(0);
  expect(after.result.releaseVersion).not.toBe('V1');
  const created = await ask(page, '2026-12-08 实付');
  expect(created.result.dashboard.metrics.paidAmount).toBe(318);

  // 历史答案在发布后仍保留原 ¥318、原日期与规则版本（从服务端会话快照核对）。
  const historyResponse = await page.request.get(base + '/api/admin/agent/conversations/' + conversationId);
  expect(historyResponse.ok()).toBeTruthy();
  const conversation = await historyResponse.json();
  const keptTurn = conversation.turns.find(turn => turn.id === kept);
  expect(keptTurn.dashboard.metrics.paidAmount).toBe(318);
  expect(keptTurn.dashboard.range.start).toBe(before.result.dashboard.range.start);
  expect(keptTurn.releaseVersion).toBe('V1');

  await buildAndPublish(adminPage, 'EVENT_OCCURRED_AT');
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  const restored = await ask(page, '2026-12-09 实付');
  expect(restored.result.dashboard.metrics.paidAmount).toBe(318);
  await admin.close();
});
