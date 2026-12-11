<script setup lang="ts">
import { defineAsyncComponent, ref } from 'vue';
import FulfillmentScreen from './FulfillmentScreen.vue';
const AnalyticsScreen = defineAsyncComponent(() => import('./AnalyticsScreen.vue'));
const KnowledgeScreen = defineAsyncComponent(() => import('./KnowledgeScreen.vue'));
const AgentScreen = defineAsyncComponent(() => import('./AgentScreen.vue'));
import AdminShell from './AdminShell.vue';
import type { AgentConditions } from '../shared/agent-client';
import type { Session } from '../shared/session-client';

type Panel = 'fulfillment' | 'analytics' | 'knowledge' | 'agent';

const CRUMBS: Record<Panel, string> = {
  fulfillment: '订单履约',
  analytics: '经营看板',
  knowledge: '知识与规则',
  agent: '经营问数',
};

defineProps<{ role: string; session: Session; signOut: () => Promise<void> }>();
const active = ref<Panel>(/^#agent-\d+$/.test(window.location.hash) ? 'agent' : 'fulfillment');
const initial = ref<AgentConditions | null>(null);
const agentKey = ref(0);
const restore = ref(active.value === 'agent');

function openAgent(conditions: AgentConditions | null = null) {
  initial.value = conditions;
  restore.value = false;
  agentKey.value++;
  active.value = 'agent';
}

function navigate(key: string) {
  if (key === 'agent') {
    openAgent();
    return;
  }
  active.value = key as Panel;
}
</script>

<template>
  <AdminShell :session="session" :role="role" :active="active" :crumb="CRUMBS[active]"
    @navigate="navigate" @sign-out="signOut">
    <FulfillmentScreen v-if="active === 'fulfillment'" />
    <AnalyticsScreen v-else-if="active === 'analytics'" @ask="openAgent" />
    <AgentScreen v-else-if="active === 'agent'" :key="agentKey" :initial="initial" :restore="restore" />
    <KnowledgeScreen v-else-if="active === 'knowledge' && role === 'ADMIN'" />
  </AdminShell>
</template>
