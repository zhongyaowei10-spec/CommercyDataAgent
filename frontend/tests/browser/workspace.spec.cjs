const { test, expect } = require('@playwright/test');

// 本组只验证前端导航与会话生命周期，所有 API 都在页面内拦截。
async function installApi(page, initialRole = 'ADMIN') {
  const state = {
    session: { username: initialRole === 'ADMIN' ? 'admin' : 'operator-a', role: initialRole },
    requests: [],
    builds: [],
    logoutStatus: 204,
    ordersStatus: 200,
  };
  const order = {
    orderNumber: 'WORKSPACE-ORDER', status: 'PENDING_SHIPMENT', totalAmount: 318,
    createdAt: '2026-12-09T08:00:00Z', items: [], refunds: [], address: null, shipment: null,
  };
  const draft = {
    id: 7, revision: 4, sourceVersion: 'V1', createdAt: '2026-12-09T08:00:00Z', entries: [],
    rules: [{ metricId: 'paidAmount', label: '实付金额', eventType: 'PAYMENT', timeField: 'EVENT_OCCURRED_AT',
      valueField: 'LINE_AMOUNT', aggregation: 'SUM', operation: null, leftMetric: null, rightMetric: null,
      dataset: 'ORDER_ITEMS', dimensions: ['DAY', 'SKU', 'CATEGORY'], skuFilter: null, categoryFilter: null }],
  };
  state.order = order;
  state.draft = draft;
  await page.route('**/api/**', async route => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    state.requests.push({ path, method: request.method(), query: url.searchParams.toString() });
    const json = (body, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (path === '/api/auth/session') return json(state.session, state.session ? 200 : 401);
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'mock-token' });
    if (path === '/api/auth/login') {
      const username = new URLSearchParams(request.postData()).get('username');
      state.session = { username, role: username === 'admin' ? 'ADMIN' : 'OPERATOR' };
      return route.fulfill({ status: 204 });
    }
    if (path === '/api/auth/logout') {
      if (state.logoutStatus === 204) state.session = null;
      return state.logoutStatus === 204 ? route.fulfill({ status: 204 }) : json({ detail: '退出暂不可用' }, state.logoutStatus);
    }
    if (path === '/api/admin/fulfillment/orders') {
      return state.ordersStatus === 200 ? json([order]) : json({ detail: '订单读取被拒绝' }, state.ordersStatus);
    }
    if (path === '/api/admin/fulfillment/orders/WORKSPACE-ORDER') return json(order);
    if (path === '/api/admin/analytics/options') {
      return json({ products: [{ key: '2', label: '充电线', value: 0 }], categories: [{ key: '1', label: '家居', value: 0 }] });
    }
    if (path === '/api/admin/analytics/dashboard') {
      const amount = url.searchParams.get('categoryId') === '1' ? 258 : 318;
      return json({
        ruleVersion: 'V1', range: { start: '2026-12-08T16:00:00Z', end: '2026-12-09T16:00:00Z' },
        queriedAt: '2026-12-09T10:00:00Z', dataUpdatedAt: '2026-12-09T09:00:00Z',
        metrics: { paidAmount: amount, paidOrders: 1, quantity: 3, refundAmount: 0 }, metricMessages: {},
        pendingShipment: 1, pendingRefund: 0,
        trend: [{ key: '2026-12-09', label: '2026-12-09', value: amount }],
        categoryRanking: [{ key: '1', label: '家居', value: 258 }], productRanking: [], comparison: null,
      });
    }
    if (path === '/api/admin/analytics/details') {
      const offset = Number(url.searchParams.get('offset'));
      return json({ ruleVersion: 'V1', range: { start: '2026-12-08T16:00:00Z', end: '2026-12-09T16:00:00Z' },
        items: [{ orderNumber: 'DETAIL-' + offset, productName: '收纳篮', categoryName: '家居', quantity: 2,
          amount: 258, occurredAt: '2026-12-09T09:00:00Z' }], offset, limit: 20, hasMore: offset === 0 });
    }
    if (path === '/api/admin/analytics/fields') return json([{ id: 'LINE_AMOUNT', label: '成交金额' }]);
    if (path === '/api/admin/knowledge/drafts') return json(request.method() === 'GET' ? [draft] : draft);
    if (path === '/api/admin/knowledge/drafts/7') return json(draft);
    if (path === '/api/admin/knowledge/builds') return json(state.builds);
    return json({ detail: '未预期的测试请求：' + path }, 500);
  });
  state.count = path => state.requests.filter(request => request.path === path).length;
  return state;
}

