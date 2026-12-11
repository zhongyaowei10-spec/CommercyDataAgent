<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { ElTable, ElTableColumn } from 'element-plus';
import 'element-plus/es/components/table/style/css';
import 'element-plus/es/components/table-column/style/css';
import AnalyticsChart from './AnalyticsChart.vue';
import { createAnalyticsClient, type AnalyticsFilters, type Dashboard, type Details, type Options } from '../shared/analytics-client';
import { yuan } from '../shared/trade-client';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { adminHash } from './admin-navigation';
import { dashboardConditions, type AgentConditions } from '../shared/agent-client';

const props = defineProps<{ navigation?: { filters: AnalyticsFilters; revision: number } }>();
const emit = defineEmits<{ applied: [filters: AnalyticsFilters]; ask: [conditions: AgentConditions] }>();
const trade = useWorkspaceTrade();
const { dashboard, details } = createAnalyticsClient(trade);
const { getTrade } = trade;
const filters = reactive({ startDate: '', endDate: '', period: 'RECENT_7_DAYS', skuId: '', categoryId: '', compare: false });
let querySequence = 0;

function restoreFilters(selected: AnalyticsFilters) {
  Object.assign(filters, { startDate: selected.startDate ?? '', endDate: selected.endDate ?? '',
    period: selected.startDate ? 'CUSTOM' : selected.period ?? 'RECENT_7_DAYS',
    skuId: selected.skuId ?? '', categoryId: selected.categoryId ?? '', compare: selected.compare ?? false });
}
restoreFilters(props.navigation?.filters ?? {});
const result = ref<Dashboard | null>(null);
const detail = ref<Details | null>(null);
const options = ref<Options>({ products: [], categories: [] });
const applied = ref<AnalyticsFilters>({});
const detailFilters = ref<AnalyticsFilters>({});
const metric = ref('paidAmount');
const pending = ref(false);
const optionsLoading = ref(false);
const optionsError = ref('');
const detailPending = ref(false);
const error = ref('');
const detailError = ref('');
const metricNames = { paidAmount: '实付金额', paidOrders: '支付订单数', quantity: '销量', refundAmount: '退款金额' };
const money = (amount: number | null) => amount === null ? '无法计算' : yuan(amount);
const date = new Intl.DateTimeFormat('zh-CN', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Shanghai',
});
const empty = computed(() => result.value && !result.value.trend.length && !result.value.metrics.refundAmount);
const scopeDescription = computed(() => {
  if (!result.value) return '';
  return date.format(new Date(result.value.range.start)) + ' 至 ' + date.format(new Date(result.value.range.end)) + '（结束时刻不含）';
});
const periodLabel = computed(() => {
  if (filters.period === 'RECENT_7_DAYS') return '近 7 天';
  if (filters.period === 'THIS_WEEK') return '本周';
  return filters.startDate && filters.endDate ? filters.startDate + ' 至 ' + filters.endDate : '所选区间';
});
const refundRate = computed(() => {
  if (!result.value || !result.value.metrics.paidAmount) return '0%';
  return (result.value.metrics.refundAmount ?? 0) / result.value.metrics.paidAmount * 100 + '%';
});
const updatedAt = computed(() => {
  if (!result.value) return '—';
  return date.format(new Date(result.value.dataUpdatedAt ?? result.value.queriedAt));
});

function selectedFilters(): AnalyticsFilters {
  const selected: AnalyticsFilters = { skuId: filters.skuId, categoryId: filters.categoryId, compare: filters.compare };
  if (filters.period === 'CUSTOM') {
    selected.startDate = filters.startDate;
    selected.endDate = filters.endDate;
  } else {
    selected.period = filters.period as 'RECENT_7_DAYS' | 'THIS_WEEK';
  }
  return selected;
}

async function query(restore = false) {
  if (pending.value && !restore) return;
  const sequence = ++querySequence;
  pending.value = true;
  error.value = '';
  detailPending.value = false;
  detailError.value = '';
  detail.value = null;
  result.value = null;
  try {
    if (filters.period === 'CUSTOM' && (!filters.startDate || !filters.endDate)) {
      throw new Error('请选择完整的开始日期和结束日期。');
    }
    const selected = selectedFilters();
    const response = await dashboard(selected);
    if (sequence !== querySequence) return;
    result.value = response;
    applied.value = { ...selected, ruleVersion: result.value.ruleVersion,
      rangeStart: result.value.range.start, rangeEnd: result.value.range.end };
    emit('applied', selected);
  } catch (failure) {
    if (sequence !== querySequence) return;
    error.value = failure instanceof Error ? failure.message : '经营数据读取失败，请重试。';
  } finally {
    if (sequence === querySequence) pending.value = false;
  }
}

