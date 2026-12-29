import { createDevelopmentAccount } from '../../shared/development-account';
import { createWorkspaceSession } from '../../shared/workspace-session';
import { createStorefrontClient } from '../../shared/storefront-client';
import { createCartClient } from '../../shared/cart-client';
import { createCheckoutClient } from '../../shared/checkout-client';
import { createCustomerClient } from '../../shared/customer-client';
import { createBusinessClient } from '../../shared/business-client';
import { createKnowledgeClient } from '../../shared/knowledge-client';
import { createEvaluationClient } from '../../shared/evaluation-client';
import { createAgentClient } from '../../shared/agent-client';
import { createAnalyticsClient } from '../../shared/analytics-client';
import { createMediaClient } from '../../shared/media-client';
import { sandboxKey, type BrowserStorage } from '../../shared/development/state';
import type { OrderDetail } from '../../shared/trade-client';

function memoryStorage(): BrowserStorage {
  const values = new Map<string, string>();
  return { getItem: key => values.get(key) ?? null, setItem: (key, value) => { values.set(key, value); },
    removeItem: key => { values.delete(key); } };
}
async function setup(dataStorage = memoryStorage(), area: 'admin' | 'shop' = 'shop') {
  const network = jest.fn<Promise<Response>, Parameters<typeof fetch>>(() => { throw new Error('不允许访问后端'); });
  const account = createDevelopmentAccount(area, memoryStorage(), network, dataStorage);
  await account.client.signIn('Admin', '1234');
  const trade = createWorkspaceSession(jest.fn(), account.request).trade;
  return { account, trade, network, dataStorage, catalog: createStorefrontClient(account.request),
    cart: createCartClient(trade), checkout: createCheckoutClient(trade), customer: createCustomerClient(trade),
    business: createBusinessClient(trade), knowledge: createKnowledgeClient(trade), evaluation: createEvaluationClient(trade),
    agent: createAgentClient(trade), analytics: createAnalyticsClient(trade), media: createMediaClient(trade, account.request) };
}

test('离线目录支持分类、搜索、分页、售罄和刷新后恢复；重置恢复种子', async () => {
  const app = await setup();
  expect(await app.catalog.categories()).toHaveLength(3);
  const products = await app.catalog.products('', null, 0);
  expect(products.items).toHaveLength(12); expect(products.total).toBe(18);
  expect((await app.catalog.products('', null, 12)).items).toHaveLength(6);
  expect((await app.catalog.products('马克杯', 1, 0)).items).toHaveLength(1);
  expect((await app.catalog.detail(18)).skus.every(item => item.soldOut)).toBe(true);
  await app.customer.updateNickname('离线编辑');
  const refreshed = await setup(app.dataStorage);
  expect((await refreshed.customer.profile()).nickname).toBe('离线编辑');
  refreshed.account.reset();
  expect((await refreshed.customer.profile()).nickname).toBe('开发测试顾客');
  expect(app.network).not.toHaveBeenCalled();
});

test('完整购买、幂等提交、后台发货与确认收货在同源模拟数据上联动', async () => {
  const app = await setup();
  const before = (await app.catalog.detail(1)).skus[0];
  const added = await app.cart.add(before.skuId, 2);
  await expect(app.cart.updateQuantity(added.id, 3, 0)).rejects.toMatchObject({ status: 409 });
  const preview = await app.checkout.createPreview(1);
  const order = await app.checkout.submit(preview.previewId, 'purchase-1');
  expect(order.totalAmount).toBe(before.unitPrice * 2);
  expect((await app.checkout.submit(preview.previewId, 'purchase-1')).orderNumber).toBe(order.orderNumber);
  expect((await app.catalog.detail(1)).skus[0].availableQuantity).toBe(before.availableQuantity - 2);
  expect(await app.cart.list()).toHaveLength(0);
  const path = '/api/customer/orders/' + order.orderNumber;
  await app.trade.postTrade(path + '/pay');
  await expect(app.trade.postTrade(path + '/pay')).rejects.toMatchObject({ status: 409 });
  const admin = await setup(app.dataStorage, 'admin');
  await admin.trade.postTrade('/api/admin/fulfillment/orders/' + order.orderNumber + '/ship', { carrier: '测试快递', trackingNumber: 'MOCK001' });
  const completed = await app.trade.postTrade<OrderDetail>(path + '/receive');
  expect(completed.status).toBe('COMPLETED');
  expect(completed.shipment?.trackingNumber).toBe('MOCK001');
  expect((await admin.business.movements(before.skuId)).map(item => item.type)).toEqual(['RESERVE', 'SHIP']);
  expect(app.network).not.toHaveBeenCalled(); expect(admin.network).not.toHaveBeenCalled();
});

