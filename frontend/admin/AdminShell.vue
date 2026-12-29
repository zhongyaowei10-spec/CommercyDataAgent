<script setup lang="ts">
import Brand from '../shared/ui/Brand.vue';
import type { Session } from '../shared/session-client';

defineProps<{ session: Session; role: string; active: string; crumb: string }>();
defineEmits<{ navigate: [key: string]; 'sign-out': [] }>();

const items = [
  { key: 'business', label: '商品与库存', icon: 'clipboard' },
  { key: 'fulfillment', label: '订单履约', icon: 'clipboard' },
  { key: 'analytics', label: '经营看板', icon: 'chart' },
  { key: 'knowledge', label: '知识与规则', icon: 'book', adminOnly: true },
  { key: 'evaluation', label: '评测中心', icon: 'book', adminOnly: true },
  { key: 'agent', label: '经营问数', icon: 'spark' },
] as const;

const week = (() => {
  const now = new Date();
  const monday = new Date(now);
  monday.setDate(now.getDate() - ((now.getDay() + 6) % 7));
  const pad = (part: number) => String(part).padStart(2, '0');
  return `${pad(monday.getMonth() + 1)}-${pad(monday.getDate())} ~ ${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
})();
</script>

<template>
  <div class="admin-shell">
    <aside class="rail">
      <div class="rail-brand">
        <Brand name="橙意·工作台" sub="Commerce Data Agent" tone="admin" />
      </div>

      <p class="group">经营</p>
      <nav aria-label="后台功能">
        <template v-for="item in items" :key="item.key">
          <button v-if="!item.adminOnly || role === 'ADMIN'" type="button"
            :aria-current="active === item.key ? 'page' : undefined"
            :aria-label="item.label" :title="item.label"
            @click="$emit('navigate', item.key)">
          <svg v-if="item.icon === 'clipboard'" viewBox="0 0 24 24" aria-hidden="true">
            <rect x="5" y="4" width="14" height="17" rx="2" />
            <path d="M9 4.5h6M8.5 10h7M8.5 14h7M8.5 18h4" />
          </svg>
          <svg v-else-if="item.icon === 'chart'" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M4 20h16M7 20v-6M12 20V8M17 20v-9" />
          </svg>
          <svg v-else-if="item.icon === 'book'" viewBox="0 0 24 24" aria-hidden="true">
            <path d="M5 5.5A2.5 2.5 0 0 1 7.5 3H19v15H7.5A2.5 2.5 0 0 0 5 20.5z" />
            <path d="M5 20.5A2.5 2.5 0 0 1 7.5 18H19" />
          </svg>
          <svg v-else viewBox="0 0 24 24" aria-hidden="true">
            <path d="M4 16V8l4 3 4-6 4 6 4-3v8" />
            <path d="M4 20h16" />
          </svg>
          <span class="label">{{ item.label }}</span>
          </button>
        </template>
      </nav>

      <p class="group">系统</p>
      <button type="button" class="setting" disabled>
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="12" cy="12" r="3" />
          <path d="M12 3v2.2M12 18.8V21M3 12h2.2M18.8 12H21M5.6 5.6l1.6 1.6M16.8 16.8l1.6 1.6M18.4 5.6l-1.6 1.6M7.2 16.8l-1.6 1.6" />
        </svg>
        <span class="label">系统设置</span>
      </button>

      <div class="who">
        <span class="avatar">{{ session.username.slice(0, 1).toUpperCase() }}</span>
        <div>
          <b>{{ session.username }} · {{ role === 'ADMIN' ? '管理员' : '运营人员' }}</b>
          <small>{{ role === 'ADMIN' ? '管理员' : '运营' }} · {{ role }}</small>
        </div>
        <button type="button" class="out" aria-label="退出登录" @click="$emit('sign-out')">退出</button>
      </div>
    </aside>

    <div class="workbench">
      <header class="topbar">
        <p class="crumb">工作台 / <b>{{ crumb }}</b></p>
        <div class="tools">
          <label class="find">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <circle cx="11" cy="11" r="6.5" />
              <path d="m16 16 4 4" />
            </svg>
            <input type="search" placeholder="搜索订单号、商品" aria-label="搜索订单号或商品">
          </label>
          <span class="date">{{ week }}</span>
          <button type="button" class="icon" aria-label="通知">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M6 16V11a6 6 0 0 1 12 0v5l1.6 2.2H4.4z" />
              <path d="M10 20.4a2 2 0 0 0 4 0" />
            </svg>
          </button>
          <span class="avatar small">{{ session.username.slice(0, 1).toUpperCase() }}</span>
        </div>
      </header>

      <main class="panel-host">
        <slot />
      </main>
    </div>
  </div>
</template>

<style scoped>
.admin-shell {
  display: grid;
  grid-template-columns: 232px minmax(0, 1fr);
  min-height: 100vh;
  background: var(--bg);
}

.rail {
  position: sticky;
  top: 0;
  align-self: start;
  height: 100vh;
  padding: 20px 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  color: var(--rail-ink);
  background: var(--rail);
}

.rail-brand {
  padding: 2px 8px 22px;
}

.group {
  margin: 14px 10px 6px;
  font-size: 11px;
  letter-spacing: .08em;
  color: #71717a;
}

nav {
  display: grid;
  gap: 3px;
}

nav button,
.setting {
  display: flex;
  align-items: center;
  gap: 11px;
  width: 100%;
  padding: 10px 12px;
  font-size: 13.5px;
  text-align: left;
  color: #d4d4d8;
  background: transparent;
  border: 0;
  border-radius: var(--radius-pill);
  transition: background .15s, color .15s;
}

nav button svg,
.setting svg {
  width: 18px;
  height: 18px;
  flex: none;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.6;
  stroke-linecap: round;
  stroke-linejoin: round;
}

nav button:hover {
  color: #fff;
  background: rgba(255, 255, 255, .07);
}

nav button[aria-current="page"] {
  color: #fff;
  background: #1e2c31;
}

.setting {
  color: #52525b;
}

.who {
  margin-top: auto;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 10px 4px;
  border-top: 1px solid #1e2c31;
}

.who div {
  display: grid;
  min-width: 0;
}

.who b {
  font-size: 12.5px;
  font-weight: 500;
  color: #fff;
}

.who small {
  font-size: 10.5px;
  color: #71717a;
}

.avatar {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  flex: none;
  font-size: 13px;
  color: #000;
  background: #fff;
  border-radius: 50%;
}

.avatar.small {
  width: 30px;
  height: 30px;
  background: #000;
  color: #fff;
  font-weight: 500;
}

.out {
  margin-left: auto;
  padding: 4px 8px;
  font-size: 11px;
  color: #a1a1aa;
  background: transparent;
  border: 1px solid #3f3f46;
  border-radius: var(--radius-pill);
}

.out:hover {
  color: #fff;
}

.workbench {
  min-width: 0;
  padding: 28px 40px 56px;
}

.topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 22px;
}

.crumb {
  margin: 0;
  font-size: 12.5px;
  color: var(--muted);
}

.crumb b {
  font-weight: 500;
  color: var(--ink);
}

.tools {
  display: flex;
  align-items: center;
  gap: 10px;
}

.find {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 260px;
  height: 38px;
  padding: 0 14px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
}

.find svg {
  width: 16px;
  height: 16px;
  flex: none;
  fill: none;
  stroke: var(--muted);
  stroke-width: 1.7;
  stroke-linecap: round;
}

.find input {
  width: 100%;
  font-size: 12.5px;
  color: var(--ink);
  background: none;
  border: 0;
  outline: none;
}

.date {
  padding: 9px 14px;
  font-size: 12px;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  font-variant-numeric: tabular-nums;
}

.icon {
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  color: #5a6b80;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
}

.icon svg {
  width: 17px;
  height: 17px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.6;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.panel-host {
  min-width: 0;
}

@media (max-width: 1200px) {
  .admin-shell {
    grid-template-columns: 64px minmax(0, 1fr);
  }

  .rail {
    padding: 14px 8px;
    align-items: stretch;
  }

  .rail-brand {
    display: grid;
    place-items: center;
    padding: 2px 0 16px;
  }

  .rail-brand :deep(.text) {
    display: none;
  }

  .group {
    display: none;
  }

  nav button,
  .setting {
    justify-content: center;
    gap: 0;
    padding: 11px 0;
  }

  .label {
    display: none;
  }

  .who {
    flex-direction: column;
    gap: 8px;
    padding: 10px 0 0;
  }

  .who div {
    display: none;
  }

  .out {
    margin-left: 0;
    font-size: 10px;
    padding: 2px 6px;
  }

  .workbench {
    padding: 14px 20px 32px;
  }

  .find {
    width: 200px;
  }
}

@media (max-width: 900px) {
  .admin-shell {
    grid-template-columns: minmax(0, 1fr);
  }

  .rail {
    position: static;
    height: auto;
    flex-direction: row;
    align-items: center;
    flex-wrap: wrap;
    padding: 8px 12px;
  }

  .rail-brand,
  .group,
  .who,
  .setting {
    display: none;
  }

  nav {
    display: flex;
    gap: 2px;
    width: 100%;
    overflow-x: auto;
  }

  nav button {
    padding: 9px 12px;
    flex: none;
    width: auto;
    white-space: nowrap;
  }

  .label {
    display: inline;
  }

  .workbench {
    padding: 12px 16px 28px;
  }

  .topbar {
    margin-bottom: 14px;
    flex-wrap: wrap;
  }

  .find {
    width: 160px;
  }

  .date {
    display: none;
  }
}
</style>
