<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import ShopModal from './ShopModal.vue';
import ProductShelf from './ProductShelf.vue';
import Brand from '../shared/ui/Brand.vue';
import type { Session } from '../shared/session-client';
import type { PublicCategory, PublicProductCard, PublicProductDetail, PublicProductPage } from '../shared/storefront-client';
import { yuan, type OrderStatus, type OrderSummary } from '../shared/trade-client';
import ShopIcon from './ShopIcon.vue';

const props = defineProps<{
  page: PublicProductPage; viewed: PublicProductDetail | null; weekly?: PublicProductCard[];
  nickname?: string | null; orders?: OrderSummary[];
  session?: Session; cartCount?: number; categories: PublicCategory[];
  keyword: string; categoryId: number | null; loading: boolean;
}>();
const emit = defineEmits<{
  detail: [id: number]; add: [id: number]; move: [delta: number];
  'open-cart': []; 'open-orders': [status?: OrderStatus]; 'open-account': []; 'open-address': [];
  'sign-out': []; search: []; 'update:keyword': [value: string]; 'update:categoryId': [value: number | null];
}>();

const mode = ref<'home' | 'new' | 'budget'>('home');
const popup = ref<'浏览记录' | '本周推荐' | '全部商品分类' | '帮助中心' | null>(null);
const recent = ref<Pick<PublicProductCard, 'productId' | 'name' | 'primaryImageUrl'>[]>([]);
const states = [
  { key: 'PENDING_PAYMENT', icon: 'wallet', label: '待付款' },
  { key: 'PENDING_SHIPMENT', icon: 'box', label: '待发货' },
  { key: 'SHIPPED', icon: 'truck', label: '待收货' },
] as const;
const counts = computed(() => states.map(state => props.orders?.filter(o => o.status === state.key).length));

// 仅保留本次访问成功打开的商品，退出或刷新后清空。
watch(() => props.viewed, product => {
  if (!product) return;
  const { productId, name, imageUrls } = product;
  const others = recent.value.filter(item => item.productId !== productId);
  recent.value = [{ productId, name, primaryImageUrl: imageUrls[0] }, ...others].slice(0, 12);
});

function categoryIcon(name: string) {
  if (/家居|家具|收纳/.test(name)) return 'home';
  if (/数码|影音|电子/.test(name)) return 'headphones';
  if (/餐|厨|水具/.test(name)) return 'cup';
  if (/灯|照明/.test(name)) return 'lamp';
  if (/家纺|洗护/.test(name)) return 'bath';
  return 'bag';
}

function choose(id: number | null) {
  popup.value = null;
  mode.value = 'home';
  emit('update:categoryId', id);
  emit('search');
}

function navigate(next: typeof mode.value) {
  mode.value = next;
  if (next !== 'budget') {
    emit('update:keyword', '');
    emit('update:categoryId', null);
    emit('search');
  }
  if (next !== 'home') document.getElementById('catalog')?.scrollIntoView();
}

function showProduct(id: number) {
  popup.value = null;
  emit('detail', id);
}
</script>

