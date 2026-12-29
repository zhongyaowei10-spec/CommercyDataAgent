import type { Catalog, Movement } from '../business-client';
import type { CustomerAddress, CustomerProfile } from '../customer-client';
import type { CartItem } from '../cart-client';
import type { CheckoutPreview } from '../checkout-client';
import type { OrderDetail, OrderStatus } from '../trade-client';
import type { Draft, Build } from '../knowledge-client';
import type { Conversation } from '../agent-client';
import type { EvaluationDataset, EvaluationVersion, EvaluationRun } from '../evaluation-client';
import type { MediaAsset, ProductMedia } from '../media-client';

export type BrowserStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;
export const sandboxKey = 'commerce-development-business:v1';
export type Sandbox = {
  version: 1; sequence: number; password: string;
  profile: CustomerProfile; addresses: CustomerAddress[]; cart: CartItem[];
  catalog: Catalog; orders: OrderDetail[]; previews: CheckoutPreview[];
  submissions: Record<string, { previewId: number; orderNumber: string }>;
  movements: Record<string, Movement[]>; adjustments: Record<string, string>;
  assets: MediaAsset[]; media: Record<string, ProductMedia>;
  drafts: Draft[]; builds: Build[]; conversations: Conversation[];
  datasets: EvaluationDataset[]; versions: EvaluationVersion[]; runs: EvaluationRun[];
};

export class MockProblem extends Error {
  constructor(readonly status: number, message: string, readonly properties: Record<string, unknown> = {}) {
    super(message);
  }
}
export function requireValue<T>(value: T | null | undefined, message = '模拟记录不存在。'): T {
  if (value == null) throw new MockProblem(404, message);
  return value;
}
export function check(condition: unknown, message: string, status = 400): asserts condition {
  if (!condition) throw new MockProblem(status, message);
}
export const now = () => new Date().toISOString();
export const money = (amount: number) => Math.round((amount + Number.EPSILON) * 100) / 100;
export const nextId = (state: Sandbox) => ++state.sequence;
export function page<T>(items: T[], query: URLSearchParams) {
  const offset = Math.max(0, Number(query.get('offset')) || 0);
  const limit = Math.min(200, Math.max(1, Number(query.get('limit')) || 20));
  return { items: items.slice(offset, offset + limit), total: items.length, offset, limit };
}
export function image(index: number) {
  const colors = ['%23e8c7a8', '%23b9cec4', '%23b8c6d7', '%23d9c2ce'];
  return `data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='480' height='360'%3E%3Crect width='480' height='360' fill='${colors[index % 4]}'/%3E%3Crect x='160' y='85' width='160' height='190' rx='28' fill='%23ffffff' fill-opacity='.7'/%3E%3Ctext x='240' y='320' text-anchor='middle' font-size='20' fill='%23444'%3EDEMO ${index + 1}%3C/text%3E%3C/svg%3E`;
}

