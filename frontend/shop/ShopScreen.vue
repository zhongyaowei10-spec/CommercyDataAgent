<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watchEffect } from 'vue';
import OrderInfo from '../shared/OrderInfo.vue';
import CartDrawer, { type CartLine } from '../shared/ui/CartDrawer.vue';
import StatusPill from '../shared/ui/StatusPill.vue';
import {
  statusText, TradeError, yuan, type Address, type Checkout,
  type OrderDetail, type OrderStatus, type OrderSummary, type Sku,
} from '../shared/trade-client';
import {
  createCustomerClient, type AddressInput, type CustomerAddress, type CustomerProfile,
} from '../shared/customer-client';
import { createCartClient, type CartItem } from '../shared/cart-client';
import { createCheckoutClient, type CheckoutPreview, type PriceChange } from '../shared/checkout-client';
import type { Session } from '../shared/session-client';
import { createStorefrontClient, type PublicCategory, type PublicProductCard, type PublicProductDetail,
  type PublicProductPage } from '../shared/storefront-client';
import { useWorkspaceTrade } from '../shared/workspace-session';
import ShopShell from './ShopShell.vue';
import ShopModal from './ShopModal.vue';
import ProductCard from './ProductCard.vue';
import AccountPanel from './AccountPanel.vue';
import AddressBook from './AddressBook.vue';

const props = defineProps<{
  session: Session;
  signOut: () => Promise<void>;
  endSession: (message?: string) => void;
}>();
// 所有个人数据请求都走当前登录会话的请求作用域，退出或换人后旧响应不会写回页面。
const trade = useWorkspaceTrade();
const customer = createCustomerClient(trade);
const cartApi = createCartClient(trade);
const checkoutApi = createCheckoutClient(trade);
const storefront = createStorefrontClient();


const ordersPath = '/api/customer/orders';
const categories = ref<PublicCategory[]>([]);
const keyword = ref('');
const categoryId = ref<number | null>(null);
const productPage = ref<PublicProductPage>({ items: [], total: 0, offset: 0, limit: 12 });
const productDetail = ref<PublicProductDetail | null>(null);
const weekly = ref<PublicProductCard[]>([]);
const slide = ref(0);
const paused = ref(false);
const hovering = ref(false);
const focused = ref(false);
const featured = computed(() => weekly.value[slide.value] ?? null);
const selectedSkuId = ref<number | null>(null);
const selectedQuantity = ref(1);
const selectedSku = computed(() => productDetail.value?.skus.find(
  entry => entry.skuId === selectedSkuId.value) ?? null);
const maxQuantity = computed(() => selectedSku.value ? Math.min(99, selectedSku.value.availableQuantity) : 0);
const purchaseQuantity = computed(() => Math.max(1,
  Math.min(maxQuantity.value, Math.floor(selectedQuantity.value || 1))));
const orders = ref<OrderSummary[]>([]);
const orderPage = ref({ total: 0, offset: 0, limit: 10 });
const orderStatus = ref('');
const profile = ref<CustomerProfile | null>(null);
const addresses = ref<CustomerAddress[]>([]);
const cartItems = ref<CartItem[]>([]);
const address = reactive<Address>({ recipient: '', phone: '', street: '' });
const detail = ref<OrderDetail | null>(null);
const refundReason = ref('');
const pending = ref(true);
const error = ref('');
const cartOpen = ref(false);
const panel = ref<'orders' | 'checkout' | 'address' | 'account' | null>(null);
const productMode = ref<'detail' | 'spec'>('detail');
const cartCount = computed(() => cartItems.value.reduce((sum, item) => sum + item.quantity, 0));
const checkoutCard = ref<HTMLElement | null>(null);
const catalogSection = ref<HTMLElement | null>(null);
const preview = ref<CheckoutPreview | null>(null);
const priceChanges = ref<PriceChange[]>([]);
const submissionKey = ref<string | null>(null);
const previewMessage = ref('');
const excludeInvalid = ref(false);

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

