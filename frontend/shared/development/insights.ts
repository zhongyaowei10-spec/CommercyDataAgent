import type { Dashboard, Details } from '../analytics-client';
import type { AgentTurn, Conversation } from '../agent-client';
import type { Entry, Rule, Draft, Build } from '../knowledge-client';
import { check, requireValue, now, nextId, money, page, type Sandbox } from './state';
import { json, type MockContext } from './http';

export function analyticsDetails(state: Sandbox, query: URLSearchParams): Details {
  const end = query.get('rangeEnd') ?? (query.get('endDate')
    ? new Date(Date.parse(query.get('endDate')! + 'T00:00:00+08:00') + 86400000).toISOString() : now());
  const localDay = new Date(Date.parse(end) + 8 * 3600000).toISOString().slice(0, 10);
  const midnight = Date.parse(localDay + 'T00:00:00+08:00');
  const daysSinceMonday = (new Date(midnight + 8 * 3600000).getUTCDay() + 6) % 7;
  const start = query.get('rangeStart') ?? (query.get('startDate') ? new Date(query.get('startDate')! + 'T00:00:00+08:00').toISOString()
    : new Date(midnight - (query.get('period') === 'THIS_WEEK' ? daysSinceMonday : 6) * 86400000).toISOString());
  check(Number.isFinite(Date.parse(start)) && Number.isFinite(Date.parse(end)) && start < end, '请选择有效统计区间。');
  const items: Details['items'] = [];
  for (const order of state.orders) {
    const refunded = query.get('metric') === 'refundAmount';
    const eventTime = refunded ? order.refunds.find(item => item.status === 'REFUNDED')?.refundedAt
      : order.paymentAttempts?.find(item => item.status === 'SUCCESS')?.requestedAt;
    if (!eventTime || eventTime < start || eventTime >= end) continue;
    for (const item of order.items) {
      const sku = state.catalog.skus.find(value => value.id === item.skuId);
      if (query.get('skuId') && item.skuId !== Number(query.get('skuId'))) continue;
      if (query.get('categoryId') && sku?.categoryId !== Number(query.get('categoryId'))) continue;
      items.push({ orderNumber: order.orderNumber, skuId: item.skuId, skuCode: item.skuCode, productName: item.productName,
        categoryName: item.categoryName, quantity: item.quantity, amount: item.lineAmount, occurredAt: eventTime });
    }
  }
  const paged = page(items, query);
  return { ruleVersion: state.builds.find(item => item.active)?.version ?? 'V1', range: { start, end },
    items: paged.items, limit: paged.limit, offset: paged.offset, hasMore: paged.offset + paged.limit < paged.total };
}

export function dashboard(state: Sandbox, query = new URLSearchParams()): Dashboard {
  const all = new URLSearchParams(query); all.set('limit', '200'); all.set('offset', '0'); all.set('metric', 'paidAmount');
  const paid = analyticsDetails(state, all); all.set('metric', 'refundAmount');
  const refunds = analyticsDetails(state, all);
  const sum = (items: Details['items']) => money(items.reduce((total, item) => total + item.amount, 0));
  const rank = (kind: 'categoryName' | 'productName') => {
    const amounts = new Map<string, number>();
    for (const item of paid.items) amounts.set(item[kind], money((amounts.get(item[kind]) ?? 0) + item.amount));
    return [...amounts].map(([label, value]) => ({ key: kind === 'categoryName'
      ? String(state.catalog.categories.find(item => item.name === label)?.id ?? '')
      : String(state.catalog.skus.find(item => item.name === label)?.id ?? ''), label, value })).sort((a, b) => b.value - a.value);
  };
  const trend = [];
  const days = Math.min(31, Math.ceil((Date.parse(paid.range.end) - Date.parse(paid.range.start)) / 86400000));
  for (let day = 0; day < days; day++) {
    const date = new Date(Date.parse(paid.range.start) + day * 86400000).toISOString().slice(0, 10);
    trend.push({ key: date, label: date.slice(5), value: sum(paid.items.filter(item => item.occurredAt.slice(0, 10) === date)) });
  }
  const metrics = { paidAmount: sum(paid.items), paidOrders: new Set(paid.items.map(item => item.orderNumber)).size,
    quantity: paid.items.reduce((total, item) => total + item.quantity, 0), refundAmount: sum(refunds.items) };
  const previousQuery = new URLSearchParams(query);
  previousQuery.delete('compare');
  previousQuery.set('rangeStart', new Date(Date.parse(paid.range.start) - 7 * 86400000).toISOString());
  previousQuery.set('rangeEnd', new Date(Date.parse(paid.range.end) - 7 * 86400000).toISOString());
  const previous = query.get('compare') === 'true' ? dashboard(state, previousQuery) : null;
  const difference = money(metrics.paidAmount - (previous?.metrics.paidAmount ?? 0));
  return { ruleVersion: paid.ruleVersion, range: paid.range, metrics, metricMessages: {}, queriedAt: now(), dataUpdatedAt: now(),
    pendingShipment: state.orders.filter(item => item.status === 'PENDING_SHIPMENT').length,
    pendingRefund: state.orders.filter(item => item.status === 'REFUND_REQUESTED').length,
    trend, categoryRanking: rank('categoryName'), productRanking: rank('productName'),
    comparison: previous ? { ruleVersion: paid.ruleVersion, range: previous.range, previousMetrics: previous.metrics,
      paidDifference: difference, paidChangePercent: previous.metrics.paidAmount ? difference / previous.metrics.paidAmount * 100 : null,
      percentageMessage: previous.metrics.paidAmount ? null : '模拟上期无数据，增长率不适用。' } : null };
}