test('退款审核与退款释放库存；非法状态不改变已保存数据', async () => {
  const app = await setup();
  const orderPath = '/api/customer/orders/DEMO-1002';
  const detail = await app.trade.getTrade<OrderDetail>(orderPath);
  const before = (await app.business.catalog()).skus.find(item => item.id === detail.items[0].skuId)!;
  const requested = await app.trade.postTrade<OrderDetail>(orderPath + '/refund-request', { reason: '测试退款' });
  const adminPath = '/api/admin/fulfillment/orders/DEMO-1002';
  await app.trade.postTrade(adminPath + '/refund-review', { refundId: requested.refunds[0].id, approved: true, reason: '通过' });
  expect((await app.trade.postTrade<OrderDetail>(adminPath + '/refund')).status).toBe('REFUNDED');
  expect((await app.business.catalog()).skus.find(item => item.id === before.id)!.available).toBe(before.available + 1);
  const saved = app.dataStorage.getItem(sandboxKey);
  await expect(app.trade.postTrade(orderPath + '/receive')).rejects.toMatchObject({ status: 409 });
  expect(app.dataStorage.getItem(sandboxKey)).toBe(saved);
});

test('地址编辑版本冲突、默认地址及模拟改密后重新登录', async () => {
  const app = await setup();
  const added = await app.customer.createAddress({ recipient: '新收件人', phone: '13900139000', street: '测试路 1 号', isDefault: true });
  expect((await app.customer.addresses()).filter(item => item.isDefault).map(item => item.id)).toEqual([added.id]);
  await expect(app.customer.updateAddress(added.id, { ...added, revision: 0 })).rejects.toMatchObject({ status: 409 });
  await app.customer.deleteAddress(added.id, added.revision);
  expect((await app.customer.addresses())[0].isDefault).toBe(true);
  await app.customer.changePassword('1234', 'NewPassword123');
  await expect(app.account.client.current()).resolves.toBeNull();
  await expect(app.account.client.signIn('Admin', '1234')).rejects.toThrow();
  await app.account.client.signIn('Admin', 'NewPassword123');
  expect((await app.account.client.current())?.username).toBe('Admin');
});

test('目录修改、库存幂等调整、价格变化及缺货预览', async () => {
  const app = await setup();
  const added = await app.cart.add(10, 2);
  const source = (await app.business.catalog()).skus.find(item => item.id === 10)!;
  const input = { code: source.code, name: source.name, status: source.status, productId: source.productId,
    specification: source.specification, unitPrice: source.unitPrice + 1 };
  await app.business.saveSku(10, input);
  await expect(app.checkout.createPreview(1)).rejects.toMatchObject({ status: 409,
    properties: { priceChanges: expect.arrayContaining([expect.objectContaining({ skuId: 10, currentUnitPrice: source.unitPrice + 1 })]) } });
  expect((await app.checkout.createPreview(1, true)).totalAmount).toBe((source.unitPrice + 1) * 2);
  const adjustment = { quantity: -source.available, reason: 'COUNT', remark: '测试清空', key: 'stock-1' };
  await app.business.adjust(10, adjustment); await app.business.adjust(10, adjustment);
  expect((await app.business.movements(10))).toHaveLength(1);
  await expect(app.checkout.createPreview(1, true)).rejects.toMatchObject({ status: 409 });
  await expect(app.cart.updateQuantity(added.id, 2, 1)).rejects.toMatchObject({ status: 409 });
  await expect(app.business.adjust(10, { ...adjustment, key: 'stock-2', quantity: -1 })).rejects.toMatchObject({ status: 409 });
  expect((await app.business.productsPage({ keyword: '马克杯' })).total).toBe(1);
});

