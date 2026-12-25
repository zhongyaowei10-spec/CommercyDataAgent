package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationCaseRequest;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationValidationIssue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;
import tools.jackson.databind.JsonNode;

/** 导入预检与发布共用的字段规则，发布阶段追加完整标准要求。 */
public final class EvaluationDatasetRules {
    private static final Set<String> BEHAVIORS = Set.of("QUERY", "CHAT", "EXPLAIN", "CLARIFY",
            "MISSING_DATA", "REJECTED", "FORBIDDEN", "RETRYABLE_FAILURE", "SQL_GENERATED");
    private static final Set<String> FIELDS = Set.of("mode", "knowledgeVersion", "schemaVersion", "tags",
            "relevantKnowledgeGroups", "requiredKnowledgeGroups", "referenceAnswer", "baseline", "reference",
            "reviewRequired", "sourceCase", "outputPreference", "dialect", "seedVersion");
    private static final Set<String> UNITS = Set.of("CNY", "元", "人民币元", "单", "笔", "件", "天", "个", "人", "次", "%", "比率", "无量纲");
    private static final Set<String> TYPES = Set.of("NUMBER", "STRING", "DATE", "DATETIME", "TIMESTAMP", "BOOLEAN",
            "DECIMAL", "NEWDECIMAL", "LONGLONG", "LONG", "VAR_STRING", "DOUBLE", "FLOAT", "TINY", "SHORT", "INT", "BIGINT", "VARCHAR", "NUMERIC", "TEXT", "INTEGER", "TIMESTAMPTZ");

