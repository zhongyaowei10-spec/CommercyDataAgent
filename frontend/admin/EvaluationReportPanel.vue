<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { createEvaluationClient, type EvaluationReport, type EvaluationRun } from '../shared/evaluation-client';
import { RAG_FORMULAS, formatTime, fraction, metricText, percent, scoreText, statusLabel, statusTone } from '../shared/evaluation-view';
import EvaluationSampleCard from './EvaluationSampleCard.vue';

const props = defineProps<{ initialRunId?: number | null }>();
const emit = defineEmits<{ 'compare-base': [runId: number] }>();
const trade = useWorkspaceTrade();
const client = createEvaluationClient(trade);
const runs = ref<EvaluationRun[]>([]);
const selectedRunId = ref<number | null>(null);
const report = ref<EvaluationReport | null>(null);
const loading = ref(false);
const error = ref('');
let generation = 0;
let active = true;

const configItems = computed(() => {
  const context = report.value?.context ?? {};
  const labels: [string, string][] = [
    ['databaseEngine', '数据库引擎'], ['databaseVersion', '数据库版本'], ['dialect', 'SQL 方言'],
    ['database', '基线数据库'], ['factsSchema', '事实空间'], ['querySchema', '授权查询空间'], ['seedVersion', '种子版本'],
    ['queryContractVersion', '查询契约'], ['knowledgeSpaceId', '业务检索空间'], ['schemaSpaceId', '结构检索空间'],
    ['datasetVersionId', '标准版本 ID'], ['datasetHash', '标准摘要'], ['ruleVersion', '规则版本'],
    ['schemaVersion', '结构目录版本'], ['knowledgeIndexVersion', '知识索引版本'],
    ['embeddingId', 'Embedding 模型'], ['embeddingDimensions', 'Embedding 维度'],
    ['modelId', '生成模型'], ['promptVersion', '提示版本'], ['baselineId', '基线标识'],
    ['baselineHash', '基线摘要'], ['dataHash', '数据快照摘要'], ['asOf', '统计截止时刻'],
    ['timeZone', '业务时区'], ['topK', 'TopK'], ['mode', '模式'], ['judgeConfigId', '评判配置'],
    ['judgeModel', '评判模型'], ['judgeEngineVersion', '评判引擎'], ['judgePromptVersion', '评判提示版本'],
    ['judgeConfigHash', '评判配置摘要'],
  ];
  const entries = labels.map(([key, label]) => ({ label, value: context[key] === null || context[key] === undefined ? '—' : String(context[key]) }));
  const space = context.knowledgeSpace as Record<string, unknown> | undefined;
  if (space) entries.push({ label: '检索度量 / 算法', value: String(space.metric) + ' / ' + String(space.algorithm) });
  return entries;
});
const incomplete = computed(() => {
  const data = report.value;
  if (!data) return false;
  const business = data.business;
  return data.qualityStatus === 'INCOMPLETE' || business.baselineErrorCount > 0 || business.scoringErrorCount > 0
    || business.cancelledCount > 0 || business.interruptedCount > 0 || data.faithfulness.errorSamples > 0;
});

