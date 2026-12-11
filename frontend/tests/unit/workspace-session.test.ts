import { createWorkspaceSession } from '../../shared/workspace-session';

test('401 结束当前会话且只通知一次，403 保留会话', async () => {
  const expired = jest.fn();
  const session = createWorkspaceSession(expired, async () => new Response('{"detail":"denied"}', { status: 403 }));
  await expect(session.trade.getTrade('/denied')).rejects.toMatchObject({ status: 403 });
  expect(session.isActive()).toBe(true);
  expect(expired).not.toHaveBeenCalled();

  const unauthorized = createWorkspaceSession(expired, async () => new Response(null, { status: 401 }));
  await expect(unauthorized.trade.getTrade('/private')).rejects.toMatchObject({ status: 401 });
  await expect(unauthorized.trade.getTrade('/private')).rejects.toMatchObject({ status: 401 });
  expect(expired).toHaveBeenCalledTimes(1);
  expect(unauthorized.isActive()).toBe(false);
});

test('已结束会话的晚到 401 不触发新会话失效', async () => {
  let finish!: (response: Response) => void;
  const expired = jest.fn();
  const session = createWorkspaceSession(expired, () => new Promise(resolve => { finish = resolve; }));
  const request = session.trade.getTrade('/old');
  session.invalidate();
  finish(new Response(null, { status: 401 }));
  await expect(request).rejects.toMatchObject({ status: 401 });
  expect(expired).not.toHaveBeenCalled();
});

test('读取响应体期间退出，不向页面交付旧结果', async () => {
  let finish!: (value: unknown) => void;
  let started!: () => void;
  const bodyStarted = new Promise<void>(resolve => { started = resolve; });
  const response = new Response('{}');
  jest.spyOn(response, 'json').mockImplementation(() => {
    started();
    return new Promise(resolve => { finish = resolve; });
  });
  const session = createWorkspaceSession(jest.fn(), async () => response);
  const request = session.trade.getTrade('/old');
  await bodyStarted;
  session.invalidate();
  finish({ privateData: 'old' });
  await expect(request).rejects.toMatchObject({ status: 401 });
});

test('CSRF 返回前会话结束，不能继续发送业务写请求', async () => {
  let finish!: (response: Response) => void;
  const paths: string[] = [];
  const session = createWorkspaceSession(jest.fn(), input => {
    paths.push(String(input));
    return new Promise(resolve => { finish = resolve; });
  });
  const request = session.trade.postTrade('/write', {});
  session.invalidate();
  finish(new Response('{"headerName":"X-CSRF-TOKEN","token":"old"}'));
  await expect(request).rejects.toMatchObject({ status: 401 });
  expect(paths).toEqual(['/api/auth/csrf']);
});

test('后台写请求保持同源凭据、CSRF 请求头及原 JSON 内容', async () => {
  const requests: Array<{ path: string; init?: RequestInit }> = [];
  const session = createWorkspaceSession(jest.fn(), async (input, init) => {
    requests.push({ path: String(input), init });
    return new Response(input === '/api/auth/csrf'
      ? '{"headerName":"X-CSRF-TOKEN","token":"current-token"}' : '{"status":"SHIPPED"}');
  });
  await expect(session.trade.postTrade('/ship', { carrier: '快递', trackingNumber: '001' }))
    .resolves.toEqual({ status: 'SHIPPED' });
  expect(requests.map(request => request.path)).toEqual(['/api/auth/csrf', '/ship']);
  expect(requests[1].init).toMatchObject({ method: 'POST', credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': 'current-token' },
    body: '{"carrier":"快递","trackingNumber":"001"}' });
});
