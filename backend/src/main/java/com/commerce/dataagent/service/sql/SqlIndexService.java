package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.integration.vector.SqlSchemaVectorIndex;
import com.commerce.dataagent.mapper.SqlCatalogMapper;
import com.commerce.dataagent.mapper.SqlIndexMapper;
import com.commerce.dataagent.security.KnowledgePermissions;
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
    public void prepare(String rule) {
        KnowledgePermissions.requireAdmin();
        SqlCatalogSnapshot snapshot=catalog.snapshot(rule); catalog.verifyPhysical(snapshot);
        KnowledgeBuildPO build=build(snapshot);
        if (ready(snapshot)) { return; }
        mapper.register(snapshot.version(),rule,vectors.modelId(),vectors.dimensions(),vectors.collectionName(),build.getVersion());
        String token=UUID.randomUUID().toString();
        if (mapper.claim(build.getVersion(),vectors.modelId(),vectors.dimensions(),token)!=1) { throw new IllegalStateException("目录索引正在构建，请稍后重试。"); }
        try {
            vectors.build(build,entries(snapshot));
            if (mapper.complete(build.getVersion(),token,"INDEXED",null)!=1) { throw new IllegalStateException("目录索引构建租约失效。"); }
        } catch (RuntimeException failure) {
            mapper.complete(build.getVersion(),token,"FAILED","INDEX_UNAVAILABLE"); throw failure;
        }
    }
    public boolean ready(SqlCatalogSnapshot snapshot) {
        Map<String,Object> index=mapper.index(snapshot.version(),snapshot.ruleVersion(),vectors.modelId(),vectors.dimensions());
        return index!=null && "INDEXED".equals(index.get("status")) && vectors.collectionName().equals(index.get("collection_name"));
    }
    public List<KnowledgeEntry> recall(SqlCatalogSnapshot snapshot,String question) {
        if (!ready(snapshot)) { throw new IllegalStateException("SQL目录索引尚未准备。"); }
        Map<String,KnowledgeEntry> allowed=new LinkedHashMap<>();
        for (KnowledgeEntry entry:entries(snapshot)) { allowed.put(entry.getEntryId(),entry); }
        List<KnowledgeEntry> result=new ArrayList<>();
        KnowledgeBuildPO build=build(snapshot);
        for (KnowledgeSearchVO found:vectors.search(build,question,null,8)) {
            if (build.getVersion().equals(found.getVersion()) && allowed.containsKey(found.getEntryId())) { result.add(allowed.get(found.getEntryId())); }
        }
        return result;
    }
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
    private KnowledgeEntry entry(SqlCatalogSnapshot s,String id,String type,String title,String body) {
        KnowledgeEntry e=new KnowledgeEntry();e.setEntryId(uuid(s.ruleVersion()+":"+s.version()+":"+id));
        e.setKnowledgeType(type);e.setTargetId(id);e.setTitle(title);e.setBody(body);return e;
    }
    private KnowledgeBuildPO build(SqlCatalogSnapshot s) {
        KnowledgeBuildPO b=new KnowledgeBuildPO();b.setVersion(uuid(s.ruleVersion()+":"+s.version()));b.setModelId(vectors.modelId());
        b.setDimensions(vectors.dimensions());b.setCollectionName(vectors.collectionName());b.setStatus("INDEXED");return b;
    }
    private String uuid(String value) { return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString(); }
}
