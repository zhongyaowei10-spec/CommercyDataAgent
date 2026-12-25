package com.commerce.dataagent.service.sql;
import com.commerce.dataagent.integration.SqlDeadline;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.integration.query.ReadOnlyQueryClient;
import com.commerce.dataagent.integration.observability.ObservationRecorder;
import com.commerce.dataagent.security.AnalyticsPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Clock;
import com.commerce.dataagent.domain.rule.agent.AgentRunTiming;
import com.commerce.dataagent.domain.rule.sql.SqlLoopPolicy;
import java.util.*;
import org.springframework.stereotype.Service;
/** 主流程专用执行边界；生成 Agent 不依赖本服务。 */
@Service
public class SqlExecutionService {
    private final SqlCatalogService catalogs;private final ReadOnlyQueryClient client;private final Clock clock;
    private final com.commerce.dataagent.mapper.AgentConversationMapper conversations;
    private final ObservationRecorder recorder;
    public SqlExecutionService(SqlCatalogService catalogs,ReadOnlyQueryClient client,Clock clock,com.commerce.dataagent.mapper.AgentConversationMapper conversations) {
        this(catalogs, client, clock, conversations, null);
    }
    @Autowired
    public SqlExecutionService(SqlCatalogService catalogs,ReadOnlyQueryClient client,Clock clock,
            com.commerce.dataagent.mapper.AgentConversationMapper conversations, ObservationRecorder recorder) {
        this.catalogs=catalogs;this.client=client;this.clock=clock;this.conversations=conversations;this.recorder=recorder;
    }
    /** SQL 执行节点：再次核对身份和目录，在剩余预算内调用独立只读执行器并保存本轮结果快照。 */
    public void execute(AgentRunState run) {
        try (SqlDeadline ignored = SqlDeadline.open(44000L - AgentRunTiming.elapsedMillis(run, clock))) {
            if (!AnalyticsPermissions.requireOperator().equals(run.getOwnerName())) { throw new org.springframework.security.access.AccessDeniedException("会话身份已变化。"); }
            Long owner=conversations.ownerId(run.getOwnerName());
            com.commerce.dataagent.domain.entity.AgentConversation conversation=conversations.owned(run.getConversationId(),run.getOwnerId());
            if(owner==null || owner.longValue()!=run.getOwnerId() || conversation==null || !java.util.Objects.equals(conversation.getRunToken(),run.getRunId())) {
                throw new org.springframework.security.access.AccessDeniedException("经营身份或会话执行权已变化。");
            }
            catalogs.verifyPhysical(run.getSqlCatalog());
            int queries = run.getComparisonSql() == null ? 1 : 2;
            SqlResult result = executeOne(run, run.getValidatedSql(), queries);
            run.setSqlResult(withUnits(result,run.getSqlCandidate()));
            if(run.getComparisonSql()!=null){
                SqlResult comparison = executeOne(run, run.getComparisonSql(), 1);
                run.setComparisonResult(withUnits(comparison, run.getSqlCandidate().getComparison()));
            }
            run.setExecutionStatus(ExecutionStatus.EXECUTED);
        } catch (org.springframework.security.access.AccessDeniedException denied) { throw denied; }
        catch (SqlDeadline.Expired expired) { failure(run, "BUDGET_EXHAUSTED", "查询预算已耗尽，请显式重试。"); }
        catch (com.commerce.dataagent.exception.SqlQueryFailure failed) {
            String message=switch(failed.getCode()) {
                case "QUERY_TIMEOUT" -> "SQL查询超时，请显式重试。";
                case "QUERY_PERMISSION_DENIED" -> "只读账号权限配置不符合要求，已停止查询。";
                case "QUERY_CATALOG_MISMATCH" -> "授权目录与数据库不一致，已停止查询。";
                case "QUERY_PARAMETER_ERROR" -> "SQL参数类型不匹配，请调整条件后显式重试。";
                default -> "SQL查询失败，请显式重试。";
            };
            failure(run,failed.getCode(),message);
        }
        catch (RuntimeException unavailable) { failure(run,"QUERY_UNAVAILABLE","SQL查询失败或超时，请显式重试。"); }
    }

    private SqlResult executeOne(AgentRunState run, ValidatedSql sql, int queries) {
        long available = SqlLoopPolicy.queryBudget(AgentRunTiming.elapsedMillis(run, clock), queries);
        boolean comparison = run.getValidatedSql() != null && sql != run.getValidatedSql();
        ObservationRecorder.SpanHandle span = recorder == null ? null : recorder.start(
                comparison ? "sql.query.comparison" : "sql.query.current", "CLIENT",
                Map.of("commerce.status", "EXECUTED"));
        try {
            SqlResult result = client.execute(sql, SqlDeadline.remaining(available));
            if (span != null) {
                span.setAttribute("commerce.row.count", result.rows().size());
                span.setAttribute("commerce.truncated", result.truncated());
                span.setAttribute("commerce.duration.ms", result.durationMs());
                span.setOutcome("EXECUTED");
            }
            SqlDeadline.remaining(available);
            return result;
        } catch (com.commerce.dataagent.exception.SqlQueryFailure failed) {
            if (span != null) { span.markError(failed.getCode()); }
            throw failed;
        } catch (RuntimeException unavailable) {
            if (span != null) { span.markError("QUERY_UNAVAILABLE"); }
            throw unavailable;
        } finally {
            if (span != null) { span.close(); }
        }
    }

    /** 结果组装：保留 JDBC 真实列类型，补充受限单位说明；已证明的发布指标单位覆盖模型建议。 */
    private SqlResult withUnits(SqlResult result,SqlCandidate candidate) {
        Map<String,String> units=new LinkedHashMap<>();
        if (candidate.getColumns()!=null) {
            for (SqlColumn column:candidate.getColumns()) {
                if (column!=null && column.name()!=null && column.unit()!=null
                        && Set.of("CNY","元","单","件","人","%","比例","小时","分钟","秒","天").contains(column.unit())) {
                    units.put(column.name().toLowerCase(Locale.ROOT),column.unit());
                }
            }
        }
        // 已证明的发布指标覆盖模型单位；类型始终使用 JDBC 的真实元数据。
        for (SqlMetricCheck check:candidate.getMetricChecks()) {
            String unit=switch (check.getMetric()) {
                case "paidAmount","refundAmount" -> "CNY";
                case "paidOrders" -> "单";
                case "quantity" -> "件";
                default -> null;
            };
            if (unit!=null) { units.put(check.getColumn().toLowerCase(Locale.ROOT),unit); }
        }
        List<SqlColumn> columns=new ArrayList<>();
        for (SqlColumn column:result.columns()) {
            columns.add(new SqlColumn(column.name(),column.type(),units.get(column.name().toLowerCase(Locale.ROOT))));
        }
        return new SqlResult(List.copyOf(columns),result.rows(),result.truncated(),result.executedAt(),result.durationMs());
    }


    private void failure(AgentRunState run,String code,String message) { run.setFailureCode(code);run.setExecutionStatus(ExecutionStatus.FAILED);run.setRoute(RouteDecision.RETRYABLE_FAILURE);run.setMessage(message); }
}
