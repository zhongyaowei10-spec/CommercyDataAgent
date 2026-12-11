<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { knowledge, type Build, type Draft, type Entry, type Preview, type Rule } from '../shared/knowledge-client';
import { getTrade, yuan } from '../shared/trade-client';

const drafts = ref<Draft[]>([]);
const draft = ref<Draft | null>(null);
const builds = ref<Build[]>([]);
const fields = ref<{ id: string; label: string }[]>([]);
const pending = ref(false);
const error = ref('');
const notice = ref('');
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
const entry = reactive<Entry>(blankEntry());
const rule = reactive<Rule>(blankRule());
const targets = computed(() => entry.knowledgeType === 'FIELD_DEFINITION'
  ? fields.value.map(field => ({ id: field.id, label: field.label }))
  : (draft.value?.rules ?? []).map(metric => ({ id: metric.metricId, label: metric.label })));
let polling: ReturnType<typeof setInterval> | undefined;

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
  });
}
function saveEntry() {
  return run(async () => {
    if (!draft.value) return;
    draft.value = await knowledge.saveEntry(draft.value, { ...entry });
    resetEntry();
    notice.value = '知识已保存。';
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
  });
}
function retry(version: string) {
  return run(async () => { await knowledge.retry(version); await refreshLists(); });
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
  polling = setInterval(async () => {
    if (pending.value || !builds.value.some(item => item.status === 'QUEUED' || item.status === 'BUILDING')) return;
    try { builds.value = await knowledge.builds(); }
    catch (failure) { error.value = failure instanceof Error ? failure.message : '构建状态读取失败，请刷新。'; }
  }, 1800);
});
onBeforeUnmount(() => clearInterval(polling));
</script>

