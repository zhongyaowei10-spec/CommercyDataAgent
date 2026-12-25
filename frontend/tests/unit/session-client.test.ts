import { createSessionClient } from '../../shared/session-client';

test('login fetches a CSRF token and submits credentials to the same origin', async () => {
  const requests: Array<{ path: string; init?: RequestInit }> = [];
  const request: typeof fetch = async (input, init) => {
    requests.push({ path: String(input), init });
    if (input === '/api/auth/csrf') {
      return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'test-token' }));
    }
    return new Response(null, { status: 204 });
  };

  await createSessionClient(request).signIn('customer-a', 'demo password');

  expect(requests.map(({ path }) => path)).toEqual(['/api/auth/csrf', '/api/auth/login']);
  expect(requests[1].init?.method).toBe('POST');
  expect(new Headers(requests[1].init?.headers).get('X-CSRF-TOKEN')).toBe('test-token');
  expect(requests[1].init?.body?.toString()).toBe('username=customer-a&password=demo+password');
});

test('an expired session is represented as signed out', async () => {
  const client = createSessionClient(async () => new Response(null, { status: 401 }));
  await expect(client.current()).resolves.toBeNull();
});

test('registration posts JSON with CSRF and never submits a role', async () => {
  const requests: Array<{ path: string; init?: RequestInit }> = [];
  const request: typeof fetch = async (input, init) => {
    requests.push({ path: String(input), init });
    if (input === '/api/auth/csrf') {
      return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'test-token' }));
    }
    return new Response(JSON.stringify({ username: 'new-customer', role: 'CUSTOMER' }), { status: 201 });
  };

  await createSessionClient(request).register('new-customer', 'Commerce123!', '小橙');

  expect(requests.map(({ path }) => path)).toEqual(['/api/auth/csrf', '/api/auth/register']);
  expect(requests[1].init?.method).toBe('POST');
  expect(new Headers(requests[1].init?.headers).get('X-CSRF-TOKEN')).toBe('test-token');
  expect(requests[1].init?.body).toBe('{"username":"new-customer","password":"Commerce123!","nickname":"小橙"}');
});

test('registration surfaces the server reason for duplicate and invalid input', async () => {
  const duplicate = createSessionClient(async input => String(input) === '/api/auth/csrf'
    ? new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'test-token' }))
    : new Response(JSON.stringify({ detail: '该用户名已被占用，请更换后再试。' }), { status: 409 }));
  await expect(duplicate.register('customer-a', 'Commerce123!')).rejects.toThrow('该用户名已被占用，请更换后再试。');

  const invalid = createSessionClient(async input => String(input) === '/api/auth/csrf'
    ? new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'test-token' }))
    : new Response(JSON.stringify({ detail: '用户名须为 3–32 位字母、数字、下划线或连字符。' }), { status: 400 }));
  await expect(invalid.register('ab', 'Commerce123!')).rejects.toThrow('用户名须为 3–32 位字母、数字、下划线或连字符。');
});
