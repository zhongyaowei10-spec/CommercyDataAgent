<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { createEvaluationClient, type EvaluationCase, type EvaluationDataset, type EvaluationValidation, type EvaluationVersion } from '../shared/evaluation-client';
import { formatTime, parseImportCases, statusLabel, statusTone } from '../shared/evaluation-view';
import { TradeError } from '../shared/trade-client';

const trade = useWorkspaceTrade();
const client = createEvaluationClient(trade);
const datasets = ref<EvaluationDataset[]>([]);
const selectedDataset = ref<EvaluationDataset | null>(null);
const versions = ref<EvaluationVersion[]>([]);
const version = ref<EvaluationVersion | null>(null);
const pending = ref(false);
const error = ref('');
const notice = ref('');
const errorIssues = ref<{ path: string; code: string; message: string }[]>([]);
const createForm = reactive({ name: '', ruleVersion: 'V1', changeReason: '' });
const copyForm = reactive({ ruleVersion: '', changeReason: '' });
const editorKey = ref<string | null>(null);
const editor = reactive({ caseKey: '', question: '', expectedBehavior: 'QUERY', split: 'DEVELOPMENT', definitionText: '{}' });
const validateResult = ref<EvaluationValidation | null>(null);
const importText = ref('');
const preflight = ref<EvaluationValidation | null>(null);
const preflightCases = ref<EvaluationCase[] | null>(null);
const preflightHash = ref<string | null>(null);
const readOnly = computed(() => version.value?.status === 'PUBLISHED');
const pendingReview = computed(() => {
  if (!version.value || !editorKey.value) return [];
  const selected = version.value.cases?.find(item => item.caseKey === editorKey.value);
  const value = selected?.definition?.reviewRequired;
  return Array.isArray(value) ? value.map(String) : [];
});
const displayedValidation = computed(() => validateResult.value ?? preflight.value);
const importDisabled = computed(() => pending.value || readOnly.value || !preflight.value?.valid
  || !preflightCases.value || preflightHash.value !== version.value?.contentHash);

