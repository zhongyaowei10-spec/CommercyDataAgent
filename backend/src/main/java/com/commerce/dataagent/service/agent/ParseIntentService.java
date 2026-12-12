package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.integration.chat.AgentIntentModel;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 解析节点隔离供应商错误，已校验的失败轮重试保留原候选与区间。 */
@Service
public class ParseIntentService {
    private static final Logger LOG = LoggerFactory.getLogger(ParseIntentService.class);
    private final AgentIntentModel model;
    private final com.commerce.dataagent.service.sql.SqlAgentService sql;
    public ParseIntentService(AgentIntentModel model) { this(model,null); }
    @org.springframework.beans.factory.annotation.Autowired
    public ParseIntentService(AgentIntentModel model, com.commerce.dataagent.service.sql.SqlAgentService sql) {
        this.model = model; this.sql=sql;
    }
    /** 图节点 parseIntent：依据问题、上下文和证据生成候选；已完成条件校验的固定指标重试沿用原候选与区间。 */
    public void apply(AgentRunState run) {
        if (run.getSqlMode()) { sql.parse(run); return; }
        // 已完成校验的失败查询重试沿用原候选和绝对区间，解析失败则重新调用模型。
        if (run.getRetryOf() != null && run.getResolved() != null && run.getCandidate() != null) {
            return;
        }
        try {
            run.setCandidate(model.parse(run.getQuestion(),
                    run.getDraft() == null ? run.getConfirmed() : run.getDraft(), run.getEvidence()));
            if (run.getCandidate() == null) {
                run.setFailureCode("MODEL_FORMAT");
            }
        } catch (RuntimeException failure) {
            LOG.warn("问数模型解析失败，异常类型：{}", failure.getClass().getName());
            run.setFailureCode("MODEL_UNAVAILABLE");
        }
    }
}
