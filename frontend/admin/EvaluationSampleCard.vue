<script setup lang="ts">
import { computed } from 'vue';
import type { EvaluationAttempt, EvaluationSampleReport, EvaluationScore } from '../shared/evaluation-client';
import { amountDifference, differenceLabel, formatTime, fraction, metricText, percent, scoreText, statusLabel, statusTone } from '../shared/evaluation-view';

const props = defineProps<{ sample: EvaluationSampleReport; compact?: boolean }>();
const latestScoring = computed<EvaluationAttempt | null>(() => {
  const attempts = props.sample.attempts.filter(item => item.kind === 'SCORING');
  return attempts.length ? attempts[attempts.length - 1] : null;
});
const latestScore = computed<EvaluationScore | null>(() => {
  if (!latestScoring.value?.scores.length) return null;
  return latestScoring.value.scores[0];
});
const claims = computed(() => {
  const details = latestScore.value?.details as { claims?: { statement: string; supported: boolean }[] } | null | undefined;
  return Array.isArray(details?.claims) ? details.claims : [];
});
const judgeInfo = computed(() => {
  const details = latestScore.value?.details as { engineVersion?: string; judgeConfigHash?: string } | null | undefined;
  if (!details?.engineVersion) return '';
  return `${details.engineVersion} · 配置摘要 ${details.judgeConfigHash ?? '—'}`;
});
const kindText: Record<string, string> = { EXECUTION: '执行', SCORING: '评分' };

function scoreClaims(score: EvaluationScore): { statement: string; supported: boolean }[] {
  const details = score.details as { claims?: { statement: string; supported: boolean }[] } | null | undefined;
  return Array.isArray(details?.claims) ? details.claims : [];
}
function pretty(value: unknown): string {
  if (value === null || value === undefined) return '—';
  try { return JSON.stringify(value, null, 2); } catch { return String(value); }
}
function cell(value: unknown): string {
  return value === null || value === undefined ? 'NULL' : String(value);
}
</script>

