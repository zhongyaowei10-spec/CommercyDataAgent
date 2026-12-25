export type OrderStatus = 'PENDING_PAYMENT' | 'PENDING_SHIPMENT' | 'SHIPPED' | 'COMPLETED'
  | 'REFUND_REQUESTED' | 'REFUND_APPROVED' | 'REFUNDED' | 'CLOSED';

export const statusText: Record<OrderStatus, string> = {
  PENDING_PAYMENT: '待支付',
  PENDING_SHIPMENT: '待发货',
  SHIPPED: '已发货',
  COMPLETED: '已完成',
  REFUND_REQUESTED: '退款待审核',
  REFUND_APPROVED: '待模拟退款',
  REFUNDED: '已退款',
  CLOSED: '已关闭',
};

export type Sku = {
  skuId: number;
  skuCode: string;
  name: string;
  categoryName: string;
  unitPrice: number;
  availableQuantity: number;
};

export type Address = { recipient: string; phone: string; street: string };

export type OrderSummary = {
  orderNumber: string;
  status: OrderStatus;
  totalAmount: number;
  createdAt: string | null;
};

export type OrderDetail = OrderSummary & {
  address: Address | null;
  items: { skuId: number; skuCode: string; productName: string; categoryName: string;
    unitPrice: number; quantity: number; lineAmount: number }[];
  shipment: { carrier: string; trackingNumber: string; shippedAt: string } | null;
  refunds: { id: number; reason: string; status: 'REQUESTED' | 'APPROVED' | 'REJECTED' | 'REFUNDED' | 'FAILED';
    requestedAt: string; reviewedBy: string | null; reviewReason: string | null; reviewedAt: string | null;
    refundedAt: string | null; refundedAmount: number | null }[];
  paymentAttempts?: { attemptNo: number; amount: number; status: string;
    failureCode: string | null; requestedAt: string }[];
};

export type Checkout = { items: { skuId: number; quantity: number; unitPrice: number }[]; address: Address };

export type FieldIssue = { path: string; code: string; message: string };

export class TradeError extends Error {
  constructor(readonly status: number, message: string, readonly issues?: FieldIssue[],
    readonly properties?: Record<string, unknown>) {
    super(message);
  }
}

async function problemError(response: Response): Promise<TradeError> {
  const problem = await response.json().catch(() => null);
  const issues = Array.isArray(problem?.issues)
    ? problem.issues.filter((item: unknown): item is FieldIssue =>
        Boolean(item && typeof item === 'object' && typeof (item as FieldIssue).path === 'string'
          && typeof (item as FieldIssue).message === 'string'))
    : undefined;
  return new TradeError(response.status, problem?.detail ?? '操作未成功，请重试。', issues,
    problem && typeof problem === 'object' ? problem : undefined);
}

async function read<T>(response: Response): Promise<T> {
  if (!response.ok) throw await problemError(response);
  // 204 无响应体，直接返回，避免对空响应调用 json() 抛错。
  if (response.status === 204) return undefined as T;
  return response.json();
}

export type TradeClient = {
  getTrade<T>(path: string): Promise<T>;
  postTrade<T>(path: string, data?: unknown): Promise<T>;
  putTrade?<T>(path: string, data?: unknown): Promise<T>;
  deleteTrade?(path: string, ifMatch?: string): Promise<void>;
};

export function createTradeClient(request: typeof fetch = fetch, isCurrent: () => boolean = () => true): Required<TradeClient> {
  function checkCurrent() {
    if (!isCurrent()) throw new TradeError(401, '登录会话已结束，请重新登录。');
  }
  async function requestData<T>(path: string, init: RequestInit): Promise<T> {
    checkCurrent();
    const response = await request(path, init);
    checkCurrent();
    const data = await read<T>(response);
    // 读取响应体也可能跨越退出登录，不能把旧会话结果交给页面。
    checkCurrent();
    return data;
  }
  async function getTrade<T>(path: string): Promise<T> {
    return requestData<T>(path, { credentials: 'same-origin' });
  }
  async function postTrade<T>(path: string, data?: unknown): Promise<T> {
    const csrf = await getTrade<{ headerName: string; token: string }>('/api/auth/csrf');
    return requestData<T>(path, {
      method: 'POST', credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
      body: data === undefined ? undefined : JSON.stringify(data),
    });
  }
  async function putTrade<T>(path: string, data?: unknown): Promise<T> {
    const csrf = await getTrade<{ headerName: string; token: string }>('/api/auth/csrf');
    return requestData<T>(path, { method: 'PUT', credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token }, body: JSON.stringify(data) });
  }
  async function deleteTrade(path: string, ifMatch?: string): Promise<void> {
    checkCurrent();
    const csrf = await getTrade<{ headerName: string; token: string }>('/api/auth/csrf');
    const headers: Record<string, string> = { [csrf.headerName]: csrf.token };
    if (ifMatch) headers['If-Match'] = ifMatch;
    const response = await request(path, { method: 'DELETE', credentials: 'same-origin', headers });
    checkCurrent();
    if (!response.ok) throw await problemError(response);
    checkCurrent();
  }
  return { getTrade, postTrade, putTrade, deleteTrade };
}

const defaultClient = createTradeClient();
export const getTrade = defaultClient.getTrade;
export const postTrade = defaultClient.postTrade;

export function yuan(amount: number): string {
  return `¥${amount.toFixed(2)}`;
}
