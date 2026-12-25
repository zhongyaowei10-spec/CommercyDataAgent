package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.integration.vector.SqlSchemaVectorIndex;
import com.commerce.dataagent.mapper.SqlCatalogMapper;
import com.commerce.dataagent.mapper.SqlIndexMapper;
import com.commerce.dataagent.security.KnowledgePermissions;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationEvidenceRecorder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.stereotype.Service;

/** SQL目录独立索引，构建状态与版本身份持久化，普通问数不隐式构建。 */
@Service
public class SqlIndexService {
    private final SqlCatalogService catalog;
    private final SqlCatalogMapper metadata;
    private final SqlIndexMapper mapper;
    private final SqlSchemaVectorIndex vectors;
    public SqlIndexService(SqlCatalogService catalog,SqlCatalogMapper metadata,SqlIndexMapper mapper,SqlSchemaVectorIndex vectors) {
        this.catalog=catalog;this.metadata=metadata;this.mapper=mapper;this.vectors=vectors;
    }
    public String spaceId() { return vectors.spaceId(); }

    /** 目录索引准备：管理员验证物理目录后取得构建租约，构建独立 SQL 检索空间并登记成功或失败状态。 */
    public void prepare(String rule) {
        KnowledgePermissions.requireAdmin();
        SqlCatalogSnapshot snapshot=catalog.snapshot(rule); catalog.verifyPhysical(snapshot);
        KnowledgeBuildPO build=build(snapshot);
        if (ready(snapshot)) { return; }
        mapper.register(snapshot.version(),rule,vectors.modelId(),vectors.dimensions(),vectors.spaceId(),build.getVersion());
        String token=UUID.randomUUID().toString();
        if (mapper.claim(build.getVersion(),vectors.modelId(),vectors.dimensions(),token,vectors.spaceId())!=1) { throw new IllegalStateException("目录索引正在构建，请稍后重试。"); }
        try {
            vectors.build(build,entries(snapshot));
            if (mapper.complete(build.getVersion(),token,"INDEXED",null)!=1) { throw new IllegalStateException("目录索引构建租约失效。"); }
        } catch (RuntimeException failure) {
            mapper.complete(build.getVersion(),token,"FAILED","INDEX_UNAVAILABLE"); throw failure;
        }
    }
    /** 索引状态读取：按目录、规则、模型及维度核对持久索引身份，不自动触发重建。 */
    public boolean ready(SqlCatalogSnapshot snapshot) {
        Map<String,Object> index=mapper.index(snapshot.version(),snapshot.ruleVersion(),vectors.modelId(),vectors.dimensions(),vectors.spaceId());
        return index!=null && "INDEXED".equals(index.get("status")) && vectors.spaceId().equals(index.get("space_id"));
    }
    /** 发布短事务复核结构向量完整性，不进行远程 Embedding。 */
    public void verifyIntegrity(SqlCatalogSnapshot snapshot) {
        if (!ready(snapshot)) { throw new IllegalStateException("SQL目录索引尚未准备。"); }
        vectors.verifyIntegrity(build(snapshot), entries(snapshot));
    }
    /** 目录知识召回：仅接收当前版本且属于授权目录的命中，返回候选表与关联的知识上下文。 */
    public List<KnowledgeEntry> recall(SqlCatalogSnapshot snapshot,String question) {
        return recall(snapshot, question, null);
    }

    public List<KnowledgeEntry> recall(SqlCatalogSnapshot snapshot, String question, EvaluationRunContext evaluation) {
        try {
            return recallInternal(snapshot,question,evaluation);
        } catch (RuntimeException unavailable) {
            EvaluationEvidenceRecorder.failure(evaluation,"SCHEMA","INITIAL",question,evaluation == null ? 8 : evaluation.getTopK());
            throw unavailable;
        }
    }

    private List<KnowledgeEntry> recallInternal(SqlCatalogSnapshot snapshot,String question,EvaluationRunContext evaluation) {
        if (!ready(snapshot)) { throw new IllegalStateException("SQL目录索引尚未准备。"); }
        if (evaluation != null && (!evaluation.getSchemaVersion().equals(snapshot.version())
                || !evaluation.getRuleVersion().equals(snapshot.ruleVersion())
                || !evaluation.getEmbeddingId().equals(vectors.modelId())
                || evaluation.getEmbeddingDimensions() != vectors.dimensions()
                || !evaluation.getSchemaSpaceId().equals(vectors.spaceId()))) {
            throw new IllegalStateException("评测结构索引身份已变化。");
        }
        Map<String,KnowledgeEntry> allowed=new LinkedHashMap<>();
        for (KnowledgeEntry entry:entries(snapshot)) { allowed.put(entry.getEntryId(),entry); }
        List<KnowledgeEntry> result=new ArrayList<>();
        KnowledgeBuildPO build=build(snapshot);
        int k = evaluation == null ? 8 : evaluation.getTopK();
        List<KnowledgeSearchVO> raw = vectors.search(build, question, null, k);
        if (evaluation != null) {
            return EvaluationEvidenceRecorder.search(evaluation, "SCHEMA", "INITIAL", question, k, build.getVersion(), raw, allowed);
        }
        for (KnowledgeSearchVO found:raw) {
            if (build.getVersion().equals(found.getVersion()) && allowed.containsKey(found.getEntryId())) { result.add(allowed.get(found.getEntryId())); }
        }
        return result;
    }
    /** 索引文档组装：把已发布表定义和关联定义转换为知识条目，不读取业务行或评测答案。 */
    public List<KnowledgeEntry> entries(SqlCatalogSnapshot snapshot) {
        List<KnowledgeEntry> result=new ArrayList<>();
        for (Map<String,Object> t:metadata.tables(snapshot.version())) {
            String table=(String)t.get("physical_table");
            result.add(entry(snapshot,table,"TABLE_DEFINITION",table,t.get("description")+"；列类型 "+snapshot.types().get(table)));
        }
        int i=0;
        for (SqlRelation r:snapshot.relations()) {
            result.add(entry(snapshot,"REL-"+(++i),"RELATION_DEFINITION",r.sourceTable()+"关联"+r.targetTable(),r.toString()+"；一对多关联先聚合，避免金额重复。"));
        }
        return result;
    }
    /** 目录条目组装：为同版目录对象生成稳定身份及说明，供索引构建和召回核对。 */
    private KnowledgeEntry entry(SqlCatalogSnapshot s,String id,String type,String title,String body) {
        KnowledgeEntry e=new KnowledgeEntry();e.setEntryId(uuid(s.ruleVersion()+":"+s.version()+":"+id));
        e.setKnowledgeType(type);e.setTargetId(id);e.setTitle(title);e.setBody(body);return e;
    }
    /** 索引身份组装：固定目录、规则、Embedding 模型和维度的组合，供适配器定位持久检索空间。 */
    private KnowledgeBuildPO build(SqlCatalogSnapshot s) {
        KnowledgeBuildPO b=new KnowledgeBuildPO();b.setVersion(uuid(s.ruleVersion()+":"+s.version()));b.setModelId(vectors.modelId());
        b.setDimensions(vectors.dimensions());b.setSpaceId(vectors.spaceId());b.setStatus("INDEXED");return b;
    }
    /** 稳定身份计算：相同版本和目录对象始终得到相同标识，避免重复构建产生不同条目身份。 */
    private String uuid(String value) { return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString(); }
}
