<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
import { createKnowledgeClient, type Build, type Draft, type Entry, type Preview, type Rule } from '../shared/knowledge-client';
import { yuan } from '../shared/trade-client';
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
const latestBuild = computed(() => builds.value.find(item => item.active) ?? builds.value[0] ?? null);
const checks = computed(() => {
  const build = latestBuild.value;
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
onDeactivated(stopPolling);
onBeforeUnmount(stopPolling);
</script>

<template>
  <section class="page" aria-label="知识与规则维护">
    <header class="page-head">
      <div>
        <h2>知识与规则</h2>
        <p class="sub">草稿维护、候选索引校验与版本发布；看板与问数始终读取当前生效版本。</p>
      </div>
      <div class="head-actions">
        <button type="button" class="ghost" :disabled="pending" @click="run(refreshLists)">刷新列表</button>
        <button type="button" class="primary" :disabled="pending" @click="createDraft">新建草稿</button>
      </div>
    </header>

    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>
    <p class="hint" aria-label="知识依赖状态">PostgreSQL：{{ dependencyNames[dependencies.postgresql] ?? '检查中' }} · 向量空间：{{ dependencyNames[dependencies.pgvector] ?? '检查中' }} · 生效知识：{{ dependencyNames[dependencies.knowledge] ?? '检查中' }} · Embedding：{{ dependencyNames[dependencies.embedding] ?? '检查中' }} · 评测 Worker：{{ dependencyNames[dependencies.worker] ?? '检查中' }}</p>

    <div class="grid">
      <aside class="panel side" aria-label="草稿与候选">
        <div class="panel-head"><h3>草稿与候选</h3></div>
        <p v-if="!drafts.length" class="hint">还没有草稿，点右上角「新建草稿」开始。</p>
        <ul class="draft-list">
          <li v-for="item in drafts" :key="item.id">
            <button type="button" class="draft-item" :class="{ on: draft?.id === item.id }" :disabled="pending" @click="openDraft(item.id)">
              <span class="draft-title">打开草稿 {{ item.id }} · R{{ item.revision }}</span>
              <span class="hint">源版本 {{ item.sourceVersion }}</span>
            </button>
          </li>
        </ul>

        <section aria-label="候选构建" class="builds">
        <div class="side-divider"></div>
        <div class="panel-head">
          <h3>候选构建</h3>
          <span class="hint">{{ builds.length }} 个</span>
        </div>
        <p class="hint">索引就绪后可检索候选知识；发布前会自动校验代表性问法与口径对账。</p>
        <ul class="build-list">
          <li v-for="item in builds" :key="item.version">
            <div class="build-head">
              <span class="build-version" :title="item.version">{{ item.version }}</span>
              <span v-if="item.active" class="pill ok">当前生效</span>
              <span v-else class="pill" :class="stateTones[item.status]">{{ stateNames[item.status] }}</span>
            </div>
            <p v-if="item.spaceId" class="hint" :title="item.spaceId">{{ item.modelId }} · {{ item.dimensions }} 维 · 空间 {{ item.spaceId.slice(0, 12) }}</p>
            <p class="hint">草稿 {{ item.draftId }} / R{{ item.draftRevision }} · {{ item.requestedBy }} · {{ item.indexedCount }} 条 · 尝试 {{ item.attempts }} 次</p>
            <p v-if="item.activatedAt" class="hint">发布于 {{ publishedAt(item.activatedAt) }}<template v-if="item.activatedBy"> · {{ item.activatedBy }}</template></p>
            <p v-if="item.error" class="error-text">{{ item.error }}</p>
            <p v-if="item.activationError" class="error-text">{{ item.activationError }}</p>
            <div class="build-actions">
              <button v-if="item.status === 'INDEXED' && !item.active" type="button" class="primary sm" :disabled="pending" @click="activate(item.version)">发布生效</button>
              <button v-if="item.status === 'FAILED'" type="button" class="ghost sm" :disabled="pending" @click="retry(item.version)">重试构建</button>
            </div>
          </li>
        </ul>
        </section>
      </aside>

      <div class="middle">
        <p v-if="draft" class="draft-line">当前草稿 {{ draft.id }} · 修订 {{ draft.revision }} · 源版本 {{ draft.sourceVersion }}</p>
        <p v-else class="draft-line hint">未打开草稿。选择左侧草稿，或新建一个开始维护。</p>

        <section class="panel" aria-label="知识条目">
          <div class="panel-head"><h3>经营知识</h3><span class="hint">标题与正文会进入检索与回答证据</span></div>
          <form class="form-grid" @submit.prevent="saveEntry">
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
                <button type="button" class="ghost sm" @click="resetEntry">新增条目</button>
              </div>
            </fieldset>
          </form>
          <ul class="entry-list">
            <li v-for="item in draft?.entries ?? []" :key="item.entryId">
              <button type="button" :disabled="pending" @click="Object.assign(entry, item)">
                <span>{{ item.title }}</span>
                <span class="hint">{{ typeNames[item.knowledgeType] }} · {{ item.enabled ? '启用' : '停用' }}</span>
              </button>
            </li>
          </ul>
        </section>

        <section class="panel" aria-label="指标规则">
          <div class="panel-head">
            <h3>指标规则</h3>
            <div class="inline-actions">
              <label class="inline-label">选择指标
                <select v-model="selectedMetric" :disabled="pending || !draft" @change="pickRule">
                  <option value="">新增指标</option>
                  <option v-for="item in draft?.rules ?? []" :key="item.metricId" :value="item.metricId">{{ item.label }}</option>
                </select>
              </label>
              <button type="button" class="ghost sm" :disabled="pending || !draft" @click="newRule">新增指标</button>
            </div>
          </div>
          <form class="form-grid" @submit.prevent="saveRule">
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
        </section>

        <section class="panel" aria-label="候选检索与试问">
          <div class="panel-head"><h3>候选检索与试问</h3><span class="hint">只在候选版本内生效，不影响线上</span></div>
          <form class="form-grid" @submit.prevent="search">
            <label>候选版本
              <select v-model="searchVersion" required>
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
        </section>
      </div>

      <aside class="right">
        <section class="panel" aria-label="发布检查">
          <div class="panel-head"><h3>发布检查</h3><span v-if="latestBuild?.activatedAt" class="pill ok">已发布</span><span v-else class="pill info">发布时执行</span></div>
          <ol class="check-list">
            <li v-for="(check, index) in checks" :key="check.title" :class="check.state">
              <span class="check-index">{{ index + 1 }}</span>
              <div><b>{{ check.title }}</b><p class="hint">{{ check.detail }}</p></div>
            </li>
          </ol>
          <p class="hint">全部通过后才会整体切换生效版本；失败时当前版本继续服务。</p>
        </section>

        <section class="panel" aria-label="校验与试算">
          <div class="panel-head"><h3>校验与试算</h3><span class="hint">草稿规则不生效</span></div>
          <div class="actions">
            <button type="button" class="ghost sm" :disabled="pending || !draft" @click="validate">校验规则</button>
            <button type="button" class="ghost sm" :disabled="pending || !draft" @click="build">构建候选索引</button>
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
      </aside>
    </div>
  </section>
</template>

<style scoped>
.page { display: flex; flex-direction: column; gap: 14px; padding-bottom: 24px; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.page-head h2 { margin: 0; font-size: 22px; }
.sub { margin: 6px 0 0; color: var(--muted); font-size: 12px; }
.head-actions { display: flex; gap: 8px; }
.grid { display: grid; grid-template-columns: 300px minmax(0, 1fr) 340px; gap: 14px; align-items: start; }
.panel { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-md); padding: 16px; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 10px; }
.panel-head h3 { margin: 0; font-size: 14px; }
.side, .right { display: flex; flex-direction: column; gap: 10px; }
.middle { display: flex; flex-direction: column; gap: 14px; min-width: 0; }
.draft-line { margin: 0; padding: 0 2px; font-size: 12px; color: var(--muted); }
.draft-list, .build-list, .entry-list, .result-list, .check-list { list-style: none; margin: 0; padding: 0; }
.draft-item { display: flex; flex-direction: column; gap: 2px; width: 100%; padding: 9px 10px; text-align: left;
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); }
.draft-item.on { border-color: var(--accent); background: var(--accent-soft); }
.draft-title { font-size: 13px; }
.side-divider { height: 1px; margin: 6px 0; background: var(--line); }
.build-list { display: flex; flex-direction: column; gap: 10px; margin-top: 8px; }
.build-list li { padding-top: 10px; border-top: 1px solid var(--line); }
.build-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.build-version { font-size: 12.5px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.build-actions { display: flex; gap: 6px; margin-top: 6px; }
.build-actions:empty { display: none; }
.primary { height: 34px; padding: 0 16px; font-size: 13px; color: var(--accent-ink); background: var(--accent); border: 0; border-radius: var(--radius-pill); }
.ghost { height: 34px; padding: 0 14px; font-size: 13px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-pill); }
.sm { height: 30px; padding: 0 12px; font-size: 12px; }
.primary:disabled, .ghost:disabled { opacity: .5; }
.form-grid fieldset { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 12px; margin: 0; padding: 0; border: 0; min-width: 0; }
.form-grid label { display: flex; flex-direction: column; gap: 5px; min-width: 0; font-size: 12px; color: var(--muted); }
.form-grid .wide { grid-column: 1 / -1; }
.form-grid .check { flex-direction: row; align-items: center; gap: 6px; }
.form-grid .check input { width: auto; }
.form-grid .checks { display: flex; gap: 14px; }
.form-grid input, .form-grid select, .form-grid textarea {
  height: 34px; padding: 0 9px; font-size: 13px; color: var(--ink);
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); min-width: 0; }
.form-grid textarea { height: auto; padding: 8px 9px; resize: vertical; font-family: inherit; }
.actions { display: flex; gap: 8px; }
.inline-actions { display: flex; align-items: flex-end; gap: 8px; }
.inline-label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--muted); }
.inline-label select { height: 30px; padding: 0 8px; font-size: 12px; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-sm); }
.entry-list { display: flex; flex-direction: column; gap: 2px; margin-top: 12px; border-top: 1px solid var(--line); }
.entry-list li { border-bottom: 1px solid var(--line); }
.entry-list li:last-child { border-bottom: 0; }
.entry-list button { display: flex; justify-content: space-between; gap: 10px; width: 100%; padding: 9px 4px; text-align: left; font-size: 13px; background: none; border: 0; }
.entry-list button:hover { color: var(--accent); }
.check-list { display: flex; flex-direction: column; gap: 12px; }
.check-list li { display: flex; gap: 10px; }
.check-index { display: grid; place-items: center; flex: none; width: 20px; height: 20px; border-radius: 50%;
  font-size: 11px; color: var(--muted); background: var(--bg); }
