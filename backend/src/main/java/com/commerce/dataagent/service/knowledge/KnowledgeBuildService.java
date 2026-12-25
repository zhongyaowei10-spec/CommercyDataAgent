package com.commerce.dataagent.service.knowledge;

import com.commerce.dataagent.domain.dto.KnowledgeSearchRequest;
import com.commerce.dataagent.domain.entity.KnowledgeDraft;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeBuildVO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.security.KnowledgePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.BeanUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 冻结知识候选并编排异步索引构建、状态持久化及重试。 */
@Service
public class KnowledgeBuildService {
    private final KnowledgeMapper mapper;
    private final KnowledgeDraftService drafts;
    private final KnowledgeVectorIndex index;
    private final AnalyticsMapper analytics;

    public KnowledgeBuildService(KnowledgeMapper mapper, KnowledgeDraftService drafts, KnowledgeVectorIndex index,
                                 AnalyticsMapper analytics) {
        this.mapper = mapper;
        this.drafts = drafts;
        this.index = index;
        this.analytics = analytics;
    }

    @Transactional
    public KnowledgeBuildVO submit(long id, long revision) {
        String username = KnowledgePermissions.requireAdmin();
        KnowledgeDraft draft = mapper.lockDraft(id);
        if (draft == null) {
            throw new AnalyticsFailure(HttpStatus.NOT_FOUND, "草稿不存在。");
        }
        KnowledgeBuildPO existing = mapper.buildForRevision(id, revision);
        if (existing != null) {
            return view(existing);
        }
        if (draft.getRevision() != revision) {
            throw new AnalyticsFailure(HttpStatus.CONFLICT, "草稿修订已变化，请重新加载后构建。");
        }
        drafts.validate(id);
        if (index.modelId().length() > 100 || index.dimensions() < 1 || index.dimensions() > 16000) {
            throw AnalyticsFailure.invalid("Embedding 模型标识或向量维度无效。");
        }
        index.registerSpace();
        String version = "K-" + UUID.randomUUID();
        mapper.createRelease(version);
        mapper.freezeRules(id, version);
        mapper.freezeEntries(id, version);
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion(version);
        build.setDraftId(id);
        build.setDraftRevision(revision);
        build.setModelId(index.modelId());
        build.setDimensions(index.dimensions());
        build.setSpaceId(index.spaceId());
        build.setContentDigest(com.commerce.dataagent.domain.rule.VectorContent.digest(mapper.releaseEntries(version)));
        mapper.createBuild(build, mapper.adminId(username));
        return view(mapper.build(version));
    }

    public KnowledgeBuildVO read(String version) {
        KnowledgePermissions.requireAdmin();
        return view(requireBuild(version));
    }

    public List<KnowledgeBuildVO> list() {
        KnowledgePermissions.requireAdmin();
        String active = analytics.activeVersion();
        List<KnowledgeBuildVO> result = new ArrayList<>();
        for (KnowledgeBuildPO build : mapper.builds()) {
            result.add(view(build, active));
        }
        return result;
    }

    @Transactional
    public KnowledgeBuildVO retry(String version) {
        KnowledgePermissions.requireAdmin();
        requireBuild(version);
        mapper.retry(version);
        return view(requireBuild(version));
    }

    public List<KnowledgeSearchVO> search(String version, KnowledgeSearchRequest request) {
        KnowledgePermissions.requireAdmin();
        KnowledgeBuildPO build = requireBuild(version);
        if (!"INDEXED".equals(build.getStatus())) {
            throw new AnalyticsFailure(HttpStatus.CONFLICT, "候选索引尚未就绪。");
        }
        String type = request.getKnowledgeType();
        if (request.getQuery() == null || request.getQuery().isBlank() || request.getQuery().length() > 1000
                || (type != null && !type.isBlank() && !KnowledgeDraftService.TYPES.contains(type))) {
            throw AnalyticsFailure.invalid("请输入 1000 字内检索内容并选择有效知识类型。");
        }
        return index.search(build, request.getQuery(), type);
    }

    /**
     * 供后台任务抢占并处理一个候选。远程构建期间不持有数据库事务，保留原有租约和重试边界。
     */
    public void processNext() {
        String version = mapper.nextBuild();
        if (version == null) {
            return;
        }
        String token = UUID.randomUUID().toString();
        int claimed = mapper.claim(version, token);
        if (claimed != 1) {
            return;
        }
        KnowledgeBuildPO build = mapper.build(version);
        try {
            List<KnowledgeEntry> entries = mapper.releaseEntries(version);
            index.build(build, entries);
            mapper.finish(version, token, "INDEXED", entries.size(), null);
        } catch (RuntimeException failure) {
            // 远程响应可能含供应商信息，持久化状态仅暴露安全原因和异常类型。
            String message = "候选索引构建失败，请检查 PostgreSQL、检索空间和 Embedding 配置后重试。类型 "
                    + failure.getClass().getSimpleName();
            mapper.finish(version, token, "FAILED", 0, message);
        }
    }

    private KnowledgeBuildPO requireBuild(String version) {
        KnowledgeBuildPO build = mapper.build(version);
        if (build == null) {
            throw new AnalyticsFailure(HttpStatus.NOT_FOUND, "候选构建不存在。");
        }
        return build;
    }

    private KnowledgeBuildVO view(KnowledgeBuildPO build) {
        return view(build, analytics.activeVersion());
    }

    private KnowledgeBuildVO view(KnowledgeBuildPO build, String active) {
        KnowledgeBuildVO view = new KnowledgeBuildVO();
        BeanUtils.copyProperties(build, view);
        view.setActive(build.getVersion() != null && build.getVersion().equals(active));
        return view;
    }
}
