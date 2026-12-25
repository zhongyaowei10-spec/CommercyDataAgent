import type { TradeClient } from './trade-client';

export type Category = { id: number; code: string; name: string; active: boolean };
export type Product = { id: number; code: string; name: string; description: string; categoryId: number; status: string };
export type BusinessSku = { id: number; code: string; name: string; productId: number; categoryId: number;
  specification: string; unitPrice: number; status: string; stock: number; reserved: number; available: number };
export type Catalog = { categories: Category[]; products: Product[]; skus: BusinessSku[]; limit: number };
export type CatalogInput = { code: string; name: string; status: string; categoryId?: number; productId?: number;
  description?: string; specification?: string; unitPrice?: number };
export type Adjustment = { quantity: number; reason: string; remark: string; key: string };
export type Movement = { id: number; sequenceNo: number; type: string; stockDelta: number; reservedDelta: number;
  stockAfter: number; reservedAfter: number; reason: string | null; orderId?: number | null; occurredAt: string };
export type Page<T> = { items: T[]; total: number; offset: number; limit: number };
export type ProductRow = { id: number; code: string; name: string; description: string; categoryId: number;
  categoryName: string; status: string; revision: number; createdAt: string | null };
export type SkuRow = { id: number; code: string; name: string; productId: number; productName: string;
  categoryId: number; categoryName: string; specification: string; unitPrice: number; status: string;
  stock: number; reserved: number; available: number };
export type QueryParams = { keyword?: string; categoryId?: number | null; status?: string; offset?: number; limit?: number };
const base = '/api/admin/business';

function queryOf(params: QueryParams) {
  const query = new URLSearchParams({ offset: String(params.offset ?? 0), limit: String(params.limit ?? 20) });
  if (params.keyword) query.set('keyword', params.keyword);
  if (params.categoryId) query.set('categoryId', String(params.categoryId));
  if (params.status) query.set('status', params.status);
  return query.toString();
}
export function createBusinessClient(client: TradeClient) {
  function save(kind: string, id: number | null, data: CatalogInput) {
    if (id === null) return client.postTrade<{ id: number }>(base + '/' + kind, data);
    if (!client.putTrade) throw new Error('当前连接不支持更新操作。');
    return client.putTrade<{ id: number }>(base + '/' + kind + '/' + id, data);
  }
  return {
    catalog: () => client.getTrade<Catalog>(base),
    saveCategory: (id: number | null, data: CatalogInput) => save('categories', id, data),
    saveProduct: (id: number | null, data: CatalogInput) => save('products', id, data),
    saveSku: (id: number | null, data: CatalogInput) => save('skus', id, data),
    adjust: (id: number, data: Adjustment) => client.postTrade<{ status: string }>(base + '/skus/' + id + '/adjust', data),
    movements: (id: number, after = 0) => client.getTrade<Movement[]>(base + '/skus/' + id + '/movements?after=' + after),
    productsPage: (params: QueryParams) => client.getTrade<Page<ProductRow>>(base + '/products?' + queryOf(params)),
    skusPage: (params: QueryParams) => client.getTrade<Page<SkuRow>>(base + '/skus?' + queryOf(params)),
    stocksPage: (params: QueryParams) => client.getTrade<Page<SkuRow>>(base + '/stocks?' + queryOf(params)),
    movementsPage: (id: number, params: QueryParams & { after?: number; fromDate?: string; toDate?: string }) => {
      const query = new URLSearchParams(queryOf(params));
      if (params.after !== undefined) query.set('after', String(params.after));
      if (params.fromDate) query.set('fromDate', params.fromDate);
      if (params.toDate) query.set('toDate', params.toDate);
      return client.getTrade<Page<Movement>>(base + '/skus/' + id + '/movements/page?' + query.toString());
    },
  };
}
