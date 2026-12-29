import { createDevelopmentAccount } from '../../shared/development-account';
import { createWorkspaceSession } from '../../shared/workspace-session';

function memoryStorage() {
  const values = new Map<string, string>();
  return {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value); },
    removeItem: (key: string) => { values.delete(key); },
  };
}

test.each([['admin', 'ADMIN'], ['shop', 'CUSTOMER']] as const)(
  '%s 虚拟账号无需后端即可登录、刷新恢复和退出', async (area, role) => {
    const storage = memoryStorage();
    const request = jest.fn<ReturnType<typeof fetch>, Parameters<typeof fetch>>();
    const { client } = createDevelopmentAccount(area, storage, request);
    await client.signIn('Admin', '1234');
    await expect(client.current()).resolves.toEqual({ username: 'Admin', role });
    const restored = createDevelopmentAccount(area, storage, request);
    await expect(restored.client.current()).resolves.toEqual({ username: 'Admin', role });
    await restored.client.signOut();
    expect(storage.getItem(`commerce-development-account:${area}`)).toBeNull();
    expect(request).not.toHaveBeenCalled();
  },
);

test('错误密码不建立虚拟会话，两端会话独立', async () => {
  const storage = memoryStorage();
  const request = jest.fn<ReturnType<typeof fetch>, Parameters<typeof fetch>>();
  const admin = createDevelopmentAccount('admin', storage, request);
  await expect(admin.client.signIn('Admin', 'wrong')).rejects.toThrow('用户名或密码不正确');
  expect(storage.getItem('commerce-development-account:admin')).toBeNull();
  await admin.client.signIn('Admin', '1234');
  expect(storage.getItem('commerce-development-account:shop')).toBeNull();
  expect(request).not.toHaveBeenCalled();
});

test('首次进入和退出后的登录状态不等待后端返回', async () => {
  const request = jest.fn<ReturnType<typeof fetch>, Parameters<typeof fetch>>(() => new Promise(() => {}));
  const { client } = createDevelopmentAccount('admin', memoryStorage(), request);
  await expect(client.current()).resolves.toBeNull();
  await client.signIn('Admin', '1234');
  await expect(client.current()).resolves.toEqual({ username: 'Admin', role: 'ADMIN' });
  await client.signOut();
  await expect(client.current()).resolves.toBeNull();
  expect(request).not.toHaveBeenCalled();
}, 1000);

test('虚拟业务请求使用本地数据，未知接口不触达后端且不会使登录失效', async () => {
  const request = jest.fn<ReturnType<typeof fetch>, Parameters<typeof fetch>>();
  const development = createDevelopmentAccount('admin', memoryStorage(), request);
  await development.client.signIn('Admin', '1234');
  const expired = jest.fn();
  const workspace = createWorkspaceSession(expired, development.request);
  await expect(workspace.trade.getTrade('/api/admin/business')).resolves.toHaveProperty('products');
  await expect(workspace.trade.postTrade('/api/unknown', {})).rejects.toMatchObject({ status: 404 });
  expect(workspace.isActive()).toBe(true);
  expect(expired).not.toHaveBeenCalled();
  expect(request).not.toHaveBeenCalled();
});

test('真实账号仍使用后端 CSRF 和登录接口', async () => {
  const request = jest.fn(async (input: RequestInfo | URL) => String(input) === '/api/auth/csrf'
    ? new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'real-token' }))
    : new Response(null, { status: 204 }));
  const storage = memoryStorage();
  const { client } = createDevelopmentAccount('admin', storage, request);
  await client.signIn('Admin', '1234');
  await client.signIn('operator', 'real-password');
  expect(request.mock.calls.map(([input]) => input)).toEqual(['/api/auth/csrf', '/api/auth/login']);
  expect(storage.getItem('commerce-development-account:admin')).toBe('real');
});
