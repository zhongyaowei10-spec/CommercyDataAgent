<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import OrderInfo from '../shared/OrderInfo.vue';
import { statusText, TradeError, yuan, type OrderDetail, type OrderStatus, type OrderSummary } from '../shared/trade-client';
import { useWorkspaceTrade } from '../shared/workspace-session';

type OrderPage = { items: OrderSummary[]; total: number; offset: number; limit: number };

const { getTrade, postTrade } = useWorkspaceTrade();
const ordersPath = '/api/admin/fulfillment/orders';
const page = ref<OrderPage>({ items: [], total: 0, offset: 0, limit: 20 });
const orders = computed(() => page.value.items);
const detail = ref<OrderDetail | null>(null);
const filter = reactive({ orderNumber: '', username: '', status: '', fromDate: '', toDate: '', offset: 0, limit: 20 });
const carrier = ref('');
const trackingNumber = ref('');
const reviewReason = ref('');
const pending = ref(true);
const error = ref('');
const pendingRefund = computed(() => detail.value?.refunds.find(refund => refund.status === 'REQUESTED'));
const shipmentCount = computed(() => orders.value.filter(order => order.status === 'PENDING_SHIPMENT').length);
const refundCount = computed(() => orders.value.filter(order => order.status === 'REFUND_REQUESTED').length);
const when = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Shanghai' });
const tones: Record<OrderStatus, 'ok' | 'warn' | 'err' | 'info'> = {
  PENDING_PAYMENT: 'warn', PENDING_SHIPMENT: 'warn', SHIPPED: 'info', COMPLETED: 'ok',
  REFUND_REQUESTED: 'warn', REFUND_APPROVED: 'info', REFUNDED: 'err', CLOSED: 'info',
};
const time = (value: string | null) => value ? when.format(new Date(value)) : '—';

function hasFilter() {
  return Boolean(filter.orderNumber || filter.username || filter.status || filter.fromDate
    || filter.toDate || filter.offset > 0);
}

function queryOf() {
  const params = new URLSearchParams({ offset: String(filter.offset), limit: String(filter.limit) });
  if (filter.orderNumber) params.set('orderNumber', filter.orderNumber);
  if (filter.username) params.set('username', filter.username);
  if (filter.status) params.set('status', filter.status);
  if (filter.fromDate) params.set('fromDate', filter.fromDate);
  if (filter.toDate) params.set('toDate', filter.toDate);
  return params.toString();
}

async function refresh() {
  if (!hasFilter()) {
    const items = await getTrade<OrderSummary[]>(ordersPath);
    page.value = { items, total: items.length, offset: 0, limit: filter.limit };
    return;
  }
  page.value = await getTrade<OrderPage>(ordersPath + '/page?' + queryOf());
}

function search() {
  filter.offset = 0;
  return run(refresh);
}

