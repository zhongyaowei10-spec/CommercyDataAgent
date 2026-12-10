import { createSessionClient } from '../../frontend/shared/session-client';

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
