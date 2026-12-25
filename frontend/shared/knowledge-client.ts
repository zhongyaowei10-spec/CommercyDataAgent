import { getTrade, postTrade, type TradeClient } from './trade-client';

export type KnowledgeType = 'METRIC_DEFINITION' | 'BUSINESS_ALIAS' | 'QUESTION_EXAMPLE' | 'FIELD_DEFINITION';
export type Entry = { entryId?: string; knowledgeType: KnowledgeType; title: string; body: string;
  targetId: string; expectedIntent: string | null; enabled: boolean; score?: number; distance?: number; spaceId?: string };
export type Rule = { metricId: string; label: string; eventType: string | null; timeField: string | null;
  valueField: string | null; aggregation: string | null; operation: string | null; leftMetric: string | null;
  rightMetric: string | null; dataset: string; dimensions: string[]; skuFilter?: number | null; categoryFilter?: number | null };
export type Draft = { id: number; revision: number; sourceVersion: string; createdAt: string; entries: Entry[]; rules: Rule[] };
export type Build = { version: string; draftId: number; draftRevision: number; requestedBy: string; status: string;
  modelId: string; dimensions: number; spaceId?: string; contentDigest?: string; indexedCount: number; attempts: number; error: string | null; createdAt: string;
  activatedAt: string | null; activatedBy: string | null; activationError: string | null; active: boolean };
export type Activation = { version: string; activeVersion: string; active: boolean; representativeQuestions: number;
  visibleHits: number; reconciliation: Record<string, string> };
export type Preview = { revision: number; current: { ruleVersion: string; metrics: Record<string, number | null> };
  candidate: { ruleVersion: string; metrics: Record<string, number | null> } };
const root = '/api/admin/knowledge';

export function createKnowledgeClient(client: TradeClient) {
  const { getTrade, postTrade } = client;
  return {
    listDrafts: () => getTrade<Draft[]>(root + '/drafts'),
    createDraft: () => postTrade<Draft>(root + '/drafts', {}),
    readDraft: (id: number) => getTrade<Draft>(root + '/drafts/' + id),
    saveEntry: (draft: Draft, entry: Entry) => postTrade<Draft>(root + '/drafts/' + draft.id + '/entries', { ...entry, revision: draft.revision }),
    saveRule: (draft: Draft, rule: Rule) => postTrade<Draft>(root + '/drafts/' + draft.id + '/rules', { rule, revision: draft.revision }),
    validate: (id: number) => postTrade(root + '/drafts/' + id + '/validate', {}),
    preview: (id: number, startDate: string, endDate: string) => postTrade<Preview>(root + '/drafts/' + id + '/preview', { startDate, endDate }),
    builds: () => getTrade<Build[]>(root + '/builds'),
    build: (draft: Draft) => postTrade<Build>(root + '/drafts/' + draft.id + '/builds', { revision: draft.revision }),
    retry: (version: string) => postTrade<Build>(root + '/builds/' + version + '/retry', {}),
    activate: (version: string) => postTrade<Activation>(root + '/builds/' + version + '/activate', {}),
    search: (version: string, query: string, knowledgeType: string) => postTrade<Entry[]>(root + '/builds/' + version + '/search', { query, knowledgeType }),
  };
}

export const knowledge = createKnowledgeClient({ getTrade, postTrade });
