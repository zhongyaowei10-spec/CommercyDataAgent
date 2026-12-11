<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import OrderInfo from '../shared/OrderInfo.vue';
import {
  getTrade, postTrade, statusText, TradeError, yuan, type Address, type Checkout,
  type OrderDetail, type OrderSummary, type Sku,
} from '../shared/trade-client';
import type { Session } from '../shared/session-client';
import ShopShell from './ShopShell.vue';

defineProps<{ session: Session; signOut: () => Promise<void> }>();
const cartOpen = ref(false);

const ordersPath = '/api/customer/orders';
const catalog = ref<Sku[]>([]);
const orders = ref<OrderSummary[]>([]);
const quantities = reactive<Record<number, number>>({});
const address = reactive<Address>({ recipient: '', phone: '', street: '' });
const detail = ref<OrderDetail | null>(null);
const refundReason = ref('');
const pending = ref(true);
const error = ref('');
const items = computed(() => catalog.value
  .map(({ skuId, unitPrice }) => ({ skuId, unitPrice, quantity: quantities[skuId] || 0 }))
  .filter(({ quantity }) => quantity > 0));
const total = computed(() => items.value.reduce(
  (sum, { quantity, unitPrice }) => sum + quantity * Math.round(unitPrice * 100), 0,
) / 100);

async function refresh() {
  const [products, recentOrders] = await Promise.all([
    getTrade<Sku[]>('/api/customer/catalog'), getTrade<OrderSummary[]>(ordersPath),
  ]);
  for (const product of products) {
    if (product.availableQuantity === 0) quantities[product.skuId] = 0;
  }
  catalog.value = products;
  orders.value = recentOrders;
}

async function run(action: () => Promise<void>) {
  pending.value = true;
  error.value = '';
  try {
    await action();
  } catch (failure: unknown) {
    error.value = failure instanceof Error ? failure.message : '连接失败，请重试。';
  } finally {
    pending.value = false;
  }
}

onMounted(() => run(refresh));

function submitOrder() {
  return run(async () => {
    const request: Checkout = { items: items.value, address };
    try {
      detail.value = await postTrade<OrderDetail>(ordersPath, request);
    } catch (failure) {
      if (failure instanceof TradeError && failure.status === 409) {
        await refresh().catch(() => undefined);
      }
      throw failure;
    }
    for (const { skuId } of catalog.value) quantities[skuId] = 0;
    refundReason.value = '';
    await refresh();
  });
}

function openOrder(number: string) {
  return run(async () => {
    detail.value = await getTrade<OrderDetail>(`${ordersPath}/${encodeURIComponent(number)}`);
    refundReason.value = '';
  });
}

function updateOrder(number: string, action: 'pay' | 'close' | 'receive' | 'refund-request') {
  return run(async () => {
    const path = `${ordersPath}/${encodeURIComponent(number)}`;
    try {
      detail.value = await postTrade<OrderDetail>(`${path}/${action}`,
        action === 'refund-request' ? { reason: refundReason.value } : undefined);
    } catch (failure) {
      if (failure instanceof TradeError && failure.status === 409) {
        await Promise.all([
          getTrade<OrderDetail>(path).then(order => { detail.value = order; }),
          refresh(),
        ]).catch(() => undefined);
      }
      throw failure;
    }
    refundReason.value = '';
    await refresh();
  });
}
</script>

