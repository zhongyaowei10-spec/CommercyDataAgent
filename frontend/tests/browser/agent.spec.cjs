const { test, expect } = require('@playwright/test');
const { execFileSync } = require('node:child_process');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18089';
const project = process.env.COMMERCE_TEST_PROJECT ?? 'commerce-dataagent-task5-test';
const fixture = 'AGT-BROWSER-' + randomUUID().replaceAll('-', '');
test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });
const pgSmokeSql = require('../support/pg-smoke.cjs');
function sql(statement) { return pgSmokeSql(project, statement); }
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
test.beforeAll(() => sql(`SET TIME ZONE 'UTC';
  INSERT INTO orders(order_number,customer_id,order_status,total_amount,created_at)
    VALUES('${fixture}',1,'PENDING_SHIPMENT',318,'2026-12-08 15:55:00');
  INSERT INTO order_items(order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity,product_id,product_code)
    VALUES((SELECT id FROM orders WHERE order_number='${fixture}'),1,'HOME-01','棉麻收纳篮',1,'家居',129,2,1,'HOME'),((SELECT id FROM orders WHERE order_number='${fixture}'),2,'DIGITAL-01','桌面充电线',2,'数码',60,1,2,'DIGITAL');
  INSERT INTO order_events(order_id,event_type,amount,occurred_at) VALUES((SELECT id FROM orders WHERE order_number='${fixture}'),'PAYMENT',318,'2026-12-08 16:05:00');`));
test.afterAll(() => sql(`DELETE FROM orders WHERE order_number='${fixture}'`));

test('AGT-01/02/03/05/10 看板继承、澄清、追问和历史快照', async ({ page }) => {
  await login(page);
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await page.getByLabel('开始日期').fill('2026-12-09');
  await page.getByLabel('结束日期').fill('2026-12-09');
  const response = page.waitForResponse(r => r.url().includes('/analytics/dashboard?') && r.status() === 200);
  await page.getByRole('button', { name: '查询', exact: true }).click();
  const dashboard = await (await response).json();
  await page.getByRole('button', { name: '带当前条件问数', exact: true }).click();
  await expect(page.getByLabel('经营问题')).toBeVisible();
  const clarify = await ask(page, '销售额是多少');
  expect(clarify.result.status).toBe('CLARIFY');
  const answer = await ask(page, '按实付');
  expect(answer.result.dashboard.metrics.paidAmount).toBe(318);
  expect(answer.result.conditions.rangeStart).toBe(dashboard.range.start);
  expect(answer.result.conditions.rangeEnd).toBe(dashboard.range.end);
  const home = await ask(page, '只看家居，按天展开');
  await expect(home.article).toContainText('¥258.00');
  expect(home.result.dashboard.metrics.quantity).toBe(2);
  await home.article.getByRole('button', { name: '查看本轮授权明细' }).click();
  const detail = page.getByRole('region', { name: '本轮授权明细', exact: true });
  await expect(detail).toContainText(fixture);
  await expect(detail).not.toContainText('桌面充电线');
  const snapshot = answer.result.dashboard;
  await page.reload();
  await expect(page.locator('[data-turn-id="' + answer.result.id + '"]')).toContainText('¥318.00');
  const conversationId = /#agent-(\d+)/.exec(page.url())[1];
  const persisted = await (await page.request.get(base + '/api/admin/agent/conversations/' + conversationId)).json();
  expect(persisted.turns.find(turn => turn.id === answer.result.id).dashboard).toEqual(snapshot);
  await page.getByRole('button', { name: '新建空白会话' }).click();
  await expect(page.locator('.conditions')).toContainText('指标未指定');
  await expect(page.locator('.conditions')).toContainText('未指定 至 未指定');
});

test('AGT-04/06/07/09 解释、缺数据、空结果和失败重试', async ({ page }) => {
  await login(page);
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  const explanation = await ask(page, '退款金额按哪一天算');
  expect(explanation.result.status).toBe('EXPLAIN');
  expect(explanation.result.path).not.toContain('executeQuery');
  expect(explanation.result.evidence.some(item => item.knowledgeType === 'FIELD_DEFINITION')).toBe(true);
  expect((await ask(page, '昨天转化率是多少')).result.status).toBe('MISSING_DATA');
  const empty = await ask(page, '2020-01-01 实付');
  expect(empty.result.status).toBe('QUERY');
  expect(empty.result.dashboard.metrics.paidAmount).toBe(0);
  const failure = await ask(page, '模型超时');
  expect(failure.result.status).toBe('RETRYABLE_FAILURE');
  await failure.article.getByRole('button', { name: '按原条件重试' }).click();
  await expect(page.locator('article.turn')).toHaveCount(5);
  await expect(page.locator('article.turn').last()).toContainText('重试原轮次 ' + failure.result.id);
});

test('AUTH-03 会话和后台入口按身份隔离', async ({ page, browser }) => {
  await login(page);
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  await expect(page.getByLabel('经营问题')).toBeVisible();
  await expect(page).toHaveURL(/#agent-\d+/);
  const id = /#agent-(\d+)/.exec(page.url())[1];
  const other = await browser.newContext();
  const otherPage = await other.newPage();
  await login(otherPage, 'operator-b');
  expect((await otherPage.request.get(base + '/api/admin/agent/conversations/' + id)).status()).toBe(403);
  await other.close();
});

test('AGT-08 PG向量读取失败时仅唯一精确别名可以降级查数', async ({ page }) => {
  test.setTimeout(90000);
  await login(page);
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  await expect(page.getByLabel('经营问题')).toBeVisible();
  if (!project.endsWith('-test')) throw new Error('Use an isolated test project.');
  sql('REVOKE SELECT ON knowledge.vectors_64 FROM commerce_app');
  try {
    const exact = await ask(page, '2026-12-09 付款金额');
    expect(exact.result.status).toBe('QUERY');
    expect(exact.result.dashboard.metrics.paidAmount).toBe(318);
    expect(exact.result.evidence.some(item => item.source === 'EXACT_ALIAS')).toBe(true);
    const semantic = await ask(page, '昨天成交付了多少');
    expect(semantic.result.status).toBe('RETRYABLE_FAILURE');
    expect(semantic.result.dashboard).toBeNull();
  } finally {
    sql('GRANT SELECT ON knowledge.vectors_64 TO commerce_app');
  }
});