<template>
  <section class="knowledge" aria-label="知识与规则维护">
    <div class="toolbar"><h2>知识与规则</h2><button :disabled="pending" @click="createDraft">新建草稿</button>
      <button :disabled="pending" @click="run(refreshLists)">刷新列表</button></div>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <p v-if="notice" role="status">{{ notice }}</p>
    <div class="draft-list">
      <button v-for="item in drafts" :key="item.id" :disabled="pending" @click="openDraft(item.id)">
        打开草稿 {{ item.id }} · R{{ item.revision }} · 源版本 {{ item.sourceVersion }}
      </button>
    </div>
    <template v-if="draft">
      <p>当前草稿 {{ draft.id }} · 修订 {{ draft.revision }} · 源版本 {{ draft.sourceVersion }}</p>
      <div class="editors">
        <section aria-label="知识条目">
          <h3>经营知识</h3>
          <form @submit.prevent="saveEntry">
            <fieldset :disabled="pending">
              <label>知识类型 <select v-model="entry.knowledgeType" @change="changeKnowledgeType">
                <option v-for="(name, key) in typeNames" :key="key" :value="key">{{ name }}</option>
              </select></label>
              <label>知识标题 <input v-model.trim="entry.title" maxlength="120" required></label>
              <label>知识正文 <textarea v-model.trim="entry.body" rows="4" maxlength="4000" required></textarea></label>
              <label>知识目标 <select v-model="entry.targetId" required>
                <option v-for="target in targets" :key="target.id" :value="target.id">{{ target.label }}（{{ target.id }}）</option>
              </select></label>
              <label v-if="entry.knowledgeType === 'QUESTION_EXAMPLE'">预期意图 <select v-model="entry.expectedIntent">
                <option value="QUERY">查数</option><option value="EXPLAIN">口径说明</option><option value="CLARIFY">澄清</option>
              </select></label>
              <label class="check"><input v-model="entry.enabled" type="checkbox">下次构建纳入索引</label>
              <div class="actions"><button type="submit">保存知识</button><button type="button" @click="resetEntry">新增条目</button></div>
            </fieldset>
          </form>
          <ul class="entry-list"><li v-for="item in draft.entries" :key="item.entryId">
            <button :disabled="pending" @click="Object.assign(entry, item)">{{ item.title }} · {{ typeNames[item.knowledgeType] }} · {{ item.enabled ? '启用' : '停用' }}</button>
          </li></ul>
        </section>
        <section aria-label="指标规则">
          <h3>指标规则</h3>
          <label>选择指标 <select v-model="selectedMetric" :disabled="pending" @change="pickRule">
            <option value="">新增指标</option><option v-for="item in draft.rules" :key="item.metricId" :value="item.metricId">{{ item.label }}</option>
          </select></label>
          <button :disabled="pending" @click="newRule">新增指标</button>
          <form @submit.prevent="saveRule">
            <fieldset :disabled="pending">
              <label>指标标识 <input v-model.trim="rule.metricId" maxlength="60" required :readonly="!!selectedMetric"></label>
              <label>指标名称 <input v-model.trim="rule.label" maxlength="100" required></label>
              <label>计算方式 <select v-model="rule.operation">
                <option :value="null">基础聚合</option><option value="ADD">指标相加</option>
                <option value="SUBTRACT">指标相减</option><option value="RATIO">指标比率</option>
              </select></label>
              <template v-if="!rule.operation">
                <label>成功事件 <select v-model="rule.eventType"><option value="PAYMENT">支付成功</option><option value="REFUND">退款成功</option></select></label>
                <label>统计时间字段 <select v-model="rule.timeField"><option value="EVENT_OCCURRED_AT">成功事件时间</option><option value="ORDER_CREATED_AT">下单时间</option></select></label>
                <label>统计字段 <select v-model="rule.valueField"><option v-for="field in fields" :key="field.id" :value="field.id">{{ field.label }}</option></select></label>
                <label>聚合方式 <select v-model="rule.aggregation"><option value="SUM">求和</option><option value="COUNT">计数</option><option value="COUNT_DISTINCT">去重计数</option></select></label>
              </template>
              <template v-else>
                <label>左侧指标 <select v-model="rule.leftMetric" required><option v-for="item in draft.rules" :key="item.metricId" :value="item.metricId">{{ item.label }}</option></select></label>
                <label>右侧指标 <select v-model="rule.rightMetric" required><option v-for="item in draft.rules" :key="item.metricId" :value="item.metricId">{{ item.label }}</option></select></label>
              </template>
              <div class="actions"><label v-for="dimension in ['DAY','SKU','CATEGORY']" :key="dimension" class="check">
                <input v-model="rule.dimensions" type="checkbox" :value="dimension">{{ { DAY:'按天',SKU:'按商品',CATEGORY:'按品类' }[dimension] }}
              </label></div>
              <template v-if="!rule.operation">
                <label>固定商品标识（可空）<input v-model.number="rule.skuFilter" type="number" min="1"></label>
                <label>固定品类标识（可空）<input v-model.number="rule.categoryFilter" type="number" min="1"></label>
              </template>
              <button type="submit">保存指标规则</button>
            </fieldset>
          </form>
        </section>
      </div>
      <section aria-label="规则试算">
        <h3>校验与试算</h3>
        <div class="actions"><button :disabled="pending" @click="validate">校验规则</button><button :disabled="pending" @click="build">构建候选索引</button></div>
        <form class="preview-form" @submit.prevent="calculate">
          <label>试算开始日期 <input v-model="startDate" type="date" required :disabled="pending"></label>
          <label>试算结束日期 <input v-model="endDate" type="date" required :disabled="pending"></label>
          <button :disabled="pending" type="submit">对比试算</button>
        </form>
        <section v-if="preview" aria-label="试算结果">
          <p>试算修订 {{ preview.revision }} · 当前规则 {{ preview.current.ruleVersion }} · 草稿规则 {{ preview.candidate.ruleVersion }}</p>
          <table><thead><tr><th>指标</th><th>当前规则</th><th>草稿规则</th></tr></thead>
            <tbody><tr v-for="(value, key) in preview.candidate.metrics" :key="key">
              <td>{{ draft.rules.find(item => item.metricId === key)?.label ?? key }}</td>
              <td>{{ preview.current.metrics[key] ?? '无法计算' }}</td><td>{{ value ?? '无法计算' }}</td>
            </tr></tbody></table>
        </section>
      </section>
    </template>
    <section aria-label="候选构建">
      <h3>候选索引</h3>
      <p>索引就绪后可检查候选检索结果，当前看板继续读取生效规则。</p>
      <ul class="build-list"><li v-for="item in builds" :key="item.version">
        <strong>{{ stateNames[item.status] }}</strong> · {{ item.version }}
        <p>草稿 {{ item.draftId }} / R{{ item.draftRevision }} · {{ item.requestedBy }} · {{ item.modelId }} / {{ item.dimensions }} 维 · {{ item.indexedCount }} 条 · 尝试 {{ item.attempts }} 次</p>
        <p v-if="item.error" class="error">{{ item.error }}</p>
        <button v-if="item.status === 'FAILED'" :disabled="pending" @click="retry(item.version)">重试构建</button>
      </li></ul>
      <form v-if="builds.some(item => item.status === 'INDEXED')" @submit.prevent="search">
        <label>候选版本 <select v-model="searchVersion" required><option value="">选择索引就绪版本</option>
          <option v-for="item in builds.filter(item => item.status === 'INDEXED')" :key="item.version" :value="item.version">{{ item.version }}</option>
        </select></label>
        <label>检索知识类型 <select v-model="searchType"><option v-for="(name,key) in typeNames" :key="key" :value="key">{{ name }}</option></select></label>
        <label>候选检索内容 <input v-model.trim="searchText" required maxlength="1000"></label>
        <button type="submit" :disabled="pending">检索候选知识</button>
      </form>
      <ul v-if="searchResults"><li v-for="item in searchResults" :key="item.entryId">{{ item.title }} · {{ item.body }}</li></ul>
    </section>
  </section>
</template>

<style scoped>
.knowledge { margin-top: 1.5rem; }
.toolbar, .actions, .preview-form { display: flex; flex-wrap: wrap; gap: .75rem; align-items: end; }
.toolbar { align-items: center; }
.toolbar h2 { margin-right: auto; }
.draft-list { display: flex; flex-wrap: wrap; gap: .4rem; margin: 1rem 0; }
.draft-list button, .entry-list button { background: #edf2f6; color: #284d77; }
.editors { display: grid; grid-template-columns: 1fr 1fr; gap: 1.5rem; }
.editors > section { min-width: 0; }
fieldset { display: grid; gap: .75rem; border: 1px solid #c5d3df; padding: 1rem; margin-top: .75rem; }
select, textarea { padding: .7rem; font: inherit; border: 1px solid #829593; background: #fff; color: #202b2b; max-width: 100%; }
.check { display: flex; align-items: center; gap: .4rem; }
.check input { width: auto; }
.entry-list, .build-list { list-style: none; padding: 0; display: grid; gap: .5rem; }
.entry-list button { width: 100%; text-align: left; overflow-wrap: anywhere; }
.build-list li { border-block-start: 1px solid #c5d3df; padding-block: 1rem; overflow-wrap: anywhere; }
.build-list p { margin: .4rem 0; }
.preview-form { margin-block: 1rem; }
table { border-collapse: collapse; width: 100%; }
td, th { padding: .6rem; text-align: left; border-bottom: 1px solid #c5d3df; }
@media (max-width: 750px) { .editors { grid-template-columns: 1fr; } }
</style>
