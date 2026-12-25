const { test, expect } = require('@playwright/test');

const base = 'http://127.0.0.1:5184';

async function install(page, handler, role = 'ADMIN') {
  await page.route('**/api/**', async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const method = request.method();
    const send = (data, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(data) });
    if (path === '/api/auth/session') return send({ username: role === 'ADMIN' ? 'admin' : 'operator-a', role });
    if (path === '/api/auth/csrf') return send({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
    if (path === '/api/auth/login') return route.fulfill({ status: 204 });
    return handler(route, request, path, method, send);
  });
}

async function loginAdmin(page) {
  await page.goto(base + '/admin/#/evaluation');
  await expect(page.getByRole('heading', { name: '评测中心' })).toBeVisible();
}

function run(id, status = 'COMPLETED', overrides = {}) {
  return {
    id, datasetVersionId: 10, mode: 'FULL_AGENT', status, qualityStatus: 'INCOMPLETE', baselineId: 'golden-core',
    baselineHash: 'b'.repeat(64), asOf: '2026-12-12T04:00:00Z', requestedBy: 'admin',
    createdAt: '2026-12-17T04:00:00Z', ruleVersion: 'V1', knowledgeIndexVersion: 'K1', modelId: 'model-a', topK: 5,
    judgeConfigId: 'judge-local-v1', judgeConfigHash: '4345c76c994dc86300e9c7df132abd4b9db08a412b891d0e14cfc20a57694d21',
    judgeEngineVersion: 'ragas-0.4.4', judgePromptVersion: 'faithfulness-zh-v1', judgeModel: 'deepseek-chat',
    progress: { totalSamples: 3, pendingSamples: 0, runningSamples: 0, completedSamples: 3, errorSamples: 0,
      cancelledSamples: 0, interruptedSamples: 0, scoreSuccess: 1, scoreNotApplicable: 1, scoreError: 1, completedRatio: 1 },
    ...overrides,
  };
}

