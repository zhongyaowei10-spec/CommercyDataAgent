package com.commerce.dataagent.mapper.evaluation;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

/** 只在注册的隔离 MyBatis 会话中使用。 */
public interface EvaluationBaselineFactsMapper {
    @Select("SELECT current_database()") String database();
    @Select("SELECT inet_server_addr()::text || ':' || inet_server_port()::text") String serverUuid();
    @Select("SELECT c.relname AS name,pg_catalog.pg_get_viewdef(c.oid,true) AS definition,(SELECT string_agg(DISTINCT ns.nspname||'.'||src.relname,',') FROM pg_catalog.pg_rewrite rw JOIN pg_catalog.pg_depend d ON d.objid=rw.oid AND d.classid='pg_rewrite'::regclass AND d.refclassid='pg_class'::regclass JOIN pg_catalog.pg_class src ON src.oid=d.refobjid JOIN pg_catalog.pg_namespace ns ON ns.oid=src.relnamespace WHERE rw.ev_class=c.oid AND src.oid<>c.oid) AS sources FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname=#{schema} AND c.relkind='v' ORDER BY c.relname LIMIT 200")
    List<Map<String,Object>> views(String schema);

    @Select("SELECT descriptor FROM evaluation_facts.evaluation_dataset_manifest WHERE singleton_id=1")
    String manifest();

    @Select("SELECT EXISTS(SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname='evaluation_facts' AND c.relkind='r' AND (has_table_privilege(current_user,c.oid,'INSERT,UPDATE,DELETE,TRUNCATE') OR has_table_privilege('commerce_facts',c.oid,'INSERT,UPDATE,DELETE,TRUNCATE'))) ")
    boolean factsWritable();
    @Select("SELECT current_user") String username();
    @Select("SELECT current_setting('server_version')") String engineVersion();

    @SelectProvider(type=EvaluationSnapshotSql.class, method="select")
    List<Map<String,Object>> facts(@Param("table") String table, @Param("columns") List<String> columns);
}
