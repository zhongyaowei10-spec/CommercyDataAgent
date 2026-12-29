import type { AddressInput } from '../customer-client';
import type { CartItem } from '../cart-client';
import type { OrderDetail } from '../trade-client';
import { check, requireValue, nextId, now, money, page, MockProblem, type Sandbox } from './state';
import { json, type MockContext } from './http';

export function refreshCart(state: Sandbox): CartItem[] {
  for (const item of state.cart) {
    const sku = state.catalog.skus.find(value => value.id === item.skuId);
    const product = state.catalog.products.find(value => value.id === sku?.productId);
    const category = state.catalog.categories.find(value => value.id === product?.categoryId);
    item.currentUnitPrice = sku?.unitPrice ?? item.currentUnitPrice;
    item.availableQuantity = sku?.available ?? 0;
    item.issue = !sku || sku.status !== 'ACTIVE' || product?.status !== 'ACTIVE' || !category?.active ? 'UNAVAILABLE'
      : item.quantity > sku.available ? 'OUT_OF_STOCK'
      : item.confirmedUnitPrice !== sku.unitPrice ? 'PRICE_CHANGED' : null;
  }
  return state.cart;
}

export function moveStock(state: Sandbox, skuId: number, stockDelta: number, reservedDelta: number, type: string, reason: string | null = null) {
  const sku = requireValue(state.catalog.skus.find(value => value.id === skuId));
  check(sku.stock + stockDelta >= sku.reserved + reservedDelta && sku.reserved + reservedDelta >= 0,
    '库存不足，无法完成当前模拟操作。', 409);
  sku.stock += stockDelta; sku.reserved += reservedDelta; sku.available = sku.stock - sku.reserved;
  const list = state.movements[String(skuId)] ?? [];
  list.push({ id: nextId(state), sequenceNo: list.length + 1, type, stockDelta, reservedDelta,
    stockAfter: sku.stock, reservedAfter: sku.reserved, reason, occurredAt: now() });
  state.movements[String(skuId)] = list;
}

