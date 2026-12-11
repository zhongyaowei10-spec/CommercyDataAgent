package com.commerce.dataagent.service;

import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.util.List;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class KnowledgeBuildWorker {
    private final KnowledgeMapper mapper;
    private final KnowledgeVectorIndex index;

    public KnowledgeBuildWorker(KnowledgeMapper mapper, KnowledgeVectorIndex index) {
        this.mapper = mapper;
        this.index = index;
    }

    @Scheduled(fixedDelayString = "${commerce.knowledge.poll-delay:1500}")
    public void runNext() {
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
            String message = "候选索引构建失败，请检查 Milvus 和 Embedding 配置后重试。类型 "
                    + failure.getClass().getSimpleName();
            mapper.finish(version, token, "FAILED", 0, message);
        }
    }
}
