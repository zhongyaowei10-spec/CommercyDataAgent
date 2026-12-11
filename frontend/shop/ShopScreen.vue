<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue';
import OrderInfo from '../shared/OrderInfo.vue';
import CartDrawer, { type CartLine } from '../shared/ui/CartDrawer.vue';
import StatusPill from '../shared/ui/StatusPill.vue';
import {
  getTrade, postTrade, statusText, TradeError, yuan, type Address, type Checkout,
  type OrderDetail, type OrderStatus, type OrderSummary, type Sku,
} from '../shared/trade-client';
import type { Session } from '../shared/session-client';
import ShopShell from './ShopShell.vue';
import ProductCard from './ProductCard.vue';

defineProps<{ session: Session; signOut: () => Promise<void> }>();

const ordersPath = '/api/customer/orders';
const catalog = ref<Sku[]>([]);
const orders = ref<OrderSummary[]>([]);
const quantities = reactive<Record<number, number>>({});
const address = reactive<Address>({ recipient: '', phone: '', street: '' });
const detail = ref<OrderDetail | null>(null);
const refundReason = ref('');
const pending = ref(true);
const error = ref('');
const cartOpen = ref(false);
const checkoutCard = ref<HTMLElement | null>(null);
const catalogSection = ref<HTMLElement | null>(null);

function scrollToCatalog() {
  catalogSection.value?.scrollIntoView({ behavior: 'smooth', block: 'start' });
}

const statusTone: Record<OrderStatus, 'ok' | 'warn' | 'err' | 'info'> = {
  PENDING_PAYMENT: 'warn',
  PENDING_SHIPMENT: 'info',
  SHIPPED: 'info',
  COMPLETED: 'ok',
  REFUND_REQUESTED: 'warn',
  REFUND_APPROVED: 'warn',
  REFUNDED: 'err',
  CLOSED: 'info',
};