function move(delta: number) {
  const next = filter.offset + delta * filter.limit;
  if (next < 0 || next >= page.value.total) return;
  filter.offset = next;
  return run(refresh);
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
  <div class="page">
    <header class="page-head">
      <div>
        <h2>订单履约</h2>
        <p class="sub">本页待发货 {{ shipmentCount }} 笔 · 退款待审核 {{ refundCount }} 笔 · 匹配 {{ page.total }} 笔订单</p>
      </div>
      <div class="head-actions">
        <button type="button" class="ghost" :disabled="pending" @click="run(refresh)">刷新订单</button>
      </div>
    </header>

    <p v-if="error" class="error" role="alert">{{ error }}</p>

    <div class="grid">
      <section class="panel" aria-label="履约订单">
        <div class="panel-head">
          <h3>订单查询</h3>
        </div>
        <form class="filters" @submit.prevent="search">
          <label>订单号<input v-model.trim="filter.orderNumber" aria-label="筛选订单号" maxlength="50"></label>
          <label>顾客账号<input v-model.trim="filter.username" aria-label="筛选顾客账号" maxlength="60"></label>
          <label>状态<select v-model="filter.status" aria-label="筛选订单状态">
            <option value="">全部状态</option>
            <option v-for="(label, key) in statusText" :key="key" :value="key">{{ label }}</option>
          </select></label>
          <label>开始日期<input v-model="filter.fromDate" type="date" aria-label="下单开始日期"></label>
          <label>结束日期<input v-model="filter.toDate" type="date" aria-label="下单结束日期"></label>
          <button type="submit" class="ghost" :disabled="pending">查询</button>
        </form>
        <p v-if="!pending && !orders.length" class="hint">暂无匹配订单。</p>
        <div v-if="orders.length" class="table-scroll">
        <table>
          <thead>
            <tr><th>订单号</th><th>状态</th><th class="right">金额</th><th class="right">下单时间</th></tr>
          </thead>
          <tbody>
            <tr v-for="order in orders" :key="order.orderNumber" :class="{ on: detail?.orderNumber === order.orderNumber }">
              <td><button type="button" class="order-no" :disabled="pending" @click="openOrder(order.orderNumber)">{{ order.orderNumber }}</button></td>
              <td><span class="pill" :class="tones[order.status]">{{ statusText[order.status] }}</span></td>
              <td class="right num">{{ yuan(order.totalAmount) }}</td>
              <td class="right muted num">{{ time(order.createdAt) }}</td>
            </tr>
          </tbody>
        </table>
        </div>
        <div class="pager" v-if="page.total > filter.limit">
          <button type="button" class="ghost" :disabled="pending || filter.offset === 0" @click="move(-1)">上一页</button>
          <span>第 {{ Math.floor(filter.offset / filter.limit) + 1 }} 页 · 共 {{ Math.ceil(page.total / filter.limit) }} 页</span>
          <button type="button" class="ghost" :disabled="pending || filter.offset + filter.limit >= page.total" @click="move(1)">下一页</button>
        </div>
      </section>

      <section class="panel detail" aria-label="履约详情">
        <div class="panel-head">
          <h3>履约详情</h3>
          <span v-if="detail" class="pill" :class="tones[detail.status]">{{ statusText[detail.status] }}</span>
        </div>
        <template v-if="detail">
          <OrderInfo :order="detail" />
          <form v-if="detail.status === 'PENDING_SHIPMENT'" class="action-form"
            @submit.prevent="updateOrder(detail.orderNumber, 'ship', { carrier, trackingNumber })">
            <label>承运商 <input v-model.trim="carrier" maxlength="80" required></label>
            <label>运单号 <input v-model.trim="trackingNumber" maxlength="80" required></label>
            <button :disabled="pending" type="submit" class="primary">确认发货</button>
          </form>
          <div v-else-if="pendingRefund" class="review">
            <label>审核说明 <input v-model.trim="reviewReason" maxlength="500"></label>
            <div class="review-actions">
              <button type="button" class="primary" :disabled="pending" @click="review(true)">批准退款</button>
              <button type="button" class="ghost" :disabled="pending || !reviewReason" @click="review(false)">驳回退款</button>
            </div>
          </div>
          <button v-else-if="detail.status === 'REFUND_APPROVED'" type="button" class="primary" :disabled="pending"
            @click="updateOrder(detail.orderNumber, 'refund')">模拟退款</button>
        </template>
        <p v-else class="hint placeholder">从左侧选择一笔订单查看处理详情。</p>
      </section>
    </div>
  </div>
</template>

<style scoped>
.page { display: flex; flex-direction: column; gap: 16px; padding-bottom: 24px; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.page-head h2 { margin: 0; font-size: 22px; }
.sub { margin: 6px 0 0; color: var(--muted); font-size: 12px; }
.grid { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(320px, 1fr); gap: 14px; align-items: start; }
.panel { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-md); padding: 16px; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
.panel-head h3 { margin: 0; font-size: 14px; }
.search { display: flex; align-items: center; gap: 8px; color: var(--muted); font-size: 12px; }
.search input { height: 32px; width: 170px; padding: 0 10px; font-size: 12px; color: var(--ink);
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); }
.filters { display: flex; flex-wrap: wrap; gap: 8px; align-items: end; margin-bottom: 12px; }
.filters label { display: grid; gap: 3px; font-size: 11px; color: var(--muted); }
.filters input, .filters select { height: 30px; padding: 0 8px; font-size: 12px; color: var(--ink);
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); }
.pager { display: flex; gap: 10px; align-items: center; margin-top: 10px; font-size: 12px; color: var(--muted); }
table { width: 100%; border-collapse: collapse; }
.table-scroll { max-height: calc(100vh - 268px); overflow-y: auto; scrollbar-width: thin; }
.table-scroll th { position: sticky; top: 0; z-index: 1; background: var(--surface); }
th { padding: 8px 10px; font-size: 12px; font-weight: 500; color: var(--muted); text-align: left; border-bottom: 1px solid var(--line); }
td { padding: 10px; font-size: 13px; border-bottom: 1px solid var(--line); }
tbody tr:last-child td { border-bottom: 0; }
tbody tr.on td { background: var(--accent-soft); }
.right { text-align: right; }
.order-no { padding: 0; font-size: 12.5px; color: var(--accent); background: none; border: 0; text-align: left; }
.ghost { height: 34px; padding: 0 14px; font-size: 13px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-pill); }
.primary { height: 34px; padding: 0 16px; font-size: 13px; color: var(--accent-ink); background: var(--accent); border: 0; border-radius: var(--radius-pill); }
.primary:disabled, .ghost:disabled { opacity: .5; }
.action-form, .review { display: flex; flex-direction: column; gap: 12px; margin-top: 14px; padding-top: 14px; border-top: 1px solid var(--line); }
.action-form label, .review label { display: flex; flex-direction: column; gap: 6px; font-size: 12px; color: var(--muted); }
.action-form input, .review input { height: 34px; padding: 0 10px; font-size: 13px; color: var(--ink);
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); }
.action-form button { align-self: flex-start; }
.review-actions { display: flex; gap: 8px; }
.hint { margin: 0; color: var(--muted); font-size: 12px; }
.placeholder { padding: 24px 0; text-align: center; }
.error { margin: 0; padding: 10px 12px; color: var(--err); background: color-mix(in srgb, var(--err) 8%, #fff); border-radius: var(--radius-sm); font-size: 13px; }
@media (max-width: 1100px) { .grid { grid-template-columns: 1fr; } }
</style>
