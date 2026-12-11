<script setup lang="ts">
import { defineAsyncComponent, ref } from 'vue';
import FulfillmentScreen from './FulfillmentScreen.vue';
const AnalyticsScreen = defineAsyncComponent(() => import('./AnalyticsScreen.vue'));
const KnowledgeScreen = defineAsyncComponent(() => import('./KnowledgeScreen.vue'));

defineProps<{ role: string }>();
const active = ref<'fulfillment' | 'analytics' | 'knowledge'>('fulfillment');
</script>

<template>
  <nav aria-label="后台功能" class="admin-navigation">
    <button type="button" :aria-current="active === 'fulfillment' ? 'page' : undefined"
      @click="active = 'fulfillment'">订单履约</button>
    <button type="button" :aria-current="active === 'analytics' ? 'page' : undefined"
      @click="active = 'analytics'">经营看板</button>
    <button v-if="role === 'ADMIN'" type="button" :aria-current="active === 'knowledge' ? 'page' : undefined"
      @click="active = 'knowledge'">知识与规则</button>
  </nav>
  <FulfillmentScreen v-if="active === 'fulfillment'" />
  <AnalyticsScreen v-else-if="active === 'analytics'" />
  <KnowledgeScreen v-else-if="role === 'ADMIN'" />
</template>

<style scoped>
.admin-navigation { display: flex; gap: .75rem; margin-top: 1.5rem; }
.admin-navigation button { background: #fff; color: #284d77; }
.admin-navigation button[aria-current="page"] { background: #284d77; color: #fff; }
</style>
