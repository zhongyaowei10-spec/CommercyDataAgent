<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { createEvaluationClient, type EvaluationReportComparison, type EvaluationRun } from '../shared/evaluation-client';
import { deltaChange, deltaValue, formatTime, statusLabel } from '../shared/evaluation-view';
import EvaluationSampleCard from './EvaluationSampleCard.vue';

const props = defineProps<{ baseRunId?: number | null; targetRunId?: number | null }>();
const trade = useWorkspaceTrade();
const client = createEvaluationClient(trade);
const runs = ref<EvaluationRun[]>([]);
const baseId = ref<number | null>(null);
const targetId = ref<number | null>(null);
const comparison = ref<EvaluationReportComparison | null>(null);
const loading = ref(false);
const error = ref('');
let generation = 0;
let active = true;

const sampleDeltas = computed(() => {
  const data = comparison.value;
  if (!data?.comparable) return false;
  return data.samples.some(sample => sample.deltas.length > 0);
});

async function runCompare() {
  if (!baseId.value || !targetId.value) {
    error.value = '请选择基线与目标任务。';
    return;
  }
  const base = baseId.value;
  const target = targetId.value;
  const current = ++generation;
  loading.value = true;
  error.value = '';
  comparison.value = null;
  try {
    const loaded = await client.compare(base, target);
    if (active && current === generation && baseId.value === base && targetId.value === target) {
      comparison.value = loaded;
    }
  } catch (failure) {
    if (active && current === generation) {
      error.value = failure instanceof Error ? failure.message : '批次对比失败，请重试。';
    }
  } finally {
    if (current === generation) loading.value = false;
  }
}
watch(() => props.baseRunId, value => { if (value) baseId.value = value; });
watch(() => props.targetRunId, value => { if (value) targetId.value = value; });
onMounted(() => {
  active = true;
  if (props.baseRunId) baseId.value = props.baseRunId;
  if (props.targetRunId) targetId.value = props.targetRunId;
  void (async () => {
    try {
      runs.value = await client.listRuns(50, 0);
    } catch (failure) {
      error.value = failure instanceof Error ? failure.message : '任务列表读取失败，请重试。';
    }
  })();
});
onBeforeUnmount(() => {
  active = false;
  generation++;
});
</script>

