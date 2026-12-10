export type Session = {
  username: string;
  role: 'CUSTOMER' | 'OPERATOR' | 'ADMIN';
};

type Csrf = { headerName: string; token: string };

export function createSessionClient(request: typeof fetch = fetch) {
  async function update(path: string, body?: URLSearchParams) {
    const csrfResponse = await request('/api/auth/csrf', { credentials: 'same-origin' });
    if (!csrfResponse.ok) {
      throw new Error('无法开始登录或退出，请重试。');
    }
    const csrf: Csrf = await csrfResponse.json();
    return request(path, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { [csrf.headerName]: csrf.token },
      body,
    });
  }

  return {
    async signIn(username: string, password: string) {
      const response = await update('/api/auth/login', new URLSearchParams({ username, password }));
      if (response.status === 401) {
        throw new Error('用户名或密码不正确。');
      }
      if (!response.ok) {
        throw new Error('登录失败，请重试。');
      }
    },
    async current(): Promise<Session | null> {
      const response = await request('/api/auth/session', { credentials: 'same-origin' });
      if (response.status === 401) {
        return null;
      }
      if (!response.ok) {
        throw new Error('无法读取当前登录状态。');
      }
      return response.json();
    },
    async signOut() {
      const response = await update('/api/auth/logout');
      if (!response.ok) {
        throw new Error('退出失败，请重试。');
      }
    },
  };
}
