export type Session = {
  username: string;
  role: 'CUSTOMER' | 'OPERATOR' | 'ADMIN';
};

type Csrf = { headerName: string; token: string };

export function createSessionClient(request: typeof fetch = fetch) {
  async function csrfToken() {
    const csrfResponse = await request('/api/auth/csrf', { credentials: 'same-origin' });
    if (!csrfResponse.ok) {
      throw new Error('无法开始登录或退出，请重试。');
    }
    const csrf: Csrf = await csrfResponse.json();
    return csrf;
  }

  async function update(path: string, body?: URLSearchParams) {
    const csrf = await csrfToken();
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
    /** 公开注册只创建顾客账号，成功后由页面引导登录，不自动建立会话。 */
    async register(username: string, password: string, nickname?: string) {
      const csrf = await csrfToken();
      const response = await request('/api/auth/register', {
        method: 'POST',
        credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
        body: JSON.stringify({ username, password, nickname: nickname ?? null }),
      });
      if (response.ok) {
        return;
      }
      const problem = await response.json().catch(() => null);
      if (response.status === 409) {
        throw new Error(problem?.detail ?? '该用户名已被占用，请更换后再试。');
      }
      throw new Error(problem?.detail ?? '注册失败，请重试。');
    },
  };
}
