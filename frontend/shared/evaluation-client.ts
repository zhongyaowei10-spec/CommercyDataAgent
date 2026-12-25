import { TradeClient } from './trade-client';

export type EvaluationDataset = { id: number; name: string; createdBy: string };
export type EvaluationValidationIssue = { path: string; code: string; message: string };
export type EvaluationValidation = { valid: boolean; issues: EvaluationValidationIssue[] };
export type EvaluationCase = { caseKey: string; question: string; expectedBehavior: string; split: string; definition: Record<string, unknown> };
export type EvaluationVersion = {
  id: number; datasetId: number; versionNo: number; sourceVersionId: number | null; status: string;
  ruleVersion: string; contentHash: string; changeReason: string; reviewedBy: string | null; reviewedAt: string | null;
  cases: EvaluationCase[] | null;
};
export type EvaluationDatasetInput = { name: string; ruleVersion: string; changeReason: string };
export type EvaluationVersionAction = { expectedHash: string; ruleVersion?: string; changeReason?: string };
export type EvaluationProgress = {
  totalSamples: number; pendingSamples: number; runningSamples: number; completedSamples: number;
  errorSamples: number; cancelledSamples: number; interruptedSamples: number; scoreSuccess: number;
  scoreNotApplicable: number; scoreError: number; completedRatio: number | null;
};
export type EvaluationRun = {
  id: number; datasetVersionId: number; mode: 'RETRIEVAL_ONLY' | 'FULL_AGENT'; status: string;
  qualityStatus: string; baselineId: string; baselineHash: string; asOf: string; requestedBy: string;
  createdAt: string; ruleVersion: string | null; knowledgeIndexVersion: string | null; modelId: string | null;
  topK: number | null; judgeConfigId: string | null; judgeConfigHash: string | null;
  judgeEngineVersion: string | null; judgePromptVersion: string | null; judgeModel: string | null;
  progress: EvaluationProgress;
};
export type EvaluationRunInput = { datasetVersionId: number; baselineId: string; baselineHash: string; asOf: string; topK: number; mode: 'RETRIEVAL_ONLY' | 'FULL_AGENT' };
export type EvaluationRunContext = Record<string, unknown>;
export type EvaluationStandard = {
  versionId: number; datasetId: number; datasetName: string | null; versionNo: number;
  sourceVersionId: number | null; status: string; ruleVersion: string; contentHash: string;
  changeReason: string; reviewedBy: string | null; reviewedAt: string | null;
};
export type EvaluationMetricStats = { value: number | null; numerator: number | null; denominator: number | null;
  applicableCount: number; notApplicableCount: number; errorCount: number };
export type EvaluationRagSummary = { sampleCount: number; recall: EvaluationMetricStats; precision: EvaluationMetricStats;
  mrr: EvaluationMetricStats; requiredCompleteness: EvaluationMetricStats };
