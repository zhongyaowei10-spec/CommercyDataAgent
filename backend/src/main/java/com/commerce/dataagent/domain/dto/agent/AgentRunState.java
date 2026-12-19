package com.commerce.dataagent.domain.dto.agent;

import com.commerce.dataagent.domain.dto.sql.SqlLoopState;
import com.commerce.dataagent.domain.dto.sql.SqlToolState;
import com.commerce.dataagent.domain.dto.sql.SqlValidationFeedback;
import lombok.Getter;
import lombok.Setter;

/** 单轮独立运行状态；图内复制与持久化均使用快照，不能作为跨轮可变缓存。 */
@Getter
@Setter
public class AgentRunState {
    /** 仅评测使用，持久化白名单不包含此图内字段。 */
    private com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext evaluationContext;
    /** 本轮开始时的单调时钟读数，仅用于执行耗时和预算，不代表业务日期。 */
    private long startedNanos;
    private SqlLoopState sqlLoopState = new SqlLoopState();
    private SqlToolState sqlToolState = new SqlToolState();
    private SqlValidationFeedback sqlValidationFeedback;
    private com.commerce.dataagent.domain.dto.sql.ValidatedSql comparisonSql;
    private com.commerce.dataagent.domain.dto.sql.SqlResult comparisonResult;
    private Integer protocolVersion;
    private AgentTurnRequest request = new AgentTurnRequest();
    private ChatContext chatContext = new ChatContext();
    private ChatIntentResult chatIntent;
    private OutputPreference outputPreference;
    private ExecutionStatus executionStatus = ExecutionStatus.NOT_EXECUTED;
    private com.commerce.dataagent.domain.dto.sql.SqlAgentTask sqlTask;
    private com.commerce.dataagent.domain.dto.sql.SqlAgentResult sqlAgentResult;
    private OutputPreference pendingPreference;
    private String retryReleaseVersion;
    /** 旧快照模式标记；新轮不以此分流。 */
    private boolean sqlMode;
    /** SQL 本轮固定的业务统计截止时刻；重试沿用原值。 */
    private java.time.Instant sqlAsOf;
    /** 本轮固定的 SQL 元数据目录版本，区别于知识规则版本。 */
    private String schemaVersion;
    /** 本轮获准使用的表、列、关系和类型快照，不由模型扩展权限。 */
    private com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot sqlCatalog;
    /** 模型生成的 SQL 候选及口径声明，尚未等同于可执行查询。 */
    private com.commerce.dataagent.domain.dto.sql.SqlCandidate sqlCandidate;
    /** 通过表列、语法和参数策略校验的 SQL 及绑定参数。 */
    private com.commerce.dataagent.domain.dto.sql.ValidatedSql validatedSql;
    /** 实际只读查询取得的列、数据行和执行元数据。 */
    private com.commerce.dataagent.domain.dto.sql.SqlResult sqlResult;
    /** 所属会话标识，用于上下文隔离和轮次归档。 */
    private long conversationId;
    /** 本轮唯一运行标识，同时关联会话执行权和审计记录。 */
    private String runId;
    /** 会话所属后台账号标识，用于归属校验。 */
    private long ownerId;
    /** 本轮执行的后台用户名，用于节点调用前再次核对身份。 */
    private String ownerName;
    /** 本轮固定的知识与指标规则版本，避免发布切换影响进行中的查询。 */
    private String releaseVersion;
    /** 用户当前轮次提交的自然语言问题。 */
    private String question;
    /** 被重试的原失败轮次标识；普通提问为空。 */
    private Long retryOf;
    /** 试算运行不得覆盖正式会话的确认条件和历史轮次。 */
    private boolean trial;
    /** 主会话已确认的跨轮条件，聊天和解释不覆盖。 */
    private AgentConditions confirmed = new AgentConditions();
    /** 待澄清任务的未完成条件，不应覆盖已确认条件。 */
    private AgentConditions draft;
    /** 本轮合并并解析的结构化查询条件，供委派、校验和执行使用。 */
    private AgentConditions resolved;
    /** 仍待用户补充或澄清的条件键。 */
    private java.util.List<String> pendingFields = new java.util.ArrayList<>();
    /** 本轮召回的同版知识证据，供解析、校验和答案解释使用。 */
    private java.util.List<com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO> evidence = new java.util.ArrayList<>();
    /** 业务别名唯一精确命中的指标，用于判断检索失败时能否降级。 */
    private String exactMetric;
    /** 本轮知识召回是否失败，路由据此判断是否需要重试。 */
    private boolean retrievalFailed;
    /** 模型解析出的意图与条件候选，须经服务端校验。 */
    private AgentIntentCandidate candidate;
    /** 受控失败码，用于区分模型、规则和查询等失败环节。 */
    private String failureCode;
    /** 服务端确认的处理路线，决定执行查询、澄清、解释或返回失败。 */
    private com.commerce.dataagent.domain.dto.agent.RouteDecision route;
    /** 本轮经营查询的结果快照，用于组织答案和历史展示。 */
    private com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard;
    /** 面向用户的答案、澄清提示或受控错误说明。 */
    private String message;
    /** 本轮实际经过的 Graph 节点名称，按执行顺序记录。 */
    private java.util.List<String> path = new java.util.ArrayList<>();
    /** 本轮开始时的业务 UTC 时刻，可在评测环境冻结。 */
    private java.time.Instant startedAt;
    /** 本轮执行耗时，单位毫秒。 */
    private long durationMs;
    /** 轮次保存后生成的数据库标识，保存前可为空。 */
    private Long turnId;
}
