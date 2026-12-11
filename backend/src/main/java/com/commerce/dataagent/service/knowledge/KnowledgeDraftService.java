package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.dto.AnalyticsQuery;
import com.commerce.dataagent.domain.dto.KnowledgeEntryRequest;
import com.commerce.dataagent.domain.dto.KnowledgeRuleRequest;
import com.commerce.dataagent.domain.dto.MetricRuleDTO;
import com.commerce.dataagent.domain.entity.AnalyticsRule;
import com.commerce.dataagent.domain.entity.KnowledgeDraft;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.entity.KnowledgeRule;
import com.commerce.dataagent.domain.rule.analytics.AnalyticsRules;
import com.commerce.dataagent.domain.vo.KnowledgeDraftVO;
import com.commerce.dataagent.domain.vo.KnowledgeEntryVO;
import com.commerce.dataagent.domain.vo.KnowledgePreviewVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.security.KnowledgePermissions;
import com.commerce.dataagent.service.analytics.AnalyticsService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.BeanUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 维护知识草稿修订，校验条目和指标规则并提供试算。 */
@Service
public class KnowledgeDraftService {
    public static final Set<String> TYPES = Set.of("METRIC_DEFINITION", "BUSINESS_ALIAS", "QUESTION_EXAMPLE", "FIELD_DEFINITION");
    private final KnowledgeMapper mapper;
    private final AnalyticsMapper analyticsMapper;
    private final AnalyticsRules validator;
    private final AnalyticsService analytics;

    public KnowledgeDraftService(KnowledgeMapper mapper, AnalyticsMapper analyticsMapper,
                                  AnalyticsRules validator, AnalyticsService analytics) {
        this.mapper = mapper;
        this.analyticsMapper = analyticsMapper;
        this.validator = validator;
        this.analytics = analytics;
    }

    @Transactional
    public KnowledgeDraftVO create() {
        String username = KnowledgePermissions.requireAdmin();
        KnowledgeDraft draft = new KnowledgeDraft();
        draft.setOwnerId(mapper.adminId(username));
        draft.setSourceVersion(analyticsMapper.activeVersion());
        mapper.createDraft(draft);
        mapper.copyRules(draft.getId(), draft.getSourceVersion());
        mapper.copyEntries(draft.getId(), draft.getSourceVersion());
        return view(draft.getId());
    }

    @Transactional(readOnly = true)
    public KnowledgeDraftVO read(long id) {
        KnowledgePermissions.requireAdmin();
        requireDraft(id);
        return view(id);
    }

    public List<KnowledgeDraftVO> list() {
        String username = KnowledgePermissions.requireAdmin();
        List<KnowledgeDraftVO> result = new ArrayList<>();
        for (KnowledgeDraft draft : mapper.drafts(mapper.adminId(username))) {
            KnowledgeDraftVO item = new KnowledgeDraftVO();
            BeanUtils.copyProperties(draft, item);
            result.add(item);
        }
        return result;
    }

    @Transactional
    public KnowledgeDraftVO saveEntry(long id, KnowledgeEntryRequest request) {
        KnowledgePermissions.requireAdmin();
        revise(id, request.getRevision());
        if (request.getKnowledgeType() == null || !TYPES.contains(request.getKnowledgeType())
                || invalidText(request.getTitle(), 120) || invalidText(request.getBody(), 4000)) {
            throw AnalyticsFailure.invalid("请选择知识类型，并填写 120 字内标题和 4000 字内正文。");
        }
        if (request.getEntryId() != null && !isUuid(request.getEntryId())) {
            throw AnalyticsFailure.invalid("知识条目标识无效。");
        }
        validateTarget(id, request.getKnowledgeType(), request.getTargetId());
        if ("QUESTION_EXAMPLE".equals(request.getKnowledgeType())
                && !Set.of("QUERY", "EXPLAIN", "CLARIFY").contains(String.valueOf(request.getExpectedIntent()))) {
            throw AnalyticsFailure.invalid("问法须指定 QUERY、EXPLAIN 或 CLARIFY 预期意图。");
        }
        List<KnowledgeEntry> entries = mapper.draftEntries(id);
        boolean updating = false;
        for (KnowledgeEntry existing : entries) {
            if (existing.getEntryId().equals(request.getEntryId())) {
                updating = true;
            }
        }
        if (!updating && entries.size() >= 200) {
            throw AnalyticsFailure.invalid("单份草稿最多维护 200 条经营知识。");
        }
        KnowledgeEntry entry = new KnowledgeEntry();
        BeanUtils.copyProperties(request, entry);
        if (entry.getEntryId() == null) {
            entry.setEntryId(UUID.randomUUID().toString());
        }
        entry.setTitle(entry.getTitle().strip());
        entry.setBody(entry.getBody().strip());
        if (!"QUESTION_EXAMPLE".equals(entry.getKnowledgeType())) {
            entry.setExpectedIntent(null);
        }
        mapper.saveEntry(id, entry);
        return view(id);
    }