test('切页保留看板明细第二页、履约输入及知识输入，不重复读取或写入', async ({ page }) => {
  const api = await installApi(page);
  await page.goto('/admin/');
  await page.getByRole('button', { name: /WORKSPACE-ORDER/ }).click();
  await page.getByLabel('承运商').fill('测试快递');
  await page.getByLabel('运单号').fill('UNSENT-001');
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await page.getByLabel('开始日期', { exact: true }).fill('2026-12-09');
  await page.getByLabel('结束日期', { exact: true }).fill('2026-12-09');
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await page.getByRole('button', { name: '查看实付明细' }).click();
  await page.getByRole('button', { name: '下一页', exact: true }).click();
  await expect(page.getByText('第 2 页', { exact: true })).toBeVisible();
  const dashboardCount = api.count('/api/admin/analytics/dashboard');
  await page.getByRole('button', { name: '知识与规则', exact: true }).click();
  await page.getByRole('button', { name: /打开草稿 7/ }).click();
  await page.getByLabel('知识标题').fill('未保存知识');
  await page.getByLabel('指标名称').fill('未保存规则');
  await page.getByRole('button', { name: '订单履约', exact: true }).click();
  await expect(page.getByLabel('承运商')).toHaveValue('测试快递');
  await expect(page.getByLabel('运单号')).toHaveValue('UNSENT-001');
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await expect(page.getByLabel('开始日期', { exact: true })).toHaveValue('2026-12-09');
  await expect(page.getByText('第 2 页', { exact: true })).toBeVisible();
  await expect(page.getByRole('region', { name: '交易明细' })).toContainText('DETAIL-20');
  expect(api.count('/api/admin/analytics/dashboard')).toBe(dashboardCount);
  expect(api.count('/api/admin/fulfillment/orders')).toBe(1);
  await page.getByRole('button', { name: '知识与规则', exact: true }).click();
  await expect(page.getByLabel('知识标题')).toHaveValue('未保存知识');
  await expect(page.getByLabel('指标名称')).toHaveValue('未保存规则');
  expect(api.requests.filter(request => request.method !== 'GET')).toEqual([]);
});