function sample(overrides = {}) {
  return {
    caseKey: 'J01', question: '12月1日至当前，所有成功支付订单的总实付是多少？', expectedBehavior: 'QUERY',
    split: 'DEVELOPMENT', relevantKnowledgeGroups: [['refund-time'], ['paid-amount']],
    requiredKnowledgeGroups: [['refund-time']], referenceAnswer: '按成功支付事件金额汇总，区间按北京时间。',
    sampleStatus: 'COMPLETED', actualRoute: 'QUERY', queryExecuted: true, executionSucceeded: true,
    executionAttemptId: 11, executionAttemptNo: 1, executionAttemptStatus: 'COMPLETED', executionErrorCode: null,
    scoringAttemptStatus: 'COMPLETED', scoringAttemptNo: 2, scoringStatus: 'SUCCESS', scoringReason: 'SCORED',
    faithfulnessScore: 0.75, scoringError: false,
    sql: 'SELECT SUM(i.unit_price*i.quantity) AS paidAmount FROM order_events e', sqlParameters: ['PAYMENT'],
    calculation: '按同版成功支付事件和成交快照统计。', message: '查询成功，返回1行。',
    conditions: { metric: 'paidAmount', rangeStart: '2026-11-30T16:00:00Z', rangeEnd: '2026-12-12T04:00:00Z' },
    sqlResult: { columns: [{ name: 'paidAmount', type: 'NEWDECIMAL', unit: 'CNY' }], rows: [['1094.00']],
      truncated: false, executedAt: '2026-12-17T04:00:01Z', durationMs: 5 },
    durationMs: 37,
    audit: { baselineId: 'golden-core', agentRunId: 'agent-run-1', conversationId: 5, turnId: 7,
      normalizedSql: 'SELECT SUM(i.unit_price*i.quantity) AS paidAmount FROM order_events e', parameters: ['PAYMENT'],
      validationStatus: 'QUERY', errorCode: null, executedAt: '2026-12-17T04:00:01Z', durationMs: 20,
      rowCount: 1, truncated: false, modelId: 'model-a', promptVersion: 'CHAT-SQL-PROMPT-2' },
    reference: { sql: 'SELECT SUM(i.unit_price*i.quantity) AS paidAmount FROM order_events e',
      parameters: [{ type: 'STRING', value: 'PAYMENT' }],
      columns: [{ name: 'paidAmount', type: 'NEWDECIMAL', unit: 'CNY' }], rows: [['1095.00']],
      ordered: false, scale: 2, roundingMode: 'HALF_UP' },
    referenceStatus: 'SUCCESS', referenceErrorCode: null, baselineError: false,
    comparison: { columnsMatch: true, rowsMatch: false, orderMatch: true, truncated: false, resultMatch: false,
      conditionsMatch: true, endToEndPass: false, failureCodes: ['ROWS'], expectedRowCount: 1, actualRowCount: 1,
      differences: [{ kind: 'VALUE', row: 0, column: 0, expected: '1095.00', actual: '1094.00', difference: -1,
        detail: '结果值不一致。' }] },
    retrievals: [{ domain: 'BUSINESS', phase: 'INITIAL', source: 'VECTOR', query: '实付', requestedK: 5,
      status: 'SUCCESS', errorCode: null,
      metrics: { status: 'SUCCESS', applicabilityReason: 'COMPUTED', requestedK: 5, returnedIds: ['X', 'A', 'B', 'Y', 'Z'],
        actualReturnedCount: 5, recall: 0.666666666667, precision: 0.4, mrr: 0.5, recallHits: 2, recallTotal: 3,
        precisionHits: 2, precisionTotal: 5, firstRelevantRank: 2, requiredComplete: false, unrelatedRecallCount: 0 },
      hits: [{ rank: 1, entryId: 'K-1', version: 'V1', score: 0.93, reason: 'ACCEPTED',
        knowledgeType: 'METRIC_DEFINITION', title: '退款口径', targetId: 'refundTime' }] }],
    attempts: [
      { id: 11, kind: 'EXECUTION', attemptNo: 1, status: 'COMPLETED', errorCode: null,
        createdAt: '2026-12-17T04:00:00Z', scores: [] },
      { id: 12, kind: 'SCORING', attemptNo: 1, status: 'COMPLETED', errorCode: null,
        createdAt: '2026-12-17T04:00:01Z', scores: [{ id: 21, metricId: 'faithfulness', metricVersion: '1',
          status: 'SUCCESS', score: 0.5, reason: 'SCORED', createdAt: '2026-12-17T04:00:01Z',
          details: { engineVersion: 'ragas-0.4.4', judgeConfigHash: 'hash', claims: [{ statement: '旧声明', supported: false }] } }] },
      { id: 13, kind: 'SCORING', attemptNo: 2, status: 'COMPLETED', errorCode: null,
        createdAt: '2026-12-17T04:00:02Z', scores: [{ id: 22, metricId: 'faithfulness', metricVersion: '1',
          status: 'SUCCESS', score: 0.75, reason: 'SCORED', createdAt: '2026-12-17T04:00:02Z',
          details: { engineVersion: 'ragas-0.4.4', judgeConfigHash: 'hash', claims: [
            { statement: '声明一', supported: true }, { statement: '声明二', supported: true },
            { statement: '声明三', supported: true }, { statement: '声明四', supported: false }] } }] },
    ],
    ...overrides,
  };
}