    @Transactional
    public KnowledgeDraftVO saveRule(long id, KnowledgeRuleRequest request) {
        KnowledgePermissions.requireAdmin();
        revise(id, request.getRevision());
        MetricRuleDTO rule = request.getRule();
        if (rule == null || rule.getMetricId() == null || !rule.getMetricId().matches("[A-Za-z][A-Za-z0-9_]{0,59}")
                || invalidText(rule.getLabel(), 100)) {
            throw AnalyticsFailure.invalid("请填写稳定指标标识和 100 字内名称。");
        }
        if (!"ORDER_ITEMS".equals(rule.getDataset()) || rule.getDimensions() == null || rule.getDimensions().isEmpty()
                || rule.getDimensions().size() > 3 || new HashSet<>(rule.getDimensions()).size() != rule.getDimensions().size()
                || !Set.of("DAY", "SKU", "CATEGORY").containsAll(rule.getDimensions())) {
            throw AnalyticsFailure.invalid("指标 " + rule.getMetricId() + " 的数据集或维度未获准。");
        }
        boolean invalidFilter = (rule.getSkuFilter() != null && rule.getSkuFilter() <= 0)
                || (rule.getCategoryFilter() != null && rule.getCategoryFilter() <= 0);
        if (invalidFilter) {
            throw AnalyticsFailure.invalid("商品和品类过滤标识须为正数。");
        }
        if (rule.getOperation() != null && (rule.getSkuFilter() != null || rule.getCategoryFilter() != null)) {
            throw AnalyticsFailure.invalid("组合指标 " + rule.getMetricId() + " 的固定过滤须配置在基础依赖指标。");
        }
        boolean oversized = exceeds(rule.getEventType(), 20) || exceeds(rule.getTimeField(), 60)
                || exceeds(rule.getValueField(), 60) || exceeds(rule.getAggregation(), 30)
                || exceeds(rule.getOperation(), 20) || exceeds(rule.getLeftMetric(), 60) || exceeds(rule.getRightMetric(), 60);
        if (oversized) {
            throw AnalyticsFailure.invalid("指标字段标识超出长度限制。");
        }
        KnowledgeRule row = new KnowledgeRule();
        BeanUtils.copyProperties(rule, row);
        row.setDimensions(String.join(",", rule.getDimensions()));
        mapper.saveRule(id, row);
        return view(id);
    }

    @Transactional(readOnly = true)
    public void validate(long id) {
        KnowledgePermissions.requireAdmin();
        requireDraft(id);
        validatedRules(id);
        Set<String> fieldIds = new HashSet<>();
        for (com.commerce.dataagent.domain.entity.AnalyticsField field : analyticsMapper.fields()) {
            fieldIds.add(field.getId());
        }
        Set<String> metricIds = new HashSet<>();
        for (KnowledgeRule rule : mapper.draftRules(id)) {
            metricIds.add(rule.getMetricId());
        }
        for (KnowledgeEntry entry : mapper.draftEntries(id)) {
            if (entry.getEnabled()) {
                boolean validTarget = metricIds.contains(entry.getTargetId());
                if ("FIELD_DEFINITION".equals(entry.getKnowledgeType())) {
                    validTarget = fieldIds.contains(entry.getTargetId());
                }
                if (!validTarget) {
                    throw AnalyticsFailure.invalid("知识 " + entry.getTitle() + " 的目标不存在。");
                }
            }
        }
    }

