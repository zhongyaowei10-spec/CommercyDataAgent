import { createCartClient } from '../../shared/cart-client';
import { createTradeClient } from '../../shared/trade-client';

test('购物车读取、加入、修改与删除使用本人路径和修订号', async () => {
  const requests: Array<{ path: string; init?: RequestInit }> = [];
  const request: typeof fetch = async (input, init) => {
    const path = String(input);
    requests.push({ path, init });
    if (path === '/api/auth/csrf') return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 't' }));
    if (init?.method === 'DELETE') return new Response(null, { status: 204 });
    return new Response(JSON.stringify({ id: 3, revision: 2 }));
  };
  const client = createCartClient(createTradeClient(request));

  await client.list();
  await client.add(1, 2);
  await client.updateQuantity(3, 4, 2);
  await client.updateSelected(3, false, 3);
  await client.remove(3, 4);

  expect(requests.map(r => `${r.init?.method ?? 'GET'} ${r.path}`)).toEqual([
    'GET /api/customer/cart',
    'GET /api/auth/csrf', 'POST /api/customer/cart',
    'GET /api/auth/csrf', 'PUT /api/customer/cart/items/3',
    'GET /api/auth/csrf', 'PUT /api/customer/cart/items/3/selected',
    'GET /api/auth/csrf', 'DELETE /api/customer/cart/items/3?revision=4',
  ]);
  expect(requests[4].init?.body).toBe('{"quantity":4,"revision":2}');
  expect(requests[6].init?.body).toBe('{"selected":false,"revision":3}');
});