export type EvaluationRagSampleResult = {
  status: string; applicabilityReason: string; requestedK: number; returnedIds: string[]; actualReturnedCount: number;
  recall: number | null; precision: number | null; mrr: number | null;
  recallHits: number | null; recallTotal: number | null; precisionHits: number | null; precisionTotal: number | null;
  firstRelevantRank: number | null; requiredComplete: boolean | null; unrelatedRecallCount: number;
};
export type EvaluationRagSource = { key: string; domain: string; phase: string; source: string; requestedK: number | null; summary: EvaluationRagSummary };
export type EvaluationBusinessSummary = {
  totalSamples: number; completedCount: number; completedCoverage: number | null; behaviorPassCount: number;
  queryExpectedCount: number; executionSuccessCount: number; executionSuccessRate: number | null;
  resultMatchedCount: number; resultAccuracyRate: number | null; endToEndPassCount: number; endToEndPassRate: number | null;
  sqlOnlyCount: number; sqlOnlyPassedCount: number; sqlOnlyExecutionViolations: number; wrongClarificationCount: number;
  baselineErrorCount: number; scoringErrorCount: number; incompleteCount: number; cancelledCount: number;
  interruptedCount: number; pendingCount: number; qualityStatus: string;
};
export type EvaluationFaithfulnessSummary = {
  totalSamples: number; scoredSamples: number; notApplicableSamples: number; errorSamples: number;
  missingSamples: number; averageScore: number | null; completionRate: number | null;
};
export type EvaluationReferenceColumn = { name: string; type: string; unit: string | null };
export type EvaluationReferenceContract = {
  sql: string; parameters: unknown[]; columns: EvaluationReferenceColumn[]; rows: unknown[][];
  ordered: boolean; scale: number; roundingMode: string;
};
export type EvaluationResultDifference = {
  kind: string; row: number | null; column: number | null; expected: string | null; actual: string | null;
  difference: number | null; detail: string | null;
};
export type EvaluationComparisonResult = {
  columnsMatch: boolean; rowsMatch: boolean; orderMatch: boolean; truncated: boolean; resultMatch: boolean;
  conditionsMatch: boolean | null; endToEndPass: boolean; failureCodes: string[];
  differences: EvaluationResultDifference[]; expectedRowCount: number; actualRowCount: number;
};
export type EvaluationSqlColumn = { name: string; type: string; unit: string | null };
export type EvaluationSqlResult = { columns: EvaluationSqlColumn[]; rows: unknown[][]; truncated: boolean; executedAt: string; durationMs: number };
export type EvaluationAudit = {
  baselineId: string | null; agentRunId: string | null; conversationId: number | null; turnId: number | null;
  normalizedSql: string | null; parameters: unknown[]; validationStatus: string | null; errorCode: string | null;
  executedAt: string | null; durationMs: number | null; rowCount: number | null; truncated: boolean | null;
  modelId: string | null; promptVersion: string | null;
};
export type EvaluationRetrievedHit = { rank: number; entryId: string; version: string | null; score: number | null; distance?: number | null; spaceId?: string | null;
  reason: string; knowledgeType: string | null; title: string | null; targetId: string | null };
export type EvaluationSampleRetrieval = { domain: string; phase: string; source: string; query: string | null;
  requestedK: number; status: string; errorCode: string | null; metrics: EvaluationRagSampleResult; hits: EvaluationRetrievedHit[] };
export type EvaluationScore = { id: number; metricId: string; metricVersion: string; status: string;
  score: number | null; reason: string; details: unknown; createdAt: string };
export type EvaluationAttempt = { id: number; kind: string; attemptNo: number; status: string;
  errorCode: string | null; createdAt: string; scores: EvaluationScore[] };
export type EvaluationSampleReport = {
  caseKey: string; question: string; expectedBehavior: string; split: string;
  relevantKnowledgeGroups: string[][] | null; requiredKnowledgeGroups: string[][] | null; referenceAnswer: string | null;
  sampleStatus: string; actualRoute: string; queryExecuted: boolean; executionSucceeded: boolean;
  executionAttemptId: number | null; executionAttemptNo: number | null; executionAttemptStatus: string | null;
  executionErrorCode: string | null; scoringAttemptStatus: string | null; scoringAttemptNo: number | null;
  scoringStatus: string | null; scoringReason: string | null; faithfulnessScore: number | null; scoringError: boolean;
  sql: string | null; sqlParameters: unknown[]; calculation: string | null; message: string | null;
  conditions: unknown; sqlResult: EvaluationSqlResult | null; durationMs: number | null; audit: EvaluationAudit | null;
  reference: EvaluationReferenceContract | null; referenceStatus: string; referenceErrorCode: string | null;
  baselineError: boolean | null; comparison: EvaluationComparisonResult | null;
  retrievals: EvaluationSampleRetrieval[]; attempts: EvaluationAttempt[];
};
export type EvaluationReport = {
  run: EvaluationRun; standard: EvaluationStandard; context: EvaluationRunContext;
  business: EvaluationBusinessSummary; faithfulness: EvaluationFaithfulnessSummary;
  ragSources: EvaluationRagSource[]; formula: string; qualityStatus: string; generatedAt: string;
  samples: EvaluationSampleReport[];
};
export type EvaluationMetricDelta = { key: string; label: string; baseValue: number | null;
  targetValue: number | null; delta: number | null; baseApplicableCount: number | null; targetApplicableCount: number | null };
