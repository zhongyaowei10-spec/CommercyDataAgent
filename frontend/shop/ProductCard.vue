<script setup lang="ts">
import ShopIcon from './ShopIcon.vue';
import { yuan } from '../shared/trade-client';
import type { PublicProductCard } from '../shared/storefront-client';
defineProps<{ product: PublicProductCard; disabled: boolean; guest?: boolean }>();
defineEmits<{ detail: []; add: [] }>();
</script>
<template>
  <article class="product-card">
    <button type="button" class="detail-hit" :aria-label="`查看 ${product.name} 详情`" :disabled="disabled" @click="$emit('detail')"></button>
    <div class="art"><img :src="product.primaryImageUrl" :alt="product.name" loading="lazy"></div>
    <div class="summary">
      <span class="name" :title="product.name">{{ product.name }}</span>
      <span class="card-meta">{{ product.categoryName }} · {{ product.availableQuantity === 0 ? '售罄' : '可售' }}</span>
      <div class="price-row">
        <strong>{{ yuan(product.minPrice) }} <small>起</small></strong>
        <button v-if="!guest" type="button" class="quick-add" :disabled="disabled || product.availableQuantity === 0"
          :aria-label="`${product.name} 加入购物车，选择规格`" title="选择商品规格" @click="$emit('add')"><ShopIcon name="cart" /></button>
      </div>
    </div>
  </article>
</template>
<style scoped>
.product-card {
  position: relative;
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--line);
  background: var(--surface);
  border-radius: 13px;
}
.product-card:hover, .product-card:focus-within { border-color: var(--muted); }
.detail-hit { position: absolute; inset: 0; width: 100%; border: 0; background: transparent; }
.detail-hit:focus-visible { outline-offset: -3px; border-radius: inherit; }
.art { width: 100%; aspect-ratio: 1; background: #f3f2ed; }
.art img { width: 100%; height: 100%; object-fit: cover; object-position: center 72%; display: block; }
.summary { min-width: 0; padding: 10px 14px; }
.name, .card-meta { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.name { font-size: 15px; font-weight: 600; }
.card-meta { font-size: 12px; margin: 3px 0 6px; color: var(--muted); }
.price-row { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 4px; }
strong { font-size: 20px; letter-spacing: -.4px; overflow-wrap: anywhere; }
small { font-size: 12px; font-weight: 400; }
.quick-add {
  position: relative;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 0;
  width: 32px;
  height: 32px;
  color: var(--accent-ink);
  background: var(--accent);
  font-size: 17px;
}
.quick-add:hover:not(:disabled) { color: var(--ink); background: var(--accent-soft); }
.quick-add:disabled { opacity: .45; }
@media (max-width: 640px) {
  .summary { padding: 10px; }
  .name { font-size: 14px; }
  strong { font-size: 17px; }
  .quick-add { width: 29px; height: 29px; }
}
</style>