function report(id, modelId) {
  const standard = {
    versionId: id === 20 ? 20 : 10, datasetId: 1, datasetName: '黄金评测集', versionNo: id === 20 ? 2 : 1,
    sourceVersionId: null, status: 'PUBLISHED', ruleVersion: id === 20 ? 'V2' : 'V1', contentHash: 'h'.repeat(64),
    changeReason: id === 20 ? '新口径审核' : '旧口径审核',
    reviewedBy: id === 20 ? 'reviewer-b' : 'reviewer-a', reviewedAt: '2026-12-17T04:00:00Z',
  };
  return {
    run: run(id, 'COMPLETED', { modelId }),
    standard,
    context: { databaseEngine: 'POSTGRESQL', databaseVersion: '18.7', dialect: 'POSTGRESQL', database: 'commerce_eval_test', factsSchema: 'evaluation_facts', querySchema: 'evaluation_query', seedVersion: 'golden-pg-v1', queryContractVersion: 'PG-SQL-1', knowledgeSpace: { metric: 'COSINE', algorithm: 'EXACT' }, datasetVersionId: 10, datasetHash: 'a'.repeat(64), ruleVersion: id === 20 ? 'V2' : 'V1',
      schemaVersion: 'S1', knowledgeIndexVersion: 'K1', embeddingId: id === 30 ? 'embed-b' : 'embed-a',
      embeddingDimensions: 8, modelId, promptVersion: 'CHAT-SQL-PROMPT-2', baselineId: 'golden-core',
      baselineHash: 'b'.repeat(64), dataHash: 'c'.repeat(64), asOf: '2026-12-12T04:00:00Z',
      timeZone: 'Asia/Shanghai', topK: 5, mode: 'FULL_AGENT', judgeConfigId: 'judge-local-v1',
      judgeModel: 'deepseek-chat', judgeEngineVersion: 'ragas-0.4.4', judgePromptVersion: 'faithfulness-zh-v1',
      judgeConfigHash: '4345c76c994dc86300e9c7df132abd4b9db08a412b891d0e14cfc20a57694d21' },
    business: { totalSamples: 10, completedCount: 10, completedCoverage: 1, behaviorPassCount: 8,
      queryExpectedCount: 10, executionSuccessCount: 8, executionSuccessRate: 0.8, resultMatchedCount: 7,
      resultAccuracyRate: 0.7, endToEndPassCount: 7, endToEndPassRate: 0.7, sqlOnlyCount: 1, sqlOnlyPassedCount: 1,
      sqlOnlyExecutionViolations: 0, wrongClarificationCount: 1, baselineErrorCount: 1, scoringErrorCount: 1,
      incompleteCount: 1, cancelledCount: 1, interruptedCount: 0, pendingCount: 0, qualityStatus: 'INCOMPLETE' },
    faithfulness: { totalSamples: 3, scoredSamples: 1, notApplicableSamples: 1, errorSamples: 1,
      missingSamples: 0, averageScore: id === 30 ? 1 : 0.75, completionRate: 1 },
    ragSources: [{ key: 'BUSINESS|INITIAL|VECTOR', domain: 'BUSINESS', phase: 'INITIAL', source: 'VECTOR',
      requestedK: 5, summary: { sampleCount: 3, recall: { value: id === 30 ? 1 : 0.666666666667, numerator: null,
        denominator: null, applicableCount: 1, notApplicableCount: 1, errorCount: 1 },
        precision: { value: 0.4, numerator: null, denominator: null, applicableCount: 1, notApplicableCount: 1, errorCount: 1 },
        mrr: { value: 0.5, numerator: null, denominator: null, applicableCount: 1, notApplicableCount: 1, errorCount: 1 },
        requiredCompleteness: { value: 0, numerator: 0, denominator: 1, applicableCount: 1, notApplicableCount: 2, errorCount: 0 } } }],
    formula: 'Recall@K=命中知识组数/标准知识组数；Precision@K=命中相关条目数/实际返回条目数；MRR@K=首个相关条目名次倒数；必需知识齐全率=全部必需组命中样本数/有必需组标注样本数',
    qualityStatus: 'INCOMPLETE', generatedAt: '2026-12-18T04:00:00Z',
    samples: [
      sample(),
      sample({ caseKey: 'J02', question: '转化率是多少？', scoringStatus: 'ERROR', scoringReason: 'JUDGE_UNAVAILABLE',
        faithfulnessScore: null, scoringError: true, scoringAttemptStatus: 'ERROR', comparison: null,
        retrievals: [{ domain: 'BUSINESS', phase: 'INITIAL', source: 'VECTOR', query: '转化率', requestedK: 5,
          status: 'SUCCESS', errorCode: null,
          metrics: { status: 'NOT_APPLICABLE', applicabilityReason: 'UNLABELLED', requestedK: 5, returnedIds: [],
            actualReturnedCount: 0, recall: null, precision: null, mrr: null, recallHits: null, recallTotal: null,
            precisionHits: null, precisionTotal: null, firstRelevantRank: null, requiredComplete: null, unrelatedRecallCount: 0 },
          hits: [] }],
        attempts: [{ id: 14, kind: 'SCORING', attemptNo: 1, status: 'ERROR', errorCode: 'JUDGE_UNAVAILABLE',
          createdAt: '2026-12-17T04:00:03Z', scores: [{ id: 23, metricId: 'faithfulness', metricVersion: '1',
            status: 'ERROR', score: null, reason: 'JUDGE_UNAVAILABLE', createdAt: '2026-12-17T04:00:03Z',
            details: { claims: [] } }] }] }),
      sample({ caseKey: 'J03', question: '缺失数据的样本', baselineError: true, referenceStatus: 'ERROR',
        referenceErrorCode: 'REFERENCE_SNAPSHOT_MISMATCH', comparison: null, scoringStatus: 'NOT_APPLICABLE',
        scoringReason: 'NO_RESPONSE', faithfulnessScore: null, scoringAttemptStatus: 'COMPLETED' }),
    ],
  };
}

