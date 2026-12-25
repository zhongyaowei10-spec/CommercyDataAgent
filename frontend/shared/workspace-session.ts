import { inject, type InjectionKey, type ShallowRef } from 'vue';
import { createTradeClient, TradeError, type TradeClient } from './trade-client';

export type WorkspaceSession = {
  trade: Required<TradeClient>;
  isActive(): boolean;
  invalidate(): void;
};

export const workspaceSessionKey: InjectionKey<ShallowRef<WorkspaceSession | null>> = Symbol('workspace-session');

/** 每次登录创建独立请求作用域；销毁后旧响应与后续业务请求均不可继续使用。 */
export function createWorkspaceSession(onExpired: () => void, request: typeof fetch = fetch): WorkspaceSession {
  let active = true;
  const controller = new AbortController();
  function invalidate() {
    active = false;
    controller.abort();
  }
  const trade = createTradeClient(async (input, init) => {
    const response = await request(input, { ...init, signal: controller.signal });
    if (!active) throw new TradeError(401, '登录会话已结束，请重新登录。');
    if (response.status === 401) {
      invalidate();
      onExpired();
      throw new TradeError(401, '登录已失效，请重新登录。');
    }
    return response;
  }, () => active);
  return { trade, isActive: () => active, invalidate };
}

export function useWorkspaceTrade(): Required<TradeClient> {
  const session = inject(workspaceSessionKey)?.value;
  if (!session) throw new Error('当前页面尚未建立登录会话。');
  return session.trade;
}
