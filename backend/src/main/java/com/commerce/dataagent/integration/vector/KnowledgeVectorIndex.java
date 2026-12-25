package com.commerce.dataagent.integration.vector;

import com.commerce.dataagent.domain.dto.VectorSpace;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.rule.VectorContent;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.exception.AnalyticsFailure;
import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import com.commerce.dataagent.mapper.vector.PgVectorMapper;
import com.commerce.dataagent.mapper.vector.PgVectorSql;
import com.commerce.dataagent.mapper.typehandler.PgVectorTypeHandler;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** pgvector 精确余弦索引；远程 Embedding 在事务外，数据库操作全部通过 MyBatis。 */
@Component
@org.springframework.context.annotation.Primary
public class KnowledgeVectorIndex {
    protected final PgVectorMapper mapper;
    private final KnowledgeEmbeddingModel embedding;
    public KnowledgeVectorIndex(PgVectorMapper mapper, KnowledgeEmbeddingModel embedding) {
        this.mapper=mapper; this.embedding=embedding;
    }
    public String modelId() { return embedding.modelId(); }
    public boolean configured() { return embedding.configured(); }
    public int dimensions() { return embedding.dimensions(); }
    protected String namespace() { return "online"; }
    protected String kind() { return "BUSINESS"; }
    public VectorSpace space() { return VectorSpace.create(modelId(),dimensions(),namespace(),kind()); }
    public String spaceId() { return space().id(); }
    public void freeze(KnowledgeBuildPO build, List<KnowledgeEntry> entries) {
        build.setModelId(modelId()); build.setDimensions(dimensions()); build.setSpaceId(spaceId());
        build.setContentDigest(VectorContent.digest(entries));
    }
    public boolean prepared() { return mapper.prepared(PgVectorSql.table(dimensions())); }
    /** 只登记已准备空间的不可变身份，不包含 DDL 或外部调用。 */
    public void registerSpace() {
        if (!prepared()) { throw new IllegalStateException("对应维度的向量表未准备。"); }
        mapper.register(space());
        verifyStoredSpace(space());
    }
    public VectorSpace describe(String id) {
        Map<String,Object> value=mapper.space(id);
        if (value==null) { return null; }
        return new VectorSpace((String)value.get("space_id"),(String)value.get("backend_version"),(String)value.get("model_id"),
                ((Number)value.get("dimensions")).intValue(),(String)value.get("metric"),(String)value.get("algorithm"),
                (String)value.get("config_digest"),(String)value.get("namespace"),(String)value.get("kind"));
    }
    private void verifyStoredSpace(VectorSpace expected) {
        if (!expected.equals(describe(expected.id()))) { throw new IllegalStateException("检索空间身份缺失或不一致。"); }
    }
    private VectorSpace verify(KnowledgeBuildPO build) {
        VectorSpace space=space();
        if (build==null || !space.modelId().equals(build.getModelId()) || space.dimensions()!=build.getDimensions()
                || !space.id().equals(build.getSpaceId())) {
            throw new AnalyticsFailure(HttpStatus.CONFLICT,"当前 Embedding 配置与冻结检索空间不一致，请恢复原配置。");
        }
        if (!mapper.prepared(PgVectorSql.table(dimensions()))) { throw new IllegalStateException("对应维度的 pgvector 空间未准备，请先使用迁移身份初始化。"); }
        return space;
    }
    public void build(KnowledgeBuildPO build,List<KnowledgeEntry> entries) {
        VectorSpace space=verify(build);
        String digest=VectorContent.digest(entries);
        if (build.getContentDigest()!=null && !digest.equals(build.getContentDigest())) { throw new IllegalStateException("冻结候选内容摘要不一致。"); }
        build.setContentDigest(digest);
        mapper.register(space);
        verifyStoredSpace(space);
        // 每批远程调用结束后独立持久化，崩溃后以相同空间、版本及 entryId 幂等恢复。
        for (int start=0;start<entries.size();start+=20) {
            List<KnowledgeEntry> batch=entries.subList(start,Math.min(start+20,entries.size()));
            List<String> texts=new ArrayList<>();
            for(KnowledgeEntry entry:batch) { texts.add(entry.getTitle()+"\n"+entry.getBody()); }
            List<float[]> vectors=embedding.embed(texts);
            if (vectors==null || vectors.size()!=batch.size()) { throw new IllegalStateException("Embedding 返回数量不一致。"); }
            verify(build);
            for(int i=0;i<batch.size();i++) {
                float[] vector=vectors.get(i); PgVectorTypeHandler.validate(vector,space.dimensions());
                KnowledgeEntry entry=batch.get(i);
                mapper.upsert(space,build.getVersion(),entry,VectorContent.entry(entry),vector);
            }
        }
        verifyIntegrity(build,entries);
    }
    /** 发布前精确核对每个条目的摘要及总数，不能用少量代表问法掩盖缺向量。 */
    public void verifyIntegrity(KnowledgeBuildPO build,List<KnowledgeEntry> entries) {
        VectorSpace space=verify(build);
        verifyStoredSpace(space);
        String digest=VectorContent.digest(entries);
        if (build.getContentDigest()!=null && !digest.equals(build.getContentDigest())) { throw new IllegalStateException("冻结候选内容摘要不一致。"); }
        Map<String,String> expected=new HashMap<>();
        for(KnowledgeEntry entry:entries) { expected.put(entry.getEntryId(),VectorContent.entry(entry)); }
        List<Map<String,Object>> rows=mapper.inventory(space,build.getVersion());
        if(rows.size()!=expected.size()) { throw new IllegalStateException("候选向量数量不完整。"); }
        for(Map<String,Object> row:rows) {
            if(!Objects.equals(expected.get(row.get("entry_id")),row.get("content_digest"))) { throw new IllegalStateException("候选向量内容摘要不一致。"); }
        }
    }
    public List<KnowledgeSearchVO> search(KnowledgeBuildPO build,String question,String type) { return search(build,question,type,200); }
    public List<KnowledgeSearchVO> search(KnowledgeBuildPO build,String question,String type,int limit) {
        if(limit<1 || limit>200 || question==null || question.isBlank() || question.length()>1000) { throw new IllegalArgumentException("检索参数无效。"); }
        VectorSpace space=verify(build);
        verifyStoredSpace(space);
        float[] query=embedding.embed(question); PgVectorTypeHandler.validate(query,space.dimensions());
        return mapper.search(space,build.getVersion(),type==null||type.isBlank()?null:type,query,limit);
    }
    public static String documentId(String version,String entryId) { return UUID.nameUUIDFromBytes((version+":"+entryId).getBytes(StandardCharsets.UTF_8)).toString(); }
}
