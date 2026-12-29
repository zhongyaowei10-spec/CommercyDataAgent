import { createSessionClient, type Session } from './session-client';
import { createMockServer } from './development/server';
import { readSandbox, sandboxKey, type BrowserStorage } from './development/state';

/** 仅由开发模式入口接入；虚拟身份及业务数据完全保存在浏览器。 */
export function createDevelopmentAccount(
  area: 'shop' | 'admin',
  storage: BrowserStorage,
  request: typeof fetch = fetch,
  dataStorage: BrowserStorage = storage,
) {
  const key = `commerce-development-account:${area}`;
  const session: Session = { username: 'Admin', role: area === 'admin' ? 'ADMIN' : 'CUSTOMER' };
  const mockRequest = createMockServer(dataStorage);
  const json = (data: unknown, status = 200) => new Response(JSON.stringify(data), {
    status, headers: { 'Content-Type': 'application/json' },
  });

  const developmentRequest: typeof fetch = async (input, init) => {
    const path = String(input);
    const method = init?.method ?? 'GET';
    if (path === '/api/auth/login' && method === 'POST') {
      const credentials = new URLSearchParams(String(init?.body ?? ''));
      if (credentials.get('username') === 'Admin') {
        if (credentials.get('password') !== readSandbox(dataStorage).password) return json({}, 401);
        storage.setItem(key, 'active');
        return new Response(null, { status: 204 });
      }
      const response = await request(input, init);
      if (response.ok) storage.setItem(key, 'real');
      return response;
    }
    // 虚拟会话的退出不依赖后端；真实账号继续使用后端 CSRF。
    if (path === '/api/auth/csrf' && method === 'GET' && storage.getItem(key) === 'active') {
      return json({ headerName: 'X-CSRF-TOKEN', token: 'development-only' });
    }
    if (storage.getItem(key) === 'active') {
      if (path === '/api/auth/session' && method === 'GET') return json(session);
      if (path === '/api/auth/logout' && method === 'POST') {
        storage.removeItem(key);
        return new Response(null, { status: 204 });
      }
      const response = await mockRequest(input, init);
      if (response.ok && path === '/api/customer/password') storage.removeItem(key);
      return response;
    }
    // 首次打开直接显示登录表单，不能等待不可用后端的会话请求。
    if (path === '/api/auth/session' && storage.getItem(key) !== 'real') return json({}, 401);
    if (path.startsWith('/api/public/catalog/') && storage.getItem(key) !== 'real') return mockRequest(input, init);
    const response = await request(input, init);
    if (path === '/api/auth/logout' && response.ok) storage.removeItem(key);
    return response;
  };
  const client = createSessionClient(developmentRequest);
  return {
    request: developmentRequest,
    isVirtual: () => storage.getItem(key) === 'active',
    reset() {
      dataStorage.removeItem(sandboxKey);
      if (storage.getItem(key) === 'real') storage.removeItem(key);
    },
    client: {
      ...client,
      async signIn(username: string, password: string) {
        if (username !== 'Admin') {
          await createSessionClient(request).signIn(username, password);
          storage.setItem(key, 'real');
          return;
        }
        const response = await developmentRequest('/api/auth/login', {
          method: 'POST', body: new URLSearchParams({ username, password }),
        });
        if (!response.ok) throw new Error('用户名或密码不正确。');
      },
    },
  };
}