export function agentTurn(state: Sandbox, question: string, body: Record<string, unknown>, conversation?: Conversation): AgentTurn {
  const result = dashboard(state);
  const chat = /^(你好|您好|hello|hi)[!！。\s]*$/i.test(question.trim());
  const sqlOnly = body.returnSql === true && body.returnQueryResult === false;
  return { id: nextId(state), runId: `mock-${state.sequence}`, retryOf: null, question, releaseVersion: result.ruleVersion,
    status: chat ? 'CHAT' : sqlOnly ? 'SQL_GENERATED' : 'QUERY', intent: chat ? 'CHAT' : 'BUSINESS', protocolVersion: 1,
    message: chat ? '你好！这是前端模拟助手，可以测试经营问数交互。'
      : `【前端模拟】当前模拟实付金额为 ¥${result.metrics.paidAmount?.toFixed(2)}；此结果未调用模型或数据库。`,
    durationMs: 12, createdAt: now(), conditions: { ...conversation?.confirmed, metric: 'paidAmount',
      rangeStart: result.range.start, rangeEnd: result.range.end }, evidence: [], pendingFields: [],
    path: ['frontend-mock'], dashboard: chat || sqlOnly ? null : result, schemaVersion: 'frontend-mock-v1', sqlAsOf: now(),
    sql: chat ? null : 'SELECT SUM(line_amount) AS paid_amount FROM mock_order_items;', sqlParameters: [],
    calculation: '模拟已支付订单商品金额合计', executionStatus: sqlOnly || chat ? 'NOT_EXECUTED' : 'EXECUTED',
    outputPreference: { returnSql: body.returnSql !== false, returnQueryResult: body.returnQueryResult !== false, source: 'UI' },
    sqlResult: chat || sqlOnly ? null : { columns: [{ name: 'paid_amount', type: 'DECIMAL', unit: '元' }],
      rows: [[result.metrics.paidAmount]], truncated: false, executedAt: now(), durationMs: 12 } };
}

