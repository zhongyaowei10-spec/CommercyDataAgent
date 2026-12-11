<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { ElTable, ElTableColumn } from 'element-plus';
import 'element-plus/es/components/table/style/css';
import 'element-plus/es/components/table-column/style/css';
import AnalyticsChart from './AnalyticsChart.vue';
import { dashboard, details, type AnalyticsFilters, type Dashboard, type Details, type Options } from '../shared/analytics-client';
import { getTrade, yuan } from '../shared/trade-client';

const filters = reactive({ startDate: '', endDate: '', period: 'RECENT_7_DAYS', skuId: '', categoryId: '', compare: false });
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

async function query() {
  if (pending.value) return;
  pending.value = true;
  error.value = '';
  detail.value = null;
  result.value = null;
  try {
    if (filters.period === 'CUSTOM' && (!filters.startDate || !filters.endDate)) {
      throw new Error('请选择完整的开始日期和结束日期。');
    }
    const selected = selectedFilters();
    result.value = await dashboard(selected);
    applied.value = { ...selected, ruleVersion: result.value.ruleVersion,
      rangeStart: result.value.range.start, rangeEnd: result.value.range.end };
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '经营数据读取失败，请重试。';
  } finally {
    pending.value = false;
  }
}

async function openDetails(selectedMetric = 'paidAmount', changes: AnalyticsFilters = {}, offset = 0) {
  if (pending.value || detailPending.value) return;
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
    detail.value = await details(selected, selectedMetric, offset);
    detailFilters.value = selected;
    metric.value = selectedMetric;
  } catch (failure) {
    detail.value = null;
    detailError.value = failure instanceof Error ? failure.message : '明细读取失败，请重试。';
  } finally {
    detailPending.value = false;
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
</script>

<template>
  <section class="analytics" aria-labelledby="analytics-heading">
    <h2 id="analytics-heading">经营看板</h2>
    <form @submit.prevent="query">
      <fieldset :disabled="pending || detailPending || optionsLoading" class="filters">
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
        <button type="submit">查询</button>
      </fieldset>
    </form>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div v-if="optionsError">
      <p class="error" role="alert">{{ optionsError }}</p>
      <button type="button" :disabled="optionsLoading" @click="loadOptions">重新加载筛选项</button>
    </div>
    <p v-if="pending" role="status">正在读取经营数据…</p>
    <template v-if="result">
      <div class="query-status">
        <p>{{ scopeDescription }} · 北京时间</p>
        <p>规则版本 {{ result.ruleVersion }}</p>
        <p>查询时间 {{ date.format(new Date(result.queriedAt)) }}
          <span v-if="result.dataUpdatedAt"> · 最新成功事件 {{ date.format(new Date(result.dataUpdatedAt)) }}</span>
        </p>
      </div>
      <section aria-label="经营指标" class="metrics">
        <div v-for="(name, key) in metricNames" :key="key">
          <p>{{ name }}</p>
          <strong>{{ key === 'paidAmount' || key === 'refundAmount' ? money(result.metrics[key])
            : result.metrics[key] ?? '无法计算' }}</strong>
          <p v-if="result.metricMessages[key]">{{ result.metricMessages[key] }}</p>
          <button type="button" :disabled="detailPending" @click="openDetails(key)">查看{{ name === '实付金额' ? '实付' : name }}明细</button>
        </div>
      </section>
      <p>当前待发货 {{ result.pendingShipment }} 笔 · 当前退款待审核 {{ result.pendingRefund }} 笔</p>
      <p v-if="result.comparison">
        上周同期实付 {{ money(result.comparison.previousMetrics.paidAmount) }}
        · 差额 {{ money(result.comparison.paidDifference) }}
        · 变化 {{ result.comparison.paidChangePercent === null ? '无法计算' : result.comparison.paidChangePercent + '%' }}
      </p>
      <p v-if="empty" class="empty">所选区间暂无交易。</p>
      <div class="charts">
        <section aria-label="日趋势">
          <h3>实付日趋势</h3>
          <AnalyticsChart :points="result.trend" @select="day => openDetails('paidAmount', { startDate: day, endDate: day })" />
          <div class="day-links">
            <button v-for="point in result.trend" :key="point.key" type="button" :disabled="detailPending"
              @click="openDetails('paidAmount', { startDate: point.key, endDate: point.key })">{{ point.label }}明细</button>
          </div>
        </section>
        <section aria-label="品类排行">
          <h3>品类排行</h3>
          <ol><li v-for="item in result.categoryRanking" :key="item.key">
            <button type="button" :disabled="detailPending" @click="openDetails('paidAmount', { categoryId: item.key })">
              <span>{{ item.label }}</span><strong>{{ money(item.value) }}</strong>
            </button>
          </li></ol>
        </section>
        <section aria-label="商品排行">
          <h3>商品排行</h3>
          <ol><li v-for="item in result.productRanking" :key="item.key">
            <button type="button" :disabled="detailPending" @click="openDetails('paidAmount', { skuId: item.key })">
              <span>{{ item.label }}</span><strong>{{ money(item.value) }}</strong>
            </button>
          </li></ol>
        </section>
      </div>
    </template>
    <p v-if="detailPending" role="status">正在读取明细…</p>
    <p v-if="detailError" class="error" role="alert">{{ detailError }}</p>
    <section v-if="detail" aria-label="交易明细">
      <h3>交易明细</h3>
      <p>{{ metricNames[metric as keyof typeof metricNames] }} · 规则版本 {{ detail.ruleVersion }}</p>
      <ElTable :data="detail.items" empty-text="暂无数据">
        <ElTableColumn prop="orderNumber" label="订单号" min-width="250" />
        <ElTableColumn prop="productName" label="成交商品" min-width="120" />
        <ElTableColumn prop="categoryName" label="成交品类" width="95" />
        <ElTableColumn prop="quantity" label="数量" width="70" />
        <ElTableColumn label="金额" width="110"><template #default="{ row }">{{ yuan(row.amount) }}</template></ElTableColumn>
        <ElTableColumn label="归属时间" min-width="170">
          <template #default="{ row }">{{ date.format(new Date(row.occurredAt)) }}</template>
        </ElTableColumn>
      </ElTable>
      <div class="pagination">
        <button :disabled="detailPending || detail.offset === 0" @click="nextPage(Math.max(0, detail.offset - detail.limit))">上一页</button>
        <span>第 {{ Math.floor(detail.offset / detail.limit) + 1 }} 页</span>
        <button :disabled="detailPending || !detail.hasMore" @click="nextPage(detail.offset + detail.limit)">下一页</button>
      </div>
    </section>
  </section>
</template>

<style scoped>
.analytics { margin-top: 1.5rem; }
.filters { display: flex; flex-wrap: wrap; align-items: end; gap: 1rem; padding: 1rem; border: 1px solid #c5d3df; }
select { padding: .72rem; background: #fff; color: #202b2b; border: 1px solid #829593; font: inherit; min-width: 8rem; }
.checkbox { display: flex; align-items: center; padding-bottom: .7rem; gap: .4rem; }
.checkbox input { width: auto; }
.query-status { color: #465665; font-size: .85rem; margin: 1rem 0; }
.query-status p { margin: .2rem 0; }
.metrics { display: grid; grid-template-columns: repeat(4, 1fr); border-block: 1px solid #c5d3df; margin-top: 1rem; }
.metrics > div { padding: 1.15rem .6rem; }
.metrics p { margin: 0 0 .5rem; }
.metrics strong { display: block; font-size: clamp(1.3rem, 2.5vw, 2rem); color: #183e65; }
.metrics button { margin-top: .75rem; background: transparent; color: #284d77; padding: .35rem 0; border: 0; text-decoration: underline; }
.charts { display: grid; grid-template-columns: 2fr 1fr; gap: 1.5rem; }
.charts > section { min-width: 0; }
.charts > section:last-child { grid-column: 1 / -1; }
.charts ol { list-style: none; padding: 0; }
.charts li + li { border-top: 1px solid #c5d3df; }
.charts li button { display: flex; justify-content: space-between; gap: 1rem; width: 100%; color: #202b2b; background: #edf2f6; border: 0; }
.day-links { display: flex; flex-wrap: wrap; gap: .5rem; }
.day-links button { background: transparent; color: #284d77; padding: .25rem; border: 0; text-decoration: underline; }
.pagination { display: flex; gap: 1rem; justify-content: end; align-items: center; margin-top: 1rem; }
.empty { padding: 1rem; background: #edf2f6; }
@media (max-width: 700px) {
  .metrics { grid-template-columns: 1fr 1fr; }
  .charts { grid-template-columns: 1fr; }
  .filters label { width: 100%; }
}
</style>
