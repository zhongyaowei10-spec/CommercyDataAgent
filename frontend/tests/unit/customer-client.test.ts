import { createCustomerClient } from '../../shared/customer-client';
import { createTradeClient } from '../../shared/trade-client';

function recordingClient() {
  const requests: Array<{ path: string; init?: RequestInit }> = [];
  const request: typeof fetch = async (input, init) => {
    const path = String(input);
    requests.push({ path, init });
    if (path === '/api/auth/csrf') {
      return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'token-1' }));
    }
    if (init?.method === 'DELETE') {
      return new Response(null, { status: 204 });
    }
    if (path === '/api/customer/password') {
      return new Response(null, { status: 204 });
    }
    return new Response(JSON.stringify({ id: 9, revision: 2 }));
  };
  return { requests, client: createCustomerClient(createTradeClient(request)) };
}

test('资料与地址读取使用本人接口路径', async () => {
  const { requests, client } = recordingClient();

  await client.profile();
  await client.addresses();

  expect(requests.map(request => request.path)).toEqual(['/api/customer/profile', '/api/customer/addresses']);
  expect(requests[0].init).toMatchObject({ credentials: 'same-origin' });
});

test('写请求携带 CSRF 头、JSON 内容与修订号', async () => {
  const { requests, client } = recordingClient();

  await client.updateNickname('小橙');
  await client.createAddress({ recipient: '张小橙', phone: '13800138000', street: '深圳市南山区 1 号', isDefault: true });
  await client.updateAddress(9, { recipient: '李四', phone: '13900139000', street: '深圳市福田区 8 号', revision: 2 });
  await client.setDefaultAddress(9);

  const writes = requests.filter(request => request.path !== '/api/auth/csrf');
  expect(writes.map(request => `${request.init?.method} ${request.path}`)).toEqual([
    'PUT /api/customer/profile',
    'POST /api/customer/addresses',
    'PUT /api/customer/addresses/9',
    'PUT /api/customer/addresses/9/default',
  ]);
  expect(new Headers(writes[0].init?.headers).get('X-CSRF-TOKEN')).toBe('token-1');
  expect(writes[0].init?.body).toBe('{"nickname":"小橙"}');
  expect(writes[2].init?.body).toBe(
    '{"recipient":"李四","phone":"13900139000","street":"深圳市福田区 8 号","revision":2}');
});

test('改密与删除地址接受 204 无响应体', async () => {
  const { requests, client } = recordingClient();

  await expect(client.changePassword('Old-Password-1', 'New-Password-1')).resolves.toBeUndefined();
  await expect(client.deleteAddress(9, 2)).resolves.toBeUndefined();

  expect(requests.filter(request => request.path !== '/api/auth/csrf').map(request => request.path)).toEqual([
    '/api/customer/password', '/api/customer/addresses/9?revision=2',
  ]);
});
