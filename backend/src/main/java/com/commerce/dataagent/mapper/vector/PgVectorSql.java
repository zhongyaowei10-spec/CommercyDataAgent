package com.commerce.dataagent.mapper.vector;

import com.commerce.dataagent.domain.dto.VectorSpace;
import java.util.Map;

/** 表名只允许整型维度后缀，不接受外部标识符或运行期 DDL。 */
public final class PgVectorSql {
    private static final String VECTOR = "#{vector,typeHandler=com.commerce.dataagent.mapper.typehandler.PgVectorTypeHandler}";
    private static final String FILTER = " space_id=#{space.id} AND namespace=#{space.namespace} AND kind=#{space.kind} AND release_version=#{version}";
    private PgVectorSql() { }
    public static String table(int dimensions) {
        if (dimensions < 1 || dimensions > 16000) { throw new IllegalArgumentException("向量维度无效。"); }
        return "knowledge.vectors_" + dimensions;
    }
    private static String table(Map<String,Object> args) { return table(((VectorSpace) args.get("space")).dimensions()); }
    public static String upsert(Map<String,Object> args) {
        return "INSERT INTO " + table(args) + " (space_id,namespace,kind,release_version,entry_id,knowledge_type,title,body,target_id,content_digest,embedding) "
                + "VALUES(#{space.id},#{space.namespace},#{space.kind},#{version},#{entry.entryId},#{entry.knowledgeType},#{entry.title},#{entry.body},#{entry.targetId},#{digest}," + VECTOR + ") "
                + "ON CONFLICT(space_id,namespace,kind,release_version,entry_id) DO UPDATE SET knowledge_type=EXCLUDED.knowledge_type,title=EXCLUDED.title,body=EXCLUDED.body,target_id=EXCLUDED.target_id,content_digest=EXCLUDED.content_digest,embedding=EXCLUDED.embedding";
    }
    public static String search(Map<String,Object> args) {
        return "SELECT entry_id AS \"entryId\",knowledge_type AS \"knowledgeType\",title,body,target_id AS \"targetId\",release_version AS version,"
                + "embedding OPERATOR(knowledge.<=>) " + VECTOR + " AS distance,1-(embedding OPERATOR(knowledge.<=>) " + VECTOR + ") AS score,"
                + "space_id AS \"spaceId\" FROM " + table(args) + " WHERE" + FILTER
                + " AND (#{type,jdbcType=VARCHAR} IS NULL OR knowledge_type=#{type,jdbcType=VARCHAR}) ORDER BY distance,entry_id COLLATE \"C\" LIMIT #{limit}";
    }
    public static String inventory(Map<String,Object> args) {
        return "SELECT entry_id,knowledge_type,content_digest FROM " + table(args) + " WHERE" + FILTER + " ORDER BY entry_id COLLATE \"C\" LIMIT 10001";
    }
}
