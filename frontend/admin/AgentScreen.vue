<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import AnalyticsChart from './AnalyticsChart.vue';
import { createAgentClient, detailConditions,
  type AgentConditions, type AgentTurn, type Conversation } from '../shared/agent-client';
import { createAnalyticsClient, type Details } from '../shared/analytics-client';
import { useWorkspaceTrade } from '../shared/workspace-session';

const trade = useWorkspaceTrade();
const { askAgent, listConversations, readConversation, retryAgent, startConversation, sqlStatus, prepareSqlIndex } = createAgentClient(trade);
const { details } = createAnalyticsClient(trade);

const props = defineProps<{ initial?: AgentConditions | null; restore?: boolean; role?: string }>();
const conversation = ref<Conversation | null>(null);
const history = ref<Conversation[]>([]);
const question = ref('');
const busy = ref(false);
const error = ref('');
const output = ref<'AUTO' | 'SQL_ONLY' | 'RESULT_ONLY'>('AUTO');
const sql = ref({ enabled: false, ready: false });
const detail = ref<Details | null>(null);
const detailTurn = ref<AgentTurn | null>(null);
const names: Record<string, string> = { paidAmount: '实付金额', paidOrders: '支付订单数', quantity: '销量', refundAmount: '退款金额' };
const states: Record<string, string> = { CHAT: '聊天回复', SQL_GENERATED: 'SQL已生成 · 未执行', QUERY: '查询成功', EXPLAIN: '口径解释', CLARIFY: '待澄清', MISSING_DATA: '缺少数据', RETRYABLE_FAILURE: '可重试失败' };
const tones: Record<string, 'ok' | 'warn' | 'err' | 'info'> = { CHAT: 'info', SQL_GENERATED: 'info', QUERY: 'ok', EXPLAIN: 'info', CLARIFY: 'warn', MISSING_DATA: 'warn', RETRYABLE_FAILURE: 'err' };
const date = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'medium', timeZone: 'Asia/Shanghai' });
const short = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Shanghai' });
const time = (value?: string | null) => value ? date.format(new Date(value)) : '未指定';
const when = (value?: string | null) => value ? short.format(new Date(value)) : '未指定';
const confirmed = computed(() => conversation.value?.confirmed);
const turns = computed(() => conversation.value?.turns ?? []);
const amount = (turn: AgentTurn) => {
  const key = turn.conditions?.metric;
  const value = key ? turn.dashboard?.metrics[key as keyof typeof turn.dashboard.metrics] : null;
  if (value === null || value === undefined) return '无法计算';
  return key?.includes('Amount') ? '¥' + Number(value).toFixed(2) : String(value);
};
const metricName = (turn: AgentTurn) => names[turn.conditions?.metric ?? ''] ?? '指标未指定';
async function perform(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true; error.value = '';
  try { await action(); } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '问数操作失败，请重试。';
  } finally { busy.value = false; }
}
function choose(id: number) {
  return perform(async () => {
    conversation.value = await readConversation(id);
    detail.value = null;
    window.history.replaceState(null, '', '#agent-' + id);
  });
}
function create(initial?: AgentConditions) {
  return perform(async () => {
    conversation.value = await startConversation(initial);
    history.value = await listConversations();
    detail.value = null;
    window.history.replaceState(null, '', '#agent-' + conversation.value.id);
  });
}
function ask() {
  if (!question.value.trim() || !conversation.value) return;
  const submittedQuestion = question.value;
  const submittedOptions = output.value === 'AUTO' ? undefined : { returnSql: output.value === 'SQL_ONLY', returnQueryResult: output.value === 'RESULT_ONLY' };
  return perform(async () => {
    const current = conversation.value!;
    await askAgent(current.id, submittedQuestion, submittedOptions);
    question.value = '';
    conversation.value = await readConversation(current.id);
  });
}
function retry(turn: AgentTurn) {
  if (!conversation.value) return;
  return perform(async () => {
    await retryAgent(conversation.value!.id, turn.id);
    conversation.value = await readConversation(conversation.value!.id);
  });
}
function openDetails(turn: AgentTurn, offset = 0) {
  if (!turn.conditions?.metric) return;
  return perform(async () => {
    detail.value = await details(detailConditions(turn.conditions!, turn.releaseVersion!), turn.conditions!.metric!, offset);
    detailTurn.value = turn;
  });
}
function prepareSql() {
  return perform(async () => { await prepareSqlIndex(); sql.value = await sqlStatus(); });
}
onMounted(async () => {
  try { sql.value = await sqlStatus(); } catch { /* 目录状态失败不阻断普通聊天。 */ }
  await perform(async () => { history.value = await listConversations(); });
  const restored = props.restore && /^#agent-(\d+)$/.exec(window.location.hash);
  if (restored) await choose(Number(restored[1]));
  else await create(props.initial ?? undefined);
});
</script>