function failureMessage(failure: unknown, fallback: string) {
  error.value = failure instanceof Error ? failure.message : fallback;
  if (failure instanceof TradeError && failure.issues?.length) errorIssues.value = failure.issues;
}
function clearMessages() {
  error.value = '';
  notice.value = '';
  errorIssues.value = [];
}
async function run(action: () => Promise<void>) {
  if (pending.value) return;
  pending.value = true;
  clearMessages();
  try {
    await action();
  } catch (failure) {
    failureMessage(failure, '评测集操作失败，请重试。');
  } finally {
    pending.value = false;
  }
}
async function loadDatasets() {
  datasets.value = await client.listDatasets();
}
async function loadVersions(datasetId: number) {
  versions.value = await client.listVersions(datasetId);
}
function resetValidation() {
  validateResult.value = null;
  preflight.value = null;
  preflightCases.value = null;
  preflightHash.value = null;
}
function selectCase(sample: EvaluationCase) {
  editorKey.value = sample.caseKey;
  editor.caseKey = sample.caseKey;
  editor.question = sample.question;
  editor.expectedBehavior = sample.expectedBehavior;
  editor.split = sample.split;
  editor.definitionText = JSON.stringify(sample.definition, null, 2);
}
function newCase() {
  editorKey.value = null;
  editor.caseKey = '';
  editor.question = '';
  editor.expectedBehavior = 'QUERY';
  editor.split = 'DEVELOPMENT';
  editor.definitionText = JSON.stringify({ mode: 'FULL_AGENT', knowledgeVersion: version.value?.ruleVersion ?? 'V1' }, null, 2);
}
function applyVersion(loaded: EvaluationVersion) {
  version.value = loaded;
  resetValidation();
  if (loaded.cases?.length) selectCase(loaded.cases[0]);
  else newCase();
}
function openDataset(dataset: EvaluationDataset) {
  return run(async () => {
    selectedDataset.value = dataset;
    await loadVersions(dataset.id);
    if (versions.value.length) applyVersion(await client.readVersion(versions.value[0].id));
    else {
      version.value = null;
      newCase();
    }
  });
}
function openVersion(id: number) {
  return run(async () => {
    applyVersion(await client.readVersion(id));
  });
}
function createDataset() {
  return run(async () => {
    const created = await client.createDataset({ ...createForm });
    await loadDatasets();
    selectedDataset.value = datasets.value.find(item => item.id === created.datasetId)
      ?? { id: created.datasetId, name: createForm.name, createdBy: 'admin' };
    await loadVersions(created.datasetId);
    applyVersion(created);
    notice.value = `已创建评测集草稿 V${created.versionNo}，请导入并审核样本。`;
  });
}
function saveCase() {
  return run(async () => {
    if (!version.value) return;
    if (readOnly.value) return;
    let definition: unknown;
    try {
      definition = JSON.parse(editor.definitionText);
    } catch {
      throw new Error('样本定义不是有效 JSON。');
    }
    if (!definition || typeof definition !== 'object' || Array.isArray(definition)) {
      throw new Error('样本定义须为 JSON 对象。');
    }
    const sample: EvaluationCase = { caseKey: editor.caseKey.trim(), question: editor.question.trim(),
      expectedBehavior: editor.expectedBehavior, split: editor.split, definition: definition as Record<string, unknown> };
    const updated = await client.saveCase(version.value.id, sample, version.value.contentHash);
    version.value = updated;
    validateResult.value = null;
    if (selectedDataset.value) await loadVersions(selectedDataset.value.id);
    if (updated.cases) {
      const saved = updated.cases.find(item => item.caseKey === sample.caseKey);
      if (saved) selectCase(saved);
    }
    notice.value = `样本 ${sample.caseKey} 已保存。`;
  });
}
function deleteCase() {
  return run(async () => {
    if (!version.value || !editorKey.value || readOnly.value) return;
    await client.deleteCase(version.value.id, editorKey.value, version.value.contentHash);
    const key = editorKey.value;
    version.value = await client.readVersion(version.value.id);
    if (selectedDataset.value) await loadVersions(selectedDataset.value.id);
    const updated = version.value;
    if (updated.cases?.length) selectCase(updated.cases[0]);
    else newCase();
    notice.value = `样本 ${key} 已从草稿删除。`;
  });
}
function validate() {
  return run(async () => {
    if (!version.value) return;
    preflight.value = null;
    validateResult.value = await client.validateVersion(version.value.id);
    notice.value = validateResult.value.valid ? '发布前校验通过。' : '发布前校验发现需处理项。';
  });
}
function publish() {
  return run(async () => {
    if (!version.value) return;
    const updated = await client.publishVersion(version.value.id, version.value.contentHash);
    version.value = updated;
    validateResult.value = null;
    if (selectedDataset.value) await loadVersions(selectedDataset.value.id);
    notice.value = `版本 V${updated.versionNo} 已审核发布，标准变为只读。`;
  });
}
function copyVersion() {
  return run(async () => {
    if (!version.value) return;
    if (!copyForm.ruleVersion.trim() || !copyForm.changeReason.trim()) {
      throw new Error('请填写新规则版本和变更原因后再复制。');
    }
    const copied = await client.copyVersion(version.value.id, {
      expectedHash: version.value.contentHash, ruleVersion: copyForm.ruleVersion.trim(), changeReason: copyForm.changeReason.trim(),
    });
    if (selectedDataset.value) await loadVersions(selectedDataset.value.id);
    applyVersion(copied);
    notice.value = `已复制为新草稿 V${copied.versionNo}，旧版本与历史报告保持不变，请完成复核后发布。`;
  });
}
function deleteDraft() {
  return run(async () => {
    if (!version.value || readOnly.value) return;
    const id = version.value.id;
    await client.deleteDraft(id, version.value.contentHash);
    await loadDatasets();
    if (selectedDataset.value) {
      await loadVersions(selectedDataset.value.id);
      if (versions.value.length) applyVersion(await client.readVersion(versions.value[0].id));
      else { version.value = null; newCase(); }
    }
    notice.value = `草稿 ${id} 已删除。`;
  });
}
function runPreflight() {
  return run(async () => {
    if (!version.value) return;
    validateResult.value = null;
    const cases = parseImportCases(importText.value);
    preflightCases.value = cases;
    preflightHash.value = version.value.contentHash;
    preflight.value = await client.preflight(version.value.id, version.value.contentHash, cases);
    notice.value = preflight.value.valid ? `导入预检通过，共 ${cases.length} 条样本。` : '导入预检发现需修正项。';
  });
}
function confirmImport() {
  return run(async () => {
    if (!version.value || !preflightCases.value || !preflight.value?.valid || preflightHash.value !== version.value.contentHash) return;
    const imported = await client.importCases(version.value.id, preflightHash.value, preflightCases.value);
    version.value = imported;
    resetValidation();
    importText.value = '';
    if (selectedDataset.value) await loadVersions(selectedDataset.value.id);
    if (imported.cases?.length) selectCase(imported.cases[imported.cases.length - 1]);
    notice.value = '样本已整批导入草稿。';
  });
}