const items = computed(() => cartItems.value
  .filter(item => item.selected && item.issue !== 'UNAVAILABLE' && item.issue !== 'OUT_OF_STOCK')
  .map(({ skuId, confirmedUnitPrice, quantity }) => ({ skuId, unitPrice: confirmedUnitPrice, quantity })));
const total = computed(() => items.value.reduce(
  (sum, { quantity, unitPrice }) => sum + quantity * Math.round(unitPrice * 100), 0,
) / 100);
const cartLines = computed<CartLine[]>(() => cartItems.value.map(item => ({
  id: item.id, skuId: item.skuId, name: item.name, unitPrice: item.confirmedUnitPrice,
  currentUnitPrice: item.currentUnitPrice, quantity: item.quantity,
  available: item.availableQuantity, selected: item.selected, revision: item.revision, issue: item.issue,
})));

async function refreshCart() {
  cartItems.value = await cartApi.list();
}

/** 连续输入两个 SKU 数量时按序写入，避免后一个请求基于过期修订或快照覆盖前一个。 */
let cartQueue: Promise<void> = Promise.resolve();
function enqueueCart(action: () => Promise<void>): Promise<void> {
  excludeInvalid.value = false;
  cartQueue = cartQueue.then(() => run(action));
  return cartQueue;
}

function addToCart(sku: Pick<Sku, 'skuId'>, quantity = 1) {
  return enqueueCart(async () => {
    const existing = cartItems.value.find(item => item.skuId === sku.skuId);
    if (existing) {
      await cartApi.updateQuantity(existing.id, Math.min(999, existing.quantity + quantity), existing.revision);
    } else {
      await cartApi.add(sku.skuId, quantity);
    }
    await refreshCart();
  });
}

function updateCartQuantity(value: { id: number; skuId: number; quantity: number; revision: number }) {
  return enqueueCart(async () => {
    await cartApi.updateQuantity(value.id, value.quantity, value.revision);
    await refreshCart();
  });
}

function toggleCartSelection(value: { id: number; selected: boolean; revision: number }) {
  return enqueueCart(async () => {
    await cartApi.updateSelected(value.id, value.selected, value.revision);
    await refreshCart();
  });
}

function removeCartItem(value: { id: number; revision: number }) {
  return enqueueCart(async () => {
    await cartApi.remove(value.id, value.revision);
    await refreshCart();
  });
}

async function checkout() {
  cartOpen.value = false;
  await nextTick();
  panel.value = 'checkout';
}

/** 卡片按商品展示，用户打开详情或规格时才获取 SKU。 */
async function loadProducts() {
  productPage.value = await storefront.products(keyword.value, categoryId.value,
    productPage.value.offset, productPage.value.limit);
}

async function loadWeekly() {
  try {
    weekly.value =
      await storefront.weeklyRecommendations();

    slide.value = 0;
  } catch (failure) {
    weekly.value = [];

    console.warn('本周推荐加载失败', failure);
  }
}

async function loadOrders() {
  const params = new URLSearchParams({ offset: String(orderPage.value.offset), limit: String(orderPage.value.limit) });
  if (orderStatus.value) params.set('status', orderStatus.value);
  const result = await trade.getTrade<{ items: OrderSummary[]; total: number; offset: number; limit: number }>(
    ordersPath + '/page?' + params.toString());
  orders.value = result.items;
  orderPage.value = { total: result.total, offset: result.offset, limit: result.limit };
}

function moveOrders(delta: number) {
  const next = orderPage.value.offset + delta * orderPage.value.limit;
  if (next < 0 || next >= orderPage.value.total) return;
  return run(async () => {
    orderPage.value.offset = next;
    await loadOrders();
  });
}

async function refresh() {
  const [me, saved] = await Promise.all([
    customer.profile(), customer.addresses(), refreshCart(),
  ]);
  await Promise.all([loadOrders(), loadProducts()]);
  if (categories.value.length === 0) categories.value = await storefront.categories();
  profile.value = me;
  addresses.value = saved;
  applyDefaultAddress();
}

function search() {
  return run(async () => {
    productPage.value.offset = 0;
    await loadProducts();
  });
}

