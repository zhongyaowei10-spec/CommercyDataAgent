package com.commerce.dataagent.mapper.query;

import com.commerce.dataagent.domain.dto.sql.ValidatedSql;
import java.util.Map;
import org.apache.ibatis.annotations.*;
import org.apache.ibatis.session.ResultHandler;

/** 仅由独立只读会话注册，不作为应用写数据源的 Spring Mapper。 */
public interface ReadOnlyQueryMapper {
    @Select("SELECT current_database() AS database,current_user AS username,rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls OR rolinherit AS privileged FROM pg_catalog.pg_roles WHERE rolname=current_user")
    Map<String,Object> identity();

    @Select("""
        SELECT EXISTS(SELECT 1 FROM pg_catalog.pg_auth_members m JOIN pg_catalog.pg_roles r ON r.oid=m.member WHERE r.rolname=current_user)
        OR has_database_privilege(current_database(),'CREATE') OR has_database_privilege(current_database(),'TEMP')
        OR EXISTS(SELECT 1 FROM pg_catalog.pg_namespace n WHERE has_schema_privilege(n.oid,'CREATE'))
        OR EXISTS(SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
          WHERE n.nspname NOT IN ('pg_catalog','information_schema') AND c.relkind IN ('r','p','v','m','f') AND (
          has_table_privilege(c.oid,'INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
          OR has_any_column_privilege(c.oid,'INSERT,UPDATE,REFERENCES')
          OR has_table_privilege(c.oid,'SELECT WITH GRANT OPTION')
          OR (has_any_column_privilege(c.oid,'SELECT') AND (n.nspname<>#{schema} OR c.relkind<>'v' OR left(c.relname,2)<>'q_'))))
        OR EXISTS(SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
          WHERE CASE WHEN n.nspname NOT IN ('pg_catalog','information_schema') AND c.relkind='S'
          THEN has_sequence_privilege(c.oid,'SELECT,USAGE,UPDATE') ELSE false END)
        OR EXISTS(SELECT 1 FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid=p.pronamespace
          WHERE n.nspname NOT IN ('pg_catalog','information_schema') AND has_schema_privilege(n.oid,'USAGE') AND has_function_privilege(p.oid,'EXECUTE'))
        """)
    boolean unsafePrivileges(@Param("schema") String schema);

    @Select("SELECT set_config('search_path',#{path},true),set_config('statement_timeout',#{timeout},true),set_config('lock_timeout',#{timeout},true),set_config('TimeZone','UTC',true)")
    Map<String,Object> settings(@Param("path") String path,@Param("timeout") String timeout);

    @SelectProvider(type=ReadOnlyQuerySql.class, method="select")
    @ResultType(Map.class)
    @Options(fetchSize=200,timeout=5,useCache=false,flushCache=Options.FlushCachePolicy.TRUE)
    void query(@Param("query") ValidatedSql query, ResultHandler<Map<String,Object>> handler);
}
