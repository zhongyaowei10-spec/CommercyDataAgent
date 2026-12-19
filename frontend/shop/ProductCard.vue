<script setup lang="ts">
import { computed } from 'vue';
import { yuan, type Sku } from '../shared/trade-client';

const props = defineProps<{ sku: Sku; quantity: number; disabled: boolean }>();
const emit = defineEmits<{ 'update:quantity': [value: number]; add: [] }>();

const shape = computed(() => props.sku.skuId % 4);
const tint = computed(() => ['#f4f4ef', '#f7f7f2', '#eef2ee', '#f4f4f0'][shape.value]);
const tag = computed(() => (props.sku.skuId % 3 === 0 ? '限时直降' : props.sku.skuId % 3 === 1 ? '新品' : ''));

function setQuantity(value: number) {
  const next = Number.isFinite(value) ? Math.floor(value) : 0;
  emit('update:quantity', Math.max(0, Math.min(props.sku.availableQuantity, next)));
}
</script>

<template>
  <article class="card">
    <div class="art" :style="{ background: tint }">
      <span v-if="tag" class="tag">{{ tag }}</span>
      <svg v-if="shape === 0" viewBox="0 0 120 120" aria-hidden="true">
        <path d="M34 52h52M38 52v44M82 52v44M38 74h44M34 40h52M40 40v-8h40v8" />
      </svg>
      <svg v-else-if="shape === 1" viewBox="0 0 120 120" aria-hidden="true">
        <path d="M40 96h40M60 40v44M40 44h40l8 22H32zM38 96h44" />
      </svg>
      <svg v-else-if="shape === 2" viewBox="0 0 120 120" aria-hidden="true">
        <path d="M38 78V58a22 22 0 0 1 44 0v20M32 78h14v14H32zM74 78h14v14H74z" />
      </svg>
      <svg v-else viewBox="0 0 120 120" a ria-hidden="true">
        <rect x="42" y="30" width="36" height="62" rx="10" />
        <circle cx="60" cy="82" r="5" />
        <path d="M52 44h16" />
      </svg>
    </div>

    <div class="body">
      <h3>{{ sku.name }}</h3>
      <p class="meta">{{ sku.categoryName }} · {{ sku.skuCode }}</p>
      <div class="price-row">
        <strong class="price">{{ yuan(sku.unitPrice) }}</strong>
        <span class="stock">可售 {{ sku.availableQuantity }} 件</span>
      </div>

      <div class="buy">
        <div class="stepper">
          <button type="button" :disabled="disabled || quantity <= 0"
            :aria-label="`减少 ${sku.name} 数量`" @click="setQuantity(quantity - 1)">−</button>
          <input type="number" min="0" :max="sku.availableQuantity" :value="quantity"
            :aria-label="`${sku.name} 数量`" :disabled="disabled"
            @input="setQuantity(Number(($event.target as HTMLInputElement).value))">
          <button type="button" :disabled="disabled || quantity >= sku.availableQuantity"
            :aria-label="`增加 ${sku.name} 数量`" @click="setQuantity(quantity + 1)">+</button>
        </div>
        <button type="button" class="add" :disabled="disabled || sku.availableQuantity === 0"
          :aria-label="`${sku.name} 加入购物车`" @click="emit('add')">
          加入购物车
        </button>
      </div>
    </div>
  </article>
</template>

<style scoped>
.card {
  display: flex;
  flex-direction: column;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  overflow: hidden;
  transition: box-shadow .18s ease;
}

.card:hover {
  box-shadow: var(--shadow-card);
}

.art {
  position: relative;
  display: grid;
  place-items: center;
  aspect-ratio: 1 / .78;
  border-bottom: 1px solid var(--line);
}

.art svg {
  width: 46%;
  max-width: 148px;
  fill: none;
  stroke: #1c1c1c;
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.tag {
  position: absolute;
  top: 12px;
  left: 12px;
  padding: 3px 11px;
  font-size: 11px;
  font-weight: 500;
  letter-spacing: .04em;
  color: #000;
  background: var(--accent-soft);
  border-radius: var(--radius-pill);
}

.body {
  display: flex;
  flex-direction: column;
  flex: 1;
  gap: 6px;
  padding: 16px 16px 18px;
}

h3 {
  margin: 0;
  font-family: var(--font-sans);
  font-size: 15px;
  line-height: 1.45;
  font-weight: 500;
  letter-spacing: 0;
}

.meta {
  margin: 0;
  font-size: 12px;
  color: var(--muted);
}

.price-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  margin-top: auto;
  padding-top: 4px;
}

.price {
  font-size: 17px;
  font-weight: 600;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.stock {
  font-size: 11.5px;
  color: var(--muted);
}

.buy {
  display: flex;
  gap: 8px;
  margin-top: 6px;
}

.stepper {
  display: flex;
  align-items: center;
  height: 38px;
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  overflow: hidden;
  flex: none;
}

.stepper button {
  width: 28px;
  height: 100%;
  font-size: 15px;
  color: var(--ink);
  background: transparent;
  border: 0;
}

.stepper button:disabled {
  color: #c9c0b5;
}

.stepper input {
  width: 40px;
  height: 100%;
  padding: 0;
  font-size: 13px;
  text-align: center;
  color: var(--ink);
  border: 0;
  border-inline: 1px solid var(--line);
  -moz-appearance: textfield;
  appearance: textfield;
}

.stepper input::-webkit-inner-spin-button,
.stepper input::-webkit-outer-spin-button {
  margin: 0;
  -webkit-appearance: none;
}

.add {
  flex: 1;
  height: 38px;
  font-size: 13px;
  font-weight: 500;
  letter-spacing: .02em;
  color: var(--accent-ink);
  background: var(--accent);
  border: 1px solid var(--accent);
  border-radius: var(--radius-pill);
  transition: opacity .15s;
}

.add:hover:not(:disabled) {
  opacity: .86;
}

.add:disabled {
  color: var(--muted);
  background: var(--bg);
  border-color: var(--line);
}
</style>