<template>
  <ShopShell :session="session" :cart-count="items.length" @open-cart="cartOpen = true" @sign-out="signOut">
    <div class="trade-grid">
    <section aria-labelledby="catalog-title">
      <h2 id="catalog-title">选购商品</h2>
      <form @submit.prevent="submitOrder">
        <fieldset class="catalog" :disabled="pending">
          <legend>商品与数量</legend>
          <div v-for="sku in catalog" :key="sku.skuId" class="sku">
            <div>
              <strong>{{ sku.name }}</strong>
              <p>{{ sku.categoryName }} · {{ sku.skuCode }} · 可售 {{ sku.availableQuantity }} 件</p>
              <span>{{ yuan(sku.unitPrice) }}</span>
            </div>
            <label>
              数量
              <input v-model.number="quantities[sku.skuId]" type="number" min="0" :max="sku.availableQuantity"
                :placeholder="'0'" :aria-label="`${sku.name} 数量`" :disabled="sku.availableQuantity === 0">
            </label>
          </div>
        </fieldset>
        <fieldset :disabled="pending">
          <legend>收货地址</legend>
          <label>收货人 <input v-model.trim="address.recipient" autocomplete="name" maxlength="100" required></label>
          <label>联系电话 <input v-model.trim="address.phone" type="tel" autocomplete="tel" maxlength="32" required></label>
          <label>详细地址 <input v-model.trim="address.street" autocomplete="street-address" maxlength="255" required></label>
        </fieldset>
        <div class="trade-total">
          <strong>合计 {{ yuan(total) }}</strong>
          <button type="submit" :disabled="pending || !items.length">提交订单</button>
        </div>
      </form>
    </section>
    <section aria-labelledby="orders-title">
      <h2 id="orders-title">我的订单</h2>
      <p v-if="!pending && !orders.length">暂无订单。</p>
      <ul class="order-list">
        <li v-for="order in orders" :key="order.orderNumber">
          <button type="button" class="order-link" :disabled="pending" @click="openOrder(order.orderNumber)">
            <span>{{ order.orderNumber }}</span>
            <span>{{ statusText[order.status] }} · {{ yuan(order.totalAmount) }}</span>
          </button>
        </li>
      </ul>
      <section v-if="detail" class="order-detail" aria-labelledby="detail-title">
        <h3 id="detail-title">订单详情</h3>
        <OrderInfo :order="detail" />
        <div v-if="detail.status === 'PENDING_PAYMENT'" class="trade-total">
          <button type="button" :disabled="pending" @click="updateOrder(detail.orderNumber, 'pay')">模拟支付</button>
          <button type="button" :disabled="pending" @click="updateOrder(detail.orderNumber, 'close')">关闭订单</button>
        </div>
        <button v-else-if="detail.status === 'SHIPPED'" type="button" :disabled="pending"
          @click="updateOrder(detail.orderNumber, 'receive')">确认收货</button>
        <form v-else-if="detail.status === 'PENDING_SHIPMENT'" @submit.prevent="updateOrder(detail.orderNumber, 'refund-request')">
          <label>退款申请原因 <input v-model.trim="refundReason" maxlength="500" required></label>
          <button :disabled="pending || !refundReason" type="submit">申请整单退款</button>
        </form>
      </section>
    </section>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    </div>
  </ShopShell>
</template>

<style scoped>
.trade-grid { display: grid; gap: 1.75rem; margin-top: 2rem; }
.trade-grid > section { min-width: 0; }
fieldset { display: grid; gap: .75rem; margin: 0; padding: .9rem; border: 1px solid #c9d5d3; }
.sku { display: flex; justify-content: space-between; align-items: center; gap: .8rem; }
.sku + .sku { border-top: 1px solid #c9d5d3; padding-top: .75rem; }
.sku p { margin: .25rem 0; }
.sku label { width: 5.5rem; flex: none; }
.trade-total { display: flex; align-items: center; justify-content: space-between; }
.order-list { display: grid; gap: .5rem; padding: 0; list-style: none; }
.order-link { display: grid; gap: .3rem; width: 100%; text-align: left; background: #f4f3ec; color: #202b2b; }
.order-link span:first-child { overflow-wrap: anywhere; }
.order-detail { margin-top: 1rem; padding: .85rem; border: 1px solid #c9d5d3; }
.error { grid-column: 1 / -1; }
@media (min-width: 52rem) { .trade-grid { grid-template-columns: 1fr 1fr; } }
</style>