function movePage(delta: number) {
  const next = productPage.value.offset + delta * productPage.value.limit;
  if (next < 0 || next >= productPage.value.total) return;
  return run(async () => {
    productPage.value.offset = next;
    await loadProducts();
  });
}

function openProductDetail(productId: number, mode: 'detail' | 'spec' = 'detail') {
  productMode.value = mode;
  productDetail.value = null;
  selectedSkuId.value = null;
  selectedQuantity.value = 1;
  return run(async () => {
    const detailResult = await storefront.detail(productId);
    productDetail.value = detailResult;
    selectedSkuId.value = detailResult.skus.find(sku => !sku.soldOut)?.skuId ?? null;
  });
}

const pageNumber = computed(() => Math.floor(productPage.value.offset / productPage.value.limit) + 1);
const pageCount = computed(() => Math.max(1, Math.ceil(productPage.value.total / productPage.value.limit)));

async function addSelectedSku() {
  const sku = selectedSku.value;
  if (!sku || sku.soldOut) return;
  const quantity = Math.max(1, Math.min(99, sku.availableQuantity, Math.floor(selectedQuantity.value || 1)));
  await addToCart(sku, quantity);
  if (!error.value) productDetail.value = null;
}

/** 只有在顾客尚未填写收货信息时才用默认地址填充，避免覆盖正在输入的内容。 */
function applyDefaultAddress() {
  if (address.recipient || address.phone || address.street) return;
  const preferred = addresses.value.find(item => item.isDefault);
  if (!preferred) return;
  address.recipient = preferred.recipient;
  address.phone = preferred.phone;
  address.street = preferred.street;
}

