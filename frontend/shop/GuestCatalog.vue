<script setup lang="ts">
import { onMounted, ref } from 'vue';
import ProductCard from './ProductCard.vue';
import ShopModal from './ShopModal.vue';
import { yuan } from '../shared/trade-client';
import { createStorefrontClient, type PublicCategory, type PublicProductCard,
  type PublicProductDetail, type PublicProductPage } from '../shared/storefront-client';

const storefront = createStorefrontClient();
const categories = ref<PublicCategory[]>([]);
const keyword = ref('');
const categoryId = ref<number | null>(null);
const page = ref<PublicProductPage>({ items: [], total: 0, offset: 0, limit: 12 });
const selected = ref<PublicProductDetail | null>(null);
const error = ref('');
const loading = ref(false);

async function load() {
  loading.value = true;
  error.value = '';
  try {
    page.value = await storefront.products(keyword.value, categoryId.value, page.value.offset, page.value.limit);
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '商品目录暂不可用。';
  } finally {
    loading.value = false;
  }
}

async function search() {
  page.value.offset = 0;
  await load();
}

function chooseCategory(id: number | null) {
  categoryId.value = id;
  void search();
}

async function openDetail(productId: number) {
  error.value = '';
  try {
    selected.value = await storefront.detail(productId);
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '商品详情暂不可用。';
  }
}

function move(delta: number) {
  const next = page.value.offset + delta * page.value.limit;
  if (next < 0 || next >= page.value.total) return;
  page.value.offset = next;
  void load();
}

const returnTo = encodeURIComponent(window.location.pathname + window.location.search + '#catalog');

onMounted(async () => {
  try {
    categories.value = await storefront.categories();
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '分类暂不可用。';
  }
  await load();
});
</script>

<template>
  <section class="guest-catalog" aria-label="游客商品目录">
    <header>
      <h2>先逛逛商品</h2>
      <p>无需登录即可查看真实分类、价格与可售状态；登录后才能购买。</p>
    </header>
    <form class="filters" @submit.prevent="search">
      <input v-model.trim="keyword" type="search" aria-label="游客搜索商品" placeholder="搜索商品名称或编码" maxlength="100">
      <button type="submit">搜索</button>
    </form>
    <nav class="categories" aria-label="游客商品分类">
      <button type="button" :class="{ active: categoryId === null }" @click="chooseCategory(null)">全部分类</button>
      <button v-for="category in categories" :key="category.id" type="button"
        :class="{ active: categoryId === category.id }" @click="chooseCategory(category.id)">{{ category.name }}</button>
    </nav>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div class="cards">
      <ProductCard v-for="item in page.items" :key="item.productId" :product="item" :disabled="loading" guest @detail="openDetail(item.productId)" />
    </div>
    <p v-if="!loading && !page.items.length" class="empty">没有符合条件的商品。</p>
    <div v-if="page.total > page.limit" class="pager">
      <button type="button" :disabled="loading || page.offset === 0" @click="move(-1)">上一页</button>
      <span>共 {{ page.total }} 件商品</span>
      <button type="button" :disabled="loading || page.offset + page.limit >= page.total" @click="move(1)">下一页</button>
    </div>
    <ShopModal :open="selected !== null" title="游客商品详情" @close="selected = null">
    <section v-if="selected" class="detail">
      <h3>{{ selected.name }}</h3>
      <p>{{ selected.categoryName }} · {{ selected.description || '暂无商品描述。' }}</p>
      <img v-for="url in selected.imageUrls" :key="url" :src="url" :alt="selected.name">
      <ul>
        <li v-for="sku in selected.skus" :key="sku.skuId">
          {{ sku.name }} {{ sku.specification }} · {{ yuan(sku.unitPrice) }} ·
          {{ sku.soldOut ? '售罄' : `可售 ${sku.availableQuantity} 件` }}
        </li>
      </ul>
      <a class="login" :href="'/shop/index.html?return=' + returnTo">登录后购买</a>
    </section>
    </ShopModal>
  </section>
</template>

<style scoped>
.guest-catalog { width: calc(100% - 64px); max-width: none; margin: 0 auto 24px; padding: 18px; background: var(--surface);
  border: 1px solid var(--line); border-radius: var(--radius-md); }
h2 { margin: 0 0 6px; font-size: 20px; } header p { margin: 0 0 12px; font-size: 12px; color: var(--muted); }
.filters { display: flex; gap: 8px; }
.filters input { flex: 1; min-width: 0; padding: 8px; border: 1px solid var(--line); border-radius: var(--radius-pill); }
.filters button, .categories button, .cards button, .pager button { cursor: pointer; padding: 6px 12px;
  border: 1px solid var(--line); border-radius: var(--radius-pill); background: var(--bg); color: var(--ink); }
.categories { display: flex; flex-wrap: wrap; gap: 6px; margin: 10px 0; }
.categories button.active { background: var(--ink); color: #fff; }
.cards { display: grid; grid-template-columns: repeat(auto-fill, 180px); gap: 12px; }
.cards article { display: grid; gap: 6px; padding: 10px; border: 1px solid var(--line); border-radius: var(--radius-sm); }
.cards img { width: 100%; aspect-ratio: 4/3; object-fit: cover; }
.cards h3 { margin: 0; font-size: 14px; } .cards p { margin: 0; font-size: 12px; color: var(--muted); }
.empty, .error { font-size: 13px; color: var(--muted); } .error { color: var(--err); }
.pager { display: flex; gap: 12px; align-items: center; margin-top: 12px; font-size: 12px; }
.detail { font-size:13px; line-height:1.8; }
.detail .close { float: right; } .detail img { width: 100px; height: 75px; object-fit: cover; margin-right: 6px; }
.detail ul { padding-left: 18px; font-size: 12px; } .detail .login { display: inline-block; margin-top: 8px;
  padding: 8px 16px; color: var(--accent-ink); background: var(--accent); border-radius: var(--radius-pill);
  text-decoration: none; }
@media(max-width:700px){.guest-catalog{width:calc(100% - 36px)}.cards{grid-template-columns:repeat(2,minmax(0,180px))}}
</style>
