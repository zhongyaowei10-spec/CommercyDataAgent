package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot;
import com.commerce.dataagent.domain.dto.sql.SqlRelation;
import com.commerce.dataagent.domain.dto.sql.SqlToolRequest;
import com.commerce.dataagent.domain.rule.sql.SqlToolPolicy;
import com.commerce.dataagent.mapper.SqlCatalogMapper;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** 精确表列与关联从已发布快照加载，向量结果不能增加授权范围。 */
@Service
public class SqlCatalogService {
    private final SqlCatalogMapper mapper;
    private final JsonMapper json=JsonMapper.builder().build();
    public SqlCatalogService(SqlCatalogMapper mapper) { this.mapper=mapper; }
    /** 目录上下文读取：按固定规则版本加载不可变表列、类型及关联快照，不允许向量结果扩大授权范围。 */
    public SqlCatalogSnapshot snapshot(String release) {
        Map<String,Object> binding=mapper.binding(release);
        if (binding==null || !"PG-SQL-1".equals(binding.get("query_contract_version"))
                || !"POSTGRESQL".equals(binding.get("dialect")) || !Objects.equals(mapper.database(),binding.get("database_name"))) {
            throw new IllegalStateException("该规则版本未绑定本数据库的兼容PG目录。");
        }
        String version=(String)binding.get("version"); String schema=null;
        Map<String,Set<String>> tables=new LinkedHashMap<>();
        for (Map<String,Object> t:mapper.tables(version)) {
            String next=(String)t.get("physical_schema");
            if (schema!=null && !schema.equals(next)) { throw new IllegalStateException("目录跨库配置无效。"); }
            schema=next; tables.put((String)t.get("physical_table"),new LinkedHashSet<>());
        }
        Map<String,Map<String,String>> types=new LinkedHashMap<>();
        for (Map<String,Object> c:mapper.columns(version)) {
            String table=(String)c.get("table_id"); String column=(String)c.get("physical_column");
            if (!tables.containsKey(table)) { throw new IllegalStateException("目录字段引用缺失表。"); }
            tables.get(table).add(column); types.computeIfAbsent(table,key->new LinkedHashMap<>()).put(column,(String)c.get("data_type"));
        }
        List<SqlRelation> relations=new ArrayList<>();
        for (Map<String,Object> r:mapper.relations(version)) {
            SqlRelation relation=new SqlRelation((String)r.get("source_table"),List.of(json.readValue(r.get("source_columns").toString(),String[].class)),
                    (String)r.get("target_table"),List.of(json.readValue(r.get("target_columns").toString(),String[].class)),(String)r.get("cardinality"));
            for (int i=0;i<relation.sourceColumns().size();i++) {
                if (!tables.getOrDefault(relation.sourceTable(),Set.of()).contains(relation.sourceColumns().get(i))
                        || !tables.getOrDefault(relation.targetTable(),Set.of()).contains(relation.targetColumns().get(i))) { throw new IllegalStateException("目录关联字段不存在。"); }
            }
            relations.add(relation);
        }
        if (tables.isEmpty() || schema==null) { throw new IllegalStateException("授权目录为空。"); }
        return new SqlCatalogSnapshot(version,release,schema,tables,relations,types,(String)binding.get("database_name"),
                (String)binding.get("dialect"),(String)binding.get("query_contract_version"));
    }

    /** 按明确申请的视图和限定列投影本轮授权目录，不访问业务行。 */
    public SqlCatalogSnapshot describeAuthorizedSchema(SqlCatalogSnapshot full, SqlToolRequest.Arguments args) {
        SqlToolPolicy.checkSchema(full, args);
        Map<String, Set<String>> selected = new LinkedHashMap<>();
        for (String table : args.tables()) {
            if (args.columns().isEmpty()) {
                selected.put(table, full.tables().get(table));
            }
        }
        for (String column : args.columns()) {
            int dot = column.indexOf('.');
            String table = column.substring(0, dot);
            selected.computeIfAbsent(table, ignored -> new LinkedHashSet<>()).add(column.substring(dot + 1));
        }
        return project(full, selected);
    }

    /** 只投影授权列。关联键在任一端不完整时，不返回该关联。 */
    public SqlCatalogSnapshot project(SqlCatalogSnapshot full, Map<String, Set<String>> selected) {
        Map<String, Map<String, String>> types = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> table : selected.entrySet()) {
            String name = table.getKey();
            if (!full.tables().getOrDefault(name, Set.of()).containsAll(table.getValue())) {
                throw new IllegalArgumentException("目录范围无效。");
            }
            Map<String, String> visible = new LinkedHashMap<>();
            for (String column : table.getValue()) {
                visible.put(column, full.types().get(name).get(column));
            }
            types.put(name, visible);
        }
        List<SqlRelation> relations = new ArrayList<>();
        for (SqlRelation relation : full.relations()) {
            if (selected.getOrDefault(relation.sourceTable(), Set.of()).containsAll(relation.sourceColumns())
                    && selected.getOrDefault(relation.targetTable(), Set.of()).containsAll(relation.targetColumns())) {
                relations.add(relation);
            }
        }
        return new SqlCatalogSnapshot(full.version(), full.ruleVersion(), full.schema(), selected, relations, types,
                full.database(),full.dialect(),full.queryContractVersion());
    }

    /** 目录漂移校验：发现列类型不一致时阻止后续 SQL 执行。 */
    public void verifyPhysical(SqlCatalogSnapshot snapshot) {
        if (!"POSTGRESQL".equals(snapshot.dialect()) || !"PG-SQL-1".equals(snapshot.queryContractVersion())
                || !Objects.equals(mapper.database(),snapshot.database())) { throw new IllegalStateException("目录数据库或方言身份不匹配。"); }
        Map<String,Map<String,String>> actual=new LinkedHashMap<>();
        for (Map<String,Object> c:mapper.physical(snapshot.schema())) {
            actual.computeIfAbsent((String)c.get("tableName"),key->new LinkedHashMap<>()).put((String)c.get("columnName"),(String)c.get("columnType"));
        }
        for (Map.Entry<String,Map<String,String>> expected:snapshot.types().entrySet()) {
            if (!expected.getValue().equals(actual.get(expected.getKey()))) { throw new IllegalStateException("授权视图与目录不一致："+expected.getKey()); }
        }
    }
    /** 事实覆盖读取：返回已知历史起点和完整性声明，用于判断是否缺少可靠的业务历史。 */
    public List<Map<String,Object>> coverage() { return mapper.coverage(); }
}
