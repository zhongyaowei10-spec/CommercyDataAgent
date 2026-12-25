package com.commerce.dataagent.service.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.dto.sql.*;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationResultComparison;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** 新PG参考资产逐题执行，对照保留的原数值；不是模型质量评分。 */
@EnabledIfEnvironmentVariable(named="COMMERCE_PG_EVAL_IT",matches="true")
class PgEvaluationAssetTest {
    @Test void allEightySevenReferenceTurnsKeepOriginalResultsOnPg() throws Exception {
        JsonMapper json=JsonMapper.builder().build();Path root=Path.of("../evaluation/postgresql-v1");
        JsonNode cases=json.readTree(Files.readString(root.resolve("cases.json")));
        JsonNode refs=json.readTree(Files.readString(root.resolve("reference-results.json")));
        Map<String,String> databases=new HashMap<>();String suffix=UUID.randomUUID().toString().replace("-","").substring(0,8);
        List<String> errors=new ArrayList<>();int checked=0;
        for(JsonNode sample:cases) {
            String key=sample.path("dataset_version").asText()+"-"+sample.path("fixture_module").asText();
            if(!databases.containsKey(key)) {
                String database=PgEvaluationTestSupport.preparedFixture(key);
                databases.put(key,database);
            }
            JsonNode contracts=refs.path("contracts").path(sample.path("case_id").asText());
            for(String turn:contracts.propertyNames()) {
                String sql=sample.path("turns").get(Integer.parseInt(turn)-1).path("reference_sql").asText("");
                if(sql.isBlank()) { sql=sample.path("reference_sql").asText(); }
                JsonNode source=contracts.get(turn);
                tools.jackson.databind.node.ObjectNode contract=json.createObjectNode();contract.put("sql",sql);
                contract.set("parameters",json.createArrayNode());contract.set("columns",source.get("columns"));contract.set("rows",source.get("rows"));
                contract.put("ordered",source.path("ordered").asBoolean());contract.put("scale",2);contract.put("roundingMode","HALF_UP");
                String label=sample.path("case_id").asText()+"/"+turn;checked++;
                try(Connection c=DriverManager.getConnection(PgEvaluationTestSupport.BASE+databases.get(key),"commerce_reference","reference-test");Statement s=c.createStatement()) {
                    s.execute("SET TIME ZONE 'UTC'");s.setQueryTimeout(5);
                    List<SqlColumn> columns=new ArrayList<>();List<List<Object>> rows=new ArrayList<>();
                    try(ResultSet result=s.executeQuery(sql)) {
                        ResultSetMetaData metadata=result.getMetaData();
                        for(int i=1;i<=metadata.getColumnCount();i++) { columns.add(new SqlColumn(metadata.getColumnLabel(i),metadata.getColumnTypeName(i),source.get("columns").get(i-1).path("unit").asText(null))); }
                        while(result.next()) {
                            List<Object> row=new ArrayList<>();
                            for(int i=1;i<=metadata.getColumnCount();i++) {
                                Object value=result.getObject(i);
                                if(value instanceof Timestamp time) { value=time.toInstant().toString(); }
                                else if(value instanceof java.sql.Date date) { value=date.toLocalDate().toString(); }
                                row.add(value);
                            }
                            rows.add(row);
                        }
                    }
                    com.commerce.dataagent.domain.vo.evaluation.EvaluationComparisonResult comparison=new EvaluationResultComparison().compare(EvaluationReferenceContract.from(contract),new SqlResult(columns,rows,false,Instant.EPOCH,0));
                    if(!comparison.getResultMatch()) { errors.add(label+":"+json.writeValueAsString(comparison.getDifferences())); }
                } catch(SQLException failure) { errors.add(label+":"+failure.getSQLState()+":"+failure.getMessage()); }
            }
        }
        assertEquals(100,cases.size());assertEquals(87,checked);assertTrue(errors.isEmpty(),String.join("\n",errors));
    }
}