<template>
  <article class="sample-card" :aria-label="'样本 ' + sample.caseKey">
    <header class="sample-head">
      <div>
        <h4>{{ sample.caseKey }} · {{ sample.question }}</h4>
        <p class="meta">
          <span class="pill" :class="statusTone(sample.sampleStatus)">{{ statusLabel(sample.sampleStatus) }}</span>
          <span>预期 {{ statusLabel(sample.expectedBehavior) }}</span>
          <span>实际 {{ statusLabel(sample.actualRoute) }}</span>
          <span>执行{{ sample.executionSucceeded ? '成功' : '未成功' }}</span>
          <span v-if="sample.durationMs !== null">耗时 {{ sample.durationMs }} ms</span>
          <span v-if="sample.executionAttemptNo !== null">执行尝试 #{{ sample.executionAttemptNo }}</span>
        </p>
      </div>
      <div class="score-box">
        <span class="muted">Faithfulness</span>
        <b>{{ scoreText(sample.faithfulnessScore, sample.scoringStatus, sample.scoringReason) }}</b>
      </div>
    </header>

    <p v-if="sample.baselineError" class="alert err" role="alert">
      参考基线 ERROR：{{ sample.referenceErrorCode }}（基线自身失败，不误诊为 Agent 错答）
    </p>
    <p v-if="sample.scoringError" class="alert err" role="alert">
      评分 ERROR：{{ sample.scoringReason || 'ERROR' }}（不赋伪造数值，整批不可判通过）
    </p>
    <p v-else-if="sample.scoringStatus === 'NOT_APPLICABLE'" class="alert warn">
      评分 N/A：{{ sample.scoringReason || 'NO_CLAIMS' }}（数据对账仍独立计算）
    </p>
    <p v-else-if="!sample.scoringStatus" class="alert warn">评分未完成：尚无评分记录，不计入平均分。</p>
    <p v-if="sample.scoringStatus === 'SUCCESS'" class="score-detail">
      判定依据：
      <span v-if="!claims.length">无可核查声明</span>
      <span v-for="(claim, index) in claims" :key="index" class="claim" :class="claim.supported ? 'ok' : 'bad'">
        {{ claim.statement }}（{{ claim.supported ? '支持' : '不支持' }}）
      </span>
      <small v-if="judgeInfo">{{ judgeInfo }}</small>
    </p>

    <section v-if="sample.comparison" class="block" aria-label="经营结果对账">
      <h5>经营结果对账</h5>
      <p class="checks">
        <span>结果{{ sample.comparison.resultMatch ? '匹配' : '不匹配' }}</span>
        <span>列{{ sample.comparison.columnsMatch ? '一致' : '不一致' }}</span>
        <span>行{{ sample.comparison.rowsMatch ? '一致' : '不一致' }}</span>
        <span>顺序{{ sample.comparison.orderMatch ? '一致' : '不一致' }}</span>
        <span v-if="sample.comparison.conditionsMatch !== null">条件{{ sample.comparison.conditionsMatch ? '一致' : '不一致' }}</span>
        <span v-if="sample.comparison.truncated">结果已截断（判失败）</span>
        <span>端到端{{ sample.comparison.endToEndPass ? '通过' : '未通过' }}</span>
        <span>标准 {{ sample.comparison.expectedRowCount }} 行 / 实际 {{ sample.comparison.actualRowCount }} 行</span>
      </p>
      <ul v-if="sample.comparison.differences.length" class="differences">
        <li v-for="(difference, index) in sample.comparison.differences" :key="index">
          {{ differenceLabel(difference) }}
          <span class="muted">标准 {{ difference.expected ?? '—' }} · 实际 {{ difference.actual ?? '—' }}</span>
          <span v-if="difference.detail"> · {{ difference.detail }}</span>
        </li>
      </ul>
    </section>

    <div class="two-col">
      <section class="block" aria-label="参考标准">
        <h5>参考标准</h5>
        <p v-if="sample.referenceStatus !== 'NOT_CONFIGURED'" class="muted">参考状态 {{ statusLabel(sample.referenceStatus) }} {{ sample.referenceErrorCode || '' }}</p>
        <template v-if="sample.reference">
          <p class="muted">排序 {{ sample.reference.ordered ? '有序' : '无序' }} · 精度 {{ sample.reference.scale }} · {{ sample.reference.roundingMode }}</p>
          <table class="data">
            <thead><tr><th v-for="column in sample.reference.columns" :key="column.name">{{ column.name }}<small v-if="column.unit">（{{ column.unit }}）</small></th></tr></thead>
            <tbody><tr v-for="(row, r) in sample.reference.rows" :key="r"><td v-for="(value, c) in row" :key="c">{{ cell(value) }}</td></tr></tbody>
          </table>
          <p v-if="!sample.reference.rows.length" class="muted">标准结果为零行。</p>
          <details><summary>参考 SQL 与参数</summary><pre>{{ sample.reference.sql }}</pre><pre>{{ pretty(sample.reference.parameters) }}</pre></details>
        </template>
        <p v-else class="muted">未配置参考标准（{{ sample.referenceStatus }}）。</p>
      </section>

      <section class="block" aria-label="实际结果">
        <h5>实际结果</h5>
        <template v-if="sample.sqlResult">
          <p class="muted">
            执行 {{ formatTime(sample.sqlResult.executedAt) }} · {{ sample.sqlResult.durationMs }} ms
            <span v-if="sample.sqlResult.truncated"> · 已截断</span>
          </p>
          <table class="data">
            <thead><tr><th v-for="column in sample.sqlResult.columns" :key="column.name">{{ column.name }}<small v-if="column.unit">（{{ column.unit }}）</small></th></tr></thead>
            <tbody><tr v-for="(row, r) in sample.sqlResult.rows" :key="r"><td v-for="(value, c) in row" :key="c">{{ cell(value) }}</td></tr></tbody>
          </table>
          <p v-if="!sample.sqlResult.rows.length" class="muted">实际结果为零行。</p>
        </template>
        <p v-else class="muted">{{ sample.queryExecuted ? '未取得实际结果快照。' : '未执行经营查询。' }}</p>
        <p v-if="sample.calculation"><b>口径说明：</b>{{ sample.calculation }}</p>
        <p v-if="sample.message" class="muted">{{ sample.message }}</p>
        <details v-if="sample.sql || sample.sqlParameters.length || sample.conditions">
          <summary>实际 SQL、参数与条件</summary>
          <pre v-if="sample.sql">{{ sample.sql }}</pre>
          <pre v-if="sample.sqlParameters.length">{{ pretty(sample.sqlParameters) }}</pre>
          <pre v-if="sample.conditions">{{ pretty(sample.conditions) }}</pre>
        </details>
        <p v-if="sample.audit" class="audit">
          审计关联：{{ sample.audit.agentRunId || '—' }} · 会话 {{ sample.audit.conversationId ?? '—' }} · 轮次 {{ sample.audit.turnId ?? '—' }}
          <span v-if="sample.audit.executedAt"> · 执行 {{ formatTime(sample.audit.executedAt) }}</span>
        </p>
      </section>
    </div>

    <section v-if="sample.relevantKnowledgeGroups !== null" class="block" aria-label="知识标注">
      <h5>标准知识标注</h5>
      <p class="muted">
        相关知识组：{{ sample.relevantKnowledgeGroups.length ? sample.relevantKnowledgeGroups.map(group => group.join('/')).join('；') : '已审核无相关知识' }}
        · 必需组：{{ sample.requiredKnowledgeGroups?.length ? sample.requiredKnowledgeGroups.map(group => group.join('/')).join('；') : '未设置' }}
      </p>
    </section>

    <section class="block" aria-label="召回与评分证据">
      <h5>召回与证据</h5>
      <p v-if="!sample.retrievals.length" class="muted">没有检索证据记录。</p>
      <div v-for="retrieval in sample.retrievals" :key="retrieval.domain + retrieval.phase + retrieval.source" class="retrieval" :aria-label="'检索 ' + retrieval.domain + ' ' + retrieval.phase + ' ' + retrieval.source">
        <p class="retrieval-head">
          <b>{{ retrieval.domain }} · {{ retrieval.phase }} · {{ retrieval.source }}</b>
          <span class="muted">K={{ retrieval.requestedK }} · 返回 {{ retrieval.metrics.actualReturnedCount }}</span>
          <span v-if="retrieval.status === 'ERROR'" class="pill err">ERROR {{ retrieval.errorCode }}</span>
        </p>
        <p v-if="retrieval.metrics.status === 'NOT_APPLICABLE'" class="muted">
          N/A · {{ retrieval.metrics.applicabilityReason === 'AUDITED_EMPTY' ? '已审核无相关知识' : '未标注' }}
          <span v-if="retrieval.metrics.applicabilityReason === 'AUDITED_EMPTY'"> · 无关召回 {{ retrieval.metrics.unrelatedRecallCount }}</span>
        </p>
        <p v-else-if="retrieval.metrics.status === 'ERROR'" class="error-text">ERROR · 检索依赖失败，不冒充空召回</p>
        <div v-else class="metrics">
          <span>Recall@K {{ fraction(retrieval.metrics.recallHits, retrieval.metrics.recallTotal) }} = {{ metricText(retrieval.metrics.recall, retrieval.metrics.status) }}</span>
          <span>Precision@K {{ fraction(retrieval.metrics.precisionHits, retrieval.metrics.precisionTotal) }} = {{ metricText(retrieval.metrics.precision, retrieval.metrics.status) }}</span>
          <span>MRR@K {{ retrieval.metrics.firstRelevantRank ? '1/' + retrieval.metrics.firstRelevantRank : '0' }} = {{ metricText(retrieval.metrics.mrr, retrieval.metrics.status) }}</span>
          <span>必需知识齐全率 {{ retrieval.metrics.requiredComplete === null ? 'N/A' : retrieval.metrics.requiredComplete ? '通过' : '未通过' }}</span>
        </div>
        <ol v-if="retrieval.hits.length" class="hits">
          <li v-for="hit in retrieval.hits" :key="hit.rank + hit.entryId">
            <span class="pill info">#{{ hit.rank }}</span>
            <b>{{ hit.entryId }}</b>
            <span>{{ hit.title || '无标题' }}</span>
            <span class="muted">{{ hit.knowledgeType || 'UNKNOWN' }} · 目标 {{ hit.targetId || '—' }} · v{{ hit.version || '—' }} · {{ hit.reason }}</span>
            <span v-if="hit.score !== null" class="muted">得分 {{ hit.score }}</span>
              <span v-if="hit.distance != null" class="muted">余弦距离 {{ hit.distance }}（得分=1−距离）</span>
          </li>
        </ol>
      </div>

      <h5>尝试与历史成绩</h5>
      <p v-if="!sample.attempts.length" class="muted">暂无尝试记录。</p>
      <ul class="attempts">
        <li v-for="attempt in sample.attempts" :key="attempt.id">
          <b>尝试 {{ kindText[attempt.kind] ?? attempt.kind }} #{{ attempt.attemptNo }}</b>
          <span class="pill" :class="statusTone(attempt.status)">{{ statusLabel(attempt.status) }}</span>
          <span class="muted">{{ formatTime(attempt.createdAt) }}<span v-if="attempt.errorCode"> · {{ attempt.errorCode }}</span></span>
          <ul v-if="attempt.scores.length" class="score-history">
            <li v-for="score in attempt.scores" :key="score.id">
              {{ score.metricId }} v{{ score.metricVersion }} · {{ score.status }} ·
              {{ scoreText(score.score, score.status, score.reason) }}
              <span v-for="(claim, index) in scoreClaims(score)" :key="index" class="claim" :class="claim.supported ? 'ok' : 'bad'">
                {{ claim.statement }}（{{ claim.supported ? '支持' : '不支持' }}）
              </span>
            </li>
          </ul>
        </li>
      </ul>
    </section>
  </article>