test('直接地址、刷新、前进后退恢复模块与已应用筛选', async ({ page }) => {
  const api = await installApi(page);
  await page.goto('/admin/#/analytics?period=THIS_WEEK');
  await expect(page.getByLabel('统计区间')).toHaveValue('THIS_WEEK');
  await expect(page.getByRole('region', { name: '经营指标' })).toContainText('¥318.00');
  await page.getByRole('combobox', { name: /^品类/ }).selectOption('1');
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect(page).toHaveURL(/categoryId=1/);
  await page.getByRole('button', { name: '订单履约', exact: true }).click();
  await expect(page).toHaveURL(/#\/fulfillment$/);
  await page.goBack();
  await expect(page.getByRole('combobox', { name: /^品类/ })).toHaveValue('1');
  await page.goBack();
  await expect(page.getByRole('combobox', { name: /^品类/ })).toHaveValue('');
  await expect(page.getByRole('region', { name: '经营指标' })).toContainText('¥318.00');
  await page.goForward();
  await expect(page.getByRole('combobox', { name: /^品类/ })).toHaveValue('1');
  await expect(page.getByRole('region', { name: '经营指标' })).toContainText('¥258.00');
  const count = api.count('/api/admin/analytics/dashboard');
  await page.reload();
  await expect(page.getByLabel('统计区间')).toHaveValue('THIS_WEEK');
  await expect(page.getByRole('combobox', { name: /^品类/ })).toHaveValue('1');
  await expect.poll(() => api.count('/api/admin/analytics/dashboard')).toBe(count + 1);
});

test('运营越权地址不挂载知识页面，非法筛选回退并提示', async ({ page }) => {
  const api = await installApi(page, 'OPERATOR');
  await page.goto('/admin/#/knowledge');
  await expect(page).toHaveURL(/#\/fulfillment$/);
  await expect(page.getByRole('button', { name: '知识与规则', exact: true })).toHaveCount(0);
  expect(api.requests.some(request => request.path.includes('/knowledge/'))).toBe(false);
  await page.goto('/admin/#/analytics?skuId=-1&body=secret');
  await expect(page.getByRole('status')).toContainText('统计条件无效');
  await expect(page).toHaveURL(/#\/analytics\?period=RECENT_7_DAYS$/);
});

test('知识轮询在隐藏时暂停，反复返回只保留一个轮询且不覆盖编辑', async ({ page }) => {
  await page.clock.install({ time: new Date('2026-12-12T00:00:00Z') });
  await page.clock.pauseAt(new Date('2026-12-12T00:00:01Z'));
  const api = await installApi(page);
  api.builds = [{ version: 'CANDIDATE-1', draftId: 7, draftRevision: 4, requestedBy: 'admin',
    status: 'BUILDING', modelId: 'test', dimensions: 8, indexedCount: 0, attempts: 1, error: null }];
  await page.goto('/admin/#/knowledge');
  await page.getByRole('button', { name: /打开草稿 7/ }).click();
  await page.getByLabel('知识标题').fill('保留编辑');
  const path = '/api/admin/knowledge/builds';
  const initial = api.count(path);
  await page.clock.runFor(1800);
  await expect.poll(() => api.count(path)).toBe(initial + 1);
  await page.getByRole('button', { name: '订单履约', exact: true }).click();
  const hidden = api.count(path);
  await page.clock.runFor(5400);
  expect(api.count(path)).toBe(hidden);
  for (let attempt = 0; attempt < 2; attempt++) {
    await page.getByRole('button', { name: '知识与规则', exact: true }).click();
    await expect.poll(() => api.count(path)).toBe(hidden + attempt + 1);
    await expect(page.getByLabel('知识标题')).toHaveValue('保留编辑');
    await page.getByRole('button', { name: '订单履约', exact: true }).click();
  }
  await page.getByRole('button', { name: '知识与规则', exact: true }).click();
  await expect.poll(() => api.count(path)).toBe(hidden + 3);
  const resumed = api.count(path);
  for (let tick = 1; tick <= 2; tick++) {
    api.builds[0].indexedCount = 10 + tick;
    await page.clock.runFor(1800);
    await expect.poll(() => api.count(path)).toBe(resumed + tick);
    await expect(page.getByRole('region', { name: '候选构建' })).toContainText((10 + tick) + ' 条');
  }
});

test('看板激活时恢复图表尺寸且不重复查询', async ({ page }) => {
  const api = await installApi(page);
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.goto('/admin/#/analytics');
  const chart = page.getByRole('img', { name: '实付金额日趋势' });
  await expect(chart.locator('canvas')).toBeVisible();
  const count = api.count('/api/admin/analytics/dashboard');
  await page.getByRole('button', { name: '订单履约', exact: true }).click();
  await page.setViewportSize({ width: 640, height: 900 });
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await expect.poll(async () => chart.evaluate(element => {
    const canvas = element.querySelector('canvas');
    return canvas ? Math.abs(parseFloat(canvas.style.width) - element.clientWidth) : 1000;
  })).toBeLessThan(2);
  expect(api.count('/api/admin/analytics/dashboard')).toBe(count);
});

test('401 清理后台，403 只展示操作错误', async ({ page }) => {
  const api = await installApi(page);
  await page.goto('/admin/');
  await expect(page.getByRole('button', { name: /WORKSPACE-ORDER/ })).toBeVisible();
  api.ordersStatus = 403;
  await page.getByRole('button', { name: '刷新订单', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('订单读取被拒绝');
  await expect(page.getByRole('button', { name: '退出登录', exact: true })).toBeVisible();
  api.ordersStatus = 401;
  await page.getByRole('button', { name: '刷新订单', exact: true }).click();
  await expect(page.getByLabel('用户名')).toBeVisible();
  await expect(page.getByRole('navigation', { name: '后台功能' })).toHaveCount(0);
  await expect(page.getByRole('alert')).toContainText('登录已失效');
});

test('退出失败保留现场，成功换账号后销毁原缓存', async ({ page }) => {
  const api = await installApi(page);
  await page.goto('/admin/#/knowledge');
  await page.getByRole('button', { name: /打开草稿 7/ }).click();
  await page.getByRole('button', { name: '订单履约', exact: true }).click();
  await page.getByRole('button', { name: /WORKSPACE-ORDER/ }).click();
  await page.getByLabel('运单号').fill('OLD-USER');
  api.logoutStatus = 503;
  await page.getByRole('button', { name: '退出登录', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('退出失败');
  await expect(page.getByLabel('运单号')).toHaveValue('OLD-USER');
  api.logoutStatus = 204;
  await page.getByRole('button', { name: '退出登录', exact: true }).click();
  await page.getByLabel('用户名').fill('operator-a');
  await page.getByLabel('密码').fill('test-password');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('button', { name: /WORKSPACE-ORDER/ })).toBeVisible();
  await expect(page.getByLabel('运单号')).toHaveCount(0);
  await expect(page.getByRole('button', { name: '知识与规则', exact: true })).toHaveCount(0);
});

test('旧会话读取晚到不影响新账号及其页面', async ({ page }) => {
  await installApi(page);
  let release;
  let started;
  const requested = new Promise(resolve => { started = resolve; });
  const held = new Promise(resolve => { release = resolve; });
  await page.route('**/api/admin/analytics/dashboard?**', async route => {
    started();
    await held;
    await route.fulfill({ status: 401 });
  });
  await page.goto('/admin/');
  await page.getByRole('button', { name: '经营看板', exact: true }).click();
  await requested;
  await page.getByRole('button', { name: '订单履约', exact: true }).click();
  await page.getByRole('button', { name: '退出登录', exact: true }).click();
  await page.getByLabel('用户名').fill('operator-a');
  await page.getByLabel('密码').fill('test-password');
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByText('operator-a · 运营人员', { exact: true })).toBeVisible();
  release();
  await expect(page.getByRole('button', { name: /WORKSPACE-ORDER/ })).toBeVisible();
  await expect(page.getByRole('button', { name: '退出登录', exact: true })).toBeVisible();
  await expect(page).toHaveURL(/#\/fulfillment$/);
});

test('重新确认到不同身份时销毁旧工作区，即使角色相同', async ({ page }) => {
  const api = await installApi(page);
  await page.goto('/admin/');
  await page.getByRole('button', { name: /WORKSPACE-ORDER/ }).click();
  await page.getByLabel('运单号').fill('OLD-IDENTITY');
  api.session = { username: 'admin-other', role: 'ADMIN' };
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await expect(page.getByText('admin-other · 管理员', { exact: true })).toBeVisible();
  await expect(page.getByLabel('运单号')).toHaveCount(0);
  await expect.poll(() => api.count('/api/admin/fulfillment/orders')).toBe(2);
});

test('历史导航完成后，旧明细响应不能填回新筛选', async ({ page }) => {
  await installApi(page);
  let release;
  let started;
  let finished;
  const requested = new Promise(resolve => { started = resolve; });
  const held = new Promise(resolve => { release = resolve; });
  const responded = new Promise(resolve => { finished = resolve; });
  await page.route('**/api/admin/analytics/details?**', async route => {
    started();
    await held;
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({
      ruleVersion: 'V1', items: [{ orderNumber: 'STALE-DETAIL', productName: '旧商品', categoryName: '旧品类',
        quantity: 1, amount: 318, occurredAt: '2026-12-09T09:00:00Z' }], offset: 0, limit: 20, hasMore: false,
    }) });
    finished();
  });
  await page.goto('/admin/#/analytics');
  await page.getByRole('button', { name: '查看实付明细' }).click();
  await requested;
  await page.evaluate(() => { window.location.hash = '/analytics?period=THIS_WEEK&categoryId=1'; });
  await expect(page.getByRole('region', { name: '经营指标' })).toContainText('¥258.00');
  const oldResponse = page.waitForResponse(response => response.url().includes('/analytics/details?'));
  release();
  await (await oldResponse).finished();
  await responded;
  await expect(page.getByRole('button', { name: '查询', exact: true })).toBeEnabled();
  await expect(page.getByRole('region', { name: '交易明细' })).toHaveCount(0);
});
