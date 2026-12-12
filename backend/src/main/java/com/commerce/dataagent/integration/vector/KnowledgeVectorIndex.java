package com.commerce.dataagent.integration.vector;

import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.milvus.client.MilvusServiceClient;
import io.milvus.grpc.MutationResult;
import io.milvus.param.dml.InsertParam;
import io.milvus.param.dml.UpsertParam;
import io.milvus.param.IndexType;
import io.milvus.param.MetricType;
import io.milvus.param.R;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.milvus.MilvusVectorStore;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 封装 Milvus 知识索引写入、版本过滤与候选检索。 */
@Component
@org.springframework.context.annotation.Primary
public class KnowledgeVectorIndex {
    private final MilvusServiceClient client;
    private final KnowledgeEmbeddingModel embedding;
    private MilvusVectorStore store;

    public KnowledgeVectorIndex(MilvusServiceClient client, KnowledgeEmbeddingModel embedding) {
        this.client = client;
        this.embedding = embedding;
    }

    public String modelId() {
        return embedding.modelId();
    }

    public int dimensions() {
        return embedding.dimensions();
    }

    public String collectionName() {
        String identity = modelId() + ":" + dimensions();
        return "commerce_knowledge_" + UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
    }

    public void build(KnowledgeBuildPO build, List<KnowledgeEntry> entries) {
        if (!modelId().equals(build.getModelId()) || dimensions() != build.getDimensions()
                || !collectionName().equals(build.getCollectionName())) {
            throw new IllegalStateException("候选的 Embedding 配置已变化，须恢复原配置后重试。");
        }
        MilvusVectorStore vectorStore = store();
        // 使用 upsert 保证崩溃重试后同一候选和条目只有一个有效主键。
        for (int start = 0; start < entries.size(); start += 20) {
            List<KnowledgeEntry> batch = entries.subList(start, Math.min(start + 20, entries.size()));
            upsert(build.getVersion(), batch);
        }
        for (KnowledgeEntry entry : entries) {
            FilterExpressionBuilder filters = new FilterExpressionBuilder();
            Filter.Expression exact = filters.and(filters.eq("releaseVersion", build.getVersion()),
                    filters.eq("entryId", entry.getEntryId())).build();
            List<Document> found = vectorStore.similaritySearch(SearchRequest.builder()
                    .query(entry.getTitle()).topK(1).similarityThreshold(0).filterExpression(exact).build());
            if (found == null || found.isEmpty()) {
                throw new IllegalStateException("候选向量暂不可检索，请稍后重试。");
            }
        }
    }

    public List<KnowledgeSearchVO> search(KnowledgeBuildPO build, String question, String type) {
        return search(build, question, type, 200);
    }

    public List<KnowledgeSearchVO> search(KnowledgeBuildPO build, String question, String type, int limit) {
        if (limit < 1 || limit > 200) {
            throw new IllegalArgumentException("知识召回数量须为 1 至 200。");
        }
        if (!modelId().equals(build.getModelId()) || dimensions() != build.getDimensions()
                || !collectionName().equals(build.getCollectionName())) {
            throw new AnalyticsFailure(HttpStatus.CONFLICT, "当前 Embedding 配置与候选不一致，请恢复该候选的模型配置后检索。");
        }
        FilterExpressionBuilder filters = new FilterExpressionBuilder();
        Filter.Expression condition;
        if (type == null || type.isBlank()) {
            condition = filters.and(filters.eq("releaseVersion", build.getVersion()),
                    filters.eq("modelId", build.getModelId())).build();
        } else {
            condition = filters.and(filters.eq("releaseVersion", build.getVersion()),
                    filters.and(filters.eq("modelId", build.getModelId()), filters.eq("knowledgeType", type))).build();
        }
        List<Document> documents = store().similaritySearch(SearchRequest.builder().query(question)
                .topK(limit).similarityThreshold(0).filterExpression(condition).build());
        List<KnowledgeSearchVO> result = new ArrayList<>();
        if (documents == null) {
            return result;
        }
        for (Document document : documents) {
            Map<String, Object> metadata = document.getMetadata();
            KnowledgeSearchVO item = new KnowledgeSearchVO();
            item.setEntryId(String.valueOf(metadata.get("entryId")));
            item.setKnowledgeType(String.valueOf(metadata.get("knowledgeType")));
            item.setTitle(String.valueOf(metadata.get("title")));
            item.setBody(document.getText());
            item.setTargetId(String.valueOf(metadata.get("targetId")));
            item.setVersion(String.valueOf(metadata.get("releaseVersion")));
            item.setScore(document.getScore());
            result.add(item);
        }
        return result;
    }

    private void upsert(String version, List<KnowledgeEntry> entries) {
        List<String> ids = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        List<JsonObject> metadata = new ArrayList<>();
        List<List<Float>> vectors = new ArrayList<>();
        for (KnowledgeEntry entry : entries) {
            ids.add(documentId(version, entry.getEntryId()));
            texts.add(entry.getTitle() + "\n" + entry.getBody());
            JsonObject value = new Gson().toJsonTree(Map.of(
                    "entryId", entry.getEntryId(), "releaseVersion", version, "modelId", modelId(),
                    "knowledgeType", entry.getKnowledgeType(), "title", entry.getTitle(), "targetId", entry.getTargetId())).getAsJsonObject();
            metadata.add(value);
        }
        List<float[]> embedded = embedding.embed(texts);
        if (embedded.size() != texts.size()) {
            throw new IllegalStateException("Embedding 向量数量与候选条目不一致。");
        }
        for (float[] vector : embedded) {
            if (vector.length != dimensions()) {
                throw new IllegalStateException("Embedding 维度与候选不一致。");
            }
            List<Float> values = new ArrayList<>();
            for (float number : vector) {
                values.add(number);
            }
            vectors.add(values);
        }
        UpsertParam request = UpsertParam.newBuilder().withCollectionName(collectionName()).withFields(List.of(
                new InsertParam.Field("doc_id", ids), new InsertParam.Field("content", texts),
                new InsertParam.Field("metadata", metadata), new InsertParam.Field("embedding", vectors))).build();
        R<MutationResult> response = client.upsert(request);
        if (response.getStatus() != R.Status.Success.getCode()) {
            throw new IllegalStateException("Milvus 写入失败，请检查服务后重试。");
        }
    }

    public static String documentId(String version, String entryId) {
        return UUID.nameUUIDFromBytes((version + ":" + entryId).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private synchronized MilvusVectorStore store() {
        if (store == null) {
            MilvusVectorStore candidate = MilvusVectorStore.builder(client, embedding).collectionName(collectionName())
                    .embeddingDimension(dimensions()).indexType(IndexType.FLAT).metricType(MetricType.COSINE)
                    .initializeSchema(true).build();
            try {
                candidate.afterPropertiesSet();
            } catch (Exception failure) {
                if (failure instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException("Milvus 集合初始化失败。", failure);
            }
            store = candidate;
        }
        return store;
    }
}