onMounted(() => {
  void run(async () => {
    await loadDatasets();
    if (datasets.value.length) {
      selectedDataset.value = datasets.value[0];
      await loadVersions(selectedDataset.value.id);
      if (versions.value.length) applyVersion(await client.readVersion(versions.value[0].id));
    }
  });
});
</script>

<template>
  <section class="evaluation-panel" aria-label="评测集与发布">
    <header class="panel-title">
      <div>
        <h3>评测集与审核发布</h3>
        <p class="sub">草稿维护、导入预检、完整校验与发布；发布后标准只读，新口径请复制为新草稿并重新审核。</p>
      </div>
      <button type="button" class="ghost" :disabled="pending" @click="run(async () => { await loadDatasets(); })">刷新目录</button>
    </header>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <ul v-if="errorIssues.length" class="issues" role="alert">
      <li v-for="item in errorIssues" :key="item.path + item.code">{{ item.path }} · {{ item.code }} · {{ item.message }}</li>
    </ul>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>

    <div class="dataset-layout">
      <aside class="panel side">
        <section aria-label="评测集目录">
          <h4>评测集目录</h4>
          <ul class="pick-list">
            <li v-for="dataset in datasets" :key="dataset.id">
              <button type="button" :class="{ on: selectedDataset?.id === dataset.id }" :disabled="pending" @click="openDataset(dataset)">
                {{ dataset.name }} <small>#{{ dataset.id }}</small>
              </button>
            </li>
          </ul>
          <p v-if="!datasets.length" class="hint">还没有评测集，先创建一个草稿。</p>
        </section>
        <form class="create-form" aria-label="新建评测集" @submit.prevent="createDataset">
          <h4>新建评测集</h4>
          <label>评测集名称<input v-model="createForm.name" :disabled="pending" required></label>
          <label>规则版本<input v-model="createForm.ruleVersion" :disabled="pending" required></label>
          <label>变更原因<input v-model="createForm.changeReason" :disabled="pending" required></label>
          <button type="submit" class="primary" :disabled="pending">新建评测集</button>
        </form>
        <section v-if="selectedDataset" aria-label="版本列表">
          <h4>{{ selectedDataset.name }} 的版本</h4>
          <ul class="pick-list">
            <li v-for="item in versions" :key="item.id">
              <button type="button" :class="{ on: version?.id === item.id }" :disabled="pending" @click="openVersion(item.id)">
                V{{ item.versionNo }} · {{ item.ruleVersion }} · {{ statusLabel(item.status) }}
              </button>
            </li>
          </ul>
        </section>
      </aside>

      <div v-if="version" class="detail">
        <section class="panel" aria-label="版本信息">
          <header class="version-head">
            <h4>版本 V{{ version.versionNo }} · {{ version.ruleVersion }}</h4>
            <span class="pill" :class="statusTone(version.status)">{{ statusLabel(version.status) }}</span>
          </header>
          <p class="meta">内容摘要 <code>{{ version.contentHash }}</code></p>
          <p class="meta">变更原因：{{ version.changeReason }}</p>
          <p v-if="version.reviewedBy" class="meta">审核人 {{ version.reviewedBy }} · 审核时间 {{ formatTime(version.reviewedAt) }}</p>
          <p v-if="version.sourceVersionId" class="meta">来源版本 #{{ version.sourceVersionId }}（复制新口径保留旧标准）</p>
          <p v-if="readOnly" class="readonly" role="status">已发布，只读：标准不可修改；如需调整请复制为新草稿并重新审核。</p>
          <div class="actions">
            <button type="button" class="ghost" :disabled="pending" @click="validate">发布前校验</button>
            <button type="button" class="primary" :disabled="pending || readOnly" @click="publish">审核发布</button>
            <button v-if="!readOnly" type="button" class="danger" :disabled="pending" @click="deleteDraft">删除草稿</button>
          </div>
          <form class="copy-form" aria-label="版本复制" @submit.prevent="copyVersion">
            <h5>复制为新草稿（新口径并排审核）</h5>
            <label>复制到规则版本<input v-model="copyForm.ruleVersion" :disabled="pending"></label>
            <label>复制原因<input v-model="copyForm.changeReason" :disabled="pending"></label>
            <button type="submit" class="ghost" :disabled="pending">复制为新草稿</button>
          </form>
        </section>

        <section v-if="displayedValidation" class="panel" aria-label="校验结果">
          <h4>字段校验结果</h4>
          <p :class="displayedValidation.valid ? 'notice' : 'error'">
            {{ displayedValidation.valid ? '校验通过' : '校验未通过，请修正以下字段' }}
          </p>
          <ul v-if="displayedValidation.issues.length" class="issues">
            <li v-for="item in displayedValidation.issues" :key="item.path + item.code">
              {{ item.path }} · {{ item.code }} · {{ item.message }}
            </li>
          </ul>
        </section>

        <div class="editor-grid">
          <section class="panel" aria-label="样本列表">
            <div class="section-head">
              <h4>草稿样本（{{ version.cases?.length ?? 0 }}）</h4>
              <button type="button" class="ghost" :disabled="pending || readOnly" @click="newCase">新增样本</button>
            </div>
            <ul class="pick-list">
              <li v-for="sample in version.cases ?? []" :key="sample.caseKey">
                <button type="button" :class="{ on: editorKey === sample.caseKey }" :disabled="pending" @click="selectCase(sample)">
                  {{ sample.caseKey }} · {{ sample.expectedBehavior }}
                </button>
              </li>
            </ul>
            <p v-if="!version.cases?.length" class="hint">草稿还没有样本，可手工新增或从 JSON 批量导入。</p>
          </section>

          <section class="panel" aria-label="样本编辑">
            <h4>{{ editorKey ? '编辑样本' : '新增样本' }}</h4>
            <label>样本标识<input v-model="editor.caseKey" :disabled="pending || readOnly"></label>
            <label>问题<input v-model="editor.question" :disabled="pending || readOnly"></label>
            <label>预期行为
              <select v-model="editor.expectedBehavior" :disabled="pending || readOnly">
                <option v-for="value in ['QUERY','SQL_GENERATED','CHAT','EXPLAIN','CLARIFY','MISSING_DATA','REJECTED','FORBIDDEN','RETRYABLE_FAILURE']" :key="value">{{ value }}</option>
              </select>
            </label>
            <label>样本分组
              <select v-model="editor.split" :disabled="pending || readOnly">
                <option v-for="value in ['DEVELOPMENT','VALIDATION','HOLDOUT']" :key="value">{{ value }}</option>
              </select>
            </label>
            <label>样本定义 JSON<textarea v-model="editor.definitionText" rows="8" :disabled="pending || readOnly"></textarea></label>
            <p v-if="pendingReview.length" class="review-tags">待复核：{{ pendingReview.join('、') }}（复制新口径后须逐题校对并移除标记）</p>
            <div class="actions">
              <button type="button" class="primary" :disabled="pending || readOnly" @click="saveCase">保存样本</button>
              <button type="button" class="danger" :disabled="pending || readOnly || !editorKey" @click="deleteCase">删除样本</button>
            </div>
          </section>
        </div>

        <section class="panel" aria-label="批量导入">
          <h4>批量导入（保留稳定 ID，整批校验，不静默过滤坏题）</h4>
          <label>导入样本 JSON<textarea v-model="importText" rows="5" :disabled="pending || readOnly" placeholder='[{"caseKey":"...","question":"...","expectedBehavior":"QUERY","split":"DEVELOPMENT","definition":{}}]'></textarea></label>
          <div class="actions">
            <button type="button" class="ghost" :disabled="pending || readOnly || !importText.trim()" @click="runPreflight">导入预检</button>
            <button type="button" class="primary" :disabled="importDisabled" @click="confirmImport">确认导入</button>
          </div>
          <p class="hint">先预检再导入；草稿摘要变化后旧预检失效，须重新预检。</p>
        </section>
      </div>
      <p v-else class="hint">选择或新建评测集查看版本与样本。</p>
    </div>
  </section>
