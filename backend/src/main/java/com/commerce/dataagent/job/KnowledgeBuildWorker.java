package com.commerce.dataagent.job;

import com.commerce.dataagent.service.knowledge.KnowledgeBuildService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 按既定频率触发知识构建，任务抢占和结果持久化由业务服务完成。 */
@Component
public class KnowledgeBuildWorker {
    private final KnowledgeBuildService builds;

    public KnowledgeBuildWorker(KnowledgeBuildService builds) {
        this.builds = builds;
    }

    @Scheduled(fixedDelayString = "${commerce.knowledge.poll-delay:1500}")
    public void runNext() {
        builds.processNext();
    }
}