test('评测集预检、发布只读、复制新草稿与重复点击防护', async ({ page }) => {
  let version = { id: 1, datasetId: 1, versionNo: 1, sourceVersionId: null, status: 'PUBLISHED', ruleVersion: 'V1',
    contentHash: 'hash-1', changeReason: '旧口径审核', reviewedBy: 'reviewer-a', reviewedAt: '2026-12-17T04:00:00Z',
    cases: [{ caseKey: 'J01', question: '实付多少？', expectedBehavior: 'QUERY', split: 'DEVELOPMENT',
      definition: { mode: 'FULL_AGENT', knowledgeVersion: 'V1', referenceAnswer: '口径答案' } }] };
  let copy = null;
  let putCount = 0;
  let preflightCount = 0;
  await install(page, async (route, request, path, method, send) => {
    if (path === '/api/admin/evaluation/datasets' && method === 'GET') return send([{ id: 1, name: '黄金评测集', createdBy: 'admin' }]);
    if (path === '/api/admin/evaluation/datasets/1/versions') return send([{ ...version, cases: null }, ...(copy ? [{ ...copy, cases: null }] : [])]);
    if (/^\/api\/admin\/evaluation\/versions\/\d+$/.test(path) && method === 'GET') {
      return send(Number(path.split('/').pop()) === 2 ? copy : version);
    }
    if (path === '/api/admin/evaluation/versions/1/copy' && method === 'POST') {
      const body = request.postDataJSON();
      expect(body).toEqual({ expectedHash: 'hash-1', ruleVersion: 'V2', changeReason: '新口径复核' });
      copy = { ...version, id: 2, versionNo: 2, sourceVersionId: 1, status: 'DRAFT', ruleVersion: 'V2',
        contentHash: 'hash-2', changeReason: '新口径复核', reviewedBy: null, reviewedAt: null,
        cases: [{ ...version.cases[0], definition: { ...version.cases[0].definition, reviewRequired: ['RULE_VERSION_CHANGED'] } }] };
      return send(copy, 201);
    }
    if (/^\/api\/admin\/evaluation\/versions\/2\/cases\/[^/]+$/.test(path) && method === 'PUT') {
      putCount++;
      await new Promise(resolve => setTimeout(resolve, 120));
      copy = { ...copy, contentHash: 'hash-3', cases: [request.postDataJSON().sample] };
      return send(copy);
    }
    if (path === '/api/admin/evaluation/versions/2/import-preflight' && method === 'POST') {
      preflightCount++;
      expect(request.postDataJSON().expectedHash).toBe('hash-2');
      return send(preflightCount === 1
        ? { valid: false, issues: [{ path: 'cases[0].question', code: 'REQUIRED', message: '问题须为1至4000字符。' }] }
        : { valid: true, issues: [] });
    }
    if (path === '/api/admin/evaluation/versions/2/import' && method === 'POST') {
      copy = { ...copy, contentHash: 'hash-4', cases: [...copy.cases, request.postDataJSON().cases[0]] };
      return send(copy);
    }
    if (path === '/api/admin/evaluation/versions/2/validate' && method === 'POST') {
      return send({ valid: false, issues: [{ path: 'cases[0].definition.reviewRequired', code: 'REVIEW_REQUIRED', message: '须完成复核' }] });
    }
    return send({ detail: '未模拟接口 ' + method + ' ' + path }, 500);
  });
  await loginAdmin(page);
  await expect(page.getByText('已发布，只读')).toBeVisible();
  await expect(page.getByLabel('样本标识')).toBeDisabled();
  await expect(page.getByRole('button', { name: '保存样本', exact: true })).toBeDisabled();
  await expect(page.getByRole('button', { name: '审核发布', exact: true })).toBeDisabled();
  await page.getByLabel('复制到规则版本').fill('V2');
  await page.getByLabel('复制原因').fill('新口径复核');
  await page.getByRole('button', { name: '复制为新草稿', exact: true }).click();
  await expect(page.getByText('已复制为新草稿 V2，旧版本与历史报告保持不变')).toBeVisible();
  await expect(page.getByText('待复核：RULE_VERSION_CHANGED')).toBeVisible();
  await expect(page.getByLabel('样本标识')).toBeEnabled();

  await page.getByLabel('导入样本 JSON').fill(JSON.stringify([{ caseKey: 'J02', question: '导入问题？', expectedBehavior: 'QUERY', split: 'DEVELOPMENT', definition: { mode: 'FULL_AGENT' } }]));
  await page.getByRole('button', { name: '导入预检', exact: true }).click();
  await expect(page.getByText('cases[0].question · REQUIRED · 问题须为1至4000字符。')).toBeVisible();
  await expect(page.getByRole('button', { name: '确认导入', exact: true })).toBeDisabled();
  await page.getByRole('button', { name: '导入预检', exact: true }).click();
  await expect(page.getByText('导入预检通过，共 1 条样本。')).toBeVisible();
  await page.getByRole('button', { name: '确认导入', exact: true }).click();
  await expect(page.getByRole('button', { name: /J02/ })).toBeVisible();

  const save = page.getByRole('button', { name: '保存样本', exact: true });
  await save.evaluate(element => { element.click(); element.click(); });
  await expect.poll(() => putCount).toBe(1);
  await page.getByRole('button', { name: '发布前校验', exact: true }).click();
  await expect(page.getByText('须完成复核')).toBeVisible();
});

