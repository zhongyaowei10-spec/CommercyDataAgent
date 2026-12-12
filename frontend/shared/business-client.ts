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
const base = '/api/admin/business';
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
  };
}
