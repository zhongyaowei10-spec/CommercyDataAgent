package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.SqlLoopState;

/** 图内阶段只前进一次，所有调用共用入口开始的预算。 */
public final class SqlLoopPolicy {
    private SqlLoopPolicy() { }

    public static boolean repairable(SqlDefect defect) {
        return defect != null && switch (defect) {
            case SQL_SYNTAX, ALIAS_REFERENCE, BIND_COUNT, BIND_TYPE, METRIC_AGGREGATION, METRIC_TIME_FIELD -> true;
            default -> false;
        };
    }

    public static long modelBudget(long elapsedMillis, int queryCount) {
        if (elapsedMillis < 0 || queryCount < 0 || queryCount > 2) {
            return 0;
        }
        long remaining = 45000L - elapsedMillis - 1000L - 5000L * queryCount;
        if (remaining < 1000L) {
            return 0;
        }
        return Math.min(30000L, remaining);
    }

    public static long toolBudget(long elapsedMillis, int queryCount) {
        return Math.max(0L, 45000L - elapsedMillis - 2000L - 5000L * queryCount);
    }

    /** 为后续同期及保存留足时间，每条独立核对实际余额。 */
    public static long queryBudget(long elapsedMillis, int remainingQueries) {
        long millis = 45000L - elapsedMillis - 1000L - 5000L * (remainingQueries - 1);
        return Math.max(0L, Math.min(5000L, millis));
    }

    public static boolean canRepair(SqlLoopState loop) {
        if (loop.getTerminationReason() != null || loop.getGenerationCount() != 1 || loop.getRepairCount() != 0) {
            return false;
        }
        if (loop.getPhase() == SqlLoopState.Phase.INITIAL) {
            return loop.getModelCallCount() == 1 && loop.getToolRoundCount() == 0 && loop.getToolCallCount() == 0;
        }
        return loop.getPhase() == SqlLoopState.Phase.AFTER_TOOL && loop.getModelCallCount() == 2
                && loop.getToolRoundCount() == 1 && loop.getToolCallCount() >= 1 && loop.getToolCallCount() <= 2;
    }

    public static boolean canGenerate(SqlLoopState loop) {
        if (loop.getTerminationReason() != null || loop.getPhase() == null) {
            return false;
        }
        boolean noTools = loop.getToolRoundCount() == 0 && loop.getToolCallCount() == 0;
        boolean oneBatch = loop.getToolRoundCount() == 1
                && loop.getToolCallCount() >= 1 && loop.getToolCallCount() <= 2;
        int calls = loop.getModelCallCount();
        int candidates = loop.getGenerationCount();
        int repairs = loop.getRepairCount();
        switch (loop.getPhase()) {
            case INITIAL:
                return noTools && calls == 0 && candidates == 0 && repairs == 0;
            case AFTER_TOOL:
                return oneBatch && calls == 1 && candidates == 0 && repairs == 0;
            case REPAIR:
                return candidates == 1 && repairs == 1 && ((noTools && calls == 1) || (oneBatch && calls == 2));
            default:
                return false;
        }
    }
}