<template>
  <div class="shop-shell" :class="{ guest: !session }">
    <div class="utility">
      <div class="wrap">
        <span><ShopIcon name="shield" /> 自营正品　|　全站免运费　|　未发货可申请整单退款</span>
        <nav aria-label="账户">
          <template v-if="session">
            <button class="who" @click="emit('open-account')">你好，{{ nickname || session.username }}</button>
            <button @click="emit('open-orders')">我的订单</button>
            <button @click="emit('open-address')">收货地址</button>
            <button @click="emit('open-account')">账户设置</button>
            <button @click="emit('sign-out')">退出登录</button>
          </template>
          <a v-else href="#shop-access">登录 / 注册</a>
          <button @click="popup = '帮助中心'">帮助中心</button>
        </nav>
      </div>
    </div>

    <header>
      <div class="masthead wrap">
        <Brand name="橙意集市" sub="自营 · 精选日常好物" tone="shop" />
        <form class="search" role="search" @submit.prevent="choose(categoryId)">
          <ShopIcon name="search" />
          <input type="search" placeholder="搜索商品名称或编码" :aria-label="session ? '搜索商品' : '游客搜索商品'"
            :maxlength="session ? undefined : 100" :value="keyword"
            @input="emit('update:keyword', ($event.target as HTMLInputElement).value)">
          <button type="submit" :disabled="loading">搜索</button>
        </form>
        <button v-if="session" class="cart" aria-label="购物车" @click="emit('open-cart')">
          <ShopIcon name="cart" />购物车
          <span v-if="cartCount" class="badge">{{ cartCount }}</span>
        </button>
        <a v-else class="cart" href="#shop-access"><ShopIcon name="bag" />登录后购买</a>
      </div>
      <nav class="menu wrap" aria-label="商城导航">
        <button class="all" aria-label="全部商品分类" @click="popup = '全部商品分类'">
          <ShopIcon name="menu" /><span>全部商品分类</span>
        </button>
        <button :aria-current="mode === 'home' && categoryId === null && !keyword.trim()" :disabled="loading"
          @click="navigate('home')">首页</button>
        <button :aria-current="mode === 'new'" :disabled="loading" @click="navigate('new')">新品上架</button>
        <button v-if="weekly?.length" @click="popup = '本周推荐'">本周推荐</button>
        <button :aria-current="mode === 'budget'" @click="navigate('budget')">
          {{ page.total > page.limit ? '本页百元好物' : '百元好物' }}
        </button>
        <button class="history" aria-label="浏览记录" @click="popup = '浏览记录'"><ShopIcon name="history" /><span>浏览记录</span></button>
      </nav>
    </header>

    <div class="body wrap">
      <nav class="categories" :aria-label="session ? '商品分类' : '游客商品分类'">
        <button v-for="category in categories" :key="category.id" :disabled="loading"
          :aria-pressed="category.id === categoryId" :title="category.name" @click="choose(category.id)">
          <ShopIcon :name="categoryIcon(category.name)" /><span>{{ category.name }}</span><ShopIcon name="next" />
        </button>
        <p v-if="!categories.length">暂无分类</p>
        <div v-if="categories.length < 4" class="services">
          <span><ShopIcon name="shield" />自营正品</span>
          <span><ShopIcon name="truck" />全站免运费</span>
          <button @click="popup = '帮助中心'"><ShopIcon name="box" />配送与售后<ShopIcon name="next" /></button>
        </div>
      </nav>
      <slot name="banner" />
      <aside v-if="session" class="shortcuts" aria-label="个人信息入口">
        <div class="greeting">
          <ShopIcon name="smile" />
          <div><strong>你好，{{ nickname || session.username }}</strong>
            <button @click="emit('open-account')">个人中心 <ShopIcon name="next" /></button>
          </div>
        </div>
        <div class="states">
          <button v-for="(state, index) in states" :key="state.key" :disabled="loading" :aria-label="state.label"
            @click="emit('open-orders', state.key)">
            <ShopIcon :name="state.icon" />{{ state.label }}
            <b v-if="counts[index]">{{ counts[index] }}</b>
          </button>
        </div>
        <div v-if="weekly?.length" class="picks">
          <div><b>本周好物</b><button @click="popup = '本周推荐'">更多 <ShopIcon name="next" /></button></div>
          <button v-for="(product, index) in weekly.slice(0, 2)" :key="product.productId" class="pick"
            :disabled="loading" @click="showProduct(product.productId)">
            <i>{{ index + 1 }}</i>
            <img :src="product.primaryImageUrl" alt="">
            <span>{{ product.name }}<b>{{ yuan(product.minPrice) }} 起</b></span>
          </button>
        </div>
        <div v-else class="picks">
          <b>购物服务</b>
          <p>全站免运费，未发货订单可申请整单退款。</p>
          <button @click="popup = '帮助中心'">配送与售后 <ShopIcon name="next" /></button>
        </div>
      </aside>
      <div v-else id="shop-access"><slot name="access" /></div>
      <div class="content">
        <ProductShelf :key="mode" :mode="mode" :page="page" :loading="loading" :guest="!session"
          :filtered="!!keyword.trim() || categoryId !== null" @detail="showProduct"
          @add="emit('add', $event)" @move="emit('move', $event)" />
        <slot />
      </div>
    </div>

    <footer class="footer">
      <div class="wrap legal">
        <span>© 2026 橙意集市　·　演示环境，数据为示例</span>
        <button @click="popup = '帮助中心'">购物与配送</button>
      </div>
    </footer>
    <ShopModal :open="!!popup" :title="popup || ''" compact @close="popup = null">
      <div v-if="popup === '全部商品分类'" class="popup-list">
        <button @click="choose(null)">全部分类</button>
        <button v-for="category in categories" :key="category.id" @click="choose(category.id)">
          <ShopIcon :name="categoryIcon(category.name)" />{{ category.name }}
        </button>
      </div>
      <div v-else-if="popup === '帮助中心'" class="help">
        <b>购物与配送</b>
        <p>全站免运费，无包邮门槛。演示环境使用模拟支付，不产生真实交易。</p>
        <b>售后与订单</b>
        <p>未发货订单可申请整单退款，审核通过后按原支付路径模拟退款。已发货与已完成订单不在自助退款范围内。</p>
        <p>登录后可在「我的订单」查看状态与退款进度。修改密码后全部既有会话失效，需要重新登录。</p>
      </div>
      <div v-else class="popup-list">
        <p v-if="popup === '浏览记录' && !recent.length">还没有浏览记录。</p>
        <button v-for="item in (popup === '浏览记录' ? recent : weekly)" :key="item.productId"
          :disabled="loading" @click="showProduct(item.productId)">
          <img :src="item.primaryImageUrl" alt="">{{ item.name }}<ShopIcon name="next" />
        </button>
      </div>
    </ShopModal>
  </div>
