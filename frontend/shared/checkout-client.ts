import type { TradeClient } from './trade-client';
import type { OrderDetail } from './trade-client';

export type PreviewItem = {
  cartItemId: number; skuId: number; name: string; specification: string;
  quantity: number; unitPrice: number; lineAmount: number; itemRevision: number;
};
export type PriceChange = {
  cartItemId: number; skuId: number; name: string;
  confirmedUnitPrice: number; currentUnitPrice: number;
};
export type CheckoutPreview = {
  previewId: number; addressId: number; addressRevision: number;
  address: { recipient: string; phone: string; street: string };
  items: PreviewItem[]; totalAmount: number; shippingFee: number;
  expiresAt: string; priceChanges: PriceChange[];
};

const base = '/api/customer/checkout';

/** 限时预览与幂等提交客户端；确认价和幂等键由服务端校验。 */
export function createCheckoutClient(client: TradeClient) {
  return {
    createPreview: (addressId: number, acceptPriceChanges = false, excludeInvalid = false) =>
      client.postTrade<CheckoutPreview>(base + '/previews', { addressId, acceptPriceChanges, excludeInvalid }),
    getPreview: (previewId: number) =>
      client.getTrade<CheckoutPreview>(base + '/previews/' + previewId),
    submit: (previewId: number, idempotencyKey: string) =>
      client.postTrade<OrderDetail>(base + '/orders', { previewId, idempotencyKey }),
  };
}
