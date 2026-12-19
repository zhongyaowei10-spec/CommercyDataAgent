package com.commerce.dataagent.domain.dto.evaluation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.Data;
import tools.jackson.databind.JsonNode;

/** 已审核的参考查询与标准结果契约，用于执行、快照核验和结果比较。 */
@Data
public class EvaluationReferenceContract {
    private String sql;
    private List<Object> parameters = new ArrayList<>();
    private List<EvaluationReferenceColumn> columns = new ArrayList<>();
    private List<List<Object>> rows = new ArrayList<>();
    private boolean ordered;
    private int scale;
    private String roundingMode;

    /** 从已发布样本 definition.reference 构建，字段合法性由数据集规则与执行边界共同校验。 */
    public static EvaluationReferenceContract from(JsonNode reference) {
        if (reference == null || !reference.isObject()) {
            throw new IllegalArgumentException("参考契约须为对象。");
        }
        String sql = reference.path("sql").isTextual() ? reference.get("sql").asText() : null;
        if (sql == null || sql.isBlank() || sql.length() > 24000) {
            throw new IllegalArgumentException("参考查询无效。");
        }
        EvaluationReferenceContract contract = new EvaluationReferenceContract();
        contract.setSql(sql);
        contract.setParameters(parameters(reference.get("parameters")));
        contract.setColumns(columns(reference.get("columns")));
        contract.setRows(rows(reference.get("rows"), contract.getColumns().size()));
        if (!reference.path("ordered").isBoolean()) {
            throw new IllegalArgumentException("须显式指定排序规则。");
        }
        contract.setOrdered(reference.get("ordered").asBoolean());
        if (!reference.path("scale").isIntegralNumber() || reference.get("scale").asInt() < 0
                || reference.get("scale").asInt() > 12) {
            throw new IllegalArgumentException("须指定0至12位精度。");
        }
        contract.setScale(reference.get("scale").asInt());
        String rounding = reference.path("roundingMode").asText("");
        try {
            RoundingMode.valueOf(rounding);
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("须指定有效舍入规则。");
        }
        contract.setRoundingMode(rounding);
        return contract;
    }

    private static List<Object> parameters(JsonNode input) {
        List<Object> result = new ArrayList<>();
        if (input == null || input.isNull()) {
            return result;
        }
        if (!input.isArray() || input.size() > 200) {
            throw new IllegalArgumentException("参考参数无效。");
        }
        for (JsonNode parameter : input) {
            if (!parameter.isObject() || parameter.size() != 2 || !parameter.path("type").isTextual()
                    || parameter.get("value") == null || !parameter.get("value").isTextual()
                    || parameter.get("value").asText().length() > 16000) {
                throw new IllegalArgumentException("参考参数无效。");
            }
            String type = parameter.get("type").asText();
            String raw = parameter.get("value").asText();
            Object bound = switch (type) {
                case "LONG" -> Long.valueOf(raw);
                case "DECIMAL" -> new BigDecimal(raw);
                case "INSTANT" -> Instant.parse(raw);
                case "STRING" -> raw;
                default -> throw new IllegalArgumentException("参考参数类型无效。");
            };
            result.add(bound);
        }
        return result;
    }

    private static List<EvaluationReferenceColumn> columns(JsonNode input) {
        if (input == null || !input.isArray() || input.isEmpty() || input.size() > 100) {
            throw new IllegalArgumentException("参考结果列无效。");
        }
        List<EvaluationReferenceColumn> result = new ArrayList<>();
        Set<String> names = new java.util.HashSet<>();
        for (JsonNode column : input) {
            if (!column.isObject()) {
                throw new IllegalArgumentException("参考结果列无效。");
            }
            String name = column.path("name").isTextual() ? column.get("name").asText() : null;
            String type = column.path("type").isTextual() ? column.get("type").asText() : null;
            String unit = column.hasNonNull("unit") && column.get("unit").isTextual() ? column.get("unit").asText() : null;
            if (name == null || name.isBlank() || type == null || type.isBlank() || !names.add(name)) {
                throw new IllegalArgumentException("参考结果列无效。");
            }
            result.add(new EvaluationReferenceColumn(name, type, unit));
        }
        return result;
    }

    private static List<List<Object>> rows(JsonNode input, int width) {
        if (input == null || !input.isArray() || input.size() > 5000) {
            throw new IllegalArgumentException("参考结果行无效。");
        }
        List<List<Object>> result = new ArrayList<>();
        for (JsonNode row : input) {
            if (!row.isArray() || row.size() != width) {
                throw new IllegalArgumentException("参考结果行与列数不一致。");
            }
            List<Object> cells = new ArrayList<>();
            for (JsonNode cell : row) {
                if (cell == null || cell.isNull()) {
                    cells.add(null);
                } else if (cell.isBoolean()) {
                    cells.add(cell.asBoolean());
                } else if (cell.isTextual()) {
                    cells.add(cell.asText());
                } else if (cell.isNumber()) {
                    cells.add(cell.decimalValue());
                } else {
                    throw new IllegalArgumentException("参考结果单元格须为标量。");
                }
            }
            result.add(cells);
        }
        return result;
    }
}
