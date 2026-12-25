<script setup lang="ts">
import { ref, watch } from 'vue';
const props = defineProps<{ open: boolean; title: string; busy?: boolean; error?: string; compact?: boolean }>();
const emit = defineEmits<{ close: [] }>();
const dialog = ref<HTMLDialogElement | null>(null);
function close() { if (!props.busy) emit('close'); }
function backdrop(event: MouseEvent) {
  if (event.target !== dialog.value) return;
  const rect = dialog.value.getBoundingClientRect();
  if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) close();
}
watch([() => props.open, dialog], ([open]) => {
  if (!dialog.value) return;
  if (open && !dialog.value.open) { dialog.value.showModal(); }
  else if (!open && dialog.value.open) { dialog.value.close(); }
}, { flush: 'post' });
</script>
<template>
  <Teleport to="body"><dialog ref="dialog" class="shop-modal" :class="{ compact }" :aria-label="title" @cancel.prevent="close" @click="backdrop">
    <header><h2>{{ title }}</h2><button type="button" :disabled="busy" :aria-label="'关闭' + title" @click="close">×</button></header>
    <div class="modal-body"><slot /><p v-if="error" class="modal-error" role="alert">{{ error }}</p></div>
  </dialog></Teleport>
</template>
<style scoped>
.shop-modal {
  width:min(780px,calc(100% - 32px));
  max-height:90dvh;
  padding:0;
  border:1px solid var(--line);
  border-radius:12px;
  background:var(--surface);
  color:var(--ink);
}
.shop-modal.compact {
  width:min(420px,calc(100% - 32px));
}
.shop-modal::backdrop {
  background:#17233266;
  backdrop-filter:blur(2px);
}
header {
  position:sticky;
  top:0;
  z-index:1;
  display:flex;
  align-items:center;
  justify-content:space-between;
  padding:18px 22px;
  background:var(--surface);
  border-bottom:1px solid var(--line);
}
h2 {
  font-size:20px;
  margin:0;
  font-weight:600;
}
header button {
  width:32px;
  height:32px;
  border:0;
  border-radius:50%;
  background:var(--bg);
  color:var(--ink);
  font-size:23px;
}
.modal-body {
  padding:22px;
}
.modal-error {
  color:var(--err);
  font-size:13px;
  line-height:1.7;
}
button:focus-visible {
  outline:2px solid var(--accent);
  outline-offset:2px;
}
</style>

<style>body:has(dialog.shop-modal[open]) { overflow: hidden; }</style>
