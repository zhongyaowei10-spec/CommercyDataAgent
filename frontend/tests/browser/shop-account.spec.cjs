const { test, expect } = require('@playwright/test');

const base = process.env.COMMERCE_TEST_URL ?? 'http://127.0.0.1:18091';
const stamp = `${Date.now().toString(36)}${Math.floor(Math.random() * 1000).toString(36)}`;
const userA = `browser-a-${stamp}`;
const userB = `browser-b-${stamp}`;
const password = 'Commerce123!';
const newPassword = 'Commerce456!';

test.use({ channel: process.env.COMMERCE_BROWSER_CHANNEL || undefined });

async function register(page, username) {
  await page.goto(`${base}/shop/`);
  await page.getByRole('button', { name: '注册顾客账号' }).click();
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('昵称（选填）').fill('浏览器顾客');
  await page.getByLabel('密码', { exact: true }).fill(password);
  await page.getByRole('button', { name: '注册', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('注册成功');
}

async function signIn(page, username, secret) {
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('密码', { exact: true }).fill(secret);
  await page.getByRole('button', { name: '登录', exact: true }).click();
}

test('注册后登录，第一条地址自动默认并填充结算', async ({ page }) => {
  await register(page, userA);
  await signIn(page, userA, password);

  await page.getByRole('button', { name: /^收货地址/ }).click();
  const book = page.getByRole('region', { name: '收货地址' });
  await expect(book).toBeVisible();
  await book.getByRole('button', { name: '新增地址' }).click();
  await book.getByLabel('收货人').fill('张小橙');
  await book.getByLabel('联系电话').fill('13800138000');
  await book.getByLabel('详细地址').fill('深圳市南山区科技园 1 号');
  await book.getByRole('button', { name: '保存地址' }).click();

  await expect(book.getByText('默认')).toBeVisible();
  await page.getByRole('button', { name: '关闭收货地址' }).click();
  await page.getByRole('button', { name: '棉麻收纳篮 加入购物车' }).click();
  await page.getByRole('button', { name: '确认添加 1 件' }).click();
  await page.getByRole('button', { name: /购物车/ }).first().click();
  await page.getByRole('button', { name: '去结算' }).click();
  const checkout = page.getByRole('region', { name: '结算' });
  await expect(checkout.getByLabel('收货人')).toHaveValue('张小橙');
  await expect(checkout.getByLabel('联系电话')).toHaveValue('13800138000');
  await expect(checkout.getByLabel('详细地址')).toHaveValue('深圳市南山区科技园 1 号');
});

test('修改密码后要求重新登录，旧密码失效', async ({ page }) => {
  await register(page, userB);
  await signIn(page, userB, password);

  await page.getByRole('button', { name: /^账户设置/ }).click();
  const account = page.getByRole('region', { name: '账号资料' });
  await account.getByLabel('原密码').fill(password);
  await account.getByLabel('新密码', { exact: true }).fill(newPassword);
  await account.getByLabel('确认新密码').fill(newPassword);
  await account.getByRole('button', { name: '修改密码' }).click();

  await expect(page.getByRole('alert')).toContainText('密码已修改，请重新登录。');

  await signIn(page, userB, password);
  await expect(page.getByRole('alert')).toContainText('用户名或密码不正确。');

  await signIn(page, userB, newPassword);
  await page.getByRole('button', { name: /^账户设置/ }).click();
  await expect(page.getByRole('region', { name: '账号资料' })).toBeVisible();
});

test('换人登录后看不到上一位顾客的地址', async ({ page }) => {
  await register(page, `switch-a-${stamp}`);
  await signIn(page, `switch-a-${stamp}`, password);
  await page.getByRole('button', { name: /^收货地址/ }).click();
  const book = page.getByRole('region', { name: '收货地址' });
  await book.getByRole('button', { name: '新增地址' }).click();
  await book.getByLabel('收货人').fill('前一位顾客');
  await book.getByLabel('联系电话').fill('13900139000');
  await book.getByLabel('详细地址').fill('深圳市福田区 8 号');
  await book.getByRole('button', { name: '保存地址' }).click();
  await expect(book.getByText('前一位顾客')).toBeVisible();
  await page.getByRole('button', { name: '关闭收货地址' }).click();

  await page.getByRole('button', { name: '退出登录' }).click();
  await register(page, `switch-b-${stamp}`);
  await signIn(page, `switch-b-${stamp}`, password);

  await page.getByRole('button', { name: /^收货地址/ }).click();
  const nextBook = page.getByRole('region', { name: '收货地址' });
  await expect(nextBook.getByText('前一位顾客')).toHaveCount(0);
  await expect(nextBook.getByText('还没有保存地址')).toBeVisible();
});

test('站内返回位置生效，外站返回参数被忽略', async ({ page }) => {
  await page.goto(`${base}/shop/index.html?return=${encodeURIComponent('/shop/index.html#catalog')}`);
  await signIn(page, userA, password);
  await expect(page).toHaveURL(/\/shop\/index\.html#catalog$/);

  await page.getByRole('button', { name: '退出登录' }).click();
  await expect(page.getByLabel('用户名')).toBeVisible();
  await page.goto(`${base}/shop/index.html?return=${encodeURIComponent('https://evil.example/')}`);
  await signIn(page, userA, password);
  // 外站返回参数被忽略：仍停留在同源商城页，没有跳往外站。
  await expect(page).toHaveURL(new RegExp(`^${base}/shop/index\\.html`));
  await page.getByRole('button', { name: /^账户设置/ }).click();
  await expect(page.getByRole('region', { name: '账号资料' })).toBeVisible();
});