</template>

<style scoped>
.sample-card { background: #fff; border: 1px solid var(--line); border-radius: var(--radius-md); padding: 18px; margin-bottom: 14px; }
.sample-head { display: flex; justify-content: space-between; gap: 16px; align-items: flex-start; }
.sample-head h4 { margin: 0 0 8px; font-size: 15px; }
.meta { display: flex; flex-wrap: wrap; gap: 10px; margin: 0; font-size: 12px; color: var(--muted); align-items: center; }
.score-box { display: grid; text-align: right; gap: 4px; min-width: 150px; }
.score-box b { font-size: 18px; }
.block { margin-top: 14px; border-top: 1px solid var(--line); padding-top: 12px; }
.block h5 { margin: 0 0 8px; font-size: 13px; }
.alert { padding: 8px 12px; border-radius: var(--radius-sm); font-size: 12.5px; margin: 10px 0 0; }
.alert.err { background: #fbe3e3; color: #7f1d1d; }
.alert.warn { background: #fff7e6; color: #7a4b00; }
.error-text { color: #7f1d1d; font-size: 12.5px; }
.score-detail { font-size: 12.5px; color: var(--muted); display: flex; flex-wrap: wrap; gap: 6px; align-items: center; margin: 8px 0 0; }
.claim { padding: 2px 8px; border-radius: var(--radius-pill); font-size: 11.5px; }
.claim.ok { background: #e5f8ec; color: #0b6b3a; }
.claim.bad { background: #fbe3e3; color: #7f1d1d; }
.two-col { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
.checks { display: flex; flex-wrap: wrap; gap: 10px; font-size: 12.5px; margin: 0; }
.differences { margin: 8px 0 0; padding-left: 18px; font-size: 12.5px; display: grid; gap: 4px; }
.data { width: 100%; border-collapse: collapse; font-size: 12px; margin: 6px 0; }
.data th, .data td { border: 1px solid var(--line); padding: 5px 8px; text-align: left; }
.data th { background: #f7f7f4; font-weight: 500; }
pre { white-space: pre-wrap; word-break: break-word; background: #f7f7f4; border-radius: var(--radius-sm); padding: 8px; font-size: 11.5px; margin: 6px 0; }
.audit { font-size: 12px; color: var(--muted); margin: 8px 0 0; }
.retrieval { border: 1px solid var(--line); border-radius: var(--radius-sm); padding: 10px; margin-bottom: 8px; }
.retrieval-head { display: flex; flex-wrap: wrap; gap: 10px; margin: 0 0 6px; font-size: 12.5px; align-items: center; }
.metrics { display: flex; flex-wrap: wrap; gap: 12px; font-size: 12.5px; }
.hits { padding-left: 20px; display: grid; gap: 4px; font-size: 12px; margin: 8px 0 0; }
.attempts { list-style: none; padding: 0; display: grid; gap: 8px; margin: 8px 0 0; font-size: 12.5px; }
.attempts > li { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; border-bottom: 1px dashed var(--line); padding-bottom: 6px; }
.score-history { width: 100%; margin: 4px 0 0; padding-left: 16px; display: grid; gap: 3px; }
.muted { color: var(--muted); }
@media (max-width: 1000px) { .two-col { grid-template-columns: 1fr; } .sample-head { flex-direction: column; } .score-box { text-align: left; } }
</style>
