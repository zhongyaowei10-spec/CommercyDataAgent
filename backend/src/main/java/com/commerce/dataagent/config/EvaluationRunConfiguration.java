package com.commerce.dataagent.config;

import com.commerce.dataagent.integration.evaluation.EvaluationRunProperties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 评测任务有限执行器，默认并发1，不引入无界队列或异步重试。 */
@Configuration(proxyBeanMethods = false)
public class EvaluationRunConfiguration {
    @Bean(name = "evaluationRunExecutor", destroyMethod = "shutdownNow")
    public ExecutorService evaluationRunExecutor(EvaluationRunProperties properties) {
        int concurrency = properties.checkedConcurrency();
        AtomicInteger index = new AtomicInteger();
        return Executors.newFixedThreadPool(concurrency, runnable -> {
            Thread thread = new Thread(runnable, "evaluation-run-" + index.incrementAndGet());
            thread.setDaemon(false);
            return thread;
        });
    }
}
