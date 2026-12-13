const { test, expect } = require('@playwright/test');

async function api(page, role = 'ADMIN', enabled = true) {
  const state = { requests: [], stock: 20, failAdjustment: true, ready: false, conversations: [], turns: 0 };
  const catalog = () => ({ categories: [{ id: 1, code: 'HOME', name: '家居', active: true }],
    products: [{ id: 1, code: 'P1', name: '收纳篮', categoryId: 1, status: 'ACTIVE', description: '' }],
    skus: [{ id: 1, code: 'S1', name: '收纳篮规格', productId: 1, categoryId: 1, unitPrice: 129, specification: '', status: 'ACTIVE', stock: state.stock, reserved: 0, available: state.stock }], limit: 200 });
  await page.route('**/api/**', route => {
    const request = route.request(); const path = new URL(request.url()).pathname;
    const body = request.postDataJSON?.();
    state.requests.push({ path, method: request.method(), body });
    const send = (data, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(data) });
    if (path === '/api/auth/session') return send({ username: role === 'ADMIN' ? 'admin' : 'operator-a', role });
    if (path === '/api/auth/csrf') return send({ headerName: 'X-CSRF-TOKEN', token: 'test' });
    if (path === '/api/admin/fulfillment/orders') return send([]);
    if (path === '/api/admin/business') return send(catalog());
    if (path.endsWith('/adjust')) {
      if (state.failAdjustment) { state.failAdjustment = false; return send({ detail: '库存操作暂不可用' }, 500); }
      state.stock += body.quantity; return send({ status: 'ADJUSTED' });
    }
    if (path.endsWith('/movements')) return send([{ id: 2, sequenceNo: 2, type: 'MANUAL_ADJUST', stockDelta: 10, reservedDelta: 0, stockAfter: 30, reservedAfter: 0, reason: 'REPLENISH', occurredAt: '2026-12-12T04:00:00Z' }]);
    if (path === '/api/admin/agent/sql/status') return send({ enabled, ready: state.ready });
    if (path === '/api/admin/agent/sql/prepare-index') { state.ready = true; return send({ status: 'INDEXED' }); }
    if (path === '/api/admin/agent/conversations') {
      if (request.method() === 'GET') return send(state.conversations);
      const conversation = { id: state.conversations.length + 1, mode: body.mode || 'METRIC', createdAt: '2026-12-12T04:00:00Z', confirmed: {}, turns: [] };
      state.conversations.push(conversation); return send(conversation);
    }
    const match = /^\/api\/admin\/agent\/conversations\/(\d+)(\/turns)?$/.exec(path);
    if (match) {
      const conversation = state.conversations.find(c => c.id === Number(match[1]));
      if (!match[2]) return send(conversation);
      state.turns++;
      const turn = { id: state.turns, runId: 'run', question: body.question, releaseVersion: 'V1', schemaVersion: 'S1',
        sqlAsOf: '2026-12-12T04:00:00Z', status: 'QUERY', message: '查询成功', durationMs: 10, createdAt: '2026-12-12T04:00:00Z',
        conditions: null, evidence: [], pendingFields: [], path: [], dashboard: null, calculation: '当前可售库存',
        sql: 'SELECT name,stock_quantity-reserved_quantity FROM q_skus',
        sqlResult: { columns: [{ name: 'name', type: 'VARCHAR', unit: null }, { name: 'available', type: 'INTEGER', unit: '件' }],
          rows: [['<img src=x onerror=alert(1)>', 13], ['空值样本', null]], truncated: true, executedAt: '2026-12-12T04:00:01Z', durationMs: 5 } };
      conversation.turns.push(turn); return send(turn);
    }
    return send({ detail: '未预期请求：' + path }, 500);
  });
  return state;
}

test('商品库存入口不隐式写入，失败重试复用幂等键并显示流水', async ({ page }) => {
  const state = await api(page);
  await page.goto('/admin/#/business');
  await expect(page.getByRole('heading', { name: '商品与库存', exact: true })).toBeVisible();
  expect(state.requests.filter(r => r.method !== 'GET')).toHaveLength(0);
  await page.getByRole('button', { name: '调整SKU 1库存' }).click();
  await page.getByLabel('库存调整数量').fill('10');
  await page.getByLabel('库存调整备注').fill('补货');
  await page.getByRole('button', { name: '执行库存调整' }).click();
  await expect(page.getByRole('alert')).toContainText('暂不可用');
  await page.getByRole('button', { name: '执行库存调整' }).click();
  await expect(page.getByRole('status')).toContainText('库存调整已完成');
  const calls = state.requests.filter(r => r.path.endsWith('/adjust'));
  expect(calls).toHaveLength(2); expect(calls[0].body.key).toBe(calls[1].body.key);
  await page.getByRole('button', { name: '查看SKU 1流水' }).click();
  await expect(page.getByRole('region', { name: '库存流水' })).toContainText('MANUAL_ADJUST');
});

test('统一对话复用会话，展示有界结果、空值和版本，商品值按文本显示', async ({ page }) => {
  const state = await api(page);
  await page.goto('/admin/');
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  await expect(page.getByLabel('问数方式')).toHaveCount(0);
  await page.getByRole('button', { name: '准备SQL目录索引' }).click();
  await page.getByLabel('经营问题').fill('当前SKU库存');
  await page.getByRole('button', { name: '发送问题' }).click();
  const table = page.getByRole('table', { name: 'SQL查询结果' });
  await expect(table).toContainText('13'); await expect(table).toContainText('<img src=x onerror=alert(1)>');
  expect(await table.locator('img').count()).toBe(0);
  await expect(page.getByText(/结果已截断/)).toBeVisible();
  await expect(page.getByText(/目录版本 S1/)).toBeVisible();
  expect(state.conversations.at(-1).mode).toBe('METRIC'); expect(state.turns).toBe(1);
  await page.getByLabel('历史会话').selectOption(String(state.conversations.at(-1).id));
  expect(state.turns).toBe(1);
});

test('SQL关闭时不提供模式切换，运营不显示管理员索引操作', async ({ page }) => {
  await api(page, 'OPERATOR', false);
  await page.goto('/admin/');
  await page.getByRole('button', { name: '经营问数', exact: true }).click();
  await expect(page.getByLabel('经营问题')).toBeVisible();
  await expect(page.getByLabel('问数方式')).toHaveCount(0);
  await expect(page.getByRole('button', { name: '准备SQL目录索引' })).toHaveCount(0);
});