async function reloadAddresses() {
  addresses.value = await customer.addresses();
  applyDefaultAddress();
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

onMounted(() => {
  void run(refresh);
  void loadWeekly();
});

watchEffect((onCleanup) => {
  const count = weekly.value.length;

  // 商品不足两件或用户正在操作时暂停轮播
  if (
    count < 2 ||
    paused.value ||
    hovering.value ||
    focused.value ||
    pending.value ||
    productDetail.value
  ) {
    return;
  }

  const next = (slide.value + 1) % count;

  const timer = window.setTimeout(() => {
    slide.value = next;
  }, 4000);

  onCleanup(() => {
    window.clearTimeout(timer);
  });
});

/** 复用匹配的地址条目；没有则新建一条本人地址供预览冻结。 */
async function ensureAddressId(): Promise<number> {
  const matched = addresses.value.find(item =>
    item.recipient === address.recipient && item.phone === address.phone && item.street === address.street);
  if (matched) return matched.id;
  const created = await customer.createAddress({
    recipient: address.recipient, phone: address.phone, street: address.street,
    isDefault: false, revision: null,
  });
  addresses.value = await customer.addresses();
  return created.id;
}

/** 一次提交意图复用同一幂等键；响应丢失或重复点击不会生成第二笔订单。 */
async function confirmSubmission() {
  if (!preview.value) return;
  const key = submissionKey.value ?? crypto.randomUUID();
  submissionKey.value = key;
  try {
    detail.value = await checkoutApi.submit(preview.value.previewId, key);
    preview.value = null;
    submissionKey.value = null;
    priceChanges.value = [];
    previewMessage.value = '';
    excludeInvalid.value = false;
    refundReason.value = '';
    await refresh();
    panel.value = 'orders';
  } catch (failure) {
    if (failure instanceof TradeError && failure.status === 409) {
      if (failure.message.includes('预览已失效')) {
        preview.value = null;
        submissionKey.value = null;
      }
      await refresh().catch(() => undefined);
    }
    throw failure;
  }
}

function acceptPriceChanges() {
  return run(async () => {
    await cartQueue.catch(() => undefined);
    const created = await checkoutApi.createPreview(await ensureAddressId(), true, excludeInvalid.value);
    preview.value = created;
    priceChanges.value = [];
    previewMessage.value = '';
    submissionKey.value = crypto.randomUUID();
    await confirmSubmission();
  });
}

function cancelPreview() {
  preview.value = null;
  submissionKey.value = null;
  priceChanges.value = [];
  previewMessage.value = '';
  excludeInvalid.value = false;
}

function submitOrder() {
  return run(async () => {
    if (preview.value) {
      await confirmSubmission();
      return;
    }
    await cartQueue.catch(() => undefined);
    try {
      const created = await checkoutApi.createPreview(await ensureAddressId(), false, excludeInvalid.value);
      preview.value = created;
      priceChanges.value = [];
      submissionKey.value = crypto.randomUUID();
      await confirmSubmission();
    } catch (failure) {
      if (failure instanceof TradeError && failure.status === 409
          && (failure.message.includes('售价已变化') || Array.isArray(failure.properties?.priceChanges))) {
        const fromServer = failure.properties?.priceChanges;
        priceChanges.value = Array.isArray(fromServer) ? fromServer as PriceChange[]
          : cartItems.value.filter(item => item.issue === 'PRICE_CHANGED').map(item => ({
            cartItemId: item.id, skuId: item.skuId, name: item.name,
            confirmedUnitPrice: item.confirmedUnitPrice, currentUnitPrice: item.currentUnitPrice,
          }));
        previewMessage.value = failure.message;
        submissionKey.value = null;
        return;
      }
      if (failure instanceof TradeError && failure.status === 409) {
        if (failure.message.includes('库存不足')) excludeInvalid.value = true;
        await refresh().catch(() => undefined);
      }
      throw failure;
    }
  });
}

function openOrder(number: string) {
  return run(async () => {
    detail.value = await trade.getTrade<OrderDetail>(`${ordersPath}/${encodeURIComponent(number)}`);
    refundReason.value = '';
  });
}

function updateOrder(number: string, action: 'pay' | 'close' | 'receive' | 'refund-request') {
  return run(async () => {
    const path = `${ordersPath}/${encodeURIComponent(number)}`;
    try {
      detail.value = await trade.postTrade<OrderDetail>(`${path}/${action}`,
        action === 'refund-request' ? { reason: refundReason.value } : undefined);
    } catch (failure) {
      if (failure instanceof TradeError && failure.status === 409) {
        await Promise.all([
          trade.getTrade<OrderDetail>(path).then(order => { detail.value = order; }),
          refresh(),
        ]).catch(() => undefined);
      }
      throw failure;
    }
    refundReason.value = '';
    await refresh();
  });
}

function saveNickname(nickname: string | null) {
  return run(async () => {
    profile.value = await customer.updateNickname(nickname);
  });
}

function changePassword(currentPassword: string, newPassword: string) {
  return run(async () => {
    await customer.changePassword(currentPassword, newPassword);
    // 服务端已使全部会话失效，本地直接结束会话并要求重新登录。
    props.endSession('密码已修改，请重新登录。');
  });
}

function addAddress(input: AddressInput) {
  return run(async () => {
    await customer.createAddress(input);
    await reloadAddresses();
  });
}

function editAddress(id: number, input: AddressInput) {
  return run(async () => {
    await customer.updateAddress(id, input);
    await reloadAddresses();
  });
}

function removeAddress(id: number, revision: number) {
  return run(async () => {
    await customer.deleteAddress(id, revision);
    await reloadAddresses();
  });
}

function makeDefaultAddress(id: number) {
  return run(async () => {
    await customer.setDefaultAddress(id);
    await reloadAddresses();
  });
}
</script>

<template>
  <ShopShell :session="session" :cart-count="cartCount" :categories="categories"
    v-model:keyword="keyword" v-model:category-id="categoryId" @search="search"
    @open-cart="cartOpen = true" @open-orders="panel = 'orders'" @sign-out="signOut">
    <section class="hero" :class="{ solo: !featured }">
      <div class="hero-copy">
        <span class="eyebrow">日常器物 · 真实目录</span>
        <h1>日常好物，简单选购。</h1>
        <p>当前上架商品与规格均来自后台真实目录，全站免运费，未发货订单可申请整单退款。</p>
        <div class="hero-actions">
          <button type="button" class="solid" @click="scrollToCatalog">浏览商品</button>
        </div>
      </div>
      <section v-if="featured" class="hero-art" aria-label="本周推荐"
        @mouseenter="hovering = true" @mouseleave="hovering = false">
        <span class="eyebrow">本周推荐 · {{ slide + 1 }} / {{ weekly.length }}</span>
        <button type="button" class="featured-product" :disabled="pending"
          @focus="focused = true" @blur="focused = false" @click="openProductDetail(featured.productId)">
          <img :key="featured.productId" :src="featured.primaryImageUrl" alt="">
          <b>{{ featured.name }}</b>
          <small>{{ featured.categoryName }} · {{ yuan(featured.minPrice) }} 起</small>
        </button>
        <div v-if="weekly.length > 1" class="slide-controls">
          <button v-for="(item, i) in weekly" :key="item.productId" type="button" class="slide-dot"
            :aria-label="'切换到' + item.name" :aria-pressed="slide === i" @click="slide = i">
          </button>
          <button type="button" class="slide-pause" @click="paused = !paused">
            {{ paused ? '继续' : '暂停' }}
          </button>
        </div>
      </section>
    </section>
    <div class="shop-body">
      <section ref="catalogSection" class="catalog" aria-label="选购商品">
        <div class="block-head">
          <h2>商品目录</h2>
          <span class="muted">共 {{ productPage.total }} 件商品 · 全站免运费</span>
        </div>
        <div class="product-grid">
          <ProductCard v-for="product in productPage.items" :key="product.productId" :product="product" :disabled="pending"
            @add="openProductDetail(product.productId, 'spec')" @detail="openProductDetail(product.productId)" />
        </div>
        <p v-if="!pending && !productPage.items.length" class="muted">
          {{ keyword || categoryId !== null ? '没有符合条件的商品，请调整搜索或分类。' : '商品暂时不可用。' }}
        </p>
        <div class="pager" v-if="productPage.total > productPage.limit">
          <button type="button" :disabled="pending || productPage.offset === 0" @click="movePage(-1)">上一页</button>
          <span>第 {{ pageNumber }} / {{ pageCount }} 页</span>
          <button type="button" :disabled="pending || productPage.offset + productPage.limit >= productPage.total"
            @click="movePage(1)">下一页</button>
        </div>
      </section>

      <nav class="shortcuts" aria-label="个人信息入口">
        <button type="button" @click="panel = 'orders'"><strong>我的订单</strong><small>查看订单状态与购买记录</small></button>
        <button type="button" @click="panel = 'address'"><strong>收货地址</strong><small>管理收件人及配送信息</small></button>
        <button type="button" @click="panel = 'account'"><strong>账户设置</strong><small>个人资料与登录安全</small></button>
      </nav>
      <ShopModal :open="panel === 'orders'" title="我的订单" :busy="pending" :error="error" @close="panel = null">
      <section class="orders" aria-label="我的订单">
        <div class="block-head">
          <h2>我的订单</h2>
          <label class="order-filter">状态<select v-model="orderStatus" aria-label="我的订单状态"
            @change="orderPage.offset = 0; void run(loadOrders)">
            <option value="">全部状态</option>
            <option v-for="(label, key) in statusText" :key="key" :value="key">{{ label }}</option>
          </select></label>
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
        <div class="pager" v-if="orderPage.total > orderPage.limit">
          <button type="button" :disabled="pending || orderPage.offset === 0" @click="moveOrders(-1)">上一页</button>
          <span>共 {{ orderPage.total }} 笔 · 第 {{ Math.floor(orderPage.offset / orderPage.limit) + 1 }} / {{ Math.ceil(orderPage.total / orderPage.limit) }} 页</span>
          <button type="button" :disabled="pending || orderPage.offset + orderPage.limit >= orderPage.total"
            @click="moveOrders(1)">下一页</button>
        </div>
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
      </ShopModal>
    </div>

    <ShopModal :open="panel === 'checkout'" title="确认订单" :busy="pending" :error="error" @close="panel = null">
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
        <div v-if="preview" class="preview" role="region" aria-label="结算预览">
          <h3>结算预览</h3>
          <p>收货：{{ preview.address.recipient }} · {{ preview.address.phone }} · {{ preview.address.street }}</p>
          <ul>
            <li v-for="item in preview.items" :key="item.skuId">
              {{ item.name }} {{ item.specification }} × {{ item.quantity }} · {{ yuan(item.unitPrice) }}
            </li>
          </ul>
          <p>商品合计 {{ yuan(preview.totalAmount) }} · 运费 {{ yuan(preview.shippingFee) }} · 应付 {{ yuan(preview.totalAmount) }}</p>
        </div>
        <div v-if="priceChanges.length" class="price-changes" role="alert">
          <p>{{ previewMessage }}</p>
          <ul>
            <li v-for="change in priceChanges" :key="change.skuId">
              {{ change.name }}：上次确认 {{ yuan(change.confirmedUnitPrice) }} → 当前 {{ yuan(change.currentUnitPrice) }}
            </li>
          </ul>
          <button type="button" :disabled="pending" @click="acceptPriceChanges">确认当前价并重新预览</button>
          <button type="button" :disabled="pending" @click="cancelPreview">取消预览</button>
        </div>
        <div class="trade-total">
          <strong>合计 {{ yuan(preview ? preview.totalAmount : total) }}</strong>
          <button type="submit" :disabled="pending || !items.length">提交订单</button>
        </div>
      </form>
    </section>

    </ShopModal>
    <ShopModal :open="panel === 'address'" title="收货地址" :busy="pending" :error="error" @close="panel = null">
    <AddressBook :addresses="addresses" :pending="pending"
      @create="addAddress" @update="editAddress" @remove="removeAddress" @make-default="makeDefaultAddress" />

    </ShopModal>
    <ShopModal :open="panel === 'account'" title="账户设置" :busy="pending" :error="error" @close="panel = null">
    <AccountPanel :profile="profile" :pending="pending"
      @save-nickname="saveNickname" @change-password="changePassword" />

    </ShopModal>
    <ShopModal :open="productDetail !== null" :compact="productMode === 'spec'" :title="productMode === 'spec' ? '选择商品规格' : '商品详情'" :busy="pending" :error="error" @close="productDetail = null">
    <section v-if="productDetail" class="product-detail" :class="{ 'spec-only': productMode === 'spec' }">
      <h2>{{ productDetail.name }}</h2>
      <p class="meta">{{ productDetail.categoryName }}</p>
      <div class="detail-images">
        <img v-for="url in productDetail.imageUrls" :key="url" :src="url" :alt="productDetail.name">
      </div>
      <p v-if="productMode === 'detail'">{{ productDetail.description || '暂无商品描述。' }}</p>
      <div class="sku-options">
        <label v-for="option in productDetail.skus" :key="option.skuId">
          <input type="radio" name="product-sku" :value="option.skuId" v-model.number="selectedSkuId"
            :disabled="option.soldOut">
          <span>{{ option.name }} · {{ option.specification || (productMode === 'spec' ? '标准规格' : option.skuCode) }}</span>
          <strong>{{ yuan(option.unitPrice) }}</strong>
          <small>{{ option.soldOut ? '售罄' : `可售 ${option.availableQuantity} 件` }}</small>
        </label>
      </div>
      <p v-if="productDetail.skus.length && !selectedSku" class="sold-out-note">当前商品全部规格售罄，暂不可购买。</p>
      <label v-if="selectedSku" class="quantity-picker">购买数量
        <input type="number" min="1" :max="maxQuantity" v-model.number="selectedQuantity">
      </label>
      <button type="button" class="add-selected" :disabled="pending || !selectedSku || selectedSku.soldOut"
        @click="addSelectedSku">{{ productMode === 'spec' ? `确认添加 ${purchaseQuantity} 件` : '将所选规格加入购物车' }}</button>
    </section>

    </ShopModal>
    <CartDrawer :open="cartOpen" :lines="cartLines" :total="total"
      @close="cartOpen = false"
      @update="updateCartQuantity" @toggle="toggleCartSelection" @remove="removeCartItem"
      @checkout="checkout" />

    <p v-if="error && !panel && !productDetail" class="error" role="alert">{{ error }}</p>
  </ShopShell>
</template>

<style scoped>
.hero {
  display:flex;
  align-items:center;
  justify-content:space-between;
  gap:24px;
  margin-bottom:24px;
}
.hero-copy {
  flex:1;
}
.hero h1 {
  font-size:22px;
  font-weight:650;
  margin:6px 0 8px;
}
.hero p {
  color:var(--muted);
  font-size:12px;
  margin:0;
  line-height:1.7;
}
.eyebrow {
  font-size:11px;
  color:var(--muted);
}
.hero-actions {
  display:none;
}
.hero-art {
  flex:0 1 520px;
  width:42%;
  max-width:560px;
  min-width:0;
  display:grid;
  grid-template-columns:minmax(0, 1fr) auto;
  align-items:center;
  gap:14px;
  padding:18px;
  border:1px solid var(--line);
  border-radius:12px;
  background:var(--surface);
}
.hero-art>.eyebrow {
  white-space:nowrap;
  font-size:13px;
  font-weight:600;
}
.featured-product {
  display:grid;
  grid-column:1 / -1;
  grid-row:2;
  grid-template-columns:140px minmax(0, 1fr);
  column-gap:20px;
  align-items:center;
  text-align:left;
  border:0;
  background:transparent;
  color:var(--ink);
  padding:0;
}
.featured-product img {
  width:140px;
  height:140px;
  object-fit:contain;
  grid-row:span 2;
  border-radius:8px;
  background:var(--bg);
}
.featured-product b {
  font-size:18px;
  align-self:end;
  line-height:1.5;
}
.featured-product small {
  font-size:14px;
  color:var(--muted);
  align-self:start;
  margin-top:10px;
  line-height:1.6;
}
.slide-controls {
  grid-column:2;
  grid-row:1;
  display:flex;
  gap:4px;
  align-items:center;
}
.slide-dot {
  width:7px;
  height:7px;
  border:0;
  border-radius:50%;
  padding:0;
  background:var(--line);
}
.slide-dot[aria-pressed=true] {
  background:var(--accent);
}
.slide-pause {
  font-size:12px;
  padding:6px;
  border:0;
  background:transparent;
  color:var(--muted);
}
.shop-body {
  display:grid;
  gap:20px;
}
.block-head {
  display:flex;
  align-items:center;
  justify-content:space-between;
  gap:12px;
  margin-bottom:16px;
}
.block-head h2 {
  font-size:18px;
  font-weight:600;
  margin:0;
}
.muted,.block-head .muted {
  font-size:12px;
  color:var(--muted);
}
.product-grid {
  display:grid;
  grid-template-columns:repeat(auto-fill,180px);
  gap:18px;
  align-items:start;
}
.shortcuts {
  display:grid;
  grid-template-columns:repeat(3,1fr);
  border:1px solid var(--line);
  border-radius:9px;
  background:var(--surface);
  overflow:hidden;
  margin-bottom:24px;
}
.shortcuts button {
  display:flex;
  flex-direction:column;
  gap:6px;
  text-align:left;
  border:0;
  background:transparent;
  padding:18px 20px;
  color:var(--ink);
}
.shortcuts button+button {
  border-left:1px solid var(--line);
}
.shortcuts strong {
  font-size:14px;
}
.shortcuts small {
  font-size:11px;
  color:var(--muted);
}
.orders {
  min-width:0;
}
.order-filter {
  display:flex;
  gap:8px;
  align-items:center;
  font-size:12px;
}
.order-list {
  list-style:none;
  padding:0;
  margin:0;
  display:grid;
  gap:10px;
}
.order-link {
  width:100%;
  text-align:left;
  border:1px solid var(--line);
  border-radius:8px;
  background:var(--surface);
  padding:14px;
  color:var(--ink);
}
.row {
  display:flex;
  justify-content:space-between;
  align-items:center;
  gap:12px;
}
.row+.row {
  margin-top:12px;
}
.number {
  font-size:12px;
  overflow-wrap:anywhere;
}
.amount {
  font-size:18px;
}
.time {
  font-size:11px;
  color:var(--muted);
}
.empty-orders {
  font-size:13px;
  color:var(--muted);
}
.order-detail {
  margin-top:20px;
  border-top:1px solid var(--line);
  padding-top:16px;
}
.order-detail h3 {
  font-size:17px;
}
.trade-total {
  display:flex;
  flex-wrap:wrap;
  justify-content:space-between;
  align-items:center;
  gap:12px;
  margin-top:18px;
}
.trade-total strong {
  font-size:22px;
  color:var(--accent);
}
.trade-total button,.order-detail button,.pager button,.price-changes button,.add-selected {
  border:1px solid var(--line);
  border-radius:7px;
  padding:10px 14px;
  color:var(--ink);
  background:var(--surface);
}
.trade-total button:first-of-type,.add-selected {
  background:var(--accent);
  border-color:var(--accent);
  color:var(--accent-ink);
}
.fields {
  display:grid;
  gap:12px;
}
.fields label,.order-detail label {
  display:flex;
  flex-direction:column;
  gap:6px;
  font-size:13px;
}
input,select {
  max-width:100%;
  padding:9px 11px;
  border:1px solid var(--line);
  border-radius:6px;
  background:var(--surface);
  color:var(--ink);
}
.preview,.price-changes {
  font-size:13px;
  line-height:1.8;
  margin-top:16px;
  padding:14px;
  background:var(--bg);
  border-radius:8px;
}
.price-changes {
  color:var(--err);
}
.pager {
  display:flex;
  align-items:center;
  gap:12px;
  margin-top:18px;
  font-size:12px;
}
.pager button {
  padding:7px 12px;
}
.error {
  color:var(--err);
  font-size:13px;
}
.product-detail h2 {
  margin:0 0 10px;
  font-size:20px;
}
.product-detail p {
  font-size:13px;
  line-height:1.8;
}
.product-detail .meta {
  color:var(--muted);
}
.detail-images {
  display:flex;
  flex-wrap:wrap;
  gap:12px;
}
.detail-images img {
  width:180px;
  height:180px;
  object-fit:contain;
  background:var(--bg);
  border-radius:8px;
}
.spec-only .detail-images img {
  width:76px;
  height:76px;
}
.sku-options {
  display:grid;
  gap:10px;
  margin:20px 0;
}
.sku-options label {
  display:flex;
  align-items:center;
  flex-wrap:wrap;
  gap:9px;
  border:1px solid var(--line);
  border-radius:7px;
  padding:12px;
  font-size:13px;
}
.sku-options label:has(input:checked) {
  border-color:var(--accent);
  background:var(--accent-soft);
}
.sku-options input {
  accent-color:var(--accent);
}
.sku-options strong {
  color:var(--accent);
}
.sku-options small {
  color:var(--muted);
}
.quantity-picker {
  display:flex;
  align-items:center;
  gap:8px;
  font-size:13px;
  margin-bottom:12px;
}
.quantity-picker input {
  width:76px;
}
.sold-out-note {
  color:var(--err);
  font-size:13px;
}
button:disabled {
  opacity:.5;
}
button:focus-visible,input:focus-visible,select:focus-visible {
  outline:2px solid var(--accent);
  outline-offset:2px;
}
@media(max-width:700px) {
  .hero {
    align-items:flex-start;
    flex-direction:column;
    gap:14px;
  }
  .hero-art {
    max-width:100%;
    width:100%;
    flex-basis:auto;
    padding:16px;
  }
  .featured-product {
    grid-template-columns:112px minmax(0, 1fr);
    column-gap:14px;
  }
  .featured-product img {
    width:112px;
    height:112px;
  }
  .featured-product b {
    font-size:16px;
  }
  .featured-product small {
    font-size:12px;
  }
  .hero h1 {
    font-size:21px;
  }
  .product-grid {
    grid-template-columns:repeat(2,minmax(0,180px));
    gap:12px;
  }
  .shortcuts {
    grid-template-columns:1fr;
  }
  .shortcuts button+button {
    border-left:0;
    border-top:1px solid var(--line);
  }
  .block-head {
    flex-wrap:wrap;
  }
  .detail-images img {
    width:120px;
    height:120px;
  }
  .order-filter select {
    max-width:150px;
  }
}
</style>
