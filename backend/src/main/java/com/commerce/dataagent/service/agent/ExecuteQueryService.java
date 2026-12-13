package com.commerce.dataagent.service.agent;
import com.commerce.dataagent.domain.dto.agent.*;
import com.commerce.dataagent.service.sql.SqlExecutionService;
import org.springframework.stereotype.Service;
/** 全部 Agent 数据查询经独立只读执行器；看板自身保留共享指标服务。 */
@Service
public class ExecuteQueryService {
    private final SqlExecutionService sql;
    public ExecuteQueryService(SqlExecutionService sql){this.sql=sql;}
    public void apply(AgentRunState run){
        if(run.getRoute()!=RouteDecision.QUERY || run.getValidatedSql()==null || run.getOutputPreference()==null || !run.getOutputPreference().getReturnQueryResult()) {
            throw new IllegalStateException("未经授权的执行路线。");
        }
        sql.execute(run);
    }
}