async function openDetails(selectedMetric = 'paidAmount', changes: AnalyticsFilters = {}, offset = 0) {
  if (pending.value || detailPending.value) return;
  const sequence = querySequence;
  detailPending.value = true;
  detailError.value = '';
  try {
    const selected = { ...applied.value, ...changes };
    if (changes.startDate && changes.endDate && applied.value.rangeStart && applied.value.rangeEnd) {
      const lower = new Date(changes.startDate + 'T00:00:00+08:00').getTime();
      const upper = new Date(changes.endDate + 'T00:00:00+08:00').getTime() + 86400000;
      selected.rangeStart = new Date(Math.max(lower, new Date(applied.value.rangeStart).getTime())).toISOString();
      selected.rangeEnd = new Date(Math.min(upper, new Date(applied.value.rangeEnd).getTime())).toISOString();
    }
    const response = await details(selected, selectedMetric, offset);
    if (sequence !== querySequence) return;
    detail.value = response;
    detailFilters.value = selected;
    metric.value = selectedMetric;
  } catch (failure) {
    if (sequence !== querySequence) return;
    detail.value = null;
    detailError.value = failure instanceof Error ? failure.message : '明细读取失败，请重试。';
  } finally {
    if (sequence === querySequence) detailPending.value = false;
  }
}

function nextPage(offset: number) {
  return openDetails(metric.value, detailFilters.value, offset);
}

async function loadOptions() {
  if (optionsLoading.value) return;
  optionsLoading.value = true;
  optionsError.value = '';
  try {
    options.value = await getTrade<Options>('/api/admin/analytics/options');
  } catch (failure) {
    optionsError.value = failure instanceof Error ? failure.message : '筛选选项加载失败，请重试。';
  } finally {
    optionsLoading.value = false;
  }
}

onMounted(() => Promise.all([loadOptions(), query()]));
watch(() => props.navigation, navigation => {
  if (!navigation) return;
  restoreFilters(navigation.filters);
  if (result.value && adminHash('analytics', applied.value) === adminHash('analytics', navigation.filters)) {
    // 即使已有匹配结果，也要使更早的在途查询失效。
    querySequence++;
    pending.value = false;
    detailPending.value = false;
    return;
  }
  void query(true);
});
onBeforeUnmount(() => { querySequence++; });
</script>

