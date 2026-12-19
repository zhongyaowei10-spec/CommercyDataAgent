package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.evaluation.*;
import com.commerce.dataagent.domain.rule.evaluation.*;
import com.commerce.dataagent.domain.vo.evaluation.*;
import com.commerce.dataagent.exception.EvaluationFailure;
import com.commerce.dataagent.mapper.evaluation.*;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 管理员维护评测草稿，版本行锁与摘要前置条件保护审核结果和并发修改。 */
@Service
public class EvaluationDatasetService {
    private final EvaluationDatasetMapper datasets;
    private final EvaluationDatasetVersionMapper versions;
    private final EvaluationCaseMapper cases;
    private final EvaluationDatasetRules rules = new EvaluationDatasetRules();
    private final EvaluationContentHash hashes = new EvaluationContentHash();
    private final JsonMapper json = JsonMapper.builder().build();

    public EvaluationDatasetService(EvaluationDatasetMapper datasets, EvaluationDatasetVersionMapper versions,
                                    EvaluationCaseMapper cases) {
        this.datasets = datasets;
        this.versions = versions;
        this.cases = cases;
    }

    public List<EvaluationDatasetVO> list(int limit, int offset) {
        KnowledgePermissions.requireAdmin();
        check(limit >= 1 && limit <= 100 && offset >= 0 && offset <= 100000, "pagination", "分页范围无效。");
        List<EvaluationDatasetVO> result = new ArrayList<>();
        for (EvaluationDataset entity : datasets.list(limit, offset)) {
            EvaluationDatasetVO view = new EvaluationDatasetVO();
            view.setId(entity.getId()); view.setName(entity.getName()); view.setCreatedBy(entity.getCreatedBy());
            result.add(view);
        }
        return result;
    }

    @Transactional
    public EvaluationVersionVO create(EvaluationDatasetRequest request) {
        String owner = KnowledgePermissions.requireAdmin();
        check(request != null && request.getName() != null && !request.getName().isBlank()
                && request.getName().length() <= 120, "name", "名称须为1至120字符。");
        metadata(request.getRuleVersion(), request.getChangeReason());
        EvaluationDataset dataset = new EvaluationDataset();
        dataset.setName(request.getName()); dataset.setCreatedBy(owner);
        datasets.insert(dataset);
        EvaluationDatasetVersion version = draft(dataset.getId(), 1, null, request.getRuleVersion(), request.getChangeReason());
        versions.insert(version);
        return view(version, List.of());
    }