test('看板、问数和知识编辑构建发布使用模拟结果', async () => {
  const app = await setup(undefined, 'admin');
  expect((await app.analytics.dashboard({})).metrics.paidAmount).toBeGreaterThan(0);
  const filtered = await app.analytics.dashboard({ categoryId: '3', compare: true });
  expect(filtered.metrics.paidAmount).toBe(0);
  expect(filtered.comparison).not.toBeNull();
  const conversation = await app.agent.startConversation();
  const reply = await app.agent.askAgent(conversation.id, '本周实付多少');
  expect(reply.message).toContain('前端模拟');
  expect((await app.agent.readConversation(conversation.id)).turns).toHaveLength(1);
  expect((await app.agent.askAgent(conversation.id, '生成SQL', { returnSql: true, returnQueryResult: false })).status).toBe('SQL_GENERATED');
  let draft = await app.knowledge.createDraft();
  draft = await app.knowledge.saveEntry(draft, { knowledgeType: 'BUSINESS_ALIAS', title: '流水', body: '流水对应实付金额',
    targetId: 'paidAmount', enabled: true, expectedIntent: 'QUERY' });
  await expect(app.knowledge.saveEntry({ ...draft, revision: 0 }, draft.entries[0])).rejects.toMatchObject({ status: 409 });
  const build = await app.knowledge.build(draft);
  expect((await app.knowledge.activate(build.version)).activeVersion).toBe(build.version);
  expect(await app.knowledge.search(build.version, '流水', 'BUSINESS_ALIAS')).toHaveLength(1);
  expect(app.network).not.toHaveBeenCalled();
});

test('损坏的浏览器数据可恢复，真实登录模式重置后立即回到离线入口', async () => {
  const data = memoryStorage();
  data.setItem(sandboxKey, 'invalid-json');
  const app = await setup(data);
  expect((await app.business.catalog()).products).toHaveLength(18);
  const session = memoryStorage();
  session.setItem('commerce-development-account:admin', 'real');
  const request = jest.fn<Promise<Response>, Parameters<typeof fetch>>(() => new Promise(() => {}));
  const account = createDevelopmentAccount('admin', session, request, data);
  account.reset();
  await expect(account.client.current()).resolves.toBeNull();
  expect(request).not.toHaveBeenCalled();
});

test('评测草稿编辑发布、任务取消重试与报告对比', async () => {
  const app = await setup(undefined, 'admin');
  let version = await app.evaluation.createDataset({ name: '交互测试集', ruleVersion: 'V1', changeReason: '测试' });
  version = await app.evaluation.saveCase(version.id, { caseKey: 'test', question: '今天收入', expectedBehavior: 'QUERY',
    split: 'DEVELOPMENT', definition: {} }, version.contentHash);
  version = await app.evaluation.publishVersion(version.id, version.contentHash);
  await expect(app.evaluation.saveCase(version.id, version.cases![0], version.contentHash)).rejects.toMatchObject({ status: 409 });
  const run = await app.evaluation.createRun({ datasetVersionId: version.id, baselineId: 'demo', baselineHash: 'demo',
    asOf: new Date().toISOString(), topK: 5, mode: 'FULL_AGENT' });
  expect((await app.evaluation.cancelRun(run.id)).status).toBe('CANCELLED');
  expect((await app.evaluation.retryRun(run.id)).status).toBe('RUNNING');
  expect((await app.evaluation.report(1)).samples).toHaveLength(1);
  expect((await app.evaluation.compare(1, 2)).comparable).toBe(true);
});

test('媒体上传关联、并发读取与存储失败不损坏原有状态', async () => {
  const app = await setup(undefined, 'admin');
  const asset = await app.media.upload(new File([new Uint8Array([137, 80, 78, 71])], 'test.png', { type: 'image/png' }));
  const current = await app.media.list(1);
  await app.media.save(1, current.revision, [{ assetId: asset.id, position: 0, primary: true }]);
  expect((await app.catalog.detail(1)).imageUrls[0]).toMatch(/^data:image\/png;base64,/);
  await expect(app.media.cleanup(asset.id)).rejects.toMatchObject({ status: 409 });
  await Promise.all([app.customer.updateNickname('并发编辑'), app.business.catalog()]);
  expect((await app.customer.profile()).nickname).toBe('并发编辑');
  const saved = app.dataStorage.getItem(sandboxKey);
  const setItem = app.dataStorage.setItem;
  app.dataStorage.setItem = () => { throw new Error('quota'); };
  await expect(app.customer.updateNickname('不能保存')).rejects.toMatchObject({ status: 507 });
  app.dataStorage.setItem = setItem;
  expect(app.dataStorage.getItem(sandboxKey)).toBe(saved);
});