<template>
  <section class="page" aria-labelledby="analytics-heading">
    <header class="page-head">
      <div>
        <h2 id="analytics-heading">经营看板</h2>
        <p class="sub">数据截至 {{ updatedAt }} · 生效版本 {{ result?.ruleVersion ?? '—' }} · 口径按生效版本计算</p>
      </div>
      <div class="head-actions">
        <button type="button" class="ghost" disabled title="导出能力即将开放">导出</button>
        <button type="button" class="primary" :disabled="pending || !result"
          @click="emit('ask', dashboardConditions(applied))">带当前条件问数</button>
      </div>
    </header>

    <form class="filters" @submit.prevent="query()">
      <fieldset :disabled="pending || detailPending || optionsLoading">
        <legend>统计条件</legend>
        <label>统计区间
          <select v-model="filters.period">
            <option value="RECENT_7_DAYS">最近七天</option>
            <option value="THIS_WEEK">本周截至当前</option>
            <option value="CUSTOM">自定义日期</option>
          </select>
        </label>
        <label>开始日期 <input v-model="filters.startDate" type="date" @input="filters.period = 'CUSTOM'"></label>
        <label>结束日期 <input v-model="filters.endDate" type="date" @input="filters.period = 'CUSTOM'"></label>
        <label>商品
          <select v-model="filters.skuId"><option value="">全部商品</option>
            <option v-for="item in options.products" :key="item.key" :value="item.key">{{ item.label }}</option>
          </select>
        </label>
        <label>品类
          <select v-model="filters.categoryId"><option value="">全部品类</option>
            <option v-for="item in options.categories" :key="item.key" :value="item.key">{{ item.label }}</option>
          </select>
        </label>
        <label class="checkbox"><input v-model="filters.compare" type="checkbox">对比上周同期</label>
        <button type="submit" class="primary">查询</button>
      </fieldset>
    </form>

    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div v-if="optionsError" class="error-block">
      <p class="error" role="alert">{{ optionsError }}</p>
      <button type="button" class="ghost" :disabled="optionsLoading" @click="loadOptions">重新加载筛选项</button>
    </div>
    <p v-if="pending" class="status" role="status">正在读取经营数据…</p>

    <template v-if="result">
      <div class="status-strip">
        <span>{{ scopeDescription }} · 北京时间</span>
        <span class="dot">·</span>
        <span>查询时间 {{ date.format(new Date(result.queriedAt)) }}</span>
        <span class="spacer"></span>
        <span>当前待发货 {{ result.pendingShipment }} 笔 · 退款待审核 {{ result.pendingRefund }} 笔</span>
      </div>

      <section aria-label="经营指标" class="kpis">
        <article v-for="(name, key) in metricNames" :key="key" class="kpi">
          <div class="kpi-head">
            <span>{{ name }}</span>
            <span class="hint">{{ periodLabel }}</span>
          </div>
          <strong class="num">{{ key === 'paidAmount' || key === 'refundAmount' ? money(result.metrics[key])
            : result.metrics[key] ?? '无法计算' }}</strong>
          <p v-if="result.metricMessages[key]" class="hint">{{ result.metricMessages[key] }}</p>
          <p v-if="key === 'paidAmount' && result.comparison" class="delta">
            较上周期 {{ result.comparison.paidChangePercent === null ? '无法计算' : result.comparison.paidChangePercent + '%' }}
            · 差额 {{ money(result.comparison.paidDifference) }}
          </p>
          <p v-else-if="key === 'refundAmount'" class="delta">退款率 {{ refundRate }}</p>
          <button type="button" class="link" :disabled="detailPending" @click="openDetails(key)">查看{{ name === '实付金额' ? '实付' : name }}明细</button>
        </article>
      </section>

      <p v-if="empty" class="empty">所选区间暂无交易。</p>

      <div class="row-main">
        <section class="panel chart-panel" aria-label="日趋势">
          <div class="panel-head">
            <h3>实付金额趋势</h3>
            <span class="hint">按天 · 单位 元</span>
          </div>
          <AnalyticsChart :points="result.trend" @select="day => openDetails('paidAmount', { startDate: day, endDate: day })" />
          <div class="day-links">
            <button v-for="point in result.trend" :key="point.key" type="button" class="link" :disabled="detailPending"
              :aria-label="point.label + '明细'" @click="openDetails('paidAmount', { startDate: point.key, endDate: point.key })">{{ point.label }}明细</button>
          </div>
        </section>

        <aside class="panel rule-panel" aria-label="当前口径">
          <div class="panel-head">
            <h3>当前口径</h3>
            <span class="pill info">规则版本 {{ result.ruleVersion }}</span>
          </div>
          <ul class="rule-list">
            <li v-for="(name, key) in metricNames" :key="key">
              <span class="rule-dot"></span>
              <div><b>{{ name }}</b><p>{{ key === 'paidAmount' || key === 'paidOrders' ? '按支付成功时间归属' : key === 'quantity' ? '按支付商品数量汇总' : '按退款时间归属' }}，以生效版本规则为准</p></div>
            </li>
          </ul>
        </aside>
      </div>

      <div class="row-rank">
        <section class="panel" aria-label="品类排行">
          <div class="panel-head"><h3>品类排行</h3><span class="hint">按实付金额</span></div>
          <ol class="rank-list">
            <li v-for="item in result.categoryRanking" :key="item.key">
              <button type="button" :disabled="detailPending" @click="openDetails('paidAmount', { categoryId: item.key })">
                <span class="rank-name">{{ item.label }}</span><strong class="num">{{ money(item.value) }}</strong>
              </button>
            </li>
          </ol>
          <p v-if="!result.categoryRanking.length" class="hint">暂无排行数据。</p>
        </section>
        <section class="panel" aria-label="商品排行">
          <div class="panel-head"><h3>商品排行</h3><span class="hint">按实付金额</span></div>
          <ol class="rank-list">
            <li v-for="item in result.productRanking" :key="item.key">
              <button type="button" :disabled="detailPending" @click="openDetails('paidAmount', { skuId: item.key })">
                <span class="rank-name">{{ item.label }}</span><strong class="num">{{ money(item.value) }}</strong>
              </button>
            </li>
          </ol>
          <p v-if="!result.productRanking.length" class="hint">暂无排行数据。</p>
        </section>
      </div>
    </template>

    <p v-if="detailPending" class="status" role="status">正在读取明细…</p>
    <p v-if="detailError" class="error" role="alert">{{ detailError }}</p>
    <section v-if="detail" class="panel detail-panel" aria-label="交易明细">
      <div class="panel-head">
        <h3>交易明细</h3>
        <span class="hint">{{ metricNames[metric as keyof typeof metricNames] }} · 规则版本 {{ detail.ruleVersion }}</span>
      </div>
      <ElTable :data="detail.items" empty-text="暂无数据">
        <ElTableColumn prop="orderNumber" label="订单号" min-width="240" />
        <ElTableColumn prop="productName" label="成交商品" min-width="120" />
        <ElTableColumn prop="categoryName" label="成交品类" width="95" />
        <ElTableColumn prop="quantity" label="数量" width="70" />
        <ElTableColumn label="金额" width="110"><template #default="{ row }">{{ yuan(row.amount) }}</template></ElTableColumn>
        <ElTableColumn label="归属时间" min-width="170">
          <template #default="{ row }">{{ date.format(new Date(row.occurredAt)) }}</template>
        </ElTableColumn>
      </ElTable>
      <div class="pagination">
        <button type="button" class="ghost" :disabled="detailPending || detail.offset === 0" @click="nextPage(Math.max(0, detail.offset - detail.limit))">上一页</button>
        <span class="hint">第 {{ Math.floor(detail.offset / detail.limit) + 1 }} 页</span>
        <button type="button" class="ghost" :disabled="detailPending || !detail.hasMore" @click="nextPage(detail.offset + detail.limit)">下一页</button>
      </div>
    </section>
  </section>