export function insights({ state, url, method, body }: MockContext): Response | undefined {
  const path = url.pathname;
  if (path === '/api/health' && method === 'GET') return json({ frontendMock: 'UP', postgresql: 'DISABLED', pgvector: 'DISABLED', model: 'DISABLED' });
  if (method === 'GET' && path.startsWith('/api/admin/analytics/')) {
    if (path.endsWith('/dashboard')) return json(dashboard(state, url.searchParams));
    if (path.endsWith('/details')) return json(analyticsDetails(state, url.searchParams));
    if (path.endsWith('/options')) return json({ products: state.catalog.skus.map(item => ({ key: String(item.id), label: item.name + ' · ' + item.specification, value: item.id })),
      categories: state.catalog.categories.map(item => ({ key: String(item.id), label: item.name, value: item.id })) });
    if (path.endsWith('/fields')) return json([{ id: 'line_amount', label: '商品金额' }, { id: 'order_number', label: '订单号' }]);
  }
  if (path === '/api/admin/agent/sql/status' && method === 'GET') return json({ enabled: true, ready: true, asOf: now() });
  if (path === '/api/admin/agent/sql/prepare-index' && method === 'POST') return json({ status: 'INDEXED' });
  const conversationMatch = /^\/api\/admin\/agent\/conversations(?:\/(\d+))?(?:\/turns(?:\/(\d+)\/retry)?)?$/.exec(path);
  if (conversationMatch) {
    const id = Number(conversationMatch[1]);
    if (!id) {
      if (method === 'GET') return json(state.conversations);
      if (method === 'POST') {
        const conversation: Conversation = { id: nextId(state), createdAt: now(), confirmed: body.initialConditions ?? {},
          turns: [], mode: body.mode === 'SQL' ? 'SQL' : 'METRIC' };
        state.conversations.unshift(conversation); return json(conversation);
      }
    }
    const conversation = requireValue(state.conversations.find(item => item.id === id));
    if (method === 'GET') return json(conversation);
    if (method === 'POST' && path.includes('/turns')) {
      const prior = conversationMatch[2] ? requireValue(conversation.turns.find(item => item.id === Number(conversationMatch[2]))) : null;
      const question = prior?.question ?? String(body.question ?? '');
      check(question.trim(), '请输入问题。');
      const turn = agentTurn(state, question, body, conversation); turn.retryOf = prior?.id ?? null;
      conversation.turns.push(turn); conversation.confirmed = turn.conditions ?? {};
      return json(turn);
    }
  }
  const root = '/api/admin/knowledge';
  if (path === root + '/active-index' && method === 'POST') return json({ version: state.builds.find(item => item.active)?.version ?? 'V1', modelId: 'frontend-mock', dimensions: 3, status: 'INDEXED' });
  if (path === root + '/drafts') {
    if (method === 'GET') return json(state.drafts);
    if (method === 'POST') {
      const draft: Draft = { ...structuredClone(state.drafts[0]), id: nextId(state), revision: 1, createdAt: now() };
      state.drafts.unshift(draft); return json(draft);
    }
  }
  if (path === root + '/builds' && method === 'GET') return json(state.builds);
  const draftMatch = /^\/api\/admin\/knowledge\/drafts\/(\d+)(?:\/(entries|rules|validate|preview|builds))?$/.exec(path);
  if (draftMatch) {
    const draft = requireValue(state.drafts.find(item => item.id === Number(draftMatch[1])));
    const action = draftMatch[2];
    if (method === 'GET' && !action) return json(draft);
    if (method === 'POST') {
      if (['entries', 'rules', 'builds'].includes(action)) check(draft.revision === body.revision, '草稿版本已变化，请刷新。', 409);
      if (action === 'entries') {
        const entry = body as Entry;
        check(entry.title?.trim() && entry.body?.trim() && entry.targetId, '请填写标题、内容和目标。');
        const existing = draft.entries.find(item => item.entryId === entry.entryId);
        const saved: Entry = { entryId: existing?.entryId ?? `mock-entry-${nextId(state)}`, knowledgeType: entry.knowledgeType,
          title: entry.title, body: entry.body, targetId: entry.targetId, expectedIntent: entry.expectedIntent, enabled: entry.enabled };
        if (existing) Object.assign(existing, saved); else draft.entries.push(saved);
        draft.revision++; return json(draft);
      }
      if (action === 'rules') {
        const rule = body.rule as Rule;
        check(rule?.metricId && rule.label, '请填写指标标识和名称。');
        const existing = draft.rules.find(item => item.metricId === rule.metricId);
        if (existing) Object.assign(existing, rule); else draft.rules.push(rule);
        draft.revision++; return json(draft);
      }
      if (action === 'validate') return json({ valid: true, issues: [] });
      if (action === 'preview') {
        const metrics = dashboard(state, new URLSearchParams({ startDate: String(body.startDate ?? ''), endDate: String(body.endDate ?? '') })).metrics;
        return json({ revision: draft.revision, current: { ruleVersion: 'V1', metrics }, candidate: { ruleVersion: 'MOCK-CANDIDATE', metrics } });
      }
      if (action === 'builds') {
        const build: Build = { version: `MOCK-${nextId(state)}`, draftId: draft.id, draftRevision: draft.revision,
          requestedBy: 'Admin', status: 'INDEXED', modelId: 'frontend-mock', dimensions: 3, indexedCount: draft.entries.length,
          attempts: 1, error: null, createdAt: now(), activatedAt: null, activatedBy: null, activationError: null, active: false };
        state.builds.unshift(build); return json(build);
      }
    }
  }
  const buildMatch = /^\/api\/admin\/knowledge\/builds\/([^/]+)\/(retry|activate|search|trial)$/.exec(path);
  if (buildMatch && method === 'POST') {
    const build = requireValue(state.builds.find(item => item.version === decodeURIComponent(buildMatch[1])));
    if (buildMatch[2] === 'retry') { build.attempts++; build.status = 'INDEXED'; build.error = null; return json(build); }
    if (buildMatch[2] === 'activate') {
      for (const item of state.builds) item.active = item === build;
      build.activatedAt = now(); build.activatedBy = 'Admin';
      return json({ version: build.version, activeVersion: build.version, active: true,
        representativeQuestions: 1, visibleHits: build.indexedCount, reconciliation: { result: '前端模拟校验通过' } });
    }
    if (buildMatch[2] === 'trial') return json(agentTurn(state, String(body.question ?? ''), body));
    const draft = requireValue(state.drafts.find(item => item.id === build.draftId));
    return json(draft.entries.filter(item => item.enabled && (!body.knowledgeType || item.knowledgeType === body.knowledgeType)
      && (!body.query || (item.title + item.body).includes(String(body.query)))).map(item => ({ ...item, score: 0.95 })));
  }
  return undefined;
}
