<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref, shallowRef } from 'vue';
import { createSessionClient, type Session } from './session-client';
import { returnPathFromLocation } from './return-path';
import { createWorkspaceSession, workspaceSessionKey, type WorkspaceSession } from './workspace-session';
import GuestCatalog from '../shop/GuestCatalog.vue';
import { createDevelopmentAccount } from './development-account';
import { frontendRequestKey } from './frontend-request';

const props = defineProps<{ area: 'shop' | 'admin' }>();
const development = import.meta.env.DEV
  ? createDevelopmentAccount(props.area, window.sessionStorage, fetch, window.localStorage) : null;
const developmentHint = import.meta.env.DEV
  ? '开发模拟账号：Admin / 1234（数据仅存浏览器，无需启动后端）' : '';
const client = development?.client ?? createSessionClient();
provide(frontendRequestKey, development?.request ?? fetch);
const username = ref('');
const password = ref('');
const nickname = ref('');
const mode = ref<'login' | 'register'>('login');
const notice = ref('');
const current = ref<Session | null>(null);
const workspace = shallowRef<WorkspaceSession | null>(null);
const workspaceVersion = ref(0);
provide(workspaceSessionKey, workspace);
let authRevision = 0;
let checking = false;
const pending = ref(true);
const error = ref('');
const title = computed(() => props.area === 'shop' ? '欢迎回到橙意集市' : '登录橙意工作台');
const brand = computed(() => props.area === 'shop' ? '橙意集市' : '橙意·工作台');
const tagline = computed(() => props.area === 'shop' ? '把日常用品做成值得长期使用的东西' : 'Commerce Data Agent');
const allowed = computed(() => current.value &&
  (props.area === 'shop' ? current.value.role === 'CUSTOMER' : current.value.role !== 'CUSTOMER'));
const roleNames = { CUSTOMER: '顾客', OPERATOR: '运营人员', ADMIN: '管理员' };

function resetDevelopmentData() {
  if (!development || !window.confirm('重置当前站点的全部模拟数据？真实后端数据不受影响。')) return;
  development.reset();
  window.location.reload();
}

function allows(session: Session) {
  return props.area === 'shop' ? session.role === 'CUSTOMER' : session.role !== 'CUSTOMER';
}

function setSession(session: Session | null) {
  if (session?.username === current.value?.username && session?.role === current.value?.role) return;
  authRevision++;
  workspace.value?.invalidate();
  workspace.value = null;
  current.value = session;
  workspaceVersion.value++;
  // 商城与后台都使用独立请求作用域，退出或换人后旧响应不能写回页面。
  if (session && allows(session)) {
    workspace.value = createWorkspaceSession(() => {
      setSession(null);
      error.value = '登录已失效，请重新登录。';
    }, development?.request);
  }
}

/** 本地结束会话，不调用退出接口；用于改密后服务端已使会话失效的场景。 */
function endSession(message?: string) {
  authRevision++;
  workspace.value?.invalidate();
  workspace.value = null;
  current.value = null;
  workspaceVersion.value++;
  mode.value = 'login';
  password.value = '';
  error.value = message ?? '';
}

async function checkSession() {
  if (props.area !== 'admin' || !current.value || pending.value || checking) return;
  const revision = authRevision;
  checking = true;
  try {
    const session = await client.current();
    if (revision !== authRevision) return;
    setSession(session);
    if (!session) error.value = '登录已失效，请重新登录。';
  } catch (failure) {
    if (revision === authRevision) error.value = failure instanceof Error ? failure.message : '无法读取当前登录状态。';
  } finally {
    checking = false;
  }
}

function checkVisibleSession() {
  if (document.visibilityState === 'visible') void checkSession();
}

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

onMounted(() => {
  void run(async () => { setSession(await client.current()); });
  if (props.area === 'admin') {
    window.addEventListener('focus', checkSession);
    document.addEventListener('visibilitychange', checkVisibleSession);
  }
});
onBeforeUnmount(() => {
  authRevision++;
  workspace.value?.invalidate();
  window.removeEventListener('focus', checkSession);
  document.removeEventListener('visibilitychange', checkVisibleSession);
});

