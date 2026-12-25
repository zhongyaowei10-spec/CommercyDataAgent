import type { TradeClient } from './trade-client';

export type CartItem = {
  id: number; skuId: number; skuCode: string; name: string; categoryName: string;
  specification: string; confirmedUnitPrice: number; currentUnitPrice: number;
  quantity: number; availableQuantity: number; selected: boolean; revision: number;
  issue: 'UNAVAILABLE' | 'OUT_OF_STOCK' | 'PRICE_CHANGED' | null;
};

const base = '/api/customer/cart';

/** 本人购物车客户端；所有条目归属由服务端身份决定。 */
export function createCartClient(client: TradeClient) {
  return {
    list: () => client.getTrade<CartItem[]>(base),
    add: (skuId: number, quantity: number) =>
      client.postTrade<CartItem>(base, { skuId, quantity }),
    updateQuantity: (id: number, quantity: number, revision: number) =>
      client.putTrade<CartItem>(base + '/items/' + id, { quantity, revision }),
    updateSelected: (id: number, selected: boolean, revision: number) =>
      client.putTrade<CartItem>(base + '/items/' + id + '/selected', { selected, revision }),
    remove: (id: number, revision: number) =>
      client.deleteTrade(base + '/items/' + id + '?revision=' + revision),
  };
}
