import { createMediaClient } from '../../shared/media-client';
import { createTradeClient } from '../../shared/trade-client';

function recordingClient(uploadStatus = 200) {
  const requests: Array<{ path: string; init?: RequestInit }> = [];
  const request: typeof fetch = async (input, init) => {
    const path = String(input);
    requests.push({ path, init });
    if (path === '/api/auth/csrf') {
      return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'token-1' }));
    }
    if (path === '/api/admin/business/media') {
      if (uploadStatus !== 200) {
        return new Response(JSON.stringify({ detail: '不支持 SVG 图片。' }), { status: uploadStatus });
      }
      return new Response(JSON.stringify({ id: 12, url: '/api/media/12', format: 'PNG', status: 'READY_UNBOUND' }));
    }
    if (init?.method === 'DELETE') return new Response(null, { status: 204 });
    if (init?.method === 'PUT') {
      return new Response(JSON.stringify({ productId: 1, revision: 4, items: [] }));
    }
    return new Response(JSON.stringify({ productId: 1, revision: 3, items: [] }));
  };
  return { requests, client: createMediaClient(createTradeClient(request), request) };
}

test('上传走 multipart 且携带 CSRF，不设置 JSON 内容类型', async () => {
  const { requests, client } = recordingClient();
  const file = new File([new Uint8Array([1, 2, 3])], 'a.png', { type: 'image/png' });

  const uploaded = await client.upload(file);

  expect(uploaded.id).toBe(12);
  const upload = requests.find(request => request.path === '/api/admin/business/media');
  expect(upload?.init?.method).toBe('POST');
  expect(new Headers(upload?.init?.headers).get('X-CSRF-TOKEN')).toBe('token-1');
  expect(upload?.init?.body).toBeInstanceOf(FormData);
  expect(new Headers(upload?.init?.headers).get('Content-Type')).toBeNull();
});

test('读取、保存与清理使用商品维度和管理员路径', async () => {
  const { requests, client } = recordingClient();

  await client.list(1);
  await client.save(1, 3, [{ assetId: 12, position: 0, primary: true }]);
  await client.cleanup(12);

  expect(requests.map(request => request.path)).toEqual([
    '/api/admin/business/products/1/media',
    '/api/auth/csrf', '/api/admin/business/products/1/media',
    '/api/auth/csrf', '/api/admin/media/12',
  ]);
  expect(requests[2].init?.body).toBe('{"revision":3,"items":[{"assetId":12,"position":0,"primary":true}]}');
});

test('上传失败返回服务端问题详情', async () => {
  const { client } = recordingClient(400);
  const file = new File([new Uint8Array([1])], 'a.svg', { type: 'image/svg+xml' });

  await expect(client.upload(file)).rejects.toThrow('不支持 SVG 图片。');
});
