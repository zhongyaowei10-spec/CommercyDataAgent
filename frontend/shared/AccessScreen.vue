<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { createSessionClient, type Session } from './session-client';

const props = defineProps<{ area: 'shop' | 'admin' }>();
const client = createSessionClient();
const username = ref('');
const password = ref('');
const current = ref<Session | null>(null);
const pending = ref(true);
const error = ref('');
const title = computed(() => props.area === 'shop' ? 'CommerceDataAgent 商城' : 'CommerceDataAgent 管理后台');
const allowed = computed(() => current.value &&
  (props.area === 'shop' ? current.value.role === 'CUSTOMER' : current.value.role !== 'CUSTOMER'));
const roleNames = { CUSTOMER: '顾客', OPERATOR: '运营人员', ADMIN: '管理员' };

async function run(operation: () => Promise<void>) {
  pending.value = true;
  error.value = '';
  try {
    await operation();
  } catch (failure: unknown) {
    error.value = failure instanceof Error ? failure.message : '连接失败，请重试。';
  } finally {
    pending.value = false;
  }
}

onMounted(() => run(async () => {
  current.value = await client.current();
}));

async function signIn() {
  await run(async () => {
    await client.signIn(username.value, password.value);
    password.value = '';
    current.value = await client.current();
  });
}

async function signOut() {
  await run(async () => {
    await client.signOut();
    current.value = null;
  });
}
</script>

<template>
  <main class="access" :class="area">
    <section class="panel" :class="{ workspace: allowed }" aria-labelledby="page-title">
      <h1 id="page-title">{{ title }}</h1>

      <template v-if="current">
        <p>{{ current.username }} · {{ roleNames[current.role] }}</p>
        <p v-if="!allowed">
          请用对应身份登录此入口，或切换到
          <a :href="area === 'shop' ? '/admin/' : '/shop/'">
            {{ area === 'shop' ? '管理后台' : '商城' }}
          </a>。
        </p>
        <p v-else-if="area === 'admin'">
          {{ current.role === 'ADMIN' ? '可以处理履约、使用经营问数及管理知识发布。' : '可以处理履约和使用经营问数。' }}
        </p>
        <button type="button" :disabled="pending" @click="signOut">退出登录</button>
        <slot v-if="allowed" :session="current"></slot>
      </template>

      <form v-else @submit.prevent="signIn">
        <label>
          用户名
          <input v-model="username" name="username" autocomplete="username" required>
        </label>
        <label>
          密码
          <input v-model="password" name="password" type="password" autocomplete="current-password" required>
        </label>
        <button :disabled="pending" type="submit">{{ pending ? '请稍候…' : '登录' }}</button>
      </form>

      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </section>
  </main>
</template>

<style>
* { box-sizing: border-box; }
body {
  margin: 0;
  font-family: "Microsoft YaHei", "PingFang SC", system-ui, sans-serif;
  color: #202b2b;
}
.access {
  --accent: #215c52;
  --surface: #f4f3ec;
  display: grid;
  min-height: 100vh;
  place-items: center;
  padding: 1.25rem;
  background: var(--surface);
}
.access.admin {
  --accent: #284d77;
  --surface: #edf2f6;
}
.panel {
  width: min(100%, 28rem);
  padding: clamp(1.5rem, 5vw, 2.75rem);
  background: #fff;
  border: 1px solid #c9d5d3;
  border-top: 4px solid var(--accent);
}
.panel.workspace { width: min(100%, 68rem); align-self: start; }
h1 { margin: 0 0 1.25rem; font-size: 1.5rem; line-height: 1.4; }
p { line-height: 1.6; }
form, label { display: grid; gap: 0.6rem; }
form { gap: 1rem; }
input, button { padding: 0.72rem; font: inherit; }
input { width: 100%; border: 1px solid #829593; }
button { color: #fff; background: var(--accent); border: 1px solid var(--accent); cursor: pointer; }
button:disabled { opacity: 0.7; cursor: wait; }
a { color: var(--accent); }
:focus-visible { outline: 2px solid var(--accent); outline-offset: 3px; }
.error { color: #9b2b2b; }
</style>
