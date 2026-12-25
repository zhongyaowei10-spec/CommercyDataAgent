<script setup lang="ts">
import { nextTick, ref, watch } from 'vue';
import { yuan } from '../trade-client';

export type CartLine = {
  id: number;
  skuId: number;
  name: string;
  unitPrice: number;
  currentUnitPrice: number;
  quantity: number;
  available: number;
  selected: boolean;
  revision: number;
  issue: string | null;
};

const props = defineProps<{ open: boolean; lines: CartLine[]; total: number }>();
const emit = defineEmits<{
  close: [];
  update: [value: { id: number; skuId: number; quantity: number; revision: number }];
  toggle: [value: { id: number; selected: boolean; revision: number }];
  remove: [value: { id: number; revision: number }];
  checkout: [];
}>();

const issueText: Record<string, string> = {
  UNAVAILABLE: '已下架，请移除',
  OUT_OF_STOCK: '当前售罄',
  PRICE_CHANGED: '价格已变化，需重新确认',
};

const closeButton = ref<HTMLButtonElement | null>(null);
let restoreFocus: HTMLElement | null = null;

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && props.open) {
    event.stopPropagation();
    emit('close');
  }
}

watch(() => props.open, async (open) => {
  if (open) {
    restoreFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    document.addEventListener('keydown', onKeydown);
    await nextTick();
    closeButton.value?.focus();
  } else {
    document.removeEventListener('keydown', onKeydown);
    restoreFocus?.focus();
    restoreFocus = null;
  }
});

function change(line: CartLine, delta: number) {
  const ceiling = Math.max(1, line.available);
  const quantity = Math.max(1, Math.min(ceiling, line.quantity + delta));
  if (quantity !== line.quantity) {
    emit('update', { id: line.id, skuId: line.skuId, quantity, revision: line.revision });
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="drawer">
      <div v-if="open" class="scrim" @click.self="emit('close')">
        <aside class="drawer" role="dialog" aria-modal="true" aria-label="购物车">
          <header>
            <h2>购物车 <small>{{ lines.length }} 件</small></h2>
            <button ref="closeButton" type="button" class="close" aria-label="关闭购物车" @click="emit('close')">✕</button>
          </header>

          <div v-if="!lines.length" class="empty">
            <p>购物车还是空的</p>
            <span>去挑一件喜欢的东西吧</span>
          </div>

          <ul v-else class="lines">
            <li v-for="line in lines" :key="line.id">
              <div class="line-main">
                <label class="pick"><input type="checkbox" :checked="line.selected"
                  :aria-label="`选择 ${line.name}`" @change="emit('toggle', { id: line.id, selected: !line.selected, revision: line.revision })">
                  <b>{{ line.name }}</b></label>
                <span class="muted">{{ yuan(line.unitPrice) }}</span>
              </div>
              <p v-if="line.issue" class="issue" role="status">{{ issueText[line.issue] ?? line.issue }}
                <span v-if="line.issue === 'PRICE_CHANGED'">（当前 {{ yuan(line.currentUnitPrice) }}）</span></p>
              <div class="line-side">
                <div class="stepper">
                  <button type="button" :aria-label="`减少 ${line.name} 数量`" :disabled="line.quantity <= 1"
                    @click="change(line, -1)">−</button>
                  <span class="num">{{ line.quantity }}</span>
                  <button type="button" :aria-label="`增加 ${line.name} 数量`" :disabled="line.quantity >= line.available"
                    @click="change(line, 1)">+</button>
                </div>
                <b class="num">{{ yuan(line.unitPrice * line.quantity) }}</b>
                <button type="button" class="remove" :aria-label="`移除 ${line.name}`"
                  @click="emit('remove', { id: line.id, revision: line.revision })">移除</button>
              </div>
            </li>
          </ul>

          <footer>
            <div class="sum">
              <span>合计（不含运费）</span>
              <b class="num">{{ yuan(total) }}</b>
            </div>
            <button type="button" class="checkout" :disabled="!lines.length" @click="emit('checkout')">去结算</button>
          </footer>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.scrim {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: flex;
  justify-content: flex-end;
  background: rgba(0, 0, 0, .32);
  backdrop-filter: blur(2px);
}

.drawer {
  width: min(396px, 92vw);
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--surface);
  border-left: 1px solid var(--line);
  box-shadow: -18px 0 50px rgba(0, 0, 0, .12);
}

header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 20px 22px;
  border-bottom: 1px solid var(--line);
}

h2 {
  margin: 0;
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: 330;
  letter-spacing: .02em;
}

h2 small {
  margin-left: 6px;
  font-size: 12px;
  font-weight: 400;
  color: var(--muted);
}

.close {
  width: 32px;
  height: 32px;
  font-size: 14px;
  color: var(--muted);
  background: transparent;
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
}

.empty {
  flex: 1;
  display: grid;
  align-content: center;
  justify-items: center;
  gap: 6px;
  color: var(--muted);
}

.empty p {
  margin: 0;
  font-size: 14px;
  color: var(--ink);
}

.empty span {
  font-size: 12.5px;
}

.lines {
  flex: 1;
  margin: 0;
  padding: 6px 22px;
  list-style: none;
  overflow-y: auto;
}

.lines li {
  display: grid;
  gap: 10px;
  padding: 18px 0;
  border-bottom: 1px solid var(--line);
}

.line-main {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  font-size: 13.5px;
}

.line-main b {
  font-weight: 600;
}

.pick { display: inline-flex; align-items: center; gap: 8px; cursor: pointer; }
.pick input { width: auto; }
.issue { margin: 0; font-size: 12px; color: var(--err); }
.remove { padding: 4px 8px; font-size: 12px; color: var(--muted); background: none;
  border: 1px solid var(--line); border-radius: var(--radius-pill); cursor: pointer; }

.line-side {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.stepper {
  display: inline-flex;
  align-items: center;
  height: 32px;
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
}

.stepper button {
  width: 28px;
  height: 100%;
  font-size: 14px;
  background: none;
  border: 0;
}

.stepper span {
  min-width: 26px;
  font-size: 13px;
  text-align: center;
}

.stepper button:disabled {
  color: #a1a1aa;
}

footer {
  padding: 18px 22px 22px;
  border-top: 1px solid var(--line);
}

.sum {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 14px;
  font-size: 12.5px;
  color: var(--muted);
}

.sum b {
  font-family: var(--font-sans);
  font-size: 20px;
  font-weight: 550;
  color: var(--ink);
}

.checkout {
  width: 100%;
  height: 46px;
  font-size: 15px;
  font-weight: 500;
  letter-spacing: .02em;
  color: var(--accent-ink);
  background: var(--accent);
  border: 0;
  border-radius: var(--radius-pill);
}

.checkout:disabled {
  opacity: .5;
}

.drawer-enter-active,
.drawer-leave-active {
  transition: opacity .2s ease;
}

.drawer-enter-active .drawer,
.drawer-leave-active .drawer {
  transition: transform .24s ease;
}

.drawer-enter-from,
.drawer-leave-to {
  opacity: 0;
}

.drawer-enter-from .drawer,
.drawer-leave-to .drawer {
  transform: translateX(100%);
}
</style>
