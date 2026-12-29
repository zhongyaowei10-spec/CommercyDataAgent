<script setup lang="ts">
import type { PublicProductCard } from '../shared/storefront-client';
import { yuan } from '../shared/trade-client';
import ShopIcon from './ShopIcon.vue';

defineProps<{ product?: PublicProductCard | null; loading: boolean; guest?: boolean }>();
defineEmits<{ detail: [id: number]; focusChange: [active: boolean] }>();
</script>

<template>
  <section class="hero" aria-label="本周精选" :class="{ scene: !product }">
    <img v-if="product" :src="product.primaryImageUrl" alt="">
    <div class="hero-copy">
      <span class="topic">{{ product ? '本周推荐' : '本周精选' }}</span>
      <component :is="guest ? 'h2' : 'h1'">
        <template v-if="product">{{ product.name }}</template>
        <template v-else>把家，住成<br>喜欢的样子。</template>
      </component>
      <template v-if="product">
        <span class="caption">{{ product.categoryName }} · {{ yuan(product.minPrice) }} 起</span>
        <button class="featured-product" :disabled="loading" :aria-label="'选购 ' + product.name"
          @focus="$emit('focusChange', true)" @blur="$emit('focusChange', false)"
          @click="$emit('detail', product.productId)">立即选购 <ShopIcon name="arrow" /></button>
      </template>
      <a v-else href="#catalog">立即选购 <ShopIcon name="arrow" /></a>
    </div>
    <slot />
  </section>
</template>

<style scoped>
.hero {
  position: relative;
  min-height: var(--banner);
  overflow: hidden;
  border-radius: 13px;
  background: #ebe5dc;
  container-type: inline-size;
}
.hero img {
  position: absolute;
  inset: 0 0 0 auto;
  width: 60%;
  height: 100%;
  object-fit: cover;
  object-position: center 68%;
  mask-image: linear-gradient(to right, transparent, black 43%);
}
/* 原型图集的上半幅是 2:1 场景。按容器高度兜底，避免露出下方商品图。 */
.scene::before {
  content: '';
  position: absolute;
  inset: 0 0 auto;
  height: 201%;
  background: url('./collection.png') 50% 28% / cover;
}
.scene .hero-copy { justify-content: flex-start; top: 12%; padding: 0 46% 0 7.4%; gap: 13px; }
.scene a { margin-top: 1cqw; }
.hero-copy {
  display: flex;
  position: absolute;
  inset: 0;
  padding: 0 47% 22px 7%;
  align-items: flex-start;
  justify-content: center;
  flex-direction: column;
  gap: 12px;
}
.topic { display: flex; align-items: center; gap: 8px; font-weight: 600; letter-spacing: 1px; }
.topic::before { content: ''; width: 25px; height: 2px; background: currentColor; }
h1, h2 { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; overflow-wrap: anywhere; margin: 0; font-size: clamp(28px,6cqw,43px); line-height: 1.2; letter-spacing: -.04em; font-weight: 600; }
.caption { max-width: 100%; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-size: 13px; }
button, a {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 10px 22px;
  border: 0;
  border-radius: 30px;
  background: var(--accent);
  color: var(--accent-ink);
  text-decoration: none;
  font-weight: 600;
}
button::after, a::after { content: ''; position: absolute; inset: 0; }
button:hover, a:hover { background: #26392d; }
svg { font-size: 19px; }
@media (max-width: 820px) {
  .hero { min-height: 0; aspect-ratio: 2.15; }
}
@media (max-width: 640px) {
  .hero { aspect-ratio: 1.78; }
  .scene .hero-copy { padding: 0 46% 0 6%; gap: 2.7cqw; }
  .scene a { margin-top: 0; }
  .hero-copy { gap: 2cqw; padding: 0 48% 15px 6%; }
  h1, h2 { font-size: 6.5cqw; }
  .topic, .caption { font-size: 11px; }
  .topic::before { width: 16px; }
  button, a { gap: 6px; font-size: 12px; padding: 6px 13px; }
  svg { font-size: 14px; }
}
</style>
