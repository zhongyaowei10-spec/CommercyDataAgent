package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.mapper.SqlAuditMapper;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class SqlAuditService {
    private final SqlAuditMapper mapper;
    private final String model;
    private final JsonMapper json=JsonMapper.builder().build();
    public SqlAuditService(SqlAuditMapper mapper,@Value("${commerce.chat.model:unconfigured-or-test}") String model) {
        this.mapper=mapper;this.model=model.substring(0,Math.min(120,model.length()));
    }
    /** SQL 审计持久化：与轮次快照同事务记录版本、已校验 SQL、参数及结果摘要；拒绝的候选不保存未校验参数。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public void save(AgentRunState run) {
        mapper.add(run,run.getSqlResult()==null ? null : run.getSqlResult().executedAt(),model,
            run.getValidatedSql()==null ? null : run.getValidatedSql().sql(),
            json.writeValueAsString(run.getValidatedSql()==null ? List.of() : run.getValidatedSql().parameters()),
            json.writeValueAsString(run.getSqlCatalog()==null ? List.of() : run.getSqlCatalog().tables().keySet()),
            run.getSqlResult()==null ? 0 : run.getSqlResult().rows().size(),run.getSqlResult()!=null && run.getSqlResult().truncated(),1);
        if(run.getComparisonSql()!=null){
            mapper.add(run,run.getComparisonResult()==null ? null : run.getComparisonResult().executedAt(),model,
                run.getComparisonSql().sql(),json.writeValueAsString(run.getComparisonSql().parameters()),json.writeValueAsString(run.getSqlCatalog().tables().keySet()),
                run.getComparisonResult()==null ? 0 : run.getComparisonResult().rows().size(),run.getComparisonResult()!=null && run.getComparisonResult().truncated(),2);
        }
    }
}
