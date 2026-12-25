import { createStorefrontClient } from '../../shared/storefront-client';

function recordingClient(status = 200) {
  const paths: string[] = [];
  const request: typeof fetch = async input => {
    const path = String(input);
    paths.push(path);
    if (status !== 200) return new Response(null, { status });
    if (path.includes('/categories')) return new Response(JSON.stringify([{ id: 1, name: '家居', code: 'HOME' }]));
    if (path.includes('/products/')) {
      return new Response(JSON.stringify({ productId: 1, name: '收纳篮', description: '', categoryName: '家居',
        imageUrls: ['/api/media/9'], skus: [] }));
    }
    return new Response(JSON.stringify({ items: [], total: 0, offset: 0, limit: 12 }));
  };
  return { paths, client: createStorefrontClient(request) };
}

test('公开目录读取分类、筛选商品与详情', async () => {
  const { paths, client } = recordingClient();

  await client.categories();
  await client.products('  收纳篮 ', 1, 12);
  await client.detail(1);

  expect(paths).toEqual([
    '/api/public/catalog/categories',
    '/api/public/catalog/products?offset=12&limit=12&keyword=%E6%94%B6%E7%BA%B3%E7%AF%AE&categoryId=1',
    '/api/public/catalog/products/1',
  ]);
});

test('空关键词不写入查询，非法响应给出明确错误', async () => {
  const { paths, client } = recordingClient();
  await client.products('  ', null, 0);
  expect(paths[0]).toBe('/api/public/catalog/products?offset=0&limit=12');

  const failed = recordingClient(400);
  await expect(failed.client.categories()).rejects.toThrow('查询参数无效');
});
