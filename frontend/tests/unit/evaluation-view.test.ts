import {
  RAG_FORMULAS, amountDifference, deltaChange, deltaValue, differenceLabel, fraction,
  metricText, parseImportCases, percent, scoreText, statusLabel,
} from '../../shared/evaluation-view';

test('formats four RAG formulas, rates and N/A or ERROR boundaries', () => {
  expect(RAG_FORMULAS.map(item => item.name)).toEqual(['Recall@K', 'Precision@K', 'MRR@K', '必需知识齐全率']);
  expect(RAG_FORMULAS[0].formula).toContain('命中相关知识组数');
  expect(percent(0.8)).toBe('80%');
  expect(percent(0.666666666667)).toBe('66.67%');
  expect(percent(null)).toBe('—');
  expect(fraction(2, 3)).toBe('2/3');
  expect(fraction(null, 3)).toBe('—');
  expect(metricText(0.4)).toBe('40%');
  expect(metricText(null, 'NOT_APPLICABLE')).toBe('N/A');
  expect(metricText(null, 'ERROR')).toBe('ERROR');
  expect(metricText(null)).toBe('未完成');
  expect(scoreText(0.75, 'SUCCESS')).toBe('0.75（75%）');
  expect(scoreText(null, 'ERROR', 'JUDGE_TIMEOUT')).toBe('ERROR · JUDGE_TIMEOUT');
  expect(scoreText(null, 'NOT_APPLICABLE', 'NO_RESPONSE')).toBe('N/A · NO_RESPONSE');
  expect(statusLabel('QUEUED')).toBe('排队中');
  expect(statusLabel('SQL_GENERATED')).toBe('SQL已生成 · 未执行');
});

test('formats amount differences, metric deltas and comparison difference labels', () => {
  expect(amountDifference(-1)).toBe('-1.00');
  expect(amountDifference(0.25)).toBe('+0.25');
  expect(amountDifference(null)).toBe('—');
  expect(deltaValue('business.executionSuccessRate', 0.8)).toBe('80%');
  expect(deltaValue('faithfulness.averageScore', 0.75)).toBe('0.75');
  expect(deltaChange('business.executionSuccessRate', 0.1)).toBe('+10%');
  expect(deltaChange('faithfulness.averageScore', -0.25)).toBe('-0.25');
  expect(differenceLabel({ kind: 'VALUE', row: 0, column: 1, expected: '1095.00', actual: '1094.00',
    difference: -1, detail: '结果值不一致。' })).toContain('数值不一致 行1 列2 差额 -1.00');
  expect(differenceLabel({ kind: 'CONDITIONS', row: null, column: null, expected: 'a', actual: null,
    difference: null, detail: '缺少条件' })).toContain('条件差异');
});

test('parses bounded import JSON arrays and rejects missing fields', () => {
  const cases = parseImportCases(JSON.stringify([
    { caseKey: 'J01', question: '实付多少', expectedBehavior: 'QUERY', split: 'DEVELOPMENT', definition: { mode: 'FULL_AGENT' } },
  ]));
  expect(cases).toHaveLength(1);
  expect(cases[0].caseKey).toBe('J01');
  expect(() => parseImportCases('{}')).toThrow('非空样本');
  expect(() => parseImportCases('[{"caseKey":"x"}]')).toThrow('缺少');
  expect(() => parseImportCases('bad-json')).toThrow('有效 JSON');
});