<template>
  <section class="agent" aria-labelledby="agent-heading">
    <header class="page-head">
      <div>
        <h2 id="agent-heading">经营问数</h2>
        <p class="sub">贴住看板条件提问；每轮回答都按当时生效的规则版本存档。</p>
      </div>
      <div class="head-actions">
        <label class="history">历史会话
          <select :disabled="busy" :value="conversation?.id" @change="choose(Number(($event.target as HTMLSelectElement).value))">
            <option v-for="item in history" :key="item.id" :value="item.id">会话 {{ item.id }} · {{ when(item.createdAt) }}</option>
          </select>
        </label>
        <button type="button" class="ghost" :disabled="busy" @click="create()">新建空白会话</button>
      </div>
    </header>

    <p v-if="!sql.ready" class="conditions">
      SQL目录未就绪，请由管理员准备索引。
      <button v-if="role === 'ADMIN'" type="button" class="ghost" :disabled="busy" @click="prepareSql">准备SQL目录索引</button>
    </p>
    <div class="thread">
      <div class="thread-body" aria-live="polite">
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <p v-if="busy" class="busy" role="status">正在处理，请稍候…</p>

        <p v-if="confirmed" class="conditions">
          <span class="pill info">看板条件</span>
          已确认：{{ names[confirmed.metric ?? ''] ?? '指标未指定' }} ·
          {{ when(confirmed.rangeStart) }} 至 {{ when(confirmed.rangeEnd) }}（北京时间，结束时刻不含）
          · 品类 {{ confirmed.categoryId ?? '全部' }} · 商品 {{ confirmed.skuId ?? '全部' }}
        </p>

        <p v-if="!turns.length && !busy" class="empty">还没有对话。直接在下方提问，例如「本周家居实付多少」。</p>

        <article v-for="turn in turns" :key="turn.id" class="turn" :data-turn-id="turn.id">
          <div class="turn-user">
            <p>{{ turn.question }}</p>
            <span class="avatar user">运</span>
          </div>
          <div class="turn-ai">
            <span class="avatar ai">AI</span>
            <div class="bubble">
              <div class="turn-meta">
                <span class="pill" :class="tones[turn.status]">{{ states[turn.status] ?? turn.status }}</span>
                <span class="muted">规则版本 {{ turn.releaseVersion ?? "不适用" }}</span>
                <span class="muted">{{ turn.durationMs }} ms</span>
                <span class="muted">{{ time(turn.createdAt) }}</span>
              </div>
              <p class="message">{{ turn.message }}</p>
              <p v-if="turn.pendingFields?.length" class="pending">待补条件：{{ turn.pendingFields.join('、') }}</p>

              <div v-if="turn.sql && turn.outputPreference?.returnSql !== false && !['CHAT', 'EXPLAIN'].includes(turn.status)" class="answer" aria-label="生成SQL">
                <p v-if="turn.executionStatus === 'NOT_EXECUTED' || turn.status === 'SQL_GENERATED'">未执行查询</p>
                <p v-if="!turn.sqlResult">目录版本 {{ turn.schemaVersion }} · 统计截至 {{ time(turn.sqlAsOf) }}</p>
                <p v-if="turn.conditions && !turn.sqlResult">统计范围 {{ time(turn.conditions.rangeStart) }} 至 {{ time(turn.conditions.rangeEnd) }} · 品类 {{ turn.conditions.categoryId ?? '全部' }} · 商品 {{ turn.conditions.skuId ?? '全部' }}</p>
                <pre>{{ turn.sql }}</pre>
                <template v-if="turn.comparisonSql"><p>上周同期 SQL（相同规则与筛选，区间前移7天）</p><pre>{{ turn.comparisonSql }}</pre><p>绑定参数：{{ JSON.stringify(turn.comparisonParameters) }}</p></template>
                <p v-if="turn.sqlParameters?.length">绑定参数：{{ JSON.stringify(turn.sqlParameters) }}</p>
                <p v-if="turn.calculation">{{ turn.calculation }}</p>
              </div>
              <div v-if="turn.sqlResult && turn.outputPreference?.returnQueryResult !== false" class="answer">
                <p>目录版本 {{ turn.schemaVersion }} · 统计截至 {{ time(turn.sqlAsOf) }} · 执行于 {{ time(turn.sqlResult.executedAt) }}</p>
                <p v-if="turn.conditions">统计范围 {{ time(turn.conditions.rangeStart) }} 至 {{ time(turn.conditions.rangeEnd) }} · 品类 {{ turn.conditions.categoryId ?? '全部' }} · 商品 {{ turn.conditions.skuId ?? '全部' }}</p>
                <p v-for="filter in turn.conditions?.filters" :key="filter.field + filter.operator">{{ filter.field }} {{ filter.operator }} {{ filter.values.map(value => value.value).join('、') }}</p>
                <p v-if="turn.sqlResult.truncated" class="pending">结果已截断，请缩小范围；当前显示 {{ turn.sqlResult.rows.length }} 行。</p>
                <div class="sql-table"><table aria-label="SQL查询结果" class="detail-table">
                  <thead><tr><th v-for="(column, index) in turn.sqlResult.columns" :key="index" :title="column.type">{{ column.name }}{{ column.unit ? '（' + column.unit + '）' : '' }}</th></tr></thead>
                  <tbody><tr v-for="(row, index) in turn.sqlResult.rows" :key="index"><td v-for="(value, cell) in row" :key="cell">{{ value === null ? '—' : String(value) }}</td></tr></tbody>
                </table></div>
                <div v-if="turn.comparisonResult"><p>上周同期（同一规则版本）</p><table aria-label="同期查询结果" class="detail-table"><thead><tr><th v-for="column in turn.comparisonResult.columns" :key="column.name">{{ column.name }} {{ column.unit }}</th></tr></thead><tbody><tr v-for="(row, index) in turn.comparisonResult.rows" :key="index"><td v-for="(value, cell) in row" :key="cell">{{ value === null ? '—' : String(value) }}</td></tr></tbody></table></div>
                <p v-if="!turn.sqlResult.rows.length">所选条件没有匹配记录。</p><p class="muted">— 表示空值，不代表 0。</p>
              </div>
              <div v-if="turn.dashboard" class="answer">
                <div class="answer-head">
                  <span class="muted">{{ metricName(turn) }}</span>
                  <strong class="value num">{{ amount(turn) }}</strong>
                </div>
                <p class="muted">{{ when(turn.dashboard.range.start) }} 至 {{ when(turn.dashboard.range.end) }}（结束时刻不含）
                  · 数据更新 {{ when(turn.dashboard.dataUpdatedAt) }}</p>
                <p v-if="turn.dashboard.comparison" class="muted">上周同期：
                  {{ turn.dashboard.comparison.previousMetrics[turn.conditions?.metric as keyof typeof turn.dashboard.metrics] ?? '无法计算' }}
                  · {{ when(turn.dashboard.comparison.range.start) }} 至 {{ when(turn.dashboard.comparison.range.end) }}</p>
                <div v-if="turn.dashboard.trend.length" class="chart">
                  <AnalyticsChart :points="turn.dashboard.trend" :label="metricName(turn)"
                    :unit="turn.conditions?.metric?.includes('Amount') ? '元' : '数量'" />
                </div>
                <table v-if="turn.conditions?.groupBy === 'CATEGORY' || turn.conditions?.groupBy === 'SKU'" class="rank">
                  <caption>{{ turn.conditions.groupBy === 'CATEGORY' ? '品类排行' : '商品排行' }}</caption>
                  <tbody><tr v-for="bucket in (turn.conditions.groupBy === 'CATEGORY' ? turn.dashboard.categoryRanking : turn.dashboard.productRanking)"
                    :key="bucket.key"><th>{{ bucket.label }}</th><td class="num">{{ bucket.value }}</td></tr></tbody>
                </table>
                <button type="button" class="ghost sm" :disabled="busy" @click="openDetails(turn)">查看本轮授权明细</button>
              </div>

              <details v-if="turn.evidence?.length" class="evidence">
                <summary>口径与来源证据（{{ turn.evidence.length }}）</summary>
                <ul><li v-for="(item, index) in turn.evidence" :key="item.entryId + '-' + index">
                  <span class="pill info">{{ item.source }}</span>
                  {{ item.title }} <span class="muted">· {{ item.version }}</span>
                  <p>{{ item.body }}</p>
                </li></ul>
              </details>

              <div class="turn-actions">
                <button v-if="turn.status === 'RETRYABLE_FAILURE'" type="button" class="ghost sm" :disabled="busy" @click="retry(turn)">按原条件重试</button>
                <span v-if="turn.retryOf" class="muted">重试原轮次 {{ turn.retryOf }}</span>
              </div>
            </div>
          </div>
        </article>

        <section v-if="detail" aria-label="本轮授权明细" class="detail">
          <div class="detail-head">
            <h3>本轮授权明细 · {{ detail.ruleVersion }}</h3>
            <button type="button" class="ghost sm" @click="detail = null">收起</button>
          </div>
          <p v-if="!detail.items.length" class="muted">所选区间暂无交易。</p>
          <table v-else class="detail-table"><thead><tr><th>订单</th><th>商品</th><th>品类</th><th>件数</th><th>金额</th></tr></thead>
            <tbody><tr v-for="(item, index) in detail.items" :key="index"><td>{{ item.orderNumber }}</td>
              <td>{{ item.productName }}</td><td>{{ item.categoryName }}</td><td class="num">{{ item.quantity }}</td><td class="num">{{ item.amount }}</td></tr></tbody></table>
          <div class="detail-actions">
            <button v-if="detail.offset > 0" type="button" class="ghost sm" :disabled="busy" @click="openDetails(detailTurn!, Math.max(0, detail.offset - 20))">上一页</button>
            <button v-if="detail.hasMore" type="button" class="ghost sm" :disabled="busy" @click="openDetails(detailTurn!, detail.offset + 20)">下一页</button>
          </div>
        </section>
      </div>

      <form class="composer" @submit.prevent="ask">
        <label class="sr-only" for="agent-question">经营问题</label>
        <div class="composer-input">
        <textarea id="agent-question" v-model="question" maxlength="1000" rows="2" :disabled="busy"
          placeholder="问一个经营问题，例如：本周家居实付多少" aria-label="经营问题"></textarea>
        <fieldset class="output-options"><legend class="sr-only">本轮输出选择</legend>
          <label><input v-model="output" type="radio" name="agent-output" value="SQL_ONLY" />仅生成 SQL</label>
          <label><input v-model="output" type="radio" name="agent-output" value="RESULT_ONLY" />仅返回查询结果</label>
          <button type="button" class="ghost sm" @click="output = 'AUTO'">恢复默认</button>
        </fieldset>
        </div>
        <button type="submit" class="primary" :disabled="busy || !question.trim() || !conversation">发送问题</button>
      </form>
    </div>
  </section>