export type EvaluationSampleComparison = { caseKey: string; question: string | null;
  base: EvaluationSampleReport | null; target: EvaluationSampleReport | null; deltas: EvaluationMetricDelta[] };
export type EvaluationReportComparison = {
  base: EvaluationReport; target: EvaluationReport; comparable: boolean; incompatibilityReasons: string[];
  experimentalChanges: string[]; metricDeltas: EvaluationMetricDelta[]; samples: EvaluationSampleComparison[];
};

const root = '/api/admin/evaluation';

export function createEvaluationClient(client: TradeClient) {
  const { getTrade, postTrade } = client;
  async function putTrade<T>(path: string, data: unknown): Promise<T> {
    if (!client.putTrade) throw new Error('当前连接不支持更新操作。');
    return client.putTrade<T>(path, data);
  }
  async function deleteTrade(path: string, ifMatch?: string): Promise<void> {
    if (!client.deleteTrade) throw new Error('当前连接不支持删除操作。');
    return client.deleteTrade(path, ifMatch);
  }
  return {
    listDatasets: (limit = 20, offset = 0) => getTrade<EvaluationDataset[]>(root + `/datasets?limit=${limit}&offset=${offset}`),
    createDataset: (input: EvaluationDatasetInput) => postTrade<EvaluationVersion>(root + '/datasets', input),
    listVersions: (datasetId: number) => getTrade<EvaluationVersion[]>(root + `/datasets/${datasetId}/versions`),
    readVersion: (versionId: number) => getTrade<EvaluationVersion>(root + `/versions/${versionId}`),
    saveCase: (versionId: number, sample: EvaluationCase, expectedHash: string) =>
      putTrade<EvaluationVersion>(root + `/versions/${versionId}/cases/${encodeURIComponent(sample.caseKey)}`, { expectedHash, sample }),
    deleteCase: (versionId: number, caseKey: string, expectedHash: string) =>
      deleteTrade(root + `/versions/${versionId}/cases/${encodeURIComponent(caseKey)}`, expectedHash),
    preflight: (versionId: number, expectedHash: string, cases: EvaluationCase[]) =>
      postTrade<EvaluationValidation>(root + `/versions/${versionId}/import-preflight`, { expectedHash, cases }),
    importCases: (versionId: number, expectedHash: string, cases: EvaluationCase[]) =>
      postTrade<EvaluationVersion>(root + `/versions/${versionId}/import`, { expectedHash, cases }),
    validateVersion: (versionId: number) => postTrade<EvaluationValidation>(root + `/versions/${versionId}/validate`, {}),
    publishVersion: (versionId: number, expectedHash: string) =>
      postTrade<EvaluationVersion>(root + `/versions/${versionId}/publish`, { expectedHash }),
    copyVersion: (versionId: number, action: EvaluationVersionAction) =>
      postTrade<EvaluationVersion>(root + `/versions/${versionId}/copy`, action),
    deleteDraft: (versionId: number, expectedHash: string) => deleteTrade(root + `/versions/${versionId}`, expectedHash),
    createRun: (input: EvaluationRunInput) => postTrade<EvaluationRun>(root + '/runs', input),
    listRuns: (limit = 20, offset = 0) => getTrade<EvaluationRun[]>(root + `/runs?limit=${limit}&offset=${offset}`),
    readRun: (runId: number) => getTrade<EvaluationRun>(root + `/runs/${runId}`),
    cancelRun: (runId: number) => postTrade<EvaluationRun>(root + `/runs/${runId}/cancel`, {}),
    retryRun: (runId: number) => postTrade<EvaluationRun>(root + `/runs/${runId}/retry`, {}),
    rescoreRun: (runId: number) => postTrade<EvaluationRun>(root + `/runs/${runId}/rescore`, {}),
    report: (runId: number) => getTrade<EvaluationReport>(root + `/runs/${runId}/report`),
    compare: (base: number, target: number) =>
      getTrade<EvaluationReportComparison>(root + `/reports/compare?base=${base}&target=${target}`),
  };
}
