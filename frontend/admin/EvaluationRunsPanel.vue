<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watch } from 'vue';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { createEvaluationClient, type EvaluationVersion, type EvaluationRun } from '../shared/evaluation-client';
import { formatTime, percent, statusLabel, statusTone } from '../shared/evaluation-view';
import { TradeError } from '../shared/trade-client';

const props = defineProps<{ initialRunId?: number | null }>();
const emit = defineEmits<{ 'open-report': [runId: number]; 'compare': [runId: number] }>();
const trade = useWorkspaceTrade();
const client = createEvaluationClient(trade);
const runs = ref<EvaluationRun[]>([]);
const selectedRun = ref<EvaluationRun | null>(null);
const selectedRunId = ref<number | null>(null);
const choices = ref<{ versionId: number; label: string }[]>([]);
const pending = ref(false);
const loading = ref(false);
const error = ref('');
const notice = ref('');
const errorIssues = ref<{ path: string; code: string; message: string }[]>([]);
const form = reactive({
  datasetVersionId: 0, baselineId: '', baselineHash: '', asOf: '2026-12-12T04:00:00Z',
  topK: 5, mode: 'FULL_AGENT' as 'FULL_AGENT' | 'RETRIEVAL_ONLY',
});
let readGeneration = 0;
let active = true;
let polling: ReturnType<typeof setInterval> | undefined;
let pollingPending = false;

const canCancel = computed(() => selectedRun.value && ['QUEUED', 'RUNNING'].includes(selectedRun.value.status));
const canRetry = computed(() => selectedRun.value && !['QUEUED', 'RUNNING'].includes(selectedRun.value.status));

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
    error.value = failure instanceof Error ? failure.message : '评测任务操作失败，请重试。';
    errorIssues.value = failure instanceof TradeError && failure.issues ? failure.issues : [];
  } finally {
    pending.value = false;
  }
}
async function loadChoices() {
  const datasets = await client.listDatasets(100, 0);
  const options: { versionId: number; label: string }[] = [];
  for (const dataset of datasets) {
    const versions = await client.listVersions(dataset.id);
    for (const version of versions) {
      if (version.status === 'PUBLISHED') {
        options.push({ versionId: version.id, label: `${dataset.name} · V${version.versionNo} · ${version.ruleVersion}` });
      }
    }
  }
  choices.value = options;
  if (!form.datasetVersionId && options.length) form.datasetVersionId = options[0].versionId;
}
async function loadRuns() {
  runs.value = await client.listRuns(50, 0);
}
async function readSelected(runId: number) {
  const generation = ++readGeneration;
  loading.value = true;
  try {
    const loaded = await client.readRun(runId);
    if (active && generation === readGeneration && selectedRunId.value === runId) {
      selectedRun.value = loaded;
      const index = runs.value.findIndex(item => item.id === runId);
      if (index >= 0) runs.value[index] = loaded;
    }
  } catch (failure) {
    if (active && generation === readGeneration && selectedRunId.value === runId) {
      error.value = failure instanceof Error ? failure.message : '任务读取失败，请重试。';
    }
  } finally {
    if (generation === readGeneration) loading.value = false;
  }
}
function selectRun(run: EvaluationRun) {
  selectedRunId.value = run.id;
  selectedRun.value = run;
  clearMessages();
  void readSelected(run.id);
}
function createRun() {
  return run(async () => {
    if (!form.datasetVersionId || !form.baselineId.trim() || !form.baselineHash.trim() || !form.asOf.trim()) {
      throw new Error('请填写已发布标准版本、基线标识、基线摘要和统计截止时刻。');
    }
    if (!Number.isInteger(Number(form.topK)) || Number(form.topK) < 1 || Number(form.topK) > 20) {
      throw new Error('TopK 须为 1 至 20 的整数。');
    }
    const created = await client.createRun({
      datasetVersionId: Number(form.datasetVersionId), baselineId: form.baselineId.trim(),
      baselineHash: form.baselineHash.trim(), asOf: form.asOf.trim(), topK: Number(form.topK), mode: form.mode,
    });
    await loadRuns();
    selectedRunId.value = created.id;
    selectedRun.value = created;
    notice.value = `评测任务 #${created.id} 已创建并进入排队；任务并发默认 1，无自动业务重试。`;
  });
}
function cancelRun() {
  return run(async () => {
    if (!selectedRun.value) return;
    selectedRun.value = await client.cancelRun(selectedRun.value.id);
    await loadRuns();
    notice.value = '任务已取消，未完成样本与尝试标记取消；已完成记录保留。';
  });
}
function retryRun() {
  return run(async () => {
    if (!selectedRun.value) return;
    selectedRun.value = await client.retryRun(selectedRun.value.id);
    await loadRuns();
    notice.value = '已显式重试：未完成样本重新排队，旧尝试与旧成绩保留。';
  });
}
function rescoreRun() {
  return run(async () => {
    if (!selectedRun.value) return;
    selectedRun.value = await client.rescoreRun(selectedRun.value.id);
    await loadRuns();
    notice.value = '已复用冻结证据完成重评分，未重新运行 Agent。';
  });
}
function openReport() {
  if (selectedRun.value) emit('open-report', selectedRun.value.id);
}
function compareRun() {
  if (selectedRun.value) emit('compare', selectedRun.value.id);
}
async function refreshActive() {
  if (!active || pending.value || pollingPending) return;
  if (!selectedRun.value || !['QUEUED', 'RUNNING'].includes(selectedRun.value.status)) return;
  pollingPending = true;
  const runId = selectedRun.value.id;
  try {
    const loaded = await client.readRun(runId);
    if (active && selectedRunId.value === runId) selectedRun.value = loaded;
    const list = await client.listRuns(50, 0);
    if (active) runs.value = list;
  } catch {
    // 轮询失败不打断当前操作，下一轮继续。
  } finally {
    pollingPending = false;
  }
}

