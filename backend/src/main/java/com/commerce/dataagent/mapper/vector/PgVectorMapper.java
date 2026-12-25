package com.commerce.dataagent.mapper.vector;

import com.commerce.dataagent.domain.dto.VectorSpace;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

/** 维度表名仅由受控 Provider 生成，所有空间、版本、正文和向量均绑定。 */
@Mapper
public interface PgVectorMapper {
    @Select("SELECT to_regclass(#{table}) IS NOT NULL") boolean prepared(String table);
    @Insert("""
        INSERT INTO knowledge.vector_spaces(space_id,backend_version,model_id,dimensions,metric,algorithm,config_digest,namespace,kind)
        VALUES(#{id},#{backendVersion},#{modelId},#{dimensions},#{metric},#{algorithm},#{configDigest},#{namespace},#{kind})
        ON CONFLICT (space_id) DO NOTHING
        """) void register(VectorSpace space);
    @Select("SELECT space_id,backend_version,model_id,dimensions,metric,algorithm,config_digest,namespace,kind FROM knowledge.vector_spaces WHERE space_id=#{id}")
    Map<String,Object> space(String id);
    @InsertProvider(type=PgVectorSql.class,method="upsert")
    void upsert(@Param("space") VectorSpace space, @Param("version") String version, @Param("entry") KnowledgeEntry entry,
                @Param("digest") String digest, @Param("vector") float[] vector);
    @SelectProvider(type=PgVectorSql.class,method="search")
    @Options(timeout=6,useCache=false)
    List<KnowledgeSearchVO> search(@Param("space") VectorSpace space, @Param("version") String version,
            @Param("type") String type, @Param("vector") float[] vector, @Param("limit") int limit);
    @SelectProvider(type=PgVectorSql.class,method="inventory")
    @Options(timeout=6,useCache=false)
    List<Map<String,Object>> inventory(@Param("space") VectorSpace space,@Param("version") String version);
}