function formatWhen(value: string | null): string {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  const pad = (part: number) => String(part).padStart(2, '0');
  return `${date.getMonth() + 1}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

const items = computed(() => catalog.value
  .map(({ skuId, unitPrice }) => ({ skuId, unitPrice, quantity: quantities[skuId] || 0 }))
  .filter(({ quantity }) => quantity > 0));
const total = computed(() => items.value.reduce(
  (sum, { quantity, unitPrice }) => sum + quantity * Math.round(unitPrice * 100), 0,
) / 100);
const cartLines = computed<CartLine[]>(() => items.value.map(({ skuId, unitPrice, quantity }) => {
  const sku = catalog.value.find(entry => entry.skuId === skuId);
  return {
    skuId,
    name: sku?.name ?? '商品',
    unitPrice,
    quantity,
    available: sku?.availableQuantity ?? quantity,
  };
}));

function setQuantity(skuId: number, quantity: number) {
  quantities[skuId] = quantity;
}

function addToCart(sku: Sku) {
  quantities[sku.skuId] = Math.min(sku.availableQuantity, (quantities[sku.skuId] || 0) + 1);
  cartOpen.value = true;
}

async function checkout() {
  cartOpen.value = false;
  await nextTick();
  checkoutCard.value?.scrollIntoView({ behavior: 'smooth', block: 'center' });
}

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
    <section class="hero">
      <div class="hero-copy">
        <span class="eyebrow">2026 秋季 · 日常器物</span>
        <h1>把家，住成<br>喜欢的样子。</h1>
        <p>实木餐椅、云朵落地灯、手作器皿。每周上新，满 ¥99 包邮，7 天无理由退换。</p>
        <div class="hero-actions">
          <button type="button" class="solid" @click="scrollToCatalog">选购今日特惠</button>
          <button type="button" class="outline">领 ¥30 新人券</button>
        </div>
      </div>
      <div class="hero-art" aria-hidden="true">
        <svg viewBox="0 0 200 200">
          <path d="M52 88h96M58 88v76M142 88v76M58 124h84M48 70h104M62 70V54h76v16" />
        </svg>
        <span class="eyebrow">本周推荐</span>
        <b>收纳，是一种秩序。</b>
        <small>棉麻收纳篮 · 家居生活</small>
      </div>
    </section>
    <div class="shop-body">
      <section ref="catalogSection" class="catalog" aria-label="选购商品">
        <div class="block-head">
          <h2>今日特惠</h2>
          <span class="muted">限时 24 小时 · 每日 10:00 更新</span>
        </div>
        <div class="product-grid">
          <ProductCard v-for="sku in catalog" :key="sku.skuId" :sku="sku"
            :quantity="quantities[sku.skuId] || 0" :disabled="pending"
            @update:quantity="setQuantity(sku.skuId, $event)" @add="addToCart(sku)" />
        </div>
        <p v-if="!pending && !catalog.length" class="muted">商品暂时不可用。</p>
      </section>

      <section class="orders" aria-label="我的订单">
        <div class="block-head">
          <h2>我的订单</h2>
          <span class="muted">{{ orders.length }} 笔</span>
        </div>
        <p v-if="!pending && !orders.length" class="empty-orders">
          还没有订单，去挑一件喜欢的吧
        </p>
        <ul v-else-if="pending && !orders.length" class="order-list" aria-hidden="true">
          <li v-for="slot in 2" :key="slot" class="skeleton"></li>
        </ul>
        <ul v-else class="order-list">
          <li v-for="order in orders" :key="order.orderNumber">
            <button type="button" class="order-link" :disabled="pending" @click="openOrder(order.orderNumber)">
              <span class="row">
                <span class="number" :title="order.orderNumber">{{ order.orderNumber }}</span>
                <StatusPill :tone="statusTone[order.status]">{{ statusText[order.status] }}</StatusPill>
              </span>
              <span class="row">
                <b class="amount">{{ yuan(order.totalAmount) }}</b>
                <span class="time">{{ formatWhen(order.createdAt) }}</span>
              </span>
            </button>
          </li>
        </ul>
        <section v-if="detail" class="order-detail" aria-label="订单详情">
          <h3>订单详情</h3>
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
    </div>

    <section ref="checkoutCard" class="checkout" aria-label="结算">
      <form @submit.prevent="submitOrder">
        <div class="block-head">
          <h2>收货与结算</h2>
          <span class="muted">{{ items.length }} 种商品 · {{ items.reduce((sum, item) => sum + item.quantity, 0) }} 件</span>
        </div>
        <div class="fields">
          <label>收货人 <input v-model.trim="address.recipient" autocomplete="name" maxlength="100" required></label>
          <label>联系电话 <input v-model.trim="address.phone" type="tel" autocomplete="tel" maxlength="32" required></label>
          <label>详细地址 <input v-model.trim="address.street" autocomplete="street-address" maxlength="255" required></label>
        </div>
        <div class="trade-total">
          <strong>合计 {{ yuan(total) }}</strong>
          <button type="submit" :disabled="pending || !items.length">提交订单</button>
        </div>
      </form>
    </section>

    <CartDrawer :open="cartOpen" :lines="cartLines" :total="total"
      @close="cartOpen = false"
      @update="({ skuId, quantity }) => setQuantity(skuId, quantity)"
      @checkout="checkout" />

    <p v-if="error" class="error" role="alert">{{ error }}</p>
  </ShopShell>
</template>

<style scoped>
.hero {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, .85fr);
  gap: 40px;
  align-items: stretch;
  margin: 0 0 56px;
  padding: 8px 0 0;
}

.hero-copy {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 20px;
  padding: 24px 0;
}

.hero h1 {
  margin: 0;
  font-family: var(--font-display);
  font-size: clamp(40px, 4.6vw, 68px);
  font-weight: 330;
  line-height: 1.06;
  letter-spacing: .012em;
  color: var(--ink);
}

.hero p {
  max-width: 460px;
  margin: 0;
  font-size: 14px;
  line-height: 1.75;
  color: var(--muted);
}

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 4px;
}

.hero-actions button {
  height: 48px;
  padding: 0 28px;
  font-size: 13.5px;
  font-weight: 500;
  letter-spacing: .02em;
  border-radius: var(--radius-pill);
}

.hero-actions .solid {
  color: var(--accent-ink);
  background: var(--accent);
  border: 1px solid var(--accent);
}

.hero-actions .solid:hover {
  opacity: .86;
}

.hero-actions .outline {
  color: var(--ink);
  background: transparent;
  border: 1px solid var(--ink);
}

.hero-actions .outline:hover {
  color: #fff;
  background: var(--ink);
}

.hero-art {
  position: relative;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
  gap: 10px;
  min-height: 300px;
  padding: 28px;
  background: var(--accent-soft);
  border-radius: var(--radius-lg);
}

.hero-art svg {
  position: absolute;
  top: 34px;
  right: 14px;
  width: 52%;
  max-width: 280px;
  fill: none;
  stroke: #000;
  stroke-width: 1.6;
  stroke-linecap: round;
  stroke-linejoin: round;
  opacity: .9;
}

.hero-art .eyebrow {
  position: relative;
  margin-bottom: auto;
  color: #043b22;
}

.hero-art b,
.hero-art small {
  position: relative;
}

.hero-art b {
  font-family: var(--font-display);
  font-size: clamp(24px, 2.2vw, 32px);
  font-weight: 330;
  letter-spacing: .02em;
  color: #043b22;
}

.hero-art small {
  font-size: 12.5px;
  color: #2f6b4b;
}

.shop-body {
  display: grid;
  gap: 32px;
  align-items: start;
}

.block-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.block-head h2 {
  margin: 0;
  font-family: var(--font-display);
  font-size: 28px;
  font-weight: 330;
  letter-spacing: .02em;
}

.block-head .muted {
  font-size: 12px;
}

.product-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 260px));
  justify-content: start;
  gap: 20px;
}

.orders {
  min-width: 0;
}

.order-list {
  display: grid;
  gap: 8px;
  max-height: 430px;
  margin: 0;
  padding: 0 4px 0 0;
  list-style: none;
  overflow-y: auto;
  scrollbar-width: thin;
}

.order-link {
  display: grid;
  gap: 4px;
  width: 100%;
  padding: 12px 14px;
  text-align: left;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  transition: border-color .15s;
}

.order-link:hover:not(:disabled) {
  border-color: var(--ink);
}

.order-link .row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.order-link .number {
  min-width: 0;
  font-size: 12px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.order-link .amount {
  font-size: 15px;
  font-variant-numeric: tabular-nums;
}

.order-link .time {
  font-size: 11.5px;
  color: var(--muted);
}

.empty-orders {
  margin: 0;
  padding: 34px 20px;
  font-size: 13px;
  text-align: center;
  color: var(--muted);
  background: var(--surface);
  border: 1px dashed var(--line);
  border-radius: var(--radius-md);
}

.skeleton {
  height: 76px;
  background: linear-gradient(90deg, #f4f4ef 25%, #fbfbf5 37%, #f4f4ef 63%);
  background-size: 400% 100%;
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  animation: shimmer 1.4s ease infinite;
}

@keyframes shimmer {
  from { background-position: 100% 0; }
  to { background-position: 0 0; }
}

.order-detail {
  margin-top: 16px;
  padding: 20px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.order-detail h3 {
  margin: 0 0 14px;
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: 330;
}

.trade-total {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.order-detail .trade-total {
  margin-top: 14px;
}

.checkout {
  margin-top: 48px;
  padding: 28px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  scroll-margin: 100px;
}

.fields {
  display: grid;
  gap: 14px;
}

label {
  display: grid;
  gap: 6px;
  font-size: 12.5px;
  color: var(--muted);
}

input {
  height: 42px;
  padding: 0 12px;
  font: inherit;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
}

input:focus {
  outline: none;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-soft);
}

.checkout .trade-total {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--line);
}

.checkout .trade-total strong {
  font-family: var(--font-sans);
  font-size: 22px;
  font-weight: 550;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

button {
  font: inherit;
  cursor: pointer;
}

.checkout .trade-total button {
  height: 44px;
  padding: 0 34px;
  font-size: 14px;
  font-weight: 500;
  letter-spacing: .02em;
  color: var(--accent-ink);
  background: var(--accent);
  border: 0;
  border-radius: var(--radius-pill);
}

.checkout .trade-total button:disabled {
  opacity: .5;
}

.order-detail button,
.order-detail form button {
  height: 38px;
  padding: 0 20px;
  font-size: 13px;
  font-weight: 500;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--ink);
  border-radius: var(--radius-pill);
}

.order-detail button:hover,
.order-detail form button:hover {
  color: #fff;
  background: var(--ink);
}

.order-detail form {
  display: grid;
  gap: 10px;
  margin-top: 14px;
}

.error {
  margin: 18px 0 0;
  padding: 12px 14px;
  font-size: 13px;
  color: var(--err);
  background: color-mix(in srgb, var(--err) 8%, #fff);
  border-radius: var(--radius-sm);
}

@media (max-width: 1279px) {
  .order-list {
    grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  }
}

@media (max-width: 1023px) {
  .hero {
    grid-template-columns: minmax(0, 1fr);
    gap: 24px;
    margin-bottom: 40px;
  }

  .hero-art {
    min-height: 170px;
  }
}

@media (max-width: 1023px) and (min-width: 641px) {
  .product-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .product-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 12px;
  }

  .block-head {
    flex-wrap: wrap;
    gap: 4px;
  }
}

@media (min-width: 1280px) {
  .shop-body {
    grid-template-columns: minmax(0, 1fr) minmax(280px, 340px);
  }

  .fields {
    grid-template-columns: repeat(3, 1fr);
  }
}
</style>
