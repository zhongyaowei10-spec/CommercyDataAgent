-- 仅追加可空外部观测关联，历史记录保持 NULL；删除外部 trace 不级联删除正式审计。
ALTER TABLE commerce.agent_turns ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64) NULL;
ALTER TABLE evaluation.evaluation_runs ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64) NULL;
ALTER TABLE evaluation.evaluation_attempts ADD COLUMN IF NOT EXISTS trace_id VARCHAR(64) NULL;

COMMENT ON COLUMN commerce.agent_turns.trace_id IS '可选 W3C traceId 关联，外部观测清理后允许悬空';
COMMENT ON COLUMN evaluation.evaluation_runs.trace_id IS '任务创建时可选 W3C traceId 关联';
COMMENT ON COLUMN evaluation.evaluation_attempts.trace_id IS '执行或评分尝试的独立 W3C traceId 关联';
