<script setup lang="ts">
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
          :aria-label="`${product.name} 选择规格`" title="选择商品规格" @click="$emit('add')">+</button>
      </div>
    </div>
  </article>
</template>
<style scoped>
.product-card {
  position:relative;
  min-width:0;
  overflow:hidden;
  border:1px solid var(--line);
  border-radius:9px;
  background:var(--surface);
}
.detail-hit {
  position:absolute;
  inset:0;
  z-index:1;
  width:100%;
  height:100%;
  padding:0;
  border:0;
  border-radius:inherit;
  background:transparent;
}
.detail-hit:focus-visible {
  outline:3px solid var(--accent);
  outline-offset:-3px;
}
.product-card:hover {
  border-color:#dca487;
}
.art {
  position:relative;
  aspect-ratio:1;
  background:#f1f3f5;
}
.art img {
  position:absolute;
  inset:0;
  width:100%;
  height:100%;
  object-fit:contain;
  padding:10px;
}
.summary {
  padding:10px 12px;
  display:flex;
  flex-direction:column;
  gap:5px;
}
.name {
  font-size:14px;
  line-height:1.45;
  white-space:nowrap;
  overflow:hidden;
  text-overflow:ellipsis;
}
.card-meta {
  font-size:11px;
  color:var(--muted);
}
.price-row strong small {
  font-size:11px;
  font-weight:400;
}
.price-row {
  display:flex;
  align-items:center;
  justify-content:space-between;
  gap:6px;
  min-height:28px;
}
.price-row strong {
  font-size:18px;
  color:var(--accent);
  font-variant-numeric:tabular-nums;
}
.quick-add {
  position:relative;
  z-index:2;
  flex-shrink:0;
  display:grid;
  place-items:center;
  width:28px;
  height:28px;
  padding:0;
  border:1px solid #edc2ac;
  border-radius:7px;
  background:var(--accent-soft);
  color:var(--accent);
  font-size:22px;
}
.quick-add:disabled {
  opacity:.45;
}
.quick-add:focus-visible {
  outline:2px solid var(--accent);
  outline-offset:2px;
}
@media(max-width:700px) {
  .summary {
    padding:9px 10px;
  }
  .name {
    font-size:13px;
  }
  .art img {
    padding:8px;
  }
}
</style>