<template>
  <section class="evaluation-panel" aria-label="批次对比">
    <header class="panel-title">
      <div>
        <h3>批次对比</h3>
        <p class="sub">仅同标准版本、样本集合、数据快照、TopK、指标定义与兼容评分配置计算自动差值；其他批次只并排查看并说明差异。</p>
      </div>
    </header>
    <section class="panel selector" aria-label="选择对比批次">
      <label>基线任务
        <select v-model.number="baseId" :disabled="loading">
          <option :value="null">请选择基线任务</option>
          <option v-for="item in runs" :key="item.id" :value="item.id">任务 #{{ item.id }} · {{ statusLabel(item.status) }}</option>
        </select>
      </label>
      <label>目标任务
        <select v-model.number="targetId" :disabled="loading">
          <option :value="null">请选择目标任务</option>
          <option v-for="item in runs" :key="item.id" :value="item.id">任务 #{{ item.id }} · {{ statusLabel(item.status) }}</option>
        </select>
      </label>
      <button type="button" class="primary" :disabled="loading || !baseId || !targetId" @click="runCompare">对比批次</button>
    </section>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="loading" class="loading" role="status">正在对比批次…</p>

    <template v-if="comparison">
      <div v-if="comparison.comparable" class="notice" role="status">
        同口径可比：可计算自动差值；实验变量变化已单独标注，不暗示为同口径提升。
      </div>
      <div v-else class="alert warn" role="alert">
        <b>不可比：仅并排查看两套标准与结果，不计算自动差值，不暗示退步或提升。</b>
        <ul>
          <li v-for="(reason, index) in comparison.incompatibilityReasons" :key="index">{{ reason }}</li>
        </ul>
      </div>

      <section class="panel" aria-label="对比批次标准">
        <h4>并排标准与审核信息</h4>
        <div class="two-col">
          <article v-for="item in [{ label: '基线', report: comparison.base }, { label: '目标', report: comparison.target }]"
            :key="item.label" class="standard-card">
            <h5>{{ item.label }} · 任务 #{{ item.report.run.id }}</h5>
            <p class="meta">{{ item.report.standard.datasetName }} · V{{ item.report.standard.versionNo }} · 规则 {{ item.report.standard.ruleVersion }}</p>
            <p class="meta">标准 {{ statusLabel(item.report.standard.status) }} · 内容摘要 <code>{{ item.report.standard.contentHash }}</code></p>
            <p class="meta">变更原因：{{ item.report.standard.changeReason }}</p>
            <p class="meta">审核人 {{ item.report.standard.reviewedBy ?? '—' }} · 审核时间 {{ formatTime(item.report.standard.reviewedAt) }}</p>
            <p class="meta">质量 {{ statusLabel(item.report.qualityStatus) }} · 执行 {{ item.report.business.executionSuccessCount }}/{{ item.report.business.queryExpectedCount }}
              · 结果 {{ item.report.business.resultMatchedCount }}/{{ item.report.business.queryExpectedCount }}</p>
          </article>
        </div>
      </section>

      <section v-if="comparison.experimentalChanges.length" class="panel" aria-label="实验变量变化">
        <h4>实验变量变化（可比批次可选变化）</h4>
        <ul class="plain-list">
          <li v-for="(change, index) in comparison.experimentalChanges" :key="index">{{ change }}</li>
        </ul>
      </section>

      <section v-if="comparison.comparable" class="panel" aria-label="指标差值">
        <h4>汇总指标差值（目标减基线）</h4>
        <div class="table-wrap">
          <table class="delta-table">
            <thead><tr><th>指标</th><th>基线</th><th>目标</th><th>差值</th><th>有效样本</th></tr></thead>
            <tbody>
              <tr v-for="item in comparison.metricDeltas" :key="item.key">
                <td>{{ item.label }}</td>
                <td>{{ deltaValue(item.key, item.baseValue) }}</td>
                <td>{{ deltaValue(item.key, item.targetValue) }}</td>
                <td><b>{{ deltaChange(item.key, item.delta) }}</b></td>
                <td>{{ item.baseApplicableCount ?? '—' }} / {{ item.targetApplicableCount ?? '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section aria-label="逐题对比">
        <h4 class="section-title">逐题对比（{{ comparison.samples.length }}）</h4>
        <p v-if="!comparison.samples.length" class="hint">没有可对比样本。</p>
        <article v-for="sample in comparison.samples" :key="sample.caseKey" class="compare-sample">
          <h5>{{ sample.caseKey }} · {{ sample.question }}</h5>
          <div v-if="comparison.comparable && sample.deltas.length" class="sample-deltas" aria-label="逐题差值">
            <span v-for="delta in sample.deltas" :key="delta.key" class="delta-chip">
              {{ delta.label }}：{{ deltaValue(delta.key, delta.baseValue) }} → {{ deltaValue(delta.key, delta.targetValue) }}
              （{{ deltaChange(delta.key, delta.delta) }}）
            </span>
          </div>
          <div class="two-col">
            <div>
              <h6>基线</h6>
              <EvaluationSampleCard v-if="sample.base" :sample="sample.base" />
              <p v-else class="hint">基线批次没有该样本。</p>
            </div>
            <div>
              <h6>目标</h6>
              <EvaluationSampleCard v-if="sample.target" :sample="sample.target" />
              <p v-else class="hint">目标批次没有该样本。</p>
            </div>
          </div>
        </article>
      </section>
    </template>
    <p v-else-if="!loading && !error" class="hint">选择两个任务后点击「对比批次」。</p>
  </section>
</template>

<style scoped>
.evaluation-panel { display: grid; gap: 14px; }
.panel-title h3 { margin: 0 0 4px; }
.sub, .hint, .meta, .muted { color: var(--muted); font-size: 12.5px; }
.panel { background: #fff; border: 1px solid var(--line); border-radius: var(--radius-md); padding: 16px; }
.selector { display: flex; flex-wrap: wrap; gap: 14px; align-items: flex-end; }
.selector label { display: grid; gap: 4px; font-size: 12px; color: var(--muted); min-width: 220px; }
select { padding: 7px 9px; border: 1px solid var(--line); border-radius: var(--radius-sm); background: #fff; font-size: 12.5px; }
button { padding: 7px 14px; border-radius: var(--radius-pill); border: 1px solid var(--line); background: #fff; font-size: 12.5px; }
button.primary { background: var(--ink); color: #fff; border-color: var(--ink); }
button:disabled { opacity: .55; }
.notice { background: #e5f8ec; color: #0b6b3a; padding: 8px 12px; border-radius: var(--radius-sm); font-size: 12.5px; }
.alert { padding: 10px 12px; border-radius: var(--radius-sm); font-size: 12.5px; }
.alert.warn { background: #fff7e6; color: #7a4b00; }
.alert ul { margin: 6px 0 0; padding-left: 18px; }
.error { background: #fbe3e3; color: #7f1d1d; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
.loading { background: #f2f2ec; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
.two-col { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.standard-card { border: 1px solid var(--line); border-radius: var(--radius-sm); padding: 12px; }
.standard-card h5 { margin: 0 0 6px; }
.panel h4, .section-title { margin: 0 0 8px; font-size: 14px; }
.plain-list { margin: 0; padding-left: 18px; font-size: 12.5px; }
.table-wrap { overflow-x: auto; }
.delta-table { width: 100%; border-collapse: collapse; font-size: 12px; }
.delta-table th, .delta-table td { border: 1px solid var(--line); padding: 6px 8px; text-align: left; }
.delta-table th { background: #f7f7f4; font-weight: 500; }
.compare-sample { border-top: 1px solid var(--line); padding-top: 14px; margin-top: 14px; }
.compare-sample > h5 { margin: 0 0 8px; }
.compare-sample h6 { margin: 0 0 4px; font-size: 12px; color: var(--muted); }
.sample-deltas { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 8px; }
.delta-chip { font-size: 12px; background: #f2f2ec; padding: 3px 9px; border-radius: var(--radius-pill); }
code { font-size: 11px; overflow-wrap: anywhere; }
@media (max-width: 1000px) { .two-col { grid-template-columns: 1fr; } }
</style>
