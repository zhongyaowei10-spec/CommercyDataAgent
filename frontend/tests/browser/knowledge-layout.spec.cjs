const { test, expect } = require('@playwright/test');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '../../admin/dist');
const origin = 'http://127.0.0.1:19145';

async function setup(page, options = {}) {
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  const requests = [];
  const rule = { metricId: 'paidAmount', label: '支付金额', eventType: 'PAYMENT', timeField: 'EVENT_OCCURRED_AT',
    valueField: 'LINE_AMOUNT', aggregation: 'SUM', operation: null, leftMetric: null, rightMetric: null,
    dataset: 'ORDER_ITEMS', dimensions: ['DAY', 'SKU', 'CATEGORY'], skuFilter: null, categoryFilter: null };
  const draft = { id: 12, revision: 3, sourceVersion: 'V20261225.01', createdAt: '2026-12-25T08:30:00Z',
    rules: [rule], entries: Array.from({ length: 12 }, (_, i) => ({
      entryId: 'entry-' + i, knowledgeType: i % 2 ? 'BUSINESS_ALIAS' : 'METRIC_DEFINITION',
      title: i ? '支付金额知识 ' + i : '支付金额统计口径',
      body: '按支付成功事件时间统计订单明细金额。退款金额单独核算。'.repeat(i === 0 ? 20 : 1),
      targetId: 'paidAmount', expectedIntent: 'QUERY', enabled: i !== 11,
    })) };
  let builds = [
    { version: 'candidate-12-r3', draftId: 12, draftRevision: 3, requestedBy: 'admin', status: 'INDEXED',
      modelId: 'embedding-demo', dimensions: 1536, indexedCount: 12, attempts: 1, createdAt: draft.createdAt,
      activatedAt: null, activatedBy: null, error: null, activationError: null, active: false, spaceId: 'abcdef1234567890' },
    { version: 'V20261225.01', draftId: 10, draftRevision: 4, requestedBy: 'admin', status: 'INDEXED',
      modelId: 'embedding-demo', dimensions: 1536, indexedCount: 8, attempts: 1, createdAt: draft.createdAt,
      activatedAt: draft.createdAt, activatedBy: 'admin', error: null, activationError: null, active: true },
    { version: 'failed-11', draftId: 11, draftRevision: 2, requestedBy: 'admin', status: 'FAILED',
      modelId: 'embedding-demo', dimensions: 1536, indexedCount: 0, attempts: 1, createdAt: draft.createdAt,
      activatedAt: null, activatedBy: null, error: '模型暂不可用，请重试', activationError: null, active: false },
  ];
  let failSave = options.failSave;
  await page.route('**/*', async route => {
    const request = route.request();
    const url = new URL(request.url());
    const pathname = url.pathname;
    const send = (body, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (pathname.startsWith('/api/')) {
      requests.push({ path: pathname, method: request.method(), body: request.postData() ? request.postDataJSON() : null });
      if (pathname === '/api/auth/session') return send({ username: 'admin', role: 'ADMIN' });
      if (pathname === '/api/auth/csrf') return send({ headerName: 'X-CSRF-TOKEN', token: 'test' });
      if (pathname === '/api/health') return send({ postgresql: 'UP', pgvector: 'READY', knowledge: 'READY', embedding: 'UP', worker: 'DISABLED' });
      if (pathname === '/api/admin/analytics/fields') return send([{ id: 'LINE_AMOUNT', label: '明细金额' }]);
      if (pathname === '/api/admin/knowledge/drafts') return send(options.empty ? [] : [draft]);
      if (pathname === '/api/admin/knowledge/builds') return send(options.empty ? [] : builds);
      if (pathname === '/api/admin/knowledge/drafts/12') return send(draft);
      if (pathname.endsWith('/entries')) {
        if (failSave) { failSave = false; return send({ detail: '保存失败，请重试' }, 500); }
        const { revision, ...entry } = request.postDataJSON();
        entry.entryId ??= 'new-entry';
        const index = draft.entries.findIndex(item => item.entryId === entry.entryId);
        if (index >= 0) draft.entries[index] = entry; else draft.entries.unshift(entry);
        draft.revision++;
        return send(draft);
      }
      if (pathname.endsWith('/rules')) {
        const value = request.postDataJSON().rule;
        const index = draft.rules.findIndex(item => item.metricId === value.metricId);
        if (index >= 0) draft.rules[index] = value; else draft.rules.push(value);
        draft.revision++;
        return send(draft);
      }
      if (pathname.endsWith('/validate')) return send({});
      if (pathname.endsWith('/preview')) return send({ revision: draft.revision,
        current: { ruleVersion: 'V20261225.01', metrics: { paidAmount: 100 } },
        candidate: { ruleVersion: 'candidate-12-r3', metrics: { paidAmount: 120 } } });
      if (pathname.endsWith('/search')) return send([draft.entries[0]]);
      if (pathname.endsWith('/trial')) return send({ status: 'QUERY', releaseVersion: 'candidate-12-r3', message: '候选试问完成', path: ['QUERY'], evidence: [] });
      if (pathname.endsWith('/retry')) return send({});
      return send({ detail: '未模拟的接口 ' + pathname }, 500);
    }
    let file = path.resolve(root, pathname.replace(/^\/admin\//, '') || 'index.html');
    if (!file.startsWith(root + path.sep) && file !== root) return route.abort();
    if (!fs.existsSync(file) || !fs.statSync(file).isFile()) file = path.join(root, 'index.html');
    const type = file.endsWith('.js') ? 'text/javascript' : file.endsWith('.css') ? 'text/css' : file.endsWith('.png') ? 'image/png' : 'text/html';
    return route.fulfill({ path: file, contentType: type });
  });
  await page.goto(origin + '/admin/#/knowledge');
  await expect(page.getByRole('heading', { name: '知识与规则', exact: true })).toBeVisible();
  if (!options.empty) await page.getByLabel('当前草稿', { exact: true }).selectOption('12');
  return { requests, errors, draft };
}
async function noOverflow(page) {
  const layout = await page.evaluate(() => ({
    width: innerWidth, scroll: document.documentElement.scrollWidth,
    outside: [...document.querySelectorAll('body *')].filter(el => el.getBoundingClientRect().right > innerWidth + 1 && getComputedStyle(el).position !== 'fixed').slice(0, 8).map(el => ({ tag: el.tagName, class: el.className, right: el.getBoundingClientRect().right })),
  }));
  expect(layout.scroll, JSON.stringify(layout)).toBeLessThanOrEqual(layout.width);
}
async function dialogInsideViewport(page) {
  const box = await page.getByRole('dialog').boundingBox();
  const viewport = page.viewportSize();
  expect(box.x).toBeGreaterThanOrEqual(0);
  expect(box.y).toBeGreaterThanOrEqual(0);
  expect(box.x + box.width).toBeLessThanOrEqual(viewport.width + 1);
  expect(box.y + box.height).toBeLessThanOrEqual(viewport.height + 1);
}

test('知识列表、筛选分页与编辑弹窗保留失败草稿', async ({ page }) => {
  const state = await setup(page, { failSave: true });
  await expect(page.locator('.catalog-panel tbody tr')).toHaveCount(10);
  await expect(page.getByLabel('知识标题', { exact: true })).toHaveCount(0);
  expect(state.requests.filter(item => item.method !== 'GET')).toHaveLength(0);
  await page.getByRole('button', { name: '下一页', exact: true }).click();
  await expect(page.locator('.catalog-panel tbody tr')).toHaveCount(2);
  await page.getByRole('button', { name: '上一页', exact: true }).click();
  await page.getByLabel('搜索知识或规则').fill('统计口径');
  await page.getByRole('button', { name: '查询', exact: true }).click();
  await expect(page.locator('.catalog-panel tbody tr')).toHaveCount(1);
  await page.getByRole('button', { name: '重置', exact: true }).click();
  await page.getByRole('button', { name: '＋ 新增知识', exact: true }).click();
  await page.getByLabel('知识标题', { exact: true }).fill('新增测试知识');
  await page.getByLabel('知识正文', { exact: true }).fill('草稿知识正文');
  await page.getByRole('button', { name: '保存知识', exact: true }).click();
  await expect(page.getByRole('dialog').getByRole('alert')).toContainText('保存失败');
  await expect(page.getByLabel('知识标题', { exact: true })).toHaveValue('新增测试知识');
  await page.getByRole('button', { name: '保存知识', exact: true }).click();
  await expect(page.getByRole('dialog')).not.toBeVisible();
  await expect(page.getByRole('region', { name: '知识条目', exact: true })).toContainText('新增测试知识');
  await page.getByRole('button', { name: '编辑知识 新增测试知识', exact: true }).click();
  await expect(page.getByLabel('知识标题', { exact: true })).toHaveValue('新增测试知识');
  await page.getByLabel('知识正文', { exact: true }).fill('尚未保存的修改');
  page.once('dialog', prompt => prompt.dismiss());
  await page.keyboard.press('Escape');
  await expect(page.getByRole('dialog')).toBeVisible();
  page.once('dialog', prompt => prompt.accept());
  await page.keyboard.press('Escape');
  await expect(page.getByRole('dialog')).not.toBeVisible();
  await page.getByRole('button', { name: '查看知识 新增测试知识', exact: true }).click();
  await expect(page.getByRole('dialog').locator('.entry-body')).toHaveText('草稿知识正文');
  await page.keyboard.press('Escape');
  expect(state.errors).toEqual([]);
});

test('规则、试算、检索与发布检查使用所选版本', async ({ page }) => {
  const state = await setup(page);
  await page.getByRole('button', { name: /^指标规则/ }).click();
  await page.getByRole('button', { name: '编辑规则 支付金额' }).click();
  await expect(page.getByLabel('指标标识')).toHaveValue('paidAmount');
  await page.getByLabel('固定商品标识（可空）').fill('1');
  await page.getByRole('button', { name: '保存指标规则', exact: true }).click();
  await page.getByRole('button', { name: '＋ 新增指标规则' }).click();
  await expect(page.getByLabel('固定商品标识（可空）')).toHaveValue('');
  await page.getByRole('button', { name: '关闭弹窗' }).click();
  await page.getByRole('button', { name: '校验与试算', exact: true }).click();
  await page.getByRole('button', { name: '校验规则', exact: true }).click();
  await expect(page.getByRole('dialog').getByRole('status')).toContainText('规则校验通过');
  await page.getByLabel('试算开始日期').fill('2026-12-01');
  await page.getByLabel('试算结束日期').fill('2026-12-28');
  await page.getByRole('button', { name: '对比试算' }).click();
  await expect(page.getByRole('region', { name: '试算结果' })).toContainText('120');
  await page.getByRole('button', { name: '关闭弹窗' }).click();
  await page.getByRole('button', { name: '候选检索与试问', exact: true }).click();
  await page.getByLabel('候选检索内容').fill('支付金额');
  await page.getByRole('button', { name: '检索候选知识', exact: true }).click();
  await expect(page.getByRole('dialog').locator('.result-list')).toContainText('支付金额统计口径');
  await page.getByLabel('候选试问', { exact: true }).fill('本周支付金额');
  await page.getByRole('button', { name: '按候选版试问' }).click();
  await expect(page.getByRole('article', { name: '候选试问结果' })).toContainText('候选试问完成');
  await page.getByRole('button', { name: '关闭弹窗' }).click();
  await page.getByRole('button', { name: /^草稿与版本/ }).click();
  await page.getByRole('row').filter({ hasText: 'candidate-12-r3' }).getByRole('button', { name: '发布检查' }).click();
  await expect(page.getByRole('dialog')).toContainText('发布时自动校验');
  await expect(page.getByRole('dialog').locator('.check-list .done')).toHaveCount(1);
  await page.getByRole('button', { name: '关闭弹窗' }).click();
  page.once('dialog', prompt => prompt.dismiss());
  await page.getByRole('row').filter({ hasText: 'candidate-12-r3' }).getByRole('button', { name: '发布生效' }).click();
  expect(state.requests.some(item => item.path.endsWith('/activate'))).toBe(false);
  await page.getByRole('row').filter({ hasText: 'failed-11' }).getByRole('button', { name: '重试构建' }).click();
  await expect.poll(() => state.requests.some(item => item.path.endsWith('/retry'))).toBe(true);
  expect(state.errors).toEqual([]);
});

test('桌面、平板和手机布局及弹窗尺寸达标', async ({ page }) => {
  const state = await setup(page);
  for (const width of [1536, 1440, 1280, 1024, 768, 390, 360]) {
    await page.setViewportSize({ width, height: 1000 });
    await noOverflow(page);
    await page.getByRole('button', { name: '＋ 新增知识', exact: true }).click();
    await dialogInsideViewport(page);
    if (width === 1440) await page.screenshot({ path: 'test-results/knowledge-entry-desktop.png', fullPage: true });
    if (width === 390) await page.screenshot({ path: 'test-results/knowledge-entry-mobile.png', fullPage: false });
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).not.toBeVisible();
    await page.getByRole('button', { name: '校验与试算', exact: true }).click();
    await dialogInsideViewport(page);
    await page.keyboard.press('Escape');
  }
  await page.setViewportSize({ width: 1536, height: 1120 });
  await page.screenshot({ path: 'test-results/knowledge-desktop.png', fullPage: true });
  await page.getByRole('button', { name: /^指标规则/ }).click();
  await page.screenshot({ path: 'test-results/knowledge-rules.png', fullPage: true });
  await page.getByRole('button', { name: /^草稿与版本/ }).click();
  await page.screenshot({ path: 'test-results/knowledge-versions.png', fullPage: true });
  expect(state.errors).toEqual([]);
});

test('空数据引导与只读详情不会触发写入', async ({ page }) => {
  const state = await setup(page, { empty: true });
  await expect(page.getByText('尚无已发布版本', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: '＋ 新增知识' })).toBeDisabled();
  await page.getByRole('button', { name: '新建草稿', exact: true }).click();
  await expect(page.getByRole('dialog')).toContainText('创建独立草稿');
  await page.keyboard.press('Escape');
  expect(state.requests.filter(item => item.method !== 'GET')).toHaveLength(0);
  expect(state.errors).toEqual([]);
});