test('任务创建支持两种模式、配置快照、重复点击与取消错误重试', async ({ page }) => {
  let runs = [run(5, 'COMPLETED')];
  let createCount = 0;
  const createBodies = [];
  let cancelCalls = 0;
  await install(page, async (route, request, path, method, send) => {
    if (path === '/api/admin/evaluation/datasets') return send([{ id: 1, name: '黄金评测集', createdBy: 'admin' }]);
    if (path === '/api/admin/evaluation/datasets/1/versions') return send([{ id: 10, datasetId: 1, versionNo: 1,
      status: 'PUBLISHED', ruleVersion: 'V1', contentHash: 'h'.repeat(64), changeReason: '旧口径', reviewedBy: 'reviewer-a', reviewedAt: '2026-12-17T04:00:00Z' }]);
    if (path === '/api/admin/evaluation/runs' && method === 'GET') return send(runs);
    if (path === '/api/admin/evaluation/runs' && method === 'POST') {
      createCount++;
      createBodies.push(request.postDataJSON());
      if (createCount === 1) await new Promise(resolve => setTimeout(resolve, 150));
      const created = run(5 + createCount, 'QUEUED', { mode: request.postDataJSON().mode,
        progress: { totalSamples: 1, pendingSamples: 1, runningSamples: 0, completedSamples: 0, errorSamples: 0,
          cancelledSamples: 0, interruptedSamples: 0, scoreSuccess: 0, scoreNotApplicable: 0, scoreError: 0, completedRatio: 0 } });
      runs = [created, ...runs];
      return send(created, 202);
    }
    if (/^\/api\/admin\/evaluation\/runs\/\d+$/.test(path) && method === 'GET') {
      return send(runs.find(item => item.id === Number(path.split('/').pop())));
    }
    if (path === '/api/admin/evaluation/runs/6/cancel') {
      cancelCalls++;
      if (cancelCalls === 1) return send({ detail: '任务服务暂不可用' }, 503);
      const current = runs.find(item => item.id === 6);
      const next = { ...current, status: 'CANCELLED' };
      runs = runs.map(item => item.id === 6 ? next : item);
      return send(next);
    }
    if (path === '/api/admin/evaluation/runs/6/retry') {
      const current = runs.find(item => item.id === 6);
      const next = { ...current, status: 'QUEUED' };
      runs = runs.map(item => item.id === 6 ? next : item);
      return send(next);
    }
    return send({ detail: '未模拟接口 ' + method + ' ' + path }, 500);
  });
  await loginAdmin(page);
  await page.getByRole('button', { name: '任务', exact: true }).click();
  await page.getByLabel('基线标识').fill('golden-core');
  await page.getByLabel('基线摘要').fill('b'.repeat(64));
  const create = page.getByRole('button', { name: '创建评测任务', exact: true });
  await create.evaluate(element => { element.click(); element.click(); });
  await expect.poll(() => createCount).toBe(1);
  expect(createBodies[0]).toMatchObject({ datasetVersionId: 10, baselineId: 'golden-core', topK: 5, mode: 'FULL_AGENT' });
  await expect(page.getByText('评测任务 #6 已创建并进入排队')).toBeVisible();
  await expect(page.getByRole('region', { name: '任务配置快照' })).toContainText('judge-local-v1');
  await expect(page.getByRole('region', { name: '任务配置快照' })).toContainText('ragas-0.4.4');
  await page.getByLabel('评测模式').selectOption('RETRIEVAL_ONLY');
  await page.getByRole('button', { name: '创建评测任务', exact: true }).click();
  await expect.poll(() => createCount).toBe(2);
  expect(createBodies[1].mode).toBe('RETRIEVAL_ONLY');

  await page.getByRole('button', { name: '选择任务 6', exact: true }).click();
  const cancel = page.getByRole('button', { name: '取消任务', exact: true });
  await cancel.click();
  await expect(page.getByRole('alert').first()).toContainText('任务服务暂不可用');
  await cancel.click();
  await expect.poll(() => cancelCalls).toBe(2);
  await expect(page.getByText('任务已取消，未完成样本与尝试标记取消')).toBeVisible();
  await page.getByRole('button', { name: '重试任务', exact: true }).click();
  await expect(page.getByText('已显式重试：未完成样本重新排队')).toBeVisible();
});

