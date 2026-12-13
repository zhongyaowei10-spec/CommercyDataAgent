import { getTrade, postTrade, type TradeClient } from './trade-client';
import type { AnalyticsFilters, Dashboard } from './analytics-client';

export type AgentConditions = {
  filters?: { field: string; operator: 'EQ' | 'IN' | 'GE' | 'LT'; type: string; values: { type: string; value: string | null }[] }[];
  metric?: string | null; rangeStart?: string | null; rangeEnd?: string | null;
  skuId?: number | null; categoryId?: number | null; compare?: boolean; groupBy?: string | null;
};
export type Evidence = { entryId: string; knowledgeType: string; title: string; body: string;
  targetId: string; version: string; source: string };
export type OutputOptions = { returnSql: boolean; returnQueryResult: boolean };
export type OutputPreference = OutputOptions & { source: 'UI' | 'TEXT' | 'DEFAULT' | 'PENDING' };
export type AgentTurn = {
  comparisonSql?: string | null; comparisonParameters?: unknown[] | null; comparisonResult?: AgentTurn['sqlResult'];
  protocolVersion?: number | null; intent?: 'CHAT' | 'BUSINESS' | 'SQL_GENERATION' | null; action?: string | null;
  outputPreference?: OutputPreference | null; executionStatus?: 'NOT_EXECUTED' | 'EXECUTED' | 'FAILED'; sqlParameters?: unknown[] | null;
  schemaVersion?: string | null; sqlAsOf?: string | null; sql?: string | null; calculation?: string | null;
  sqlResult?: { columns: { name: string; type: string; unit: string | null }[]; rows: unknown[][]; truncated: boolean; executedAt: string; durationMs: number } | null;
  id: number; runId: string; retryOf: number | null; question: string; releaseVersion: string | null;
  status: 'CHAT' | 'SQL_GENERATED' | 'QUERY' | 'EXPLAIN' | 'CLARIFY' | 'MISSING_DATA' | 'RETRYABLE_FAILURE';
  message: string; durationMs: number; createdAt: string; conditions: AgentConditions | null;
  evidence: Evidence[]; pendingFields: string[]; path: string[]; dashboard: Dashboard | null;
};
export type Conversation = { mode?: 'METRIC' | 'SQL'; id: number; createdAt: string; confirmed: AgentConditions; turns: AgentTurn[] };
const base = '/api/admin/agent/conversations';
export function createAgentClient(client: TradeClient) {
  return {
    listConversations: () => client.getTrade<Conversation[]>(base),
    readConversation: (id: number) => client.getTrade<Conversation>(base + '/' + id),
    startConversation: (initialConditions?: AgentConditions, mode: 'METRIC' | 'SQL' = 'METRIC') => client.postTrade<Conversation>(base, { initialConditions, mode }),
    sqlStatus: () => client.getTrade<{ enabled: boolean; ready: boolean; asOf?: string }>('/api/admin/agent/sql/status'),
    prepareSqlIndex: () => client.postTrade<{ status: string }>('/api/admin/agent/sql/prepare-index'),
    askAgent: (id: number, question: string, options?: OutputOptions) => client.postTrade<AgentTurn>(base + '/' + id + '/turns', { question, ...options }),
    retryAgent: (id: number, turnId: number) => client.postTrade<AgentTurn>(base + '/' + id + '/turns/' + turnId + '/retry'),
    trialAgent: (version: string, question: string) => client.postTrade<AgentTurn>('/api/admin/knowledge/builds/' + encodeURIComponent(version) + '/trial', { question }),
    prepareActiveIndex: () => client.postTrade<{ version: string; modelId: string; dimensions: number; status: string }>('/api/admin/knowledge/active-index'),
  };
}
const defaultClient = createAgentClient({ getTrade, postTrade });
export const { listConversations, readConversation, startConversation, askAgent, retryAgent, trialAgent, prepareActiveIndex } = defaultClient;

export function dashboardConditions(filters: AnalyticsFilters): AgentConditions {
  return { metric: 'paidAmount', rangeStart: filters.rangeStart, rangeEnd: filters.rangeEnd,
    skuId: filters.skuId ? Number(filters.skuId) : null,
    categoryId: filters.categoryId ? Number(filters.categoryId) : null, compare: filters.compare ?? false };
}
export function detailConditions(conditions: AgentConditions, version: string): AnalyticsFilters {
  return { rangeStart: conditions.rangeStart ?? undefined, rangeEnd: conditions.rangeEnd ?? undefined,
    skuId: conditions.skuId?.toString(), categoryId: conditions.categoryId?.toString(), ruleVersion: version };
}
