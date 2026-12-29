const { test, expect } = require('@playwright/test');
const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18088';
test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function login(page, username) {
  await page.goto(base + '/admin/');
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
}

test('管理员维护知识与规则、试算并查看候选索引', async ({ page }) => {
  await login(page, 'admin');
  await page.getByRole('button', { name: '知识与规则', exact: true }).click();
  await page.getByText('依赖状态', { exact: true }).click();
  await expect(page.getByLabel('知识依赖状态')).toContainText('PostgreSQL：可用');
  await expect(page.getByLabel('知识依赖状态')).toContainText('向量空间：就绪');
  await page.getByRole('button', { name: '新建草稿', exact: true }).click();
  await page.getByRole('button', { name: '创建草稿', exact: true }).click();
  await expect(page.getByRole('dialog')).not.toBeVisible();
  const draftId = await page.getByLabel('当前草稿', { exact: true }).inputValue();
  const tag = '浏览器口径-' + Date.now();
  await page.getByRole('button', { name: '＋ 新增知识', exact: true }).click();
  await page.getByLabel('知识标题').fill(tag);
  await page.getByLabel('知识正文').fill('按支付成功时间统计成交明细金额。');
  await page.getByLabel('知识目标').selectOption('paidAmount');
  await page.getByRole('button', { name: '保存知识', exact: true }).click();
  // 新条目可能位于后续页，按标题查询后再断言。
  await page.getByLabel('搜索知识或规则').fill(tag);
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect(page.getByRole('region', { name: '知识条目', exact: true })).toContainText(tag);
  await page.getByRole('button', { name: '＋ 新增知识', exact: true }).click();
  await page.getByLabel('知识类型', { exact: true }).selectOption('FIELD_DEFINITION');
  await page.getByLabel('知识标题').fill(tag + '-字段');
  await page.getByLabel('知识正文').fill('原主分类来自成交快照。');
  await page.getByLabel('知识目标').selectOption('LINE_AMOUNT');
  await page.getByRole('button', { name: '保存知识', exact: true }).click();
  await page.getByRole('button', { name: '编辑知识 ' + tag + '-字段', exact: true }).click();
  await expect(page.getByLabel('知识目标')).toHaveValue('LINE_AMOUNT');
  await page.getByRole('button', { name: '关闭弹窗' }).click();
  await page.getByRole('button', { name: /^指标规则/ }).click();
  await page.getByRole('button', { name: '重置', exact: true }).click();
  await page.getByRole('button', { name: '编辑规则 支付金额', exact: true }).click();
  await page.getByLabel('固定商品标识（可空）').fill('1');
  await page.getByRole('button', { name: '保存指标规则', exact: true }).click();
  await page.getByRole('button', { name: '＋ 新增指标规则', exact: true }).click();
  await expect(page.getByLabel('固定商品标识（可空）')).toHaveValue('');
  await page.getByRole('button', { name: '关闭弹窗' }).click();
  await page.getByRole('button', { name: '编辑规则 支付金额', exact: true }).click();
  await page.getByLabel('统计时间字段').selectOption('ORDER_CREATED_AT');
  await page.getByRole('button', { name: '保存指标规则', exact: true }).click();
  await page.getByRole('button', { name: '校验与试算', exact: true }).click();
  await page.getByRole('button', { name: '校验规则', exact: true }).click();
  await expect(page.getByRole('dialog').getByRole('status')).toContainText('规则校验通过');
  await page.getByLabel('试算开始日期').fill('2026-12-09');
  await page.getByLabel('试算结束日期').fill('2026-12-10');
  await page.getByRole('button', { name: '对比试算', exact: true }).click();
  await expect(page.getByRole('region', { name: '试算结果' })).toContainText('当前规则');
  await expect(page.getByRole('region', { name: '试算结果' })).toContainText('草稿规则');
  await page.getByRole('button', { name: '关闭弹窗' }).click();
  await page.getByRole('button', { name: '构建候选索引', exact: true }).click();
  await page.getByRole('button', { name: '确认构建', exact: true }).click();
  await expect(page.getByRole('region', { name: '候选构建' })).toContainText('索引就绪', { timeout: 90000 });
  await expect(page.getByRole('region', { name: '候选构建' })).toContainText(/空间 [a-f0-9]{12}/);
  await page.reload();
  await page.getByRole('button', { name: '知识与规则', exact: true }).click();
  await page.getByLabel('当前草稿', { exact: true }).selectOption(draftId);
  await page.getByLabel('搜索知识或规则').fill(tag);
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect(page.getByRole('region', { name: '知识条目', exact: true })).toContainText(tag);
});

test('运营后台隐藏知识维护入口', async ({ page }) => {
  await login(page, 'operator-a');
  await expect(page.getByRole('button', { name: '经营看板', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: '知识与规则', exact: true })).toHaveCount(0);
});
