<script setup lang="ts">
import { ref, watch } from 'vue';
import type { CustomerProfile } from '../shared/customer-client';

const props = defineProps<{ profile: CustomerProfile | null; pending: boolean }>();
const emit = defineEmits<{
  'save-nickname': [nickname: string | null];
  'change-password': [currentPassword: string, newPassword: string];
}>();

const nickname = ref('');
const currentPassword = ref('');
const newPassword = ref('');
const repeatPassword = ref('');
const passwordHint = ref('');

watch(() => props.profile, (profile) => {
  nickname.value = profile?.nickname ?? '';
}, { immediate: true });

function saveNickname() {
  emit('save-nickname', nickname.value.trim() === '' ? null : nickname.value.trim());
}

function submitPassword() {
  if (newPassword.value !== repeatPassword.value) {
    passwordHint.value = '两次输入的新密码不一致。';
    return;
  }
  passwordHint.value = '';
  emit('change-password', currentPassword.value, newPassword.value);
  currentPassword.value = '';
  newPassword.value = '';
  repeatPassword.value = '';
}
</script>

<template>
  <section class="account" aria-label="账号资料">
    <div class="block-head">
      <h2>账号资料</h2>
      <span class="muted">用户名与角色不可修改</span>
    </div>

    <p v-if="!profile" class="muted">正在读取账号资料…</p>
    <template v-else>
      <p class="who">登录账号：<b>{{ profile.username }}</b></p>
      <form class="fields" @submit.prevent="saveNickname">
        <label>昵称
          <input v-model="nickname" maxlength="50" autocomplete="nickname" placeholder="选填，最多 50 个字符">
        </label>
        <button type="submit" :disabled="pending">保存昵称</button>
      </form>

      <form class="fields password" @submit.prevent="submitPassword">
        <label>原密码
          <input v-model="currentPassword" type="password" autocomplete="current-password" required>
        </label>
        <label>新密码
          <input v-model="newPassword" type="password" autocomplete="new-password" minlength="8" maxlength="64" required>
        </label>
        <label>确认新密码
          <input v-model="repeatPassword" type="password" autocomplete="new-password" minlength="8" maxlength="64" required>
        </label>
        <p v-if="passwordHint" class="hint" role="alert">{{ passwordHint }}</p>
        <button type="submit" :disabled="pending">修改密码</button>
      </form>
      <p class="muted fine">修改密码后当前账号的全部登录会话都会失效，需要重新登录。</p>
    </template>
  </section>
</template>

<style scoped>
.account {
  margin-top: 48px;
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

.fine {
  margin: 12px 0 0;
}

.who {
  margin: 0 0 14px;
  font-size: 13px;
  color: var(--muted);
}

.who b {
  color: var(--ink);
}

.fields {
  display: grid;
  gap: 12px;
  max-width: 420px;
}

.password {
  margin-top: 22px;
  padding-top: 18px;
  border-top: 1px solid var(--line);
}

label {
  display: grid;
  gap: 6px;
  font-size: 12.5px;
  color: var(--muted);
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

input:focus {
  outline: none;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-soft);
}

button {
  justify-self: start;
  height: 40px;
  padding: 0 24px;
  font: inherit;
  font-size: 13.5px;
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

button:disabled {
  opacity: .5;
  cursor: default;
}

.hint {
  margin: 0;
  font-size: 12.5px;
  color: var(--err);
}
</style>
