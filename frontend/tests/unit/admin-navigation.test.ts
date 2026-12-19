import { adminHash, parseAdminLocation } from '../../admin/admin-navigation';

test('空地址保留默认履约入口，三个合法模块可往返序列化', () => {
  expect(parseAdminLocation('', 'ADMIN')).toEqual({ module: 'fulfillment', filters: {}, message: '' });
  for (const module of ['fulfillment', 'analytics', 'knowledge', 'evaluation'] as const) {
    const parsed = parseAdminLocation(adminHash(module), 'ADMIN');
    expect(parsed.module).toBe(module);
    expect(parsed.message).toBe('');
  }
});

test('默认看板与相对区间只保存筛选，不固定规则版本或实际时刻', () => {
  expect(parseAdminLocation('#/analytics', 'OPERATOR').filters).toEqual({ period: 'RECENT_7_DAYS' });
  expect(adminHash('analytics', { period: 'THIS_WEEK', compare: true })).toBe('#/analytics?period=THIS_WEEK&compare=true');
  expect(parseAdminLocation('#/analytics?period=THIS_WEEK&ruleVersion=V1&rangeEnd=old', 'ADMIN').filters)
    .toEqual({ period: 'THIS_WEEK' });
});

test('自定义日期和商品品类筛选序列化为稳定的白名单地址', () => {
  const filters = { startDate: '2026-12-01', endDate: '2026-12-12', skuId: '2', categoryId: '1', compare: true };
  const hash = '#/analytics?startDate=2026-12-01&endDate=2026-12-12&skuId=2&categoryId=1&compare=true';
  expect(adminHash('analytics', filters)).toBe(hash);
  expect(parseAdminLocation(hash, 'ADMIN').filters).toEqual(filters);
  expect(adminHash('analytics', { ...filters, ruleVersion: 'secret', rangeStart: 'private' })).toBe(hash);
});

test('未选择的筛选及关闭的同期比较不占用地址', () => {
  expect(adminHash('analytics', { skuId: '', categoryId: '', compare: false }))
    .toBe('#/analytics?period=RECENT_7_DAYS');
  expect(parseAdminLocation('#/analytics?compare=false', 'ADMIN').filters).toEqual({ period: 'RECENT_7_DAYS' });
});

test.each([
  'period=YESTERDAY', 'startDate=2026-02-29&endDate=2026-03-01',
  'startDate=2026-04-31&endDate=2026-05-01', 'startDate=2026-12-12&endDate=2026-12-01',
  'startDate=2026-12-01', 'endDate=2026-12-12',
  'startDate=0000-01-01&endDate=2026-12-12', 'startDate=2026-1-01&endDate=2026-12-12',
  'period=THIS_WEEK&startDate=2026-12-01&endDate=2026-12-12',
  'skuId=0', 'skuId=-1', 'skuId=1.2', 'skuId=1e2', 'skuId=9007199254740992',
  'categoryId=abc', 'compare=1', 'period=THIS_WEEK&period=RECENT_7_DAYS',
])('非法已知参数 %s 整体回退默认筛选并给出提示', query => {
  const parsed = parseAdminLocation('#/analytics?' + query, 'ADMIN');
  expect(parsed.module).toBe('analytics');
  expect(parsed.filters).toEqual({ period: 'RECENT_7_DAYS' });
  expect(parsed.message).not.toBe('');
});

test('合法闰日与同日区间可用，未知参数被清理', () => {
  const parsed = parseAdminLocation('#/analytics?startDate=2024-02-29&endDate=2024-02-29&body=private', 'ADMIN');
  expect(parsed.filters).toEqual({ startDate: '2024-02-29', endDate: '2024-02-29' });
  expect(parsed.message).toBe('');
  expect(adminHash(parsed.module, parsed.filters)).not.toContain('body');
});

test('运营知识或评测地址与未知模块回退履约并提示，不泄漏筛选信息', () => {
  for (const hash of ['#/knowledge', '#/evaluation', '#/unknown', '#/knowledge?body=secret', '#/evaluation?run=1']) {
    const parsed = parseAdminLocation(hash, 'OPERATOR');
    expect(parsed.module).toBe('fulfillment');
    expect(parsed.filters).toEqual({});
    expect(parsed.message).not.toBe('');
  }
});