.check-list li.done .check-index { color: #fff; background: var(--ok); }
.check-list li.failed .check-index { color: #fff; background: var(--err); }
.check-list b { font-size: 13px; }
.check-list p { margin: 2px 0 0; }
.preview { margin-top: 12px; border-top: 1px solid var(--line); padding-top: 10px; }
.preview table { width: 100%; border-collapse: collapse; margin-top: 6px; }
.preview th, .preview td { padding: 6px 4px; font-size: 12px; text-align: left; border-bottom: 1px solid var(--line); }
.preview th { color: var(--muted); font-weight: 500; }
.index-footer { margin-top: 12px; padding-top: 10px; border-top: 1px solid var(--line); }
.trial { margin-top: 10px; }
.trial-result { margin-top: 10px; padding-top: 10px; border-top: 1px solid var(--line); }
.trial-result h4 { margin: 0 0 6px; font-size: 13px; }
.trial-result p { margin: 4px 0; font-size: 12px; }
.result-list li { padding: 4px 0; font-size: 12px; color: var(--muted); border-bottom: 1px solid var(--line); }
.hint { margin: 0; color: var(--muted); font-size: 12px; }
.error { margin: 0; padding: 10px 12px; color: var(--err); background: color-mix(in srgb, var(--err) 8%, #fff); border-radius: var(--radius-sm); font-size: 13px; }
.error-text { margin: 4px 0 0; font-size: 12px; color: var(--err); }
.notice { margin: 0; padding: 10px 12px; color: var(--ok); background: color-mix(in srgb, var(--ok) 8%, #fff); border-radius: var(--radius-sm); font-size: 13px; }
@media (max-width: 1280px) { .grid { grid-template-columns: 260px minmax(0, 1fr); } .right { grid-column: 1 / -1; flex-direction: row; flex-wrap: wrap; } .right > .panel { flex: 1 1 320px; } }
@media (max-width: 900px) { .grid { grid-template-columns: 1fr; } .form-grid fieldset { grid-template-columns: 1fr; } }
</style>
