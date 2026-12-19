import type { AnalyticsFilters } from '../shared/analytics-client';

export type AdminModule = 'fulfillment' | 'analytics' | 'knowledge' | 'business' | 'evaluation';
export type AdminLocation = { module: AdminModule; filters: AnalyticsFilters; message: string };
const filterKeys = ['period', 'startDate', 'endDate', 'skuId', 'categoryId', 'compare'] as const;

function validDate(value: string): boolean {
  if (!/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(value) || value.startsWith('0000')) return false;
  const date = new Date(value + 'T00:00:00Z');
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value;
}

function readFilters(params: URLSearchParams): AnalyticsFilters | null {
  for (const key of filterKeys) {
    if (params.getAll(key).length > 1) return null;
  }
  const filters: AnalyticsFilters = {};
  const start = params.get('startDate');
  const end = params.get('endDate');
  const period = params.get('period');
  if (start !== null || end !== null) {
    if (!start || !end || period !== null || !validDate(start) || !validDate(end) || start > end) return null;
    filters.startDate = start;
    filters.endDate = end;
  } else {
    if (period !== null && period !== 'RECENT_7_DAYS' && period !== 'THIS_WEEK') return null;
    filters.period = period === 'THIS_WEEK' ? 'THIS_WEEK' : 'RECENT_7_DAYS';
  }
  for (const key of ['skuId', 'categoryId'] as const) {
    const value = params.get(key);
    if (value === null) continue;
    if (!/^[1-9][0-9]*$/.test(value) || !Number.isSafeInteger(Number(value))) return null;
    filters[key] = value;
  }
  const compare = params.get('compare');
  if (compare !== null && compare !== 'true' && compare !== 'false') return null;
  if (compare === 'true') filters.compare = true;
  return filters;
}

export function parseAdminLocation(hash: string, role: string): AdminLocation {
  if (!hash || hash === '#') return { module: 'fulfillment', filters: {}, message: '' };
  const [path, query = ''] = hash.slice(1).split('?');
  if (path !== '/fulfillment' && path !== '/analytics' && path !== '/knowledge' && path !== '/business' && path !== '/evaluation') {
    return { module: 'fulfillment', filters: {}, message: '未知后台模块，已返回订单履约。' };
  }
  const module = path.slice(1) as AdminModule;
  if (module === 'knowledge' && role !== 'ADMIN') {
    return { module: 'fulfillment', filters: {}, message: '当前身份无权访问知识维护，已返回订单履约。' };
  }
  if (module === 'evaluation' && role !== 'ADMIN') {
    return { module: 'fulfillment', filters: {}, message: '当前身份无权访问评测中心，已返回订单履约。' };
  }
  if (module !== 'analytics') return { module, filters: {}, message: '' };
  const filters = readFilters(new URLSearchParams(query));
  return filters
    ? { module, filters, message: '' }
    : { module, filters: { period: 'RECENT_7_DAYS' }, message: '地址中的统计条件无效，已恢复最近七天。' };
}

export function adminHash(module: AdminModule, filters: AnalyticsFilters = {}): string {
  if (module !== 'analytics') return '#/' + module;
  const params = new URLSearchParams();
  for (const key of filterKeys) {
    const value = filters[key];
    if (value !== undefined && value !== '' && value !== false) params.set(key, String(value));
  }
  if (!params.has('period') && !params.has('startDate') && !params.has('endDate')) {
    params.set('period', 'RECENT_7_DAYS');
  }
  // 再按白名单排序，确保相同条件只有一种地址表示。
  const ordered = new URLSearchParams();
  for (const key of filterKeys) {
    if (params.has(key)) ordered.set(key, params.get(key)!);
  }
  return '#/analytics?' + ordered.toString();
}
