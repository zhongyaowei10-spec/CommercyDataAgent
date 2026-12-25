package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.agent.AgentTurnRequest;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsTimeRanges;
import com.commerce.dataagent.domain.vo.AnalyticsDashboardVO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.domain.vo.ReleaseActivationVO;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.security.KnowledgePermissions;
import com.commerce.dataagent.service.agent.AgentConversationService;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 候选发布生效：先按候选版本完成检索可见性、代表性问法和口径对账校验，
 * 再在单个事务内切换生效版本；校验失败只记录原因，不触碰生效指针。
 */
@Service
public class ReleaseActivationService {
    private static final int MAX_QUESTIONS = 3;
    private static final int SEARCH_LIMIT = 20;
    private static final int ERROR_LIMIT = 1000;

    private final KnowledgeMapper knowledge;
    private final AnalyticsMapper analytics;
    private final AnalyticsService analyticsService;
    private final AgentConversationService conversations;
    private final KnowledgeVectorIndex index;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final com.commerce.dataagent.service.sql.SqlCapabilityService sql;

    public ReleaseActivationService(KnowledgeMapper knowledge, AnalyticsMapper analytics,
                                    AnalyticsService analyticsService, AgentConversationService conversations,
                                    KnowledgeVectorIndex index, PlatformTransactionManager transactions, Clock clock) {
        this(knowledge,analytics,analyticsService,conversations,index,transactions,clock,null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public ReleaseActivationService(KnowledgeMapper knowledge,AnalyticsMapper analytics,AnalyticsService analyticsService,
            AgentConversationService conversations,KnowledgeVectorIndex index,PlatformTransactionManager transactions,Clock clock,
            com.commerce.dataagent.service.sql.SqlCapabilityService sql) {
        this.sql=sql;
        this.knowledge = knowledge;
        this.analytics = analytics;
        this.analyticsService = analyticsService;
        this.conversations = conversations;
        this.index = index;
        this.transaction = new TransactionTemplate(transactions);
        this.clock = clock;
    }

    public ReleaseActivationVO activate(String version) {
        String username = KnowledgePermissions.requireAdmin();
        KnowledgeBuildPO build = knowledge.build(version);
        if (build == null) {
            throw new AnalyticsFailure(HttpStatus.NOT_FOUND, "候选构建不存在。");
        }
        String current = analytics.activeVersion();
        if (version.equals(current)) {
            return view(build, current, 0, 0);
        }
        if (!"INDEXED".equals(build.getStatus())) {
            throw new AnalyticsFailure(HttpStatus.CONFLICT, notReadyReason(build));
        }
        List<KnowledgeEntry> entries = knowledge.releaseEntries(version);
        if (entries.isEmpty()) {
            String reason = "候选不含任何启用的知识条目，无法完成检索校验，当前生效版本继续服务。";
            recordFailure(version, reason);
            throw new AnalyticsFailure(HttpStatus.CONFLICT, reason);
        }
        List<KnowledgeEntry> questions = questions(entries);
        int visible;
        Map<String, String> reconciliation;
        try {
            index.verifyIntegrity(build, entries);
            visible = verifyVisible(build, questions.isEmpty() ? List.of(entries.getFirst()) : questions);
            if (sql!=null) { sql.prepareRelease(version,current); }
            verifyQuestions(version, questions);
            reconciliation = reconcile(version, current);
        } catch (AccessDeniedException denied) {
            throw denied;
        } catch (AnalyticsFailure failure) {
            recordFailure(version, detail(failure));
            throw failure;
        } catch (RuntimeException unexpected) {
            // 远程响应可能含供应商细节，只保留异常类型作为可展示原因。
            String reason = "候选校验失败，当前生效版本继续服务。类型 " + unexpected.getClass().getSimpleName();
            recordFailure(version, reason);
            throw AnalyticsFailure.unavailable(reason);
        }
        try {
            com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot verifiedCatalog = sql == null ? null : sql.verifyRelease(version);
            switchTo(build, current, username, verifiedCatalog);
        } catch (RuntimeException changed) {
            recordFailure(version, "发布期间候选、目录或生效指针已变化，发布已取消。");
            throw changed;
        }
        return view(knowledge.build(version), version, questions.size(), visible, reconciliation);
    }

    private int verifyVisible(KnowledgeBuildPO build, List<KnowledgeEntry> probes) {
        int hits = 0;
        for (KnowledgeEntry entry : probes) {
            List<KnowledgeSearchVO> found = index.search(build, entry.getTitle(), null, SEARCH_LIMIT);
            if (found == null || found.isEmpty()) {
                throw new AnalyticsFailure(HttpStatus.CONFLICT, "候选向量检索未命中条目「" + entry.getTitle()
                        + "」，发布已终止，当前生效版本继续服务。");
            }
            hits++;
        }
        return hits;
    }

    private void verifyQuestions(String version, List<KnowledgeEntry> questions) {
        for (KnowledgeEntry entry : questions) {
            AgentTurnRequest request = new AgentTurnRequest();
            request.setQuestion(entry.getTitle());
            AgentTurnVO turn = conversations.trial(version, request);
            if ("RETRYABLE_FAILURE".equals(turn.getStatus())) {
                throw new AnalyticsFailure(HttpStatus.CONFLICT, "代表性问法「" + entry.getTitle()
                        + "」试问失败，发布已终止，当前生效版本继续服务。");
            }
            String expected = entry.getExpectedIntent();
            if (expected != null && !expected.isBlank() && !expected.equals(turn.getStatus())) {
                throw new AnalyticsFailure(HttpStatus.CONFLICT, "代表性问法「" + entry.getTitle() + "」预期 "
                        + expected + "，实际 " + turn.getStatus() + "，发布已终止，当前生效版本继续服务。");
            }
        }
    }

    /** 用候选规则与当前规则对同一近七天区间试算，结果随响应返回供管理员核对。 */
    private Map<String, String> reconcile(String candidate, String current) {
        List<AnalyticsRule> candidateRules = analytics.rules(candidate);
        List<AnalyticsRule> currentRules = analytics.rules(current);
        Set<String> currentIds = new LinkedHashSet<>();
        for (AnalyticsRule rule : currentRules) {
            currentIds.add(rule.getMetricId());
        }
        String metric = null;
        for (AnalyticsRule rule : candidateRules) {
            if (currentIds.contains(rule.getMetricId())) {
                metric = rule.getMetricId();
                break;
            }
        }
        if (metric == null) {
            return new LinkedHashMap<>();
        }
        LocalDate today = LocalDate.now(clock.withZone(AnalyticsTimeRanges.BUSINESS_ZONE));
        AnalyticsQuery query = new AnalyticsQuery();
        query.setStartDate(today.minusDays(6));
        query.setEndDate(today);
        query.setMetric(metric);
        AnalyticsDashboardVO next = analyticsService.previewRules(query, candidateRules, candidate);
        AnalyticsDashboardVO previous = analyticsService.queryAtVersion(query, current);
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, BigDecimal> entry : next.getMetrics().entrySet()) {
            BigDecimal old = previous.getMetrics().get(entry.getKey());
            result.put(entry.getKey(), "生效 " + current + "=" + plain(old)
                    + "；候选 " + candidate + "=" + plain(entry.getValue()));
        }
        return result;
    }

    private void switchTo(KnowledgeBuildPO verified, String expectedActive, String username,
                          com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot verifiedCatalog) {
        String version = verified.getVersion();
        Long adminId = knowledge.adminId(username);
        if (adminId == null) {
            throw new AccessDeniedException("管理员身份已失效。");
        }
        transaction.executeWithoutResult(status -> {
            String lockedActive = analytics.lockActiveVersion();
            if (!java.util.Objects.equals(expectedActive, lockedActive)) {
                throw new AnalyticsFailure(HttpStatus.CONFLICT, "生效指针已变化，请重新校验候选。");
            }
            KnowledgeBuildPO fresh = knowledge.build(version);
            if (fresh == null || !"INDEXED".equals(fresh.getStatus())
                    || !java.util.Objects.equals(verified.getSpaceId(), fresh.getSpaceId())
                    || !java.util.Objects.equals(verified.getContentDigest(), fresh.getContentDigest())
                    || !java.util.Objects.equals(verified.getModelId(), fresh.getModelId())
                    || verified.getDimensions() != fresh.getDimensions()) {
                throw new AnalyticsFailure(HttpStatus.CONFLICT, "候选索引状态已变化，发布已取消。");
            }
            // 短事务只做本地完整性与身份复核，不执行 Embedding 或生成模型调用。
            List<KnowledgeEntry> entries = knowledge.releaseEntries(version);
            if (fresh.getIndexedCount() != entries.size()) { throw new AnalyticsFailure(HttpStatus.CONFLICT, "候选索引计数不一致。"); }
            index.verifyIntegrity(fresh, entries);
            if (sql != null && !java.util.Objects.equals(verifiedCatalog, sql.verifyRelease(version))) {
                throw new AnalyticsFailure(HttpStatus.CONFLICT, "候选目录身份已变化。");
            }
            if (analytics.switchActive(version) != 1) {
                throw AnalyticsFailure.unavailable("生效版本切换失败，请稍后重试。");
            }
            analytics.markReleaseActivated(version);
            knowledge.markActivated(version, adminId);
        });
    }

    private List<KnowledgeEntry> questions(List<KnowledgeEntry> entries) {
        List<KnowledgeEntry> questions = new ArrayList<>();
        for (KnowledgeEntry entry : entries) {
            if ("QUESTION_EXAMPLE".equals(entry.getKnowledgeType()) && questions.size() < MAX_QUESTIONS) {
                questions.add(entry);
            }
        }
        if (questions.isEmpty()) {
            for (KnowledgeEntry entry : entries) {
                if ("BUSINESS_ALIAS".equals(entry.getKnowledgeType()) && questions.size() < MAX_QUESTIONS) {
                    questions.add(entry);
                }
            }
        }
        return questions;
    }

    private String notReadyReason(KnowledgeBuildPO build) {
        if ("FAILED".equals(build.getStatus()) && build.getError() != null && !build.getError().isBlank()) {
            return build.getError() + " 当前生效版本继续服务。";
        }
        return "候选索引尚未就绪，当前生效版本继续服务。";
    }

    private void recordFailure(String version, String reason) {
        String safe = reason == null || reason.isBlank() ? "候选校验失败，当前生效版本继续服务。" : reason;
        if (safe.length() > ERROR_LIMIT) {
            safe = safe.substring(0, ERROR_LIMIT);
        }
        knowledge.activationFailed(version, safe);
    }

    private String detail(AnalyticsFailure failure) {
        if (failure.getBody() == null || failure.getBody().getDetail() == null) {
            return "候选校验失败，当前生效版本继续服务。";
        }
        return failure.getBody().getDetail();
    }

    private String plain(BigDecimal value) {
        return value == null ? "不可计算" : value.stripTrailingZeros().toPlainString();
    }

    private ReleaseActivationVO view(KnowledgeBuildPO build, String activeVersion, int questionCount, int hits) {
        return view(build, activeVersion, questionCount, hits, new LinkedHashMap<>());
    }

    private ReleaseActivationVO view(KnowledgeBuildPO build, String activeVersion, int questionCount, int hits,
                                     Map<String, String> reconciliation) {
        ReleaseActivationVO view = new ReleaseActivationVO();
        view.setVersion(build.getVersion());
        view.setActiveVersion(activeVersion);
        view.setActive(true);
        view.setRepresentativeQuestions(questionCount);
        view.setVisibleHits(hits);
        view.setReconciliation(reconciliation);
        return view;
    }
}