async function signIn() {
  authRevision++;
  notice.value = '';
  await run(async () => {
    await client.signIn(username.value, password.value);
    password.value = '';
    setSession(await client.current());
    const target = returnPathFromLocation(window.location.search, window.location.hash);
    if (target) {
      window.location.replace(target);
    }
  });
}

async function register() {
  authRevision++;
  notice.value = '';
  await run(async () => {
    await client.register(username.value, password.value, nickname.value);
    password.value = '';
    nickname.value = '';
    mode.value = 'login';
    notice.value = '注册成功，请使用新账号登录。';
  });
}

function switchMode(next: 'login' | 'register') {
  mode.value = next;
  error.value = '';
  notice.value = '';
}

async function signOut() {
  authRevision++;
  await run(async () => {
    await client.signOut();
    setSession(null);
  });
}
</script>

<template>
  <main class="access" :class="[area, { live: current && allowed }]">
    <aside v-if="development && current && development.isVirtual()" class="development-bar" aria-label="开发模拟环境">
      <span>前端模拟环境 · 数据仅存当前浏览器 · 不入库</span>
      <button type="button" @click="resetDevelopmentData">重置模拟数据</button>
    </aside>
    <template v-if="current && allowed">
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <slot :key="workspaceVersion" :session="current" :sign-out="signOut" :end-session="endSession" />
    </template>

    <template v-else>
    <component :is="area === 'shop' && !current ? GuestCatalog : 'div'" class="access-layout">
    <section class="card" aria-labelledby="page-title">
      <div class="brand">
        <span class="mark" aria-hidden="true">橙</span>
        <div>
          <b>{{ brand }}</b>
          <span>{{ tagline }}</span>
        </div>
      </div>

      <template v-if="current">
        <h1 id="page-title">这个入口不对你开放</h1>
        <p class="hint">
          {{ current.username }} · {{ roleNames[current.role] }}。请用对应身份登录，或切换到
          <a :href="area === 'shop' ? '/admin/' : '/shop/'">{{ area === 'shop' ? '管理后台' : '商城' }}</a>。
        </p>
        <button class="ghost" type="button" :disabled="pending" @click="signOut">退出登录</button>
      </template>

      <template v-else-if="mode === 'register'">
        <h1 id="page-title">注册顾客账号</h1>
        <p class="hint">注册后即可下单、查看订单与申请退款。用户名不区分大小写。</p>
        <form @submit.prevent="register">
          <label>
            用户名
            <input v-model="username" name="username" autocomplete="username" minlength="3" maxlength="32" required>
          </label>
          <label>
            昵称（选填）
            <input v-model="nickname" name="nickname" autocomplete="nickname" maxlength="50">
          </label>
          <label>
            密码
            <input v-model="password" name="password" type="password" autocomplete="new-password"
              minlength="8" maxlength="64" required>
          </label>
          <button :disabled="pending" type="submit">{{ pending ? '请稍候…' : '注册' }}</button>
        </form>
        <p class="switch">
          已有账号？
          <button class="link" type="button" @click="switchMode('login')">返回登录</button>
        </p>
      </template>

      <template v-else>
        <h1 id="page-title">登录</h1>
        <p class="hint">{{ area === 'shop' ? '登录后可下单、查看订单与申请退款。' : '管理员与运营人员登录后进入工作台。' }}</p>
        <p v-if="developmentHint" class="notice" role="note">{{ developmentHint }}</p>
        <button v-if="development" class="link" type="button" @click="resetDevelopmentData">重置模拟数据</button>
        <p v-if="notice" class="notice" role="status">{{ notice }}</p>
        <form @submit.prevent="signIn">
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
        <p v-if="area === 'shop'" class="switch">
          还没有账号？
          <button class="link" type="button" @click="switchMode('register')">注册顾客账号</button>
        </p>
        <p class="switch">
          {{ area === 'shop' ? '管理后台入口' : '商城入口' }}
          <a :href="area === 'shop' ? '/admin/' : '/shop/'">{{ area === 'shop' ? '前往工作台' : '前往商城' }}</a>
        </p>
      </template>

      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </section>
    </component>
    </template>
  </main>