</template>

<style scoped>
.shop-shell {
  --gap: 16px;
  --rail: 206px;
  --banner: 310px;
  display: flex;
  flex-direction: column;
  min-height: 100dvh;
  font: 14px/1.5 var(--font-display);
}
.wrap { width: min(1200px,94%); margin-inline: auto; }
a { text-decoration: none; }
button { border: 0; background: transparent; color: inherit; padding: 0; }
button:not(:disabled):hover, a:hover { color: #20704a; }
button, .utility .wrap, .utility span, .utility nav, .masthead, .search, .cart, .menu,
.greeting, .states, .legal { display: flex; align-items: center; gap: 8px; }
.utility, header { border-bottom: 1px solid var(--line); }
.utility { color: var(--muted); font-size: 12px; }
.utility .wrap, .masthead, .states, .legal { justify-content: space-between; }
.utility .wrap { min-height: 33px; }
.utility nav { gap: 0; }
.utility nav > * + * { border-left: 1px solid var(--line); padding-left: 14px; margin-left: 14px; line-height: 1; }
.utility svg { font-size: 16px; }
.who, .greeting strong { display: block; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; max-width: 150px; }

header { background: var(--surface); }
.masthead { height: 80px; }
:deep(.brand .mark) { width: 47px; height: 47px; font-size: 25px; border-radius: 12px; }
:deep(.brand b) { font-size: 23px; font-weight: 700; letter-spacing: 1px; }
:deep(.brand small) { letter-spacing: 1.4px; margin-top: 4px; }
.search {
  width: 55%;
  height: 46px;
  border: 2px solid var(--ink);
  border-radius: 32px;
  padding: 3px 3px 3px 17px;
  gap: 11px;
}
.search:focus-within { box-shadow: 0 0 0 3px var(--accent-soft); }
.search input { flex: 1; min-width: 0; padding: 0; border: 0; outline: 0; height: 100%; }
.search svg { color: var(--muted); }
.masthead svg, .all svg { font-size: 19px; }
.search button, .menu .all {
  background: var(--accent);
  color: var(--accent-ink);
  font-weight: 600;
  border-radius: 32px;
}
.search button { justify-content: center; height: 100%; width: 90px; letter-spacing: 2px; }
.search button:hover, .menu .all:hover { background: #26392d; color: white; }
.cart { border: 1px solid var(--ink); height: 44px; padding: 0 21px; border-radius: 32px; font-weight: 600; }
.badge { background: var(--accent-soft); padding: 2px 7px; border-radius: 20px; font-size: 12px; }
.menu { height: 44px; font-size: 15px; gap: clamp(24px, 3.4vw, 50px); }
.menu button { height: 100%; flex-shrink: 0; }
.menu .all { width: var(--rail); border-radius: 10px 10px 0 0; padding-left: 22px; gap: 14px; }
.menu [aria-current=true] { font-weight: 700; box-shadow: inset 0 -3px; }
.history { margin-left: auto; font-size: 13px; color: var(--muted); }
.history svg { font-size: 16px; }
.body {
  display: grid;
  grid-template-columns: var(--rail) minmax(0,1fr) 238px;
  gap: 0 var(--gap);
  margin-top: var(--gap);
}
.content { grid-column: 1 / -1; min-width: 0; }
.shortcuts, .categories {
  border: 1px solid var(--line);
  border-radius: 13px;
  background: var(--surface);
}
.categories {
  margin-top: calc(-1 * var(--gap) - 1px);
  border-radius: 0 0 13px 13px;
  display: flex;
  flex-direction: column;
  padding: 6px 0;
  overflow: auto;
  scrollbar-width: thin;
  height: calc(var(--banner) + var(--gap) + 1px);
}
.categories button { flex: 0 0 clamp(44px,16.66%,52px); padding: 0 20px; gap: 15px; }
.categories button:hover, .categories [aria-pressed=true] { background: #eafbf0; }
.categories span, .pick span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.categories svg { flex: none; font-size: 20px; }
.categories svg:last-child { margin-left: auto; font-size: 14px; color: #85877e; }
.categories p { margin: auto; color: var(--muted); }
.services { margin-top: auto; padding-top: 6px; border-top: 1px solid var(--line); color: var(--muted); font-size: 13px; }
.services span, .services button { display: flex; width: 100%; align-items: center; gap: 15px; padding: 0 20px; height: 44px; }
.shortcuts { display: flex; flex-direction: column; justify-content: space-between; padding: 14px 17px 10px; }
.greeting { gap: 12px; font-size: 16px; }
.greeting > svg { width: 46px; height: 46px; padding: 7px; background: var(--accent-soft); border-radius: 50%; }
.greeting button, .picks > div button { font-size: 12px; color: var(--muted); gap: 2px; }
.states { padding: 2px 6px 5px; }
.states button { flex-direction: column; font-size: 12px; gap: 6px; position: relative; }
.states svg { font-size: 22px; }
.states b { position: absolute; top: -6px; right: -3px; min-width: 16px; border-radius: 12px; background: var(--accent-soft); font-size: 11px; }
.picks { border-top: 1px solid var(--line); padding-top: 13px; min-height: 151px; }
.picks > div { display: flex; justify-content: space-between; font-size: 15px; }
.pick { font-size: 13px; text-align: left; margin-top: 10px; gap: 10px; width: 100%; }
.pick i { font-size: 16px; font-weight: bold; }
.pick b { display: block; margin-top: 2px; }
.pick img, .popup-list img { width: 47px; height: 47px; border-radius: 7px; object-fit: cover; flex: none; }
.popup-list { display: grid; gap: 10px; }
.popup-list button { padding-block: 6px; text-align: left; overflow-wrap: anywhere; min-width: 0; }
.popup-list svg:last-child { margin-left: auto; flex: none; }
.help { font-size: 14px; line-height: 1.8; }
.footer { margin-top: auto; border-top: 1px solid var(--line); background: var(--surface); padding: 24px 0; font-size: 12px; color: var(--muted); }
.legal { flex-wrap: wrap; }
@media (max-width: 1050px) {
  .shop-shell { --gap: 12px; --rail: 180px; }
  .shortcuts, .utility span, .who { display: none; }
  .utility nav { width: 100%; justify-content: flex-end; }
  .body { grid-template-columns: var(--rail) minmax(0,1fr); }
  .guest .body { grid-template-columns: minmax(0,1fr) 238px; }
  .guest .categories { display: none; }
  .guest .menu .all { width: auto; border-radius: 22px; padding: 0 16px; gap: 8px; height: 34px; }
  .search { width: 48%; }
}
@media (max-width: 820px) {
  .guest .body, .body { grid-template-columns: minmax(0,1fr); }
  .categories { display: none; }
  .menu .all { width: auto; border-radius: 22px; padding: 0 16px; gap: 8px; height: 34px; }
  #shop-access { order: 1; margin: 0 auto 24px; width: min(420px,100%); }
  .masthead { flex-wrap: wrap; height: auto; padding: 13px 0; row-gap: 12px; }
  .search { order: 3; width: 100%; height: 41px; padding-left: 12px; }
  .search button { width: 70px; }
}
@media (max-width: 640px) {
  .utility nav { justify-content: space-between; gap: 4px; }
  .utility nav > * + * { border: 0; margin: 0; padding: 0; }
  :deep(.brand small) { display: none; }
  :deep(.brand .mark) { width: 39px; height: 39px; font-size: 21px; }
  :deep(.brand b) { font-size: 20px; }
  .cart { padding: 0 12px; height: 35px; font-size: 13px; gap: 6px; }
  .menu { height: 37px; font-size: 13px; }
  .menu { justify-content: space-between; gap: 3px; font-size: clamp(11px,3.3vw,13px); }
  .menu .all, .guest .menu .all { width: 34px; height: 29px; justify-content: center; padding: 0; }
  .menu .all span, .history span { display: none; }
  .history { margin: 0; }
  .all svg { font-size: 16px; }
}
</style>