export function shopping(context: MockContext): Response | undefined {
  const { state, url, method, body } = context;
  const path = url.pathname;
  if (path === '/api/customer/profile') {
    if (method === 'PUT') {
      check(body.nickname == null || typeof body.nickname === 'string' && body.nickname.length <= 50, '昵称最长 50 字。');
      state.profile.nickname = body.nickname == null ? null : String(body.nickname);
    }
    if (method === 'GET' || method === 'PUT') return json(state.profile);
  }
  if (path === '/api/customer/password' && method === 'PUT') {
    check(body.currentPassword === state.password, '当前密码不正确。');
    check(typeof body.newPassword === 'string' && body.newPassword.length >= 8 && body.newPassword.length <= 64, '新密码须为 8–64 位。');
    state.password = body.newPassword;
    return json(null, 204);
  }
  const addressMatch = /^\/api\/customer\/addresses(?:\/(\d+)(\/default)?)?$/.exec(path);
  if (addressMatch) {
    const id = Number(addressMatch[1]);
    if (method === 'GET' && !id) return json(state.addresses);
    if (method === 'DELETE') {
      const address = requireValue(state.addresses.find(item => item.id === id));
      check(address.revision === Number(url.searchParams.get('revision')), '地址已变更，请刷新。', 409);
      state.addresses = state.addresses.filter(item => item.id !== id);
      if (address.isDefault && state.addresses.length) { state.addresses[0].isDefault = true; state.addresses[0].revision++; }
      return json(null, 204);
    }
    if (method === 'POST' || method === 'PUT') {
      if (addressMatch[2]) {
        const address = requireValue(state.addresses.find(item => item.id === id));
        for (const item of state.addresses) { item.isDefault = item.id === id; item.revision++; }
        return json(address);
      }
      const input = body as AddressInput;
      check(input.recipient?.trim() && /^1\d{10}$/.test(input.phone) && input.street?.trim(), '请填写收件人、11 位手机号及地址。');
      const address = id ? requireValue(state.addresses.find(item => item.id === id))
        : { id: nextId(state), recipient: '', phone: '', street: '', isDefault: false, revision: 0, createdAt: now(), updatedAt: now() };
      if (id) check(address.revision === input.revision, '地址已变更，请刷新。', 409);
      if (input.isDefault) for (const item of state.addresses) { if (item.isDefault && item.id !== id) { item.isDefault = false; item.revision++; } }
      Object.assign(address, { recipient: input.recipient, phone: input.phone, street: input.street,
        isDefault: Boolean(input.isDefault || !state.addresses.length), revision: address.revision + 1, updatedAt: now() });
      if (!id) state.addresses.push(address);
      return json(address);
    }
  }
  if (path === '/api/customer/cart') {
    if (method === 'GET') return json(refreshCart(state));
    if (method === 'POST') {
      const sku = requireValue(state.catalog.skus.find(item => item.id === Number(body.skuId)));
      const product = requireValue(state.catalog.products.find(item => item.id === sku.productId));
      check(product.status === 'ACTIVE' && sku.status === 'ACTIVE'
        && state.catalog.categories.find(item => item.id === product.categoryId)?.active, '商品已下架。', 409);
      const existing = state.cart.find(item => item.skuId === sku.id);
      const quantity = Number(body.quantity);
      check(Number.isInteger(quantity) && quantity > 0 && quantity + (existing?.quantity ?? 0) <= Math.min(99, sku.available), '库存不足或数量无效。', 409);
      if (existing) { existing.quantity += quantity; existing.revision++; return json(existing); }
      const item: CartItem = { id: nextId(state), skuId: sku.id, skuCode: sku.code, name: sku.name,
        categoryName: state.catalog.categories.find(value => value.id === sku.categoryId)?.name ?? '',
        specification: sku.specification, confirmedUnitPrice: sku.unitPrice, currentUnitPrice: sku.unitPrice,
        quantity, availableQuantity: sku.available, selected: true, revision: 1, issue: null };
      state.cart.push(item); return json(item);
    }
  }
  const cartMatch = /^\/api\/customer\/cart\/items\/(\d+)(\/selected)?$/.exec(path);
  if (cartMatch) {
    const item = requireValue(state.cart.find(value => value.id === Number(cartMatch[1])));
    check(item.revision === Number(method === 'DELETE' ? url.searchParams.get('revision') : body.revision), '购物车已变更，请刷新。', 409);
    if (method === 'DELETE') { state.cart = state.cart.filter(value => value.id !== item.id); return json(null, 204); }
    if (method === 'PUT') {
      if (cartMatch[2]) item.selected = Boolean(body.selected);
      else {
        refreshCart(state);
        const quantity = Number(body.quantity);
        check(Number.isInteger(quantity) && quantity > 0 && quantity <= Math.min(99, item.availableQuantity), '库存不足或数量无效。', 409);
        item.quantity = quantity;
      }
      item.revision++; return json(item);
    }
  }
  if (path === '/api/customer/checkout/previews' && method === 'POST') {
    const address = requireValue(state.addresses.find(item => item.id === Number(body.addressId)), '请先选择收货地址。');
    let selected = refreshCart(state).filter(item => item.selected);
    const priceChanges = selected.filter(item => item.issue === 'PRICE_CHANGED').map(item => ({ cartItemId: item.id,
      skuId: item.skuId, name: item.name, confirmedUnitPrice: item.confirmedUnitPrice, currentUnitPrice: item.currentUnitPrice }));
    if (priceChanges.length && !body.acceptPriceChanges) throw new MockProblem(409, '价格已变化，请确认最新价格。', { priceChanges });
    if (body.excludeInvalid) selected = selected.filter(item => item.issue !== 'OUT_OF_STOCK' && item.issue !== 'UNAVAILABLE');
    check(selected.length, '请先勾选购物车中的有效商品。', 409);
    check(!selected.some(item => item.issue === 'OUT_OF_STOCK' || item.issue === 'UNAVAILABLE'), '库存不足或商品不可用。', 409);
    if (body.acceptPriceChanges) for (const item of selected) { item.confirmedUnitPrice = item.currentUnitPrice; item.revision++; }
    const items = selected.map(item => ({ cartItemId: item.id, skuId: item.skuId, name: item.name, specification: item.specification,
      quantity: item.quantity, unitPrice: item.currentUnitPrice, lineAmount: money(item.quantity * item.currentUnitPrice), itemRevision: item.revision }));
    const preview = { previewId: nextId(state), addressId: address.id, addressRevision: address.revision,
      address: { recipient: address.recipient, phone: address.phone, street: address.street }, items,
      totalAmount: money(items.reduce((total, item) => total + item.lineAmount, 0)), shippingFee: 0,
      expiresAt: new Date(Date.now() + 15 * 60000).toISOString(), priceChanges: [] };
    state.previews.push(preview); return json(preview);
  }
  const previewMatch = /^\/api\/customer\/checkout\/previews\/(\d+)$/.exec(path);
  if (previewMatch && method === 'GET') return json(requireValue(state.previews.find(item => item.previewId === Number(previewMatch[1]))));
  if (path === '/api/customer/checkout/orders' && method === 'POST') {
    const key = String(body.idempotencyKey ?? '');
    check(key, '缺少提交标识。');
    const prior = state.submissions[key];
    if (prior) {
      check(prior.previewId === Number(body.previewId), '重复提交标识与预览不一致。', 409);
      return json(requireValue(state.orders.find(item => item.orderNumber === prior.orderNumber)));
    }
    const preview = requireValue(state.previews.find(item => item.previewId === Number(body.previewId)));
    check(Date.parse(preview.expiresAt) > Date.now(), '结算预览已过期，请重新预览。', 409);
    const address = requireValue(state.addresses.find(item => item.id === preview.addressId));
    check(address.revision === preview.addressRevision, '收货地址已变化，请重新预览。', 409);
    const items = preview.items.map(item => {
      const cart = requireValue(state.cart.find(value => value.id === item.cartItemId));
      const sku = requireValue(state.catalog.skus.find(value => value.id === item.skuId));
      check(cart.selected && cart.revision === item.itemRevision && sku.unitPrice === item.unitPrice
        && sku.status === 'ACTIVE' && state.catalog.products.find(value => value.id === sku.productId)?.status === 'ACTIVE', '购物车或商品已变化，请重新预览。', 409);
      moveStock(state, sku.id, 0, item.quantity, 'RESERVE');
      return { skuId: sku.id, skuCode: sku.code, productName: sku.name,
        categoryName: state.catalog.categories.find(value => value.id === sku.categoryId)?.name ?? '',
        unitPrice: item.unitPrice, quantity: item.quantity, lineAmount: item.lineAmount };
    });
    const order: OrderDetail = { orderNumber: `DEMO-${nextId(state)}`, status: 'PENDING_PAYMENT', totalAmount: preview.totalAmount,
      createdAt: now(), address: preview.address, items, shipment: null, refunds: [], paymentAttempts: [] };
    state.orders.unshift(order);
    state.cart = state.cart.filter(item => !preview.items.some(value => value.cartItemId === item.id));
    state.submissions[key] = { previewId: preview.previewId, orderNumber: order.orderNumber };
    return json(order);
  }
  const ordersMatch = /^\/api\/(customer|admin\/fulfillment)\/orders(?:\/([^/]+))?(?:\/([^/]+))?$/.exec(path);
  if (ordersMatch) {
    const admin = ordersMatch[1] !== 'customer';
    const number = ordersMatch[2]; const action = ordersMatch[3];
    if (method === 'GET' && (!number || number === 'page')) {
      const query = url.searchParams;
      const filtered = state.orders.filter(item => (!query.get('status') || item.status === query.get('status'))
        && (!query.get('orderNumber') || item.orderNumber.includes(query.get('orderNumber')!))
        && (!query.get('username') || 'Admin'.toLowerCase().includes(query.get('username')!.toLowerCase()))
        && (!query.get('fromDate') || item.createdAt!.slice(0, 10) >= query.get('fromDate')!)
        && (!query.get('toDate') || item.createdAt!.slice(0, 10) <= query.get('toDate')!));
      return json(number === 'page' ? page(filtered, query) : filtered);
    }
    const order = requireValue(state.orders.find(item => item.orderNumber === number));
    if (method === 'GET' && !action) return json(order);
    if (method === 'POST') {
      const expected: Record<string, string[]> = { pay: ['PENDING_PAYMENT'], close: ['PENDING_PAYMENT'],
        receive: ['SHIPPED'], 'refund-request': ['PENDING_SHIPMENT'], ship: ['PENDING_SHIPMENT'],
        'refund-review': ['REFUND_REQUESTED'], refund: ['REFUND_APPROVED'] };
      check(action && expected[action]?.includes(order.status), '当前订单状态不支持此操作，请刷新。', 409);
      check(admin ? ['ship', 'refund-review', 'refund'].includes(action) : ['pay', 'close', 'receive', 'refund-request'].includes(action), '当前入口不支持此操作。', 403);
      if (action === 'pay') {
        order.status = 'PENDING_SHIPMENT';
        order.paymentAttempts!.push({ attemptNo: order.paymentAttempts!.length + 1, amount: order.totalAmount,
          status: 'SUCCESS', failureCode: null, requestedAt: now() });
      }
      if (action === 'close' || action === 'refund') {
        for (const item of order.items) moveStock(state, item.skuId, 0, -item.quantity, 'RELEASE');
        order.status = action === 'close' ? 'CLOSED' : 'REFUNDED';
        if (action === 'refund') {
          const refund = requireValue(order.refunds.find(item => item.status === 'APPROVED'));
          refund.status = 'REFUNDED'; refund.refundedAt = now(); refund.refundedAmount = order.totalAmount;
        }
      }
      if (action === 'ship') {
        check(typeof body.carrier === 'string' && body.carrier.trim() && typeof body.trackingNumber === 'string' && body.trackingNumber.trim(), '请填写物流公司与运单号。');
        for (const item of order.items) moveStock(state, item.skuId, -item.quantity, -item.quantity, 'SHIP');
        order.status = 'SHIPPED'; order.shipment = { carrier: body.carrier, trackingNumber: body.trackingNumber, shippedAt: now() };
      }
      if (action === 'receive') order.status = 'COMPLETED';
      if (action === 'refund-request') {
        check(typeof body.reason === 'string' && body.reason.trim(), '请填写退款原因。');
        order.refunds.push({ id: nextId(state), reason: body.reason, status: 'REQUESTED', requestedAt: now(),
          reviewedBy: null, reviewReason: null, reviewedAt: null, refundedAt: null, refundedAmount: null });
        order.status = 'REFUND_REQUESTED';
      }
      if (action === 'refund-review') {
        const refund = requireValue(order.refunds.find(item => item.id === Number(body.refundId) && item.status === 'REQUESTED'));
        refund.status = body.approved ? 'APPROVED' : 'REJECTED'; refund.reviewedAt = now();
        refund.reviewedBy = 'Admin'; refund.reviewReason = String(body.reason ?? '');
        order.status = body.approved ? 'REFUND_APPROVED' : 'PENDING_SHIPMENT';
      }
      return json(order);
    }
  }
  return undefined;
}