</template>

<style scoped>
.development-bar { display: flex; justify-content: space-between; align-items: center; gap: 12px;
  padding: 8px 20px; background: #fff4d6; color: #6b4b0e; font-size: 12px; }
.development-bar button { height: 28px; padding: 0 12px; font-size: 12px; }
.access {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 32px 20px;
  background:
    radial-gradient(900px 420px at 12% -10%, var(--accent-soft), transparent 70%),
    radial-gradient(700px 380px at 100% 100%, var(--accent-soft), transparent 65%),
    var(--bg);
}

div.access-layout { display: contents; }

.shop:has(> .guest-catalog),
.access.live {
  display: block;
  padding: 0;
  place-items: stretch;
  background: var(--bg);
}

.card {
  width: min(100%, 420px);
  padding: 34px 32px 30px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-card);
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 22px;
  margin-bottom: 22px;
  border-bottom: 1px solid var(--line);
}

.mark {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  border-radius: 13px;
  background: var(--accent);
  color: var(--accent-ink);
  font-size: 20px;
  font-weight: 700;
}

.brand b {
  display: block;
  font-size: 17px;
  letter-spacing: .01em;
}

.brand div span {
  display: block;
  margin-top: 3px;
  font-size: 12px;
  color: var(--muted);
}

h1 {
  margin: 0 0 6px;
  font-size: 22px;
  line-height: 1.3;
}

.hint {
  margin: 0 0 20px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--muted);
}

form,
label {
  display: grid;
}

form {
  gap: 14px;
}

label {
  gap: 6px;
  font-size: 13px;
  color: var(--muted);
}

input {
  height: 44px;
  padding: 0 12px;
  font: inherit;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  transition: border-color .15s, box-shadow .15s;
}

input:focus {
  outline: none;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-soft);
}

button {
  height: 44px;
  font: inherit;
  font-weight: 600;
  color: var(--accent-ink);
  background: var(--accent);
  border: 0;
  border-radius: var(--radius-md);
  transition: filter .15s;
}

button:hover:not(:disabled) {
  filter: brightness(1.06);
}

button:disabled {
  opacity: .65;
}

button.ghost {
  color: var(--ink);
  background: transparent;
  border: 1px solid var(--line);
}

a {
  color: var(--accent);
  text-decoration: none;
  font-weight: 600;
}

.switch {
  margin: 18px 0 0;
  font-size: 12.5px;
  color: var(--muted);
  text-align: center;
}

.notice {
  margin: 0 0 16px;
  padding: 10px 12px;
  font-size: 13px;
  color: var(--ink);
  background: var(--accent-soft);
  border-radius: var(--radius-sm);
}

button.link {
  height: auto;
  padding: 0;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--accent);
  background: none;
  border: 0;
}

.error {
  margin: 16px 0 0;
  padding: 10px 12px;
  font-size: 13px;
  color: var(--err);
  background: color-mix(in srgb, var(--err) 8%, #fff);
  border-radius: var(--radius-sm);
}

/* 游客登录表单放在商城首屏右侧，其他入口沿用独立登录卡。 */
.guest-catalog .card {
  width: 100%;
  padding: 18px;
  box-shadow: none;
  border-radius: 13px;
  scroll-margin-top: 12px;
}
.guest-catalog .brand, .guest-catalog .hint { display: none; }
.guest-catalog h1 { font-size: 18px; font-weight: 650; margin-bottom: 12px; }
.guest-catalog form { gap: 10px; }
.guest-catalog input { height: 36px; border-radius: 8px; min-width: 0; width: 100%; }
.guest-catalog button[type=submit] { height: 36px; border-radius: 24px; margin-top: 4px; }
.guest-catalog .switch { margin: 8px 0 0; }
</style>
