<script setup lang="ts">
import { reactive, ref } from 'vue';
import type { AddressInput, CustomerAddress } from '../shared/customer-client';

const props = defineProps<{ addresses: CustomerAddress[]; pending: boolean }>();
const emit = defineEmits<{
  create: [input: AddressInput];
  update: [id: number, input: AddressInput];
  remove: [id: number, revision: number];
  'make-default': [id: number];
}>();

const draft = reactive({ recipient: '', phone: '', street: '', isDefault: false });
const creating = ref(false);
const editingId = ref<number | null>(null);
const editing = reactive({ recipient: '', phone: '', street: '', revision: 0 });

function submitNew() {
  emit('create', {
    recipient: draft.recipient.trim(),
    phone: draft.phone.trim(),
    street: draft.street.trim(),
    isDefault: draft.isDefault,
  });
  draft.recipient = '';
  draft.phone = '';
  draft.street = '';
  draft.isDefault = false;
  creating.value = false;
}

function startEdit(address: CustomerAddress) {
  editingId.value = address.id;
  editing.recipient = address.recipient;
  editing.phone = address.phone;
  editing.street = address.street;
  editing.revision = address.revision;
}

function submitEdit(id: number) {
  emit('update', id, {
    recipient: editing.recipient.trim(),
    phone: editing.phone.trim(),
    street: editing.street.trim(),
    revision: editing.revision,
  });
  editingId.value = null;
}
</script>

<template>
  <section class="address-book" aria-label="收货地址">
    <div class="block-head">
      <h2>收货地址</h2>
      <span class="muted">{{ props.addresses.length }} / 20 条</span>
    </div>

    <p v-if="!props.addresses.length" class="empty">还没有保存地址，新增第一条会自动成为默认地址。</p>
    <ul v-else class="list">
      <li v-for="address in props.addresses" :key="address.id">
        <template v-if="editingId === address.id">
          <form class="fields" @submit.prevent="submitEdit(address.id)">
            <label>收货人 <input v-model="editing.recipient" maxlength="100" required></label>
            <label>联系电话 <input v-model="editing.phone" type="tel" maxlength="32" required></label>
            <label>详细地址 <input v-model="editing.street" maxlength="255" required></label>
            <div class="actions">
              <button type="submit" :disabled="pending">保存</button>
              <button type="button" class="ghost" @click="editingId = null">取消</button>
            </div>
          </form>
        </template>
        <template v-else>
          <div class="summary">
            <p class="line">
              <b>{{ address.recipient }}</b>
              <span>{{ address.phone }}</span>
              <span v-if="address.isDefault" class="tag">默认</span>
            </p>
            <p class="street">{{ address.street }}</p>
          </div>
          <div class="actions">
            <button v-if="!address.isDefault" type="button" :disabled="pending"
              @click="emit('make-default', address.id)">设为默认</button>
            <button type="button" :disabled="pending" @click="startEdit(address)">编辑</button>
            <button type="button" class="ghost" :disabled="pending"
              @click="emit('remove', address.id, address.revision)">删除</button>
          </div>
        </template>
      </li>
    </ul>

    <button v-if="!creating" type="button" class="toggle" :disabled="pending"
      @click="creating = true">新增地址</button>
    <form v-else class="fields create" @submit.prevent="submitNew">
      <label>收货人 <input v-model="draft.recipient" maxlength="100" required></label>
      <label>联系电话 <input v-model="draft.phone" type="tel" maxlength="32" required></label>
      <label>详细地址 <input v-model="draft.street" maxlength="255" required></label>
      <label class="check">
        <input v-model="draft.isDefault" type="checkbox"> 设为默认地址
      </label>
      <div class="actions">
        <button type="submit" :disabled="pending">保存地址</button>
        <button type="button" class="ghost" @click="creating = false">取消</button>
      </div>
    </form>
  </section>
</template>

<style scoped>
.address-book {
  margin-top: 32px;
  padding: 28px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.block-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.block-head h2 {
  margin: 0;
  font-family: var(--font-display);
  font-size: 28px;
  font-weight: 330;
  letter-spacing: .02em;
}

.muted {
  font-size: 12px;
  color: var(--muted);
}

.empty {
  margin: 0 0 18px;
  padding: 20px;
  font-size: 13px;
  color: var(--muted);
  border: 1px dashed var(--line);
  border-radius: var(--radius-md);
}

.list {
  display: grid;
  gap: 12px;
  margin: 0 0 22px;
  padding: 0;
  list-style: none;
}

.list li {
  display: grid;
  gap: 10px;
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin: 0;
  font-size: 13.5px;
}

.line b {
  font-weight: 600;
}

.line span {
  color: var(--muted);
}

.tag {
  padding: 2px 10px;
  font-size: 11.5px;
  color: var(--accent-ink);
  background: var(--accent);
  border-radius: var(--radius-pill);
}

.street {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--muted);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.fields {
  display: grid;
  gap: 12px;
}

.create {
  max-width: 420px;
  padding-top: 18px;
  border-top: 1px solid var(--line);
}

label {
  display: grid;
  gap: 6px;
  font-size: 12.5px;
  color: var(--muted);
}

label.check {
  display: flex;
  align-items: center;
  gap: 8px;
}

input {
  height: 42px;
  padding: 0 12px;
  font: inherit;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
}

input[type="checkbox"] {
  width: 16px;
  height: 16px;
  padding: 0;
}

input:focus {
  outline: none;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-soft);
}

button {
  height: 38px;
  padding: 0 20px;
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--ink);
  border-radius: var(--radius-pill);
  cursor: pointer;
}

button:hover:not(:disabled) {
  color: #fff;
  background: var(--ink);
}

button.ghost {
  color: var(--muted);
  border-color: var(--line);
}

button:disabled {
  opacity: .5;
  cursor: default;
}
</style>