async function loadRuns() {
  runs.value = await client.listRuns(50, 0);
}
async function loadReport(runId?: number | null) {
  const target = runId ?? selectedRunId.value;
  if (!target) return;
  selectedRunId.value = target;
  const current = ++generation;
  loading.value = true;
  error.value = '';
  report.value = null;
  try {
    const loaded = await client.report(target);
    if (active && current === generation && selectedRunId.value === target) report.value = loaded;
  } catch (failure) {
    if (active && current === generation && selectedRunId.value === target) {
      error.value = failure instanceof Error ? failure.message : '评测报告读取失败，请重试。';
    }
  } finally {
    if (current === generation) loading.value = false;
  }
}
function choose(value: number) {
  selectedRunId.value = value;
  void loadReport(value);
}
function openCompare() {
  if (report.value) emit('compare-base', report.value.run.id);
}
watch(() => props.initialRunId, value => {
  if (value) void loadReport(value);
});
onMounted(() => {
  active = true;
  void (async () => {
    try {
      await loadRuns();
      if (props.initialRunId) await loadReport(props.initialRunId);
      else if (runs.value.length) await loadReport(runs.value[0].id);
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
  <section class="evaluation-panel" aria-label="逐题评测报告">
    <header class="panel-title">
      <div>
        <h3>逐题报告</h3>
        <p class="sub">展示标准与实际数值、差额、召回排名、公式、有效分母、适用性与失败原因；不展示综合加权总分。</p>
      </div>
      <div class="actions">
        <label class="inline">选择评测任务
          <select :value="selectedRunId ?? ''" @change="choose(Number(($event.target as HTMLSelectElement).value))">
            <option v-if="!runs.length" value="">暂无任务</option>
            <option v-for="item in runs" :key="item.id" :value="item.id">
              任务 #{{ item.id }} · {{ statusLabel(item.status) }} · {{ statusLabel(item.mode) }}
            </option>
          </select>
        </label>
        <button type="button" class="ghost" :disabled="loading || !selectedRunId" @click="loadReport()">刷新报告</button>
        <button type="button" class="ghost" :disabled="!report" @click="openCompare">作为对比基线</button>
      </div>
    </header>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="loading" class="loading" role="status">正在读取报告…</p>

    <template v-if="report">
      <section class="panel summary" aria-label="报告概览">
        <div class="overview">
          <div>
            <h4>评测报告 · 任务 #{{ report.run.id }}</h4>
            <p class="meta">
              <span class="pill" :class="statusTone(report.run.status)">{{ statusLabel(report.run.status) }}</span>
              <span class="pill" :class="statusTone(report.qualityStatus)">质量 {{ statusLabel(report.qualityStatus) }}</span>
              <span>{{ statusLabel(report.run.mode) }}</span>
              <span>进度 {{ report.run.progress.completedSamples }}/{{ report.run.progress.totalSamples }}（{{ percent(report.run.progress.completedRatio) }}）</span>
              <span>生成于 {{ formatTime(report.generatedAt) }}</span>
            </p>
          </div>
          <div class="compact-rates">
            <div><span class="muted">执行成功率</span><b>{{ fraction(report.business.executionSuccessCount, report.business.queryExpectedCount) }} · {{ percent(report.business.executionSuccessRate) }}</b></div>
            <div><span class="muted">结果正确率</span><b>{{ fraction(report.business.resultMatchedCount, report.business.queryExpectedCount) }} · {{ percent(report.business.resultAccuracyRate) }}</b></div>
            <div><span class="muted">端到端通过率</span><b>{{ fraction(report.business.endToEndPassCount, report.business.totalSamples) }} · {{ percent(report.business.endToEndPassRate) }}</b></div>
          </div>
        </div>
        <p v-if="incomplete" class="alert err" role="alert">
          报告未完成（{{ statusLabel(report.qualityStatus) }}）：取消 {{ report.business.cancelledCount }} ·
          中断 {{ report.business.interruptedCount }} · 基线错误 {{ report.business.baselineErrorCount }} ·
          评分错误 {{ report.business.scoringErrorCount }} · 缺少评分 {{ report.faithfulness.missingSamples }}。
          不能据部分成功样本宣布整批通过。
        </p>
      </section>

      <div class="two-col">
        <section class="panel" aria-label="标准审核信息">
          <h4>标准与审核信息</h4>
          <p class="meta">{{ report.standard.datasetName }} · 版本 V{{ report.standard.versionNo }} · 规则 {{ report.standard.ruleVersion }}</p>
          <p class="meta">状态 {{ statusLabel(report.standard.status) }} · 内容摘要 <code>{{ report.standard.contentHash }}</code></p>
          <p class="meta">变更原因：{{ report.standard.changeReason }}</p>
          <p class="meta">审核人 {{ report.standard.reviewedBy ?? '—' }} · 审核时间 {{ formatTime(report.standard.reviewedAt) }}
            <span v-if="report.standard.sourceVersionId"> · 来源版本 #{{ report.standard.sourceVersionId }}</span></p>
        </section>
        <section class="panel" aria-label="配置快照">
          <h4>冻结配置快照</h4>
          <dl class="snapshot">
            <div v-for="item in configItems" :key="item.label"><dt>{{ item.label }}</dt><dd>{{ item.value }}</dd></div>
          </dl>
        </section>
      </div>

      <section class="panel" aria-label="指标公式">
        <h4>四项 RAG 指标公式</h4>
        <ul class="formulas">
          <li v-for="item in RAG_FORMULAS" :key="item.name"><b>{{ item.name }}</b>：{{ item.formula }}</li>
        </ul>
        <p class="hint">报告按知识域、阶段和检索来源分别计算，禁止将合并结果当作向量成绩；缺少评分显示评分完成率，不自动补分。</p>
      </section>

      <section class="panel" aria-label="经营指标汇总">
        <h4>经营指标汇总</h4>
        <div class="summary-grid">
          <div><span class="muted">应执行查询分母</span><b>{{ report.business.queryExpectedCount }} / 总样本 {{ report.business.totalSamples }}</b></div>
          <div><span class="muted">执行成功率</span><b>{{ fraction(report.business.executionSuccessCount, report.business.queryExpectedCount) }} · {{ percent(report.business.executionSuccessRate) }}</b></div>
          <div><span class="muted">结果正确率</span><b>{{ fraction(report.business.resultMatchedCount, report.business.queryExpectedCount) }} · {{ percent(report.business.resultAccuracyRate) }}</b></div>
          <div><span class="muted">端到端通过率</span><b>{{ fraction(report.business.endToEndPassCount, report.business.totalSamples) }} · {{ percent(report.business.endToEndPassRate) }}</b></div>
          <div><span class="muted">行为通过</span><b>{{ report.business.behaviorPassCount }}</b></div>
          <div><span class="muted">错误澄清（保留分母）</span><b>{{ report.business.wrongClarificationCount }}</b></div>
          <div><span class="muted">SQL_ONLY</span><b>{{ report.business.sqlOnlyPassedCount }}/{{ report.business.sqlOnlyCount }} · 违规执行 {{ report.business.sqlOnlyExecutionViolations }}</b></div>
          <div><span class="muted">基线错误 / 评分错误</span><b>{{ report.business.baselineErrorCount }} / {{ report.business.scoringErrorCount }}</b></div>
          <div><span class="muted">取消 / 中断 / 未完成</span><b>{{ report.business.cancelledCount }} / {{ report.business.interruptedCount }} / {{ report.business.incompleteCount }}</b></div>
          <div><span class="muted">完成覆盖率</span><b>{{ percent(report.business.completedCoverage) }}</b></div>
        </div>
      </section>

      <section class="panel" aria-label="口径忠实度">
        <h4>口径忠实度（Faithfulness）</h4>
        <p class="meta">
          平均分 <b>{{ report.faithfulness.averageScore === null ? '—' : report.faithfulness.averageScore }}</b>
          （成功 {{ report.faithfulness.scoredSamples }} · 不适用 {{ report.faithfulness.notApplicableSamples }} ·
          错误 {{ report.faithfulness.errorSamples }} · 缺少评分 {{ report.faithfulness.missingSamples }}）
          · 评分完成率 {{ percent(report.faithfulness.completionRate) }}
        </p>
        <p class="hint">Faithfulness 只评口径解释，金额由独立对账判断；N/A 与 ERROR 不参与平均分。</p>
      </section>

      <section class="panel" aria-label="检索来源成绩">
        <h4>各检索来源 RAG 成绩</h4>
        <p v-if="!report.ragSources.length" class="hint">没有检索来源成绩（或仅检索模式未产生证据）。</p>
        <div v-for="source in report.ragSources" :key="source.key" class="rag-source">
          <h5>{{ source.domain }} · {{ source.phase }} · {{ source.source }} <small class="muted">K={{ source.requestedK ?? '—' }} · 样本 {{ source.summary.sampleCount }}</small></h5>
          <div class="summary-grid compact">
            <div><span class="muted">Recall@K</span><b>{{ metricText(source.summary.recall.value, source.summary.recall.applicableCount === 0 ? 'NOT_APPLICABLE' : null) }}</b>
              <small>适用 {{ source.summary.recall.applicableCount }} · N/A {{ source.summary.recall.notApplicableCount }} · 错误 {{ source.summary.recall.errorCount }}</small></div>
            <div><span class="muted">Precision@K</span><b>{{ metricText(source.summary.precision.value, source.summary.precision.applicableCount === 0 ? 'NOT_APPLICABLE' : null) }}</b>
              <small>适用 {{ source.summary.precision.applicableCount }} · N/A {{ source.summary.precision.notApplicableCount }} · 错误 {{ source.summary.precision.errorCount }}</small></div>
            <div><span class="muted">MRR@K</span><b>{{ metricText(source.summary.mrr.value, source.summary.mrr.applicableCount === 0 ? 'NOT_APPLICABLE' : null) }}</b>
              <small>适用 {{ source.summary.mrr.applicableCount }} · N/A {{ source.summary.mrr.notApplicableCount }} · 错误 {{ source.summary.mrr.errorCount }}</small></div>
            <div><span class="muted">必需知识齐全率</span><b>{{ metricText(source.summary.requiredCompleteness.value, source.summary.requiredCompleteness.value === null ? 'NOT_APPLICABLE' : null) }}</b>
              <small>{{ source.summary.requiredCompleteness.numerator ?? 0 }}/{{ source.summary.requiredCompleteness.denominator ?? 0 }} ·
                适用 {{ source.summary.requiredCompleteness.applicableCount }} · N/A {{ source.summary.requiredCompleteness.notApplicableCount }} · 错误 {{ source.summary.requiredCompleteness.errorCount }}</small></div>
          </div>
        </div>
      </section>

      <section aria-label="逐题报告">
        <h4 class="section-title">逐题报告（{{ report.samples.length }}）</h4>
        <p v-if="!report.samples.length" class="hint">没有样本报告。</p>
        <EvaluationSampleCard v-for="sample in report.samples" :key="sample.caseKey" :sample="sample" />
      </section>
    </template>
    <p v-else-if="!loading && !error" class="hint">选择评测任务查看逐题报告。</p>
  </section>
</template>

<style scoped>
.evaluation-panel { display: grid; gap: 14px; }
.panel-title { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; flex-wrap: wrap; }
.panel-title h3 { margin: 0 0 4px; }
.sub, .hint, .meta, .muted { color: var(--muted); font-size: 12.5px; }
.panel { background: #fff; border: 1px solid var(--line); border-radius: var(--radius-md); padding: 16px; }
.overview { display: flex; justify-content: space-between; gap: 18px; flex-wrap: wrap; }
.overview h4 { margin: 0 0 6px; }
.compact-rates { display: flex; gap: 18px; flex-wrap: wrap; }
.compact-rates div { display: grid; gap: 3px; }
.summary-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 10px 18px; margin-top: 10px; }
.summary-grid div { display: grid; gap: 3px; }
.summary-grid b { font-size: 14px; }
.summary-grid small { color: var(--muted); font-size: 11.5px; }
.summary-grid.compact { grid-template-columns: repeat(4, minmax(0, 1fr)); }
.alert { padding: 8px 12px; border-radius: var(--radius-sm); margin: 12px 0 0; font-size: 12.5px; }
.alert.err { background: #fbe3e3; color: #7f1d1d; }
.two-col { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.panel h4 { margin: 0 0 8px; font-size: 14px; }
.snapshot { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px 14px; margin: 0; }
.snapshot div { display: grid; gap: 1px; }
.snapshot dt { font-size: 10.5px; color: var(--muted); }
.snapshot dd { margin: 0; font-size: 11.5px; overflow-wrap: anywhere; }
.formulas { margin: 0; padding-left: 18px; display: grid; gap: 4px; font-size: 12.5px; }
.rag-source { border-top: 1px dashed var(--line); padding-top: 10px; margin-top: 10px; }
.rag-source:first-of-type { border-top: 0; padding-top: 0; }
.rag-source h5 { margin: 0; font-size: 12.5px; }
.section-title { margin: 8px 0; font-size: 14px; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; align-items: flex-end; }
.inline { display: grid; gap: 3px; font-size: 12px; color: var(--muted); }
select { padding: 6px 9px; border: 1px solid var(--line); border-radius: var(--radius-sm); background: #fff; font-size: 12.5px; }
button { padding: 7px 12px; border-radius: var(--radius-pill); border: 1px solid var(--line); background: #fff; font-size: 12.5px; }
button:disabled { opacity: .55; }
.error { background: #fbe3e3; color: #7f1d1d; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
.loading { background: #f2f2ec; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
code { font-size: 11px; overflow-wrap: anywhere; }
@media (max-width: 1000px) { .two-col, .summary-grid.compact { grid-template-columns: 1fr; } .snapshot { grid-template-columns: 1fr; } }
</style>
