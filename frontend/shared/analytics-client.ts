import { getTrade, type TradeClient } from './trade-client';

export type AnalyticsFilters = {
  startDate?: string; endDate?: string; period?: 'RECENT_7_DAYS' | 'THIS_WEEK';
  skuId?: string; categoryId?: string; compare?: boolean; ruleVersion?: string; rangeStart?: string; rangeEnd?: string;
};
export type Bucket = { key: string; label: string; value: number | null };
export type Metrics = { paidAmount: number | null; paidOrders: number | null; quantity: number | null; refundAmount: number | null };
export type AnalyticsRange = { start: string; end: string };
export type Dashboard = {
  ruleVersion: string; range: AnalyticsRange; metrics: Metrics; metricMessages: Record<string, string>;
  queriedAt: string; dataUpdatedAt: string | null;
  pendingShipment: number; pendingRefund: number;
  trend: Bucket[]; categoryRanking: Bucket[]; productRanking: Bucket[];
  comparison: { ruleVersion: string; range: AnalyticsRange; previousMetrics: Metrics;
    paidDifference: number | null; paidChangePercent: number | null; percentageMessage: string | null } | null;
};
export type Detail = { orderNumber: string; skuId: number; skuCode: string; productName: string;
  categoryName: string; quantity: number; amount: number; occurredAt: string };
export type Details = { ruleVersion: string; range: AnalyticsRange; items: Detail[]; limit: number; offset: number; hasMore: boolean };
export type Options = { products: Bucket[]; categories: Bucket[] };

export function analyticsParameters(filters: AnalyticsFilters, extra: Record<string, string> = {}) {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries({ ...filters, ...extra })) {
    if (value !== undefined && value !== '') params.set(key, String(value));
  }
  return params.toString();
}

export function createAnalyticsClient(client: Pick<TradeClient, 'getTrade'>) {
  return {
    dashboard: (filters: AnalyticsFilters) => client.getTrade<Dashboard>(
      '/api/admin/analytics/dashboard?' + analyticsParameters(filters)),
    details: (filters: AnalyticsFilters, metric: string, offset = 0) => client.getTrade<Details>(
      '/api/admin/analytics/details?' + analyticsParameters(filters, { metric, offset: String(offset), limit: '20' })),
  };
}

const defaultClient = createAnalyticsClient({ getTrade });
export const dashboard = defaultClient.dashboard;
export const details = defaultClient.details;
