<script setup lang="ts">
import { computed, nextTick, watch, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
import { createKnowledgeClient, type Build, type Draft, type Entry, type Preview, type Rule } from '../shared/knowledge-client';
import { useWorkspaceTrade } from '../shared/workspace-session';
import type { AgentTurn } from '../shared/agent-client';
const trialQuestion = ref('');
const trialResult = ref<AgentTurn | null>(null);
function prepareIndex() {
  return run(async () => {
    const result = await trade.postTrade<{ version: string; modelId: string; dimensions: number }>('/api/admin/knowledge/active-index');
    notice.value = '生效知识索引就绪：' + result.version + ' · ' + result.modelId + ' · ' + result.dimensions + ' 维';
  });
}
function trial() {
  return run(async () => {
    trialResult.value = await trade.postTrade<AgentTurn>('/api/admin/knowledge/builds/' + encodeURIComponent(searchVersion.value) + '/trial', { question: trialQuestion.value });
  });
}

const trade = useWorkspaceTrade();
const knowledge = createKnowledgeClient(trade);
const { getTrade } = trade;
const drafts = ref<Draft[]>([]);
const draft = ref<Draft | null>(null);
const builds = ref<Build[]>([]);
const fields = ref<{ id: string; label: string }[]>([]);
const pending = ref(false);
const error = ref('');
const notice = ref('');
const dependencies = ref<Record<string, string>>({});
const dependencyNames: Record<string, string> = { UP: '可用', DOWN: '不可用', READY: '就绪', NOT_PREPARED: '需初始化对应维度', NOT_CONFIGURED: '未配置', NOT_PUBLISHED: '未发布', NOT_INDEXED: '需构建生效索引', DISABLED: '未启用', CONFIGURED: '已启用，连接由评测任务验证', UNAVAILABLE: '暂不可用' };
const selectedMetric = ref('paidAmount');
const startDate = ref('');
const endDate = ref('');
const preview = ref<Preview | null>(null);
const searchText = ref('');
const searchType = ref('BUSINESS_ALIAS');
const searchVersion = ref('');
const searchResults = ref<Entry[] | null>(null);
const typeNames = { METRIC_DEFINITION: '指标口径', BUSINESS_ALIAS: '业务别名', QUESTION_EXAMPLE: '问法库', FIELD_DEFINITION: '数据库字段口径' };
const stateNames: Record<string, string> = { QUEUED: '等待构建', BUILDING: '构建中', INDEXED: '索引就绪', FAILED: '构建失败' };
const stateTones: Record<string, 'ok' | 'warn' | 'err' | 'info'> = { QUEUED: 'info', BUILDING: 'info', INDEXED: 'ok', FAILED: 'err' };
const entry = reactive<Entry>(blankEntry());
const rule = reactive<Rule>(blankRule());
const targets = computed(() => entry.knowledgeType === 'FIELD_DEFINITION'
  ? fields.value.map(field => ({ id: field.id, label: field.label }))
  : (draft.value?.rules ?? []).map(metric => ({ id: metric.metricId, label: metric.label })));
const when = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Shanghai' });
const publishedAt = (value: string | null) => value ? when.format(new Date(value)) : '';
const checks = computed(() => {
  const build = inspectedBuild.value;
  const published = Boolean(build?.activatedAt);
  return [
    { title: '候选索引入库', detail: build ? build.indexedCount + ' 条向量 · ' + build.modelId : '尚未构建候选索引',
      state: build?.status === 'INDEXED' ? 'done' : build?.status === 'FAILED' ? 'failed' : 'idle' },
    { title: '语义检索可见', detail: published ? '发布时逐条检索通过' : '发布时自动校验', state: published ? 'done' : 'idle' },
    { title: '代表性问法', detail: published ? '发布时按候选版本试问通过' : '发布时自动校验', state: published ? 'done' : 'idle' },
    { title: '口径对账', detail: published ? '发布时对比新旧规则试算' : '发布时自动校验', state: published ? 'done' : 'idle' },
  ];
});
let polling: ReturnType<typeof setInterval> | undefined;
let pollingGeneration = 0;
let pollingPending = false;
let active = false;
let activatedOnce = false;

function blankEntry(): Entry {
  return { knowledgeType: 'METRIC_DEFINITION', title: '', body: '', targetId: 'paidAmount', expectedIntent: 'QUERY', enabled: true };
}
function blankRule(): Rule {
  return { metricId: '', label: '', eventType: 'PAYMENT', timeField: 'EVENT_OCCURRED_AT', valueField: 'LINE_AMOUNT',
    aggregation: 'SUM', operation: null, leftMetric: null, rightMetric: null, dataset: 'ORDER_ITEMS',
    dimensions: ['DAY', 'SKU', 'CATEGORY'], skuFilter: null, categoryFilter: null };
}
function resetEntry() {
  delete entry.entryId;
  Object.assign(entry, blankEntry());
}
function pickRule() {
  const source = draft.value?.rules.find(value => value.metricId === selectedMetric.value);
  if (source) Object.assign(rule, source, { dimensions: [...source.dimensions] });
}
function newRule() {
  selectedMetric.value = '';
  Object.assign(rule, blankRule());
}
function changeKnowledgeType() {
  entry.targetId = targets.value[0]?.id ?? '';
}

async function refreshLists() {
  [drafts.value, builds.value] = await Promise.all([knowledge.listDrafts(), knowledge.builds()]);
  try { dependencies.value = await getTrade<Record<string, string>>('/api/health'); }
  catch { dependencies.value = { postgresql: 'UNAVAILABLE', pgvector: 'UNAVAILABLE' }; }
}
async function run(action: () => Promise<void>) {
  if (pending.value) return;
  pending.value = true;
  error.value = '';
  notice.value = '';
  try {
    await action();
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '知识维护操作失败，请重试。';
  } finally {
    pending.value = false;
  }
}
function openDraft(id: number) {
  return run(async () => {
    draft.value = await knowledge.readDraft(id);
    selectedMetric.value = 'paidAmount';
    pickRule(); resetEntry(); preview.value = null;
  });
}
function createDraft() {
  return run(async () => {
    draft.value = await knowledge.createDraft();
    selectedMetric.value = 'paidAmount';
    pickRule(); resetEntry(); preview.value = null;
    await refreshLists();
    closeDialog(true);
  });
}
function saveEntry() {
  return run(async () => {
    if (!draft.value) return;
    draft.value = await knowledge.saveEntry(draft.value, { ...entry });
    resetEntry();
    notice.value = '知识已保存。';
    closeDialog(true);
  });
}
function saveRule() {
  return run(async () => {
    if (!draft.value) return;
    const normalized = { ...rule,
      skuFilter: typeof rule.skuFilter === 'number' ? rule.skuFilter : null,
      categoryFilter: typeof rule.categoryFilter === 'number' ? rule.categoryFilter : null };
    if (normalized.operation) {
      normalized.skuFilter = null;
      normalized.categoryFilter = null;
    }
    for (const key of ['operation', 'leftMetric', 'rightMetric', 'eventType', 'timeField', 'valueField', 'aggregation'] as const) {
      if (normalized[key] === '') normalized[key] = null;
    }
    draft.value = await knowledge.saveRule(draft.value, normalized);
    selectedMetric.value = normalized.metricId;
    pickRule(); preview.value = null;
    notice.value = '指标规则已保存，生效版本保持原规则。';
    closeDialog(true);
  });
}
function validate() {
  return run(async () => {
    if (!draft.value) return;
    await knowledge.validate(draft.value.id);
    notice.value = '规则校验通过。';
  });
}
function calculate() {
  return run(async () => {
    if (!draft.value) return;
    preview.value = await knowledge.preview(draft.value.id, startDate.value, endDate.value);
  });
}
function build() {
  return run(async () => {
    if (!draft.value) return;
    await knowledge.build(draft.value);
    await refreshLists();
    closeDialog(true);
    activeTab.value = 'versions';
  });
}
function retry(version: string) {
  return run(async () => { await knowledge.retry(version); await refreshLists(); });
}
function activate(version: string) {
  if (!window.confirm('发布后看板与问数将立即使用该版本，确认发布？')) return Promise.resolve();
  return run(async () => {
    const result = await knowledge.activate(version);
    notice.value = '已生效 ' + result.activeVersion + '，校验代表性问法 ' + result.representativeQuestions
      + ' 条，检索命中 ' + result.visibleHits + ' 条。';
    await refreshLists();
  });
}
function search() {
  return run(async () => {
    searchResults.value = await knowledge.search(searchVersion.value, searchText.value, searchType.value);
  });
}
onMounted(() => {
  void run(async () => {
    fields.value = await getTrade('/api/admin/analytics/fields');
    await refreshLists();
  });
});

async function refreshBuilds() {
  if (!active || pending.value || pollingPending) return;
  const generation = pollingGeneration;
  pollingPending = true;
  try {
    const response = await knowledge.builds();
    if (active && generation === pollingGeneration) builds.value = response;
  } catch (failure) {
    if (active && generation === pollingGeneration) {
      error.value = failure instanceof Error ? failure.message : '构建状态读取失败，请刷新。';
    }
  } finally {
    if (generation === pollingGeneration) pollingPending = false;
  }
}

function stopPolling() {
  active = false;
  pollingGeneration++;
  pollingPending = false;
  clearInterval(polling);
  polling = undefined;
}

onActivated(() => {
  active = true;
  if (activatedOnce) void refreshBuilds();
  activatedOnce = true;
  polling = setInterval(() => {
    if (builds.value.some(item => item.status === 'QUEUED' || item.status === 'BUILDING')) void refreshBuilds();
  }, 1800);
});
onDeactivated(() => { stopPolling(); closeDialog(true); });
onBeforeUnmount(() => { stopPolling(); closeDialog(true); });

// 仅管理页面展示状态，草稿、构建与发布仍调用原有接口。
type DialogKind = 'entry' | 'detail' | 'rule' | 'draft' | 'calculate' | 'search' | 'build' | 'checks';
const activeTab = ref<'entries' | 'rules' | 'versions'>('entries');
const dialogKind = ref<DialogKind | null>(null);
const dialog = ref<HTMLDialogElement | null>(null);
const dirty = ref(false);
const detailEntry = ref<Entry | null>(null);
const inspectedVersion = ref('');
const activeBuild = computed(() => builds.value.find(item => item.active) ?? null);
const inspectedBuild = computed(() =>
  builds.value.find(item => item.version === inspectedVersion.value) ?? null);
const filter = reactive({ keyword: '', type: '', enabled: '' });
const appliedFilter = reactive({ keyword: '', type: '', enabled: '' });
const page = ref(1);
const pageSize = 10;
const filteredEntries = computed(() => (draft.value?.entries ?? []).filter(item => {
  const keyword = appliedFilter.keyword.toLowerCase();
  return (!keyword || (item.title + ' ' + item.body + ' ' + item.targetId).toLowerCase().includes(keyword))
    && (!appliedFilter.type || item.knowledgeType === appliedFilter.type)
    && (!appliedFilter.enabled || String(item.enabled) === appliedFilter.enabled);
}));
const filteredRules = computed(() => (draft.value?.rules ?? []).filter(item => {
  const keyword = appliedFilter.keyword.toLowerCase();
  return !keyword || (item.label + ' ' + item.metricId).toLowerCase().includes(keyword);
}));
const rowCount = computed(() => activeTab.value === 'entries' ? filteredEntries.value.length : filteredRules.value.length);
const pageCount = computed(() => Math.max(1, Math.ceil(rowCount.value / pageSize)));
const visibleEntries = computed(() => filteredEntries.value.slice((page.value - 1) * pageSize, page.value * pageSize));
const visibleRules = computed(() => filteredRules.value.slice((page.value - 1) * pageSize, page.value * pageSize));
watch([activeTab, () => draft.value?.id], () => { page.value = 1; });
watch(pageCount, count => { page.value = Math.min(page.value, count); });
function applyFilter() { Object.assign(appliedFilter, filter); page.value = 1; }
function clearFilter() {
  Object.assign(filter, { keyword: '', type: '', enabled: '' });
  applyFilter();
}
const dialogTitle = computed(() => {
  switch (dialogKind.value) {
    case 'entry': return entry.entryId ? '编辑知识' : '新增知识';
    case 'detail': return '知识详情';
    case 'rule': return selectedMetric.value ? '编辑指标规则' : '新增指标规则';
    case 'draft': return '新建草稿';
    case 'calculate': return '校验与试算';
    case 'search': return '候选检索与试问';
    case 'build': return '构建候选索引';
    case 'checks': return '发布检查';
    default: return '';
  }
});
function closeDialog(force = false) {
  if (!force && pending.value) return;
  if (!force && dirty.value && !window.confirm('存在尚未保存的修改，确认关闭？')) return;
  dialog.value?.close();
  dialogKind.value = null;
  dirty.value = false;
}
async function showDialog(kind: DialogKind, item?: Entry | Rule | Build) {
  if (pending.value) return;
  if (['entry', 'rule', 'calculate', 'build'].includes(kind) && !draft.value) return;
  error.value = ''; notice.value = ''; dirty.value = false;
  if (kind === 'entry') {
    resetEntry();
    if (item && 'knowledgeType' in item) Object.assign(entry, item);
  }
  if (kind === 'detail' && item && 'knowledgeType' in item) detailEntry.value = item;
  if (kind === 'rule') {
    if (item && 'metricId' in item) {
      selectedMetric.value = item.metricId;
      Object.assign(rule, item, { dimensions: [...item.dimensions] });
    } else { newRule(); }
  }
  if (kind === 'calculate') preview.value = null;
  if (kind === 'search') {
    searchResults.value = null; trialResult.value = null;
    if (!builds.value.some(build => build.version === searchVersion.value && build.status === 'INDEXED')) {
      searchVersion.value = builds.value.find(build => build.status === 'INDEXED')?.version ?? '';
    }
  }
  if (kind === 'checks' && item && 'version' in item) inspectedVersion.value = item.version;
  dialogKind.value = kind;
  await nextTick();
  dialog.value?.showModal();
}
function targetLabel(item: Entry) {
  return item.knowledgeType === 'FIELD_DEFINITION'
    ? fields.value.find(field => field.id === item.targetId)?.label ?? item.targetId
    : draft.value?.rules.find(rule => rule.metricId === item.targetId)?.label ?? item.targetId;
}
const operationNames: Record<string, string> = { ADD: '指标相加', SUBTRACT: '指标相减', RATIO: '指标比率' };
const eventNames: Record<string, string> = { PAYMENT: '支付成功', REFUND: '退款成功' };
const aggregationNames: Record<string, string> = { SUM: '求和', COUNT: '计数', COUNT_DISTINCT: '去重计数' };
const dimensionNames: Record<string, string> = { DAY: '按天', SKU: '按商品', CATEGORY: '按品类' };
function ruleSummary(item: Rule) {
  if (item.operation) {
    const label = (id: string | null) => draft.value?.rules.find(rule => rule.metricId === id)?.label ?? id ?? '—';
    const symbol = { ADD: '+', SUBTRACT: '−', RATIO: '÷' }[item.operation] ?? item.operation;
    return label(item.leftMetric) + ' ' + symbol + ' ' + label(item.rightMetric);
  }
  return [eventNames[item.eventType ?? ''] ?? item.eventType,
    fields.value.find(field => field.id === item.valueField)?.label ?? item.valueField,
    aggregationNames[item.aggregation ?? ''] ?? item.aggregation].filter(Boolean).join(' / ');
}
</script>

<template>
  <section class="page" aria-label="知识与规则维护">
    <header class="page-head">
      <div><h2>知识与规则</h2><p class="sub">维护经营知识与指标口径，校验候选版本后统一发布。</p></div>
      <button class="ghost" :disabled="pending" @click="run(refreshLists)">刷新列表</button>
    </header>
    <p v-if="notice" role="status" class="notice">{{ notice }}</p>
    <p v-if="error && !dialogKind" role="alert" class="error">{{ error }}</p>

    <div class="release-strip">
      <template v-if="activeBuild">
        <span class="pill ok">当前生效</span><strong class="version-text">{{ activeBuild.version }}</strong>
        <span class="hint">发布于 {{ publishedAt(activeBuild.activatedAt) }}<template v-if="activeBuild.activatedBy"> · {{ activeBuild.activatedBy }}</template></span>
      </template>
      <span v-else class="hint">尚无已发布版本</span>
      <button class="link" @click="activeTab = 'versions'">查看版本</button>
      <details class="dependencies"><summary>依赖状态</summary>
        <p class="hint" aria-label="知识依赖状态">PostgreSQL：{{ dependencyNames[dependencies.postgresql] ?? '检查中' }} · 向量空间：{{ dependencyNames[dependencies.pgvector] ?? '检查中' }} · 生效知识：{{ dependencyNames[dependencies.knowledge] ?? '检查中' }} · Embedding：{{ dependencyNames[dependencies.embedding] ?? '检查中' }} · 评测 Worker：{{ dependencyNames[dependencies.worker] ?? '检查中' }}</p>
      </details>
    </div>

    <section class="catalog-panel">
      <div class="toolbar">
        <div class="actions">
          <button class="primary" :disabled="pending || !draft" @click="showDialog('entry')">＋ 新增知识</button>
          <button class="ghost" :disabled="pending || !draft" @click="showDialog('rule')">＋ 新增指标规则</button>
          <button class="ghost" :disabled="pending" @click="showDialog('draft')">新建草稿</button>
        </div>
        <div class="actions">
          <button class="ghost" :disabled="pending || !draft" @click="showDialog('calculate')">校验与试算</button>
          <button class="ghost" :disabled="pending" @click="showDialog('search')">候选检索与试问</button>
        </div>
      </div>
      <div class="tabs" aria-label="知识列表">
        <button :aria-pressed="activeTab === 'entries'" @click="activeTab = 'entries'">知识条目 <span>{{ draft?.entries.length ?? 0 }}</span></button>
        <button :aria-pressed="activeTab === 'rules'" @click="activeTab = 'rules'">指标规则 <span>{{ draft?.rules.length ?? 0 }}</span></button>
        <button :aria-pressed="activeTab === 'versions'" @click="activeTab = 'versions'">草稿与版本 <span>{{ drafts.length + builds.length }}</span></button>
      </div>
      <div class="draft-strip">
        <label>当前草稿
          <select aria-label="当前草稿" :value="draft?.id ?? ''" :disabled="pending || !drafts.length"
            @change="openDraft(Number(($event.target as HTMLSelectElement).value))">
            <option value="" disabled>请选择草稿</option>
            <option v-for="item in drafts" :key="item.id" :value="item.id">草稿 {{ item.id }} · R{{ item.id === draft?.id ? draft.revision : item.revision }} · 源版本 {{ item.sourceVersion }}</option>
          </select>
        </label>
        <span class="hint">修改仅保存在草稿中，发布后生效</span>
        <button class="ghost" :disabled="pending || !draft" @click="showDialog('build')">构建候选索引</button>
      </div>
      <template v-if="activeTab !== 'versions'">
        <form class="filters" @submit.prevent="applyFilter">
          <input v-model.trim="filter.keyword" aria-label="搜索知识或规则" :placeholder="activeTab === 'entries' ? '搜索标题、正文或目标标识' : '搜索指标名称或标识'" maxlength="120">
          <template v-if="activeTab === 'entries'">
            <select v-model="filter.type" aria-label="筛选知识类型"><option value="">全部知识类型</option><option v-for="(name, key) in typeNames" :key="key" :value="key">{{ name }}</option></select>
            <select v-model="filter.enabled" aria-label="筛选索引状态"><option value="">全部状态</option><option value="true">纳入索引</option><option value="false">不纳入索引</option></select>
          </template>
          <button class="primary" type="submit">查询</button><button class="ghost" type="button" @click="clearFilter">重置</button>
        </form>
        <section :aria-label="activeTab === 'entries' ? '知识条目' : '指标规则'">
          <div class="table-wrap">
            <table v-if="activeTab === 'entries'"><thead><tr><th>知识标题 / 正文摘要</th><th>知识类型</th><th>关联目标</th><th>索引状态</th><th>操作</th></tr></thead>
              <tbody><tr v-for="item in visibleEntries" :key="item.entryId">
                <td class="entry-title"><strong>{{ item.title }}</strong><small :title="item.body">{{ item.body }}</small></td>
                <td><span class="kind">{{ typeNames[item.knowledgeType] }}</span></td>
                <td>{{ targetLabel(item) }}<small>{{ item.targetId }}</small></td>
                <td><span class="pill" :class="item.enabled ? 'ok' : 'muted'">{{ item.enabled ? '纳入索引' : '不纳入索引' }}</span></td>
                <td><div class="actions"><button class="link" :disabled="pending" :aria-label="'查看知识 ' + item.title" @click="showDialog('detail', item)">查看</button><button class="link" :disabled="pending" :aria-label="'编辑知识 ' + item.title" @click="showDialog('entry', item)">编辑</button></div></td>
              </tr></tbody>
            </table>
            <table v-else><thead><tr><th>指标名称 / 标识</th><th>计算方式</th><th>计算规则</th><th>统计维度</th><th>操作</th></tr></thead>
              <tbody><tr v-for="item in visibleRules" :key="item.metricId">
                <td><strong>{{ item.label }}</strong><small>{{ item.metricId }}</small></td>
                <td>{{ item.operation ? operationNames[item.operation] ?? item.operation : '基础聚合' }}</td>
                <td class="rule-summary">{{ ruleSummary(item) }}</td>
                <td>{{ item.dimensions.map(value => dimensionNames[value] ?? value).join(' / ') || '—' }}</td>
                <td><button class="link" :disabled="pending" :aria-label="'编辑规则 ' + item.label" @click="showDialog('rule', item)">编辑规则</button></td>
              </tr></tbody>
            </table>
          </div>
          <div v-if="!draft" class="empty"><h3>选择草稿开始维护</h3><p>从上方选择已有草稿，或点击“新建草稿”。</p></div>
          <p v-else-if="!rowCount" class="empty">没有符合条件的记录，可调整筛选条件或新增内容。</p>
          <div class="pagination"><span>共 {{ rowCount }} 条，每页 {{ pageSize }} 条</span><div class="actions">
            <button class="ghost sm" :disabled="page <= 1" @click="page--">上一页</button><span>第 {{ page }} / {{ pageCount }} 页</span><button class="ghost sm" :disabled="page >= pageCount" @click="page++">下一页</button>
          </div></div>
        </section>
      </template>
      <div v-else class="versions">
        <section aria-label="草稿与候选"><h3>草稿</h3><div class="table-wrap"><table><thead><tr><th>草稿 / 修订</th><th>源版本</th><th>创建时间</th><th>操作</th></tr></thead><tbody>
          <tr v-for="item in drafts" :key="item.id"><td>草稿 {{ item.id }} · R{{ item.revision }}</td><td class="version-text">{{ item.sourceVersion }}</td><td>{{ publishedAt(item.createdAt) }}</td><td><button class="link" :disabled="pending" @click="openDraft(item.id).then(() => { if (!error) activeTab = 'entries'; })">打开草稿 {{ item.id }}</button></td></tr>
        </tbody></table></div><p v-if="!drafts.length" class="empty">暂无草稿，请新建草稿开始维护。</p></section>
        <section aria-label="候选构建"><h3>候选构建与发布</h3><div class="table-wrap"><table><thead><tr><th>候选版本 / 来源</th><th>状态</th><th>索引信息</th><th>发布信息</th><th>操作</th></tr></thead><tbody>
          <tr v-for="item in builds" :key="item.version">
            <td class="build-cell"><strong class="version-text">{{ item.version }}</strong><small>草稿 {{ item.draftId }} / R{{ item.draftRevision }} · {{ item.requestedBy }}</small><p v-if="item.error" class="error-text">{{ item.error }}</p><p v-if="item.activationError" class="error-text">{{ item.activationError }}</p></td>
            <td><span class="pill" :class="item.active ? 'ok' : stateTones[item.status]">{{ item.active ? '当前生效' : stateNames[item.status] ?? item.status }}</span></td>
            <td>{{ item.indexedCount }} 条 · 尝试 {{ item.attempts }} 次<small>{{ item.modelId }} · {{ item.dimensions }} 维</small><small v-if="item.spaceId" :title="item.spaceId">空间 {{ item.spaceId.slice(0, 12) }}</small></td>
            <td>{{ publishedAt(item.activatedAt) || '尚未发布' }}<small v-if="item.activatedBy">{{ item.activatedBy }}</small></td>
            <td><div class="actions">
              <button class="link" :disabled="pending" @click="showDialog('checks', item)">发布检查</button>
              <button v-if="item.status === 'INDEXED' && !item.active" class="link" :disabled="pending" @click="activate(item.version)">发布生效</button>
              <button v-if="item.status === 'FAILED'" class="link" :disabled="pending" @click="retry(item.version)">重试构建</button>
            </div></td>
          </tr>
        </tbody></table></div><p v-if="!builds.length" class="empty">暂无候选构建。打开草稿后可构建候选索引。</p></section>
      </div>
    </section>
    <p class="hint footnote">看板与经营问数始终读取当前生效版本。候选构建、检索与试算不会自动发布。</p>

    <dialog ref="dialog" aria-labelledby="knowledge-dialog-title" @cancel.prevent="closeDialog()">
      <div class="dialog-header"><div><h3 id="knowledge-dialog-title">{{ dialogTitle }}</h3><p v-if="draft && ['entry', 'rule', 'calculate', 'build'].includes(dialogKind ?? '')" class="hint">当前草稿 {{ draft.id }} · R{{ draft.revision }} · 源版本 {{ draft.sourceVersion }}</p></div><button class="close-button" :disabled="pending" aria-label="关闭弹窗" @click="closeDialog()">×</button></div>
      <div class="dialog-body">
        <p v-if="error" role="alert" class="error">{{ error }}</p>
        <p v-if="notice" role="status" class="notice">{{ notice }}</p>
<template v-if="dialogKind === 'entry'"><p class="modal-note">保存到当前草稿，完成候选构建与发布后生效。</p><form @input="dirty = true" @change="dirty = true" class="form-grid" @submit.prevent="saveEntry">
            <fieldset :disabled="pending || !draft">
              <label>知识类型
                <select v-model="entry.knowledgeType" @change="changeKnowledgeType">
                  <option v-for="(name, key) in typeNames" :key="key" :value="key">{{ name }}</option>
                </select>
              </label>
              <label>知识标题 <input v-model.trim="entry.title" maxlength="120" required></label>
              <label class="wide">知识正文 <textarea v-model.trim="entry.body" rows="3" maxlength="4000" required></textarea></label>
              <label>知识目标
                <select v-model="entry.targetId" required>
                  <option v-for="target in targets" :key="target.id" :value="target.id">{{ target.label }}（{{ target.id }}）</option>
                </select>
              </label>
              <label v-if="entry.knowledgeType === 'QUESTION_EXAMPLE'">预期意图
                <select v-model="entry.expectedIntent">
                  <option value="QUERY">查数</option><option value="EXPLAIN">口径说明</option><option value="CLARIFY">澄清</option>
                </select>
              </label>
              <label class="check"><input v-model="entry.enabled" type="checkbox">下次构建纳入索引</label>
              <div class="actions wide">
                <button type="submit" class="primary sm">保存知识</button>

              </div>
            </fieldset>
          </form>
        </template>
        <template v-if="dialogKind === 'rule'"><p class="modal-note">编辑草稿指标口径，当前生效版本继续使用原规则。</p><form @input="dirty = true" @change="dirty = true" class="form-grid" @submit.prevent="saveRule">
            <fieldset :disabled="pending || !draft">
              <label>指标标识 <input v-model.trim="rule.metricId" maxlength="60" required :readonly="!!selectedMetric"></label>
              <label>指标名称 <input v-model.trim="rule.label" maxlength="100" required></label>
              <label>计算方式
                <select v-model="rule.operation">
                  <option :value="null">基础聚合</option><option value="ADD">指标相加</option>
                  <option value="SUBTRACT">指标相减</option><option value="RATIO">指标比率</option>
                </select>
              </label>
              <template v-if="!rule.operation">
                <label>成功事件 <select v-model="rule.eventType"><option value="PAYMENT">支付成功</option><option value="REFUND">退款成功</option></select></label>
                <label>统计时间字段 <select v-model="rule.timeField"><option value="EVENT_OCCURRED_AT">成功事件时间</option><option value="ORDER_CREATED_AT">下单时间</option></select></label>
                <label>统计字段 <select v-model="rule.valueField"><option v-for="field in fields" :key="field.id" :value="field.id">{{ field.label }}</option></select></label>
                <label>聚合方式 <select v-model="rule.aggregation"><option value="SUM">求和</option><option value="COUNT">计数</option><option value="COUNT_DISTINCT">去重计数</option></select></label>
              </template>
              <template v-else>
                <label>左侧指标 <select v-model="rule.leftMetric" required><option v-for="item in draft?.rules ?? []" :key="item.metricId" :value="item.metricId">{{ item.label }}</option></select></label>
                <label>右侧指标 <select v-model="rule.rightMetric" required><option v-for="item in draft?.rules ?? []" :key="item.metricId" :value="item.metricId">{{ item.label }}</option></select></label>
              </template>
              <div class="checks wide">
                <label v-for="dimension in ['DAY','SKU','CATEGORY']" :key="dimension" class="check">
                  <input v-model="rule.dimensions" type="checkbox" :value="dimension">{{ { DAY:'按天',SKU:'按商品',CATEGORY:'按品类' }[dimension] }}
                </label>
              </div>
              <template v-if="!rule.operation">
                <label>固定商品标识（可空）<input v-model.number="rule.skuFilter" type="number" min="1"></label>
                <label>固定品类标识（可空）<input v-model.number="rule.categoryFilter" type="number" min="1"></label>
              </template>
              <div class="actions wide"><button type="submit" class="primary sm">保存指标规则</button></div>
            </fieldset>
          </form>
        </template>
        <template v-if="dialogKind === 'search'"><section class="dialog-section" aria-label="候选检索与试问">
          <div class="panel-head"><h3>候选检索与试问</h3><span class="hint">只在候选版本内生效，不影响线上</span></div>
          <form class="form-grid" @submit.prevent="search">
            <label>候选版本
              <select v-model="searchVersion" @change="searchResults = null; trialResult = null" required>
                <option value="">选择索引就绪版本</option>
                <option v-for="item in builds.filter(item => item.status === 'INDEXED')" :key="item.version" :value="item.version">{{ item.version }}</option>
              </select>
            </label>
            <label>检索知识类型 <select v-model="searchType"><option v-for="(name,key) in typeNames" :key="key" :value="key">{{ name }}</option></select></label>
            <label class="wide">候选检索内容 <input v-model.trim="searchText" required maxlength="1000"></label>
            <div class="actions wide"><button type="submit" class="ghost sm" :disabled="pending || !searchVersion">检索候选知识</button></div>
          </form>
          <ul v-if="searchResults" class="result-list">
            <li v-for="item in searchResults" :key="item.entryId">{{ item.title }} · {{ item.body }}<span v-if="item.distance != null" class="hint"> · 余弦距离 {{ item.distance.toFixed(4) }} · 得分 {{ item.score?.toFixed(4) }}（1−距离）</span></li>
          </ul>
          <form class="form-grid trial" @submit.prevent="trial">
            <label class="wide">候选试问 <input v-model.trim="trialQuestion" required maxlength="1000"></label>
            <div class="actions wide"><button type="submit" class="ghost sm" :disabled="pending || !searchVersion">按候选版试问</button></div>
          </form>
          <article v-if="trialResult" class="trial-result" aria-label="候选试问结果">
            <h4>{{ trialResult.status }} · {{ trialResult.releaseVersion }}</h4>
            <p>{{ trialResult.message }}</p>
            <p class="hint">执行分支：{{ trialResult.path.join(' → ') }}</p>
            <ul class="result-list">
              <li v-for="item in trialResult.evidence" :key="item.entryId + item.source">{{ item.title }} · {{ item.version }} · {{ item.source }}</li>
            </ul>
          </article>
        </section></template>
        <template v-if="dialogKind === 'calculate'"><section class="dialog-section" aria-label="校验与试算">
          <div class="panel-head"><h3>校验与试算</h3><span class="hint">草稿规则不生效</span></div>
          <div class="actions">
            <button type="button" class="ghost sm" :disabled="pending || !draft" @click="validate">校验规则</button>

          </div>
          <form class="form-grid" @submit.prevent="calculate">
            <label>试算开始日期 <input v-model="startDate" type="date" required :disabled="pending || !draft"></label>
            <label>试算结束日期 <input v-model="endDate" type="date" required :disabled="pending || !draft"></label>
            <div class="actions wide"><button type="submit" class="primary sm" :disabled="pending || !draft">对比试算</button></div>
          </form>
          <section v-if="preview" class="preview" aria-label="试算结果">
            <p class="hint">试算修订 {{ preview.revision }} · 当前规则 {{ preview.current.ruleVersion }} · 草稿规则 {{ preview.candidate.ruleVersion }}</p>
            <table>
              <thead><tr><th>指标</th><th>当前规则</th><th>草稿规则</th></tr></thead>
              <tbody><tr v-for="(value, key) in preview.candidate.metrics" :key="key">
                <td>{{ draft?.rules.find(item => item.metricId === key)?.label ?? key }}</td>
                <td class="num">{{ preview.current.metrics[key] ?? '无法计算' }}</td>
                <td class="num">{{ value ?? '无法计算' }}</td>
              </tr></tbody>
            </table>
          </section>
          <div class="index-footer">
            <button type="button" class="ghost sm" :disabled="pending" @click="prepareIndex">准备生效版知识索引</button>
          </div>
        </section>
</template>
        <template v-if="dialogKind === 'checks'"><p class="modal-note">候选版本 {{ inspectedBuild?.version }} · 草稿 {{ inspectedBuild?.draftId }} / R{{ inspectedBuild?.draftRevision }}</p><section class="dialog-section" aria-label="发布检查">
          <div class="panel-head"><h3>发布检查</h3><span v-if="inspectedBuild?.activatedAt" class="pill ok">已发布</span><span v-else class="pill info">发布时执行</span></div>
          <ol class="check-list">
            <li v-for="(check, index) in checks" :key="check.title" :class="check.state">
              <span class="check-index">{{ index + 1 }}</span>
              <div><b>{{ check.title }}</b><p class="hint">{{ check.detail }}</p></div>
            </li>
          </ol>
          <p class="hint">全部通过后才会整体切换生效版本；失败时当前版本继续服务。</p>
        </section><p v-if="inspectedBuild?.activationError" class="error-text">{{ inspectedBuild.activationError }}</p></template>
        <article v-if="dialogKind === 'detail' && detailEntry" class="entry-detail">
          <div class="detail-meta"><span class="kind">{{ typeNames[detailEntry.knowledgeType] }}</span><span>{{ targetLabel(detailEntry) }}</span><span class="pill" :class="detailEntry.enabled ? 'ok' : 'muted'">{{ detailEntry.enabled ? '纳入索引' : '不纳入索引' }}</span></div>
          <h4>{{ detailEntry.title }}</h4><p class="entry-body">{{ detailEntry.body }}</p>
        </article>
        <template v-if="dialogKind === 'draft'"><p class="modal-note">从当前生效版本复制知识与规则，创建独立草稿。创建后仍需构建与发布才能生效。</p><p class="hint">源版本以服务端当前生效版本为准。</p><div class="dialog-actions"><button class="primary" :disabled="pending" @click="createDraft">创建草稿</button></div></template>
        <template v-if="dialogKind === 'build'"><p class="modal-note">将草稿 {{ draft?.id }} · R{{ draft?.revision }} 构建为候选索引，包含当前知识与规则快照。</p><p class="hint">构建成功后可检索、试问和发布。构建不会自动切换生效版本。</p><div class="dialog-actions"><button class="primary" :disabled="pending || !draft" @click="build">确认构建</button></div></template>
      </div>
      <div class="dialog-footer"><button class="ghost" :disabled="pending" @click="closeDialog()">关闭</button></div>
    </dialog>
  </section>
</template>

<style scoped>

.page { display: flex; flex-direction: column; padding-bottom: 24px; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.page-head h2 { margin: 0; }
.sub { margin: 6px 0 0; color: var(--muted); }
.panel-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; }
.panel-head h3 { margin: 0; font-size: 14px; }
.primary { color: var(--accent-ink); background: var(--accent); border: 1px solid var(--accent); font-size: 13px; }
.ghost { color: var(--ink); background: var(--surface); border: 1px solid var(--line); font-size: 13px; }
.actions { display: flex; gap: 8px; }
.form-grid fieldset { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); margin: 0; padding: 0; border: 0; min-width: 0; }
.form-grid input, .form-grid select, .form-grid textarea { padding: 8px 9px; font: inherit; font-size: 13px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); min-width: 0; }
.form-grid textarea { resize: vertical; }
.form-grid .check input { width: auto; }
.result-list, .check-list { list-style: none; margin: 0; padding: 0; }
.result-list li { border-bottom: 1px solid var(--line); color: var(--muted); }
.check-list { display: flex; flex-direction: column; gap: 18px; }
.check-list li { display: flex; gap: 10px; }
.check-index { display: grid; place-items: center; flex: none; width: 22px; height: 22px; border-radius: 50%; font-size: 11px; color: var(--muted); background: var(--bg); }
.check-list li.done .check-index { color: #fff; background: var(--ok); }
.check-list li.failed .check-index { color: #fff; background: var(--err); }
.check-list b { font-size: 13px; }
.check-list p { margin: 4px 0 0; }
.preview, .index-footer, .trial-result { margin-top: 18px; border-top: 1px solid var(--line); padding-top: 14px; }
.preview table { margin-top: 10px; }
.trial-result h4 { margin: 0 0 8px; font-size: 13px; }
.trial-result p { font-size: 12px; line-height: 1.7; overflow-wrap: anywhere; }
.hint { margin: 0; color: var(--muted); font-size: 12px; }
.error, .notice { margin: 0; padding: 10px 12px; border-radius: 5px; font-size: 13px; overflow-wrap: anywhere; }
.error { color: var(--err); background: color-mix(in srgb, var(--err) 8%, #fff); }
.notice { color: var(--ok); background: color-mix(in srgb, var(--ok) 8%, #fff); }
.error-text { margin: 6px 0 0; font-size: 12px; color: var(--err); }

/* 表格作为主要工作区，表单和校验工具统一在弹窗内展示。 */
.page { max-width: 1440px; margin: auto; gap: 20px; }
.page-head h2 { font-size: 26px; font-weight: 600; margin-bottom: 8px; }
.sub { font-size: 13px; line-height: 1.6; }
.primary, .ghost { min-height: 36px; height: auto; padding: 9px 14px; border-radius: 5px; white-space: nowrap; }
.sm { min-height: 30px; padding: 6px 10px; font-size: 12px; }
button:disabled { cursor: not-allowed; opacity: .5; }
button:focus-visible, input:focus-visible, select:focus-visible, textarea:focus-visible, summary:focus-visible { outline: 2px solid var(--ok); outline-offset: 3px; }
.actions { flex-wrap: wrap; align-items: center; }
.release-strip { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; padding: 15px 18px; border: 1px solid #dce9dc; border-radius: 7px; background: #f1f7f0; min-width: 0; font-size: 12px; }
.version-text { overflow-wrap: anywhere; word-break: break-word; }
.release-strip > strong { max-width: 260px; font-size: 12px; font-weight: 600; }
.dependencies { margin-left: auto; min-width: 0; }
.dependencies summary { cursor: pointer; color: var(--muted); }
.dependencies[open] { flex-basis: 100%; }
.dependencies .hint { margin-top: 10px; overflow-wrap: anywhere; line-height: 1.8; }
.catalog-panel { background: var(--surface); border: 1px solid var(--line); border-radius: 9px; overflow: hidden; min-width: 0; }
.toolbar { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 14px; padding: 20px 22px; }
.tabs { display: flex; gap: 26px; padding: 0 22px; border-bottom: 1px solid var(--line); overflow-x: auto; }
.tabs button { display: flex; align-items: center; gap: 8px; flex: none; padding: 13px 0 15px; border: 0; border-bottom: 2px solid transparent; color: var(--muted); background: transparent; font-size: 13px; }
.tabs button[aria-pressed=true] { border-bottom-color: var(--ink); color: var(--ink); font-weight: 600; }
.tabs span { background: #f1f1f3; padding: 2px 5px; border-radius: 4px; font-size: 11px; }
.draft-strip { display: flex; flex-wrap: wrap; align-items: center; gap: 14px; padding: 17px 22px; background: #fafbf8; border-bottom: 1px solid var(--line); }
.draft-strip label { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; min-width: 0; font-size: 12px; }
.draft-strip select { max-width: 360px; width: 100%; flex: 1; min-width: 200px; }
.draft-strip > button { margin-left: auto; }
.draft-strip > .hint { font-size: 11px; }
.filters { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; padding: 20px 22px; }
.filters input { width: 250px; }
.filters select { max-width: 180px; }
.filters input, .filters select, .draft-strip select { height: 38px; padding: 8px 11px; border: 1px solid var(--line); border-radius: 5px; background: var(--surface); color: var(--ink); font: inherit; font-size: 12px; min-width: 0; }
.table-wrap { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; font-size: 12px; }
th, td { text-align: left; padding: 18px; border-bottom: 1px solid var(--line); }
th { background: #fafafa; color: var(--muted); font-size: 11px; font-weight: 500; white-space: nowrap; }
td { vertical-align: middle; }
td strong { font-size: 13px; font-weight: 500; }
td small { display: block; margin-top: 6px; color: var(--muted); font-size: 11px; }
.entry-title { min-width: 230px; max-width: 340px; }
.entry-title strong { display: block; overflow-wrap: anywhere; }
.entry-title small { max-width: 300px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; line-height: 1.6; }
td .actions { flex-wrap: nowrap; }
.kind { display: inline-block; padding: 4px 7px; border: 1px solid var(--line); border-radius: 4px; color: #626b6c; background: #fafbfb; white-space: nowrap; font-size: 11px; }
.pill { display: inline-block; padding: 4px 8px; border-radius: 4px; font-size: 11px; white-space: nowrap; }
.pill.ok { background: #e8f7ed; color: var(--ok); }
.pill.muted, .pill.info { background: #f1f1f3; color: var(--muted); }
.pill.err { background: #fff1ef; color: var(--err); }
.link { border: 0; padding: 3px 5px; color: #315a50; background: transparent; font-size: 12px; white-space: nowrap; }
.link:hover { text-decoration: underline; }
.pagination { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 14px; padding: 18px 22px; color: var(--muted); font-size: 12px; }
.empty { padding: 38px 20px; margin: 0; text-align: center; color: var(--muted); font-size: 13px; }
.empty h3 { margin: 0 0 8px; font-size: 16px; color: var(--ink); }
.empty p { margin: 0; line-height: 1.6; }
.versions > section > h3 { padding: 20px 22px 12px; margin: 0; font-size: 15px; font-weight: 600; }
.versions > section + section { border-top: 1px solid var(--line); margin-top: 18px; }
.build-cell { min-width: 220px; max-width: 340px; }
.build-cell .error-text { white-space: normal; overflow-wrap: anywhere; line-height: 1.6; }
.rule-summary { min-width: 180px; max-width: 320px; overflow-wrap: anywhere; line-height: 1.6; }
.footnote { line-height: 1.7; }
dialog { width: 780px; max-width: calc(100vw - 32px); max-height: 90vh; padding: 0; border: 1px solid var(--line); border-radius: 12px; color: var(--ink); background: var(--surface); box-shadow: 0 24px 80px #0003; }
dialog::backdrop { background: #10151a66; }
.dialog-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 18px; padding: 24px 28px; border-bottom: 1px solid var(--line); }
.dialog-header h3 { margin: 0 0 8px; font-size: 21px; font-weight: 600; }
.dialog-header .hint { overflow-wrap: anywhere; line-height: 1.6; }
.close-button { border: 0; background: none; color: var(--ink); font-size: 24px; padding: 0 4px; }
.dialog-body { padding: 24px 28px; }
.dialog-body > .error, .dialog-body > .notice { margin-bottom: 16px; }
.dialog-footer { display: flex; justify-content: flex-end; gap: 10px; padding: 16px 28px; border-top: 1px solid var(--line); background: #fafafa; }
.modal-note { padding: 13px 15px; margin: 0 0 20px; background: #f4f8f2; border: 1px solid #e3eadf; border-radius: 5px; color: #65735f; font-size: 12px; line-height: 1.8; overflow-wrap: anywhere; }
.dialog-body .form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
.dialog-body .form-grid fieldset { grid-column: 1/-1; gap: 18px; }
.dialog-body .form-grid label { display: flex; flex-direction: column; gap: 8px; min-width: 0; color: var(--ink); font-size: 12px; }
.dialog-body .form-grid input, .dialog-body .form-grid select { height: 38px; border-radius: 5px; }
.dialog-body .form-grid textarea { min-height: 150px; border-radius: 5px; line-height: 1.7; }
.dialog-body .form-grid .wide { grid-column: 1/-1; }
.dialog-body .form-grid .check { flex-direction: row; align-items: center; }
.dialog-body .form-grid .check input { height: auto; }
.dialog-body .form-grid .checks { display: flex; flex-wrap: wrap; gap: 18px; }
.dialog-body .form-grid .actions { justify-content: flex-end; }
.dialog-section > .panel-head { margin-bottom: 20px; }
.dialog-section .form-grid { margin-top: 18px; }
.dialog-section .preview { overflow-x: auto; }
.dialog-actions { display: flex; justify-content: flex-end; margin-top: 24px; }
.detail-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 15px; font-size: 12px; color: var(--muted); padding-bottom: 18px; border-bottom: 1px solid var(--line); }
.entry-detail h4 { margin: 24px 0 12px; font-size: 18px; overflow-wrap: anywhere; }
.entry-body { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.9; font-size: 14px; }
.dialog-body .result-list li { padding: 12px 0; line-height: 1.7; overflow-wrap: anywhere; }
@media(max-width: 1050px) { .draft-strip > .hint { flex-basis: 100%; order: 3; } }
@media(max-width: 700px) {
  .page-head { flex-wrap: wrap; }
  .page-head h2 { font-size: 23px; }
  .release-strip { gap: 8px; }
  .release-strip > strong { max-width: 100%; }
  .toolbar, .filters, .draft-strip { padding: 16px; }
  .tabs { padding: 0 16px; gap: 20px; }
  .draft-strip label { width: 100%; }
  .draft-strip select { max-width: 100%; width: 100%; }
  .draft-strip > button { margin-left: 0; }
  .filters input { width: 100%; }
  .filters select { flex: 1; max-width: 100%; }
  .dialog-header, .dialog-body, .dialog-footer { padding: 18px; }
  .dialog-body .form-grid, .dialog-body .form-grid fieldset { grid-template-columns: 1fr; }
  .dialog-body .form-grid .actions { justify-content: flex-start; }
  .pagination { padding: 16px; }
}

</style>
