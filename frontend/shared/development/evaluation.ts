import type { EvaluationCase, EvaluationVersion, EvaluationRun, EvaluationReport, EvaluationSampleReport,
  EvaluationValidation } from '../evaluation-client';
import { check, requireValue, nextId, now, page, type Sandbox } from './state';
import { json, type MockContext } from './http';
import { dashboard } from './insights';

function validation(cases: EvaluationCase[]): EvaluationValidation {
  const issues = [];
  const keys = new Set<string>();
  for (const [index, sample] of cases.entries()) {
    if (!sample.caseKey?.trim() || !sample.question?.trim() || !sample.expectedBehavior || !sample.definition
        || typeof sample.definition !== 'object' || Array.isArray(sample.definition)) {
      issues.push({ path: `cases[${index}]`, code: 'INVALID', message: '请填写样本标识、问题、预期行为和对象格式的定义。' });
    }
    if (keys.has(sample.caseKey)) issues.push({ path: `cases[${index}].caseKey`, code: 'DUPLICATE', message: '样本标识重复。' });
    keys.add(sample.caseKey);
  }
  if (!cases.length) issues.push({ path: 'cases', code: 'EMPTY', message: '至少需要一个样本。' });
  return { valid: issues.length === 0, issues };
}

export function evaluationReport(state: Sandbox, run: EvaluationRun): EvaluationReport {
  const version = requireValue(state.versions.find(item => item.id === run.datasetVersionId));
  const done = run.status === 'COMPLETED';
  const count = version.cases?.length ?? 0;
  const result = { columns: [{ name: 'paid_amount', type: 'DECIMAL', unit: '元' }],
    rows: [[dashboard(state).metrics.paidAmount]], truncated: false, executedAt: now(), durationMs: 12 };
  const sql = 'SELECT SUM(line_amount) AS paid_amount FROM mock_order_items;';
  const metricStats = { value: done ? 1 : null, numerator: done ? count : 0, denominator: count,
    applicableCount: done ? count : 0, notApplicableCount: 0, errorCount: 0 };
  const samples: EvaluationSampleReport[] = (version.cases ?? []).map(sample => ({
    caseKey: sample.caseKey, question: sample.question, expectedBehavior: sample.expectedBehavior, split: sample.split,
    relevantKnowledgeGroups: [['demo-paid']], requiredKnowledgeGroups: [['demo-paid']], referenceAnswer: '前端模拟参考答案',
    sampleStatus: done ? 'COMPLETED' : run.status, actualRoute: sample.expectedBehavior, queryExecuted: done,
    executionSucceeded: done, executionAttemptId: 1, executionAttemptNo: 1, executionAttemptStatus: done ? 'SUCCESS' : 'PENDING',
    executionErrorCode: null, scoringAttemptStatus: done ? 'SUCCESS' : null, scoringAttemptNo: done ? 1 : null,
    scoringStatus: done ? 'SUCCESS' : null, scoringReason: '仅用于前端报告交互，未运行评测或模型。',
    faithfulnessScore: done ? 1 : null, scoringError: false, sql: done ? sql : null, sqlParameters: [],
    calculation: '前端模拟评测', message: '【前端模拟】报告数据不代表模型质量。', conditions: {}, sqlResult: done ? result : null,
    durationMs: done ? 12 : null, audit: null,
    reference: done ? { sql, parameters: [], columns: result.columns, rows: result.rows, ordered: false, scale: 2, roundingMode: 'HALF_UP' } : null,
    referenceStatus: done ? 'SUCCESS' : 'PENDING', referenceErrorCode: null, baselineError: false,
    comparison: done ? { columnsMatch: true, rowsMatch: true, orderMatch: true, truncated: false, resultMatch: true,
      conditionsMatch: true, endToEndPass: true, failureCodes: [], differences: [], expectedRowCount: 1, actualRowCount: 1 } : null,
    retrievals: done ? [{ domain: 'KNOWLEDGE', phase: 'RETRIEVAL', source: 'frontend-mock', query: sample.question,
      requestedK: run.topK ?? 5, status: 'SUCCESS', errorCode: null,
      metrics: { status: 'SUCCESS', applicabilityReason: 'APPLICABLE', requestedK: run.topK ?? 5, returnedIds: ['demo-paid'],
        actualReturnedCount: 1, recall: 1, precision: 1, mrr: 1, recallHits: 1, recallTotal: 1,
        precisionHits: 1, precisionTotal: 1, firstRelevantRank: 1, requiredComplete: true, unrelatedRecallCount: 0 },
      hits: [{ rank: 1, entryId: 'demo-paid', version: version.ruleVersion, score: 0.95, reason: '前端模拟召回',
        knowledgeType: 'METRIC_DEFINITION', title: '实付金额', targetId: 'paidAmount' }] }] : [],
    attempts: done ? [{ id: 1, kind: 'SCORING', attemptNo: 1, status: 'SUCCESS', errorCode: null, createdAt: now(),
      scores: [{ id: 1, metricId: 'faithfulness', metricVersion: 'mock-v1', status: 'SUCCESS', score: 1,
        reason: '前端模拟评分，不代表真实评测', details: { claims: [] }, createdAt: now() }] }] : [],
  }));
  return { run, standard: { versionId: version.id, datasetId: version.datasetId,
    datasetName: state.datasets.find(item => item.id === version.datasetId)?.name ?? null, versionNo: version.versionNo,
    sourceVersionId: version.sourceVersionId, status: version.status, ruleVersion: version.ruleVersion,
    contentHash: version.contentHash, changeReason: version.changeReason, reviewedBy: version.reviewedBy, reviewedAt: version.reviewedAt },
    context: { source: 'frontend-mock', note: '未运行真实模型或评测' },
    business: { totalSamples: count, completedCount: done ? count : 0, completedCoverage: done ? 1 : 0,
      behaviorPassCount: done ? count : 0, queryExpectedCount: count, executionSuccessCount: done ? count : 0,
      executionSuccessRate: done ? 1 : 0, resultMatchedCount: done ? count : 0, resultAccuracyRate: done ? 1 : 0,
      endToEndPassCount: done ? count : 0, endToEndPassRate: done ? 1 : 0, sqlOnlyCount: 0, sqlOnlyPassedCount: 0,
      sqlOnlyExecutionViolations: 0, wrongClarificationCount: 0, baselineErrorCount: 0, scoringErrorCount: 0,
      incompleteCount: done ? 0 : count, cancelledCount: run.status === 'CANCELLED' ? count : 0,
      interruptedCount: 0, pendingCount: run.status === 'RUNNING' ? count : 0, qualityStatus: done ? 'PASS' : 'INCOMPLETE' },
    faithfulness: { totalSamples: count, scoredSamples: done ? count : 0, notApplicableSamples: 0, errorSamples: 0,
      missingSamples: done ? 0 : count, averageScore: done ? 1 : null, completionRate: done ? 1 : 0 },
    ragSources: [{ key: 'KNOWLEDGE:RETRIEVAL:frontend-mock', domain: 'KNOWLEDGE', phase: 'RETRIEVAL', source: 'frontend-mock',
      requestedK: run.topK, summary: { sampleCount: count, recall: metricStats, precision: metricStats,
        mrr: metricStats, requiredCompleteness: metricStats } }],
    formula: '前端模拟报告，仅供页面交互测试。', qualityStatus: done ? 'PASS' : 'INCOMPLETE', generatedAt: now(), samples };
}

