package com.commerce.dataagent.domain.rule.sql;
import com.commerce.dataagent.domain.dto.sql.*;
/** Agent 间输入输出校验不授予执行权限。 */
public final class SqlProtocolRules {
    private SqlProtocolRules() { }

    private static void validateToolShape(SqlToolRequest request) {
        if (request == null || request.requestId() == null || request.requestId().isBlank() || request.arguments() == null) {
            throw new IllegalArgumentException("工具请求不完整。");
        }
        SqlToolRequest.Arguments args = request.arguments();
        if (SqlToolRequest.BUSINESS.equals(request.name())) {
            if (args.query() != null && validStrings(args.types()) && args.tables() == null && args.columns() == null) {
                return;
            }
        } else if (SqlToolRequest.SCHEMA.equals(request.name()) && validStrings(args.tables()) && validStrings(args.columns())
                && args.query() == null && args.types() == null && args.topK() == null) {
            return;
        }
        throw new IllegalArgumentException("未知工具或参数不匹配。");
    }
    private static boolean validStrings(java.util.List<String> values) {
        if (values == null) {
            return false;
        }
        for (String value : values) {
            if (value == null) {
                return false;
            }
        }
        return true;
    }

    public static void validateTask(SqlAgentTask task) {
        if (task==null || !Integer.valueOf(1).equals(task.getProtocolVersion()) || task.getRunId()==null || task.getRunId().isBlank()
            || task.getQuestion()==null || task.getQuestion().isBlank() || task.getGoal()==null || task.getGoal().isBlank() || task.getConditions()==null
            || task.getReleaseVersion()==null || task.getSchemaVersion()==null || task.getAsOf()==null || task.getRemainingMillis()<1 || task.getRemainingMillis()>45000
            || task.getCatalog()==null || !"POSTGRESQL".equals(task.getCatalog().dialect())
            || !"PG-SQL-1".equals(task.getCatalog().queryContractVersion()) || task.getCatalog().database()==null || task.getCatalog().database().isBlank()
            || !task.getSchemaVersion().equals(task.getCatalog().version()) || !task.getReleaseVersion().equals(task.getCatalog().ruleVersion())
            || task.getFilters()==null || task.getHistory()==null || task.getHistory().size()>12 || task.getRequiredFacts()==null) {
            throw new IllegalArgumentException("SQL任务协议无效。");
        }
    }
    /** 服务端补充证据之前校验模型原始响应，禁止模型伪造引用。 */
    public static void validateModelResult(SqlAgentResult result) {
        validateResult(result);
        if (result.getStatus() == SqlGenerationStatus.FAILURE) {
            if (result.getFailureCode() == null || !result.getMissingFields().isEmpty()) {
                throw new IllegalArgumentException("失败响应须给出错误码。");
            }
        } else if (result.getFailureCode() != null) {
            throw new IllegalArgumentException("非失败响应不得提供错误码。");
        }
        if ((result.getStatus() == SqlGenerationStatus.CLARIFY || result.getStatus() == SqlGenerationStatus.MISSING_DATA)
                && result.getMissingFields().isEmpty()) {
            throw new IllegalArgumentException("缺项响应须提供缺项。");
        }
        if (!result.getEvidence().isEmpty()) {
            throw new IllegalArgumentException("模型不能提供证据。");
        }
    }

    public static void validateResult(SqlAgentResult result) {
        if (result==null || !Integer.valueOf(2).equals(result.getProtocolVersion()) || result.getStatus()==null || result.getMissingFields()==null || result.getEvidence()==null) {
            throw new IllegalArgumentException("SQL响应协议无效。");
        }
        if (result.getToolRequests() == null) {
            throw new IllegalArgumentException("工具请求缺失。");
        }
        if (result.getStatus() == SqlGenerationStatus.NEED_TOOL) {
            if (result.getToolRequests().isEmpty() || result.getToolRequests().size() > 2
                    || result.getCandidate() != null || !result.getMissingFields().isEmpty() || result.getFailureCode() != null) {
                throw new IllegalArgumentException("工具请求与其他响应互斥。");
            }
            for (SqlToolRequest request : result.getToolRequests()) {
                validateToolShape(request);
            }
            return;
        }
        if (!result.getToolRequests().isEmpty()) {
            throw new IllegalArgumentException("当前状态不能携带工具请求。");
        }
        for(String field:result.getMissingFields()){if(field==null || !field.matches("[A-Za-z][A-Za-z0-9_.]{0,63}")){throw new IllegalArgumentException("缺项标识无效。");}}
        if(result.getFailureCode()!=null && !result.getFailureCode().matches("[A-Z][A-Z0-9_]{0,39}")){throw new IllegalArgumentException("失败码无效。");}
        if (result.getStatus()==SqlGenerationStatus.READY) {
            SqlCandidate candidate=result.getCandidate();
            if(candidate==null || candidate.getSql()==null || candidate.getSql().isBlank() || candidate.getMetricChecks()==null || candidate.getColumns()==null
                || !result.getMissingFields().isEmpty() || result.getFailureCode()!=null) { throw new IllegalArgumentException("READY候选不完整。"); }
            SqlParameters.bind(candidate.getParameters());
        } else if(result.getCandidate()!=null) { throw new IllegalArgumentException("未就绪响应不得携带SQL。"); }
    }
}