</template>

<style scoped>
.page { display: flex; flex-direction: column; gap: 16px; padding-bottom: 24px; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.page-head h2 { margin: 0; font-size: 22px; }
.sub { margin: 6px 0 0; color: var(--muted); font-size: 12px; }
.head-actions { display: flex; gap: 8px; }
.filters { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-md); padding: 14px 16px; }
.filters fieldset { display: flex; flex-wrap: wrap; align-items: end; gap: 12px; margin: 0; padding: 0; border: 0; min-width: 0; }
.filters legend { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.filters label { display: flex; flex-direction: column; gap: 6px; font-size: 12px; color: var(--muted); }
.filters label.checkbox { flex-direction: row; align-items: center; gap: 6px; padding-bottom: 9px; }
.filters label.checkbox input { width: auto; }
.filters select, .filters input[type='date'] {
  height: 36px; min-width: 140px; padding: 0 10px; font-size: 13px; color: var(--ink);
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm);
}
.filters > fieldset > button { margin-left: auto; }
.primary { height: 36px; padding: 0 16px; font-size: 13px; color: var(--accent-ink); background: var(--accent); border: 0; border-radius: var(--radius-pill); }
.primary:disabled { opacity: .5; }
.ghost { height: 36px; padding: 0 14px; font-size: 13px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-pill); }
.ghost:disabled { opacity: .5; }
.link { padding: 0; font-size: 12px; color: var(--accent); background: none; border: 0; }
.status-strip { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; color: var(--muted); font-size: 12px; }
.status-strip .spacer { flex: 1; }
.status { margin: 0; color: var(--muted); font-size: 13px; }
.error { margin: 0; padding: 10px 12px; color: var(--err); background: color-mix(in srgb, var(--err) 8%, #fff); border-radius: var(--radius-sm); font-size: 13px; }
.error-block { display: flex; align-items: center; gap: 12px; }
.kpis { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; }
.kpi { display: flex; flex-direction: column; gap: 6px; padding: 16px; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-md); }
.kpi-head { display: flex; justify-content: space-between; align-items: center; font-size: 12px; color: var(--muted); }
.kpi strong { font-size: 26px; line-height: 1.2; }
.kpi .link { margin-top: 2px; }
.delta { margin: 0; font-size: 12px; color: var(--muted); }
.hint { color: var(--muted); font-size: 12px; font-weight: 400; }
.row-main { display: grid; grid-template-columns: minmax(0, 2fr) minmax(280px, 1fr); gap: 14px; }
.row-rank { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.panel { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-md); padding: 16px; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 8px; }
.panel-head h3 { margin: 0; font-size: 14px; }
.chart-panel .day-links { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 6px; }
.rule-list { list-style: none; margin: 4px 0 0; padding: 0; display: flex; flex-direction: column; gap: 12px; }
.rule-list li { display: flex; gap: 10px; }
.rule-dot { flex: none; width: 8px; height: 8px; margin-top: 6px; border-radius: 50%; background: var(--accent); }
.rule-list b { font-size: 13px; }
.rule-list p { margin: 2px 0 0; font-size: 12px; color: var(--muted); }
.rank-list { list-style: none; margin: 0; padding: 0; }
.rank-list li + li { border-top: 1px solid var(--line); }
.rank-list button { display: flex; justify-content: space-between; align-items: center; gap: 12px; width: 100%; padding: 10px 0; background: none; border: 0; text-align: left; }
.rank-name { font-size: 13px; }
.rank-list strong { font-size: 13px; }
.empty { margin: 0; padding: 12px 14px; color: var(--muted); background: var(--surface); border: 1px dashed var(--line); border-radius: var(--radius-md); }
.pagination { display: flex; justify-content: flex-end; align-items: center; gap: 10px; margin-top: 12px; }
@media (max-width: 1100px) {
  .kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .row-main { grid-template-columns: 1fr; }
}
@media (max-width: 760px) {
  .row-rank { grid-template-columns: 1fr; }
  .filters label, .filters select, .filters input[type='date'] { width: 100%; }
  .filters > fieldset > button { margin-left: 0; width: 100%; }
}
</style>
