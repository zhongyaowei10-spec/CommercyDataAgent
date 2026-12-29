<script setup lang="ts">
import { computed, ref } from 'vue';
import ShopIcon from './ShopIcon.vue';
import type { PublicProductPage } from '../shared/storefront-client';
import ProductCard from './ProductCard.vue';

const props = defineProps<{ mode: 'home' | 'new' | 'budget'; page: PublicProductPage; loading: boolean; guest?: boolean; filtered: boolean }>();
defineEmits<{ detail: [id: number]; add: [id: number]; move: [delta: number] }>();

const sort = ref<'default' | 'available' | 'asc' | 'desc'>('default');
const paginated = computed(() => props.page.total > props.page.limit);
const products = computed(() => {
  const items = props.mode === 'budget'
    ? props.page.items.filter(product => product.minPrice <= 100)
    : [...props.page.items];
  if (sort.value === 'available') {
    return items.sort((a, b) => Number(b.availableQuantity > 0) - Number(a.availableQuantity > 0));
  }
  if (sort.value === 'asc') return items.sort((a, b) => a.minPrice - b.minPrice);
  if (sort.value === 'desc') return items.sort((a, b) => b.minPrice - a.minPrice);
  return items;
});
const heading = computed(() => {
  if (props.mode === 'budget') return paginated.value ? '本页百元好物' : '百元好物';
  if (props.mode === 'new') return '新品上架';
  return props.filtered ? '筛选结果' : '精选好物';
});
</script>

<template>
  <section id="catalog" :aria-label="guest ? '浏览商品' : '选购商品'">
    <div class="heading">
      <h2>{{ heading }}</h2>
      <span class="total">共 {{ mode === 'budget' ? products.length : page.total }} 件商品</span>
      <div class="sort" role="group" aria-label="商品排序">
        <span v-if="paginated">本页排序</span>
        <button :aria-pressed="sort === 'default'" @click="sort = 'default'">综合</button>
        <button :aria-pressed="sort === 'available'" @click="sort = 'available'">有货优先</button>
        <button :aria-pressed="sort === 'asc' || sort === 'desc'" @click="sort = sort === 'asc' ? 'desc' : 'asc'">
          价格<ShopIcon :name="sort === 'asc' ? 'up' : sort === 'desc' ? 'down' : 'sort'" />
        </button>
      </div>
    </div>
    <div class="product-grid">
      <ProductCard v-for="product in products" :key="product.productId" :product="product"
        :disabled="loading" :guest="guest" @detail="$emit('detail', product.productId)"
        @add="$emit('add', product.productId)" />
    </div>
    <p v-if="!products.length" class="muted" role="status">
      {{ loading ? '正在加载商品…' : mode === 'budget' ? '本页暂无起售价不超过 100 元的商品。' : filtered ? '没有符合条件的商品，请调整搜索或分类。' : '商品暂时不可用。' }}
    </p>
    <div v-if="page.total > page.limit" class="pager">
      <button :disabled="loading || page.offset === 0" @click="$emit('move', -1)">上一页</button>
      <span>第 {{ Math.floor(page.offset / page.limit) + 1 }} / {{ Math.ceil(page.total / page.limit) }} 页</span>
      <button :disabled="loading || page.offset + page.limit >= page.total" @click="$emit('move', 1)">下一页</button>
    </div>
  </section>
</template>

<style scoped>
#catalog { scroll-margin-top: 16px; padding: 19px 0 36px; }
.heading, .pager { display: flex; align-items: center; gap: 12px; font-size: 12px; color: var(--muted); }
.heading { flex-wrap: wrap; margin-bottom: 12px; }
.sort { margin-left: auto; display: flex; align-items: center; gap: 24px; }
.sort button { display: flex; gap: 3px; align-items: center; padding: 0; font-size: 13px; background: none; color: inherit; border: 0; }
.sort button[aria-pressed=true] { color: var(--ink); font-weight: bold; }
.heading h2 {
  font-size: 23px;
  color: var(--ink);
  font-weight: 700;
  margin: 0;
  line-height: 1.4;
  background: linear-gradient(transparent 68%,var(--accent-soft) 68%);
}
.product-grid { display: grid; grid-template-columns: repeat(5,minmax(0,1fr)); gap: 20px var(--gap); }
.pager { margin-top: 20px; justify-content: center; }
.pager button { border: 1px solid var(--line); border-radius: 20px; padding: 7px 14px; background: var(--surface); }
.pager button:disabled { opacity: .5; }
@media (max-width: 1050px) {
  .product-grid { grid-template-columns: repeat(4,minmax(0,1fr)); }
}
@media (max-width: 820px) {
  .product-grid { grid-template-columns: repeat(3,minmax(0,1fr)); }
}
@media (max-width: 640px) {
  .product-grid { grid-template-columns: repeat(2,minmax(0,1fr)); gap: 10px; }
  .heading h2 { font-size: 19px; }
  .sort { gap: 12px; }
  .sort button { font-size: 12px; }
  .total { display: none; }
}
</style>