function startPolling() {
  active = true;
  if (!polling) {
    polling = setInterval(() => { void refreshActive(); }, 2000);
  }
}
function stopPolling() {
  active = false;
  readGeneration++;
  pollingPending = false;
  if (polling) { clearInterval(polling); polling = undefined; }
}
watch(() => props.initialRunId, value => {
  if (value) {
    selectedRunId.value = value;
    void readSelected(value);
  }
});
onMounted(() => {
  startPolling();
  void run(async () => {
    await Promise.all([loadRuns(), loadChoices()]);
    if (props.initialRunId) {
      selectedRunId.value = props.initialRunId;
      await readSelected(props.initialRunId);
    } else if (runs.value.length) {
      selectRun(runs.value[0]);
    }
  });
});
onActivated(() => {
  startPolling();
});
onDeactivated(stopPolling);
onBeforeUnmount(stopPolling);
</script>

<template>
  <section class="evaluation-panel" aria-label="评测任务">
    <header class="panel-title">
      <div>
        <h3>评测任务操作</h3>
        <p class="sub">创建任务冻结标准、基线、索引与评判配置；取消、显式重试与重评分均保留历史尝试和成绩。</p>
      </div>
      <button type="button" class="ghost" :disabled="pending" @click="run(async () => { await loadRuns(); })">刷新任务</button>
    </header>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <ul v-if="errorIssues.length" class="issues" role="alert">
      <li v-for="item in errorIssues" :key="item.path + item.code">{{ item.path }} · {{ item.code }} · {{ item.message }}</li>
    </ul>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>

    <div class="runs-layout">
      <aside class="panel side">
        <form class="create-form" aria-label="创建评测任务" @submit.prevent="createRun">
          <h4>创建评测任务</h4>
          <label>标准版本
            <select v-model.number="form.datasetVersionId" :disabled="pending">
              <option v-if="!choices.length" :value="0">没有已发布标准</option>
              <option v-for="item in choices" :key="item.versionId" :value="item.versionId">{{ item.label }}</option>
            </select>
          </label>
          <label>评测模式
            <select v-model="form.mode" :disabled="pending">
              <option value="FULL_AGENT">完整问数（FULL_AGENT）</option>
              <option value="RETRIEVAL_ONLY">仅检索（RETRIEVAL_ONLY）</option>
            </select>
          </label>
          <label>基线标识<input v-model="form.baselineId" :disabled="pending" placeholder="如 golden-core"></label>
          <label>基线摘要<input v-model="form.baselineHash" :disabled="pending" placeholder="64位摘要"></label>
          <label>统计截止时刻<input v-model="form.asOf" :disabled="pending"></label>
          <label>TopK<input v-model.number="form.topK" type="number" min="1" max="20" :disabled="pending"></label>
          <button type="submit" class="primary" :disabled="pending">创建评测任务</button>
        </form>
      </aside>

      <div class="main">
        <section class="panel" aria-label="任务列表">
          <div class="section-head">
            <h4>任务列表</h4>
            <span class="muted">任务并发默认 1</span>
          </div>
          <p v-if="!runs.length" class="hint">还没有评测任务。</p>
          <ul class="pick-list">
            <li v-for="item in runs" :key="item.id">
              <button type="button" :aria-label="'选择任务 ' + item.id" :class="{ on: selectedRunId === item.id }"
                :disabled="pending" @click="selectRun(item)">
                <b>任务 #{{ item.id }}</b>
                <span class="pill" :class="statusTone(item.status)">{{ statusLabel(item.status) }}</span>
                <span>{{ statusLabel(item.mode) }}</span>
                <span class="muted">完成 {{ item.progress.completedSamples }}/{{ item.progress.totalSamples }} ·
                  评分成功 {{ item.progress.scoreSuccess }} / 不适用 {{ item.progress.scoreNotApplicable }} / 错误 {{ item.progress.scoreError }}</span>
              </button>
            </li>
          </ul>
        </section>

        <section v-if="selectedRun" class="panel" aria-label="任务配置快照">
          <header class="section-head">
            <h4>任务 #{{ selectedRun.id }} 配置与进度</h4>
            <div class="status-row">
              <span class="pill" :class="statusTone(selectedRun.status)">{{ statusLabel(selectedRun.status) }}</span>
              <span class="pill" :class="statusTone(selectedRun.qualityStatus)">质量 {{ statusLabel(selectedRun.qualityStatus) }}</span>
              <span v-if="loading" class="muted" role="status">正在读取任务…</span>
            </div>
          </header>
          <dl class="snapshot">
            <div><dt>标准版本</dt><dd>#{{ selectedRun.datasetVersionId }} · 规则 {{ selectedRun.ruleVersion ?? '—' }}</dd></div>
            <div><dt>评测模式</dt><dd>{{ statusLabel(selectedRun.mode) }}</dd></div>
            <div><dt>基线快照</dt><dd>{{ selectedRun.baselineId }} · {{ selectedRun.baselineHash }}</dd></div>
            <div><dt>统计截止</dt><dd>{{ formatTime(selectedRun.asOf) }} · Asia/Shanghai</dd></div>
            <div><dt>TopK</dt><dd>{{ selectedRun.topK ?? '—' }}</dd></div>
            <div><dt>知识索引</dt><dd>{{ selectedRun.knowledgeIndexVersion ?? '—' }}</dd></div>
            <div><dt>生成模型</dt><dd>{{ selectedRun.modelId ?? '—' }}</dd></div>
            <div><dt>评判配置</dt><dd>{{ selectedRun.judgeConfigId ?? '—' }} · {{ selectedRun.judgeEngineVersion ?? '—' }} · {{ selectedRun.judgePromptVersion ?? '—' }}</dd></div>
            <div><dt>评判模型</dt><dd>{{ selectedRun.judgeModel || '未配置' }}</dd></div>
            <div><dt>评判配置摘要</dt><dd><code>{{ selectedRun.judgeConfigHash ?? '—' }}</code></dd></div>
            <div><dt>发起管理员</dt><dd>{{ selectedRun.requestedBy }} · {{ formatTime(selectedRun.createdAt) }}</dd></div>
          </dl>
          <div class="progress">
            <span>进度 {{ percent(selectedRun.progress.completedRatio) }}</span>
            <span>等待 {{ selectedRun.progress.pendingSamples }}</span>
            <span>运行 {{ selectedRun.progress.runningSamples }}</span>
            <span>完成 {{ selectedRun.progress.completedSamples }}</span>
            <span>执行错误 {{ selectedRun.progress.errorSamples }}</span>
            <span>取消 {{ selectedRun.progress.cancelledSamples }}</span>
            <span>中断 {{ selectedRun.progress.interruptedSamples }}</span>
            <span>评分 成功 {{ selectedRun.progress.scoreSuccess }} / 不适用 {{ selectedRun.progress.scoreNotApplicable }} / 错误 {{ selectedRun.progress.scoreError }}</span>
          </div>
          <div class="actions">
            <button type="button" class="danger" :disabled="pending || !canCancel" @click="cancelRun">取消任务</button>
            <button type="button" class="ghost" :disabled="pending || !canRetry" @click="retryRun">重试任务</button>
            <button type="button" class="ghost" :disabled="pending || !canRetry" @click="rescoreRun">重新评分</button>
            <button type="button" class="primary" :disabled="pending" @click="openReport">查看报告</button>
            <button type="button" class="ghost" :disabled="pending" @click="compareRun">作为对比基线</button>
          </div>
          <p class="hint">重试会为未完成样本创建新尝试并保留旧记录；重评分只复用已完成执行证据，不重新运行 Agent。</p>
        </section>
      </div>
    </div>
  </section>
