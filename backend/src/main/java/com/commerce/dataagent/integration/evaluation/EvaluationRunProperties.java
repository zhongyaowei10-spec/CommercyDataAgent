package com.commerce.dataagent.integration.evaluation;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 后台评测任务的开关、有限并发与租约配置。 */
@Component
@ConfigurationProperties("commerce.evaluation.runs")
@Getter
@Setter
public class EvaluationRunProperties {
    /** 停用后不再创建或重试任务，也不执行新任务；既有标准、任务记录与报告保留。 */
    private boolean enabled = true;
    /** 同时执行的评测任务数，首版默认 1。 */
    private int concurrency = 1;
    /** 运行中任务租约秒数；续租在每道样本和评分前后执行。 */
    private int leaseSeconds = 300;

    public int checkedConcurrency() {
        if (concurrency < 1 || concurrency > 4) {
            throw new IllegalArgumentException("评测任务并发须为1至4。");
        }
        return concurrency;
    }

    public int checkedLeaseSeconds() {
        if (leaseSeconds < 5 || leaseSeconds > 3600) {
            throw new IllegalArgumentException("评测租约须为5至3600秒。");
        }
        return leaseSeconds;
    }
}
