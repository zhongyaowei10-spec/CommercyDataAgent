<script setup lang="ts">
import { onMounted, ref } from 'vue';
import ShopShell from './ShopShell.vue';
import ShopBanner from './ShopBanner.vue';
import ShopModal from './ShopModal.vue';
import { yuan } from '../shared/trade-client';
import { useFrontendRequest } from '../shared/frontend-request';
import { createStorefrontClient, type PublicCategory,
  type PublicProductDetail, type PublicProductPage } from '../shared/storefront-client';

const storefront = createStorefrontClient(useFrontendRequest());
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
    <ShopShell :page="page" :viewed="selected" @detail="openDetail" @move="move"
      :categories="categories" v-model:keyword="keyword" v-model:category-id="categoryId"
      :loading="loading" @search="search">
      <template #banner>
        <ShopBanner :loading="loading" guest />
      </template>
      <template #access><slot /></template>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </ShopShell>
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
.error { color: var(--err); }
.detail { font-size:13px; line-height:1.8; }
.detail .close { float: right; } .detail img { width: 100px; height: 75px; object-fit: cover; margin-right: 6px; }
.detail ul { padding-left: 18px; font-size: 12px; } .detail .login { display: inline-block; margin-top: 8px;
  padding: 8px 16px; color: var(--accent-ink); background: var(--accent); border-radius: var(--radius-pill);
  text-decoration: none; }
</style>
