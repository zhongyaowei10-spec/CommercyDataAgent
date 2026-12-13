package com.commerce.dataagent.domain.rule.sql;

import com.commerce.dataagent.domain.dto.sql.*;
import java.util.*;

/** 在任何工具调用之前审核整批请求，不依赖模型提供的身份或目录。 */
public final class SqlToolPolicy {
    private static final Set<String> TYPES = Set.of("METRIC_DEFINITION", "BUSINESS_ALIAS",
            "QUESTION_EXAMPLE", "FIELD_DEFINITION");

    private SqlToolPolicy() { }

    public static Set<String> review(List<SqlToolRequest> requests, SqlCatalogSnapshot catalog,
                                     SqlLoopState loop, Set<String> previous) {
        check(loop.getPhase() == SqlLoopState.Phase.INITIAL && loop.getModelCallCount() == 1
                && loop.getGenerationCount() == 0 && loop.getRepairCount() == 0
                && loop.getToolRoundCount() == 0 && loop.getToolCallCount() == 0
                && loop.getTerminationReason() == null);
        check(requests != null && !requests.isEmpty() && requests.size() <= 2);
        Set<String> names = new HashSet<>();
        Set<String> ids = new HashSet<>();
        Set<String> keys = new LinkedHashSet<>();
        for (SqlToolRequest request : requests) {
            check(request != null && request.requestId() != null && !request.requestId().isBlank()
                    && request.arguments() != null && request.name() != null);
            String id = request.requestId().strip();
            check(!ids.contains(id) && !names.contains(request.name()));
            ids.add(id);
            names.add(request.name());
            SqlToolRequest.Arguments args = request.arguments();
            String key;
            switch (request.name()) {
                case SqlToolRequest.BUSINESS:
                    check(args.tables() == null && args.columns() == null);
                    int limit = businessLimit(args);
                    key = catalog.ruleVersion() + ":" + new TreeSet<>(args.types()) + ":" + limit + ":"
                            + args.query().strip().toLowerCase(Locale.ROOT);
                    break;
                case SqlToolRequest.SCHEMA:
                    check(args.query() == null && args.types() == null && args.topK() == null);
                    checkSchema(catalog, args);
                    key = catalog.version() + ":" + new TreeSet<>(args.tables()) + ":" + new TreeSet<>(args.columns());
                    break;
                default:
                    throw new IllegalArgumentException("未知工具。");
            }
            key = request.name() + ":" + key;
            check(!previous.contains(key));
            keys.add(key);
        }
        return keys;
    }

    public static int businessLimit(SqlToolRequest.Arguments args) {
        check(args.query() != null && !args.query().isBlank() && args.types() != null && !args.types().isEmpty());
        String query = args.query().strip();
        check(query.codePointCount(0, query.length()) <= 200);
        for (String type : args.types()) {
            check(type != null && TYPES.contains(type));
        }
        check(new HashSet<>(args.types()).size() == args.types().size());
        int limit = args.topK() == null ? 3 : args.topK();
        check(limit >= 1 && limit <= 5);
        return limit;
    }

    public static void checkSchema(SqlCatalogSnapshot catalog, SqlToolRequest.Arguments args) {
        check(args.tables() != null && !args.tables().isEmpty() && args.tables().size() <= 3 && args.columns() != null);
        check(new HashSet<>(args.tables()).size() == args.tables().size()
                && new HashSet<>(args.columns()).size() == args.columns().size());
        for (String table : args.tables()) {
            check(table != null && catalog.tables().containsKey(table));
        }
        for (String column : args.columns()) {
            check(column != null && column.indexOf('.') > 0);
            int dot = column.indexOf('.');
            String table = column.substring(0, dot);
            check(args.tables().contains(table) && catalog.tables().get(table).contains(column.substring(dot + 1)));
        }
    }

    private static void check(boolean allowed) {
        if (!allowed) {
            throw new IllegalArgumentException("检索申请未通过审核。");
        }
    }
}