</template>

<style scoped>
.composer-input { display: flex; flex-direction: column; gap: 8px; flex: 1; min-width: 0; }
.output-options { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; margin: 0; padding: 0; border: 0; font-size: 12px; }
.output-options label { display: flex; gap: 4px; align-items: center; }
.sql-table { max-height: 340px; overflow: auto; }
pre { white-space: pre-wrap; overflow-wrap: anywhere; max-height: 200px; overflow: auto; }
.agent { display: flex; flex-direction: column; gap: 14px; max-width: 1080px; margin: 0 auto; height: calc(100vh - 116px); }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.page-head h2 { margin: 0; font-size: 22px; }
.sub { margin: 6px 0 0; font-size: 12px; color: var(--muted); }
.head-actions { display: flex; align-items: center; gap: 8px; }
.history { display: flex; align-items: center; gap: 6px; font-size: 12px; color: var(--muted); }
.history select { height: 32px; max-width: 220px; padding: 0 8px; font-size: 12px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); }
.thread { display: flex; flex-direction: column; min-height: 0; flex: 1; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-md); overflow: hidden; }
.thread-body { flex: 1; min-height: 0; overflow-y: auto; padding: 18px 20px; display: flex; flex-direction: column; gap: 14px; }
.conditions { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin: 0; padding: 10px 12px; font-size: 12px; color: var(--muted); background: var(--bg); border-radius: var(--radius-sm); }
.empty { margin: auto; color: var(--muted); font-size: 13px; }
.turn { display: flex; flex-direction: column; gap: 10px; }
.turn-user { display: flex; justify-content: flex-end; align-items: flex-start; gap: 8px; }
.turn-user p { max-width: 70%; margin: 0; padding: 9px 13px; font-size: 13px; color: #fff; background: var(--accent); border-radius: 12px 2px 12px 12px; }
.turn-ai { display: flex; gap: 8px; align-items: flex-start; }
.avatar { display: grid; place-items: center; flex: none; width: 28px; height: 28px; border-radius: 8px; font-size: 11px; font-weight: 600; }
.avatar.user { width: 24px; height: 24px; color: var(--muted); background: var(--bg); }
.avatar.ai { color: #fff; background: var(--ink); }
.bubble { flex: 1; min-width: 0; max-width: 88%; padding: 12px 14px; background: var(--bg); border: 1px solid var(--line); border-radius: 2px 12px 12px 12px; }
.turn-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-bottom: 6px; font-size: 11.5px; }
.message { margin: 0; font-size: 13.5px; line-height: 1.65; }
.pending { margin: 6px 0 0; font-size: 12.5px; color: var(--warn); }
.answer { display: flex; flex-direction: column; gap: 6px; margin-top: 10px; padding-top: 10px; border-top: 1px solid var(--line); }
.answer-head { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; }
.answer .value { font-size: 22px; font-weight: 650; }
.answer p { margin: 0; font-size: 12px; }
.chart { height: 200px; margin: 4px 0; overflow: hidden; }
.chart :deep(.trend-chart) { height: 200px; }
.rank { width: 100%; border-collapse: collapse; font-size: 12px; }
.rank caption { text-align: left; padding: 4px 0; color: var(--muted); font-size: 11.5px; }
.rank th, .rank td { padding: 5px 0; border-bottom: 1px solid var(--line); text-align: left; font-weight: 400; }
.rank td { text-align: right; }
.evidence { margin-top: 10px; font-size: 12px; }
.evidence summary { color: var(--muted); cursor: pointer; }
.evidence ul { list-style: none; margin: 8px 0 0; padding: 0; display: flex; flex-direction: column; gap: 8px; }
.evidence li { padding: 8px 10px; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); }
.evidence p { margin: 4px 0 0; color: var(--muted); }
.turn-actions { display: flex; align-items: center; gap: 10px; margin-top: 8px; }
.turn-actions .muted { font-size: 12px; }
.detail { border: 1px solid var(--line); border-radius: var(--radius-md); padding: 14px; background: var(--surface); }
.detail-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; }
.detail-head h3 { margin: 0; font-size: 14px; }
.detail-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.detail-table th, .detail-table td { padding: 7px 6px; text-align: left; border-bottom: 1px solid var(--line); }
.detail-table th { color: var(--muted); font-weight: 500; }
.detail-actions { display: flex; gap: 8px; margin-top: 8px; }
.composer { display: flex; gap: 10px; align-items: flex-end; padding: 12px 14px; border-top: 1px solid var(--line); background: var(--surface); }
.composer textarea { flex: 1; min-height: 44px; max-height: 120px; padding: 10px 12px; font: inherit; font-size: 13px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); resize: none; }
.composer textarea:focus { outline: 2px solid var(--accent-soft); border-color: var(--accent); }
.primary { height: 44px; padding: 0 18px; font-size: 13px; color: var(--accent-ink); background: var(--accent); border: 0; border-radius: var(--radius-pill); }
.primary:disabled { opacity: .55; }
.ghost { height: 34px; padding: 0 14px; font-size: 13px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-pill); }
.sm { height: 30px; padding: 0 12px; font-size: 12px; }
.ghost:disabled { opacity: .55; }
.busy { margin: 0; color: var(--muted); font-size: 12px; }
.error { margin: 0; padding: 10px 12px; color: var(--err); background: color-mix(in srgb, var(--err) 8%, #fff); border-radius: var(--radius-sm); font-size: 13px; }
.muted { color: var(--muted); }
.sr-only { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; border: 0; }
@media (max-width: 760px) { .agent { height: auto; } .thread-body { max-height: 70vh; } }
</style>
