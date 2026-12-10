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
  refunds: { id: number; reason: string; status: 'REQUESTED' | 'APPROVED' | 'REJECTED' | 'REFUNDED';
    requestedAt: string; reviewedBy: string | null; reviewReason: string | null; reviewedAt: string | null;
    refundedAt: string | null; refundedAmount: number | null }[];
};

export type Checkout = { items: { skuId: number; quantity: number; unitPrice: number }[]; address: Address };

export class TradeError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

async function read<T>(response: Response): Promise<T> {
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new TradeError(response.status, problem?.detail ?? '操作未成功，请重试。');
  }
  return response.json();
}

export async function getTrade<T>(path: string): Promise<T> {
  return read(await fetch(path, { credentials: 'same-origin' }));
}

export async function postTrade<T>(path: string, data?: unknown): Promise<T> {
  const csrf = await getTrade<{ headerName: string; token: string }>('/api/auth/csrf');
  return read(await fetch(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
    body: data === undefined ? undefined : JSON.stringify(data),
  }));
}

export function yuan(amount: number): string {
  return `¥${amount.toFixed(2)}`;
}