export function evaluation({ state, url, method, body, init }: MockContext): Response | undefined {
  const path = url.pathname;
  const root = '/api/admin/evaluation';
  if (!path.startsWith(root)) return undefined;
  if (path === root + '/datasets') {
    if (method === 'GET') return json(page(state.datasets, url.searchParams).items);
    if (method === 'POST') {
      check(typeof body.name === 'string' && body.name.trim() && body.ruleVersion && body.changeReason, '请填写评测集名称、规则版本和变更原因。');
      const dataset = { id: nextId(state), name: body.name, createdBy: 'Admin' };
      state.datasets.unshift(dataset);
      const version: EvaluationVersion = { id: nextId(state), datasetId: dataset.id, versionNo: 1, sourceVersionId: null,
        status: 'DRAFT', ruleVersion: String(body.ruleVersion), contentHash: `mock-${state.sequence}`, changeReason: String(body.changeReason),
        reviewedBy: null, reviewedAt: null, cases: [] };
      state.versions.unshift(version); return json(version);
    }
  }
  const datasetMatch = /^\/api\/admin\/evaluation\/datasets\/(\d+)\/versions$/.exec(path);
  if (datasetMatch && method === 'GET') return json(state.versions.filter(item => item.datasetId === Number(datasetMatch[1])));
  const versionMatch = /^\/api\/admin\/evaluation\/versions\/(\d+)(?:\/(cases\/([^/]+)|import-preflight|import|validate|publish|copy))?$/.exec(path);
  if (versionMatch) {
    const version = requireValue(state.versions.find(item => item.id === Number(versionMatch[1])));
    const action = versionMatch[2];
    if (method === 'GET' && !action) return json(version);
    if (method === 'POST' && action === 'validate') return json(validation(version.cases ?? []));
    const expectedHash = method === 'DELETE' ? new Headers(init?.headers).get('If-Match') : body.expectedHash;
    check(expectedHash === version.contentHash, '评测版本已变化，请重新加载。', 409);
    if (action === 'copy' && method === 'POST') {
      const copied: EvaluationVersion = { ...structuredClone(version), id: nextId(state), status: 'DRAFT', sourceVersionId: version.id,
        versionNo: Math.max(...state.versions.filter(item => item.datasetId === version.datasetId).map(item => item.versionNo)) + 1,
        contentHash: `mock-${state.sequence}`, ruleVersion: String(body.ruleVersion ?? version.ruleVersion),
        changeReason: String(body.changeReason ?? '复制模拟版本'), reviewedBy: null, reviewedAt: null };
      state.versions.unshift(copied); return json(copied);
    }
    check(version.status === 'DRAFT', '已发布版本只读，请先复制草稿。', 409);
    const changeHash = () => { version.contentHash = `mock-${nextId(state)}`; };
    if (action?.startsWith('cases/')) {
      const key = decodeURIComponent(versionMatch[3]);
      if (method === 'DELETE') {
        requireValue(version.cases?.find(item => item.caseKey === key));
        version.cases = version.cases!.filter(item => item.caseKey !== key); changeHash(); return json(null, 204);
      }
      if (method === 'PUT') {
        const sample = body.sample as EvaluationCase;
        check(sample?.caseKey === key && validation([sample]).valid, '样本内容无效。');
        const prior = version.cases?.find(item => item.caseKey === key);
        if (prior) Object.assign(prior, sample); else (version.cases ??= []).push(sample);
        changeHash(); return json(version);
      }
    }
    if ((action === 'import' || action === 'import-preflight') && method === 'POST') {
      check(Array.isArray(body.cases), '导入数据须为数组。');
      const cases = body.cases as EvaluationCase[];
      const result = validation(cases);
      if (action === 'import-preflight') return json(result);
      check(result.valid, result.issues[0]?.message ?? '样本校验失败。');
      for (const sample of cases) {
        const prior = version.cases?.find(item => item.caseKey === sample.caseKey);
        if (prior) Object.assign(prior, sample); else (version.cases ??= []).push(sample);
      }
      changeHash(); return json(version);
    }
    if (action === 'publish' && method === 'POST') {
      const result = validation(version.cases ?? []);
      check(result.valid, result.issues[0]?.message ?? '发布校验失败。');
      version.status = 'PUBLISHED'; version.reviewedBy = 'Admin'; version.reviewedAt = now(); changeHash(); return json(version);
    }
    if (!action && method === 'DELETE') { state.versions = state.versions.filter(item => item.id !== version.id); return json(null, 204); }
  }
  if (path === root + '/runs') {
    if (method === 'GET') return json(page(state.runs, url.searchParams).items);
    if (method === 'POST') {
      const version = requireValue(state.versions.find(item => item.id === Number(body.datasetVersionId)));
      check(version.status === 'PUBLISHED', '请选择已发布评测版本。', 409);
      check(body.baselineId && body.baselineHash && Number.isFinite(Date.parse(String(body.asOf))), '请填写基准标识、哈希和有效时间。');
      const count = version.cases?.length ?? 0;
      const run: EvaluationRun = { id: nextId(state), datasetVersionId: version.id, mode: body.mode === 'RETRIEVAL_ONLY' ? 'RETRIEVAL_ONLY' : 'FULL_AGENT',
        status: 'RUNNING', qualityStatus: 'INCOMPLETE', baselineId: String(body.baselineId), baselineHash: String(body.baselineHash),
        asOf: String(body.asOf), requestedBy: 'Admin', createdAt: now(), ruleVersion: version.ruleVersion,
        knowledgeIndexVersion: version.ruleVersion, modelId: 'frontend-mock', topK: Number(body.topK) || 5,
        judgeConfigId: null, judgeConfigHash: null, judgeEngineVersion: null, judgePromptVersion: null, judgeModel: null,
        progress: { totalSamples: count, pendingSamples: count, runningSamples: 0, completedSamples: 0, errorSamples: 0,
          cancelledSamples: 0, interruptedSamples: 0, scoreSuccess: 0, scoreNotApplicable: 0, scoreError: 0, completedRatio: 0 } };
      state.runs.unshift(run); return json(run);
    }
  }
  const runMatch = /^\/api\/admin\/evaluation\/runs\/(\d+)(?:\/(cancel|retry|rescore|report))?$/.exec(path);
  if (runMatch) {
    const run = requireValue(state.runs.find(item => item.id === Number(runMatch[1])));
    if (method === 'GET') {
      // 确定性延时让取消按钮可操作，刷新或轮询后完成，不启动后台任务。
      if (run.status === 'RUNNING' && Date.now() - Date.parse(run.createdAt) > 2000) {
        run.status = 'COMPLETED'; run.qualityStatus = 'PASS';
        run.progress = { ...run.progress, pendingSamples: 0, completedSamples: run.progress.totalSamples,
          cancelledSamples: 0, scoreSuccess: run.progress.totalSamples, completedRatio: 1 };
      }
      return json(runMatch[2] === 'report' ? evaluationReport(state, run) : run);
    }
    if (method === 'POST' && runMatch[2]) {
      if (runMatch[2] === 'cancel') {
        check(run.status === 'RUNNING' || run.status === 'QUEUED', '当前任务不可取消。', 409);
        run.status = 'CANCELLED'; run.qualityStatus = 'INCOMPLETE';
        run.progress.cancelledSamples = run.progress.totalSamples; run.progress.pendingSamples = 0;
      } else {
        check(!['RUNNING', 'QUEUED'].includes(run.status), '任务仍在运行。', 409);
        run.status = 'RUNNING'; run.createdAt = now(); run.qualityStatus = 'INCOMPLETE';
        run.progress = { ...run.progress, pendingSamples: run.progress.totalSamples, completedSamples: 0,
          cancelledSamples: 0, completedRatio: 0, scoreSuccess: 0 };
      }
      return json(run);
    }
  }
  if (path === root + '/reports/compare' && method === 'GET') {
    const base = evaluationReport(state, requireValue(state.runs.find(item => item.id === Number(url.searchParams.get('base')))));
    const target = evaluationReport(state, requireValue(state.runs.find(item => item.id === Number(url.searchParams.get('target')))));
    const comparable = base.standard.contentHash === target.standard.contentHash;
    return json({ base, target, comparable, incompatibilityReasons: comparable ? [] : ['模拟评测标准不一致'],
      experimentalChanges: ['前端模拟对比'], metricDeltas: [{ key: 'endToEndPassRate', label: '端到端通过率',
        baseValue: base.business.endToEndPassRate, targetValue: target.business.endToEndPassRate,
        delta: (target.business.endToEndPassRate ?? 0) - (base.business.endToEndPassRate ?? 0), baseApplicableCount: base.samples.length, targetApplicableCount: target.samples.length }],
      samples: base.samples.map(sample => ({ caseKey: sample.caseKey, question: sample.question, base: sample,
        target: target.samples.find(item => item.caseKey === sample.caseKey) ?? null, deltas: [] })) });
  }
  return undefined;
}
