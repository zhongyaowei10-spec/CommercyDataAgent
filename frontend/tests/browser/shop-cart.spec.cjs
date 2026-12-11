const { test, expect } = require('@playwright/test');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18082';

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function signIn(page) {
  await page.goto(`${base}/shop/`);
  await page.getByLabel('用户名').fill('customer-a');
  await page.getByLabel('密码').fill('CommerceDemo123!');
  await page.getByRole('button', { name: '登录', exact: true }).click();
}

test('SHOP-03 加入购物车、抽屉加数量、Esc 关闭', async ({ page }) => {
  await signIn(page);
  await page.getByRole('button', { name: '棉麻收纳篮 加入购物车' }).click();

  const dialog = page.getByRole('dialog', { name: '购物车' });
  await expect(dialog).toBeVisible();
  await expect(dialog).toContainText('棉麻收纳篮');

  const checkout = page.getByRole('region', { name: '结算' });
  const single = await checkout.getByText(/^合计 ¥/).textContent();
  const unit = Number(single.replace(/[^\d.]/g, ''));
  expect(unit).toBeGreaterThan(0);
  await expect(dialog).toContainText(`¥${unit.toFixed(2)}`);

  await dialog.getByRole('button', { name: '增加 棉麻收纳篮 数量' }).click();
  await expect(checkout.getByText(/^合计 ¥/)).toHaveText(`合计 ¥${(unit * 2).toFixed(2)}`);

  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
});
