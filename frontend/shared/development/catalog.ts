import type { CatalogInput } from '../business-client';
import { check, requireValue, nextId, now, page, image } from './state';
import { moveStock } from './shopping';
import { json, type MockContext } from './http';

export function catalogRoutes({ state, url, method, body }: MockContext): Response | undefined {
  const path = url.pathname;
  const categories = state.catalog.categories;
  const products = state.catalog.products;
  const skus = state.catalog.skus;
  const query = url.searchParams;
  const activeProducts = products.filter(product => product.status === 'ACTIVE'
    && categories.find(item => item.id === product.categoryId)?.active);
  if (method === 'GET' && path.startsWith('/api/public/catalog/')) {
    if (path.endsWith('/categories')) return json(categories.filter(item => item.active).map(({ id, name, code }) => ({ id, name, code })));
    const detailMatch = /^\/api\/public\/catalog\/products\/(\d+)$/.exec(path);
    if (detailMatch) {
      const product = requireValue(activeProducts.find(item => item.id === Number(detailMatch[1])));
      const options = skus.filter(item => item.productId === product.id && item.status === 'ACTIVE');
      return json({ productId: product.id, name: product.name, description: product.description,
        categoryName: categories.find(item => item.id === product.categoryId)?.name ?? '',
        imageUrls: state.media[String(product.id)]?.items.map(item => item.url) ?? [image(product.id)],
        skus: options.map(item => ({ skuId: item.id, skuCode: item.code, name: item.name,
          specification: item.specification, unitPrice: item.unitPrice, availableQuantity: item.available, soldOut: item.available <= 0 })) });
    }
    const cards = activeProducts.filter(product => (!query.get('categoryId') || product.categoryId === Number(query.get('categoryId')))
      && (!query.get('keyword') || (product.name + product.code).toLowerCase().includes(query.get('keyword')!.toLowerCase())))
      .map(product => {
        const options = skus.filter(item => item.productId === product.id && item.status === 'ACTIVE');
        return { productId: product.id, name: product.name, categoryId: product.categoryId,
          categoryName: categories.find(item => item.id === product.categoryId)?.name ?? '',
          primaryImageUrl: state.media[String(product.id)]?.items.find(item => item.primary)?.url ?? image(product.id),
          minPrice: options.length ? Math.min(...options.map(item => item.unitPrice)) : 0,
          availableQuantity: options.reduce((total, item) => total + item.available, 0) };
      });
    if (path.endsWith('/weekly-recommendations')) return json(cards.filter(item => item.availableQuantity > 0).slice(0, 5));
    if (path.endsWith('/products')) return json(page(cards, query));
  }
  const base = '/api/admin/business';
  if (path === base && method === 'GET') return json(state.catalog);
  const listMatch = /^\/api\/admin\/business\/(products|skus|stocks)$/.exec(path);
  if (listMatch && method === 'GET') {
    const rows = listMatch[1] === 'products'
      ? products.map(item => ({ ...item, categoryName: categories.find(value => value.id === item.categoryId)?.name ?? '', revision: 1, createdAt: now() }))
      : skus.map(item => ({ ...item, categoryName: categories.find(value => value.id === item.categoryId)?.name ?? '',
        productName: products.find(value => value.id === item.productId)?.name ?? '' }));
    return json(page(rows.filter(item => (!query.get('keyword') || (item.name + item.code).toLowerCase().includes(query.get('keyword')!.toLowerCase()))
      && (!query.get('categoryId') || item.categoryId === Number(query.get('categoryId')))
      && (!query.get('status') || item.status === query.get('status'))), query));
  }
  const editMatch = /^\/api\/admin\/business\/(categories|products|skus)(?:\/(\d+))?$/.exec(path);
  if (editMatch && (method === 'POST' || method === 'PUT')) {
    const kind = editMatch[1];
    const id = Number(editMatch[2]);
    const input = body as CatalogInput;
    check(input.code?.trim() && input.name?.trim(), '请填写编码和名称。');
    check(['ACTIVE', 'INACTIVE'].includes(input.status), '状态无效。');
    const list = kind === 'categories' ? categories : kind === 'products' ? products : skus;
    check(!list.some(item => item.id !== id && item.code === input.code), '编码已存在。', 409);
    if (id) check(requireValue(list.find(item => item.id === id)).code === input.code, '编码不允许修改。');
    const savedId = id || nextId(state);
    if (kind === 'categories') {
      const category = id ? requireValue(categories.find(item => item.id === id)) : { id: savedId, code: input.code, name: input.name, active: true };
      category.name = input.name; category.active = input.status === 'ACTIVE';
      if (!id) categories.push(category);
    } else if (kind === 'products') {
      requireValue(categories.find(item => item.id === input.categoryId), '请选择有效分类。');
      const product = id ? requireValue(products.find(item => item.id === id))
        : { id: savedId, code: input.code, name: input.name, description: '', categoryId: Number(input.categoryId), status: input.status };
      Object.assign(product, { name: input.name, description: input.description ?? '', categoryId: Number(input.categoryId), status: input.status });
      if (!id) products.push(product);
      for (const sku of skus) if (sku.productId === product.id) sku.categoryId = product.categoryId;
    } else {
      const product = requireValue(products.find(item => item.id === input.productId), '请选择有效商品。');
      check(Number.isFinite(input.unitPrice) && Number(input.unitPrice) >= 0, '价格不能为负数。');
      const sku = id ? requireValue(skus.find(item => item.id === id)) : { id: savedId, code: input.code, name: input.name,
        productId: product.id, categoryId: product.categoryId, specification: '', unitPrice: 0, status: 'ACTIVE', stock: 0, reserved: 0, available: 0 };
      Object.assign(sku, { name: input.name, productId: product.id, categoryId: product.categoryId, specification: input.specification ?? '',
        unitPrice: Number(Number(input.unitPrice).toFixed(2)), status: input.status });
      if (!id) skus.push(sku);
    }
    return json({ id: savedId });
  }
  const stockMatch = /^\/api\/admin\/business\/skus\/(\d+)\/(adjust|movements(?:\/page)?)$/.exec(path);
  if (stockMatch) {
    const id = Number(stockMatch[1]);
    requireValue(skus.find(item => item.id === id));
    if (stockMatch[2] === 'adjust' && method === 'POST') {
      const quantity = Number(body.quantity);
      check(Number.isInteger(quantity) && quantity !== 0 && typeof body.reason === 'string' && body.reason, '调整数量须为非零整数，并填写原因。');
      const key = String(body.key ?? '');
      check(key, '缺少库存调整标识。');
      const fingerprint = JSON.stringify({ id, quantity, reason: body.reason, remark: body.remark });
      if (state.adjustments[key]) {
        check(state.adjustments[key] === fingerprint, '重复调整标识与内容不一致。', 409);
      } else {
        moveStock(state, id, quantity, 0, 'ADJUSTMENT', String(body.reason)); state.adjustments[key] = fingerprint;
      }
      return json({ status: 'SUCCESS' });
    }
    if (method === 'GET') {
      const items = (state.movements[String(id)] ?? []).filter(item => item.sequenceNo > Number(query.get('after') ?? 0)
        && (!query.get('fromDate') || item.occurredAt.slice(0, 10) >= query.get('fromDate')!)
        && (!query.get('toDate') || item.occurredAt.slice(0, 10) <= query.get('toDate')!));
      return json(stockMatch[2].endsWith('/page') ? page(items, query) : items);
    }
  }
  return undefined;
}

