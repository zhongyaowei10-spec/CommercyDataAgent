import { dashboardConditions, detailConditions, createAgentClient } from '../../shared/agent-client';
import { createTradeClient } from '../../shared/trade-client';

afterEach(() => jest.restoreAllMocks());
test('dashboard handoff freezes actual instants and only passes selected filters', () => {
  const snapshot = dashboardConditions({ period: 'THIS_WEEK', rangeStart: '2026-12-06T16:00:00Z',
    rangeEnd: '2026-12-11T04:00:00Z', categoryId: '1', skuId: '', ruleVersion: 'V1' });
  expect(snapshot).toEqual({ metric: 'paidAmount', rangeStart: '2026-12-06T16:00:00Z',
    rangeEnd: '2026-12-11T04:00:00Z', categoryId: 1, skuId: null, compare: false });
  expect(detailConditions(snapshot, 'V1')).toEqual({ rangeStart: snapshot.rangeStart, rangeEnd: snapshot.rangeEnd,
    categoryId: '1', skuId: undefined, ruleVersion: 'V1' });
});
test('ask and retry use same-origin CSRF protected writes without changing original parameters', async () => {
  const fetcher = jest.spyOn(globalThis, 'fetch').mockImplementation(async (input) =>
    new Response(JSON.stringify(String(input) === '/api/auth/csrf'
      ? { headerName: 'X-CSRF-TOKEN', token: 'test' } : { id: 9 })));
  const { askAgent, retryAgent } = createAgentClient(createTradeClient(globalThis.fetch));
  await askAgent(3, '本周实付多少');
  await retryAgent(3, 9);
  const ask = fetcher.mock.calls[1];
  expect(ask[0]).toBe('/api/admin/agent/conversations/3/turns');
  expect(JSON.parse(ask[1]?.body as string)).toEqual({ question: '本周实付多少' });
  expect(ask[1]?.credentials).toBe('same-origin');
  expect(new Headers(ask[1]?.headers).get('X-CSRF-TOKEN')).toBe('test');
  expect(fetcher.mock.calls[3][0]).toBe('/api/admin/agent/conversations/3/turns/9/retry');
});

test('output options are per turn, AUTO omitted, and retries carry no current UI preference', async () => {
  const requests: { path: string; body: unknown }[] = [];
  const fetcher: typeof fetch = async (input, init) => {
    const path = String(input);
    if (init?.method === 'POST') requests.push({ path, body: init?.body ? JSON.parse(String(init.body)) : undefined });
    return new Response(JSON.stringify(path === '/api/auth/csrf' ? { headerName: 'X-CSRF-TOKEN', token: 'test' } : { id: 1 }));
  };
  const client = createAgentClient(createTradeClient(fetcher));
  await client.askAgent(1, '你好');
  await client.askAgent(1, '生成', { returnSql: true, returnQueryResult: false });
  await client.askAgent(1, '查询', { returnSql: false, returnQueryResult: true });
  await client.retryAgent(1, 4);
  expect(requests.slice(0, 3).map(r => r.body)).toEqual([
    { question: '你好' }, { question: '生成', returnSql: true, returnQueryResult: false },
    { question: '查询', returnSql: false, returnQueryResult: true },
  ]);
  expect(requests[3].body).toBeUndefined();
});