    @Transactional(readOnly = true)
    public List<EvaluationVersionVO> versions(long datasetId) {
        KnowledgePermissions.requireAdmin();
        if (datasets.findById(datasetId) == null) {
            throw EvaluationFailure.missing();
        }
        List<EvaluationVersionVO> result = new ArrayList<>();
        for (EvaluationDatasetVersion version : versions.list(datasetId)) {
            result.add(view(version, null));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public EvaluationVersionVO read(long id) {
        KnowledgePermissions.requireAdmin();
        return view(requireVersion(id), cases.list(id));
    }

    @Transactional(readOnly = true)
    public EvaluationValidationVO validate(long id) {
        KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion version = requireVersion(id);
        List<EvaluationValidationIssue> issues = rules.validate(requests(cases.list(id)), version.getRuleVersion(), true);
        return new EvaluationValidationVO(issues.isEmpty(), issues);
    }

    @Transactional(readOnly = true)
    public EvaluationValidationVO preflight(long id, EvaluationImportRequest request) {
        KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion version = requireVersion(id);
        draftOnly(version);
        expected(version, request == null ? null : request.getExpectedHash());
        List<EvaluationValidationIssue> issues = importIssues(version, request);
        return new EvaluationValidationVO(issues.isEmpty(), issues);
    }

    @Transactional
    public EvaluationVersionVO importCases(long id, EvaluationImportRequest request) {
        KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion version = lockedDraft(id, request == null ? null : request.getExpectedHash());
        reject(importIssues(version, request));
        for (EvaluationCaseRequest sample : request.getCases()) {
            cases.insert(entity(id, sample));
        }
        refresh(version);
        return view(version, cases.list(id));
    }

    @Transactional
    public EvaluationVersionVO saveCase(long id, String key, EvaluationCaseMutationRequest request) {
        KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion version = lockedDraft(id, request == null ? null : request.getExpectedHash());
        EvaluationCaseRequest sample = request.getSample();
        check(sample != null && Objects.equals(key, sample.getCaseKey()), "caseKey", "路径与样本标识必须一致。");
        reject(rules.validate(List.of(sample), version.getRuleVersion(), false));
        EvaluationCase existing = cases.find(id, key);
        if (existing == null) {
            check(cases.list(id).size() < 500, "cases", "最多500条样本。");
            cases.insert(entity(id, sample));
        } else {
            check(existing.getCaseKey().equals(key), "caseKey", "不得通过大小写修改稳定样本标识。");
            requireChanged(cases.updateDraft(entity(id, sample)));
        }
        refresh(version);
        return view(version, cases.list(id));
    }

    @Transactional
    public EvaluationVersionVO deleteCase(long id, String key, String expectedHash) {
        KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion version = lockedDraft(id, expectedHash);
        try {
            if (cases.deleteCase(id, key) != 1) {
                throw EvaluationFailure.missing();
            }
        } catch (org.springframework.dao.DataIntegrityViolationException referenced) {
            throw EvaluationFailure.conflict();
        }
        refresh(version);
        return view(version, cases.list(id));
    }

    @Transactional
    public void deleteDraft(long id, String expectedHash) {
        KnowledgePermissions.requireAdmin();
        lockedDraft(id, expectedHash);
        try {
            cases.deleteDraftCases(id);
            requireChanged(versions.deleteDraft(id, expectedHash));
        } catch (org.springframework.dao.DataIntegrityViolationException referenced) {
            throw EvaluationFailure.conflict();
        }
    }

    @Transactional
    public EvaluationVersionVO publish(long id, EvaluationVersionActionRequest request) {
        String reviewer = KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion version = lockedDraft(id, request == null ? null : request.getExpectedHash());
        List<EvaluationCase> samples = cases.list(id);
        List<EvaluationCaseRequest> definitions = requests(samples);
        reject(rules.validate(definitions, version.getRuleVersion(), true));
        String actualHash = hashes.compute(version.getRuleVersion(), version.getChangeReason(), definitions);
        if (!actualHash.equals(version.getContentHash())) {
            throw EvaluationFailure.conflict();
        }
        Instant now = Instant.now();
        requireChanged(versions.publish(id, version.getContentHash(), reviewer, now));
        version.setStatus("PUBLISHED"); version.setReviewedBy(reviewer); version.setReviewedAt(now);
        return view(version, samples);
    }

    @Transactional
    public EvaluationVersionVO copy(long sourceId, EvaluationVersionActionRequest request) {
        KnowledgePermissions.requireAdmin();
        EvaluationDatasetVersion observed = requireVersion(sourceId);
        // 同一数据集的版本号分配先锁目录，所有复制遵循同一锁顺序。
        if (datasets.lock(observed.getDatasetId()) == null) {
            throw EvaluationFailure.missing();
        }
        EvaluationDatasetVersion source = versions.lock(sourceId);
        if (source == null) {
            throw EvaluationFailure.missing();
        }
        expected(source, request == null ? null : request.getExpectedHash());
        metadata(request.getRuleVersion(), request.getChangeReason());
        List<EvaluationCase> originals = cases.list(sourceId);
        EvaluationDatasetVersion target = draft(source.getDatasetId(), versions.nextVersion(source.getDatasetId()),
                sourceId, request.getRuleVersion(), request.getChangeReason());
        List<EvaluationCaseRequest> copies = requests(originals);
        boolean changed = !source.getRuleVersion().equals(target.getRuleVersion());
        if (changed) {
            for (EvaluationCaseRequest sample : copies) {
                tools.jackson.databind.node.ObjectNode definition = (tools.jackson.databind.node.ObjectNode) sample.getDefinition();
                // 保留旧标准供管理员逐项审核，不能自动把旧金额宣称为新口径答案。
                List<String> review = new ArrayList<>();
                for (tools.jackson.databind.JsonNode reason : definition.path("reviewRequired")) {
                    review.add(reason.asText());
                }
                if (!review.contains("RULE_VERSION_CHANGED")) {
                    review.add("RULE_VERSION_CHANGED");
                }
                definition.set("reviewRequired", json.valueToTree(review));
            }
        }
        target.setContentHash(hashes.compute(target.getRuleVersion(), target.getChangeReason(), copies));
        versions.insert(target);
        for (EvaluationCaseRequest sample : copies) {
            cases.insert(entity(target.getId(), sample));
        }
        return view(target, cases.list(target.getId()));
    }

    private List<EvaluationValidationIssue> importIssues(EvaluationDatasetVersion version, EvaluationImportRequest request) {
        List<EvaluationCaseRequest> incoming = request == null ? null : request.getCases();
        List<EvaluationValidationIssue> issues = new ArrayList<>(rules.validate(incoming, version.getRuleVersion(), false));
        if (incoming == null || incoming.size() > 500) {
            return issues;
        }
        List<EvaluationCase> existing = cases.list(version.getId());
        if (incoming.isEmpty() || existing.size() + incoming.size() > 500) {
            issues.add(new EvaluationValidationIssue("cases", "SIZE", "导入须包含样本且合计最多500条。"));
        }
        Set<String> keys = new HashSet<>();
        for (EvaluationCase sample : existing) {
            keys.add(sample.getCaseKey().toLowerCase(Locale.ROOT));
        }
        long bytes = 0;
        for (int i = 0; i < incoming.size(); i++) {
            EvaluationCaseRequest sample = incoming.get(i);
            if (sample != null) {
                bytes += json.writeValueAsBytes(sample).length;
                if (sample.getCaseKey() != null && keys.contains(sample.getCaseKey().toLowerCase(Locale.ROOT))) {
                    issues.add(new EvaluationValidationIssue("cases[" + i + "].caseKey", "DUPLICATE", "已存在同标识样本，导入不覆盖。"));
                }
            }
        }
        if (bytes > 2097152) {
            issues.add(new EvaluationValidationIssue("cases", "SIZE", "导入正文超过2MiB。"));
        }
        return issues;
    }

    private void refresh(EvaluationDatasetVersion version) {
        String hash = hashes.compute(version.getRuleVersion(), version.getChangeReason(), requests(cases.list(version.getId())));
        requireChanged(versions.updateHash(version.getId(), version.getContentHash(), hash));
        version.setContentHash(hash);
    }

    private EvaluationDatasetVersion draft(long datasetId, int number, Long source, String rule, String reason) {
        EvaluationDatasetVersion version = new EvaluationDatasetVersion();
        version.setDatasetId(datasetId); version.setVersionNo(number); version.setSourceVersionId(source);
        version.setStatus("DRAFT"); version.setRuleVersion(rule); version.setChangeReason(reason);
        version.setContentHash(hashes.compute(rule, reason, List.of()));
        return version;
    }

    private EvaluationDatasetVersion requireVersion(long id) {
        EvaluationDatasetVersion version = versions.findById(id);
        if (version == null) {
            throw EvaluationFailure.missing();
        }
        return version;
    }

    private EvaluationDatasetVersion lockedDraft(long id, String hash) {
        EvaluationDatasetVersion version = versions.lock(id);
        if (version == null) {
            throw EvaluationFailure.missing();
        }
        draftOnly(version);
        expected(version, hash);
        return version;
    }

    private void draftOnly(EvaluationDatasetVersion version) {
        if (!"DRAFT".equals(version.getStatus())) {
            throw EvaluationFailure.conflict();
        }
    }

    private void expected(EvaluationDatasetVersion version, String hash) {
        if (hash == null || !hash.matches("[a-f0-9]{64}") || !hash.equals(version.getContentHash())) {
            throw EvaluationFailure.conflict();
        }
    }

    private void metadata(String rule, String reason) {
        check(rule != null && rule.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,99}"), "ruleVersion", "口径版本标识无效。");
        check(reason != null && !reason.isBlank() && reason.length() <= 1000, "changeReason", "须填写变更原因。");
    }

    private void check(boolean accepted, String path, String message) {
        if (!accepted) {
            throw EvaluationFailure.invalid(List.of(new EvaluationValidationIssue(path, "INVALID", message)));
        }
    }

    private void reject(List<EvaluationValidationIssue> issues) {
        if (!issues.isEmpty()) {
            throw EvaluationFailure.invalid(issues);
        }
    }

    private void requireChanged(int count) {
        if (count != 1) {
            throw EvaluationFailure.conflict();
        }
    }

    private EvaluationCase entity(long versionId, EvaluationCaseRequest request) {
        EvaluationCase entity = new EvaluationCase();
        entity.setDatasetVersionId(versionId); entity.setCaseKey(request.getCaseKey()); entity.setQuestion(request.getQuestion());
        entity.setExpectedBehavior(request.getExpectedBehavior()); entity.setSplit(request.getSplit());
        entity.setDefinitionJson(json.writeValueAsString(request.getDefinition()));
        return entity;
    }

    private List<EvaluationCaseRequest> requests(List<EvaluationCase> entities) {
        List<EvaluationCaseRequest> result = new ArrayList<>();
        for (EvaluationCase entity : entities) {
            EvaluationCaseRequest request = new EvaluationCaseRequest();
            request.setCaseKey(entity.getCaseKey()); request.setQuestion(entity.getQuestion());
            request.setExpectedBehavior(entity.getExpectedBehavior()); request.setSplit(entity.getSplit());
            request.setDefinition(json.readTree(entity.getDefinitionJson()));
            result.add(request);
        }
        return result;
    }

    private EvaluationVersionVO view(EvaluationDatasetVersion version, List<EvaluationCase> samples) {
        EvaluationVersionVO view = new EvaluationVersionVO();
        view.setId(version.getId()); view.setDatasetId(version.getDatasetId()); view.setVersionNo(version.getVersionNo());
        view.setSourceVersionId(version.getSourceVersionId()); view.setStatus(version.getStatus());
        view.setRuleVersion(version.getRuleVersion()); view.setContentHash(version.getContentHash());
        view.setChangeReason(version.getChangeReason()); view.setReviewedBy(version.getReviewedBy()); view.setReviewedAt(version.getReviewedAt());
        if (samples != null) {
            List<EvaluationCaseVO> views = new ArrayList<>();
            for (EvaluationCase entity : samples) {
                EvaluationCaseVO sample = new EvaluationCaseVO();
                sample.setCaseKey(entity.getCaseKey()); sample.setQuestion(entity.getQuestion());
                sample.setExpectedBehavior(entity.getExpectedBehavior()); sample.setSplit(entity.getSplit());
                sample.setDefinition(json.readTree(entity.getDefinitionJson()));
                views.add(sample);
            }
            view.setCases(views);
        }
        return view;
    }
}
