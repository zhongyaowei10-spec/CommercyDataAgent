import { createBusinessClient } from '../../shared/business-client';
import { createTradeClient } from '../../shared/trade-client';

afterEach(() => jest.restoreAllMocks());
test('updates catalog with same origin CSRF and retains caller adjustment key', async () => {
  const fetcher = jest.spyOn(globalThis, 'fetch').mockImplementation(async input => new Response(JSON.stringify(
    String(input) === '/api/auth/csrf' ? { headerName: 'X-CSRF-TOKEN', token: 'csrf' } : { id: 1, status: 'ADJUSTED' })));
  const api = createBusinessClient(createTradeClient(globalThis.fetch));
  await api.saveProduct(1, { code: 'P-1', name: '商品', categoryId: 1, status: 'ACTIVE' });
  expect(fetcher.mock.calls[1][1]?.method).toBe('PUT');
  expect(new Headers(fetcher.mock.calls[1][1]?.headers).get('X-CSRF-TOKEN')).toBe('csrf');
  await api.adjust(1, { quantity: 10, reason: 'REPLENISH', remark: '补货', key: 'keep-this-key' });
  expect(JSON.parse(fetcher.mock.calls[3][1]?.body as string).key).toBe('keep-this-key');
});
