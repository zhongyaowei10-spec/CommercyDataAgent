<script setup lang="ts">
import { ref } from 'vue';
import EvaluationDatasetsPanel from './EvaluationDatasetsPanel.vue';
import EvaluationRunsPanel from './EvaluationRunsPanel.vue';
import EvaluationReportPanel from './EvaluationReportPanel.vue';
import EvaluationComparePanel from './EvaluationComparePanel.vue';

type Tab = 'datasets' | 'runs' | 'report' | 'compare';
const tabs: { key: Tab; label: string }[] = [
  { key: 'datasets', label: '评测集' },
  { key: 'runs', label: '任务' },
  { key: 'report', label: '逐题报告' },
  { key: 'compare', label: '批次对比' },
];
const tab = ref<Tab>('datasets');
const reportRunId = ref<number | null>(null);
const compareBaseRunId = ref<number | null>(null);
const compareTargetRunId = ref<number | null>(null);

function openReport(runId: number) {
  reportRunId.value = runId;
  tab.value = 'report';
}
function openCompare(runId: number) {
  compareBaseRunId.value = runId;
  compareTargetRunId.value = null;
  tab.value = 'compare';
}
</script>

<template>
  <section class="evaluation" aria-label="评测中心">
    <header class="head">
      <div>
        <h2>评测中心</h2>
        <p class="sub">可审核评测集、固定配置任务、逐题证据与同口径批次对比；仅管理员可见。</p>
      </div>
      <nav class="tabs" aria-label="评测中心入口">
        <button v-for="item in tabs" :key="item.key" type="button" :aria-current="tab === item.key ? 'page' : undefined"
          :class="{ on: tab === item.key }" @click="tab = item.key">{{ item.label }}</button>
      </nav>
    </header>
    <EvaluationDatasetsPanel v-if="tab === 'datasets'" />
    <EvaluationRunsPanel v-else-if="tab === 'runs'" :initial-run-id="reportRunId" @open-report="openReport" @compare="openCompare" />
    <EvaluationReportPanel v-else-if="tab === 'report'" :initial-run-id="reportRunId" @compare-base="openCompare" />
    <EvaluationComparePanel v-else :base-run-id="compareBaseRunId" :target-run-id="compareTargetRunId" />
  </section>
</template>

<style scoped>
.evaluation { display: grid; gap: 18px; }
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; flex-wrap: wrap; }
.head h2 { margin: 0 0 4px; }
.sub { margin: 0; color: var(--muted); font-size: 13px; }
.tabs { display: flex; gap: 6px; flex-wrap: wrap; }
.tabs button { padding: 8px 14px; border-radius: var(--radius-pill); border: 1px solid var(--line); background: #fff; font-size: 12.5px; }
.tabs button.on, .tabs button[aria-current="page"] { background: var(--ink); color: #fff; border-color: var(--ink); }
</style>
