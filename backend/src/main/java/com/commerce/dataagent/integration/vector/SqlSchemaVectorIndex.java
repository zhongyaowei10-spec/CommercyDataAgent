package com.commerce.dataagent.integration.vector;
import com.commerce.dataagent.integration.SqlDeadline;

import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import io.milvus.client.MilvusServiceClient;
import org.springframework.stereotype.Component;

/** 独立集合避免SQL目录挤占原指标知识的TopK召回。 */
@Component
public class SqlSchemaVectorIndex extends KnowledgeVectorIndex {
    public SqlSchemaVectorIndex(MilvusServiceClient client,KnowledgeEmbeddingModel embedding) { super(client,embedding); }
    private final java.util.concurrent.ThreadPoolExecutor recalls=new java.util.concurrent.ThreadPoolExecutor(0,4,30,java.util.concurrent.TimeUnit.SECONDS,
        new java.util.concurrent.SynchronousQueue<>(),task->{ Thread t=new Thread(task,"sql-schema-recall");t.setDaemon(true);return t; });
    @Override public java.util.List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> search(
            com.commerce.dataagent.domain.po.KnowledgeBuildPO build,String question,String type,int limit) {
        java.util.concurrent.Future<java.util.List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO>> task;
        long timeout = SqlDeadline.remaining(6000);
        io.milvus.shaded.io.grpc.Context context = io.milvus.shaded.io.grpc.Context.current();
        try {
            task = recalls.submit(context.wrap(() -> super.search(build, question, type, limit)));
        }
        catch (java.util.concurrent.RejectedExecutionException busy) { throw new IllegalStateException("SQL目录召回繁忙。"); }
        try { return task.get(timeout,java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch (InterruptedException interrupted) { task.cancel(true);Thread.currentThread().interrupt();throw new IllegalStateException("SQL目录召回中断。"); }
        catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) { task.cancel(true);throw new IllegalStateException("SQL目录召回失败或超时。"); }
    }
    @jakarta.annotation.PreDestroy public void close() { recalls.shutdownNow(); }
    @Override public String collectionName() { return "sql_"+super.collectionName(); }
}
