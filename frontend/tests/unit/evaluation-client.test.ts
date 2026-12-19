import { createEvaluationClient } from '../../shared/evaluation-client';
import { createTradeClient, TradeError } from '../../shared/trade-client';

test('evaluation client uses same-origin CSRF writes, If-Match deletes and comparison query', async () => {
  const requests: { path: string; init?: RequestInit }[] = [];
  const fetcher: typeof fetch = async (input, init) => {
    const path = String(input);
    requests.push({ path, init });
    if (path === '/api/auth/csrf') {
      return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }));
    }
    if (init?.method === 'DELETE') return new Response(null, { status: 204 });
    if (path.includes('/reports/compare')) {
      return new Response(JSON.stringify({ comparable: false, incompatibilityReasons: ['标准版本不同'] }));
    }
    if (path.includes('/import-preflight')) {
      return new Response(JSON.stringify({ valid: false, issues: [{ path: 'cases[0].question', code: 'REQUIRED', message: '必填' }] }));
    }
    return new Response(JSON.stringify({ id: 7, cases: [] }));
  };
  const api = createEvaluationClient(createTradeClient(fetcher));
  await api.createDataset({ name: '集', ruleVersion: 'V1', changeReason: '初始化' });
  await api.preflight(7, 'hash', []);
  await api.deleteCase(7, 'J-01', 'hash');
  await api.deleteDraft(7, 'hash');
  await api.compare(1, 2);

  const create = requests.find(item => item.path === '/api/admin/evaluation/datasets' && item.init?.method === 'POST');
  expect(create?.init?.credentials).toBe('same-origin');
  expect(new Headers(create?.init?.headers).get('X-CSRF-TOKEN')).toBe('csrf-token');
  expect(JSON.parse(String(create?.init?.body))).toEqual({ name: '集', ruleVersion: 'V1', changeReason: '初始化' });

  const preflight = requests.find(item => item.path.includes('/import-preflight'));
  expect(JSON.parse(String(preflight?.init?.body))).toEqual({ expectedHash: 'hash', cases: [] });

  const deletes = requests.filter(item => item.init?.method === 'DELETE');
  expect(deletes.map(item => item.path)).toEqual([
    '/api/admin/evaluation/versions/7/cases/J-01',
    '/api/admin/evaluation/versions/7',
  ]);
  for (const request of deletes) {
    expect(new Headers(request.init?.headers).get('If-Match')).toBe('hash');
    expect(new Headers(request.init?.headers).get('X-CSRF-TOKEN')).toBe('csrf-token');
  }
  expect(requests.some(item => item.path === '/api/admin/evaluation/reports/compare?base=1&target=2')).toBe(true);
});

test('evaluation client surfaces structured field issues from ProblemDetail', async () => {
  const fetcher: typeof fetch = async (input) => {
    if (String(input) === '/api/auth/csrf') {
      return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }));
    }
    return new Response(JSON.stringify({
      detail: '评测输入未通过校验。',
      issues: [{ path: 'cases[0].reference.sql', code: 'REFERENCE_SQL', message: '参考查询未通过只读预检' }],
    }), { status: 400, headers: { 'Content-Type': 'application/problem+json' } });
  };
  const api = createEvaluationClient(createTradeClient(fetcher));
  const failure = await api.publishVersion(7, 'hash').catch(error => error);
  expect(failure).toBeInstanceOf(TradeError);
  expect((failure as TradeError).status).toBe(400);
  expect((failure as TradeError).issues?.[0].path).toBe('cases[0].reference.sql');
  expect((failure as TradeError).issues?.[0].message).toContain('只读预检');
});