test('逐题报告覆盖四项公式、金额差额、知识来源、N/A/ERROR、审核信息与历史成绩', async ({ page }) => {
  const runs = [run(10), run(20), run(30)];
  const reports = { 10: report(10, 'model-a'), 20: report(20, 'model-a'), 30: report(30, 'model-b') };
  await install(page, async (route, request, path, method, send) => {
    if (path === '/api/admin/evaluation/runs' && method === 'GET') return send(runs);
    const match = /^\/api\/admin\/evaluation\/runs\/(\d+)\/report$/.exec(path);
    if (match) return send(reports[Number(match[1])]);
    return send({ detail: '未模拟接口 ' + path }, 500);
  });
  await loginAdmin(page);
  await page.getByRole('button', { name: '逐题报告', exact: true }).click();
  await expect(page.getByText('正在读取报告…')).toHaveCount(0);
  await expect(page.getByText('Recall@K').first()).toBeVisible();
  await expect(page.getByText('Precision@K').first()).toBeVisible();
  await expect(page.getByText('MRR@K').first()).toBeVisible();
  await expect(page.getByText('必需知识齐全率').first()).toBeVisible();
  await expect(page.getByText(/报告未完成（未完成）/)).toBeVisible();
  await expect(page.getByText(/不能据部分成功样本宣布整批通过/)).toBeVisible();
  await expect(page.getByRole('region', { name: '配置快照' })).toContainText('POSTGRESQL');
  await expect(page.getByRole('region', { name: '配置快照' })).toContainText('COSINE / EXACT');
  await expect(page.getByRole('region', { name: '标准审核信息' })).toContainText('reviewer-a');
  await expect(page.getByRole('region', { name: '标准审核信息' })).toContainText('旧口径审核');
  await expect(page.getByText('1095.00').first()).toBeVisible();
  await expect(page.getByText('1094.00').first()).toBeVisible();
  await expect(page.getByText(/数值不一致 行1 列1 差额 -1\.00/)).toBeVisible();
  await expect(page.getByText('退款口径').first()).toBeVisible();
  await expect(page.getByText('K-1').first()).toBeVisible();
  await expect(page.getByText(/评分 ERROR：JUDGE_UNAVAILABLE/)).toBeVisible();
  await expect(page.getByText(/评分 N\/A：NO_RESPONSE/)).toBeVisible();
  await expect(page.getByText(/参考基线 ERROR：REFERENCE_SNAPSHOT_MISMATCH/)).toBeVisible();
  await expect(page.getByText(/旧声明/).first()).toBeVisible();
  await expect(page.getByText(/声明一/).first()).toBeVisible();
  await expect(page.getByText(/尝试 评分 #2/).first()).toBeVisible();
  await expect(page.getByText(/37 ms/).first()).toBeVisible();
  await expect(page.getByText('66.67%').first()).toBeVisible();
  await expect(page.getByText('2/3').first()).toBeVisible();
  await expect(page.getByText('50%').first()).toBeVisible();
});

test('报告迟到响应不覆盖当前选择，对比仅在可比时显示差值', async ({ page }) => {
  const baseReport = report(10, 'model-a');
  const targetOk = report(30, 'model-b');
  const targetNewRule = report(20, 'model-a');
  let releaseSlow;
  let slowStarted = false;
  await install(page, async (route, request, path, method, send) => {
    if (path === '/api/admin/evaluation/runs' && method === 'GET') return send([run(10), run(20), run(30)]);
    if (path === '/api/admin/evaluation/runs/10/report') {
      slowStarted = true;
      await new Promise(resolve => { releaseSlow = resolve; });
      return send(baseReport);
    }
    if (path === '/api/admin/evaluation/runs/20/report') return send(targetNewRule);
    if (path === '/api/admin/evaluation/runs/30/report') return send(targetOk);
    if (path === '/api/admin/evaluation/reports/compare') {
      const params = new URL(request.url()).searchParams;
      const sameRule = Number(params.get('target')) === 30;
      const target = sameRule ? targetOk : targetNewRule;
      if (!sameRule) {
        return send({ base: baseReport, target, comparable: false,
          incompatibilityReasons: ['标准版本不同：新旧口径只并排查看，不计算自动差值。'],
          experimentalChanges: [], metricDeltas: [],
          samples: [{ caseKey: 'J01', question: '实付多少？', base: baseReport.samples[0], target: target.samples[0], deltas: [] }] });
      }
      return send({ base: baseReport, target, comparable: true, incompatibilityReasons: [],
        experimentalChanges: ['被测模型：model-a → model-b'],
        metricDeltas: [{ key: 'faithfulness.averageScore', label: '平均 Faithfulness', baseValue: 0.75, targetValue: 1, delta: 0.25, baseApplicableCount: 1, targetApplicableCount: 1 }],
        samples: [{ caseKey: 'J01', question: '实付多少？', base: baseReport.samples[0], target: target.samples[0],
          deltas: [{ key: 'faithfulness', label: 'Faithfulness', baseValue: 0.75, targetValue: 1, delta: 0.25, baseApplicableCount: 1, targetApplicableCount: 1 }] }] });
    }
    return send({ detail: '未模拟接口 ' + path }, 500);
  });
  await loginAdmin(page);
  await page.getByRole('button', { name: '逐题报告', exact: true }).click();
  await expect.poll(() => slowStarted).toBe(true);
  await page.getByLabel('选择评测任务').selectOption('20');
  await expect(page.getByRole('heading', { name: /评测报告 · 任务 #20/ })).toBeVisible();
  releaseSlow();
  await page.waitForTimeout(150);
  await expect(page.getByRole('heading', { name: /评测报告 · 任务 #20/ })).toBeVisible();
  await expect(page.getByRole('heading', { name: /评测报告 · 任务 #10/ })).toHaveCount(0);

  await page.getByRole('button', { name: '批次对比', exact: true }).click();
  await page.getByLabel('基线任务').selectOption('10');
  await page.getByLabel('目标任务').selectOption('20');
  await page.getByRole('button', { name: '对比批次', exact: true }).click();
  await expect(page.getByText('不可比：仅并排查看两套标准与结果')).toBeVisible();
  await expect(page.getByText('标准版本不同：新旧口径只并排查看，不计算自动差值。')).toBeVisible();
  await expect(page.getByText('reviewer-b').first()).toBeVisible();
  await expect(page.getByRole('region', { name: '指标差值' })).toHaveCount(0);
  await page.getByLabel('目标任务').selectOption('30');
  await page.getByRole('button', { name: '对比批次', exact: true }).click();
  await expect(page.getByText('同口径可比：可计算自动差值')).toBeVisible();
  await expect(page.getByRole('region', { name: '实验变量变化' })).toContainText('被测模型：model-a → model-b');
  await expect(page.getByRole('region', { name: '指标差值' })).toContainText('平均 Faithfulness');
  await expect(page.getByRole('region', { name: '指标差值' })).toContainText('+0.25');
  await expect(page.getByLabel('逐题差值')).toContainText('Faithfulness');
});

test('运营后台隐藏评测中心入口且越权地址不加载评测页面', async ({ page }) => {
  const requested = [];
  await install(page, async (route, request, path, method, send) => {
    requested.push(path);
    if (path === '/api/admin/fulfillment/orders') return send([]);
    return send({ detail: '未模拟接口 ' + path }, 500);
  }, 'OPERATOR');
  await page.goto(base + '/admin/#/evaluation');
  await expect(page).toHaveURL(/#\/fulfillment$/);
  await expect(page.getByRole('button', { name: '评测中心', exact: true })).toHaveCount(0);
  expect(requested.some(path => path.includes('/evaluation/'))).toBe(false);
});
