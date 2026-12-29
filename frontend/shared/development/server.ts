import { catalogRoutes, mediaRoutes } from './catalog';
import { shopping } from './shopping';
import { insights } from './insights';
import { evaluation } from './evaluation';
import { json, type MockContext } from './http';
import { readSandbox, sandboxKey, MockProblem, type BrowserStorage } from './state';

/** 模拟请求按浏览器存储实例串行处理，避免页面并发加载覆盖刚完成的本地写入。 */
const queues = new WeakMap<BrowserStorage, Promise<unknown>>();
export function createMockServer(storage: BrowserStorage): typeof fetch {
  return (input, init) => {
    const run = async () => {
      try {
        const state = readSandbox(storage);
        let body: Record<string, unknown> = {};
        if (typeof init?.body === 'string') {
          try { body = JSON.parse(init.body); } catch { return json({ detail: '请求内容不是有效 JSON。' }, 400); }
        }
        const context: MockContext = { state, url: new URL(String(input), 'http://frontend.mock'),
          method: init?.method ?? 'GET', body, init };
        const response = shopping(context) ?? catalogRoutes(context) ?? insights(context) ?? evaluation(context)
          ?? await mediaRoutes(context);
        if (!response) return json({ detail: '该接口尚未提供前端模拟，请检查请求路径。' }, 404);
        if (response.ok) {
          try { storage.setItem(sandboxKey, JSON.stringify(state)); }
          catch { return json({ detail: '浏览器模拟数据保存失败，请清理存储或重置模拟数据后重试。' }, 507); }
        }
        return response;
      } catch (failure) {
        if (failure instanceof MockProblem) return json({ detail: failure.message, ...failure.properties }, failure.status);
        return json({ detail: '模拟操作失败，请检查输入或重置模拟数据。' }, 400);
      }
    };
    const pending = (queues.get(storage) ?? Promise.resolve()).then(run, run);
    queues.set(storage, pending);
    return pending;
  };
}