export function seedSandbox(): Sandbox {
  const timestamp = now();
  const catalog: Catalog = { categories: [
    { id: 1, code: 'HOME', name: '家居生活', active: true },
    { id: 2, code: 'OUTDOOR', name: '户外出行', active: true },
    { id: 3, code: 'DIGITAL', name: '数码配件', active: true },
  ], products: [], skus: [], limit: 200 };
  const names = ['陶瓷马克杯', '棉麻抱枕', '香氛蜡烛', '收纳篮', '桌面花瓶', '柔软盖毯',
    '轻量双肩包', '保温水壶', '折叠雨伞', '户外坐垫', '旅行收纳袋', '遮阳帽',
    '无线鼠标', '便携充电器', '桌面支架', '编织数据线', '键盘腕托', '耳机收纳包'];
  const assets: MediaAsset[] = [];
  const media: Record<string, ProductMedia> = {};
  for (let index = 0; index < names.length; index++) {
    const id = index + 1;
    const categoryId = Math.floor(index / 6) + 1;
    catalog.products.push({ id, code: `DEMO-P${id}`, name: names[index], categoryId,
      description: `${names[index]}，用于前端交互测试的模拟商品。支持规格选择、购物车与结算。`, status: 'ACTIVE' });
    for (let option = 0; option < 2; option++) {
      const stock = index === 17 ? 0 : 30 + index * 3;
      catalog.skus.push({ id: id * 10 + option, code: `DEMO-S${id}-${option}`, name: names[index], productId: id,
        categoryId, specification: option ? '加大款' : '标准款', unitPrice: 29 + index * 7 + option * 10,
        status: 'ACTIVE', stock, reserved: 0, available: stock });
    }
    assets.push({ id, url: image(index), format: 'svg', width: 480, height: 360, byteSize: 500, status: 'ACTIVE' });
    media[String(id)] = { productId: id, revision: 1, items: [{ assetId: id, url: image(index), format: 'svg',
      width: 480, height: 360, position: 0, primary: true }] };
  }
  const address: CustomerAddress = { id: 1, recipient: '测试顾客', phone: '13800138000',
    street: '上海市浦东新区演示路 88 号', isDefault: true, revision: 1, createdAt: timestamp, updatedAt: timestamp };
  const statuses: OrderStatus[] = ['PENDING_PAYMENT', 'PENDING_SHIPMENT', 'SHIPPED', 'COMPLETED',
    'REFUND_REQUESTED', 'REFUND_APPROVED', 'REFUNDED', 'CLOSED'];
  const orders: OrderDetail[] = statuses.map((status, index) => {
    const sku = catalog.skus[index * 2];
    const createdAt = new Date(Date.now() - index * 86400000).toISOString();
    if (['PENDING_PAYMENT', 'PENDING_SHIPMENT', 'REFUND_REQUESTED', 'REFUND_APPROVED'].includes(status)) {
      sku.reserved = 1; sku.available--;
    }
    return { orderNumber: `DEMO-${1001 + index}`, status, totalAmount: sku.unitPrice, createdAt,
      address: { recipient: address.recipient, phone: address.phone, street: address.street },
      items: [{ skuId: sku.id, skuCode: sku.code, productName: sku.name,
        categoryName: catalog.categories.find(item => item.id === sku.categoryId)!.name,
        unitPrice: sku.unitPrice, quantity: 1, lineAmount: sku.unitPrice }],
      shipment: ['SHIPPED', 'COMPLETED'].includes(status)
        ? { carrier: '模拟快递', trackingNumber: `DEMO-SF-${index}`, shippedAt: createdAt } : null,
      paymentAttempts: status === 'PENDING_PAYMENT' || status === 'CLOSED' ? []
        : [{ attemptNo: 1, amount: sku.unitPrice, status: 'SUCCESS', failureCode: null, requestedAt: createdAt }],
      refunds: status.startsWith('REFUND') ? [{ id: index + 1, reason: '模拟退款申请',
        status: status === 'REFUND_REQUESTED' ? 'REQUESTED' : status === 'REFUND_APPROVED' ? 'APPROVED' : 'REFUNDED',
        requestedAt: createdAt, reviewedBy: status === 'REFUND_REQUESTED' ? null : 'Admin', reviewReason: null,
        reviewedAt: status === 'REFUND_REQUESTED' ? null : createdAt,
        refundedAt: status === 'REFUNDED' ? createdAt : null, refundedAmount: status === 'REFUNDED' ? sku.unitPrice : null }] : [],
    };
  });
  const draft: Draft = { id: 1, revision: 1, sourceVersion: 'V1', createdAt: timestamp,
    entries: [{ entryId: 'demo-paid', knowledgeType: 'METRIC_DEFINITION', title: '实付金额',
      body: '模拟口径：统计区间内已支付订单的商品金额。', targetId: 'paidAmount', expectedIntent: 'QUERY', enabled: true }],
    rules: [{ metricId: 'paidAmount', label: '实付金额', eventType: 'PAYMENT', timeField: 'EVENT_OCCURRED_AT',
      valueField: 'LINE_AMOUNT', aggregation: 'SUM', operation: null, leftMetric: null, rightMetric: null,
      dataset: 'ORDER_ITEMS', dimensions: ['DAY', 'SKU', 'CATEGORY'] }] };
  return { version: 1, sequence: 2000, password: '1234', profile: { username: 'Admin', nickname: '开发测试顾客', role: 'CUSTOMER' },
    addresses: [address], cart: [], catalog, orders, previews: [], submissions: {}, movements: {}, adjustments: {},
    assets, media, drafts: [draft], builds: [{ version: 'V1', draftId: 1, draftRevision: 1, requestedBy: 'Admin',
      status: 'INDEXED', modelId: 'frontend-mock', dimensions: 3, indexedCount: 1, attempts: 1, error: null,
      createdAt: timestamp, activatedAt: timestamp, activatedBy: 'Admin', activationError: null, active: true }],
    conversations: [], datasets: [{ id: 1, name: '前端模拟评测集', createdBy: 'Admin' }],
    versions: [{ id: 1, datasetId: 1, versionNo: 1, sourceVersionId: null, status: 'PUBLISHED', ruleVersion: 'V1',
      contentHash: 'mock-seed-1', changeReason: '前端演示', reviewedBy: 'Admin', reviewedAt: timestamp,
      cases: [{ caseKey: 'demo-paid', question: '本周实付金额是多少？', expectedBehavior: 'QUERY', split: 'DEVELOPMENT',
        definition: { mode: 'FULL_AGENT', knowledgeVersion: 'V1' } }] }],
    runs: [1, 2].map(id => ({ id, datasetVersionId: 1, mode: 'FULL_AGENT', status: 'COMPLETED', qualityStatus: 'PASS',
      baselineId: 'frontend-mock', baselineHash: 'mock-baseline', asOf: timestamp, requestedBy: 'Admin', createdAt: timestamp,
      ruleVersion: 'V1', knowledgeIndexVersion: 'V1', modelId: 'frontend-mock', topK: 5,
      judgeConfigId: null, judgeConfigHash: null, judgeEngineVersion: null, judgePromptVersion: null, judgeModel: null,
      progress: { totalSamples: 1, pendingSamples: 0, runningSamples: 0, completedSamples: 1, errorSamples: 0,
        cancelledSamples: 0, interruptedSamples: 0, scoreSuccess: 1, scoreNotApplicable: 0, scoreError: 0, completedRatio: 1 } })),
  };
}

export function readSandbox(storage: BrowserStorage): Sandbox {
  try {
    const raw = storage.getItem(sandboxKey);
    if (raw) {
      const parsed = JSON.parse(raw) as Sandbox;
      if (parsed.version === 1 && Array.isArray(parsed.catalog?.products) && Array.isArray(parsed.orders)
          && parsed.profile && Array.isArray(parsed.versions) && parsed.submissions && parsed.media) return parsed;
    }
  } catch { /* 旧格式或损坏数据恢复为种子；写入失败仍由请求层明确报告。 */ }
  return seedSandbox();
}
