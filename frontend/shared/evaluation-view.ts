import type { EvaluationCase, EvaluationReport, EvaluationRagSource, EvaluationResultDifference } from './evaluation-client';

export const RAG_FORMULAS = [
  { name: 'Recall@K', formula: '命中相关知识组数 ÷ 标准相关知识组数' },
  { name: 'Precision@K', formula: '命中的相关条目数 ÷ 去重后实际返回条目数' },
  { name: 'MRR@K', formula: '1 ÷ 首个相关条目排名（无命中为 0）' },
  { name: '必需知识齐全率', formula: '全部必需组命中的样本数 ÷ 有必需组标注的有效样本数' },
] as const;

export const statusText: Record<string, string> = {
  QUEUED: '排队中', PENDING: '等待执行', RUNNING: '运行中', COMPLETED: '已完成', FAILED: '失败',
  CANCELLED: '已取消', INTERRUPTED: '已中断', ERROR: '错误', PASS: '通过', FAIL: '未通过', INCOMPLETE: '未完成',
  SUCCESS: '成功', NOT_APPLICABLE: '不适用', DRAFT: '草稿', PUBLISHED: '已发布', INDEXED: '索引就绪',
  BUILDING: '构建中', PENDING_PAYMENT: '待支付', RETRIEVAL_ONLY: '仅检索', FULL_AGENT: '完整问数',
  QUERY: '查询成功', SQL_GENERATED: 'SQL已生成 · 未执行', CLARIFY: '待澄清', MISSING_DATA: '缺少数据',
  EXPLAIN: '口径解释', CHAT: '聊天回复', REJECTED: '已拒绝', FORBIDDEN: '无权限', RETRYABLE_FAILURE: '可重试失败',
};

export function statusLabel(value: string | null | undefined): string {
  if (!value) return '—';
  return statusText[value] ?? value;
}

export function statusTone(value: string | null | undefined): 'ok' | 'warn' | 'err' | 'info' {
  if (value === 'COMPLETED' || value === 'PASS' || value === 'SUCCESS' || value === 'QUERY' || value === 'PUBLISHED' || value === 'EXPLAIN') return 'ok';
  if (value === 'ERROR' || value === 'FAIL' || value === 'FAILED' || value === 'CANCELLED' || value === 'INTERRUPTED' || value === 'RETRYABLE_FAILURE' || value === 'FORBIDDEN') return 'err';
  if (value === 'INCOMPLETE' || value === 'CLARIFY' || value === 'MISSING_DATA' || value === 'NOT_APPLICABLE' || value === 'DRAFT') return 'warn';
  return 'info';
}

export function percent(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '—';
  const scaled = Number((value * 100).toFixed(2));
  return `${scaled}%`;
}

export function fraction(numerator: number | null | undefined, denominator: number | null | undefined): string {
  if (numerator === null || numerator === undefined || denominator === null || denominator === undefined) return '—';
  return `${numerator}/${denominator}`;
}

export function metricText(value: number | null | undefined, status?: string | null): string {
  if (status === 'ERROR') return 'ERROR';
  if (status === 'NOT_APPLICABLE') return 'N/A';
  if (value === null || value === undefined) return '未完成';
  return percent(value);
}

export function scoreText(score: number | null | undefined, status?: string | null, reason?: string | null): string {
  if (status === 'ERROR') return `ERROR${reason ? ' · ' + reason : ''}`;
  if (status === 'NOT_APPLICABLE') return `N/A${reason ? ' · ' + reason : ''}`;
  if (score === null || score === undefined) return '未完成';
  return `${Number(score.toFixed(4))}（${percent(score)}）`;
}

export function amountDifference(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  const sign = value > 0 ? '+' : '';
  return sign + value.toFixed(2);
}

const differenceKinds: Record<string, string> = {
  COLUMN_TYPE: '列类型不一致', COLUMN_COUNT: '列数不一致', UNIT: '单位不一致',
  COLUMN_MISSING: '缺少列', ROW_WIDTH: '列宽不一致', VALUE: '数值不一致',
  MISSING_ROW: '缺少行', EXTRA_ROW: '多余行', ORDER: '排序/并列顺序不一致',
  TRUNCATED: '结果被截断', CONDITIONS: '条件差异', MISSING_RESULT: '缺少实际结果',
};

export function differenceLabel(difference: EvaluationResultDifference): string {
  const base = differenceKinds[difference.kind] ?? difference.kind;
  const row = difference.row === null ? '' : ` 行${difference.row + 1}`;
  const column = difference.column === null ? '' : ` 列${difference.column + 1}`;
  const delta = difference.difference === null ? '' : ` 差额 ${amountDifference(difference.difference)}`;
  return `${base}${row}${column}${delta}`;
}

const timeFormatter = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit',
  timeZone: 'Asia/Shanghai',
});

export function formatTime(value: string | null | undefined): string {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isFinite(date.getTime()) ? timeFormatter.format(date) : value;
}

export function deltaValue(key: string, value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  if (key === 'faithfulness.averageScore') return Number(value.toFixed(4)).toString();
  return percent(value);
}

export function deltaChange(key: string, delta: number | null | undefined): string {
  if (delta === null || delta === undefined) return '—';
  if (key === 'faithfulness.averageScore') return amountDifference(delta);
  const scaled = Number((delta * 100).toFixed(2));
  return `${scaled > 0 ? '+' : ''}${scaled}%`;
}

export function findRagSource(report: EvaluationReport, key: string): EvaluationRagSource | undefined {
  return report.ragSources.find(source => source.key === key);
}

export function parseImportCases(text: string): EvaluationCase[] {
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    throw new Error('导入内容不是有效 JSON。');
  }
  if (!Array.isArray(data) || !data.length) {
    throw new Error('请提供非空样本 JSON 数组。');
  }
  return data.map((item, index) => {
    if (!item || typeof item !== 'object' || Array.isArray(item)) {
      throw new Error(`第 ${index + 1} 条样本须为对象。`);
    }
    const sample = item as Partial<EvaluationCase>;
    if (typeof sample.caseKey !== 'string' || typeof sample.question !== 'string'
      || typeof sample.expectedBehavior !== 'string' || typeof sample.split !== 'string'
      || !sample.definition || typeof sample.definition !== 'object' || Array.isArray(sample.definition)) {
      throw new Error(`第 ${index + 1} 条样本缺少 caseKey、question、expectedBehavior、split 或 definition。`);
    }
    return { caseKey: sample.caseKey, question: sample.question, expectedBehavior: sample.expectedBehavior,
      split: sample.split, definition: sample.definition as Record<string, unknown> };
  });
}

export function reportDownloadText(report: EvaluationReport): string {
  return JSON.stringify(report, null, 2);
}