</template>

<style scoped>
.evaluation-panel { display: grid; gap: 14px; }
.panel-title { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; }
.panel-title h3 { margin: 0 0 4px; }
.sub, .hint, .meta { color: var(--muted); font-size: 12.5px; margin: 4px 0; }
.dataset-layout { display: grid; grid-template-columns: 280px minmax(0, 1fr); gap: 18px; align-items: start; }
.panel { background: #fff; border: 1px solid var(--line); border-radius: var(--radius-md); padding: 16px; }
.side { display: grid; gap: 14px; }
.detail { display: grid; gap: 14px; min-width: 0; }
.pick-list { list-style: none; padding: 0; margin: 8px 0 0; display: grid; gap: 5px; }
.pick-list button { width: 100%; text-align: left; padding: 8px 10px; border: 1px solid var(--line); border-radius: var(--radius-sm); background: #fff; font-size: 12.5px; }
.pick-list button.on { border-color: var(--ink); background: #f2f2ec; }
.pick-list small { color: var(--muted); }
label { display: grid; gap: 4px; font-size: 12.5px; margin: 8px 0; }
input, select, textarea { width: 100%; padding: 7px 9px; border: 1px solid var(--line); border-radius: var(--radius-sm); background: #fff; }
textarea { font-family: var(--font-mono); font-size: 11.5px; resize: vertical; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
button { padding: 7px 12px; border-radius: var(--radius-pill); border: 1px solid var(--line); background: #fff; font-size: 12.5px; }
button.primary { background: var(--ink); color: #fff; border-color: var(--ink); }
button.ghost { background: #fff; }
button.danger { color: #7f1d1d; border-color: #e7b6b6; }
button:disabled { opacity: .55; }
.version-head, .section-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.version-head h4, .panel h4 { margin: 0; font-size: 14px; }
.readonly { background: #fff7e6; color: #7a4b00; padding: 8px 10px; border-radius: var(--radius-sm); font-size: 12.5px; }
.copy-form { margin-top: 14px; border-top: 1px solid var(--line); padding-top: 10px; }
.copy-form h5 { margin: 0 0 6px; font-size: 12.5px; }
.editor-grid { display: grid; grid-template-columns: 260px minmax(0, 1fr); gap: 14px; }
.create-form { border-top: 1px solid var(--line); padding-top: 10px; }
.issues { margin: 6px 0 0; padding-left: 18px; font-size: 12px; color: #7f1d1d; display: grid; gap: 3px; }
.error { background: #fbe3e3; color: #7f1d1d; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
.notice { background: #e5f8ec; color: #0b6b3a; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
.review-tags { font-size: 12px; color: #7a4b00; background: #fff7e6; padding: 6px 8px; border-radius: var(--radius-sm); }
code { font-size: 11px; overflow-wrap: anywhere; }
@media (max-width: 1100px) { .dataset-layout, .editor-grid { grid-template-columns: 1fr; } }
</style>
