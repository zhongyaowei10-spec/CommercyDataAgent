<script setup lang="ts">
import { defineAsyncComponent, ref } from 'vue';
import FulfillmentScreen from './FulfillmentScreen.vue';
const AnalyticsScreen = defineAsyncComponent(() => import('./AnalyticsScreen.vue'));
const KnowledgeScreen = defineAsyncComponent(() => import('./KnowledgeScreen.vue'));
const AgentScreen = defineAsyncComponent(() => import('./AgentScreen.vue'));
import type { AgentConditions } from '../shared/agent-client';
import type { Session } from '../shared/session-client';

defineProps<{ role: string; session: Session; signOut: () => Promise<void> }>();
const active = ref<'fulfillment' | 'analytics' | 'knowledge' | 'agent'>(/^#agent-\d+$/.test(window.location.hash) ? 'agent' : 'fulfillment');
const initial = ref<AgentConditions | null>(null);
const agentKey = ref(0);
const restore = ref(active.value === 'agent');
function openAgent(conditions: AgentConditions | null = null) {
  initial.value = conditions; restore.value = false; agentKey.value++; active.value = 'agent';
}
</script>

<template>
  <nav aria-label="后台功能" class="admin-navigation">
    <button type="button" :aria-current="active === 'fulfillment' ? 'page' : undefined"
      @click="active = 'fulfillment'">订单履约</button>
    <button type="button" :aria-current="active === 'analytics' ? 'page' : undefined"
      @click="active = 'analytics'">经营看板</button>
    <button v-if="role === 'ADMIN'" type="button" :aria-current="active === 'knowledge' ? 'page' : undefined"
      @click="active = 'knowledge'">知识与规则</button>
    <button type="button" :aria-current="active === 'agent' ? 'page' : undefined" @click="openAgent()">经营问数</button>
  </nav>
  <FulfillmentScreen v-if="active === 'fulfillment'" />
  <AnalyticsScreen v-else-if="active === 'analytics'" @ask="openAgent" />
  <AgentScreen v-else-if="active === 'agent'" :key="agentKey" :initial="initial" :restore="restore" />
  <KnowledgeScreen v-else-if="active === 'knowledge' && role === 'ADMIN'" />
</template>

<style scoped>
.admin-navigation { display: flex; gap: .75rem; margin-top: 1.5rem; }
.admin-navigation button { background: #fff; color: #284d77; }
.admin-navigation button[aria-current="page"] { background: #284d77; color: #fff; }
</style>
