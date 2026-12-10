<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import OrderInfo from '../shared/OrderInfo.vue';
import { getTrade, postTrade, statusText, TradeError, yuan, type OrderDetail, type OrderSummary } from '../shared/trade-client';

const ordersPath = '/api/admin/fulfillment/orders';
const orders = ref<OrderSummary[]>([]);
const detail = ref<OrderDetail | null>(null);
const query = ref('');
const carrier = ref('');
const trackingNumber = ref('');
const reviewReason = ref('');
const pending = ref(true);
const error = ref('');
const visibleOrders = computed(() => orders.value.filter(
  order => order.orderNumber.toLowerCase().includes(query.value.toLowerCase()),
));
const pendingRefund = computed(() => detail.value?.refunds.find(refund => refund.status === 'REQUESTED'));

async function refresh() {
  orders.value = await getTrade<OrderSummary[]>(ordersPath);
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

function openOrder(number: string) {
  return run(async () => {
    detail.value = await getTrade<OrderDetail>(`${ordersPath}/${encodeURIComponent(number)}`);
    carrier.value = '';
    trackingNumber.value = '';
    reviewReason.value = '';
  });
}

function updateOrder(number: string, action: 'ship' | 'refund-review' | 'refund', data?: unknown) {
  return run(async () => {
    const path = `${ordersPath}/${encodeURIComponent(number)}`;
    try {
      detail.value = await postTrade<OrderDetail>(`${path}/${action}`, data);
    } catch (failure) {
      if (failure instanceof TradeError && failure.status === 409) {
        if (action === 'refund-review') reviewReason.value = '';
        await Promise.all([
          getTrade<OrderDetail>(path).then(order => { detail.value = order; }),
          refresh(),
        ]).catch(() => undefined);
      }
      throw failure;
    }
    await refresh();
  });
}

function review(approved: boolean) {
  if (!detail.value || !pendingRefund.value) return;
  return updateOrder(detail.value.orderNumber, 'refund-review', {
    refundId: pendingRefund.value.id, approved, reason: reviewReason.value,
  });
}
</script>

<template>
  <div class="fulfillment">
    <section aria-labelledby="fulfillment-heading">
      <div class="heading">
        <h2 id="fulfillment-heading">履约订单</h2>
        <button type="button" :disabled="pending" @click="run(refresh)">刷新订单</button>
      </div>
      <label>按订单号查找 <input v-model.trim="query" type="search"></label>
      <p v-if="!pending && !visibleOrders.length">暂无匹配订单。</p>
      <ul class="order-list">
        <li v-for="order in visibleOrders" :key="order.orderNumber">
          <button type="button" :disabled="pending" @click="openOrder(order.orderNumber)">
            <span>{{ order.orderNumber }}</span>
            <span>{{ statusText[order.status] }} · {{ yuan(order.totalAmount) }}</span>
          </button>
        </li>
      </ul>
    </section>
    <section v-if="detail" aria-labelledby="fulfillment-detail-heading">
      <h2 id="fulfillment-detail-heading">履约详情</h2>
      <OrderInfo :order="detail" />
      <form v-if="detail.status === 'PENDING_SHIPMENT'"
        @submit.prevent="updateOrder(detail.orderNumber, 'ship', { carrier, trackingNumber })">
        <label>承运商 <input v-model.trim="carrier" maxlength="80" required></label>
        <label>运单号 <input v-model.trim="trackingNumber" maxlength="80" required></label>
        <button :disabled="pending" type="submit">确认发货</button>
      </form>
      <div v-else-if="pendingRefund" class="review">
        <label>审核说明 <input v-model.trim="reviewReason" maxlength="500"></label>
        <div class="review-actions">
          <button type="button" :disabled="pending"
            @click="review(true)">
            批准退款
          </button>
          <button type="button" :disabled="pending || !reviewReason"
            @click="review(false)">
            驳回退款
          </button>
        </div>
      </div>
      <button v-else-if="detail.status === 'REFUND_APPROVED'" type="button" :disabled="pending"
        @click="updateOrder(detail.orderNumber, 'refund')">模拟退款</button>
    </section>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
.fulfillment { display: grid; gap: 1.5rem; margin-top: 1.75rem; }
.fulfillment > section { min-width: 0; }
.heading { display: flex; align-items: center; justify-content: space-between; gap: .65rem; }
.order-list { display: grid; gap: .5rem; list-style: none; padding: 0; }
.order-list button { display: grid; gap: .35rem; width: 100%; text-align: left; overflow-wrap: anywhere;
  color: #202b2b; background: #edf2f6; }
.review { display: grid; gap: 1rem; }
.review-actions { display: flex; flex-wrap: wrap; gap: .5rem; }
.error { grid-column: 1 / -1; }
@media (min-width: 52rem) { .fulfillment { grid-template-columns: 1fr 1fr; } }
</style>
