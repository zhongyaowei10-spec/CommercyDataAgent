<script setup lang="ts">
import { computed, defineAsyncComponent, KeepAlive, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue';
import AdminShell from './AdminShell.vue';
import { adminHash, parseAdminLocation, type AdminModule } from './admin-navigation';
import type { AnalyticsFilters } from '../shared/analytics-client';
import type { AgentConditions } from '../shared/agent-client';
import type { Session } from '../shared/session-client';

type Panel = AdminModule | 'agent';
const props = defineProps<{ role: string; session: Session; signOut: () => Promise<void> }>();
const screens = {
  fulfillment: defineAsyncComponent(() => import('./FulfillmentScreen.vue')),
  analytics: defineAsyncComponent(() => import('./AnalyticsScreen.vue')),
  knowledge: defineAsyncComponent(() => import('./KnowledgeScreen.vue')),
  agent: defineAsyncComponent(() => import('./AgentScreen.vue')),
  business: defineAsyncComponent(() => import('./BusinessScreen.vue')),
  evaluation: defineAsyncComponent(() => import('./EvaluationScreen.vue')),
};
const crumbs: Record<Panel, string> = { fulfillment: '订单履约', analytics: '经营看板', knowledge: '知识与规则', agent: '经营问数', business: '商品与库存', evaluation: '评测中心' };
const initial = parseAdminLocation(window.location.hash, props.role);
const active = ref<Panel>(/^#agent-\d+$/.test(window.location.hash) ? 'agent' : initial.module);
const message = ref(active.value === 'agent' ? '' : initial.message);
let appliedFilters: AnalyticsFilters = initial.module === 'analytics' ? initial.filters : { period: 'RECENT_7_DAYS' };
const navigation = shallowRef({ filters: appliedFilters, revision: 0 });
const agentConditions = ref<AgentConditions | null>(null);
const agentRestore = ref(active.value === 'agent');
const agentKey = ref(0);
const screenProps = computed(() => {
  if (active.value === 'analytics') return { navigation: navigation.value };
  if (active.value === 'agent') return { initial: agentConditions.value, restore: agentRestore.value, role: props.role };
  return {};
});
let observedHash = window.location.hash;
function writeAddress(module: AdminModule, filters: AnalyticsFilters, replace = false) {
  const hash = adminHash(module, filters);
  if (window.location.hash !== hash) {
    if (replace) window.history.replaceState(null, '', hash);
    else window.history.pushState(null, '', hash);
  }
  observedHash = hash;
}
if (active.value !== 'agent') writeAddress(initial.module, initial.filters, true);
function openAgent(conditions: AgentConditions | null = null) {
  agentConditions.value = conditions;
  agentRestore.value = false;
  agentKey.value++;
  active.value = 'agent';
  message.value = '';
}
function navigate(key: string) {
  if (key === 'agent') { openAgent(); return; }
  const module = key as AdminModule;
  if ((module === 'knowledge' || module === 'evaluation') && props.role !== 'ADMIN') return;
  active.value = module;
  message.value = '';
  writeAddress(module, appliedFilters);
}
function restoreAddress() {
  if (observedHash === window.location.hash) return;
  if (/^#agent-\d+$/.test(window.location.hash)) {
    observedHash = window.location.hash;
    agentConditions.value = null;
    agentRestore.value = true;
    agentKey.value++;
    active.value = 'agent';
    message.value = '';
    return;
  }
  const target = parseAdminLocation(window.location.hash, props.role);
  message.value = target.message;
  active.value = target.module;
  if (target.module === 'analytics') navigation.value = { filters: target.filters, revision: navigation.value.revision + 1 };
  writeAddress(target.module, target.filters, true);
}
function rememberApplied(filters: AnalyticsFilters) {
  appliedFilters = parseAdminLocation(adminHash('analytics', filters), props.role).filters;
  if (active.value === 'analytics') writeAddress('analytics', appliedFilters);
}
onMounted(() => {
  window.addEventListener('popstate', restoreAddress);
  window.addEventListener('hashchange', restoreAddress);
});
onBeforeUnmount(() => {
  window.removeEventListener('popstate', restoreAddress);
  window.removeEventListener('hashchange', restoreAddress);
});
</script>

<template>
  <AdminShell :session="session" :role="role" :active="active" :crumb="crumbs[active]"
    @navigate="navigate" @sign-out="signOut">
    <p v-if="message" role="status">{{ message }}</p>
    <KeepAlive>
      <component :is="screens[active]" :key="active === 'agent' ? 'agent-' + agentKey : active"
        v-bind="screenProps" @applied="rememberApplied" @ask="openAgent" />
    </KeepAlive>
  </AdminShell>
</template>
