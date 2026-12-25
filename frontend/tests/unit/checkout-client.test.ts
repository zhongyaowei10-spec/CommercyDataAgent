import { createCheckoutClient } from '../../shared/checkout-client';
import { createTradeClient } from '../../shared/trade-client';

test('预览与幂等提交使用独立结算路径并携带 CSRF', async () => {
  const paths: Array<{ path: string; method?: string; body?: string }> = [];
  const request: typeof fetch = async (input, init) => {
    const path = String(input);
    paths.push({ path, method: init?.method, body: typeof init?.body === 'string' ? init.body : undefined });
    if (path === '/api/auth/csrf') return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 't' }));
    if (path.endsWith('/orders')) return new Response(JSON.stringify({ orderNumber: 'ORDER-1' }));
    return new Response(JSON.stringify({ previewId: 7, totalAmount: 318, shippingFee: 0, items: [] }));
  };
  const client = createCheckoutClient(createTradeClient(request));

  await client.createPreview(5);
  await client.submit(7, 'submission-key-1');

  expect(paths.map(p => `${p.method ?? 'GET'} ${p.path}`)).toEqual([
    'GET /api/auth/csrf', 'POST /api/customer/checkout/previews',
    'GET /api/auth/csrf', 'POST /api/customer/checkout/orders',
  ]);
  expect(paths[1].body).toBe('{"addressId":5,"acceptPriceChanges":false,"excludeInvalid":false}');
  expect(paths[3].body).toBe('{"previewId":7,"idempotencyKey":"submission-key-1"}');
});