    public List<EvaluationValidationIssue> validate(List<EvaluationCaseRequest> samples, String ruleVersion, boolean publishing) {
        List<EvaluationValidationIssue> issues = new ArrayList<>();
        if (samples == null || samples.size() > 500 || (publishing && samples.isEmpty())) {
            add(issues, "cases", "SIZE", "样本不能为空且不得超过500条。");
            return issues;
        }
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < samples.size(); i++) {
            EvaluationCaseRequest sample = samples.get(i);
            String path = "cases[" + i + "]";
            if (sample == null) {
                add(issues, path, "REQUIRED", "样本不能为空。");
                continue;
            }
            if (!identifier(sample.getCaseKey())) {
                add(issues, path + ".caseKey", "IDENTIFIER", "样本标识格式无效。");
            } else if (!keys.add(sample.getCaseKey().toLowerCase(Locale.ROOT))) {
                // 与 MySQL 默认不区分大小写的唯一键保持一致。
                add(issues, path + ".caseKey", "DUPLICATE", "样本标识重复。");
            }
            if (sample.getQuestion() == null || sample.getQuestion().isBlank() || sample.getQuestion().length() > 4000) {
                add(issues, path + ".question", "REQUIRED", "问题须为1至4000字符。");
            }
            if (sample.getExpectedBehavior() == null || !BEHAVIORS.contains(sample.getExpectedBehavior())) {
                add(issues, path + ".expectedBehavior", "BEHAVIOR", "预期行为无效。");
            }
            if (!Set.of("DEVELOPMENT", "VALIDATION", "HOLDOUT").contains(String.valueOf(sample.getSplit()))) {
                add(issues, path + ".split", "SPLIT", "样本分组无效。");
            }
            JsonNode definition = sample.getDefinition();
            if (definition == null || !definition.isObject() || definition.toString().length() > 262144) {
                add(issues, path + ".definition", "DEFINITION", "样本契约须为有界对象。");
                continue;
            }
            for (String key : definition.propertyNames()) {
                if (!FIELDS.contains(key)) {
                    add(issues, path + ".definition." + key, "UNKNOWN_FIELD", "未支持的契约字段。");
                }
            }
            String root = path + ".definition";
            String mode = definition.path("mode").asText("");
            if (!Set.of("RETRIEVAL_ONLY", "FULL_AGENT").contains(mode)) {
                add(issues, root + ".mode", "MODE", "须明确仅检索或完整问数。");
            }
            if (publishing && (!text(definition.get("knowledgeVersion")) || !ruleVersion.equals(definition.get("knowledgeVersion").asText()))) {
                add(issues, root + ".knowledgeVersion", "VERSION", "知识版本须与评测集口径一致。");
            }
            JsonNode preference = definition.get("outputPreference");
            if (preference != null && (!preference.isObject() || preference.size()!=2
                    || !preference.path("returnSql").isBoolean() || !preference.path("returnQueryResult").isBoolean()
                    || !(preference.path("returnSql").asBoolean() || preference.path("returnQueryResult").asBoolean()))) {
                add(issues,root+".outputPreference","OUTPUT_PREFERENCE","须提供有效的两个布尔输出选项。");
            }
            groups(definition, root, issues);
            if (definition.has("tags") && !strings(definition.get("tags"), 30)) {
                add(issues, root + ".tags", "TAGS", "标签须为有界文本数组。");
            }
            if (definition.has("reviewRequired") && !strings(definition.get("reviewRequired"), 30)) {
                add(issues, root + ".reviewRequired", "REVIEW_REQUIRED", "复核原因须为文本数组。");
            } else if (publishing && definition.path("reviewRequired").size() > 0) {
                add(issues, root + ".reviewRequired", "REVIEW_REQUIRED", "须完成复核并移除待处理项后发布。");
            }
            if (definition.has("referenceAnswer") && !text(definition.get("referenceAnswer"))) {
                add(issues, root + ".referenceAnswer", "ANSWER", "参考解释不能为空。");
            }
            if (publishing && "FULL_AGENT".equals(mode) && "EXPLAIN".equals(sample.getExpectedBehavior())
                    && !text(definition.get("referenceAnswer"))) {
                add(issues, root + ".referenceAnswer", "REQUIRED", "解释样本须有审核参考答案。");
            }
            boolean query = "FULL_AGENT".equals(mode) && Set.of("QUERY", "SQL_GENERATED").contains(String.valueOf(sample.getExpectedBehavior()));
            if (publishing && query) {
                if (!text(definition.get("schemaVersion"))) {
                    add(issues, root + ".schemaVersion", "REQUIRED", "须配置结构目录版本。");
                }
                if (!definition.has("baseline")) {
                    add(issues, root + ".baseline", "REQUIRED", "须配置数据基线。");
                }
                if (!definition.has("reference")) {
                    add(issues, root + ".reference", "REQUIRED", "须配置独立参考查询与标准结果。");
                }
            }
            if (definition.has("dialect") && !"POSTGRESQL".equals(definition.path("dialect").asText())) {
                add(issues,root+".dialect","DIALECT","只接受POSTGRESQL评测资产。");
            }
            if (definition.has("baseline")) {
                baseline(definition.get("baseline"), root + ".baseline", issues);
            }
            if (definition.has("reference")) {
                reference(definition.get("reference"), root + ".reference", issues, publishing && query);
            }
        }
        return issues;
    }

    private void groups(JsonNode definition, String root, List<EvaluationValidationIssue> issues) {
        Set<String> relevant = groupValues(definition.get("relevantKnowledgeGroups"), root + ".relevantKnowledgeGroups", issues);
        Set<String> required = groupValues(definition.get("requiredKnowledgeGroups"), root + ".requiredKnowledgeGroups", issues);
        if (!relevant.containsAll(required)) {
            add(issues, root + ".requiredKnowledgeGroups", "GROUP", "必需知识必须属于相关知识标注。");
        }
        JsonNode requiredGroups = definition.get("requiredKnowledgeGroups");
        JsonNode relevantGroups = definition.get("relevantKnowledgeGroups");
        if (requiredGroups != null && requiredGroups.isArray() && relevantGroups != null && relevantGroups.isArray()) {
            for (JsonNode requiredGroup : requiredGroups) {
                boolean matched = false;
                if (!requiredGroup.isArray() || requiredGroup.isEmpty()) {
                    continue;
                }
                for (JsonNode relevantGroup : relevantGroups) {
                    Set<String> members = new HashSet<>();
                    for (JsonNode value : relevantGroup) {
                        members.add(value.asText());
                    }
                    boolean contained = true;
                    for (JsonNode value : requiredGroup) {
                        if (!members.contains(value.asText())) {
                            contained = false;
                        }
                    }
                    if (contained) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    add(issues, root + ".requiredKnowledgeGroups", "GROUP", "必需等价组不得合并不同相关知识组。");
                }
            }
        }
    }

    private Set<String> groupValues(JsonNode groups, String path, List<EvaluationValidationIssue> issues) {
        Set<String> seen = new HashSet<>();
        if (groups == null) {
            return seen;
        }
        if (!groups.isArray() || groups.size() > 100) {
            add(issues, path, "GROUP", "知识标注须为最多100组的数组。");
            return seen;
        }
        for (JsonNode group : groups) {
            if (!group.isArray() || group.isEmpty() || group.size() > 20) {
                add(issues, path, "GROUP", "等价组须包含1至20个稳定知识标识。");
                continue;
            }
            for (JsonNode value : group) {
                if (!text(value) || value.asText().length() > 100 || !seen.add(value.asText())) {
                    add(issues, path, "GROUP", "知识标识无效或在多个组中重复。");
                }
            }
        }
        return seen;
    }

    private void baseline(JsonNode value, String path, List<EvaluationValidationIssue> issues) {
        if (value == null || !value.isObject()) {
            add(issues, path, "REQUIRED", "须配置数据基线。");
            return;
        }
        unknown(value, Set.of("id", "hash", "asOf", "timeZone"), path, issues);
        if (!text(value.get("id")) || !text(value.get("hash")) || !value.path("hash").asText().matches("[a-f0-9]{64}")) {
            add(issues, path, "BASELINE", "基线标识及摘要无效。");
        }
        try {
            Instant.parse(value.path("asOf").asText(""));
            ZoneId.of(value.path("timeZone").asText(""));
        } catch (RuntimeException invalid) {
            add(issues, path, "TIME", "须提供带时区的截止时刻及有效业务时区。");
        }
    }

    private void reference(JsonNode value, String path, List<EvaluationValidationIssue> issues, boolean complete) {
        if (value == null || !value.isObject()) {
            add(issues, path, "REFERENCE", "参考契约须为对象。");
            return;
        }
        unknown(value, Set.of("sql", "parameters", "columns", "rows", "ordered", "scale", "roundingMode"), path, issues);
        try {
            List<Object> parameters = new ArrayList<>();
            JsonNode input = value.get("parameters");
            if (input != null) {
                if (!input.isArray() || input.size() > 200) {
                    throw new IllegalArgumentException();
                }
                for (JsonNode parameter : input) {
                    if (!parameter.isObject() || parameter.size() != 2 || !text(parameter.get("type")) || parameter.get("value") == null
                            || !parameter.get("value").isTextual() || parameter.get("value").asText().length() > 16000) {
                        throw new IllegalArgumentException();
                    }
                    String raw = parameter.get("value").asText();
                    parameters.add(switch (parameter.get("type").asText()) {
                        case "LONG" -> Long.valueOf(raw);
                        case "DECIMAL" -> new BigDecimal(raw);
                        case "INSTANT" -> Instant.parse(raw);
                        case "STRING" -> raw;
                        default -> throw new IllegalArgumentException();
                    });
                }
            }
            new EvaluationReferencePolicy().validate(value.path("sql").asText(null), parameters);
        } catch (RuntimeException invalid) {
            add(issues, path + ".sql", "REFERENCE_SQL", "参考查询未通过只读目录或参数预检。");
        }
        JsonNode columns = value.get("columns");
        if (complete && (columns == null || !columns.isArray() || columns.isEmpty())) {
            add(issues, path + ".columns", "REQUIRED", "须提供审核后的结果列。");
        }
        if (columns != null) {
            if (!columns.isArray() || columns.size() > 100) {
                add(issues, path + ".columns", "COLUMNS", "结果列须为有界数组。");
            } else {
                Set<String> names = new HashSet<>();
                for (JsonNode column : columns) {
                    unknown(column, Set.of("name", "type", "unit"), path + ".columns", issues);
                    if (!text(column.get("name")) || !names.add(column.path("name").asText())
                            || !TYPES.contains(column.path("type").asText(""))) {
                        add(issues, path + ".columns", "COLUMN", "列名或类型无效。");
                    }
                    if (column.hasNonNull("unit") && (!column.get("unit").isTextual() || !UNITS.contains(column.get("unit").asText()))) {
                        add(issues, path + ".columns.unit", "UNIT", "单位未支持。");
                    }
                }
            }
        }
        JsonNode rows = value.get("rows");
        if (complete && (rows == null || !rows.isArray())) {
            add(issues, path + ".rows", "REQUIRED", "须提供审核后的标准结果，零行须显式空数组。");
        }
        if (rows != null) {
            if (!rows.isArray() || rows.size() > 5000) {
                add(issues, path + ".rows", "ROWS", "标准结果最多5000行。");
            } else {
                for (JsonNode row : rows) {
                    if (!row.isArray() || columns == null || row.size() != columns.size()) {
                        add(issues, path + ".rows", "ROWS", "结果行与列数不一致。");
                    } else {
                        for (JsonNode cell : row) {
                            if (!cell.isValueNode()) {
                                add(issues, path + ".rows", "CELL", "结果单元格须为标量或空值。");
                            }
                        }
                    }
                }
            }
        }
        if (complete || value.has("ordered")) {
            if (!value.path("ordered").isBoolean()) {
                add(issues, path + ".ordered", "REQUIRED", "须显式指定排序规则。");
            }
        }
        if (complete || value.has("scale")) {
            if (!value.path("scale").isIntegralNumber() || !value.get("scale").canConvertToInt()
                    || value.get("scale").asInt() < 0 || value.get("scale").asInt() > 12) {
                add(issues, path + ".scale", "REQUIRED", "须指定0至12位精度。");
            }
        }
        if (complete || value.has("roundingMode")) {
            try {
                RoundingMode.valueOf(value.path("roundingMode").asText(""));
            } catch (RuntimeException invalid) {
                add(issues, path + ".roundingMode", "REQUIRED", "须指定有效舍入规则。");
            }
        }
    }

    private void unknown(JsonNode node, Set<String> fields, String path, List<EvaluationValidationIssue> issues) {
        if (!node.isObject()) {
            add(issues, path, "OBJECT", "须为对象。");
            return;
        }
        for (String key : node.propertyNames()) {
            if (!fields.contains(key)) {
                add(issues, path + "." + key, "UNKNOWN_FIELD", "未支持的字段。");
            }
        }
    }

    private boolean strings(JsonNode node, int max) {
        if (!node.isArray() || node.size() > max) {
            return false;
        }
        for (JsonNode item : node) {
            if (!text(item) || item.asText().length() > 200) {
                return false;
            }
        }
        return true;
    }

    private boolean text(JsonNode node) {
        return node != null && node.isTextual() && !node.asText().isBlank() && node.asText().length() <= 24000;
    }

    private boolean identifier(String value) {
        return value != null && value.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,99}");
    }

    private void add(List<EvaluationValidationIssue> issues, String path, String code, String message) {
        issues.add(new EvaluationValidationIssue(path, code, message));
    }
}