export async function mediaRoutes({ state, url, method, body, init }: MockContext): Promise<Response | undefined> {
  if (url.pathname === '/api/admin/business/media' && method === 'POST') {
    const file = init?.body instanceof FormData ? init.body.get('file') : null;
    check(file instanceof Blob && /^image\/(png|jpeg|webp|gif)$/.test(file.type), '请选择 PNG、JPEG、WebP 或 GIF 图片。');
    check(file.size <= 1024 * 1024, '模拟图片最大 1 MB，请选择较小图片。');
    const bytes = new Uint8Array(await file.arrayBuffer());
    let binary = '';
    for (const value of bytes) binary += String.fromCharCode(value);
    const asset = { id: nextId(state), url: `data:${file.type};base64,${btoa(binary)}`, format: file.type.split('/')[1],
      width: 480, height: 360, byteSize: file.size, status: 'ACTIVE' };
    state.assets.push(asset); return json(asset);
  }
  const match = /^\/api\/admin\/business\/products\/(\d+)\/media$/.exec(url.pathname);
  if (match) {
    const productId = Number(match[1]);
    requireValue(state.catalog.products.find(item => item.id === productId));
    const current = state.media[String(productId)] ?? { productId, revision: 0, items: [] };
    if (method === 'GET') return json(current);
    if (method === 'PUT') {
      check(body.revision === current.revision, '图片关联已变化，请刷新。', 409);
      const selections = body.items as { assetId: number; position: number; primary: boolean }[];
      check(Array.isArray(selections) && (selections.length === 0 || selections.filter(item => item.primary).length === 1), '请选择唯一主图。');
      const items = selections.map(item => {
        const asset = requireValue(state.assets.find(value => value.id === item.assetId));
        return { assetId: asset.id, url: asset.url, format: asset.format, width: asset.width, height: asset.height,
          position: item.position, primary: item.primary };
      }).sort((a, b) => a.position - b.position);
      state.media[String(productId)] = { productId, revision: current.revision + 1, items };
      return json(state.media[String(productId)]);
    }
  }
  const deleteMatch = /^\/api\/admin\/media\/(\d+)$/.exec(url.pathname);
  if (deleteMatch && method === 'DELETE') {
    const id = Number(deleteMatch[1]);
    requireValue(state.assets.find(item => item.id === id));
    check(!Object.values(state.media).some(item => item.items.some(value => value.assetId === id)), '图片仍被商品引用。', 409);
    state.assets = state.assets.filter(item => item.id !== id); return json(null, 204);
  }
  return undefined;
}