</template>

<style scoped>
.evaluation-panel { display: grid; gap: 14px; }
.panel-title { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; }
.panel-title h3 { margin: 0 0 4px; }
.sub, .hint, .muted { color: var(--muted); font-size: 12.5px; }
.runs-layout { display: grid; grid-template-columns: 300px minmax(0, 1fr); gap: 18px; align-items: start; }
.main { display: grid; gap: 14px; min-width: 0; }
.panel { background: #fff; border: 1px solid var(--line); border-radius: var(--radius-md); padding: 16px; }
label { display: grid; gap: 4px; font-size: 12.5px; margin: 8px 0; }
input, select { width: 100%; padding: 7px 9px; border: 1px solid var(--line); border-radius: var(--radius-sm); background: #fff; }
button { padding: 7px 12px; border-radius: var(--radius-pill); border: 1px solid var(--line); background: #fff; font-size: 12.5px; }
button.primary { background: var(--ink); color: #fff; border-color: var(--ink); }
button.danger { color: #7f1d1d; border-color: #e7b6b6; }
button:disabled { opacity: .55; }
.pick-list { list-style: none; padding: 0; margin: 8px 0 0; display: grid; gap: 6px; }
.pick-list button { width: 100%; text-align: left; border-radius: var(--radius-sm); display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.pick-list button.on { border-color: var(--ink); background: #f2f2ec; }
.section-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
.section-head h4, .panel h4 { margin: 0; font-size: 14px; }
.status-row { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.snapshot { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 18px; margin: 12px 0; }
.snapshot div { display: grid; gap: 2px; }
.snapshot dt { font-size: 11px; color: var(--muted); }
.snapshot dd { margin: 0; font-size: 12.5px; overflow-wrap: anywhere; }
.progress { display: flex; flex-wrap: wrap; gap: 10px; font-size: 12.5px; background: #f7f7f4; border-radius: var(--radius-sm); padding: 8px 10px; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
.issues { margin: 6px 0 0; padding-left: 18px; font-size: 12px; color: #7f1d1d; display: grid; gap: 3px; }
.error { background: #fbe3e3; color: #7f1d1d; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
.notice { background: #e5f8ec; color: #0b6b3a; padding: 8px 10px; border-radius: var(--radius-sm); margin: 0; }
code { font-size: 11px; overflow-wrap: anywhere; }
@media (max-width: 1100px) { .runs-layout { grid-template-columns: 1fr; } .snapshot { grid-template-columns: 1fr; } }
</style>
