package com.commerce.dataagent.integration.vector;

import com.commerce.dataagent.integration.embedding.KnowledgeEmbeddingModel;
import com.commerce.dataagent.mapper.vector.PgVectorMapper;
import org.springframework.stereotype.Component;

/** 结构目录以独立空间类型隔离，不挤占业务知识召回。 */
@Component
public class SqlSchemaVectorIndex extends KnowledgeVectorIndex {
    public SqlSchemaVectorIndex(PgVectorMapper mapper,KnowledgeEmbeddingModel embedding) { super(mapper,embedding); }
    @Override protected String kind() { return "SCHEMA"; }
    /** 顺序召回沿用原六秒上限，Embedding 与 MyBatis 共用单调预算。 */
    @Override public java.util.List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> search(
            com.commerce.dataagent.domain.po.KnowledgeBuildPO build,String question,String type,int limit) {
        try (com.commerce.dataagent.integration.SqlDeadline ignored=com.commerce.dataagent.integration.SqlDeadline.open(6000)) {
            java.util.List<com.commerce.dataagent.domain.vo.KnowledgeSearchVO> found=super.search(build,question,type,limit);
            com.commerce.dataagent.integration.SqlDeadline.remaining(6000);
            return found;
        }
    }
}