    @Transactional(readOnly = true)
    public KnowledgePreviewVO preview(long id, AnalyticsQuery query) {
        KnowledgePermissions.requireAdmin();
        KnowledgeDraft draft = requireDraft(id);
        List<AnalyticsRule> rules = validatedRules(id);
        KnowledgePreviewVO result = new KnowledgePreviewVO();
        result.setRevision(draft.getRevision());
        // 固定同一次请求的精确时间，避免本周截至当前的两次试算发生漂移。
        result.setCurrent(analytics.query(query));
        query.setRangeStart(result.getCurrent().getRange().getStart());
        query.setRangeEnd(result.getCurrent().getRange().getEnd());
        result.setCandidate(analytics.previewRules(query, rules, "DRAFT-" + id + "-R" + draft.getRevision()));
        return result;
    }

    public List<AnalyticsRule> validatedRules(long id) {
        KnowledgePermissions.requireAdmin();
        List<AnalyticsRule> rules = new ArrayList<>();
        for (KnowledgeRule row : mapper.draftRules(id)) {
            AnalyticsRule rule = new AnalyticsRule();
            BeanUtils.copyProperties(row, rule);
            rules.add(rule);
        }
        try {
            validator.validate(rules);
        } catch (AnalyticsFailure failure) {
            throw AnalyticsFailure.invalid(failure.getBody().getDetail());
        }
        return rules;
    }

    private void validateTarget(long id, String type, String targetId) {
        if ("FIELD_DEFINITION".equals(type)) {
            if (analyticsMapper.fields().stream().noneMatch(field -> field.getId().equals(targetId))) {
                throw AnalyticsFailure.invalid("字段口径必须来自获准字段目录。");
            }
        } else {
            if (mapper.draftRules(id).stream().noneMatch(rule -> rule.getMetricId().equals(targetId))) {
                throw AnalyticsFailure.invalid("知识目标指标不存在，请先配置指标规则。");
            }
        }
    }

    private void revise(long id, long revision) {
        requireDraft(id);
        int updated = mapper.revise(id, revision);
        if (updated != 1) {
            throw new AnalyticsFailure(HttpStatus.CONFLICT, "草稿已更新，请重新加载后保存。");
        }
    }

    private KnowledgeDraft requireDraft(long id) {
        KnowledgeDraft draft = mapper.draft(id);
        if (draft == null) {
            throw new AnalyticsFailure(HttpStatus.NOT_FOUND, "草稿不存在。");
        }
        return draft;
    }

    private KnowledgeDraftVO view(long id) {
        KnowledgeDraftVO view = new KnowledgeDraftVO();
        BeanUtils.copyProperties(requireDraft(id), view);
        List<KnowledgeEntryVO> entries = new ArrayList<>();
        for (KnowledgeEntry row : mapper.draftEntries(id)) {
            KnowledgeEntryVO entry = new KnowledgeEntryVO();
            BeanUtils.copyProperties(row, entry);
            entries.add(entry);
        }
        List<MetricRuleDTO> rules = new ArrayList<>();
        for (KnowledgeRule row : mapper.draftRules(id)) {
            MetricRuleDTO rule = new MetricRuleDTO();
            BeanUtils.copyProperties(row, rule);
            rule.setDimensions(Arrays.asList(row.getDimensions().split(",")));
            rules.add(rule);
        }
        view.setEntries(entries);
        view.setRules(rules);
        return view;
    }

    private boolean invalidText(String value, int maximum) {
        return value == null || value.isBlank() || value.length() > maximum;
    }

    private boolean exceeds(String value, int maximum) {
        return value != null && value.length() > maximum;
    }

    private boolean isUuid(String value) {
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }
}
